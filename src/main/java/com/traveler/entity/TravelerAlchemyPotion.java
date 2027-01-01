package com.traveler.entity;

import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerProgression.Profession;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.projectile.ThrowableItemProjectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * 炼金术师战斗辅助投掷物（1.4.0-3）：外观沿用原版喷溅药水物品与粒子，
 * 命中后只对己方阵营（主人、主人名下已招募同伴、主人拥有的宠物与炼金术师本人）生效，
 * 不影响敌对生物、其他玩家或其他玩家的同伴。16 级职业被动让主人与同伴获得的持续型正面效果延长 30%（瞬时治疗不变）。
 */
public class TravelerAlchemyPotion extends ThrowableItemProjectile {
    public TravelerAlchemyPotion(net.minecraft.world.entity.EntityType<? extends TravelerAlchemyPotion> type, Level level) {
        super(type, level);
    }

    public TravelerAlchemyPotion(Level level, LivingEntity thrower) {
        super(TravelerRegistries.ALCHEMY_POTION.get(), thrower, level);
    }

    @Override
    protected Item getDefaultItem() {
        return Items.SPLASH_POTION;
    }

    @Override
    protected void onHitEntity(EntityHitResult result) {
        // 友方判定在 onHit 的范围内统一处理，命中实体不额外结算。
    }

    @Override
    protected void onHit(HitResult result) {
        if (level().isClientSide) return;
        if (!(level() instanceof ServerLevel level)) return;
        if (!(getOwner() instanceof TravelerEntity thrower)) {
            discard();
            return;
        }
        ItemStack stack = getItem();
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        if (contents == null) contents = PotionContents.EMPTY;
        ServerPlayer owner = ownerPlayer(level, thrower);
        double x = getX(), y = getY(), z = getZ();
        AABB area = new AABB(x - 4.0, y - 2.0, z - 4.0, x + 4.0, y + 2.0, z + 4.0);
        double multiplier = thrower.getProgression().alchemyPositiveDurationMultiplier();
        for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> isAlly(entity, thrower, owner))) {
            if (ally.distanceToSqr(x, y, z) > 16.0) continue;
            boolean sustainedBonus = multiplier > 1.0
                    && (ally == owner || ally instanceof TravelerEntity);
            for (MobEffectInstance effect : contents.getAllEffects()) {
                Holder<MobEffect> mob = effect.getEffect();
                if (mob.value().isInstantenous()) {
                    mob.value().applyInstantenousEffect(this, thrower, ally, effect.getAmplifier(), 1.0);
                } else {
                    int duration = effect.getDuration();
                    if (sustainedBonus && mob.value().isBeneficial()) {
                        duration = Math.max(1, (int)Math.round(duration * multiplier));
                    }
                    ally.addEffect(new MobEffectInstance(mob, duration, effect.getAmplifier(),
                            effect.isAmbient(), effect.isVisible(), effect.showIcon()), this);
                }
            }
        }
        level.sendParticles(ParticleTypes.SPLASH, x, y, z, 48, 0.5, 0.5, 0.5, 0.5);
        level.playSound(null, x, y, z, SoundEvents.SPLASH_POTION_BREAK, SoundSource.NEUTRAL, 1.0F,
                0.5F + level.random.nextFloat() * 0.5F);
        discard();
    }

    @Nullable
    private static ServerPlayer ownerPlayer(ServerLevel level, TravelerEntity thrower) {
        if (thrower.ownerId().isEmpty()) return null;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(thrower.ownerId().get());
        return owner != null && owner.level() == level ? owner : null;
    }

    private static boolean isAlly(LivingEntity entity, TravelerEntity thrower, @Nullable ServerPlayer owner) {
        if (!entity.isAlive() || entity.isSpectator()) return false;
        if (entity == thrower) return true;
        if (entity instanceof TravelerEntity companion) {
            return companion.isRecruited() && thrower.ownerId().isPresent()
                    && thrower.ownerId().equals(companion.ownerId());
        }
        if (owner == null) return false;
        if (entity == owner) return true;
        if (entity instanceof TamableAnimal pet && pet.isTame() && owner.getUUID().equals(pet.getOwnerUUID())) return true;
        return entity instanceof AbstractHorse horse && horse.isTamed() && owner.getUUID().equals(horse.getOwnerUUID());
    }
}
