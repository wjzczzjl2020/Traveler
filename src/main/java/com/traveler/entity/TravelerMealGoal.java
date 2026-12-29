package com.traveler.entity;

import com.traveler.worksite.TravelerWorkScheduler;
import com.traveler.worksite.TravelerWorksites;
import com.traveler.worksite.TravelerWorksites.MealBox;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class TravelerMealGoal extends Goal {
    private static final int SEARCH_RANGE = 12;
    private static final int MAX_PATH = 20;
    private final TravelerEntity traveler;
    @Nullable private MealBox target;
    @Nullable private Path route;
    private TravelerMovement.Mode mode;
    private int nextSearch;
    private int deadline;
    private int cursor;

    TravelerMealGoal(TravelerEntity traveler) {
        this.traveler = traveler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private boolean hungry() {
        boolean hungry = traveler.level() instanceof ServerLevel && traveler.isRecruited() && traveler.getCharacterId().isPresent()
                && traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && !traveler.isSleeping()
                && traveler.getTarget() == null && !traveler.isSkillCasting() && traveler.hurtTime == 0
                && !traveler.isLeashed() && !traveler.isVehicle() && !traveler.isPassenger() && !traveler.isInLiquid()
                && traveler.getHealth() < traveler.getMaxHealth() && traveler.getFoodCooldownTicks() == 0
                && !traveler.getSleep().canUse() && !TravelerFood.hasUsableFood(traveler);
        if (hungry) {
            traveler.speakToOwner(TravelerSpeech.Category.HUNGRY);
        }
        return hungry;
    }

    private boolean withinBoundary(Vec3 point) {
        var movement = traveler.getMovement();
        if (mode == TravelerMovement.Mode.FOLLOW) {
            var level = (ServerLevel) traveler.level();
            var owner = traveler.ownerId().map(level.getServer().getPlayerList()::getPlayer).orElse(null);
            if (owner != null && (owner.level() != level || owner.position().distanceToSqr(point) > 16 * 16)) return false;
        }
        return movement.allowsSleep() ? movement.isWithinSleepBoundary(point) : movement.isWithinCombatBoundary(point);
    }

    private boolean loaded(BlockPos pos) {
        ServerLevel level = (ServerLevel) traveler.level();
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.isPositionEntityTicking(pos);
    }

    @Override
    public boolean canUse() {
        if (traveler.tickCount < nextSearch || !hungry() || !traveler.onGround()) return false;
        nextSearch = traveler.tickCount + 40;
        mode = traveler.getMovement().getMode();
        if (!withinBoundary(traveler.position()) || mode == TravelerMovement.Mode.WORK
                && !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())) return false;
        var sites = TravelerWorksites.get((ServerLevel) traveler.level());
        var boxes = sites.nearbyMeals(traveler, SEARCH_RANGE);
        for (int offset = 0; offset < boxes.size(); offset++) {
            int index = Math.floorMod(cursor + offset, boxes.size());
            MealBox box = boxes.get(index);
            if (!withinBoundary(Vec3.atCenterOf(box.pos())) || !loaded(box.pos())
                    || foodSlot(sites.mealContainer(traveler, box)) < 0) continue;
            target = box;
            cursor = index + 1;
            return true;
        }
        return false;
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null && traveler.tickCount < deadline && traveler.getMovement().getMode() == mode
                && hungry() && loaded(target.pos()) && withinBoundary(traveler.position())
                && withinBoundary(Vec3.atCenterOf(target.pos()))
                && (mode != TravelerMovement.Mode.WORK || TravelerWorksites.containsBox(traveler, traveler.getBoundingBox()));
    }

    @Override
    public void start() {
        traveler.getNavigation().stop();
        deadline = traveler.tickCount + 160;
        MealBox box = target;
        if (!inReach(box.pos(), traveler.position(), 2.5)) {
            TravelerWorkScheduler.mealPath(traveler, box.site(), () -> {
                if (target != box || !canContinueToUse()) return;
                if (!walkTo(box.pos())) target = null;
            });
        }
    }

    @Override
    public void stop() {
        TravelerWorkScheduler.cancel(traveler);
        traveler.getNavigation().stop();
        route = null;
        target = null;
        nextSearch = traveler.tickCount + 60;
    }

    @Override
    public void tick() {
        if (!canContinueToUse()) {
            stop();
            return;
        }
        BlockPos pos = target.pos();
        if (traveler.onGround() && inReach(pos, traveler.position(), 2.5)) {
            traveler.getLookControl().setLookAt(Vec3.atCenterOf(pos));
            takeOne(target);
            stop();
        } else if (route == null ? !TravelerWorkScheduler.hasPath(traveler)
                : route.isDone() || route != traveler.getNavigation().getPath() || !safeRoute(route)) {
            stop();
        }
    }

    private boolean inReach(BlockPos pos, Vec3 feet, double reach) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (feet.distanceToSqr(center) > reach * reach || Math.abs(feet.y - pos.getY()) > 1.5) return false;
        Vec3 eye = feet.add(0.0, traveler.getEyeHeight(), 0.0);
        AABB sight = new AABB(eye, center).inflate(0.001);
        if (mode == TravelerMovement.Mode.WORK && !TravelerWorksites.containsBox(traveler, sight)) return false;
        for (BlockPos point : BlockPos.betweenClosed(BlockPos.containing(sight.minX, sight.minY, sight.minZ),
                BlockPos.containing(sight.maxX, sight.maxY, sight.maxZ))) {
            if (!loaded(point)) return false;
        }
        var hit = traveler.level().clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    @Nullable
    private Vec3 stand(BlockPos pos) {
        if (!loaded(pos) || !withinBoundary(Vec3.atBottomCenterOf(pos))) return null;
        if (mode == TravelerMovement.Mode.WORK) return TravelerWorkNavigation.standPosition(traveler, pos);
        return traveler.getMovement().isSafeCombatPosition(pos) ? Vec3.atBottomCenterOf(pos) : null;
    }

    private boolean safeRoute(Path path) {
        if (!path.canReach() || path.isDone() || path.getNodeCount() > MAX_PATH + 1
                || !traveler.getMovement().isCombatPathAllowed(path)) return false;
        BlockPos previous = traveler.blockPosition();
        double length = 0.0;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos pos = path.getNodePos(i);
            length += Math.sqrt(previous.distSqr(pos));
            if (length > MAX_PATH || Math.abs(previous.getY() - pos.getY()) > 1 || !loaded(pos)
                    || !withinBoundary(Vec3.atBottomCenterOf(pos))) return false;
            if ((path.notStarted() || i == path.getNextNodeIndex())
                    && !pos.equals(traveler.blockPosition()) && stand(pos) == null) return false;
            previous = pos;
        }
        return true;
    }

    private boolean walkTo(BlockPos pos) {
        Set<BlockPos> stops = new HashSet<>();
        for (BlockPos point : BlockPos.betweenClosed(pos.offset(-2, -1, -2), pos.offset(2, 1, 2))) {
            Vec3 feet = stand(point);
            if (feet != null && inReach(pos, feet, mode == TravelerMovement.Mode.WORK ? 2.49 : 1.85)) {
                stops.add(point.immutable());
            }
        }
        if (stops.isEmpty()) return false;
        var navigation = traveler.getNavigation();
        route = navigation.createPath(stops, 0);
        if (route == null || !safeRoute(route)) return false;
        if (mode == TravelerMovement.Mode.WORK && navigation instanceof TravelerWorkNavigation work) {
            return work.moveToInteraction(route, TravelerMovement.WALK_SPEED, () -> inReach(pos, traveler.position(), 2.5));
        }
        return navigation.moveTo(route, TravelerMovement.WALK_SPEED);
    }

    private int foodSlot(@Nullable Container container) {
        if (container == null) return -1;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty() && container.canTakeItem(traveler.getSupplies(), slot, stack)
                    && TravelerFood.canHeal(traveler, stack) && traveler.getWork().getInventory().mealSlot(stack) >= 0) return slot;
        }
        return -1;
    }

    private void takeOne(MealBox box) {
        ServerLevel level = (ServerLevel) traveler.level();
        if (TravelerRoster.isStaleDeployment(traveler)) return;
        Container source = TravelerWorksites.get(level).mealContainer(traveler, box);
        if (source == null) return;
        int slot = foodSlot(source);
        if (slot < 0) return;
        int destination = traveler.getWork().getInventory().mealSlot(source.getItem(slot));
        if (destination < 0) return;
        ItemStack moved = source.removeItem(slot, 1);
        if (moved.isEmpty()) return;
        var supplies = traveler.getSupplies();
        ItemStack previous = supplies.getItem(destination);
        if (previous.isEmpty()) supplies.setItem(destination, moved);
        else previous.grow(moved.getCount());
        supplies.setChanged();
        source.setChanged();
        cursor = 0;
    }
}
