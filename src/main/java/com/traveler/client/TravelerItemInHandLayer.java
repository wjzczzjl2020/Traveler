package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.traveler.entity.TravelerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

final class TravelerItemInHandLayer extends ItemInHandLayer<TravelerEntity, TravelerModel> {
    private final ItemInHandRenderer itemRenderer;
    private float partialTick;

    TravelerItemInHandLayer(RenderLayerParent<TravelerEntity, TravelerModel> renderer,
            ItemInHandRenderer itemRenderer) {
        super(renderer, itemRenderer);
        this.itemRenderer = itemRenderer;
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffers, int packedLight, TravelerEntity entity,
            float limbSwing, float limbSwingAmount, float partialTick, float ageInTicks, float netHeadYaw,
            float headPitch) {
        this.partialTick = partialTick;
        super.render(poseStack, buffers, packedLight, entity, limbSwing, limbSwingAmount, partialTick, ageInTicks,
                netHeadYaw, headPitch);
    }

    @Override
    protected void renderArmWithItem(LivingEntity living, ItemStack stack, ItemDisplayContext context,
            HumanoidArm arm, PoseStack poseStack, MultiBufferSource buffers, int packedLight) {
        if (!(living instanceof TravelerEntity entity) || stack.isEmpty()) {
            super.renderArmWithItem(living, stack, context, arm, poseStack, buffers, packedLight);
            return;
        }
        boolean berserker = entity.getBerserkerSkillId() != 0
                && com.traveler.entity.TravelerCombat.isBerserkerWeapon(stack);
        float tick = getParentModel().armorBreakTick();
        boolean fishingRod = stack.canPerformAction(net.neoforged.neoforge.common.ItemAbilities.FISHING_ROD_CAST);
        if ((arm != entity.getMainArm() && !berserker)
                || (tick < 0.0F && !entity.isGrandmasterActive() && !fishingRod && !berserker)) {
            super.renderArmWithItem(living, stack, context, arm, poseStack, buffers, packedLight);
            return;
        }
        boolean leftHand = arm == HumanoidArm.LEFT;
        BakedModel bakedModel = Minecraft.getInstance().getItemRenderer()
                .getModel(stack, entity.level(), entity, entity.getId() + context.ordinal());
        PoseStack itemPose = new PoseStack();
        net.neoforged.neoforge.client.ClientHooks.handleCameraTransforms(itemPose, bakedModel, context, leftHand);
        itemPose.translate(-0.5F, -0.5F, -0.5F);
        poseStack.pushPose();
        getParentModel().translateToHand(arm, poseStack);
        poseStack.mulPose(Axis.XP.rotationDegrees(-90.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        poseStack.translate((leftHand ? -1.0F : 1.0F) / 16.0F, 0.125F, -0.625F);
        if (tick >= 0.0F && stack.is(ItemTags.SWORDS)) {
            Vector3f grip = itemPose.last().pose().transformPosition(new Vector3f(0.25F, 0.25F, 0.5F));
            Vector3f blade = itemPose.last().pose().transformDirection(new Vector3f(1.0F, 1.0F, 0.0F)).normalize();
            float weight = Mth.clamp(Math.min(tick / 2.0F, (16.0F - tick) / 7.0F), 0.0F, 1.0F);
            // The source thrust advances the arm's +Y; vanilla's held sword points across that axis.
            Quaternionf correction = new Quaternionf().slerp(
                    new Quaternionf().rotationTo(blade, new Vector3f(0.0F, 0.0F, -1.0F)), weight);
            poseStack.translate(grip.x(), grip.y(), grip.z());
            poseStack.mulPose(correction);
            poseStack.translate(-grip.x(), -grip.y(), -grip.z());
        }
        if (entity.isGrandmasterActive() && !TravelerRenderer.isMenuPreview(entity)) {
            TravelerGrandmasterEffects.captureWeapon(entity,
                    new Matrix4f(poseStack.last().pose()).mul(itemPose.last().pose()), partialTick);
        }
        if (fishingRod && !TravelerRenderer.isMenuPreview(entity)) {
            TravelerFishingHookRenderer.renderLine(entity,
                    new Matrix4f(poseStack.last().pose()).mul(itemPose.last().pose()), buffers, partialTick);
        }
        if (berserker && !TravelerRenderer.isMenuPreview(entity)) {
            TravelerBerserkerEffects.captureWeapon(entity, arm,
                    new Matrix4f(poseStack.last().pose()).mul(itemPose.last().pose()), partialTick);
        }
        itemRenderer.renderItem(entity, stack, context, leftHand, poseStack, buffers, packedLight);
        poseStack.popPose();
    }
}
