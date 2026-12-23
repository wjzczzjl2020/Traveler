package com.traveler.mixin;

import com.traveler.entity.TravelerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Slime;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Slime.class)
abstract class SlimeContactMixin {
    @Shadow protected abstract boolean isDealsDamage();
    @Shadow protected abstract void dealDamage(LivingEntity target);

    @Inject(method = "push", at = @At("TAIL"))
    private void traveler$contactDamage(Entity entity, CallbackInfo callback) {
        Slime slime = (Slime)(Object)this;
        if (!slime.level().isClientSide && entity instanceof TravelerEntity traveler
                && slime.getTarget() == traveler && isDealsDamage()) {
            dealDamage(traveler);
        }
    }
}
