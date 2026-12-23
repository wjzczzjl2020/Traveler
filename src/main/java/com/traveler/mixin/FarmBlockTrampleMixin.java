package com.traveler.mixin;

import com.traveler.entity.TravelerEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(FarmBlock.class)
abstract class FarmBlockTrampleMixin {
    @Redirect(method = "fallOn", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/block/FarmBlock;turnToDirt(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/world/level/Level;Lnet/minecraft/core/BlockPos;)V"))
    private void traveler$preventCompanionTrample(Entity entity, BlockState state, Level level, BlockPos pos) {
        if (!(entity instanceof TravelerEntity)) {
            FarmBlock.turnToDirt(entity, state, level, pos);
        }
    }
}
