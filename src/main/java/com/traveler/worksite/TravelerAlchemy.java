package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerProgression;
import com.traveler.entity.TravelerWork.Status;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BrewingStandBlock;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * 炼金工坊生产（1.4.0-2 / 1.4.0-3）：下界疣种植/收获、净水装瓶、玻璃瓶制作与通用酿造台链路。
 * 酿造需求来自两处：战斗携带清单（alchemy.potions，固定为五个系列的正面喷溅药水，成品留在随身供战斗投掷）
 * 与玩家订单清单（alchemy.orders，任意原版药水，可选普通/喷溅/滞留及红石、萤石、火药、龙息等二次加工，
 * 成品存入炼金箱/储存箱供玩家取用）。酿造链由原版 PotionBrewing 从水瓶 BFS 推导，支持多步与任意中间体。
 * 与厨师/铁匠一致：材料以厨房标记暂存在随身补给，产物以搬运位回箱；所有世界改动通过 finishKitchen 原子提交。
 */
public final class TravelerAlchemy {
    private static final String KIND = "alchemist";
    private static final int ACTION_TICKS = 20;
    private static final int BREW_BASE_TICKS = 400;
    private static final int MAX_BATCH = 3;
    private static final int MAX_CHAIN = 6;
    private static final int ORDER_EXPERIENCE_PER_BOTTLE = 30;
    private static final ResourceLocation WATER_ID = ResourceLocation.withDefaultNamespace("water");

    private static final List<Item> BREW_INGREDIENTS = List.of(
            Items.NETHER_WART, Items.REDSTONE, Items.GLOWSTONE_DUST, Items.FERMENTED_SPIDER_EYE,
            Items.GUNPOWDER, Items.DRAGON_BREATH, Items.SUGAR, Items.RABBIT_FOOT,
            Items.GLISTERING_MELON_SLICE, Items.SPIDER_EYE, Items.GHAST_TEAR, Items.MAGMA_CREAM,
            Items.BLAZE_POWDER, Items.GOLDEN_CARROT, Items.PUFFERFISH, Items.TURTLE_HELMET,
            Items.PHANTOM_MEMBRANE, Items.SLIME_BLOCK, Items.STONE, Items.COBWEB, Items.BREEZE_ROD);

    private record PotInfo(boolean valid, ItemStack sample, int count) { }

    private record StandState(int brewTime, int fuel, ItemStack ingredient, ItemStack fuelStack,
            List<ItemStack> potions, PotInfo info) { }

    private record RecipeStep(ItemStack input, Item ingredient, ItemStack output) { }

    private record BrewChain(ItemStack target, List<RecipeStep> steps, List<ItemStack> nodes) { }

    private record Back(String prev, Item ingredient, ItemStack stack, int depth) { }

    private static final Map<String, Optional<BrewChain>> CHAIN_CACHE = new HashMap<>();

    private record Source(BlockPos pos, int slot, ItemStack stack) { }

    private enum Kind { PLANT, HARVEST, FILL, CRAFT_BOTTLES, STAND_START, STAND_ADVANCE, STAND_COLLECT, WITHDRAW }

    /**
     * 一次原子作业：consumed 为需由厨房标记物品支付的材料，products 进入搬运位（成品），
     * remainders 回到厨房标记（可继续使用的物料）。
     */
    private record Plan(Kind kind, BlockPos device, List<ItemStack> consumed, List<ItemStack> products,
            List<ItemStack> remainders, ItemStack ingredient, boolean fuel, int count,
            ItemStack inputSample, ItemStack outputSample, int slot) {
        static Plan plant(BlockPos pos) {
            return new Plan(Kind.PLANT, pos.immutable(), List.of(new ItemStack(Items.NETHER_WART)), List.of(), List.of(),
                    new ItemStack(Items.NETHER_WART), false, 1, ItemStack.EMPTY, ItemStack.EMPTY, -1);
        }

        static Plan harvest(BlockPos pos) {
            return new Plan(Kind.HARVEST, pos.immutable(), List.of(), List.of(), List.of(), ItemStack.EMPTY,
                    false, 0, ItemStack.EMPTY, ItemStack.EMPTY, -1);
        }

        static Plan fill(BlockPos pos, int count) {
            return new Plan(Kind.FILL, pos.immutable(), List.of(new ItemStack(Items.GLASS_BOTTLE, count)), List.of(),
                    List.of(waterBottle(count)), ItemStack.EMPTY, false, count, ItemStack.EMPTY, ItemStack.EMPTY, -1);
        }

        static Plan craft(BlockPos pos, ItemStack bottles) {
            return new Plan(Kind.CRAFT_BOTTLES, pos.immutable(), List.of(new ItemStack(Items.GLASS, 3)), List.of(),
                    List.of(bottles.copy()), ItemStack.EMPTY, false, bottles.getCount(), ItemStack.EMPTY, ItemStack.EMPTY, -1);
        }

        static Plan start(BlockPos pos, int count, ItemStack ingredient, ItemStack outputSample, boolean fuel) {
            List<ItemStack> consumed = new ArrayList<>();
            consumed.add(waterBottle(count));
            if (!ingredient.isEmpty()) consumed.add(ingredient.copyWithCount(1));
            if (fuel) consumed.add(new ItemStack(Items.BLAZE_POWDER));
            return new Plan(Kind.STAND_START, pos.immutable(), List.copyOf(mergeAll(consumed)), List.of(), List.of(),
                    ingredient.copyWithCount(ingredient.isEmpty() ? 0 : 1), fuel, count, waterBottle(1), outputSample.copyWithCount(1), -1);
        }

        static Plan advance(BlockPos pos, ItemStack inputSample, ItemStack ingredient, ItemStack outputSample, boolean fuel) {
            List<ItemStack> consumed = new ArrayList<>();
            consumed.add(ingredient.copyWithCount(1));
            if (fuel) consumed.add(new ItemStack(Items.BLAZE_POWDER));
            return new Plan(Kind.STAND_ADVANCE, pos.immutable(), List.copyOf(mergeAll(consumed)), List.of(), List.of(),
                    ingredient.copyWithCount(1), fuel, 0, inputSample.copyWithCount(1), outputSample.copyWithCount(1), -1);
        }

        static Plan collect(BlockPos pos, List<ItemStack> potions, boolean finished) {
            List<ItemStack> merged = mergeAll(potions.stream().filter(stack -> !stack.isEmpty()).toList());
            return finished
                    ? new Plan(Kind.STAND_COLLECT, pos.immutable(), List.of(), List.copyOf(merged), List.of(),
                            ItemStack.EMPTY, false, 0, ItemStack.EMPTY, ItemStack.EMPTY, -1)
                    : new Plan(Kind.STAND_COLLECT, pos.immutable(), List.of(), List.of(), List.copyOf(merged),
                            ItemStack.EMPTY, false, 0, ItemStack.EMPTY, ItemStack.EMPTY, -1);
        }

        static Plan withdraw(BlockPos storage, int slot, ItemStack expected, int count) {
            return new Plan(Kind.WITHDRAW, storage.immutable(), List.of(), List.of(), List.of(),
                    ItemStack.EMPTY, false, count, expected.copyWithCount(1), ItemStack.EMPTY, slot);
        }
    }

    private static final class Goal {
        final boolean order;
        final ItemStack target;
        final BrewChain chain;
        final int targetCount;
        final int stock;
        final int orderIndex;
        final int orderRewardBottles;
        int inFlight;

        Goal(boolean order, ItemStack target, BrewChain chain, int targetCount, int stock, int orderIndex,
                int orderRewardBottles) {
            this.order = order;
            this.target = target;
            this.chain = chain;
            this.targetCount = targetCount;
            this.stock = stock;
            this.orderIndex = orderIndex;
            this.orderRewardBottles = orderRewardBottles;
        }

        int remaining() {
            return Math.max(0, targetCount - stock - inFlight);
        }

        int needWithout(int countOnThisStand) {
            return Math.max(0, targetCount - stock - (inFlight - countOnThisStand));
        }
    }

    private final TravelerEntity traveler;
    private final TravelerWorkInventory inventory;
    @Nullable private Plan plan;
    @Nullable private TravelerWorkTasks.Target lease;
    @Nullable private TravelerWorksiteSettings settings;
    @Nullable private BlockPos storage;
    private int plotCursor;
    private int standCursor;
    private int waterCursor;
    private int tableCursor;
    private int returnCursor;
    private int scanTicks;
    private int actionTicks;
    private int generation;
    private boolean queued;
    private Status idle = Status.ALCHEMIST_IDLE;
    @Nullable private Status pendingBlocked;
    private int glassRequest;
    private long glassRequestAt;
    private int missingReportCooldown;
    private String lastMissingSignature = "";

    public TravelerAlchemy(TravelerEntity traveler, TravelerWorkInventory inventory) {
        this.traveler = traveler;
        this.inventory = inventory;
    }

    private TravelerWorkTasks tasks() {
        return TravelerWorksites.get((ServerLevel) traveler.level()).tasks();
    }

    public boolean hasTask() {
        return plan != null;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("PlotCursor", plotCursor);
        tag.putInt("StandCursor", standCursor);
        tag.putInt("WaterCursor", waterCursor);
        tag.putInt("TableCursor", tableCursor);
        tag.putInt("ReturnCursor", returnCursor);
        tag.putInt("GlassRequest", glassRequest);
        tag.putLong("GlassRequestAt", glassRequestAt);
        return tag;
    }

