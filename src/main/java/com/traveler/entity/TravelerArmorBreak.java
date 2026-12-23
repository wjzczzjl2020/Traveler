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

public final class TravelerArmorBreak extends MobEffect {
    private static final ResourceLocation ARMOR_MODIFIER = ResourceLocation.fromNamespaceAndPath("traveler", "armor_break");
    private static final Map<LivingEntity, Long> SYNCED_ENDS = new WeakHashMap<>();

    public TravelerArmorBreak() {
        super(MobEffectCategory.HARMFUL, 0xC7B994);
    }

    public static double getReduction(LivingEntity entity) {
        return entity.hasEffect(TravelerRegistries.ARMOR_BREAK) ? 0.2
                : entity.hasEffect(TravelerRegistries.ARMOR_INSIGHT) ? 0.15 : 0.0;
    }

    public static void refreshArmor(LivingEntity entity) {
        var armor = entity.getAttribute(Attributes.ARMOR);
        if (armor == null) {
            return;
        }
        double reduction = getReduction(entity);
        AttributeModifier previous = armor.getModifier(ARMOR_MODIFIER);
        if (previous != null && previous.amount() == -reduction) {
            return;
        }
        armor.removeModifier(ARMOR_MODIFIER);
        if (reduction > 0.0) {
            armor.addTransientModifier(new AttributeModifier(ARMOR_MODIFIER, -reduction,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private static int remainingTicks(LivingEntity entity) {
        MobEffectInstance warrior = entity.getEffect(TravelerRegistries.ARMOR_BREAK);
        MobEffectInstance ranger = entity.getEffect(TravelerRegistries.ARMOR_INSIGHT);
        return entity.isAlive() && !entity.isRemoved()
                ? Math.max(warrior == null ? 0 : warrior.getDuration(), ranger == null ? 0 : ranger.getDuration()) : 0;
    }

    public static void sync(LivingEntity entity) {
        if (entity.level().isClientSide) {
            return;
        }
        refreshArmor(entity);
        int remaining = remainingTicks(entity);
        Long previous = SYNCED_ENDS.get(entity);
        if (remaining <= 0) {
            if (previous != null) {
                SYNCED_ENDS.remove(entity);
                TravelerNetwork.sendArmorBreakState(entity, 0);
            }
            return;
        }
        long end = entity.level().getGameTime() + remaining;
        if (previous == null || previous.longValue() != end) {
            SYNCED_ENDS.put(entity, end);
            TravelerNetwork.sendArmorBreakState(entity, remaining);
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof LivingEntity entity) {
            sync(entity);
        }
    }

    public static void onStartTracking(PlayerEvent.StartTracking event) {
        if (event.getEntity() instanceof ServerPlayer player && event.getTarget() instanceof LivingEntity entity) {
            refreshArmor(entity);
            int remaining = remainingTicks(entity);
            if (remaining > 0) {
                TravelerNetwork.sendArmorBreakState(player, entity, remaining);
            }
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof LivingEntity entity
                && SYNCED_ENDS.remove(entity) != null) {
            TravelerNetwork.sendArmorBreakState(entity, 0);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SYNCED_ENDS.clear();
    }
}
