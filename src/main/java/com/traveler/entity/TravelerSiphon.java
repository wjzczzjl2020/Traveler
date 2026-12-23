package com.traveler.entity;

import java.util.Comparator;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

final class TravelerSiphon {
    private static final NecromancerAbility SKILL = NecromancerAbility.BLOOD_SIPHON;
    private final TravelerEntity caster;
    private LivingEntity target;
    private long start = -1;
    private int broken = -1;
    private int cooldown;
    private int hits;
    private float healingLeft;

    TravelerSiphon(TravelerEntity caster) { this.caster = caster; }
    int cooldown() { return cooldown; }

    void load(int remaining) {
        clear();
        cooldown = Math.clamp(remaining, 0, SKILL.cooldownSeconds() * 20);
    }

    private boolean ready() {
        return caster.level() instanceof ServerLevel && caster.isAlive() && caster.isRecruited()
                && caster.mana().isCaster() && caster.getProgression().getLevel() >= SKILL.unlockLevel()
                && !caster.isNoAi() && !caster.isLeashed() && !caster.isSleeping() && !TravelerStun.isStunned(caster)
                && (!caster.isPassenger() || TravelerMounts.isRiding(caster))
                && caster.getMovement().isWithinCombatBoundary(caster.position()) && !TravelerRoster.isStaleDeployment(caster);
    }

    private boolean visible(LivingEntity enemy) {
        return enemy.isAlive() && enemy.level() == caster.level() && !enemy.isInvulnerable()
                && caster.distanceToSqr(enemy) <= TravelerRangedCombat.RANGE_SQUARED
                && caster.getCombat().canAffectWithSkill(enemy)
                && caster.getMovement().hasLoadedSightArea(caster, enemy) && caster.hasLineOfSight(enemy);
    }

    boolean tryStart(LivingEntity focus, boolean urgent) {
        if (cooldown > 0 || caster.isOtherSkillCasting() || urgent != (caster.getHealth() < caster.getMaxHealth() * 0.65F)
                || (urgent ? caster.mana().current() : caster.mana().routineBudget()) < SKILL.manaCost()
                || !ready()) return false;
        LivingEntity selected = caster.level().getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(20),
                e -> TravelerPlague.isDecayed(e) && visible(e)).stream()
                .min(Comparator.comparingInt((LivingEntity e) -> e == focus ? 0 : 1)
                        .thenComparingDouble(e -> caster.distanceToSqr(e))).orElse(focus);
        if (!visible(selected) || !caster.mana().trySpend(SKILL.manaCost())) return false;
        target = selected;
        start = caster.level().getGameTime();
        cooldown = SKILL.cooldownSeconds() * 20;
        healingLeft = caster.getMaxHealth() * 0.20F;
        caster.getNavigation().stop();
        caster.getLookControl().setLookAt(target, 90, 60);
        sync();
        return true;
    }

    void tick() {
        if (cooldown > 0) cooldown--;
        if (start < 0) return;
        long t = caster.level().getGameTime() - start;
        if (broken >= 0) {
            if (t >= broken + 3) clear();
            return;
        }
        if (t >= 72) {
            clear();
            return;
        }
        if (!ready() || t <= 66 && !visible(target)) {
            cancelCasting();
            return;
        }
        if (t > 66) return;
        caster.getLookControl().setLookAt(target, 90, 60);
        if (t >= 16 && (t - 16) % 10 == 0) {
            drain(target, (int) (t - 16) / 10);
            if (target != null && t < 66 && !target.isAlive()) cancelCasting();
        }
    }

    private void drain(LivingEntity victim, int index) {
        float damage = caster.mana().spellPower() * 0.35F * (TravelerPlague.isDecayed(victim) ? 1.25F : 1.0F);
        float health = victim.getHealth();
        if (!TravelerPlague.pulse(caster, victim, damage) || target != victim || broken >= 0) return;
        float loss = health - victim.getHealth();
        if (!(loss > 0)) return;
        hits |= 1 << index;
        float baseHeal = loss * 0.40F;
        float before = caster.getHealth();
        if (healingLeft > 0 && before < caster.getMaxHealth()) {
            caster.heal(Math.min(healingLeft, baseHeal));
            TravelerPlague.leech(caster, loss, healingLeft - Math.max(0, caster.getHealth() - before));
            float gained = caster.getHealth() - before;
            if (gained > 0) {
                healingLeft = Math.max(0, healingLeft - gained);
                hits |= 1 << 6;
            }
        }
        if (caster.getProgression().getLevel() >= NecromancerAbility.BLOOD_RESONANCE.unlockLevel()) {
            Mob ally = caster.legion().resonanceTarget();
            if (ally != null) ally.heal(Math.min(ally.getMaxHealth() - ally.getHealth(), baseHeal * 0.5F));
        }
        if (target == victim) sync();
    }

    void cancelCasting() {
        if (start < 0 || broken >= 0) return;
        broken = (int) (caster.level().getGameTime() - start);
        if (broken < 6) clear();
        else sync();
    }

    void clear() {
        target = null;
        start = broken = -1;
        hits = 0;
        caster.syncSiphon(new CompoundTag());
    }

    private void sync() {
        CompoundTag state = new CompoundTag();
        state.putLong("Start", start);
        state.putInt("Target", target.getId());
        state.putInt("Hits", hits);
        state.putInt("Break", broken);
        caster.syncSiphon(state);
    }
}
