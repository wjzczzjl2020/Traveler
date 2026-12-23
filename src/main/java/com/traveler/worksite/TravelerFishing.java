package com.traveler.worksite;

import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerFishingHook;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;

public final class TravelerFishing {
    public static final String KIND = "fishing";

    TravelerFishing(TravelerWorksites sites) {
        sites.tasks().validator(KIND, TravelerFishing::actionable);
    }

    public static void registerAction() {
        TravelerWorkAction.register(KIND, new Action());
    }

    public static boolean actionable(ServerLevel level, TravelerWorkTasks.Target target) {
        TravelerWorksites.View site = TravelerWorksites.viewById(level, target.site());
        return site != null && Profession.fromId(site.profession()) == Profession.FISHER
                && site.dimension().equals(target.dimension()) && site.workplace().equals(target.pos())
                && site.chunks().contains(ChunkPos.asLong(target.pos().getX() >> 4, target.pos().getZ() >> 4))
                && level.isPositionEntityTicking(target.pos());
    }

    public static TravelerWork.Status idleStatus(TravelerEntity traveler) {
        TravelerWorksites.View site = TravelerWorksites.view(traveler);
        return site == null || Profession.fromId(site.profession()) != Profession.FISHER || site.workplace() == null
                ? TravelerWork.Status.FISHING_UNSET : TravelerWork.Status.WAITING;
    }

