package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.neoforged.neoforge.event.EventHooks;

public final class TravelerFarming {
    public static final int MAX_HORIZONTAL = 32;
    public static final int MAX_HEIGHT = 8;
    public static final int MAX_VOLUME = 4096;
    private static final String KIND = "crop";
    private static final int REVIEW_BUDGET = 32;

    public record Range(BlockPos min, BlockPos max) {
        public Range {
            min = min.immutable();
            max = max.immutable();
        }

        public boolean contains(BlockPos pos) {
            return pos.getX() >= min.getX() && pos.getX() <= max.getX()
                    && pos.getY() >= min.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= min.getZ() && pos.getZ() <= max.getZ();
        }

        public int volume() {
            return (max.getX() - min.getX() + 1) * (max.getY() - min.getY() + 1)
                    * (max.getZ() - min.getZ() + 1);
        }

        private BlockPos position(int cursor) {
            int width = max.getX() - min.getX() + 1;
            int depth = max.getZ() - min.getZ() + 1;
            return min.offset(cursor % width, cursor / (width * depth), cursor / width % depth);
        }
    }

    private enum Crop {
        WHEAT(Blocks.WHEAT, Items.WHEAT_SEEDS, null, null, Type.STANDARD),
        CARROT(Blocks.CARROTS, Items.CARROT, null, null, Type.STANDARD),
        POTATO(Blocks.POTATOES, Items.POTATO, null, null, Type.STANDARD),
        BEETROOT(Blocks.BEETROOTS, Items.BEETROOT_SEEDS, null, null, Type.STANDARD),
        CABBAGE(null, null, "farmersdelight:cabbages", "farmersdelight:cabbage_seeds", Type.STANDARD),
        ONION(null, null, "farmersdelight:onions", "farmersdelight:onion", Type.STANDARD),
        TOMATO(null, null, "farmersdelight:tomatoes", "farmersdelight:tomato_seeds", Type.TOMATO),
        RICE(null, null, "farmersdelight:rice", "farmersdelight:rice", Type.RICE);

        private enum Type { STANDARD, TOMATO, RICE }

        private static final String BUDDING_TOMATOES = "farmersdelight:budding_tomatoes";
        private static final String RICE_PANICLES = "farmersdelight:rice_panicles";
        private static final String TOMATO_ITEM = "farmersdelight:tomato";
        private static final String ROTTEN_TOMATO_ITEM = "farmersdelight:rotten_tomato";
        private static final String PICK_TOMATOES_SOUND = "farmersdelight:block.tomatoes.pick_tomatoes";

        @Nullable private final Block fixedBlock;
        @Nullable private final Item fixedSeed;
        @Nullable private final ResourceLocation blockId;
        @Nullable private final ResourceLocation seedId;
        private final Type type;

        Crop(@Nullable Block block, @Nullable Item seed, @Nullable String blockId, @Nullable String seedId, Type type) {
            this.fixedBlock = block;
            this.fixedSeed = seed;
            this.blockId = blockId == null ? null : ResourceLocation.parse(blockId);
            this.seedId = seedId == null ? null : ResourceLocation.parse(seedId);
            this.type = type;
        }

        private Block block() {
            return fixedBlock != null ? fixedBlock : BuiltInRegistries.BLOCK.get(blockId);
        }

        private Item seed() {
            return fixedSeed != null ? fixedSeed : BuiltInRegistries.ITEM.get(seedId);
        }

        private boolean available() {
            if (block() == Blocks.AIR || seed() == Items.AIR) return false;
            if (type == Type.TOMATO && buddingBlock() == Blocks.AIR) return false;
            if (type == Type.RICE && panicleBlock() == Blocks.AIR) return false;
            return true;
        }

        @Nullable
        private CropBlock cropBlock() {
            return block() instanceof CropBlock crop ? crop : null;
        }

        private Block buddingBlock() {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(BUDDING_TOMATOES));
        }

