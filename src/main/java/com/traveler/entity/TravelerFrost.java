package com.traveler.entity;

import com.traveler.TravelerNetwork;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Server-authoritative frost state, tracked separately for every caster and target.
 * Layers refresh the frost duration only; scheduled freeze and chill-recovery clocks are never reset.
 */
public final class TravelerFrost {
    public static final int MAX_LAYERS = 6;
    public static final int DURATION_TICKS = 120;
    public static final int DEEP_CHILL_LAYERS = 3;
    public static final int FREEZE_TICKS = 30;
    public static final int TOMB_FREEZE_TICKS = 40;
    public static final int CHILL_TICKS = 60;
    public static final int ECHO_TICKS = 40;
    public static final int SPREAD_TICKS = 20;
    public static final double SLOW_PER_LAYER = 0.05;
    public static final double DEEP_CHILL_ATTACK_SLOW = 0.30;
    public static final double SPREAD_SLOW = 0.10;

    private static final ResourceLocation SLOW_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_slow");
    private static final ResourceLocation DEEP_CHILL_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_deep_chill");
    private static final ResourceLocation SPREAD_SLOW_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_spread_slow");
    private static final ResourceLocation SPIKE_SLOW_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_spike_slow");
    private static final ResourceLocation DOMAIN_SLOW_MODIFIER =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_domain_slow");
    public static final double DOMAIN_RADIUS = 3.0;
    public static final double DOMAIN_BASE_SLOW = 0.10;
    public static final double DOMAIN_FROSTED_SLOW = 0.20;
    private static final String CONTROLLED_KEY = "traveler:frost_controlled";
    private static final String ORIGINAL_NO_AI_KEY = "traveler:frost_original_no_ai";

    private static final Map<LivingEntity, TargetState> STATES = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID, SyncedState>> SYNCED = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> SPREAD_UNTIL = new WeakHashMap<>();
    private static final Map<LivingEntity, Long> SPIKE_UNTIL = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID, Double>> DOMAIN = new WeakHashMap<>();
    private static final Map<TravelerEntity, Set<LivingEntity>> DOMAIN_TARGETS = new WeakHashMap<>();
    private static final Set<Mob> PASSIVE_TICKS = Collections.newSetFromMap(new WeakHashMap<>());

    private static final class CasterState {
        int layers;
        long frostExpiresAt;
        long frozenUntil;
        long chillUntil;
        long echoUntil;
    }

    private static final class TargetState {
        final Map<UUID, CasterState> casters = new HashMap<>();
    }

    private record SyncedState(int layers, long frozenUntil, long chillUntil, long echoUntil) {
    }

    public record Shatter(int layers, boolean unfroze) {
        public static final Shatter NONE = new Shatter(0, false);
    }

    private TravelerFrost() {
    }

    private static boolean allowedTarget(TravelerEntity caster, LivingEntity target) {
        return caster != null && target != null && target.level() == caster.level()
                && target.isAlive() && !target.isRemoved() && caster.isAlive() && !caster.isRemoved()
                && caster.isRecruited() && caster.getProgression().isFrostMage()
                && caster.getCombat().isLegalTarget(target)
                && !(target instanceof TravelerEntity)
                && caster.getMovement().isWithinCombatBoundary(target);
    }

    private static int activeLayers(CasterState state, long now) {
        if (state == null) {
            return 0;
        }
        if (state.frozenUntil > now) {
            return state.layers;
        }
        return state.frostExpiresAt > now ? state.layers : 0;
    }

