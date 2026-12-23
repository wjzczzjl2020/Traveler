package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.neoforged.neoforge.event.EventHooks;

public final class TravelerTrees {
    public static final String KIND = "tree";
    private static final int MAX_LOGS = 1024;
    private static final int MAX_LEAVES = 8192;
    private static final ThreadLocal<Growth> GROWTH = new ThreadLocal<>();

    private enum Species {
        OAK(Blocks.OAK_LOG, Blocks.OAK_LEAVES, Blocks.OAK_SAPLING),
        BIRCH(Blocks.BIRCH_LOG, Blocks.BIRCH_LEAVES, Blocks.BIRCH_SAPLING),
        SPRUCE(Blocks.SPRUCE_LOG, Blocks.SPRUCE_LEAVES, Blocks.SPRUCE_SAPLING),
        DARK_OAK(Blocks.DARK_OAK_LOG, Blocks.DARK_OAK_LEAVES, Blocks.DARK_OAK_SAPLING),
        JUNGLE(Blocks.JUNGLE_LOG, Blocks.JUNGLE_LEAVES, Blocks.JUNGLE_SAPLING),
        ACACIA(Blocks.ACACIA_LOG, Blocks.ACACIA_LEAVES, Blocks.ACACIA_SAPLING),
        CHERRY(Blocks.CHERRY_LOG, Blocks.CHERRY_LEAVES, Blocks.CHERRY_SAPLING);

        private final Block log;
        private final Block leaves;
        private final Block sapling;

        Species(Block log, Block leaves, Block sapling) {
            this.log = log;
            this.leaves = leaves;
            this.sapling = sapling;
        }

        @Nullable
        private static Species feature(ResourceLocation id) {
            if (id == null || !id.getNamespace().equals("minecraft")) return null;
            return switch (id.getPath()) {
                case "oak", "oak_bees_0002", "oak_bees_002", "oak_bees_005", "fancy_oak",
                        "fancy_oak_bees", "fancy_oak_bees_0002", "fancy_oak_bees_002", "fancy_oak_bees_005" -> OAK;
                case "birch", "birch_bees_0002", "birch_bees_002", "birch_bees_005" -> BIRCH;
                case "spruce", "pine", "mega_spruce", "mega_pine" -> SPRUCE;
                case "dark_oak" -> DARK_OAK;
                case "jungle_tree", "jungle_tree_no_vine", "mega_jungle_tree" -> JUNGLE;
                case "acacia" -> ACACIA;
                case "cherry", "cherry_bees_005" -> CHERRY;
                default -> null;
            };
        }
    }

    private record Key(ResourceLocation dimension, BlockPos pos) {
        private Key {
            pos = pos.immutable();
        }
    }

    private record Node(BlockPos pos, BlockState state) {
        private Node {
            pos = pos.immutable();
        }
    }

    private static final class Growth {
        private final ServerLevel level;
        private final Species species;
        private final Map<BlockPos, Node> logs = new LinkedHashMap<>();
        private final Map<BlockPos, Node> leaves = new LinkedHashMap<>();
        private boolean overflow;
        private boolean ambiguous;

        private Growth(ServerLevel level, Species species) {
            this.level = level;
            this.species = species;
        }

        private void changed(BlockPos pos, BlockState before, BlockState after) {
            if (after.is(species.log)) {
                if (logs.containsKey(pos) || !before.is(BlockTags.LOGS)) {
                    if (logs.size() < MAX_LOGS) logs.put(pos.immutable(), new Node(pos, after));
                    else overflow = true;
                }
            } else if (after.is(species.leaves) && !after.getValue(LeavesBlock.PERSISTENT)) {
                if (leaves.containsKey(pos) || !before.is(BlockTags.LEAVES)) {
                    if (leaves.size() < MAX_LEAVES) leaves.put(pos.immutable(), new Node(pos, after));
                    else overflow = true;
                }
            } else if ((after.is(BlockTags.LOGS) || after.is(BlockTags.LEAVES))
                    && !onlyLeafDistanceChanged(before, after)) {
                ambiguous = true;
            }
        }
    }

    private static final class Tree {
        private final Key key;
        private final ResourceLocation feature;
        private final Species species;
        private final int width;
        private final List<Node> logs;
        private final List<Node> leaves;
        private final Set<Long> revokedLogs = new HashSet<>();
        private final Set<Long> revokedLeaves = new HashSet<>();
        private final Set<Long> chunks = new HashSet<>();
        private final net.minecraft.world.phys.AABB bounds;
        private final Map<UUID, Check> checks = new LinkedHashMap<>();
        private int logStep;
        private int leafStep;
        private int plantStep;
        private int revision;
        private boolean untrusted;
        private boolean overflow;

        private Tree(Key key, ResourceLocation feature, Species species, int width, List<Node> logs, List<Node> leaves) {
            this.key = key;
            this.feature = feature;
            this.species = species;
            this.width = width;
            this.logs = List.copyOf(logs);
            this.leaves = List.copyOf(leaves);
            for (Node node : logs) chunks.add(chunk(node.pos()));
            for (Node node : leaves) chunks.add(chunk(node.pos()));
            for (int i = 0; i < width * width; i++) chunks.add(chunk(base(i)));
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(key.pos())
                    .minmax(new net.minecraft.world.phys.AABB(key.pos().offset(width - 1, 0, width - 1)));
            for (Node node : logs) box = box.minmax(new net.minecraft.world.phys.AABB(node.pos()));
            for (Node node : leaves) box = box.minmax(new net.minecraft.world.phys.AABB(node.pos()));
            bounds = box;
        }

