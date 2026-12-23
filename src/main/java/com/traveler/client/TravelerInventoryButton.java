package com.traveler.client;

import com.traveler.TravelerNetwork;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.ImageButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.ScreenEvent;

public final class TravelerInventoryButton {
    private static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath(
            "traveler", "textures/gui/companion_button.png");
    private static final int SIZE_X = 20;
    private static final int SIZE_Y = 18;

    private TravelerInventoryButton() {
    }

    public static void onScreenInit(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof InventoryScreen screen) || screen.getMinecraft().player == null) {
            return;
        }
        // Replace the vanilla recipe-book toggle so the two never overlap or shift the panel.
        int x = screen.getGuiLeft() + 104;
        int y = screen.getGuiTop() + screen.getYSize() / 2 - 22;
        // Collect first: removing while iterating the screen's listener list throws
        // ConcurrentModificationException and crashes the client on inventory open.
        List<GuiEventListener> overlapped = new ArrayList<>();
        for (GuiEventListener listener : event.getListenersList()) {
            if (listener instanceof ImageButton button && button.getWidth() == SIZE_X
                    && button.getHeight() == SIZE_Y && button.getX() == x && button.getY() == y) {
                overlapped.add(button);
            }
        }
        overlapped.forEach(event::removeListener);
        event.addListener(new CompanionButton(screen));
    }

    private static final class CompanionButton extends Button {
        private final InventoryScreen screen;

        private CompanionButton(InventoryScreen screen) {
            super(screen.getGuiLeft() + 104, screen.getGuiTop() + screen.getYSize() / 2 - 22,
                    SIZE_X, SIZE_Y, Component.translatable("gui.traveler.open_roster"),
                    button -> TravelerNetwork.requestOpenRoster(), DEFAULT_NARRATION);
            this.screen = screen;
        }

        @Override
        public boolean mouseClicked(double mouseX, double mouseY, int button) {
            syncPosition();
            return super.mouseClicked(mouseX, mouseY, button);
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            syncPosition();
            graphics.blit(TEXTURE, getX(), getY(), 0.0F, 0.0F, SIZE_X, SIZE_Y, SIZE_X, SIZE_Y);
            if (isHoveredOrFocused()) {
                graphics.fill(getX(), getY(), getX() + SIZE_X, getY() + SIZE_Y, 0x33FFFFFF);
            }
        }

        private void syncPosition() {
            // The panel can shift while open, so follow it instead of caching once at init.
            setX(screen.getGuiLeft() + 104);
            setY(screen.getGuiTop() + screen.getYSize() / 2 - 22);
        }
    }
}
