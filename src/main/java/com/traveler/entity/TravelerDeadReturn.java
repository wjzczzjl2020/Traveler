package com.traveler.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

final class TravelerDeadReturn {
    private static final NecromancerAbility SKILL = NecromancerAbility.RETURN_OF_THE_DEAD;
    private final TravelerEntity caster;
    private long start = -1;
    private int cooldown;
    private boolean casting;
    private boolean committed;
    private final int[] members = new int[5];

    TravelerDeadReturn(TravelerEntity caster) { this.caster = caster; }
    int cooldown() { return cooldown; }

    void load(int remaining) {
        clear();
        cooldown = Math.clamp(remaining, 0, SKILL.cooldownSeconds() * 20);
    }

    private boolean available() {
        return caster.isAlive() && !caster.isRemoved() && caster.isRecruited() && caster.mana().isCaster()
                && caster.getProgression().getLevel() >= SKILL.unlockLevel() && !TravelerRoster.isStaleDeployment(caster);
    }

    private boolean canCast() {
        return !caster.isNoAi() && !caster.isSleeping() && !caster.isLeashed() && !TravelerStun.isStunned(caster)
                && (!caster.isPassenger() || TravelerMounts.isRiding(caster))
                && caster.getMovement().isWithinCombatBoundary(caster.position());
    }

    boolean tryStart(LivingEntity focus) {
        if (start >= 0 || cooldown > 0 || caster.mana().ultimateCooldown() > 0 || caster.isOtherSkillCasting()
                || caster.mana().current() < SKILL.manaCost() || !(caster.level() instanceof ServerLevel level)
                || !available() || !canCast()) return false;
        TravelerLegion legion = caster.legion();
        boolean emergency = legion.fallenCount() >= 2;
        boolean depleted = emergency || legion.badlyHurt();
        if (!emergency && caster.mana().routineBudget() < SKILL.manaCost()) return false;
        if (focus == null || !depleted && legion.livingCount() < 5) return false;
        boolean boss = TravelerExperience.isBoss(focus);
        if (!boss && !depleted || !eligible(level, focus)) return false;
        if (!boss && level.getEntitiesOfClass(LivingEntity.class, caster.getBoundingBox().inflate(20),
                other -> other != focus && eligible(level, other)).isEmpty()) return false;
        if (!caster.mana().trySpend(SKILL.manaCost())) return false;
        caster.mana().startUltimate();
        cooldown = SKILL.cooldownSeconds() * 20;
        start = level.getGameTime();
        casting = true;
        caster.getNavigation().stop();
        caster.getLookControl().setLookAt(focus, 90, 60);
        CompoundTag state = new CompoundTag();
        state.putLong("Start", start);
        state.putBoolean("Casting", true);
        caster.syncReturn(state);
        return true;
    }

    private boolean eligible(ServerLevel level, LivingEntity enemy) {
        return enemy != null && enemy.level() == level && enemy.isAlive() && !enemy.isInvulnerable()
                && caster.distanceToSqr(enemy) <= TravelerRangedCombat.RANGE_SQUARED
                && level.isPositionEntityTicking(enemy.blockPosition()) && caster.getCombat().canAffectWithSkill(enemy)
                && caster.getMovement().hasLoadedSightArea(caster, enemy) && caster.hasLineOfSight(enemy);
    }

    void tick() {
        if (cooldown > 0) cooldown--;
        if (start < 0) return;
        long now = caster.level().getGameTime();
        if (!available() || committed && now >= caster.legion().strengthUntil()) {
            clear();
            return;
        }
        if (casting && (!canCast() || now - start >= 40)) cancelCasting();
        if (casting && !committed && now - start >= 26) {
            committed = true;
            int[] results = caster.legion().returnDead();
            if (start < 0) return;
            CompoundTag state = caster.returnState().copy();
            state.putIntArray("Results", results);
            state.putLong("Until", caster.legion().strengthUntil());
            refreshMembers(state);
            state.putIntArray("Initial", members.clone());
            caster.syncReturn(state);
        } else if (committed) {
            refreshMembers(null);
        }
    }

    private void refreshMembers(CompoundTag initial) {
        boolean changed = false;
        for (int i = 0; i < members.length; i++) {
            Mob mob = caster.legion().deployedAt(i);
            int id = mob == null ? 0 : mob.getId();
            changed |= members[i] != id;
            members[i] = id;
            if (initial != null && mob != null) {
                initial.putDouble("X" + i, mob.getX());
                initial.putDouble("Y" + i, mob.getY());
                initial.putDouble("Z" + i, mob.getZ());
            }
        }
        if (initial != null) initial.putIntArray("Members", members.clone());
        else if (changed) {
            CompoundTag state = caster.returnState().copy();
            state.putIntArray("Members", members.clone());
            caster.syncReturn(state);
        }
    }

    void cancelCasting() {
        if (!casting) return;
        if (!committed) {
            clear();
            return;
        }
        casting = false;
        CompoundTag state = caster.returnState().copy();
        state.putBoolean("Casting", false);
        caster.syncReturn(state);
    }

    void clear() {
        casting = committed = false;
        start = -1;
        caster.syncReturn(new CompoundTag());
    }
}
