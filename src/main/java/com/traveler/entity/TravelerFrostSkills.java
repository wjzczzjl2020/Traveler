package com.traveler.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/** Server-authoritative Frost Mage active skills: Ice Cone, Tomb, Ice Lance, Blizzard, Ice Spikes and Glacier Shatter. */
public final class TravelerFrostSkills {
    private static final int NONE = 0, CONE = 1, TOMB = 2, SELF_TOMB = 3, LANCE = 4, BLIZZARD = 5, SPIKES = 6,
            GLACIER = 7;
    private static final int CONE_RELEASE = 8, CONE_ACTION = 18, CONE_STATE = 28;
    private static final int TOMB_RELEASE = 12, TOMB_ACTION = 20, TOMB_BREAK = 5;
    private static final int SELF_ACTION = 35, SELF_DURATION = 30, SELF_BREAK = 5;
    private static final int LANCE_RELEASE = 9, LANCE_ACTION = 16, FOCUS_TOMB_BONUS = 10;
    private static final int BLIZZARD_RELEASE = 24, BLIZZARD_ACTION = 32, BLIZZARD_DURATION = 120;
    private static final int BLIZZARD_FADE = 8, BLIZZARD_ROUNDS = 6, BLIZZARD_INTERVAL = 20;
    private static final int SPIKES_RELEASE = 14, SPIKES_ACTION = 22, SPIKES_STATE = 34;
    private static final int GLACIER_RELEASE = 30, GLACIER_ACTION = 36, GLACIER_FADE_END = 125, GLACIER_STATE = 126;
    private static final int ECHO_DURATION = 160, CONDUCTION_CHANCE = 30;
    private static final double LANCE_SPEED = 1.85, LANCE_RANGE = 20.0;
    private static final float CONE_RANGE = 10.0F;
    private static final double CONE_HALF_COS = Math.cos(Math.toRadians(50.0));
    private static final float TOMB_RADIUS = 5.0F;
    private static final double BLIZZARD_RADIUS = 7.0, SPIKES_RADIUS = 4.0, GLACIER_RADIUS = 10.0;
    private static final int CONE_MANA = 15, TOMB_MANA = 25, LANCE_MANA = 20, BLIZZARD_MANA = 60, SPIKES_MANA = 25,
            GLACIER_MANA = 90;
    private static final Vec3 Y = new Vec3(0.0, 1.0, 0.0);

    private final TravelerEntity caster;
    private int kind;
    private long start = -1, release, actionEnd, stateEnd, end;
    private int targetId = -1;
    private boolean released, selfTomb, selfBurst, focusUsed;
    private Vec3 aim = Vec3.ZERO;
    private Vec3 center = Vec3.ZERO;
    private double roof;
    private List<Vec3> ends = List.of();
    private long impactTick = -1, lanceTick;
    private boolean lanceLost, lanceDamaged;
    private int lanceRemaining;
    private double lanceTraveled;
    private Vec3 lancePosition = Vec3.ZERO, lanceDirection = Vec3.ZERO;

    private boolean blizzardActive;
    private long blizzardCastStart, blizzardStart, blizzardEnd, blizzardFadeEnd, blizzardNext;
    private int blizzardRounds;
    private Vec3 blizzardCenter = Vec3.ZERO;
    private double blizzardRoof;
    private long blizzardGroupTick = -1;
    private int blizzardGroupTarget = -1;
    private int blizzardGroupCount;
    private long echoUntil;
    private boolean echoUsed, conductionUsed;
    private boolean syncedDomain, auraSynced;
    private long syncedEchoUntil;

    TravelerFrostSkills(TravelerEntity caster) {
        this.caster = caster;
    }

    boolean casting() {
        return kind != NONE && start >= 0 && !caster.level().isClientSide
                && caster.level().getGameTime() < actionEnd;
    }

    boolean isSelfTombbing() {
        if (kind != SELF_TOMB || !selfTomb || selfBurst || start < 0 || caster.level().isClientSide) {
            return false;
        }
        return caster.level().getGameTime() < release + SELF_DURATION;
    }

    boolean tryStartSelfTomb(List<LivingEntity> threats) {
        if (caster.isPassenger()) {
            return false;
        }
        boolean low = caster.getHealth() < caster.getMaxHealth() * 0.45F && !threats.isEmpty();
        if (!low && threats.size() < 3) {
            return false;
        }
        if (!ready(4, TOMB_MANA, caster.mana().frostTombCooldown(), null)) {
            return false;
        }
        return begin(SELF_TOMB, null, -1, Vec3.ZERO);
    }

    boolean tryStartGlacier(LivingEntity target) {
        if (target == null || !caster.getProgression().isFrostMage(16)
                || caster.mana().current() < GLACIER_MANA + 25
                || caster.mana().ultimateCooldown() > 0 || !glacierWanted(target)) {
            return false;
        }
        if (!ready(16, GLACIER_MANA, caster.mana().glacierCooldown(), target)) {
            return false;
        }
        return begin(GLACIER, target, target.getId(), directionTo(target));
    }

    boolean tryStartBlizzard(LivingEntity target) {
        if (target == null || !caster.getProgression().isFrostMage(10) || caster.mana().current() < BLIZZARD_MANA + 25
                || !(blizzardTargets(target) >= 3 || TravelerExperience.isBoss(target))
                || caster.mana().ultimateCooldown() > 0) {
            return false;
        }
        if (!ready(10, BLIZZARD_MANA, caster.mana().blizzardCooldown(), target)) {
            return false;
        }
        return begin(BLIZZARD, target, target.getId(), directionTo(target));
    }

