package com.traveler.entity;

import com.traveler.worksite.TravelerWorksites;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.ai.targeting.TargetingConditions;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Endermite;
import net.minecraft.world.entity.monster.PatrollingMonster;
import net.minecraft.world.entity.monster.Silverfish;
import net.minecraft.world.entity.monster.Spider;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

public final class TravelerWorkHostiles {
    public static void onJoin(EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() || !(event.getEntity() instanceof Mob mob)
                || TravelerServants.isServant(mob) || !supported(mob) || mob.targetSelector.getAvailableGoals().stream()
                        .anyMatch(goal -> goal.getGoal() instanceof WorkerTargetGoal)) return;
        mob.targetSelector.addGoal(4, new WorkerTargetGoal(mob));
    }

    private static boolean supported(Mob mob) {
        return mob.getType().builtInRegistryHolder().key().location().getNamespace().equals("minecraft")
                && (mob instanceof Zombie && !(mob instanceof ZombifiedPiglin)
                || mob instanceof AbstractSkeleton || mob instanceof Spider || mob instanceof Creeper
                || mob instanceof PatrollingMonster || mob instanceof Witch
                || mob instanceof Silverfish || mob instanceof Endermite
                || mob instanceof net.minecraft.world.entity.monster.Blaze
                || mob instanceof net.minecraft.world.entity.monster.Ghast
                || mob instanceof net.minecraft.world.entity.monster.Phantom
                || mob instanceof net.minecraft.world.entity.monster.Vex
                || mob instanceof net.minecraft.world.entity.monster.Slime
                || mob instanceof net.minecraft.world.entity.monster.Guardian
                    && !(mob instanceof net.minecraft.world.entity.monster.ElderGuardian));
    }

    private static boolean worker(TravelerEntity traveler) {
        return traveler.isRecruited() && traveler.isAlive() && !traveler.isRemoved()
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && TravelerWorksites.canWork(traveler)
                && TravelerWorksites.contains(traveler, traveler.blockPosition());
    }

    private static final class WorkerTargetGoal extends NearestAttackableTargetGoal<TravelerEntity> {
        private WorkerTargetGoal(Mob mob) {
            super(mob, TravelerEntity.class, 10, true, false,
                    entity -> entity instanceof TravelerEntity traveler && worker(traveler)
                            && (!(mob instanceof net.minecraft.world.entity.monster.Ghast
                                || mob instanceof net.minecraft.world.entity.monster.Slime)
                                || Math.abs(traveler.getY() - mob.getY()) <= 4.0)
                            && (!(mob instanceof net.minecraft.world.entity.monster.Guardian)
                                || mob.distanceToSqr(traveler) > 9.0));
        }

        private boolean playerAvailable() {
            double range = getFollowDistance();
            TargetingConditions players = TargetingConditions.forCombat().range(range).selector(entity ->
                    (!(mob instanceof net.minecraft.world.entity.monster.Ghast
                            || mob instanceof net.minecraft.world.entity.monster.Slime)
                            || Math.abs(entity.getY() - mob.getY()) <= 4.0)
                    && (!(mob instanceof net.minecraft.world.entity.monster.Guardian) || mob.distanceToSqr(entity) > 9.0));
            return mob.level().getNearestPlayer(players, mob, mob.getX(), mob.getEyeY(), mob.getZ()) != null;
        }

        @Override
        public boolean canUse() {
            return (mob.getTarget() == null || !mob.getTarget().isAlive())
                    && (!(mob instanceof Spider) || mob.getLightLevelDependentMagicValue() < 0.5F)
                    && !playerAvailable() && super.canUse();
        }

        @Override
        public boolean canContinueToUse() {
            return mob.getTarget() instanceof TravelerEntity traveler && worker(traveler)
                    && !playerAvailable() && super.canContinueToUse();
        }

        @Override
        public void stop() {
            if (mob.getTarget() == target) super.stop();
            target = null;
        }
    }

    private TravelerWorkHostiles() {
    }
}
