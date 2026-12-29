package com.traveler.entity;

import com.traveler.worksite.TravelerWorksites;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.CollisionGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.PathNavigationRegion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.border.WorldBorder;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathFinder;
import net.minecraft.world.level.pathfinder.PathfindingContext;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.event.EventHooks;

public final class TravelerWorkNavigation extends GroundPathNavigation {
    private static final float WORK_PATH_RANGE = 128.0F;
    private final Map<BlockPos, BlockState> openedGates = new HashMap<>();
    private final Map<BlockPos, BlockState> openedDoors = new HashMap<>();
    @Nullable private BooleanSupplier interactionReached;
    private boolean extendedPath;
    private boolean leafPassage;
    @Nullable private Predicate<BlockPos> leafAllowed;

    public TravelerWorkNavigation(Mob mob, Level level) {
        super(mob, level);
        // 允许寻路穿过水面节点，农民才能进入一格深的水田维护水稻。
        setCanFloat(true);
    }

    /** 伐木工寻路时可穿过工作区内树叶节点，并在行进中清理挡路树叶。 */
    void setLeafPassage(boolean enabled, @Nullable TravelerEntity traveler) {
        leafPassage = enabled && traveler != null && traveler.level() instanceof ServerLevel;
        leafAllowed = leafPassage ? pos -> TravelerWorksites.contains(traveler, pos) : null;
    }

    boolean passableLeaf(BlockPos pos) {
        return leafPassage && leafAllowed != null && leafAllowed.test(pos);
    }

    @Override
    protected PathFinder createPathFinder(int maxVisitedNodes) {
        GateWalkNodeEvaluator evaluator = new GateWalkNodeEvaluator(this);
        evaluator.setCanPassDoors(true);
        this.nodeEvaluator = evaluator;
        // Work paths may span WORK_PATH_RANGE blocks (storage/trees across the worksite). Vanilla sizes
        // the visited-node budget from the small FOLLOW_RANGE attribute (16 * 16 nodes), so valid long
        // paths ran out of budget and were reported as unreachable.
        return new PathFinder(evaluator, Math.max(maxVisitedNodes, 8192));
    }

    /** 自主送修等跨区行程使用与工作寻路相同的长距离搜索范围。 */
    @Nullable
    public Path createLongPath(Set<BlockPos> targets) {
        extendedPath = true;
        try {
            return createPath(targets, 0);
        } finally {
            extendedPath = false;
        }
    }

    @Override
    protected Path createPath(Set<BlockPos> targets, int regionOffset, boolean offsetUpward, int accuracy, float followRange) {
        TravelerEntity traveler = workTraveler();
        if (traveler == null
                || traveler.getMovement().getMode() != TravelerMovement.Mode.WORK && !extendedPath) {
            return super.createPath(targets, regionOffset, offsetUpward, accuracy, followRange);
        }
        return super.createPath(targets, regionOffset, offsetUpward, accuracy, Math.max(followRange, WORK_PATH_RANGE));
    }

    @Override
    public boolean moveTo(@Nullable Path path, double speed) {
        interactionReached = null;
        if (path == null || path.getNodeCount() == 0) {
            return super.moveTo(path, speed);
        }
        // sameAs compares node coordinates only, so a finished path with the same target would
        // otherwise be kept and reject the fresh route. Always install the new path first.
        this.path = path;
        return super.moveTo(path, speed);
    }

    boolean moveToInteraction(Path path, double speed, BooleanSupplier reached) {
        if (!moveTo(path, speed)) return false;
        interactionReached = reached;
        return true;
    }

    @Override
    protected void followThePath() {
        TravelerEntity traveler = workTraveler();
        // Vanilla waypoint tolerance can end even a one-node path just outside interaction range.
        if (interactionReached != null && traveler == mob
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && traveler.getTarget() == null
                && path != null && path.canReach() && path.getNextNodeIndex() == path.getNodeCount() - 1) {
            if (interactionReached.getAsBoolean()) {
                stop();
            } else {
                doStuckDetection(getTempMobPos());
            }
            return;
        }
        super.followThePath();
    }

    @Override
    public void tick() {
        TravelerEntity traveler = workTraveler();
        if (traveler != null) {
            closePassedGates(traveler);
            closePassedDoors(traveler);
            openUpcomingGates(traveler);
        }
        super.tick();
    }

