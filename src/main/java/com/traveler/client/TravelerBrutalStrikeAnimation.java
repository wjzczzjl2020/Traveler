package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerBrutalStrikeAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 16.0F;

    TravelerBrutalStrikeAnimation(ResourceManager resources) {
        super(resources, "traveler_brutal_strike.animation.json", "animation.traveler.brutal_strike");
    }
}
