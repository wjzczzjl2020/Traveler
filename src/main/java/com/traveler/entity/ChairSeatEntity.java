package com.traveler.entity;

import com.traveler.TravelerRegistries;
import com.traveler.block.HighbackChairBlock;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public final class ChairSeatEntity extends Entity {
    private static final EntityDataAccessor<Optional<BlockPos>> CHAIR_POS = SynchedEntityData.defineId(
            ChairSeatEntity.class, EntityDataSerializers.OPTIONAL_BLOCK_POS);
    private static final EntityDataAccessor<Integer> CHAIR_FACING = SynchedEntityData.defineId(
            ChairSeatEntity.class, EntityDataSerializers.INT);
    private static final double CUSHION_HEIGHT = 8.5 / 16.0;
    private static final double HIP_CONTACT_HEIGHT = 10.0 / 16.0;

    public ChairSeatEntity(EntityType<? extends ChairSeatEntity> type, Level level) {
        super(type, level);
        noPhysics = true;
        setNoGravity(true);
        setInvulnerable(true);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(CHAIR_POS, Optional.empty());
        builder.define(CHAIR_FACING, Direction.NORTH.get2DDataValue());
    }

    public BlockPos getChairPos() {
        return entityData.get(CHAIR_POS).orElseGet(this::blockPosition);
    }

    private Direction chairFacing() {
        return Direction.from2DDataValue(entityData.get(CHAIR_FACING));
    }

    private static Vec3 cushionPosition(BlockPos base, Direction facing) {
        return Vec3.atBottomCenterOf(base).add(facing.getStepX() / 8.0, CUSHION_HEIGHT, facing.getStepZ() / 8.0);
    }

    private void anchorToChair() {
        if (entityData.get(CHAIR_POS).isPresent()) {
            Vec3 anchor = cushionPosition(getChairPos(), chairFacing());
            setPos(anchor.x, anchor.y, anchor.z);
            setYRot(chairFacing().toYRot());
            setXRot(0.0F);
            setDeltaMovement(Vec3.ZERO);
        }
    }

    public static boolean sit(ServerLevel level, BlockPos pos, LivingEntity rider) {
        BlockPos base = HighbackChairBlock.basePos(level, pos);
        if (base == null || !canSit(level, base, rider)) {
            return false;
        }
        for (ChairSeatEntity oldSeat : seatsAt(level, base)) {
            if (oldSeat.isVehicle()) {
                return false;
            }
            oldSeat.discard();
        }
        ChairSeatEntity seat = new ChairSeatEntity(TravelerRegistries.CHAIR_SEAT.get(), level);
        seat.entityData.set(CHAIR_POS, Optional.of(base));
        seat.entityData.set(CHAIR_FACING, level.getBlockState(base).getValue(HighbackChairBlock.FACING).get2DDataValue());
        seat.anchorToChair();
        if (!level.addFreshEntity(seat)) {
            return false;
        }
        rider.stopUsingItem();
        if (rider instanceof Mob mob) {
            mob.getNavigation().stop();
        }
        if (!rider.startRiding(seat)) {
            seat.discard();
            return false;
        }
        rider.setYRot(seat.getYRot());
        rider.setYHeadRot(seat.getYRot());
        seat.positionRider(rider);
        return true;
    }

    public static boolean isOccupied(ServerLevel level, BlockPos pos) {
        BlockPos base = HighbackChairBlock.basePos(level, pos);
        return base != null && seatsAt(level, base).stream().anyMatch(Entity::isVehicle);
    }

    public static boolean canSit(ServerLevel level, BlockPos pos, LivingEntity rider) {
        BlockPos base = HighbackChairBlock.basePos(level, pos);
        if (base == null || rider.level() != level || !rider.isAlive() || rider.isRemoved() || rider.isSpectator()
                || rider.isSleeping() || rider.isPassenger() || rider.isVehicle()
                || rider instanceof Mob mob && mob.isLeashed() || rider.isInWaterOrBubble() || rider.isInLava()
                || rider.distanceToSqr(Vec3.atBottomCenterOf(base)) > 9.0 || isOccupied(level, base)) {
            return false;
        }
        if (rider instanceof Player player && (!player.canInteractWithBlock(base, 0.0)
                || !player.canInteractWithBlock(base.above(), 0.0)
                || !level.mayInteract(player, base) || !level.mayInteract(player, base.above()))) {
            return false;
        }
        Direction facing = level.getBlockState(base).getValue(HighbackChairBlock.FACING);
        if (!hasSeatedRoom(level, base, facing, rider, null)) {
            return false;
        }
        Vec3 target = cushionPosition(base, facing).add(0.0, 0.35 * modelScale(rider), 0.0);
        if (!loadedVolume(level, new AABB(rider.getEyePosition(), target))) {
            return false;
        }
        BlockHitResult hit = level.clip(new ClipContext(rider.getEyePosition(), target,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, rider));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(base) || hit.getBlockPos().equals(base.above());
    }

    public static void releaseAt(Level level, BlockPos pos) {
        if (level instanceof ServerLevel serverLevel) {
            for (ChairSeatEntity seat : seatsAt(serverLevel, pos)) {
                seat.ejectPassengers();
                seat.discard();
            }
        }
    }

    private static List<ChairSeatEntity> seatsAt(ServerLevel level, BlockPos base) {
        return level.getEntitiesOfClass(ChairSeatEntity.class, new AABB(base).inflate(1.0),
                seat -> !seat.isRemoved() && seat.getChairPos().equals(base));
    }

    @Override
    public void tick() {
        super.tick();
        anchorToChair();
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        BlockPos base = entityData.get(CHAIR_POS).orElse(null);
        if (base == null || !base.equals(HighbackChairBlock.basePos(level, base)) || !isVehicle()) {
            ejectPassengers();
            discard();
            return;
        }
        Direction facing = level.getBlockState(base).getValue(HighbackChairBlock.FACING);
        entityData.set(CHAIR_FACING, facing.get2DDataValue());
        anchorToChair();
        for (Entity passenger : getPassengers()) {
            if (!(passenger instanceof LivingEntity rider) || !rider.isAlive() || rider.isSleeping()
                    || rider.isVehicle() || rider instanceof Mob mob && mob.isLeashed()
                    || rider.isInWaterOrBubble() || rider.isInLava() || !hasSeatedRoom(level, base, facing, rider, this)) {
                passenger.stopRiding();
            }
        }
        if (!isVehicle()) {
            discard();
        }
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return passenger instanceof LivingEntity && getPassengers().isEmpty();
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float partialTick) {
        double contactHeight = passenger instanceof LivingEntity rider ? HIP_CONTACT_HEIGHT * modelScale(rider) : HIP_CONTACT_HEIGHT;
        // Vanilla subtracts the rider's VEHICLE attachment on both the server and client.
        return passenger.getVehicleAttachmentPoint(this).add(0.0, -contactHeight, 0.0);
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        super.positionRider(passenger, callback);
        orientPassenger(passenger);
        passenger.setDeltaMovement(Vec3.ZERO);
        passenger.fallDistance = 0.0F;
    }

    private void orientPassenger(Entity passenger) {
        float yaw = chairFacing().toYRot();
        passenger.setYBodyRot(yaw);
        if (passenger instanceof LivingEntity rider) {
            rider.yBodyRotO = yaw;
            float head = passenger instanceof Player ? passenger.getYRot() : rider.getYHeadRot();
            head = yaw + Mth.clamp(Mth.wrapDegrees(head - yaw), -75.0F, 75.0F);
            rider.setYHeadRot(head);
            passenger.setYRot(passenger instanceof Player ? head : yaw);
        }
    }

    @Override
    public void onPassengerTurned(Entity passenger) {
        orientPassenger(passenger);
    }

    @Override
    public void onSyncedDataUpdated(EntityDataAccessor<?> key) {
        super.onSyncedDataUpdated(key);
        if (CHAIR_POS.equals(key) || CHAIR_FACING.equals(key)) {
            anchorToChair();
        }
    }

    private static double modelScale(LivingEntity rider) {
        return rider.getScale() * (rider.isBaby() ? 0.5 : 1.0) * (rider instanceof Player ? 0.9375 : 1.0);
    }

    private static boolean hasSeatedRoom(ServerLevel level, BlockPos base, Direction facing, LivingEntity rider,
                                         @Nullable ChairSeatEntity seat) {
        double scale = modelScale(rider);
        Vec3 cushion = cushionPosition(base, facing);
        double shoulderWidth = Math.max(rider.getBbWidth() / 2.0, 0.5 * scale);
        double depth = Math.max(rider.getBbWidth() / 3.0, 0.25 * scale);
        double radiusX = facing.getAxis() == Direction.Axis.X ? depth : shoulderWidth;
        double radiusZ = facing.getAxis() == Direction.Axis.Z ? depth : shoulderWidth;
        AABB torso = new AABB(cushion.x - radiusX, cushion.y + 0.001, cushion.z - radiusZ,
                cushion.x + radiusX, cushion.y + 1.376 * scale, cushion.z + radiusZ);
        double legWidth = Math.max(rider.getBbWidth() / 2.0, 0.5 * scale);
        double legRadiusX = facing.getAxis() == Direction.Axis.X ? 0.15 * scale : legWidth;
        double legRadiusZ = facing.getAxis() == Direction.Axis.Z ? 0.15 * scale : legWidth;
        AABB legs = new AABB(cushion.x - legRadiusX, cushion.y - 0.15 * scale, cushion.z - legRadiusZ,
                cushion.x + legRadiusX, cushion.y + 0.25 * scale, cushion.z + legRadiusZ)
                .expandTowards(facing.getStepX() * 0.75 * scale, 0.0, facing.getStepZ() * 0.75 * scale);
        return clearVolume(level, torso, rider, base, seat) && clearVolume(level, legs, rider, base, seat);
    }

    private static boolean clearVolume(ServerLevel level, AABB box, LivingEntity rider,
                                       @Nullable BlockPos ignoredChair, @Nullable Entity ignoredSeat) {
        if (!loadedVolume(level, box) || !level.getWorldBorder().isWithinBounds(box) || level.containsAnyLiquid(box)) {
            return false;
        }
        VoxelShape volume = Shapes.create(box.deflate(1.0E-5));
        CollisionContext context = CollisionContext.of(rider);
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX - 1.0, box.minY - 1.0, box.minZ - 1.0),
                BlockPos.containing(box.maxX + 1.0, box.maxY + 1.0, box.maxZ + 1.0))) {
            if (ignoredChair != null && (pos.equals(ignoredChair) || pos.equals(ignoredChair.above()))) {
                continue;
            }
            BlockState state = level.getBlockState(pos);
            VoxelShape collision = state.getCollisionShape(level, pos, context).move(pos.getX(), pos.getY(), pos.getZ());
            if (Shapes.joinIsNotEmpty(volume, collision, BooleanOp.AND)) {
                return false;
            }
        }
        return level.getEntities(rider, box, entity -> entity != ignoredSeat && !entity.isSpectator() && entity.isAlive()
                && (entity instanceof LivingEntity || entity.canBeCollidedWith() || entity.isPickable())).isEmpty();
    }

    private static boolean loadedVolume(ServerLevel level, AABB box) {
        if (box.minY < level.getMinBuildHeight() || box.maxY >= level.getMaxBuildHeight()) {
            return false;
        }
        for (int x = Mth.floor(box.minX - 1.0) >> 4; x <= Mth.floor(box.maxX + 1.0) >> 4; x++) {
            for (int z = Mth.floor(box.minZ - 1.0) >> 4; z <= Mth.floor(box.maxZ + 1.0) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    @Override
    public Vec3 getDismountLocationForPassenger(LivingEntity passenger) {
        if (level() instanceof ServerLevel level) {
            Direction front = chairFacing();
            Direction left = front.getCounterClockWise();
            Direction right = front.getClockWise();
            int[][] offsets = {{front.getStepX(), front.getStepZ()}, {left.getStepX(), left.getStepZ()},
                    {right.getStepX(), right.getStepZ()},
                    {front.getStepX() + left.getStepX(), front.getStepZ() + left.getStepZ()},
                    {front.getStepX() + right.getStepX(), front.getStepZ() + right.getStepZ()}};
            for (int distance = 1; distance <= 3; distance++) {
                for (int[] offset : offsets) {
                    for (int vertical : new int[] {0, 1, -1}) {
                        BlockPos feet = getChairPos().offset(offset[0] * distance, vertical, offset[1] * distance);
                        if (!level.hasChunkAt(feet) || !level.hasChunkAt(feet.below())
                                || !level.getBlockState(feet.below()).entityCanStandOn(level, feet.below(), passenger)) {
                            continue;
                        }
                        Vec3 destination = Vec3.atBottomCenterOf(feet);
                        for (Pose pose : passenger.getDismountPoses()) {
                            AABB box = passenger.getDimensions(pose).makeBoundingBox(destination);
                            if (safeDismount(level, box, passenger)) {
                                passenger.setPose(pose);
                                return destination;
                            }
                        }
                    }
                }
            }
            for (Vec3 destination : new Vec3[] {Vec3.atBottomCenterOf(getChairPos()),
                    cushionPosition(getChairPos(), front).add(0.0, 0.001, 0.0)}) {
                for (Pose pose : passenger.getDismountPoses()) {
                    if (safeDismount(level, passenger.getDimensions(pose).makeBoundingBox(destination), passenger)) {
                        passenger.setPose(pose);
                        return destination;
                    }
                }
            }
        }
        return passenger.position();
    }

    private boolean safeDismount(ServerLevel level, AABB box, LivingEntity passenger) {
        if (!clearVolume(level, box, passenger, null, this)) {
            return false;
        }
        AABB support = new AABB(box.minX + 1.0E-5, box.minY - 0.01, box.minZ + 1.0E-5,
                box.maxX - 1.0E-5, box.minY, box.maxZ - 1.0E-5);
        if (level.noBlockCollision(passenger, support)) {
            return false;
        }
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - 1.0, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                    || state.is(Blocks.POINTED_DRIPSTONE) || state.is(BlockTags.PORTALS)) {
                return false;
            }
        }
        return true;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(CHAIR_POS, NbtUtils.readBlockPos(tag, "ChairPos"));
        entityData.set(CHAIR_FACING, Direction.from2DDataValue(tag.getInt("ChairFacing")).get2DDataValue());
        anchorToChair();
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        entityData.get(CHAIR_POS).ifPresent(pos -> tag.put("ChairPos", NbtUtils.writeBlockPos(pos)));
        tag.putInt("ChairFacing", chairFacing().get2DDataValue());
    }
}
