package com.traveler.entity;

import com.traveler.TravelerConfig;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

public final class TravelerCombatEvents {
    private TravelerCombatEvents() {
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!event.getEntity().level().isClientSide) {
            TravelerArmorBreak.refreshArmor(event.getEntity());
        }
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof TravelerEntity victim) {
            victim.getProgression().refreshArmorSpecialization();
            victim.getBerserkerSkills().refreshAttributes();
        }
        if (!event.getEntity().level().isClientSide
                && event.getSource().getEntity() instanceof TravelerEntity traveler) {
            if (traveler.beginMeleeDamage(event.getEntity(), event.getSource())) {
                event.setAmount(event.getAmount() * traveler.getMeleeDamageMultiplier()
                        * (traveler.isGrandmasterActive() ? 1.1F : 1.0F));
            }
            if (traveler.beginBrutalStrikeDamage(event.getEntity(), event.getSource())) {
                event.setAmount(event.getAmount() * TravelerSkills.BRUTAL_STRIKE_DAMAGE_MULTIPLIER);
            } else if (traveler.beginArmorBreakDamage(event.getEntity(), event.getSource())) {
                event.setAmount(event.getAmount() * TravelerSkills.ARMOR_BREAK_DAMAGE_MULTIPLIER);
            }
        }
    }

    public static void onDamageReduction(LivingDamageEvent.Pre event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof TravelerEntity traveler) {
            float damage = event.getNewDamage();
            if (damage > 0.0F && traveler.getRangedCombat().canEvadeAerialMelee(event.getSource())) {
                event.setNewDamage(0.0F);
                traveler.getRangedCombat().recordAerialMeleeEvade();
                return;
            }
            if (traveler.getProgression().isWarrior(1)
                    && traveler.getOffhandItem().canPerformAction(ItemAbilities.SHIELD_BLOCK)) {
                damage *= traveler.getProgression().isWarrior(4) ? 0.90F : 0.95F;
            }
            damage = traveler.getBerserkerSkills().reduceDamage(event.getSource(), damage);
            event.setNewDamage(traveler.getSkills().reduceIndomitableDamage(event.getSource(), damage));
        }
    }

    static TravelerEntity combatant(Entity entity) {
        if (entity instanceof TravelerEntity traveler) return traveler;
        return entity instanceof Mob ? TravelerServants.caster(entity) : null;
    }

    public static void onDamage(LivingDamageEvent.Post event) {
        LivingEntity victim = event.getEntity();
        if (victim.level() instanceof ServerLevel && event.getSource().getEntity() instanceof LivingEntity source
                && (event.getNewDamage() > 0 || event.getReduction(DamageContainer.Reduction.ABSORPTION) > 0)) {
            TravelerEntity defender = combatant(victim);
            TravelerEntity attacker = combatant(source);
            if (defender != null) defender.mana().recordCombat(source);
            if (attacker != null) attacker.mana().recordCombat(victim);
        }
        boolean rangerDamage = victim instanceof TravelerEntity defender && defender.getProgression().isRanger()
                || event.getSource().getEntity() instanceof TravelerEntity attacker && attacker.getProgression().isRanger();
        if (!(victim.level() instanceof ServerLevel level)
                || event.getNewDamage() <= 0.0F && (!rangerDamage
                        || event.getReduction(DamageContainer.Reduction.ABSORPTION) <= 0.0F)) {
            return;
        }
        if (victim instanceof TravelerEntity traveler) {
            traveler.getSkills().recordEffectiveDamage();
            traveler.getBerserkerSkills().onReceivedDamage(event.getSource(), event.getNewDamage());
            traveler.getBerserkerSkills().refreshAttributes();
            if (traveler.getProgression().isRanger()) {
                traveler.getRangedCombat().recordReceivedDamage();
            }
            traveler.getSleep().interrupt();
            traveler.getLeisure().interrupt();
        }
        if (event.getSource().getEntity() instanceof TravelerEntity traveler) {
            traveler.confirmMeleeDamage(victim, event.getSource());
            traveler.confirmBrutalStrikeDamage(victim, event.getSource());
            traveler.confirmArmorBreakDamage(victim, event.getSource());
            traveler.getSkills().recordEffectiveDamage();
            if (traveler.getProgression().isRanger() && traveler.getCombat().isAllowedTarget(victim)) {
                traveler.getRangedCombat().recordDealtDamage();
            }
        }
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)) {
            return;
        }
        TravelerEntity defender = combatant(victim);
        if (defender != null) {
            defender.getCombat().recordSelfDamage(attacker);
        } else if (victim.getFirstPassenger() instanceof TravelerEntity rider && TravelerMounts.isRiding(rider)) {
            rider.getSkills().recordEffectiveDamage();
            rider.getCombat().recordSelfDamage(attacker);
        }
        TravelerEntity source = combatant(attacker);
        if (source != null) source.getCombat().recordSuccessfulAttack(victim);
        if (victim instanceof ServerPlayer owner) {
            for (TravelerEntity traveler : observers(level, attacker)) {
                if (traveler.isOwnedBy(owner)) {
                    traveler.getCombat().recordOwnerDamage(attacker);
                }
            }
        }
        if (attacker instanceof ServerPlayer owner) {
            for (TravelerEntity traveler : observers(level, victim)) {
                if (traveler.isOwnedBy(owner)) {
                    traveler.getCombat().recordOwnerAttack(victim);
                }
            }
        }
    }

    private static java.util.List<TravelerEntity> observers(ServerLevel level, LivingEntity target) {
        double radius = 2.0 * Math.max(TravelerConfig.HOLD_CHASE_DISTANCE.get(),
                Math.max(64 + TravelerConfig.PATROL_COMBAT_EXTENSION.get(), TravelerConfig.FOLLOW_COMBAT_DISTANCE.get())) + 2.0;
        return level.getEntitiesOfClass(TravelerEntity.class, target.getBoundingBox().inflate(radius),
                traveler -> traveler.isAlive() && traveler.isRecruited() && !traveler.isNoAi()
                        && traveler.getCombat().isProtectOwnerEnabled());
    }
}