    /** Counts legal enemies clustered inside the Blizzard radius around the target, including the target. */
    private int blizzardTargets(LivingEntity target) {
        if (target == null || caster.level().isClientSide) {
            return 0;
        }
        long now = caster.level().getGameTime();
        if (blizzardGroupTick == now && blizzardGroupTarget == target.getId()) {
            return blizzardGroupCount;
        }
        int count = 0;
        for (LivingEntity enemy : caster.level().getEntitiesOfClass(LivingEntity.class,
                target.getBoundingBox().inflate(BLIZZARD_RADIUS),
                candidate -> candidate == target || candidate != caster
                        && caster.getCombat().canAffectWithSkill(candidate)
                        && caster.getMovement().hasLoadedLineOfSight(candidate))) {
            double dx = enemy.getX() - target.getX();
            double dz = enemy.getZ() - target.getZ();
            if (dx * dx + dz * dz <= BLIZZARD_RADIUS * BLIZZARD_RADIUS) {
                count++;
            }
        }
        blizzardGroupTick = now;
        blizzardGroupTarget = target.getId();
        blizzardGroupCount = count;
        return count;
    }

    /** Glacier Shatter is a finisher: a boss, or a dense group with at least two targets carrying three or more layers. */
    private boolean glacierWanted(LivingEntity target) {
        if (target == null || !caster.getProgression().isFrostMage(16)) {
            return false;
        }
        if (TravelerExperience.isBoss(target)) {
            return true;
        }
        int group = 0;
        int layered = 0;
        for (LivingEntity enemy : caster.level().getEntitiesOfClass(LivingEntity.class,
                target.getBoundingBox().inflate(GLACIER_RADIUS),
                candidate -> candidate == target || candidate != caster
                        && caster.getCombat().canAffectWithSkill(candidate)
                        && caster.getMovement().hasLoadedLineOfSight(candidate))) {
            double dx = enemy.getX() - target.getX();
            double dz = enemy.getZ() - target.getZ();
            if (dx * dx + dz * dz > GLACIER_RADIUS * GLACIER_RADIUS) {
                continue;
            }
            group++;
            if (TravelerFrost.layers(caster, enemy) >= 3) {
                layered++;
            }
        }
        return group >= 3 && layered >= 2;
    }

    /** Holds mana for an available ultimate instead of spending it on routine skills. */
    private boolean reservedForUltimate(int cost) {
        LivingEntity target = caster.getTarget();
        if (target == null || caster.mana().ultimateCooldown() > 0) {
            return false;
        }
        int reserve = 0;
        if (caster.getProgression().isFrostMage(16) && caster.mana().glacierCooldown() == 0
                && glacierWanted(target)) {
            reserve = GLACIER_MANA + 25;
        } else if (caster.getProgression().isFrostMage(10) && caster.mana().blizzardCooldown() == 0
                && (blizzardTargets(target) >= 3 || TravelerExperience.isBoss(target))) {
            reserve = BLIZZARD_MANA + 25;
        }
        return reserve > 0 && caster.mana().current() < cost + reserve;
    }

    boolean tryStartSpikes(List<LivingEntity> threats, LivingEntity target) {
        if (target == null || !caster.getProgression().isFrostMage(12)
                || TravelerFrost.isChilling(caster, target)) {
            return false;
        }
        if (threats.size() < 2) {
            return false;
        }
        if (!ready(12, SPIKES_MANA, caster.mana().iceSpikesCooldown(), target)) {
            return false;
        }
        return begin(SPIKES, target, target.getId(), directionTo(target));
    }

    boolean tryStartTomb(LivingEntity target) {
        if (target == null || TravelerExperience.isBoss(target) || TravelerFrost.isChilling(caster, target)
                || TravelerFrost.isFrozen(caster, target) || reservedForUltimate(TOMB_MANA)) {
            return false;
        }
        if (!ready(4, TOMB_MANA, caster.mana().frostTombCooldown(), target)) {
            return false;
        }
        return begin(TOMB, target, target.getId(), directionTo(target));
    }

    boolean tryStartIceCone(LivingEntity target) {
        if (target == null || caster.mana().current() < CONE_MANA + 25 || reservedForUltimate(CONE_MANA)
                || TravelerFrost.isChilling(caster, target) || TravelerFrost.isFrozen(caster, target)) {
            return false;
        }
        if (!ready(1, CONE_MANA, caster.mana().iceConeCooldown(), target)) {
            return false;
        }
        return begin(CONE, target, target.getId(), directionTo(target));
    }

    boolean tryStartLance(LivingEntity target) {
        if (target == null || TravelerFrost.isChilling(caster, target)
                || caster.mana().current() < LANCE_MANA + 25 || reservedForUltimate(LANCE_MANA)) {
            return false;
        }
        int layers = TravelerFrost.layers(caster, target);
        boolean frozen = TravelerFrost.isFrozen(caster, target);
        int remaining = TravelerFrost.frozenRemaining(caster, target);
        boolean low = target.getHealth() < target.getMaxHealth() * 0.35F;
        if (layers < 4 && !low) {
            return false;
        }
        if (frozen && remaining > 10 && !low) {
            return false;
        }
        if (!ready(7, LANCE_MANA, caster.mana().iceLanceCooldown(), target)) {
            return false;
        }
        return begin(LANCE, target, target.getId(), directionTo(target));
    }

