package com.traveler.entity;

import com.traveler.worksite.TravelerFishing;
import com.traveler.worksite.TravelerWorksites;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;

public final class TravelerFishingHook extends FishingHook {
    private static final int FLIGHT_TICKS = 12;
    private final List<ItemStack> catchPlan = new ArrayList<>();
    private BlockPos waterPos = BlockPos.ZERO;
    private Vec3 castOrigin = Vec3.ZERO;
    private Vec3 castTarget = Vec3.ZERO;
    private int flightTicks;
    private int waitTicks;
    private int approachTicks;
    private float fishAngle;
    private int lureReduction;
    private int luck;
    private boolean biting;
    private boolean catchPrepared;
    private boolean openWater;
    private int retrievingTicks;
    private Vec3 lerpTarget = Vec3.ZERO;
    private int lerpSteps;
    private int ownerEntityId;
    private Vec3 lastPosition = Vec3.ZERO;

    @Override
    public void recreateFromPacket(net.minecraft.network.protocol.game.ClientboundAddEntityPacket packet) {
        syncPacketPositionCodec(packet.getX(), packet.getY(), packet.getZ());
        moveTo(packet.getX(), packet.getY(), packet.getZ(), packet.getYRot(), packet.getXRot());
        setId(packet.getId());
        setUUID(packet.getUUID());
        ownerEntityId = packet.getData();
        setOwner(level().getEntity(ownerEntityId));
        lastPosition = position();
    }

    @Override
    public void lerpTo(double x, double y, double z, float yRot, float xRot, int steps) {
        lerpTarget = new Vec3(x, y, z);
        lerpSteps = Math.max(1, steps);
    }

    public TravelerFishingHook(EntityType<? extends FishingHook> type, Level level) {
        super(type, level);
    }

