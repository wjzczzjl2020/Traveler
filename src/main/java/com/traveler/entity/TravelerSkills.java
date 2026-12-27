package com.traveler.entity;

import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MoverType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.EvokerFangs;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public final class TravelerSkills {
    public static final int WHIRLWIND_DURATION = 14;
    public static final int WHIRLWIND_HIT_TICK = 6;
    public static final int WHIRLWIND_COOLDOWN = 120;
    public static final double WHIRLWIND_RADIUS = 3.0;
    public static final int BRUTAL_STRIKE_DURATION = 16;
    public static final int BRUTAL_STRIKE_HIT_TICK = 8;
    public static final int BRUTAL_STRIKE_COOLDOWN = 200;
    public static final int BRUTAL_SLOW_DURATION = 60;
    public static final int ARMOR_BREAK_DURATION = 16;
    public static final int ARMOR_BREAK_HIT_TICK = 8;
    public static final int ARMOR_BREAK_COOLDOWN = 240;
    public static final int ARMOR_BREAK_EFFECT_DURATION = 160;
    public static final float ARMOR_BREAK_DAMAGE_MULTIPLIER = 1.5F;
    public static final double BRUTAL_STRIKE_RADIUS = 2.0;
    public static final float BRUTAL_STRIKE_DAMAGE_MULTIPLIER = 1.3F;
    public static final int GRANDMASTER_DURATION = 18;
    public static final int GRANDMASTER_COMMIT_TICK = 9;
    public static final int GRANDMASTER_EFFECT_DURATION = 300;
    public static final int GRANDMASTER_COOLDOWN = 2400;
    public static final int INDOMITABLE_DURATION = 200;
    public static final int WAR_STOMP_DURATION = 13;
    public static final int WAR_STOMP_HIT_TICK = 6;
    public static final int WAR_STOMP_COOLDOWN = 320;
    public static final int STUN_DURATION = 60;
    public static final double WAR_STOMP_RADIUS = 5.0;
    public static final double WAR_STOMP_HALF_ANGLE = 50.0;
    public static final double WAR_STOMP_HEIGHT = 1.5;
    public static final int EARTHSHATTER_FLIGHT_TICKS = 11;
    public static final int EARTHSHATTER_DURATION = 20;
    public static final int EARTHSHATTER_COOLDOWN = 3600;
    public static final double EARTHSHATTER_RANGE = 12.0;
    public static final double EARTHSHATTER_RADIUS = 5.0;
    private static final double EARTHSHATTER_ARC_HEIGHT = 1.4;
    private static final double EARTHSHATTER_HEIGHT = 1.5;
    private static final double WAR_STOMP_MIN_DOT = Math.cos(Math.toRadians(WAR_STOMP_HALF_ANGLE));
    private static final int INDOMITABLE_REGENERATION_INTERVAL = 10;
    private static final int COOLDOWN_REDUCTION = 40;
    private static final int QUIET_TICKS = 100;
    private static final int REGENERATION_INTERVAL = 20;
    private final TravelerEntity traveler;
    private CompoundTag savedData = new CompoundTag();
    private int whirlwindCooldownTicks;
    private int brutalStrikeCooldownTicks;
    private int armorBreakCooldownTicks;
    private int warStompCooldownTicks;
    @Nullable
    private LivingEntity warStompTarget;
    @Nullable
    private Vec3 warStompImpactOrigin;
    private boolean warStompImpactProcessed;
    private int grandmasterCooldownTicks;
    private int grandmasterTicks;
    @Nullable
    private LivingEntity grandmasterTarget;
    private boolean grandmasterCommitted;
    private int indomitableTicks;
    private int indomitableRegenerationTicks;
    private float indomitableHealingPerPulse;
    private boolean indomitableUsed;
    private int battleQuietTicks;
    @Nullable
    private LivingEntity armorBreakTarget;
    private boolean armorBreakImpactProcessed;
    @Nullable
    private LivingEntity brutalStrikeTarget;
    private boolean brutalImpactProcessed;
    private boolean heavyCutPlayed;
    private int shieldCooldownTicks;
    private int quietTicks;
    private int regenerationTicks;
    private long lastDamageTick = Long.MIN_VALUE;
    private boolean impactProcessed;
    private boolean sweepPlayed;
    private boolean meleeActionProcessed;
    private int attackChainCount;
    private boolean followUpAction;
    private int earthshatterCooldownTicks;
    @Nullable
    private Vec3 earthshatterStart;
    @Nullable
    private Vec3 earthshatterLanding;
    private boolean earthshatterImpactProcessed;

    public TravelerSkills(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    public void load(CompoundTag tag) {
        savedData = tag.copy();
        whirlwindCooldownTicks = Mth.clamp(tag.getInt("WhirlwindCooldownTicks"), 0, WHIRLWIND_COOLDOWN);
        brutalStrikeCooldownTicks = Mth.clamp(tag.getInt("BrutalStrikeCooldownTicks"), 0, BRUTAL_STRIKE_COOLDOWN);
        armorBreakCooldownTicks = Mth.clamp(tag.getInt("ArmorBreakCooldownTicks"), 0, ARMOR_BREAK_COOLDOWN);
        earthshatterCooldownTicks = Mth.clamp(tag.getInt("EarthshatterCooldownTicks"), 0, EARTHSHATTER_COOLDOWN);
        attackChainCount = traveler.getProgression().isWarrior(14)
                ? Mth.clamp(tag.getInt("AttackChainCount"), 0, 2) : 0;
        followUpAction = false;
        warStompCooldownTicks = Mth.clamp(tag.getInt("WarStompCooldownTicks"), 0, WAR_STOMP_COOLDOWN);
        grandmasterCooldownTicks = Mth.clamp(tag.getInt("GrandmasterCooldownTicks"), 0, GRANDMASTER_COOLDOWN);
        grandmasterTicks = Mth.clamp(tag.getInt("GrandmasterTicks"), 0, GRANDMASTER_EFFECT_DURATION);
        traveler.setGrandmasterTicks(grandmasterTicks);
        indomitableTicks = Mth.clamp(tag.getInt("IndomitableTicks"), 0, INDOMITABLE_DURATION);
        indomitableRegenerationTicks = Mth.clamp(tag.getInt("IndomitableRegenerationTicks"), 0,
                INDOMITABLE_REGENERATION_INTERVAL - 1);
        float savedHealing = tag.getFloat("IndomitableHealingPerPulse");
        indomitableHealingPerPulse = Float.isFinite(savedHealing) ? Math.max(0.0F, savedHealing) : 0.0F;
        indomitableUsed = tag.contains("IndomitableUsed") ? tag.getBoolean("IndomitableUsed") : indomitableTicks > 0;
        battleQuietTicks = Mth.clamp(tag.getInt("BattleQuietTicks"), 0, QUIET_TICKS);
        shieldCooldownTicks = Mth.clamp(tag.getInt("ShieldCooldownTicks"), 0, 100);
        quietTicks = Mth.clamp(tag.getInt("QuietTicks"), 0, QUIET_TICKS);
        regenerationTicks = Mth.clamp(tag.getInt("RegenerationTicks"), 0, REGENERATION_INTERVAL - 1);
        lastDamageTick = Long.MIN_VALUE;
        traveler.getRangedCombat().load(tag.getCompound("Ranger"));
        traveler.getBerserkerSkills().load(tag.getCompound("Berserker"));
        cancelCasting();
    }

    public CompoundTag save() {
        CompoundTag tag = savedData.copy();
        tag.putInt("WhirlwindCooldownTicks", whirlwindCooldownTicks);
        tag.putInt("BrutalStrikeCooldownTicks", brutalStrikeCooldownTicks);
        tag.putInt("ArmorBreakCooldownTicks", armorBreakCooldownTicks);
        tag.putInt("EarthshatterCooldownTicks", earthshatterCooldownTicks);
        tag.putInt("AttackChainCount", attackChainCount);
        tag.putInt("WarStompCooldownTicks", warStompCooldownTicks);
        tag.putInt("GrandmasterCooldownTicks", grandmasterCooldownTicks);
        tag.putInt("GrandmasterTicks", grandmasterTicks);
        tag.putInt("IndomitableTicks", indomitableTicks);
        tag.putInt("IndomitableRegenerationTicks", indomitableRegenerationTicks);
        tag.putFloat("IndomitableHealingPerPulse", indomitableHealingPerPulse);
        tag.putBoolean("IndomitableUsed", indomitableUsed);
        tag.putInt("BattleQuietTicks", battleQuietTicks);
        tag.putInt("ShieldCooldownTicks", shieldCooldownTicks);
        tag.putInt("QuietTicks", quietTicks);
        tag.putInt("RegenerationTicks", regenerationTicks);
        tag.put("Ranger", traveler.getRangedCombat().save());
        tag.put("Berserker", traveler.getBerserkerSkills().save());
        return tag;
    }

    public void tick() {
        traveler.getRangedCombat().tickAbilities();
        traveler.getBerserkerSkills().tick();
        if (earthshatterCooldownTicks > 0) {
            earthshatterCooldownTicks--;
        }
        if (!traveler.getProgression().isWarrior(14)) {
            attackChainCount = 0;
        }
        if (whirlwindCooldownTicks > 0) {
            whirlwindCooldownTicks--;
        }
        if (brutalStrikeCooldownTicks > 0) {
            brutalStrikeCooldownTicks--;
        }
        if (armorBreakCooldownTicks > 0) {
            armorBreakCooldownTicks--;
        }
        if (warStompCooldownTicks > 0) {
            warStompCooldownTicks--;
        }
        if (shieldCooldownTicks > 0) {
            shieldCooldownTicks--;
        }
        if (grandmasterCooldownTicks > 0) {
            grandmasterCooldownTicks--;
        }
        if (grandmasterTicks > 0) {
            grandmasterTicks = traveler.getProgression().isWarrior(10) ? grandmasterTicks - 1 : 0;
            traveler.setGrandmasterTicks(grandmasterTicks);
        }
        tickIndomitable();
        if (traveler.isEarthshatterCasting()) {
            tickEarthshatter();
        } else if (traveler.isGrandmasterCasting()) {
            tickGrandmaster();
        } else if (traveler.isWarStompCasting()) {
            tickWarStomp();
        } else if (traveler.isWhirlwindCasting()) {
            tickWhirlwind();
        } else if (traveler.isBrutalStrikeCasting()) {
            tickBrutalStrike();
        } else if (traveler.isArmorBreakCasting()) {
            tickArmorBreak();
        }
        tickRegeneration();
    }

    public boolean tryStartSkill(LivingEntity target) {
        if (traveler.getProgression().isBerserker(1)) return traveler.getBerserkerSkills().tryStartSkill(target);
        return tryStartGrandmaster(target) || tryStartEarthshatter(target) || tryStartWarStomp(target)
                || tryStartWhirlwind(target) || tryStartBrutalStrike(target) || tryStartArmorBreak(target);
    }

    private boolean tryStartEarthshatter(LivingEntity target) {
        if (traveler.level().isClientSide || !canStomp() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(16) || earthshatterCooldownTicks > 0
                || !traveler.getCombat().canEngage(target)
                || !traveler.getMovement().hasLoadedLineOfSight(target)) {
            return false;
        }
        double dx = target.getX() - traveler.getX();
        double dz = target.getZ() - traveler.getZ();
        if (dx * dx + dz * dz > EARTHSHATTER_RANGE * EARTHSHATTER_RANGE
                || Math.abs(target.getY() - traveler.getY()) > 3.0) {
            return false;
        }
        Vec3 start = traveler.position();
        Vec3 landing = findEarthshatterLanding(target, start);
        if (landing == null) {
            return false;
        }
        float yaw = (float) (Mth.atan2(dz, dx) * Mth.RAD_TO_DEG) - 90.0F;
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        earthshatterStart = start;
        earthshatterLanding = landing;
        earthshatterImpactProcessed = false;
        earthshatterCooldownTicks = EARTHSHATTER_COOLDOWN;
        traveler.setDeltaMovement(Vec3.ZERO);
        traveler.fallDistance = 0.0F;
        traveler.beginEarthshatter(yaw);
        TravelerNetwork.sendEarthshatterTakeoff(traveler, start, yaw);
        playSound(TravelerRegistries.EARTHSHATTER_TAKEOFF.get(), 0.65F, 1.0F);
        return true;
    }

    @Nullable
    private Vec3 findEarthshatterLanding(LivingEntity target, Vec3 start) {
        List<Vec3> candidates = new java.util.ArrayList<>();
        BlockPos center = target.blockPosition();
        for (int dy : new int[] {0, 1, -1, 2, -2}) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos pos = center.offset(dx, dy, dz);
                    Vec3 candidate = Vec3.atBottomCenterOf(pos);
                    double x = candidate.x - start.x;
                    double z = candidate.z - start.z;
                    if (x * x + z * z <= EARTHSHATTER_RANGE * EARTHSHATTER_RANGE
                            && Math.abs(candidate.y - start.y) <= 3.0
                            && Math.abs(candidate.y - target.getY()) <= EARTHSHATTER_HEIGHT
                            && traveler.getMovement().isWithinCombatBoundary(candidate)
                            && TravelerRevival.isSafePosition(traveler, pos)) {
                        candidates.add(candidate);
                    }
                }
            }
        }
        candidates.sort(java.util.Comparator.comparingDouble(start::distanceToSqr));
        for (Vec3 candidate : candidates) {
            boolean clear = true;
            for (int sample = 1; sample <= EARTHSHATTER_FLIGHT_TICKS * 4; sample++) {
                if (!isEarthshatterSpaceClear(earthshatterPosition(start, candidate,
                        sample / (double) (EARTHSHATTER_FLIGHT_TICKS * 4)))) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                return candidate;
            }
        }
        return null;
    }

    private Vec3 earthshatterPosition(Vec3 start, Vec3 landing, double progress) {
        return start.lerp(landing, progress).add(0.0,
                4.0 * EARTHSHATTER_ARC_HEIGHT * progress * (1.0 - progress), 0.0);
    }

    private boolean isEarthshatterSpaceClear(Vec3 position) {
        if (!(traveler.level() instanceof ServerLevel level)
                || !traveler.getMovement().isWithinCombatBoundary(position)) {
            return false;
        }
        AABB box = traveler.getBoundingBox().move(position.subtract(traveler.position()));
        AABB checked = box.inflate(1.0);
        if (level.isOutsideBuildHeight(BlockPos.containing(checked.minX, checked.minY, checked.minZ))
                || level.isOutsideBuildHeight(BlockPos.containing(checked.maxX, checked.maxY, checked.maxZ))
                || !level.getWorldBorder().isWithinBounds(box)) {
            return false;
        }
        for (int x = Mth.floor(checked.minX) >> 4; x <= Mth.floor(checked.maxX) >> 4; x++) {
            for (int z = Mth.floor(checked.minZ) >> 4; z <= Mth.floor(checked.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        if (!level.noCollision(traveler, box) || level.containsAnyLiquid(box)) {
            return false;
        }
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            var state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(net.minecraft.tags.BlockTags.PORTALS)
                    || state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                    || state.is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)
                    || state.is(net.minecraft.world.level.block.Blocks.WITHER_ROSE)) {
                return false;
            }
        }
        return true;
    }

    private void tickEarthshatter() {
        if (traveler.isPassenger() || !canAct() || !traveler.getProgression().isWarrior(16)
                || earthshatterStart == null || earthshatterLanding == null) {
            cancelEarthshatter();
            return;
        }
        traveler.getNavigation().stop();
        float yaw = traveler.getEarthshatterYaw();
        traveler.setYRot(yaw);
        traveler.yBodyRot = yaw;
        traveler.setYHeadRot(yaw);
        float tick = traveler.getEarthshatterAnimationTick(0.0F);
        if (!earthshatterImpactProcessed) {
            if (tick > EARTHSHATTER_FLIGHT_TICKS) {
                cancelEarthshatter();
                return;
            }
            Vec3 next = earthshatterPosition(earthshatterStart, earthshatterLanding,
                    Math.min(1.0, tick / EARTHSHATTER_FLIGHT_TICKS));
            if (!isEarthshatterSpaceClear(next)) {
                cancelEarthshatter();
                return;
            }
            traveler.fallDistance = 0.0F;
            traveler.move(MoverType.SELF, next.subtract(traveler.position()));
            traveler.setDeltaMovement(Vec3.ZERO);
            if (traveler.position().distanceToSqr(next) > 0.0025) {
                cancelEarthshatter();
                return;
            }
            if (tick >= EARTHSHATTER_FLIGHT_TICKS) {
                if (!TravelerRevival.isSafePosition(traveler, BlockPos.containing(earthshatterLanding))) {
                    cancelEarthshatter();
                    return;
                }
                traveler.move(MoverType.SELF, new Vec3(0.0, -0.05, 0.0));
                traveler.fallDistance = 0.0F;
                if (!traveler.onGround()) {
                    cancelEarthshatter();
                    return;
                }
                earthshatterImpactProcessed = true;
                beginMeleeAction();
                TravelerNetwork.sendEarthshatterImpact(traveler, earthshatterLanding, yaw);
                playSound(TravelerRegistries.EARTHSHATTER_IMPACT.get(), 0.9F, 1.0F);
                playSound(TravelerRegistries.EARTHSHATTER_EARTH_CRACK.get(), 0.75F, 1.0F);
                List<LivingEntity> targets = traveler.level().getEntitiesOfClass(LivingEntity.class,
                        new AABB(earthshatterLanding, earthshatterLanding)
                                .inflate(EARTHSHATTER_RADIUS, EARTHSHATTER_HEIGHT, EARTHSHATTER_RADIUS).inflate(1.0E-7),
                        this::canHitEarthshatter);
                for (LivingEntity target : targets) {
                    if (traveler.hurtEarthshatterTarget(target) && target.isAlive()
                            && traveler.getCombat().isLegalTarget(target)) {
                        TravelerStun.apply(traveler, target, STUN_DURATION);
                    }
                }
            }
        }
        if (tick >= EARTHSHATTER_DURATION) {
            cancelEarthshatter();
        }
    }

    public boolean canHitEarthshatter(LivingEntity target) {
        if (!earthshatterImpactProcessed || earthshatterLanding == null || !canStomp()) {
            return false;
        }
        double dx = target.getX() - earthshatterLanding.x;
        double dz = target.getZ() - earthshatterLanding.z;
        return dx * dx + dz * dz <= EARTHSHATTER_RADIUS * EARTHSHATTER_RADIUS + 1.0E-7
                && Math.abs(target.getY() - earthshatterLanding.y) <= EARTHSHATTER_HEIGHT
                && traveler.getCombat().canAffectWithSkill(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    private void cancelEarthshatter() {
        boolean casting = traveler.isEarthshatterCasting();
        traveler.endEarthshatter();
        earthshatterStart = null;
        earthshatterLanding = null;
        earthshatterImpactProcessed = false;
        if (casting) {
            traveler.setDeltaMovement(Vec3.ZERO);
        }
    }

    private boolean shouldUseGrandmaster(LivingEntity target) {
        return target.getHealth() >= 50.0F || TravelerExperience.isBoss(target)
                || traveler.getHealth() < traveler.getMaxHealth() * 0.7F;
    }

    private boolean tryStartWarStomp(LivingEntity target) {
        if (traveler.level().isClientSide || !canStomp() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(12) || warStompCooldownTicks > 0
                || !traveler.getCombat().canEngage(target)
                || !traveler.getMovement().hasLoadedLineOfSight(target)) {
            return false;
        }
        float yaw = (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX())
                * Mth.RAD_TO_DEG) - 90.0F;
        if (!isInWarStompSector(target, warStompOrigin(yaw), yaw)) {
            return false;
        }
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        warStompTarget = target;
        warStompImpactOrigin = null;
        warStompImpactProcessed = false;
        traveler.beginWarStomp(yaw);
        return true;
    }

    private boolean canStomp() {
        return !traveler.isPassenger() && canAct() && traveler.onGround()
                && !traveler.isInWater() && !traveler.isInLava();
    }

    private Vec3 warStompOrigin(float yaw) {
        double angle = yaw * Mth.DEG_TO_RAD;
        double right = -1.9 / 16.0;
        double forward = -1.1 / 16.0;
        return traveler.position().add(right * Math.cos(angle) + forward * Math.sin(angle),
                0.12 / 16.0, right * Math.sin(angle) - forward * Math.cos(angle));
    }

    private boolean isInWarStompSector(LivingEntity target, Vec3 origin, float yaw) {
        double dx = target.getX() - origin.x;
        double dz = target.getZ() - origin.z;
        double distanceSquared = dx * dx + dz * dz;
        double angle = yaw * Mth.DEG_TO_RAD;
        return Math.abs(target.getY() - (origin.y - 0.12 / 16.0)) <= WAR_STOMP_HEIGHT
                && distanceSquared <= WAR_STOMP_RADIUS * WAR_STOMP_RADIUS + 1.0E-7
                && (distanceSquared <= 1.0E-14 || (-Math.sin(angle) * dx + Math.cos(angle) * dz)
                        / Math.sqrt(distanceSquared) >= WAR_STOMP_MIN_DOT - 1.0E-7);
    }

    public boolean canHitWarStomp(LivingEntity target) {
        float yaw = traveler.getWarStompYaw();
        Vec3 origin = warStompImpactOrigin != null ? warStompImpactOrigin : warStompOrigin(yaw);
        return canStomp() && isInWarStompSector(target, origin, yaw)
                && traveler.getCombat().canAffectWithSkill(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    private void tickWarStomp() {
        if (!canStomp() || !traveler.getProgression().isWarrior(12)) {
            cancelWarStomp();
            return;
        }
        float yaw = traveler.getWarStompYaw();
        traveler.getNavigation().stop();
        traveler.setYRot(yaw);
        traveler.yBodyRot = yaw;
        traveler.setYHeadRot(yaw);
        float tick = traveler.getWarStompAnimationTick(0.0F);
        if (tick >= WAR_STOMP_HIT_TICK && !warStompImpactProcessed) {
            LivingEntity primary = warStompTarget;
            if (primary == null || !traveler.getCombat().canEngage(primary) || !canHitWarStomp(primary)) {
                cancelWarStomp();
                return;
            }
            Vec3 origin = warStompOrigin(yaw);
            warStompImpactOrigin = origin;
            warStompImpactProcessed = true;
            List<LivingEntity> targets = traveler.level().getEntitiesOfClass(LivingEntity.class,
                    new AABB(origin.x - WAR_STOMP_RADIUS, traveler.getY() - WAR_STOMP_HEIGHT,
                            origin.z - WAR_STOMP_RADIUS, origin.x + WAR_STOMP_RADIUS,
                            traveler.getY() + WAR_STOMP_HEIGHT, origin.z + WAR_STOMP_RADIUS).inflate(1.0E-7),
                    this::canHitWarStomp);
            warStompCooldownTicks = WAR_STOMP_COOLDOWN;
            beginMeleeAction();
            TravelerNetwork.sendWarStompImpact(traveler, origin, yaw);
            playSound(TravelerRegistries.WAR_STOMP_IMPACT.get(), 0.8F, 1.0F);
            playSound(TravelerRegistries.WAR_STOMP_EARTH_RUMBLE.get(), 0.65F, 1.0F);
            for (LivingEntity target : targets) {
                if (traveler.hurtWarStompTarget(target) && target.isAlive()
                        && traveler.getCombat().isLegalTarget(target)) {
                    TravelerStun.apply(traveler, target, STUN_DURATION);
                }
            }
        }
        if (tick >= WAR_STOMP_DURATION) {
            cancelWarStomp();
        }
    }

    private void cancelWarStomp() {
        traveler.endWarStomp();
        warStompTarget = null;
        warStompImpactOrigin = null;
        warStompImpactProcessed = false;
    }

    private boolean tryStartGrandmaster(LivingEntity target) {
        if (traveler.level().isClientSide || !canAct() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(10) || grandmasterCooldownTicks > 0
                || grandmasterTicks > 0 || !canStrikePrimary(target) || !shouldUseGrandmaster(target)) {
            return false;
        }
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        grandmasterTarget = target;
        grandmasterCommitted = false;
        float yaw = (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX())
                * Mth.RAD_TO_DEG) - 90.0F;
        traveler.beginGrandmaster(yaw);
        return true;
    }

    private void tickGrandmaster() {
        if (!canAct() || !traveler.getProgression().isWarrior(10)) {
            cancelGrandmaster();
            return;
        }
        traveler.getNavigation().stop();
        traveler.setYRot(traveler.getGrandmasterYaw());
        traveler.yBodyRot = traveler.getGrandmasterYaw();
        traveler.setYHeadRot(traveler.getGrandmasterYaw());
        float tick = traveler.getGrandmasterAnimationTick(0.0F);
        if (tick >= GRANDMASTER_COMMIT_TICK && !grandmasterCommitted) {
            if (!canStrikePrimary(grandmasterTarget) || !shouldUseGrandmaster(grandmasterTarget)) {
                cancelGrandmaster();
                return;
            }
            grandmasterCommitted = true;
            grandmasterCooldownTicks = GRANDMASTER_COOLDOWN;
            grandmasterTicks = GRANDMASTER_EFFECT_DURATION;
            traveler.setGrandmasterTicks(grandmasterTicks);
            playSound(TravelerRegistries.GRANDMASTER_METAL_RESONANCE.get(), 0.65F, 1.0F);
        }
        if (tick >= GRANDMASTER_DURATION) {
            cancelGrandmaster();
        }
    }

    private void cancelGrandmaster() {
        traveler.endGrandmaster();
        grandmasterTarget = null;
        grandmasterCommitted = false;
    }

    public boolean tryStartWhirlwind(LivingEntity target) {
        if (traveler.level().isClientSide || traveler.isPassenger() || !canAct() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(1) || whirlwindCooldownTicks > 0
                || !traveler.getCombat().canEngage(target) || !canHitWhirlwind(target)) {
            return false;
        }
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        impactProcessed = false;
        sweepPlayed = false;
        float yaw = (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX())
                * Mth.RAD_TO_DEG) - 90.0F;
        traveler.beginWhirlwind(yaw);
        return true;
    }

    public boolean tryStartBrutalStrike(LivingEntity target) {
        if (traveler.level().isClientSide || !canAct() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(4) || brutalStrikeCooldownTicks > 0
                || !canStrikePrimary(target)) {
            return false;
        }
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        brutalStrikeTarget = target;
        brutalImpactProcessed = false;
        heavyCutPlayed = false;
        float yaw = (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX())
                * Mth.RAD_TO_DEG) - 90.0F;
        traveler.beginBrutalStrike(yaw);
        return true;
    }

    public boolean tryStartArmorBreak(LivingEntity target) {
        if (traveler.level().isClientSide || !canAct() || traveler.isSkillCasting()
                || !traveler.getProgression().isWarrior(7) || armorBreakCooldownTicks > 0
                || !canStrikePrimary(target)) {
            return false;
        }
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        armorBreakTarget = target;
        armorBreakImpactProcessed = false;
        float yaw = (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX())
                * Mth.RAD_TO_DEG) - 90.0F;
        traveler.beginArmorBreak(yaw);
        return true;
    }

    public boolean canStrikePrimary(@Nullable LivingEntity target) {
        return target != null && canAct() && traveler.getCombat().canEngage(target)
                && traveler.isWithinMeleeAttackRange(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    public boolean canHitBrutalStrike(LivingEntity target, Vec3 center) {
        return canAct() && target.position().distanceToSqr(center) <= BRUTAL_STRIKE_RADIUS * BRUTAL_STRIKE_RADIUS
                && traveler.getCombat().canAffectWithSkill(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    private void tickBrutalStrike() {
        if (!canAct()) {
            cancelBrutalStrike();
            return;
        }
        traveler.getNavigation().stop();
        traveler.setYRot(traveler.getBrutalStrikeYaw());
        traveler.yBodyRot = traveler.getBrutalStrikeYaw();
        traveler.setYHeadRot(traveler.getBrutalStrikeYaw());
        float tick = traveler.getBrutalStrikeAnimationTick(0.0F);
        if (tick >= 6.4F && !heavyCutPlayed) {
            heavyCutPlayed = true;
            playSound(TravelerRegistries.BRUTAL_HEAVY_CUT.get(), 0.8F, 1.0F);
        }
        if (tick >= BRUTAL_STRIKE_HIT_TICK && !brutalImpactProcessed) {
            brutalImpactProcessed = true;
            LivingEntity primary = brutalStrikeTarget;
            if (!canStrikePrimary(primary)) {
                cancelBrutalStrike();
                return;
            }
            Vec3 center = primary.position();
            List<LivingEntity> targets = traveler.level().getEntitiesOfClass(LivingEntity.class,
                    new AABB(center, center).inflate(BRUTAL_STRIKE_RADIUS + 1.0E-7),
                    target -> canHitBrutalStrike(target, center));
            if (targets.isEmpty()) {
                cancelBrutalStrike();
                return;
            }
            brutalStrikeCooldownTicks = BRUTAL_STRIKE_COOLDOWN;
            beginMeleeAction();
            boolean hit = false;
            for (LivingEntity target : targets) {
                boolean lowHealth = target.getHealth() < target.getMaxHealth() * 0.5F;
                if (traveler.hurtBrutalStrikeTarget(target, center)) {
                    hit = true;
                    if (lowHealth && target.isAlive() && traveler.getCombat().isLegalTarget(target)) {
                        target.addEffect(new MobEffectInstance(TravelerRegistries.BRUTAL_SLOW,
                                BRUTAL_SLOW_DURATION, 0, false, false, true), traveler);
                        TravelerBrutalSlow.sync(target);
                    }
                }
            }
            if (hit) {
                TravelerNetwork.sendBrutalImpact(traveler, center, traveler.getBrutalStrikeYaw(),
                        traveler.getMainArm() == HumanoidArm.LEFT);
                traveler.level().playSound(null, center.x, center.y, center.z,
                        TravelerRegistries.BRUTAL_BONE_CRACK.get(), SoundSource.NEUTRAL, 0.8F, 1.0F);
            }
        }
        if (tick >= BRUTAL_STRIKE_DURATION) {
            cancelBrutalStrike();
        }
    }

    private void tickArmorBreak() {
        if (!canAct()) {
            cancelArmorBreak();
            return;
        }
        traveler.getNavigation().stop();
        traveler.setYRot(traveler.getArmorBreakYaw());
        traveler.yBodyRot = traveler.getArmorBreakYaw();
        traveler.setYHeadRot(traveler.getArmorBreakYaw());
        float tick = traveler.getArmorBreakAnimationTick(0.0F);
        LivingEntity target = armorBreakTarget;
        if (tick >= ARMOR_BREAK_HIT_TICK && !armorBreakImpactProcessed) {
            armorBreakImpactProcessed = true;
            if (!canStrikePrimary(target)) {
                cancelArmorBreak();
                return;
            }
            armorBreakCooldownTicks = ARMOR_BREAK_COOLDOWN;
            beginMeleeAction();
            AABB bounds = target.getBoundingBox();
            Vec3 direction = traveler.position().subtract(target.position());
            Vec3 horizontal = new Vec3(direction.x, 0.0, direction.z);
            if (horizontal.lengthSqr() > 1.0E-7) {
                horizontal = horizontal.normalize();
            }
            Vec3 contact = bounds.getCenter().add(horizontal.scale(target.getBbWidth() * 0.5F));
            contact = new Vec3(contact.x, bounds.minY + target.getBbHeight() * 0.67, contact.z);
            if (traveler.hurtArmorBreakTarget(target)) {
                if (target.isAlive()) {
                    target.addEffect(new MobEffectInstance(TravelerRegistries.ARMOR_BREAK,
                            ARMOR_BREAK_EFFECT_DURATION, 0, false, false, true), traveler);
                    TravelerArmorBreak.sync(target);
                }
                TravelerNetwork.sendArmorBreakImpact(traveler, contact);
                traveler.level().playSound(null, contact.x, contact.y, contact.z,
                        TravelerRegistries.ARMOR_BREAK_CRACK.get(), SoundSource.NEUTRAL, 0.7F, 1.0F);
            }
        }
        if (tick >= ARMOR_BREAK_DURATION) {
            cancelArmorBreak();
        }
    }

    private void cancelArmorBreak() {
        traveler.endArmorBreak();
        armorBreakTarget = null;
        armorBreakImpactProcessed = false;
    }

    private void cancelBrutalStrike() {
        traveler.endBrutalStrike();
        brutalStrikeTarget = null;
        brutalImpactProcessed = false;
        heavyCutPlayed = false;
    }

    public void cancelCasting() {
        traveler.legion().cancelCasting();
        traveler.swarm().cancelCasting();
        traveler.siphon().cancelCasting();
        traveler.rain().cancelCasting();
        traveler.prison().cancelCasting();
        traveler.deadReturn().cancelCasting();
        traveler.shadow().cancelCasting();
        traveler.frostBolt().cancelCasting();
        traveler.frostSkills().cancelCasting();
        traveler.getRangedCombat().cancelCasting();
        traveler.getBerserkerSkills().cancelCasting();
        cancelWhirlwind();
        cancelBrutalStrike();
        cancelArmorBreak();
        cancelGrandmaster();
        cancelWarStomp();
        cancelEarthshatter();
    }

    private boolean canAct() {
        return traveler.isAlive() && !traveler.isNoAi() && !traveler.isSleeping()
                && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler)) && !traveler.isLeashed()
                && traveler.getMovement().isWithinCombatBoundary(traveler.position());
    }

    private List<LivingEntity> whirlwindTargets() {
        return traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(WHIRLWIND_RADIUS), this::canHitWhirlwind);
    }

    public boolean canHitWhirlwind(LivingEntity target) {
        return !traveler.isPassenger() && canAct()
                && traveler.distanceToSqr(target) <= WHIRLWIND_RADIUS * WHIRLWIND_RADIUS
                && traveler.getCombat().canAffectWithSkill(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    private void tickWhirlwind() {
        if (traveler.isPassenger() || !canAct()) {
            cancelWhirlwind();
            return;
        }
        traveler.getNavigation().stop();
        traveler.setYRot(traveler.getWhirlwindYaw());
        traveler.yBodyRot = traveler.getWhirlwindYaw();
        traveler.setYHeadRot(traveler.getWhirlwindYaw());
        float tick = traveler.getWhirlwindAnimationTick(0.0F);
        if (tick >= 4.0F && !sweepPlayed) {
            sweepPlayed = true;
            playSound(SoundEvents.PLAYER_ATTACK_SWEEP, 0.65F, 0.95F);
        }
        if (tick >= WHIRLWIND_HIT_TICK && !impactProcessed) {
            impactProcessed = true;
            List<LivingEntity> targets = whirlwindTargets();
            if (targets.isEmpty()) {
                cancelWhirlwind();
                return;
            }
            whirlwindCooldownTicks = WHIRLWIND_COOLDOWN;
            beginMeleeAction();
            traveler.markWhirlwindImpact();
            boolean hit = false;
            for (LivingEntity target : targets) {
                hit |= traveler.hurtWhirlwindTarget(target);
            }
            if (hit) {
                playSound(SoundEvents.PLAYER_ATTACK_STRONG, 0.65F, 0.9F);
            }
        }
        if (tick >= WHIRLWIND_DURATION) {
            cancelWhirlwind();
        }
    }

    private void playSound(SoundEvent sound, float volume, float pitch) {
        traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                sound, SoundSource.NEUTRAL, volume, pitch);
    }

    public void cancelWhirlwind() {
        traveler.endWhirlwind();
        impactProcessed = false;
        sweepPlayed = false;
    }

    public void recordEffectiveDamage() {
        traveler.getBerserkerSkills().recordCombatActivity();
        quietTicks = 0;
        regenerationTicks = 0;
        lastDamageTick = traveler.level().getGameTime();
        battleQuietTicks = 0;
    }

    public float reduceIndomitableDamage(DamageSource source, float damage) {
        if (!traveler.getProgression().isWarrior(9) || !traveler.isAlive() || damage <= 0.0F
                || !(source.getEntity() instanceof LivingEntity attacker) || attacker == traveler
                || !(source.getDirectEntity() instanceof LivingEntity || source.getDirectEntity() instanceof Projectile
                        || source.getDirectEntity() instanceof EvokerFangs)
                || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypeTags.IS_DROWNING)
                || source.is(DamageTypeTags.IS_FREEZING)) {
            return damage;
        }
        float healthDamage = Math.max(0.0F, damage - traveler.getAbsorptionAmount());
        if (indomitableTicks == 0 && !indomitableUsed && healthDamage > 0.0F
                && traveler.getHealth() - healthDamage < traveler.getMaxHealth() * 0.3F) {
            indomitableUsed = true;
            indomitableTicks = INDOMITABLE_DURATION;
            indomitableHealingPerPulse = traveler.getMaxHealth() * 0.01F;
            battleQuietTicks = 0;
        }
        return indomitableTicks > 0 ? damage * 0.7F : damage;
    }

    private void tickIndomitable() {
        LivingEntity target = traveler.getTarget();
        if (lastDamageTick != traveler.level().getGameTime()
                && (target == null || !traveler.getCombat().canEngage(target))) {
            battleQuietTicks = Math.min(QUIET_TICKS, battleQuietTicks + 1);
        } else {
            battleQuietTicks = 0;
        }
        if (indomitableTicks > 0) {
            indomitableTicks--;
            if (indomitableTicks % INDOMITABLE_REGENERATION_INTERVAL == 0
                    && traveler.getProgression().isWarrior(9)) {
                traveler.heal(indomitableHealingPerPulse);
            }
        }
        if (battleQuietTicks >= QUIET_TICKS) {
            indomitableUsed = false;
            if (indomitableTicks == 0) {
                indomitableHealingPerPulse = 0.0F;
            }
        }
    }

    void beginMeleeAction() {
        meleeActionProcessed = false;
        followUpAction = false;
    }

    void onMeleeAttack(LivingEntity target) {
        if (!meleeActionProcessed) {
            meleeActionProcessed = true;
            if (traveler.getProgression().isWarrior(14)) {
                attackChainCount = (attackChainCount + 1) % 3;
                followUpAction = attackChainCount == 0;
            }
            reduceGrandmasterCooldown();
        }
        if (target.isAlive() && traveler.getCombat().isLegalTarget(target)) {
            TravelerFireOil.apply(traveler, target);
            if (followUpAction) {
                traveler.hurtFollowUpTarget(target);
            }
        }
    }

    private void reduceGrandmasterCooldown() {
        if (!traveler.isGrandmasterActive() || !traveler.getProgression().isWarrior(10)) {
            return;
        }
        int[] cooldowns = {whirlwindCooldownTicks, brutalStrikeCooldownTicks, armorBreakCooldownTicks,
                warStompCooldownTicks};
        int count = 0;
        for (int cooldown : cooldowns) {
            if (cooldown > 0) {
                count++;
            }
        }
        boolean reduced = false;
        if (count > 0) {
            int choice = traveler.getRandom().nextInt(count);
            for (int index = 0; index < cooldowns.length; index++) {
                if (cooldowns[index] > 0 && choice-- == 0) {
                    cooldowns[index] = Math.max(0, cooldowns[index] - COOLDOWN_REDUCTION);
                    reduced = true;
                    break;
                }
            }
            whirlwindCooldownTicks = cooldowns[0];
            brutalStrikeCooldownTicks = cooldowns[1];
            armorBreakCooldownTicks = cooldowns[2];
            warStompCooldownTicks = cooldowns[3];
        }
        TravelerNetwork.sendGrandmasterAttack(traveler, reduced);
    }

    private void tickRegeneration() {
        if (traveler.getProgression().isWarrior(9) && traveler.isAlive()) {
            if (++indomitableRegenerationTicks >= INDOMITABLE_REGENERATION_INTERVAL) {
                indomitableRegenerationTicks = 0;
                traveler.heal(1.0F);
            }
            return;
        }
        if (!traveler.getProgression().isWarrior(2) || !traveler.isAlive()
                || lastDamageTick == traveler.level().getGameTime()) {
            return;
        }
        if (quietTicks < QUIET_TICKS) {
            quietTicks++;
            regenerationTicks = 0;
            return;
        }
        if (++regenerationTicks >= REGENERATION_INTERVAL) {
            regenerationTicks = 0;
            if (traveler.getHealth() < traveler.getMaxHealth()) {
                traveler.heal(1.0F);
            }
        }
    }

    public void disableShield() {
        shieldCooldownTicks = 100;
    }

    public int getShieldCooldownTicks() {
        return shieldCooldownTicks;
    }

    public int getWhirlwindCooldownTicks() {
        return whirlwindCooldownTicks;
    }

    public int getBrutalStrikeCooldownTicks() {
        return brutalStrikeCooldownTicks;
    }

    public int getArmorBreakCooldownTicks() {
        return armorBreakCooldownTicks;
    }

    public int getWarStompCooldownTicks() {
        return warStompCooldownTicks;
    }

    public int getEarthshatterCooldownTicks() {
        return earthshatterCooldownTicks;
    }

    public int getAttackChainCount() {
        return attackChainCount;
    }

    public int getGrandmasterCooldownTicks() {
        return grandmasterCooldownTicks;
    }

    public int getGrandmasterTicks() {
        return grandmasterTicks;
    }

    public int getIndomitableTicks() {
        return indomitableTicks;
    }

    public boolean isIndomitableUsed() {
        return indomitableUsed;
    }
}
