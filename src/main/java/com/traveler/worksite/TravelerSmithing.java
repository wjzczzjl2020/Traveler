package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork.Status;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.Vec3;

public final class TravelerSmithing {
    private static final String KIND = "blacksmith";
    private static final int WORK_TICKS_PER_TIER = 20;
    private static final int MAX_TIERS = 4;
    private static final int MAX_FURNACE_BATCH = 16;
    private static final int SMELT_ACTION_TICKS = 20;
    private static final Map<Item, Boolean> SELF_MATERIAL_CACHE = new ConcurrentHashMap<>();

    private record Source(BlockPos pos, int slot, ItemStack stack) { }

    private record Plan(BlockPos device, ItemStack equipment, List<ItemStack> materials, int tiers) { }

    private enum SmeltKind { LOAD, REFUEL, UNLOAD, REMAINDER }

    private record SmeltPlan(SmeltKind kind, BlockPos device, @Nullable ResourceLocation recipe,
            @Nullable ItemStack raw, int batch, List<ItemStack> consumed, ItemStack fuel,
            ItemStack product, @Nullable ItemStack remainder) { }

    private record FuelChoice(ItemStack stack, int available, int burnTime) { }

    private final TravelerEntity traveler;
    private final TravelerWorkInventory inventory;
    @Nullable private Plan plan;
    @Nullable private SmeltPlan smeltPlan;
    @Nullable private TravelerWorkTasks.Target lease;
    @Nullable private TravelerWorksiteSettings settings;
    @Nullable private BlockPos storage;
    private int equipmentCursor;
    private int processorCursor;
    private int smelterCursor;
    private int smeltCursor;
    private int returnCursor;
    private int scanTicks;
    private int actionTicks;
    private int generation;
    private boolean queued;
    private boolean smeltingActive;
    private int glassDemand;
    private int glassOwned;
    private int glassOutput;
    private Status idle = Status.SMITH_NO_REPAIR;

    public TravelerSmithing(TravelerEntity traveler, TravelerWorkInventory inventory) {
        this.traveler = traveler;
        this.inventory = inventory;
    }

    private TravelerWorkTasks tasks() {
        return TravelerWorksites.get((ServerLevel) traveler.level()).tasks();
    }

    public boolean hasTask() {
        return plan != null || smeltPlan != null;
    }

    /** 工作循环正在搬运、作业或待放回的铁匠物品是否匹配指定工单签名。 */
    public boolean holdsSignature(ServerLevel level, String target) {
        if (target == null || target.isEmpty()) return false;
        if (plan != null && target.equals(signature(level, plan.equipment()))) return true;
        for (ItemStack stack : inventory.kitchenStacks()) {
            if (target.equals(signature(level, stack))) return true;
        }
        for (ItemStack stack : inventory.cargoStacks()) {
            if (target.equals(signature(level, stack))) return true;
        }
        return false;
    }

    /** 工单物品特征：物品 ID 与去除耐久值后的组件签名（按键名规范排序，保证多次计算结果一致）。 */
    public static String signature(ServerLevel level, ItemStack stack) {
        if (stack.isEmpty()) return "";
        ItemStack copy = stack.copyWithCount(1);
        copy.remove(DataComponents.DAMAGE);
        return canonical(copy.save(level.registryAccess()));
    }

    private static String canonical(Tag tag) {
        if (tag instanceof CompoundTag compound) {
            List<String> keys = new ArrayList<>(compound.getAllKeys());
            java.util.Collections.sort(keys);
            StringBuilder builder = new StringBuilder("{");
            for (String key : keys) {
                builder.append(key).append(':').append(canonical(compound.get(key))).append(';');
            }
            return builder.append('}').toString();
        }
        if (tag instanceof ListTag list) {
            StringBuilder builder = new StringBuilder("[");
            for (int i = 0; i < list.size(); i++) {
                builder.append(canonical(list.get(i))).append(';');
            }
            return builder.append(']').toString();
        }
        return tag.getAsString();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("EquipmentCursor", equipmentCursor);
        tag.putInt("ProcessorCursor", processorCursor);
        tag.putInt("SmelterCursor", smelterCursor);
        tag.putInt("SmeltCursor", smeltCursor);
        return tag;
    }

    public void load(CompoundTag tag) {
        equipmentCursor = Math.max(0, tag.getInt("EquipmentCursor"));
        processorCursor = Math.max(0, tag.getInt("ProcessorCursor"));
        smelterCursor = Math.max(0, tag.getInt("SmelterCursor"));
        smeltCursor = Math.max(0, tag.getInt("SmeltCursor"));
    }