    public void load(CompoundTag tag) {
        plotCursor = Math.max(0, tag.getInt("PlotCursor"));
        standCursor = Math.max(0, tag.getInt("StandCursor"));
        waterCursor = Math.max(0, tag.getInt("WaterCursor"));
        tableCursor = Math.max(0, tag.getInt("TableCursor"));
        returnCursor = Math.max(0, tag.getInt("ReturnCursor"));
        glassRequest = Math.max(0, tag.getInt("GlassRequest"));
        glassRequestAt = Math.max(0L, tag.getLong("GlassRequestAt"));
    }

    public int glassRequest() {
        return glassRequest;
    }

    public void clearGlassRequest() {
        glassRequest = 0;
        glassRequestAt = 0L;
    }

    public void rememberMissingReport(String signature) {
        lastMissingSignature = signature == null ? "" : signature;
        missingReportCooldown = 200;
    }

    private static final double GLASS_COLLAB_RANGE = 32.0;

    private void requestGlass(int blocks) {
        int want = Math.max(3, ((Math.max(1, blocks) + 2) / 3) * 3);
        if (glassRequest <= 0) {
            glassRequestAt = traveler.level() instanceof ServerLevel level ? level.getGameTime() : 0L;
        }
        glassRequest = Math.max(glassRequest, want);
    }

