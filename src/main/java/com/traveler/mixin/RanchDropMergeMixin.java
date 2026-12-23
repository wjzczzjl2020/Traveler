package com.traveler.mixin;

import com.traveler.worksite.TravelerRanching;
import net.minecraft.world.entity.item.ItemEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemEntity.class)
abstract class RanchDropMergeMixin {
    @Inject(method = "tryToMerge", at = @At("HEAD"), cancellable = true)
    private void traveler$keepRanchCargo(ItemEntity other, CallbackInfo callback) {
        if (!TravelerRanching.canMergeDrops((ItemEntity)(Object)this, other)) callback.cancel();
    }
}
