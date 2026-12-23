package com.traveler.mixin;

import com.traveler.entity.TravelerEntity;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Enchantment.class)
abstract class AttackEnchantmentMixin {
    @Inject(method = "getSlotItems", at = @At("RETURN"), cancellable = true)
    private void traveler$attackingWeapon(LivingEntity entity, CallbackInfoReturnable<Map<EquipmentSlot, ItemStack>> callback) {
        if (!(entity instanceof TravelerEntity traveler) || traveler.getAttackingHand() == null) {
            return;
        }
        Enchantment enchantment = (Enchantment)(Object)this;
        Map<EquipmentSlot, ItemStack> items = new EnumMap<>(EquipmentSlot.class);
        items.putAll(callback.getReturnValue());
        items.remove(EquipmentSlot.MAINHAND);
        items.remove(EquipmentSlot.OFFHAND);
        ItemStack weapon = traveler.getWeaponItem();
        if (!weapon.isEmpty()) {
            if (enchantment.matchingSlot(EquipmentSlot.MAINHAND)) {
                items.put(EquipmentSlot.MAINHAND, weapon);
            } else if (traveler.getAttackingHand() == InteractionHand.OFF_HAND && enchantment.matchingSlot(EquipmentSlot.OFFHAND)) {
                items.put(EquipmentSlot.OFFHAND, weapon);
            }
        }
        callback.setReturnValue(items);
    }
}