    /** 跨职业玻璃协作（1.4.0-4）：从附近同主人、同维度且已加载的铁匠储存箱取回玻璃，转入炼金材料箱。 */
    private void pickupCollaborativeGlass(ServerLevel level) {
        if (glassRequest <= 0 || settings == null) return;
        if (traveler.getMovement().getMode() != TravelerMovement.Mode.WORK) return;
        if (!TravelerWorksites.canWork(traveler) || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())) return;
        Container dest = null;
        for (BlockPos pos : new LinkedHashSet<>(settings.inputs())) {
            Container container = box(pos);
            if (container != null) {
                dest = container;
                break;
            }
        }
        if (dest == null) return;
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) return;
        int remaining = glassRequest;
        double pickupRange = Math.max(GLASS_COLLAB_RANGE, 64.0);
        List<TravelerEntity> smiths = level.getEntitiesOfClass(TravelerEntity.class,
                traveler.getBoundingBox().inflate(pickupRange), e -> e != traveler && e.isAlive()
                        && e.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH
                        && e.ownerId().filter(owner::equals).isPresent());
        for (TravelerEntity smith : smiths) {
            if (remaining <= 0) break;
            var view = TravelerWorksites.view(smith);
            if (view == null || !view.error().isEmpty()) continue;
            BlockPos boxPos = view.storage();
            if (boxPos == null
                    || traveler.distanceToSqr(Vec3.atCenterOf(boxPos)) > pickupRange * pickupRange) continue;
            if (!(level.getBlockEntity(boxPos) instanceof Container source)) continue;
            int moved = 0;
            for (int slot = 0; slot < source.getContainerSize() && moved < remaining; slot++) {
                ItemStack stack = source.getItem(slot);
                if (stack.isEmpty() || !stack.is(Items.GLASS)) continue;
                while (moved < remaining) {
                    ItemStack current = source.getItem(slot);
                    if (current.isEmpty() || !current.is(Items.GLASS)) break;
                    if (!insertOne(dest, new ItemStack(Items.GLASS))) break;
                    source.removeItem(slot, 1);
                    moved++;
                }
            }
            if (moved > 0) {
                source.setChanged();
                dest.setChanged();
                remaining -= moved;
                glassRequest = Math.max(0, remaining);
                if (glassRequest == 0) glassRequestAt = 0L;
                scanTicks = 0;
            }
        }
    }

    private static boolean insertOne(Container container, ItemStack sample) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, sample)) continue;
            int max = Math.min(stack.getMaxStackSize(), container.getMaxStackSize(stack));
            if (stack.getCount() < max) {
                stack.grow(1);
                return true;
            }
        }
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            if (container.getItem(slot).isEmpty() && container.canPlaceItem(slot, sample)) {
                container.setItem(slot, sample.copyWithCount(1));
                return true;
            }
        }
        return false;
    }

    private static boolean isMissingMaterialStatus(Status status) {
        return status == Status.ALCHEMIST_NO_SEEDS || status == Status.ALCHEMIST_NO_MATERIALS
                || status == Status.ALCHEMIST_NO_FUEL || status == Status.ALCHEMIST_NO_BOTTLES
                || status == Status.ALCHEMIST_WAIT_GLASS;
    }

    /** 炼金缺玻璃/玻璃瓶时由外部（保存订单提醒）提前向铁匠登记需求。 */
    public void requestCollaborativeGlass(int blocks) {
        requestGlass(blocks);
    }

    /** 附近是否存在同主人的铁匠同伴，可协作熔炼玻璃。 */
    public static boolean hasNearbyCollaboratingSmith(ServerLevel level, TravelerEntity traveler) {
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) return false;
        return !level.getEntitiesOfClass(TravelerEntity.class, traveler.getBoundingBox().inflate(GLASS_COLLAB_RANGE),
                e -> e != traveler && e.isAlive()
                        && e.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH
                        && e.ownerId().filter(owner::equals).isPresent()).isEmpty();
    }

    /** 聊天栏缺料提醒：有铁匠协作时玻璃瓶转由铁匠处理，不再要求玩家补玻璃瓶。 */
    public static void sendMissingMessage(ServerPlayer player, ServerLevel level, TravelerEntity traveler,
            List<ItemStack> missing) {
        if (missing.isEmpty()) return;
        boolean smith = hasNearbyCollaboratingSmith(level, traveler);
        List<ItemStack> bottles = new ArrayList<>();
        List<ItemStack> others = new ArrayList<>();
        for (ItemStack stack : missing) {
            if (stack.is(Items.GLASS_BOTTLE)) bottles.add(stack);
            else others.add(stack);
        }
        if (smith && !bottles.isEmpty()) {
            if (others.isEmpty()) {
                player.sendSystemMessage(Component.translatable("message.traveler.alchemy.glass_requested"));
            } else {
                player.sendSystemMessage(Component.translatable("message.traveler.alchemy.missing_materials_smith",
                        Component.literal(describeMissing(others))));
            }
        } else {
            player.sendSystemMessage(Component.translatable("message.traveler.alchemy.missing_materials",
                    Component.literal(describeMissing(missing))));
        }
    }

    private void reportMissing(ServerLevel level) {
        if (missingReportCooldown > 0 || settings == null) return;
        List<ItemStack> missing = missingMaterialsFor(level, traveler, settings.alchemy(), settings.inputs(), storage);
        if (missing.isEmpty()) {
            lastMissingSignature = "";
            return;
        }
        String signature = missingSignature(missing);
        if (signature.equals(lastMissingSignature)) return;
        lastMissingSignature = signature;
        missingReportCooldown = 200;
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) return;
        if (hasNearbyCollaboratingSmith(level, traveler)) {
            int bottles = 0;
            for (ItemStack stack : missing) {
                if (stack.is(Items.GLASS_BOTTLE)) bottles += stack.getCount();
            }
            if (bottles > 0) requestGlass(bottles);
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        if (player != null) sendMissingMessage(player, level, traveler, missing);
    }

    private record CollabStand(ItemStack sample, int count, ItemStack ingredient, int fuelOps) { }

    private record ChainMatch(CollabStand stand, int node) { }

    private static List<CollabStand> pendingStands(ServerLevel level, List<BlockPos> stands) {
        List<CollabStand> result = new ArrayList<>();
        for (BlockPos pos : stands) {
            if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) continue;
            ItemStack fuelItem = stand.getItem(4).copy();
            if (!fuelItem.isEmpty() && !fuelItem.is(Items.BLAZE_POWDER)) continue;
            boolean valid = true;
            ItemStack sample = ItemStack.EMPTY;
            int count = 0;
            for (int slot = 0; slot < 3; slot++) {
                ItemStack potion = stand.getItem(slot);
                if (potion.isEmpty()) continue;
                if (!(potion.is(Items.POTION) || potion.is(Items.SPLASH_POTION) || potion.is(Items.LINGERING_POTION))
                        || potionId(potion) == null) {
                    valid = false;
                    break;
                }
                if (sample.isEmpty()) sample = potion.copyWithCount(1);
                else if (!ItemStack.isSameItemSameComponents(sample, potion)) {
                    valid = false;
                    break;
                }
                count += potion.getCount();
            }
            if (!valid || sample.isEmpty()) continue;
            int fuelOps = Math.max(0, stand.saveCustomOnly(level.registryAccess()).getInt("Fuel"))
                    + (fuelItem.is(Items.BLAZE_POWDER) ? fuelItem.getCount() * 20 : 0);
            result.add(new CollabStand(sample, count, stand.getItem(3).copy(), fuelOps));
        }
        return result;
    }

    /** 按当前订单/战斗清单、酿造台上在制进度与实际已有材料计算缺口，供订单保存与工作中断时在聊天栏提醒玩家。 */
    public static List<ItemStack> missingMaterialsFor(ServerLevel level, TravelerEntity traveler,
            TravelerWorksiteSettings.Alchemy alchemy, List<BlockPos> inputs, @Nullable BlockPos storage) {
        Map<Item, Integer> required = new LinkedHashMap<>();
        Container storageBox = storage != null && level.getBlockEntity(storage) instanceof Container c ? c : null;
        List<CollabStand> stands = pendingStands(level, alchemy.stands());
        int totalOps = 0;
        for (TravelerWorksiteSettings.PotionRule rule : alchemy.potions()) {
            if (!traveler.getProgression().isAlchemyPotionUnlocked(rule.potion())) continue;
            ItemStack target = TravelerWorksiteSettings.splashPotionStack(rule.potion());
            if (target.isEmpty()) continue;
            BrewChain chain = chainFor(level, target);
            if (chain == null) continue;
            int existing = 0;
            for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
                ItemStack stack = traveler.getSupplies().getItem(slot);
                if (stack.is(Items.SPLASH_POTION) && matchesPotionSeries(stack, rule.potion())) existing += stack.getCount();
            }
            totalOps += addGoalRequirement(required, chain, rule.target(), existing, stands);
        }
        for (TravelerWorksiteSettings.PotionOrder order : alchemy.orders()) {
            Holder<Potion> holder = potionHolder(order.potion());
            if (holder == null) continue;
            ItemStack target = PotionContents.createItemStack(order.form().item, holder);
            BrewChain chain = chainFor(level, target);
            if (chain == null) continue;
            int existing = 0;
            if (storageBox != null) {
                for (int slot = 0; slot < storageBox.getContainerSize(); slot++) {
                    ItemStack stack = storageBox.getItem(slot);
                    if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, target)) existing += stack.getCount();
                }
            }
            totalOps += addGoalRequirement(required, chain, order.target(), existing, stands);
        }
        if (required.isEmpty() && totalOps <= 0) return List.of();
        Map<Item, Integer> available = new HashMap<>();
        int waterBottles = 0;
        LinkedHashSet<BlockPos> boxes = new LinkedHashSet<>(inputs);
        if (storage != null) boxes.add(storage);
        for (BlockPos pos : boxes) {
            if (!(level.getBlockEntity(pos) instanceof Container container)) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.isEmpty()) continue;
                available.merge(stack.getItem(), stack.getCount(), Integer::sum);
                if (stack.is(Items.POTION) && WATER_ID.equals(potionId(stack))) waterBottles += stack.getCount();
            }
        }
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack stack = traveler.getSupplies().getItem(slot);
            if (stack.isEmpty()) continue;
            available.merge(stack.getItem(), stack.getCount(), Integer::sum);
            if (stack.is(Items.POTION) && WATER_ID.equals(potionId(stack))) waterBottles += stack.getCount();
        }
        int standFuelOps = 0;
        for (CollabStand stand : stands) {
            if (!stand.ingredient().isEmpty()) {
                available.merge(stand.ingredient().getItem(), stand.ingredient().getCount(), Integer::sum);
            }
            standFuelOps += stand.fuelOps();
        }
        List<ItemStack> missing = new ArrayList<>();
        for (Map.Entry<Item, Integer> entry : required.entrySet()) {
            Item item = entry.getKey();
            if (item == Items.BLAZE_POWDER) continue;
            int have = available.getOrDefault(item, 0);
            if (item == Items.GLASS_BOTTLE) {
                have += available.getOrDefault(Items.GLASS, 0) + waterBottles;
            }
            int shortfall = entry.getValue() - have;
            if (shortfall > 0) missing.add(new ItemStack(item, shortfall));
        }
        int blazeNeed = required.getOrDefault(Items.BLAZE_POWDER, 0);
        int blazeHave = available.getOrDefault(Items.BLAZE_POWDER, 0);
        int ingredientBlazeShort = Math.max(0, blazeNeed - blazeHave);
        int blazeLeft = Math.max(0, blazeHave - blazeNeed);
        int availableOps = standFuelOps + blazeLeft * 20;
        int fuelShort = totalOps > availableOps ? (totalOps - availableOps + 19) / 20 : 0;
        int blazeShort = ingredientBlazeShort + fuelShort;
        if (blazeShort > 0) missing.add(new ItemStack(Items.BLAZE_POWDER, blazeShort));
        return missing;
    }

    private static int addGoalRequirement(Map<Item, Integer> required, BrewChain chain, int target, int existing,
            List<CollabStand> stands) {
        List<ChainMatch> matched = new ArrayList<>();
        int inFlight = 0;
        for (CollabStand stand : stands) {
            int node = -1;
            for (int k = 0; k < chain.nodes().size(); k++) {
                if (ItemStack.isSameItemSameComponents(stand.sample(), chain.nodes().get(k))) {
                    node = k;
                    break;
                }
            }
            if (node >= 0) {
                inFlight += stand.count();
                matched.add(new ChainMatch(stand, node));
            }
        }
        int fresh = Math.max(0, target - existing - inFlight);
        int asked = Math.min(fresh, MAX_BATCH);
        int freshBatches = (asked + MAX_BATCH - 1) / MAX_BATCH;
        if (asked > 0) required.merge(Items.GLASS_BOTTLE, asked, Integer::sum);
        int ops = 0;
        for (int stepIndex = 0; stepIndex < chain.steps().size(); stepIndex++) {
            int batches = freshBatches;
            for (ChainMatch match : matched) {
                if (match.node() <= stepIndex) batches++;
            }
            if (batches <= 0) continue;
            required.merge(chain.steps().get(stepIndex).ingredient(), batches, Integer::sum);
            ops += batches;
        }
        return ops;
    }

    public static String describeMissing(List<ItemStack> missing) {
        StringBuilder builder = new StringBuilder();
        for (ItemStack stack : missing) {
            if (stack.isEmpty()) continue;
            if (!builder.isEmpty()) builder.append("、");
            builder.append(stack.getHoverName().getString()).append(" ×").append(stack.getCount());
        }
        return builder.toString();
    }

    public static String missingSignature(List<ItemStack> missing) {
        StringBuilder builder = new StringBuilder();
        for (ItemStack stack : missing) {
            if (stack.isEmpty()) continue;
            if (!builder.isEmpty()) builder.append(',');
            builder.append(BuiltInRegistries.ITEM.getKey(stack.getItem())).append(':').append(stack.getCount());
        }
        return builder.toString();
    }

    public void interrupt() {
        if (traveler.level() instanceof ServerLevel && lease != null) tasks().release(traveler);
        lease = null;
        plan = null;
        queued = false;
        actionTicks = 0;
        scanTicks = 0;
        generation++;
    }

    public void skipBlockedReturn(@Nullable BlockPos box) {
        if (box == null || settings == null) return;
        List<BlockPos> boxes = returnBoxes();
        int index = boxes.indexOf(box);
        if (index >= 0) returnCursor = (index + 1) % boxes.size();
    }

    public void tick(BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        if (!(traveler.level() instanceof ServerLevel level)) return;
        if (missingReportCooldown > 0) missingReportCooldown--;
        var view = TravelerWorksites.view(traveler);
        if (view == null) {
            interrupt();
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        boolean invalid = !view.error().isEmpty();
        if (invalid || settings != null && !settings.equals(view.settings())) interrupt();
        settings = view.settings();
        storage = view.storage();
        if (!invalid && plan != null) lastMissingSignature = "";
        if (!invalid && plan == null) pickupCollaborativeGlass(level);
        if (!invalid && plan != null && (lease == null || !tasks().owns(traveler, lease) || !deviceMatches(level, plan))) {
            interrupt();
            wait.accept(Status.ALCHEMIST_RECHECK);
            return;
        }
        // 玩家订单成品与超出战斗清单目标的喷溅药水（搬运位可回箱部分）及时存入炼金箱（储存箱）。
        if (!invalid && plan == null && inventory.hasCargo()) {
            if (storage == null) {
                wait.accept(Status.STORAGE_MISSING);
                return;
            }
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            if (!approach.test(storage, Status.ALCHEMIST_DEPOSITING)) return;
            var result = inventory.serviceStorage(storage);
            wait.accept(result == TravelerWorkInventory.StorageResult.READY ? Status.WAITING
                    : result == TravelerWorkInventory.StorageResult.FULL ? Status.ALCHEMIST_STORAGE_FULL
                    : Status.STORAGE_MISSING);
            if (result != TravelerWorkInventory.StorageResult.READY) {
                idle = result == TravelerWorkInventory.StorageResult.FULL
                        ? Status.ALCHEMIST_STORAGE_FULL : Status.STORAGE_MISSING;
                scanTicks = 100;
            }
            return;
        }
        if (invalid) {
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        if (plan == null) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            if (!select(level)) {
                if (isMissingMaterialStatus(idle)) reportMissing(level);
                if (inventory.hasKitchen()) {
                    returnItems(approach, wait);
                    return;
                }
                scanTicks = 20;
                wait.accept(idle);
                return;
            }
            scanTicks = 0;
        }
        Plan current = plan;
        if (current == null) return;
        List<ItemStack> needed = missing(current.consumed());
        if (!needed.isEmpty()) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(Status.ALCHEMIST_TAKING);
                return;
            }
            ItemStack need = needed.getFirst();
            Source source = findSource(need);
            if (source == null) {
                Status reason = blockedStatus(current, need);
                reportMissing(level);
                interrupt();
                idle = reason;
                scanTicks = inventory.hasKitchen() ? 0 : 20;
                wait.accept(idle);
                return;
            }
            int amount = Math.min(need.getCount(), source.stack().getCount());
            if (!inventory.canFit(List.of(need.copyWithCount(amount)))) {
                interrupt();
                idle = Status.CARRY_FULL;
                scanTicks = 20;
                wait.accept(idle);
                return;
            }
            if (!approach.test(source.pos(), Status.ALCHEMIST_TAKING)) return;
            if (!inventory.takeKitchen(source.pos(), source.slot(), source.stack(), amount)) {
                interrupt();
                wait.accept(Status.ALCHEMIST_RECHECK);
            } else {
                scanTicks = 4;
                wait.accept(Status.ALCHEMIST_TAKING);
            }
            return;
        }
        List<ItemStack> produced = new ArrayList<>(current.products());
        produced.addAll(current.remainders());
        if (current.kind() != Kind.HARVEST && !produced.isEmpty()
                && !inventory.canFinishKitchen(current.consumed(), produced)) {
            interrupt();
            idle = Status.CARRY_FULL;
            scanTicks = 20;
            wait.accept(idle);
            return;
        }
        Status working = workingStatus(current);
        if (!approach.test(current.device(), working)) return;
        traveler.getLookControl().setLookAt(Vec3.atCenterOf(current.device()));
        if (queued && !TravelerWorkScheduler.hasInteraction(traveler)) queued = false;
        wait.accept(working);
        if (queued) return;
        ++actionTicks;
        if (actionTicks % 10 == 0) traveler.swing(InteractionHand.MAIN_HAND);
        if (actionTicks < ACTION_TICKS) return;
        queued = true;
        int expected = generation;
        Plan expectedPlan = current;
        TravelerWorkScheduler.interact(traveler, () -> {
            if (generation != expected) return;
            queued = false;
            if (!eligible() || plan != expectedPlan || lease == null || !tasks().owns(traveler, lease)
                    || !approach.test(expectedPlan.device(), workingStatus(expectedPlan))) return;
            Status result = perform(expectedPlan);
            interrupt();
            idle = result;
            scanTicks = result == Status.ALCHEMIST_RECHECK || result == Status.CARRY_FULL ? 20 : 0;
            wait.accept(result);
        });
    }

    private boolean eligible() {
        return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && !traveler.isSleeping()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && traveler.getProgression().getProfession() == TravelerProgression.Profession.ALCHEMIST
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && Math.floorMod(traveler.level().getDayTime(), 24000L) < 12000L
                && TravelerWorksites.canWork(traveler)
                && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox());
    }

    private List<Goal> buildGoals(ServerLevel level, TravelerWorksiteSettings.Alchemy alchemy) {
        List<Goal> goals = new ArrayList<>();
        for (TravelerWorksiteSettings.PotionRule rule : alchemy.potions()) {
            if (!traveler.getProgression().isAlchemyPotionUnlocked(rule.potion())) continue;
            ItemStack target = TravelerWorksiteSettings.splashPotionStack(rule.potion());
            if (target.isEmpty()) continue;
            BrewChain chain = chainFor(level, target);
            if (chain == null) continue;
            goals.add(new Goal(false, target, chain, rule.target(), carriedSplash(rule.potion()), -1, 0));
        }
        List<TravelerWorksiteSettings.PotionOrder> orders = alchemy.orders();
        for (int i = 0; i < orders.size(); i++) {
            TravelerWorksiteSettings.PotionOrder order = orders.get(i);
            Holder<Potion> holder = potionHolder(order.potion());
            if (holder == null) continue;
            ItemStack target = PotionContents.createItemStack(order.form().item, holder);
            BrewChain chain = chainFor(level, target);
            if (chain == null) continue;
            int stock = storageCount(target);
            int rewardBottles = Math.max(0, order.target() - stock);
            goals.add(new Goal(true, target, chain, order.target(), stock, i, rewardBottles));
        }
        return goals;
    }

    /** 完成的玩家订单自动从工作区清单移除，避免同一订单占位后无法再次下单。 */
    private boolean clearCompletedOrders(ServerLevel level, List<Goal> goals) {
        List<Integer> done = new ArrayList<>();
        int rewardBottles = 0;
        for (Goal goal : goals) {
            if (goal.order && goal.orderIndex >= 0 && goal.stock >= goal.targetCount && goal.inFlight <= 0) {
                done.add(goal.orderIndex);
                rewardBottles += goal.orderRewardBottles;
            }
        }
        if (done.isEmpty()) return false;
        done.sort((a, b) -> Integer.compare(b, a));
        if (!TravelerWorksites.get(level).removeAlchemyOrders(traveler, done)) return false;
        if (settings != null) {
            List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(settings.alchemy().orders());
            for (int index : done) {
                if (index >= 0 && index < orders.size()) orders.remove(index);
            }
            settings = settings.withAlchemy(settings.alchemy().withOrders(orders));
        }
        if (rewardBottles > 0) {
            traveler.getProgression().awardCombatExperience(rewardBottles * ORDER_EXPERIENCE_PER_BOTTLE);
        }
        return true;
    }

    private boolean select(ServerLevel level) {
        if (settings == null) {
            idle = Status.LIFE_UNAVAILABLE;
            return false;
        }
        TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
        if (alchemy.potions().isEmpty() && alchemy.orders().isEmpty()) {
            idle = Status.ALCHEMIST_NO_LIST;
            return false;
        }
        List<Goal> goals = buildGoals(level, alchemy);
        if (goals.isEmpty()) {
            clearGlassRequest();
            idle = Status.ALCHEMIST_NO_MATERIALS;
            return false;
        }
        if (glassRequest > 0) {
            int ready = availableCount(new ItemStack(Items.GLASS_BOTTLE)) + availableCount(new ItemStack(Items.GLASS));
            if (ready >= Math.min(3, glassRequest)) clearGlassRequest();
        }
        Map<BlockPos, StandState> states = new LinkedHashMap<>();
        boolean anyBrewing = false;
        for (BlockPos pos : alchemy.stands()) {
            if (!TravelerWorksites.contains(traveler, pos)) continue;
            if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) continue;
            StandState state = readStand(level, pos);
            if (state == null) continue;
            states.put(pos, state);
            if (state.brewTime() > 0) {
                anyBrewing = true;
                adjustBrewTime(level, stand, state.brewTime());
            }
        }
        for (Goal goal : goals) {
            int inFlight = 0;
            for (StandState state : states.values()) {
                if (state.info().valid() && !state.info().sample().isEmpty()
                        && onChain(goal.chain, state.info().sample())) {
                    inFlight += state.info().count();
                }
            }
            goal.inFlight = inFlight;
        }
        if (clearCompletedOrders(level, goals)) {
            idle = Status.ALCHEMIST_RECHECK;
            return false;
        }
        // 战斗清单补货：优先从储存箱（炼金箱）取回缺失的喷溅药水，不足再酿造。
        if (storage != null) {
            for (Goal goal : goals) {
                if (goal.order || goal.stock >= goal.targetCount) continue;
                Source source = findStorageStack(storage, goal.target);
                if (source == null) continue;
                int amount = Math.min(goal.targetCount - goal.stock, source.stack().getCount());
                if (amount < 1) continue;
                TravelerWorkTasks.Target claimed = tasks().claimAt(traveler, storage, KIND);
                if (claimed == null) {
                    idle = Status.ALCHEMIST_RECHECK;
                    return false;
                }
                lease = claimed;
                plan = Plan.withdraw(storage, source.slot(), source.stack().copyWithCount(1), amount);
                return true;
            }
        }
        Status blocked = null;
        int standCount = alchemy.stands().size();
        Plan best = null;
        int bestPriority = Integer.MAX_VALUE;
        int bestStand = -1;
        int waterWant = 0;
        int start = standCount == 0 ? 0 : Math.floorMod(standCursor, standCount);
        for (int i = 0; i < standCount; i++) {
            int index = (start + i) % standCount;
            BlockPos pos = alchemy.stands().get(index);
            StandState state = states.get(pos);
            if (state == null || state.brewTime() > 0 || !state.ingredient().isEmpty() || !state.info().valid()) continue;
            boolean fuel = state.fuel() <= 0 && state.fuelStack().isEmpty();
            ItemStack sample = state.info().sample();
            Plan candidate = null;
            int priority = Integer.MAX_VALUE;
            if (sample.isEmpty()) {
                Goal chosen = null;
                int need = 0;
                for (Goal goal : goals) {
                    int remaining = goal.remaining();
                    if (remaining > 0) {
                        chosen = goal;
                        need = remaining;
                        break;
                    }
                }
                if (chosen != null) {
                    int batch = Math.min(MAX_BATCH, need);
                    if (chosen.chain.steps().isEmpty()) {
                        int bottles = availableCount(waterBottle(1));
                        if (bottles >= batch) {
                            candidate = Plan.start(pos, batch, ItemStack.EMPTY, chosen.target, fuel);
                            priority = 2;
                        } else {
                            waterWant = Math.max(waterWant, batch - bottles);
                        }
                    } else {
                        RecipeStep first = chosen.chain.steps().getFirst();
                        ItemStack ingredient = new ItemStack(first.ingredient());
                        if (ingredient.is(Items.NETHER_WART) && !canSpendWart(1)) {
                            if (blocked == null) blocked = Status.ALCHEMIST_NO_SEEDS;
                        } else {
                            int bottles = availableCount(waterBottle(1));
                            if (bottles >= batch) {
                                candidate = Plan.start(pos, batch, ingredient, first.output(), fuel);
                                priority = 2;
                            } else {
                                waterWant = Math.max(waterWant, batch - bottles);
                            }
                        }
                    }
                }
            } else if (matchesAnyTarget(goals, sample)) {
                candidate = Plan.collect(pos, state.potions(), true);
                priority = 0;
            } else {
                RecipeStep step = null;
                for (Goal goal : goals) {
                    if (goal.needWithout(state.info().count()) <= 0) continue;
                    RecipeStep found = stepFrom(goal.chain, sample);
                    if (found != null) {
                        step = found;
                        break;
                    }
                }
                if (step != null) {
                    candidate = Plan.advance(pos, sample, new ItemStack(step.ingredient()), step.output(), fuel);
                    priority = 1;
                } else {
                    candidate = Plan.collect(pos, state.potions(), false);
                    priority = 0;
                }
            }
            if (candidate != null && priority < bestPriority) {
                best = candidate;
                bestPriority = priority;
                bestStand = index;
                if (priority == 0) break;
            }
        }
        if (best != null) {
            TravelerWorkTasks.Target claimed = tasks().claimAt(traveler, best.device(), KIND);
            if (claimed == null) {
                idle = Status.ALCHEMIST_RECHECK;
                return false;
            }
            lease = claimed;
            plan = best;
            standCursor = (bestStand + 1) % Math.max(1, standCount);
            return true;
        }
        if (waterWant > 0) {
            pendingBlocked = null;
            Plan fill = selectWaterPlan(level, alchemy, waterWant);
            if (fill != null) {
                TravelerWorkTasks.Target claimed = tasks().claimAt(traveler, fill.device(), KIND);
                if (claimed == null) {
                    idle = Status.ALCHEMIST_RECHECK;
                    return false;
                }
                lease = claimed;
                plan = fill;
                return true;
            }
            if (blocked == null) blocked = pendingBlocked;
        }
        boolean anyNeed = goals.stream().anyMatch(goal -> goal.remaining() > 0);
        boolean wartNeed = goals.stream().anyMatch(goal -> goal.remaining() > 0 && needsWart(goal.chain));
        if (wartNeed && !alchemy.plots().isEmpty()) {
            int plotCount = alchemy.plots().size();
            int plotStart = Math.floorMod(plotCursor, plotCount);
            Plan harvest = null;
            int harvestIndex = -1;
            Plan plant = null;
            int plantIndex = -1;
            for (int i = 0; i < plotCount; i++) {
                int index = (plotStart + i) % plotCount;
                BlockPos pos = alchemy.plots().get(index);
                if (!TravelerWorksites.contains(traveler, pos)) continue;
                if (!level.getBlockState(pos).is(Blocks.SOUL_SAND)) continue;
                BlockPos cropPos = pos.above();
                BlockState crop = level.getBlockState(cropPos);
                if (crop.getBlock() instanceof NetherWartBlock) {
                    if (crop.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE && harvest == null) {
                        harvest = Plan.harvest(pos);
                        harvestIndex = index;
                    }
                } else if (crop.isAir() && harvest == null && plant == null) {
                    if (Blocks.NETHER_WART.defaultBlockState().canSurvive(level, cropPos)) {
                        plant = Plan.plant(pos);
                        plantIndex = index;
                    }
                }
            }
            if (harvest != null) {
                TravelerWorkTasks.Target claimed = tasks().claimAt(traveler, harvest.device(), KIND);
                if (claimed == null) {
                    idle = Status.ALCHEMIST_RECHECK;
                    return false;
                }
                lease = claimed;
                plan = harvest;
                plotCursor = (harvestIndex + 1) % plotCount;
                return true;
            }
            if (plant != null) {
                if (!canSpendWart(1)) {
                    if (blocked == null) blocked = Status.ALCHEMIST_NO_SEEDS;
                } else {
                    TravelerWorkTasks.Target claimed = tasks().claimAt(traveler, plant.device(), KIND);
                    if (claimed == null) {
                        idle = Status.ALCHEMIST_RECHECK;
                        return false;
                    }
                    lease = claimed;
                    plan = plant;
                    plotCursor = (plantIndex + 1) % plotCount;
                    return true;
                }
            }
        }
        if (blocked != null) {
            idle = blocked;
            return false;
        }
        if (!anyNeed) {
            clearGlassRequest();
            idle = anyBrewing ? Status.ALCHEMIST_BREW_WAITING : Status.ALCHEMIST_IDLE;
            return false;
        }
        if (alchemy.stands().isEmpty()) {
            idle = Status.ALCHEMIST_NO_STANDS;
            return false;
        }
        idle = anyBrewing ? Status.ALCHEMIST_BREW_WAITING : Status.ALCHEMIST_RECHECK;
        return false;
    }

    private static boolean matchesAnyTarget(List<Goal> goals, ItemStack sample) {
        for (Goal goal : goals) {
            if (ItemStack.isSameItemSameComponents(goal.target, sample)) return true;
        }
        return false;
    }

    private static boolean onChain(BrewChain chain, ItemStack sample) {
        for (ItemStack node : chain.nodes()) {
            if (ItemStack.isSameItemSameComponents(node, sample)) return true;
        }
        return false;
    }

    @Nullable
    private static RecipeStep stepFrom(BrewChain chain, ItemStack sample) {
        for (RecipeStep step : chain.steps()) {
            if (ItemStack.isSameItemSameComponents(step.input(), sample)) return step;
        }
        return null;
    }

    private static boolean needsWart(BrewChain chain) {
        for (RecipeStep step : chain.steps()) {
            if (step.ingredient() == Items.NETHER_WART) return true;
        }
        return false;
    }

    /** 该成品是否可由炼金工坊从水瓶出发的原版酿造链酿出（供玩家订单搜索与校验使用）。 */
    public static boolean isBrewable(ServerLevel level, ItemStack target) {
        return target != null && !target.isEmpty() && chainFor(level, target) != null;
    }

    @Nullable
    private static BrewChain chainFor(ServerLevel level, ItemStack target) {
        ResourceLocation id = potionId(target);
        if (id == null) return null;
        String key = BuiltInRegistries.ITEM.getKey(target.getItem()) + "|" + id;
        return CHAIN_CACHE.computeIfAbsent(key, ignored -> computeChain(level, target)).orElse(null);
    }

    private static Optional<BrewChain> computeChain(ServerLevel level, ItemStack target) {
        var brewing = level.potionBrewing();
        ItemStack start = waterBottle(1);
        ResourceLocation targetId = potionId(target);
        if (targetId == null) return Optional.empty();
        String startKey = BuiltInRegistries.ITEM.getKey(start.getItem()) + "|" + WATER_ID;
        String targetKey = BuiltInRegistries.ITEM.getKey(target.getItem()) + "|" + targetId;
        if (startKey.equals(targetKey)) {
            return Optional.of(new BrewChain(target.copyWithCount(1), List.of(), List.of(start.copyWithCount(1))));
        }
        Map<String, Back> back = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        Map<String, ItemStack> stacks = new HashMap<>();
        stacks.put(startKey, start.copyWithCount(1));
        back.put(startKey, new Back(null, null, start.copyWithCount(1), 0));
        queue.add(startKey);
        while (!queue.isEmpty()) {
            String key = queue.removeFirst();
            Back node = back.get(key);
            if (node.depth() >= MAX_CHAIN) continue;
            ItemStack current = node.stack();
            for (Item ingredient : BREW_INGREDIENTS) {
                ItemStack ingredientStack = new ItemStack(ingredient);
                if (!brewing.isIngredient(ingredientStack) || !brewing.hasMix(current, ingredientStack)) continue;
                ItemStack out = brewing.mix(ingredientStack.copyWithCount(1), current.copyWithCount(1));
                if (out.isEmpty() || potionId(out) == null) continue;
                if (!(out.is(Items.POTION) || out.is(Items.SPLASH_POTION) || out.is(Items.LINGERING_POTION))) continue;
                String nextKey = BuiltInRegistries.ITEM.getKey(out.getItem()) + "|" + potionId(out);
                if (back.containsKey(nextKey)) continue;
                ItemStack nextStack = out.copyWithCount(1);
                back.put(nextKey, new Back(key, ingredient, nextStack, node.depth() + 1));
                stacks.put(nextKey, nextStack);
                if (nextKey.equals(targetKey)) return Optional.of(buildChain(back, stacks, targetKey));
                queue.addLast(nextKey);
            }
        }
        return Optional.empty();
    }

    private static BrewChain buildChain(Map<String, Back> back, Map<String, ItemStack> stacks, String targetKey) {
        List<RecipeStep> reversed = new ArrayList<>();
        List<ItemStack> nodesReversed = new ArrayList<>();
        String cursor = targetKey;
        while (true) {
            Back node = back.get(cursor);
            if (node == null) break;
            nodesReversed.add(node.stack());
            if (node.prev() == null) break;
            reversed.add(new RecipeStep(stacks.get(node.prev()), node.ingredient(), node.stack()));
            cursor = node.prev();
        }
        List<RecipeStep> steps = new ArrayList<>(reversed);
        java.util.Collections.reverse(steps);
        List<ItemStack> nodes = new ArrayList<>(nodesReversed);
        java.util.Collections.reverse(nodes);
        return new BrewChain(stacks.get(targetKey), List.copyOf(steps), List.copyOf(nodes));
    }

    @Nullable
    private Source findStorageStack(BlockPos pos, ItemStack sample) {
        Container container = box(pos);
        if (container == null) return null;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sample)) {
                return new Source(pos, slot, stack.copy());
            }
        }
        return null;
    }

    @Nullable
    private Plan selectWaterPlan(ServerLevel level, TravelerWorksiteSettings.Alchemy alchemy, int wanted) {
        int yield = Math.max(1, traveler.getProgression().alchemyBottlingYield());
        int need = Math.min(yield, wanted);
        int bottles = availableCount(new ItemStack(Items.GLASS_BOTTLE));
        if (bottles > 0) {
            List<BlockPos> waters = alchemy.waters();
            int count = waters.size();
            int start = count == 0 ? 0 : Math.floorMod(waterCursor, count);
            for (int i = 0; i < count; i++) {
                int index = (start + i) % count;
                BlockPos pos = waters.get(index);
                if (!TravelerWorksites.contains(traveler, pos)) continue;
                BlockState state = level.getBlockState(pos);
                if (!TravelerWorksiteSettings.isAlchemyWaterSource(state)) continue;
                int capacity = state.is(Blocks.WATER_CAULDRON) ? state.getValue(LayeredCauldronBlock.LEVEL) : need;
                int n = Math.min(Math.min(need, capacity), bottles);
                if (n < 1) continue;
                waterCursor = (index + 1) % count;
                return Plan.fill(pos, n);
            }
            pendingBlocked = Status.ALCHEMIST_NO_WATER;
            return null;
        }
        if (availableCount(new ItemStack(Items.GLASS)) < 3) {
            int glass = availableCount(new ItemStack(Items.GLASS));
            int missingGlass = Math.max(1, need - glass);
            requestGlass(Math.max(3, ((missingGlass + 2) / 3) * 3));
            pendingBlocked = Status.ALCHEMIST_WAIT_GLASS;
            return null;
        }
        ItemStack result = glassBottleResult(level);
        if (result.isEmpty()) {
            pendingBlocked = Status.ALCHEMIST_NO_BOTTLES;
            return null;
        }
        List<BlockPos> tables = alchemy.tables();
        int count = tables.size();
        int start = count == 0 ? 0 : Math.floorMod(tableCursor, count);
        for (int i = 0; i < count; i++) {
            int index = (start + i) % count;
            BlockPos pos = tables.get(index);
            if (!TravelerWorksites.contains(traveler, pos)) continue;
            if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) continue;
            tableCursor = (index + 1) % count;
            return Plan.craft(pos, result);
        }
        pendingBlocked = Status.ALCHEMIST_NO_TABLE;
        return null;
    }

    private void returnItems(BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        if (scanTicks > 0) {
            scanTicks--;
            wait.accept(Status.ALCHEMIST_RETURNING);
            return;
        }
        List<BlockPos> boxes = returnBoxes();
        if (boxes.isEmpty()) {
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        BlockPos box = boxes.get(Math.floorMod(returnCursor, boxes.size()));
        if (!approach.test(box, Status.ALCHEMIST_RETURNING)) return;
        var result = inventory.returnKitchen(box);
        wait.accept(Status.ALCHEMIST_RETURNING);
        if (result == TravelerWorkInventory.StorageResult.READY) {
            returnCursor = 0;
        } else if (++returnCursor >= boxes.size()) {
            returnCursor = 0;
            scanTicks = 100;
            idle = result == TravelerWorkInventory.StorageResult.FULL
                    ? Status.ALCHEMIST_STORAGE_FULL : Status.STORAGE_MISSING;
            wait.accept(idle);
        }
    }

    private boolean deviceMatches(ServerLevel level, Plan current) {
        if (settings == null) return false;
        BlockPos pos = current.device();
        if (!TravelerWorksites.contains(traveler, pos)) return false;
        TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
        return switch (current.kind()) {
            case PLANT, HARVEST -> alchemy.plots().contains(pos) && level.getBlockState(pos).is(Blocks.SOUL_SAND);
            case FILL -> alchemy.waters().contains(pos)
                    && TravelerWorksiteSettings.isAlchemyWaterSource(level.getBlockState(pos));
            case CRAFT_BOTTLES -> alchemy.tables().contains(pos) && level.getBlockState(pos).is(Blocks.CRAFTING_TABLE);
            case STAND_START, STAND_ADVANCE, STAND_COLLECT -> alchemy.stands().contains(pos)
                    && level.getBlockState(pos).getBlock() instanceof BrewingStandBlock
                    && level.getBlockEntity(pos) instanceof BrewingStandBlockEntity;
            case WITHDRAW -> storage != null && pos.equals(storage) && level.getBlockEntity(pos) instanceof Container;
        };
    }

    private static Status workingStatus(Plan current) {
        return switch (current.kind()) {
            case PLANT -> Status.ALCHEMIST_PLANTING;
            case HARVEST -> Status.ALCHEMIST_HARVESTING;
            case FILL -> Status.ALCHEMIST_FILLING;
            case CRAFT_BOTTLES -> Status.ALCHEMIST_CRAFTING;
            case STAND_START, STAND_ADVANCE -> Status.ALCHEMIST_LOADING;
            case STAND_COLLECT -> Status.ALCHEMIST_COLLECTING;
            case WITHDRAW -> Status.ALCHEMIST_TAKING;
        };
    }

    private Status blockedStatus(Plan current, ItemStack needed) {
        if (needed.is(Items.NETHER_WART)) return Status.ALCHEMIST_NO_SEEDS;
        if (needed.is(Items.GLASS_BOTTLE) && glassRequest > 0) return Status.ALCHEMIST_WAIT_GLASS;
        if (needed.is(Items.GLASS_BOTTLE) || needed.is(Items.GLASS)) return Status.ALCHEMIST_NO_BOTTLES;
        if (needed.is(Items.POTION) && WATER_ID.equals(potionId(needed))) return Status.ALCHEMIST_NO_WATER;
        if (needed.is(Items.BLAZE_POWDER) && current.fuel() && !current.ingredient().is(Items.BLAZE_POWDER)) {
            return Status.ALCHEMIST_NO_FUEL;
        }
        return Status.ALCHEMIST_NO_MATERIALS;
    }

    @Nullable
    private StandState readStand(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) return null;
        ItemStack fuelStack = stand.getItem(4).copy();
        if (!fuelStack.isEmpty() && !fuelStack.is(Items.BLAZE_POWDER)) return null;
        CompoundTag tag = stand.saveCustomOnly(level.registryAccess());
        int brewTime = tag.getInt("BrewTime");
        int fuel = tag.getInt("Fuel");
        List<ItemStack> potions = List.of(stand.getItem(0).copy(), stand.getItem(1).copy(), stand.getItem(2).copy());
        boolean valid = true;
        ItemStack sample = ItemStack.EMPTY;
        int count = 0;
        for (ItemStack potion : potions) {
            if (potion.isEmpty()) continue;
            if (!(potion.is(Items.POTION) || potion.is(Items.SPLASH_POTION) || potion.is(Items.LINGERING_POTION))
                    || potionId(potion) == null) {
                valid = false;
                break;
            }
            if (sample.isEmpty()) sample = potion.copyWithCount(1);
            else if (!ItemStack.isSameItemSameComponents(sample, potion)) {
                valid = false;
                break;
            }
            count += potion.getCount();
        }
        if (!valid) {
            sample = ItemStack.EMPTY;
            count = 0;
        }
        return new StandState(brewTime, fuel, stand.getItem(3).copy(), fuelStack, potions,
                new PotInfo(valid, sample, count));
    }

    /** 10 级酿造效率：酿造中把剩余 BrewTime 压到 400×倍率（320）。 */
    private void adjustBrewTime(ServerLevel level, BrewingStandBlockEntity stand, int brewTime) {
        double multiplier = traveler.getProgression().alchemyBrewTimeMultiplier();
        if (multiplier >= 1.0) return;
        int target = Math.max(1, (int)Math.round(BREW_BASE_TICKS * multiplier));
        if (brewTime <= target) return;
        CompoundTag tag = stand.saveCustomOnly(level.registryAccess());
        tag.putShort("BrewTime", (short)target);
        stand.loadCustomOnly(tag, level.registryAccess());
        stand.setChanged();
    }

    @Nullable
    public static ResourceLocation potionId(ItemStack stack) {
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) return null;
        return contents.potion().map(holder -> BuiltInRegistries.POTION.getKey(holder.value())).orElse(null);
    }

    /** 判断药水是否属于指定战斗/订单系列，兼容原版的 long_ / strong_ 强化变体。 */
    public static boolean matchesPotionSeries(ItemStack stack, ResourceLocation series) {
        ResourceLocation potion = potionId(stack);
        if (potion == null || series == null) return false;
        if (series.equals(potion)) return true;
        if (!series.getNamespace().equals(potion.getNamespace())) return false;
        String path = potion.getPath();
        return path.equals("long_" + series.getPath()) || path.equals("strong_" + series.getPath());
    }

    /** 把喷溅药水（含长效/强化变体）归一化为五大系列 ID；不属于任何系列时返回 null。 */
    @Nullable
    public static ResourceLocation basePotionSeries(ItemStack stack) {
        for (ResourceLocation series : com.traveler.entity.TravelerProgression.ALCHEMY_POTION_SERIES) {
            if (matchesPotionSeries(stack, series)) return series;
        }
        return null;
    }

    @Nullable
    private static Holder<Potion> potionHolder(ResourceLocation potion) {
        return BuiltInRegistries.POTION.getHolder(ResourceKey.create(Registries.POTION, potion)).orElse(null);
    }

    private static ItemStack waterBottle(int count) {
        return PotionContents.createItemStack(Items.POTION, Potions.WATER).copyWithCount(Math.max(1, count));
    }

    private static List<ItemStack> mergeAll(List<ItemStack> stacks) {
        List<ItemStack> merged = new ArrayList<>();
        for (ItemStack stack : stacks) {
            if (stack.isEmpty()) continue;
            boolean combined = false;
            for (ItemStack existing : merged) {
                if (ItemStack.isSameItemSameComponents(existing, stack)) {
                    existing.grow(stack.getCount());
                    combined = true;
                    break;
                }
            }
            if (!combined) merged.add(stack.copy());
        }
        return merged;
    }

    private static ItemStack glassBottleResult(ServerLevel level) {
        ItemStack glass = new ItemStack(Items.GLASS);
        ItemStack empty = ItemStack.EMPTY;
        CraftingInput input = CraftingInput.of(3, 2,
                List.of(glass, empty, glass.copy(), empty, glass.copy(), empty));
        var optional = level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING, input, level);
        if (optional.isEmpty()) return ItemStack.EMPTY;
        RecipeHolder<CraftingRecipe> holder = optional.get();
        ItemStack result = holder.value().assemble(input, level.registryAccess());
        return result.is(Items.GLASS_BOTTLE) ? result : ItemStack.EMPTY;
    }

    @Nullable
    private Container box(BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level)) return null;
        return TravelerWorkInventory.containerAt(level, pos, point -> TravelerWorksites.contains(traveler, point));
    }

    /** 原料来源仅限材料箱（inputs）：下界疣、玻璃瓶、玻璃、烈焰粉与各种酿造原料都放在材料箱；炼金箱（储存箱）只存成品药水。 */
    private List<BlockPos> boxes() {
        if (settings == null) return List.of();
        return new ArrayList<>(new LinkedHashSet<>(settings.inputs()));
    }

    private List<BlockPos> returnBoxes() {
        if (settings == null) return List.of();
        List<BlockPos> boxes = new ArrayList<>(new LinkedHashSet<>(settings.inputs()));
        if (storage != null && !boxes.contains(storage)) boxes.add(storage);
        return boxes;
    }

    private List<Source> boxSources() {
        List<Source> sources = new ArrayList<>();
        for (BlockPos pos : boxes()) {
            Container container = box(pos);
            if (container == null) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (!stack.isEmpty()) sources.add(new Source(pos, slot, stack.copy()));
            }
        }
        return sources;
    }

    @Nullable
    private Source findSource(ItemStack needed) {
        for (BlockPos pos : boxes()) {
            Container container = box(pos);
            if (container == null) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, needed)) {
                    return new Source(pos, slot, stack.copy());
                }
            }
        }
        return null;
    }

    /** 随身厨房标记 + 材料箱内可用的同种物料总数。 */
    private int availableCount(ItemStack sample) {
        int total = 0;
        var supplies = traveler.getSupplies();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            ItemStack carried = supplies.getItem(slot);
            if (ItemStack.isSameItemSameComponents(carried, sample)) {
                total += Math.max(0, inventory.kitchenCount(slot));
            }
        }
        for (Source source : boxSources()) {
            if (ItemStack.isSameItemSameComponents(source.stack(), sample)) total += source.stack().getCount();
        }
        return total;
    }

    private List<ItemStack> missing(List<ItemStack> required) {
        List<ItemStack> remaining = new ArrayList<>();
        for (ItemStack stack : required) {
            if (stack.isEmpty()) continue;
            boolean combined = false;
            for (ItemStack existing : remaining) {
                if (ItemStack.isSameItemSameComponents(existing, stack)) {
                    existing.grow(stack.getCount());
                    combined = true;
                    break;
                }
            }
            if (!combined) remaining.add(stack.copy());
        }
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack carried = traveler.getSupplies().getItem(slot);
            int count = inventory.kitchenCount(slot);
            if (count <= 0) continue;
            for (ItemStack needed : remaining) {
                if (!ItemStack.isSameItemSameComponents(carried, needed)) continue;
                int used = Math.min(count, needed.getCount());
                needed.shrink(used);
                count -= used;
            }
        }
        return remaining.stream().filter(stack -> !stack.isEmpty()).toList();
    }

    /** 战斗清单：炼金术师随身补给中的同系列喷溅药水（含搬运位与在制标记）。 */
    private int carriedSplash(ResourceLocation series) {
        int total = 0;
        var supplies = traveler.getSupplies();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            ItemStack stack = supplies.getItem(slot);
            if (stack.is(Items.SPLASH_POTION) && matchesPotionSeries(stack, series)) total += stack.getCount();
        }
        return total;
    }

    /** 炼金箱（储存箱）中与指定成品完全一致的药水数量，用于玩家订单已达成数量。 */
    private int storageCount(ItemStack sample) {
        if (storage == null) return 0;
        Container container = box(storage);
        if (container == null) return 0;
        int total = 0;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && ItemStack.isSameItemSameComponents(stack, sample)) total += stack.getCount();
        }
        return total;
    }

    private int totalWartStock() {
        int total = 0;
        ItemStack wart = new ItemStack(Items.NETHER_WART);
        var supplies = traveler.getSupplies();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            ItemStack stack = supplies.getItem(slot);
            if (ItemStack.isSameItemSameComponents(stack, wart)) total += stack.getCount();
        }
        for (Source source : boxSources()) {
            if (ItemStack.isSameItemSameComponents(source.stack(), wart)) total += source.stack().getCount();
        }
        return total;
    }

    /** 下界疣至少保留 1 个种源：总库存扣除本次要消耗的数量后仍需 ≥ 1。 */
    private boolean canSpendWart(int amount) {
        return totalWartStock() - amount >= 1;
    }

    private Status perform(Plan current) {
        if (!(traveler.level() instanceof ServerLevel level)) return Status.ALCHEMIST_RECHECK;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty() || settings == null || !settings.equals(view.settings())
                || !deviceMatches(level, current)) {
            return Status.ALCHEMIST_RECHECK;
        }
        if (!missing(current.consumed()).isEmpty()) return Status.ALCHEMIST_RECHECK;
        return switch (current.kind()) {
            case PLANT -> performPlant(level, current);
            case HARVEST -> performHarvest(level, current);
            case FILL -> performFill(level, current);
            case CRAFT_BOTTLES -> performCraft(level, current);
            case STAND_START -> performStart(level, current);
            case STAND_ADVANCE -> performAdvance(level, current);
            case STAND_COLLECT -> performCollect(level, current);
            case WITHDRAW -> performWithdraw(level, current);
        };
    }

    private Status performPlant(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        BlockPos cropPos = pos.above();
        if (!level.getBlockState(pos).is(Blocks.SOUL_SAND)) return Status.ALCHEMIST_RECHECK;
        BlockState plant = Blocks.NETHER_WART.defaultBlockState();
        if (!level.getBlockState(cropPos).isAir() || !plant.canSurvive(level, cropPos)) return Status.ALCHEMIST_RECHECK;
        boolean done = inventory.finishKitchen(current.consumed(), List.of(), List.of(), () -> {
            if (!level.getBlockState(pos).is(Blocks.SOUL_SAND)) return false;
            if (!level.getBlockState(cropPos).isAir()) return false;
            level.setBlock(cropPos, Blocks.NETHER_WART.defaultBlockState().setValue(NetherWartBlock.AGE, 0), 3);
            level.playSound(null, cropPos, SoundEvents.NETHER_WART_PLANTED, SoundSource.BLOCKS, 1.0F, 1.0F);
            return true;
        });
        return done ? Status.ALCHEMIST_PLANTING : Status.ALCHEMIST_RECHECK;
    }

    private Status performHarvest(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        BlockPos cropPos = pos.above();
        if (!level.getBlockState(pos).is(Blocks.SOUL_SAND)) return Status.ALCHEMIST_RECHECK;
        BlockState crop = level.getBlockState(cropPos);
        if (!(crop.getBlock() instanceof NetherWartBlock) || crop.getValue(NetherWartBlock.AGE) < NetherWartBlock.MAX_AGE) {
            return Status.ALCHEMIST_RECHECK;
        }
        List<ItemStack> drops = mergeAll(net.minecraft.world.level.block.Block.getDrops(crop, level, cropPos, null));
        if (drops.isEmpty()) return Status.ALCHEMIST_RECHECK;
        if (!inventory.canFinishKitchen(List.of(), drops)) return Status.CARRY_FULL;
        boolean done = inventory.finishKitchen(List.of(), List.of(), drops, () -> {
            BlockState now = level.getBlockState(cropPos);
            if (!(now.getBlock() instanceof NetherWartBlock) || now.getValue(NetherWartBlock.AGE) < NetherWartBlock.MAX_AGE) {
                return false;
            }
            level.setBlock(cropPos, Blocks.AIR.defaultBlockState(), 3);
            level.playSound(null, cropPos, SoundEvents.NETHER_WART_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
            return true;
        });
        return done ? Status.ALCHEMIST_HARVESTING : Status.ALCHEMIST_RECHECK;
    }

    private Status performFill(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        BlockState state = level.getBlockState(pos);
        if (!TravelerWorksiteSettings.isAlchemyWaterSource(state)) return Status.ALCHEMIST_RECHECK;
        int count = current.count();
        if (count < 1) return Status.ALCHEMIST_RECHECK;
        if (state.is(Blocks.WATER_CAULDRON) && state.getValue(LayeredCauldronBlock.LEVEL) < count) {
            return Status.ALCHEMIST_RECHECK;
        }
        if (!inventory.canFinishKitchen(current.consumed(), current.remainders())) return Status.CARRY_FULL;
        boolean done = inventory.finishKitchen(current.consumed(), List.of(), current.remainders(), () -> {
            BlockState now = level.getBlockState(pos);
            if (!TravelerWorksiteSettings.isAlchemyWaterSource(now)) return false;
            if (now.is(Blocks.WATER_CAULDRON)) {
                int left = now.getValue(LayeredCauldronBlock.LEVEL) - count;
                if (left < 0) return false;
                level.setBlock(pos, left == 0 ? Blocks.CAULDRON.defaultBlockState()
                        : now.setValue(LayeredCauldronBlock.LEVEL, left), 3);
            }
            level.playSound(null, pos, SoundEvents.BOTTLE_FILL, SoundSource.BLOCKS, 1.0F, 1.0F);
            return true;
        });
        return done ? Status.ALCHEMIST_FILLING : Status.ALCHEMIST_RECHECK;
    }

    private Status performCraft(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        if (!level.getBlockState(pos).is(Blocks.CRAFTING_TABLE)) return Status.ALCHEMIST_RECHECK;
        ItemStack result = glassBottleResult(level);
        if (result.isEmpty()) return Status.ALCHEMIST_RECHECK;
        List<ItemStack> remainders = List.of(result.copy());
        if (!inventory.canFinishKitchen(current.consumed(), remainders)) return Status.CARRY_FULL;
        boolean done = inventory.finishKitchen(current.consumed(), List.of(), remainders, () -> true);
        return done ? Status.ALCHEMIST_CRAFTING : Status.ALCHEMIST_RECHECK;
    }

    private Status performWithdraw(ServerLevel level, Plan current) {
        if (storage == null) return Status.ALCHEMIST_RECHECK;
        boolean done = inventory.takePersonalFromStorage(storage, current.slot(), current.inputSample(), current.count());
        return done ? Status.ALCHEMIST_TAKING : Status.ALCHEMIST_RECHECK;
    }

    private Status performStart(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) return Status.ALCHEMIST_RECHECK;
        StandState state = readStand(level, pos);
        if (state == null || state.brewTime() > 0 || !state.info().valid() || !state.info().sample().isEmpty()
                || !state.ingredient().isEmpty()) {
            return Status.ALCHEMIST_RECHECK;
        }
        if (current.fuel() != (state.fuel() <= 0 && state.fuelStack().isEmpty())) return Status.ALCHEMIST_RECHECK;
        int count = current.count();
        if (count < 1 || count > MAX_BATCH) return Status.ALCHEMIST_RECHECK;
        ItemStack water = waterBottle(1);
        ItemStack ingredient = current.ingredient();
        if (!ingredient.isEmpty()) {
            var brewing = level.potionBrewing();
            if (!brewing.isIngredient(ingredient) || !brewing.hasMix(water, ingredient)) return Status.ALCHEMIST_RECHECK;
            ItemStack expected = brewing.mix(ingredient.copyWithCount(1), water.copyWithCount(1));
            if (!ItemStack.isSameItemSameComponents(expected, current.outputSample())) return Status.ALCHEMIST_RECHECK;
            if (!stand.canPlaceItem(3, ingredient.copyWithCount(1))) return Status.ALCHEMIST_RECHECK;
        }
        for (int slot = 0; slot < count; slot++) {
            if (!stand.canPlaceItem(slot, water)) return Status.ALCHEMIST_RECHECK;
        }
        if (current.fuel() && !stand.canPlaceItem(4, new ItemStack(Items.BLAZE_POWDER))) {
            return Status.ALCHEMIST_RECHECK;
        }
        boolean done = inventory.finishKitchen(current.consumed(), List.of(), List.of(), () -> {
            if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity target) || target != stand) return false;
            for (int slot = 0; slot < 3; slot++) {
                if (!target.getItem(slot).isEmpty()) return false;
            }
            if (!target.getItem(3).isEmpty()) return false;
            for (int slot = 0; slot < count; slot++) target.setItem(slot, waterBottle(1));
            if (!ingredient.isEmpty()) target.setItem(3, ingredient.copyWithCount(1));
            if (current.fuel()) target.setItem(4, new ItemStack(Items.BLAZE_POWDER));
            target.setChanged();
            return true;
        });
        return done ? Status.ALCHEMIST_LOADING : Status.ALCHEMIST_RECHECK;
    }

    private Status performAdvance(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) return Status.ALCHEMIST_RECHECK;
        StandState state = readStand(level, pos);
        if (state == null || state.brewTime() > 0 || !state.ingredient().isEmpty() || !state.info().valid()
                || state.info().sample().isEmpty()) {
            return Status.ALCHEMIST_RECHECK;
        }
        if (!ItemStack.isSameItemSameComponents(state.info().sample(), current.inputSample())) return Status.ALCHEMIST_RECHECK;
        if (current.fuel() != (state.fuel() <= 0 && state.fuelStack().isEmpty())) return Status.ALCHEMIST_RECHECK;
        ItemStack ingredient = current.ingredient().copyWithCount(1);
        ItemStack expectedOut = current.outputSample();
        var brewing = level.potionBrewing();
        if (!brewing.isIngredient(ingredient) || !brewing.hasMix(current.inputSample(), ingredient)) {
            return Status.ALCHEMIST_RECHECK;
        }
        for (int slot = 0; slot < 3; slot++) {
            ItemStack bottle = stand.getItem(slot);
            if (bottle.isEmpty()) continue;
            ItemStack out = brewing.mix(ingredient.copy(), bottle.copy());
            if (!ItemStack.isSameItemSameComponents(out, expectedOut)) return Status.ALCHEMIST_RECHECK;
        }
        if (!stand.canPlaceItem(3, ingredient)) return Status.ALCHEMIST_RECHECK;
        if (current.fuel() && !stand.canPlaceItem(4, new ItemStack(Items.BLAZE_POWDER))) {
            return Status.ALCHEMIST_RECHECK;
        }
        boolean done = inventory.finishKitchen(current.consumed(), List.of(), List.of(), () -> {
            if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity target) || target != stand) return false;
            if (!target.getItem(3).isEmpty()) return false;
            target.setItem(3, ingredient.copyWithCount(1));
            if (current.fuel()) target.setItem(4, new ItemStack(Items.BLAZE_POWDER));
            target.setChanged();
            return true;
        });
        return done ? Status.ALCHEMIST_LOADING : Status.ALCHEMIST_RECHECK;
    }

    private Status performCollect(ServerLevel level, Plan current) {
        BlockPos pos = current.device();
        if (!(level.getBlockEntity(pos) instanceof BrewingStandBlockEntity stand)) return Status.ALCHEMIST_RECHECK;
        StandState state = readStand(level, pos);
        if (state == null || state.brewTime() > 0 || !state.ingredient().isEmpty()
                || !state.info().valid() || state.info().sample().isEmpty()) {
            return Status.ALCHEMIST_RECHECK;
        }
        List<ItemStack> potions = new ArrayList<>();
        for (int slot = 0; slot < 3; slot++) {
            ItemStack stack = stand.getItem(slot).copy();
            if (!stack.isEmpty()) potions.add(stack);
        }
        if (potions.isEmpty()) return Status.ALCHEMIST_RECHECK;
        boolean finished = !current.products().isEmpty();
        List<ItemStack> merged = mergeAll(potions);
        if (!inventory.canFinishKitchen(List.of(), merged)) return Status.CARRY_FULL;
        boolean done = inventory.finishKitchen(List.of(), finished ? merged : List.of(),
                finished ? List.of() : merged, () -> {
            for (int slot = 0; slot < 3; slot++) {
                if (!ItemStack.isSameItemSameComponents(stand.getItem(slot), state.potions().get(slot))) return false;
            }
            for (int slot = 0; slot < 3; slot++) stand.setItem(slot, ItemStack.EMPTY);
            stand.setChanged();
            return true;
        });
        return done ? Status.ALCHEMIST_COLLECTING : Status.ALCHEMIST_RECHECK;
    }
}
