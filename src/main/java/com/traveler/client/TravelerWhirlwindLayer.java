package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import org.joml.Vector3f;

final class TravelerWhirlwindLayer extends RenderLayer<TravelerEntity, TravelerModel> {
    private static final ResourceLocation ARC = effect("whirlwind_arc.png");
    private static final ResourceLocation RING = effect("whirlwind_ring.png");
    private static final ResourceLocation DUST = effect("whirlwind_dust.png");
    private static final float[][] DUST_INSTANCES = {
            {4.5F, -5.0F, 1.2F, -2.0F, -0.13F},
            {5.0F, 4.0F, 1.1F, 3.0F, 0.13F},
            {5.5F, -1.0F, 0.9F, 6.0F, -0.13F},
            {6.0F, 5.0F, 1.0F, -5.0F, 0.13F}
    };
    private final EntityRenderDispatcher dispatcher;

    TravelerWhirlwindLayer(RenderLayerParent<TravelerEntity, TravelerModel> renderer, EntityRenderDispatcher dispatcher) {
        super(renderer);
        this.dispatcher = dispatcher;
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, TravelerEntity entity,
            float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        float tick = getParentModel().whirlwindTick();
        if (tick < 0.0F || !entity.isAlive() || entity.isInvisible() || TravelerRenderer.isMenuPreview(entity)) {
            return;
        }
        if (tick >= 4.0F && tick < 10.0F) {
            int frame = tick < 5.0F ? 0 : tick < 7.0F ? 1 : tick < 8.5F ? 2 : 3;
            float opacity = tick < 8.5F ? 1.0F : (10.0F - tick) / 1.5F;
            float leadingDegrees = 15.0F + frame * 90.0F;
            float leading = (getParentModel().whirlwindMirrored() ? 180.0F - leadingDegrees : leadingDegrees) * Mth.DEG_TO_RAD;
            renderPlane(poseStack, buffers, ARC, frame, 14.0F, leading - mainHandAngle(entity), opacity,
                    getParentModel().whirlwindMirrored());
        }
        if (entity.isWhirlwindImpact() && tick >= 6.0F && tick < 9.0F) {
            int frame = tick < 6.5F ? 0 : tick < 7.0F ? 1 : tick < 8.0F ? 2 : 3;
            float opacity = tick < 8.0F ? 1.0F : 9.0F - tick;
            renderPlane(poseStack, buffers, RING, frame, 0.35F, 0.0F, opacity, getParentModel().whirlwindMirrored());
        }
        renderDust(poseStack, buffers, packedLight, tick);
    }

    private float mainHandAngle(TravelerEntity entity) {
        HumanoidArm arm = entity.getMainArm();
        PoseStack handPose = new PoseStack();
        getParentModel().translateToHand(arm, handPose);
        handPose.mulPose(Axis.XP.rotationDegrees(-90.0F));
        handPose.mulPose(Axis.YP.rotationDegrees(180.0F));
        handPose.translate((arm == HumanoidArm.LEFT ? -1.0F : 1.0F) / 16.0F, 0.125F, -0.625F);
        Vector3f grip = handPose.last().pose().transformPosition(new Vector3f());
        return (float) Math.atan2(grip.z(), grip.x());
    }

    private static void renderPlane(PoseStack poseStack, MultiBufferSource buffers, ResourceLocation texture,
            int frame, float height, float rotation, float opacity, boolean mirrored) {
        poseStack.pushPose();
        poseStack.translate(0.0F, (24.0F - height) / 16.0F, 0.0F);
        // Positive matrix Y rotation decreases atan2(z, x), including the PNG's baked frame angle.
        poseStack.mulPose(Axis.YP.rotation(rotation));
        // The supplied last frames fall below entityTranslucent's 0.1 alpha cutoff.
        VertexConsumer vertices = buffers.getBuffer(TravelerSummonEffects.spellLayer(texture));
        PoseStack.Pose pose = poseStack.last();
        float u0 = (frame + (mirrored ? 1 : 0)) / 4.0F;
        float u1 = (frame + (mirrored ? 0 : 1)) / 4.0F;
        vertex(vertices, pose, -3.0F, 0.0F, -3.0F, u0, 0.0F, opacity, LightTexture.FULL_BRIGHT, 0.0F, -1.0F, 0.0F);
        vertex(vertices, pose, -3.0F, 0.0F, 3.0F, u0, 1.0F, opacity, LightTexture.FULL_BRIGHT, 0.0F, -1.0F, 0.0F);
        vertex(vertices, pose, 3.0F, 0.0F, 3.0F, u1, 1.0F, opacity, LightTexture.FULL_BRIGHT, 0.0F, -1.0F, 0.0F);
        vertex(vertices, pose, 3.0F, 0.0F, -3.0F, u1, 0.0F, opacity, LightTexture.FULL_BRIGHT, 0.0F, -1.0F, 0.0F);
        poseStack.popPose();
    }

    private void renderDust(PoseStack poseStack, MultiBufferSource buffers, int packedLight, float tick) {
        ParticleStatus particles = Minecraft.getInstance().options.particles().get();
        if (particles == ParticleStatus.MINIMAL) {
            return;
        }
        for (int index = 0; index < DUST_INSTANCES.length; index++) {
            if (particles == ParticleStatus.DECREASED && index % 2 != 0) {
                continue;
            }
            float[] instance = DUST_INSTANCES[index];
            float age = tick - instance[0];
            if (age < 0.0F || age >= 5.0F) {
                continue;
            }
            int frame = (int) (age / 1.25F);
            float opacity = age < 3.75F ? 1.0F : (5.0F - age) / 1.25F;
            poseStack.pushPose();
            float side = getParentModel().whirlwindMirrored() ? -1.0F : 1.0F;
            poseStack.translate(side * (instance[1] + instance[4] * age) / 16.0F,
                    (24.0F - instance[2] - 0.1F * age) / 16.0F, instance[3] / 16.0F);
            // Undo the renderer's model flips and root rotation only after placing the root-relative sprite.
            poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
            poseStack.mulPose(getParentModel().whirlwindBillboardRotation());
            poseStack.mulPose(dispatcher.cameraOrientation());
            VertexConsumer vertices = buffers.getBuffer(TravelerSummonEffects.spellLayer(DUST));
            PoseStack.Pose pose = poseStack.last();
            float u0 = frame / 4.0F;
            float u1 = (frame + 1) / 4.0F;
            vertex(vertices, pose, -0.1F, 0.1F, 0.0F, u0, 0.0F, opacity, packedLight, 0.0F, 0.0F, 1.0F);
            vertex(vertices, pose, -0.1F, -0.1F, 0.0F, u0, 1.0F, opacity, packedLight, 0.0F, 0.0F, 1.0F);
            vertex(vertices, pose, 0.1F, -0.1F, 0.0F, u1, 1.0F, opacity, packedLight, 0.0F, 0.0F, 1.0F);
            vertex(vertices, pose, 0.1F, 0.1F, 0.0F, u1, 0.0F, opacity, packedLight, 0.0F, 0.0F, 1.0F);
            poseStack.popPose();
        }
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, float x, float y, float z,
            float u, float v, float opacity, int packedLight, float normalX, float normalY, float normalZ) {
        vertices.addVertex(pose, x, y, z).setColor(1.0F, 1.0F, 1.0F, opacity).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(packedLight).setNormal(pose, normalX, normalY, normalZ);
    }

    private static ResourceLocation effect(String file) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/" + file);
    }
}
