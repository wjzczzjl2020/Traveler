package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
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
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Quaternionf;

public final class TravelerArmorBreakEffects {
    private static final RenderType SPARKS = TravelerSummonEffects.spellLayer(effect("armor_break_sparks.png"));
    private static final RenderType FRACTURE = TravelerSummonEffects.spellLayer(effect("armor_break_fracture.png"));
    private static final RenderType MARK = TravelerSummonEffects.spellLayer(effect("armor_break_mark.png"));
    private static final float IMPACT_LIFETIME_TICKS = 16.0F;
    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static final Map<Integer, MarkState> MARKS = new HashMap<>();
    private static ClientLevel currentLevel;

    private TravelerArmorBreakEffects() {
    }

    public static void receiveImpact(TravelerNetwork.ArmorBreakImpact payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        float initialAge = (float) Math.max(0L, level.getGameTime() - payload.gameTime());
        if (initialAge < IMPACT_LIFETIME_TICKS) {
            IMPACTS.add(new Impact(payload.position(), level.getGameTime(), initialAge));
        }
    }

    public static void receiveState(TravelerNetwork.ArmorBreakState payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        MarkState previous = MARKS.get(payload.entityId());
        if (payload.remainingTicks() <= 0) {
            if (previous != null && previous.entityUuid.equals(payload.entityUuid())) {
                MARKS.remove(payload.entityId());
            }
            return;
        }
        Entity entity = level.getEntity(payload.entityId());
        if (entity != null && (!entity.getUUID().equals(payload.entityUuid()) || !entity.isAlive())) {
            return;
        }
        long startedAt = previous != null && previous.entityUuid.equals(payload.entityUuid())
                ? previous.startedAt : level.getGameTime();
        MARKS.put(payload.entityId(), new MarkState(payload.entityUuid(), startedAt,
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
            MARKS.clear();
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
        if (IMPACTS.isEmpty() && MARKS.isEmpty()) {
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
            if (age < 0.0F || age >= IMPACT_LIFETIME_TICKS) {
                continue;
            }
            if (age < 4.0F) {
                renderSprite(poseStack, buffers, event.getCamera().rotation(), impact.position(), SPARKS,
                        Math.min(7, (int) (age / 0.4F)), 0.5F, 1.0F);
            }
            float fractureAge = age - 0.8F;
            if (fractureAge >= 0.0F && fractureAge < 6.4F) {
                renderSprite(poseStack, buffers, event.getCamera().rotation(), impact.position(), FRACTURE,
                        Math.min(7, (int) (fractureAge / 0.8F)), 0.6F, 1.0F);
            }
        }
        for (Map.Entry<Integer, MarkState> entry : MARKS.entrySet()) {
            Entity entity = level.getEntity(entry.getKey());
            MarkState state = entry.getValue();
            if (!(entity instanceof LivingEntity living) || !living.isAlive() || living.isInvisible()
                    || !living.getUUID().equals(state.entityUuid)
                    || level.getGameTime() + partialTick >= state.expiresAt) {
                continue;
            }
            float age = level.getGameTime() - state.startedAt + partialTick;
            float pulse = age % 36.0F;
            if (pulse < 16.0F) {
                Vec3 position = living.getPosition(partialTick).add(0.0, living.getBbHeight() * 0.67, 0.0);
                renderSprite(poseStack, buffers, event.getCamera().rotation(), position, MARK,
                        Math.min(7, (int) (pulse / 2.0F)), 0.4F, 1.0F);
            }
        }
        buffers.endBatch(SPARKS);
        buffers.endBatch(FRACTURE);
        buffers.endBatch(MARK);
        poseStack.popPose();
    }

    private static void renderSprite(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            Vec3 position, RenderType renderType, int frame, float size, float opacity) {
        poseStack.pushPose();
        poseStack.translate(position.x, position.y, position.z);
        poseStack.mulPose(camera);
        VertexConsumer vertices = buffers.getBuffer(renderType);
        PoseStack.Pose pose = poseStack.last();
        float half = size * 0.5F;
        float u0 = frame / 8.0F;
        float u1 = (frame + 1) / 8.0F;
        vertex(vertices, pose, -half, half, u0, 0.0F, opacity);
        vertex(vertices, pose, -half, -half, u0, 1.0F, opacity);
        vertex(vertices, pose, half, -half, u1, 1.0F, opacity);
        vertex(vertices, pose, half, half, u1, 0.0F, opacity);
        poseStack.popPose();
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float u, float v,
            float opacity) {
        vertices.addVertex(pose, x, y, 0.0F).setColor(1.0F, 1.0F, 1.0F, opacity).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose, 0.0F, 0.0F, 1.0F);
    }

    private static void removeExpired(ClientLevel level) {
        long gameTime = level.getGameTime();
        IMPACTS.removeIf(impact -> impact.age(gameTime, 0.0F) >= IMPACT_LIFETIME_TICKS);
        MARKS.entrySet().removeIf(entry -> {
            MarkState state = entry.getValue();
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
            MARKS.clear();
            currentLevel = level;
        }
        return level;
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }

    private record Impact(Vec3 position, long startedAt, float initialAge) {
        float age(long gameTime, float partialTick) {
            return gameTime - startedAt + initialAge + partialTick;
        }
    }

    private static final class MarkState {
        private final UUID entityUuid;
        private final long startedAt;
        private final long expiresAt;
        private boolean bound;

        private MarkState(UUID entityUuid, long startedAt, long expiresAt, boolean bound) {
            this.entityUuid = entityUuid;
            this.startedAt = startedAt;
            this.expiresAt = expiresAt;
            this.bound = bound;
        }
    }
}
