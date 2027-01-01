package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.compat.TravelerFarmersDelight;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.inventory.TravelerMenu;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerWorksiteSetup {
    private static final Map<UUID, Draft> DRAFTS = new HashMap<>();

    private enum Selection { NONE, STORAGE, WORKPLACE, RANCH_FIRST, RANCH_SECOND, INPUT, PROCESSOR, OUTPUT, SMELTER,
        PLOT, STAND, WATER, TABLE }

    public static final class Draft {
        public final UUID token = UUID.randomUUID();
        public final UUID owner;
        public final UUID character;
        public final UUID entity;
        public final ResourceLocation dimension;
        public final int expires;
        @Nullable public final UUID site;
        public final Profession profession;
        @Nullable public BlockPos storage;
        @Nullable public BlockPos workplace;
        @Nullable public BlockPos farmMin;
        @Nullable public BlockPos farmMax;
        @Nullable public BlockPos fishingWater;
        public TravelerWorksiteSettings settings;
        public final LinkedHashSet<Long> chunks = new LinkedHashSet<>();
        private Selection selection;

        private Draft(ServerPlayer player, TravelerEntity traveler, Profession profession,
                @Nullable TravelerWorksites.View view) {
            owner = player.getUUID();
            character = traveler.getCharacterId().orElseThrow();
            entity = traveler.getUUID();
            dimension = player.level().dimension().location();
            expires = player.server.getTickCount() + 6000;
            site = view == null ? null : view.id();
            this.profession = profession;
            storage = view == null ? null : view.storage();
            workplace = view == null ? null : view.workplace();
            farmMin = view == null ? null : view.farmMin();
            farmMax = view == null ? null : view.farmMax();
            settings = view == null ? TravelerWorksiteSettings.defaults() : view.settings();
            if (profession == Profession.CHEF) {
                settings = settings.withMealOutput(storage);
            }
            if (view != null) chunks.addAll(view.chunks());
            selection = view == null ? Selection.STORAGE : Selection.NONE;
            if (profession == Profession.FARMER) {
                if (farmMin == null || farmMax == null) {
                    workplace = null;
                    farmMin = null;
                    farmMax = null;
                } else {
                    workplace = farmMin;
                }
            }
        }
    }

    private TravelerWorksiteSetup() {
    }

    @Nullable
    public static TravelerEntity managed(ServerPlayer player, int menuId) {
        return managed(player, menuId, 3);
    }

    @Nullable
    public static TravelerEntity managed(ServerPlayer player, int menuId, int tab) {
        if (!(player.containerMenu instanceof TravelerMenu menu) || menu.containerId != menuId
                || menu.getSelectedTab() != tab || !menu.stillValid(player)) {
            return null;
        }
        TravelerEntity traveler = menu.getTraveler();
        return traveler != null && traveler.canManage(player) && traveler.level() == player.level()
                && traveler.getProgression().getProfession().isLifeProfession()
                && player.distanceToSqr(traveler) <= 1024.0 ? traveler : null;
    }

    public static String begin(ServerPlayer player, TravelerEntity traveler, Profession profession,
            @Nullable TravelerWorksites.View view) {
        Profession current = traveler.getProgression().getProfession();
        if (!profession.isLifeProfession() || current != profession) {
            return "profession";
        }
        if (traveler.getCharacterId().isEmpty() || view != null
                && (!view.dimension().equals(player.level().dimension().location())
                    || !view.profession().equals(profession.id()))) {
            return "invalid";
        }
        Draft draft = new Draft(player, traveler, profession, view);
        DRAFTS.put(player.getUUID(), draft);
        if (view == null) {
            player.closeContainer();
            message(player, "select_storage");
        }
        return "";
    }

    @Nullable
    public static Draft current(ServerPlayer player, @Nullable TravelerEntity traveler) {
        Draft draft = DRAFTS.get(player.getUUID());
        if (draft == null) return null;
        if (!valid(player, draft)) {
            cancel(player);
            return null;
        }
        return traveler == null || traveler.getUUID().equals(draft.entity)
                && traveler.getCharacterId().filter(draft.character::equals).isPresent() ? draft : null;
    }

    private static boolean valid(ServerPlayer player, Draft draft) {
        if (!player.getUUID().equals(draft.owner) || !player.isAlive() || player.isSpectator()
                || player.server.getTickCount() >= draft.expires
                || !player.level().dimension().location().equals(draft.dimension)) {
            return false;
        }
        return player.serverLevel().getEntity(draft.entity) instanceof TravelerEntity traveler
                && traveler.canManage(player) && player.distanceToSqr(traveler) <= 1024.0
                && traveler.getProgression().getProfession() == draft.profession && draft.profession.isLifeProfession()
                && traveler.getCharacterId().filter(draft.character::equals).isPresent();
    }

    public static boolean selectBlock(ServerPlayer player, BlockPos pos) {
        Draft draft = current(player, null);
        if (draft == null) return false;
        var level = player.serverLevel();
        if (draft.profession == Profession.ALCHEMIST && draft.selection == Selection.WATER) {
            BlockPos water = waterPick(player, pos);
            if (water != null) pos = water;
        }
        if (!selectable(player, pos)) {
            message(player, "point_unavailable");
            return true;
        }
        if (draft.profession == Profession.RANCHER || draft.profession == Profession.CHEF
                || draft.profession == Profession.BLACKSMITH || draft.profession == Profession.ALCHEMIST) {
            return selectLifeBlock(player, draft, pos);
        }
        boolean farmer = draft.profession == Profession.FARMER;
        boolean container = !TravelerWorkInventory.containerPositions(level, pos,
                point -> selectable(player, point)).isEmpty();
        if (draft.storage == null || container && (farmer || draft.workplace != null)) {
            if (!container) {
                message(player, "storage");
                return true;
            }
            draft.storage = pos.immutable();
            draft.workplace = null;
            draft.farmMin = null;
            draft.farmMax = null;
            message(player, farmer ? "select_farm_first" : "select_workplace");
            return true;
        }
        if (farmer) {
            BlockPos corner = TravelerFarming.selectionPosition(level, pos);
            if (corner == null || level.isOutsideBuildHeight(corner)
                    || !level.getWorldBorder().isWithinBounds(corner) || !level.mayInteract(player, corner)) {
                message(player, "farm_corner");
                return true;
            }
            if (draft.farmMin == null || draft.farmMax != null) {
                draft.workplace = null;
                draft.farmMin = corner.immutable();
                draft.farmMax = null;
                message(player, "select_farm_second");
                return true;
            }
            BlockPos min = minimum(draft.farmMin, corner);
            BlockPos max = maximum(draft.farmMin, corner);
            long width = (long) max.getX() - min.getX() + 1;
            long height = (long) max.getY() - min.getY() + 1;
            long depth = (long) max.getZ() - min.getZ() + 1;
            if (width > TravelerFarming.MAX_HORIZONTAL || depth > TravelerFarming.MAX_HORIZONTAL
                    || height > TravelerFarming.MAX_HEIGHT || width * height * depth > TravelerFarming.MAX_VOLUME) {
                player.displayClientMessage(Component.translatable("message.traveler.worksite.farm_size",
                        TravelerFarming.MAX_HORIZONTAL, TravelerFarming.MAX_HEIGHT, TravelerFarming.MAX_VOLUME), true);
                return true;
            }
            draft.farmMin = min;
            draft.farmMax = max;
            draft.workplace = min;
        } else {
            draft.workplace = pos.immutable();
        }
        reopen(player, draft);
        return true;
    }

    private static boolean selectable(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && player.canInteractWithBlock(pos, 0.0) && level.mayInteract(player, pos);
    }

    /**
     * 水源选点解析：右键水面时原版射线会穿过水方块命中水底/池边，导致登记的坐标不是水源。
     * 优先用含流体射线找到视线内的水源方块/盛水炼药锅；否则在点击位置上方及周围 3×3×3 找最近的水源。
     */
    @Nullable
    private static BlockPos waterPick(ServerPlayer player, BlockPos clicked) {
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.calculateViewVector(player.getXRot(), player.getYRot())
                .scale(player.blockInteractionRange() + 1.0));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (hit.getType() == HitResult.Type.BLOCK) {
            BlockPos pos = hit.getBlockPos();
            if (selectable(player, pos) && TravelerWorksiteSettings.isAlchemyWaterSource(level.getBlockState(pos))) return pos;
        }
        BlockPos best = null;
        double bestDist = Double.MAX_VALUE;
        for (int dy = 0; dy <= 3; dy++) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = clicked.offset(dx, dy, dz);
                    if (!TravelerWorksiteSettings.isAlchemyWaterSource(level.getBlockState(candidate))
                            || !selectable(player, candidate)) continue;
                    double dist = eye.distanceToSqr(Vec3.atCenterOf(candidate));
                    if (dist < bestDist) {
                        bestDist = dist;
                        best = candidate;
                    }
                }
            }
        }
        return best;
    }

    /** 视线内直接点水面（原版方块射线 MISS 时不触发 RightClickBlock）时的水源选点入口。 */
    public static boolean selectWaterInSight(ServerPlayer player) {
        Draft draft = current(player, null);
        if (draft == null || draft.profession != Profession.ALCHEMIST || draft.selection != Selection.WATER) return false;
        ServerLevel level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 end = eye.add(player.calculateViewVector(player.getXRot(), player.getYRot())
                .scale(player.blockInteractionRange() + 1.0));
        BlockHitResult hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (hit.getType() != HitResult.Type.BLOCK) return false;
        BlockPos pos = hit.getBlockPos();
        if (!TravelerWorksiteSettings.isAlchemyWaterSource(level.getBlockState(pos))) return false;
        return selectBlock(player, pos);
    }

    private static boolean selectionContainer(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.serverLevel();
        return !(level.getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity)
                && !TravelerWorkInventory.containerPositions(level, pos, candidate -> selectable(player, candidate)).isEmpty();
    }

    private static boolean overlaps(ServerPlayer player, BlockPos first, BlockPos second) {
        List<BlockPos> positions = TravelerWorkInventory.containerPositions(player.serverLevel(), first,
                candidate -> selectable(player, candidate));
        List<BlockPos> other = TravelerWorkInventory.containerPositions(player.serverLevel(), second,
                candidate -> selectable(player, candidate));
        return first.equals(second) || positions.stream().anyMatch(other::contains);
    }

    private static boolean isAnvil(ServerLevel level, BlockPos pos) {
        return level.getBlockState(pos).is(net.minecraft.tags.BlockTags.ANVIL);
    }

    private static boolean selectLifeBlock(ServerPlayer player, Draft draft, BlockPos pos) {
        TravelerWorksiteSettings settings = draft.settings;
        boolean blacksmith = draft.profession == Profession.BLACKSMITH;
        boolean alchemist = draft.profession == Profession.ALCHEMIST;
        if (alchemist && (draft.selection == Selection.PROCESSOR || draft.selection == Selection.OUTPUT
                || draft.selection == Selection.SMELTER || draft.selection == Selection.RANCH_FIRST
                || draft.selection == Selection.RANCH_SECOND)) return true;
        switch (draft.selection) {
            case NONE -> { return false; }
            case STORAGE -> {
                if (!selectionContainer(player, pos)) {
                    message(player, "storage");
                    return true;
                }
                draft.storage = pos.immutable();
                if (draft.profession == Profession.CHEF) {
                    draft.settings = draft.settings.withMealOutput(draft.storage);
                }
                draft.selection = draft.profession == Profession.RANCHER ? Selection.RANCH_FIRST : Selection.WORKPLACE;
                message(player, draft.profession == Profession.RANCHER ? "select_ranch_first"
                        : alchemist ? "select_brew_stand" : blacksmith ? "select_anvil" : "select_workplace");
                return true;
            }
            case WORKPLACE -> {
                if (alchemist) {
                    if (!player.serverLevel().getBlockState(pos).is(Blocks.BREWING_STAND)) {
                        message(player, "brew_stand");
                        return true;
                    }
                    draft.workplace = pos.immutable();
                    TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
                    if (!alchemy.stands().contains(pos)) {
                        if (alchemy.stands().size() >= TravelerWorksiteSettings.MAX_STANDS) {
                            message(player, "stand_limit");
                            draft.workplace = null;
                            return true;
                        }
                        List<BlockPos> stands = new ArrayList<>(alchemy.stands());
                        stands.add(pos.immutable());
                        draft.settings = settings.withAlchemy(alchemy.withStands(stands));
                    }
                } else if (blacksmith) {
                    if (!isAnvil(player.serverLevel(), pos)) {
                        message(player, "anvil");
                        return true;
                    }
                    draft.workplace = pos.immutable();
                    if (!settings.processors().contains(pos)) {
                        if (settings.processors().size() >= TravelerWorksiteSettings.MAX_PROCESSORS) {
                            message(player, "processor_limit");
                            return true;
                        }
                        List<BlockPos> processors = new ArrayList<>(settings.processors());
                        processors.add(pos.immutable());
                        draft.settings = settings.withProcessors(processors);
                    }
                } else {
                    draft.workplace = pos.immutable();
                }
            }
            case RANCH_FIRST -> {
                draft.settings = new TravelerWorksiteSettings(pos, null, settings.animals(), settings.inputs(),
                        settings.processors(), settings.mealOutput(), settings.shearing(),
                        settings.eggCollection(), settings.eggHatching(), settings.cookedMeals(),
                        settings.repairThreshold(), settings.smelters(), settings.smeltItems(), settings.alchemy());
                draft.selection = Selection.RANCH_SECOND;
                message(player, "select_ranch_second");
                return true;
            }
            case RANCH_SECOND -> {
                if (settings.ranchMin() == null) return true;
                BlockPos min = minimum(settings.ranchMin(), pos), max = maximum(settings.ranchMin(), pos);
                max = TravelerWorksiteSettings.ranchTop(min, max);
                if (player.serverLevel().isOutsideBuildHeight(max) || !player.serverLevel().mayInteract(player, max)) {
                    message(player, "point_unavailable");
                    return true;
                }
                long width = (long) max.getX() - min.getX() + 1;
                long height = (long) max.getY() - min.getY() + 1;
                long depth = (long) max.getZ() - min.getZ() + 1;
                if (width > TravelerWorksiteSettings.MAX_HORIZONTAL || depth > TravelerWorksiteSettings.MAX_HORIZONTAL
                        || height > TravelerWorksiteSettings.MAX_HEIGHT || width * height * depth > TravelerConfig.RANCH_VOLUME_LIMIT.get()) {
                    message(player, "ranch_range");
                    return true;
                }
                draft.settings = new TravelerWorksiteSettings(min, max, settings.animals(), settings.inputs(),
                        settings.processors(), settings.mealOutput(), settings.shearing(),
                        settings.eggCollection(), settings.eggHatching(), settings.cookedMeals(),
                        settings.repairThreshold(), settings.smelters(), settings.smeltItems(), settings.alchemy());
                draft.workplace = min;
            }
            case INPUT -> {
                if (!selectionContainer(player, pos)) {
                    message(player, "storage");
                    return true;
                }
                int inputLimit = alchemist ? TravelerWorksiteSettings.MAX_ALCHEMY_MATERIALS
                        : TravelerWorksiteSettings.MAX_INPUTS;
                if (settings.inputs().size() >= inputLimit) {
                    message(player, alchemist ? "material_limit" : "input_limit");
                    return true;
                }
                // 炼金术师允许材料箱与炼金箱（储存箱）为同一个容器，即两箱合并。
                if (settings.mealOutput() != null && overlaps(player, pos, settings.mealOutput())
                        || settings.inputs().stream().anyMatch(input -> overlaps(player, pos, input))
                        || blacksmith && draft.storage != null && overlaps(player, pos, draft.storage)) {
                    message(player, "container_overlap");
                    return true;
                }
                List<BlockPos> inputs = new ArrayList<>(settings.inputs());
                inputs.add(pos.immutable());
                draft.settings = settings.withInputs(inputs);
            }
            case PLOT -> {
                if (!alchemist) return true;
                if (!player.serverLevel().getBlockState(pos).is(Blocks.SOUL_SAND)) {
                    message(player, "plot");
                    return true;
                }
                TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
                if (alchemy.plots().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (alchemy.plots().size() >= TravelerWorksiteSettings.MAX_PLOTS) {
                    message(player, "plot_limit");
                    return true;
                }
                List<BlockPos> plots = new ArrayList<>(alchemy.plots());
                plots.add(pos.immutable());
                draft.settings = settings.withAlchemy(alchemy.withPlots(plots));
            }
            case STAND -> {
                if (!alchemist) return true;
                if (!player.serverLevel().getBlockState(pos).is(Blocks.BREWING_STAND)) {
                    message(player, "brew_stand");
                    return true;
                }
                TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
                if (alchemy.stands().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (alchemy.stands().size() >= TravelerWorksiteSettings.MAX_STANDS) {
                    message(player, "stand_limit");
                    return true;
                }
                List<BlockPos> stands = new ArrayList<>(alchemy.stands());
                stands.add(pos.immutable());
                draft.settings = settings.withAlchemy(alchemy.withStands(stands));
            }
            case WATER -> {
                if (!alchemist) return true;
                if (!TravelerWorksiteSettings.isAlchemyWaterSource(player.serverLevel().getBlockState(pos))) {
                    message(player, "water_source");
                    return true;
                }
                TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
                if (alchemy.waters().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (alchemy.waters().size() >= TravelerWorksiteSettings.MAX_WATERS) {
                    message(player, "water_limit");
                    return true;
                }
                List<BlockPos> waters = new ArrayList<>(alchemy.waters());
                waters.add(pos.immutable());
                draft.settings = settings.withAlchemy(alchemy.withWaters(waters));
            }
            case TABLE -> {
                if (!alchemist) return true;
                if (!player.serverLevel().getBlockState(pos).is(Blocks.CRAFTING_TABLE)) {
                    message(player, "crafting_table");
                    return true;
                }
                TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
                if (alchemy.tables().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (alchemy.tables().size() >= TravelerWorksiteSettings.MAX_TABLES) {
                    message(player, "table_limit");
                    return true;
                }
                List<BlockPos> tables = new ArrayList<>(alchemy.tables());
                tables.add(pos.immutable());
                draft.settings = settings.withAlchemy(alchemy.withTables(tables));
            }
            case PROCESSOR -> {
                if (blacksmith) {
                    if (!isAnvil(player.serverLevel(), pos)) {
                        message(player, "anvil");
                        return true;
                    }
                } else {
                    var state = player.serverLevel().getBlockState(pos);
                    if (!state.is(Blocks.FURNACE) && !state.is(Blocks.SMOKER) && !state.is(Blocks.CRAFTING_TABLE)
                            && !TravelerFarmersDelight.isCookingPot(state)
                            && !TravelerFarmersDelight.isCuttingBoard(state)) {
                        message(player, "processor");
                        return true;
                    }
                    if ((state.is(Blocks.FURNACE) || state.is(Blocks.BLAST_FURNACE))
                            && TravelerWorksites.get(player.serverLevel()).smelterConflictsWithBlacksmith(
                                    draft.owner, player.serverLevel().dimension().location(), pos, draft.site)) {
                        message(player, "smelter_shared");
                        return true;
                    }
                }
                if (settings.processors().size() >= TravelerWorksiteSettings.MAX_PROCESSORS) {
                    message(player, "processor_limit");
                    return true;
                }
                if (settings.processors().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                List<BlockPos> processors = new ArrayList<>(settings.processors());
                processors.add(pos.immutable());
                draft.settings = settings.withProcessors(processors);
            }
            case OUTPUT -> {
                if (blacksmith) return true;
                if (!selectionContainer(player, pos)) {
                    message(player, "storage");
                    return true;
                }
                if (settings.inputs().stream().anyMatch(input -> overlaps(player, pos, input))) {
                    message(player, "container_overlap");
                    return true;
                }
                draft.settings = new TravelerWorksiteSettings(settings.ranchMin(), settings.ranchMax(), settings.animals(),
                        settings.inputs(), settings.processors(), pos, settings.shearing(),
                        settings.eggCollection(), settings.eggHatching(), settings.cookedMeals(),
                        settings.repairThreshold(), settings.smelters(), settings.smeltItems(), settings.alchemy());
            }
            case SMELTER -> {
                if (!blacksmith) return true;
                ServerLevel level = player.serverLevel();
                var state = level.getBlockState(pos);
                if (!state.is(Blocks.FURNACE) && !state.is(Blocks.BLAST_FURNACE)) {
                    message(player, "smelter");
                    return true;
                }
                if (settings.smelters().contains(pos)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (settings.smelters().size() >= TravelerWorksiteSettings.MAX_SMELTERS) {
                    message(player, "smelter_limit");
                    return true;
                }
                if (settings.inputs().stream().anyMatch(input -> overlaps(player, pos, input))
                        || draft.storage != null && overlaps(player, pos, draft.storage)) {
                    message(player, "container_overlap");
                    return true;
                }
                if (TravelerWorksites.get(level).smelterConflictsWithChef(draft.owner,
                        level.dimension().location(), pos, draft.site)) {
                    message(player, "smelter_shared");
                    return true;
                }
                List<BlockPos> smelters = new ArrayList<>(settings.smelters());
                smelters.add(pos.immutable());
                draft.settings = settings.withSmelters(smelters);
            }
        }
        draft.selection = Selection.NONE;
        reopen(player, draft);
        return true;
    }

    static String configureOrderPotion(ServerPlayer player, TravelerEntity traveler, int formOrdinal, ResourceLocation potion) {
        Draft draft = current(player, traveler);
        if (draft == null) return "expired";
        if (draft.profession != Profession.ALCHEMIST) return "profession";
        var forms = TravelerWorksiteSettings.PotionForm.values();
        if (formOrdinal < 0 || formOrdinal >= forms.length) return "order_invalid";
        var form = forms[formOrdinal];
        var holder = net.minecraft.core.registries.BuiltInRegistries.POTION.getHolder(
                ResourceKey.create(Registries.POTION, potion));
        if (holder.isEmpty()) return "order_invalid";
        ItemStack stack = net.minecraft.world.item.alchemy.PotionContents.createItemStack(form.item, holder.get());
        if (!TravelerAlchemy.isBrewable(player.serverLevel(), stack)) return "order_invalid";
        var alchemy = draft.settings.alchemy();
        if (alchemy.orderIndex(form, potion) >= 0) return "";
        List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(alchemy.orders());
        if (orders.size() >= TravelerWorksiteSettings.MAX_ORDERS) return "order_limit";
        orders.add(new TravelerWorksiteSettings.PotionOrder(form, potion, TravelerWorksiteSettings.DEFAULT_POTION_TARGET));
        draft.settings = draft.settings.withAlchemy(alchemy.withOrders(orders));
        return "";
    }

    static String configureCookedMeal(ServerPlayer player, TravelerEntity traveler, boolean add, ResourceLocation meal) {
        Draft draft = current(player, traveler);
        if (draft == null || draft.storage == null || draft.workplace == null) return "expired";
        if (draft.profession != Profession.CHEF) return "profession";
        List<ResourceLocation> meals = new ArrayList<>(draft.settings.cookedMeals());
        if (add) {
            if (meals.contains(meal)) return "";
            if (meals.size() >= TravelerWorksiteSettings.MAX_COOKED_MEALS) return "cooked_meal_limit";
            if (!TravelerWorksiteSettings.cookingChoices(traveler).contains(meal)) return "cooked_meal_invalid";
            meals.add(meal);
        } else if (!meals.remove(meal)) {
            return "cooked_meal_invalid";
        }
        draft.settings = draft.settings.withCookedMeals(meals);
        return "";
    }

    static String configureSmeltItem(ServerPlayer player, TravelerEntity traveler, boolean add, ResourceLocation item) {
        Draft draft = current(player, traveler);
        if (draft == null || draft.storage == null || draft.workplace == null) return "expired";
        if (draft.profession != Profession.BLACKSMITH) return "profession";
        List<ResourceLocation> items = new ArrayList<>(draft.settings.smeltItems());
        if (add) {
            if (items.contains(item)) return "";
            if (items.size() >= TravelerWorksiteSettings.MAX_SMELT_ITEMS) return "smelt_item_limit";
            if (!TravelerWorksiteSettings.smeltingChoices(traveler).contains(item)) return "smelt_item_invalid";
            for (ResourceLocation existing : items) {
                if (TravelerWorksiteSettings.sameSmeltChain(player.serverLevel().getRecipeManager(),
                        traveler.registryAccess(), existing, item)) return "smelt_chain";
            }
            items.add(item);
        } else if (!items.remove(item)) {
            return "smelt_item_invalid";
        }
        draft.settings = draft.settings.withSmeltItems(items);
        return "";
    }

    public static String configure(ServerPlayer player, TravelerEntity traveler, int action, int index) {
        Draft draft = current(player, traveler);
        if (draft == null) return "expired";
        if (draft.profession != Profession.RANCHER && draft.profession != Profession.CHEF
                && draft.profession != Profession.BLACKSMITH && draft.profession != Profession.ALCHEMIST) return "profession";
        TravelerWorksiteSettings settings = draft.settings;
        boolean blacksmith = draft.profession == Profession.BLACKSMITH;
        boolean alchemist = draft.profession == Profession.ALCHEMIST;
        switch (action) {
            case TravelerWorksiteNetwork.ADD_INPUT -> draft.selection = Selection.INPUT;
            case TravelerWorksiteNetwork.ADD_PROCESSOR -> {
                if (draft.profession != Profession.CHEF && !blacksmith) return "profession";
                draft.selection = Selection.PROCESSOR;
            }
            case TravelerWorksiteNetwork.ADD_PLOT -> {
                if (!alchemist) return "profession";
                draft.selection = Selection.PLOT;
            }
            case TravelerWorksiteNetwork.ADD_STAND -> {
                if (!alchemist) return "profession";
                draft.selection = Selection.STAND;
            }
            case TravelerWorksiteNetwork.ADD_WATER -> {
                if (!alchemist) return "profession";
                draft.selection = Selection.WATER;
            }
            case TravelerWorksiteNetwork.ADD_TABLE -> {
                if (!alchemist) return "profession";
                draft.selection = Selection.TABLE;
            }
            case TravelerWorksiteNetwork.REMOVE_PLOT, TravelerWorksiteNetwork.REMOVE_STAND,
                    TravelerWorksiteNetwork.REMOVE_WATER, TravelerWorksiteNetwork.REMOVE_TABLE -> {
                if (!alchemist) return "profession";
                var alchemy = settings.alchemy();
                if (action == TravelerWorksiteNetwork.REMOVE_PLOT) {
                    List<BlockPos> plots = new ArrayList<>(alchemy.plots());
                    if (index < 0 || index >= plots.size()) return "invalid";
                    plots.remove(index);
                    draft.settings = settings.withAlchemy(alchemy.withPlots(plots));
                } else if (action == TravelerWorksiteNetwork.REMOVE_STAND) {
                    List<BlockPos> stands = new ArrayList<>(alchemy.stands());
                    if (index < 0 || index >= stands.size()) return "invalid";
                    if (draft.workplace != null && stands.get(index).equals(draft.workplace)) return "stand_workplace";
                    stands.remove(index);
                    draft.settings = settings.withAlchemy(alchemy.withStands(stands));
                } else if (action == TravelerWorksiteNetwork.REMOVE_WATER) {
                    List<BlockPos> waters = new ArrayList<>(alchemy.waters());
                    if (index < 0 || index >= waters.size()) return "invalid";
                    waters.remove(index);
                    draft.settings = settings.withAlchemy(alchemy.withWaters(waters));
                } else {
                    List<BlockPos> tables = new ArrayList<>(alchemy.tables());
                    if (index < 0 || index >= tables.size()) return "invalid";
                    tables.remove(index);
                    draft.settings = settings.withAlchemy(alchemy.withTables(tables));
                }
                return "";
            }
            case TravelerWorksiteNetwork.POTION_TOGGLE -> {
                if (!alchemist) return "profession";
                if (index < 0 || index >= com.traveler.entity.TravelerProgression.ALCHEMY_POTION_SERIES.size()) {
                    return "invalid";
                }
                ResourceLocation potion = com.traveler.entity.TravelerProgression.ALCHEMY_POTION_SERIES.get(index);
                var alchemy = settings.alchemy();
                List<TravelerWorksiteSettings.PotionRule> rules = new ArrayList<>(alchemy.potions());
                var existing = alchemy.rule(potion);
                if (existing != null) {
                    rules.remove(existing);
                } else {
                    if (rules.size() >= TravelerWorksiteSettings.MAX_POTIONS) return "potion_limit";
                    if (!traveler.getProgression().isAlchemyPotionUnlocked(potion)) return "potion_locked";
                    rules.add(new TravelerWorksiteSettings.PotionRule(potion, TravelerWorksiteSettings.DEFAULT_POTION_TARGET));
                }
                draft.settings = settings.withAlchemy(alchemy.withPotions(rules));
                return "";
            }
            case TravelerWorksiteNetwork.POTION_TARGET_DOWN, TravelerWorksiteNetwork.POTION_TARGET_UP -> {
                if (!alchemist) return "profession";
                var alchemy = settings.alchemy();
                List<TravelerWorksiteSettings.PotionRule> rules = new ArrayList<>(alchemy.potions());
                if (index < 0 || index >= rules.size()) return "invalid";
                var rule = rules.get(index);
                int delta = action == TravelerWorksiteNetwork.POTION_TARGET_UP
                        ? TravelerWorksiteSettings.POTION_TARGET_STEP : -TravelerWorksiteSettings.POTION_TARGET_STEP;
                int next = Math.clamp(rule.target() + delta, TravelerWorksiteSettings.MIN_POTION_TARGET,
                        TravelerWorksiteSettings.MAX_POTION_TARGET);
                rules.set(index, new TravelerWorksiteSettings.PotionRule(rule.potion(), next));
                draft.settings = settings.withAlchemy(alchemy.withPotions(rules));
                return "";
            }
            case TravelerWorksiteNetwork.ORDER_ADD_FROM_HAND -> {
                if (!alchemist) return "profession";
                ItemStack held = player.getMainHandItem();
                var form = TravelerWorksiteSettings.PotionForm.fromItem(held);
                ResourceLocation potion = form == null ? null : TravelerAlchemy.potionId(held);
                if (form == null || potion == null) return "order_held";
                if (net.minecraft.core.registries.BuiltInRegistries.POTION.getOptional(
                        ResourceKey.create(Registries.POTION, potion)).isEmpty()) return "order_invalid";
                var alchemy = settings.alchemy();
                if (alchemy.orderIndex(form, potion) >= 0) return "order_exists";
                List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(alchemy.orders());
                if (orders.size() >= TravelerWorksiteSettings.MAX_ORDERS) return "order_limit";
                orders.add(new TravelerWorksiteSettings.PotionOrder(form, potion, TravelerWorksiteSettings.DEFAULT_POTION_TARGET));
                draft.settings = settings.withAlchemy(alchemy.withOrders(orders));
                return "";
            }
            case TravelerWorksiteNetwork.ORDER_REMOVE -> {
                if (!alchemist) return "profession";
                var alchemy = settings.alchemy();
                List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(alchemy.orders());
                if (index < 0 || index >= orders.size()) return "invalid";
                orders.remove(index);
                draft.settings = settings.withAlchemy(alchemy.withOrders(orders));
                return "";
            }
            case TravelerWorksiteNetwork.ORDER_TARGET_DOWN, TravelerWorksiteNetwork.ORDER_TARGET_UP -> {
                if (!alchemist) return "profession";
                var alchemy = settings.alchemy();
                List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(alchemy.orders());
                if (index < 0 || index >= orders.size()) return "invalid";
                var order = orders.get(index);
                int delta = action == TravelerWorksiteNetwork.ORDER_TARGET_UP
                        ? TravelerWorksiteSettings.POTION_TARGET_STEP : -TravelerWorksiteSettings.POTION_TARGET_STEP;
                int next = Math.clamp(order.target() + delta, TravelerWorksiteSettings.MIN_POTION_TARGET,
                        TravelerWorksiteSettings.MAX_POTION_TARGET);
                orders.set(index, new TravelerWorksiteSettings.PotionOrder(order.form(), order.potion(), next));
                draft.settings = settings.withAlchemy(alchemy.withOrders(orders));
                return "";
            }
            case TravelerWorksiteNetwork.ADD_SMELTER -> {
                if (!blacksmith) return "profession";
                draft.selection = Selection.SMELTER;
            }
            case TravelerWorksiteNetwork.REMOVE_SMELTER -> {
                if (!blacksmith) return "profession";
                List<BlockPos> smelters = new ArrayList<>(settings.smelters());
                if (index < 0 || index >= smelters.size()) return "invalid";
                smelters.remove(index);
                draft.settings = settings.withSmelters(smelters);
                return "";
            }
            case TravelerWorksiteNetwork.SELECT_OUTPUT -> {
                if (draft.profession == Profession.CHEF || blacksmith) return "invalid";
                draft.selection = Selection.OUTPUT;
            }
            case TravelerWorksiteNetwork.SELECT_RANCH -> {
                if (draft.profession != Profession.RANCHER) return "profession";
                draft.selection = Selection.RANCH_FIRST;
            }
            case TravelerWorksiteNetwork.REMOVE_INPUT, TravelerWorksiteNetwork.REMOVE_PROCESSOR -> {
                boolean input = action == TravelerWorksiteNetwork.REMOVE_INPUT;
                List<BlockPos> points = new ArrayList<>(input ? settings.inputs() : settings.processors());
                if (index < 0 || index >= points.size()) return "invalid";
                if (!input && blacksmith && points.get(index).equals(draft.workplace)) return "anvil_workplace";
                points.remove(index);
                draft.settings = input ? settings.withInputs(points) : settings.withProcessors(points);
                return "";
            }
            case TravelerWorksiteNetwork.CLEAR_OUTPUT -> {
                if (draft.profession == Profession.CHEF || blacksmith || alchemist) return "invalid";
                draft.settings = new TravelerWorksiteSettings(settings.ranchMin(), settings.ranchMax(), settings.animals(),
                        settings.inputs(), settings.processors(), null, settings.shearing(),
                        settings.eggCollection(), settings.eggHatching(), settings.cookedMeals(),
                        settings.repairThreshold(), settings.smelters(), settings.smeltItems(), settings.alchemy());
                return "";
            }
            case TravelerWorksiteNetwork.REPAIR_THRESHOLD_DOWN, TravelerWorksiteNetwork.REPAIR_THRESHOLD_UP -> {
                if (!blacksmith) return "profession";
                int delta = action == TravelerWorksiteNetwork.REPAIR_THRESHOLD_UP
                        ? TravelerWorksiteSettings.REPAIR_THRESHOLD_STEP : -TravelerWorksiteSettings.REPAIR_THRESHOLD_STEP;
                int next = Math.clamp(settings.repairThreshold() + delta,
                        TravelerWorksiteSettings.MIN_REPAIR_THRESHOLD, TravelerWorksiteSettings.MAX_REPAIR_THRESHOLD);
                draft.settings = settings.withRepairThreshold(next);
                return "";
            }
            default -> { return "invalid"; }
        }
        player.closeContainer();
        message(player, switch (draft.selection) {
            case INPUT -> alchemist ? "select_material" : "select_input";
            case PROCESSOR -> blacksmith ? "select_anvil" : "select_processor";
            case SMELTER -> "select_smelter";
            case OUTPUT -> "select_output";
            case PLOT -> "select_plot";
            case STAND -> "select_brew_stand";
            case WATER -> "select_water";
            case TABLE -> "select_crafting_table";
            default -> "select_ranch_first";
        });
        return "";
    }

    private static BlockPos minimum(BlockPos first, BlockPos second) {
        return new BlockPos(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()));
    }

    private static BlockPos maximum(BlockPos first, BlockPos second) {
        return new BlockPos(Math.max(first.getX(), second.getX()), Math.max(first.getY(), second.getY()),
                Math.max(first.getZ(), second.getZ()));
    }

    private static void reopen(ServerPlayer player, Draft draft) {
        if (player.serverLevel().getEntity(draft.entity) instanceof TravelerEntity traveler) {
            if (draft.profession == Profession.CHEF) {
                TravelerMenu.openKitchenSkills(player, traveler);
            } else if (draft.profession == Profession.BLACKSMITH) {
                TravelerMenu.openBlacksmithSkills(player, traveler);
            } else if (draft.profession == Profession.ALCHEMIST) {
                TravelerMenu.openAlchemistSkills(player, traveler);
            } else {
                TravelerMenu.openWorksite(player, traveler);
            }
        }
    }

    public static boolean reselect(ServerPlayer player, TravelerEntity traveler) {
        Draft draft = current(player, traveler);
        if (draft == null) return false;
        draft.storage = null;
        draft.workplace = null;
        draft.farmMin = null;
        draft.farmMax = null;
        draft.settings = TravelerWorksiteSettings.defaults().withCookedMeals(draft.settings.cookedMeals())
                .withRepairThreshold(draft.settings.repairThreshold())
                .withSmeltItems(draft.settings.smeltItems())
                .withAlchemy(new TravelerWorksiteSettings.Alchemy(List.of(), List.of(), List.of(), List.of(),
                        draft.settings.alchemy().potions(), List.of()));
        draft.chunks.clear();
        draft.selection = Selection.STORAGE;
        player.closeContainer();
        message(player, "select_storage");
        return true;
    }

    public static boolean cancel(ServerPlayer player) {
        return DRAFTS.remove(player.getUUID()) != null;
    }

    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        DRAFTS.remove(event.getEntity().getUUID());
    }

    public static void onDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        DRAFTS.remove(event.getEntity().getUUID());
    }

    public static void onTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 == 0) {
            DRAFTS.values().removeIf(draft -> {
                ServerPlayer player = event.getServer().getPlayerList().getPlayer(draft.owner);
                return player == null || !valid(player, draft);
            });
        }
    }

    private static void message(ServerPlayer player, String suffix) {
        player.displayClientMessage(Component.translatable("message.traveler.worksite." + suffix), true);
    }
}
