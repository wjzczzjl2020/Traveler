package com.traveler.entity;

import com.traveler.TravelerConfig;
import com.traveler.TravelerMod;
import com.traveler.TravelerRegistries;
import com.traveler.worksite.TravelerWorksites;
import java.util.EnumSet;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class TravelerMovement extends Goal {
    public static final double WALK_SPEED = 1.0;
    // Mob.setSpeed also scales forward input, so ground speed scales with the square of this multiplier.
    public static final double SPRINT_SPEED = Math.sqrt(1.3);
    private static final double FOLLOW_TELEPORT_DISTANCE_SQUARED = 20.0 * 20.0;
    private static final double FOLLOW_PROGRESS_DISTANCE_SQUARED = 0.1 * 0.1;
    private static final int FOLLOW_STUCK_TICKS = 60;
    private static final int FOLLOW_TELEPORT_COOLDOWN_TICKS = 40;

    public enum Mode {
        HOLD, PATROL, FOLLOW, UNAVAILABLE, LEISURE, WORK
    }

    public enum Status {
        HOLDING, PATROLLING, FOLLOWING, RETURNING, WAITING,
        OWNER_OFFLINE, OWNER_OTHER_DIMENSION, OWNER_UNAVAILABLE,
        ANCHOR_OTHER_DIMENSION, ANCHOR_UNLOADED, UNREACHABLE, UNSUPPORTED
    }

    public record Anchor(ResourceKey<Level> dimension, Vec3 position) {
        private CompoundTag save(CompoundTag tag) {
            tag.putString("Dimension", dimension.location().toString());
            tag.putDouble("X", position.x);
            tag.putDouble("Y", position.y);
            tag.putDouble("Z", position.z);
            return tag;
        }

        @Nullable
        private static Anchor load(CompoundTag tag) {
            ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (dimension == null || !tag.contains("X", Tag.TAG_ANY_NUMERIC)
                    || !tag.contains("Y", Tag.TAG_ANY_NUMERIC) || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) {
                return null;
            }
            double x = tag.getDouble("X");
            double y = tag.getDouble("Y");
            double z = tag.getDouble("Z");
            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || Math.abs(x) > 30000000 || Math.abs(y) > 30000000 || Math.abs(z) > 30000000) {
                return null;
            }
            return new Anchor(ResourceKey.create(Registries.DIMENSION, dimension), new Vec3(x, y, z));
        }
    }

    private final TravelerEntity traveler;
    private CompoundTag savedBehavior = new CompoundTag();
    private String modeId = "HOLD";
    @Nullable
    private Anchor holdAnchor;
    @Nullable
    private Anchor patrolAnchor;
    @Nullable
    private Vec3 standbyCenter;
    private int patrolRadius = 16;
    private int followDistance = 4;
    private int followStartDistance = 8;
    private boolean settingsInitialized;
    private boolean catchingUp;
    private int repathTicks;
    private int patrolWaitTicks;
    @Nullable
    private Vec3 followProgressPosition;
    private int followStuckTicks;
    private int followRecoveryTick = Integer.MIN_VALUE;
    private int followTeleportCooldownTicks;
    private int followTeleportCooldownTick = Integer.MIN_VALUE;
    private Status status = Status.WAITING;

    public TravelerMovement(TravelerEntity traveler) {
        this.traveler = traveler;
        setFlags(EnumSet.of(Flag.MOVE));
    }

    private void initializeSettings() {
        if (!settingsInitialized) {
            patrolRadius = TravelerConfig.PATROL_RADIUS.get();
            followDistance = TravelerConfig.FOLLOW_DISTANCE.get();
            followStartDistance = Math.max(followDistance + 1, TravelerConfig.FOLLOW_START_DISTANCE.get());
            settingsInitialized = true;
        }
    }

    public void load(CompoundTag tag, boolean recruited) {
        savedBehavior = tag.copy();
        settingsInitialized = false;
        initializeSettings();
        modeId = tag.contains("MovementMode", Tag.TAG_STRING) ? tag.getString("MovementMode") : recruited ? "FOLLOW" : "HOLD";
        if (tag.contains("PatrolRadius", Tag.TAG_ANY_NUMERIC)) {
            patrolRadius = Mth.clamp(tag.getInt("PatrolRadius"), 4, 64);
        }
        if (tag.contains("FollowDistance", Tag.TAG_ANY_NUMERIC)) {
            followDistance = Mth.clamp(tag.getInt("FollowDistance"), 2, 16);
        }
        if (tag.contains("FollowStartDistance", Tag.TAG_ANY_NUMERIC)) {
            followStartDistance = Mth.clamp(tag.getInt("FollowStartDistance"), 3, 32);
        }
        followStartDistance = Math.max(followDistance + 1, followStartDistance);
        holdAnchor = Anchor.load(tag.getCompound("HoldAnchor"));
        patrolAnchor = Anchor.load(tag.getCompound("PatrolAnchor"));
        followTeleportCooldownTicks = Mth.clamp(tag.getInt("FollowTeleportCooldownTicks"),
                0, FOLLOW_TELEPORT_COOLDOWN_TICKS);
        followRecoveryTick = traveler.tickCount;
        followTeleportCooldownTick = traveler.level() instanceof ServerLevel level
                ? level.getServer().getTickCount() : Integer.MIN_VALUE;
        interrupt();
    }

    public CompoundTag save() {
        initializeSettings();
        prepareAnchors();
        CompoundTag tag = savedBehavior.copy();
        tag.putString("MovementMode", modeId);
        tag.putInt("PatrolRadius", patrolRadius);
        tag.putInt("FollowDistance", followDistance);
        tag.putInt("FollowStartDistance", followStartDistance);
        tag.putInt("FollowTeleportCooldownTicks", followTeleportCooldownTicks);
        if (holdAnchor != null) {
            tag.put("HoldAnchor", holdAnchor.save(tag.getCompound("HoldAnchor").copy()));
        }
        if (patrolAnchor != null) {
            tag.put("PatrolAnchor", patrolAnchor.save(tag.getCompound("PatrolAnchor").copy()));
        }
        return tag;
    }

    public void recruit() {
        initializeSettings();
        setMode(Mode.FOLLOW);
    }

    public Mode getMode() {
        return switch (modeId) {
            case "HOLD" -> Mode.HOLD;
            case "PATROL" -> Mode.PATROL;
            case "FOLLOW" -> Mode.FOLLOW;
            case "LEISURE" -> Mode.LEISURE;
            case "WORK" -> Mode.WORK;
            default -> Mode.UNAVAILABLE;
        };
    }

    public boolean allowsSleep() {
        return getMode() == Mode.PATROL || getMode() == Mode.LEISURE || getMode() == Mode.WORK;
    }

    public boolean isWithinSleepBoundary(Vec3 position) {
        if (getMode() == Mode.WORK) {
            return TravelerWorksites.canWork(traveler) && TravelerWorksites.contains(traveler, position);
        }
        prepareAnchors();
        return allowsSleep() && patrolAnchor != null && patrolAnchor.dimension().equals(traveler.level().dimension())
                && patrolAnchor.position().distanceToSqr(position) <= (double) patrolRadius * patrolRadius;
    }

    public boolean setMode(Mode mode) {
        if (mode != Mode.HOLD && mode != Mode.PATROL && mode != Mode.FOLLOW && mode != Mode.LEISURE
                && mode != Mode.WORK) {
            return false;
        }
        if (mode == Mode.WORK && !TravelerWorksites.canWork(traveler)) {
            return false;
        }
        Mode previous = getMode();
        if (previous == mode) {
            return true;
        }
        if ((previous == Mode.WORK || mode == Mode.WORK) && traveler.isAlive() && traveler.isSleeping()
                && !traveler.wakeWithinWorksite()) {
            return false;
        }
        if (previous == Mode.WORK || mode == Mode.WORK) {
            traveler.getWork().interrupt();
        }
        modeId = mode.name();
        initializeAnchor();
        interrupt();
        if (previous == Mode.WORK || mode == Mode.WORK) {
            TravelerWorksites.onModeChanged(traveler);
        }
        return true;
    }

    public void serverTick() {
        initializeSettings();
        updateFollowTeleportCooldown();
        tickFollowRecovery();
    }

    private void updateFollowTeleportCooldown() {
        if (traveler.level() instanceof ServerLevel level) {
            int tick = level.getServer().getTickCount();
            if (followTeleportCooldownTick != Integer.MIN_VALUE) {
                followTeleportCooldownTicks = Math.max(0,
                        followTeleportCooldownTicks - Math.max(0, tick - followTeleportCooldownTick));
            }
            followTeleportCooldownTick = tick;
        }
    }

    public boolean followOwnerAfterTeleport(ServerPlayer owner) {
        return followOwnerAfterTeleport(owner, false);
    }

    boolean followOwnerAfterTeleport(ServerPlayer owner, boolean immediate) {
        updateFollowTeleportCooldown();
        if (!traveler.isAlive() || traveler.isRemoved() || !traveler.isOwnedBy(owner)
                || getMode() != Mode.FOLLOW || traveler.isNoAi() || traveler.isSleeping()
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler) || traveler.isVehicle() || traveler.isLeashed()
                || !owner.isAlive() || owner.isRemoved() || owner.wonGame || owner.isSpectator()
                || owner.isSleeping() || (!immediate && followTeleportCooldownTicks > 0)) {
            return false;
        }
        followTeleportCooldownTicks = FOLLOW_TELEPORT_COOLDOWN_TICKS;
        return tryTeleportNear(owner);
    }

    public void prepareAnchors() {
        initializeSettings();
        if (!traveler.isRecruited() && holdAnchor == null) {
            holdAnchor = currentAnchor();
        }
        initializeAnchor();
    }

    private void initializeAnchor() {
        if (getMode() == Mode.HOLD && holdAnchor == null) {
            holdAnchor = currentAnchor();
        } else if (allowsSleep() && patrolAnchor == null) {
            patrolAnchor = currentAnchor();
        }
    }

    private Anchor currentAnchor() {
        return new Anchor(traveler.level().dimension(), traveler.position());
    }

    public boolean setAnchorHere() {
        if (getMode() == Mode.HOLD) {
            holdAnchor = currentAnchor();
        } else if (getMode() == Mode.PATROL || getMode() == Mode.LEISURE) {
            patrolAnchor = currentAnchor();
        } else {
            return false;
        }
        interrupt();
        return true;
    }

    public boolean adjustPatrolRadius(int change) {
        initializeSettings();
        int next = Mth.clamp(patrolRadius + change, 4, 64);
        if (next == patrolRadius) {
            return false;
        }
        patrolRadius = next;
        interrupt();
        return true;
    }

    public boolean adjustFollowDistance(int change) {
        initializeSettings();
        int next = Mth.clamp(followDistance + change, 2, 16);
        if (next == followDistance) {
            return false;
        }
        followStartDistance = Mth.clamp(next + followStartDistance - followDistance, next + 1, 32);
        followDistance = next;
        interrupt();
        return true;
    }

    private void interrupt() {
        traveler.getNavigation().stop();
        traveler.getCombat().clearTargets();
        traveler.getLeisure().onOwnerCommand();
        traveler.getSleep().interrupt();
        catchingUp = false;
        repathTicks = 0;
        patrolWaitTicks = 0;
        standbyCenter = null;
        resetFollowProgress();
        status = Status.WAITING;
    }

    private void resetFollowProgress() {
        followProgressPosition = null;
        followStuckTicks = 0;
    }

    @Override
    public boolean canUse() {
        initializeSettings();
        prepareAnchors();
        return getMode() != Mode.WORK && traveler.isAlive() && !traveler.isNoAi() && traveler.getTarget() == null && !traveler.isSkillCasting()
                && !traveler.isSleeping() && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler))
                && !traveler.isLeashed();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void stop() {
        traveler.getNavigation().stop();
        catchingUp = false;
        repathTicks = 0;
        resetFollowProgress();
    }

    @Nullable
    private ServerPlayer owner() {
        if (traveler.level() instanceof ServerLevel level) {
            return traveler.ownerId().map(level.getServer().getPlayerList()::getPlayer).orElse(null);
        }
        return null;
    }

    private void tickFollowRecovery() {
        if (!(traveler.level() instanceof ServerLevel) || followRecoveryTick == traveler.tickCount) {
            return;
        }
        int elapsedTicks = followRecoveryTick == Integer.MIN_VALUE ? 0 : traveler.tickCount - followRecoveryTick;
        followRecoveryTick = traveler.tickCount;
        if (elapsedTicks != 1) {
            resetFollowProgress();
        }
        if (!traveler.isAlive() || traveler.isRemoved() || !traveler.isRecruited() || getMode() != Mode.FOLLOW
                || traveler.isNoAi() || traveler.isSkillCasting() || traveler.isSleeping()
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler) || traveler.isVehicle() || traveler.isLeashed()) {
            resetFollowProgress();
            return;
        }
        ServerPlayer owner = owner();
        if (owner == null || !owner.isAlive() || owner.isRemoved() || owner.wonGame
                || owner.isSpectator() || owner.isSleeping()) {
            resetFollowProgress();
            return;
        }
        if (owner.level() != traveler.level()) {
            resetFollowProgress();
            followOwnerAfterTeleport(owner);
            return;
        }
        double distance = traveler.distanceToSqr(owner);
        if (distance <= (double) followDistance * followDistance) {
            resetFollowProgress();
            return;
        }
        LivingEntity target = traveler.getTarget();
        boolean holdingForCombat = target != null && traveler.getCombat().canEngage(target)
                && (traveler.getCombat().usesRangedCombat()
                        ? traveler.distanceToSqr(target) <= TravelerRangedCombat.RANGE_SQUARED
                        : traveler.isWithinMeleeAttackRange(target))
                && hasLoadedLineOfSight(target);
        if (holdingForCombat) {
            resetFollowProgress();
        } else if (followProgressPosition == null
                || traveler.position().distanceToSqr(followProgressPosition) >= FOLLOW_PROGRESS_DISTANCE_SQUARED) {
            followProgressPosition = traveler.position();
            followStuckTicks = 0;
        } else {
            followStuckTicks = Math.min(FOLLOW_STUCK_TICKS, followStuckTicks + 1);
        }
        if (followTeleportCooldownTicks > 0 || (distance <= FOLLOW_TELEPORT_DISTANCE_SQUARED
                && followStuckTicks < FOLLOW_STUCK_TICKS)) {
            return;
        }
        followTeleportCooldownTicks = FOLLOW_TELEPORT_COOLDOWN_TICKS;
        tryTeleportNear(owner);
    }

    @Override
    public void tick() {
        if (traveler.getTarget() != null || traveler.isSkillCasting() || traveler.isNoAi()) {
            resetFollowProgress();
            return;
        }
        if (traveler.isSleeping() || traveler.isPassenger() && !TravelerMounts.isRiding(traveler) || traveler.isLeashed()) {
            traveler.getNavigation().stop();
            resetFollowProgress();
            return;
        }
        if (repathTicks > 0) {
            repathTicks--;
        }
        if (patrolWaitTicks > 0) {
            patrolWaitTicks--;
        }
        if (!traveler.isRecruited()) {
            tickHold();
            return;
        }
        ServerPlayer owner = owner();
        if (owner == null) {
            waitForOwner(Status.OWNER_OFFLINE);
            return;
        }
        if (owner.level() != traveler.level()) {
            waitForOwner(Status.OWNER_OTHER_DIMENSION);
            return;
        }
        if (!owner.isAlive() || owner.isSpectator()) {
            waitForOwner(Status.OWNER_UNAVAILABLE);
            return;
        }
        standbyCenter = null;
        switch (getMode()) {
            case HOLD -> tickHold();
            case PATROL -> tickPatrol();
            case FOLLOW -> tickFollow(owner);
            case LEISURE -> {
                if (anchorAvailable(patrolAnchor)) {
                    if (traveler.position().distanceToSqr(patrolAnchor.position()) > (double) patrolRadius * patrolRadius) {
                        if (repathTicks == 0) {
                            navigateTo(patrolAnchor.position(), true, Status.RETURNING, WALK_SPEED);
                        }
                    } else {
                        traveler.getNavigation().stop();
                        status = Status.WAITING;
                    }
                }
            }
            case UNAVAILABLE, WORK -> {
                traveler.getNavigation().stop();
                status = Status.UNSUPPORTED;
            }
        }
    }

    private void waitForOwner(Status reason) {
        if (standbyCenter == null) {
            standbyCenter = traveler.position();
        }
        traveler.getNavigation().stop();
        catchingUp = false;
        resetFollowProgress();
        status = reason;
    }

    private boolean anchorAvailable(@Nullable Anchor anchor) {
        if (anchor == null || !anchor.dimension().equals(traveler.level().dimension())) {
            traveler.getNavigation().stop();
            status = Status.ANCHOR_OTHER_DIMENSION;
            return false;
        }
        if (!isLoadedArea(BlockPos.containing(anchor.position()), BlockPos.containing(anchor.position()))) {
            traveler.getNavigation().stop();
            status = Status.ANCHOR_UNLOADED;
            return false;
        }
        return true;
    }

    private void tickHold() {
        if (!anchorAvailable(holdAnchor)) {
            return;
        }
        if (traveler.position().distanceToSqr(holdAnchor.position()) <= 1.0) {
            traveler.getNavigation().stop();
            status = Status.HOLDING;
        } else if (repathTicks == 0) {
            navigateTo(holdAnchor.position(), false, Status.RETURNING, WALK_SPEED);
        }
    }

    private void tickPatrol() {
        if (!anchorAvailable(patrolAnchor)) {
            return;
        }
        Vec3 center = patrolAnchor.position();
        if (traveler.position().distanceToSqr(center) > (double) patrolRadius * patrolRadius) {
            if (repathTicks == 0) {
                navigateTo(center, true, Status.RETURNING, WALK_SPEED);
            }
            return;
        }
        Path currentPath = traveler.getNavigation().getPath();
        if (currentPath != null && !pathAllowed(currentPath, true)) {
            traveler.getNavigation().stop();
            patrolWaitTicks = 20;
        }
        if (!traveler.getNavigation().isDone() || patrolWaitTicks > 0) {
            return;
        }
        patrolWaitTicks = 40 + traveler.getRandom().nextInt(60);
        int range = Math.min(10, patrolRadius);
        BlockPos origin = traveler.blockPosition();
        for (int attempt = 0; attempt < 12; attempt++) {
            BlockPos candidate = origin.offset(traveler.getRandom().nextInt(range * 2 + 1) - range,
                    traveler.getRandom().nextInt(7) - 3, traveler.getRandom().nextInt(range * 2 + 1) - range);
            Vec3 destination = Vec3.atBottomCenterOf(candidate);
            if (destination.distanceToSqr(center) <= (double) patrolRadius * patrolRadius
                    && destination.distanceToSqr(traveler.position()) >= 4.0 && isSafeGround(candidate)) {
                navigateTo(destination, true, Status.PATROLLING, WALK_SPEED);
                return;
            }
        }
        status = Status.UNREACHABLE;
    }

    private void tickFollow(ServerPlayer owner) {
        double distance = traveler.distanceToSqr(owner);
        if (distance <= (double) followDistance * followDistance) {
            catchingUp = false;
            traveler.getNavigation().stop();
            repathTicks = 0;
            resetFollowProgress();
            status = Status.WAITING;
            return;
        }
        if (!catchingUp && distance >= (double) followStartDistance * followStartDistance) {
            catchingUp = true;
            repathTicks = 0;
        }
        if (repathTicks == 0) {
            navigateTo(owner.position(), false, Status.FOLLOWING, catchingUp ? SPRINT_SPEED : WALK_SPEED);
        }
    }

    private void navigateTo(Vec3 destination, boolean boundedPatrol, Status movingStatus, double speed) {
        repathTicks = 20;
        Vec3 offset = destination.subtract(traveler.position());
        Vec3 step = offset.lengthSqr() > 144.0 ? traveler.position().add(offset.normalize().scale(12.0)) : destination;
        BlockPos target = BlockPos.containing(step);
        if (!isLoadedArea(target, target)) {
            traveler.getNavigation().stop();
            status = Status.UNREACHABLE;
            return;
        }
        Path path = traveler.getNavigation().createPath(target, 0);
        if (path == null || path.getNodeCount() == 0 || !pathAllowed(path, boundedPatrol)
                || !traveler.getNavigation().moveTo(path, traveler.getNavigationSpeed(speed))) {
            traveler.getNavigation().stop();
            status = Status.UNREACHABLE;
        } else {
            status = movingStatus;
        }
    }

    private boolean pathAllowed(Path path, boolean boundedPatrol) {
        double limit = patrolAnchor == null ? 0.0 : Math.max((double) patrolRadius * patrolRadius,
                traveler.position().distanceToSqr(patrolAnchor.position()));
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            BlockPos pos = new BlockPos(node.x, node.y, node.z);
            boolean currentNode = index == path.getNextNodeIndex() && pos.equals(traveler.blockPosition());
            if (!isLoadedArea(pos, pos) || !currentNode && !TravelerMounts.hasRidingSpace(traveler, pos)
                    || (boundedPatrol && patrolAnchor != null && !currentNode
                            && Vec3.atBottomCenterOf(pos).distanceToSqr(patrolAnchor.position()) > limit)) {
                return false;
            }
        }
        return true;
    }

    static boolean isFollowTeleportDestinationReady(ServerPlayer owner) {
        ServerLevel level = owner.serverLevel();
        BlockPos origin = owner.blockPosition();
        if (!level.getServer().isLevelEnabled(level)
                || !isLoadedArea(level, origin.offset(-6, 0, -6), origin.offset(6, 0, 6))) {
            return false;
        }
        for (int dx : new int[] {-4, 4}) {
            for (int dz : new int[] {-4, 4}) {
                if (!level.isPositionEntityTicking(origin.offset(dx, 0, dz))) {
                    return false;
                }
            }
        }
        return true;
    }

    boolean tryTeleportNear(ServerPlayer owner) {
        BlockPos pos = findFollowTeleportPosition(owner);
        if (pos == null) {
            return false;
        }
        if (traveler.level() == owner.level() && TravelerMounts.isRiding(traveler)) {
            return TravelerMounts.teleportRiding(traveler, pos);
        }
        return TravelerMounts.store(traveler) && teleportToOwner(owner.serverLevel(), pos);
    }

    @Nullable
    BlockPos findFollowTeleportPosition(ServerPlayer owner) {
        if (traveler.isPassenger() && !TravelerMounts.isRiding(traveler) || traveler.isVehicle() || traveler.isLeashed() || owner.isSleeping()) {
            return null;
        }
        ServerLevel level = owner.serverLevel();
        if (!level.getServer().isLevelEnabled(level)) {
            return null;
        }
        BlockPos origin = owner.blockPosition();
        for (int radius = 1; radius <= 4; radius++) {
            for (int dy : new int[] {0, 1, -1, 2, -2}) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos candidate = origin.offset(dx, dy, dz);
                        if (level.isPositionEntityTicking(candidate) && isSafeGround(level, candidate)) {
                            return candidate;
                        }
                    }
                }
            }
        }
        return null;
    }

    private boolean teleportToOwner(ServerLevel level, BlockPos pos) {
        Vec3 destination = Vec3.atBottomCenterOf(pos);
        if (traveler.level() != level) {
            if (!(traveler.level() instanceof ServerLevel source)
                    || level.getEntity(traveler.getUUID()) != null
                    || !traveler.canChangeDimensions(source, level)
                    || !net.neoforged.neoforge.common.CommonHooks.onTravelToDimension(traveler, level.dimension())) {
                return false;
            }
            TravelerEntity moved = TravelerRegistries.TRAVELER.get().create(level);
            if (moved == null) {
                return false;
            }
            moved.restoreFrom(traveler);
            moved.moveTo(destination, traveler.getYRot(), traveler.getXRot());
            moved.getMovement().completeFollowTeleport();
            if (!TravelerRoster.transfer(traveler, moved)) {
                return false;
            }
            source.resetEmptyTime();
            level.resetEmptyTime();
            moved.getBiography().recordDimension(level, moved);
            moved.syncBiography();
        } else {
            Vec3 previousPosition = traveler.position();
            traveler.moveTo(destination, traveler.getYRot(), traveler.getXRot());
            if (traveler.isRemoved()) {
                return false;
            }
            if (level.getEntity(traveler.getUUID()) != traveler) {
                traveler.moveTo(previousPosition, traveler.getYRot(), traveler.getXRot());
                TravelerMod.LOGGER.warn("Follower teleport registration failed for {} at {} in {}; restored position {}",
                        traveler.getUUID(), pos, level.dimension().location(), previousPosition);
                return false;
            }
            completeFollowTeleport();
            // Recreate pairing at the destination instead of retaining the source tracker's position base.
            level.getChunkSource().removeEntity(traveler);
            level.getChunkSource().addEntity(traveler);
            TravelerRoster.recordAlive(traveler);
        }
        return true;
    }

    void completeFollowTeleport() {
        traveler.getNavigation().stop();
        traveler.getSkills().cancelCasting();
        traveler.getRangedCombat().resetTransientState();
        traveler.getCombat().clearTargets();
        traveler.stopUsingItem();
        traveler.setDeltaMovement(Vec3.ZERO);
        traveler.fallDistance = 0.0F;
        traveler.setPortalCooldown();
        catchingUp = false;
        resetFollowProgress();
        followRecoveryTick = traveler.tickCount;
        followTeleportCooldownTicks = FOLLOW_TELEPORT_COOLDOWN_TICKS;
        followTeleportCooldownTick = ((ServerLevel) traveler.level()).getServer().getTickCount();
        repathTicks = TravelerMounts.isRiding(traveler) ? 0 : 20;
        status = Status.FOLLOWING;
    }

    private boolean isLoadedArea(BlockPos min, BlockPos max) {
        return traveler.level() instanceof ServerLevel level && isLoadedArea(level, min, max);
    }

    private static boolean isLoadedArea(ServerLevel level, BlockPos min, BlockPos max) {
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    private boolean isSafeGround(BlockPos pos) {
        return traveler.level() instanceof ServerLevel level && isSafeGround(level, pos);
    }

    private boolean isSafeGround(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos.below()) || level.isOutsideBuildHeight(pos.above(2))
                || !isLoadedArea(level, pos.offset(-2, -1, -2), pos.offset(2, 3, 2))) {
            return false;
        }
        Vec3 destination = Vec3.atBottomCenterOf(pos);
        AABB box = traveler.getBoundingBox().move(destination.subtract(traveler.position()));
        if (!level.getWorldBorder().isWithinBounds(box)
                || !level.getBlockState(pos.below()).entityCanStandOn(level, pos.below(), traveler)
                || (level == traveler.level() && WalkNodeEvaluator.getPathTypeStatic(traveler, pos) != PathType.WALKABLE)
                || !level.noCollision(traveler, box) || level.containsAnyLiquid(box)
                || !level.getEntities(traveler, box, entity -> entity.isAlive() && !entity.isSpectator()
                        && (entity instanceof LivingEntity || entity.canBeCollidedWith())).isEmpty()) {
            return false;
        }
        for (BlockPos nearby : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 2, 1))) {
            BlockState state = level.getBlockState(nearby);
            if (!state.getFluidState().isEmpty() || state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE)
                    || state.is(Blocks.CACTUS) || state.is(Blocks.POWDER_SNOW)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                    || state.is(Blocks.POINTED_DRIPSTONE) || state.is(net.minecraft.tags.BlockTags.PORTALS)) {
                return false;
            }
        }
        return !TravelerMounts.isRiding(traveler)
                || TravelerMounts.isSafePosition(level,
                        (net.minecraft.world.entity.animal.horse.AbstractHorse) traveler.getVehicle(), traveler, destination, true);
    }

    public boolean hasLoadedLineOfSight(LivingEntity target) {
        return hasLoadedSightArea(traveler, target) && traveler.getSensing().hasLineOfSight(target);
    }

    boolean hasLoadedSightArea(LivingEntity from, LivingEntity target) {
        BlockPos here = from.blockPosition();
        BlockPos there = target.blockPosition();
        return target.level() == traveler.level()
                && isLoadedArea(new BlockPos(Math.min(here.getX(), there.getX()), here.getY(), Math.min(here.getZ(), there.getZ())),
                        new BlockPos(Math.max(here.getX(), there.getX()), there.getY(), Math.max(here.getZ(), there.getZ())));
    }

    public boolean isCombatPathAllowed(Path path) {
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            BlockPos pos = new BlockPos(node.x, node.y, node.z);
            boolean currentNode = index == path.getNextNodeIndex() && pos.equals(traveler.blockPosition());
            if (!isLoadedArea(pos, pos) || !currentNode && !TravelerMounts.hasRidingSpace(traveler, pos)
                    || (!currentNode && !isWithinCombatBoundary(Vec3.atBottomCenterOf(pos)))) {
                return false;
            }
        }
        return true;
    }

    public boolean isSafeCombatPosition(BlockPos pos) {
        if (!isWithinCombatBoundary(Vec3.atBottomCenterOf(pos))) {
            return false;
        }
        return TravelerMounts.isRiding(traveler)
                ? TravelerMounts.isSafePosition((net.minecraft.world.entity.animal.horse.AbstractHorse) traveler.getVehicle(),
                        traveler, Vec3.atBottomCenterOf(pos), true)
                : isSafeGround(pos);
    }

    public boolean isSafeCombatPath(Path path) {
        if (!isCombatPathAllowed(path)) {
            return false;
        }
        BlockPos start = TravelerMounts.isRiding(traveler) ? traveler.getVehicle().blockPosition() : traveler.blockPosition();
        int previousY = start.getY();
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            Node node = path.getNode(index);
            BlockPos pos = new BlockPos(node.x, node.y, node.z);
            if (Math.abs(pos.getY() - previousY) > 1
                    || !pos.equals(start) && !isSafeCombatPosition(pos)) {
                return false;
            }
            previousY = pos.getY();
        }
        return true;
    }

    public boolean isWithinCombatBoundary(LivingEntity target) {
        return target.level() == traveler.level() && isWithinCombatBoundary(target.position());
    }

    public boolean isWithinCombatBoundary(Vec3 position) {
        prepareAnchors();
        if (getMode() == Mode.WORK) {
            return TravelerWorksites.canWork(traveler) && TravelerWorksites.contains(traveler, position);
        }
        if (!traveler.isRecruited()) {
            double radius = TravelerConfig.HOLD_CHASE_DISTANCE.get();
            return holdAnchor != null && holdAnchor.dimension().equals(traveler.level().dimension())
                    && holdAnchor.position().distanceToSqr(position) <= radius * radius;
        }
        Vec3 center;
        double radius;
        switch (getMode()) {
            case HOLD -> {
                if (holdAnchor == null || !holdAnchor.dimension().equals(traveler.level().dimension())) {
                    return false;
                }
                center = holdAnchor.position();
                radius = TravelerConfig.HOLD_CHASE_DISTANCE.get();
            }
            case PATROL, LEISURE, WORK -> {
                if (patrolAnchor == null || !patrolAnchor.dimension().equals(traveler.level().dimension())) {
                    return false;
                }
                center = patrolAnchor.position();
                radius = patrolRadius + TravelerConfig.PATROL_COMBAT_EXTENSION.get();
            }
            case FOLLOW -> {
                ServerPlayer owner = owner();
                if (owner != null && owner.level() == traveler.level() && owner.isAlive() && !owner.isSpectator()) {
                    center = owner.position();
                } else {
                    if (standbyCenter == null) {
                        standbyCenter = traveler.position();
                    }
                    center = standbyCenter;
                }
                radius = TravelerConfig.FOLLOW_COMBAT_DISTANCE.get();
            }
            default -> {
                return false;
            }
        }
        return center.distanceToSqr(position) <= radius * radius;
    }

    public int getPatrolRadius() {
        initializeSettings();
        return patrolRadius;
    }

    public int getFollowDistance() {
        initializeSettings();
        return followDistance;
    }

    public int getFollowStartDistance() {
        initializeSettings();
        return followStartDistance;
    }

    public Status getStatus() {
        return status;
    }

    @Nullable
    public Anchor getSelectedAnchor() {
        return switch (getMode()) {
            case HOLD -> holdAnchor;
            case PATROL, LEISURE -> patrolAnchor;
            default -> null;
        };
    }
}