        private Block panicleBlock() {
            return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(RICE_PANICLES));
        }

        private boolean isPanicle(BlockState state) {
            return type == Type.RICE && panicleBlock() != Blocks.AIR && state.is(panicleBlock());
        }

        private boolean isPlant(BlockState state) {
            return available() && (state.is(block()) || type == Type.TOMATO && state.is(buddingBlock()));
        }

        private boolean mature(BlockState state) {
            if (type == Type.RICE) return false;
            CropBlock crop = cropBlock();
            return crop != null && state.is(block()) && crop.isMaxAge(state);
        }

        private BlockState plantState() {
            if (type == Type.TOMATO) return ageZero(buddingBlock().defaultBlockState());
            if (type == Type.RICE) return ageZero(block().defaultBlockState());
            CropBlock crop = cropBlock();
            return crop == null ? Blocks.AIR.defaultBlockState() : crop.getStateForAge(0);
        }

        private BlockState resetState() {
            CropBlock crop = cropBlock();
            return crop == null ? ageZero(block().defaultBlockState()) : crop.getStateForAge(0);
        }

        private BlockState panicleResetState() {
            Block panicle = panicleBlock();
            return panicle instanceof CropBlock crop ? crop.getStateForAge(0) : ageZero(panicle.defaultBlockState());
        }

        private static BlockState ageZero(BlockState state) {
            for (var property : state.getProperties()) {
                if (property instanceof IntegerProperty integer && property.getName().equals("age")) {
                    return state.setValue(integer, 0);
                }
            }
            return state;
        }

        private boolean canPlant(ServerLevel level, BlockPos pos) {
            if (!available()) return false;
            if (type == Type.RICE) {
                FluidState fluid = level.getFluidState(pos);
                return fluid.is(FluidTags.WATER) && fluid.getAmount() == 8
                        && level.getBlockState(pos.below()).is(BlockTags.DIRT)
                        && plantState().canSurvive(level, pos);
            }
            return farmland(level.getBlockState(pos.below())) && plantState().canSurvive(level, pos);
        }

        private List<ItemStack> tomatoHarvestDrops(ServerLevel level) {
            List<ItemStack> drops = new ArrayList<>(2);
            Item tomato = BuiltInRegistries.ITEM.get(ResourceLocation.parse(TOMATO_ITEM));
            if (tomato != Items.AIR) drops.add(new ItemStack(tomato, 1 + level.random.nextInt(2)));
            if (level.random.nextFloat() < 0.05F) {
                Item rotten = BuiltInRegistries.ITEM.get(ResourceLocation.parse(ROTTEN_TOMATO_ITEM));
                if (rotten != Items.AIR) drops.add(new ItemStack(rotten));
            }
            return drops;
        }

        private SoundEvent pickSound() {
            return BuiltInRegistries.SOUND_EVENT.getOptional(ResourceLocation.parse(PICK_TOMATOES_SOUND))
                    .orElse(SoundEvents.SWEET_BERRY_BUSH_PICK_BERRIES);
        }

        @Nullable
        private static Crop of(BlockState state) {
            for (Crop crop : values()) {
                if (crop.isPlant(state)) return crop;
            }
            return null;
        }
    }

    private static final class Farm {
        private final UUID site;
        private final ResourceLocation dimension;
        private final Range range;
        private final Map<Long, Crop> plots = new HashMap<>();
        private int cursor;

        private Farm(UUID site, ResourceLocation dimension, Range range) {
            this.site = site;
            this.dimension = dimension;
            this.range = range;
        }
    }

    private record Cell(UUID site, BlockPos pos) {
        private Cell {
            pos = pos.immutable();
        }
    }

    private record Harvest(BlockState before, BlockState targetBefore, BlockPos changePos, Crop crop, ItemStack tool,
            ItemStack preferredSeed, boolean harvesting, boolean dropsEnabled, boolean replant) { }

    private final TravelerWorksites sites;
    private final Map<UUID, Farm> farms = new LinkedHashMap<>();
    private final ArrayDeque<UUID> scans = new ArrayDeque<>();
    private final ArrayDeque<Cell> reviews = new ArrayDeque<>();
    private final ArrayDeque<Cell> changes = new ArrayDeque<>();
    private final Set<Cell> changed = new HashSet<>();

    TravelerFarming(TravelerWorksites sites) {
        this.sites = sites;
        sites.tasks().validator(KIND, this::actionable);
    }

    public static void registerAction() {
        TravelerWorkAction.register(KIND, new Action());
    }

    @Nullable
    public static Range range(@Nullable BlockPos first, @Nullable BlockPos second) {
        if (first == null || second == null) return null;
        long width = Math.abs((long) first.getX() - second.getX()) + 1;
        long height = Math.abs((long) first.getY() - second.getY()) + 1;
        long depth = Math.abs((long) first.getZ() - second.getZ()) + 1;
        if (width > MAX_HORIZONTAL || depth > MAX_HORIZONTAL || height > MAX_HEIGHT
                || width * height * depth > MAX_VOLUME) return null;
        return new Range(new BlockPos(Math.min(first.getX(), second.getX()), Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ())), new BlockPos(Math.max(first.getX(), second.getX()),
                Math.max(first.getY(), second.getY()), Math.max(first.getZ(), second.getZ())));
    }

    @Nullable
    public static BlockPos selectionPosition(ServerLevel level, BlockPos clicked) {
        if (!loaded(level, clicked)) return null;
        BlockState state = level.getBlockState(clicked);
        BlockPos pos;
        if (farmland(state)) {
            pos = clicked.above();
        } else if (Crop.of(state) != null) {
            pos = clicked;
        } else if (Crop.RICE.available() && Crop.RICE.isPanicle(state)) {
            pos = clicked.below();
        } else if (Crop.RICE.canPlant(level, clicked) && !state.is(Crop.RICE.block())) {
            // 空水田（一格深水源、下方为泥土类方块）也可作为水稻田范围角点。
            pos = clicked;
        } else {
            pos = null;
        }
        return pos != null && loaded(level, pos) && loaded(level, pos.below()) ? pos.immutable() : null;
    }

    public void configure(UUID site, ResourceLocation dimension, @Nullable BlockPos min, @Nullable BlockPos max) {
        Range range = range(min, max);
        Farm previous = farms.get(site);
        if (previous != null && previous.dimension.equals(dimension) && previous.range.equals(range)) return;
        remove(site);
        if (range != null) {
            farms.put(site, new Farm(site, dimension, range));
            scans.addLast(site);
        }
    }

    public void remove(UUID site) {
        farms.remove(site);
        scans.removeIf(site::equals);
        reviews.removeIf(cell -> cell.site().equals(site));
        changes.removeIf(cell -> cell.site().equals(site));
        changed.removeIf(cell -> cell.site().equals(site));
    }

    public boolean contains(UUID site, ResourceLocation dimension, BlockPos pos) {
        Farm farm = farms.get(site);
        return farm != null && farm.dimension.equals(dimension) && farm.range.contains(pos);
    }

    public void changed(ResourceLocation dimension, BlockPos pos) {
        for (Farm farm : farms.values()) {
            if (!farm.dimension.equals(dimension)) continue;
            for (BlockPos point : List.of(pos, pos.above(), pos.below())) {
                if (farm.range.contains(point)) {
                    Cell cell = new Cell(farm.site, point);
                    if (changed.add(cell)) {
                        changes.addLast(cell);
                        sites.setDirty();
                    }
                }
            }
        }
    }

    public void tick(MinecraftServer server, int registrationBudget) {
        for (int i = 0; i < registrationBudget; i++) {
            if (!changes.isEmpty() && (i % 2 == 0 || scans.isEmpty())) {
                Cell cell = changes.removeFirst();
                if (review(server, cell)) {
                    changed.remove(cell);
                    sites.setDirty();
                } else {
                    changes.addLast(cell);
                }
            } else if (!scans.isEmpty()) {
                UUID id = scans.removeFirst();
                Farm farm = farms.get(id);
                if (farm == null || farm.cursor >= farm.range.volume()) continue;
                BlockPos pos = farm.range.position(farm.cursor);
                Cell cell = new Cell(id, pos);
                if (!review(server, cell) && changed.add(cell)) changes.addLast(cell);
                farm.cursor++;
                sites.setDirty();
                if (farm.cursor < farm.range.volume()) scans.addLast(id);
            } else {
                break;
            }
        }
    }

    int reviewBudget() {
        return Math.min(REVIEW_BUDGET / 2, reviews.size());
    }

    void review(MinecraftServer server, int budget) {
        int count = Math.min(budget, reviews.size());
        for (int i = 0; i < count; i++) {
            Cell cell = reviews.removeFirst();
            Farm farm = farms.get(cell.site());
            if (farm == null || !farm.plots.containsKey(cell.pos().asLong())) continue;
            reviews.addLast(cell);
            review(server, cell);
        }
    }

    private static boolean riceMature(ServerLevel level, BlockPos lowerPos) {
        BlockPos upperPos = lowerPos.above();
        if (level.isOutsideBuildHeight(upperPos)) return false;
        BlockState upper = level.getBlockState(upperPos);
        Block panicle = Crop.RICE.panicleBlock();
        return panicle instanceof CropBlock crop && upper.is(panicle) && crop.isMaxAge(upper);
    }

    private boolean review(MinecraftServer server, Cell cell) {
        Farm farm = farms.get(cell.site());
        if (farm == null || !farm.range.contains(cell.pos())) return true;
        ServerLevel level = level(server, farm.dimension);
        if (level == null || !ticking(level, cell.pos()) || !loaded(level, cell.pos().below())) return false;
        BlockPos pos = cell.pos();
        long key = pos.asLong();
        BlockState state = level.getBlockState(pos);
        Crop actual = Crop.of(state);
        Crop remembered = farm.plots.get(key);
        if (Crop.RICE.available() && (actual == Crop.RICE || remembered == Crop.RICE)) {
            // 水稻以上下两格表示：剧情只在下方格登记图块，上方落穗格由下方格联动处理。
            if (Crop.RICE.isPanicle(state)) return true;
            if (!level.getBlockState(pos.below()).is(BlockTags.DIRT)) {
                if (farm.plots.containsKey(key)) {
                    farm.plots.remove(key);
                    reviews.remove(cell);
                    sites.setDirty();
                }
                sites.tasks().withdraw(farm.site, farm.dimension, pos);
                return true;
            }
            boolean lower = state.is(Crop.RICE.block());
            Crop crop = lower || state.isAir() || state.getFluidState().is(FluidTags.WATER) ? Crop.RICE : null;
            boolean existed = farm.plots.containsKey(key);
            if (!existed || remembered != crop) {
                farm.plots.put(key, crop);
                if (!existed) reviews.addLast(cell);
                sites.setDirty();
            }
            if (crop == Crop.RICE && (lower ? riceMature(level, pos) : Crop.RICE.canPlant(level, pos))) {
                sites.tasks().offer(farm.site, farm.dimension, pos, KIND);
            } else {
                sites.tasks().withdraw(farm.site, farm.dimension, pos);
            }
            return true;
        }
        if (!farmland(level.getBlockState(pos.below()))) {
            if (farm.plots.containsKey(key)) {
                farm.plots.remove(key);
                reviews.remove(cell);
                sites.setDirty();
            }
            sites.tasks().withdraw(farm.site, farm.dimension, pos);
            return true;
        }
        Crop crop = actual != null ? actual : state.isAir() ? remembered : null;
        boolean existed = farm.plots.containsKey(key);
        if (!existed || remembered != crop) {
            farm.plots.put(key, crop);
            if (!existed) reviews.addLast(cell);
            sites.setDirty();
        }
        if (crop != null && crop.available() && (state.isAir() || crop.mature(state))) {
            sites.tasks().offer(farm.site, farm.dimension, pos, KIND);
        } else {
            sites.tasks().withdraw(farm.site, farm.dimension, pos);
        }
        return true;
    }

    private boolean actionable(ServerLevel level, TravelerWorkTasks.Target target) {
        Farm farm = farms.get(target.site());
        if (farm == null || !farm.dimension.equals(target.dimension()) || !farm.range.contains(target.pos())
                || !ticking(level, target.pos()) || !loaded(level, target.pos().below())) return false;
        Crop crop = farm.plots.get(target.pos().asLong());
        if (crop == null || !crop.available()) return false;
        BlockPos pos = target.pos();
        BlockState state = level.getBlockState(pos);
        if (crop.type == Crop.Type.RICE) {
            if (state.is(crop.block())) return riceMature(level, pos);
            return crop.canPlant(level, pos);
        }
        if (!farmland(level.getBlockState(pos.below()))) return false;
        if (state.isAir()) return true;
        return state.is(crop.block()) && crop.mature(state);
    }

    @Nullable
    private Crop crop(TravelerWorkTasks.Target target) {
        Farm farm = farms.get(target.site());
        return farm == null ? null : farm.plots.get(target.pos().asLong());
    }

    /** 原版耕地及农夫乐事沃土耕地（RichSoilFarmlandBlock extends FarmBlock）都视为可种植耕地。 */
    private static boolean farmland(BlockState state) {
        return state.getBlock() instanceof FarmBlock;
    }

    private static boolean loaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    private static boolean ticking(ServerLevel level, BlockPos pos) {
        return loaded(level, pos) && level.isPositionEntityTicking(pos);
    }

    @Nullable
    private static ServerLevel level(MinecraftServer server, ResourceLocation dimension) {
        return server.getLevel(net.minecraft.resources.ResourceKey.create(
                net.minecraft.core.registries.Registries.DIMENSION, dimension));
    }

    public void load(CompoundTag tag) {
        ListTag rows = tag.getList("Farms", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            Farm farm = row.hasUUID("Site") ? farms.get(row.getUUID("Site")) : null;
            if (farm == null) continue;
            farm.cursor = Math.clamp(row.getInt("Cursor"), 0, farm.range.volume());
            ListTag plots = row.getList("Plots", Tag.TAG_COMPOUND);
            for (int j = 0; j < Math.min(plots.size(), MAX_VOLUME); j++) {
                CompoundTag plot = plots.getCompound(j);
                if (!plot.contains("Position", Tag.TAG_LONG)) continue;
                BlockPos pos = BlockPos.of(plot.getLong("Position"));
                if (!farm.range.contains(pos) || farm.plots.containsKey(pos.asLong())) continue;
                Crop crop = null;
                for (Crop value : Crop.values()) {
                    if (value.name().equals(plot.getString("Crop"))) crop = value;
                }
                farm.plots.put(pos.asLong(), crop);
                reviews.addLast(new Cell(farm.site, pos));
            }
            for (long packed : row.getLongArray("Pending")) {
                BlockPos pos = BlockPos.of(packed);
                Cell cell = new Cell(farm.site, pos);
                if (farm.range.contains(pos) && changed.add(cell)) changes.addLast(cell);
            }
            if (farm.cursor >= farm.range.volume()) scans.remove(farm.site);
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 1);
        ListTag rows = new ListTag();
        for (Farm farm : farms.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Site", farm.site);
            row.putInt("Cursor", farm.cursor);
            row.putLongArray("Pending", changed.stream().filter(cell -> cell.site().equals(farm.site))
                    .mapToLong(cell -> cell.pos().asLong()).toArray());
            ListTag plots = new ListTag();
            farm.plots.forEach((pos, crop) -> {
                CompoundTag plot = new CompoundTag();
                plot.putLong("Position", pos);
                if (crop != null) plot.putString("Crop", crop.name());
                plots.add(plot);
            });
            row.put("Plots", plots);
            rows.add(row);
        }
        tag.put("Farms", rows);
        return tag;
    }

    public static TravelerWork.Status idleStatus(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) return TravelerWork.Status.WAITING;
        TravelerWorksites.View view = TravelerWorksites.view(traveler);
        if (view == null || view.farmMin() == null || view.farmMax() == null) return TravelerWork.Status.FARM_UNSET;
        return EventHooks.canEntityGrief(level, traveler) ? TravelerWork.Status.WAITING : TravelerWork.Status.GRIEFING_DISABLED;
    }

    private static final class Action implements TravelerWorkAction {
        @Override
        public boolean valid(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            return traveler.getProgression().getProfession() == Profession.FARMER
                    && traveler.level() instanceof ServerLevel level
                    && TravelerWorksites.contains(traveler, target.pos())
                    && TravelerWorksites.get(level).farming().actionable(level, target);
        }

        @Override
        public boolean ready(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            ServerLevel level = (ServerLevel) traveler.level();
            Crop crop = TravelerWorksites.get(level).farming().crop(target);
            if (crop == null || !crop.available() || !EventHooks.canEntityGrief(level, traveler)) return false;
            BlockPos pos = target.pos();
            BlockState state = level.getBlockState(pos);
            if (crop.type == Crop.Type.RICE) {
                return state.is(crop.block()) ? riceMature(level, pos) : crop.canPlant(level, pos);
            }
            if (state.is(crop.block())) return crop.mature(state);
            return state.isAir() && crop.canPlant(level, pos);
        }

        @Override
        @Nullable
        public Plan prepare(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (!valid(traveler, target)) return null;
            ServerLevel level = (ServerLevel) traveler.level();
            Crop crop = TravelerWorksites.get(level).farming().crop(target);
            if (crop == null) return null;
            BlockPos pos = target.pos();
            BlockState targetBefore = level.getBlockState(pos);
            ItemStack tool = traveler.getMainHandItem().copy();
            boolean dropsEnabled = level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS);
            if (crop.type == Crop.Type.RICE) {
                if (targetBefore.is(crop.block())) {
                    BlockPos upperPos = pos.above();
                    BlockState before = level.getBlockState(upperPos);
                    if (!crop.isPanicle(before) || !riceMature(level, pos)) return null;
                    List<ItemStack> drops = dropsEnabled ? Block.getDrops(before, level, upperPos,
                            level.getBlockEntity(upperPos), traveler, tool) : List.of();
                    ItemStack seed = drops.stream().filter(stack -> stack.is(crop.seed())).findFirst()
                            .map(ItemStack::copy).orElse(ItemStack.EMPTY);
                    return new Plan(drops, 20, new Harvest(before, targetBefore, upperPos.immutable(), crop, tool,
                            seed, true, dropsEnabled, false));
                }
                return new Plan(List.of(), 20, new Harvest(targetBefore, targetBefore, pos, crop, tool,
                        ItemStack.EMPTY, false, dropsEnabled, true));
            }
            boolean harvesting = targetBefore.is(crop.block()) && crop.mature(targetBefore);
            List<ItemStack> drops = List.of();
            if (harvesting && dropsEnabled) {
                drops = crop.type == Crop.Type.TOMATO ? crop.tomatoHarvestDrops(level)
                        : Block.getDrops(targetBefore, level, pos, level.getBlockEntity(pos), traveler, tool);
            }
            ItemStack seed = drops.stream().filter(stack -> stack.is(crop.seed())).findFirst()
                    .map(ItemStack::copy).orElse(ItemStack.EMPTY);
            boolean replant = crop.type != Crop.Type.TOMATO || !harvesting;
            return new Plan(drops, 20, new Harvest(targetBefore, targetBefore, pos, crop, tool, seed,
                    harvesting, dropsEnabled, replant));
        }

        @Override
        public boolean supplied(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof Harvest harvest)) return false;
            TravelerWorkInventory inventory = traveler.getWork().getInventory();
            if (!harvest.replant()) {
                inventory.reserve(harvest.crop().seed(), 0);
                return true;
            }
            int available = inventory.carriedCount(harvest.crop().seed());
            int produced = plan.drops().stream().filter(stack -> stack.is(harvest.crop().seed()))
                    .mapToInt(ItemStack::getCount).sum();
            inventory.reserve(harvest.crop().seed(), available > 0 ? 1 : 0);
            if (available + produced > 0) return true;
            inventory.reserve(harvest.crop().seed(), 1);
            return false;
        }

        @Override
        public TravelerWork.Status waitingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            TravelerWork.Status status = idleStatus(traveler);
            return status == TravelerWork.Status.WAITING ? TravelerWork.Status.REPLANT_BLOCKED : status;
        }

        @Override
        public boolean validPlan(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            return plan.context() instanceof Harvest harvest && valid(traveler, target)
                    && traveler.level().getBlockState(target.pos()).equals(harvest.targetBefore())
                    && traveler.level().getBlockState(harvest.changePos()).equals(harvest.before())
                    && traveler.level().getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DOBLOCKDROPS)
                            == harvest.dropsEnabled()
                    && ItemStack.isSameItemSameComponents(traveler.getMainHandItem(), harvest.tool())
                    && traveler.getMainHandItem().getCount() == harvest.tool().getCount();
        }

        @Override
        public boolean apply(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof Harvest harvest) || !validPlan(traveler, target, plan)) return false;
            ServerLevel level = (ServerLevel) traveler.level();
            if (!EventHooks.canEntityGrief(level, traveler)) return false;
            BlockPos pos = target.pos();
            TravelerWorkInventory inventory = traveler.getWork().getInventory();
            if (harvest.replant() && !inventory.consumeSeed(harvest.crop().seed(), harvest.preferredSeed())) return false;
            TravelerFarming farming = TravelerWorksites.get(level).farming();
            if (harvest.crop().type == Crop.Type.RICE) {
                if (!harvest.replant()) {
                    BlockState reset = harvest.crop().panicleResetState();
                    if (!level.setBlock(harvest.changePos(), reset,
                            Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                    level.playSound(null, harvest.changePos(), SoundEvents.CROP_BREAK, SoundSource.BLOCKS, 1.0F, 1.0F);
                    level.gameEvent(GameEvent.BLOCK_CHANGE, harvest.changePos(),
                            GameEvent.Context.of(traveler, reset));
                    farming.changed(target.dimension(), harvest.changePos());
                    return true;
                }
                BlockState seedling = harvest.crop().plantState();
                if (!seedling.canSurvive(level, pos)) return false;
                if (!level.setBlock(pos, seedling, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                level.playSound(null, pos, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1.0F, 1.0F);
                level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(traveler, seedling));
                farming.changed(target.dimension(), pos);
                return true;
            }
            if (harvest.replant()) {
                BlockState seedling = harvest.crop().plantState();
                if (!seedling.canSurvive(level, pos)) return false;
                if (!level.setBlock(pos, seedling, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                if (harvest.harvesting()) {
                    level.levelEvent(2001, pos, Block.getId(harvest.before()));
                    level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(traveler, harvest.before()));
                }
                level.playSound(null, pos, SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1.0F, 1.0F);
                level.gameEvent(GameEvent.BLOCK_PLACE, pos, GameEvent.Context.of(traveler, seedling));
            } else {
                BlockState reset = harvest.crop().resetState();
                if (!level.setBlock(pos, reset, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                level.playSound(null, pos, harvest.crop().pickSound(), SoundSource.BLOCKS, 1.0F,
                        0.8F + level.random.nextFloat() * 0.4F);
                level.gameEvent(traveler, GameEvent.BLOCK_CHANGE, pos);
            }
            farming.changed(target.dimension(), pos);
            return true;
        }

        @Override
        public void cancel(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            traveler.getWork().getInventory().releaseMissingReservations();
        }
    }
}
