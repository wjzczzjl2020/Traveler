package com.traveler.client;

import com.traveler.compat.CuriosCompat;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import top.theillusivec4.curios.client.render.CuriosLayer;

public final class TravelerCuriosRenderer {
    private TravelerCuriosRenderer() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(TravelerCuriosRenderer::setup);
    }

    private static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(CuriosCompat::installClientManager);
    }

    public static void addLayer(TravelerRenderer renderer) {
        renderer.addLayer(new CuriosLayer<>(renderer));
    }
}
