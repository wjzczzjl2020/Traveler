package com.traveler.mixin;

import com.traveler.worksite.TravelerTrees;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
abstract class LevelChunkMixin {
    @Inject(method = "setBlockState", at = @At("RETURN"))
    private void traveler$trackTreeBlock(BlockPos pos, BlockState state, boolean moving,
            CallbackInfoReturnable<BlockState> callback) {
        LevelChunk chunk = (LevelChunk)(Object)this;
        BlockState before = callback.getReturnValue();
        if (before != null && chunk.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
            BlockState after = chunk.getBlockState(pos);
            TravelerTrees.blockChanged(level, pos, before, after);
            if (before != after && before.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) {
                com.traveler.worksite.TravelerWorksites.get(level).ranching().gateChanged(level, pos);
            }
        }
    }
}
