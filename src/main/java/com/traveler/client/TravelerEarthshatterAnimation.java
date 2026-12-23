package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerEarthshatterAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 20.0F;

    TravelerEarthshatterAnimation(ResourceManager resources) {
        super(resources, "traveler_earthshatter.animation.json", "animation.traveler.earthshatter");
    }
}
