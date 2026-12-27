package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
import com.traveler.entity.TravelerFrost;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/** Client-only frost markers driven by the synced FrostState payload, never by local damage or stacks. */
public final class TravelerFrostMarks {
    private static final int WHITE = 0xE9FBFF;
    private static final int ICE = 0xA9F4F2;
    private static final int BLUE = 0x65CFE5;
    private static final Vec3 Y = new Vec3(0.0, 1.0, 0.0);
    private static final RenderType MOTE = RenderType.entityTranslucentEmissive(texture("frost_mote"));
    private static final RenderType RIME = RenderType.entityTranslucentEmissive(texture("frost_rime"));
    private static final RenderType SHARD = RenderType.entityTranslucentEmissive(texture("frost_shard"));
    private static final Map<Integer, Map<UUID, MarkState>> MARKS = new HashMap<>();
    private static ClientLevel currentLevel;

    private record MarkState(UUID entityUuid, int layers, long frozenUntil, long chillUntil, long echoUntil) {
    }

    private TravelerFrostMarks() {
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
                "textures/effect/frost/" + name + ".png");
    }

    public static void receiveState(TravelerNetwork.FrostState payload) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        currentLevel = level;
        Map<UUID, MarkState> marks = MARKS.computeIfAbsent(payload.entityId(), ignored -> new HashMap<>());
        if (payload.layers() <= 0 && payload.frozenTicks() <= 0 && payload.chillTicks() <= 0
                && payload.echoTicks() <= 0) {
            marks.remove(payload.casterUuid());
            if (marks.isEmpty()) {
                MARKS.remove(payload.entityId());
            }
            return;
        }
        Entity entity = level.getEntity(payload.entityId());
        if (entity != null && !entity.getUUID().equals(payload.entityUuid())) {
            return;
        }
        long now = level.getGameTime();
        long frozenUntil = payload.frozenTicks() > 0 ? now + payload.frozenTicks() : 0;
        long chillUntil = payload.chillTicks() > 0 ? now + payload.chillTicks() : 0;
        long echoUntil = payload.echoTicks() > 0 ? now + payload.echoTicks() : 0;
        marks.put(payload.casterUuid(), new MarkState(payload.entityUuid(), payload.layers(),
                frozenUntil, chillUntil, echoUntil));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            MARKS.clear();
            currentLevel = null;
            return;
        }
        currentLevel = level;
        long now = level.getGameTime();
        MARKS.entrySet().removeIf(entry -> {
            Entity entity = level.getEntity(entry.getKey());
            if (entity == null) {
                return false;
            }
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()) {
                return true;
            }
            entry.getValue().entrySet().removeIf(mark -> !mark.getValue().entityUuid().equals(living.getUUID())
                    || (mark.getValue().layers() <= 0 && mark.getValue().frozenUntil() <= now
                            && mark.getValue().chillUntil() <= now && mark.getValue().echoUntil() <= now));
            return entry.getValue().isEmpty();
        });
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            MARKS.clear();
            currentLevel = null;
        }
    }

    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || MARKS.isEmpty()) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        ClientLevel level = client.level;
        if (level == null) {
            return;
        }
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double now = (double) level.getGameTime() + partial;
        Vec3 cameraPos = event.getCamera().getPosition();
        Vec3 right = Vec3.directionFromRotation(0.0F, event.getCamera().getYRot()).cross(Y).normalize();
        Vec3 forward = Vec3.directionFromRotation(event.getCamera().getXRot(), event.getCamera().getYRot());
        Vec3 up = right.cross(forward).normalize();
        PoseStack.Pose pose = event.getPoseStack().last();
        MultiBufferSource.BufferSource buffers = client.renderBuffers().bufferSource();
        int low = client.options.particles().get() == ParticleStatus.MINIMAL ? 2
                : client.options.particles().get() == ParticleStatus.DECREASED ? 1 : 0;
        boolean drawn = false;
        for (Map.Entry<Integer, Map<UUID, MarkState>> entry : MARKS.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isRemoved()
                    || living.isInvisible()) {
                continue;
            }
            int layers = 0;
            boolean frozen = false;
            boolean echo = false;
            for (MarkState mark : entry.getValue().values()) {
                if (!mark.entityUuid().equals(living.getUUID())) {
                    continue;
                }
                if (mark.layers() > layers) {
                    layers = mark.layers();
                }
                if (mark.frozenUntil() > now) {
                    frozen = true;
                }
                if (mark.echoUntil() > now) {
                    echo = true;
                }
            }
            if (layers <= 0 && !frozen && !echo) {
                continue;
            }
            Vec3 center = living.getPosition(partial).subtract(cameraPos);
            drawn |= renderMarks(pose, buffers, living, center, right, up, layers, echo, now, low);
        }
        if (drawn) {
            buffers.endBatch(MOTE);
            buffers.endBatch(RIME);
            buffers.endBatch(SHARD);
        }
    }

    private static boolean renderMarks(PoseStack.Pose pose, MultiBufferSource.BufferSource buffers,
            LivingEntity living, Vec3 base, Vec3 right, Vec3 up, int layers, boolean echo, double now, int low) {
        float width = Math.max(0.4F, living.getBbWidth());
        float height = Math.max(0.8F, living.getBbHeight());
        int count = Math.min(TravelerFrost.MAX_LAYERS, layers);
        double radius = width * 0.5 + 0.24;
        for (int i = 0; i < count; i++) {
            double angle = now * 0.045 + i * (Math.PI * 2.0 / Math.max(3, count));
            double y = height * (0.58 + (i % 2) * 0.16);
            Vec3 point = base.add(Math.cos(angle) * radius, y, Math.sin(angle) * radius);
            int color = layers >= 4 ? (i % 2 == 0 ? WHITE : ICE) : (i % 2 == 0 ? BLUE : ICE);
            float size = low == 2 ? 0.11F : 0.13F;
            sprite(pose, buffers.getBuffer(MOTE), point, right, up, size, size, color, 0.9F);
        }
        if (layers >= TravelerFrost.DEEP_CHILL_LAYERS && layers < TravelerFrost.MAX_LAYERS) {
            float pulse = 0.42F + 0.10F * Mth.sin((float) (now * 0.25));
            Vec3 crack = base.add(0.0, height * 0.48, 0.0);
            sprite(pose, buffers.getBuffer(RIME), crack, right, up, width * 0.82F, height * 0.42F, ICE, pulse);
            if (low == 0) {
                Vec3 side = right.scale(width * 0.55F);
                sprite(pose, buffers.getBuffer(RIME), crack.add(side).add(0.0, height * 0.18, 0.0),
                        right, up, width * 0.34F, height * 0.22F, WHITE, 0.32F);
                sprite(pose, buffers.getBuffer(RIME), crack.subtract(side).subtract(0.0, height * 0.14, 0.0),
                        right, up, width * 0.30F, height * 0.20F, WHITE, 0.30F);
            }
        }
        if (layers >= TravelerFrost.MAX_LAYERS) {
            double ringRadius = width * 0.5 + 0.30;
            for (int i = 0; i < TravelerFrost.MAX_LAYERS; i++) {
                double angle = i * (Math.PI * 2.0 / TravelerFrost.MAX_LAYERS) + now * 0.02;
                Vec3 point = base.add(Math.cos(angle) * ringRadius, height * 0.62, Math.sin(angle) * ringRadius);
                sprite(pose, buffers.getBuffer(SHARD), point, right, up, 0.14F, 0.20F,
                        i % 2 == 0 ? WHITE : ICE, 0.95F);
            }
        }
        if (echo) {
            double bob = 0.10 * Math.sin(now * 0.16);
            Vec3 crystal = base.add(width * 0.5 + 0.28, height * 0.72 + bob, 0.0);
            sprite(pose, buffers.getBuffer(SHARD), crystal, right, up, 0.18F, 0.28F, WHITE, 0.95F);
            sprite(pose, buffers.getBuffer(MOTE), crystal, right, up, 0.30F, 0.30F, ICE, 0.45F);
            if (low == 0) {
                for (int i = 0; i < 3; i++) {
                    double angle = now * 0.10 + i * 2.09;
                    Vec3 orbit = crystal.add(Math.cos(angle) * 0.22, 0.08 * Math.sin(angle * 1.7), Math.sin(angle) * 0.22);
                    sprite(pose, buffers.getBuffer(MOTE), orbit, right, up, 0.09F, 0.09F, ICE, 0.7F);
                }
            }
        }
        return true;
    }

    private static void sprite(PoseStack.Pose pose, VertexConsumer vertices, Vec3 center, Vec3 right, Vec3 up,
            float width, float height, int rgb, float alpha) {
        if (alpha <= 0.0F || width <= 0.0F || height <= 0.0F) {
            return;
        }
        Vec3 x = right.scale(width);
        Vec3 y = up.scale(height);
        quad(pose, vertices, center.subtract(x.add(y).scale(0.5)), x, y, rgb, alpha);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vertices, Vec3 start, Vec3 x, Vec3 y,
            int rgb, float alpha) {
        if (alpha < 0.005F) {
            return;
        }
        int color = (Math.round(Mth.clamp(alpha, 0.0F, 1.0F) * 255.0F) << 24) | rgb;
        vertex(vertices, pose, start, 0.0F, 1.0F, color);
        vertex(vertices, pose, start.add(x), 1.0F, 1.0F, color);
        vertex(vertices, pose, start.add(x).add(y), 1.0F, 0.0F, color);
        vertex(vertices, pose, start.add(y), 0.0F, 0.0F, color);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, float u, float v,
            int color) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 1.0F, 0.0F);
    }
}
