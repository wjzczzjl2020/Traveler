package com.traveler.client;

import static com.traveler.client.TravelerSummonEffects.*;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import java.io.IOException;
import java.util.WeakHashMap;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class TravelerReturnEffects {
    private static final String PREFIX = "animation.traveler.necromancer.fx.";
    private static final int JADE = 0x64E4C0;
    private static final WeakHashMap<TravelerEntity, Gate> GATES = new WeakHashMap<>();
    private static Bone threshold, seam, compact, flash, revived, living, standby, soil, mist, riseL, riseR, renew, valor;
    private static Bone[] veils, wisps;

    private TravelerReturnEffects() {}

    private static JsonObject bones(JsonObject clips, String name) {
        return clips.getAsJsonObject(PREFIX + name).getAsJsonObject("bones");
    }

    static void reload(ResourceManager resources) {
        var file = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/traveler_necromancer_bone_fx.animation.json");
        try (var reader = resources.openAsReader(file)) {
            JsonObject clips = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            JsonObject gate = bones(clips, "return_of_the_dead");
            JsonObject confined = bones(clips, "return_confined");
            JsonObject alive = bones(clips, "return_all_living");
            threshold = Bone.read(gate, "threshold");
            seam = Bone.read(gate, "soul_seam");
            compact = Bone.read(confined, "fx_gate");
            veils = new Bone[]{Bone.read(gate, "veil_left"), Bone.read(gate, "veil_right")};
            wisps = new Bone[]{Bone.read(gate, "wisp_left"), Bone.read(gate, "wisp_right")};
            // Rebind one example of each result to any slot, independent of the preview party.
            flash = Bone.read(gate, "recall_1");
            revived = Bone.read(gate, "kindle_1");
            living = Bone.read(alive, "kindle_1");
            standby = Bone.read(confined, "kindle_3");
            soil = Bone.read(gate, "soil_1");
            mist = Bone.read(gate, "mist_1");
            riseL = Bone.read(gate, "rise_l_1");
            riseR = Bone.read(gate, "rise_r_1");
            renew = Bone.read(alive, "renew_1");
            valor = Bone.read(bones(clips, "legion_strength"), "valor_1");
        } catch (IOException | RuntimeException error) {
            threshold = null;
            LogUtils.getLogger().warn("Unable to load {}", file, error);
        }
    }

    private record Gate(long start, Vec3 center, float yaw, boolean narrow) {
        static Gate place(TravelerEntity caster, long start) {
            float yaw = (float) Math.toRadians(-caster.yBodyRot);
            Vec3 back = new Vec3(-Math.sin(yaw), 0, -Math.cos(yaw));
            Vec3 origin = caster.position().add(0, 1.525, 0);
            for (int step = caster.isPassenger() ? 1 : 0; step <= 3; step++) {
                Vec3 center = origin.add(back.scale(step == 0 ? 1 : 0.55)).add(0, step * 0.65, 0);
                AABB plane = new AABB(center, center).inflate(Math.abs(back.z) * 1.3 + 0.06, 1.5,
                        Math.abs(back.x) * 1.3 + 0.06);
                if (!caster.level().getBlockCollisions(caster, plane).iterator().hasNext()) {
                    return new Gate(start, center, yaw, false);
                }
            }
            return new Gate(start, origin.add(back.scale(0.28)), yaw, true);
        }
    }

    static boolean render(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers,
            float partial, ParticleStatus particles) {
        CompoundTag state = caster.returnState();
        if (threshold == null || state.isEmpty()) return false;
        long start = state.getLong("Start");
        long now = caster.level().getGameTime();
        float tick = now - start + partial;
        if (tick < 0) return false;
        PoseStack stack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        boolean drawn = false;
        int[] results = state.getIntArray("Results");
        if (tick < 39 && state.getBoolean("Casting")) {
            Gate gate = GATES.get(caster);
            if (gate == null || gate.start != start) {
                gate = Gate.place(caster, start);
                GATES.put(caster, gate);
            }
            if (event.getFrustum().isVisible(new AABB(gate.center, gate.center).inflate(3))) {
                begin(stack, gate.center, camera);
                stack.mulPose(Axis.YP.rotation(gate.yaw));
                drawGate(stack, buffers, gate.narrow, tick, results, particles);
                stack.popPose();
                drawn = true;
            }
        }
        if (tick < 26 || results.length != 5) return drawn;
        int[] members = state.getIntArray("Members");
        int[] initial = state.getIntArray("Initial");
        float elapsed = 400 + (now - state.getLong("Until")) + partial;
        for (int i = 0; i < members.length; i++) {
            if (members[i] == 0) continue;
            if (tick < 34 && initial[i] == members[i] && (results[i] == 2 || results[i] == 1 && tick < 33)) {
                Vec3 site = new Vec3(state.getDouble("X" + i), state.getDouble("Y" + i), state.getDouble("Z" + i));
                if (event.getFrustum().isVisible(new AABB(site, site).inflate(2))) {
                    begin(stack, site, camera);
                    stack.mulPose(Axis.YP.rotation((float) Math.atan2(camera.x - site.x, camera.z - site.z)));
                    arrival(stack, buffers, tick, results[i] == 2, particles);
                    stack.popPose();
                    drawn = true;
                }
            }
            if (elapsed < 0 || elapsed >= 400) continue;
            Entity member = caster.level().getEntity(members[i]);
            if (member == null || !member.isAlive() || member.isInvisible()
                    || !event.getFrustum().isVisible(member.getBoundingBox().inflate(1))) continue;
            begin(stack, member.getPosition(partial), camera);
            stack.translate(0, 0.55, 0);
            transform(stack, valor, elapsed);
            stack.mulPose(Axis.XP.rotationDegrees(-90));
            float size = member.getBbWidth() / 0.6F;
            for (int side = 0; side < 2; side++) {
                arc(stack, buffers, 7 * size, 0.68F * size, JADE, 0.9F);
                stack.mulPose(Axis.ZP.rotationDegrees(180));
            }
            stack.popPose();
            drawn = true;
        }
        return drawn;
    }

    private static void begin(PoseStack stack, Vec3 point, Vec3 camera) {
        stack.pushPose();
        stack.translate(point.x - camera.x, point.y - camera.y, point.z - camera.z);
        stack.scale(0.0625F, 0.0625F, 0.0625F);
    }

    private static void drawGate(PoseStack stack, MultiBufferSource buffers, boolean narrow, float tick,
            int[] results, ParticleStatus particles) {
        if (narrow) {
            float scale = (float) sample(compact.scale(), tick).x;
            stack.scale(scale, scale, scale);
        } else {
            sprite(stack, buffers, seam, tick, RIBBON, 0, 0, 1.2F, 22, JADE, 1);
        }
        transform(stack, threshold, tick);
        if (!narrow) {
            quad(stack, buffers.getBuffer(SEAL), 20.8F, 24, JADE, 0.95F);
            if (particles != ParticleStatus.MINIMAL && tick >= 8) {
                for (int i = 0; i < 2; i++) {
                    int side = i == 0 ? -1 : 1;
                    sprite(stack, buffers, veils[i], tick, MIST, side * 16, 0, 5, 13, JADE, 0.5F);
                    sprite(stack, buffers, wisps[i], tick, DROP, side * 17, 0, 1.2F, 3, JADE, 0.9F);
                }
            }
        }
        stack.scale(2.6F / 3, 1, 1);
        for (int i = 0; i < 5; i++) {
            stack.pushPose();
            stack.mulPose(Axis.ZP.rotationDegrees(-72 * i));
            stack.translate(0, 0, 0.15);
            arc(stack, buffers, 22, 1.8F, 0x14252C, 1);
            int result = tick >= 26 && results.length == 5 ? results[i] : 0;
            if (result != 0) {
                Bone glow = result == 1 ? living : result == 2 ? revived : standby;
                float amount = (float) sample(glow.scale(), tick).x;
                stack.translate(0, 0, 0.1);
                if (amount > 0) arc(stack, buffers, 22, amount * 1.5F, JADE, Math.min(1, amount));
                if (result == 2) sprite(stack, buffers, flash, tick, DROP, 0, 22, 3, 4, 0xFFFFFF, 1);
            }
            stack.popPose();
        }
    }

    private static void arc(PoseStack stack, MultiBufferSource buffers, float radius, float thickness, int color, float alpha) {
        for (int angle = -14; angle <= 14; angle += 14) {
            stack.pushPose();
            stack.mulPose(Axis.ZP.rotationDegrees(angle));
            stack.translate(0, radius, 0);
            quad(stack, buffers.getBuffer(RIBBON), radius * 0.17F, thickness, color, alpha);
            stack.popPose();
        }
    }

    private static void arrival(PoseStack stack, MultiBufferSource buffers, float tick, boolean revive, ParticleStatus particles) {
        stack.pushPose();
        stack.translate(0, 0.3, 0);
        transform(stack, revive ? soil : renew, tick);
        stack.mulPose(Axis.XP.rotationDegrees(-90));
        quad(stack, buffers.getBuffer(SEAL), 12, 12, JADE, 1);
        stack.popPose();
        if (!revive) return;
        if (particles != ParticleStatus.MINIMAL) sprite(stack, buffers, mist, tick, MIST, 0, 4, 12, 5, JADE, 0.8F);
        for (int side = -1; side <= 1; side += 2) {
            stack.pushPose();
            stack.translate(side * 6, 0, 0);
            transform(stack, side < 0 ? riseL : riseR, tick);
            stack.translate(0, 12, 0);
            quad(stack, buffers.getBuffer(RIBBON), 1.7F, 12, JADE, 1);
            stack.translate(0, 10, 0.1);
            quad(stack, buffers.getBuffer(DROP), 1.5F, 3, 0xE4FFF3, 1);
            stack.popPose();
        }
    }

    private static void sprite(PoseStack stack, MultiBufferSource buffers, Bone bone, float tick, RenderType texture,
            float x, float y, float width, float height, int color, float opacity) {
        if (sample(bone.scale(), tick).x <= 0) return;
        stack.pushPose();
        stack.translate(x, y, 0.2);
        transform(stack, bone, tick);
        quad(stack, buffers.getBuffer(texture), width, height, color, opacity);
        stack.popPose();
    }
}
