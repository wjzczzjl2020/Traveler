package com.traveler.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
import com.traveler.entity.TravelerEntity;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class TravelerGrandmasterEffects {
    private static final ResourceLocation DATA = ResourceLocation.fromNamespaceAndPath(
            TravelerMod.MOD_ID, "animations/grandmaster_effects.json");
    private static final RenderType MOTE = TravelerSummonEffects.spellLayer(effect("grandmaster_mote_mask.png"));
    private static final RenderType TRAIL = TravelerSummonEffects.spellLayer(effect("grandmaster_trail.png"));
    private static final RenderType FLASH = TravelerSummonEffects.spellLayer(effect("grandmaster_cdr_flash.png"));
    private static final Map<UUID, WeaponPose> WEAPONS = new HashMap<>();
    private static final Map<UUID, BuffState> BUFFS = new HashMap<>();
    private static final Map<UUID, Attack> ATTACKS = new HashMap<>();
    private static final List<Burst> BURSTS = new ArrayList<>();
    private static List<Particle> burstParticles = List.of();
    private static List<Particle> motes = List.of();
    private static ClientLevel currentLevel;

    private TravelerGrandmasterEffects() {
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerGrandmasterEffects::reloadResources);
    }

    private static void reloadResources(ResourceManager resources) {
        List<Particle> burst = new ArrayList<>();
        List<Particle> weaponMotes = new ArrayList<>();
        try (Reader reader = resources.openAsReader(DATA)) {
            JsonObject data = GsonHelper.parse(reader);
            for (JsonElement element : data.getAsJsonObject("burst").getAsJsonArray("instances")) {
                JsonObject particle = element.getAsJsonObject();
                burst.add(readParticle(particle, "position", vector(particle.getAsJsonArray("velocity")), 0.0F));
            }
            for (JsonElement element : data.getAsJsonObject("motes").getAsJsonArray("bursts")) {
                JsonObject particle = element.getAsJsonObject();
                weaponMotes.add(readParticle(particle, "offset", Vec3.ZERO,
                        GsonHelper.getAsFloat(particle, "time_seconds") * 20.0F));
            }
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler grandmaster effects", exception);
        }
        burstParticles = List.copyOf(burst);
        motes = List.copyOf(weaponMotes);
    }

    private static Particle readParticle(JsonObject particle, String offsetKey, Vec3 velocity, float startTick) {
        return new Particle(vector(particle.getAsJsonArray(offsetKey)), velocity,
                GsonHelper.getAsFloat(particle, "lifetime_seconds") * 20.0F,
                GsonHelper.getAsFloat(particle, "size_units") / 16.0F,
                Integer.parseInt(GsonHelper.getAsString(particle, "color_hex").substring(1), 16),
                GsonHelper.getAsInt(particle, "alpha") / 255.0F, startTick);
    }

    public static void receiveAttack(TravelerNetwork.GrandmasterAttack payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        Entity entity = level.getEntity(payload.casterId());
        if (!(entity instanceof TravelerEntity traveler) || !traveler.getUUID().equals(payload.casterUuid())
                || !traveler.isAlive() || !traveler.isGrandmasterActive()) {
            return;
        }
        float age = Math.max(0L, level.getGameTime() - payload.gameTime());
        Attack previous = ATTACKS.get(payload.casterUuid());
        if (age < 3.2F && (previous == null || previous.serverTime() != payload.gameTime())) {
            ATTACKS.put(payload.casterUuid(), new Attack(payload.casterId(), payload.gameTime(),
                    level.getGameTime() - age, payload.cooldownReduced()));
        }
    }

    static void captureWeapon(TravelerEntity entity, Matrix4f matrix, float partialTick) {
        ClientLevel level = synchronizeLevel();
        if (level == null || !entity.isAlive() || entity.isInvisible() || !entity.isGrandmasterActive()) {
            return;
        }
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 grip = position(matrix, 0.25F, 0.25F, 0.5F).add(camera);
        Vec3 root = position(matrix, 0.42F, 0.42F, 0.5F).add(camera);
        Vec3 tip = position(matrix, 0.94F, 0.94F, 0.5F).add(camera);
        Vector3f normal = matrix.transformDirection(new Vector3f(0.0F, 0.0F, 1.0F)).normalize();
        Vec3 axis = tip.subtract(root).normalize();
        Vec3 face = new Vec3(normal.x(), normal.y(), normal.z());
        Vec3 side = axis.cross(face).normalize();
        WeaponPose previous = WEAPONS.get(entity.getUUID());
        double now = level.getGameTime() + partialTick;
        Vec3 motion = previous != null && now - previous.sampleTime() > 0.0001
                && now - previous.sampleTime() < 2.0 ? tip.subtract(previous.tip()) : Vec3.ZERO;
        if (motion.lengthSqr() < 0.000001) {
            motion = previous != null && now - previous.sampleTime() < 0.01 ? previous.motion() : side;
        }
        WEAPONS.put(entity.getUUID(), new WeaponPose(entity.getId(), grip, root, tip, axis, face, side, motion, now));
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        long now = level.getGameTime();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TravelerEntity traveler) || !traveler.isAlive() || !traveler.isGrandmasterActive()) {
                continue;
            }
            float age = traveler.getGrandmasterBuffAnimationTick(0.0F);
            BuffState previous = BUFFS.get(traveler.getUUID());
            if ((previous == null || age + 2.0F < previous.lastAge()) && age >= 0.0F && age < 2.0F) {
                BURSTS.add(new Burst(traveler.getUUID(), traveler.position(), traveler.getGrandmasterYaw(), now - age));
            }
            BUFFS.put(traveler.getUUID(), new BuffState(traveler.getId(), age));
        }
        BUFFS.entrySet().removeIf(entry -> !active(level, entry.getValue().entityId(), entry.getKey()));
        WEAPONS.entrySet().removeIf(entry -> !active(level, entry.getValue().entityId(), entry.getKey())
                || now - entry.getValue().sampleTime() > 2.0);
        ATTACKS.entrySet().removeIf(entry -> !active(level, entry.getValue().entityId(), entry.getKey())
                || now - entry.getValue().startedAt() >= 3.2);
        BURSTS.removeIf(burst -> now - burst.startedAt() >= 11.0 || !BUFFS.containsKey(burst.entityUuid()));
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            clear();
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
        double now = level.getGameTime() + event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        Quaternionf rotation = event.getCamera().rotation();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        ParticleStatus particleSetting = Minecraft.getInstance().options.particles().get();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        if (particleSetting != ParticleStatus.MINIMAL) {
            for (Burst burst : BURSTS) {
                float age = (float) (now - burst.startedAt());
                for (int index = 0; index < burstParticles.size(); index++) {
                    if (particleSetting == ParticleStatus.DECREASED && index % 2 != 0) {
                        continue;
                    }
                    Particle particle = burstParticles.get(index);
                    if (age >= 0.0F && age < particle.lifetimeTicks()) {
                        Vec3 offset = particle.offset().add(particle.velocity().scale(age / 20.0));
                        Vec3 point = burst.position().add(toWorld(offset, burst.yaw()).scale(1.0 / 16.0));
                        billboard(poseStack, buffers, rotation, point, MOTE, 0, 1,
                                particle.size() * 0.5F, particle.size(),
                                particle.color(), particle.alpha() * (1.0F - age / particle.lifetimeTicks()),
                                0.375F, 0.25F, 0.625F, 0.75F);
                    }
                }
            }
        }
        for (Map.Entry<UUID, WeaponPose> entry : WEAPONS.entrySet()) {
            WeaponPose weapon = entry.getValue();
            if (now - weapon.sampleTime() > 1.0 || !active(level, weapon.entityId(), entry.getKey())) {
                continue;
            }
            TravelerEntity traveler = (TravelerEntity) level.getEntity(weapon.entityId());
            if (traveler.isInvisible() || TravelerRenderer.isMenuPreview(traveler) || traveler.getMainHandItem().isEmpty()) {
                continue;
            }
            float buffAge = traveler.getGrandmasterBuffAnimationTick(event.getPartialTick().getGameTimeDeltaPartialTick(true));
            if (particleSetting != ParticleStatus.MINIMAL) {
                for (Particle particle : motes) {
                    float age = buffAge - particle.startTick();
                    if (age >= 0.0F && age < particle.lifetimeTicks()) {
                        Vec3 point = weapon.offset(particle.offset());
                        billboard(poseStack, buffers, rotation, point, MOTE, 0, 1,
                                particle.size() * 0.5F, particle.size(),
                                particle.color(), particle.alpha() * (1.0F - age / particle.lifetimeTicks()),
                                0.375F, 0.25F, 0.625F, 0.75F);
                    }
                }
            }
            Attack attack = ATTACKS.get(entry.getKey());
            if (attack == null) {
                continue;
            }
            float age = (float) (now - attack.startedAt());
            if (age >= 0.0F && age < 2.4F) {
                Vec3 across = weapon.motion().subtract(weapon.axis().scale(weapon.motion().dot(weapon.axis()))).normalize();
                if (across.lengthSqr() < 0.000001) {
                    across = weapon.side();
                }
                quad(poseStack, buffers, weapon.root().lerp(weapon.tip(), 0.45), across.scale(0.35),
                        weapon.axis().scale(0.3), TRAIL, (int) (age / 0.4F), 6, 0xFFFFFF, 1.0F,
                        0.0F, 0.0F, 1.0F, 1.0F);
            }
            if (attack.cooldownReduced() && age >= 0.0F && age < 3.2F) {
                billboard(poseStack, buffers, rotation, weapon.offset(new Vec3(2.0, 2.6, 1.0)), FLASH,
                        (int) (age / 0.4F), 8, 0.28F, 0.28F, 0xFFFFFF, 1.0F,
                        11.0F / 32.0F, 12.0F / 32.0F, 20.0F / 32.0F, 21.0F / 32.0F);
            }
        }
        buffers.endBatch(MOTE);
        buffers.endBatch(TRAIL);
        buffers.endBatch(FLASH);
        poseStack.popPose();
    }

    private static void billboard(PoseStack poseStack, MultiBufferSource buffers, Quaternionf rotation, Vec3 point,
            RenderType type, int frame, int frames, float width, float height, int color, float alpha,
            float u0, float v0, float u1, float v1) {
        Vector3f right = new Vector3f(1.0F, 0.0F, 0.0F).rotate(rotation);
        Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F).rotate(rotation);
        quad(poseStack, buffers, point, new Vec3(right.x(), right.y(), right.z()).scale(width * 0.5),
                new Vec3(up.x(), up.y(), up.z()).scale(height * 0.5), type, frame, frames, color, alpha,
                u0, v0, u1, v1);
    }

    private static void quad(PoseStack poseStack, MultiBufferSource buffers, Vec3 center, Vec3 right, Vec3 up,
            RenderType type, int frame, int frames, int color, float alpha, float cropU0, float v0, float cropU1, float v1) {
        VertexConsumer vertices = buffers.getBuffer(type);
        float u0 = (frame + cropU0) / frames;
        float u1 = (frame + cropU1) / frames;
        PoseStack.Pose pose = poseStack.last();
        Vec3 normal = right.cross(up).normalize();
        vertex(vertices, pose, center.subtract(right).add(up), normal, u0, v0, color, alpha);
        vertex(vertices, pose, center.subtract(right).subtract(up), normal, u0, v1, color, alpha);
        vertex(vertices, pose, center.add(right).subtract(up), normal, u1, v1, color, alpha);
        vertex(vertices, pose, center.add(right).add(up), normal, u1, v0, color, alpha);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, Vec3 normal,
            float u, float v, int color, float alpha) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor((color >> 16 & 255) / 255.0F, (color >> 8 & 255) / 255.0F,
                        (color & 255) / 255.0F, alpha).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    private static boolean active(ClientLevel level, int id, UUID uuid) {
        Entity entity = level.getEntity(id);
        return entity instanceof TravelerEntity traveler && traveler.getUUID().equals(uuid)
                && traveler.isAlive() && !traveler.isRemoved() && traveler.isGrandmasterActive();
    }

    private static Vec3 position(Matrix4f matrix, float x, float y, float z) {
        Vector3f point = matrix.transformPosition(new Vector3f(x, y, z));
        return new Vec3(point.x(), point.y(), point.z());
    }

    private static Vec3 toWorld(Vec3 point, float yaw) {
        float angle = yaw * Mth.DEG_TO_RAD;
        return new Vec3(point.x * Mth.cos(angle) + point.z * Mth.sin(angle), point.y,
                point.x * Mth.sin(angle) - point.z * Mth.cos(angle));
    }

    private static Vec3 vector(JsonArray value) {
        return new Vec3(value.get(0).getAsDouble(), value.get(1).getAsDouble(), value.get(2).getAsDouble());
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }

    private static ClientLevel synchronizeLevel() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            clear();
            currentLevel = level;
        }
        return level;
    }

    private static void clear() {
        WEAPONS.clear();
        BUFFS.clear();
        ATTACKS.clear();
        BURSTS.clear();
    }

    private record Particle(Vec3 offset, Vec3 velocity, float lifetimeTicks, float size, int color, float alpha,
            float startTick) {
    }

    private record Burst(UUID entityUuid, Vec3 position, float yaw, double startedAt) {
    }

    private record BuffState(int entityId, float lastAge) {
    }

    private record Attack(int entityId, long serverTime, double startedAt, boolean cooldownReduced) {
    }

    private record WeaponPose(int entityId, Vec3 grip, Vec3 root, Vec3 tip, Vec3 axis, Vec3 normal, Vec3 side,
            Vec3 motion, double sampleTime) {
        Vec3 offset(Vec3 units) {
            return grip.add(side.scale(units.x / 16.0)).add(axis.scale(units.y / 16.0))
                    .add(normal.scale(units.z / 16.0));
        }
    }
}