    @Nullable
    public static TravelerFishingHook activeHook(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) return null;
        return level.getEntitiesOfClass(TravelerFishingHook.class, traveler.getBoundingBox().inflate(12.0),
                hook -> hook.getOwner() == traveler && hook.isAlive()).stream().findFirst().orElse(null);
    }

    public static void cancel(TravelerEntity traveler) {
        TravelerFishingHook hook = activeHook(traveler);
        if (hook != null) hook.discard();
        traveler.stopFishing();
    }

    @Nullable
    private static BlockPos fishingSpot(TravelerEntity traveler, BlockPos workplace) {
        if (!(traveler.level() instanceof ServerLevel level)) return null;
        List<BlockPos> candidates = new ArrayList<>();
        for (int y = -1; y <= 2; y++) {
            for (int x = -5; x <= 5; x++) {
                for (int z = -5; z <= 5; z++) {
                    if (x * x + z * z > 25) continue;
                    BlockPos water = workplace.offset(x, y, z);
                    if (!TravelerWorksites.contains(traveler, water)
                            || traveler.position().distanceToSqr(Vec3.atCenterOf(water)) > 36.0
                            || !level.getFluidState(water).is(FluidTags.WATER)
                            || !level.getFluidState(water).isSource()) continue;
                    candidates.add(water.immutable());
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(pos -> traveler.position().distanceToSqr(Vec3.atCenterOf(pos))));
        for (BlockPos candidate : candidates) {
            if (clearCast(level, traveler, candidate)) return candidate;
        }
        return null;
    }

    private static boolean clearCast(ServerLevel level, TravelerEntity traveler, BlockPos water) {
        Vec3 start = traveler.getEyePosition();
        Vec3 end = new Vec3(water.getX() + 0.5, water.getY() + 0.8, water.getZ() + 0.5);
        int steps = Math.max(1, (int)Math.ceil(start.distanceTo(end) / 0.25));
        for (int step = 0; step <= steps; step++) {
            if (!TravelerWorksites.contains(traveler, BlockPos.containing(start.lerp(end, (double)step / steps)))) {
                return false;
            }
        }
        BlockHitResult hit = level.clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(water);
    }

    public static boolean isOpenWater(ServerLevel level, TravelerEntity traveler, BlockPos pos) {
        if (!level.getFluidState(pos).is(FluidTags.WATER) || !level.getFluidState(pos).isSource()) return false;
        OpenWaterType previous = null;
        for (int y = -1; y <= 2; y++) {
            OpenWaterType current = null;
            for (int z = -2; z <= 2; z++) {
                for (int x = -2; x <= 2; x++) {
                    BlockPos checked = pos.offset(x, y, z);
                    if (!TravelerWorksites.contains(traveler, checked)) return false;
                    BlockState state = level.getBlockState(checked);
                    FluidState fluid = state.getFluidState();
                    OpenWaterType type;
                    if (state.isAir() || state.is(Blocks.LILY_PAD)) {
                        type = OpenWaterType.ABOVE_WATER;
                    } else if (fluid.is(FluidTags.WATER) && fluid.isSource()
                            && state.getCollisionShape(level, checked).isEmpty()) {
                        type = OpenWaterType.INSIDE_WATER;
                    } else {
                        return false;
                    }
                    if (current == null) current = type;
                    else if (current != type) return false;
                }
            }
            if (current == null || previous == null && current != OpenWaterType.INSIDE_WATER
                    || previous == OpenWaterType.ABOVE_WATER && current == OpenWaterType.INSIDE_WATER) return false;
            previous = current;
        }
        return true;
    }

    private enum OpenWaterType {
        ABOVE_WATER, INSIDE_WATER
    }

    private record FishingPlan(ItemStack rod, BlockPos water, @Nullable TravelerFishingHook hook,
            List<ItemStack> drops, boolean catching) {
        private FishingPlan {
            rod = rod.copy();
            water = water.immutable();
            drops = drops.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
        }
    }

    private static final class Action implements TravelerWorkAction {
        @Override
        public boolean valid(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            return traveler.getProgression().getProfession() == Profession.FISHER
                    && traveler.level() instanceof ServerLevel level && TravelerWorksites.contains(traveler, target.pos())
                    && actionable(level, target);
        }

        @Override
        public void lookAt(TravelerEntity traveler, TravelerWorkTasks.Target target, @Nullable Plan plan) {
            TravelerFishingHook hook = activeHook(traveler);
            BlockPos water = hook != null ? hook.waterPosition()
                    : plan != null && plan.context() instanceof FishingPlan fishing ? fishing.water() : null;
            if (water == null) return;
            double dx = water.getX() + 0.5 - traveler.getX();
            double dz = water.getZ() + 0.5 - traveler.getZ();
            float yaw = (float)(net.minecraft.util.Mth.atan2(dz, dx) * 180.0 / Math.PI) - 90.0F;
            traveler.setYRot(net.minecraft.util.Mth.approachDegrees(traveler.getYRot(), yaw, 15.0F));
            traveler.setYBodyRot(traveler.getYRot());
            traveler.getLookControl().setLookAt(water.getX() + 0.5, traveler.getEyeY(), water.getZ() + 0.5, 30.0F, 30.0F);
        }

        @Override
        public boolean ready(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (!valid(traveler, target) || !traveler.getMainHandItem().canPerformAction(ItemAbilities.FISHING_ROD_CAST)) {
                return false;
            }
            TravelerFishingHook hook = activeHook(traveler);
            return hook == null ? fishingSpot(traveler, target.pos()) != null : !hook.isRetrieving();
        }

        @Override
        public TravelerWork.Status workingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (plan.context() instanceof FishingPlan fishing) {
                if (fishing.catching()) return TravelerWork.Status.FISHING_BITE;
                return fishing.hook() == null ? TravelerWork.Status.FISHING_CAST : TravelerWork.Status.FISHING;
            }
            return TravelerWork.Status.FISHING;
        }

        @Override
        public Plan prepare(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            if (!valid(traveler, target)) return null;
            ServerLevel level = (ServerLevel) traveler.level();
            ItemStack rod = traveler.getMainHandItem();
            TravelerFishingHook hook = activeHook(traveler);
            if (hook == null) {
                BlockPos water = fishingSpot(traveler, target.pos());
                return water == null ? null : new Plan(List.of(), 20,
                        new FishingPlan(rod, water, null, List.of(), false));
            }
            if (!hook.isBiting() && !hook.catchPrepared()) {
                return new Plan(List.of(), 20, new FishingPlan(rod, hook.blockPosition(), hook, List.of(), false));
            }
            List<ItemStack> drops = hook.catchPlan();
            if (!hook.catchPrepared()) {
                if (!hook.refreshOpenWater(level, traveler)) return null;
                LootParams params = new LootParams.Builder(level)
                        .withParameter(LootContextParams.ORIGIN, hook.position())
                        .withParameter(LootContextParams.TOOL, rod)
                        .withParameter(LootContextParams.THIS_ENTITY, hook)
                        .withLuck(hook.luckBonus())
                        .create(LootContextParamSets.FISHING);
                LootTable table = level.getServer().reloadableRegistries().getLootTable(BuiltInLootTables.FISHING);
                drops = table.getRandomItems(params);
                hook.prepareCatch(drops);
            }
            return new Plan(drops, 20, new FishingPlan(rod, hook.blockPosition(), hook, drops, true));
        }

        @Override
        public TravelerWork.Status waitingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            return activeHook(traveler) == null ? TravelerWork.Status.FISHING_SPOT_INVALID : TravelerWork.Status.FISHING;
        }

        @Override
        public boolean validPlan(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof FishingPlan fishing) || !valid(traveler, target)
                    || !ItemStack.isSameItemSameComponents(traveler.getMainHandItem(), fishing.rod())
                    || traveler.getMainHandItem().getCount() != fishing.rod().getCount()) return false;
            if (fishing.catching()) return fishing.hook() != null && fishing.hook().isAlive()
                    && fishing.hook().getOwner() == traveler
                    && (fishing.hook().isBiting() || fishing.hook().catchPrepared());
            if (fishing.hook() != null) return fishing.hook().isAlive()
                    && fishing.hook().getOwner() == traveler;
            ServerLevel level = (ServerLevel) traveler.level();
            return activeHook(traveler) == null && TravelerWorksites.contains(traveler, fishing.water())
                    && level.getFluidState(fishing.water()).is(FluidTags.WATER)
                    && level.getFluidState(fishing.water()).isSource() && clearCast(level, traveler, fishing.water());
        }

        @Override
        public boolean apply(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
            if (!(plan.context() instanceof FishingPlan fishing) || !validPlan(traveler, target, plan)) return false;
            ServerLevel level = (ServerLevel) traveler.level();
            if (fishing.catching()) {
                TravelerFishingHook hook = fishing.hook();
                int damage = EnchantmentHelper.processDurabilityChange(level, traveler.getMainHandItem(), 1);
                traveler.getMainHandItem().hurtAndBreak(damage, level, traveler,
                        item -> traveler.onEquippedItemBroken(item, EquipmentSlot.MAINHAND));
                hook.finishCatch();
                traveler.animateFishing(true);
                level.playSound(null, traveler.blockPosition(), SoundEvents.FISHING_BOBBER_RETRIEVE,
                        SoundSource.NEUTRAL, 1.0F, 0.8F + level.random.nextFloat() * 0.4F);
                traveler.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ITEM_INTERACT_FINISH);
            } else if (fishing.hook() == null) {
                TravelerFishingHook hook = TravelerRegistries.TRAVELER_FISHING_HOOK.get().create(level);
                if (hook == null) return false;
                lookAt(traveler, target, plan);
                hook.cast(level, traveler, fishing.water(), traveler.getMainHandItem());
                if (!level.addFreshEntity(hook)) return false;
                traveler.animateFishing(false);
                level.playSound(null, traveler.blockPosition(), SoundEvents.FISHING_BOBBER_THROW,
                        SoundSource.NEUTRAL, 0.5F, 0.8F + level.random.nextFloat() * 0.4F);
                traveler.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ITEM_INTERACT_START);
            }
            return true;
        }

        @Override
        public boolean finished(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            return false;
        }

        @Override
        public void cancel(TravelerEntity traveler, TravelerWorkTasks.Target target) {
            TravelerFishing.cancel(traveler);
        }
    }

    private TravelerFishing() {
        throw new UnsupportedOperationException();
    }
}