    @Override
    public void stop() {
        interactionReached = null;
        super.stop();
        TravelerEntity traveler = workTraveler();
        if (traveler != null) {
            closePassedGates(traveler);
            closePassedDoors(traveler);
        }
    }

    private boolean canUseGates() {
        TravelerEntity traveler = workTraveler();
        return traveler == mob && !traveler.isPassenger()
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && traveler.getProgression().getProfession() == TravelerProgression.Profession.RANCHER
                && TravelerWorksites.canWork(traveler) && EventHooks.canEntityGrief(level, traveler);
    }

    private boolean canUseDoors() {
        TravelerEntity traveler = workTraveler();
        return traveler == mob && !traveler.isPassenger()
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && (TravelerWorksites.canWork(traveler)
                        || traveler.getSleep().getStatus() == TravelerSleep.Status.GOING_TO_BED);
    }

    private boolean canUsePassages() {
        return canUseGates() || canUseDoors();
    }

    private boolean canUseGate(BlockPos pos, BlockState state) {
        TravelerEntity traveler = workTraveler();
        return canUseGates() && state.getBlock() instanceof FenceGateBlock && traveler != null
                && nearWorksite(traveler, pos) && level.hasChunkAt(pos)
                && WalkNodeEvaluator.getFloorLevel(level, pos) >= pos.getY() - 0.5
                && (state.getValue(FenceGateBlock.OPEN)
                        || !state.getValue(FenceGateBlock.POWERED) && !level.hasNeighborSignal(pos));
    }

    private static boolean nearWorksite(TravelerEntity traveler, BlockPos pos) {
        return TravelerWorksites.contains(traveler, pos)
                || TravelerWorksites.contains(traveler, pos.north())
                || TravelerWorksites.contains(traveler, pos.south())
                || TravelerWorksites.contains(traveler, pos.east())
                || TravelerWorksites.contains(traveler, pos.west());
    }

    boolean canUseDoor(BlockPos pos, BlockState state) {
        TravelerEntity traveler = workTraveler();
        return state.getBlock() instanceof DoorBlock door && door.type().canOpenByHand()
                && traveler != null && canUseDoors() && level.hasChunkAt(pos)
                && (state.getValue(DoorBlock.OPEN) || !state.getValue(DoorBlock.POWERED));
    }

