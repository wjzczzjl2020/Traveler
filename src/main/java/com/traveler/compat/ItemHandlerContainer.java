package com.traveler.compat;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.items.IItemHandler;

/**
 * 将 NeoForge {@link IItemHandler} 能力适配为原版 {@link Container}，
 * 供工作库存、厨师与餐食逻辑在不直接依赖具体模组方块实体的前提下使用。
 *
 * <p>所有写入都先校验槽位与目标容量；适配器自身不缓存物品，
 * 取放失败时不会吞掉或复制物品，无法放回的余量会在方块位置掉落。</p>
 */
public final class ItemHandlerContainer implements Container {
    private static final int DEFAULT_SLOT_LIMIT = 64;
    private final ServerLevel level;
    private final BlockPos pos;
    private final IItemHandler handler;

    public ItemHandlerContainer(ServerLevel level, BlockPos pos, IItemHandler handler) {
        this.level = level;
        this.pos = pos.immutable();
        this.handler = handler;
    }

    public IItemHandler handler() {
        return handler;
    }

    private boolean valid(int slot) {
        return slot >= 0 && slot < handler.getSlots();
    }

    @Override
    public int getContainerSize() {
        return handler.getSlots();
    }

    @Override
    public boolean isEmpty() {
        for (int slot = 0; slot < getContainerSize(); slot++) {
            if (!handler.getStackInSlot(slot).isEmpty()) return false;
        }
        return true;
    }

    @Override
    public ItemStack getItem(int slot) {
        return valid(slot) ? handler.getStackInSlot(slot) : ItemStack.EMPTY;
    }

    @Override
    public ItemStack removeItem(int slot, int amount) {
        if (!valid(slot) || amount <= 0) return ItemStack.EMPTY;
        ItemStack extracted = handler.extractItem(slot, amount, false);
        if (!extracted.isEmpty()) setChanged();
        return extracted;
    }

    @Override
    public ItemStack removeItemNoUpdate(int slot) {
        if (!valid(slot)) return ItemStack.EMPTY;
        ItemStack extracted = handler.extractItem(slot, Math.max(1, handler.getSlotLimit(slot)), false);
        if (!extracted.isEmpty()) setChanged();
        return extracted;
    }

    @Override
    public void setItem(int slot, ItemStack stack) {
        if (!valid(slot)) {
            if (!stack.isEmpty()) drop(stack);
            return;
        }
        ItemStack current = handler.getStackInSlot(slot);
        if (ItemStack.isSameItemSameComponents(current, stack) && current.getCount() == stack.getCount()) return;
        ItemStack existing = handler.extractItem(slot, Math.max(1, handler.getSlotLimit(slot)), false);
        if (!stack.isEmpty()) {
            ItemStack remainder = handler.insertItem(slot, stack.copy(), false);
            if (!remainder.isEmpty()) {
                if (!existing.isEmpty()) {
                    ItemStack restored = handler.insertItem(slot, existing, false);
                    if (!restored.isEmpty()) drop(restored);
                }
                drop(remainder);
            }
        }
        setChanged();
    }

    @Override
    public int getMaxStackSize() {
        return DEFAULT_SLOT_LIMIT;
    }

    @Override
    public int getMaxStackSize(ItemStack stack) {
        return Math.min(DEFAULT_SLOT_LIMIT, stack.getMaxStackSize());
    }

    @Override
    public void setChanged() {
        level.blockEntityChanged(pos);
    }

    @Override
    public boolean stillValid(Player player) {
        return player.level() == level && player.distanceToSqr(
                pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5) <= 64.0;
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return valid(slot) && !stack.isEmpty() && handler.isItemValid(slot, stack);
    }

    @Override
    public void clearContent() {
        for (int slot = 0; slot < getContainerSize(); slot++) {
            ItemStack extracted = handler.extractItem(slot, Math.max(1, handler.getSlotLimit(slot)), false);
            if (!extracted.isEmpty()) drop(extracted);
        }
        setChanged();
    }

    private void drop(ItemStack stack) {
        if (!stack.isEmpty()) {
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, stack.copy());
        }
    }
}
