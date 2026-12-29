package com.traveler.entity;

import com.traveler.TravelerMod;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.Pose;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerExperience {
    private static final int NORMAL_EXPERIENCE = 12;
    private static final int ELITE_EXPERIENCE = 24;
    private static final int BOSS_EXPERIENCE = 60;
    private static final int MAX_POOL_PARTICIPANTS = 4;
    private static final int CONTRIBUTION_TIMEOUT_TICKS = 100;
    private static final String SETTLED_KEY = "traveler:experience_settled";
    private static final String PURSUIT_SETTLED_KEY = "traveler:pursuit_settled";
    private static final TagKey<EntityType<?>> BOSSES = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "experience_bosses"));
    private static final TagKey<EntityType<?>> COMMON_BOSSES = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("c", "bosses"));
    private static final TagKey<EntityType<?>> ELITES = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "experience_elites"));
    private static final Map<LivingEntity, Map<UUID, Long>> CONTRIBUTIONS = new WeakHashMap<>();
    private static final String HARVEST_SETTLED_KEY = "traveler:harvest_settled";
    private static final Map<LivingEntity, Map<UUID, Long>> HARVEST_HITS = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID, Long>> BERSERKER_HITS = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> PENDING_DEATHS = new IdentityHashMap<>();
    private static final Map<LivingEntity, UUID> KILLERS = new WeakHashMap<>();
    private static long remainderCursor;

    private TravelerExperience() {
    }

    private record FinalHit(net.minecraft.world.damagesource.DamageSource source, UUID killer, ContractRules.Result result) {}
    private static final Map<LivingEntity, FinalHit> FINAL_HITS = new IdentityHashMap<>();
    private static final Map<LivingEntity, FinalHit> CONTRACTS = new IdentityHashMap<>();

    public static void beforeDamage(LivingDamageEvent.Pre event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel)) return;
        FINAL_HITS.remove(victim);
        if (event.getNewDamage() < victim.getHealth() || !victim.isAlive()) return;
        TravelerEntity caster = TravelerCombatEvents.combatant(event.getSource().getEntity());
        if (caster == null || !caster.isAlive() || !caster.isRecruited() || !caster.mana().isCaster()
                || TravelerRoster.isStaleDeployment(caster) || !caster.getCombat().isAllowedTarget(victim)
                || !hostile(caster, victim) || !caster.getMovement().isWithinCombatBoundary(caster.position())
                || !caster.getMovement().isWithinCombatBoundary(victim)) return;
        if (caster.legion().full(net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(victim.getType()).toString())) return;
        ContractRules.Result result = ContractRules.snapshot(victim);
        if (result != null) FINAL_HITS.put(victim, new FinalHit(event.getSource(), caster.getUUID(), result));
    }

    public static void onDamage(LivingDamageEvent.Post event) {
        boolean rangerDamage = event.getEntity() instanceof TravelerEntity defender && defender.getProgression().isRanger()
                || event.getSource().getEntity() instanceof TravelerEntity source && source.getProgression().isRanger();
        if (!(event.getEntity().level() instanceof ServerLevel)
                || event.getNewDamage() <= 0.0F && (!rangerDamage
                        || event.getReduction(net.neoforged.neoforge.common.damagesource.DamageContainer.Reduction.ABSORPTION) <= 0.0F)
                || !(event.getSource().getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        LivingEntity victim = event.getEntity();
        TravelerEntity source = TravelerCombatEvents.combatant(attacker);
        TravelerEntity defender = TravelerCombatEvents.combatant(victim);
        if (source != null) {
            recordContribution(source, victim);
            if (event.getNewDamage() > 0.0F && canHarvest(source) && source.getCombat().isAllowedTarget(victim)
                    && source.getMovement().isWithinCombatBoundary(source.position())
                    && source.getMovement().isWithinCombatBoundary(victim)
                    && hostile(source, victim) && !victim.getPersistentData().getBoolean(HARVEST_SETTLED_KEY)) {
                long now = victim.level().getGameTime();
                Map<UUID, Long> hits = HARVEST_HITS.computeIfAbsent(victim, ignored -> new HashMap<>());
                hits.values().removeIf(tick -> now - tick >= CONTRIBUTION_TIMEOUT_TICKS);
                hits.put(source.getUUID(), now);
            }
        }
        if (defender != null) recordContribution(defender, attacker);
    }

    private static boolean canHarvest(TravelerEntity traveler) {
        return traveler.isAlive() && traveler.isRecruited() && traveler.mana().isCaster()
                && traveler.getProgression().getLevel() >= NecromancerAbility.SOUL_HARVEST.unlockLevel()
                && !TravelerRoster.isStaleDeployment(traveler);
    }

    private static boolean hostile(TravelerEntity traveler, LivingEntity target) {
        if (target.getType() == EntityType.ZOMBIFIED_PIGLIN && traveler.mana().isCaster()) {
            return traveler.getCombat().isCounterThreat(target);
        }
        return traveler.getCombat().isHostile(target);
    }

    public static void recordContribution(TravelerEntity traveler, LivingEntity target) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isRecruited() || !traveler.isAlive()
                || !traveler.getCombat().isAllowedTarget(target) || !hostile(traveler, target)
                || !traveler.getMovement().isWithinCombatBoundary(traveler.position())
                || !traveler.getMovement().isWithinCombatBoundary(target)
                || target.getPersistentData().getBoolean(SETTLED_KEY)) {
            return;
        }
        long now = level.getGameTime();
        Map<UUID, Long> participants = CONTRIBUTIONS.computeIfAbsent(target, ignored -> new HashMap<>());
        participants.values().removeIf(tick -> now - tick >= CONTRIBUTION_TIMEOUT_TICKS);
        participants.put(traveler.getUUID(), now);
    }

    public static void recordBerserkerHit(TravelerEntity traveler, LivingEntity victim) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isAlive() || !traveler.isRecruited()
                || !traveler.getProgression().isBerserker(14) || !traveler.getCombat().isAllowedTarget(victim)
                || !traveler.getMovement().isWithinCombatBoundary(traveler.position())
                || !traveler.getMovement().isWithinCombatBoundary(victim)
                || victim.getPersistentData().getBoolean(PURSUIT_SETTLED_KEY)) return;
        long now = level.getGameTime();
        Map<UUID, Long> hits = BERSERKER_HITS.computeIfAbsent(victim, ignored -> new HashMap<>());
        hits.values().removeIf(tick -> now - tick >= CONTRIBUTION_TIMEOUT_TICKS);
        hits.put(traveler.getUUID(), now);
        if (victim.isDeadOrDying()) PENDING_DEATHS.putIfAbsent(victim, now);
    }

    public static void onDeath(LivingDeathEvent event) {
        LivingEntity victim = event.getEntity();
        if (!(victim.level() instanceof ServerLevel level)) return;
        TravelerSwarm.noteDeath(victim, level.getGameTime());
        FinalHit hit = FINAL_HITS.remove(victim);
        CONTRACTS.remove(victim);
        if (hit != null && hit.source() == event.getSource()) {
            CONTRACTS.put(victim, hit);
            PENDING_DEATHS.putIfAbsent(victim, level.getGameTime());
        }
        if (TravelerServants.isServant(victim)) {
            PENDING_DEATHS.putIfAbsent(victim, level.getGameTime());
            return;
        }
        if (HARVEST_HITS.containsKey(victim)) PENDING_DEATHS.putIfAbsent(victim, level.getGameTime());
        if (CONTRIBUTIONS.containsKey(victim) && !victim.getPersistentData().getBoolean(SETTLED_KEY)
                || BERSERKER_HITS.containsKey(victim) && !victim.getPersistentData().getBoolean(PURSUIT_SETTLED_KEY)) {
            TravelerEntity killer = TravelerCombatEvents.combatant(event.getSource().getEntity());
            if (killer == null || !hostile(killer, victim)) KILLERS.remove(victim);
            else KILLERS.put(victim, killer.getUUID());
            PENDING_DEATHS.putIfAbsent(victim, level.getGameTime());
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel) || !(event.getEntity() instanceof Mob mob)) return;
        TravelerEntity caster = TravelerServants.caster(mob);
        if (caster == null) return;
        PENDING_DEATHS.remove(mob);
        if (mob.getRemovalReason() == Entity.RemovalReason.KILLED || mob.isDeadOrDying()
                && (mob.getPose() == Pose.DYING || mob.deathTime > 0)) {
            settleServantDeath(mob, caster);
        } else {
            caster.legion().onLeave(mob);
        }
    }

    private static void settleServantDeath(Mob mob, TravelerEntity caster) {
        if (mob.getPersistentData().getBoolean(SETTLED_KEY)) return;
        mob.getPersistentData().putBoolean(SETTLED_KEY, true);
        caster.legion().onDeath(mob);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        FINAL_HITS.clear();
        if (PENDING_DEATHS.isEmpty()) return;
        Map<LivingEntity, Long> pending = new IdentityHashMap<>(PENDING_DEATHS);
        PENDING_DEATHS.clear();
        for (Map.Entry<LivingEntity, Long> entry : pending.entrySet()) {
            LivingEntity victim = entry.getKey();
            // Airborne dragons restore one health before their committed death flight.
            boolean dyingDragon = victim instanceof EnderDragon dragon
                    && dragon.getPhaseManager().getCurrentPhase().getPhase() == EnderDragonPhase.DYING;
            if (victim.level() instanceof ServerLevel level && level.getServer() == event.getServer()
                    && (dyingDragon || victim.isDeadOrDying() && (victim.getPose() == Pose.DYING || victim.deathTime > 0
                            || victim.getRemovalReason() == Entity.RemovalReason.KILLED))) {
                settle(level, victim, entry.getValue());
            } else {
                CONTRACTS.remove(victim);
                KILLERS.remove(victim);
            }
        }
    }

    private static void settle(ServerLevel level, LivingEntity victim, long deathTick) {
        if (victim instanceof Mob mob && TravelerServants.isServant(mob)) {
            TravelerEntity caster = TravelerServants.caster(mob);
            if (caster != null) settleServantDeath(mob, caster);
            return;
        }
        Map<UUID, Long> harvestHits = HARVEST_HITS.remove(victim);
        if (harvestHits != null && !victim.getPersistentData().getBoolean(HARVEST_SETTLED_KEY)) {
            victim.getPersistentData().putBoolean(HARVEST_SETTLED_KEY, true);
            harvestHits.forEach((uuid, lastHit) -> {
                if (deathTick - lastHit < CONTRIBUTION_TIMEOUT_TICKS
                        && level.getEntity(uuid) instanceof TravelerEntity traveler && canHarvest(traveler)) {
                    traveler.mana().onSoulHarvest();
                }
            });
        }
        Map<UUID, Long> hits = BERSERKER_HITS.remove(victim);
        if (hits != null && !victim.getPersistentData().getBoolean(PURSUIT_SETTLED_KEY)) {
            victim.getPersistentData().putBoolean(PURSUIT_SETTLED_KEY, true);
            hits.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry -> {
                if (deathTick - entry.getValue() < CONTRIBUTION_TIMEOUT_TICKS
                        && level.getEntity(entry.getKey()) instanceof TravelerEntity traveler
                        && traveler.isAlive() && traveler.isRecruited() && traveler.getCombat().isAllowedTarget(victim)
                        && traveler.getMovement().isWithinCombatBoundary(traveler.position())
                        && traveler.getMovement().isWithinCombatBoundary(victim)) {
                    traveler.getBerserkerSkills().recordEnemyDeath();
                }
            });
        }
        FinalHit hit = CONTRACTS.remove(victim);
        if (hit != null && !victim.getPersistentData().getBoolean(SETTLED_KEY)
                && !victim.getPersistentData().getBoolean("traveler:contract_settled")
                && level.getEntity(hit.killer()) instanceof TravelerEntity caster && caster.isAlive()
                && caster.isRecruited() && caster.mana().isCaster() && !TravelerRoster.isStaleDeployment(caster)
                && caster.getMovement().isWithinCombatBoundary(caster.position())
                && caster.getMovement().isWithinCombatBoundary(victim)) {
            victim.getPersistentData().putBoolean("traveler:contract_settled", true);
            hit.result().submit(caster);
        }
        Map<UUID, Long> contributions = CONTRIBUTIONS.remove(victim);
        UUID killer = KILLERS.remove(victim);
        if (contributions == null || victim.getPersistentData().getBoolean(SETTLED_KEY)) {
            return;
        }
        victim.getPersistentData().putBoolean(SETTLED_KEY, true);
        List<TravelerEntity> participants = new ArrayList<>();
        contributions.forEach((uuid, lastContribution) -> {
            if (deathTick - lastContribution < CONTRIBUTION_TIMEOUT_TICKS
                    && level.getEntity(uuid) instanceof TravelerEntity traveler && traveler.isAlive()
                    && traveler.isRecruited() && traveler.getCombat().isAllowedTarget(victim)
                    && (traveler.getCombat().isHostile(victim)
                            || victim.getType() == EntityType.ZOMBIFIED_PIGLIN && traveler.mana().isCaster())) {
                participants.add(traveler);
            }
        });
        if (participants.isEmpty()) {
            return;
        }
        participants.sort(Comparator.comparing(TravelerEntity::getUUID));
        int count = participants.size();
        int pool = baseExperience(victim) * Math.min(count, MAX_POOL_PARTICIPANTS);
        int each = pool / count;
        int remainder = pool % count;
        int start = (int) Math.floorMod(remainderCursor++, (long) count);
        for (int i = 0; i < count; i++) {
            int rotatedIndex = Math.floorMod(i - start, count);
            TravelerEntity traveler = participants.get(i);
            traveler.getProgression().awardCombatExperience(each + (rotatedIndex < remainder ? 1 : 0));
            traveler.getRangedCombat().recordEnemyDeath(killer != null && killer.equals(traveler.getUUID()));
            traveler.getBiography().recordKill(level, victim, traveler, participants);
            traveler.syncBiography();
            if (isBoss(victim)) {
                traveler.speakToOwner(TravelerSpeech.Category.BOSS);
            } else if (isElite(victim)) {
                traveler.speakToOwner(TravelerSpeech.Category.ELITE);
            }
        }
    }

    public static boolean isBoss(LivingEntity entity) {
        return entity.getType().is(BOSSES) || entity.getType().is(COMMON_BOSSES);
    }

    public static boolean isElite(LivingEntity entity) {
        return entity.getType().is(ELITES) || entity.getMaxHealth() > 20.0F;
    }

    private static int baseExperience(LivingEntity victim) {
        if (isBoss(victim)) {
            return BOSS_EXPERIENCE;
        }
        return isElite(victim) ? ELITE_EXPERIENCE : NORMAL_EXPERIENCE;
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        FINAL_HITS.clear();
        CONTRACTS.clear();
        CONTRIBUTIONS.clear();
        HARVEST_HITS.clear();
        BERSERKER_HITS.clear();
        PENDING_DEATHS.clear();
        KILLERS.clear();
        remainderCursor = 0;
    }
}
