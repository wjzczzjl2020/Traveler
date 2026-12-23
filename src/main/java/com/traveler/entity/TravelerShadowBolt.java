package com.traveler.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class TravelerShadowBolt {
    private final TravelerEntity caster;
    private LivingEntity target;
    private long start = -1, lastTick, impact = -1;
    private boolean casting, damaged, dissipated;
    private Vec3 position, direction;
    private int remaining, castLevel;
    private float power;

    TravelerShadowBolt(TravelerEntity caster) { this.caster = caster; }

    boolean charging() { return casting && position == null; }

    private boolean canCast() {
        return !caster.isOtherSkillCasting() && !caster.isSleeping() && !caster.isNoAi() && !caster.isLeashed()
                && !TravelerStun.isStunned(caster) && (!caster.isPassenger() || TravelerMounts.isRiding(caster));
    }

    private boolean valid(ServerLevel level, LivingEntity enemy) {
        return enemy != null && enemy.level() == level && level.isPositionEntityTicking(enemy.blockPosition())
                && caster.distanceToSqr(enemy) <= TravelerRangedCombat.RANGE_SQUARED
                && caster.getCombat().canEngage(enemy);
    }

    private boolean visible(LivingEntity enemy) {
        return caster.getMovement().hasLoadedSightArea(caster, enemy) && caster.hasLineOfSight(enemy);
    }

    private static final float MAX_START_ANGLE_COS = 0.5F;

    private boolean facingTarget(LivingEntity enemy) {
        Vec3 aim = torso(enemy).subtract(caster.getEyePosition());
        if (aim.lengthSqr() < 1.0E-6) {
            return true;
        }
        return caster.getLookAngle().dot(aim.normalize()) >= MAX_START_ANGLE_COS;
    }

    private void faceTarget(LivingEntity enemy) {
        Vec3 origin = caster.getEyePosition();
        Vec3 aim = torso(enemy).subtract(origin);
        if (aim.lengthSqr() < 1.0E-6) {
            return;
        }
        float yaw = (float) (Mth.atan2(aim.z, aim.x) * Mth.RAD_TO_DEG) - 90.0F;
        caster.setYRot(yaw);
        caster.setYHeadRot(yaw);
        caster.yBodyRot = yaw;
        caster.yBodyRotO = yaw;
        caster.setXRot((float) -(Mth.atan2(aim.y, aim.horizontalDistance()) * Mth.RAD_TO_DEG));
        caster.getLookControl().setLookAt(enemy, 360.0F, 360.0F);
    }

    boolean tryStart(LivingEntity enemy) {
        if (start >= 0 || !(caster.level() instanceof ServerLevel level) || !caster.mana().canAttack()
                || !caster.isRecruited() || !canCast() || !valid(level, enemy) || !visible(enemy)
                || TravelerRoster.isStaleDeployment(caster) || !facingTarget(enemy)) return false;
        start = lastTick = level.getGameTime();
        target = enemy;
        casting = true;
        caster.mana().startAttack();
        faceTarget(enemy);
        sync();
        return true;
    }

    void tick() {
        if (start < 0 || !(caster.level() instanceof ServerLevel level)) return;
        long now = level.getGameTime();
        if (!caster.isAlive() || !caster.isRecruited() || TravelerRoster.isStaleDeployment(caster)
                || now > lastTick + 1 || now < lastTick) {
            clear();
            return;
        }
        if (now == lastTick) return;
        lastTick = now;
        long age = now - start;
        if (casting && (age >= 10 || !canCast())) {
            cancelCasting();
            if (start < 0) return;
        }
        if (impact >= 0) {
            if (!casting && now >= impact + 4) clear();
            return;
        }
        if (!valid(level, target)) {
            if (position == null) clear();
            else finish(now, true);
            return;
        }
        if (age <= 5) faceTarget(target);
        if (age < 5) return;
        if (age == 5) {
            if (!visible(target)) {
                clear();
                return;
            }
            position = release();
            remaining = Math.max(2, Mth.ceil(position.distanceTo(torso()) / 2));
            castLevel = caster.getProgression().getLevel();
            power = caster.mana().spellPower();
            direction = torso().subtract(position).normalize();
            if (!blocked(level, caster.getEyePosition(), position)) sync();
            return;
        }
        Vec3 next = position.lerp(torso(), 1.0 / remaining);
        direction = next.subtract(position).normalize();
        if (blocked(level, position, next)) return;
        position = next;
        if (--remaining > 0) {
            sync();
            return;
        }
        LivingEntity victim = target;
        float health = victim.getHealth();
        boolean hurt = victim.hurt(caster.damageSources().indirectMagic(null, caster), power);
        if (start < 0) return;
        damaged = hurt && victim.getHealth() < health;
        if (damaged) caster.mana().onShadowHit(castLevel);
        finish(now, false);
    }

    private Vec3 release() {
        boolean slim = caster.getArms() == TravelerIdentity.Arms.SLIM;
        int side = caster.getMainArm() == HumanoidArm.LEFT ? -1 : 1;
        Vec3 local = new Vec3((slim ? -5.4451 : -5.9448) * side, slim ? 19.9192 : 20.4017, 13.3269);
        return caster.position().add(local.scale(caster.getScale() / 16.0).yRot(-caster.yBodyRot * Mth.DEG_TO_RAD));
    }

    private Vec3 torso() { return torso(target); }

    private static Vec3 torso(LivingEntity entity) {
        return entity.position().add(0, entity.getBbHeight() * 0.6, 0);
    }

    private boolean blocked(ServerLevel level, Vec3 from, Vec3 to) {
        int steps = Math.max(1, Mth.ceil(from.distanceTo(to) * 4));
        for (int i = 0; i <= steps; i++) {
            Vec3 p = from.lerp(to, (double) i / steps);
            BlockPos block = BlockPos.containing(p);
            if (level.isOutsideBuildHeight(block) || !level.getWorldBorder().isWithinBounds(block)
                    || !level.isPositionEntityTicking(block) || !caster.getMovement().isWithinCombatBoundary(p)) {
                position = p;
                finish(lastTick, true);
                return true;
            }
        }
        var hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        if (hit.getType() == HitResult.Type.MISS) return false;
        position = hit.getLocation();
        finish(lastTick, true);
        return true;
    }

    private void finish(long now, boolean lost) {
        target = null;
        impact = now;
        dissipated = lost;
        sync();
    }

    void cancelCasting() {
        if (!casting) return;
        if (position == null) clear();
        else {
            casting = false;
            sync();
        }
    }

    void clear() {
        if (start < 0) return;
        start = impact = -1;
        target = null;
        position = direction = null;
        casting = damaged = dissipated = false;
        caster.syncShadow(new CompoundTag());
    }

    private void sync() {
        CompoundTag state = new CompoundTag();
        state.putLong("Start", start);
        state.putBoolean("Casting", casting);
        if (target != null) state.putInt("Target", target.getId());
        if (position != null) {
            state.putDouble("X", position.x);
            state.putDouble("Y", position.y);
            state.putDouble("Z", position.z);
            Vec3 step = impact < 0 && remaining > 0 ? torso().subtract(position).scale(1.0 / remaining) : direction;
            state.putFloat("DX", (float) step.x);
            state.putFloat("DY", (float) step.y);
            state.putFloat("DZ", (float) step.z);
            state.putLong("Tick", lastTick);
            state.putInt("Remaining", remaining);
            if (impact >= 0) {
                state.putLong("Impact", impact);
                state.putBoolean("Damage", damaged);
                state.putBoolean("Lost", dissipated);
            }
        }
        caster.syncShadow(state);
    }
}
