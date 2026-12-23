package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerFishingHook;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

public final class TravelerFishingHookRenderer extends EntityRenderer<TravelerFishingHook> {
    private static final ResourceLocation TEXTURE = ResourceLocation.withDefaultNamespace("textures/entity/fishing_hook.png");

    public TravelerFishingHookRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public void render(TravelerFishingHook hook, float yaw, float partialTick, PoseStack pose,
            MultiBufferSource buffers, int light) {
        if (!(hook.getOwner() instanceof TravelerEntity traveler)) return;
        pose.pushPose();
        pose.scale(0.5F, 0.5F, 0.5F);
        pose.mulPose(entityRenderDispatcher.cameraOrientation());
        VertexConsumer bobber = buffers.getBuffer(RenderType.entityCutout(TEXTURE));
        vertex(bobber, pose.last(), light, -0.5F, -0.5F, 0, 1);
        vertex(bobber, pose.last(), light, 0.5F, -0.5F, 1, 1);
        vertex(bobber, pose.last(), light, 0.5F, 0.5F, 1, 0);
        vertex(bobber, pose.last(), light, -0.5F, 0.5F, 0, 0);
        pose.popPose();
        super.render(hook, yaw, partialTick, pose, buffers, light);
    }

    static void renderLine(TravelerEntity traveler, org.joml.Matrix4f itemTransform,
            MultiBufferSource buffers, float partialTick) {
        TravelerFishingHook hook = traveler.level().getEntitiesOfClass(TravelerFishingHook.class,
                traveler.getBoundingBox().inflate(12.0), candidate -> candidate.getOwner() == traveler
                        && candidate.isAlive()).stream().findFirst().orElse(null);
        if (hook == null) return;
        org.joml.Vector3f tip = itemTransform.transformPosition(new org.joml.Vector3f(14.5F / 16.0F, 14.5F / 16.0F, 0.5F));
        Vec3 camera = net.minecraft.client.Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
        Vec3 start = hook.getPosition(partialTick).add(0, 0.25, 0).subtract(camera);
        Vec3 delta = new Vec3(tip.x(), tip.y(), tip.z()).subtract(start);
        VertexConsumer line = buffers.getBuffer(RenderType.lineStrip());
        for (int i = 0; i <= 16; i++) {
            float t = i / 16.0F;
            float next = (i + 1) / 16.0F;
            Vec3 point = curve(delta, t);
            Vec3 normal = curve(delta, next).subtract(point).normalize();
            line.addVertex((float)(start.x + point.x), (float)(start.y + point.y), (float)(start.z + point.z))
                    .setColor(0xFF181818).setNormal((float)normal.x, (float)normal.y, (float)normal.z);
        }
    }

    private static Vec3 curve(Vec3 delta, float t) {
        return new Vec3(delta.x * t, delta.y * (t * t + t) * 0.5, delta.z * t);
    }

    private static void vertex(VertexConsumer consumer, PoseStack.Pose pose, int light,
            float x, float y, float u, float v) {
        consumer.addVertex(pose, x, y, 0).setColor(-1).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, 0, 1, 0);
    }

    @Override
    public ResourceLocation getTextureLocation(TravelerFishingHook hook) {
        return TEXTURE;
    }
}
