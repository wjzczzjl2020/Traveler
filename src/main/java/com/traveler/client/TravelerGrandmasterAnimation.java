package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerGrandmasterAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 18.0F;

    TravelerGrandmasterAnimation(ResourceManager resources) {
        super(resources, "traveler_grandmaster.animation.json", "animation.traveler.grandmaster_activate");
    }
}
