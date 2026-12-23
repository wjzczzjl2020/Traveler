package com.traveler.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class TravelerWarStompEffects {
    private static final ResourceLocation EFFECT_DATA = animation("war_stomp_effects.json");
    private static final ResourceLocation DUST_DATA = animation("war_stomp_low_dust_instances.json");
    private static final RenderType DUSTWAVE = TravelerSummonEffects.spellLayer(effect("war_stomp_dustwave.png"));
    private static final RenderType SHOCKLINE = TravelerSummonEffects.spellLayer(effect("war_stomp_shockline.png"));
    private static final RenderType PUFF = TravelerSummonEffects.spellLayer(effect("war_stomp_puff.png"));
    private static final RenderType DEBRIS = TravelerSummonEffects.spellLayer(effect("war_stomp_debris.png"));
    private static final RenderType STUN = TravelerSummonEffects.spellLayer(effect("war_stomp_stun_square.png"));
    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static final Map<Integer, StunMarkerState> STUNS = new HashMap<>();
    private static EffectData data;
    private static ClientLevel currentLevel;

    private TravelerWarStompEffects() {
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerWarStompEffects::reloadResources);
    }

    private static void reloadResources(ResourceManager resources) {
        try (Reader effects = resources.openAsReader(EFFECT_DATA); Reader dust = resources.openAsReader(DUST_DATA)) {
            data = new EffectData(GsonHelper.parse(effects), GsonHelper.parse(dust));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler war stomp effects", exception);
        }
    }

    public static void receiveImpact(TravelerNetwork.WarStompImpact payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        if (age < data.lifetimeTicks) {
            IMPACTS.add(new Impact(payload.position(), payload.yaw(), level.getGameTime() - age));
        }
    }

    public static void receiveState(TravelerNetwork.StunState payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        StunMarkerState previous = STUNS.get(payload.entityId());
        if (payload.remainingTicks() <= 0) {
            if (previous != null && previous.entityUuid.equals(payload.entityUuid())) {
                STUNS.remove(payload.entityId());
            }
            return;
        }
        Entity entity = level.getEntity(payload.entityId());
        if (entity != null && (!entity.getUUID().equals(payload.entityUuid()) || !entity.isAlive())) {
            return;
        }
        long startedAt = previous != null && previous.entityUuid.equals(payload.entityUuid())
                ? previous.startedAt : level.getGameTime();
        STUNS.put(payload.entityId(), new StunMarkerState(payload.entityUuid(), startedAt,
                level.getGameTime() + payload.remainingTicks(), entity != null));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = synchronizeLevel();
        if (level != null) {
            removeExpired(level);
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            IMPACTS.clear();
            STUNS.clear();
            currentLevel = null;
        }
    }

    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        removeExpired(level);
        if (IMPACTS.isEmpty() && STUNS.isEmpty()) {
            return;
        }
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double now = (double) level.getGameTime() + partialTick;
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (Impact impact : IMPACTS) {
            double age = (now - impact.startedAt()) / 20.0;
            if (age >= 0.0 && age * 20.0 < data.lifetimeTicks) {
                renderImpact(poseStack, buffers, impact, age);
            }
        }
        for (Map.Entry<Integer, StunMarkerState> entry : STUNS.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            StunMarkerState state = entry.getValue();
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isInvisible()
                    || !living.getUUID().equals(state.entityUuid) || now >= state.expiresAt) {
                continue;
            }
            Vec3 head = living.getPosition(partialTick).add(0.0, living.getBbHeight(), 0.0);
            double orbit = (now - state.startedAt) / (20.0 * data.orbitPeriodSeconds) * Math.PI * 2.0;
            for (double phase : data.markerPhases) {
                double angle = orbit + phase * Mth.DEG_TO_RAD;
                Vec3 position = head.add(Math.cos(angle) * data.orbitRadiusUnits / data.unitsPerBlock,
                        data.markerHeightUnits / data.unitsPerBlock,
                        Math.sin(angle) * data.orbitRadiusUnits / data.unitsPerBlock);
                renderMarker(poseStack, buffers, event.getCamera().rotation(), position);
            }
        }
        buffers.endBatch(DUSTWAVE);
        buffers.endBatch(SHOCKLINE);
        buffers.endBatch(PUFF);
        buffers.endBatch(DEBRIS);
        buffers.endBatch(STUN);
        poseStack.popPose();
    }

    private static void renderImpact(PoseStack poseStack, MultiBufferSource buffers, Impact impact, double age) {
        if (age < data.waveDurationSeconds) {
            int frame = frameAt(data.frameStarts, age);
            ground(poseStack, buffers, impact, DUSTWAVE, frame, data.waveFrames, data.dustPlaneHeightUnits);
            if (age < data.shockDurationSeconds) {
                ground(poseStack, buffers, impact, SHOCKLINE, frame, data.shockFrames, data.shockPlaneHeightUnits);
            }
        }
        for (Puff puff : data.puffs) {
            double puffAge = age - puff.spawnSeconds();
            if (puffAge < 0.0 || puffAge >= puff.lifetimeSeconds()) {
                continue;
            }
            double scale = Math.min(1.0, puffAge / 0.025) * (1.0 - 0.6 * puffAge / puff.lifetimeSeconds());
            double radius = radiusAt(age) - puff.backoffUnits();
            Vec3 local = new Vec3(Math.sin(puff.angleRadians()) * radius,
                    data.puffHeightUnits + data.puffRiseUnitsPerSecond * puffAge,
                    -Math.cos(puff.angleRadians()) * radius);
            Vec3 up = new Vec3(0.0, puff.heightUnits() * scale / data.unitsPerBlock * 0.5, 0.0);
            Vec3 center = impact.position().add(toWorld(local, impact.yaw())).add(up);
            Vec3 acrossX = toWorld(new Vec3(puff.widthUnits() * scale * 0.5, 0.0, 0.0), impact.yaw());
            Vec3 acrossZ = toWorld(new Vec3(0.0, 0.0, puff.widthUnits() * scale * 0.5), impact.yaw());
            quad(poseStack, buffers, center, acrossX, up, PUFF, data.puffFrame, data.puffFrames,
                    1.0F, 0.0F, 0.0F, 1.0F, 1.0F);
            quad(poseStack, buffers, center, acrossZ, up, PUFF, data.puffFrame, data.puffFrames,
                    1.0F, 0.0F, 0.0F, 1.0F, 1.0F);
        }
        for (Debris debris : data.debris) {
            double debrisAge = age - debris.spawnSeconds();
            if (debrisAge < 0.0 || debrisAge >= debris.lifetimeSeconds()) {
                continue;
            }
            Vec3 local = debris.offset().add(debris.velocity().scale(debrisAge))
                    .add(debris.gravity().scale(0.5 * debrisAge * debrisAge));
            Vec3 center = impact.position().add(toWorld(local, impact.yaw()));
            Vec3 x = toWorld(new Vec3(debris.size().x * 0.5, 0.0, 0.0), impact.yaw());
            Vec3 y = toWorld(new Vec3(0.0, debris.size().y * 0.5, 0.0), impact.yaw());
            Vec3 z = toWorld(new Vec3(0.0, 0.0, debris.size().z * 0.5), impact.yaw());
            debrisFace(poseStack, buffers, center.add(z), x.scale(-1.0), y, debris.frame());
            debrisFace(poseStack, buffers, center.subtract(z), x, y, debris.frame());
            debrisFace(poseStack, buffers, center.add(x), z, y, debris.frame());
            debrisFace(poseStack, buffers, center.subtract(x), z.scale(-1.0), y, debris.frame());
            debrisFace(poseStack, buffers, center.add(y), x, z, debris.frame());
            debrisFace(poseStack, buffers, center.subtract(y), x, z.scale(-1.0), debris.frame());
        }
    }

    private static void ground(PoseStack poseStack, MultiBufferSource buffers, Impact impact, RenderType type,
            int frame, int frames, double heightUnits) {
        double minX = (-0.5 - data.pixelOriginX) * data.unitsPerPixel;
        double maxX = (data.sheetWidthPixels - 0.5 - data.pixelOriginX) * data.unitsPerPixel;
        double minZ = (-0.5 - data.pixelOriginZ) * data.unitsPerPixel;
        double maxZ = (data.sheetHeightPixels - 0.5 - data.pixelOriginZ) * data.unitsPerPixel;
        Vec3 center = impact.position().add(toWorld(new Vec3((minX + maxX) * 0.5, heightUnits,
                (minZ + maxZ) * 0.5), impact.yaw()));
        Vec3 right = toWorld(new Vec3((maxX - minX) * 0.5, 0.0, 0.0), impact.yaw());
        Vec3 top = toWorld(new Vec3(0.0, 0.0, (maxZ - minZ) * 0.5), impact.yaw());
        quad(poseStack, buffers, center, right, top, type, frame, frames, 1.0F, 0.0F, 1.0F, 1.0F, 0.0F);
    }

    private static void debrisFace(PoseStack poseStack, MultiBufferSource buffers, Vec3 center, Vec3 right,
            Vec3 up, int frame) {
        quad(poseStack, buffers, center, right, up, DEBRIS, frame, data.debrisFrames,
                1.0F, 0.0F, 0.0F, 1.0F, 1.0F);
    }

    private static void renderMarker(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            Vec3 position) {
        float half = (float) (data.markerSizeUnits / data.unitsPerBlock * 0.5);
        Vector3f right = camera.transform(new Vector3f(half, 0.0F, 0.0F));
        Vector3f up = camera.transform(new Vector3f(0.0F, half, 0.0F));
        quad(poseStack, buffers, position, new Vec3(right.x(), right.y(), right.z()),
                new Vec3(up.x(), up.y(), up.z()), STUN, 0, 1, 1.0F,
                data.markerU0, data.markerV0, data.markerU1, data.markerV1);
    }

    private static void quad(PoseStack poseStack, MultiBufferSource buffers, Vec3 center, Vec3 right, Vec3 up,
            RenderType type, int frame, int frames, float alpha, float cropU0, float v0, float cropU1, float v1) {
        if (right.lengthSqr() == 0.0 || up.lengthSqr() == 0.0) {
            return;
        }
        VertexConsumer vertices = buffers.getBuffer(type);
        PoseStack.Pose pose = poseStack.last();
        float u0 = (frame + cropU0) / frames;
        float u1 = (frame + cropU1) / frames;
        Vec3 normal = right.cross(up).normalize();
        vertex(vertices, pose, center.subtract(right).add(up), normal, u0, v0, alpha);
        vertex(vertices, pose, center.subtract(right).subtract(up), normal, u0, v1, alpha);
        vertex(vertices, pose, center.add(right).subtract(up), normal, u1, v1, alpha);
        vertex(vertices, pose, center.add(right).add(up), normal, u1, v0, alpha);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, Vec3 normal,
            float u, float v, float alpha) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(1.0F, 1.0F, 1.0F, alpha).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    private static int frameAt(double[] starts, double age) {
        int frame = 0;
        while (frame + 1 < starts.length && age >= starts[frame + 1]) {
            frame++;
        }
        return frame;
    }

    private static double radiusAt(double age) {
        for (int index = 1; index < data.radiusAges.length; index++) {
            if (age < data.radiusAges[index]) {
                double weight = (age - data.radiusAges[index - 1])
                        / (data.radiusAges[index] - data.radiusAges[index - 1]);
                return Mth.lerp(weight, data.radii[index - 1], data.radii[index]);
            }
        }
        return data.radii[data.radii.length - 1];
    }

    private static Vec3 toWorld(Vec3 point, float yaw) {
        double angle = yaw * Mth.DEG_TO_RAD;
        return new Vec3(point.x * Math.cos(angle) + point.z * Math.sin(angle), point.y,
                point.x * Math.sin(angle) - point.z * Math.cos(angle)).scale(1.0 / data.unitsPerBlock);
    }

    private static void removeExpired(ClientLevel level) {
        long now = level.getGameTime();
        IMPACTS.removeIf(impact -> now - impact.startedAt() >= data.lifetimeTicks);
        STUNS.entrySet().removeIf(entry -> {
            StunMarkerState state = entry.getValue();
            if (now >= state.expiresAt) {
                return true;
            }
            Entity entity = level.getEntity(entry.getKey());
            if (entity == null) {
                return state.bound;
            }
            state.bound = true;
            return !entity.getUUID().equals(state.entityUuid) || !entity.isAlive() || entity.isRemoved();
        });
    }

    private static ClientLevel synchronizeLevel() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            IMPACTS.clear();
            STUNS.clear();
            currentLevel = level;
        }
        return level;
    }

    private static ResourceLocation animation(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/" + file);
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }

    private static Vec3 vector(JsonArray array) {
        return new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    private static double[] numbers(JsonArray array) {
        double[] result = new double[array.size()];
        for (int index = 0; index < array.size(); index++) {
            result[index] = array.get(index).getAsDouble();
        }
        return result;
    }

    private record Impact(Vec3 position, float yaw, long startedAt) {
    }

    private record Puff(double angleRadians, double spawnSeconds, double lifetimeSeconds,
            double widthUnits, double heightUnits, double backoffUnits) {
    }

    private record Debris(Vec3 offset, Vec3 velocity, Vec3 gravity, Vec3 size,
            double spawnSeconds, double lifetimeSeconds, int frame) {
    }

    private static final class EffectData {
        private final double unitsPerBlock;
        private final double waveDurationSeconds;
        private final double shockDurationSeconds;
        private final int waveFrames;
        private final int shockFrames;
        private final double[] frameStarts;
        private final double[] radiusAges;
        private final double[] radii;
        private final double unitsPerPixel;
        private final double pixelOriginX;
        private final double pixelOriginZ;
        private final int sheetWidthPixels;
        private final int sheetHeightPixels;
        private final double dustPlaneHeightUnits;
        private final double shockPlaneHeightUnits;
        private final List<Puff> puffs;
        private final int puffFrames;
        private final int puffFrame;
        private final double puffHeightUnits;
        private final double puffRiseUnitsPerSecond;
        private final List<Debris> debris;
        private final int debrisFrames;
        private final double orbitPeriodSeconds;
        private final double orbitRadiusUnits;
        private final double markerHeightUnits;
        private final double markerSizeUnits;
        private final double[] markerPhases;
        private final float markerU0;
        private final float markerV0;
        private final float markerU1;
        private final float markerV1;
        private final double lifetimeTicks;

        private EffectData(JsonObject effects, JsonObject dust) {
            unitsPerBlock = GsonHelper.getAsDouble(effects, "units_per_block");
            JsonObject assets = effects.getAsJsonObject("assets");
            JsonObject wave = effects.getAsJsonObject("wavefront");
            JsonObject waveAsset = assets.getAsJsonObject("dustwave");
            JsonObject shockAsset = assets.getAsJsonObject("shockline");
            waveDurationSeconds = GsonHelper.getAsDouble(wave, "duration_seconds");
            shockDurationSeconds = GsonHelper.getAsDouble(shockAsset, "duration_seconds");
            waveFrames = GsonHelper.getAsInt(waveAsset, "frames");
            shockFrames = GsonHelper.getAsInt(shockAsset, "frames");
            JsonArray intervals = waveAsset.getAsJsonArray("frame_display_intervals_seconds");
            frameStarts = new double[intervals.size()];
            for (int index = 0; index < intervals.size(); index++) {
                frameStarts[index] = intervals.get(index).getAsJsonArray().get(0).getAsDouble();
            }
            radiusAges = numbers(wave.getAsJsonArray("frame_ages_seconds"));
            radii = numbers(wave.getAsJsonArray("radii_units"));
            JsonObject coordinates = effects.getAsJsonObject("coordinate_system");
            unitsPerPixel = GsonHelper.getAsDouble(coordinates, "world_units_per_pixel");
            pixelOriginX = coordinates.getAsJsonArray("pixel_origin").get(0).getAsDouble();
            pixelOriginZ = coordinates.getAsJsonArray("pixel_origin").get(1).getAsDouble();
            sheetWidthPixels = waveAsset.getAsJsonArray("frame_size").get(0).getAsInt();
            sheetHeightPixels = waveAsset.getAsJsonArray("frame_size").get(1).getAsInt();
            dustPlaneHeightUnits = GsonHelper.getAsDouble(waveAsset, "ground_height_units");
            shockPlaneHeightUnits = GsonHelper.getAsDouble(shockAsset, "ground_height_units");
            puffFrames = GsonHelper.getAsInt(assets.getAsJsonObject("puff"), "frames");
            puffFrame = GsonHelper.getAsInt(dust, "texture_frame");
            puffHeightUnits = GsonHelper.getAsDouble(dust, "height_origin_units");
            puffRiseUnitsPerSecond = GsonHelper.getAsDouble(dust, "rise_units_per_second");
            List<Puff> puffList = new ArrayList<>();
            double maxAge = waveDurationSeconds;
            for (JsonElement element : dust.getAsJsonArray("instances")) {
                JsonObject instance = element.getAsJsonObject();
                Puff puff = new Puff(GsonHelper.getAsDouble(instance, "angle_degrees") * Mth.DEG_TO_RAD,
                        GsonHelper.getAsDouble(instance, "spawn_age_seconds"),
                        GsonHelper.getAsDouble(instance, "lifetime_seconds"),
                        instance.getAsJsonArray("size_units").get(0).getAsDouble(),
                        instance.getAsJsonArray("size_units").get(1).getAsDouble(),
                        GsonHelper.getAsDouble(instance, "radial_backoff_units"));
                puffList.add(puff);
                maxAge = Math.max(maxAge, puff.spawnSeconds() + puff.lifetimeSeconds());
            }
            puffs = List.copyOf(puffList);
            debrisFrames = GsonHelper.getAsInt(assets.getAsJsonObject("debris"), "frames");
            Vec3 origin = vector(effects.getAsJsonArray("origin"));
            List<Debris> debrisList = new ArrayList<>();
            for (JsonElement element : effects.getAsJsonObject("debris").getAsJsonArray("instances")) {
                JsonObject instance = element.getAsJsonObject();
                Debris particle = new Debris(vector(instance.getAsJsonArray("spawn_position_units")).subtract(origin),
                        vector(instance.getAsJsonArray("velocity_units_per_second")),
                        vector(instance.getAsJsonArray("gravity_units_per_second2")),
                        vector(instance.getAsJsonArray("size_units")),
                        GsonHelper.getAsDouble(instance, "spawn_age_seconds"),
                        GsonHelper.getAsDouble(instance, "lifetime_seconds"),
                        GsonHelper.getAsInt(instance, "texture_frame"));
                debrisList.add(particle);
                maxAge = Math.max(maxAge, particle.spawnSeconds() + particle.lifetimeSeconds());
            }
            debris = List.copyOf(debrisList);
            lifetimeTicks = maxAge * 20.0;
            JsonObject stun = effects.getAsJsonObject("stun");
            orbitPeriodSeconds = GsonHelper.getAsDouble(stun, "slow_orbit_period_seconds");
            orbitRadiusUnits = GsonHelper.getAsDouble(stun, "orbit_radius_units");
            markerHeightUnits = GsonHelper.getAsDouble(stun, "height_above_head_units");
            markerSizeUnits = GsonHelper.getAsDouble(stun, "marker_outer_side_units");
            markerPhases = numbers(stun.getAsJsonArray("phase_offsets_degrees"));
            JsonArray bounds = stun.getAsJsonArray("texture_content_bounds_pixels");
            JsonArray markerSize = assets.getAsJsonObject("stun_square").getAsJsonArray("frame_size");
            markerU0 = bounds.get(0).getAsFloat() / markerSize.get(0).getAsFloat();
            markerV0 = bounds.get(1).getAsFloat() / markerSize.get(1).getAsFloat();
            markerU1 = bounds.get(2).getAsFloat() / markerSize.get(0).getAsFloat();
            markerV1 = bounds.get(3).getAsFloat() / markerSize.get(1).getAsFloat();
        }
    }

    private static final class StunMarkerState {
        private final UUID entityUuid;
        private final long startedAt;
        private final long expiresAt;
        private boolean bound;

        private StunMarkerState(UUID entityUuid, long startedAt, long expiresAt, boolean bound) {
            this.entityUuid = entityUuid;
            this.startedAt = startedAt;
            this.expiresAt = expiresAt;
            this.bound = bound;
        }
    }
}
