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
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

final class TravelerPrisonEffects {
    static final RenderType CURVED_BONE = texture("curved_bone");
    private static final String PREFIX = "animation.traveler.necromancer.fx.";
    private static Cage prison, immune;
    private static Bone left, right;

    private TravelerPrisonEffects() {}

    private record Site(Bone rift, Bone rib, Bone splinter) {}

    private record Cage(Bone east, Bone west, Site[] sites) {
        static Cage read(JsonObject animations, String name) {
            JsonObject bones = animations.getAsJsonObject(PREFIX + name).getAsJsonObject("bones");
            Site[] sites = new Site[6];
            for (int i = 1; i <= sites.length; i++) {
                sites[i - 1] = new Site(Bone.read(bones, "rift_" + i), Bone.read(bones, "rib_" + i),
                        Bone.read(bones, "splinter_" + i));
            }
            return new Cage(Bone.read(bones, "arc_east"), Bone.read(bones, "arc_west"), sites);
        }
    }

    static void reload(ResourceManager resources) {
        var file = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "animations/traveler_necromancer_bone_fx.animation.json");
        try (var reader = resources.openAsReader(file)) {
            JsonObject animations = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations");
            prison = Cage.read(animations, "bone_prison");
            immune = Cage.read(animations, "prison_immune");
            JsonObject clasps = animations.getAsJsonObject(PREFIX + "prison_shackles").getAsJsonObject("bones");
            left = Bone.read(clasps, "clasp_l");
            right = Bone.read(clasps, "clasp_r");
        } catch (IOException | RuntimeException error) {
            prison = null;
            LogUtils.getLogger().warn("Unable to load {}", file, error);
        }
    }

    static boolean render(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers,
            float partial, ParticleStatus particles) {
        CompoundTag state = caster.prisonState();
        if (prison == null || state.isEmpty()) return false;
        float tick = caster.level().getGameTime() - state.getLong("Start") + partial;
        if (tick < 0 || tick >= 72) return false;
        // Even an immune hit sends an empty target array at contact.
        if (tick >= 12 && !state.contains("Targets", Tag.TAG_INT_ARRAY)) tick = 11;
        PoseStack stack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        int[] targets = state.getIntArray("Targets");
        boolean drawn = false;
        if (tick < 20) {
            Cage cage = tick >= 12 && targets.length == 0 ? immune : prison;
            var sites = state.getList("Sites", Tag.TAG_COMPOUND);
            for (int i = 0; i < sites.size(); i++) {
                CompoundTag site = sites.getCompound(i);
                int index = site.getInt("Index");
                Vec3 p = new Vec3(site.getDouble("X"), site.getDouble("Y"), site.getDouble("Z"));
                if (!event.getFrustum().isVisible(new AABB(p, p).inflate(4))) continue;
                stack.pushPose();
                stack.translate(p.x - camera.x, p.y - camera.y, p.z - camera.z);
                stack.mulPose(Axis.YP.rotation((float) Math.atan2(state.getDouble("Z") - p.z, p.x - state.getDouble("X"))));
                stack.scale(0.0625F, 0.0625F, 0.0625F);
                renderSite(stack, buffers, cage.sites[index], index < 3 ? cage.east : cage.west, tick,
                        particles == ParticleStatus.ALL || particles == ParticleStatus.DECREASED && index % 2 == 0);
                stack.popPose();
                drawn = true;
            }
        }
        if (tick < 12) return drawn;
        for (int id : targets) {
            Entity target = caster.level().getEntity(id);
            if (target == null || !target.isAlive() || !event.getFrustum().isVisible(target.getBoundingBox().inflate(1))) continue;
            Vec3 feet = target.getPosition(partial);
            stack.pushPose();
            stack.translate(feet.x - camera.x, feet.y - camera.y, feet.z - camera.z);
            stack.mulPose(Axis.YP.rotation((float) Math.atan2(camera.x - feet.x, camera.z - feet.z)));
            stack.scale(0.0625F, 0.0625F, 0.0625F);
            float size = Math.min(target.getBbWidth() / 0.6F, target.getBbHeight() / 1.8F);
            float offset = target.getBbWidth() * 8 + size;
            clasp(stack, buffers, left, offset, size, tick - 12);
            clasp(stack, buffers, right, -offset, size, tick - 12);
            stack.popPose();
            drawn = true;
        }
        return drawn;
    }

    private static void renderSite(PoseStack stack, MultiBufferSource buffers, Site site, Bone arc, float tick, boolean debris) {
        if (tick > 0 && tick < 16) {
            stack.pushPose();
            stack.translate(0, 0.32, 0);
            transform(stack, arc, tick);
            for (int angle = -14; angle <= 14; angle += 14) {
                stack.pushPose();
                stack.translate(-64, 0, 0);
                stack.mulPose(Axis.YP.rotationDegrees(angle));
                stack.translate(64, 0, 0);
                stack.mulPose(Axis.YP.rotationDegrees(90));
                stack.mulPose(Axis.XP.rotationDegrees(-90));
                quad(stack, buffers.getBuffer(RIBBON), 9, 1.5F, 0xE4DBBC, 0.95F);
                stack.popPose();
            }
            stack.popPose();
        }
        if (sample(site.rift.scale(), tick).x > 0) {
            stack.pushPose();
            transform(stack, site.rift, tick);
            stack.translate(-10, 0.45, 0);
            stack.mulPose(Axis.XP.rotationDegrees(-90));
            quad(stack, buffers.getBuffer(RIBBON), 12, 2.5F, 0x676255, 1);
            stack.translate(0, 0, 0.08);
            quad(stack, buffers.getBuffer(RIBBON), 10, 0.8F, 0xE4DBBC, 1);
            stack.popPose();
        }
        if (tick < 12) return;
        stack.pushPose();
        stack.mulPose(Axis.YP.rotationDegrees(180));
        transform(stack, site.rib, tick);
        stack.translate(0, 19, 0);
        quad(stack, buffers.getBuffer(CURVED_BONE), 11, 20, 0xFFFFFF, 1);
        stack.popPose();
        if (debris && tick < 18) {
            stack.pushPose();
            transform(stack, site.splinter, tick);
            quad(stack, buffers.getBuffer(RIBBON), 3, 1.3F, 0xE4DBBC, 1);
            stack.popPose();
        }
    }

    private static void clasp(PoseStack stack, MultiBufferSource buffers, Bone bone, float offset, float size, float elapsed) {
        stack.pushPose();
        stack.translate(offset, 0, 0);
        stack.scale(size, size, size);
        transform(stack, bone, elapsed);
        stack.translate(0, 4, 0);
        if (offset > 0) stack.mulPose(Axis.YP.rotationDegrees(180));
        quad(stack, buffers.getBuffer(CURVED_BONE), 3, 4.5F, 0xFFFFFF, 1);
        stack.popPose();
    }
}
