package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
import com.traveler.entity.TravelerCombat;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.BerserkerAbility;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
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
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

public final class TravelerBerserkerEffects {
    private static final float EFFECT_SCALE = 1.5F;
    private static final float VISUAL_SCALE = 1.8F * EFFECT_SCALE;
    private static final RenderType DANCE = effect("dance_slash.png");
    private static final RenderType FINISHER = effect("dance_finisher.png");
    private static final RenderType CROSS = effect("cross_slash.png");
    private static final RenderType STOP = effect("charge_stop_slash.png");
    private static final RenderType RIBBON = effect("slash_ribbon_strip.png");
    private static final RenderType RING = effect("warcry_ring.png");
    private static final RenderType DUST = effect("charge_dust.png");
    private static final RenderType STREAK = effect("charge_streak.png");
    private static final RenderType SPARK = effect("hit_spark.png");
    private static final RenderType TAUNT = effect("taunt_mark.png");
    private static final RenderType HEAVY = effect("heavy_slash.png");
    private static final RenderType PULSE = effect("ragnarok_pulse.png");
    private static final RenderType WISP = effect("ragnarok_wisp.png");
    private static final RenderType RENEW = effect("ragnarok_renew.png");
    private static final RenderType HEAL = effect("heal_mote.png");
    private static final List<RenderType> TYPES = List.of(CROSS, STOP, RIBBON, RING, DUST, STREAK, SPARK, TAUNT,
            HEAVY, PULSE, WISP, RENEW, HEAL, DANCE, FINISHER);
    private static final EquipmentSlot[] EQUIPMENT = {EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Map<WeaponKey, Trail> TRAILS = new HashMap<>();
    private static final List<Feedback> FEEDBACK = new ArrayList<>();
    private static final Map<UUID, Long> LATEST_CASTS = new LinkedHashMap<>();
    private static final Map<UUID, Long> FINISHED_CASTS = new LinkedHashMap<>();
    private static final Map<UUID, CastSnapshot> CASTS = new LinkedHashMap<>();
    private static final Map<UUID, Feedback> DANCE_HEALING = new LinkedHashMap<>();
    private static final Map<TravelerNetwork.BerserkerFeedback, Long> SEEN = new LinkedHashMap<>();
    private static ClientLevel currentLevel;

    private TravelerBerserkerEffects() {
    }

    static void captureWeapon(TravelerEntity caster, HumanoidArm arm, Matrix4f matrix, float partialTick) {
        ClientLevel level = synchronizeLevel();
        if (level == null || !caster.isAlive() || caster.isInvisible()) return;
        observeCast(caster);
        CastSnapshot snapshot = CASTS.get(caster.getUUID());
        if (snapshot == null || snapshot.invalid) return;
        int segment = slashSegment(caster, arm, partialTick);
        WeaponKey key = new WeaponKey(caster.getUUID(), arm);
        if (segment < 0) {
            TRAILS.remove(key);
            return;
        }
        double now = level.getGameTime() + partialTick;
        Trail trail = TRAILS.get(key);
        if (trail == null || trail.start != caster.getBerserkerSkillStart() || trail.segment != segment) {
            trail = new Trail(caster.getId(), caster.getBerserkerSkillStart(), segment);
            TRAILS.put(key, trail);
        }
        List<WeaponSample> samples = trail.samples;
        if (!samples.isEmpty() && now - samples.getLast().time < 0.15) return;
        Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 root = position(matrix, 0.38F, 0.38F).add(camera);
        Vec3 tip = position(matrix, 0.94F, 0.94F).add(camera);
        // Alternate render passes (for example shader shadow/preview passes) can use a different
        // camera or pose matrix; never let those samples pollute the world-space slash trail.
        Vec3 feet = caster.getPosition(partialTick);
        if (root.distanceToSqr(feet) > 36.0 || tip.distanceToSqr(feet) > 36.0) return;
        Vec3 middle = root.lerp(tip, 0.5);
        Vec3 half = tip.subtract(root).scale((segment == 3 ? 1.24 : 1.0) * EFFECT_SCALE);
        samples.add(new WeaponSample(middle.subtract(half), middle.add(half), now));
        double lifetime = segment >= 3 ? 0.9 : 1.8;
        samples.removeIf(sample -> now - sample.time > lifetime);
        if (samples.size() > 12) samples.removeFirst();
    }

    private static int slashSegment(TravelerEntity caster, HumanoidArm arm, float partialTick) {
        float tick = caster.getBerserkerSkillAnimationTick(partialTick);
        HumanoidArm first = caster.getBerserkerSkillWeaponArm();
        if (caster.getBerserkerSkillId() == BerserkerAbility.CROSS_CUT.ordinal() + 1) {
            if (tick >= 3.5F && tick < 7.5F && arm == first) return 0;
            HumanoidArm second = caster.isBerserkerSkillDualWield() ? first.getOpposite() : first;
            if (tick >= 9.5F && tick < 13.5F && arm == second) return 1;
        } else if (caster.getBerserkerSkillId() == BerserkerAbility.BLOOD_HEAVY.ordinal() + 1
                && tick >= 5.5F && tick < 10.0F && arm == first) {
            return 3;
        } else if (caster.getBerserkerSkillId() == BerserkerAbility.CHARGE.ordinal() + 1
                && caster.getBerserkerSkillPhase() == 2 && tick >= 2.0F && tick < 6.5F && arm == first) {
            return 2;
        } else if (caster.getBerserkerSkillId() == BerserkerAbility.BLOOD_DANCE.ordinal() + 1
                && !com.traveler.entity.TravelerMounts.isRiding(caster)) {
            for (int index = 0; index < 6; index++) {
                float contact = 4.0F + index * 5.0F;
                HumanoidArm hand = caster.isBerserkerSkillDualWield() && index % 2 == 1
                        ? first.getOpposite() : first;
                if (tick >= contact - 1.5F && tick < contact + 1.5F && arm == hand) return 4 + index;
            }
            if (tick >= 32.5F && tick < 36.0F
                    && (arm == first || caster.isBerserkerSkillDualWield())) return 10;
        }
        return -1;
    }

    public static void receiveFeedback(TravelerNetwork.BerserkerFeedback payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null || level.getGameTime() < payload.gameTime()
                || level.getGameTime() - payload.gameTime() >= feedbackLifetime(payload)
                || payload.castStart() < 0L || SEEN.containsKey(payload)) return;
        TravelerEntity caster = livingCaster(level, payload.casterId(), payload.casterUuid());
        if (caster == null) return;
        observeCast(caster);
        if (payload.castStart() < LATEST_CASTS.getOrDefault(payload.casterUuid(), -1L)
                || FINISHED_CASTS.getOrDefault(payload.casterUuid(), -1L) >= payload.castStart()
                || payload.finished() && !(payload.totalHealing() > 0.0F)) return;
        Feedback entry = new Feedback(payload, caster);
        if (feedbackCaster(level, entry) == null) return;
        SEEN.put(payload, payload.gameTime());
        trim(SEEN, 512);
        if (payload.finished()) {
            FINISHED_CASTS.put(payload.casterUuid(), payload.castStart());
            trim(FINISHED_CASTS, 128);
            DANCE_HEALING.remove(payload.casterUuid());
            FEEDBACK.removeIf(previous -> previous.payload.finished()
                    && previous.payload.casterUuid().equals(payload.casterUuid()));
        } else if (entry.cast.skill == BerserkerAbility.BLOOD_DANCE.ordinal() + 1
                && payload.healing() > 0.0F) {
            Feedback healing = DANCE_HEALING.get(payload.casterUuid());
            if (healing == null || healing.payload.castStart() != payload.castStart()
                    || level.getGameTime() - healing.payload.gameTime() >= 7L) {
                DANCE_HEALING.put(payload.casterUuid(), entry);
                trim(DANCE_HEALING, 128);
            } else {
                healing.healingOrigin = healing.healingOrigin.lerp(payload.point(), 0.5);
            }
        }
        if (FEEDBACK.size() >= 128) FEEDBACK.removeFirst();
        FEEDBACK.add(entry);
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = synchronizeLevel();
        if (level == null) return;
        long now = level.getGameTime();
        for (Entity entity : level.entitiesForRendering()) {
            if (entity instanceof TravelerEntity caster) observeCast(caster);
        }
        SEEN.values().removeIf(time -> now - time > 10L);
        CASTS.entrySet().removeIf(entry -> now - entry.getValue().start > 200L);
        TRAILS.entrySet().removeIf(entry -> {
            Trail trail = entry.getValue();
            TravelerEntity caster = caster(level, trail.casterId, entry.getKey().caster, trail.start);
            return caster == null || trail.samples.isEmpty() || now - trail.samples.getLast().time > 2.0
                    || trail.samples.getLast().root.distanceToSqr(caster.position()) > 100.0;
        });
        FEEDBACK.removeIf(entry -> now - entry.payload.gameTime() >= feedbackLifetime(entry.payload)
                || feedbackCaster(level, entry) == null);
        DANCE_HEALING.values().removeIf(entry -> now - entry.payload.gameTime() >= 7L
                || feedbackCaster(level, entry) == null);
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            TRAILS.clear();
            FEEDBACK.clear();
            LATEST_CASTS.clear();
            FINISHED_CASTS.clear();
            CASTS.clear();
            DANCE_HEALING.clear();
            SEEN.clear();
            currentLevel = null;
        }
    }

    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        ClientLevel level = synchronizeLevel();
        if (level == null) return;
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double now = level.getGameTime() + partialTick;
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        Quaternionf cameraRotation = event.getCamera().rotation();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (Map.Entry<WeaponKey, Trail> entry : TRAILS.entrySet()) {
            Trail trail = entry.getValue();
            TravelerEntity caster = caster(level, trail.casterId, entry.getKey().caster, trail.start);
            if (caster == null || TravelerRenderer.isMenuPreview(caster)
                    || slashSegment(caster, entry.getKey().arm, partialTick) != trail.segment) continue;
            List<WeaponSample> samples = trail.samples;
            double lifetime = trail.segment >= 3 ? 0.9 : 1.8;
            boolean empowered = caster.isRagnarokActive();
            for (int index = 1; index < samples.size(); index++) {
                WeaponSample before = samples.get(index - 1);
                WeaponSample after = samples.get(index);
                if (now - before.time > lifetime || before.tip.distanceToSqr(after.tip) < 0.00001) continue;
                float alpha = Mth.clamp((float) (1.0 - (now - after.time) / lifetime), 0.0F, 1.0F)
                        * (empowered ? 1.0F : 0.95F);
                face(poseStack, buffers, RIBBON, before.root, before.tip, after.tip, after.root, alpha);
            }
            if (samples.size() >= 2) {
                WeaponSample after = samples.getLast();
                WeaponSample before = samples.get(samples.size() - 2);
                if (now - after.time > lifetime || after.root.distanceToSqr(caster.position()) > 100.0) continue;
                Vec3 axis = after.tip.subtract(after.root);
                Vec3 motion = after.tip.subtract(before.tip);
                motion = motion.subtract(axis.normalize().scale(motion.dot(axis.normalize()))).normalize();
                if (motion.lengthSqr() > 0.0) {
                    RenderType slash = trail.segment == 10 ? FINISHER : trail.segment >= 4 ? DANCE
                            : trail.segment == 3 ? HEAVY : trail.segment == 2 ? STOP : CROSS;
                    Vec3 middle = after.root.lerp(after.tip, 0.5);
                    Vec3 right = motion.scale((trail.segment == 3 ? 0.2 : 0.3) * VISUAL_SCALE);
                    Vec3 up = axis.scale(trail.segment == 3 ? 0.65 : 0.5);
                    quad(poseStack, buffers, slash, middle, right, up, empowered ? 1.0F : 0.95F);
                }
            }
        }
        ParticleStatus particles = Minecraft.getInstance().options.particles().get();
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TravelerEntity caster) || !caster.isAlive() || caster.isInvisible()
                    || caster.isSleeping() || TravelerRenderer.isMenuPreview(caster)
                    || !event.getFrustum().isVisible(caster.getBoundingBox().inflate(5.0))) continue;
            float tick = caster.getBerserkerSkillAnimationTick(partialTick);
            Vec3 feet = caster.getPosition(partialTick);
            if (caster.getBerserkerSkillId() == BerserkerAbility.WARCRY.ordinal() + 1
                    && caster.getBerserkerSkillPhase() >= 1 && tick >= 6.0F && tick < 18.0F) {
                float age = (tick - 6.0F) / 12.0F;
                double radius = (0.4 + age * 4.6) * 1.5 * EFFECT_SCALE;
                Vec3 ground = com.traveler.entity.TravelerMounts.isRiding(caster)
                        ? new Vec3(feet.x, caster.getVehicle().getPosition(partialTick).y, feet.z) : feet;
                quad(poseStack, buffers, RING, ground.add(0.0, 0.04, 0.0),
                        new Vec3(radius, 0.0, 0.0), new Vec3(0.0, 0.0, radius), 1.0F - age);
            }
            if (caster.getBerserkerSkillId() == BerserkerAbility.CHARGE.ordinal() + 1
                    && particles != ParticleStatus.MINIMAL && tick >= 0.0F
                    && (caster.getBerserkerSkillPhase() == 1 || tick < 4.0F)) {
                renderCharge(poseStack, buffers, cameraRotation, caster, feet, tick,
                        particles == ParticleStatus.DECREASED ? 2 : 4);
            }
            if (!caster.isNoAi() && !caster.isLeashed()) {
                renderRagnarok(poseStack, buffers, cameraRotation, caster, feet, now, partialTick, particles);
            }
        }
        for (Feedback entry : FEEDBACK) {
            TravelerNetwork.BerserkerFeedback feedback = entry.payload;
            TravelerEntity caster = feedbackCaster(level, entry);
            if (caster == null || TravelerRenderer.isMenuPreview(caster)) continue;
            float age = (float) (now - feedback.gameTime());
            float lifetime = feedbackLifetime(feedback);
            if (age < 0.0F || age >= lifetime) continue;
            if (feedback.finished()) {
                if (caster.getBerserkerSkillId() != 0 || caster.getBerserkerSkillStart() != -1L) continue;
                float ratio = Mth.clamp(feedback.totalHealing() / caster.getMaxHealth(), 0.0F, 0.2F) / 0.2F;
                Vec3 chest = caster.getPosition(partialTick).add(0.0, caster.getBbHeight() * 0.67, 0.0);
                float shrink = 1.0F - age / 7.0F;
                billboard(poseStack, buffers, cameraRotation, HEAL, chest,
                        (0.4F + ratio * 0.4F) * (0.65F + shrink * 0.35F), Math.min(1.0F, shrink * 1.4F));
                continue;
            }
            Vec3 point = feedback.point();
            if (feedback.taunt()) {
                Entity target = level.getEntity(feedback.targetId());
                if (!(target instanceof LivingEntity living) || !living.isAlive()
                        || !target.getUUID().equals(feedback.targetUuid())) continue;
                point = target.getPosition(partialTick).add(0.0, target.getBbHeight() + 0.3, 0.0);
            }
            float sparkLifetime = feedback.taunt() ? 10.0F : 5.0F;
            if (age < sparkLifetime) billboard(poseStack, buffers, cameraRotation,
                    feedback.taunt() ? TAUNT : SPARK, point, feedback.taunt() ? 0.4F : 0.25F,
                    1.0F - age / sparkLifetime);
            if (!feedback.taunt() && feedback.healing() > 0.0F && age < 7.0F
                    && caster.getBerserkerSkillId() == BerserkerAbility.BLOOD_HEAVY.ordinal() + 1) {
                renderHealing(poseStack, buffers, cameraRotation, caster, feedback.point(), age, partialTick,
                        particles == ParticleStatus.MINIMAL ? 1 : particles == ParticleStatus.DECREASED ? 2 : 4);
            }
        }
        for (Feedback entry : DANCE_HEALING.values()) {
            TravelerEntity caster = feedbackCaster(level, entry);
            float age = (float) (now - entry.payload.gameTime());
            if (caster != null && !TravelerRenderer.isMenuPreview(caster) && age >= 0.0F && age < 7.0F) {
                renderHealing(poseStack, buffers, cameraRotation, caster, entry.healingOrigin, age, partialTick,
                        particles == ParticleStatus.MINIMAL ? 1 : particles == ParticleStatus.DECREASED ? 2 : 4);
            }
        }
        for (RenderType type : TYPES) buffers.endBatch(type);
        poseStack.popPose();
    }

    private static int feedbackLifetime(TravelerNetwork.BerserkerFeedback feedback) {
        return feedback.finished() ? 7 : feedback.taunt() ? 10 : feedback.healing() > 0.0F ? 7 : 5;
    }

    private static void renderRagnarok(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            TravelerEntity caster, Vec3 feet, double now, float partialTick, ParticleStatus particles) {
        int kind = caster.getRagnarokPulseKind();
        double pulseAge = now - caster.getRagnarokPulseStart();
        double endAge = now - (kind == 4 ? caster.getRagnarokPulseStart() : caster.getRagnarokEnd());
        boolean active = caster.isRagnarokActive() && now < caster.getRagnarokEnd();
        boolean ending = !active && (kind == 4 || caster.getRagnarokEnd() > 0L)
                && endAge >= 0.0 && endAge < 5.0;
        if (!active && !ending) return;
        float strength = ending ? 1.0F - (float) endAge / 5.0F : 1.0F;
        float yaw = Mth.rotLerp(partialTick, caster.yBodyRotO, caster.yBodyRot) * Mth.DEG_TO_RAD;
        Vec3 side = new Vec3(Math.cos(yaw), 0.0, Math.sin(yaw));
        Vec3 chest = feet.add(0.0, caster.getBbHeight() * 0.67, 0.0);
        int count = particles == ParticleStatus.ALL ? 4 : 2;
        for (int index = 0; index < count; index++) {
            double sign = index % 2 == 0 ? -1.0 : 1.0;
            float phase = (float) ((now + index * 5.0) % 20.0 / 20.0);
            double reach = (0.3 + (index / 2) * 0.05) * (ending ? strength : 1.0);
            Vec3 point = chest.add(side.scale(sign * reach)).add(0.0, 0.16 - phase * 0.22, 0.0);
            float alpha = strength * (0.25F + Mth.sin(phase * Mth.PI) * 0.18F);
            billboard(poseStack, buffers, camera, WISP, point, (0.18F + phase * 0.06F) * strength, alpha);
        }
        float duration = kind == 1 ? 8.0F : 5.0F;
        if (active && kind >= 1 && kind <= 3 && pulseAge >= 0.0 && pulseAge < duration) {
            float age = (float) pulseAge / duration;
            float size = kind == 1 ? 0.55F + age * 1.3F : kind == 2 ? 0.4F + age * 0.65F : 0.3F + age * 0.35F;
            billboard(poseStack, buffers, camera, kind == 1 ? PULSE : RENEW, chest, size,
                    (1.0F - age) * (kind == 3 ? 0.55F : 0.8F));
        }
    }

    private static void renderHealing(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            TravelerEntity caster, Vec3 origin, float age, float partialTick, int count) {
        Vec3 chest = caster.getPosition(partialTick).add(0.0, caster.getBbHeight() * 0.67, 0.0);
        for (int index = 0; index < count; index++) {
            float travel = Mth.clamp((age - index * 0.3F) / (7.0F - index * 0.3F), 0.0F, 1.0F);
            float arc = Mth.sin(travel * Mth.PI);
            double angle = index * Math.PI * 0.5;
            Vec3 point = origin.lerp(chest, travel).add(Math.cos(angle) * arc * 0.12,
                    arc * (0.12 + index * 0.035), Math.sin(angle) * arc * 0.12);
            billboard(poseStack, buffers, camera, HEAL, point, 0.08F + arc * 0.04F,
                    Math.min(1.0F, (7.0F - age) * 0.8F));
        }
    }

    private static void renderCharge(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            TravelerEntity caster, Vec3 feet, float tick, int count) {
        Vec3 forward = new Vec3(-Math.sin(caster.getBerserkerSkillYaw() * Mth.DEG_TO_RAD), 0.0,
                Math.cos(caster.getBerserkerSkillYaw() * Mth.DEG_TO_RAD));
        Vec3 side = new Vec3(forward.z, 0.0, -forward.x);
        for (int index = 0; index < count; index++) {
            float age = (tick + index * 2.0F) % 6.0F / 6.0F;
            double sign = index % 2 == 0 ? -1.0 : 1.0;
            Vec3 point = feet.subtract(forward.scale(0.2 + age * 0.7)).add(side.scale(sign * 0.3))
                    .add(0.0, 0.08 + age * 0.15, 0.0);
            billboard(poseStack, buffers, camera, DUST, point, 0.2F + age * 0.15F, (1.0F - age) * 0.65F);
        }
        if (caster.getBerserkerSkillPhase() == 1) {
            for (double sign : new double[] {-1.0, 1.0}) {
                Vec3 point = feet.add(side.scale(sign * 0.45)).add(0.0, 0.45, 0.0).subtract(forward.scale(0.4));
                quad(poseStack, buffers, STREAK, point, forward.scale(0.5 * VISUAL_SCALE),
                        new Vec3(0.0, 0.08 * VISUAL_SCALE, 0.0), 0.7F);
            }
        }
    }

    private static TravelerEntity livingCaster(ClientLevel level, int id, UUID uuid) {
        Entity entity = level.getEntity(id);
        return entity instanceof TravelerEntity caster && entity.getUUID().equals(uuid) && caster.isAlive()
                && !caster.isRemoved() && !caster.isInvisible() && !caster.isSleeping() && !caster.isNoAi()
                && !caster.isLeashed() ? caster : null;
    }

    private static void observeCast(TravelerEntity caster) {
        UUID uuid = caster.getUUID();
        long start = caster.getBerserkerSkillStart();
        CastSnapshot snapshot = CASTS.get(uuid);
        if (caster.getBerserkerSkillId() != 0 && start >= 0L) {
            LATEST_CASTS.merge(uuid, start, Math::max);
            trim(LATEST_CASTS, 128);
            if (snapshot == null || snapshot.start != start || snapshot.skill != caster.getBerserkerSkillId()) {
                snapshot = new CastSnapshot(caster, start, caster.getBerserkerSkillId());
                CASTS.put(uuid, snapshot);
                trim(CASTS, 128);
            }
        }
        if (snapshot != null && !snapshot.matchesEquipment(caster)) snapshot.invalid = true;
    }

    private static TravelerEntity feedbackCaster(ClientLevel level, Feedback entry) {
        TravelerNetwork.BerserkerFeedback payload = entry.payload;
        TravelerEntity caster = livingCaster(level, payload.casterId(), payload.casterUuid());
        if (caster == null || entry.cast == null || entry.cast.invalid
                || !entry.cast.matchesEquipment(caster)
                || LATEST_CASTS.getOrDefault(payload.casterUuid(), -1L) > payload.castStart()
                || entry.cast.skill == BerserkerAbility.BLOOD_DANCE.ordinal() + 1 && caster.isPassenger()) return null;
        if (payload.finished()) {
            return entry.cast.skill == BerserkerAbility.BLOOD_DANCE.ordinal() + 1
                    && level.getGameTime() >= payload.castStart() + 40L
                    && (caster.getBerserkerSkillId() == 0 && caster.getBerserkerSkillStart() == -1L
                            || caster.getBerserkerSkillStart() == payload.castStart()) ? caster : null;
        }
        return caster.getBerserkerSkillId() == entry.cast.skill
                && caster.getBerserkerSkillStart() == payload.castStart() ? caster : null;
    }

    private static <K, V> void trim(Map<K, V> map, int limit) {
        while (map.size() > limit) map.remove(map.keySet().iterator().next());
    }

    private static TravelerEntity caster(ClientLevel level, int id, UUID uuid, long start) {
        TravelerEntity caster = livingCaster(level, id, uuid);
        if (caster == null || caster.getBerserkerSkillId() == 0 || caster.getBerserkerSkillStart() != start) return null;
        CastSnapshot snapshot = CASTS.get(uuid);
        return snapshot != null && snapshot.start == start && !snapshot.invalid && snapshot.matchesEquipment(caster)
                && (snapshot.skill != BerserkerAbility.BLOOD_DANCE.ordinal() + 1 || !caster.isPassenger()) ? caster : null;
    }

    private static Vec3 position(Matrix4f matrix, float x, float y) {
        Vector3f point = matrix.transformPosition(new Vector3f(x, y, 0.5F));
        return new Vec3(point.x(), point.y(), point.z());
    }

    private static void billboard(PoseStack poseStack, MultiBufferSource buffers, Quaternionf camera,
            RenderType type, Vec3 point, float size, float alpha) {
        Vector3f right = new Vector3f(1.0F, 0.0F, 0.0F).rotate(camera).mul(size * VISUAL_SCALE * 0.5F);
        Vector3f up = new Vector3f(0.0F, 1.0F, 0.0F).rotate(camera).mul(size * VISUAL_SCALE * 0.5F);
        quad(poseStack, buffers, type, point, new Vec3(right.x(), right.y(), right.z()),
                new Vec3(up.x(), up.y(), up.z()), alpha);
    }

    private static void quad(PoseStack poseStack, MultiBufferSource buffers, RenderType type,
            Vec3 center, Vec3 right, Vec3 up, float alpha) {
        face(poseStack, buffers, type, center.subtract(right).add(up), center.subtract(right).subtract(up),
                center.add(right).subtract(up), center.add(right).add(up), alpha);
    }

    private static void face(PoseStack poseStack, MultiBufferSource buffers, RenderType type,
            Vec3 a, Vec3 b, Vec3 c, Vec3 d, float alpha) {
        VertexConsumer vertices = buffers.getBuffer(type);
        PoseStack.Pose pose = poseStack.last();
        Vec3 normal = b.subtract(a).cross(c.subtract(a)).normalize();
        vertex(vertices, pose, a, normal, 0.0F, 0.0F, alpha);
        vertex(vertices, pose, b, normal, 0.0F, 1.0F, alpha);
        vertex(vertices, pose, c, normal, 1.0F, 1.0F, alpha);
        vertex(vertices, pose, d, normal, 1.0F, 0.0F, alpha);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, Vec3 normal,
            float u, float v, float alpha) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                .setColor(1.0F, 1.0F, 1.0F, Math.min(1.0F, alpha * 1.18F)).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) normal.x, (float) normal.y, (float) normal.z);
    }

    private static RenderType effect(String file) {
        return TravelerSummonEffects.spellLayer(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
                "textures/effect/berserker/" + file));
    }

    private static ClientLevel synchronizeLevel() {
        ClientLevel level = Minecraft.getInstance().level;
        if (currentLevel != level) {
            TRAILS.clear();
            FEEDBACK.clear();
            LATEST_CASTS.clear();
            FINISHED_CASTS.clear();
            CASTS.clear();
            DANCE_HEALING.clear();
            SEEN.clear();
            currentLevel = level;
        }
        return level;
    }

    private static final class CastSnapshot {
        private final long start;
        private final int skill;
        private final List<ItemStack> equipment = new ArrayList<>();
        private boolean invalid;

        private CastSnapshot(TravelerEntity caster, long start, int skill) {
            this.start = start;
            this.skill = skill;
            for (EquipmentSlot slot : EQUIPMENT) equipment.add(caster.getItemBySlot(slot).copy());
        }

        private boolean matchesEquipment(TravelerEntity caster) {
            for (int index = 0; index < EQUIPMENT.length; index++) {
                if (!TravelerCombat.isSameHandEquipment(equipment.get(index), caster.getItemBySlot(EQUIPMENT[index]))) return false;
            }
            return true;
        }
    }

    private static final class Feedback {
        private final TravelerNetwork.BerserkerFeedback payload;
        private final CastSnapshot cast;
        private Vec3 healingOrigin;

        private Feedback(TravelerNetwork.BerserkerFeedback payload, TravelerEntity caster) {
            this.payload = payload;
            CastSnapshot snapshot = CASTS.get(caster.getUUID());
            cast = snapshot != null && snapshot.start == payload.castStart() ? snapshot : null;
            healingOrigin = payload.point();
        }
    }

    private record WeaponKey(UUID caster, HumanoidArm arm) {}
    private record WeaponSample(Vec3 root, Vec3 tip, double time) {}

    private static final class Trail {
        private final int casterId;
        private final long start;
        private final int segment;
        private final List<WeaponSample> samples = new ArrayList<>();

        private Trail(int casterId, long start, int segment) {
            this.casterId = casterId;
            this.start = start;
            this.segment = segment;
        }
    }
}
