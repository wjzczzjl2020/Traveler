package com.traveler.entity;

import com.traveler.TravelerConfig;
import com.traveler.compat.TravelerFarmersDelight;
import javax.annotation.Nullable;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;

public final class TravelerFood {
    private TravelerFood() {
    }

    public static void tryEat(TravelerEntity entity) {
        if (!(entity.level() instanceof ServerLevel level) || !entity.isAlive() || entity.getFoodCooldownTicks() > 0) {
            return;
        }
        float missingHealth = entity.getMaxHealth() - entity.getHealth();
        if (!(missingHealth > 0.0F)) {
            return;
        }
        SimpleContainer supplies = entity.getSupplies();
        TagKey<Item> disabledFoods = disabledFoodsTag();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            if (entity.getWork().getInventory().availableForPersonalUse(slot) <= 0) {
                continue;
            }
            ItemStack stack = supplies.getItem(slot);
            FoodProperties food = usableFood(stack, entity, disabledFoods);
            if (food == null) {
                continue;
            }
            float healing = healingAmount(food, missingHealth);
            if (!(healing > 0.0F)) {
                continue;
            }
            ItemStack consumed = stack.copyWithCount(1);
            ItemStack remainder = remainder(stack, food);
            if (entity.getProgression().getProfession() == TravelerProgression.Profession.CHEF) {
                if (!entity.getWork().getInventory().consumePersonal(slot, 1)) {
                    continue;
                }
            } else {
                stack.shrink(1);
            }
            entity.heal(healing);
            entity.setFoodCooldownTicks(TravelerConfig.COOLDOWN_TICKS.get());
            returnRemainder(entity, supplies, slot, remainder);
            supplies.setChanged();
            playEatingEffects(entity, level, consumed);
            return;
        }
    }

    public static boolean hasUsableFood(TravelerEntity entity) {
        SimpleContainer supplies = entity.getSupplies();
        TagKey<Item> disabledFoods = disabledFoodsTag();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            if (entity.getWork().getInventory().availableForPersonalUse(slot) <= 0) {
                continue;
            }
            FoodProperties food = usableFood(supplies.getItem(slot), entity, disabledFoods);
            if (food != null && healingAmount(food, Float.MAX_VALUE) > 0.0F) {
                return true;
            }
        }
        return false;
    }

    static boolean canHeal(TravelerEntity entity, ItemStack stack) {
        FoodProperties food = usableFood(stack, entity, disabledFoodsTag());
        return food != null && healingAmount(food, entity.getMaxHealth() - entity.getHealth()) > 0.0F;
    }

    private static void playEatingEffects(TravelerEntity entity, ServerLevel level, ItemStack food) {
        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), entity.getEatingSound(food),
                SoundSource.NEUTRAL, 1.0F, 1.0F + (level.random.nextFloat() - level.random.nextFloat()) * 0.4F);
        level.playSound(null, entity.getX(), entity.getY(), entity.getZ(), SoundEvents.PLAYER_BURP,
                SoundSource.PLAYERS, 0.5F, level.random.nextFloat() * 0.1F + 0.9F);
        Vec3 mouth = new Vec3(0.0, -0.3, 0.6)
                .xRot(-entity.getXRot() * Mth.DEG_TO_RAD)
                .yRot(-entity.getYRot() * Mth.DEG_TO_RAD)
                .add(entity.getEyePosition());
        level.sendParticles(new ItemParticleOption(ParticleTypes.ITEM, food), mouth.x, mouth.y, mouth.z,
                16, 0.12, 0.08, 0.12, 0.04);
        entity.gameEvent(GameEvent.EAT);
    }

    private static TagKey<Item> disabledFoodsTag() {
        return TagKey.create(Registries.ITEM, ResourceLocation.parse(TravelerConfig.DISABLED_FOODS_TAG.get()));
    }

    @Nullable
    private static FoodProperties usableFood(ItemStack stack, TravelerEntity entity, TagKey<Item> disabledFoods) {
        if (stack.isEmpty() || stack.is(disabledFoods)) {
            return null;
        }
        FoodProperties food = stack.getFoodProperties(entity);
        return food != null && Float.isFinite(food.saturation()) && food.saturation() > 0.0F ? food : null;
    }

    private static float healingAmount(FoodProperties food, float missingHealth) {
        double scaledSaturation = food.saturation() * TravelerConfig.HEALING_MULTIPLIER.get();
        return (float) Math.min(Math.min(scaledSaturation, TravelerConfig.MAX_HEALING.get()), missingHealth);
    }

    private static ItemStack remainder(ItemStack stack, FoodProperties food) {
        // 原版与农夫乐事碗/瓶装食物共用同一容器返还规则：转化容器优先，其次物品自带返还物。
        return TravelerFarmersDelight.remainder(stack, food);
    }

    private static void returnRemainder(TravelerEntity entity, SimpleContainer supplies, int slot, ItemStack remainder) {
        if (remainder.isEmpty()) {
            return;
        }
        ItemStack originalSlot = supplies.getItem(slot);
        if (originalSlot.isEmpty()) {
            supplies.setItem(slot, remainder.split(Math.min(remainder.getCount(), supplies.getMaxStackSize(remainder))));
        } else if (ItemStack.isSameItemSameComponents(originalSlot, remainder)) {
            int transfer = Math.min(remainder.getCount(), supplies.getMaxStackSize(originalSlot) - originalSlot.getCount());
            if (transfer > 0) {
                originalSlot.grow(transfer);
                remainder.shrink(transfer);
            }
        }
        while (!remainder.isEmpty()) {
            ItemStack portion = remainder.split(Math.min(remainder.getCount(), supplies.getMaxStackSize(remainder)));
            ItemStack overflow = supplies.addItem(portion);
            if (!overflow.isEmpty()) {
                overflow.grow(remainder.getCount());
                entity.spawnAtLocation(overflow);
                return;
            }
        }
    }
}
