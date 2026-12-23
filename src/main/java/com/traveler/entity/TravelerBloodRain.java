package com.traveler.entity;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class TravelerBloodRain {
    private static final NecromancerAbility SKILL = NecromancerAbility.BLOOD_RAIN;
    private static final int RADIUS = 10;
    private static final int MAX_DROPS = 4;
    private final TravelerEntity caster;
    private final List<LivingEntity> locked = new ArrayList<>(MAX_DROPS);
    private long start = -1;
    private long nextScan;
    private int cooldown;
    private int impactAt = -1;
    private boolean casting;
    private boolean fixed;
    private float power;
    private Vec3 center;
    private double cloudY;
    private ServerLevel world;

    TravelerBloodRain(TravelerEntity caster) { this.caster = caster; }
    int cooldown() { return cooldown; }
    boolean casting() { return casting; }

    void load(int remaining) {
        clear();
        nextScan = 0;
        cooldown = Math.clamp(remaining, 0, SKILL.cooldownSeconds() * 20);
    }

    private boolean deployed() {
        return caster.isAlive() && caster.isRecruited() && caster.mana().isCaster()
                && caster.getProgression().getLevel() >= SKILL.unlockLevel() && !TravelerRoster.isStaleDeployment(caster);
    }

    private boolean canCast() {
        return !caster.isNoAi() && !caster.isLeashed() && !caster.isSleeping() && !TravelerStun.isStunned(caster)
                && (!caster.isPassenger() || TravelerMounts.isRiding(caster))
                && caster.getMovement().isWithinCombatBoundary(caster.position());
    }

    boolean tryStart(LivingEntity focus) {
        if (start >= 0 || cooldown > 0 || caster.mana().ultimateCooldown() > 0 || caster.isOtherSkillCasting()
                || caster.mana().routineBudget() < SKILL.manaCost() || !(caster.level() instanceof ServerLevel level)
                || level.getGameTime() < nextScan || focus == null || !deployed() || !canCast()) return false;
        nextScan = level.getGameTime() + 10;
        if (!focus.isAlive() || focus.isInvulnerable() || !caster.getCombat().canAffectWithSkill(focus)
                || caster.distanceToSqr(focus) > TravelerRangedCombat.RANGE_SQUARED
                || !level.isPositionEntityTicking(focus.blockPosition())
                || !caster.getMovement().hasLoadedSightArea(caster, focus) || !caster.hasLineOfSight(focus)) return false;

        HitResult ground = clip(level, focus.position().add(0, 0.1, 0), focus.position().add(0, -6, 0));
        if (ground.getType() == HitResult.Type.MISS) return false;
        center = ground.getLocation();
        if (!caster.getMovement().isWithinCombatBoundary(center)) return false;
        double top = Math.min(center.y + 6.5, level.getMaxBuildHeight() - 0.05);
        HitResult roof = clip(level, center.add(0, 0.05, 0), new Vec3(center.x, top, center.z));
        cloudY = roof.getType() == HitResult.Type.MISS ? top : roof.getLocation().y - 0.05;
        if (!eligible(level, focus) || !TravelerExperience.isBoss(focus)
                && level.getEntitiesOfClass(LivingEntity.class, bounds(), e -> e != focus && eligible(level, e)).isEmpty()) return false;
        if (!caster.mana().trySpend(SKILL.manaCost())) return false;
        caster.mana().startUltimate();
        cooldown = SKILL.cooldownSeconds() * 20;
        power = caster.mana().spellPower();
        world = level;
        start = level.getGameTime();
        casting = true;
        caster.getNavigation().stop();
        caster.getLookControl().setLookAt(focus, 90, 60);
        sync(0, new ListTag());
        return true;
    }

    private HitResult clip(ServerLevel level, Vec3 from, Vec3 to) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
    }

    private AABB bounds() {
        return new AABB(center.x - RADIUS, center.y - RADIUS, center.z - RADIUS,
                center.x + RADIUS, cloudY, center.z + RADIUS);
    }

    private boolean eligible(ServerLevel level, LivingEntity target) {
        double dx = target.getX() - center.x;
        double dz = target.getZ() - center.z;
        double head = target.getBoundingBox().maxY;
        if (!target.isAlive() || target.isInvulnerable() || target.level() != level || head >= cloudY
                || target.getY() < center.y - RADIUS || dx * dx + dz * dz > RADIUS * RADIUS
                || !level.isPositionEntityTicking(target.blockPosition()) || !caster.getCombat().canAffectWithSkill(target)) return false;
        return clip(level, new Vec3(target.getX(), cloudY, target.getZ()),
                new Vec3(target.getX(), head, target.getZ())).getType() == HitResult.Type.MISS;
    }

    void tick() {
        if (cooldown > 0) cooldown--;
        if (start < 0) return;
        int age = (int) (world.getGameTime() - start);
        if (age >= 234 || world != caster.level() || !deployed() || !world.isPositionEntityTicking(BlockPos.containing(center))) {
            clear();
            return;
        }
        if (casting) {
            if (!canCast() || age >= 36) {
                cancelCasting();
                if (!fixed) return;
            } else {
                caster.getLookControl().setLookAt(center.x, cloudY, center.z, 90, 60);
                if (!fixed && age >= 24) {
                    if (!caster.getMovement().isWithinCombatBoundary(center)
                            || clip(world, center.add(0, 0.05, 0), new Vec3(center.x, cloudY, center.z)).getType() != HitResult.Type.MISS) {
                        clear();
                        return;
                    }
                    fixed = true;
                    sync(age, new ListTag());
                }
            }
        }
        int elapsed = age - 24;
        if (!fixed || elapsed < 15 || elapsed > 200) return;
        if (elapsed % 20 == 15) lock(age);
        else if (age == impactAt) impact(age);
    }

    private void lock(int age) {
        locked.clear();
        List<LivingEntity> enemies = world.getEntitiesOfClass(LivingEntity.class, bounds(), e -> eligible(world, e));
        ListTag drops = new ListTag();
        while (locked.size() < MAX_DROPS && !enemies.isEmpty()) {
            LivingEntity target = enemies.remove(caster.getRandom().nextInt(enemies.size()));
            locked.add(target);
            drops.add(drop(target));
        }
        impactAt = age + 5;
        sync(age, drops);
    }

    private void impact(int age) {
        impactAt = -1;
        ListTag drops = new ListTag();
        for (LivingEntity target : List.copyOf(locked)) {
            if (!eligible(world, target)) continue;
            CompoundTag point = drop(target);
            if (TravelerPlague.rainDrop(caster, target, power)) drops.add(point);
            if (start < 0) return;
        }
        locked.clear();
        sync(age, drops);
    }

    void cancelCasting() {
        if (!casting) return;
        casting = false;
        if (!fixed) clear();
        else sync((int) (world.getGameTime() - start), new ListTag());
    }

    void clear() {
        casting = fixed = false;
        start = impactAt = -1;
        world = null;
        locked.clear();
        caster.syncRain(new CompoundTag());
    }

    private static CompoundTag drop(LivingEntity target) {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Id", target.getId());
        tag.putDouble("X", target.getX());
        tag.putDouble("Y", target.getBoundingBox().maxY);
        tag.putDouble("Z", target.getZ());
        return tag;
    }

    private void sync(int age, ListTag drops) {
        CompoundTag state = new CompoundTag();
        state.putLong("Start", start);
        state.putBoolean("Casting", casting);
        state.putInt("Age", age);
        state.putDouble("X", center.x);
        state.putDouble("Y", center.y);
        state.putDouble("Z", center.z);
        state.putDouble("CloudY", cloudY);
        state.put("Drops", drops);
        caster.syncRain(state);
    }
}
