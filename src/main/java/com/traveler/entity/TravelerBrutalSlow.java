package com.traveler.entity;

import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class TravelerBrutalSlow extends MobEffect {
    private static final ResourceLocation SLOW_MODIFIER = ResourceLocation.fromNamespaceAndPath("traveler", "brutal_slow");
    private static final Map<LivingEntity, Long> SYNCED_ENDS = new WeakHashMap<>();

    public TravelerBrutalSlow() {
        super(MobEffectCategory.HARMFUL, 0x700D20);
        addAttributeModifier(Attributes.MOVEMENT_SPEED, SLOW_MODIFIER,
                AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL, amplifier -> -0.8);
    }

    private static int remainingTicks(LivingEntity entity) {
        MobEffectInstance effect = entity.getEffect(TravelerRegistries.BRUTAL_SLOW);
        var movement = entity.getAttribute(Attributes.MOVEMENT_SPEED);
        return entity.isAlive() && !entity.isRemoved() && effect != null
                && movement != null && movement.getModifier(SLOW_MODIFIER) != null ? effect.getDuration() : 0;
    }

    public static void sync(LivingEntity entity) {
        if (entity.level().isClientSide) {
            return;
        }
        int remaining = remainingTicks(entity);
        Long previous = SYNCED_ENDS.get(entity);
        if (remaining <= 0) {
            if (previous != null) {
                SYNCED_ENDS.remove(entity);
                TravelerNetwork.sendBrutalSlow(entity, 0);
            }
            return;
        }
        long end = entity.level().getGameTime() + remaining;
        if (previous == null || previous.longValue() != end) {
            SYNCED_ENDS.put(entity, end);
            TravelerNetwork.sendBrutalSlow(entity, remaining);
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof LivingEntity entity) {
            sync(entity);
        }
    }

    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof LivingEntity entity) {
            int remaining = remainingTicks(entity);
            if (remaining > 0) {
                TravelerNetwork.sendBrutalSlow(player, entity, remaining);
            }
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity entity
                && SYNCED_ENDS.remove(entity) != null) {
            TravelerNetwork.sendBrutalSlow(entity, 0);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SYNCED_ENDS.clear();
    }
}
