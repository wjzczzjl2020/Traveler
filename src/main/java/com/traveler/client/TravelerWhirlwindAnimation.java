package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerWhirlwindAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 14.0F;

    TravelerWhirlwindAnimation(ResourceManager resources) {
        super(resources, "traveler_whirlwind.animation.json", "animation.traveler.whirlwind");
    }
}
