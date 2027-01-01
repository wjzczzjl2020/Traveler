package com.traveler.entity;

import com.traveler.TravelerMod;
import com.traveler.entity.TravelerMovement.Mode;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.worksite.TravelerAlchemy;
import com.traveler.worksite.TravelerWorkInventory;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;

/**
 * 炼金术师战斗辅助投药（1.4.0-3）：同一伴随战斗被动技能的另一半（1.4.0-1 结算 16 级自酿精通），
 * 仅跟随/护卫/巡逻模式、附近存在有效敌对目标时触发。从随身补给中取已配置并已解锁的正面喷溅药水真实消耗 1 瓶，
 * 投出友方专属的 {@link TravelerAlchemyPotion}：只影响主人、主人名下已招募同伴、主人宠物与炼金术师本人。
 * 冷却为运行期字段，不写入存档。补货沿用 1.4.0-2 流程：脱战回工坊后由战斗清单保护留随身、缺货从炼金箱取回或补酿。
 */
public final class TravelerAlchemyCombat {
    private static final double THROW_RANGE = 8.0;
    private static final double ALLY_RANGE = 8.0;
    private static final int REFRESH_MARGIN_TICKS = 100;
    private final TravelerEntity traveler;
    private int cooldown;

    public TravelerAlchemyCombat(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    public void tick() {
        if (cooldown > 0) cooldown--;
        if (!(traveler.level() instanceof ServerLevel level)) return;
        if (!traveler.isAlive() || !traveler.isRecruited() || traveler.isNoAi() || traveler.isSleeping()
                || traveler.isSkillCasting() || traveler.isPassenger() || traveler.isLeashed()) {
            return;
        }
        if (traveler.getProgression().getProfession() != Profession.ALCHEMIST) return;
        Mode mode = traveler.getMovement().getMode();
        if (mode != Mode.FOLLOW && mode != Mode.HOLD && mode != Mode.PATROL) return;
        if (cooldown > 0) return;
        if (!hasValidEnemy(level)) return;
        if (!tryThrow(level)) return;
    }

    public int cooldownTicks() {
        return cooldown;
    }

    private boolean hasValidEnemy(ServerLevel level) {
        LivingEntity target = traveler.getTarget();
        if (target != null && target.isAlive() && traveler.getCombat().canEngage(target)) return true;
        AABB area = traveler.getBoundingBox().inflate(THROW_RANGE);
        for (LivingEntity candidate : level.getEntitiesOfClass(LivingEntity.class, area,
                entity -> entity != traveler && entity.isAlive() && traveler.hasLineOfSight(entity)
                        && traveler.getCombat().canEngage(entity))) {
            return true;
        }
        return false;
    }

    private boolean tryThrow(ServerLevel level) {
        TravelerWorkInventory inventory = traveler.getWork().getInventory();
        List<LivingEntity> allies = nearbyAllies(level);
        if (allies.isEmpty()) return false;
        for (ResourceLocation series : TravelerProgression.ALCHEMY_POTION_SERIES) {
            if (!traveler.getProgression().isAlchemyPotionUnlocked(series)) continue;
            LivingEntity target = chooseTarget(series, allies);
            if (target == null) continue;
            int slot = findPotionSlot(inventory, series);
            if (slot < 0) continue;
            return throwPotion(level, inventory, slot, target);
        }
        return false;
    }

    private int findPotionSlot(TravelerWorkInventory inventory, ResourceLocation series) {
        var supplies = traveler.getSupplies();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            ItemStack stack = supplies.getItem(slot);
            if (!stack.is(Items.SPLASH_POTION)) continue;
            if (!TravelerAlchemy.matchesPotionSeries(stack, series)) continue;
            if (inventory.availableForPersonalUse(slot) > 0) return slot;
        }
        return -1;
    }

    private List<LivingEntity> nearbyAllies(ServerLevel level) {
        List<LivingEntity> allies = new ArrayList<>();
        ServerPlayer owner = ownerPlayer(level);
        AABB area = traveler.getBoundingBox().inflate(ALLY_RANGE);
        if (owner != null) {
            addAlly(allies, owner);
            for (TamableAnimal pet : level.getEntitiesOfClass(TamableAnimal.class, area,
                    pet -> pet.isTame() && owner.getUUID().equals(pet.getOwnerUUID()))) {
                addAlly(allies, pet);
            }
            for (AbstractHorse horse : level.getEntitiesOfClass(AbstractHorse.class, area,
                    horse -> horse.isTamed() && owner.getUUID().equals(horse.getOwnerUUID()))) {
                addAlly(allies, horse);
            }
        }
        allies.add(traveler);
        if (traveler.ownerId().isPresent()) {
            for (TravelerEntity companion : level.getEntitiesOfClass(TravelerEntity.class, area,
                    companion -> companion != traveler && companion.isAlive() && companion.isRecruited()
                            && traveler.ownerId().equals(companion.ownerId()))) {
                addAlly(allies, companion);
            }
        }
        return allies;
    }

    private void addAlly(List<LivingEntity> allies, LivingEntity candidate) {
        if (!candidate.isAlive() || candidate.isSpectator()) return;
        if (allies.contains(candidate)) return;
        if (!traveler.getMovement().isWithinCombatBoundary(candidate)) return;
        if (candidate != traveler && traveler.distanceToSqr(candidate) > ALLY_RANGE * ALLY_RANGE) return;
        if (candidate != traveler && !traveler.hasLineOfSight(candidate)) return;
        allies.add(candidate);
    }