        private BlockPos base(int index) {
            return key.pos().offset(index % width, 0, index / width);
        }

        private boolean replanting() {
            return logStep >= logs.size() && leafStep >= leaves.size();
        }

        private boolean replanted() {
            return replanting() && plantStep >= width * width;
        }
    }

    private static final class Check {
        private final Key tree;
        private final UUID site;
        private int revision = -1;
        private int cursor;
        private boolean queued;
        private boolean ready;
        private long retryAt;
        private TravelerWork.Status status = TravelerWork.Status.TREE_VALIDATING;

        private Check(Key tree, UUID site) {
            this.tree = tree;
            this.site = site;
        }
    }

    private record Cut(Tree tree, int revision, BlockPos pos, BlockState before, ItemStack tool,
            int step, boolean leaf, boolean plant, boolean skip, boolean dropsEnabled) { }

    private final TravelerWorksites sites;
    private final Map<Key, Tree> trees = new LinkedHashMap<>();
    private final Map<Key, Tree> blocks = new HashMap<>();
    private final ArrayDeque<Check> checks = new ArrayDeque<>();
    private final Map<UUID, ArrayDeque<Key>> siteTrees = new HashMap<>();
    private final Map<UUID, ArrayDeque<ChunkPos>> discoverCursors = new HashMap<>();
    private final Map<UUID, Long> discoverRetryAt = new HashMap<>();
    @Nullable private Key changing;

    TravelerTrees(TravelerWorksites sites) {
        this.sites = sites;
        sites.tasks().validator(KIND, (level, target) -> {
            Tree tree = trees.get(new Key(target.dimension(), target.pos()));
            Check check = tree == null ? null : tree.checks.get(target.site());
            return tree != null && !tree.replanted() && check != null && check.ready
                    && check.revision == tree.revision && boundary(level, tree, target.site()) == null;
        });
    }

    public static void registerAction() {
        TravelerWorkAction.register(KIND, new Action());
    }