    private static void spreadChill(TravelerEntity caster, LivingEntity target, long now) {
        if (!caster.getProgression().isFrostMage(2)) {
            return;
        }
        var nearby = target.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.5),
                enemy -> enemy != target && enemy != caster && caster.getCombat().isLegalTarget(enemy)
                        && !(enemy instanceof TravelerEntity)
                        && caster.getMovement().isWithinCombatBoundary(enemy)
                        && enemy.distanceToSqr(target) <= 6.25);
        nearby.sort(java.util.Comparator.comparingDouble(enemy -> enemy.distanceToSqr(target)));
        for (int i = 0; i < Math.min(2, nearby.size()); i++) {
            applySpreadSlow(nearby.get(i), now + SPREAD_TICKS);
        }
    }

    public static void applySpreadSlow(LivingEntity target, long until) {
        if (target == null || target.level().isClientSide || !target.isAlive() || target.isRemoved()) {
            return;
        }
        SPREAD_UNTIL.merge(target, until, Math::max);
        refreshSpread(target, target.level().getGameTime());
    }

    private static void refreshSpread(LivingEntity target, long now) {
        Long until = SPREAD_UNTIL.get(target);
        if (until == null) {
            return;
        }
        if (until <= now || !target.isAlive() || target.isRemoved()) {
            SPREAD_UNTIL.remove(target);
            removeSpreadModifier(target);
            return;
        }
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            setModifier(speed, SPREAD_SLOW_MODIFIER, -SPREAD_SLOW);
        }
    }

    private static void removeSpreadModifier(LivingEntity target) {
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SPREAD_SLOW_MODIFIER) != null) {
            speed.removeModifier(SPREAD_SLOW_MODIFIER);
        }
    }

    private static void clearSpread(LivingEntity target) {
        SPREAD_UNTIL.remove(target);
        removeSpreadModifier(target);
    }

    /** Ice Spikes slow: 40% for two seconds, extended by one second with Frost Focus. */
    public static void applySpikeSlow(LivingEntity target, long until) {
        if (target == null || target.level().isClientSide || !target.isAlive() || target.isRemoved()) {
            return;
        }
        SPIKE_UNTIL.merge(target, until, Math::max);
        refreshSpikeSlow(target, target.level().getGameTime());
    }

    private static void refreshSpikeSlow(LivingEntity target, long now) {
        Long until = SPIKE_UNTIL.get(target);
        if (until == null) {
            return;
        }
        if (until <= now || !target.isAlive() || target.isRemoved()) {
            SPIKE_UNTIL.remove(target);
            removeSpikeSlowModifier(target);
            return;
        }
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            setModifier(speed, SPIKE_SLOW_MODIFIER, -0.40);
        }
    }

    private static void removeSpikeSlowModifier(LivingEntity target) {
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SPIKE_SLOW_MODIFIER) != null) {
            speed.removeModifier(SPIKE_SLOW_MODIFIER);
        }
    }

    private static void clearSpikeSlow(LivingEntity target) {
        SPIKE_UNTIL.remove(target);
        removeSpikeSlowModifier(target);
    }

    /** Level 14 Permafrost Field: a light radius-3 slow that grows when the enemy carries this mage's frost. */
    public static void tickDomain(TravelerEntity caster) {
        if (caster == null || caster.level().isClientSide) {
            return;
        }
        boolean active = caster.getProgression().isFrostMage(14) && caster.isAlive() && !caster.isRemoved()
                && caster.isRecruited();
        Set<LivingEntity> current = new HashSet<>();
        if (active) {
            for (LivingEntity enemy : caster.level().getEntitiesOfClass(LivingEntity.class,
                    caster.getBoundingBox().inflate(DOMAIN_RADIUS),
                    candidate -> candidate != caster && !(candidate instanceof TravelerEntity)
                            && caster.getCombat().isLegalTarget(candidate)
                            && caster.getMovement().isWithinCombatBoundary(candidate)
                            && candidate.distanceToSqr(caster) <= DOMAIN_RADIUS * DOMAIN_RADIUS)) {
                double amount = layers(caster, enemy) > 0 ? DOMAIN_FROSTED_SLOW : DOMAIN_BASE_SLOW;
                Map<UUID, Double> contributions = DOMAIN.computeIfAbsent(enemy, ignored -> new HashMap<>());
                Double previous = contributions.put(caster.getUUID(), amount);
                if (previous == null || previous != amount) {
                    refreshDomain(enemy);
                }
                current.add(enemy);
            }
        }
        Set<LivingEntity> previous = DOMAIN_TARGETS.put(caster, current);
        if (previous != null) {
            for (LivingEntity enemy : previous) {
                if (current.contains(enemy)) {
                    continue;
                }
                Map<UUID, Double> contributions = DOMAIN.get(enemy);
                if (contributions != null && contributions.remove(caster.getUUID()) != null) {
                    refreshDomain(enemy);
                }
            }
        }
        if (current.isEmpty()) {
            DOMAIN_TARGETS.remove(caster);
        }
    }

    public static void clearDomain(TravelerEntity caster) {
        if (caster == null) {
            return;
        }
        Set<LivingEntity> previous = DOMAIN_TARGETS.remove(caster);
        if (previous == null) {
            return;
        }
        for (LivingEntity enemy : previous) {
            Map<UUID, Double> contributions = DOMAIN.get(enemy);
            if (contributions != null && contributions.remove(caster.getUUID()) != null) {
                refreshDomain(enemy);
            }
        }
    }

    private static void refreshDomain(LivingEntity target) {
        Map<UUID, Double> contributions = DOMAIN.get(target);
        double amount = 0.0;
        if (contributions != null) {
            for (double value : contributions.values()) {
                amount = Math.max(amount, value);
            }
            if (contributions.isEmpty()) {
                DOMAIN.remove(target);
            }
        }
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed == null) {
            return;
        }
        if (amount <= 0.0 || !target.isAlive() || target.isRemoved()) {
            removeDomainModifier(target);
            return;
        }
        setModifier(speed, DOMAIN_SLOW_MODIFIER, -amount);
    }

    private static void removeDomainModifier(LivingEntity target) {
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(DOMAIN_SLOW_MODIFIER) != null) {
            speed.removeModifier(DOMAIN_SLOW_MODIFIER);
        }
    }

    public static int apply(TravelerEntity caster, LivingEntity target, int amount) {
        if (amount <= 0 || target == null || target.level().isClientSide
                || !allowedTarget(caster, target)) {
            return 0;
        }
        long now = target.level().getGameTime();
        TargetState targetState = STATES.computeIfAbsent(target, ignored -> new TargetState());
        CasterState state = targetState.casters.get(caster.getUUID());
        if (state != null && state.chillUntil > now) {
            return 0;
        }
        if (state != null && state.frozenUntil > now) {
            return state.layers;
        }
        int current = state != null && state.frostExpiresAt > now ? state.layers : 0;
        if (state == null) {
            state = new CasterState();
            targetState.casters.put(caster.getUUID(), state);
        }
        state.layers = Math.min(MAX_LAYERS, current + amount);
        state.frostExpiresAt = now + DURATION_TICKS;
        if (state.layers >= MAX_LAYERS && state.frozenUntil <= now && TravelerStun.canControl(target)) {
            state.frozenUntil = now + FREEZE_TICKS;
        }
        if (state.layers > current) {
            spreadChill(caster, target, now);
        }
        refresh(target, now);
        sync(target);
        return state.layers;
    }

    /** Tomb of Frost: sets the caster's layers to six and freezes a controllable target for the given time. */
    public static int tombMark(TravelerEntity caster, LivingEntity target, int freezeTicks) {
        if (freezeTicks <= 0 || target == null || target.level().isClientSide
                || !allowedTarget(caster, target)) {
            return 0;
        }
        long now = target.level().getGameTime();
        TargetState targetState = STATES.computeIfAbsent(target, ignored -> new TargetState());
        CasterState state = targetState.casters.get(caster.getUUID());
        if (state != null && state.chillUntil > now) {
            return 0;
        }
        if (state == null) {
            state = new CasterState();
            targetState.casters.put(caster.getUUID(), state);
        }
        int previous = activeLayers(state, now);
        state.layers = MAX_LAYERS;
        state.frostExpiresAt = now + DURATION_TICKS;
        if (state.frozenUntil <= now && TravelerStun.canControl(target)) {
            state.frozenUntil = now + freezeTicks;
        }
        if (previous < MAX_LAYERS) {
            spreadChill(caster, target, now);
        }
        refresh(target, now);
        sync(target);
        return state.layers;
    }

    /** Level 1 Frost Mark: 35% chance for one extra frost layer on an eligible hit. */
    public static int rollFrostMark(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide
                || !caster.getProgression().isFrostMage(1) || !allowedTarget(caster, target)) {
            return 0;
        }
        if (target.getRandom().nextFloat() >= 0.35F) {
            return 0;
        }
        return apply(caster, target, 1);
    }

    /** Level 9 Frost Core: 35% chance for one extra frost layer on an eligible hit. */
    public static int rollFrostCore(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide
                || !caster.getProgression().isFrostMage(9) || !allowedTarget(caster, target)) {
            return 0;
        }
        if (target.getRandom().nextFloat() >= 0.35F) {
            return 0;
        }
        return apply(caster, target, 1);
    }

    public static int layers(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide) {
            return 0;
        }
        TargetState targetState = STATES.get(target);
        return targetState == null ? 0
                : activeLayers(targetState.casters.get(caster.getUUID()), target.level().getGameTime());
    }

    public static boolean deepChill(TravelerEntity caster, LivingEntity target) {
        int layers = layers(caster, target);
        return layers >= DEEP_CHILL_LAYERS && layers < MAX_LAYERS;
    }

    public static boolean isFrozen(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide) {
            return false;
        }
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return false;
        }
        CasterState state = targetState.casters.get(caster.getUUID());
        return state != null && state.frozenUntil > target.level().getGameTime();
    }

    public static boolean isFrozen(LivingEntity target) {
        if (target == null || target.level().isClientSide) {
            return false;
        }
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return false;
        }
        long now = target.level().getGameTime();
        for (CasterState state : targetState.casters.values()) {
            if (state.frozenUntil > now) {
                return true;
            }
        }
        return false;
    }

    public static int frozenRemaining(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide) {
            return 0;
        }
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return 0;
        }
        CasterState state = targetState.casters.get(caster.getUUID());
        if (state == null) {
            return 0;
        }
        return (int) Math.max(0L, state.frozenUntil - target.level().getGameTime());
    }

    public static boolean isChilling(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide) {
            return false;
        }
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return false;
        }
        CasterState state = targetState.casters.get(caster.getUUID());
        return state != null && state.chillUntil > target.level().getGameTime();
    }

    /** Consumes only this caster's layers, ends this caster's freeze and starts chill recovery. */
    public static Shatter shatter(TravelerEntity caster, LivingEntity target) {
        if (caster == null || target == null || target.level().isClientSide
                || target.level() != caster.level() || !target.isAlive() || !caster.isAlive()
                || !caster.getProgression().isFrostMage()) {
            return Shatter.NONE;
        }
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return Shatter.NONE;
        }
        CasterState state = targetState.casters.get(caster.getUUID());
        if (state == null) {
            return Shatter.NONE;
        }
        long now = target.level().getGameTime();
        boolean wasFrozen = state.frozenUntil > now;
        int consumed = activeLayers(state, now);
        if (consumed <= 0 && !wasFrozen) {
            return Shatter.NONE;
        }
        state.layers = 0;
        state.frostExpiresAt = 0;
        state.frozenUntil = 0;
        state.chillUntil = now + CHILL_TICKS;
        if (caster.getProgression().isFrostMage(3) && target.getRandom().nextFloat() < 0.30F) {
            state.echoUntil = now + ECHO_TICKS;
            var nearby = target.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.0),
                    enemy -> enemy != target && caster.getCombat().isLegalTarget(enemy)
                            && !(enemy instanceof TravelerEntity)
                            && caster.getMovement().isWithinCombatBoundary(enemy)
                            && enemy.distanceToSqr(target) <= 4.0);
            nearby.sort(java.util.Comparator.comparingDouble(enemy -> enemy.distanceToSqr(target)));
            for (int i = 0; i < Math.min(3, nearby.size()); i++) {
                applySpreadSlow(nearby.get(i), now + SPREAD_TICKS);
            }
        }
        refresh(target, now);
        sync(target);
        shatterAftermath(caster, target, consumed);
        return new Shatter(consumed, wasFrozen);
    }

    private static void shatterAftermath(TravelerEntity caster, LivingEntity target, int consumed) {
        if (!caster.getProgression().isFrostMage(6)) {
            return;
        }
        var nearby = target.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(2.0),
                enemy -> enemy != target && enemy != caster && !(enemy instanceof TravelerEntity)
                        && caster.getCombat().isLegalTarget(enemy)
                        && caster.getMovement().isWithinCombatBoundary(enemy)
                        && enemy.distanceToSqr(target) <= 4.0
                        && caster.hasLineOfSight(enemy) && caster.getMovement().hasLoadedLineOfSight(enemy));
        nearby.sort(java.util.Comparator.comparingDouble(enemy -> enemy.distanceToSqr(target)));
        float power = caster.mana().spellPower();
        for (int i = 0; i < Math.min(3, nearby.size()); i++) {
            LivingEntity enemy = nearby.get(i);
            if (!TravelerFrostDamage.hurt(caster, enemy, power * 0.20F)) {
                continue;
            }
            caster.mana().recordCombat(enemy);
            caster.getCombat().recordSuccessfulAttack(enemy);
            caster.getSkills().recordEffectiveDamage();
            if (consumed >= 4 && enemy.isAlive()) {
                apply(caster, enemy, 1);
            }
        }
    }

    public static void clearTarget(LivingEntity target) {
        if (target == null || target.level().isClientSide) {
            return;
        }
        STATES.remove(target);
        clearSpread(target);
        clearSpikeSlow(target);
        DOMAIN.remove(target);
        removeDomainModifier(target);
        removeModifiers(target);
        updateControl(target, false);
        sync(target);
    }

    public static void clearCaster(TravelerEntity caster) {
        if (caster == null) {
            return;
        }
        clearDomain(caster);
        UUID casterId = caster.getUUID();
        for (LivingEntity target : new ArrayList<>(STATES.keySet())) {
            TargetState targetState = STATES.get(target);
            if (targetState == null || targetState.casters.remove(casterId) == null) {
                continue;
            }
            refresh(target, target.level().getGameTime());
            sync(target);
        }
    }

    public static void clearAll() {
        for (LivingEntity target : new ArrayList<>(STATES.keySet())) {
            removeModifiers(target);
            updateControl(target, false);
        }
        for (LivingEntity target : new ArrayList<>(SPREAD_UNTIL.keySet())) {
            removeSpreadModifier(target);
        }
        for (LivingEntity target : new ArrayList<>(SPIKE_UNTIL.keySet())) {
            removeSpikeSlowModifier(target);
        }
        for (LivingEntity target : new ArrayList<>(DOMAIN.keySet())) {
            removeDomainModifier(target);
        }
        STATES.clear();
        SYNCED.clear();
        SPREAD_UNTIL.clear();
        SPIKE_UNTIL.clear();
        DOMAIN.clear();
        DOMAIN_TARGETS.clear();
        PASSIVE_TICKS.clear();
    }

    private static void refresh(LivingEntity target, long now) {
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            removeModifiers(target);
            updateControl(target, false);
            return;
        }
        Iterator<Map.Entry<UUID, CasterState>> iterator = targetState.casters.entrySet().iterator();
        while (iterator.hasNext()) {
            CasterState state = iterator.next().getValue();
            if (state.frozenUntil > 0 && state.frozenUntil <= now) {
                // Natural thaw: clear layers and begin chill recovery.
                state.layers = 0;
                state.frostExpiresAt = 0;
                state.frozenUntil = 0;
                state.chillUntil = now + CHILL_TICKS;
            }
            if (state.frozenUntil <= 0 && state.frostExpiresAt > 0 && state.frostExpiresAt <= now) {
                state.layers = 0;
                state.frostExpiresAt = 0;
            }
            if (state.chillUntil > 0 && state.chillUntil <= now) {
                state.chillUntil = 0;
            }
            if (state.echoUntil > 0 && state.echoUntil <= now) {
                state.echoUntil = 0;
            }
            if (state.layers <= 0 && state.frozenUntil <= 0 && state.chillUntil <= 0 && state.echoUntil <= 0) {
                iterator.remove();
            }
        }
        if (targetState.casters.isEmpty()) {
            STATES.remove(target);
            removeModifiers(target);
            updateControl(target, false);
            return;
        }
        int maxLayers = 0;
        boolean frozen = false;
        for (CasterState state : targetState.casters.values()) {
            int active = activeLayers(state, now);
            if (active > maxLayers) {
                maxLayers = active;
            }
            if (state.frozenUntil > now) {
                frozen = true;
            }
        }
        boolean deepChill = maxLayers >= DEEP_CHILL_LAYERS && maxLayers < MAX_LAYERS
                && TravelerStun.canControl(target);
        applyModifiers(target, maxLayers, deepChill);
        updateControl(target, frozen);
    }

    private static void applyModifiers(LivingEntity target, int maxLayers, boolean deepChill) {
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null) {
            setModifier(speed, SLOW_MODIFIER, -Math.min(MAX_LAYERS, maxLayers) * SLOW_PER_LAYER);
        }
        AttributeInstance attack = target.getAttribute(Attributes.ATTACK_SPEED);
        if (attack != null) {
            setModifier(attack, DEEP_CHILL_MODIFIER, deepChill ? -DEEP_CHILL_ATTACK_SLOW : 0.0);
        }
    }

    private static void setModifier(AttributeInstance attribute, ResourceLocation id, double amount) {
        AttributeModifier previous = attribute.getModifier(id);
        if (amount == 0.0) {
            if (previous != null) {
                attribute.removeModifier(id);
            }
            return;
        }
        if (previous != null && previous.amount() == amount
                && previous.operation() == AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL) {
            return;
        }
        if (previous != null) {
            attribute.removeModifier(id);
        }
        attribute.addTransientModifier(new AttributeModifier(id, amount,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }

    private static void removeModifiers(LivingEntity target) {
        AttributeInstance speed = target.getAttribute(Attributes.MOVEMENT_SPEED);
        if (speed != null && speed.getModifier(SLOW_MODIFIER) != null) {
            speed.removeModifier(SLOW_MODIFIER);
        }
        AttributeInstance attack = target.getAttribute(Attributes.ATTACK_SPEED);
        if (attack != null && attack.getModifier(DEEP_CHILL_MODIFIER) != null) {
            attack.removeModifier(DEEP_CHILL_MODIFIER);
        }
    }

    static boolean isControlling(Mob mob) {
        return mob.getPersistentData().getBoolean(CONTROLLED_KEY);
    }

    static boolean originalNoAi(Mob mob) {
        return mob.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY);
    }

    private static void updateControl(LivingEntity target, boolean frozen) {
        if (!(target instanceof Mob mob)) {
            return;
        }
        CompoundTag data = mob.getPersistentData();
        boolean shouldControl = frozen && target.isAlive() && !target.isRemoved()
                && TravelerStun.canControl(mob);
        if (shouldControl) {
            if (!data.getBoolean(CONTROLLED_KEY)) {
                boolean original = TravelerStun.isControlling(mob)
                        ? TravelerStun.originalNoAi(mob) : mob.isNoAi();
                data.putBoolean(ORIGINAL_NO_AI_KEY, original);
                data.putBoolean(CONTROLLED_KEY, true);
            }
            mob.setNoAi(true);
            stopActions(mob);
        } else if (data.getBoolean(CONTROLLED_KEY)) {
            boolean original = data.getBoolean(ORIGINAL_NO_AI_KEY);
            data.remove(CONTROLLED_KEY);
            data.remove(ORIGINAL_NO_AI_KEY);
            mob.setNoAi(original || TravelerStun.isControlling(mob));
        }
    }

    private static void stopActions(Mob entity) {
        if (!entity.isPassenger()) {
            entity.getNavigation().stop();
        }
        entity.stopUsingItem();
        entity.setJumping(false);
        entity.xxa = 0.0F;
        entity.yya = 0.0F;
        entity.zza = 0.0F;
        if (entity instanceof TravelerEntity traveler) {
            traveler.getRangedCombat().interruptByHardControl();
            traveler.getSkills().cancelCasting();
        }
    }

    private static boolean needsPassiveMovement(Mob mob) {
        return mob.isAlive() && !mob.isRemoved() && isControlling(mob) && mob.isNoAi()
                && !mob.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY)
                && !mob.isPassenger() && !mob.isVehicle()
                && !mob.isControlledByLocalInstance() && !TravelerStun.isStunned(mob);
    }

    private static void tickPassiveMovement(Mob mob) {
        stopActions(mob);
        // NoAI also skips vanilla travel; invoke gravity/collision without ticking goals or the brain.
        mob.setNoAi(false);
        try {
            mob.travel(Vec3.ZERO);
        } finally {
            if (isControlling(mob)) {
                mob.setNoAi(true);
            }
        }
    }

    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target.level().isClientSide
                || !(target.level() instanceof ServerLevel level)) {
            return;
        }
        if (target instanceof Mob mob) {
            PASSIVE_TICKS.remove(mob);
        }
        if (SPREAD_UNTIL.containsKey(target)) {
            refreshSpread(target, level.getGameTime());
        }
        if (SPIKE_UNTIL.containsKey(target)) {
            refreshSpikeSlow(target, level.getGameTime());
        }
        tickEntity(target, level);
        if (target instanceof Mob mob && needsPassiveMovement(mob)) {
            PASSIVE_TICKS.add(mob);
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof LivingEntity target) || target.level().isClientSide) {
            return;
        }
        if (target instanceof Mob mob && PASSIVE_TICKS.remove(mob) && needsPassiveMovement(mob)) {
            tickPassiveMovement(mob);
        }
        sync(target);
    }

    private static void tickEntity(LivingEntity target, ServerLevel level) {
        TargetState targetState = STATES.get(target);
        if (targetState == null) {
            return;
        }
        if (!target.isAlive() || target.isRemoved()) {
            clearTarget(target);
            return;
        }
        for (UUID casterId : new ArrayList<>(targetState.casters.keySet())) {
            Entity entity = level.getEntity(casterId);
            if (!(entity instanceof TravelerEntity caster) || !caster.isAlive() || caster.isRemoved()
                    || !caster.isRecruited() || !caster.getProgression().isFrostMage()
                    || caster.level() != level) {
                targetState.casters.remove(casterId);
            }
        }
        if (targetState.casters.isEmpty()) {
            STATES.remove(target);
            removeModifiers(target);
            updateControl(target, false);
            return;
        }
        refresh(target, level.getGameTime());
    }

    private static void sync(LivingEntity target) {
        if (target == null || target.level().isClientSide) {
            return;
        }
        long now = target.level().getGameTime();
        TargetState targetState = STATES.get(target);
        Map<UUID, SyncedState> current = new HashMap<>();
        if (targetState != null) {
            for (Map.Entry<UUID, CasterState> entry : targetState.casters.entrySet()) {
                CasterState state = entry.getValue();
                int layers = activeLayers(state, now);
                long frozen = state.frozenUntil > now ? state.frozenUntil : 0;
                long chill = state.chillUntil > now ? state.chillUntil : 0;
                long echo = state.echoUntil > now ? state.echoUntil : 0;
                if (layers > 0 || frozen > 0 || chill > 0 || echo > 0) {
                    current.put(entry.getKey(), new SyncedState(layers, frozen, chill, echo));
                }
            }
        }
        Map<UUID, SyncedState> previous = SYNCED.get(target);
        if (previous == null && current.isEmpty()) {
            return;
        }
        if (previous != null) {
            for (UUID casterId : previous.keySet()) {
                if (!current.containsKey(casterId)) {
                    TravelerNetwork.sendFrostState(target, casterId, 0, 0, 0, 0);
                }
            }
        }
        for (Map.Entry<UUID, SyncedState> entry : current.entrySet()) {
            SyncedState nowState = entry.getValue();
            if (previous == null || !nowState.equals(previous.get(entry.getKey()))) {
                TravelerNetwork.sendFrostState(target, entry.getKey(), nowState.layers(),
                        (int) Math.max(0, nowState.frozenUntil() - now),
                        (int) Math.max(0, nowState.chillUntil() - now),
                        (int) Math.max(0, nowState.echoUntil() - now));
            }
        }
        if (current.isEmpty()) {
            SYNCED.remove(target);
        } else {
            SYNCED.put(target, current);
        }
    }

    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof LivingEntity target
                && !target.level().isClientSide) {
            TargetState targetState = STATES.get(target);
            if (targetState == null) {
                return;
            }
            long now = target.level().getGameTime();
            for (Map.Entry<UUID, CasterState> entry : targetState.casters.entrySet()) {
                CasterState state = entry.getValue();
                int layers = activeLayers(state, now);
                long frozen = state.frozenUntil > now ? state.frozenUntil : 0;
                long chill = state.chillUntil > now ? state.chillUntil : 0;
                long echo = state.echoUntil > now ? state.echoUntil : 0;
                if (layers > 0 || frozen > 0 || chill > 0 || echo > 0) {
                    TravelerNetwork.sendFrostState(player, target, entry.getKey(), layers,
                            (int) Math.max(0, frozen - now), (int) Math.max(0, chill - now),
                            (int) Math.max(0, echo - now));
                }
            }
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) {
            return;
        }
        Entity entity = event.getEntity();
        if (entity instanceof TravelerEntity caster) {
            clearCaster(caster);
        }
        if (entity instanceof LivingEntity target) {
            clearSpread(target);
            clearSpikeSlow(target);
            clearTarget(target);
        }
    }

    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof TravelerEntity caster) {
            clearCaster(caster);
        }
        clearSpread(event.getEntity());
        clearSpikeSlow(event.getEntity());
        clearTarget(event.getEntity());
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        clearAll();
    }
}
