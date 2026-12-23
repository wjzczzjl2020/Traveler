package com.traveler.client;

import static com.traveler.client.TravelerSummonEffects.*;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.traveler.entity.TravelerEntity;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class TravelerBloodRainEffects {
    private static Storm storm, lowStorm;
    private static Lane miss;

    private TravelerBloodRainEffects() {}

    private record Lane(Bone drop, Bone tail, Bone burst) {
        static Lane read(JsonObject bones, int i) {
            return new Lane(Bone.read(bones, "warning_" + i), Bone.read(bones, "streak_" + i), Bone.read(bones, "burst_" + i));
        }
    }

    private record Storm(Bone eye, Bone wave, Bone[] mist, Bone drizzle, Bone[] curtains, Lane[] lanes) {
        static Storm read(JsonObject animations, boolean low) {
            JsonObject bones = animations.getAsJsonObject("animation.traveler.necromancer.fx."
                    + (low ? "rain_low_ceiling" : "blood_rain")).getAsJsonObject("bones");
            Bone[] mist = new Bone[low ? 3 : 6];
            for (int i = 0; i < mist.length; i++) mist[i] = Bone.read(bones, "vapor_" + ((i + 1) * (low ? 2 : 1)));
            Bone[] curtains = new Bone[low ? 0 : 4];
            for (int i = 0; i < curtains.length; i++) curtains[i] = Bone.read(bones, "curtain_" + (i + 1));
            Lane[] lanes = new Lane[low ? 1 : 4];
            for (int i = 0; i < lanes.length; i++) lanes[i] = Lane.read(bones, low ? 3 : i + 1);
            return new Storm(Bone.read(bones, "cloud_eye"), Bone.read(bones, "rain_wave"), mist,
                    Bone.read(bones, "drizzle"), curtains, lanes);
        }
    }

    static void reload(JsonObject animations) {
        try {
            storm = Storm.read(animations, false);
            lowStorm = Storm.read(animations, true);
            miss = Lane.read(animations.getAsJsonObject("animation.traveler.necromancer.fx.rain_miss")
                    .getAsJsonObject("bones"), 3);
        } catch (RuntimeException error) {
            storm = lowStorm = null;
            LogUtils.getLogger().warn("Unable to load blood rain", error);
        }
    }

    private static Vec3 point(CompoundTag tag) {
        return new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
    }

    static boolean render(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers,
            float partial, ParticleStatus particles) {
        CompoundTag state = caster.rainState();
        if (storm == null || state.isEmpty()) return false;
        int age = state.getInt("Age");
        float tick = Math.max(age, caster.level().getGameTime() - state.getLong("Start")) + partial;
        Vec3 center = point(state);
        if (tick >= 234 || !event.getFrustum().isVisible(new AABB(center, center).inflate(16, 12, 16))) return false;
        double cloudY = state.getDouble("CloudY");
        Storm clip = cloudY - center.y < 6.49 ? lowStorm : storm;
        PoseStack stack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        stack.pushPose();
        stack.translate(center.x - camera.x, cloudY - camera.y, center.z - camera.z);
        stack.scale(0.0625F, (float) ((cloudY - center.y) / 104), 0.0625F);
        cloud(stack, buffers, clip, tick, particles);
        stack.popPose();

        boolean impact = age >= 44 && (age - 44) % 20 == 0;
        if (age < 39 || tick - age >= (impact ? 3 : 5)) return true;
        var drops = state.getList("Drops", Tag.TAG_COMPOUND);
        for (int i = 0; i < drops.size(); i++) {
            CompoundTag drop = drops.getCompound(i);
            Vec3 top = point(drop);
            Lane lane = clip.lanes[i % clip.lanes.length];
            if (!impact) {
                Entity target = caster.level().getEntity(drop.getInt("Id"));
                if (target == null || !target.isAlive() || target.getBoundingBox().maxY >= cloudY
                        || target.position().subtract(center).horizontalDistanceSqr() > 100) lane = miss;
                else top = target.getPosition(partial).add(0, target.getBbHeight(), 0);
            }
            stack.pushPose();
            stack.translate(top.x - camera.x, top.y - camera.y, top.z - camera.z);
            stack.scale(0.0625F, 0.0625F, 0.0625F);
            drawDrop(stack, event, buffers, lane, lane == miss ? tick - age : tick,
                    impact ? age - 5 : lane == miss ? 0 : age, Math.max(0, cloudY - top.y) * 16, impact);
            stack.popPose();
        }
        return true;
    }

    private static void cloud(PoseStack stack, MultiBufferSource buffers, Storm clip, float tick, ParticleStatus particles) {
        int count = particles == ParticleStatus.MINIMAL ? 1 : particles == ParticleStatus.DECREASED ? 3 : 6;
        int visible = Math.min(count, clip.mist.length);
        stack.pushPose();
        transform(stack, clip.eye, tick);
        for (int i = 0; i < visible; i++) {
            Bone mist = clip.mist[i * clip.mist.length / visible];
            if (sample(mist.scale(), tick).x <= 0) continue;
            stack.pushPose();
            transform(stack, mist, tick);
            quad(stack, buffers.getBuffer(BLOOD_MIST), 76, 17, 0xE34C59, 0.86F);
            stack.mulPose(Axis.XP.rotationDegrees(80));
            quad(stack, buffers.getBuffer(BLOOD_MIST), 74, 41, 0xE34C59, 0.64F);
            stack.popPose();
        }
        stack.popPose();
        if (tick >= 24 && tick < 32) {
            stack.pushPose();
            transform(stack, clip.wave, tick);
            for (int i = 0; i < 8; i++) {
                stack.mulPose(Axis.YP.rotationDegrees(45));
                stack.pushPose();
                stack.translate(0, 0, 70);
                stack.mulPose(Axis.XP.rotationDegrees(-65));
                quad(stack, buffers.getBuffer(BLOOD_MIST), 32, 7, 0xE34C59, (32 - tick) * 0.09F);
                stack.popPose();
            }
            stack.popPose();
        }
        float alpha = 0.34F * (float) sample(clip.drizzle.scale(), tick).x;
        if (alpha <= 0 || count < 6) return;
        for (int i = 0; i < clip.curtains.length; i++) {
            Bone curtain = clip.curtains[i];
            double size = sample(curtain.scale(), tick).y;
            if (size <= 0) continue;
            Vec3 offset = sample(curtain.position(), tick);
            stack.pushPose();
            stack.mulPose(Axis.YP.rotationDegrees(90 * i));
            stack.translate(-offset.x, offset.y, offset.z);
            for (int j = 0; j < 9; j++) {
                stack.pushPose();
                stack.translate(j * 23 - 92, 0, 32 + (j * 47 + i * 13) % 83);
                stack.mulPose(Axis.ZP.rotationDegrees(87));
                quad(stack, buffers.getBuffer(RIBBON), (float) (size * (6 + j % 4)), 0.65F, 0xE34C59, alpha);
                stack.popPose();
            }
            stack.popPose();
        }
    }

    private static void drawDrop(PoseStack stack, RenderLevelStageEvent event, MultiBufferSource buffers,
            Lane lane, float tick, int warning, double clearance, boolean impact) {
        double start = sample(lane.drop.position(), warning).y;
        double height = clearance * sample(lane.drop.position(), tick).y / start;
        Vec3 scale = sample(lane.drop.scale(), tick);
        Vec3 trail = sample(lane.tail.scale(), tick);
        stack.pushPose();
        stack.translate(0, height, 0);
        stack.mulPose(Axis.YP.rotationDegrees(180 - event.getCamera().getYRot()));
        float length = (float) Math.min(clearance - height, trail.y * 26);
        if (length > 0) {
            stack.pushPose();
            stack.translate(0, length / 2, 0);
            stack.mulPose(Axis.ZP.rotationDegrees(90));
            quad(stack, buffers.getBuffer(RIBBON), length / 2, (float) trail.x * 1.25F, 0xE34C59, 0.92F);
            stack.popPose();
        }
        if (scale.x > 0) quad(stack, buffers.getBuffer(DROP), (float) scale.x * 2.2F, (float) scale.y * 3, 0xFF7880, 1);
        stack.popPose();
        if (!impact) return;
        transform(stack, lane.burst, tick);
        for (int i = 0; i < 3; i++) {
            stack.mulPose(Axis.YP.rotationDegrees(120));
            stack.pushPose();
            stack.translate(4 + i, 1 + i, 0);
            stack.mulPose(Axis.ZP.rotationDegrees(-45));
            quad(stack, buffers.getBuffer(DROP), 0.9F, 1.35F, i == 1 ? 0xFFD2B7 : 0xFF7880, 1);
            stack.popPose();
        }
    }
}
