package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Nullable;
import net.minecraft.world.item.ItemStack;

public interface TravelerWorkAction {
    Map<String, TravelerWorkAction> ACTIONS = new HashMap<>();

    record Plan(List<ItemStack> drops, int duration, @Nullable Object context) {
        public Plan(List<ItemStack> drops, int duration) {
            this(drops, duration, null);
        }

        public Plan {
            drops = drops.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
            duration = Math.max(1, duration);
        }
    }

    static void register(String kind, TravelerWorkAction action) {
        if (ACTIONS.putIfAbsent(kind, action) != null) {
            throw new IllegalArgumentException("Duplicate work action: " + kind);
        }
    }

    @Nullable
    static TravelerWorkAction get(String kind) {
        return ACTIONS.get(kind);
    }

    boolean valid(TravelerEntity traveler, TravelerWorkTasks.Target target);

    default boolean requiresLineOfSight() {
        return true;
    }

    default boolean requiresExactPosition() {
        return false;
    }

    default double interactionRange(TravelerEntity traveler, TravelerWorkTasks.Target target) {
        return 2.5;
    }

    default void lookAt(TravelerEntity traveler, TravelerWorkTasks.Target target, @Nullable Plan plan) {
        traveler.getLookControl().setLookAt(net.minecraft.world.phys.Vec3.atCenterOf(target.pos()));
    }

    default com.traveler.entity.TravelerWork.Status workingStatus(TravelerEntity traveler,
            TravelerWorkTasks.Target target, Plan plan) {
        return com.traveler.entity.TravelerWork.Status.WORKING;
    }

    default boolean releaseWhenWaiting() {
        return false;
    }

    default boolean ready(TravelerEntity traveler, TravelerWorkTasks.Target target) {
        return true;
    }

    @Nullable
    Plan prepare(TravelerEntity traveler, TravelerWorkTasks.Target target);

    default boolean supplied(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
        return true;
    }

    default com.traveler.entity.TravelerWork.Status waitingStatus(TravelerEntity traveler, TravelerWorkTasks.Target target) {
        return com.traveler.entity.TravelerWork.Status.WAITING;
    }

    default boolean validPlan(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan) {
        return valid(traveler, target);
    }

    // Consume real inputs from staged supplies, change at most one block, and return false only before world mutation.
    boolean apply(TravelerEntity traveler, TravelerWorkTasks.Target target, Plan plan);

    default boolean finished(TravelerEntity traveler, TravelerWorkTasks.Target target) {
        return true;
    }

    default void cancel(TravelerEntity traveler, TravelerWorkTasks.Target target) {
    }
}