    boolean canUsePassage(BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof FenceGateBlock) return canUseGate(pos, state);
        if (state.getBlock() instanceof DoorBlock) return canUseDoor(pos, state);
        return false;
    }

    public boolean guardsGate(BlockPos pos) {
        TravelerEntity traveler = workTraveler();
        return traveler == mob && traveler.isAlive() && !traveler.isRemoved()
                && traveler.getProgression().getProfession() == TravelerProgression.Profession.RANCHER
                && TravelerWorksites.canWork(traveler)
                && nearWorksite(traveler, pos) && level.hasChunkAt(pos)
                && openedGates.get(pos) == level.getBlockState(pos)
                && openedGates.containsKey(pos) && !openedGates.get(pos).getValue(FenceGateBlock.POWERED)
                && !level.hasNeighborSignal(pos) && EventHooks.canEntityGrief(level, traveler);
    }

    public void closeGatesAfterMove() {
        TravelerEntity traveler = workTraveler();
        if (traveler != null) {
            closePassedGates(traveler);
            closePassedDoors(traveler);
        }
    }

    public void releaseGates() {
        TravelerEntity traveler = workTraveler();
        if (traveler == null || !(level instanceof net.minecraft.server.level.ServerLevel serverLevel)) return;
        stop();
        for (BlockPos pos : openedGates.keySet()) {
            TravelerWorksites.get(serverLevel).ranching().releaseGate(traveler, pos);
        }
        openedGates.clear();
        for (Map.Entry<BlockPos, BlockState> entry : openedDoors.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state == entry.getValue() && state.getBlock() instanceof DoorBlock door) {
                door.setOpen(null, level, state, pos, false);
            }
        }
        openedDoors.clear();
    }

    private void openUpcomingGates(TravelerEntity traveler) {
        Path path = getPath();
        if (path == null || path.isDone() || !canUsePassages()) {
            return;
        }
        // Vanilla can advance past the gate/door node before the body crosses its plane.
        int first = Math.max(0, path.getNextNodeIndex() - 1);
        int last = Math.min(path.getNodeCount(), path.getNextNodeIndex() + 4);
        for (int index = first; index < last; index++) {
            BlockPos pos = path.getNode(index).asBlockPos();
            if (Math.abs(mob.getX() - (pos.getX() + 0.5)) > 1.0
                    || Math.abs(mob.getZ() - (pos.getZ() + 0.5)) > 1.0
                    || Math.abs(mob.getY() - pos.getY()) > 1.5
                    || !level.hasChunkAt(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            if (state.getBlock() instanceof FenceGateBlock) {
                if (!canUseGate(pos, state) || state.getValue(FenceGateBlock.OPEN)
                        || state.getValue(FenceGateBlock.POWERED) || level.hasNeighborSignal(pos)) {
                    continue;
                }
                BlockState opened = state.setValue(FenceGateBlock.OPEN, true);
                if (setGate(pos, opened, true)) {
                    openedGates.put(pos.immutable(), opened);
                    TravelerWorksites.get((net.minecraft.server.level.ServerLevel)level).ranching().openedGate(traveler, pos);
                }
            } else if (state.getBlock() instanceof DoorBlock) {
                BlockPos lower = state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER ? pos.below() : pos;
                BlockState doorState = lower.equals(pos) ? state : level.getBlockState(lower);
                if (!(doorState.getBlock() instanceof DoorBlock door) || !canUseDoor(lower, doorState)
                        || doorState.getValue(DoorBlock.OPEN) || doorState.getValue(DoorBlock.POWERED)) {
                    continue;
                }
                BlockState opened = doorState.setValue(DoorBlock.OPEN, true);
                door.setOpen(mob, level, doorState, lower, true);
                openedDoors.put(lower.immutable(), opened);
            }
        }
    }

    private void closePassedGates(TravelerEntity traveler) {
        Iterator<Map.Entry<BlockPos, BlockState>> iterator = openedGates.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, BlockState> entry = iterator.next();
            BlockPos pos = entry.getKey();
            if (!nearWorksite(traveler, pos) || !level.hasChunkAt(pos)) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            var ranching = TravelerWorksites.get((net.minecraft.server.level.ServerLevel)level).ranching();
            if (state != entry.getValue() || !ranching.ownsGate(traveler, pos)
                    || state.getValue(FenceGateBlock.POWERED) || level.hasNeighborSignal(pos)) {
                ranching.releaseGate(traveler, pos);
                iterator.remove();
                continue;
            }
            if (gateStillAhead(pos) || !EventHooks.canEntityGrief(level, traveler)) {
                continue;
            }
            BlockState closed = state.setValue(FenceGateBlock.OPEN, false);
            AABB doorway = closed.getCollisionShape(level, pos, CollisionContext.of(mob)).bounds().move(pos).deflate(1.0E-7);
            if (!level.getEntities((Entity)null, doorway, entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) {
                continue;
            }
            if (setGate(pos, closed, false)) {
                ranching.releaseGate(traveler, pos);
                iterator.remove();
            }
        }
    }

    private void closePassedDoors(TravelerEntity traveler) {
        if (openedDoors.isEmpty()) return;
        Iterator<Map.Entry<BlockPos, BlockState>> iterator = openedDoors.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<BlockPos, BlockState> entry = iterator.next();
            BlockPos pos = entry.getKey();
            if (!level.hasChunkAt(pos)) continue;
            BlockState state = level.getBlockState(pos);
            if (state != entry.getValue() || !(state.getBlock() instanceof DoorBlock door)
                    || !state.getValue(DoorBlock.OPEN) || state.getValue(DoorBlock.POWERED)) {
                iterator.remove();
                continue;
            }
            if (passageStillAhead(pos)) continue;
            BlockState closed = state.setValue(DoorBlock.OPEN, false);
            AABB doorway = closed.getCollisionShape(level, pos, CollisionContext.of(mob)).bounds().move(pos).deflate(1.0E-7);
            if (!level.getEntities((Entity)null, doorway, entity -> entity.isAlive() && !entity.isSpectator()).isEmpty()) {
                continue;
            }
            door.setOpen(mob, level, state, pos, false);
            iterator.remove();
        }
    }

    private boolean passageStillAhead(BlockPos pos) {
        Path path = getPath();
        if (path == null || path.isDone() || !pos.closerToCenterThan(mob.position(), 3.0)) {
            return false;
        }
        // Vanilla advances the passage node before the body has crossed its plane.
        for (int index = Math.max(0, path.getNextNodeIndex() - 1);
                index < Math.min(path.getNodeCount(), path.getNextNodeIndex() + 3); index++) {
            if (path.getNode(index).asBlockPos().equals(pos)) {
                return true;
            }
        }
        return false;
    }

    private boolean gateStillAhead(BlockPos pos) {
        return canUseGates() && passageStillAhead(pos);
    }

    private boolean setGate(BlockPos pos, BlockState state, boolean open) {
        if (!level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE)) {
            return false;
        }
        FenceGateBlock gate = (FenceGateBlock)state.getBlock();
        level.playSound(null, pos, open ? gate.openSound : gate.closeSound, SoundSource.BLOCKS,
                1.0F, level.random.nextFloat() * 0.1F + 0.9F);
        level.gameEvent(mob, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return true;
    }

    @Nullable
    private TravelerEntity workTraveler() {
        if (mob instanceof TravelerEntity traveler) {
            return traveler;
        }
        if (mob.getControllingPassenger() instanceof TravelerEntity traveler && traveler.getVehicle() == mob
                && TravelerMounts.isRiding(traveler)) {
            return traveler;
        }
        return null;
    }

    private static double walkSurface(BlockGetter level, BlockPos pos) {
        double height = WalkNodeEvaluator.getFloorLevel(level, pos);
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof SnowLayerBlock && state.getValue(SnowLayerBlock.LAYERS) < 5) {
            VoxelShape snow = state.getCollisionShape(level, pos);
            if (!snow.isEmpty()) height = Math.max(height, pos.getY() + snow.max(net.minecraft.core.Direction.Axis.Y));
        }
        return height;
    }

    @Nullable
    public static Vec3 standPosition(TravelerEntity traveler, BlockPos pos) {
        return standPosition(traveler, pos, false);
    }

    /**
     * 农民可站立的一格深水源：脚下是水（或水稻等含水方块），上方无液体，下方有实心支撑。
     * 仅对农民开放，其他职业仍沿用原有“站立点不得含水”的规则。
     */
    public static boolean isShallowWaterStand(TravelerEntity traveler, BlockPos pos) {
        if (traveler.getProgression().getProfession() != TravelerProgression.Profession.FARMER) return false;
        Level level = traveler.level();
        if (!level.getFluidState(pos).is(net.minecraft.tags.FluidTags.WATER)) return false;
        if (!level.getFluidState(pos.above()).isEmpty()) return false;
        return !level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty();
    }

    @Nullable
    public static Vec3 standPosition(TravelerEntity traveler, BlockPos pos, boolean allowAnimals) {
        Level level = traveler.level();
        if (!TravelerWorksites.contains(traveler, pos.below()) || !TravelerWorksites.contains(traveler, pos)) {
            return null;
        }
        VoxelShape support = level.getBlockState(pos.below()).getCollisionShape(level, pos.below());
        if (support.isEmpty()) return null;
        double height = support.max(net.minecraft.core.Direction.Axis.Y);
        PathType pathType = WalkNodeEvaluator.getPathTypeStatic(traveler, pos);
        boolean shallowWater = isShallowWaterStand(traveler, pos);
        if (pathType != PathType.WALKABLE && !(pathType == PathType.OPEN && height >= 0.75)
                && !(shallowWater && (pathType == PathType.WATER || pathType == PathType.OPEN))) return null;
        Vec3 point = new Vec3(pos.getX() + 0.5, walkSurface(level, pos), pos.getZ() + 0.5);
        AABB box = traveler.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(point);
        // Leaves have no collision, but the standing check below also rejects tall grass, flowers
        // and other passable decoration when they overlap the body box. Treat any position whose
        // only obstruction is non-solid decoration as usable, so a companion can stand under a
        // canopy instead of reporting "cannot reach" next to an otherwise open trunk.
        if (!TravelerWorksites.containsBox(traveler, box) || !shallowWater && level.containsAnyLiquid(box)
                || !level.getEntities(traveler, box, entity -> entity.isAlive() && !entity.isSpectator()
                        && (entity.canBeCollidedWith() || entity instanceof net.minecraft.world.entity.LivingEntity
                                && !(allowAnimals && entity instanceof net.minecraft.world.entity.animal.Animal))).isEmpty()
                || !hasStandingRoom(traveler, level, box)) {
            return null;
        }
        return point;
    }

    /** True when the body box is clear of blocks that actually obstruct movement. */
    private static boolean hasStandingRoom(TravelerEntity traveler, Level level, AABB box) {
        if (level.noCollision(traveler, box)) return true;
        // Fall back to ignoring purely decorative shapes (grass, flowers, leaves, saplings).
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (state.getCollisionShape(level, pos).isEmpty()) continue;
            if (!state.canOcclude() || state.is(BlockTags.LEAVES)) continue;
            return false;
        }
        return true;
    }

    private static final class GateCollisionView implements CollisionGetter {
        private final PathNavigationRegion region;
        private final TravelerWorkNavigation navigation;

        private GateCollisionView(PathNavigationRegion region, TravelerWorkNavigation navigation) {
            this.region = region;
            this.navigation = navigation;
        }

        @Override
        public BlockState getBlockState(BlockPos pos) {
            BlockState state = region.getBlockState(pos);
            if (state.getBlock() instanceof FenceGateBlock && navigation.canUseGate(pos, state)) {
                return state.setValue(FenceGateBlock.OPEN, true);
            }
            if (state.getBlock() instanceof DoorBlock && navigation.canUseDoor(pos, state)) {
                return state.setValue(DoorBlock.OPEN, true);
            }
            return state;
        }

        @Override
        public BlockGetter getChunkForCollisions(int chunkX, int chunkZ) {
            return this;
        }

        @Override
        public WorldBorder getWorldBorder() {
            return region.getWorldBorder();
        }

        @Override
        public List<VoxelShape> getEntityCollisions(@Nullable Entity entity, AABB box) {
            return region.getEntityCollisions(entity, box);
        }

        @Nullable
        @Override
        public BlockEntity getBlockEntity(BlockPos pos) {
            return region.getBlockEntity(pos);
        }

        @Override
        public FluidState getFluidState(BlockPos pos) {
            return region.getFluidState(pos);
        }

        @Override
        public int getMinBuildHeight() {
            return region.getMinBuildHeight();
        }

        @Override
        public int getHeight() {
            return region.getHeight();
        }
    }

    private static final class GateWalkNodeEvaluator extends WalkNodeEvaluator {
        private final TravelerWorkNavigation navigation;
        private boolean gateSearch;
        private PathfindingContext actualContext;

        private GateWalkNodeEvaluator(TravelerWorkNavigation navigation) {
            this.navigation = navigation;
        }

        @Override
        public void prepare(PathNavigationRegion region, Mob mob) {
            super.prepare(region, mob);
            actualContext = currentContext;
            gateSearch = navigation.canUsePassages();
            if (gateSearch) {
                currentContext = new PathfindingContext(new GateCollisionView(region, navigation), mob);
            }
        }

        @Override
        public void done() {
            gateSearch = false;
            actualContext = null;
            super.done();
        }

        @Override
        public PathType getPathType(PathfindingContext context, int x, int y, int z) {
            if (navigation.leafPassage && actualContext != null) {
                BlockPos pos = new BlockPos(x, y, z);
                if (navigation.passableLeaf(pos) && actualContext.getBlockState(pos).is(BlockTags.LEAVES)) {
                    return PathType.OPEN;
                }
            }
            if (gateSearch) {
                BlockPos pos = new BlockPos(x, y, z);
                BlockState state = actualContext.getBlockState(pos);
                // The server cache describes the real closed passage, not this search's open collision view.
                if (navigation.canUsePassage(pos, state)) {
                    return state.getBlock() instanceof DoorBlock
                            && state.getValue(DoorBlock.HALF) == DoubleBlockHalf.UPPER
                            ? PathType.OPEN : PathType.WALKABLE_DOOR;
                }
                if (state.isAir() && navigation.canUsePassage(pos.below(), actualContext.getBlockState(pos.below()))) {
                    return PathType.OPEN;
                }
            }
            return super.getPathType(gateSearch ? actualContext : context, x, y, z);
        }

        @Override
        protected double getFloorLevel(BlockPos pos) {
            if (gateSearch) {
                BlockState state = currentContext.getBlockState(pos);
                if (state.getBlock() instanceof SnowLayerBlock && state.getValue(SnowLayerBlock.LAYERS) < 5) {
                    return walkSurface(currentContext.level(), pos);
                }
            }
            return super.getFloorLevel(pos);
        }
    }
}
