package com.traveler.entity;

import com.traveler.entity.TravelerBedBindings.Binding;
import com.traveler.worksite.TravelerWorksites;
import java.util.EnumSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class TravelerSleep extends Goal {
    public enum BindingResult {
        BOUND, INVALID_BED, OCCUPIED, CLAIMED, UNAVAILABLE
    }

    public enum UnbindResult {
        UNBOUND, NOT_BOUND, NOT_OWNER, INVALID_BED, WAKE_BLOCKED
    }

    public enum Status {
        INACTIVE, DAYTIME, NO_BED, OTHER_DIMENSION, BED_UNLOADED, INVALID_BED,
        OCCUPIED, OUT_OF_RANGE, UNREACHABLE, GOING_TO_BED, SLEEPING, INTERRUPTED, UNSAFE_DIMENSION
    }

    private final TravelerEntity traveler;
    private CompoundTag savedData = new CompoundTag();
    private Status status = Status.INACTIVE;
    private int wakeCooldownTicks;
    private int repathTicks;
    private int retryTicks;
    private long lastProgressTick;
    private Vec3 progressPosition = Vec3.ZERO;
    private boolean validateLoadedSleep;

    public TravelerSleep(TravelerEntity traveler) {
        this.traveler = traveler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public void load(CompoundTag tag) {
        savedData = tag.copy();
        wakeCooldownTicks = Mth.clamp(tag.getInt("WakeCooldownTicks"), 0, 100);
        validateLoadedSleep = true;
        repathTicks = 0;
        retryTicks = 0;
        status = Status.INACTIVE;
    }

    public CompoundTag save() {
        CompoundTag tag = savedData.copy();
        tag.putInt("WakeCooldownTicks", wakeCooldownTicks);
        Binding binding = getBinding();
        if (binding == null) {
            tag.remove("Bed");
        } else {
            CompoundTag bed = tag.getCompound("Bed").copy();
            bed.merge(TravelerBedBindings.writeBed(binding.bed()));
            tag.put("Bed", bed);
        }
        return tag;
    }

    @Nullable
    public Binding getBinding() {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return null;
        }
        Binding binding = TravelerBedBindings.get(level).getForCharacter(traveler.getCharacterId().orElseThrow());
        return binding != null && binding.entityId().equals(traveler.getUUID())
                && traveler.ownerId().filter(binding.ownerId()::equals).isPresent() ? binding : null;
    }

    public BindingResult bind(ServerPlayer player, BlockPos clickedPos) {
        if (!(traveler.level() instanceof ServerLevel level) || player.level() != level
                || !traveler.isAlive() || traveler.isRemoved() || !traveler.isOwnedBy(player)
                || !player.isAlive() || player.isSpectator() || traveler.getCharacterId().isEmpty()
                || !player.canInteractWithBlock(clickedPos, 0.0) || !level.mayInteract(player, clickedPos)) {
            return BindingResult.UNAVAILABLE;
        }
        BlockPos head = findBedHead(level, clickedPos);
        if (head == null || !level.dimensionType().bedWorks() || !level.getWorldBorder().isWithinBounds(head)) {
            return BindingResult.INVALID_BED;
        }
        TravelerBedBindings data = TravelerBedBindings.get(level);
        Binding existing = data.getAt(level.dimension(), head);
        if (existing != null && !existing.characterId().equals(traveler.getCharacterId().orElseThrow())) {
            return BindingResult.CLAIMED;
        }
        if (TravelerBedBindings.hasOtherSleeper(level, head, traveler.getUUID())
                || level.getBlockState(head).getValue(BedBlock.OCCUPIED)
                        && !traveler.getSleepingPos().filter(head::equals).isPresent()) {
            return BindingResult.OCCUPIED;
        }
        interrupt();
        if (traveler.isSleeping()) {
            return BindingResult.UNAVAILABLE;
        }
        data.bind(traveler, head);
        retryTicks = 0;
        return BindingResult.BOUND;
    }

    public static UnbindResult unbind(ServerPlayer player, BlockPos clickedPos) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || !player.canInteractWithBlock(clickedPos, 0.0)
                || !level.mayInteract(player, clickedPos)) {
            return UnbindResult.NOT_OWNER;
        }
        BlockPos head = findBedHead(level, clickedPos);
        if (head == null) {
            return UnbindResult.INVALID_BED;
        }
        TravelerBedBindings data = TravelerBedBindings.get(level);
        Binding binding = data.getAt(level.dimension(), head);
        if (binding == null) {
            return UnbindResult.NOT_BOUND;
        }
        if (!binding.ownerId().equals(player.getUUID())) {
            return UnbindResult.NOT_OWNER;
        }
        if (level.getEntity(binding.entityId()) instanceof TravelerEntity companion
                && companion.getCharacterId().filter(binding.characterId()::equals).isPresent()) {
            companion.getSleep().interrupt();
            if (companion.isSleeping()) {
                return UnbindResult.WAKE_BLOCKED;
            }
        }
        data.unbind(binding);
        data.release(level, head, binding.entityId());
        return UnbindResult.UNBOUND;
    }

    @Nullable
    public static BlockPos findBedHead(ServerLevel level, BlockPos pos) {
        if (!TravelerBedBindings.isLoaded(level, pos)) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BedBlock)) {
            return null;
        }
        BlockPos head = state.getValue(BedBlock.PART) == BedPart.HEAD
                ? pos : pos.relative(state.getValue(BedBlock.FACING));
        BlockPos foot = head.relative(state.getValue(BedBlock.FACING).getOpposite());
        if (!TravelerBedBindings.isLoaded(level, head) || !TravelerBedBindings.isLoaded(level, foot)) {
            return null;
        }
        BlockState headState = level.getBlockState(head);
        BlockState footState = level.getBlockState(foot);
        return headState.is(state.getBlock()) && footState.is(state.getBlock())
                && headState.getValue(BedBlock.PART) == BedPart.HEAD && footState.getValue(BedBlock.PART) == BedPart.FOOT
                && headState.getValue(BedBlock.FACING) == state.getValue(BedBlock.FACING)
                && footState.getValue(BedBlock.FACING) == state.getValue(BedBlock.FACING) ? head.immutable() : null;
    }

    private boolean restTime() {
        if (traveler.getMovement().getMode() != TravelerMovement.Mode.WORK) {
            return TravelerSchedule.evening(traveler);
        }
        if (!TravelerSchedule.evening(traveler) || getBinding() == null
                || traveler.getWork().isEveningDeliveryPending()) {
            return false;
        }
        // 同时绑定椅子与床时 18:00-21:00 先坐椅子，21:00 后再回床；只有床则在 18:00 直接去睡。
        return TravelerSchedule.bedtime(traveler) || traveler.getLeisure().getBinding() == null;
    }

    private boolean canRest() {
        return traveler.isRecruited() && traveler.isAlive() && !traveler.isNoAi()
                && traveler.getMovement().allowsSleep() && restTime()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && !traveler.isPassenger() && !traveler.isVehicle() && !traveler.isLeashed()
                && !traveler.isInWaterOrBubble() && !traveler.isInLava();
    }

    public void serverTick() {
        if (validateLoadedSleep) {
            validateLoadedSleep = false;
            if (traveler.isSleeping()) {
                traveler.stopSleeping();
            }
        }
        if (wakeCooldownTicks > 0) {
            wakeCooldownTicks--;
        }
        if (traveler.isSleeping()) {
            Binding binding = getBinding();
            if (!canRest() || wakeCooldownTicks > 0 || binding == null
                    || !binding.bed().dimension().equals(traveler.level().dimension())
                    || !traveler.getSleepingPos().filter(binding.bed().pos()::equals).isPresent()
                    || !binding.bed().pos().equals(findBedHead((ServerLevel) traveler.level(), binding.bed().pos()))
                    || !traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(binding.bed().pos()))) {
                traveler.stopSleeping();
            }
        }
        if (!traveler.getMovement().allowsSleep() || !traveler.isRecruited()) {
            status = Status.INACTIVE;
        } else if (!restTime()) {
            status = Status.DAYTIME;
        } else if (!canRest() || wakeCooldownTicks > 0) {
            status = Status.INTERRUPTED;
        } else if (!traveler.isSleeping() && !traveler.getMovement().isWithinSleepBoundary(traveler.position())) {
            status = Status.OUT_OF_RANGE;
        }
    }

    public void interrupt() {
        wakeCooldownTicks = 100;
        retryTicks = 0;
        repathTicks = 0;
        if (traveler.isSleeping()) {
            traveler.stopSleeping();
        } else if (status == Status.GOING_TO_BED) {
            traveler.getNavigation().stop();
        }
        status = Status.INTERRUPTED;
    }

    public boolean releaseWorkOccupancy() {
        BlockPos head = traveler.getSleepingPos().orElse(null);
        if (head == null || !(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        TravelerBedBindings data = TravelerBedBindings.get(level);
        return !data.ownsOccupancy(GlobalPos.of(level.dimension(), head), traveler.getUUID())
                || data.release(level, head, traveler.getUUID());
    }

    void onWorkWakeBlocked() {
        traveler.getNavigation().stop();
        status = Status.UNREACHABLE;
    }

    public boolean releaseOccupancy() {
        BlockPos head = traveler.getSleepingPos().orElse(null);
        if (head == null || !(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        boolean released = TravelerBedBindings.get(level).release(level, head, traveler.getUUID());
        // Vanilla's stand-up search reads several neighboring chunks.
        return released && head.equals(findBedHead(level, head))
                && loadedArea(level, head.offset(-3, -1, -3), head.offset(3, 2, 3));
    }

    public void onRemoved() {
        if (traveler.level() instanceof ServerLevel && traveler.isSleeping()) {
            releaseOccupancy();
            validateLoadedSleep = true;
        }
    }

    @Override
    public boolean canUse() {
        return canRest() && (traveler.isSleeping()
                || traveler.getMovement().isWithinSleepBoundary(traveler.position()));
    }

    @Override
    public boolean canContinueToUse() {
        return canRest() && (traveler.isSleeping()
                || traveler.getMovement().isWithinSleepBoundary(traveler.position()));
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
        retryTicks = 0;
        lastProgressTick = traveler.level().getGameTime();
        progressPosition = traveler.position();
    }

    @Override
    public void stop() {
        traveler.getNavigation().stop();
        if (traveler.isSleeping()) {
            traveler.stopSleeping();
        }
        repathTicks = 0;
        retryTicks = 0;
    }

    @Override
    public void tick() {
        if (!canRest()) {
            stop();
            return;
        }
        if (wakeCooldownTicks > 0) {
            waitAtBed(Status.INTERRUPTED);
            return;
        }
        Binding binding = getBinding();
        if (binding == null) {
            waitAtBed(Status.NO_BED);
            return;
        }
        ServerLevel level = (ServerLevel) traveler.level();
        GlobalPos bed = binding.bed();
        if (!bed.dimension().equals(level.dimension())) {
            waitAtBed(Status.OTHER_DIMENSION);
            return;
        }
        BlockPos head = bed.pos();
        if (!TravelerBedBindings.isLoaded(level, head)
                || !loadedArea(level, head.offset(-2, 0, -2), head.offset(2, 1, 2))) {
            waitAtBed(Status.BED_UNLOADED);
            return;
        }
        if (!head.equals(findBedHead(level, head))) {
            waitAtBed(Status.INVALID_BED);
            return;
        }
        if (!level.dimensionType().bedWorks()) {
            waitAtBed(Status.UNSAFE_DIMENSION);
            return;
        }
        BlockState state = level.getBlockState(head);
        BlockPos foot = head.relative(state.getValue(BedBlock.FACING).getOpposite());
        if (!traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(head))
                || !traveler.getMovement().isWithinSleepBoundary(Vec3.atBottomCenterOf(foot))
                || traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                        && (!TravelerWorksites.contains(traveler, head) || !TravelerWorksites.contains(traveler, foot))
                || !traveler.isSleeping() && !traveler.getMovement().isWithinSleepBoundary(traveler.position())) {
            waitAtBed(Status.OUT_OF_RANGE);
            return;
        }
        if (traveler.isSleeping()) {
            status = Status.SLEEPING;
            traveler.getNavigation().stop();
            return;
        }
        if (state.getValue(BedBlock.OCCUPIED)
                || level.getBlockState(foot).getValue(BedBlock.OCCUPIED)
                || TravelerBedBindings.hasOtherSleeper(level, head, traveler.getUUID())) {
            waitAtBed(Status.OCCUPIED);
            return;
        }
        if (retryTicks > 0) {
            retryTicks--;
            waitAtBed(Status.UNREACHABLE);
            return;
        }
        if (closeToBed(level, head, foot)) {
            if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && findWorkWakePosition(head) == null) {
                waitAtBed(Status.UNREACHABLE);
                return;
            }
            traveler.getNavigation().stop();
            traveler.stopUsingItem();
            traveler.getCombat().clearTargets();
            TravelerBedBindings.get(level).markOccupied(binding);
            traveler.startSleeping(head);
            status = Status.SLEEPING;
            return;
        }
        if (traveler.position().distanceToSqr(progressPosition) >= 0.25) {
            progressPosition = traveler.position();
            lastProgressTick = level.getGameTime();
        } else if (level.getGameTime() - lastProgressTick >= 100) {
            failPath();
            return;
        }
        if (repathTicks > 0) {
            repathTicks--;
            status = Status.GOING_TO_BED;
            return;
        }
        repathTicks = 20;
        if (!TravelerBedBindings.isLoaded(level, foot)) {
            failPath();
            return;
        }
        if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK) {
            com.traveler.worksite.TravelerWorkScheduler.path(traveler, () -> {
                if (canRest() && wakeCooldownTicks == 0 && !traveler.isSleeping()
                        && head.equals(findBedHead(level, head))
                        && TravelerWorksites.contains(traveler, head) && TravelerWorksites.contains(traveler, foot)) {
                    navigateToBed(head, foot);
                }
            });
            status = Status.GOING_TO_BED;
        } else {
            navigateToBed(head, foot);
        }
    }

    private void navigateToBed(BlockPos head, BlockPos foot) {
        traveler.getNavigation().stop();
        Path path = traveler.getNavigation().createPath(Set.of(head, foot), 1);
        if (path == null || !path.canReach() || path.getNodeCount() == 0
                || !traveler.getNavigation().moveTo(path, traveler.getNavigationSpeed(TravelerMovement.WALK_SPEED))) {
            failPath();
        } else {
            status = Status.GOING_TO_BED;
        }
    }

    @Nullable
    public Vec3 findWorkWakePosition() {
        BlockPos head = traveler.getSleepingPos().orElseGet(() -> {
            Binding binding = getBinding();
            return binding == null ? null : binding.bed().pos();
        });
        return head == null ? null : findWorkWakePosition(head);
    }

    @Nullable
    private Vec3 findWorkWakePosition(BlockPos head) {
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerBedBindings.isLoaded(level, head)) {
            return null;
        }
        if (!TravelerWorksites.canWork(traveler)) {
            return null;
        }
        for (int dy : new int[] {0, 1, -1}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != 1) {
                        continue;
                    }
                    BlockPos candidate = head.offset(dx, dy, dz);
                    Vec3 destination = Vec3.atBottomCenterOf(candidate);
                    net.minecraft.world.phys.AABB box = traveler.getDimensions(net.minecraft.world.entity.Pose.STANDING)
                            .makeBoundingBox(destination);
                    if (TravelerWorksites.containsBox(traveler, box)
                            && TravelerRevival.isSafePosition(traveler, candidate, box)) {
                        return destination;
                    }
                }
            }
        }
        return null;
    }

    private boolean closeToBed(ServerLevel level, BlockPos head, BlockPos foot) {
        Vec3 position = traveler.position();
        Vec3 headPosition = Vec3.atBottomCenterOf(head);
        Vec3 footPosition = Vec3.atBottomCenterOf(foot);
        if (Math.min(position.distanceToSqr(headPosition), position.distanceToSqr(footPosition)) > 4.0
                || Math.abs(position.y - head.getY()) > 1.0) {
            return false;
        }
        Vec3 destination = head.getCenter().add(0.0, 0.2, 0.0);
        BlockHitResult hit = level.clip(new ClipContext(traveler.getEyePosition(), destination,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(head) || hit.getBlockPos().equals(foot);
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

    private void waitAtBed(Status reason) {
        status = reason;
        if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && !traveler.isSleeping()) {
            if (reason == Status.INTERRUPTED || reason == Status.OCCUPIED || reason == Status.UNREACHABLE) {
                // 临时等待（刚下椅、床位被占或重试寻路）时原地等待，不再先走回工作点。
                traveler.getNavigation().stop();
            } else {
                traveler.getWork().rest(reason);
            }
        } else {
            traveler.getNavigation().stop();
            if (traveler.isSleeping()) {
                traveler.stopSleeping();
            }
        }
        lastProgressTick = traveler.level().getGameTime();
        progressPosition = traveler.position();
    }

    private void failPath() {
        retryTicks = 100;
        waitAtBed(Status.UNREACHABLE);
    }

    public Status getStatus() {
        return status;
    }
}
