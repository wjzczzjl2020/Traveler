package com.traveler.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.logging.LogUtils;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import static com.traveler.client.TravelerSummonEffects.*;

final class TravelerShadowEffects {
    private static final RenderType ECLIPSE = spellLayer(
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/necromancer/shadow_eclipse.png"));
    private static Scene hit, wall, absorbed;

    private record Scene(Bone umbra, Bone crescent, Bone wake, Bone flash, Bone grey, Bone[] veil, Bone[] sparks) {
        static Scene read(JsonObject animations, String name) {
            var b = animations.getAsJsonObject("animation.traveler.necromancer.fx.shadow_" + name).getAsJsonObject("bones");
            return new Scene(Bone.read(b, "umbra"), Bone.read(b, "crescent"), Bone.read(b, "wake"),
                    Bone.read(b, "flash"), Bone.read(b, "grey"), new Bone[]{Bone.read(b, "veil_a"), Bone.read(b, "veil_b")},
                    new Bone[]{Bone.read(b, "spark_a"), Bone.read(b, "spark_b"), Bone.read(b, "spark_c")});
        }
    }

    static void reload(ResourceManager resources) {
        var file = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/traveler_necromancer_shadow_fx.animation.json");
        try (var reader = resources.openAsReader(file)) {
            var animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            hit = Scene.read(animations, "hit_8m");
            wall = Scene.read(animations, "wall");
            absorbed = Scene.read(animations, "absorbed");
        } catch (IOException | RuntimeException error) {
            hit = wall = absorbed = null;
            LogUtils.getLogger().warn("Unable to load {}", file, error);
        }
    }

    static void endBatch(MultiBufferSource.BufferSource buffers) { buffers.endBatch(ECLIPSE); }

    static boolean render(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers, float partial) {
        var state = caster.shadowState();
        if (hit == null || state.isEmpty()) return false;
        long now = caster.level().getGameTime();
        float age = now - state.getLong("Start") + partial;
        boolean charging = !state.contains("X");
        boolean ended = state.contains("Impact");
        boolean lost = state.getBoolean("Lost");
        boolean damage = state.getBoolean("Damage");
        float elapsed = ended ? Math.max(0, now - state.getLong("Impact") + partial) : 0;
        if (age < 0 || elapsed >= 4) return false;
        Scene scene = lost ? wall : ended && !damage ? absorbed : hit;
        // Anchor the authored collapse to the actual server impact, independent of flight duration.
        float tick = age;
        if (ended) tick = (lost ? 8 : 9) + elapsed;
        else if (!charging) {
            long flight = state.getLong("Tick") - state.getLong("Start") - 5 + state.getInt("Remaining");
            tick = 5 + 4 * Mth.clamp((age - 5) / Math.max(2, flight), 0, 1);
        }
        PoseStack stack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        Vec3 point;
        if (charging) {
            if (age >= 5 || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(caster)
                    instanceof TravelerRenderer renderer)) return false;
            point = renderer.modelFor(caster).shadowAnchor(caster, age, partial).subtract(camera);
        } else {
            Vec3 step = new Vec3(state.getFloat("DX"), state.getFloat("DY"), state.getFloat("DZ"));
            point = new Vec3(state.getDouble("X"), state.getDouble("Y"), state.getDouble("Z")).subtract(camera);
            if (!ended) point = point.add(step.scale(Mth.clamp(now - state.getLong("Tick") + partial, 0, 1)));
            Vec3 wake = sample(scene.wake.scale(), tick);
            double length = Math.clamp((age - 5) * 2, 0, 0.8) * wake.x;
            strip(stack, buffers.getBuffer(RIBBON), point, point.subtract(step.normalize().scale(length)),
                    0.055 * wake.y, 0xC8947EAF);
        }
        stack.pushPose();
        stack.translate(point.x, point.y, point.z);
        stack.mulPose(event.getCamera().rotation());
        stack.scale(0.0625F, 0.0625F, 0.0625F);
        if (charging) for (Bone veil : scene.veil) sprite(stack, buffers, veil, tick, MIST, 2.56F, 1.36F, 0x352743);
        if (lost) sprite(stack, buffers, scene.grey, tick, MIST, 3, 2, 0x92909D);
        VertexConsumer eclipse = buffers.getBuffer(ECLIPSE);
        disc(stack, eclipse, scene.umbra, tick, 0, 0xFF20182F);
        stack.translate(0, 0, 0.032);
        disc(stack, eclipse, scene.crescent, tick, 0.5F, 0xFF72E5CF);
        if (damage) {
            stack.translate(0, 0, 0.048);
            sprite(stack, buffers, scene.flash, tick, DROP, 1.52F, 1.92F, 0xDDFFF9);
            for (Bone spark : scene.sparks) sprite(stack, buffers, spark, tick, DROP, 0.38F, 0.83F, 0xDDFFF9);
        }
        stack.popPose();
        return true;
    }

    private static void sprite(PoseStack stack, MultiBufferSource buffers, Bone bone, float tick,
            RenderType texture, float x, float y, int tint) {
        if (sample(bone.scale(), tick).x <= 0) return;
        stack.pushPose();
        transform(stack, bone, tick);
        quad(stack, buffers.getBuffer(texture), x, y, tint, 1);
        stack.popPose();
    }

    private static void disc(PoseStack stack, VertexConsumer buffer, Bone bone, float tick, float u, int color) {
        if (sample(bone.scale(), tick).x <= 0) return;
        stack.pushPose();
        transform(stack, bone, tick);
        var pose = stack.last();
        float r = 1.92F;
        vertex(buffer, pose, -r, r, u, 0, color);
        vertex(buffer, pose, -r, -r, u, 1, color);
        vertex(buffer, pose, r, -r, u + 0.5F, 1, color);
        vertex(buffer, pose, r, r, u + 0.5F, 0, color);
        stack.popPose();
    }
}