    private boolean ready(int requiredLevel, int cost, int cooldown, LivingEntity target) {
        if (caster.level().isClientSide || !caster.isAlive() || caster.isRemoved() || !caster.isRecruited()
                || !caster.getProgression().isFrostMage(requiredLevel) || caster.isSleeping() || caster.isNoAi()
                || caster.isLeashed() || TravelerStun.isStunned(caster) || TravelerRoster.isStaleDeployment(caster)
                || caster.isPassenger() && !TravelerMounts.isRiding(caster) || caster.isSkillCasting()
                || cooldown > 0 || caster.mana().current() < cost) {
            return false;
        }
        if (target != null && (!target.isAlive() || target.level() != caster.level()
                || !caster.getCombat().isLegalTarget(target) || !caster.getMovement().isWithinCombatBoundary(target)
                || caster.distanceToSqr(target) > 400.0 || !caster.hasLineOfSight(target)
                || !caster.getMovement().hasLoadedLineOfSight(target))) {
            return false;
        }
        return true;
    }

    private Vec3 directionTo(LivingEntity target) {
        Vec3 offset = target.position().subtract(caster.position()).multiply(1.0, 0.0, 1.0);
        if (offset.lengthSqr() < 1.0E-6) {
            Vec3 look = caster.getLookAngle().multiply(1.0, 0.0, 1.0);
            offset = look.lengthSqr() < 1.0E-6 ? new Vec3(0.0, 0.0, 1.0) : look;
        }
        return offset.normalize();
    }

