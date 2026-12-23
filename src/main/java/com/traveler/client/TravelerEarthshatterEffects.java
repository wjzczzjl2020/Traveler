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
import java.util.List;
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
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class TravelerEarthshatterEffects {
    private static final ResourceLocation EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/earthshatter_effects.json");
    private static final RenderType RING = TravelerSummonEffects.spellLayer(effect("earthshatter_shockwave.png"));
    private static final RenderType CRACKS = TravelerSummonEffects.spellLayer(effect("earthshatter_cracks.png"));
    private static final RenderType DUST = TravelerSummonEffects.spellLayer(effect("earthshatter_dust.png"));
    private static final RenderType PALETTE = TravelerSummonEffects.spellLayer(effect("earthshatter_palette.png"));
    private static final List<Effect> TAKEOFFS = new ArrayList<>();
    private static final List<Effect> IMPACTS = new ArrayList<>();
    private static EffectData data;
    private static ClientLevel currentLevel;

    private TravelerEarthshatterEffects() {
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerEarthshatterEffects::reloadResources);
    }

    private static void reloadResources(ResourceManager resources) {
        try (Reader reader = resources.openAsReader(EFFECT_DATA)) {
            data = new EffectData(GsonHelper.parse(reader));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler earthshatter effects", exception);
        }
    }

    public static void receiveTakeoff(TravelerNetwork.EarthshatterTakeoff payload) {
        receive(TAKEOFFS, payload.position(), payload.yaw(), payload.gameTime(), data.takeoffDuration);
    }

    public static void receiveImpact(TravelerNetwork.EarthshatterImpact payload) {
        receive(IMPACTS, payload.position(), payload.yaw(), payload.gameTime(), data.cracks.duration());
    }

    private static void receive(List<Effect> effects, Vec3 position, float yaw, long gameTime, double duration) {
        ClientLevel level = synchronizeLevel();
        if (level != null) {
            long age = Math.max(0L, level.getGameTime() - gameTime);
            if (age < duration * 20.0) {
                effects.add(new Effect(position, yaw, level.getGameTime() - age));
            }
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = synchronizeLevel();
        if (level != null) {
            removeExpired(level);
        }
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            TAKEOFFS.clear();
            IMPACTS.clear();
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
        if (TAKEOFFS.isEmpty() && IMPACTS.isEmpty()) {
            return;
        }
        double now = (double) level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (Effect takeoff : TAKEOFFS) {
            renderDust(poseStack, buffers, takeoff, (now - takeoff.startedAt()) / 20.0, data.takeoffDust);
        }
        for (Effect impact : IMPACTS) {
            double age = (now - impact.startedAt()) / 20.0;
            ground(poseStack, buffers, impact, age, data.ring, RING);
            ground(poseStack, buffers, impact, age, data.cracks, CRACKS);
            renderDust(poseStack, buffers, impact, age, data.impactDust);
            for (Debris debris : data.debris) {
                if (age < 0.0 || age >= debris.duration()) {
                    continue;
                }
                Motion sample = sampleMotion(debris.samples(), age);
                Quaternionf rotation = new Quaternionf().rotationZYX((float) sample.rotation().z * Mth.DEG_TO_RAD,
                        (float) sample.rotation().y * Mth.DEG_TO_RAD, (float) sample.rotation().x * Mth.DEG_TO_RAD);
                Vec3 center = impact.position().add(toWorld(sample.position(), impact.yaw()));
                Vec3 x = rotatedAxis(rotation, debris.size().x * 0.5, 0.0, 0.0, impact.yaw());
                Vec3 y = rotatedAxis(rotation, 0.0, debris.size().y * 0.5, 0.0, impact.yaw());
                Vec3 z = rotatedAxis(rotation, 0.0, 0.0, debris.size().z * 0.5, impact.yaw());
                float u0 = (debris.palette() % 4 * 4 + 1) / 16.0F;
                float v0 = (debris.palette() / 4 * 4 + 1) / 16.0F;
                float u1 = u0 + 2.0F / 16.0F;
                float v1 = v0 + 2.0F / 16.0F;
                quad(poseStack, buffers, center.add(z), x.scale(-1.0), y, PALETTE, u0, v0, u1, v1);
                quad(poseStack, buffers, center.subtract(z), x, y, PALETTE, u0, v0, u1, v1);
                quad(poseStack, buffers, center.add(x), z, y, PALETTE, u0, v0, u1, v1);
                quad(poseStack, buffers, center.subtract(x), z.scale(-1.0), y, PALETTE, u0, v0, u1, v1);
                quad(poseStack, buffers, center.add(y), x, z, PALETTE, u0, v0, u1, v1);
                quad(poseStack, buffers, center.subtract(y), x, z.scale(-1.0), PALETTE, u0, v0, u1, v1);
            }
        }
        buffers.endBatch(RING);
        buffers.endBatch(CRACKS);
        buffers.endBatch(DUST);
        buffers.endBatch(PALETTE);
        poseStack.popPose();
    }

    private static void ground(PoseStack poseStack, MultiBufferSource buffers, Effect effect, double age,
            Ground ground, RenderType type) {
        if (age < 0.0 || age >= ground.duration()) {
            return;
        }
        int frame = frameAt(ground.starts(), age);
        Vec3 center = effect.position().add(0.0, ground.height() / data.unitsPerBlock, 0.0);
        Vec3 right = toWorld(new Vec3(ground.width() * 0.5, 0.0, 0.0), effect.yaw());
        Vec3 top = toWorld(new Vec3(0.0, 0.0, ground.depth() * 0.5), effect.yaw());
        quad(poseStack, buffers, center, right, top, type, (float) frame / ground.frames(), 1.0F,
                (frame + 1.0F) / ground.frames(), 0.0F);
    }

    private static void renderDust(PoseStack poseStack, MultiBufferSource buffers,
            Effect effect, double age, List<Dust> particles) {
        for (Dust dust : particles) {
            if (age < 0.0 || age >= dust.duration()) {
                continue;
            }
            DustPose sample = sampleDust(dust.samples(), age);
            double halfUnits = dust.size() * sample.scale() * 0.5;
            Vec3 up = new Vec3(0.0, halfUnits / data.unitsPerBlock, 0.0);
            Vec3 center = effect.position().add(toWorld(sample.position(), effect.yaw())).add(up);
            Vec3 rightX = toWorld(new Vec3(halfUnits, 0.0, 0.0), effect.yaw());
            Vec3 rightZ = toWorld(new Vec3(0.0, 0.0, halfUnits), effect.yaw());
            int frame = age < dust.switchAge() ? dust.earlyFrame() : dust.lateFrame();
            float u0 = (float) frame / data.dustFrames;
            float u1 = (frame + 1.0F) / data.dustFrames;
            quad(poseStack, buffers, center, rightX, up, DUST, u0, 0.0F, u1, 1.0F);
            quad(poseStack, buffers, center, rightZ, up, DUST, u0, 0.0F, u1, 1.0F);
        }
    }

    private static Vec3 rotatedAxis(Quaternionf rotation, double x, double y, double z, float yaw) {
        Vector3f axis = rotation.transform(new Vector3f((float) x, (float) y, (float) z));
        return toWorld(new Vec3(axis.x(), axis.y(), axis.z()), yaw);
    }

    private static Vec3 toWorld(Vec3 point, float yaw) {
        double angle = yaw * Mth.DEG_TO_RAD;
        return new Vec3(point.x * Math.cos(angle) + point.z * Math.sin(angle), point.y,
                point.x * Math.sin(angle) - point.z * Math.cos(angle)).scale(1.0 / data.unitsPerBlock);
    }

    private static void quad(PoseStack poseStack, MultiBufferSource buffers, Vec3 center, Vec3 right, Vec3 up,
            RenderType type, float u0, float v0, float u1, float v1) {
        VertexConsumer vertices = buffers.getBuffer(type);
        PoseStack.Pose pose = poseStack.last();
        Vec3 normal = right.cross(up).normalize();
        vertex(vertices, pose, center.subtract(right).add(up), normal, u0, v0);
        vertex(vertices, pose, center.subtract(right).subtract(up), normal, u0, v1);
        vertex(vertices, pose, center.add(right).subtract(up), normal, u1, v1);
        vertex(vertices, pose, center.add(right).add(up), normal, u1, v0);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, Vec3 normal,
            float u, float v) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    private static int frameAt(double[] starts, double age) {
        int frame = 0;
        while (frame + 1 < starts.length && age >= starts[frame + 1]) {
            frame++;
        }
        return frame;
    }

    private static Motion sampleMotion(List<Motion> samples, double age) {
        Motion previous = samples.getFirst();
        for (int index = 1; index < samples.size(); index++) {
            Motion next = samples.get(index);
            if (age < next.age()) {
                double weight = (age - previous.age()) / (next.age() - previous.age());
                return new Motion(age, previous.position().lerp(next.position(), weight),
                        previous.rotation().lerp(next.rotation(), weight));
            }
            previous = next;
        }
        return previous;
    }

    private static DustPose sampleDust(List<DustPose> samples, double age) {
        DustPose previous = samples.getFirst();
        for (int index = 1; index < samples.size(); index++) {
            DustPose next = samples.get(index);
            if (age < next.age()) {
                double weight = (age - previous.age()) / (next.age() - previous.age());
                return new DustPose(age, previous.position().lerp(next.position(), weight),
                        Mth.lerp(weight, previous.scale(), next.scale()));
            }
            previous = next;
        }
        return previous;
    }

    private static void removeExpired(ClientLevel level) {
        long now = level.getGameTime();
        TAKEOFFS.removeIf(effect -> now - effect.startedAt() >= data.takeoffDuration * 20.0);
        IMPACTS.removeIf(effect -> now - effect.startedAt() >= data.cracks.duration() * 20.0);
    }

    private static ClientLevel synchronizeLevel() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            TAKEOFFS.clear();
            IMPACTS.clear();
            currentLevel = level;
        }
        return level;
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }

    private static Vec3 vector(JsonArray array) {
        return new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    private record Effect(Vec3 position, float yaw, long startedAt) {
    }

    private record Ground(double width, double depth, double height, int frames, double[] starts, double duration) {
        private Ground(JsonObject object, String durationKey) {
            this(object.getAsJsonArray("world_span_units").get(0).getAsDouble(),
                    object.getAsJsonArray("world_span_units").get(1).getAsDouble(),
                    GsonHelper.getAsDouble(object, "plane_y_units"), GsonHelper.getAsInt(object, "frame_count"),
                    object.getAsJsonArray("relative_frame_times_seconds").asList().stream()
                            .mapToDouble(JsonElement::getAsDouble).toArray(),
                    GsonHelper.getAsDouble(object, durationKey));
        }
    }

    private record Motion(double age, Vec3 position, Vec3 rotation) {
    }

    private record DustPose(double age, Vec3 position, double scale) {
    }

    private record Debris(Vec3 size, int palette, double duration, List<Motion> samples) {
    }

    private record Dust(double size, double duration, int earlyFrame, int lateFrame, double switchAge,
            List<DustPose> samples) {
    }

    private static final class EffectData {
        private final double unitsPerBlock;
        private final Ground ring;
        private final Ground cracks;
        private final int dustFrames;
        private final List<Debris> debris;
        private final List<Dust> impactDust;
        private final List<Dust> takeoffDust;
        private final double takeoffDuration;

        private EffectData(JsonObject effects) {
            unitsPerBlock = GsonHelper.getAsDouble(effects, "units_per_block");
            ring = new Ground(effects.getAsJsonObject("ring"), "end_age_seconds");
            cracks = new Ground(effects.getAsJsonObject("cracks"), "duration_seconds");
            dustFrames = GsonHelper.getAsInt(effects.getAsJsonObject("impact_dust"), "frame_count");
            List<Debris> debrisList = new ArrayList<>();
            for (JsonElement element : effects.getAsJsonObject("debris").getAsJsonArray("instances")) {
                JsonObject instance = element.getAsJsonObject();
                List<Motion> samples = new ArrayList<>();
                for (JsonElement key : instance.getAsJsonArray("samples")) {
                    JsonObject sample = key.getAsJsonObject();
                    samples.add(new Motion(GsonHelper.getAsDouble(sample, "age_seconds"),
                            vector(sample.getAsJsonArray("position_units")),
                            vector(sample.getAsJsonArray("rotation_degrees"))));
                }
                debrisList.add(new Debris(vector(instance.getAsJsonArray("size_units")),
                        GsonHelper.getAsInt(instance, "palette_tile_index"),
                        GsonHelper.getAsDouble(instance, "lifetime_seconds"), List.copyOf(samples)));
            }
            debris = List.copyOf(debrisList);
            impactDust = readDust(effects.getAsJsonObject("impact_dust"));
            takeoffDust = readDust(effects.getAsJsonObject("takeoff_dust"));
            takeoffDuration = GsonHelper.getAsDouble(effects.getAsJsonObject("takeoff_dust"), "duration_seconds");
        }

        private static List<Dust> readDust(JsonObject object) {
            List<Dust> result = new ArrayList<>();
            for (JsonElement element : object.getAsJsonArray("instances")) {
                JsonObject instance = element.getAsJsonObject();
                List<DustPose> samples = new ArrayList<>();
                for (JsonElement key : instance.getAsJsonArray("samples")) {
                    JsonObject sample = key.getAsJsonObject();
                    samples.add(new DustPose(GsonHelper.getAsDouble(sample, "age_seconds"),
                            vector(sample.getAsJsonArray("position_units")), GsonHelper.getAsDouble(sample, "scale")));
                }
                result.add(new Dust(GsonHelper.getAsDouble(instance, "size_units"),
                        GsonHelper.getAsDouble(instance, "lifetime_seconds"),
                        GsonHelper.getAsInt(instance, "early_sprite_frame"),
                        GsonHelper.getAsInt(instance, "late_sprite_frame"),
                        GsonHelper.getAsDouble(instance, "switch_age_seconds"), List.copyOf(samples)));
            }
            return List.copyOf(result);
        }
    }
}
