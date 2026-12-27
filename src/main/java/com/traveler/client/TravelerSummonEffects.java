package com.traveler.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.mojang.math.Axis;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import java.io.IOException;
import java.io.Reader;
import java.util.Comparator;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

public final class TravelerSummonEffects {
    private static final ResourceLocation ANIMATION = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/traveler_necromancer_fx.animation.json");
    static final RenderType SEAL = texture("contract_seal");
    static final RenderType MIST = texture("frayed_mist");
    static final RenderType BLOOD_MIST = texture("blood_mist");
    static final RenderType RIBBON = texture("tapered_ribbon");
    private static final int SOUL = 0x64E4C0;
    private static final int DARK = 0x14252C;
    private static Clip success;
    private static Clip rejected;

    private TravelerSummonEffects() {}

    static RenderType texture(String name) {
        return spellLayer(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
                "textures/effect/necromancer/" + name + ".png"));
    }

    /**
     * Shader packs replace or shade the normal entity-translucent shader with world lighting,
     * which tints these unlit palette sprites. The vanilla translucent-emissive shader is
     * universally supported and ignores lighting colour, so the sprites keep their authored colours
     * under shader packs; vertices still carry FULL_BRIGHT so they remain fullbright.
     * Binary-alpha textures use cutout so their edges do not blend into the background.
     */
    static RenderType spellLayer(ResourceLocation file) {
        String path = file.getPath();
        if (path.endsWith("/blood_drop.png") || path.endsWith("/plague_wings.png")) {
            return RenderType.entityCutoutNoCull(file);
        }
        return RenderType.entityTranslucentEmissive(file);
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerSummonEffects::reload);
        event.registerReloadListener((ResourceManagerReloadListener) TravelerSummonEffects::reloadBlood);
        event.registerReloadListener((ResourceManagerReloadListener) TravelerShadowEffects::reload);
        event.registerReloadListener((ResourceManagerReloadListener) TravelerPrisonEffects::reload);
        event.registerReloadListener((ResourceManagerReloadListener) TravelerReturnEffects::reload);
    }

    private static void reload(ResourceManager resources) {
        try (Reader reader = resources.openAsReader(ANIMATION)) {
            JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            success = Clip.read(animations, "undead_servants");
            rejected = Clip.read(animations, "undead_rejected");
            launch = Swarm.read(animations, "plague_swarm");
            fizzle = Swarm.read(animations, "swarm_fizzle");
            attached = Swarm.read(animations, "swarm_attached");
            transfer = Swarm.read(animations, "swarm_transfer");
            scatter = Swarm.read(animations, "swarm_scatter");
        } catch (IOException | RuntimeException error) {
            success = rejected = null;
            LogUtils.getLogger().warn("Unable to load {}", ANIMATION, error);
        }
    }

    record Key(float tick, Vec3 pre, Vec3 value) {
        Key(float tick, Vec3 value) { this(tick, value, value); }

        static Key read(float tick, JsonElement value) {
            if (!value.isJsonObject()) return new Key(tick, vector(value));
            JsonObject pair = value.getAsJsonObject();
            return new Key(tick, vector(pair.get("pre")), vector(pair.get("post")));
        }
    }

    private static Vec3 vector(JsonElement value) {
        if (value.isJsonPrimitive()) {
            double scalar = value.getAsDouble();
            return new Vec3(scalar, scalar, scalar);
        }
        var v = value.getAsJsonArray();
        return new Vec3(v.get(0).getAsDouble(), v.get(1).getAsDouble(), v.get(2).getAsDouble());
    }

    private static Key[] track(JsonElement channel, Vec3 fallback) {
        if (channel == null) return new Key[]{new Key(0, fallback)};
        if (!channel.isJsonObject()) return new Key[]{new Key(0, vector(channel))};
        return channel.getAsJsonObject().entrySet().stream()
                .map(e -> Key.read(Float.parseFloat(e.getKey()) * 20, e.getValue()))
                .sorted(Comparator.comparingDouble(Key::tick)).toArray(Key[]::new);
    }

    static Vec3 sample(Key[] keys, float tick) {
        if (tick <= keys[0].tick) return keys[0].value;
        for (int i = 1; i < keys.length; i++) {
            Key a = keys[i - 1], b = keys[i];
            if (tick < b.tick) return a.value.lerp(b.pre, (tick - a.tick) / (b.tick - a.tick));
        }
        return keys[keys.length - 1].value;
    }

    record Bone(Key[] scale, Key[] rotation, Key[] position) {
        static Bone read(JsonObject bones, String name) {
            JsonObject bone = bones.getAsJsonObject(name);
            return new Bone(track(bone.get("scale"), new Vec3(1, 1, 1)),
                    track(bone.get("rotation"), Vec3.ZERO), track(bone.get("position"), Vec3.ZERO));
        }
    }

    private record Clip(Key[] root, Bone seal, Bone[] notches, Bone[] mist, Bone[] souls) {
        static Clip read(JsonObject animations, String name) {
            JsonObject bones = animations.getAsJsonObject("animation.traveler.necromancer.fx." + name)
                    .getAsJsonObject("bones");
            Bone[] notches = new Bone[5];
            for (int i = 0; i < 5; i++) notches[i] = Bone.read(bones, "notch_" + (i + 1));
            return new Clip(bones.has("fx_contract") ? Bone.read(bones, "fx_contract").scale : null,
                    Bone.read(bones, "seal"), notches,
                    new Bone[]{Bone.read(bones, "mist_near"), Bone.read(bones, "mist_far"), Bone.read(bones, "mist_back")},
                    new Bone[]{Bone.read(bones, "soul_left"), Bone.read(bones, "soul_right")});
        }
    }

    private static float opacity(float tick, boolean deployed) {
        if (tick < 2) return tick * 0.21F;
        if (tick < 5) return 0.42F + (tick - 2) * 0.28F / 3;
        if (tick < 11) return 0.7F + (tick - 5) * 0.02F;
        if (tick < 14) return 0.82F;
        if (!deployed) return tick < 15 ? 0.72F - (tick - 14) * 0.38F : (16 - tick) * 0.34F;
        if (tick < 16) return 1 - (tick - 14) * 0.075F;
        if (tick < 19) return 0.85F - (tick - 16) * 0.47F / 3;
        return (22 - tick) * 0.38F / 3;
    }

    private static void renderSlot(PoseStack stack, MultiBufferSource buffers, int slot, float tick,
            boolean deployed, ParticleStatus particles) {
        Clip clip = deployed || tick < 14 ? success : rejected;
        float alpha = opacity(tick, deployed);
        if (alpha <= 0) return;
        if (clip.root != null) {
            Vec3 scale = sample(clip.root, tick);
            stack.scale((float) scale.x, (float) scale.y, (float) scale.z);
        }
        float radius = 7.2F * (float) sample(clip.seal.scale, tick).x;
        stack.pushPose();
        stack.translate(0, 0.12, 0);
        stack.mulPose(Axis.XP.rotationDegrees(-90));
        quad(stack, buffers.getBuffer(SEAL), radius, radius, 0xFFFFFF, alpha);
        stack.popPose();
        VertexConsumer ribbon = buffers.getBuffer(RIBBON);
        for (int i = 0; i < 5; i++) {
            float size = (float) sample(clip.notches[i].scale, tick).x;
            if (size <= 0) continue;
            stack.pushPose();
            stack.mulPose(Axis.YP.rotationDegrees(-72 * i));
            stack.translate(0, 0.18, -radius * 0.81F);
            stack.mulPose(Axis.XP.rotationDegrees(-90));
            stack.mulPose(Axis.ZP.rotationDegrees(90));
            quad(stack, ribbon, size * 1.5F, size * 0.52F * (i == slot ? 1.55F : 1), SOUL, alpha);
            stack.popPose();
        }
        if (deployed && tick > 14) {
            for (int i = 0; i < 2; i++) {
                stack.pushPose();
                stack.translate(i == 0 ? -5.5 : 4.65, 9.6, i == 0 ? 0.97 : -0.3);
                transform(stack, clip.souls[i], tick);
                stack.mulPose(Axis.ZP.rotationDegrees(90));
                quad(stack, ribbon, 9.6F, 1.8F, SOUL, 1);
                stack.popPose();
            }
        }
        int fogCount = particles == ParticleStatus.MINIMAL ? 0 : particles == ParticleStatus.DECREASED ? 1 : 3;
        for (int i = 0; i < fogCount; i++) {
            if (sample(clip.mist[i].scale, tick).x <= 0) continue;
            stack.pushPose();
            stack.translate(0, 1.6, 0);
            transform(stack, clip.mist[i], tick);
            quad(stack, buffers.getBuffer(MIST), 5, 2, DARK, alpha * 0.74F);
            stack.popPose();
        }
    }

    static void transform(PoseStack stack, Bone bone, float tick) {
        Vec3 p = sample(bone.position, tick), r = sample(bone.rotation, tick), s = sample(bone.scale, tick);
        // Bedrock exports reflected X positions and inverted X/Y rotations in Blockbench space.
        stack.translate(-p.x, p.y, p.z);
        stack.mulPose(Axis.ZP.rotationDegrees((float) r.z));
        stack.mulPose(Axis.YP.rotationDegrees((float) -r.y));
        stack.mulPose(Axis.XP.rotationDegrees((float) -r.x));
        stack.scale((float) s.x, (float) s.y, (float) s.z);
    }

    static void quad(PoseStack stack, VertexConsumer vertices, float x, float y, int tint, float opacity) {
        PoseStack.Pose pose = stack.last();
        int color = (Math.round(opacity * 255) << 24) | tint;
        vertex(vertices, pose, -x, y, 0, 0, color);
        vertex(vertices, pose, -x, -y, 0, 1, color);
        vertex(vertices, pose, x, -y, 1, 1, color);
        vertex(vertices, pose, x, y, 1, 0, color);
    }

    static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float u, float v, int color) {
        vertices.addVertex(pose, x, y, 0).setColor(color).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }

    static final RenderType WINGS = texture("plague_wings");
    private static final int[] PHASE = {0,1,2,3,1,0,2,0,3,2,1,3};
    private static Swarm launch, fizzle, attached, transfer, scatter;

    private record Swarm(Bone root, Bone outer, Bone inner, Bone[] insects, Bone[] arcs) {
        static Swarm read(JsonObject animations, String name) {
            JsonObject bones = animations.getAsJsonObject("animation.traveler.necromancer.fx." + name).getAsJsonObject("bones");
            Bone[] insects = new Bone[12];
            for (int i = 0; i < 12; i++) insects[i] = Bone.read(bones, (i < 9 ? "drift_0" : "drift_") + (i + 1));
            Bone[] arcs = new Bone[bones.has("arc_1") ? 4 : 0];
            for (int i = 0; i < arcs.length; i++) arcs[i] = Bone.read(bones, "arc_" + (i + 1));
            return new Swarm(Bone.read(bones, "fx_swarm"), Bone.read(bones, "outer_orbit"),
                    Bone.read(bones, "inner_orbit"), insects, arcs);
        }
    }

    private static Vec3 chest(Entity host, float partial) {
        return host.getPosition(partial).add(0, host.getBbHeight() * 0.68, 0);
    }

    private static Vec3 hand(TravelerEntity caster, float tick, float partial) {
        Vec3 p = sample(fizzle.root.position, tick);
        boolean slim = caster.getArms() == com.traveler.entity.TravelerIdentity.Arms.SLIM;
        double side = caster.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1 : 1;
        float yaw = net.minecraft.util.Mth.rotLerp(partial, caster.yBodyRotO, caster.yBodyRot);
        Vec3 local = new Vec3((10 - p.x + (slim ? 0.95 : 0)) * side, 20 + p.y, 19 - p.z);
        return caster.getPosition(partial).add(local.scale(caster.getScale() / 16.0).yRot(-yaw * net.minecraft.util.Mth.DEG_TO_RAD));
    }

    private static boolean renderSwarm(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers,
            float partial, ParticleStatus particles) {
        long now = caster.level().getGameTime();
        Swarm clip;
        Vec3 center, from = null, to = null;
        float t;
        if (caster.swarmHost() >= 0) {
            Entity host = caster.level().getEntity(caster.swarmHost());
            t = now - caster.swarmAttached() + partial;
            if (host == null || host.isInvisible() || t < 0 || t >= 80) return false;
            center = chest(host, partial);
            clip = attached;
            if (caster.swarmTransferred() && t < 5) {
                clip = transfer;
                from = caster.swarmOrigin();
                to = center;
                Vec3 p = sample(transfer.root.position, t);
                center = from.lerp(to, 1 - p.z / 19).add(0, p.y / 16, 0);
            }
        } else if (caster.swarmEnd() >= 0 && now - caster.swarmEnd() < 4) {
            clip = scatter;
            t = now - caster.swarmEnd() + partial;
            center = caster.swarmOrigin().add(0, sample(clip.root.position, t).y / 16, 0);
        } else {
            if (caster.swarmStart() < 0) return false;
            t = now - caster.swarmStart() + partial;
            if (t < 0 || t >= 11 || t >= 8 && caster.swarmTarget() >= 0) return false;
            clip = t < 8 ? launch : fizzle;
            center = hand(caster, t, partial);
            Entity target = caster.level().getEntity(caster.swarmTarget());
            if (t > 5 && t < 8 && target != null) {
                from = hand(caster, 5, partial);
                to = chest(target, partial);
                double progress = 1 - sample(launch.root.position, t).z / 14.3;
                center = from.lerp(to, progress).add(0, progress * (1 - progress), 0);
            }
        }
        if (t < 0 || !event.getFrustum().isVisible(new AABB(center, center).inflate(2))) return false;
        PoseStack stack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        if (from != null) {
            Vec3 delta = to.subtract(from);
            for (Bone arc : clip.arcs) {
                Vec3 scale = sample(arc.scale, t);
                if (scale.x <= 0) continue;
                Vec3 pos = sample(arc.position, t);
                double progress = 1 - pos.z / (clip == transfer ? 19 : 14.3);
                Vec3 point = from.lerp(to, progress).subtract(camera);
                stack.pushPose();
                stack.translate(point.x, point.y + (clip == transfer ? pos.y / 16 : progress * (1 - progress)), point.z);
                stack.mulPose(Axis.YP.rotation((float) Math.atan2(-delta.z, delta.x)));
                stack.mulPose(Axis.ZP.rotation((float) Math.atan2(delta.y, delta.horizontalDistance())));
                quad(stack, buffers.getBuffer(RIBBON), (float) scale.x * 0.36F, (float) scale.y * 0.055F, 0x4A4227, 0.85F);
                stack.popPose();
            }
        }
        int step = particles == ParticleStatus.MINIMAL ? 4 : particles == ParticleStatus.DECREASED ? 2 : 1;
        float size = (float) sample(clip.root.scale, t).x;
        VertexConsumer vertices = buffers.getBuffer(WINGS);
        for (int i = 0; i < 12; i += step) {
            Bone insect = clip.insects[i];
            Vec3 offset = sample(insect.position, t);
            // The exported preview assumes all six damage pulses succeeded.
            if (clip == attached && t >= 8 && t < 75) {
                int pulse = 10 + 12 * (int) ((t - 8) / 12);
                if (t < pulse + 5 && (caster.swarmHit() < 0 || caster.swarmHit() - caster.swarmAttached() != pulse)) {
                    offset = sample(insect.position, pulse - 2).lerp(sample(insect.position, pulse + 5), (t - pulse + 2) / 7);
                }
            }
            double yaw = sample((i < 6 ? clip.outer : clip.inner).rotation, t).y;
            Vec3 point = center.subtract(camera).add(new Vec3(-offset.x, offset.y, offset.z)
                    .yRot((float) Math.toRadians(-yaw)).scale(size / 16));
            stack.pushPose();
            stack.translate(point.x, point.y, point.z);
            stack.mulPose(event.getCamera().rotation());
            stack.mulPose(Axis.ZP.rotationDegrees((float) sample(insect.rotation, t).z));
            float r = size * (i < 6 ? 0.085F : 0.069F);
            float u = (((int) t + PHASE[i]) & 2) == 0 ? 0 : 0.5F;
            PoseStack.Pose pose = stack.last();
            vertex(vertices, pose, -r, r, u, 0, -1);
            vertex(vertices, pose, -r, -r, u, 1, -1);
            vertex(vertices, pose, r, -r, u + 0.5F, 1, -1);
            vertex(vertices, pose, r, r, u + 0.5F, 0, -1);
            stack.popPose();
        }
        return true;
    }

    static final RenderType DROP = texture("blood_drop");
    private static final double[] RETURN = {0, 0.16, 0.38, 0.62, 0.84, 1};
    private static Siphon healed, unhealed, broken;

    private record Siphon(Bone[] veins, Bone knot, Bone tail, Bone spark) {
        static Siphon read(JsonObject animations, String name) {
            JsonObject bones = animations.getAsJsonObject("animation.traveler.necromancer.fx." + name).getAsJsonObject("bones");
            Bone[] veins = new Bone[6];
            for (int i = 0; i < veins.length; i++) veins[i] = Bone.read(bones, "vein_" + (i + 1));
            return new Siphon(veins, Bone.read(bones, "knot"), Bone.read(bones, "knot_tail"), Bone.read(bones, "chest_spark"));
        }
    }

    private static void reloadBlood(ResourceManager resources) {
        var file = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/traveler_necromancer_blood_fx.animation.json");
        try (Reader reader = resources.openAsReader(file)) {
            JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            healed = Siphon.read(animations, "blood_siphon");
            unhealed = Siphon.read(animations, "siphon_no_heal");
            broken = Siphon.read(animations, "siphon_break");
            TravelerBloodRainEffects.reload(animations);
        } catch (IOException | RuntimeException error) {
            healed = unhealed = broken = null;
            LogUtils.getLogger().warn("Unable to load {}", file, error);
        }
    }

    static void strip(PoseStack stack, VertexConsumer vertices, Vec3 a, Vec3 b, double width, int color) {
        Vec3 axis = b.subtract(a);
        if (axis.lengthSqr() < 1.0E-8 || width <= 0) return;
        Vec3 side = axis.cross(a).normalize().scale(width);
        PoseStack.Pose pose = stack.last();
        ribbonVertex(vertices, pose, a.add(side), 0, 0, color);
        ribbonVertex(vertices, pose, a.subtract(side), 0, 1, color);
        ribbonVertex(vertices, pose, b.subtract(side), 1, 1, color);
        ribbonVertex(vertices, pose, b.add(side), 1, 0, color);
    }

    private static void ribbonVertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 p, float u, float v, int color) {
        vertices.addVertex(pose, (float) p.x, (float) p.y, (float) p.z).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0, 0, 1);
    }

    private static boolean renderSiphon(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers, float partial) {
        if (healed == null || caster.siphonTargetId() == 0) return false;
        float tick = caster.level().getGameTime() - caster.siphonStart() + partial;
        int cut = caster.siphonBreakTick(), hits = caster.siphonHits();
        if (tick < 6 || tick >= 72 || cut >= 0 && (cut < 6 || tick >= cut + 3)) return false;
        if (!(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(caster) instanceof TravelerRenderer renderer)) return false;
        TravelerModel model = renderer.modelFor(caster);
        Vec3 camera = event.getCamera().getPosition();
        PoseStack stack = event.getPoseStack();
        Siphon clip = cut >= 0 ? broken : (hits & 64) != 0 ? healed : unhealed;
        float elapsed = cut < 0 ? 0 : Math.max(0, tick - cut);
        float frame = cut < 0 ? tick : 30 + elapsed;
        if (clip == healed && tick >= 69) {
            Vec3 spark = model.siphonAnchor(caster, tick, partial, true).subtract(camera);
            float gain = (float) sample(clip.spark.scale, tick).x;
            stack.pushPose();
            stack.translate(spark.x, spark.y, spark.z);
            stack.mulPose(event.getCamera().rotation());
            quad(stack, buffers.getBuffer(MIST), 0.21F * gain, 0.19F * gain, 0xFFD2B7, gain);
            stack.popPose();
        }
        Entity target = caster.level().getEntity(caster.siphonTargetId());
        if (target == null || target.isInvisible()) return clip == healed && tick >= 69;
        Vec3 hand = model.siphonAnchor(caster, tick, partial, false).subtract(camera);
        Vec3 center = chest(target, partial).subtract(camera);
        Vec3 toward = hand.subtract(center);
        double radius = Math.min(toward.horizontalDistance() * 0.8, target.getBbWidth() * 0.5);
        Vec3 torso = center.add(new Vec3(toward.x, 0, toward.z).normalize().scale(radius));
        Vec3 side = toward.cross(new Vec3(0, 1, 0)).normalize();
        Vec3 origin = sample(clip.veins[0].position, frame);
        Vec3[] nodes = new Vec3[7];
        nodes[0] = hand;
        nodes[6] = torso;
        // Keep the authored transverse wave while replacing the preview endpoints every frame.
        for (int i = 1; i < 6; i++) {
            double fraction = i / 6.0;
            Vec3 p = sample(clip.veins[i].position, frame);
            Vec3 baseline = origin.lerp(new Vec3(4, 20, -68.15), fraction);
            nodes[i] = hand.lerp(torso, fraction).add(side.scale((baseline.x - p.x) / 16)).add(0, (p.y - baseline.y) / 16, 0);
        }
        VertexConsumer ribbon = buffers.getBuffer(RIBBON);
        double split = elapsed / 3;
        for (int i = 0; i < 6; i++) {
            Vec3 end = i < 3 ? hand : torso;
            double width = sample(clip.veins[i].scale, frame).x * 0.0832;
            strip(stack, ribbon, nodes[i].lerp(end, split), nodes[i + 1].lerp(end, split), width,
                    (Math.round(245 * (1 - elapsed / 3)) << 24) | 0x731A37);
        }
        int pulse = (int) ((tick - 16) / 10);
        float age = tick - 16 - pulse * 10;
        if (cut < 0 && age >= 0 && age < 6 && (hits & (1 << pulse)) != 0) {
            int k = Math.min(4, (int) age);
            double index = 6 * (1 - (RETURN[k] + (RETURN[k + 1] - RETURN[k]) * Math.min(1, age - k)));
            int i = Math.min(5, (int) index);
            Vec3 knot = nodes[i].lerp(nodes[i + 1], index - i);
            Vec3 tail = sample(clip.tail.scale, tick);
            strip(stack, ribbon, knot, knot.add(nodes[i + 1].subtract(nodes[i]).normalize().scale(0.35 * tail.z)),
                    0.065 * tail.x, 0xFFE34C59);
            float size = (float) sample(clip.knot.scale, tick).x * 0.12F;
            stack.pushPose();
            stack.translate(knot.x, knot.y, knot.z);
            stack.mulPose(event.getCamera().rotation());
            quad(stack, buffers.getBuffer(DROP), size, size, 0xE34C59, 1);
            stack.popPose();
        }
        return true;
    }

    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || success == null) return;
        Minecraft client = Minecraft.getInstance();
        var level = client.level;
        if (level == null) return;
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        PoseStack stack = event.getPoseStack();
        var buffers = client.renderBuffers().bufferSource();
        Vec3 camera = event.getCamera().getPosition();
        boolean drawn = false;
        for (Entity entity : level.entitiesForRendering()) {
            if (!(entity instanceof TravelerEntity caster) || !caster.isAlive()
                    || caster.isInvisible() || TravelerRenderer.isMenuPreview(caster)) continue;
            if (healed != null) drawn |= TravelerBloodRainEffects.render(caster, event, buffers, partial, client.options.particles().get());
            drawn |= TravelerShadowEffects.render(caster, event, buffers, partial);
            drawn |= TravelerFrostEffects.render(caster, event, buffers, partial, client.options.particles().get());
            drawn |= TravelerPrisonEffects.render(caster, event, buffers, partial, client.options.particles().get());
            drawn |= TravelerReturnEffects.render(caster, event, buffers, partial, client.options.particles().get());
            drawn |= renderSiphon(caster, event, buffers, partial);
            drawn |= renderSwarm(caster, event, buffers, partial, client.options.particles().get());
            if (caster.getSummonStart() < 0) continue;
            float tick = (level.getGameTime() - caster.getSummonStart()) + partial;
            if (tick < 0 || tick >= 22) continue;
            int mask = caster.getSummonMask();
            for (int slot = 0; slot < 5; slot++) {
                Vec3 point = caster.getSummonPoint(slot);
                if (point == null || !event.getFrustum().isVisible(new AABB(point, point).inflate(1, 2, 1))) continue;
                boolean confirmed = tick >= 14 && mask >= 0;
                boolean deployed = confirmed && (mask & (1 << slot)) != 0;
                if (confirmed && !deployed && tick >= 16) continue;
                stack.pushPose();
                stack.translate(point.x - camera.x, point.y - camera.y, point.z - camera.z);
                stack.scale(0.0625F, 0.0625F, 0.0625F);
                renderSlot(stack, buffers, slot, confirmed ? tick : Math.min(tick, 13), deployed,
                        client.options.particles().get());
                stack.popPose();
                drawn = true;
            }
        }
        if (drawn) {
            TravelerShadowEffects.endBatch(buffers);
            TravelerFrostEffects.endBatch(buffers);
            buffers.endBatch(TravelerPrisonEffects.CURVED_BONE);
            buffers.endBatch(DROP);
            buffers.endBatch(WINGS);
            buffers.endBatch(SEAL);
            buffers.endBatch(MIST);
            buffers.endBatch(BLOOD_MIST);
            buffers.endBatch(RIBBON);
        }
    }
}
