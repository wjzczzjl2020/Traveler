package com.traveler.entity;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;

/** Direct frost damage entry: Frost Penetration lowers armor per owned layer without bypassing damage rules. */
public final class TravelerFrostDamage {
    private static final ResourceLocation PENETRATION =
            ResourceLocation.fromNamespaceAndPath("traveler", "frost_penetration");

    private TravelerFrostDamage() {
    }

    public static boolean hurt(TravelerEntity caster, LivingEntity target, float damage) {
        if (caster == null || target == null || damage <= 0.0F || target.level().isClientSide) {
            return false;
        }
        int layers = caster.getProgression().isFrostMage(5)
                ? Math.min(TravelerFrost.MAX_LAYERS, TravelerFrost.layers(caster, target)) : 0;
        AttributeInstance armor = layers > 0 ? target.getAttribute(Attributes.ARMOR) : null;
        if (armor != null) {
            armor.removeModifier(PENETRATION);
            armor.addTransientModifier(new AttributeModifier(PENETRATION, -0.02 * layers,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        try {
            return target.hurt(caster.damageSources().indirectMagic(null, caster), damage);
        } finally {
            if (armor != null && armor.getModifier(PENETRATION) != null) {
                armor.removeModifier(PENETRATION);
            }
        }
    }
}
