package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerAerialShotAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 28.0F;

    TravelerAerialShotAnimation(ResourceManager resources) {
        super(resources, "ranger_aerial_shot.animation.json", "animation.traveler.ranger.aerial_shot");
    }
}
