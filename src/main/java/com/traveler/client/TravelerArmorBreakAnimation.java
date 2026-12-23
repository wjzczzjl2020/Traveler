package com.traveler.client;

import net.minecraft.server.packs.resources.ResourceManager;

final class TravelerArmorBreakAnimation extends TravelerBedrockAnimation {
    static final float LENGTH_TICKS = 16.0F;

    TravelerArmorBreakAnimation(ResourceManager resources) {
        super(resources, "traveler_armor_break.animation.json", "animation.traveler.armor_break");
    }
}
