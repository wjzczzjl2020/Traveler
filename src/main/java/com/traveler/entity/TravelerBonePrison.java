package com.traveler.entity;

import com.traveler.TravelerMod;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid = TravelerMod.MOD_ID)
public final class TravelerBonePrison {
    private static final NecromancerAbility SKILL = NecromancerAbility.BONE_PRISON;
    private static final int RADIUS = 4;
    private static final int ROOT_TICKS = 60;
    private static final int VULNERABLE_TICKS = 120;
    private static final int IMPACT_TICK = 12;
    private static final int CAST_TICKS = 20;
    private static final int EFFECT_TICKS = IMPACT_TICK + VULNERABLE_TICKS;
    private static final double[] SITE_ANGLES = {-42, 0, 42, 138, 180, 222};
    private static final ResourceLocation ROOT_MODIFIER = ResourceLocation.fromNamespaceAndPath("traveler", "bone_prison_root");

    private record Site(int index, Vec3 position) {}

    private final TravelerEntity caster;
    private final List<Site> sites = new ArrayList<>(6);
    private final List<Integer> controlled = new ArrayList<>();
    private ServerLevel world;
    private Vec3 center;
    private long start = -1;
    private int cooldown;
    private boolean casting;
    private boolean resolved;
    private float power;
    private long nextScan;
    private long nextEmergencyScan;

    TravelerBonePrison(TravelerEntity caster) {
        this.caster = caster;
    }

    int cooldown() {
        return cooldown;
    }

    void load(int remaining) {
        clearState();
        nextScan = nextEmergencyScan = 0;
        cooldown = Math.clamp(remaining, 0, SKILL.cooldownSeconds() * 20);
    }

    private boolean available() {
        return caster.level() instanceof ServerLevel && caster.isAlive() && !caster.isRemoved() && caster.isRecruited()
                && caster.mana().isCaster() && caster.getProgression().getLevel() >= SKILL.unlockLevel()
                && !TravelerRoster.isStaleDeployment(caster);
    }

    private boolean canCast() {
        return !caster.isNoAi() && !caster.isLeashed() && !caster.isSleeping() && !TravelerStun.isStunned(caster)
                && (!caster.isPassenger() || TravelerMounts.isRiding(caster))
                && caster.getMovement().isWithinCombatBoundary(caster.position());
    }

    boolean tryStart(LivingEntity focus, boolean emergency) {
        if (casting || start >= 0 || cooldown > 0 || caster.isOtherSkillCasting()
                || (emergency ? caster.mana().current() : caster.mana().routineBudget()) < SKILL.manaCost()
                || !available() || !canCast() || focus == null
                || !(caster.level() instanceof ServerLevel level)
                || level.getGameTime() < (emergency ? nextEmergencyScan : nextScan)
                || !candidate(level, focus)) return false;
        if (emergency) nextEmergencyScan = level.getGameTime() + 10;
        else nextScan = level.getGameTime() + 10;
        List<LivingEntity> enemies = level.getEntitiesOfClass(LivingEntity.class,
                caster.getBoundingBox().inflate(20), target -> candidate(level, target));
        enemies.sort(Comparator.comparingDouble((LivingEntity target) -> caster.distanceToSqr(target))
                .thenComparing(Entity::getUUID));
        if (enemies.size() > 32) enemies = new ArrayList<>(enemies.subList(0, 32));
        Vec3 selected = null;
        List<Site> validSites = List.of();
        int best = 0;
        for (LivingEntity enemy : enemies) {
            if (emergency && (caster.distanceToSqr(enemy) > RADIUS * RADIUS || !TravelerStun.canControl(enemy))) continue;
            BlockHitResult ground = ground(level, enemy.position().add(0, 0.1, 0), enemy.position().add(0, -6, 0));
            if (ground == null) continue;
            Vec3 origin = ground.getLocation();
            if (caster.distanceToSqr(origin) > TravelerRangedCombat.RANGE_SQUARED) continue;
            int count = 0;
            for (LivingEntity target : enemies) {
                if (emergency && (caster.distanceToSqr(target) > RADIUS * RADIUS || !TravelerStun.canControl(target))) continue;
                if (eligible(level, origin, target)) count++;
            }
            if (count <= best || emergency && count < 2) continue;
            List<Site> candidateSites = findSites(level, origin);
            selected = origin;
            validSites = candidateSites;
            best = count;
        }
        if (selected == null || !caster.mana().trySpend(SKILL.manaCost())) return false;

        world = level;
        center = selected;
        sites.clear();
        sites.addAll(validSites);
        controlled.clear();
        start = level.getGameTime();
        casting = true;
        resolved = false;
        power = caster.mana().spellPower();
        cooldown = SKILL.cooldownSeconds() * 20;
        caster.getNavigation().stop();
        caster.getLookControl().setLookAt(center.x, center.y, center.z, 90, 60);
        sync();
        return true;
    }

