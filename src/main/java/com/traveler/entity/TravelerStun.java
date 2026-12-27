package com.traveler.entity;

import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import java.util.Collections;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class TravelerStun extends MobEffect {
    public static final int DURATION = 60;
    private static final String CONTROLLED_KEY = "traveler:stun_controlled";
    private static final String ORIGINAL_NO_AI_KEY = "traveler:stun_original_no_ai";
    private static final TagKey<EntityType<?>> IMMUNE = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "stun_immune"));
    private static final Map<LivingEntity, Long> SYNCED_ENDS = new WeakHashMap<>();
    private static final Set<Mob> PASSIVE_TICKS = Collections.newSetFromMap(new WeakHashMap<>());

    public TravelerStun() {
        super(MobEffectCategory.HARMFUL, 0xF4CF63);
    }

    @Override
    public boolean shouldApplyEffectTickThisTick(int duration, int amplifier) {
        return true;
    }

    @Override
    public boolean applyEffectTick(LivingEntity entity, int amplifier) {
        if (!entity.level().isClientSide) {
            updateControl(entity);
        }
        return true;
    }

    @Override
    public void onEffectStarted(LivingEntity entity, int amplifier) {
        sync(entity);
    }

    static boolean canControl(LivingEntity entity) {
        return entity instanceof Mob && entity.isAlive() && !entity.isRemoved()
                && !(entity instanceof TravelerEntity traveler && traveler.getBerserkerSkills().isRagnarokActive())
                && !TravelerExperience.isBoss(entity) && !entity.getType().is(IMMUNE);
    }

    private static int effectTicks(LivingEntity entity) {
        MobEffectInstance effect = entity.getEffect(TravelerRegistries.STUN);
        return effect == null ? 0 : effect.isInfiniteDuration() ? Integer.MAX_VALUE : Math.max(0, effect.getDuration());
    }

    private static boolean ownsControl(Mob entity) {
        return entity.getPersistentData().getBoolean(CONTROLLED_KEY);
    }

    static boolean isControlling(Mob entity) {
        return ownsControl(entity);
    }

    static boolean originalNoAi(Mob entity) {
        return entity.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY);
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

    private static void restoreControl(Mob entity) {
        CompoundTag data = entity.getPersistentData();
        if (data.getBoolean(CONTROLLED_KEY)) {
            boolean original = data.getBoolean(ORIGINAL_NO_AI_KEY);
            data.remove(CONTROLLED_KEY);
            data.remove(ORIGINAL_NO_AI_KEY);
            entity.setNoAi(original || TravelerFrost.isControlling(entity));
        }
    }

    private static void updateControl(LivingEntity entity) {
        if (!(entity instanceof Mob mob)) {
            return;
        }
        if (!canControl(mob) || effectTicks(mob) <= 0) {
            restoreControl(mob);
            return;
        }
        CompoundTag data = mob.getPersistentData();
        if (!data.getBoolean(CONTROLLED_KEY)) {
            data.putBoolean(ORIGINAL_NO_AI_KEY, TravelerFrost.isControlling(mob)
                    ? TravelerFrost.originalNoAi(mob) : mob.isNoAi());
            data.putBoolean(CONTROLLED_KEY, true);
        }
        mob.setNoAi(true);
        stopActions(mob);
    }

    public static boolean isStunned(LivingEntity entity) {
        return !entity.level().isClientSide && canControl(entity) && entity instanceof Mob mob
                && ownsControl(mob) && mob.isNoAi() && effectTicks(mob) > 0;
    }

    public static boolean apply(TravelerEntity caster, LivingEntity target, int duration) {
        if (caster.level().isClientSide || !caster.isAlive() || target.level() != caster.level() || duration <= 0
                || !caster.getCombat().canAffectWithSkill(target)) {
            return false;
        }
        sync(target);
        if (!canControl(target)) {
            return false;
        }
        int previousTicks = effectTicks(target);
        if (previousTicks < duration) {
            MobEffectInstance previous = target.getEffect(TravelerRegistries.STUN);
            int amplifier = previous == null ? 0 : previous.getAmplifier();
            boolean applied = target.addEffect(new MobEffectInstance(TravelerRegistries.STUN,
                    duration, amplifier, false, false, true), caster);
            sync(target);
            if (!applied) {
                return false;
            }
        }
        if (!isStunned(target)) {
            return false;
        }
        if (effectTicks(target) > previousTicks && !target.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY)) {
            TravelerExperience.recordContribution(caster, target);
            caster.getCombat().recordSuccessfulAttack(target);
            caster.getSkills().recordEffectiveDamage();
        }
        return true;
    }

    public static void sync(LivingEntity entity) {
        if (entity.level().isClientSide) {
            return;
        }
        updateControl(entity);
        int remaining = isStunned(entity) ? effectTicks(entity) : 0;
        Long previous = SYNCED_ENDS.get(entity);
        if (remaining <= 0) {
            if (previous != null) {
                SYNCED_ENDS.remove(entity);
                TravelerNetwork.sendStunState(entity, 0);
            }
            return;
        }
        long end = remaining == Integer.MAX_VALUE ? Long.MAX_VALUE : entity.level().getGameTime() + remaining;
        if (previous == null || previous.longValue() != end) {
            SYNCED_ENDS.put(entity, end);
            TravelerNetwork.sendStunState(entity, remaining);
        }
    }

    private static boolean needsPassiveMovement(Mob entity) {
        return entity.isAlive() && !entity.isRemoved() && ownsControl(entity) && entity.isNoAi()
                && !entity.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY)
                && !entity.isPassenger() && !entity.isVehicle()
                && !entity.isControlledByLocalInstance();
    }

    private static void tickPassiveMovement(Mob entity) {
        stopActions(entity);
        // NoAI also skips vanilla travel; this invokes movement without ticking goals or the brain.
        entity.setNoAi(false);
        try {
            entity.travel(Vec3.ZERO);
        } finally {
            if (ownsControl(entity)) {
                entity.setNoAi(true);
            }
        }
    }

    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof Mob mob) {
            PASSIVE_TICKS.remove(mob);
            updateControl(mob);
            if (needsPassiveMovement(mob)) {
                PASSIVE_TICKS.add(mob);
            }
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof LivingEntity entity) {
            if (entity instanceof Mob mob && PASSIVE_TICKS.remove(mob) && needsPassiveMovement(mob)) {
                tickPassiveMovement(mob);
            }
            sync(entity);
        }
    }

    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (!event.getEntity().level().isClientSide && event.getEffectInstance().is(TravelerRegistries.STUN)
                && !canControl(event.getEntity())) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    public static void onEffectExpired(MobEffectEvent.Expired event) {
        MobEffectInstance effect = event.getEffectInstance();
        if (!event.isCanceled() && !event.getEntity().level().isClientSide && effect != null
                && effect.is(TravelerRegistries.STUN) && effect.endsWithin(0)) {
            sync(event.getEntity());
        }
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!event.getEntity().level().isClientSide && event.getSource().getEntity() instanceof Mob attacker
                && event.getSource().getDirectEntity() == attacker) {
            updateControl(attacker);
            if (isStunned(attacker)) {
                event.setCanceled(true);
            }
        }
    }

    public static void onDeath(LivingDeathEvent event) {
        if (!event.isCanceled() && !event.getEntity().level().isClientSide && event.getEntity() instanceof Mob mob) {
            restoreControl(mob);
            PASSIVE_TICKS.remove(mob);
            if (SYNCED_ENDS.remove(mob) != null) {
                TravelerNetwork.sendStunState(mob, 0);
            }
        }
    }

    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof LivingEntity entity) {
            updateControl(entity);
            if (isStunned(entity)) {
                TravelerNetwork.sendStunState(player, entity, effectTicks(entity));
            }
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity entity) {
            if (entity instanceof Mob mob) {
                PASSIVE_TICKS.remove(mob);
                if (mob.getHealth() <= 0.0F || mob.getRemovalReason() != null && mob.getRemovalReason().shouldDestroy()) {
                    restoreControl(mob);
                }
            }
            if (SYNCED_ENDS.remove(entity) != null) {
                TravelerNetwork.sendStunState(entity, 0);
            }
        }
    }

    public static void prepareRevivalSnapshot(TravelerEntity entity, CompoundTag snapshot) {
        if (ownsControl(entity)) {
            snapshot.putBoolean("NoAI", entity.getPersistentData().getBoolean(ORIGINAL_NO_AI_KEY));
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SYNCED_ENDS.clear();
        PASSIVE_TICKS.clear();
    }
}