    public void interrupt() {
        if (traveler.level() instanceof ServerLevel && lease != null) tasks().release(traveler);
        lease = null;
        plan = null;
        smeltPlan = null;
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
        if (!invalid) refreshGlassDemand(level);
        else {
            glassDemand = 0;
            glassOwned = 0;
            glassOutput = 0;
        }
        if (!invalid && plan != null && (lease == null || !tasks().owns(traveler, lease) || !deviceMatches(plan))) {
            interrupt();
            wait.accept(Status.SMITH_RECHECK);
            return;
        }
        if (!invalid && smeltPlan != null && (lease == null || !tasks().owns(traveler, lease)
                || !smeltDeviceMatches(level, smeltPlan))) {
            interrupt();
            wait.accept(Status.SMITH_RECHECK);
            return;
        }
        if (!invalid && lease != null) tasks().heartbeat(traveler);
        if (plan == null && smeltPlan == null && inventory.hasKitchen()) {
            returnItems(approach, wait);
            return;
        }
        if (inventory.hasCargo()) {
            if (storage == null) {
                wait.accept(Status.STORAGE_MISSING);
                return;
            }
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            if (!approach.test(storage, Status.RETURNING_STORAGE)) return;
            List<ItemStack> unloading = inventory.cargoStacks();
            var result = inventory.serviceStorage(storage);
            if (result == TravelerWorkInventory.StorageResult.READY || result == TravelerWorkInventory.StorageResult.FULL) {
                markUnloaded(level, view.id(), unloading);
            }
            Status fullStatus = smeltingActive ? Status.SMITH_SMELT_STORAGE_FULL : Status.SMITH_STORAGE_FULL;
            wait.accept(result == TravelerWorkInventory.StorageResult.READY ? Status.WAITING
                    : result == TravelerWorkInventory.StorageResult.FULL ? fullStatus : Status.STORAGE_MISSING);
            if (result != TravelerWorkInventory.StorageResult.READY) {
                idle = result == TravelerWorkInventory.StorageResult.FULL ? fullStatus : Status.STORAGE_MISSING;
                scanTicks = 100;
            }
            return;
        }
        if (invalid) {
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        if (plan == null && smeltPlan == null) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            boolean hammer = inventory.holdsHammer() || inventory.equipHammer();
            boolean selectedRepair = false;
            if (hammer) {
                idle = Status.SMITH_NO_REPAIR;
                selectedRepair = select();
            } else {
                idle = Status.SMITH_NO_HAMMER;
            }
            if (selectedRepair) {
                smeltingActive = false;
                scanTicks = 0;
            } else if (smeltConfigured()) {
                smeltingActive = true;
                if (selectSmelt(level)) {
                    scanTicks = 0;
                } else {
                    scanTicks = 20;
                    wait.accept(idle);
                    return;
                }
            } else {
                scanTicks = 20;
                wait.accept(idle);
                return;
            }
        }
        if (smeltPlan != null) {
            tickSmelt(level, approach, wait);
            return;
        }
        if (!inventory.holdsHammer()) {
            if (plan != null) interrupt();
            idle = Status.SMITH_NO_HAMMER;
            scanTicks = 20;
            wait.accept(Status.SMITH_NO_HAMMER);
            return;
        }
        List<ItemStack> missingEquipment = missing(List.of(plan.equipment()));
        List<ItemStack> missingMaterials = missing(plan.materials());
        if (!missingEquipment.isEmpty() || !missingMaterials.isEmpty()) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(Status.SMITH_TAKING);
                return;
            }
            boolean equipment = !missingEquipment.isEmpty();
            ItemStack needed = equipment ? missingEquipment.getFirst() : missingMaterials.getFirst();
            Source source = findSource(needed, equipment);
            if (source == null) {
                interrupt();
                idle = equipment ? Status.SMITH_RECHECK : Status.SMITH_NO_MATERIALS;
                scanTicks = inventory.hasKitchen() ? 0 : 20;
                wait.accept(idle);
                return;
            }
            int amount = Math.min(needed.getCount(), source.stack().getCount());
            if (!inventory.canFit(List.of(needed.copyWithCount(amount)))) {
                interrupt();
                idle = Status.CARRY_FULL;
                scanTicks = inventory.hasKitchen() ? 0 : 100;
                wait.accept(idle);
                return;
            }
            if (!approach.test(source.pos(), Status.SMITH_TAKING)) return;
            if (!inventory.takeKitchen(source.pos(), source.slot(), source.stack(), amount)) {
                interrupt();
                wait.accept(Status.SMITH_RECHECK);
            } else {
                scanTicks = 4;
                wait.accept(Status.SMITH_TAKING);
            }
            return;
        }
        if (!approach.test(plan.device(), Status.SMITH_WORKING)) return;
        traveler.getLookControl().setLookAt(Vec3.atCenterOf(plan.device()));
        if (queued && !TravelerWorkScheduler.hasInteraction(traveler)) queued = false;
        wait.accept(Status.SMITH_WORKING);
        if (queued) return;
        ++actionTicks;
        if (actionTicks % 10 == 0) traveler.swing(InteractionHand.MAIN_HAND);
        if (actionTicks % 20 == 0) playAnvil(level, plan.device());
        if (actionTicks < WORK_TICKS_PER_TIER * plan.tiers()) return;
        queued = true;
        int expected = generation;
        Plan expectedPlan = plan;
        TravelerWorkScheduler.interact(traveler, () -> {
            if (generation != expected) return;
            queued = false;
            if (!eligible() || plan != expectedPlan || lease == null || !tasks().owns(traveler, lease)
                    || !approach.test(expectedPlan.device(), Status.SMITH_WORKING)) return;
            Status result = perform(expectedPlan);
            interrupt();
            idle = result;
            scanTicks = result == Status.WAITING ? 0 : 20;
            wait.accept(result);
        });
    }

    private boolean smeltConfigured() {
        return settings != null && !settings.smelters().isEmpty()
                && (!settings.smeltItems().isEmpty() || glassDemand > 0 || glassOutput > 0);
    }

    private static final double GLASS_COLLAB_RANGE = 32.0;

    /** 跨职业玻璃协作（1.4.0-4）：统计附近同主人炼金术师的玻璃需求，并扣除铁匠箱/搬运位/熔炉输出中已有玻璃。 */
    private void refreshGlassDemand(ServerLevel level) {
        glassDemand = 0;
        glassOwned = 0;
        glassOutput = 0;
        if (settings == null || settings.smelters().isEmpty()) return;
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) return;
        int requests = 0;
        List<TravelerEntity> alchemists = level.getEntitiesOfClass(TravelerEntity.class,
                traveler.getBoundingBox().inflate(GLASS_COLLAB_RANGE), e -> e != traveler && e.isAlive()
                        && e.getProgression().getProfession() == Profession.ALCHEMIST
                        && e.ownerId().filter(owner::equals).isPresent());
        for (TravelerEntity alchemist : alchemists) {
            requests += alchemist.getWork().getAlchemy().glassRequest();
        }
        int owned = 0;
        for (ItemStack stack : inventory.cargoStacks()) {
            if (stack.is(Items.GLASS)) owned += stack.getCount();
        }
        if (storage != null) {
            Container container = box(storage);
            if (container != null) {
                for (int slot = 0; slot < container.getContainerSize(); slot++) {
                    ItemStack stack = container.getItem(slot);
                    if (stack.is(Items.GLASS)) owned += stack.getCount();
                }
            }
        }
        for (BlockPos pos : settings.smelters()) {
            if (validSmelter(level, pos) && level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity furnace) {
                ItemStack output = furnace.getItem(2);
                if (output.is(Items.GLASS)) {
                    owned += output.getCount();
                    glassOutput += output.getCount();
                }
            }
        }
        glassOwned = owned;
        glassDemand = Math.max(0, requests - owned);
    }

    private boolean smeltEligible() {
        return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && !traveler.isSleeping()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && traveler.getProgression().getProfession() == Profession.BLACKSMITH
                && traveler.getMovement().getMode() == com.traveler.entity.TravelerMovement.Mode.WORK
                && Math.floorMod(traveler.level().getDayTime(), 24000L) < 12000L
                && TravelerWorksites.canWork(traveler)
                && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox());
    }

    private Status activeSmeltStatus(SmeltPlan current) {
        return Status.SMITH_SMELT_WORKING;
    }

    private boolean validSmelter(ServerLevel level, BlockPos pos) {
        if (settings == null || !settings.smelters().contains(pos) || !TravelerWorksites.contains(traveler, pos)) return false;
        var state = level.getBlockState(pos);
        return (state.is(Blocks.FURNACE) || state.is(Blocks.BLAST_FURNACE))
                && level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity;
    }

    private boolean smeltDeviceMatches(ServerLevel level, SmeltPlan current) {
        if (!validSmelter(level, current.device())) return false;
        if (current.recipe() == null) return true;
        var holder = level.getRecipeManager().byKey(current.recipe());
        if (holder.isEmpty()) return false;
        boolean blaster = level.getBlockState(current.device()).is(Blocks.BLAST_FURNACE);
        return blaster ? holder.get().value().getType() == RecipeType.BLASTING
                : holder.get().value().getType() == RecipeType.SMELTING;
    }

    private RecipeType<? extends AbstractCookingRecipe> recipeType(ServerLevel level, BlockPos device) {
        return level.getBlockState(device).is(Blocks.BLAST_FURNACE) ? RecipeType.BLASTING : RecipeType.SMELTING;
    }

    @Nullable
    private RecipeHolder<? extends AbstractCookingRecipe> smeltRecipeFor(ServerLevel level, BlockPos device, ItemStack input) {
        var type = recipeType(level, device);
        SingleRecipeInput single = new SingleRecipeInput(input.copyWithCount(1));
        var holder = level.getRecipeManager().getRecipeFor(type, single, level).orElse(null);
        return holder != null && holder.value().getType() == type
                && holder.value().getRemainingItems(single).stream().allMatch(ItemStack::isEmpty) ? holder : null;
    }

    private int burnTime(ServerLevel level, BlockPos device, ItemStack stack) {
        return Math.max(0, stack.getBurnTime(recipeType(level, device)));
    }

    private static int fuelPriority(ItemStack stack) {
        if (stack.is(Items.COAL) || stack.is(Items.CHARCOAL)) return 2;
        return stack.is(Items.COAL_BLOCK) ? 1 : 0;
    }

    private int litTime(AbstractFurnaceBlockEntity furnace) {
        return Math.max(0, furnace.saveWithoutMetadata(traveler.registryAccess()).getInt("BurnTime"));
    }

    private int cookProgress(AbstractFurnaceBlockEntity furnace) {
        return Math.max(0, furnace.saveWithoutMetadata(traveler.registryAccess()).getInt("CookTime"));
    }

    private long storedBurnTime(ServerLevel level, BlockPos device, AbstractFurnaceBlockEntity furnace) {
        ItemStack fuel = furnace.getItem(1);
        return (long) litTime(furnace) + (long) burnTime(level, device, fuel) * fuel.getCount();
    }

    private boolean removableRemainder(ServerLevel level, BlockPos device, AbstractFurnaceBlockEntity furnace, ItemStack stack) {
        return !stack.isEmpty() && stack.is(Items.BUCKET)
                && furnace.canTakeItemThroughFace(1, stack, Direction.DOWN);
    }

    /** 是否应当继续把新原料投入熔炉（玻璃协作只在仍有净需求时允许继续投沙）。 */
    private boolean smeltRequested(ItemStack stack) {
        if (stack.isEmpty() || settings == null) return false;
        if (settings.smeltItems().contains(BuiltInRegistries.ITEM.getKey(stack.getItem()))) return true;
        return stack.is(Items.GLASS) && !settings.smelters().isEmpty() && glassDemand > 0;
    }

    /** 熔炉输出槽已有成品是否属于铁匠可处理的产物（玻璃协作成品即使需求已被本炉产出满足也必须搬出）。 */
    private boolean selectedSmelt(ItemStack stack) {
        if (smeltRequested(stack)) return true;
        return !stack.isEmpty() && stack.is(Items.GLASS) && !settings.smelters().isEmpty()
                && (glassDemand > 0 || glassOutput > 0);
    }

    private boolean canStoreProducts(List<ItemStack> products) {
        return storage != null && inventory.canStoreOutputs(storage, products, 0);
    }

    private int smeltCollectCount(ItemStack output) {
        for (int amount = output.getCount(); amount > 0; amount--) {
            List<ItemStack> portion = List.of(output.copyWithCount(amount));
            if (canStoreProducts(portion) && inventory.canFit(portion)) return amount;
        }
        return 0;
    }

    private boolean hasUsableBlaster(ServerLevel level) {
        if (settings == null) return false;
        for (BlockPos pos : settings.smelters()) {
            if (validSmelter(level, pos) && level.getBlockState(pos).is(Blocks.BLAST_FURNACE)) return true;
        }
        return false;
    }

    private boolean blastingPreferred(ServerLevel level, ItemStack raw, ItemStack result) {
        if (raw.isEmpty() || result.isEmpty()) return false;
        SingleRecipeInput single = new SingleRecipeInput(raw.copyWithCount(1));
        var holder = level.getRecipeManager().getRecipeFor(RecipeType.BLASTING, single, level).orElse(null);
        if (holder == null) return false;
        ItemStack blasted = holder.value().assemble(single, traveler.registryAccess());
        return ItemStack.isSameItemSameComponents(blasted, result);
    }

    private static int sourceCount(List<Source> sources, ItemStack stack) {
        return sources.stream().filter(source -> ItemStack.isSameItemSameComponents(source.stack(), stack))
                .mapToInt(source -> source.stack().getCount()).sum();
    }

    @Nullable
    private FuelChoice selectFuel(ServerLevel level, BlockPos device, AbstractFurnaceBlockEntity furnace,
            List<Source> sources, ItemStack raw, int rawCount, long minimumTotalBurn) {
        ItemStack existing = furnace.getItem(1);
        int lit = litTime(furnace);
        FuelChoice best = null;
        for (Source candidate : sources) {
            ItemStack stack = candidate.stack().copyWithCount(1);
            int burn = burnTime(level, device, stack);
            if (burn <= 0 || !furnace.canPlaceItem(1, stack)) continue;
            if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) continue;
            int priority = fuelPriority(stack);
            if (best != null && (fuelPriority(best.stack()) > priority
                    || fuelPriority(best.stack()) == priority && best.burnTime() >= burn)) continue;
            int available = sourceCount(sources, stack);
            if (!raw.isEmpty() && ItemStack.isSameItemSameComponents(raw, stack)) available -= rawCount;
            available = Math.min(available, furnace.getMaxStackSize(stack) - existing.getCount());
            if (stack.hasCraftingRemainingItem()) available = Math.min(available, 1 - existing.getCount());
            if (available <= 0) continue;
            if ((long) lit + (long) burn * (existing.getCount() + available) < minimumTotalBurn) continue;
            best = new FuelChoice(stack, available, burn);
        }
        return best;
    }

    private boolean selectSmelterLease(BlockPos pos, int index) {
        lease = tasks().claimAt(traveler, pos, KIND);
        if (lease == null) return false;
        if (settings != null) smelterCursor = (index + 1) % Math.max(1, settings.smelters().size());
        return true;
    }

    private boolean selectSmelt(ServerLevel level) {
        if (settings == null || storage == null) {
            idle = Status.STORAGE_MISSING;
            return false;
        }
        List<Source> sources = materialSources();
        List<BlockPos> smelters = settings.smelters();
        boolean hasBlaster = hasUsableBlaster(level);
        boolean anyDevice = false;
        boolean sawBusy = false;
        boolean sawNoFuel = false;
        boolean sawNoInput = false;
        boolean sawStorageFull = false;
        boolean sawCarryFull = false;
        int count = smelters.size();
        int start = Math.floorMod(smelterCursor, Math.max(1, count));
        for (int i = 0; i < count; i++) {
            int index = (start + i) % count;
            BlockPos device = smelters.get(index);
            if (!validSmelter(level, device)) continue;
            if (!(level.getBlockEntity(device) instanceof AbstractFurnaceBlockEntity furnace)) continue;
            anyDevice = true;
            boolean blaster = level.getBlockState(device).is(Blocks.BLAST_FURNACE);
            ItemStack output = furnace.getItem(2);
            if (!output.isEmpty()) {
                if (!selectedSmelt(output)) {
                    sawBusy = true;
                    continue;
                }
                int amount = smeltCollectCount(output);
                if (amount <= 0) {
                    if (!canStoreProducts(List.of(output.copyWithCount(1)))) sawStorageFull = true;
                    else sawCarryFull = true;
                    continue;
                }
                if (!selectSmelterLease(device, index)) {
                    sawBusy = true;
                    continue;
                }
                smeltPlan = new SmeltPlan(SmeltKind.UNLOAD, device, null, null, 0, List.of(),
                        ItemStack.EMPTY, output.copyWithCount(amount), null);
                idle = Status.SMITH_SMELT_WAITING;
                return true;
            }
            ItemStack fuelSlot = furnace.getItem(1);
            if (removableRemainder(level, device, furnace, fuelSlot)) {
                if (!inventory.canFit(List.of(fuelSlot))) {
                    sawCarryFull = true;
                    continue;
                }
                if (!selectSmelterLease(device, index)) {
                    sawBusy = true;
                    continue;
                }
                smeltPlan = new SmeltPlan(SmeltKind.REMAINDER, device, null, null, 0, List.of(),
                        ItemStack.EMPTY, ItemStack.EMPTY, fuelSlot.copy());
                idle = Status.SMITH_SMELT_WAITING;
                return true;
            }
            ItemStack existing = furnace.getItem(0);
            if (!existing.isEmpty()) {
                var holder = smeltRecipeFor(level, device, existing);
                if (holder == null) {
                    sawBusy = true;
                    continue;
                }
                ItemStack result = holder.value().assemble(new SingleRecipeInput(existing.copyWithCount(1)),
                        traveler.registryAccess());
                if (!smeltRequested(result)
                        || !blaster && hasBlaster && blastingPreferred(level, existing.copyWithCount(1), result)) {
                    sawBusy = true;
                    continue;
                }
                int cookTime = Math.max(1, holder.value().getCookingTime());
                int progress = Math.min(cookTime - 1, cookProgress(furnace));
                int next = cookTime - progress;
                if (storedBurnTime(level, device, furnace) >= next) {
                    sawBusy = true;
                    continue;
                }
                int lit = litTime(furnace);
                int batch = Math.min(MAX_FURNACE_BATCH, existing.getCount());
                long remaining = (long) cookTime * batch - progress;
                FuelChoice fuel = selectFuel(level, device, furnace, sources, ItemStack.EMPTY, 0, next);
                if (fuel == null) {
                    sawNoFuel = true;
                    continue;
                }
                int existingFuel = fuelSlot.getCount();
                int minNeeded = (int) Math.max(1,
                        ((next - lit + fuel.burnTime() - 1) / fuel.burnTime()) - existingFuel);
                int batchNeeded = (int) Math.max(0,
                        ((remaining - lit + fuel.burnTime() - 1) / fuel.burnTime()) - existingFuel);
                int needed = Math.max(minNeeded, Math.min(batchNeeded, fuel.available()));
                if (needed > fuel.available()) needed = fuel.available();
                if ((long) lit + (long) fuel.burnTime() * (existingFuel + needed) < next) {
                    sawNoFuel = true;
                    continue;
                }
                ItemStack addFuel = fuel.stack().copyWithCount(needed);
                if (!inventory.canFit(List.of(addFuel))) {
                    sawCarryFull = true;
                    continue;
                }
                if (!selectSmelterLease(device, index)) {
                    sawBusy = true;
                    continue;
                }
                smeltPlan = new SmeltPlan(SmeltKind.REFUEL, device, holder.id(), null, 0,
                        List.of(addFuel), addFuel, result.copyWithCount(1), null);
                idle = Status.SMITH_SMELT_WAITING;
                return true;
            }
            if (sources.isEmpty()) {
                sawNoInput = true;
                continue;
            }
            int attempted = 0;
            for (int s = 0; s < sources.size() && attempted < 32; s++) {
                Source source = sources.get(Math.floorMod(smeltCursor++, sources.size()));
                if (source.stack().isEmpty()) continue;
                ItemStack one = source.stack().copyWithCount(1);
                var holder = smeltRecipeFor(level, device, one);
                if (holder == null) continue;
                attempted++;
                ItemStack result = holder.value().assemble(new SingleRecipeInput(one), traveler.registryAccess());
                if (!smeltRequested(result) || !blaster && hasBlaster && blastingPreferred(level, one, result)) continue;
                int availableRaw = sourceCount(sources, one);
                int limit = Math.min(MAX_FURNACE_BATCH, Math.min(availableRaw, furnace.getMaxStackSize(one)));
                limit = Math.min(limit, furnace.getMaxStackSize(result) / Math.max(1, result.getCount()));
                if (result.is(Items.GLASS)) limit = Math.min(limit, glassDemand);
                if (limit <= 0) continue;
                int cookTime = Math.max(1, holder.value().getCookingTime());
                int lit = litTime(furnace);
                long stored = (long) lit + (long) burnTime(level, device, fuelSlot) * fuelSlot.getCount();
                boolean fuelBlocked = false;
                boolean roomBlocked = false;
                boolean carryBlocked = false;
                for (int amount = limit; amount > 0; amount--) {
                    long required = (long) cookTime * amount;
                    ItemStack addFuel = ItemStack.EMPTY;
                    if (stored < required) {
                        FuelChoice choice = selectFuel(level, device, furnace, sources, one, amount, required);
                        if (choice == null) {
                            fuelBlocked = true;
                            continue;
                        }
                        int existingFuel = fuelSlot.getCount();
                        int needed = (int) Math.max(0,
                                ((required - lit + choice.burnTime() - 1) / choice.burnTime()) - existingFuel);
                        if (needed <= 0) addFuel = ItemStack.EMPTY;
                        else if (needed <= choice.available()) addFuel = choice.stack().copyWithCount(needed);
                        else {
                            fuelBlocked = true;
                            continue;
                        }
                    }
                    List<ItemStack> consumed = new ArrayList<>();
                    consumed.add(one.copyWithCount(amount));
                    if (!addFuel.isEmpty()) consumed.add(addFuel.copy());
                    ItemStack productBatch = result.copyWithCount(result.getCount() * amount);
                    if (!canStoreProducts(List.of(productBatch))) {
                        roomBlocked = true;
                        continue;
                    }
                    if (!inventory.canFit(consumed)) {
                        carryBlocked = true;
                        continue;
                    }
                    if (!selectSmelterLease(device, index)) {
                        sawBusy = true;
                        break;
                    }
                    smeltPlan = new SmeltPlan(SmeltKind.LOAD, device, holder.id(), one, amount, consumed,
                            addFuel, result.copyWithCount(1), null);
                    idle = Status.SMITH_SMELT_WAITING;
                    return true;
                }
                if (fuelBlocked) sawNoFuel = true;
                if (roomBlocked) sawStorageFull = true;
                if (carryBlocked) sawCarryFull = true;
            }
            if (attempted == 0) sawNoInput = true;
        }
        smeltingActive = true;
        if (sawStorageFull) idle = Status.SMITH_SMELT_STORAGE_FULL;
        else if (sawCarryFull) idle = Status.CARRY_FULL;
        else if (sawNoFuel) idle = Status.SMITH_NO_FUEL;
        else if (sawBusy) idle = Status.SMITH_FURNACE_BUSY;
        else if (!anyDevice) idle = Status.SMITH_SMELT_WAITING;
        else idle = Status.SMITH_NO_SMELT_INPUT;
        return false;
    }

    private void tickSmelt(ServerLevel level, BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        SmeltPlan current = smeltPlan;
        if (current == null) return;
        List<ItemStack> missing = missing(current.consumed());
        if (!missing.isEmpty()) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(Status.SMITH_SMELT_TAKING);
                return;
            }
            ItemStack needed = missing.getFirst();
            Source source = findSource(needed, false);
            if (source == null) {
                interrupt();
                idle = Status.SMITH_RECHECK;
                scanTicks = inventory.hasKitchen() ? 0 : 20;
                wait.accept(idle);
                return;
            }
            int amount = Math.min(needed.getCount(), source.stack().getCount());
            if (!inventory.canFit(List.of(needed.copyWithCount(amount)))) {
                interrupt();
                idle = Status.CARRY_FULL;
                scanTicks = inventory.hasKitchen() ? 0 : 100;
                wait.accept(idle);
                return;
            }
            if (!approach.test(source.pos(), Status.SMITH_SMELT_TAKING)) return;
            if (!inventory.takeKitchen(source.pos(), source.slot(), source.stack(), amount)) {
                interrupt();
                wait.accept(Status.SMITH_RECHECK);
            } else {
                scanTicks = 4;
                wait.accept(Status.SMITH_SMELT_TAKING);
            }
            return;
        }
        if (!approach.test(current.device(), activeSmeltStatus(current))) return;
        traveler.getLookControl().setLookAt(Vec3.atCenterOf(current.device()));
        if (queued && !TravelerWorkScheduler.hasInteraction(traveler)) queued = false;
        wait.accept(activeSmeltStatus(current));
        if (queued) return;
        ++actionTicks;
        if (actionTicks % 10 == 0) traveler.swing(InteractionHand.MAIN_HAND);
        if (actionTicks < SMELT_ACTION_TICKS) return;
        queued = true;
        int expected = generation;
        SmeltPlan expectedPlan = current;
        TravelerWorkScheduler.interact(traveler, () -> {
            if (generation != expected) return;
            queued = false;
            if (!smeltEligible() || smeltPlan != expectedPlan || lease == null || !tasks().owns(traveler, lease)
                    || !approach.test(expectedPlan.device(), activeSmeltStatus(expectedPlan))) return;
            Status result = performSmelt(expectedPlan);
            interrupt();
            idle = result;
            scanTicks = result == Status.WAITING ? 0 : 20;
            wait.accept(result);
        });
    }

    private Status performSmelt(SmeltPlan current) {
        if (!(traveler.level() instanceof ServerLevel level) || !smeltEligible() || settings == null
                || !smeltDeviceMatches(level, current)) return Status.SMITH_RECHECK;
        if (!(level.getBlockEntity(current.device()) instanceof AbstractFurnaceBlockEntity furnace)) {
            return Status.SMITH_RECHECK;
        }
        if (current.kind() == SmeltKind.UNLOAD) {
            ItemStack output = furnace.getItem(2);
            ItemStack expected = current.product();
            if (output.isEmpty() || !selectedSmelt(output)
                    || !ItemStack.isSameItemSameComponents(output, expected)) return Status.SMITH_RECHECK;
            int amount = Math.min(output.getCount(), expected.getCount());
            if (amount <= 0) return Status.SMITH_RECHECK;
            List<ItemStack> portion = List.of(output.copyWithCount(amount));
            if (!canStoreProducts(portion)) return Status.SMITH_SMELT_STORAGE_FULL;
            return inventory.finishKitchen(List.of(), portion, List.of(), () -> {
                furnace.removeItem(2, amount);
                furnace.setChanged();
                return true;
            }) ? Status.WAITING : Status.CARRY_FULL;
        }
        if (current.kind() == SmeltKind.REMAINDER) {
            ItemStack remainder = furnace.getItem(1);
            if (current.remainder() == null || !ItemStack.matches(remainder, current.remainder())
                    || !removableRemainder(level, current.device(), furnace, remainder)) {
                return Status.SMITH_RECHECK;
            }
            return inventory.finishKitchen(List.of(), List.of(), List.of(remainder.copy()), () -> {
                furnace.setItem(1, ItemStack.EMPTY);
                furnace.setChanged();
                return true;
            }) ? Status.WAITING : Status.CARRY_FULL;
        }
        if (current.recipe() == null || current.raw() == null) return Status.SMITH_RECHECK;
        ItemStack furnaceInput = furnace.getItem(0);
        ItemStack inputOne;
        if (current.kind() == SmeltKind.LOAD) {
            if (!furnaceInput.isEmpty() || !furnace.getItem(2).isEmpty()) return Status.SMITH_FURNACE_BUSY;
            inputOne = current.raw().copyWithCount(1);
        } else {
            if (furnaceInput.isEmpty() || !furnace.getItem(2).isEmpty()) return Status.SMITH_FURNACE_BUSY;
            inputOne = furnaceInput.copyWithCount(1);
        }
        SingleRecipeInput single = new SingleRecipeInput(inputOne);
        var holder = level.getRecipeManager().getRecipeFor(recipeType(level, current.device()), single, level).orElse(null);
        if (holder == null || !holder.id().equals(current.recipe())) return Status.SMITH_RECHECK;
        ItemStack result = holder.value().assemble(single, traveler.registryAccess());
        if (!selectedSmelt(result) || !ItemStack.isSameItemSameComponents(result, current.product())) {
            return Status.SMITH_RECHECK;
        }
        ItemStack fuel = current.fuel();
        ItemStack existingFuel = furnace.getItem(1);
        if (!fuel.isEmpty() && (!existingFuel.isEmpty() && !ItemStack.isSameItemSameComponents(existingFuel, fuel)
                || !furnace.canPlaceItem(1, fuel)
                || existingFuel.getCount() + fuel.getCount() > furnace.getMaxStackSize(fuel))) {
            return Status.SMITH_NO_FUEL;
        }
        if (fuel.isEmpty() && existingFuel.isEmpty()) return Status.SMITH_NO_FUEL;
        if (current.kind() == SmeltKind.LOAD) {
            ItemStack rawBatch = current.raw().copyWithCount(current.batch());
            if (current.batch() <= 0 || !furnace.canPlaceItem(0, rawBatch)
                    || current.batch() > furnace.getMaxStackSize(current.raw())
                    || !canStoreProducts(List.of(result.copyWithCount(result.getCount() * current.batch())))) {
                return Status.SMITH_SMELT_STORAGE_FULL;
            }
        }
        return inventory.finishKitchen(current.consumed(), List.of(), List.of(), () -> {
            if (!fuel.isEmpty()) {
                furnace.setItem(1, fuel.copyWithCount(existingFuel.getCount() + fuel.getCount()));
            }
            if (current.kind() == SmeltKind.LOAD) {
                furnace.setItem(0, current.raw().copyWithCount(current.batch()));
            }
            furnace.setChanged();
            return true;
        }) ? Status.WAITING : Status.CARRY_FULL;
    }

    private void playAnvil(ServerLevel level, BlockPos pos) {
        level.playSound(null, pos, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.7F,
                0.9F + level.getRandom().nextFloat() * 0.2F);
    }

    private void markUnloaded(ServerLevel level, UUID siteId, List<ItemStack> before) {
        if (before.isEmpty()) return;
        Map<String, Integer> beforeCounts = new HashMap<>();
        for (ItemStack stack : before) {
            beforeCounts.merge(signature(level, stack), stack.getCount(), Integer::sum);
        }
        for (ItemStack stack : inventory.cargoStacks()) {
            String sig = signature(level, stack);
            int moved = Math.min(beforeCounts.getOrDefault(sig, 0), stack.getCount());
            if (moved > 0) beforeCounts.put(sig, beforeCounts.getOrDefault(sig, 0) - moved);
        }
        TravelerWorksites sites = TravelerWorksites.get(level);
        for (var entry : beforeCounts.entrySet()) {
            for (int i = 0; i < entry.getValue(); i++) sites.markRepairFixed(siteId, entry.getKey());
        }
    }

    private boolean eligible() {
        return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && !traveler.isSleeping()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && inventory.holdsHammer()
                && traveler.getProgression().getProfession() == Profession.BLACKSMITH
                && traveler.getMovement().getMode() == com.traveler.entity.TravelerMovement.Mode.WORK
                && Math.floorMod(traveler.level().getDayTime(), 24000L) < 12000L
                && TravelerWorksites.canWork(traveler)
                && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox());
    }

    private void returnItems(BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        if (scanTicks > 0) {
            scanTicks--;
            wait.accept(Status.SMITH_RETURNING);
            return;
        }
        List<BlockPos> boxes = returnBoxes();
        if (boxes.isEmpty()) {
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        BlockPos box = boxes.get(Math.floorMod(returnCursor, boxes.size()));
        if (!approach.test(box, Status.SMITH_RETURNING)) return;
        var result = inventory.returnKitchen(box);
        wait.accept(Status.SMITH_RETURNING);
        if (result == TravelerWorkInventory.StorageResult.READY) {
            returnCursor = 0;
        } else if (++returnCursor >= boxes.size()) {
            returnCursor = 0;
            scanTicks = 100;
            idle = result == TravelerWorkInventory.StorageResult.FULL
                    ? Status.SMITH_STORAGE_FULL : Status.STORAGE_MISSING;
            wait.accept(idle);
        }
    }

    private List<BlockPos> returnBoxes() {
        if (settings == null || storage == null) return List.of();
        List<BlockPos> boxes = new ArrayList<>();
        boxes.add(storage);
        boxes.addAll(settings.inputs());
        return boxes;
    }

    private boolean validDevice(BlockPos pos) {
        return settings != null && settings.processors().contains(pos) && TravelerWorksites.contains(traveler, pos)
                && traveler.level().getBlockState(pos).is(BlockTags.ANVIL);
    }

    private boolean deviceMatches(Plan current) {
        return validDevice(current.device());
    }

    private boolean hasUsableAnvil() {
        if (settings == null) return false;
        for (BlockPos pos : settings.processors()) {
            if (validDevice(pos)) return true;
        }
        return false;
    }

    @Nullable
    private TravelerWorkTasks.Target claimAnvil() {
        if (settings == null) return null;
        List<BlockPos> processors = settings.processors();
        if (processors.isEmpty()) return null;
        int count = processors.size();
        int start = Math.floorMod(processorCursor, count);
        for (int i = 0; i < count; i++) {
            int index = (start + i) % count;
            BlockPos device = processors.get(index);
            if (!validDevice(device)) continue;
            TravelerWorkTasks.Target target = tasks().claimAt(traveler, device, KIND);
            if (target != null) {
                processorCursor = (index + 1) % count;
                return target;
            }
        }
        return null;
    }

    @Nullable
    private Container box(BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level)) return null;
        return TravelerWorkInventory.containerAt(level, pos, point -> TravelerWorksites.contains(traveler, point));
    }

    private List<Source> materialSources() {
        if (settings == null) return List.of();
        List<Source> sources = new ArrayList<>();
        if (storage != null) {
            Container container = box(storage);
            if (container != null) collectSources(storage, container, sources);
        }
        for (BlockPos pos : settings.inputs()) {
            Container container = box(pos);
            if (container != null) collectSources(pos, container, sources);
        }
        return sources;
    }

    private static void collectSources(BlockPos pos, Container container, List<Source> sources) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) sources.add(new Source(pos, slot, stack.copy()));
        }
    }

    private boolean select() {
        if (settings == null) return false;
        if (storage == null) {
            idle = Status.STORAGE_MISSING;
            return false;
        }
        Container container = box(storage);
        if (container == null) {
            idle = Status.STORAGE_MISSING;
            return false;
        }
        int size = container.getContainerSize();
        if (size <= 0) {
            idle = Status.SMITH_NO_REPAIR;
            return false;
        }
        List<Source> sources = materialSources();
        int start = Math.floorMod(equipmentCursor, size);
        boolean anyDamaged = false;
        for (int i = 0; i < size; i++) {
            int slot = (start + i) % size;
            ItemStack equipment = container.getItem(slot);
            if (equipment.isEmpty() || !equipment.isDamageableItem() || !equipment.isDamaged()) continue;
            anyDamaged = true;
            int tiers = repairTiers(equipment);
            List<ItemStack> materials = hasSelfMaterial(equipment)
                    ? selfMaterials(equipment, storage, slot, sources, tiers)
                    : fallbackMaterials(storage, slot, sources, tiers);
            if (materials == null) continue;
            TravelerWorkTasks.Target claimed = claimAnvil();
            if (claimed == null) {
                idle = hasUsableAnvil() ? Status.WAITING : Status.SMITH_RECHECK;
                return false;
            }
            lease = claimed;
            plan = new Plan(claimed.pos(), equipment.copy(), List.copyOf(materials), tiers);
            equipmentCursor = (slot + 1) % size;
            return true;
        }
        idle = anyDamaged ? Status.SMITH_NO_MATERIALS : Status.SMITH_NO_REPAIR;
        return false;
    }

    public static int repairTiers(ItemStack equipment) {
        int unit = Math.max(1, equipment.getMaxDamage() / 4);
        int damage = equipment.getDamageValue();
        int tiers = (damage + unit - 1) / unit;
        return Math.clamp(tiers, 1, MAX_TIERS);
    }

    private static int fallbackCost(int tiers) {
        int total = Math.clamp(TravelerConfig.BLACKSMITH_FALLBACK_INGOTS.get(), 4, 64);
        return Math.max(1, (total * tiers + MAX_TIERS - 1) / MAX_TIERS);
    }

    /** 重锤与原版三叉戟一致走铁锭兜底修复，不使用其稀有自带材料。 */
    private static boolean usesFallbackOnly(ItemStack equipment) {
        return equipment.is(Items.MACE);
    }

    private static boolean isPlainIronIngot(ItemStack stack) {
        return ItemStack.isSameItemSameComponents(stack, new ItemStack(Items.IRON_INGOT));
    }

    public static boolean hasSelfMaterial(ItemStack equipment) {
        if (usesFallbackOnly(equipment)) return false;
        return SELF_MATERIAL_CACHE.computeIfAbsent(equipment.getItem(), item -> {
            ItemStack probe = new ItemStack(item);
            for (Item candidate : BuiltInRegistries.ITEM) {
                if (candidate == Items.AIR) continue;
                if (item.isValidRepairItem(probe, new ItemStack(candidate))) return true;
            }
            return false;
        });
    }

    /**
     * 按修复规则从材料池中预扣一件装备修满所需材料；材料不足时不改动材料池。
     * 供送修预检使用，与环境内真实取料规则保持一致。
     */
    public static boolean consumeMaterials(ItemStack equipment, int tiers, List<ItemStack> pool) {
        if (equipment.isEmpty() || tiers <= 0) return false;
        if (hasSelfMaterial(equipment)) {
            int remaining = tiers;
            List<int[]> taken = new ArrayList<>();
            for (int i = 0; i < pool.size() && remaining > 0; i++) {
                ItemStack candidate = pool.get(i);
                if (candidate.isEmpty() || !materialMatches(equipment, candidate)) continue;
                int take = Math.min(remaining, candidate.getCount());
                if (take <= 0) continue;
                taken.add(new int[] {i, take});
                remaining -= take;
            }
            if (remaining > 0) return false;
            for (int[] entry : taken) pool.get(entry[0]).shrink(entry[1]);
            return true;
        }
        int cost = fallbackCost(tiers);
        int available = 0;
        for (ItemStack stack : pool) {
            if (!stack.isEmpty() && isPlainIronIngot(stack)) available += stack.getCount();
        }
        if (available < cost) return false;
        int left = cost;
        for (ItemStack stack : pool) {
            if (left <= 0) break;
            if (stack.isEmpty() || !isPlainIronIngot(stack)) continue;
            int take = Math.min(left, stack.getCount());
            stack.shrink(take);
            left -= take;
        }
        return true;
    }

    private static boolean materialMatches(ItemStack equipment, ItemStack candidate) {
        return !candidate.isEmpty() && equipment.getItem().isValidRepairItem(equipment, candidate);
    }

    @Nullable
    private static List<ItemStack> selfMaterials(ItemStack equipment, BlockPos storagePos, int equipmentSlot,
            List<Source> sources, int tiers) {
        List<ItemStack> required = new ArrayList<>();
        int remaining = tiers;
        for (Source source : sources) {
            if (remaining <= 0) break;
            if (source.pos().equals(storagePos) && source.slot() == equipmentSlot) continue;
            if (!materialMatches(equipment, source.stack())) continue;
            int take = Math.min(remaining, source.stack().getCount());
            if (take <= 0) continue;
            mergeRequired(required, source.stack().copyWithCount(take));
            remaining -= take;
        }
        return remaining <= 0 ? required : null;
    }

    @Nullable
    private static List<ItemStack> fallbackMaterials(BlockPos storagePos, int equipmentSlot,
            List<Source> sources, int tiers) {
        ItemStack ingot = new ItemStack(Items.IRON_INGOT);
        int available = 0;
        for (Source source : sources) {
            if (source.pos().equals(storagePos) && source.slot() == equipmentSlot) continue;
            if (isPlainIronIngot(source.stack())) available += source.stack().getCount();
        }
        int cost = fallbackCost(tiers);
        return available >= cost ? List.of(ingot.copyWithCount(cost)) : null;
    }

    private static void mergeRequired(List<ItemStack> required, ItemStack stack) {
        for (ItemStack existing : required) {
            if (ItemStack.isSameItemSameComponents(existing, stack)) {
                existing.grow(stack.getCount());
                return;
            }
        }
        required.add(stack);
    }

    private List<ItemStack> missing(List<ItemStack> required) {
        List<ItemStack> remaining = new ArrayList<>();
        for (ItemStack stack : required) {
            if (stack.isEmpty()) continue;
            mergeRequired(remaining, stack.copy());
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

    @Nullable
    private Source findSource(ItemStack needed, boolean storageOnly) {
        if (settings == null || storage == null) return null;
        List<BlockPos> boxes = new ArrayList<>();
        boxes.add(storage);
        if (!storageOnly) boxes.addAll(settings.inputs());
        for (BlockPos pos : boxes) {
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

    private Status perform(Plan current) {
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty() || settings == null || !settings.equals(view.settings())
                || !deviceMatches(current)) return Status.SMITH_RECHECK;
        if (!missing(List.of(current.equipment())).isEmpty() || !missing(current.materials()).isEmpty()) {
            return Status.SMITH_RECHECK;
        }
        ItemStack repaired = current.equipment().copy();
        repaired.setDamageValue(0);
        List<ItemStack> consumed = new ArrayList<>();
        consumed.add(current.equipment().copy());
        for (ItemStack material : current.materials()) consumed.add(material.copy());
        if (!inventory.canFinishKitchen(consumed, List.of(repaired))) return Status.CARRY_FULL;
        return inventory.finishKitchen(consumed, List.of(repaired), List.of(), () -> true)
                ? Status.WAITING : Status.CARRY_FULL;
    }
}