    private boolean candidate(ServerLevel level, LivingEntity target) {
        return caster.distanceToSqr(target) <= TravelerRangedCombat.RANGE_SQUARED && validTarget(level, target);
    }

    private boolean validTarget(ServerLevel level, LivingEntity target) {
        return target.isAlive() && !target.isRemoved() && !target.isInvulnerable() && target.level() == level
                && caster.getCombat().canAffectWithSkill(target)
                && level.isPositionEntityTicking(target.blockPosition())
                && caster.getMovement().isWithinCombatBoundary(target.position())
                && caster.getMovement().hasLoadedSightArea(caster, target) && caster.hasLineOfSight(target);
    }

    private boolean loadedPath(ServerLevel level, Vec3 from, Vec3 to) {
        int minX = BlockPos.containing(from).getX() >> 4;
        int maxX = BlockPos.containing(to).getX() >> 4;
        int minZ = BlockPos.containing(from).getZ() >> 4;
        int maxZ = BlockPos.containing(to).getZ() >> 4;
        for (int x = Math.min(minX, maxX); x <= Math.max(minX, maxX); x++) {
            for (int z = Math.min(minZ, maxZ); z <= Math.max(minZ, maxZ); z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private BlockHitResult ground(ServerLevel level, Vec3 from, Vec3 to) {
        if (!loadedPath(level, from, to)) return null;
        BlockHitResult hit = level.clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
        Vec3 position = hit.getLocation();
        BlockPos block = BlockPos.containing(position);
        return hit.getType() == HitResult.Type.BLOCK && !hit.isInside() && hit.getDirection() == Direction.UP
                && level.isPositionEntityTicking(block) && level.getWorldBorder().isWithinBounds(block)
                && caster.getMovement().isWithinCombatBoundary(position) ? hit : null;
    }

    private List<Site> findSites(ServerLevel level, Vec3 origin) {
        List<Site> result = new ArrayList<>(6);
        for (int i = 0; i < SITE_ANGLES.length; i++) {
            double angle = Math.toRadians(SITE_ANGLES[i]);
            Vec3 top = origin.add(RADIUS * Math.cos(angle), RADIUS, RADIUS * Math.sin(angle));
            Vec3 bottom = origin.add(RADIUS * Math.cos(angle), -RADIUS, RADIUS * Math.sin(angle));
            if (!level.isPositionEntityTicking(BlockPos.containing(top))
                    || !level.isPositionEntityTicking(BlockPos.containing(bottom))) continue;
            BlockHitResult ground = ground(level, top, bottom);
            if (ground == null) continue;
            Vec3 position = ground.getLocation();
            Vec3 from = origin.add(0, 0.25, 0);
            Vec3 to = position.add(0, 0.25, 0);
            if (!loadedPath(level, from, to)) continue;
            HitResult sight = level.clip(new ClipContext(from, to,
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster));
            if (sight.getType() != HitResult.Type.MISS) continue;
            result.add(new Site(i, position));
        }
        return result;
    }

    void tick() {
        if (cooldown > 0) cooldown--;
        if (start < 0) return;
        if (world != caster.level() || !available() || !world.isPositionEntityTicking(BlockPos.containing(center))) {
            clearState();
            return;
        }
        long age = world.getGameTime() - start;
        if (casting && !canCast()) {
            if (!resolved) {
                clearState();
                return;
            }
            casting = false;
            sync();
        }
        if (casting) caster.getLookControl().setLookAt(center.x, center.y, center.z, 90, 60);
        if (!resolved && age >= IMPACT_TICK) resolve();
        if (casting && age >= CAST_TICKS) {
            casting = false;
            sync();
        }
        if (resolved) refreshControlledTargets();
        if (age >= EFFECT_TICKS) clearState();
    }

    private void resolve() {
        BlockHitResult support = ground(world, center.add(0, 0.1, 0), center.add(0, -0.1, 0));
        if (support == null || support.getLocation().distanceToSqr(center) > 1.0E-6) {
            clearState();
            return;
        }
        List<Site> validSites = findSites(world, center);
        sites.removeIf(site -> !validSites.contains(site));
        resolved = true;
        controlled.clear();
        float damage = power * 1.20F;
        long now = world.getGameTime();
        List<LivingEntity> targets = world.getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(center, center).inflate(RADIUS), this::eligible);
        targets.sort(Comparator.comparing(Entity::getUUID));
        for (LivingEntity target : targets) {
            if (!eligible(target)) continue;
            boolean hit = TravelerPlague.pulse(caster, target, damage);
            if (start < 0) return;
            if (!hit || !target.isAlive()) continue;
            boolean root = TravelerStun.canControl(target);
            addMark(target, root, now);
            if (root) controlled.add(target.getId());
        }
        sync();
    }

    private boolean eligible(LivingEntity target) {
        return eligible(world, center, target);
    }

    private boolean eligible(ServerLevel level, Vec3 origin, LivingEntity target) {
        if (target.distanceToSqr(origin) > RADIUS * RADIUS || !validTarget(level, target)) return false;
        Vec3 from = origin.add(0, 0.25, 0);
        Vec3 to = target.getBoundingBox().getCenter();
        return loadedPath(level, from, to) && level.clip(new ClipContext(from, to,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster)).getType() == HitResult.Type.MISS;
    }

    private void refreshControlledTargets() {
        long now = world.getGameTime();
        boolean changed = controlled.removeIf(id -> !(world.getEntity(id) instanceof Mob mob)
                || !TravelerStun.canControl(mob) || !hasRoot(mob, caster.getUUID(), now));
        if (changed) sync();
    }

    private void sync() {
        CompoundTag state = new CompoundTag();
        state.putLong("Start", start);
        state.putBoolean("Casting", casting);
        if (center != null) {
            state.putDouble("X", center.x);
            state.putDouble("Y", center.y);
            state.putDouble("Z", center.z);
        }
        ListTag encodedSites = new ListTag();
        for (Site site : sites) {
            CompoundTag encoded = new CompoundTag();
            encoded.putInt("Index", site.index());
            encoded.putDouble("X", site.position().x);
            encoded.putDouble("Y", site.position().y);
            encoded.putDouble("Z", site.position().z);
            encodedSites.add(encoded);
        }
        state.put("Sites", encodedSites);
        if (resolved) state.putIntArray("Targets", controlled.stream().mapToInt(Integer::intValue).toArray());
        caster.syncPrison(state);
    }

    void cancelCasting() {
        if (!casting) return;
        if (!resolved) {
            clearState();
            return;
        }
        casting = false;
        sync();
    }

    void clear() {
        clearState();
    }

    private void clearState() {
        var targets = MARKS.entrySet().iterator();
        while (targets.hasNext()) {
            var entry = targets.next();
            if (entry.getValue().remove(caster) == null) continue;
            LivingEntity target = entry.getKey();
            if (entry.getValue().isEmpty()) targets.remove();
            boolean rooted = hasAnyRoot(target, target.level().getGameTime());
            updateRoot(target, rooted);
            if (!rooted && target instanceof Mob mob) ROOT_POSITIONS.remove(mob);
        }
        start = -1;
        casting = resolved = false;
        power = 0;
        world = null;
        center = null;
        sites.clear();
        controlled.clear();
        caster.syncPrison(new CompoundTag());
    }

    private record Mark(long controlUntil, long vulnerableUntil) {}
    private static final java.util.Map<LivingEntity, java.util.Map<TravelerEntity, Mark>> MARKS = new java.util.WeakHashMap<>();
    private static final java.util.Map<Mob, Vec3> ROOT_POSITIONS = new java.util.WeakHashMap<>();

    private void addMark(LivingEntity target, boolean root, long now) {
        MARKS.computeIfAbsent(target, ignored -> new java.util.HashMap<>())
                .put(caster, new Mark(root ? now + ROOT_TICKS : now, now + VULNERABLE_TICKS));
        updateRoot(target, hasAnyRoot(target, now));
        if (root && target instanceof Mob mob) ROOT_POSITIONS.put(mob, mob.position());
    }

    static boolean vulnerable(TravelerEntity caster, LivingEntity target) {
        var sources = MARKS.get(target);
        Mark mark = sources == null ? null : sources.get(caster);
        return mark != null && target.isAlive() && !target.isRemoved() && caster.prison().available()
                && caster.level() == target.level() && mark.vulnerableUntil() > target.level().getGameTime();
    }

    private static boolean hasAnyRoot(LivingEntity target, long now) {
        var sources = MARKS.get(target);
        return target instanceof Mob mob && TravelerStun.canControl(mob) && sources != null
                && sources.entrySet().stream().anyMatch(entry -> entry.getKey().prison().available()
                        && entry.getKey().level() == target.level() && entry.getValue().controlUntil() > now);
    }

    private static boolean hasRoot(Mob target, UUID source, long now) {
        var sources = MARKS.get(target);
        return sources != null && sources.entrySet().stream().anyMatch(entry ->
                entry.getKey().getUUID().equals(source) && entry.getValue().controlUntil() > now);
    }

    @SubscribeEvent
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target.level().isClientSide) return;
        var sources = MARKS.get(target);
        if (sources == null) return;
        long now = target.level().getGameTime();
        sources.entrySet().removeIf(entry -> !target.isAlive() || entry.getValue().vulnerableUntil() <= now
                || entry.getKey().level() != target.level() || !entry.getKey().prison().available());
        if (sources.isEmpty()) MARKS.remove(target);
        else if (!TravelerStun.canControl(target)) {
            sources.replaceAll((caster, mark) -> new Mark(Math.min(mark.controlUntil(), now), mark.vulnerableUntil()));
        }
        boolean rooted = hasAnyRoot(target, now);
        updateRoot(target, rooted);
        if (rooted && target instanceof Mob mob) ROOT_POSITIONS.put(mob, mob.position());
    }

