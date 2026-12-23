package com.traveler.inventory;

import com.traveler.entity.TravelerEntity;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

public final class TravelerEquipmentContainer implements Container {
    private static final EquipmentSlot[] SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };
    private final TravelerEntity traveler;

    public TravelerEquipmentContainer(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    public static EquipmentSlot equipmentSlot(int index) {
        return SLOTS[index];
    }

    @Override
    public int getContainerSize() {
        return SLOTS.length;
    }

    @Override
    public boolean isEmpty() {
        for (EquipmentSlot slot : SLOTS) {
            if (!traveler.getItemBySlot(slot).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return traveler.getItemBySlot(SLOTS[slot]);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack current = getItem(slot);
        ItemStack removed = current.split(amount);
        traveler.setItemSlot(SLOTS[slot], current.isEmpty() ? ItemStack.EMPTY : current);
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack stack = getItem(slot);
        traveler.setItemSlot(SLOTS[slot], ItemStack.EMPTY);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        traveler.setItemSlot(SLOTS[slot], stack);
    }

    @Override
    public void setChanged() {
    }

    @Override
    public boolean stillValid(Player player) {
        return traveler.canManage(player);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        EquipmentSlot equipmentSlot = SLOTS[slot];
        return !equipmentSlot.isArmor() || stack.canEquip(equipmentSlot, traveler);
    }

    @Override
    public void clearContent() {
        for (EquipmentSlot slot : SLOTS) {
            traveler.setItemSlot(slot, ItemStack.EMPTY);
        }
    }
}
