package com.traveler.entity;

import com.traveler.worksite.TravelerSmithing;
import com.traveler.worksite.TravelerWorkInventory;
import com.traveler.worksite.TravelerWorkScheduler;
import com.traveler.worksite.TravelerWorksites;
import com.traveler.worksite.TravelerWorksites.RepairOrder;
import com.traveler.worksite.TravelerWorksites.View;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** 顾客同伴自主送修与取回：把低耐久装备送到同主人铁匠铺箱中，修好后取回。 */
final class TravelerRepairTrip extends Goal {
    private static final int POLL_TICKS = 100;
    private static final int RETRY_TICKS = 200;
    private static final int TRIP_TIMEOUT_TICKS = 1200;
    private static final double REACH = 2.5;
    private static final int MAX_PATH_NODES = 1024;
    private static final EquipmentSlot[] EQUIPMENT_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };

    private enum Phase { DELIVER, RETRIEVE }

    private record Carry(@Nullable EquipmentSlot slot, int supplySlot, ItemStack stack) {
        ItemStack current(TravelerEntity traveler) {
            return slot != null ? traveler.getItemBySlot(slot) : traveler.getSupplies().getItem(supplySlot);
        }

        String origin() {
            return slot != null ? slot.name() : "SUPPLIES";
        }
    }

    private final TravelerEntity traveler;
    @Nullable private Phase phase;
    @Nullable private UUID siteId;
    @Nullable private UUID ownerId;
    @Nullable private UUID customerId;
    @Nullable private BlockPos boxPos;
    private List<Carry> carries = List.of();
    private TravelerMovement.Mode mode = TravelerMovement.Mode.HOLD;
    @Nullable private Path route;
    private int deadline;
    private int nextCheck;

    TravelerRepairTrip(TravelerEntity traveler) {
        this.traveler = traveler;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    /** 极低耐久装备自动收入随身补给栏；补给栏满则保留装备稍后重试。 */
    static void emergencyStore(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel) || traveler.level().isClientSide
                || !traveler.isRecruited() || !traveler.isAlive() || traveler.isRemoved()) return;
        var inventory = traveler.getWork().getInventory();
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            ItemStack stack = traveler.getItemBySlot(slot);
            if (!TravelerWorkInventory.emergencyLow(stack)) continue;
            int target = inventory.emergencySupplySlot(stack);
            if (target < 0) continue;
            if (inventory.storeEmergencySupply(target, stack.copy())) {
                traveler.setItemSlot(slot, ItemStack.EMPTY);
            }
        }
    }

    private boolean canStart(ServerLevel level) {
        return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && traveler.isRecruited()
                && traveler.getCharacterId().isPresent() && traveler.ownerId().isPresent()
                && traveler.onGround() && !traveler.isSleeping() && !traveler.getSleep().canUse()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && !traveler.isLeashed() && !traveler.isVehicle() && !traveler.isPassenger()
                && !traveler.isInLiquid() && !TravelerRoster.isStaleDeployment(traveler);
    }

    @Override
    public boolean canUse() {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.tickCount < nextCheck
                || !canStart(level)) return false;
        TravelerMovement.Mode currentMode = traveler.getMovement().getMode();
        if (currentMode == TravelerMovement.Mode.FOLLOW || currentMode == TravelerMovement.Mode.UNAVAILABLE) return false;
        if (currentMode == TravelerMovement.Mode.WORK
                && (!TravelerWorksites.canWork(traveler) || TravelerSchedule.evening(traveler))) return false;
        UUID customer = traveler.getCharacterId().orElse(null);
        UUID owner = traveler.ownerId().orElse(null);
        if (customer == null || owner == null) return false;
        nextCheck = traveler.tickCount + POLL_TICKS;
        TravelerWorksites sites = TravelerWorksites.get(level);
        List<RepairOrder> orders = sites.repairOrdersFor(customer);
        for (RepairOrder order : orders) {
            validateOrder(level, sites, order, owner);
        }
        for (RepairOrder order : sites.repairOrdersFor(customer)) {
            if (!order.fixed()) continue;
            View view = sites.blacksmithSite(order.site(), owner, level);
            if (view == null) {
                sites.removeRepairOrder(order.site(), order.id());
                continue;
            }
            if (!sites.sitePointLoaded(level, order.site(), view.storage())) continue;
            Container storage = TravelerWorksites.repairContainer(level, order.site(), view.storage());
            if (storage == null) {
                sites.removeRepairOrder(order.site(), order.id());
                continue;
            }
            if (findOrderItem(level, order, view, storage) == null) {
                sites.removeRepairOrder(order.site(), order.id());
                continue;
            }
            startTrip(Phase.RETRIEVE, view, view.storage(), customer, owner, currentMode);
            return true;
        }
        List<View> views = new ArrayList<>(sites.blacksmithViews(owner, level));
        views.sort(Comparator.comparingDouble(view -> traveler.distanceToSqr(Vec3.atCenterOf(view.storage()))));
        for (View view : views) {
            if (!sites.sitePointLoaded(level, view.id(), view.storage())) continue;
            Container box = TravelerWorksites.repairContainer(level, view.id(), view.storage());
            if (box == null) continue;
            List<Carry> candidates = deliveryCandidates(view.settings().repairThreshold());
            if (candidates.isEmpty()) continue;
            List<ItemStack> pool = materialPool(level, view);
            if (pool == null) continue;
            List<ItemStack> poolSim = new ArrayList<>(pool);
            List<Carry> chosen = new ArrayList<>();
            List<ItemStack> chosenStacks = new ArrayList<>();
            for (Carry carry : candidates) {
                List<ItemStack> trial = new ArrayList<>(chosenStacks);
                trial.add(carry.stack());
                if (!canStoreAllInto(box, trial)) continue;
                if (!TravelerSmithing.consumeMaterials(carry.stack(), TravelerSmithing.repairTiers(carry.stack()), poolSim)) {
                    continue;
                }
                chosen.add(carry);
                chosenStacks.add(carry.stack());
            }
            if (chosen.isEmpty() || !sites.canAddRepairOrders(view.id(), chosen.size())) continue;
            startTrip(Phase.DELIVER, view, view.storage(), customer, owner, currentMode);
            carries = List.copyOf(chosen);
            return true;
        }
        return false;
    }

    private void validateOrder(ServerLevel level, TravelerWorksites sites, RepairOrder order, UUID owner) {
        View view = sites.blacksmithSite(order.site(), owner, level);
        if (view == null) {
            sites.removeRepairOrder(order.site(), order.id());
            return;
        }
        if (!sites.sitePointLoaded(level, order.site(), view.storage())) return;
        Container storage = TravelerWorksites.repairContainer(level, order.site(), view.storage());
        if (storage == null) {
            sites.removeRepairOrder(order.site(), order.id());
            return;
        }
        FoundItem found = findOrderItem(level, order, view, storage);
        boolean present = found != null;
        if (present && !order.fixed() && repaired(found.stack())) {
            sites.markRepairFixed(order.site(), order.signature());
        } else if (!present && order.fixed()) {
            sites.removeRepairOrder(order.site(), order.id());
        } else if (!present && !sites.repairInFlight(order.site(), level, order.signature())) {
            sites.removeRepairOrder(order.site(), order.id());
        }
    }

    private static boolean repaired(ItemStack stack) {
        return !stack.isDamageableItem() || !stack.isDamaged();
    }

    private void startTrip(Phase target, View view, BlockPos box, UUID customer, UUID owner,
            TravelerMovement.Mode currentMode) {
        phase = target;
        siteId = view.id();
        boxPos = box.immutable();
        customerId = customer;
        ownerId = owner;
        mode = currentMode;
        carries = List.of();
        route = null;
        deadline = traveler.tickCount + TRIP_TIMEOUT_TICKS;
    }

    /** 必须在目标 start() 之后登记寻路：GoalSelector 会先停止低优先级工作目标，避免路径被其 cancel 清除。 */
    private void requestPath(Phase target) {
        UUID site = siteId;
        if (site == null || boxPos == null) return;
        BlockPos box = boxPos;
        TravelerWorkScheduler.tripPath(traveler, site, () -> {
            if (phase != target || !site.equals(siteId) || !box.equals(boxPos) || !canContinueToUse()) return;
            if (!walkTo(box)) stopTrip(RETRY_TICKS);
        });
    }

    private void stopTrip(int delay) {
        phase = null;
        siteId = null;
        ownerId = null;
        customerId = null;
        boxPos = null;
        carries = List.of();
        route = null;
        nextCheck = traveler.tickCount + Math.max(POLL_TICKS, delay);
        traveler.getNavigation().stop();
        TravelerWorkScheduler.cancel(traveler);
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public boolean canContinueToUse() {
        if (phase == null || siteId == null || ownerId == null || customerId == null || boxPos == null) return false;
        if (traveler.tickCount > deadline) return false;
        if (!traveler.isAlive() || traveler.isRemoved() || traveler.isNoAi() || !traveler.isRecruited()
                || traveler.getTarget() != null || traveler.isSkillCasting() || traveler.isSleeping()
                || traveler.getSleep().canUse() || traveler.isLeashed() || traveler.isVehicle()
                || traveler.isPassenger() || traveler.isInLiquid()
                || traveler.ownerId().filter(ownerId::equals).isEmpty()
                || traveler.getCharacterId().filter(customerId::equals).isEmpty()) return false;
        if (!(traveler.level() instanceof ServerLevel level)) return false;
        TravelerMovement.Mode currentMode = traveler.getMovement().getMode();
        if (currentMode != mode || currentMode == TravelerMovement.Mode.FOLLOW
                || currentMode == TravelerMovement.Mode.UNAVAILABLE) return false;
        if (currentMode == TravelerMovement.Mode.WORK
                && (!TravelerWorksites.canWork(traveler) || TravelerSchedule.evening(traveler))) return false;
        TravelerWorksites sites = TravelerWorksites.get(level);
        View view = sites.blacksmithSite(siteId, ownerId, level);
        if (view == null || !view.storage().equals(boxPos)) return false;
        if (phase == Phase.DELIVER && !sites.hasLiveBlacksmith(siteId, level)) return false;
        return sites.sitePointLoaded(level, siteId, boxPos);
    }

    @Override
    public void start() {
        traveler.getNavigation().stop();
        route = null;
        if (phase != null && boxPos != null && !inReach(boxPos, traveler.position(), REACH)) {
            requestPath(phase);
        }
    }

    @Override
    public void stop() {
        if (phase != null) {
            stopTrip(POLL_TICKS);
        } else {
            traveler.getNavigation().stop();
            TravelerWorkScheduler.cancel(traveler);
        }
    }

    @Override
    public void tick() {
        if (phase == null || !(traveler.level() instanceof ServerLevel level)) return;
        if (traveler.onGround() && inReach(boxPos, traveler.position(), REACH)) {
            traveler.getNavigation().stop();
            TravelerWorkScheduler.cancel(traveler);
            route = null;
            traveler.getLookControl().setLookAt(Vec3.atCenterOf(boxPos));
            boolean success = phase == Phase.DELIVER ? deliver(level) : retrieve(level);
            stopTrip(success ? POLL_TICKS : RETRY_TICKS);
            return;
        }
        if (route == null) {
            if (!TravelerWorkScheduler.hasPath(traveler)) stopTrip(RETRY_TICKS);
        } else if (route.isDone() || route != traveler.getNavigation().getPath() || !safeRoute(level, route)) {
            stopTrip(RETRY_TICKS);
        }
    }

    private boolean deliver(ServerLevel level) {
        TravelerWorksites sites = TravelerWorksites.get(level);
        View view = sites.blacksmithSite(siteId, ownerId, level);
        if (view == null || !view.error().isEmpty() || !view.storage().equals(boxPos)
                || !sites.hasLiveBlacksmith(siteId, level)) return false;
        Container box = TravelerWorksites.repairContainer(level, siteId, boxPos);
        if (box == null) return false;
        int threshold = view.settings().repairThreshold();
        var inventory = traveler.getWork().getInventory();
        List<Carry> current = new ArrayList<>();
        for (Carry carry : carries) {
            ItemStack stack = carry.current(traveler);
            if (stack.isEmpty() || !ItemStack.isSameItemSameComponents(stack, carry.stack())
                    || !eligibleForRepair(stack, threshold)) continue;
            if (carry.slot() == null && inventory.isSupplySlotBusy(carry.supplySlot())) continue;
            current.add(new Carry(carry.slot(), carry.supplySlot(), stack.copy()));
        }
        if (current.isEmpty()) return false;
        current.sort(remainingComparator());
        List<ItemStack> pool = materialPool(level, view);
        if (pool == null) return false;
        List<ItemStack> poolSim = new ArrayList<>(pool);
        List<Carry> chosen = new ArrayList<>();
        List<ItemStack> chosenStacks = new ArrayList<>();
        for (Carry carry : current) {
            List<ItemStack> trial = new ArrayList<>(chosenStacks);
            trial.add(carry.stack());
            if (!canStoreAllInto(box, trial)) continue;
            if (!TravelerSmithing.consumeMaterials(carry.stack(), TravelerSmithing.repairTiers(carry.stack()), poolSim)) {
                continue;
            }
            chosen.add(carry);
            chosenStacks.add(carry.stack());
        }
        if (chosen.isEmpty() || !sites.canAddRepairOrders(siteId, chosen.size())) return false;
        List<ItemStack> simulated = containerSlots(box);
        List<List<int[]>> plans = new ArrayList<>();
        for (Carry carry : chosen) {
            List<int[]> ops = planInsert(box, simulated, carry.stack());
            if (ops == null) return false;
            plans.add(ops);
        }
        for (int index = 0; index < chosen.size(); index++) {
            Carry carry = chosen.get(index);
            for (int[] op : plans.get(index)) {
                int slot = op[0];
                int amount = op[1];
                ItemStack target = box.getItem(slot);
                if (target.isEmpty()) box.setItem(slot, carry.stack().copyWithCount(amount));
                else target.grow(amount);
            }
        }
        box.setChanged();
        for (Carry carry : chosen) {
            if (carry.slot() != null) {
                traveler.setItemSlot(carry.slot(), ItemStack.EMPTY);
            } else {
                traveler.getSupplies().setItem(carry.supplySlot(), ItemStack.EMPTY);
                traveler.getSupplies().setChanged();
            }
            sites.addRepairOrder(siteId, customerId, TravelerSmithing.signature(level, carry.stack()), carry.origin());
        }
        return true;
    }

    private boolean retrieve(ServerLevel level) {
        TravelerWorksites sites = TravelerWorksites.get(level);
        View view = sites.blacksmithSite(siteId, ownerId, level);
        if (view == null || !view.storage().equals(boxPos)) return false;
        Container storage = TravelerWorksites.repairContainer(level, siteId, boxPos);
        if (storage == null) return false;
        List<RepairOrder> orders = new ArrayList<>();
        for (RepairOrder order : sites.repairOrdersFor(customerId)) {
            if (!order.site().equals(siteId)) continue;
            if (order.fixed()) {
                orders.add(order);
            } else {
                FoundItem found = findOrderItem(level, order, view, storage);
                if (found != null && repaired(found.stack())) orders.add(order);
            }
        }
        boolean progressed = false;
        for (RepairOrder order : orders) {
            FoundItem found = findOrderItem(level, order, view, storage);
            if (found == null) {
                sites.removeRepairOrder(siteId, order.id());
                progressed = true;
                continue;
            }
            ItemStack retrieved = found.stack().copy();
            EquipmentSlot targetSlot = null;
            if (!"SUPPLIES".equals(order.origin())) {
                for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
                    if (slot.name().equals(order.origin())) {
                        targetSlot = slot;
                        break;
                    }
                }
            }
            if (targetSlot != null && !traveler.getItemBySlot(targetSlot).isEmpty()) targetSlot = null;
            if (targetSlot != null) {
                if (found.container().removeItem(found.slot(), retrieved.getCount()).isEmpty()) continue;
                found.container().setChanged();
                traveler.setItemSlot(targetSlot, retrieved);
                sites.removeRepairOrder(siteId, order.id());
                progressed = true;
                continue;
            }
            var inventory = traveler.getWork().getInventory();
            int slot = inventory.freeSupplySlotFor(retrieved);
            if (slot < 0) continue;
            if (found.container().removeItem(found.slot(), retrieved.getCount()).isEmpty()) continue;
            found.container().setChanged();
            if (inventory.storeSupply(slot, retrieved)) {
                sites.removeRepairOrder(siteId, order.id());
                progressed = true;
            } else {
                insertInto(found.container(), retrieved);
            }
        }
        return progressed;
    }

    private record FoundItem(Container container, int slot, ItemStack stack) { }

    @Nullable
    private FoundItem findOrderItem(ServerLevel level, RepairOrder order, View view, Container storage) {
        FoundItem best = bestMatch(level, order.signature(), storage);
        if (best != null && best.stack().isDamageableItem() && best.stack().getDamageValue() == 0) return best;
        for (BlockPos input : view.settings().inputs()) {
            Container container = TravelerWorksites.repairContainer(level, order.site(), input);
            if (container == null) continue;
            FoundItem candidate = bestMatch(level, order.signature(), container);
            if (candidate == null) continue;
            if (best == null || damageOf(candidate.stack()) < damageOf(best.stack())) best = candidate;
            if (best.stack().isDamageableItem() && best.stack().getDamageValue() == 0) return best;
        }
        return best;
    }

    @Nullable
    private static FoundItem bestMatch(ServerLevel level, String signature, Container container) {
        FoundItem best = null;
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty() || !TravelerSmithing.signature(level, stack).equals(signature)) continue;
            if (best == null || damageOf(stack) < damageOf(best.stack())) {
                best = new FoundItem(container, slot, stack.copy());
            }
        }
        return best;
    }

    private static int damageOf(ItemStack stack) {
        return stack.isDamageableItem() ? stack.getDamageValue() : 0;
    }

    private List<Carry> deliveryCandidates(int threshold) {
        List<Carry> result = new ArrayList<>();
        for (EquipmentSlot slot : EQUIPMENT_SLOTS) {
            ItemStack stack = traveler.getItemBySlot(slot);
            if (eligibleForRepair(stack, threshold)) result.add(new Carry(slot, -1, stack.copy()));
        }
        var inventory = traveler.getWork().getInventory();
        var supplies = traveler.getSupplies();
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            if (inventory.isSupplySlotBusy(slot)) continue;
            ItemStack stack = supplies.getItem(slot);
            if (eligibleForRepair(stack, threshold)) result.add(new Carry(null, slot, stack.copy()));
        }
        result.sort(remainingComparator());
        return result;
    }

    /** 岗位工具在既有 10% 换备件线以下也应送修，避免阈值低于 10% 时只反复找备件。 */
    private boolean eligibleForRepair(ItemStack stack, int threshold) {
        if (TravelerWorkInventory.isBlacksmithHammer(stack)) return false;
        int effective = traveler.getWork().getInventory().isWorkTool(stack) ? Math.max(threshold, 10) : threshold;
        return belowThreshold(stack, effective);
    }

    private static boolean belowThreshold(ItemStack stack, int threshold) {
        if (stack.isEmpty() || !stack.isDamageableItem() || !stack.isDamaged()) return false;
        int max = stack.getMaxDamage();
        if (max <= 0) return false;
        long remaining = max - stack.getDamageValue();
        return remaining * 100L < (long) max * threshold;
    }

    private static Comparator<Carry> remainingComparator() {
        return Comparator.comparingDouble(carry -> {
            int max = Math.max(1, carry.stack().getMaxDamage());
            return (double) (max - carry.stack().getDamageValue()) / max;
        });
    }

    @Nullable
    private List<ItemStack> materialPool(ServerLevel level, View view) {
        Container storage = TravelerWorksites.repairContainer(level, view.id(), view.storage());
        if (storage == null) return null;
        List<ItemStack> pool = new ArrayList<>();
        collectContainer(storage, pool);
        for (BlockPos input : view.settings().inputs()) {
            Container container = TravelerWorksites.repairContainer(level, view.id(), input);
            if (container != null) collectContainer(container, pool);
        }
        return pool;
    }

    private static void collectContainer(Container container, List<ItemStack> pool) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (!stack.isEmpty()) pool.add(stack.copy());
        }
    }

    private static List<ItemStack> containerSlots(Container container) {
        List<ItemStack> slots = new ArrayList<>(container.getContainerSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            slots.add(container.getItem(slot).copy());
        }
        return slots;
    }

    @Nullable
    private static List<int[]> planInsert(Container container, List<ItemStack> slots, ItemStack stack) {
        List<int[]> ops = new ArrayList<>();
        int remaining = stack.getCount();
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int slot = 0; slot < slots.size() && remaining > 0; slot++) {
                ItemStack current = slots.get(slot);
                if (!container.canPlaceItem(slot, stack)) continue;
                if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                        : !current.isEmpty()) continue;
                int moved = Math.min(remaining, container.getMaxStackSize(stack) - current.getCount());
                if (moved <= 0) continue;
                ops.add(new int[] {slot, moved});
                if (current.isEmpty()) slots.set(slot, stack.copyWithCount(moved));
                else current.grow(moved);
                remaining -= moved;
            }
        }
        return remaining <= 0 ? ops : null;
    }

    private static boolean canStoreAllInto(Container container, List<ItemStack> stacks) {
        List<ItemStack> slots = containerSlots(container);
        for (ItemStack stack : stacks) {
            if (planInsert(container, slots, stack) == null) return false;
        }
        return true;
    }

    private static boolean insertInto(Container container, ItemStack stack) {
        List<ItemStack> slots = containerSlots(container);
        List<int[]> ops = planInsert(container, slots, stack);
        if (ops == null) return false;
        for (int[] op : ops) {
            ItemStack target = container.getItem(op[0]);
            if (target.isEmpty()) container.setItem(op[0], stack.copyWithCount(op[1]));
            else target.grow(op[1]);
        }
        container.setChanged();
        return true;
    }

    private boolean walkTo(BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level)) return false;
        Set<BlockPos> stops = new HashSet<>();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    BlockPos candidate = pos.offset(dx, dy, dz);
                    Vec3 feet = safeStand(level, candidate);
                    if (feet != null && inReach(pos, feet, REACH)) stops.add(candidate.immutable());
                }
            }
        }
        if (stops.isEmpty()) return false;
        var navigation = traveler.getNavigation();
        route = navigation instanceof TravelerWorkNavigation workNavigation
                ? workNavigation.createLongPath(stops) : navigation.createPath(stops, 0);
        if (route == null || !safeRoute(level, route)) return false;
        double speed = traveler.getNavigationSpeed(TravelerMovement.WALK_SPEED);
        if (mode == TravelerMovement.Mode.WORK && navigation instanceof TravelerWorkNavigation work) {
            return work.moveToInteraction(route, speed, () -> inReach(pos, traveler.position(), REACH));
        }
        return navigation.moveTo(route, speed);
    }

    private boolean safeRoute(ServerLevel level, Path path) {
        if (!path.canReach() || path.isDone() || path.getNodeCount() > MAX_PATH_NODES) return false;
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            if (!loaded(level, path.getNodePos(i))) return false;
        }
        return true;
    }

    @Nullable
    private Vec3 safeStand(ServerLevel level, BlockPos pos) {
        if (!loaded(level, pos) || level.isOutsideBuildHeight(pos.below())) return null;
        BlockPos below = pos.below();
        if (!level.getBlockState(below).entityCanStandOn(level, below, traveler)) return null;
        Vec3 feet = Vec3.atBottomCenterOf(pos);
        AABB box = traveler.getDimensions(Pose.STANDING).makeBoundingBox(feet);
        if (!level.getWorldBorder().isWithinBounds(box) || level.containsAnyLiquid(box)
                || !level.noCollision(traveler, box)) return null;
        for (BlockPos nearby : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 2, 1))) {
            if (!loaded(level, nearby) && !nearby.equals(pos.below())) return null;
            var state = level.getBlockState(nearby);
            if (state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)
                    || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)
                    || state.is(net.minecraft.tags.BlockTags.PORTALS)) return null;
        }
        return feet;
    }

    private boolean loaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.isPositionEntityTicking(pos);
    }

    private boolean inReach(BlockPos pos, Vec3 feet, double reach) {
        if (!(traveler.level() instanceof ServerLevel level)) return false;
        Vec3 center = Vec3.atCenterOf(pos);
        if (feet.distanceToSqr(center) > reach * reach || Math.abs(feet.y - pos.getY()) > 1.5) return false;
        Vec3 eye = feet.add(0.0, traveler.getEyeHeight(), 0.0);
        AABB sight = new AABB(eye, center).inflate(0.001);
        for (BlockPos point : BlockPos.betweenClosed(BlockPos.containing(sight.minX, sight.minY, sight.minZ),
                BlockPos.containing(sight.maxX, sight.maxY, sight.maxZ))) {
            if (!loaded(level, point)) return false;
        }
        var hit = level.clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }
}
