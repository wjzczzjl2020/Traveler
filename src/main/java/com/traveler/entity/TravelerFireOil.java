package com.traveler.entity;

import com.traveler.TravelerRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class TravelerFireOil extends MobEffect {
    public static final int DURATION = 100;
    public static final ResourceKey<DamageType> DAMAGE_TYPE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "fire_oil"));
    private static final String STATE_KEY = "traveler:fire_oil";
    private static final int PULSE_INTERVAL = 20;

    public TravelerFireOil() {
        super(MobEffectCategory.HARMFUL, 0xD55820);
    }

    public static void apply(TravelerEntity source, LivingEntity target) {
        if (!(target.level() instanceof ServerLevel) || !source.getProgression().isWarrior(13)
                || !target.isAlive() || !source.getCombat().isLegalTarget(target)) {
            return;
        }
        target.addEffect(new MobEffectInstance(TravelerRegistries.FIRE_OIL, DURATION, 0,
                false, true, true), source);
    }

    public static void onMobEffectAdded(MobEffectEvent.Added event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel) || !event.getEffectInstance().is(TravelerRegistries.FIRE_OIL)
                || !(event.getEffectSource() instanceof TravelerEntity source)
                || !source.getProgression().isWarrior(13) || !source.getCombat().isLegalTarget(target)) {
            return;
        }
        int limit = source.isGrandmasterActive() ? 5 : 3;
        boolean fresh = event.getOldEffectInstance() == null;
        CompoundTag state = target.getPersistentData().getCompound(STATE_KEY).copy();
        // A fixed amplifier avoids hidden stronger effects restoring stacks after the cap falls.
        int oldStacks = fresh ? 0 : Mth.clamp(state.getInt("Stacks"), 0, limit);
        state.putInt("Stacks", Math.min(limit, oldStacks + 1));
        state.putUUID("Source", source.getUUID());
        if (source.ownerId().isPresent()) {
            state.putUUID("Owner", source.ownerId().orElseThrow());
        } else {
            state.remove("Owner");
        }
        state.putInt("PulseTicks", fresh ? 0 : Mth.clamp(state.getInt("PulseTicks"), 0, PULSE_INTERVAL - 1));
        target.getPersistentData().put(STATE_KEY, state);
    }

    public static void onEntityTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LivingEntity target) || !(target.level() instanceof ServerLevel level)) {
            return;
        }
        CompoundTag persistent = target.getPersistentData();
        if (!persistent.contains(STATE_KEY)) {
            return;
        }
        MobEffectInstance effect = target.getEffect(TravelerRegistries.FIRE_OIL);
        if (!target.isAlive() || effect == null || !persistent.getCompound(STATE_KEY).hasUUID("Source")) {
            persistent.remove(STATE_KEY);
            return;
        }
        CompoundTag state = persistent.getCompound(STATE_KEY);
        TravelerEntity source = level.getEntity(state.getUUID("Source")) instanceof TravelerEntity traveler
                && traveler.isAlive() && !traveler.isRemoved() ? traveler : null;
        boolean sameOwner = source != null && (state.hasUUID("Owner")
                ? source.ownerId().filter(state.getUUID("Owner")::equals).isPresent()
                : !source.isRecruited());
        int stacks = Mth.clamp(state.getInt("Stacks"), 1,
                source != null && sameOwner && source.isGrandmasterActive() ? 5 : 3);
        state.putInt("Stacks", stacks);
        if (source != null && (!sameOwner || !source.getProgression().isWarrior(13)
                || !source.getCombat().isAllowedTarget(target))) {
            target.removeEffect(TravelerRegistries.FIRE_OIL);
            persistent.remove(STATE_KEY);
            return;
        }
        int pulse = Mth.clamp(state.getInt("PulseTicks"), 0, PULSE_INTERVAL - 1) + 1;
        state.putInt("PulseTicks", pulse % PULSE_INTERVAL);
        if (pulse < PULSE_INTERVAL || source == null || !sameOwner
                || !source.getCombat().isLegalTarget(target)
                || !source.getMovement().isWithinCombatBoundary(source.position())
                || !source.getMovement().isWithinCombatBoundary(target)) {
            return;
        }
        DamageSource damage = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(DAMAGE_TYPE), null, source);
        target.hurt(damage, stacks);
    }
}
