package com.traveler.inventory;

import com.traveler.entity.TravelerEntity;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/** Backs the four cosmetic armour slots; nothing written here reaches the real equipment. */
public final class TravelerCosmeticContainer implements Container {
    private final TravelerEntity traveler;

    public TravelerCosmeticContainer(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    @Override
    public int getContainerSize() {
        return TravelerEntity.COSMETIC_SLOTS;
    }

    @Override
    public boolean isEmpty() {
        for (int index = 0; index < getContainerSize(); index++) {
            if (!traveler.getCosmeticItem(index).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return traveler.getCosmeticItem(slot);
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        ItemStack current = getItem(slot);
        if (current.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack removed = current.split(amount);
        traveler.setCosmeticItem(slot, current.isEmpty() ? ItemStack.EMPTY : current);
        return removed;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        ItemStack stack = getItem(slot);
        traveler.setCosmeticItem(slot, ItemStack.EMPTY);
        return stack;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        traveler.setCosmeticItem(slot, stack);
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
        EquipmentSlot target = TravelerEntity.cosmeticSlot(slot);
        return stack.canEquip(target, traveler);
    }

    @Override
    public void clearContent() {
        for (int index = 0; index < getContainerSize(); index++) {
            traveler.setCosmeticItem(index, ItemStack.EMPTY);
        }
    }
}