    public static void onChunkUnload(net.neoforged.neoforge.event.level.ChunkEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !level.getServer().isSameThread()) return;
        TravelerTrees data = TravelerWorksites.get(level).trees();
        long chunk = event.getChunk().getPos().toLong();
        for (Tree tree : data.trees.values()) {
            if (tree.key.dimension().equals(level.dimension().location()) && tree.chunks.contains(chunk)) {
                tree.revision++;
                data.reset(tree);
            }
        }
    }

    public static boolean deferGrowth(ServerLevel level, BlockPos pos) {
        TravelerTrees data = TravelerWorksites.get(level).trees();
        for (int x = 0; x < 2; x++) {
            for (int z = 0; z < 2; z++) {
                Tree tree = data.trees.get(new Key(level.dimension().location(), pos.offset(-x, 0, -z)));
                if (tree != null && tree.width == 2 && tree.plantStep > 0 && tree.plantStep < 4
                        && tree.replanting()) return true;
            }
        }
        return false;
    }

    public static boolean grow(ConfiguredFeature<?, ?> feature, WorldGenLevel world,
            ChunkGenerator generator, RandomSource random, BlockPos anchor) {
        if (!(world instanceof ServerLevel level) || !level.getServer().isSameThread()) {
            return feature.place(world, generator, random, anchor);
        }
        ResourceLocation id = level.registryAccess().registryOrThrow(Registries.CONFIGURED_FEATURE).getKey(feature);
        Species species = Species.feature(id);
        TravelerWorksites sites = TravelerWorksites.get(level);
        if (species == null || feature.feature() != Feature.TREE
                || sites.lumberSites(level.dimension().location(), anchor).isEmpty()) {
            return feature.place(world, generator, random, anchor);
        }
        Growth previous = GROWTH.get();
        if (previous != null) {
            previous.ambiguous = true;
            return feature.place(world, generator, random, anchor);
        }
        Growth growth = new Growth(level, species);
        GROWTH.set(growth);
        boolean success;
        try {
            success = feature.place(world, generator, random, anchor);
        } finally {
            GROWTH.remove();
        }
        if (success && !growth.ambiguous && !growth.logs.isEmpty()) {
            int width = id.getPath().equals("dark_oak") || id.getPath().startsWith("mega_") ? 2 : 1;
            sites.trees().record(level, id, anchor, width, growth);
        }
        return success;
    }

    public static void blockChanged(ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
        Growth growth = GROWTH.get();
        if (growth != null && growth.level == level) growth.changed(pos, before, after);
        if (!before.is(BlockTags.LOGS) && !before.is(BlockTags.LEAVES)) return;
        TravelerTrees data = TravelerWorksites.get(level).trees();
        Key key = new Key(level.dimension().location(), pos);
        if (key.equals(data.changing)) return;
        Tree tree = data.blocks.get(key);
        if (tree == null || before.equals(after)) return;
        if (before.is(tree.species.leaves) && after.is(tree.species.leaves)
                && before.setValue(LeavesBlock.DISTANCE, 7).equals(after.setValue(LeavesBlock.DISTANCE, 7))) return;
        data.blocks.remove(key);
        if (before.is(tree.species.leaves)) tree.revokedLeaves.add(pos.asLong());
        else {
            tree.revokedLogs.add(pos.asLong());
            tree.untrusted = true;
        }
        tree.revision++;
        data.reset(tree);
        data.sites.setDirty();
    }

    private void record(ServerLevel level, ResourceLocation feature, BlockPos anchor, int width, Growth growth) {
        Key key = new Key(level.dimension().location(), anchor);
        Tree previous = trees.get(key);
        Tree existing = previous;
        if (existing != null && (existing.replanted() || stale(existing, key))) {
            forget(existing);
            existing = null;
            previous = null;
        }
        if (previous != null) {
            previous.untrusted = true;
            previous.revision++;
            reset(previous);
            sites.setDirty();
            return;
        }
        List<Node> logs = new ArrayList<>(growth.logs.values());
        logs.sort(Comparator.<Node>comparingInt(node -> node.pos().getY()).reversed()
                .thenComparingLong(node -> node.pos().asLong()));
        List<Node> leaves = new ArrayList<>(growth.leaves.values());
        leaves.sort(Comparator.comparingLong(node -> node.pos().asLong()));
        Tree tree = new Tree(key, feature, growth.species, width, logs, leaves);
        tree.overflow = growth.overflow;
        for (int i = 0; i < width * width; i++) {
            if (!growth.logs.containsKey(tree.base(i))) tree.untrusted = true;
        }
        trees.put(key, tree);
        index(tree);
        for (UUID site : sites.lumberSites(key.dimension(), anchor)) configureCheck(tree, site);
        sites.setDirty();
    }

    private void index(Tree tree) {
        for (int i = tree.logStep; i < tree.logs.size(); i++) {
            Node node = tree.logs.get(i);
            if (!tree.revokedLogs.contains(node.pos().asLong())) index(tree, node);
        }
        for (int i = tree.leafStep; i < tree.leaves.size(); i++) {
            Node node = tree.leaves.get(i);
            if (!tree.revokedLeaves.contains(node.pos().asLong())) index(tree, node);
        }
    }

    private void index(Tree tree, Node node) {
        Tree previous = blocks.putIfAbsent(new Key(tree.key.dimension(), node.pos()), tree);
        if (previous != null && previous != tree) {
            tree.untrusted = true;
            previous.untrusted = true;
            previous.revision++;
            reset(previous);
        }
    }

    public void configure(UUID site) {
        removeSite(site);
        for (Tree tree : trees.values()) {
            if (sites.lumberSite(site, tree.key.dimension(), tree.key.pos())) configureCheck(tree, site);
        }
    }

    public void removeSite(UUID site) {
        siteTrees.remove(site);
        checks.removeIf(check -> check.site.equals(site));
        for (Tree tree : trees.values()) {
            if (tree.checks.remove(site) != null) sites.tasks().withdraw(site, tree.key.dimension(), tree.key.pos());
        }
    }

    private void configureCheck(Tree tree, UUID site) {
        Check check = new Check(tree.key, site);
        tree.checks.put(site, check);
        siteTrees.computeIfAbsent(site, unused -> new ArrayDeque<>()).addLast(tree.key);
        queue(check);
    }

    private void queue(Check check) {
        if (!check.queued) {
            check.queued = true;
            checks.addLast(check);
        }
    }

    private void reset(Tree tree) {
        for (Check check : tree.checks.values()) {
            check.ready = false;
            check.status = TravelerWork.Status.TREE_VALIDATING;
            sites.tasks().withdraw(check.site, tree.key.dimension(), tree.key.pos());
            queue(check);
        }
    }

    int tick(MinecraftServer server, int budget) {
        int used = 0;
        int processed = 0;
        while (used < budget && processed < budget && !checks.isEmpty()) {
            Check check = checks.removeFirst();
            check.queued = false;
            Tree tree = trees.get(check.tree);
            if (tree == null || tree.checks.get(check.site) != check) continue;
            processed++;
            ServerLevel level = server.getLevel(ResourceKey.create(Registries.DIMENSION, tree.key.dimension()));
            if (level == null) {
                queue(check);
                continue;
            }
            // Deferred checks keep their slot at the back so ready trees still get the budget first.
            if (level.getGameTime() < check.retryAt) {
                queue(check);
                continue;
            }
            used++;
            if (check.revision != tree.revision) {
                check.revision = tree.revision;
                check.cursor = 0;
                check.ready = false;
            }
            TravelerWork.Status boundary = boundary(level, tree, check.site);
            if (boundary != null) {
                check.ready = false;
                check.status = boundary;
                if (boundary == TravelerWork.Status.TREE_OUTSIDE) queue(check);
                continue;
            }
            if (check.cursor < tree.logs.size() + tree.leaves.size()) {
                boolean log = check.cursor < tree.logs.size();
                int index = log ? check.cursor : check.cursor - tree.logs.size();
                Node node = log ? tree.logs.get(index) : tree.leaves.get(index);
                if (level.isOutsideBuildHeight(node.pos()) || !level.getWorldBorder().isWithinBounds(node.pos())) {
                    check.ready = false;
                    check.status = TravelerWork.Status.TREE_OUTSIDE;
                    continue;
                }
                if (index >= (log ? tree.logStep : tree.leafStep)
                        && (log || !tree.revokedLeaves.contains(node.pos().asLong()))) {
                    if (!matches(level.getBlockState(node.pos()), node.state(), !log)) {
                        if (log) {
                            tree.untrusted = true;
                            tree.revokedLogs.add(node.pos().asLong());
                            blocks.remove(new Key(tree.key.dimension(), node.pos()), tree);
                        } else {
                            tree.revokedLeaves.add(node.pos().asLong());
                            blocks.remove(new Key(tree.key.dimension(), node.pos()), tree);
                        }
                        sites.setDirty();
                    }
                }
                check.cursor++;
                check.status = TravelerWork.Status.TREE_VALIDATING;
                queue(check);
            } else if (tree.replanted()) {
                // Replanting finished but the task was interrupted before completion; release the tree.
                forget(tree);
                continue;
            } else if (tree.replanting() && !plantable(level, tree, check.site)) {
                check.ready = false;
                check.status = TravelerWork.Status.TREE_REPLANT_BLOCKED;
                check.retryAt = level.getGameTime() + 100L;
                queue(check);
            } else {
                check.ready = true;
                check.status = TravelerWork.Status.WAITING;
                sites.tasks().offer(check.site, tree.key.dimension(), tree.key.pos(), KIND);
            }
        }
        return used;
    }

    @Nullable
    private TravelerWork.Status boundary(ServerLevel level, Tree tree, UUID site) {
        if (tree.untrusted) return TravelerWork.Status.TREE_UNTRUSTED;
        if (tree.bounds.minY < level.getMinBuildHeight() || tree.bounds.maxY > level.getMaxBuildHeight()
                || !level.getWorldBorder().isWithinBounds(tree.bounds)) return TravelerWork.Status.TREE_OUTSIDE;
        if (tree.overflow || tree.logs.size() > TravelerConfig.TREE_LOG_LIMIT.get()) return TravelerWork.Status.TREE_TOO_LARGE;
        for (long chunk : tree.chunks) {
            BlockPos sample = new BlockPos(ChunkPos.getX(chunk) << 4, tree.key.pos().getY(), ChunkPos.getZ(chunk) << 4);
            if (!sites.lumberSite(site, tree.key.dimension(), sample)
                    || level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) == null
                    || !level.isPositionEntityTicking(sample)) return TravelerWork.Status.TREE_OUTSIDE;
        }
        return null;
    }

    private static boolean onlyLeafDistanceChanged(BlockState before, BlockState after) {
        return before.getBlock() instanceof LeavesBlock && after.is(before.getBlock())
                && before.setValue(LeavesBlock.DISTANCE, 7).equals(after.setValue(LeavesBlock.DISTANCE, 7));
    }

    private static boolean matches(BlockState actual, BlockState expected, boolean leaf) {
        return leaf ? actual.is(expected.getBlock()) && !actual.getValue(LeavesBlock.PERSISTENT)
                && actual.setValue(LeavesBlock.DISTANCE, 7).equals(expected.setValue(LeavesBlock.DISTANCE, 7))
                : actual.equals(expected);
    }

    @Nullable
    private Tree tree(TravelerWorkTasks.Target target) {
        return trees.get(new Key(target.dimension(), target.pos()));
    }

    private TravelerWork.Status status(TravelerEntity traveler, TravelerWorkTasks.Target target) {
        Tree tree = tree(target);
        if (tree == null) return TravelerWork.Status.TREE_UNTRUSTED;
        TravelerWork.Status boundary = boundary((ServerLevel)traveler.level(), tree, target.site());
        if (boundary != null) return boundary;
        Check check = tree.checks.get(target.site());
        if (check == null) {
            configureCheck(tree, target.site());
            return TravelerWork.Status.TREE_VALIDATING;
        }
        if (check.revision != tree.revision) {
            queue(check);
            return TravelerWork.Status.TREE_VALIDATING;
        }
        if (!check.ready) {
            if (check.status != TravelerWork.Status.TREE_VALIDATING
                    && check.status != TravelerWork.Status.WAITING) return check.status;
            queue(check);
            return TravelerWork.Status.TREE_VALIDATING;
        }
        return EventHooks.canEntityGrief(traveler.level(), traveler)
                ? TravelerWork.Status.WAITING : TravelerWork.Status.GRIEFING_DISABLED;
    }

    private void forget(Tree tree) {
        trees.remove(tree.key);
        for (Node node : tree.logs) blocks.remove(new Key(tree.key.dimension(), node.pos()), tree);
        for (Node node : tree.leaves) blocks.remove(new Key(tree.key.dimension(), node.pos()), tree);
        checks.removeIf(check -> check.tree.equals(tree.key));
        for (UUID site : tree.checks.keySet()) {
            sites.tasks().withdraw(site, tree.key.dimension(), tree.key.pos());
            ArrayDeque<Key> queue = siteTrees.get(site);
            if (queue != null) queue.remove(tree.key);
        }
        sites.setDirty();
    }

    private boolean stale(Tree tree, Key key) {
        return tree.untrusted && tree.logs.subList(tree.logStep, tree.logs.size()).stream()
                .noneMatch(node -> blocks.get(new Key(key.dimension(), node.pos())) == tree);
    }

    private static long chunk(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static TravelerTrees data(TravelerEntity traveler) {
        return TravelerWorksites.get((ServerLevel)traveler.level()).trees();
    }

    public static TravelerWork.Status idleStatus(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) return TravelerWork.Status.WAITING;
        if (!EventHooks.canEntityGrief(level, traveler)) return TravelerWork.Status.GRIEFING_DISABLED;
        TravelerTrees data = data(traveler);
        UUID site = TravelerWorksites.siteId(traveler);
        TravelerWork.Status reason = TravelerWork.Status.WAITING;
        ArrayDeque<Key> queue = data.siteTrees.get(site);
        if (queue != null) {
            int count = Math.min(16, queue.size());
            for (int i = 0; i < count; i++) {
                Key key = queue.removeFirst();
                Tree tree = data.trees.get(key);
                if (tree == null) continue;
                if (tree.replanted()) {
                    data.forget(tree);
                    continue;
                }
                queue.addLast(key);
                Check check = tree.checks.get(site);
                if (check == null) continue;
                TravelerWork.Status boundary = data.boundary(level, tree, site);
                if (boundary != null) {
                    if (reason == TravelerWork.Status.WAITING) reason = boundary;
                } else if (check.ready && check.revision == tree.revision) {
                    data.sites.tasks().offer(site, tree.key.dimension(), tree.key.pos(), KIND);
                    return TravelerWork.Status.WAITING;
                } else {
                    data.queue(check);
                    reason = TravelerWork.Status.TREE_VALIDATING;
                }
            }
        }
        TravelerWork.Status discovered = data.discover(level, site, traveler.blockPosition());
        if (reason == TravelerWork.Status.WAITING) reason = discovered;
        return reason;
    }

    /**
     * Registers trees that were already standing in the worksite chunks: trees added with a new
     * chunk, or saplings that grew while their chunk was outside the worksite (growth events are
     * only captured for chunks already in the site).
     */
    private TravelerWork.Status discover(ServerLevel level, UUID site, BlockPos near) {
        if (site == null) return TravelerWork.Status.WAITING;
        // A scan in progress keeps its cursor across ticks; only start a new one after the delay.
        ArrayDeque<ChunkPos> cursor = discoverCursors.get(site);
        if (cursor == null) {
            if (level.getGameTime() < discoverRetryAt.getOrDefault(site, 0L)) return TravelerWork.Status.WAITING;
            cursor = new ArrayDeque<>();
            for (long chunk : sites.chunksOf(site)) {
                cursor.addLast(new ChunkPos(chunk));
            }
            discoverCursors.put(site, cursor);
        }
        int budget = 2;
        while (budget > 0 && !cursor.isEmpty()) {
            ChunkPos pos = cursor.removeFirst();
            budget--;
            if (level.getChunkSource().getChunkNow(pos.x, pos.z) == null
                    || !level.isPositionEntityTicking(new BlockPos(pos.x << 4, near.getY(), pos.z << 4))) {
                continue;
            }
            registerExisting(level, site, pos);
        }
        if (cursor.isEmpty()) {
            discoverCursors.remove(site);
            // Re-arm only after a delay so an idle site does not rescan every tick.
            discoverRetryAt.put(site, level.getGameTime() + 200L);
        }
        ArrayDeque<Key> registered = siteTrees.get(site);
        return registered == null || registered.isEmpty()
                ? TravelerWork.Status.WAITING : TravelerWork.Status.TREE_VALIDATING;
    }

    private static boolean chunksLoaded(ServerLevel level, BlockPos pos, int margin) {
        int minX = (pos.getX() - margin) >> 4;
        int maxX = (pos.getX() + margin) >> 4;
        int minZ = (pos.getZ() - margin) >> 4;
        int maxZ = (pos.getZ() + margin) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    /** Finds log bases in one chunk and records each as a trusted tree for this site. */
    private void registerExisting(ServerLevel level, UUID site, ChunkPos pos) {
        int minX = pos.getMinBlockX();
        int minZ = pos.getMinBlockZ();
        int minY = level.getMinBuildHeight();
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int x = minX; x < minX + 16; x++) {
            for (int z = minZ; z < minZ + 16; z++) {
                int top = Math.min(level.getHeight(
                        net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z),
                        level.getMaxBuildHeight() - 1);
                for (int y = top; y >= minY; y--) {
                    cursor.set(x, y, z);
                    BlockState state = level.getBlockState(cursor);
                    Species species = speciesOf(state);
                    if (species == null) {
                        if (state.is(BlockTags.LEAVES) || state.isAir()
                                || state.getBlock() instanceof net.minecraft.world.level.block.SnowLayerBlock
                                || state.is(Blocks.SNOW_BLOCK) || state.is(Blocks.POWDER_SNOW)) continue;
                        break;
                    }
                    if (!isTrunkBase(level, cursor, species)) continue;
                    BlockPos base = trunkBase(level, cursor, species);
                    Key key = new Key(level.dimension().location(), base);
                    // The other columns of a 2x2 trunk are already claimed by their tree.
                    Tree existing = trees.get(key);
                    if (existing != null && (existing.replanted() || stale(existing, key))) {
                        forget(existing);
                        existing = null;
                    }
                    Tree indexed = blocks.get(key);
                    if (indexed != null && indexed != existing && (indexed.replanted() || stale(indexed, key))) {
                        forget(indexed);
                        indexed = null;
                    }
                    if (existing != null || indexed != null) break;
                    if (!sites.lumberSite(site, key.dimension(), base)) break;
                    if (!chunksLoaded(level, base, 6)) break;
                    Tree tree = buildExisting(level, key, species);
                    if (tree != null) {
                        trees.put(key, tree);
                        index(tree);
                        configureCheck(tree, site);
                        sites.setDirty();
                    }
                    break;
                }
            }
        }
    }

    @Nullable
    private Tree buildExisting(ServerLevel level, Key key, Species species) {
        // Large trees (dark oak, mega spruce, giant jungle) have a 2x2 trunk; detect the footprint
        // so the scan does not register only one quarter of the trunk as a whole tree.
        int width = trunkWidth(level, key.pos(), species);
        Set<BlockPos> trunk = new HashSet<>();
        for (int dx = 0; dx < width; dx++) {
            for (int dz = 0; dz < width; dz++) {
                BlockPos base = key.pos().offset(dx, 0, dz);
                BlockPos cursor = base;
                while (trunk.size() < MAX_LOGS && level.getBlockState(cursor).is(species.log)) {
                    trunk.add(cursor.immutable());
                    cursor = cursor.above();
                }
            }
        }
        if (trunk.isEmpty()) return null;
        List<Node> logs = new ArrayList<>(trunk.size());
        List<BlockPos> sorted = new ArrayList<>(trunk);
        sorted.sort(Comparator.<BlockPos>comparingInt(BlockPos::getY).reversed()
                .thenComparingLong(BlockPos::asLong));
        for (BlockPos pos : sorted) logs.add(new Node(pos, level.getBlockState(pos)));
        int top = sorted.getFirst().getY();
        Set<BlockPos> seen = new HashSet<>();
        List<Node> leaves = new ArrayList<>();
        for (int dy = -2; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4 + width; dx++) {
                for (int dz = -4; dz <= 4 + width; dz++) {
                    BlockPos pos = new BlockPos(key.pos().getX() + dx, top + dy, key.pos().getZ() + dz);
                    if (!seen.add(pos)) continue;
                    BlockState state = level.getBlockState(pos);
                    if (!state.is(species.leaves) || state.getValue(LeavesBlock.PERSISTENT)) continue;
                    if (leaves.size() >= MAX_LEAVES) break;
                    leaves.add(new Node(pos, state));
                }
            }
        }
        return new Tree(key, featureId(species), species, width, logs, leaves);
    }

    /** Finds the minimum corner of a 2x2 trunk from any scanned log column, otherwise returns the position itself. */
    private static BlockPos trunkBase(ServerLevel level, BlockPos pos, Species species) {
        for (int dx = -1; dx <= 0; dx++) {
            for (int dz = -1; dz <= 0; dz++) {
                BlockPos base = pos.offset(dx, 0, dz);
                if (level.getBlockState(base).is(species.log)
                        && level.getBlockState(base.offset(1, 0, 0)).is(species.log)
                        && level.getBlockState(base.offset(0, 0, 1)).is(species.log)
                        && level.getBlockState(base.offset(1, 0, 1)).is(species.log)) {
                    return base;
                }
            }
        }
        return pos;
    }

    /** Trunk footprint: 2 when a 2x2 base is present, otherwise 1. */
    private static int trunkWidth(ServerLevel level, BlockPos base, Species species) {
        return level.getBlockState(base.offset(1, 0, 1)).is(species.log)
                && level.getBlockState(base.offset(1, 0, 0)).is(species.log)
                && level.getBlockState(base.offset(0, 0, 1)).is(species.log) ? 2 : 1;
    }

    /** Best-effort configured-feature id for a species; used only for bookkeeping. */
    private static ResourceLocation featureId(Species species) {
        return switch (species) {
            case OAK -> ResourceLocation.withDefaultNamespace("oak");
            case BIRCH -> ResourceLocation.withDefaultNamespace("birch");
            case SPRUCE -> ResourceLocation.withDefaultNamespace("spruce");
            case DARK_OAK -> ResourceLocation.withDefaultNamespace("dark_oak");
            case JUNGLE -> ResourceLocation.withDefaultNamespace("jungle_tree");
            case ACACIA -> ResourceLocation.withDefaultNamespace("acacia");
            case CHERRY -> ResourceLocation.withDefaultNamespace("cherry");
        };
    }

    @Nullable
    private static Species speciesOf(BlockState state) {
        for (Species species : Species.values()) {
            if (state.is(species.log)) return species;
        }
        return null;
    }

    /** A trunk base sits on soil and is not itself supported by another log. */
    private static boolean isTrunkBase(ServerLevel level, BlockPos pos, Species species) {
        if (level.getBlockState(pos.below()).is(species.log)) return false;
        BlockState below = level.getBlockState(pos.below());
        return below.is(BlockTags.DIRT) || below.is(Blocks.SAND) || below.is(Blocks.GRAVEL)
                || below.is(Blocks.MUD) || below.is(Blocks.CLAY) || below.is(Blocks.MOSS_BLOCK)
                || below.is(Blocks.PODZOL) || below.is(Blocks.MYCELIUM) || below.is(Blocks.SNOW_BLOCK)
                || below.is(Blocks.STONE) || below.is(Blocks.DEEPSLATE) || below.is(Blocks.GRASS_BLOCK);
    }

    private boolean plantable(ServerLevel level, Tree tree, UUID site) {
        BlockState sapling = tree.species.sapling.defaultBlockState();
        for (int i = 0; i < tree.width * tree.width; i++) {
            BlockPos base = tree.base(i);
            if (!sites.lumberSite(site, tree.key.dimension(), base)
                    || !sites.lumberSite(site, tree.key.dimension(), base.below())
                    || level.isOutsideBuildHeight(base.below())
                    || !level.getWorldBorder().isWithinBounds(base)
                    || !level.isPositionEntityTicking(base)
                    || (i < tree.plantStep ? !level.getBlockState(base).is(tree.species.sapling)
                    : !level.getBlockState(base).isAir() || !sapling.canSurvive(level, base))) return false;
        }
        return true;
    }

    private static boolean plantable(TravelerEntity traveler, Tree tree) {
        UUID site = TravelerWorksites.siteId(traveler);
        return site != null && data(traveler).plantable((ServerLevel)traveler.level(), tree, site);
    }

    private static final class Action implements TravelerWorkAction {
        @Override
        public boolean releaseWhenWaiting() {
            return true;
        }

        @Override
        public boolean requiresLineOfSight() {
            return false;
        }

        @Override
        public double interactionRange(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            Tree tree = data(traveler).tree(target);
            if (tree == null || tree.replanting()) return 2.5;
            BlockPos base = tree.key.pos();
            double x = Math.max(base.getX() - tree.bounds.minX, tree.bounds.maxX - base.getX() - 1.0);
            double z = Math.max(base.getZ() - tree.bounds.minZ, tree.bounds.maxZ - base.getZ() - 1.0);
            return Math.clamp(Math.hypot(x, z) + 1.5, 2.5, 8.0);
        }

        @Override
        public boolean valid(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (traveler.getProgression().getProfession() != Profession.LUMBERJACK
                    || !(traveler.level() instanceof ServerLevel)
                    || !TravelerWorksites.contains(traveler, target.pos())) return false;
            Tree tree = data(traveler).tree(target);
            return tree != null && !tree.replanted();
        }

        @Override
        public boolean ready(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (!valid(traveler, target) || data(traveler).status(traveler, target) != TravelerWork.Status.WAITING) return false;
            Tree tree = data(traveler).tree(target);
            return !tree.replanting() || plantable(traveler, tree);
        }

        @Override
        public TravelerWork.Status waitingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            TravelerWork.Status status = data(traveler).status(traveler, target);
            return status == TravelerWork.Status.WAITING ? TravelerWork.Status.TREE_REPLANT_BLOCKED : status;
        }

        @Override
        public TravelerWork.Status workingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            return plan.context() instanceof Cut cut ? cut.plant() ? TravelerWork.Status.TREE_REPLANT
                    : cut.leaf() ? TravelerWork.Status.TREE_LEAVES : TravelerWork.Status.WORKING
                    : TravelerWork.Status.TREE_VALIDATING;
        }

        @Override
        @Nullable
        public Plan prepare(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (!ready(traveler, target)) return null;
            Tree tree = data(traveler).tree(target);
            ServerLevel level = (ServerLevel)traveler.level();
            boolean leaf = tree.logStep >= tree.logs.size();
            boolean plant = tree.replanting();
            int step = plant ? tree.plantStep : leaf ? tree.leafStep : tree.logStep;
            Node node = plant ? null : (leaf ? tree.leaves : tree.logs).get(step);
            BlockPos pos = plant ? tree.base(step) : node.pos();
            BlockState before = level.getBlockState(pos);
            if (plant && !plantable(traveler, tree)) return null;
            boolean skip = leaf && !plant && tree.revokedLeaves.contains(pos.asLong());
            ItemStack tool = traveler.getMainHandItem().copy();
            boolean dropsEnabled = level.getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS);
            List<ItemStack> drops = skip || plant || !dropsEnabled ? List.of() : leaf
                    ? Block.getDrops(before, level, pos, null)
                    : Block.getDrops(before, level, pos, null, traveler, tool);
            int duration = leaf || plant ? 1 : Math.max(5,
                    (int)Math.ceil(before.getDestroySpeed(level, pos) * 30.0 / Math.max(1.0F, tool.getDestroySpeed(before))));
            return new Plan(drops, duration, new Cut(tree, tree.revision, pos, before, tool,
                    step, leaf, plant, skip, dropsEnabled));
        }

        @Override
        public boolean supplied(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof Cut cut)) return false;
            Tree tree = cut.tree();
            TravelerWorkInventory inventory = traveler.getWork().getInventory();
            Item sapling = tree.species.sapling.asItem();
            int needed = tree.width * tree.width - tree.plantStep;
            int available = inventory.carriedCount(sapling);
            inventory.reserve(sapling, cut.plant() ? needed : Math.min(needed, available));
            return !cut.plant() || available >= needed;
        }

        @Override
        public boolean validPlan(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof Cut cut) || !ready(traveler, target)
                    || data(traveler).tree(target) != cut.tree() || cut.tree().revision != cut.revision()
                    || !TravelerWorksites.contains(traveler, cut.pos())
                    || !traveler.level().getBlockState(cut.pos()).equals(cut.before())
                    || !ItemStack.isSameItemSameComponents(traveler.getMainHandItem(), cut.tool())
                    || traveler.getMainHandItem().getCount() != cut.tool().getCount()
                    || traveler.level().getGameRules().getBoolean(GameRules.RULE_DOBLOCKDROPS) != cut.dropsEnabled()) return false;
            Tree tree = cut.tree();
            return cut.step() == (cut.plant() ? tree.plantStep : cut.leaf() ? tree.leafStep : tree.logStep)
                    && (cut.skip() || cut.plant() || matches(cut.before(),
                    (cut.leaf() ? tree.leaves : tree.logs).get(cut.step()).state(), cut.leaf()));
        }

        @Override
        public boolean apply(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof Cut cut) || !validPlan(traveler, target, plan)) return false;
            ServerLevel level = (ServerLevel)traveler.level();
            Tree tree = cut.tree();
            TravelerTrees data = data(traveler);
            if (!EventHooks.canEntityGrief(level, traveler)) return false;
            if (cut.plant()) {
                BlockState sapling = tree.species.sapling.defaultBlockState();
                if (!plantable(traveler, tree)) return false;
                if (!traveler.getWork().getInventory().consumeSeed(tree.species.sapling.asItem(), ItemStack.EMPTY)) return false;
                data.changing = new Key(target.dimension(), cut.pos());
                try {
                    if (!level.setBlock(cut.pos(), sapling, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                } finally {
                    data.changing = null;
                }
                tree.plantStep++;
                traveler.getWork().getInventory().reserve(tree.species.sapling.asItem(), tree.width * tree.width - tree.plantStep);
                level.playSound(null, cut.pos(), SoundEvents.CROP_PLANTED, SoundSource.BLOCKS, 1.0F, 1.0F);
                level.gameEvent(GameEvent.BLOCK_PLACE, cut.pos(), GameEvent.Context.of(traveler, sapling));
            } else {
                if (!cut.skip()) {
                    data.changing = new Key(target.dimension(), cut.pos());
                    try {
                        if (!level.setBlock(cut.pos(), cut.before().getFluidState().createLegacyBlock(),
                                Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) return false;
                    } finally {
                        data.changing = null;
                    }
                    data.blocks.remove(new Key(target.dimension(), cut.pos()), tree);
                    level.levelEvent(2001, cut.pos(), Block.getId(cut.before()));
                    level.gameEvent(GameEvent.BLOCK_DESTROY, cut.pos(), GameEvent.Context.of(traveler, cut.before()));
                    if (!cut.leaf() && cut.before().getDestroySpeed(level, cut.pos()) != 0.0F) {
                        var tool = traveler.getMainHandItem().get(DataComponents.TOOL);
                        int damage = EnchantmentHelper.processDurabilityChange(level, traveler.getMainHandItem(),
                                tool == null ? 1 : tool.damagePerBlock());
                        traveler.getMainHandItem().hurtAndBreak(damage, level, traveler,
                                item -> traveler.onEquippedItemBroken(item, EquipmentSlot.MAINHAND));
                    }
                }
                if (cut.leaf()) tree.leafStep++;
                else tree.logStep++;
                Item sapling = tree.species.sapling.asItem();
                traveler.getWork().getInventory().reserve(sapling, Math.min(tree.width * tree.width,
                        traveler.getWork().getInventory().carriedCount(sapling)));
            }
            data.sites.setDirty();
            return true;
        }

        @Override
        public boolean finished(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            Tree tree = data(traveler).tree(target);
            if (tree == null) return true;
            if (tree.plantStep < tree.width * tree.width) return false;
            data(traveler).forget(tree);
            return true;
        }

        @Override
        public void cancel(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            // World changes already bump revision via block events and chunk unloads, so releasing must not
            // restart validation: with releaseWhenWaiting that would starve the tree forever.
            traveler.getWork().getInventory().releaseMissingReservations();
        }
    }

    void load(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag rows = tag.getList("Trees", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(row.getString("Dimension"));
            ResourceLocation feature = ResourceLocation.tryParse(row.getString("Feature"));
            Species species = Species.feature(feature);
            if (dimension == null || species == null || !row.contains("Anchor", Tag.TAG_LONG)) continue;
            int width = row.getInt("Width");
            if (width != 1 && width != 2) continue;
            List<Node> logs = readNodes(row.getList("Logs", Tag.TAG_COMPOUND), registries, species.log, MAX_LOGS);
            List<Node> leaves = readNodes(row.getList("Leaves", Tag.TAG_COMPOUND), registries, species.leaves, MAX_LEAVES);
            if (logs.isEmpty()) continue;
            Tree tree = new Tree(new Key(dimension, BlockPos.of(row.getLong("Anchor"))), feature, species, width, logs, leaves);
            tree.logStep = Math.clamp(row.getInt("LogStep"), 0, logs.size());
            tree.leafStep = Math.clamp(row.getInt("LeafStep"), 0, leaves.size());
            tree.plantStep = Math.clamp(row.getInt("PlantStep"), 0, width * width);
            tree.untrusted = row.getBoolean("Untrusted")
                    || logs.size() != row.getList("Logs", Tag.TAG_COMPOUND).size()
                    || leaves.size() != row.getList("Leaves", Tag.TAG_COMPOUND).size();
            tree.overflow = row.getBoolean("Overflow") || row.getList("Logs", Tag.TAG_COMPOUND).size() > MAX_LOGS
                    || row.getList("Leaves", Tag.TAG_COMPOUND).size() > MAX_LEAVES;
            for (long pos : row.getLongArray("RevokedLogs")) tree.revokedLogs.add(pos);
            for (long pos : row.getLongArray("RevokedLeaves")) tree.revokedLeaves.add(pos);
            if (tree.plantStep >= width * width || trees.putIfAbsent(tree.key, tree) != null) continue;
            index(tree);
            for (UUID site : sites.lumberSites(dimension, tree.key.pos())) configureCheck(tree, site);
        }
    }

    private static List<Node> readNodes(ListTag rows, HolderLookup.Provider registries, Block block, int limit) {
        List<Node> nodes = new ArrayList<>();
        Set<Long> positions = new HashSet<>();
        for (int i = 0; i < Math.min(rows.size(), limit); i++) {
            CompoundTag row = rows.getCompound(i);
            BlockState state = NbtUtils.readBlockState(registries.lookupOrThrow(Registries.BLOCK), row.getCompound("State"));
            if (row.contains("Position", Tag.TAG_LONG) && state.is(block) && positions.add(row.getLong("Position"))) {
                nodes.add(new Node(BlockPos.of(row.getLong("Position")), state));
            }
        }
        return nodes;
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 1);
        ListTag rows = new ListTag();
        for (Tree tree : trees.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("Dimension", tree.key.dimension().toString());
            row.putLong("Anchor", tree.key.pos().asLong());
            row.putString("Feature", tree.feature.toString());
            row.putInt("Width", tree.width);
            row.put("Logs", writeNodes(tree.logs));
            row.put("Leaves", writeNodes(tree.leaves));
            row.putInt("LogStep", tree.logStep);
            row.putInt("LeafStep", tree.leafStep);
            row.putInt("PlantStep", tree.plantStep);
            row.putBoolean("Untrusted", tree.untrusted);
            row.putBoolean("Overflow", tree.overflow);
            row.putLongArray("RevokedLogs", tree.revokedLogs.stream().mapToLong(Long::longValue).toArray());
            row.putLongArray("RevokedLeaves", tree.revokedLeaves.stream().mapToLong(Long::longValue).toArray());
            rows.add(row);
        }
        tag.put("Trees", rows);
        return tag;
    }

    private static ListTag writeNodes(List<Node> nodes) {
        ListTag rows = new ListTag();
        for (Node node : nodes) {
            CompoundTag row = new CompoundTag();
            row.putLong("Position", node.pos().asLong());
            row.put("State", NbtUtils.writeBlockState(node.state()));
            rows.add(row);
        }
        return rows;
    }
}
