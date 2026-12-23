package com.traveler.mixin;

import com.traveler.worksite.TravelerTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.grower.TreeGrower;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(TreeGrower.class)
abstract class TreeGrowerMixin {
    @org.spongepowered.asm.mixin.injection.Inject(method = "growTree", at = @At("HEAD"), cancellable = true)
    private void traveler$waitForTreeBase(net.minecraft.server.level.ServerLevel level, ChunkGenerator generator,
            BlockPos pos, net.minecraft.world.level.block.state.BlockState state, RandomSource random,
            org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable<Boolean> callback) {
        if (TravelerTrees.deferGrowth(level, pos)) callback.setReturnValue(false);
    }

    @Redirect(method = "growTree", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/world/level/levelgen/feature/ConfiguredFeature;place(Lnet/minecraft/world/level/WorldGenLevel;Lnet/minecraft/world/level/chunk/ChunkGenerator;Lnet/minecraft/util/RandomSource;Lnet/minecraft/core/BlockPos;)Z"), require = 2)
    private boolean traveler$captureGrowth(ConfiguredFeature<?, ?> feature, WorldGenLevel level,
            ChunkGenerator generator, RandomSource random, BlockPos anchor) {
        return TravelerTrees.grow(feature, level, generator, random, anchor);
    }
}