    @SubscribeEvent
    public static void onEntityTickPost(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) return;
        Vec3 origin = ROOT_POSITIONS.remove(mob);
        if (origin == null || !hasAnyRoot(mob, mob.level().getGameTime())) return;
        // Preserve gravity while preventing AI travel and jumping without disabling attacks.
        mob.setPos(origin.x, Math.min(origin.y, mob.getY()), origin.z);
        updateRoot(mob, true);
    }

    private static void updateRoot(LivingEntity target, boolean rooted) {
        if (!(target instanceof Mob mob)) return;
        var speed = mob.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            AttributeModifier existing = speed.getModifier(ROOT_MODIFIER);
            if (rooted && existing == null) {
                speed.addTransientModifier(new AttributeModifier(ROOT_MODIFIER, -1.0,
                        AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            } else if (!rooted && existing != null) {
                speed.removeModifier(ROOT_MODIFIER);
            }
        }
        if (rooted) {
            mob.getNavigation().stop();
            mob.setJumping(false);
            mob.xxa = mob.yya = mob.zza = 0.0F;
            Vec3 motion = mob.getDeltaMovement();
            mob.setDeltaMovement(0, Math.min(0, motion.y), 0);
        }
    }

    @SubscribeEvent
    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        if (event.getEntity() instanceof TravelerEntity caster) caster.prison().clear();
        if (event.getEntity() instanceof LivingEntity target) {
            MARKS.remove(target);
            updateRoot(target, false);
            if (target instanceof Mob mob) ROOT_POSITIONS.remove(mob);
        }
    }

    @SubscribeEvent
    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        MARKS.clear();
        ROOT_POSITIONS.clear();
    }
}
