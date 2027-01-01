package com.traveler.entity;

import com.traveler.worksite.TravelerAlchemy;
import com.traveler.worksite.TravelerCooking;
import com.traveler.worksite.TravelerRanching;
import com.traveler.worksite.TravelerSmithing;
import com.traveler.worksite.TravelerWorkAction;
import com.traveler.worksite.TravelerWorkInventory;
import com.traveler.worksite.TravelerWorkScheduler;
import com.traveler.worksite.TravelerWorkTasks;
import com.traveler.worksite.TravelerWorksites;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class TravelerWork extends Goal {
    public enum Status {
        INACTIVE, WAITING, MOVING, WORKING, RETURNING_STORAGE, STORAGE_FULL, STORAGE_MISSING,
        STORAGE_UNAVAILABLE, NO_TOOL, NO_SPARE, OLD_TOOL_BLOCKED, UNREACHABLE, OUTSIDE,
        COMBAT, RESTING, NO_BED, INVALID_BED, BED_UNREACHABLE, GOING_TO_BED, SLEEPING,
        QUEUED, RECOVERY_REQUIRED, INTERRUPTED, NO_SUPPLIES, CARRY_FULL,
        FARM_UNSET, NO_SEEDS, REPLANT_BLOCKED, GRIEFING_DISABLED,
        FISHING_UNSET, FISHING_SPOT_INVALID, FISHING_CAST, FISHING, FISHING_BITE,
        TREE_VALIDATING, TREE_UNTRUSTED, TREE_OUTSIDE, TREE_TOO_LARGE, TREE_LEAVES,
        TREE_REPLANT, TREE_NO_SAPLINGS, TREE_REPLANT_BLOCKED,
        LIFE_SETUP, LIFE_UNAVAILABLE, RANCH_SCANNING, RANCH_LIMIT, RANCH_BREEDING,
        RANCH_CULLING, RANCH_PICKUP, RANCH_NO_FOOD, RANCH_SHEARING, RANCH_HATCHING, RANCH_BLOCKED,
        CHEF_NO_RECIPE, CHEF_TAKING, CHEF_CRAFTING, CHEF_LOADING, CHEF_COLLECTING,
        CHEF_NO_INGREDIENTS, CHEF_NO_FUEL, CHEF_FURNACE_BUSY, CHEF_RECHECK, CHEF_RETURNING, CHEF_REMAINDER_FULL,
        SMITH_NO_REPAIR, SMITH_NO_MATERIALS, SMITH_TAKING, SMITH_WORKING, SMITH_RECHECK, SMITH_RETURNING,
        SMITH_STORAGE_FULL, SMITH_NO_HAMMER,
        SMITH_SMELT_WAITING, SMITH_NO_SMELT_INPUT, SMITH_NO_FUEL, SMITH_FURNACE_BUSY,
        SMITH_SMELT_STORAGE_FULL, SMITH_SMELT_TAKING, SMITH_SMELT_WORKING,
        ALCHEMIST_IDLE, ALCHEMIST_NO_LIST, ALCHEMIST_NO_STANDS, ALCHEMIST_NO_SEEDS, ALCHEMIST_NO_WATER,
        ALCHEMIST_NO_TABLE, ALCHEMIST_NO_BOTTLES, ALCHEMIST_NO_MATERIALS, ALCHEMIST_NO_FUEL,
        ALCHEMIST_TAKING, ALCHEMIST_RETURNING, ALCHEMIST_PLANTING, ALCHEMIST_HARVESTING,
        ALCHEMIST_FILLING, ALCHEMIST_CRAFTING, ALCHEMIST_LOADING, ALCHEMIST_BREW_WAITING,
        ALCHEMIST_COLLECTING, ALCHEMIST_RECHECK, ALCHEMIST_STORAGE_FULL, ALCHEMIST_DEPOSITING,
        ALCHEMIST_WAIT_GLASS
    }

    private final TravelerEntity traveler;
    private final TravelerWorkInventory inventory;
    private final TravelerCooking cooking;
    private final TravelerSmithing smithing;
    private final TravelerAlchemy alchemy;
    private static final long TARGET_DEFER_TICKS = 200L;
    private final Map<TravelerWorkTasks.Target, Long> deferredTargets = new HashMap<>();
    private Status status = Status.INACTIVE;
    @Nullable private TravelerWorkTasks.Target target;
    @Nullable private TravelerWorkAction.Plan plan;
    @Nullable private BlockPos destination;
    @Nullable private BlockPos blockedRanchInput;
    private int generation;
    private int retryTicks;
    private int repathTicks;
    private int actionTicks;
    private int stalledTicks;
    /** Ticks spent navigating towards one target without ever satisfying its reach check. */
    private int approachTicks;
    @Nullable private BlockPos approachGoal;
    private Vec3 progress = Vec3.ZERO;
    private boolean returningCargo;
    private boolean eveningDepositDone;
    private int eveningDepositTicks;
    private boolean wasSleeping;
    private boolean returningToWork;
    private int ranchActionFailures;
    private boolean awaitingRanchClaim;
    private boolean ranchActionQueued;
    private boolean ranchPathQueued;

    public TravelerWork(TravelerEntity traveler) {
        this.traveler = traveler;
        inventory = new TravelerWorkInventory(traveler);
        cooking = new TravelerCooking(traveler, inventory);
        smithing = new TravelerSmithing(traveler, inventory);
        alchemy = new TravelerAlchemy(traveler, inventory);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public TravelerWorkInventory getInventory() {
        return inventory;
    }

    public com.traveler.worksite.TravelerAlchemy getAlchemy() {
        return alchemy;
    }

    /** 铁匠当前计划、搬运位或待回箱物品中是否持有匹配工单签名的装备。 */
    public boolean smithingHolds(ServerLevel level, String signature) {
        return smithing.holdsSignature(level, signature);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.put("Inventory", inventory.save());
        tag.put("Cooking", cooking.save());
        tag.put("Smithing", smithing.save());
        tag.put("Alchemy", alchemy.save());
        tag.putInt("RetryTicks", retryTicks);
        tag.putBoolean("ReturningCargo", returningCargo);
        tag.putBoolean("ReturningToWork", returningToWork || traveler.isSleeping()
                || traveler.getSleep().getStatus() == TravelerSleep.Status.SLEEPING);
        if (lifeSetupProfession() && traveler.level() instanceof ServerLevel
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK) {
            var view = TravelerWorksites.view(traveler);
            if (view != null) {
                CompoundTag life = new CompoundTag();
                life.putUUID("Worksite", view.id());
                life.putString("Dimension", view.dimension().toString());
                life.putString("State", status == Status.LIFE_SETUP ? "standby" : "revalidate");
                tag.put("LifeTask", life);
            }
        }
        return tag;
    }

    public void load(CompoundTag tag) {
        cooking.interrupt();
        smithing.interrupt();
        alchemy.interrupt();
        deferredTargets.clear();
        inventory.load(tag.getCompound("Inventory"));
        cooking.load(tag.getCompound("Cooking"));
        smithing.load(tag.getCompound("Smithing"));
        alchemy.load(tag.getCompound("Alchemy"));
        retryTicks = Math.clamp(tag.getInt("RetryTicks"), 0, 200);
        returningCargo = tag.getBoolean("ReturningCargo");
        returningToWork = tag.getBoolean("ReturningToWork");
        target = null;
        plan = null;
        destination = null;
        blockedRanchInput = null;
        generation++;
        repathTicks = 0;
        actionTicks = 0;
        stalledTicks = 0;
        ranchActionFailures = 0;
        awaitingRanchClaim = false;
        ranchActionQueued = false;
        ranchPathQueued = false;
        status = Status.INACTIVE;
        if (lifeSetupProfession() && traveler.level() instanceof ServerLevel level
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && tag.contains("LifeTask", Tag.TAG_COMPOUND)) {
            CompoundTag life = tag.getCompound("LifeTask");
            var view = TravelerWorksites.view(traveler);
            boolean valid = view != null && TravelerWorksites.canWork(traveler)
                    && life.hasUUID("Worksite") && life.getUUID("Worksite").equals(view.id())
                    && life.getString("Dimension").equals(level.dimension().location().toString())
                    && view.dimension().equals(level.dimension().location())
                    && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                    && view.error().isEmpty();
            status = valid && life.getString("State").equals("standby") ? Status.LIFE_SETUP : Status.LIFE_UNAVAILABLE;
        }
    }

    private boolean lifeSetupProfession() {
        var profession = traveler.getProgression().getProfession();
        return profession == TravelerProgression.Profession.RANCHER || profession == TravelerProgression.Profession.CHEF
                || profession == TravelerProgression.Profession.BLACKSMITH
                || profession == TravelerProgression.Profession.ALCHEMIST;
    }

    private boolean farmer() {
        return traveler.getProgression().getProfession() == TravelerProgression.Profession.FARMER;
    }

    private boolean lumberjack() {
        return traveler.getProgression().getProfession() == TravelerProgression.Profession.LUMBERJACK;
    }

    private boolean usesBlockApproach() {
        return farmer() || lifeSetupProfession();
    }

    private TravelerWorkTasks tasks() {
        return TravelerWorksites.get((ServerLevel) traveler.level()).tasks();
    }

    private TravelerRanching ranching() {
        return TravelerWorksites.get((ServerLevel) traveler.level()).ranching();
    }

    private boolean hasTask() {
        return target != null || cooking.hasTask() || smithing.hasTask() || alchemy.hasTask()
                || traveler.level() instanceof ServerLevel
                && (ranching().has(traveler) || ranching().requested(traveler));
    }

    private boolean working() {
        return traveler.level() instanceof ServerLevel && traveler.isRecruited() && traveler.isAlive()
                && !traveler.isRemoved() && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK;
    }

    private boolean interrupted() {
        return !working() || traveler.isNoAi() || traveler.getTarget() != null || traveler.isSkillCasting()
                || traveler.isSleeping() || traveler.isPassenger() && !TravelerMounts.isRiding(traveler)
                || traveler.isVehicle() || traveler.isLeashed();
    }

    private boolean night() {
        return TravelerSchedule.evening(traveler);
    }

    /** 农民、伐木工、牧场工与炼金术师使用 18 格回箱阈值与停工后回箱规则。 */
    private boolean bulkCarrier() {
        var profession = traveler.getProgression().getProfession();
        return profession == TravelerProgression.Profession.FARMER
                || profession == TravelerProgression.Profession.LUMBERJACK
                || profession == TravelerProgression.Profession.RANCHER
                || profession == TravelerProgression.Profession.ALCHEMIST;
    }

    private boolean returnCargoDue() {
        return bulkCarrier() ? inventory.occupiedSlots() >= 18 : inventory.cargoPercent() >= 80;
    }

    /** 18:00 停工后、尚未休息前，批量搬运职业需要先回箱存放一次。 */
    public boolean isEveningDeliveryPending() {
        return working() && bulkCarrier() && night() && !eveningDepositDone
                && eveningDepositTicks < 600 && inventory.hasCargo();
    }

    public void serverTick() {
        boolean sleeping = traveler.isSleeping()
                || traveler.getSleep().getStatus() == TravelerSleep.Status.SLEEPING;
        if (wasSleeping && !traveler.isSleeping() && !night() && working()) {
            returningToWork = true;
            retryTicks = 0;
            repathTicks = 0;
            destination = null;
            traveler.getNavigation().stop();
        }
        wasSleeping = sleeping;
        if (retryTicks > 0) retryTicks--;
        if (repathTicks > 0) repathTicks--;
        if (!working()) {
            if (hasTask()) interrupt();
            wasSleeping = false;
            returningToWork = false;
            eveningDepositDone = false;
            eveningDepositTicks = 0;
            status = Status.INACTIVE;
            return;
        }
        if (!night()) {
            eveningDepositDone = false;
            eveningDepositTicks = 0;
        } else if (traveler.getTarget() == null && bulkCarrier()) {
            if (!inventory.hasCargo()) {
                eveningDepositDone = true;
                eveningDepositTicks = 0;
            } else if (!eveningDepositDone) {
                eveningDepositTicks++;
                if (eveningDepositTicks >= 600) {
                    eveningDepositDone = true;
                }
            }
        }
        if (traveler.getTarget() != null) {
            if (hasTask() || status != Status.COMBAT) interrupt();
            inventory.equipForCombat();
            status = Status.COMBAT;
        } else if (night()) {
            if (hasTask()) interrupt();
            if (working()) {
                if (isEveningDeliveryPending()) {
                    status = Status.RETURNING_STORAGE;
                } else if (traveler.isSleeping()) {
                    status = Status.SLEEPING;
                } else if (traveler.getSleep().getStatus() == TravelerSleep.Status.GOING_TO_BED) {
                    status = Status.GOING_TO_BED;
                } else {
                    status = Status.RESTING;
                }
            }
        } else if (traveler.isNoAi() || traveler.isLeashed() || traveler.isVehicle()
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler)) {
            interrupt();
        }
    }

    public void interrupt() {
        generation++;
        TravelerWorkScheduler.cancel(traveler);
        cooking.interrupt();
        smithing.interrupt();
        alchemy.interrupt();
        deferredTargets.clear();
        if (target != null) {
            TravelerWorkAction action = TravelerWorkAction.get(target.kind());
            if (action != null) action.cancel(traveler, target);
        }
        if (traveler.level() instanceof ServerLevel && traveler.getCharacterId().isPresent()) {
            tasks().release(traveler);
            ranching().release(traveler);
        }
        target = null;
        plan = null;
        destination = null;
        blockedRanchInput = null;
        returningToWork = false;
        actionTicks = 0;
        stalledTicks = 0;
        repathTicks = 0;
        status = Status.INTERRUPTED;
        resetRanchMovement();
    }

    @Override
    public boolean canUse() {
        return !interrupted() && (!night() || isEveningDeliveryPending());
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void start() {
        progress = traveler.position();
        stalledTicks = 0;
    }

    @Override
    public void stop() {
        interrupt();
        traveler.getNavigation().stop();
    }

    @Override
    public void tick() {
        if (interrupted()) return;
        if (!TravelerWorksites.canWork(traveler)) {
            releaseTask();
            waitFor(Status.STORAGE_UNAVAILABLE);
            return;
        }
        if (!TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())) {
            Path path = traveler.getNavigation().getPath();
            if (path != null && !path.isDone() && path.canReach()
                    && path.getTarget() != null && TravelerWorksites.contains(traveler, path.getTarget())) {
                // Keep following an active path whose destination is inside the worksite. Paths may
                // briefly cross an unselected neighbour chunk while walking back to a target.
                return;
            }
            if (hasTask()) releaseTask();
            returnToWorksite();
            return;
        }
        if (night()) {
            if (isEveningDeliveryPending()) {
                if (target != null || cooking.hasTask() || smithing.hasTask() || alchemy.hasTask()) releaseTask();
                returningCargo = true;
                tickStorage();
                if (!inventory.hasCargo()) {
                    eveningDepositDone = true;
                    eveningDepositTicks = 0;
                    returningCargo = false;
                }
            } else {
                rest(traveler.getSleep().getStatus());
            }
            return;
        }
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.RANCHER) {
            tickRanch();
            return;
        }
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.CHEF) {
            if (retryTicks > 0) return;
            if (returningToWork) {
                if (!idleAtWorkplace(Status.WAITING)) return;
                returningToWork = false;
            }
            cooking.tick(this::approachWorkBlock, this::waitFor);
            return;
        }
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH) {
            tickBlacksmith();
            return;
        }
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.ALCHEMIST) {
            if (retryTicks > 0) return;
            if (returningToWork) {
                if (!idleAtWorkplace(Status.WAITING)) return;
                returningToWork = false;
            }
            alchemy.tick(this::approachWorkBlock, this::waitFor);
            return;
        }
        if (returningToWork) {
            if (retryTicks > 0 || !idleAtWorkplace(Status.WAITING)) return;
            returningToWork = false;
        }
        if (target != null) {
            if (tasks().owns(traveler, target)) tasks().heartbeat(traveler);
            else releaseTask();
        } else if (traveler.getProgression().getProfession().isLifeProfession()) {
            inventory.releaseMissingReservations();
        }
        if (retryTicks > 0) return;
        if (returnCargoDue()) returningCargo = true;
        if (returningCargo || inventory.needsTool() || inventory.needsReplacement()
                || inventory.needsSupplies() || !inventory.equipForWork()) {
            tickStorage();
            return;
        }
        BlockPos storage = TravelerWorksites.storage(traveler);
        if (storage == null || !TravelerWorksites.contains(traveler, storage)) {
            releaseTask();
            waitFor(Status.STORAGE_UNAVAILABLE);
            return;
        }
        if (!inventory.isStorageAvailable(storage)) {
            releaseTask();
            waitFor(Status.STORAGE_MISSING);
            retryTicks = 100;
            return;
        }
        if (target == null) {
            if (!deferredTargets.isEmpty()) {
                long now = traveler.level().getGameTime();
                deferredTargets.entrySet().removeIf(entry -> now >= entry.getValue()
                        || !TravelerWorksites.contains(traveler, entry.getKey().pos()));
            }
            target = tasks().claim(traveler, deferredTargets.keySet());
            plan = null;
            actionTicks = 0;
        }
        if (target == null) {
            if (inventory.hasCargo() && !bulkCarrier()) {
                returningCargo = true;
                tickStorage();
            } else {
                Status idle = tasks().hasRecovery(traveler) ? Status.RECOVERY_REQUIRED
                        : switch (traveler.getProgression().getProfession()) {
                            case FARMER -> com.traveler.worksite.TravelerFarming.idleStatus(traveler);
                            case FISHER -> com.traveler.worksite.TravelerFishing.idleStatus(traveler);
                            case LUMBERJACK -> com.traveler.worksite.TravelerTrees.idleStatus(traveler);
                            default -> Status.WAITING;
                        };
                if (idle == Status.WAITING
                        || traveler.getProgression().getProfession() == TravelerProgression.Profession.LUMBERJACK) {
                    idleAtWorkplace(idle);
                } else {
                    waitFor(idle);
                }
            }
            return;
        }
        tasks().heartbeat(traveler);
        TravelerWorkAction action = TravelerWorkAction.get(target.kind());
        if (!tasks().owns(traveler, target) || !TravelerWorksites.contains(traveler, target.pos())) {
            releaseTask();
            waitFor(Status.WAITING);
            return;
        }
        if (tasks().phase(target) != TravelerWorkTasks.Phase.UNEXECUTED) {
            waitFor(Status.RECOVERY_REQUIRED);
            return;
        }
        if (action == null || !action.valid(traveler, target)) {
            deferTarget(target);
            releaseTask();
            retryTicks = 40;
            waitFor(Status.WAITING);
            return;
        }
        if (!atTarget(action, target)) {
            if (lumberjack() && com.traveler.worksite.TravelerTrees.KIND.equals(target.kind())
                    && com.traveler.worksite.TravelerTrees.clearBlockingLeaves(traveler)) {
                traveler.getNavigation().stop();
                destination = null;
                repathTicks = 0;
                status = Status.TREE_LEAVES;
                return;
            }
            // Walking towards a target that the reach check keeps rejecting would otherwise loop
            // forever: the lumberjack shuffles around the trunk, progress resets stalledTicks, and
            // the worker never chops. Give up on this stand after a bounded wait.
            if (target.pos().equals(approachGoal)) {
                if (++approachTicks >= 200) {
                    approachGoal = null;
                    approachTicks = 0;
                    failPath();
                    return;
                }
            } else {
                approachGoal = target.pos().immutable();
                approachTicks = 0;
            }
            double range = action.interactionRange(traveler, target);
            boolean requireLineOfSight = action.requiresLineOfSight();
            if (!action.requiresExactPosition()) {
                navigate(target.pos(), Status.MOVING, range, requireLineOfSight);
            } else {
                navigate(target.pos(), Status.MOVING, 0.0, requireLineOfSight);
            }
            return;
        }
        approachGoal = null;
        approachTicks = 0;
        if (farmer()) finishBlockApproach();
        else traveler.getNavigation().stop();
        action.lookAt(traveler, target, plan);
        if (plan == null && !action.ready(traveler, target)) {
            Status waiting = action.waitingStatus(traveler, target);
            if (farmer() && waiting == Status.REPLANT_BLOCKED) {
                deferTarget(target);
                releaseTask();
            } else if (action.releaseWhenWaiting()) releaseTask();
            waitFor(waiting);
            retryTicks = 20;
            return;
        }
        if (plan == null) {
            plan = action.prepare(traveler, target);
            if (plan == null) {
                deferTarget(target);
                releaseTask();
                retryTicks = 40;
                waitFor(Status.WAITING);
                return;
            }
        }
        if (!action.validPlan(traveler, target, plan)) {
            deferTarget(target);
            releaseTask();
            retryTicks = 40;
            return;
        }
        if (!action.supplied(traveler, target, plan)) {
            tickStorage();
            return;
        }
        if (!inventory.canFit(plan.drops())) {
            returningCargo = true;
            tickStorage();
            return;
        }
        status = action.workingStatus(traveler, target, plan);
        if (++actionTicks >= plan.duration()) {
            status = Status.QUEUED;
            int expected = generation;
            TravelerWorkScheduler.interact(traveler, () -> commit(expected));
        } else if (status == Status.WORKING && actionTicks % 10 == 1) {
            traveler.swing(InteractionHand.MAIN_HAND);
        }
    }

    private void commit(int expected) {
        if (generation != expected || interrupted() || night() || target == null || plan == null) return;
        TravelerWorkAction action = TravelerWorkAction.get(target.kind());
        if (action == null) {
            releaseTask();
            return;
        }
        if (!tasks().owns(traveler, target) || !atTarget(action, target)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || !TravelerWorksites.contains(traveler, target.pos())) return;
        if (!action.validPlan(traveler, target, plan)
                || tasks().phase(target) != TravelerWorkTasks.Phase.UNEXECUTED) {
            deferTarget(target);
            releaseTask();
            return;
        }
        if (!action.supplied(traveler, target, plan)) {
            waitFor(action.waitingStatus(traveler, target));
            return;
        }
        if (!inventory.canFit(plan.drops())) {
            returningCargo = true;
            return;
        }
        BlockPos storage = TravelerWorksites.storage(traveler);
        if (storage == null || !inventory.isStorageAvailable(storage)) {
            releaseTask();
            waitFor(Status.STORAGE_MISSING);
            retryTicks = 100;
            return;
        }
        if (!inventory.commit(plan.drops(), () -> {
            if (!action.apply(traveler, target, plan)) return false;
            tasks().advance(traveler, target, TravelerWorkTasks.Phase.UNEXECUTED, TravelerWorkTasks.Phase.WORLD_CHANGED);
            return true;
        })) {
            Status failure = action.waitingStatus(traveler, target);
            releaseTask();
            waitFor(failure);
            retryTicks = 40;
            return;
        }
        tasks().advance(traveler, target, TravelerWorkTasks.Phase.WORLD_CHANGED, TravelerWorkTasks.Phase.ACCOUNTED);
        if (action.finished(traveler, target)) {
            tasks().complete(traveler, target);
            target = null;
        } else if (!tasks().nextStep(traveler, target)) {
            status = Status.RECOVERY_REQUIRED;
            return;
        }
        plan = null;
        actionTicks = 0;
        generation++;
        status = Status.WAITING;
    }

    private void tickBlacksmith() {
        if (retryTicks > 0) return;
        if (returningToWork) {
            if (!idleAtWorkplace(Status.WAITING)) return;
            returningToWork = false;
        }
        smithing.tick(this::approachWorkBlock, this::waitFor);
    }

    private void tickRanch() {
        TravelerRanching ranch = ranching();
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) {
            releaseTask();
            waitFor(Status.LIFE_UNAVAILABLE);
            return;
        }
        if (ranch.has(traveler)) {
            if (!ranch.valid(traveler)) {
                releaseTask();
                waitFor(Status.RANCH_BLOCKED);
                retryTicks = 40;
                return;
            }
            ranch.heartbeat(traveler);
            if (ranch.targetOutside(traveler)) {
                if (ranchPathQueued || ranchActionQueued) {
                    TravelerWorkScheduler.cancel(traveler);
                    generation++;
                    ranchPathQueued = false;
                    ranchActionQueued = false;
                }
                destination = null;
                repathTicks = 0;
                waitFor(Status.RANCH_BLOCKED);
                return;
            }
        }
        if (retryTicks > 0) return;
        if (returningToWork) {
            if (!idleAtWorkplace(Status.WAITING)) return;
            returningToWork = false;
        }
        if (ranch.has(traveler)) awaitingRanchClaim = false;
        if (!inventory.hasCargo()) returningCargo = false;
        else if (returnCargoDue()) returningCargo = true;
        if (returningCargo) {
            if (ranch.requested(traveler)) releaseTask();
            awaitingRanchClaim = false;
            tickStorage();
            return;
        }
        BlockPos storage = TravelerWorksites.storage(traveler);
        if (storage == null || !inventory.isStorageAvailable(storage)) {
            releaseTask();
            waitFor(Status.STORAGE_MISSING);
            retryTicks = 100;
            return;
        }
        if (!ranch.has(traveler)) {
            inventory.clearReservations();
            if (!ranch.requested(traveler)) {
                TravelerWorkScheduler.cancel(traveler);
                generation++;
                resetRanchMovement();
                // Requests are reviewed asynchronously. Only an empty review warrants an early delivery.
                ranch.request(traveler);
                awaitingRanchClaim = ranch.requested(traveler);
            }
            actionTicks = 0;
            idleAtWorkplace(ranch.idleStatus(traveler));
            return;
        }
        var kind = ranch.kind(traveler);
        if ((kind == TravelerRanching.Kind.SHEAR || kind == TravelerRanching.Kind.HATCH)
                && !net.neoforged.neoforge.event.EventHooks.canEntityGrief(traveler.level(), traveler)) {
            releaseTask();
            waitFor(Status.GRIEFING_DISABLED);
            retryTicks = 100;
            return;
        }
        int requiredSlots = kind == TravelerRanching.Kind.BREED ? 1 : 0;
        var probe = ranch.capacityProbe(traveler);
        if (inventory.emptyCarrySlots() < requiredSlots || !inventory.canFit(probe)) {
            if (inventory.hasCargo()) {
                returningCargo = true;
                tickStorage();
            } else {
                releaseTask();
                waitFor(Status.CARRY_FULL);
                retryTicks = 100;
            }
            return;
        }
        BlockPos output = inventory.outputStorage(storage);
        if (!inventory.canStoreRanchOutputs(output, probe, requiredSlots)) {
            if (inventory.hasCargo()) {
                returningCargo = true;
                tickStorage();
            } else {
                releaseTask();
                waitFor(Status.STORAGE_FULL);
                retryTicks = 100;
            }
            return;
        }
        if (kind == TravelerRanching.Kind.BREED) {
            int needed = ranch.foodNeeded(traveler);
            inventory.reserveMatching(stack -> ranch.isFood(traveler, stack), needed);
            int missing = needed - inventory.matchingSupplies(stack -> ranch.isFood(traveler, stack));
            if (missing > 0) {
                BlockPos input = inventory.inputWith(stack -> ranch.isFood(traveler, stack), blockedRanchInput);
                if (input == null) {
                    releaseTask();
                    waitFor(Status.RANCH_NO_FOOD);
                    retryTicks = 100;
                } else if (approachInput(input)) {
                    var result = inventory.takeInput(input, stack -> ranch.isFood(traveler, stack), missing);
                    inventory.reserveMatching(stack -> ranch.isFood(traveler, stack), needed);
                    if (result == TravelerWorkInventory.StorageResult.NO_SUPPLIES) {
                        waitFor(Status.RANCH_NO_FOOD);
                        retryTicks = 20;
                    } else if (result != TravelerWorkInventory.StorageResult.READY) {
                        releaseTask();
                        waitFor(result == TravelerWorkInventory.StorageResult.CARRY_FULL
                                ? Status.CARRY_FULL : Status.RANCH_NO_FOOD);
                        retryTicks = 100;
                    }
                }
                return;
            }
        }
        if (kind == TravelerRanching.Kind.SHEAR && !inventory.equipShears()) {
            BlockPos input = inventory.inputWith(TravelerWorkInventory::usableShears, blockedRanchInput);
            if (input == null) {
                ranch.defer(traveler);
                boolean replacing = inventory.isWorkTool(traveler.getMainHandItem())
                        || inventory.isWorkTool(traveler.getOffhandItem())
                        || inventory.matchingSupplies(inventory::isWorkTool) > 0;
                releaseTask();
                waitFor(replacing ? Status.NO_SPARE : Status.NO_TOOL);
                retryTicks = 40;
            } else if (approachInput(input)) {
                var result = inventory.takeShears(input);
                if (result != TravelerWorkInventory.StorageResult.READY) {
                    ranch.defer(traveler);
                    releaseTask();
                    waitFor(result == TravelerWorkInventory.StorageResult.CARRY_FULL ? Status.CARRY_FULL : Status.NO_SPARE);
                    retryTicks = 40;
                }
            }
            return;
        }
        if (kind == TravelerRanching.Kind.HATCH) {
            if (inventory.matchingSupplies(stack -> stack.is(net.minecraft.world.item.Items.EGG)) == 0) {
                BlockPos input = inventory.inputWith(stack -> stack.is(net.minecraft.world.item.Items.EGG), blockedRanchInput);
                if (input == null) {
                    ranch.defer(traveler);
                    releaseTask();
                } else if (approachInput(input)
                        && inventory.takeHatchingEgg(input) != TravelerWorkInventory.StorageResult.READY) {
                    ranch.defer(traveler);
                    releaseTask();
                }
                return;
            }
            if (!ranch.hatchReady(traveler)) {
                BlockPos stand = ranch.hatchingStand(traveler);
                if (stand == null) {
                    releaseTask();
                    waitFor(Status.RANCH_BLOCKED);
                    retryTicks = 100;
                } else {
                    navigate(stand, Status.MOVING);
                }
                return;
            }
        }
        var animal = ranch.target(traveler);
        if (animal == null || !ranch.valid(traveler)) {
            // A shear drop that left the work area stays in the snapshot until the next scan, so
            // re-claiming it immediately would spin forever without ever reaching it.
            boolean lostDrop = kind == TravelerRanching.Kind.PICKUP && animal != null;
            if (lostDrop) {
                ranch.defer(traveler);
                retryTicks = 60;
            }
            releaseTask();
            return;
        }
        if (kind == TravelerRanching.Kind.CULL && !ranchActionQueued && actionTicks < 20) actionTicks++;
        if (!TravelerRanching.inReach(traveler, animal)) {
            if (kind != TravelerRanching.Kind.CULL) actionTicks = 0;
            navigate(animal.blockPosition(), Status.MOVING, TravelerRanching.interactionRange(animal), animal);
            return;
        }
        if (ranchPathQueued) {
            TravelerWorkScheduler.cancel(traveler);
            generation++;
            ranchPathQueued = false;
            ranchActionQueued = false;
            if (kind != TravelerRanching.Kind.CULL) actionTicks = 0;
        }
        stalledTicks = 0;
        progress = traveler.position();
        destination = null;
        repathTicks = 0;
        traveler.getNavigation().stop();
        traveler.getLookControl().setLookAt(animal.getEyePosition());
        Status active = switch (kind) {
            case BREED -> Status.RANCH_BREEDING;
            case CULL -> Status.RANCH_CULLING;
            case PICKUP -> Status.RANCH_PICKUP;
            case SHEAR -> Status.RANCH_SHEARING;
            case HATCH -> Status.RANCH_HATCHING;
        };
        status = active;
        if (ranchActionQueued && !TravelerWorkScheduler.hasInteraction(traveler)) {
            ranchActionQueued = false;
        }
        if (ranchActionQueued) return;
        if (kind != TravelerRanching.Kind.CULL) actionTicks++;
        if (actionTicks < (kind == TravelerRanching.Kind.PICKUP ? 1 : 20)) return;
        ranchActionQueued = true;
        status = Status.QUEUED;
        int expected = generation;
        var expectedTarget = animal.getUUID();
        TravelerWorkScheduler.interact(traveler, () -> {
            if (generation != expected) return;
            ranchActionQueued = false;
            if (interrupted() || night() || !ranch.owns(traveler)
                    || ranch.target(traveler) != animal || !animal.getUUID().equals(expectedTarget)) return;
            if (!TravelerRanching.inReach(traveler, animal)) {
                destination = null;
                repathTicks = 0;
                status = Status.MOVING;
                return;
            }
            boolean changed = ranch.perform(traveler, expectedTarget);
            generation++;
            actionTicks = 0;
            if (!changed) {
                ranchActionFailures = Math.min(5, ranchActionFailures + 1);
                if (kind == TravelerRanching.Kind.CULL && ranch.valid(traveler)
                        && (ranchActionFailures < 5 || ranch.finishingCull(traveler))) {
                    retryTicks = ranchActionFailures < 5 ? 10 : 100;
                } else {
                    ranch.defer(traveler);
                    releaseTask();
                    retryTicks = 40;
                }
            } else {
                ranchActionFailures = 0;
            }
            if (!ranch.has(traveler)) {
                inventory.clearReservations();
                resetRanchMovement();
                status = Status.WAITING;
            } else {
                status = changed ? active : Status.RANCH_BLOCKED;
            }
        });
    }

    private boolean approachInput(BlockPos input) {
        if (!approachWorkBlock(input, Status.RETURNING_STORAGE)) return false;
        blockedRanchInput = null;
        return true;
    }

    private boolean approachWorkBlock(BlockPos goal, Status moving) {
        if (!closeTo(goal)) {
            navigate(goal, moving, 2.5);
            return false;
        }
        finishBlockApproach();
        return true;
    }

    private void finishBlockApproach() {
        destination = null;
        repathTicks = 0;
        stalledTicks = 0;
        progress = traveler.position();
        traveler.getNavigation().stop();
    }

    private void tickStorage() {
        if (target != null) tasks().heartbeat(traveler);
        BlockPos storage = TravelerWorksites.storage(traveler);
        if (storage != null) storage = inventory.outputStorage(storage);
        if (storage == null || !TravelerWorksites.contains(traveler, storage)) {
            waitFor(Status.STORAGE_UNAVAILABLE);
            retryTicks = 100;
            return;
        }
        if (!approachWorkBlock(storage, Status.RETURNING_STORAGE)) return;
        TravelerWorkInventory.StorageResult result = inventory.serviceStorage(storage);
        status = switch (result) {
            case READY -> Status.WAITING;
            case FULL -> Status.STORAGE_FULL;
            case MISSING -> Status.STORAGE_MISSING;
            case UNAVAILABLE -> Status.STORAGE_UNAVAILABLE;
            case NO_TOOL -> Status.NO_TOOL;
            case NO_SPARE -> Status.NO_SPARE;
            case OLD_TOOL_BLOCKED -> Status.OLD_TOOL_BLOCKED;
            case NO_SUPPLIES -> switch (traveler.getProgression().getProfession()) {
                case FARMER -> Status.NO_SEEDS;
                case LUMBERJACK -> Status.TREE_NO_SAPLINGS;
                default -> Status.NO_SUPPLIES;
            };
            case CARRY_FULL -> Status.CARRY_FULL;
        };
        if (result == TravelerWorkInventory.StorageResult.READY) {
            returningCargo = false;
            if (plan != null && !inventory.canFit(plan.drops())
                    || traveler.getProgression().getProfession() != TravelerProgression.Profession.RANCHER
                            && inventory.cargoPercent() >= 80 && !inventory.hasCargo()) {
                waitFor(Status.CARRY_FULL);
                retryTicks = 100;
            } else {
                returningToWork = target == null
                        && traveler.getProgression().getProfession() == TravelerProgression.Profession.LUMBERJACK;
                destination = null;
                repathTicks = 0;
                retryTicks = 0;
            }
        } else {
            boolean waitingForStorage = result == TravelerWorkInventory.StorageResult.NO_SUPPLIES
                    || result == TravelerWorkInventory.StorageResult.FULL
                    || result == TravelerWorkInventory.StorageResult.CARRY_FULL;
            if (!waitingForStorage || plan == null) releaseTask();
            retryTicks = 100;
        }
    }

    public void rest(TravelerSleep.Status reason) {
        if (!working() || traveler.getTarget() != null) return;
        if (hasTask()) releaseTask();
        Status restStatus = switch (reason) {
            case NO_BED -> Status.NO_BED;
            case INVALID_BED, OTHER_DIMENSION, BED_UNLOADED, UNSAFE_DIMENSION -> Status.INVALID_BED;
            case UNREACHABLE, OUT_OF_RANGE, OCCUPIED -> Status.BED_UNREACHABLE;
            default -> Status.RESTING;
        };
        if (retryTicks > 0) return;
        if (farmer()) {
            idleAtWorkplace(restStatus);
            return;
        }
        BlockPos workplace = TravelerWorksites.workplace(traveler);
        if (workplace == null) {
            if (TravelerRevival.isSafePosition(traveler, traveler.blockPosition())
                    && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())) {
                waitFor(restStatus);
            } else {
                waitFor(Status.UNREACHABLE);
            }
            return;
        }
        if (closeTo(workplace, false, 4.0)) {
            waitFor(restStatus);
        } else {
            navigate(workplace, restStatus, 4.0);
        }
    }

    private void resetRanchMovement() {
        ranchActionFailures = 0;
        awaitingRanchClaim = false;
        ranchActionQueued = false;
        ranchPathQueued = false;
        destination = null;
        repathTicks = 0;
        stalledTicks = 0;
        progress = traveler.position();
        traveler.getNavigation().stop();
    }

    private void deferTarget(@Nullable TravelerWorkTasks.Target failed) {
        if (failed != null) {
            deferredTargets.put(failed, traveler.level().getGameTime() + TARGET_DEFER_TICKS);
        }
    }

    private void releaseTask() {
        if (cooking.hasTask()) {
            cooking.interrupt();
            generation++;
        }
        if (smithing.hasTask()) {
            smithing.interrupt();
            generation++;
        }
        if (alchemy.hasTask()) {
            alchemy.interrupt();
            generation++;
        }
        if (traveler.level() instanceof ServerLevel
                && (ranching().has(traveler) || ranching().requested(traveler))) {
            ranching().release(traveler);
            inventory.releaseMissingReservations();
            if (inventory.hasCargo() && (!bulkCarrier() || returnCargoDue())) returningCargo = true;
            actionTicks = 0;
            generation++;
            resetRanchMovement();
        }
        if (target != null) {
            TravelerWorkAction action = TravelerWorkAction.get(target.kind());
            if (action != null) action.cancel(traveler, target);
            tasks().release(traveler);
            target = null;
            plan = null;
            actionTicks = 0;
            generation++;
        }
        TravelerWorkScheduler.cancel(traveler);
        traveler.getNavigation().stop();
        destination = null;
        repathTicks = 0;
        stalledTicks = 0;
        progress = traveler.position();
        approachGoal = null;
        approachTicks = 0;
        ranchPathQueued = false;
    }

    private boolean idleAtWorkplace(Status idle) {
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.RANCHER
                && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                && traveler.onGround() && !traveler.isInLiquid()
                && traveler.level().noCollision(traveler, traveler.getBoundingBox())) {
            PathType type = WalkNodeEvaluator.getPathTypeStatic(traveler, traveler.blockPosition());
            if (type == PathType.WALKABLE || type == PathType.OPEN || type == PathType.WALKABLE_DOOR) {
                waitFor(idle);
                return true;
            }
        }
        BlockPos workplace = TravelerWorksites.workplace(traveler);
        if (farmer() && workplace != null) {
            // Atop 15/16-high farmland the feet are in the soil block, but the walk node is above it.
            BlockPos node = BlockPos.containing(traveler.position().add(0.0, 0.5, 0.0));
            if (traveler.onGround() && (!traveler.isInLiquid() || TravelerWorkNavigation.isShallowWaterStand(traveler, node))
                    && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                    && TravelerWorksites.get((ServerLevel)traveler.level()).farming().contains(
                            TravelerWorksites.siteId(traveler), traveler.level().dimension().location(), node)
                    && TravelerWorkNavigation.standPosition(traveler, node) != null) {
                waitFor(idle);
                return true;
            }
            if (!approachWorkBlock(workplace, idle == Status.WAITING ? Status.MOVING : idle)) return false;
            status = idle;
            return true;
        }
        if (workplace == null) {
            waitFor(Status.UNREACHABLE);
            retryTicks = 100;
            return false;
        }
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.LUMBERJACK) {
            if (closeTo(workplace, false, 4.0)
                    && TravelerWorkNavigation.standPosition(traveler, traveler.blockPosition()) != null) {
                waitFor(idle);
                return true;
            }
            navigate(workplace, Status.MOVING, 4.0);
            return false;
        }
        if (closeTo(workplace, false, 2.5)) {
            waitFor(idle);
            return true;
        }
        navigate(workplace, Status.MOVING, 2.5);
        return false;
    }

    private boolean atTarget(TravelerWorkAction action, TravelerWorkTasks.Target target) {
        return closeTo(target.pos(), action.requiresLineOfSight(), action.interactionRange(traveler, target));
    }

    private boolean closeTo(BlockPos pos) {
        return closeTo(pos, true, 2.5);
    }

    private boolean closeTo(BlockPos pos, boolean requireLineOfSight, double range) {
        return closeTo(pos, traveler.position(), requireLineOfSight, range);
    }

    private boolean closeTo(BlockPos pos, Vec3 feet, boolean requireLineOfSight, double range) {
        Vec3 center = Vec3.atCenterOf(pos);
        if (feet.distanceToSqr(center) > range * range || Math.abs(feet.y - pos.getY()) > 1.5) return false;
        if (!requireLineOfSight) return true;
        Vec3 eye = feet.add(traveler.getEyePosition().subtract(traveler.position()));
        if (usesBlockApproach() && !TravelerWorksites.containsBox(traveler,
                new net.minecraft.world.phys.AABB(eye, center).inflate(0.001))) return false;
        if (!lineWithinWorksite(traveler, eye, center)) return false;
        var hit = traveler.level().clip(new net.minecraft.world.level.ClipContext(eye, center,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, traveler));
        return hit.getType() == HitResult.Type.MISS || hit.getBlockPos().equals(pos);
    }

    private static boolean lineWithinWorksite(TravelerEntity traveler, Vec3 from, Vec3 to) {
        int steps = Math.max(1, (int)Math.ceil(from.distanceTo(to)));
        for (int step = 0; step <= steps; step++) {
            if (!TravelerWorksites.contains(traveler, from.lerp(to, (double)step / steps))) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private BlockPos standNear(BlockPos pos) {
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (int dy : new int[] {0, 1, -1}) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos candidate = pos.offset(dx, dy, dz);
                    Vec3 point = TravelerWorkNavigation.standPosition(traveler, candidate);
                    if (point == null) continue;
                    var box = traveler.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(point);
                    if (TravelerWorksites.containsBox(traveler, box)
                            && TravelerMounts.hasRidingSpace(traveler, farmer() ? candidate : BlockPos.containing(point))
                            && point.distanceToSqr(traveler.position()) < distance) {
                        best = candidate.immutable();
                        distance = point.distanceToSqr(traveler.position());
                    }
                }
            }
        }
        return best;
    }

    private void returnToWorksite() {
        BlockPos stand = returnStandNear(traveler.blockPosition(), 4);
        if (stand != null) {
            navigate(stand, Status.OUTSIDE);
            return;
        }
        BlockPos storage = TravelerWorksites.storage(traveler);
        if (storage != null && TravelerWorksites.contains(traveler, storage)) {
            navigate(storage, Status.OUTSIDE, 2.5);
            return;
        }
        BlockPos workplace = TravelerWorksites.workplace(traveler);
        if (workplace != null && TravelerWorksites.contains(traveler, workplace)) {
            navigate(workplace, Status.OUTSIDE, 2.5);
            return;
        }
        waitFor(Status.OUTSIDE);
    }

    @Nullable
    private BlockPos returnStandNear(BlockPos pos, int radius) {
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (int dy : new int[] {0, 1, -1, 2, -2}) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > radius * radius) continue;
                    BlockPos candidate = pos.offset(dx, dy, dz);
                    Vec3 point = TravelerWorkNavigation.standPosition(traveler, candidate, true);
                    if (point == null) continue;
                    if (point.distanceToSqr(traveler.position()) < distance) {
                        best = candidate.immutable();
                        distance = point.distanceToSqr(traveler.position());
                    }
                }
            }
        }
        return best;
    }

    private void navigate(BlockPos goal, Status moving) {
        navigate(goal, moving, 0.0);
    }

    private void navigate(BlockPos goal, Status moving, double range) {
        navigate(goal, moving, range, null, true);
    }

    private void navigate(BlockPos goal, Status moving, double range, boolean requireLineOfSight) {
        navigate(goal, moving, range, null, requireLineOfSight);
    }

    private void navigate(BlockPos goal, Status moving, double range,
            @Nullable net.minecraft.world.entity.Entity ranchTarget) {
        navigate(goal, moving, range, ranchTarget, true);
    }

    private void navigate(BlockPos goal, Status moving, double range,
            @Nullable net.minecraft.world.entity.Entity ranchTarget, boolean requireLineOfSight) {
        if (retryTicks > 0) return;
        Path current = traveler.getNavigation().getPath();
        boolean workBlock = range > 0.0 && ranchTarget == null && usesBlockApproach();
        if (traveler.position().distanceToSqr(progress) >= 0.25) {
            progress = traveler.position();
            stalledTicks = 0;
        } else if (workBlock && !goal.equals(destination)) {
            stalledTicks = 0;
            progress = traveler.position();
        } else if (++stalledTicks >= 100) {
            failPath();
            return;
        }
        status = moving;
        if (ranchPathQueued) {
            if (TravelerWorkScheduler.hasPath(traveler)) return;
            ranchPathQueued = false;
            repathTicks = 0;
        }
        if (goal.equals(destination)) {
            Path active = traveler.getNavigation().getPath();
            if (active != null && !active.isDone() && active.canReach()
                    && (ranchTarget == null || repathTicks > 0)) return;
            if (repathTicks > 0 && (ranchTarget == null
                    || active != null && !active.isDone() && active.canReach())) return;
        }
        if (ranchTarget != null && repathTicks > 0 && !goal.equals(destination)) return;
        destination = goal.immutable();
        repathTicks = 20;
        int expected = generation;
        if (ranchTarget != null) ranchPathQueued = true;
        TravelerWorkScheduler.path(traveler, () -> {
            if (generation != expected || interrupted() || !goal.equals(destination)) {
                if (generation == expected) ranchPathQueued = false;
                return;
            }
            ranchPathQueued = false;
            if (ranchTarget != null && TravelerRanching.inReach(traveler, ranchTarget)) {
                destination = null;
                repathTicks = 0;
                return;
            }
            if (ranchTarget != null && (ranching().target(traveler) != ranchTarget || !ranching().valid(traveler))) {
                destination = null;
                repathTicks = 0;
                return;
            }
            BlockPos pathGoal = ranchTarget == null ? goal : ranchTarget.blockPosition();
            if (!TravelerWorksites.contains(traveler, pathGoal)) {
                failPath();
                return;
            }
            var navigation = traveler.getNavigation();
            double speed = traveler.getNavigationSpeed(TravelerMovement.WALK_SPEED);
            if (range <= 0.0) {
                Path path = navigation.createPath(Set.of(pathGoal), 0);
                if (path == null || path.getNodeCount() == 0 || !path.canReach() || !navigation.moveTo(path, speed)) {
                    failPath();
                }
                return;
            }
            boolean leafPassage = lumberjack() && target != null
                    && com.traveler.worksite.TravelerTrees.KIND.equals(target.kind());
            if (navigation instanceof TravelerWorkNavigation leafNavigation) {
                leafNavigation.setLeafPassage(leafPassage, traveler);
            }
            Path path;
            try {
                path = createReachPath(pathGoal, range, ranchTarget, requireLineOfSight);
            } finally {
                if (navigation instanceof TravelerWorkNavigation leafNavigation) {
                    leafNavigation.setLeafPassage(false, null);
                }
            }
            if (path == null) {
                failPath();
                return;
            }
            if (usesBlockApproach() && navigation instanceof TravelerWorkNavigation workNavigation) {
                if (!workNavigation.moveToInteraction(path, speed, () -> ranchTarget == null
                        ? closeTo(goal, requireLineOfSight, range)
                        : !ranchTarget.isAlive() || ranchTarget.isRemoved() || TravelerRanching.inReach(traveler, ranchTarget))) {
                    failPath();
                }
            } else if (!navigation.moveTo(path, speed)) {
                failPath();
            }
        });
    }

    @Nullable
    private Path createReachPath(BlockPos goal, double range, @Nullable net.minecraft.world.entity.Entity ranchTarget,
            boolean requireLineOfSight) {
        var navigation = traveler.getNavigation();
        for (int accuracy = 1; accuracy <= 2; accuracy++) {
            Path direct = navigation.createPath(Set.of(goal), accuracy);
            if (usableReachPath(direct, goal, range, ranchTarget, requireLineOfSight)) return direct;
        }
        Set<BlockPos> stands = new HashSet<>();
        int radius = Math.max(1, (int)Math.ceil(range));
        for (int dy = -1; dy <= 2; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (dx * dx + dz * dz > range * range) continue;
                    BlockPos candidate = goal.offset(dx, dy, dz);
                    if (!TravelerWorksites.contains(traveler, candidate)) continue;
                    Vec3 feet = new Vec3(candidate.getX() + 0.5, candidate.getY(), candidate.getZ() + 0.5);
                    if (!reachesTarget(goal, feet, range, ranchTarget, requireLineOfSight)) continue;
                    stands.add(candidate.immutable());
                }
            }
        }
        if (stands.isEmpty()) return null;
        Path path = navigation.createPath(stands, 0);
        return usableReachPath(path, goal, range, ranchTarget, requireLineOfSight) ? path : null;
    }

    private boolean usableReachPath(@Nullable Path path, BlockPos goal, double range,
            @Nullable net.minecraft.world.entity.Entity ranchTarget, boolean requireLineOfSight) {
        if (path == null || path.getNodeCount() == 0 || !path.canReach()) return false;
        var end = path.getEndNode();
        return end != null && reachesTarget(goal, new Vec3(end.x + 0.5, end.y, end.z + 0.5), range, ranchTarget,
                requireLineOfSight);
    }

    private boolean reachesTarget(BlockPos goal, Vec3 feet, double range,
            @Nullable net.minecraft.world.entity.Entity ranchTarget, boolean requireLineOfSight) {
        if (!TravelerWorksites.containsBox(traveler,
                traveler.getDimensions(net.minecraft.world.entity.Pose.STANDING).makeBoundingBox(feet))) {
            return false;
        }
        if (ranchTarget != null) {
            return !ranchTarget.isAlive() || ranchTarget.isRemoved()
                    || TravelerRanching.inReach(traveler, ranchTarget, feet);
        }
        return closeTo(goal, feet, requireLineOfSight, range);
    }

    private void waitFor(Status reason) {
        traveler.getNavigation().stop();
        if (usesBlockApproach()) {
            destination = null;
            repathTicks = 0;
        }
        status = reason;
    }

    private void failPath() {
        if (status == Status.CHEF_RETURNING && destination != null) cooking.skipBlockedReturn(destination);
        if (status == Status.SMITH_RETURNING && destination != null) smithing.skipBlockedReturn(destination);
        if (status == Status.ALCHEMIST_RETURNING && destination != null) alchemy.skipBlockedReturn(destination);
        if (traveler.level() instanceof ServerLevel && target != null && status != Status.RETURNING_STORAGE) {
            deferTarget(target);
        }
        if (traveler.level() instanceof ServerLevel && ranching().has(traveler)) {
            if (status == Status.RETURNING_STORAGE && !returningCargo && destination != null) {
                blockedRanchInput = destination;
            }
            var kind = ranching().kind(traveler);
            if (kind != null && kind != TravelerRanching.Kind.HATCH && status == Status.MOVING) {
                ranching().defer(traveler);
            }
        }
        if (farmer() && returningToWork && target == null && status == Status.MOVING) {
            // The minimum corner of a 3D farm may be blocked while other plots are reachable.
            returningToWork = false;
        }
        releaseTask();
        retryTicks = 40;
        status = Status.UNREACHABLE;
    }

    public Status getStatus() {
        if (working() && traveler.getTarget() == null && night()) {
            if (traveler.isSleeping()) return Status.SLEEPING;
            if (traveler.getSleep().getStatus() == TravelerSleep.Status.GOING_TO_BED) return Status.GOING_TO_BED;
        }
        return status;
    }
}