    public void cast(ServerLevel level, TravelerEntity traveler, BlockPos water, ItemStack rod) {
        waterPos = water.immutable();
        setOwner(traveler);
        Vec3 destination = new Vec3(water.getX() + 0.5, water.getY() + 0.8, water.getZ() + 0.5);
        Vec3 direction = destination.subtract(traveler.getEyePosition()).normalize();
        castOrigin = traveler.getEyePosition().add(direction.scale(0.35));
        castTarget = destination;
        setPos(castOrigin.x, castOrigin.y, castOrigin.z);
        flightTicks = FLIGHT_TICKS;
        lureReduction = Math.max(0, (int)(EnchantmentHelper.getFishingTimeReduction(level, rod, traveler) * 20.0F));
        luck = EnchantmentHelper.getFishingLuckBonus(level, rod, traveler);
        waitTicks = Math.max(20, 100 + random.nextInt(501) - lureReduction);
        approachTicks = 0;
        fishAngle = random.nextFloat() * 360.0F;
        biting = false;
        refreshOpenWater(level, traveler);
        setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public void tick() {
        baseTick();
        if (level().isClientSide) {
            if (getOwner() == null && ownerEntityId != 0) setOwner(level().getEntity(ownerEntityId));
            xo = lastPosition.x;
            yo = lastPosition.y;
            zo = lastPosition.z;
            if (lerpSteps > 0) {
                Vec3 next = position().lerp(lerpTarget, 1.0 / lerpSteps--);
                setPos(next.x, next.y, next.z);
            }
            lastPosition = position();
            return;
        }
        if (retrievingTicks > 0) {
            if (!(getOwner() instanceof TravelerEntity traveler) || !traveler.isAlive()) {
                discard();
                return;
            }
            Vec3 hand = traveler.getEyePosition().add(0, -0.45, 0);
            Vec3 next = position().lerp(hand, 1.0 / retrievingTicks--);
            setPos(next.x, next.y, next.z);
            if (retrievingTicks == 0) discard();
            return;
        }
        if (!(level() instanceof ServerLevel level) || !(getOwner() instanceof TravelerEntity traveler)
                || !traveler.isAlive() || traveler.getMovement().getMode() != TravelerMovement.Mode.WORK
                || !TravelerWorksites.canWork(traveler) || traveler.isSleeping()
                || Math.floorMod(level.getDayTime(), 24000L) >= 12000L
                || !traveler.getMainHandItem().canPerformAction(ItemAbilities.FISHING_ROD_CAST)
                || !TravelerWorksites.contains(traveler, waterPos)) {
            discard();
            return;
        }
        if (!level.getFluidState(waterPos).is(FluidTags.WATER) || !level.getFluidState(waterPos).isSource()) {
            discard();
            return;
        }
        if (tickCount % 20 == 0 && !refreshOpenWater(level, traveler)) {
            discard();
            return;
        }
        if (flightTicks > 0) {
            flightTicks--;
            double progress = 1.0 - (double)flightTicks / FLIGHT_TICKS;
            Vec3 position = castOrigin.lerp(castTarget, progress).add(0, Math.sin(progress * Math.PI) * 0.7, 0);
            setPos(position.x, position.y, position.z);
            return;
        }
        setPos(castTarget.x, castTarget.y + (biting ? -0.22 : Math.sin(tickCount * 0.2) * 0.035), castTarget.z);
        if (!biting) {
            int reduction = 1;
            if (random.nextFloat() < 0.25F && level.isRainingAt(waterPos.above())) reduction++;
            if (random.nextFloat() < 0.5F && !level.canSeeSky(waterPos.above())) reduction--;
            if (approachTicks > 0) {
                approachTicks = Math.max(0, approachTicks - reduction);
                if (approachTicks == 0) {
                    biting = true;
                    double surface = waterPos.getY() + 1.0;
                    level.playSound(null, castTarget.x, surface, castTarget.z,
                            net.minecraft.sounds.SoundEvents.FISHING_BOBBER_SPLASH,
                            net.minecraft.sounds.SoundSource.NEUTRAL, 0.25F,
                            1.0F + (random.nextFloat() - random.nextFloat()) * 0.4F);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.BUBBLE,
                            castTarget.x, surface - 0.1, castTarget.z, 6, 0.2, 0, 0.2, 0.2);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.FISHING,
                            castTarget.x, surface, castTarget.z, 6, 0.2, 0, 0.2, 0.2);
                    level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                            castTarget.x, surface, castTarget.z, 4, 0.15, 0, 0.15, 0.05);
                } else {
                    fishAngle += (float)random.triangle(0.0, 9.188);
                    double angle = Math.toRadians(fishAngle);
                    double sin = Math.sin(angle);
                    double cos = Math.cos(angle);
                    double x = castTarget.x + sin * approachTicks * 0.1;
                    double z = castTarget.z + cos * approachTicks * 0.1;
                    if (waterSurface(level, traveler, x, z)) {
                        double surface = waterPos.getY() + 1.0;
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.BUBBLE,
                                x, surface - 0.1, z, 1, 0.025, 0.01, 0.025, 0.01);
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FISHING,
                                x, surface, z, 0, cos * 0.04, 0.01, -sin * 0.04, 1.0);
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.FISHING,
                                x, surface, z, 0, -cos * 0.04, 0.01, sin * 0.04, 1.0);
                    }
                }
            } else {
                waitTicks -= reduction;
                if (waitTicks <= 0) {
                    approachTicks = 20 + random.nextInt(61);
                    fishAngle = random.nextFloat() * 360.0F;
                } else if (waitTicks < 60 && random.nextFloat() < 0.15F) {
                    double angle = random.nextDouble() * Math.PI * 2.0;
                    double radius = 2.5 + random.nextDouble() * 3.5;
                    double x = castTarget.x + Math.sin(angle) * radius;
                    double z = castTarget.z + Math.cos(angle) * radius;
                    if (waterSurface(level, traveler, x, z)) {
                        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                                x, waterPos.getY() + 1.0, z, 2 + random.nextInt(2), 0.1, 0, 0.1, 0);
                    }
                }
            }
        }
    }

    private boolean waterSurface(ServerLevel level, TravelerEntity traveler, double x, double z) {
        BlockPos pos = BlockPos.containing(x, waterPos.getY(), z);
        return TravelerWorksites.contains(traveler, pos) && TravelerWorksites.contains(traveler, pos.above())
                && level.getFluidState(pos).is(FluidTags.WATER)
                && level.getBlockState(pos.above()).isAir();
    }

    public boolean refreshOpenWater(ServerLevel level, TravelerEntity traveler) {
        if (!TravelerWorksites.contains(traveler, waterPos)
                || !level.getFluidState(waterPos).is(FluidTags.WATER)
                || !level.getFluidState(waterPos).isSource()) return false;
        openWater = TravelerFishing.isOpenWater(level, traveler, waterPos);
        return true;
    }

    public BlockPos waterPosition() {
        return waterPos;
    }

    public boolean isBiting() {
        return biting;
    }

    @Override
    public boolean isOpenWaterFishing() {
        return openWater;
    }

    public int luckBonus() {
        return luck;
    }

    public void prepareCatch(List<ItemStack> drops) {
        if (catchPrepared) return;
        catchPlan.clear();
        drops.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).forEach(catchPlan::add);
        catchPrepared = true;
    }

    public List<ItemStack> catchPlan() {
        return catchPlan.stream().map(ItemStack::copy).toList();
    }

    public boolean catchPrepared() {
        return catchPrepared;
    }

    public boolean isRetrieving() {
        return retrievingTicks > 0;
    }

    public void finishCatch() {
        biting = false;
        retrievingTicks = 6;
    }

    @Override
    public void remove(net.minecraft.world.entity.Entity.RemovalReason reason) {
        if (!level().isClientSide && getOwner() instanceof TravelerEntity traveler && traveler.isFishing()) {
            traveler.stopFishing();
        }
        super.remove(reason);
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

}
