package com.traveler.entity;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerIdentity.Arms;
import com.traveler.entity.TravelerIdentity.Gender;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

public final class TravelerIdentityPools extends SimplePreparableReloadListener<TravelerIdentityPools.Pools> {
    private static final ResourceLocation NAMES = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "names/travelers.json");
    private static final ResourceLocation SKINS = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "skins/travelers.json");
    private static volatile Pools pools;

    public static void addReloadListener(AddReloadListenerEvent event) {
        event.addListener(new TravelerIdentityPools());
    }

    /**
     * Returns a never-before-used identity, or {@code null} when either gender's name or skin
     * pool is exhausted. Callers must treat {@code null} as "no new companion can be created".
     */
    @Nullable
    public static TravelerIdentity createIdentity(RandomSource random, TravelerIdentityUsage usage) {
        Pools available = pools;
        if (available == null) {
            throw new IllegalStateException("Traveler identity resources have not been loaded");
        }
        for (Gender gender : shuffledGenders(random)) {
            List<String> names = gender == Gender.MALE ? available.maleNames() : available.femaleNames();
            List<Skin> skins = gender == Gender.MALE ? available.maleSkins() : available.femaleSkins();
            List<String> freeNames = new ArrayList<>();
            for (String name : names) {
                if (!usage.nameUsed(name)) {
                    freeNames.add(name);
                }
            }
            List<Skin> freeSkins = new ArrayList<>();
            for (Skin skin : skins) {
                if (!usage.skinUsed(skin.id().toString())) {
                    freeSkins.add(skin);
                }
            }
            if (freeNames.isEmpty() || freeSkins.isEmpty()) {
                continue;
            }
            String name = freeNames.get(random.nextInt(freeNames.size()));
            Skin skin = freeSkins.get(random.nextInt(freeSkins.size()));
            usage.record(name, skin.id().toString());
            return new TravelerIdentity(UUID.randomUUID(), name, gender, skin.id(), skin.texture(), skin.arms());
        }
        return null;
    }

    private static List<Gender> shuffledGenders(RandomSource random) {
        return random.nextBoolean() ? List.of(Gender.MALE, Gender.FEMALE) : List.of(Gender.FEMALE, Gender.MALE);
    }

    @Override
    protected Pools prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
        JsonObject names = readJson(resourceManager, NAMES);
        List<String> maleNames = readNames(names, "male");
        List<String> femaleNames = readNames(names, "female");
        JsonArray entries = GsonHelper.getAsJsonArray(readJson(resourceManager, SKINS), "skins");
        List<Skin> maleSkins = new ArrayList<>();
        List<Skin> femaleSkins = new ArrayList<>();
        Set<ResourceLocation> ids = new HashSet<>();
        for (JsonElement entry : entries) {
            JsonObject skin = GsonHelper.convertToJsonObject(entry, "skin");
            ResourceLocation id = ResourceLocation.parse(GsonHelper.getAsString(skin, "id"));
            ResourceLocation texture = ResourceLocation.parse(GsonHelper.getAsString(skin, "texture"));
            String genderId = GsonHelper.getAsString(skin, "gender");
            String armsId = GsonHelper.getAsString(skin, "arms");
            if (!ids.add(id)) {
                throw new JsonParseException("Duplicate traveler skin ID: " + id);
            }
            if (!genderId.equals("male") && !genderId.equals("female")) {
                throw new JsonParseException("Invalid gender for traveler skin " + id + ": " + genderId);
            }
            if (!armsId.equals("classic") && !armsId.equals("slim")) {
                throw new JsonParseException("Invalid arms for traveler skin " + id + ": " + armsId);
            }
            if (!texture.getPath().startsWith("textures/") || !texture.getPath().endsWith(".png")) {
                throw new JsonParseException("Traveler skin texture must be a textures/*.png resource: " + texture);
            }
            Skin definition = new Skin(id, texture, Arms.fromId(armsId));
            (genderId.equals("male") ? maleSkins : femaleSkins).add(definition);
        }
        if (maleSkins.isEmpty() || femaleSkins.isEmpty()) {
            throw new JsonParseException("Traveler skin pool requires at least one male and one female skin");
        }
        return new Pools(maleNames, femaleNames, List.copyOf(maleSkins), List.copyOf(femaleSkins));
    }

    @Override
    protected void apply(Pools prepared, ResourceManager resourceManager, ProfilerFiller profiler) {
        pools = prepared;
        TravelerMod.LOGGER.info("Traveler identity pools loaded: {} male / {} female names, {} male / {} female skins",
                prepared.maleNames().size(), prepared.femaleNames().size(),
                prepared.maleSkins().size(), prepared.femaleSkins().size());
    }

    private static JsonObject readJson(ResourceManager resourceManager, ResourceLocation location) {
        try (Reader reader = resourceManager.getResourceOrThrow(location).openAsReader()) {
            return GsonHelper.parse(reader);
        } catch (IOException exception) {
            throw new IllegalStateException("Cannot read traveler identity resource " + location, exception);
        }
    }

    private static List<String> readNames(JsonObject root, String gender) {
        List<String> names = new ArrayList<>();
        Set<String> uniqueNames = new HashSet<>();
        for (JsonElement entry : GsonHelper.getAsJsonArray(root, gender)) {
            String name = GsonHelper.convertToString(entry, gender + " name").strip();
            if (name.isEmpty() || !uniqueNames.add(name)) {
                throw new JsonParseException("Blank or duplicate traveler " + gender + " name: " + name);
            }
            names.add(name);
        }
        if (names.isEmpty()) {
            throw new JsonParseException("Traveler name pool is empty: " + gender);
        }
        return List.copyOf(names);
    }

    record Skin(ResourceLocation id, ResourceLocation texture, Arms arms) {
    }

    record Pools(List<String> maleNames, List<String> femaleNames, List<Skin> maleSkins, List<Skin> femaleSkins) {
    }
}
