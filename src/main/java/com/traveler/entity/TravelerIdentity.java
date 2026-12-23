package com.traveler.entity;

import com.traveler.TravelerMod;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;

public record TravelerIdentity(
        UUID characterId,
        String name,
        Gender gender,
        ResourceLocation skinId,
        ResourceLocation skinTexture,
        Arms arms) {
    public static final ResourceLocation DEFAULT_SKIN_ID = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "male_01");
    public static final ResourceLocation DEFAULT_SKIN_TEXTURE = ResourceLocation.fromNamespaceAndPath(
            TravelerMod.MOD_ID, "textures/entity/traveler/male_01.png");

    public void save(CompoundTag tag) {
        tag.putUUID("CharacterId", characterId);
        tag.putString("Name", name);
        tag.putString("Gender", gender.id());
        tag.putString("SkinId", skinId.toString());
        tag.putString("SkinTexture", skinTexture.toString());
        tag.putString("Arms", arms.id());
    }

    public static TravelerIdentity load(CompoundTag tag, UUID entityId, int dataVersion) {
        UUID characterId;
        if (tag.hasUUID("CharacterId")) {
            characterId = tag.getUUID("CharacterId");
        } else {
            characterId = UUID.nameUUIDFromBytes(("traveler:character:" + entityId).getBytes(StandardCharsets.UTF_8));
            TravelerMod.LOGGER.warn("Traveler {} has no valid CharacterId; using stable ID {}", entityId, characterId);
        }
        String name = tag.getString("Name");
        if (name.isBlank()) {
            name = "Traveler";
        }
        Gender gender = Gender.fromId(tag.getString("Gender"));
        ResourceLocation skinId = readResource(tag, "SkinId", DEFAULT_SKIN_ID);
        ResourceLocation texture = readResource(tag, "SkinTexture", DEFAULT_SKIN_TEXTURE);
        Arms arms = tag.contains("Arms", Tag.TAG_STRING)
                ? Arms.fromId(tag.getString("Arms"))
                : (gender == Gender.FEMALE ? Arms.SLIM : Arms.CLASSIC);
        if (dataVersion < 2 && gender == Gender.FEMALE && arms == Arms.CLASSIC
                && skinId.equals(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "female_14"))
                && texture.equals(ResourceLocation.fromNamespaceAndPath(
                        TravelerMod.MOD_ID, "textures/entity/traveler/female_14.png"))) {
            // Data version 2 replaces this bundled Classic texture with a Slim conversion.
            arms = Arms.SLIM;
        }
        return new TravelerIdentity(characterId, name, gender, skinId, texture, arms);
    }

    private static ResourceLocation readResource(CompoundTag tag, String key, ResourceLocation fallback) {
        if (!tag.contains(key, Tag.TAG_STRING)) {
            return fallback;
        }
        ResourceLocation value = ResourceLocation.tryParse(tag.getString(key));
        if (value == null) {
            TravelerMod.LOGGER.warn("Invalid traveler identity {}: {}; using {}", key, tag.getString(key), fallback);
            return fallback;
        }
        return value;
    }

    public enum Gender {
        MALE("male"),
        FEMALE("female");

        private final String id;

        Gender(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Gender fromId(String id) {
            return "female".equals(id) ? FEMALE : MALE;
        }
    }

    public enum Arms {
        CLASSIC("classic"),
        SLIM("slim");

        private final String id;

        Arms(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public static Arms fromId(String id) {
            return "slim".equals(id) ? SLIM : CLASSIC;
        }
    }
}
