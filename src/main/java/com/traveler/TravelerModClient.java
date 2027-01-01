package com.traveler;

import com.traveler.client.CommandScepterClientEvents;
import com.traveler.client.TravelerBrutalStrikeEffects;
import com.traveler.client.TravelerArmorBreakEffects;
import com.traveler.client.TravelerGrandmasterEffects;
import com.traveler.client.TravelerWarStompEffects;
import com.traveler.client.TravelerEarthshatterEffects;
import com.traveler.client.TravelerFrostMarks;
import com.traveler.client.TravelerInventoryButton;
import com.traveler.client.TravelerRicochetEffects;
import com.traveler.client.TravelerRenderer;
import com.traveler.client.TravelerScreen;
import com.traveler.client.TravelerSpellAudio;
import com.traveler.client.TravelerWorksiteScreen;
import com.traveler.inventory.TravelerMenu;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;

@Mod(value = TravelerMod.MOD_ID, dist = Dist.CLIENT)
public final class TravelerModClient {
    public TravelerModClient(IEventBus modEventBus) {
        modEventBus.addListener(this::onClientSetup);
        modEventBus.addListener(this::registerRenderers);
        modEventBus.addListener(this::registerScreens);
        if (com.traveler.compat.TravelerCurios.isLoaded()) {
            com.traveler.client.TravelerCuriosRenderer.register(modEventBus);
        }
        NeoForge.EVENT_BUS.addListener(com.traveler.client.TravelerBerserkerEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.client.TravelerBerserkerEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(com.traveler.client.TravelerBerserkerEffects::renderLevel);
        modEventBus.addListener(com.traveler.client.TravelerSummonEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(com.traveler.client.TravelerSummonEffects::renderLevel);
        NeoForge.EVENT_BUS.addListener(TravelerSpellAudio::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerSpellAudio::onLevelUnload);
        modEventBus.addListener(TravelerRicochetEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(TravelerRicochetEffects::onProjectileImpact);
        NeoForge.EVENT_BUS.addListener(TravelerRicochetEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerRicochetEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerRicochetEffects::renderLevel);
        modEventBus.addListener(TravelerEarthshatterEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(TravelerEarthshatterEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerEarthshatterEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerEarthshatterEffects::renderLevel);
        modEventBus.addListener(TravelerWarStompEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(TravelerWarStompEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerWarStompEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerWarStompEffects::renderLevel);
        modEventBus.addListener(TravelerGrandmasterEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(TravelerGrandmasterEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerGrandmasterEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerGrandmasterEffects::renderLevel);
        modEventBus.addListener(TravelerBrutalStrikeEffects::registerReloadListeners);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalStrikeEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalStrikeEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalStrikeEffects::renderLevel);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreakEffects::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreakEffects::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreakEffects::renderLevel);
        NeoForge.EVENT_BUS.addListener(TravelerFrostMarks::onClientTick);
        NeoForge.EVENT_BUS.addListener(TravelerFrostMarks::onLevelUnload);
        NeoForge.EVENT_BUS.addListener(TravelerFrostMarks::renderLevel);
        NeoForge.EVENT_BUS.addListener(CommandScepterClientEvents::onMouseScroll);
        NeoForge.EVENT_BUS.addListener(CommandScepterClientEvents::onInteractionKeyMapping);
        NeoForge.EVENT_BUS.addListener(TravelerInventoryButton::onScreenInit);
    }

    private void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerEntityRenderer(TravelerRegistries.TRAVELER.get(), TravelerRenderer::new);
        event.registerEntityRenderer(TravelerRegistries.TRAVELER_FISHING_HOOK.get(),
                com.traveler.client.TravelerFishingHookRenderer::new);
        event.registerEntityRenderer(TravelerRegistries.CHAIR_SEAT.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(TravelerRegistries.ALCHEMY_POTION.get(),
                net.minecraft.client.renderer.entity.ThrownItemRenderer::new);
        event.registerEntityRenderer(TravelerRegistries.RICOCHET_ARROW.get(), net.minecraft.client.renderer.entity.NoopRenderer::new);
        event.registerEntityRenderer(TravelerRegistries.RICOCHET_SPECTRAL_ARROW.get(),
                net.minecraft.client.renderer.entity.NoopRenderer::new);
    }

    private void registerScreens(RegisterMenuScreensEvent event) {
        event.<TravelerMenu, AbstractContainerScreen<TravelerMenu>>register(
                TravelerRegistries.TRAVELER_MENU.get(), (menu, inventory, title) ->
                        menu.getSelectedTab() == 3
                                ? new TravelerWorksiteScreen(menu, inventory, title)
                                : new TravelerScreen(menu, inventory, title));
    }

    private void onClientSetup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            var cast = net.minecraft.resources.ResourceLocation.withDefaultNamespace("cast");
            var rod = net.minecraft.world.item.Items.FISHING_ROD;
            var original = net.minecraft.client.renderer.item.ItemProperties.getProperty(
                    new net.minecraft.world.item.ItemStack(rod), cast);
            net.minecraft.client.renderer.item.ItemProperties.register(rod, cast, (stack, level, entity, seed) -> {
                if (entity instanceof com.traveler.entity.TravelerEntity traveler && traveler.getMainHandItem() == stack) {
                    return traveler.isFishing() ? 1.0F : 0.0F;
                }
                return original == null ? 0.0F : original.call(stack, level, entity, seed);
            });
        });
        TravelerMod.LOGGER.info("Traveler client setup complete");
    }
}
