package com.traveler.client;

import com.traveler.TravelerNetwork;
import com.traveler.item.CommandScepterItem;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.event.InputEvent;

public final class CommandScepterClientEvents {
    private CommandScepterClientEvents() {
    }

    public static void onInteractionKeyMapping(InputEvent.InteractionKeyMappingTriggered event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!event.isAttack() || event.getHand() != InteractionHand.MAIN_HAND || minecraft.player == null
                || minecraft.level == null || minecraft.screen != null || !minecraft.player.isAlive()
                || minecraft.player.isSpectator() || !minecraft.player.isShiftKeyDown()
                || minecraft.hitResult == null || minecraft.hitResult.getType() != HitResult.Type.MISS) {
            return;
        }
        ItemStack held = minecraft.player.getMainHandItem().getItem() instanceof CommandScepterItem
                ? minecraft.player.getMainHandItem() : minecraft.player.getOffhandItem();
        if (!CommandScepterItem.isRecallMode(held)) {
            return;
        }
        event.setCanceled(true);
        event.setSwingHand(false);
        TravelerNetwork.requestScepterGroupMode();
    }

    public static void onMouseScroll(InputEvent.MouseScrollingEvent event) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.screen != null
                || !minecraft.player.isShiftKeyDown()) {
            return;
        }
        ItemStack held = minecraft.player.getMainHandItem().getItem() instanceof CommandScepterItem
                ? minecraft.player.getMainHandItem()
                : minecraft.player.getOffhandItem().getItem() instanceof CommandScepterItem
                        ? minecraft.player.getOffhandItem() : ItemStack.EMPTY;
        if (held.isEmpty() || event.getScrollDeltaY() == 0.0) {
            return;
        }
        event.setCanceled(true);
        TravelerNetwork.requestScepterMode(event.getScrollDeltaY() > 0.0 ? 1 : -1);
    }
}