    @Nullable
    private ServerPlayer ownerPlayer(ServerLevel level) {
        if (traveler.ownerId().isEmpty()) return null;
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(traveler.ownerId().get());
        return owner != null && owner.level() == level ? owner : null;
    }

    @Nullable
    private LivingEntity chooseTarget(ResourceLocation series, List<LivingEntity> allies) {
        if (TravelerProgression.POTION_HEALING.equals(series)) {
            LivingEntity best = null;
            double lowest = 0.60;
            for (LivingEntity ally : allies) {
                double ratio = healthRatio(ally);
                if (ratio < lowest) {
                    lowest = ratio;
                    best = ally;
                }
            }
            return best;
        }
        if (TravelerProgression.POTION_REGENERATION.equals(series)) {
            LivingEntity best = null;
            double lowest = 0.80;
            for (LivingEntity ally : allies) {
                if (healthRatio(ally) >= lowest) continue;
                if (!needsRefresh(ally, MobEffects.REGENERATION)) continue;
                lowest = healthRatio(ally);
                best = ally;
            }
            return best;
        }
        if (TravelerProgression.POTION_SWIFTNESS.equals(series)) {
            return firstNeedingBuff(allies, MobEffects.MOVEMENT_SPEED, false);
        }
        if (TravelerProgression.POTION_FIRE_RESISTANCE.equals(series)) {
            return firstNeedingBuff(allies, MobEffects.FIRE_RESISTANCE, false);
        }
        if (TravelerProgression.POTION_STRENGTH.equals(series)) {
            return firstNeedingBuff(allies, MobEffects.DAMAGE_BOOST, true);
        }
        return null;
    }

    private double healthRatio(LivingEntity ally) {
        return ally.getMaxHealth() <= 0 ? 1.0 : ally.getHealth() / ally.getMaxHealth();
    }

    private boolean needsRefresh(LivingEntity ally, net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect) {
        MobEffectInstance active = ally.getEffect(effect);
        return active == null || active.getDuration() < REFRESH_MARGIN_TICKS;
    }

    @Nullable
    private LivingEntity firstNeedingBuff(List<LivingEntity> allies,
            net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect, boolean meleeOnly) {
        LivingEntity best = null;
        double lowest = Double.MAX_VALUE;
        for (LivingEntity ally : allies) {
            if (meleeOnly && !isMeleeRecipient(ally)) continue;
            if (!needsRefresh(ally, effect)) continue;
            double ratio = healthRatio(ally);
            if (best == null || ratio < lowest) {
                best = ally;
                lowest = ratio;
            }
        }
        return best;
    }

    private boolean isMeleeRecipient(LivingEntity ally) {
        if (ally == traveler) return !traveler.getCombat().usesRangedCombat();
        if (ally instanceof TravelerEntity companion) return !companion.getCombat().usesRangedCombat();
        // 主人即使使用远程武器也可以受益（力量对近战附魔/徒手同样有效），仅排除远程定位的同伴。
        return true;
    }

    private boolean throwPotion(ServerLevel level, TravelerWorkInventory inventory, int slot, LivingEntity target) {
        var supplies = traveler.getSupplies();
        ItemStack source = supplies.getItem(slot);
        if (source.isEmpty() || !source.is(Items.SPLASH_POTION)) return false;
        ItemStack projectileStack = source.copyWithCount(1);
        if (!inventory.consumePersonal(slot, 1)) return false;
        TravelerAlchemyPotion projectile = new TravelerAlchemyPotion(level, traveler);
        projectile.setItem(projectileStack);
        projectile.setPos(traveler.getX(), traveler.getEyeY() - 0.1, traveler.getZ());
        double dx = target.getX() - projectile.getX();
        double dy = target.getY() + Math.max(0.5, target.getBbHeight() * 0.5) - projectile.getY();
        double dz = target.getZ() - projectile.getZ();
        double horizontal = Math.sqrt(dx * dx + dz * dz);
        if (target == traveler && horizontal < 0.25) {
            var look = traveler.getLookAngle();
            dx = look.x * 1.5;
            dz = look.z * 1.5;
            dy = 0.2;
            horizontal = Math.sqrt(dx * dx + dz * dz);
        }
        projectile.shoot(dx, dy + horizontal * 0.2, dz, 0.75F, 4.0F);
        level.addFreshEntity(projectile);
        traveler.getLookControl().setLookAt(target, 360.0F, 360.0F);
        traveler.swing(InteractionHand.MAIN_HAND);
        level.playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                SoundEvents.SPLASH_POTION_THROW, SoundSource.NEUTRAL, 0.5F,
                0.4F / (level.random.nextFloat() * 0.4F + 0.8F));
        cooldown = traveler.getProgression().alchemyThrowCooldownTicks(traveler.getProgression().getLevel());
        TravelerMod.LOGGER.debug("alchemy throw by traveler {} potion={} target={}",
                traveler.getUUID(), TravelerAlchemy.potionId(projectileStack), target.getName().getString());
        return true;
    }
}
