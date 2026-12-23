package com.traveler.entity;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.phys.Vec3;

public final class TravelerSwarm {
    private static final NecromancerAbility SKILL = NecromancerAbility.PLAGUE_SWARM;
    private static final java.util.Map<LivingEntity, Long> DEATH_TICKS = new java.util.WeakHashMap<>();

    static void noteDeath(LivingEntity victim, long now) {
        DEATH_TICKS.replace(victim, now);
    }

    private final TravelerEntity caster;
    private final Set<UUID> infected = new HashSet<>();
    private LivingEntity target;
    private LivingEntity host;
    private long start = -1, attached = -1, end = -1, hit = -1;
    private Vec3 origin = Vec3.ZERO;
    private int cooldown;

    TravelerSwarm(TravelerEntity caster) { this.caster = caster; }

    public int cooldown() { return cooldown; }

    void load(int remaining) {
        clear();
        cooldown = Math.clamp(remaining, 0, SKILL.cooldownSeconds() * 20);
    }

    private boolean available() {
        return caster.level() instanceof ServerLevel && caster.isAlive() && caster.isRecruited()
                && caster.mana().isCaster() && caster.getProgression().getLevel() >= SKILL.unlockLevel()
                && !TravelerRoster.isStaleDeployment(caster);
    }

    private boolean interrupted() {
        return caster.isNoAi() || caster.isLeashed() || caster.isSleeping() || TravelerStun.isStunned(caster)
                || !caster.getMovement().isWithinCombatBoundary(caster.position())
                || caster.isPassenger() && !TravelerMounts.isRiding(caster);
    }

    private boolean visible(LivingEntity enemy) {
        return caster.distanceToSqr(enemy) <= TravelerRangedCombat.RANGE_SQUARED
                && caster.getCombat().canAffectWithSkill(enemy)
                && caster.getMovement().hasLoadedSightArea(caster, enemy) && caster.hasLineOfSight(enemy);
    }

    private int radius() {
        return caster.getProgression().getLevel() >= NecromancerAbility.SPREADING_DEATH.unlockLevel() ? 10 : 6;
    }

    boolean tryStart(LivingEntity focus) {
        if (cooldown > 0 || host != null || caster.isOtherSkillCasting() || caster.mana().routineBudget() < SKILL.manaCost()
                || !available() || interrupted() || !visible(focus)) return false;
        int radius = radius();
        LivingEntity selected = caster.level().getEntitiesOfClass(LivingEntity.class, focus.getBoundingBox().inflate(radius),
                e -> focus.distanceToSqr(e) <= radius * radius && visible(e)).stream()
                .min(Comparator.comparingDouble((LivingEntity e) -> e.getHealth() + e.getAbsorptionAmount())
                        .thenComparingDouble(e -> focus.distanceToSqr(e)).thenComparing(Entity::getUUID)).orElse(focus);
        if (!caster.mana().trySpend(SKILL.manaCost())) return false;
        cooldown = SKILL.cooldownSeconds() * 20;
        start = caster.level().getGameTime();
        target = selected;
        caster.getNavigation().stop();
        caster.getLookControl().setLookAt(target, 90, 60);
        sync();
        return true;
    }

    void tick() {
        if (cooldown > 0) cooldown--;
        if (start < 0 && host == null && end < 0) return;
        if (!available()) {
            clear();
            return;
        }
        long now = caster.level().getGameTime();
        if (start >= 0) {
            long t = now - start;
            if (interrupted() || t >= 16) cancelCasting();
            else if (target != null && t <= 8) {
                caster.getLookControl().setLookAt(target, 90, 60);
                if (t == 8) {
                    if (visible(target)) attach(target, now);
                    else {
                        target = null;
                        sync();
                    }
                }
            }
        }
        if (end >= 0 && now - end >= 4) {
            end = -1;
            sync();
        }
        if (host == null) return;
        long elapsed = now - attached;
        // The host can die after the caster's e79 update, before the next entity tick.
        long deathTick = host.isDeadOrDying() ? DEATH_TICKS.getOrDefault(host, now) : now;
        if (host.level() != caster.level() || now >= attached + 80 && (deathTick < attached || deathTick >= attached + 80)) {
            scatter(now);
        } else if (host.isDeadOrDying()) {
            resolveDeath(now);
        } else if (!caster.getCombat().canAffectWithSkill(host)) {
            scatter(now);
        } else if (elapsed >= 10 && (elapsed - 10) % 12 == 0) {
            LivingEntity victim = host;
            if (TravelerPlague.bite(caster, victim) && host == victim) {
                hit = now;
                sync();
            }
        }
    }

    private void attach(LivingEntity next, long now) {
        origin = chest(host == null ? next : host);
        host = next;
        DEATH_TICKS.put(next, -1L);
        infected.add(next.getUUID());
        attached = now;
        hit = -1;
        TravelerPlague.apply(caster, next);
        sync();
    }

    private static Vec3 chest(LivingEntity entity) {
        return entity.position().add(0, entity.getBbHeight() * 0.65, 0);
    }

    private void resolveDeath(long now) {
        if (host.getPose() != Pose.DYING && host.deathTime <= 0 && host.getRemovalReason() != Entity.RemovalReason.KILLED) return;
        if (infected.size() < 3 && caster.getMovement().isWithinCombatBoundary(host.position())) {
            int radius = radius();
            LivingEntity next = caster.level().getEntitiesOfClass(LivingEntity.class, host.getBoundingBox().inflate(radius),
                    e -> !infected.contains(e.getUUID()) && host.distanceToSqr(e) <= radius * radius
                            && caster.getCombat().canAffectWithSkill(e) && caster.getMovement().hasLoadedSightArea(host, e)
                            && host.hasLineOfSight(e)).stream()
                    .min(Comparator.comparingDouble((LivingEntity e) -> host.distanceToSqr(e))
                            .thenComparing(Entity::getUUID)).orElse(null);
            if (next != null) {
                attach(next, now);
                return;
            }
        }
        scatter(now);
    }

    private void scatter(long now) {
        origin = chest(host);
        end = now;
        host = null;
        attached = hit = -1;
        infected.clear();
        sync();
    }

    void cancelCasting() {
        if (start < 0) return;
        target = null;
        start = -1;
        sync();
    }

    void clear() {
        target = host = null;
        start = attached = hit = end = -1;
        infected.clear();
        sync();
    }

    private void sync() {
        CompoundTag state = new CompoundTag();
        if (start >= 0) state.putLong("Start", start);
        if (target != null) state.putInt("Target", target.getId());
        if (host != null) {
            state.putInt("Host", host.getId());
            state.putLong("Attached", attached);
            state.putLong("Hit", hit);
            state.putBoolean("Transferred", infected.size() > 1);
        }
        if (end >= 0) state.putLong("End", end);
        if (host != null || end >= 0) {
            state.putDouble("X", origin.x);
            state.putDouble("Y", origin.y);
            state.putDouble("Z", origin.z);
        }
        caster.syncSwarm(state);
    }
}
