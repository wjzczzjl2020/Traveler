package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerWarStompAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 13.0F;

    TravelerWarStompAnimation(ResourceManager resources) {
        super(resources, "traveler_war_stomp.animation.json", "animation.traveler.war_stomp");
    }
}
