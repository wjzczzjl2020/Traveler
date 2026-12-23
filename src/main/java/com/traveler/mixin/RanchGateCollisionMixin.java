package com.traveler.mixin;

import com.traveler.worksite.TravelerWorksites;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
abstract class RanchGateCollisionMixin {
    // Collect here so step-up and knockback cannot bypass an open gate's cached empty shape.
    @Inject(method = "collectColliders", at = @At("RETURN"), cancellable = true)
    private static void traveler$guardRanchGates(@Nullable Entity entity, Level level, List<VoxelShape> collisions,
            AABB box, CallbackInfoReturnable<List<VoxelShape>> callback) {
        if (!(entity instanceof Animal) || !(level instanceof ServerLevel serverLevel)) return;
        List<VoxelShape> gates = TravelerWorksites.get(serverLevel).ranching().gateCollisions(serverLevel, entity, box);
        if (gates.isEmpty()) return;
        List<VoxelShape> result = new ArrayList<>(callback.getReturnValue());
        result.addAll(gates);
        callback.setReturnValue(result);
    }
}