    private Vec3 groundPoint(ServerLevel level, LivingEntity target) {
        Vec3 point = target.position();
        Vec3 floor = level.clip(new ClipContext(point.add(0.0, 0.12, 0.0), point.add(0.0, -6.0, 0.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster)).getLocation();
        return (floor.y < point.y - 5.99 ? point : floor).add(0.0, 0.044, 0.0);
    }

    private double roofHeight(ServerLevel level, Vec3 ground) {
        Vec3 hit = level.clip(new ClipContext(ground, ground.add(0.0, 5.6, 0.0),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster)).getLocation();
        return Math.max(0.45, hit.y - ground.y - 0.25);
    }

    private boolean begin(int mode, LivingEntity target, int targetEntity, Vec3 direction) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return false;
        }
        long now = level.getGameTime();
        int cost = mode == CONE ? CONE_MANA : mode == LANCE ? LANCE_MANA : mode == BLIZZARD ? BLIZZARD_MANA
                : mode == SPIKES ? SPIKES_MANA : mode == GLACIER ? GLACIER_MANA : TOMB_MANA;
        if (!caster.mana().trySpend(cost)) {
            return false;
        }
        focusUsed = mode != SELF_TOMB && mode != BLIZZARD && mode != GLACIER && TravelerFrostFocus.consume(caster);
        boolean echoActive = mode != BLIZZARD && mode != GLACIER && caster.getProgression().isFrostMage(15)
                && echoUntil > now;
        echoUsed = false;
        conductionUsed = false;
        if (mode == CONE) {
            caster.mana().startIceCone(echoActive
                    ? FrostMageAbility.ICE_CONE.cooldownSeconds() * 10
                    : FrostMageAbility.ICE_CONE.cooldownSeconds() * 20);
            echoUsed = echoActive;
            if (echoActive) {
                echoUntil = 0;
            }
            release = now + CONE_RELEASE;
            actionEnd = now + CONE_ACTION;
            stateEnd = now + CONE_STATE;
            end = stateEnd;
        } else if (mode == LANCE) {
            caster.mana().startIceLance();
            echoUsed = echoActive;
            if (echoActive) {
                echoUntil = 0;
            }
            release = now + LANCE_RELEASE;
            actionEnd = now + LANCE_ACTION;
            stateEnd = now + LANCE_RELEASE + 12 + TOMB_BREAK;
            end = stateEnd;
        } else if (mode == BLIZZARD) {
            caster.mana().startBlizzard();
            release = now + BLIZZARD_RELEASE;
            actionEnd = now + BLIZZARD_ACTION;
            stateEnd = now + BLIZZARD_ACTION;
            end = stateEnd;
        } else if (mode == SPIKES) {
            caster.mana().startIceSpikes();
            echoUsed = echoActive;
            if (echoActive) {
                echoUntil = 0;
            }
            release = now + SPIKES_RELEASE;
            actionEnd = now + SPIKES_ACTION;
            stateEnd = now + SPIKES_STATE;
            end = stateEnd;
        } else if (mode == GLACIER) {
            caster.mana().startGlacier();
            release = now + GLACIER_RELEASE;
            actionEnd = now + GLACIER_ACTION;
            stateEnd = now + GLACIER_STATE;
            end = now + GLACIER_FADE_END;
        } else {
            caster.mana().startFrostTomb();
            int freeze = TravelerFrost.TOMB_FREEZE_TICKS + (focusUsed ? FOCUS_TOMB_BONUS : 0);
            release = now + TOMB_RELEASE;
            actionEnd = mode == SELF_TOMB ? now + TOMB_RELEASE + SELF_DURATION : now + TOMB_ACTION;
            stateEnd = mode == SELF_TOMB ? now + TOMB_RELEASE + SELF_DURATION + SELF_BREAK
                    : now + TOMB_RELEASE + freeze + TOMB_BREAK;
            end = mode == SELF_TOMB ? now + TOMB_RELEASE + SELF_DURATION : now + TOMB_RELEASE + freeze;
        }
        kind = mode;
        start = now;
        released = false;
        selfTomb = false;
        selfBurst = false;
        targetId = targetEntity;
        aim = direction;
        ends = List.of();
        roof = 0.0;
        center = target != null ? target.position() : caster.position();
        impactTick = -1;
        lanceLost = lanceDamaged = false;
        lanceTick = now;
        lanceRemaining = 0;
        lanceTraveled = 0;
        lancePosition = lanceDirection = Vec3.ZERO;
        if (target != null) {
            face(target);
        } else {
            faceDirection(direction);
        }
        if (mode == BLIZZARD) {
            center = groundPoint(level, target);
            roof = roofHeight(level, center);
            blizzardCastStart = now;
            blizzardStart = now + BLIZZARD_RELEASE;
            blizzardEnd = blizzardStart + BLIZZARD_DURATION;
            blizzardFadeEnd = blizzardEnd + BLIZZARD_FADE;
            blizzardNext = blizzardStart;
            blizzardRounds = 0;
            blizzardCenter = center;
            blizzardRoof = roof;
            syncBlizzard();
        } else if (mode == SPIKES || mode == GLACIER) {
            center = groundPoint(level, target);
        }
        if (mode == CONE || mode == LANCE) {
            updateHand(now, target, mode == LANCE);
        }
        sync(now);
        syncAura();
        return true;
    }

    private void face(LivingEntity target) {
        Vec3 aimPoint = target.getBoundingBox().getCenter().subtract(caster.getEyePosition());
        if (aimPoint.lengthSqr() < 1.0E-6) {
            return;
        }
        float yaw = (float) (Mth.atan2(aimPoint.z, aimPoint.x) * Mth.RAD_TO_DEG) - 90.0F;
        caster.setYRot(yaw);
        caster.setYHeadRot(yaw);
        caster.yBodyRot = yaw;
        caster.yBodyRotO = yaw;
        caster.setXRot((float) -(Mth.atan2(aimPoint.y, aimPoint.horizontalDistance()) * Mth.RAD_TO_DEG));
        caster.getLookControl().setLookAt(target, 360.0F, 360.0F);
    }

    private void faceDirection(Vec3 direction) {
        float yaw = (float) (Mth.atan2(direction.z, direction.x) * Mth.RAD_TO_DEG) - 90.0F;
        caster.setYRot(yaw);
        caster.setYHeadRot(yaw);
        caster.yBodyRot = yaw;
        caster.yBodyRotO = yaw;
        caster.setXRot(0.0F);
    }

    private void updateHand(long now, LivingEntity target, boolean spear) {
        double side = caster.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
        Vec3 pos = caster.position().add(0.0, caster.getBbHeight() * 0.74, 0.0);
        Vec3 aimPoint = target != null ? target.position().add(0.0, target.getBbHeight() * 0.55, 0.0)
                : pos.add(caster.getLookAngle().scale(4.0));
        Vec3 dir = aimPoint.subtract(pos);
        if (dir.lengthSqr() < 1.0E-6) {
            dir = caster.getLookAngle();
        }
        dir = dir.normalize();
        Vec3 look = Vec3.directionFromRotation(0.0F, caster.getYRot());
        Vec3 right = look.cross(Y);
        if (right.lengthSqr() < 1.0E-6) {
            right = new Vec3(1.0, 0.0, 0.0);
        }
        right = right.normalize();
        Vec3 hand = pos.add(dir.scale(0.64));
        if (spear) {
            double t = Math.max(0.0, Math.min(LANCE_RELEASE, now - start));
            double swing = ease((Math.min(t, 9.0) - 8.0) / 1.6);
            double angle = -3.95 + 0.36 * ease((t - 4.0) / 4.0) + 2.04 * swing;
            hand = pos.add(right.scale(side * (0.37 - 0.1 * swing)))
                    .add(look.scale(-0.61 * Math.sin(angle) - 0.08 + 0.17 * swing))
                    .add(0.0, 0.04 - 0.61 * Math.cos(angle), 0.0);
            dir = aimPoint.subtract(hand).normalize();
        }
        center = hand;
        aim = dir;
    }

    void tick() {
        if (!(caster.level() instanceof ServerLevel level)) {
            return;
        }
        long now = level.getGameTime();
        if (!caster.isAlive() || caster.isRemoved() || !caster.isRecruited()
                || !caster.getProgression().isFrostMage() || TravelerRoster.isStaleDeployment(caster)) {
            clear();
            return;
        }
        TravelerFrost.tickDomain(caster);
        syncAura();
        tickBlizzard(level, now);
        if (kind == NONE || start < 0) {
            return;
        }
        if (!released) {
            if (caster.isSleeping() || caster.isNoAi() || caster.isLeashed() || TravelerStun.isStunned(caster)) {
                clearAction();
                return;
            }
            if (now >= release) {
                released = true;
                if (kind == CONE) {
                    releaseCone(level, now);
                } else if (kind == TOMB) {
                    releaseTomb(level, now);
                } else if (kind == LANCE) {
                    releaseLance(level, now);
                } else if (kind == BLIZZARD) {
                    releaseBlizzard(level, now);
                } else if (kind == SPIKES) {
                    releaseSpikes(level, now);
                } else if (kind == GLACIER) {
                    releaseGlacier(level, now);
                } else {
                    releaseSelfTomb(now);
                }
            }
            return;
        }
        if (kind == LANCE) {
            if (impactTick < 0) {
                advanceLance(level, now);
            }
        } else if (kind == SELF_TOMB) {
            if (selfTomb && !selfBurst && now >= release + SELF_DURATION) {
                selfBurst = true;
                burstSelf(level, now);
                sync(now);
            }
        }
        if (now >= actionEnd && caster.frostSkillState().getBoolean("Casting")) {
            sync(now);
        }
        if (now >= stateEnd) {
            clearAction();
        }
    }

    private void tickBlizzard(ServerLevel level, long now) {
        if (!blizzardActive) {
            return;
        }
        if (now >= blizzardFadeEnd) {
            clearBlizzard();
            return;
        }
        if (blizzardRounds < BLIZZARD_ROUNDS && now >= blizzardNext) {
            settleBlizzard(level);
            blizzardRounds++;
            blizzardNext += BLIZZARD_INTERVAL;
            syncBlizzard();
        }
    }

    private void settleBlizzard(ServerLevel level) {
        float power = caster.mana().spellPower();
        Vec3 centerPoint = blizzardCenter;
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(centerPoint.add(-BLIZZARD_RADIUS, -4.0, -BLIZZARD_RADIUS),
                        centerPoint.add(BLIZZARD_RADIUS, 6.0, BLIZZARD_RADIUS)),
                candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            double dx = enemy.getX() - centerPoint.x;
            double dz = enemy.getZ() - centerPoint.z;
            if (dx * dx + dz * dz > BLIZZARD_RADIUS * BLIZZARD_RADIUS) {
                continue;
            }
            if (!level.isPositionEntityTicking(BlockPos.containing(enemy.position()))
                    || !level.isPositionEntityTicking(BlockPos.containing(centerPoint))
                    || !caster.getMovement().hasLoadedLineOfSight(enemy)
                    || blizzardBlocked(level, enemy)) {
                continue;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, power * 0.55F)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (enemy.isAlive()) {
                TravelerFrost.apply(caster, enemy, 1);
                TravelerFrost.rollFrostCore(caster, enemy);
            }
        }
    }

    private boolean blizzardBlocked(ServerLevel level, LivingEntity enemy) {
        Vec3 from = blizzardCenter.add(0.0, 1.0, 0.0);
        Vec3 to = enemy.getBoundingBox().getCenter();
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        return hit.getType() != HitResult.Type.MISS && hit.getLocation().distanceToSqr(to) > 0.36;
    }

    private void releaseBlizzard(ServerLevel level, long now) {
        blizzardActive = true;
        blizzardStart = now;
        blizzardEnd = now + BLIZZARD_DURATION;
        blizzardFadeEnd = blizzardEnd + BLIZZARD_FADE;
        blizzardNext = now;
        blizzardRounds = 0;
        blizzardCenter = center;
        blizzardRoof = roof;
        tickBlizzard(level, now);
        syncBlizzard();
    }

    private void releaseCone(ServerLevel level, long now) {
        LivingEntity target = level.getEntity(targetId) instanceof LivingEntity living && living.isAlive()
                ? living : null;
        if (target != null) {
            face(target);
        }
        updateHand(now, target, false);
        Vec3 origin = center;
        int count = focusUsed ? 9 : 7;
        int half = count / 2;
        double step = 50.0 / half;
        List<Vec3> points = new ArrayList<>();
        for (int i = -half; i <= half; i++) {
            Vec3 dir = aim.yRot((float) Math.toRadians(i * step));
            points.add(coneEnd(level, origin, origin.add(dir.scale(CONE_RANGE))));
        }
        ends = points;
        float power = caster.mana().spellPower();
        float damage = power * 0.8F;
        if (caster.getProgression().isFrostMage(4)) {
            damage += power * 0.1F;
        }
        Vec3 horizontalAim = new Vec3(aim.x, 0.0, aim.z);
        if (horizontalAim.lengthSqr() < 1.0E-6) {
            horizontalAim = caster.getLookAngle().multiply(1.0, 0.0, 1.0);
        }
        horizontalAim = horizontalAim.normalize();
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                caster.getBoundingBox().inflate(CONE_RANGE + 1.0),
                candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            Vec3 offset = enemy.getBoundingBox().getCenter().subtract(origin);
            double limit = CONE_RANGE + enemy.getBbWidth() * 0.5;
            if (offset.lengthSqr() > limit * limit) {
                continue;
            }
            Vec3 horizontal = offset.multiply(1.0, 0.0, 1.0);
            if (horizontal.lengthSqr() < 1.0E-6 || horizontalAim.dot(horizontal.normalize()) < CONE_HALF_COS) {
                continue;
            }
            if (!caster.hasLineOfSight(enemy) || !caster.getMovement().hasLoadedLineOfSight(enemy)) {
                continue;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, damage)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (enemy.isAlive()) {
                TravelerFrost.apply(caster, enemy, 2);
                TravelerFrost.rollFrostCore(caster, enemy);
            }
        }
        sync(now);
    }

    private void releaseTomb(ServerLevel level, long now) {
        if (!(level.getEntity(targetId) instanceof LivingEntity centerTarget) || !centerTarget.isAlive()
                || !caster.getCombat().isLegalTarget(centerTarget)
                || !caster.getMovement().isWithinCombatBoundary(centerTarget)
                || caster.distanceToSqr(centerTarget) > 400.0 || !caster.hasLineOfSight(centerTarget)
                || !caster.getMovement().hasLoadedLineOfSight(centerTarget)) {
            clearAction();
            return;
        }
        center = centerTarget.position();
        float power = caster.mana().spellPower();
        int freeze = TravelerFrost.TOMB_FREEZE_TICKS + (focusUsed ? FOCUS_TOMB_BONUS : 0);
        if (TravelerFrostDamage.hurt(caster, centerTarget, power * 1.2F)) {
            caster.mana().recordCombat(centerTarget);
            caster.getCombat().recordSuccessfulAttack(centerTarget);
            caster.getSkills().recordEffectiveDamage();
            if (centerTarget.isAlive()) {
                TravelerFrost.tombMark(caster, centerTarget, freeze);
                TravelerFrost.rollFrostCore(caster, centerTarget);
            }
        }
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                centerTarget.getBoundingBox().inflate(TOMB_RADIUS),
                candidate -> candidate != centerTarget && candidate != caster
                        && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            if (enemy.distanceToSqr(centerTarget) > TOMB_RADIUS * TOMB_RADIUS
                    || !caster.hasLineOfSight(enemy) || !caster.getMovement().hasLoadedLineOfSight(enemy)) {
                continue;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, power * 0.8F)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (enemy.isAlive()) {
                TravelerFrost.apply(caster, enemy, 2);
                TravelerFrost.rollFrostCore(caster, enemy);
            }
        }
        sync(now);
    }

    private void releaseSelfTomb(long now) {
        selfTomb = true;
        center = caster.position();
        caster.heal(caster.getMaxHealth() * 0.2F);
        sync(now);
    }

    private void releaseLance(ServerLevel level, long now) {
        if (!(level.getEntity(targetId) instanceof LivingEntity target) || !target.isAlive()
                || !caster.getCombat().isLegalTarget(target)
                || !caster.getMovement().isWithinCombatBoundary(target)
                || caster.distanceToSqr(target) > 400.0 || !caster.hasLineOfSight(target)
                || !caster.getMovement().hasLoadedLineOfSight(target)) {
            clearAction();
            return;
        }
        face(target);
        updateHand(now, target, true);
        lancePosition = center;
        lanceDirection = aim;
        double dist = target.getBoundingBox().getCenter().distanceTo(lancePosition);
        lanceRemaining = Math.max(2, Mth.ceil(dist / LANCE_SPEED));
        lanceTraveled = 0.0;
        lanceTick = now;
        sync(now);
    }

    private void advanceLance(ServerLevel level, long now) {
        if (now <= lanceTick) {
            return;
        }
        lanceTick = now;
        LivingEntity target = level.getEntity(targetId) instanceof LivingEntity living ? living : null;
        if (target == null || !target.isAlive() || target.level() != caster.level()
                || !caster.getCombat().isLegalTarget(target)
                || !caster.getMovement().isWithinCombatBoundary(target)
                || caster.distanceToSqr(target) > 400.0) {
            finishLance(now, true, false);
            return;
        }
        Vec3 from = lancePosition;
        Vec3 next = from.add(lanceDirection.scale(LANCE_SPEED));
        BlockPos block = BlockPos.containing(next);
        if (level.isOutsideBuildHeight(block) || !level.getWorldBorder().isWithinBounds(block)
                || !level.isPositionEntityTicking(block) || !caster.getMovement().isWithinCombatBoundary(next)) {
            lancePosition = next;
            finishLance(now, true, false);
            return;
        }
        var wall = level.clip(new ClipContext(from, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        if (wall.getType() != HitResult.Type.MISS) {
            lancePosition = wall.getLocation();
            finishLance(now, true, false);
            return;
        }
        var hit = target.getBoundingBox().inflate(0.35).clip(from, next);
        if (hit.isPresent()) {
            lancePosition = hit.get();
            boolean damaged = hitLance(target);
            finishLance(now, !damaged, damaged);
            return;
        }
        if (lanceTraveled + LANCE_SPEED > LANCE_RANGE) {
            lancePosition = from.add(lanceDirection.scale(Math.max(0.0, LANCE_RANGE - lanceTraveled)));
            finishLance(now, true, false);
            return;
        }
        lancePosition = next;
        lanceTraveled += LANCE_SPEED;
        lanceRemaining = Math.max(0, lanceRemaining - 1);
        sync(now);
    }

    private boolean hitLance(LivingEntity target) {
        int layers = Math.min(TravelerFrost.MAX_LAYERS, TravelerFrost.layers(caster, target));
        float power = caster.mana().spellPower();
        float damage = power + layers * power * 0.35F;
        if (caster.getProgression().isFrostMage(11) && layers >= 5) {
            damage *= 1.15F;
        }
        if (!TravelerFrostDamage.hurt(caster, target, damage)) {
            return false;
        }
        caster.mana().recordCombat(target);
        caster.getCombat().recordSuccessfulAttack(target);
        caster.getSkills().recordEffectiveDamage();
        shatterTarget(target);
        if (focusUsed) {
            var nearby = caster.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.0),
                    enemy -> enemy != target && enemy != caster && !(enemy instanceof TravelerEntity)
                            && caster.getCombat().isLegalTarget(enemy)
                            && caster.getMovement().isWithinCombatBoundary(enemy)
                            && enemy.distanceToSqr(target) <= 4.0
                            && caster.hasLineOfSight(enemy) && caster.getMovement().hasLoadedLineOfSight(enemy));
            nearby.sort(Comparator.comparingDouble(enemy -> enemy.distanceToSqr(target)));
            for (LivingEntity enemy : nearby) {
                if (TravelerFrostDamage.hurt(caster, enemy, power * 0.20F)) {
                    caster.mana().recordCombat(enemy);
                    caster.getCombat().recordSuccessfulAttack(enemy);
                    caster.getSkills().recordEffectiveDamage();
                }
            }
        }
        return true;
    }

    private void finishLance(long now, boolean lost, boolean damaged) {
        impactTick = now;
        lanceLost = lost;
        lanceDamaged = damaged;
        stateEnd = Math.max(actionEnd, now + TOMB_BREAK);
        end = stateEnd;
        sync(now);
    }

    private void releaseSpikes(ServerLevel level, long now) {
        float power = caster.mana().spellPower();
        int slowTicks = 40 + (focusUsed ? 20 : 0);
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(center.add(-SPIKES_RADIUS, -3.0, -SPIKES_RADIUS),
                        center.add(SPIKES_RADIUS, 4.0, SPIKES_RADIUS)),
                candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            double dx = enemy.getX() - center.x;
            double dz = enemy.getZ() - center.z;
            if (dx * dx + dz * dz > SPIKES_RADIUS * SPIKES_RADIUS) {
                continue;
            }
            if (!level.isPositionEntityTicking(BlockPos.containing(enemy.position()))
                    || !level.isPositionEntityTicking(BlockPos.containing(center))
                    || !caster.getMovement().hasLoadedLineOfSight(enemy)
                    || !caster.hasLineOfSight(enemy)) {
                continue;
            }
            int layers = Math.min(TravelerFrost.MAX_LAYERS, TravelerFrost.layers(caster, enemy));
            float damage = power + layers * power * 0.20F;
            if (caster.getProgression().isFrostMage(11) && layers >= 5) {
                damage *= 1.15F;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, damage)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            boolean wasFrozen = TravelerFrost.isFrozen(caster, enemy);
            if (layers > 0 || wasFrozen) {
                shatterTarget(enemy);
            }
            if (!wasFrozen && enemy.isAlive()) {
                TravelerFrost.applySpikeSlow(enemy, now + slowTicks);
            }
        }
        sync(now);
    }

    private void releaseGlacier(ServerLevel level, long now) {
        float power = caster.mana().spellPower();
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(center.add(-GLACIER_RADIUS, -6.0, -GLACIER_RADIUS),
                        center.add(GLACIER_RADIUS, 6.0, GLACIER_RADIUS)),
                candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            double dx = enemy.getX() - center.x;
            double dz = enemy.getZ() - center.z;
            if (dx * dx + dz * dz > GLACIER_RADIUS * GLACIER_RADIUS) {
                continue;
            }
            if (!level.isPositionEntityTicking(BlockPos.containing(enemy.position()))
                    || !level.isPositionEntityTicking(BlockPos.containing(center))
                    || !caster.getMovement().hasLoadedLineOfSight(enemy)
                    || !caster.hasLineOfSight(enemy)) {
                continue;
            }
            int layers = Math.min(TravelerFrost.MAX_LAYERS, TravelerFrost.layers(caster, enemy));
            boolean frozen = TravelerFrost.isFrozen(caster, enemy);
            float damage = power * (1.2F + 0.35F * layers);
            if (caster.getProgression().isFrostMage(11) && layers >= 5) {
                damage *= 1.15F;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, damage)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (layers > 0 || frozen) {
                shatterTarget(enemy);
            }
        }
        sync(now);
    }

    /** Shared shatter entry for Ice Lance, Ice Spikes and Glacier Shatter: handles Echo and Freeze Conduction. */
    private void shatterTarget(LivingEntity target) {
        TravelerFrost.Shatter result = TravelerFrost.shatter(caster, target);
        if (result.layers() <= 0 && !result.unfroze()) {
            return;
        }
        long now = caster.level().getGameTime();
        if (caster.getProgression().isFrostMage(15) && result.layers() >= 5 && echoUntil <= now) {
            echoUntil = now + ECHO_DURATION;
        }
        if (caster.getProgression().isFrostMage(13) && !conductionUsed
                && caster.getRandom().nextInt(100) < CONDUCTION_CHANCE) {
            conductionUsed = conductFrost(target);
        }
    }

    /** Freeze Conduction: passes one frost layer to the nearest eligible enemy within three blocks. */
    private boolean conductFrost(LivingEntity from) {
        var nearby = caster.level().getEntitiesOfClass(LivingEntity.class, from.getBoundingBox().inflate(3.0),
                enemy -> enemy != from && enemy != caster && !(enemy instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(enemy)
                        && caster.getMovement().isWithinCombatBoundary(enemy)
                        && enemy.distanceToSqr(from) <= 9.0
                        && TravelerFrost.layers(caster, enemy) < TravelerFrost.MAX_LAYERS
                        && !TravelerFrost.isChilling(caster, enemy)
                        && caster.getMovement().hasLoadedLineOfSight(enemy));
        nearby.sort(Comparator.comparingDouble(enemy -> enemy.distanceToSqr(from)));
        if (nearby.isEmpty()) {
            return false;
        }
        return TravelerFrost.apply(caster, nearby.get(0), 1) > 0;
    }

    private void syncAura() {
        if (caster.level().isClientSide) {
            return;
        }
        boolean domain = caster.getProgression().isFrostMage(14) && caster.isAlive() && !caster.isRemoved()
                && caster.isRecruited();
        long now = caster.level().getGameTime();
        long echo = echoUntil > now ? echoUntil : 0;
        if (auraSynced && syncedDomain == domain && syncedEchoUntil == echo) {
            return;
        }
        auraSynced = true;
        syncedDomain = domain;
        syncedEchoUntil = echo;
        CompoundTag tag = new CompoundTag();
        if (domain) {
            tag.putBoolean("Domain", true);
        }
        if (echo > 0) {
            tag.putLong("EchoUntil", echo);
        }
        caster.syncFrostAura(tag);
    }

    private void burstSelf(ServerLevel level, long now) {
        float power = caster.mana().spellPower();
        for (LivingEntity enemy : level.getEntitiesOfClass(LivingEntity.class,
                caster.getBoundingBox().inflate(TOMB_RADIUS),
                candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(candidate)
                        && caster.getMovement().isWithinCombatBoundary(candidate))) {
            if (enemy.distanceToSqr(caster) > TOMB_RADIUS * TOMB_RADIUS
                    || !caster.hasLineOfSight(enemy) || !caster.getMovement().hasLoadedLineOfSight(enemy)) {
                continue;
            }
            if (!TravelerFrostDamage.hurt(caster, enemy, power)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (enemy.isAlive()) {
                TravelerFrost.apply(caster, enemy, 2);
                TravelerFrost.rollFrostCore(caster, enemy);
            }
        }
    }

    private Vec3 coneEnd(ServerLevel level, Vec3 origin, Vec3 target) {
        var hit = level.clip(new ClipContext(origin, target, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        Vec3 stop = hit.getType() == HitResult.Type.MISS ? target : hit.getLocation();
        var entityHit = ProjectileUtil.getEntityHitResult(caster, origin, stop, new AABB(origin, stop).inflate(0.4),
                e -> e instanceof LivingEntity living && living.isAlive() && !living.isSpectator()
                        && living != caster && caster.getCombat().isLegalTarget(living),
                origin.distanceToSqr(stop));
        Vec3 end = entityHit == null ? stop : entityHit.getLocation();
        int steps = Math.max(1, Mth.ceil(origin.distanceTo(end) * 4));
        for (int i = 0; i <= steps; i++) {
            Vec3 point = origin.lerp(end, (double) i / steps);
            BlockPos block = BlockPos.containing(point);
            if (level.isOutsideBuildHeight(block) || !level.getWorldBorder().isWithinBounds(block)
                    || !level.isPositionEntityTicking(block) || !caster.getMovement().isWithinCombatBoundary(point)) {
                return origin.lerp(end, Math.max(0, (double) (i - 1) / steps));
            }
        }
        return end;
    }

    void cancelCasting() {
        if (kind != NONE && !released) {
            clearAction();
        }
    }

    private void clearAction() {
        int previousKind = kind;
        boolean hadBlizzard = blizzardActive;
        kind = NONE;
        start = -1;
        release = actionEnd = stateEnd = end = 0;
        targetId = -1;
        released = selfTomb = selfBurst = focusUsed = echoUsed = conductionUsed = false;
        aim = center = Vec3.ZERO;
        roof = 0.0;
        ends = List.of();
        impactTick = -1;
        lanceLost = lanceDamaged = false;
        lanceTick = 0;
        lanceRemaining = 0;
        lanceTraveled = 0;
        lancePosition = lanceDirection = Vec3.ZERO;
        caster.syncFrostSkill(new CompoundTag());
        if (previousKind == BLIZZARD && !hadBlizzard) {
            clearBlizzard();
        }
    }

    void clear() {
        clearAction();
        clearBlizzard();
        TravelerFrost.clearDomain(caster);
        echoUntil = 0;
        syncAura();
    }

    private void clearBlizzard() {
        blizzardActive = false;
        blizzardCastStart = blizzardStart = blizzardEnd = blizzardFadeEnd = blizzardNext = 0;
        blizzardRounds = 0;
        blizzardCenter = Vec3.ZERO;
        blizzardRoof = 0.0;
        caster.syncBlizzard(new CompoundTag());
    }

    private void syncBlizzard() {
        if (!blizzardActive && kind != BLIZZARD) {
            caster.syncBlizzard(new CompoundTag());
            return;
        }
        CompoundTag tag = new CompoundTag();
        tag.putLong("CastStart", blizzardCastStart);
        tag.putLong("Start", blizzardStart);
        tag.putLong("End", blizzardEnd);
        tag.putLong("FadeEnd", blizzardFadeEnd);
        tag.putLong("Next", blizzardNext);
        tag.putInt("Rounds", blizzardRounds);
        tag.putDouble("X", blizzardCenter.x);
        tag.putDouble("Y", blizzardCenter.y);
        tag.putDouble("Z", blizzardCenter.z);
        tag.putDouble("Roof", blizzardRoof);
        caster.syncBlizzard(tag);
    }

    private void sync(long now) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Kind", kind);
        tag.putLong("Start", start);
        tag.putLong("Release", release);
        tag.putLong("End", end);
        tag.putLong("StateEnd", stateEnd);
        tag.putBoolean("Casting", kind != NONE && now < actionEnd);
        tag.putBoolean("Self", kind == SELF_TOMB && selfTomb && !selfBurst);
        tag.putBoolean("Focus", focusUsed);
        tag.putBoolean("Echo", echoUsed);
        if (targetId >= 0) {
            tag.putInt("Target", targetId);
        }
        Vec3 pos = kind == LANCE && released ? lancePosition : center;
        Vec3 dir = kind == LANCE && released ? lanceDirection : aim;
        tag.putDouble("X", pos.x);
        tag.putDouble("Y", pos.y);
        tag.putDouble("Z", pos.z);
        tag.putDouble("AX", dir.x);
        tag.putDouble("AY", dir.y);
        tag.putDouble("AZ", dir.z);
        tag.putDouble("Roof", roof);
        if (!ends.isEmpty()) {
            ListTag list = new ListTag();
            for (Vec3 point : ends) {
                list.add(DoubleTag.valueOf(point.x));
                list.add(DoubleTag.valueOf(point.y));
                list.add(DoubleTag.valueOf(point.z));
            }
            tag.put("Ends", list);
        }
        if (kind == LANCE) {
            tag.putLong("Tick", lanceTick);
            tag.putInt("Remaining", lanceRemaining);
            if (impactTick >= 0) {
                tag.putLong("Impact", impactTick);
                tag.putBoolean("Lost", lanceLost);
                tag.putBoolean("Damage", lanceDamaged);
            }
        }
        caster.syncFrostSkill(tag);
    }

    private static double ease(double t) {
        double x = Math.max(0.0, Math.min(1.0, t));
        return x * x * (3.0 - 2.0 * x);
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide
                || !(event.getEntity() instanceof TravelerEntity traveler)) {
            return;
        }
        if (traveler.frostSkills().isSelfTombbing()) {
            event.setAmount(event.getAmount() * 0.5F);
        }
    }
}
