package com.traveler.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

public final class TravelerBrutalStrikeEffects {
    private static final ResourceLocation DEBRIS_DATA = ResourceLocation.fromNamespaceAndPath(
            TravelerMod.MOD_ID, "animations/brutal_debris_instances.json");
    private static final RenderType SLASH = TravelerSummonEffects.spellLayer(effect("brutal_slash.png"));
    private static final RenderType DEBRIS = TravelerSummonEffects.spellLayer(effect("brutal_debris.png"));
    private static final RenderType SLOW = TravelerSummonEffects.spellLayer(effect("brutal_slow.png"));
    private static final float SLASH_LIFETIME_TICKS = 3.6F;
    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static final Map<Integer, SlowState> SLOW_STATES = new HashMap<>();
    private static List<Debris> debrisInstances = List.of();
    private static float impactLifetimeTicks = 5.6F;
    private static ClientLevel currentLevel;

    private TravelerBrutalStrikeEffects() {
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerBrutalStrikeEffects::reloadResources);
    }

    private static void reloadResources(ResourceManager resources) {
        List<Debris> instances = new ArrayList<>();
        try (Reader reader = resources.openAsReader(DEBRIS_DATA)) {
            for (JsonElement element : GsonHelper.parse(reader).getAsJsonArray("instances")) {
                JsonObject instance = element.getAsJsonObject();
                instances.add(new Debris(vector(instance.getAsJsonArray("start_offset_blocks")),
                        vector(instance.getAsJsonArray("velocity_blocks_per_second")),
                        GsonHelper.getAsFloat(instance, "gravity_blocks_per_second_squared"),
                        GsonHelper.getAsFloat(instance, "size_blocks"),
                        GsonHelper.getAsFloat(instance, "lifetime_seconds"),
                        GsonHelper.getAsFloat(instance, "rotation_degrees")));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler brutal strike debris", exception);
        }
        debrisInstances = List.copyOf(instances);
        impactLifetimeTicks = Math.max(SLASH_LIFETIME_TICKS,
                (float) instances.stream().mapToDouble(instance -> instance.lifetimeSeconds() * 20.0F).max().orElse(0.0));
    }

    public static void receiveImpact(TravelerNetwork.BrutalImpact payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        float initialAge = (float) Math.max(0L, level.getGameTime() - payload.gameTime());
        if (initialAge < impactLifetimeTicks) {
            IMPACTS.add(new Impact(payload.center(), payload.yaw(), payload.mirrored(), level.getGameTime(), initialAge));
        }
    }

    public static void receiveSlow(TravelerNetwork.BrutalSlowState payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        SlowState previous = SLOW_STATES.get(payload.entityId());
        if (payload.remainingTicks() <= 0) {
            if (previous != null && previous.entityUuid.equals(payload.entityUuid())) {
                SLOW_STATES.remove(payload.entityId());
            }
            return;
        }
        Entity entity = level.getEntity(payload.entityId());
        if (entity != null && (!entity.getUUID().equals(payload.entityUuid()) || !entity.isAlive())) {
            return;
        }
        long startedAt = previous != null && previous.entityUuid.equals(payload.entityUuid())
                ? previous.startedAt : level.getGameTime();
        SLOW_STATES.put(payload.entityId(), new SlowState(payload.entityUuid(), startedAt,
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
            SLOW_STATES.clear();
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
        if (IMPACTS.isEmpty() && SLOW_STATES.isEmpty()) {
            return;
        }
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (Impact impact : IMPACTS) {
            float age = impact.age(level.getGameTime(), partialTick);
            Vec3 center = impact.center();
            if (age >= 0.0F && age < impactLifetimeTicks && event.getFrustum().isVisible(new AABB(
                    center.x - 2.0, center.y - 1.1, center.z - 2.0,
                    center.x + 2.0, center.y + 2.9, center.z + 2.0))) {
                renderImpact(event, poseStack, buffers, impact, age);
            }
        }
        for (Map.Entry<Integer, SlowState> entry : SLOW_STATES.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            SlowState state = entry.getValue();
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isInvisible()
                    || !living.getUUID().equals(state.entityUuid)
                    || level.getGameTime() + partialTick >= state.expiresAt) {
                continue;
            }
            Vec3 feet = living.getPosition(partialTick);
            if (event.getFrustum().isVisible(new AABB(feet.x - 0.5, feet.y, feet.z - 0.5,
                    feet.x + 0.5, feet.y + 0.05, feet.z + 0.5))) {
                renderSlow(poseStack, buffers, feet,
                        (int) ((level.getGameTime() - state.startedAt + partialTick) / 3.0F) % 4);
            }
        }
        buffers.endBatch(SLASH);
        buffers.endBatch(DEBRIS);
        buffers.endBatch(SLOW);
        poseStack.popPose();
    }

    private static void renderImpact(RenderLevelStageEvent event, PoseStack poseStack,
            MultiBufferSource buffers, Impact impact, float ageTicks) {
        if (ageTicks < SLASH_LIFETIME_TICKS) {
            poseStack.pushPose();
            poseStack.translate(impact.center().x, impact.center().y + 0.9, impact.center().z);
            poseStack.mulPose(Axis.YP.rotationDegrees(-impact.yaw()));
            quad(poseStack, buffers, SLASH, Math.min(5, (int) (ageTicks / 0.6F)), 6, 4.0F, impact.mirrored());
            poseStack.popPose();
        }
        float seconds = ageTicks / 20.0F;
        for (Debris debris : debrisInstances) {
            if (seconds >= debris.lifetimeSeconds()) {
                continue;
            }
            Vec3 local = debris.offset().add(debris.velocity().scale(seconds))
                    .add(0.0, 0.5 * debris.gravity() * seconds * seconds, 0.0);
            // Bounding the full diagonal keeps every camera-facing sprite corner inside the two-block sphere.
            double limit = 2.0 - debris.size() * Math.sqrt(0.5);
            double radius = local.length();
            if (radius > limit) {
                local = local.scale(limit / radius);
            }
            float side = impact.mirrored() ? -1.0F : 1.0F;
            Vec3 offset = new Vec3(local.x * side, local.y, -local.z).yRot(-impact.yaw() * Mth.DEG_TO_RAD);
            Vec3 position = impact.center().add(offset);
            poseStack.pushPose();
            poseStack.translate(position.x, position.y, position.z);
            poseStack.mulPose(event.getCamera().rotation());
            poseStack.mulPose(Axis.ZP.rotationDegrees(debris.rotation() * side));
            quad(poseStack, buffers, DEBRIS, Math.min(3, (int) (seconds / debris.lifetimeSeconds() * 4.0F)),
                    4, debris.size(), impact.mirrored());
            poseStack.popPose();
        }
    }

    private static void renderSlow(PoseStack poseStack, MultiBufferSource buffers, Vec3 feet, int frame) {
        poseStack.pushPose();
        poseStack.translate(feet.x, feet.y + 0.025, feet.z);
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        quad(poseStack, buffers, SLOW, frame, 4, 1.0F, false);
        poseStack.popPose();
    }

    private static void quad(PoseStack poseStack, MultiBufferSource buffers, RenderType renderType,
            int frame, int frameCount, float size, boolean mirrored) {
        VertexConsumer vertices = buffers.getBuffer(renderType);
        PoseStack.Pose pose = poseStack.last();
        float half = size * 0.5F;
        float u0 = (frame + (mirrored ? 1 : 0)) / (float) frameCount;
        float u1 = (frame + (mirrored ? 0 : 1)) / (float) frameCount;
        vertex(vertices, pose, -half, half, u0, 0.0F);
        vertex(vertices, pose, -half, -half, u0, 1.0F);
        vertex(vertices, pose, half, -half, u1, 1.0F);
        vertex(vertices, pose, half, half, u1, 0.0F);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float u, float v) {
        vertices.addVertex(pose, x, y, 0.0F).setColor(1.0F, 1.0F, 1.0F, 1.0F).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 0.0F, 1.0F);
    }

    private static void removeExpired(ClientLevel level) {
        long gameTime = level.getGameTime();
        IMPACTS.removeIf(impact -> impact.age(gameTime, 0.0F) >= impactLifetimeTicks);
        SLOW_STATES.entrySet().removeIf(entry -> {
            SlowState state = entry.getValue();
            if (gameTime >= state.expiresAt) {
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
            SLOW_STATES.clear();
            currentLevel = level;
        }
        return level;
    }

    private static Vec3 vector(JsonArray array) {
        return new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }

    private record Impact(Vec3 center, float yaw, boolean mirrored, long startedAt, float initialAge) {
        float age(long gameTime, float partialTick) {
            return gameTime - startedAt + initialAge + partialTick;
        }
    }

    private record Debris(Vec3 offset, Vec3 velocity, float gravity, float size, float lifetimeSeconds, float rotation) {
    }

    private static final class SlowState {
        private final UUID entityUuid;
        private final long startedAt;
        private final long expiresAt;
        private boolean bound;

        private SlowState(UUID entityUuid, long startedAt, long expiresAt, boolean bound) {
            this.entityUuid = entityUuid;
            this.startedAt = startedAt;
            this.expiresAt = expiresAt;
            this.bound = bound;
        }
    }
}
