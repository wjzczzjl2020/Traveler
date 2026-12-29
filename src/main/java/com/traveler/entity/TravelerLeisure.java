package com.traveler.entity;

import com.traveler.block.HighbackChairBlock;
import com.traveler.entity.TravelerChairBindings.Binding;
import java.util.EnumSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class TravelerLeisure extends Goal {
    public enum BindingResult {
        BOUND, INVALID_CHAIR, OCCUPIED, CLAIMED, UNAVAILABLE
    }

    public enum UnbindResult {
        UNBOUND, NOT_BOUND, NOT_OWNER, INVALID_CHAIR
    }

    public enum Status {
        INACTIVE, NIGHTTIME, NO_CHAIR, OTHER_DIMENSION, CHAIR_UNLOADED, INVALID_CHAIR,
        OCCUPIED, OUT_OF_RANGE, UNREACHABLE, GOING_TO_CHAIR, SITTING, INTERRUPTED, BLOCKED
    }

    private final TravelerEntity traveler;
    private CompoundTag savedData = new CompoundTag();
    private Status status = Status.INACTIVE;
    private int sitCooldownTicks;
    private int repathTicks;
    private int retryTicks;
    private Status retryStatus = Status.UNREACHABLE;
    private long lastProgressTick;
    private Vec3 progressPosition = Vec3.ZERO;

    public TravelerLeisure(TravelerEntity traveler) {
        this.traveler = traveler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public void load(CompoundTag tag) {
        savedData = tag.copy();
        sitCooldownTicks = Mth.clamp(tag.getInt("SitCooldownTicks"), 0, 100);
        repathTicks = 0;
        retryTicks = 0;
        status = Status.INACTIVE;
    }

    public CompoundTag save() {
        CompoundTag tag = savedData.copy();
        tag.putInt("SitCooldownTicks", sitCooldownTicks);
        Binding binding = getBinding();
        if (binding == null) {
            tag.remove("Chair");
        } else {
            CompoundTag chair = tag.getCompound("Chair").copy();
            chair.merge(TravelerBedBindings.writeBed(binding.chair()));
            tag.put("Chair", chair);
        }
        return tag;
    }

    @Nullable
    public Binding getBinding() {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return null;
        }
        Binding binding = TravelerChairBindings.get(level).getForCharacter(traveler.getCharacterId().orElseThrow());
        if (binding == null || !binding.entityId().equals(traveler.getUUID())
                || traveler.ownerId().filter(binding.ownerId()::equals).isEmpty()) return null;
        if (binding.chair().dimension().equals(level.dimension())
                && TravelerBedBindings.isLoaded(level, binding.chair().pos())
                && !binding.chair().pos().equals(HighbackChairBlock.basePos(level, binding.chair().pos()))) {
            TravelerChairBindings.get(level).unbind(binding);
            return null;
        }
        return binding;
    }

    public BindingResult bind(ServerPlayer player, BlockPos clickedPos) {
        if (!(traveler.level() instanceof ServerLevel level) || player.level() != level
                || !traveler.isAlive() || traveler.isRemoved() || !traveler.isOwnedBy(player)
                || !player.isAlive() || player.isSpectator() || traveler.getCharacterId().isEmpty()
                || !player.canInteractWithBlock(clickedPos, 0.0) || !level.mayInteract(player, clickedPos)) {
            return BindingResult.UNAVAILABLE;
        }
        BlockPos base = HighbackChairBlock.basePos(level, clickedPos);
        if (base == null || !level.getWorldBorder().isWithinBounds(base)) {
            return BindingResult.INVALID_CHAIR;
        }
        if (!level.mayInteract(player, base) || !level.mayInteract(player, base.above())) {
            return BindingResult.UNAVAILABLE;
        }
        TravelerChairBindings data = TravelerChairBindings.get(level);
        Binding existing = data.getAt(level.dimension(), base);
        if (existing != null && !existing.characterId().equals(traveler.getCharacterId().orElseThrow())) {
            return BindingResult.CLAIMED;
        }
        if (ChairSeatEntity.isOccupied(level, base)
                && !(traveler.getVehicle() instanceof ChairSeatEntity seat && seat.getChairPos().equals(base))) {
            return BindingResult.OCCUPIED;
        }
        onOwnerCommand();
        data.bind(traveler, base);
        TravelerRoster.recordAlive(traveler);
        return BindingResult.BOUND;
    }

    public static UnbindResult unbind(ServerPlayer player, BlockPos clickedPos) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || !player.canInteractWithBlock(clickedPos, 0.0)
                || !level.mayInteract(player, clickedPos)) {
            return UnbindResult.NOT_OWNER;
        }
        BlockPos base = HighbackChairBlock.basePos(level, clickedPos);
        if (base == null) {
            return UnbindResult.INVALID_CHAIR;
        }
        if (!level.mayInteract(player, base) || !level.mayInteract(player, base.above())) {
            return UnbindResult.NOT_OWNER;
        }
        TravelerChairBindings data = TravelerChairBindings.get(level);
        Binding binding = data.getAt(level.dimension(), base);
        if (binding == null) {
            return UnbindResult.NOT_BOUND;
        }
        if (!binding.ownerId().equals(player.getUUID())) {
            return UnbindResult.NOT_OWNER;
        }
        data.unbind(binding);
        if (level.getEntity(binding.entityId()) instanceof TravelerEntity companion
                && companion.getCharacterId().filter(binding.characterId()::equals).isPresent()) {
            companion.getLeisure().onOwnerCommand();
            TravelerRoster.recordAlive(companion);
        }
        return UnbindResult.UNBOUND;
    }

    private boolean nightTime() {
        return TravelerSchedule.evening(traveler);
    }

    /** 工作同伴傍晚坐椅时段：18:00-21:00 有椅子即可坐；21:00 后只有未绑定床时才继续坐到次日工作。 */
    private boolean workSitPeriod() {
        if (traveler.getMovement().getMode() != TravelerMovement.Mode.WORK || getBinding() == null) {
            return false;
        }
        if (!TravelerSchedule.evening(traveler) || traveler.getWork().isEveningDeliveryPending()) {
            return false;
        }
        return !TravelerSchedule.bedtime(traveler) || traveler.getSleep().getBinding() == null;
    }

    private boolean canRelax() {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isRecruited() || !traveler.isAlive()
                || traveler.isNoAi() || traveler.getTarget() != null || traveler.isSkillCasting() || traveler.isSleeping()
                || traveler.isPassenger() && !(traveler.getVehicle() instanceof ChairSeatEntity)
                || traveler.isVehicle() || traveler.isLeashed() || traveler.isInWaterOrBubble() || traveler.isInLava()) {
            return false;
        }
        TravelerMovement.Mode mode = traveler.getMovement().getMode();
        if (mode == TravelerMovement.Mode.WORK) {
            return workSitPeriod();
        }
        if (mode != TravelerMovement.Mode.LEISURE || nightTime()) {
            return false;
        }
        ServerPlayer owner = traveler.ownerId().map(level.getServer().getPlayerList()::getPlayer).orElse(null);
        return owner != null && owner.level() == level && owner.isAlive() && !owner.isSpectator();
    }

    public void serverTick() {
        if (sitCooldownTicks > 0) {
            sitCooldownTicks--;
        }
        if (retryTicks > 0) {
            retryTicks--;
        }
        if (traveler.getVehicle() instanceof ChairSeatEntity seat) {
            Binding binding = getBinding();
            if (!canRelax() || sitCooldownTicks > 0 || binding == null
                    || !binding.chair().dimension().equals(traveler.level().dimension())
                    || !seat.getChairPos().equals(binding.chair().pos())
                    || !binding.chair().pos().equals(HighbackChairBlock.basePos(traveler.level(), binding.chair().pos()))
                    || !traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(binding.chair().pos()))) {
                interrupt();
            } else {
                status = Status.SITTING;
            }
        }
        TravelerMovement.Mode mode = traveler.getMovement().getMode();
        if ((mode != TravelerMovement.Mode.LEISURE && mode != TravelerMovement.Mode.WORK) || !traveler.isRecruited()) {
            status = Status.INACTIVE;
        } else if (mode == TravelerMovement.Mode.LEISURE && nightTime()) {
            status = Status.NIGHTTIME;
        } else if (mode == TravelerMovement.Mode.WORK && !workSitPeriod()) {
            status = Status.INACTIVE;
        } else if (!canRelax() || sitCooldownTicks > 0) {
            status = Status.INTERRUPTED;
        } else if (!traveler.isPassenger() && !traveler.getMovement().isWithinSleepBoundary(traveler.position())) {
            status = Status.OUT_OF_RANGE;
        }
    }

    public void interrupt() {
        sitCooldownTicks = 100;
        onOwnerCommand();
    }

    public void onOwnerCommand() {
        retryTicks = 0;
        repathTicks = 0;
        resetProgress();
        dismountChair();
        if (status == Status.GOING_TO_CHAIR) {
            traveler.getNavigation().stop();
        }
        status = Status.INTERRUPTED;
    }

    /** Steps off the chair onto a walkable neighbour so pathfinding to the bed does not start inside the chair block. */
    private void dismountChair() {
        if (!(traveler.getVehicle() instanceof ChairSeatEntity seat)) {
            return;
        }
        BlockPos base = seat.getChairPos();
        traveler.stopRiding();
        if (traveler.level() instanceof ServerLevel level) {
            placeBesideChair(level, base);
        }
    }

    private void placeBesideChair(ServerLevel level, BlockPos base) {
        BlockState state = level.getBlockState(base);
        Direction facing = state.getBlock() instanceof HighbackChairBlock
                ? state.getValue(HighbackChairBlock.FACING) : Direction.NORTH;
        Direction[] order = {facing, facing.getClockWise(), facing.getCounterClockWise(), facing.getOpposite()};
        for (int radius = 1; radius <= 2; radius++) {
            for (int dy = 0; dy <= 1; dy++) {
                for (Direction dir : order) {
                    BlockPos candidate = base.offset(dir.getStepX() * radius, dy, dir.getStepZ() * radius);
                    Vec3 center = Vec3.atBottomCenterOf(candidate);
                    if (!traveler.getMovement().isWithinSleepBoundary(center)
                            || !loadedArea(level, candidate.below(), candidate.above())) {
                        continue;
                    }
                    if (!level.getBlockState(candidate).isAir() || !level.getBlockState(candidate.above()).isAir()
                            || !TravelerRevival.isSafePosition(traveler, candidate)) {
                        continue;
                    }
                    traveler.setPos(center.x, center.y, center.z);
                    traveler.setDeltaMovement(Vec3.ZERO);
                    traveler.fallDistance = 0.0F;
                    traveler.getNavigation().stop();
                    return;
                }
            }
        }
    }

    @Override
    public boolean canUse() {
        return canRelax() && (traveler.getVehicle() instanceof ChairSeatEntity
                || traveler.getMovement().isWithinSleepBoundary(traveler.position()));
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        repathTicks = 0;
        resetProgress();
    }

    @Override
    public void stop() {
        traveler.getNavigation().stop();
        dismountChair();
        repathTicks = 0;
    }

    @Override
    public void tick() {
        if (!canRelax()) {
            stop();
            return;
        }
        if (sitCooldownTicks > 0) {
            waitAtChair(Status.INTERRUPTED);
            return;
        }
        Binding binding = getBinding();
        if (binding == null) {
            waitAtChair(Status.NO_CHAIR);
            return;
        }
        ServerLevel level = (ServerLevel) traveler.level();
        if (!binding.chair().dimension().equals(level.dimension())) {
            waitAtChair(Status.OTHER_DIMENSION);
            return;
        }
        BlockPos base = binding.chair().pos();
        if (!loadedArea(level, base.offset(-2, -1, -2), base.offset(2, 3, 2))) {
            waitAtChair(Status.CHAIR_UNLOADED);
            return;
        }
        if (!base.equals(HighbackChairBlock.basePos(level, base))) {
            waitAtChair(Status.INVALID_CHAIR);
            return;
        }
        if (!traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(base))) {
            waitAtChair(Status.OUT_OF_RANGE);
            return;
        }
        if (traveler.getVehicle() instanceof ChairSeatEntity seat && seat.getChairPos().equals(base)) {
            status = Status.SITTING;
            traveler.getNavigation().stop();
            return;
        }
        if (ChairSeatEntity.isOccupied(level, base)) {
            waitAtChair(Status.OCCUPIED);
            return;
        }
        if (retryTicks > 0) {
            waitAtChair(retryStatus);
            return;
        }
        if (closeToChair(level, base)) {
            traveler.getNavigation().stop();
            traveler.stopUsingItem();
            if (ChairSeatEntity.sit(level, base, traveler)) {
                status = Status.SITTING;
                TravelerRoster.recordAlive(traveler);
            } else {
                retryTicks = 100;
                retryStatus = Status.BLOCKED;
                waitAtChair(Status.BLOCKED);
            }
            return;
        }
        if (traveler.position().distanceToSqr(progressPosition) >= 0.25) {
            resetProgress();
        } else if (level.getGameTime() - lastProgressTick >= 100) {
            failPath();
            return;
        }
        Path current = traveler.getNavigation().getPath();
        if (current != null && !pathAllowed(level, current)) {
            failPath();
            return;
        }
        if (repathTicks > 0) {
            repathTicks--;
            status = Status.GOING_TO_CHAIR;
            return;
        }
        repathTicks = 20;
        int searchRadius = (int) (traveler.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE) + 8.0);
        BlockPos origin = traveler.blockPosition();
        if (!loadedArea(level, origin.offset(-searchRadius, 0, -searchRadius), origin.offset(searchRadius, 0, searchRadius))) {
            waitAtChair(Status.CHAIR_UNLOADED);
            return;
        }
        Path best = null;
        Direction facing = level.getBlockState(base).getValue(HighbackChairBlock.FACING);
        for (Direction approach : new Direction[] {facing, facing.getClockWise(), facing.getCounterClockWise()}) {
            Vec3 destination = Vec3.atBottomCenterOf(base.relative(approach));
            Vec3 offset = destination.subtract(traveler.position());
            if (offset.lengthSqr() > 144.0) {
                destination = traveler.position().add(offset.normalize().scale(12.0));
            }
            BlockPos pos = BlockPos.containing(destination);
            if (!traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(pos))) {
                continue;
            }
            Path candidate = traveler.getNavigation().createPath(pos, 0);
            if (candidate != null && candidate.canReach() && candidate.getNodeCount() > 0 && pathAllowed(level, candidate)
                    && (best == null || candidate.getNodeCount() < best.getNodeCount())) {
                best = candidate;
            }
        }
        if (best == null || !traveler.getNavigation().moveTo(best, traveler.getNavigationSpeed(TravelerMovement.WALK_SPEED))) {
            failPath();
        } else {
            status = Status.GOING_TO_CHAIR;
        }
    }

    private boolean closeToChair(ServerLevel level, BlockPos base) {
        Vec3 center = Vec3.atBottomCenterOf(base);
        if (traveler.position().distanceToSqr(center) > 2.25 || Math.abs(traveler.getY() - base.getY()) > 0.75) {
            return false;
        }
        Vec3 facing = Vec3.atLowerCornerOf(level.getBlockState(base).getValue(HighbackChairBlock.FACING).getNormal());
        if (traveler.position().subtract(center).dot(facing) < -0.1) {
            return false;
        }
        BlockHitResult hit = level.clip(new ClipContext(traveler.getEyePosition(), center.add(0, 0.8, 0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(base) || hit.getBlockPos().equals(base.above());
    }

    private boolean pathAllowed(ServerLevel level, Path path) {
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            BlockPos pos = new BlockPos(node.x, node.y, node.z);
            if (!loadedArea(level, pos.offset(-1, -1, -1), pos.offset(1, 2, 1))
                    || !traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(pos))) {
                return false;
            }
        }
        return true;
    }

    private static boolean loadedArea(ServerLevel level, BlockPos min, BlockPos max) {
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private void resetProgress() {
        lastProgressTick = traveler.level().getGameTime();
        progressPosition = traveler.position();
    }

    private void waitAtChair(Status reason) {
        traveler.getNavigation().stop();
        status = reason;
        resetProgress();
    }

    private void failPath() {
        retryTicks = 100;
        retryStatus = Status.UNREACHABLE;
        waitAtChair(Status.UNREACHABLE);
    }

    public Status getStatus() {
        return status;
    }
}
