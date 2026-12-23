package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerIdentity.Arms;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidArmorModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.HumanoidMobRenderer;
import net.minecraft.client.renderer.entity.layers.HumanoidArmorLayer;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.neoforged.neoforge.common.ItemAbilities;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

public final class TravelerRenderer extends HumanoidMobRenderer<TravelerEntity, TravelerModel> {
    private static final ResourceLocation CLASSIC_FALLBACK = ResourceLocation.withDefaultNamespace("textures/entity/player/wide/steve.png");
    private static final ResourceLocation SLIM_FALLBACK = ResourceLocation.withDefaultNamespace("textures/entity/player/slim/alex.png");
    private final TravelerModel classicModel;
    private final TravelerModel slimModel;
    private final Set<ResourceLocation> missingTextures = new HashSet<>();

    public TravelerRenderer(EntityRendererProvider.Context context) {
        this(context, new TravelerWhirlwindAnimation(context.getResourceManager()),
                new TravelerBrutalStrikeAnimation(context.getResourceManager()),
                new TravelerArmorBreakAnimation(context.getResourceManager()),
                new TravelerGrandmasterAnimation(context.getResourceManager()),
                new TravelerWarStompAnimation(context.getResourceManager()),
                new TravelerEarthshatterAnimation(context.getResourceManager()),
                new TravelerAerialShotAnimation(context.getResourceManager()));
    }

    private TravelerRenderer(EntityRendererProvider.Context context, TravelerWhirlwindAnimation whirlwind,
            TravelerBrutalStrikeAnimation brutalStrike, TravelerArmorBreakAnimation armorBreak,
            TravelerGrandmasterAnimation grandmaster, TravelerWarStompAnimation warStomp,
            TravelerEarthshatterAnimation earthshatter, TravelerAerialShotAnimation aerialShot) {
        super(context, new TravelerModel(context.bakeLayer(ModelLayers.PLAYER), false, whirlwind, brutalStrike,
                armorBreak, grandmaster, warStomp, earthshatter, aerialShot,
                context.getResourceManager()), 0.5F);
        classicModel = model;
        slimModel = new TravelerModel(context.bakeLayer(ModelLayers.PLAYER_SLIM), true, whirlwind, brutalStrike,
                armorBreak, grandmaster, warStomp, earthshatter, aerialShot,
                context.getResourceManager());
        layers.removeIf(layer -> layer instanceof ItemInHandLayer<?, ?>);
        addLayer(new TravelerItemInHandLayer(this, context.getItemInHandRenderer()));
        addLayer(new HumanoidArmorLayer<>(this,
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_INNER_ARMOR)),
                new HumanoidArmorModel<>(context.bakeLayer(ModelLayers.PLAYER_OUTER_ARMOR)),
                context.getModelManager()));
        addLayer(new TravelerWhirlwindLayer(this, context.getEntityRenderDispatcher()));
        if (com.traveler.compat.TravelerCurios.isLoaded()) {
            TravelerCuriosRenderer.addLayer(this);
        }
    }

    TravelerModel modelFor(TravelerEntity entity) {
        return entity.getArms() == Arms.SLIM ? slimModel : classicModel;
    }

    @Override
    public void render(TravelerEntity entity, float entityYaw, float partialTick, PoseStack poseStack,
            MultiBufferSource buffers, int packedLight) {
        model = modelFor(entity);
        model.setAllVisible(true);
        model.crouching = entity.isCrouching();
        model.setBerserkerSkill(entity, partialTick);
        boolean berserkerCasting = model.isBerserkerSkillAnimating();
        boolean aerialShotCasting = !berserkerCasting && entity.isAerialShotCasting();
        boolean earthshatterCasting = !berserkerCasting && !aerialShotCasting && entity.isEarthshatterCasting();
        boolean warStompCasting = !berserkerCasting && !aerialShotCasting && !earthshatterCasting && entity.isWarStompCasting();
        boolean grandmasterCasting = !berserkerCasting && !aerialShotCasting && !earthshatterCasting && !warStompCasting && entity.isGrandmasterCasting();
        boolean armorBreakCasting = !berserkerCasting && !aerialShotCasting && !earthshatterCasting && !warStompCasting && entity.isArmorBreakCasting();
        boolean brutalStrikeCasting = !berserkerCasting && !aerialShotCasting && !earthshatterCasting && !warStompCasting && entity.isBrutalStrikeCasting();
        boolean mirrored = entity.getMainArm() == HumanoidArm.LEFT;
        model.setAerialShotTick(aerialShotCasting ? entity.getAerialShotAnimationTick(partialTick) : -1.0F, mirrored);
        model.setEarthshatterTick(earthshatterCasting ? entity.getEarthshatterAnimationTick(partialTick) : -1.0F, mirrored);
        model.setWarStompTick(warStompCasting ? entity.getWarStompAnimationTick(partialTick) : -1.0F);
        model.setGrandmasterTick(grandmasterCasting ? entity.getGrandmasterAnimationTick(partialTick) : -1.0F, mirrored);
        model.setArmorBreakTick(!grandmasterCasting && armorBreakCasting
                ? entity.getArmorBreakAnimationTick(partialTick) : -1.0F, mirrored);
        model.setBrutalStrikeTick(!grandmasterCasting && !armorBreakCasting && brutalStrikeCasting
                ? entity.getBrutalStrikeAnimationTick(partialTick) : -1.0F, mirrored);
        model.setWhirlwindTick(!berserkerCasting && !aerialShotCasting && !earthshatterCasting && !warStompCasting && !grandmasterCasting
                && !armorBreakCasting && !brutalStrikeCasting && entity.isWhirlwindCasting()
                ? entity.getWhirlwindAnimationTick(partialTick) : -1.0F, mirrored);
        HumanoidModel.ArmPose mainHandPose = armPose(entity, InteractionHand.MAIN_HAND);
        HumanoidModel.ArmPose offHandPose = armPose(entity, InteractionHand.OFF_HAND);
        model.rightArmPose = entity.getMainArm() == HumanoidArm.RIGHT ? mainHandPose : offHandPose;
        model.leftArmPose = entity.getMainArm() == HumanoidArm.LEFT ? mainHandPose : offHandPose;
        // The armour layer reads getItemBySlot, so cosmetics are swapped in only for its pass.
        TravelerEntity.beginCosmeticRender();
        try {
            super.render(entity, entityYaw, partialTick, poseStack, buffers, packedLight);
        } finally {
            TravelerEntity.endCosmeticRender();
        }
    }

    @Override
    protected void setupRotations(TravelerEntity entity, PoseStack poseStack, float bob, float yBodyRot,
            float partialTick, float scale) {
        if (model.isBerserkerSkillAnimating()) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getBerserkerSkillYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            if (!com.traveler.entity.TravelerMounts.isRiding(entity)) {
                poseStack.mulPose(Axis.YP.rotationDegrees(model.berserkerRootYaw()));
            }
            return;
        }
        if (model.aerialShotTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getAerialShotYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            return;
        }
        if (model.earthshatterTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getEarthshatterYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            return;
        }
        if (model.warStompTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getWarStompYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            return;
        }
        if (model.grandmasterTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getGrandmasterYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            poseStack.mulPose(Axis.YP.rotationDegrees(model.grandmasterRootYaw()));
            return;
        }
        if (model.armorBreakTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getArmorBreakYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            poseStack.mulPose(Axis.YP.rotationDegrees(model.armorBreakRootYaw()));
            return;
        }
        if (model.brutalStrikeTick() >= 0.0F) {
            float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getBrutalStrikeYaw();
            super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
            poseStack.mulPose(Axis.YP.rotationDegrees(model.brutalStrikeRootYaw()));
            return;
        }
        if (model.whirlwindTick() < 0.0F) {
            super.setupRotations(entity, poseStack, bob, yBodyRot, partialTick, scale);
            return;
        }
        Matrix4f beforeRotation = new Matrix4f(poseStack.last().pose());
        float castingYaw = isMenuPreview(entity) ? yBodyRot : entity.getWhirlwindYaw();
        super.setupRotations(entity, poseStack, bob, castingYaw, partialTick, scale);
        // This stack precedes the vanilla model-axis flips, so the exported cumulative Y keeps its sign.
        poseStack.mulPose(Axis.YP.rotationDegrees(model.whirlwindRootYaw()));
        model.setWhirlwindBillboardRotation(beforeRotation.invert().mul(poseStack.last().pose())
                .getUnnormalizedRotation(new Quaternionf()));
    }

    static boolean isMenuPreview(TravelerEntity entity) {
        return Minecraft.getInstance().screen instanceof TravelerScreen screen && screen.isPreviewing(entity);
    }

    private static HumanoidModel.ArmPose armPose(TravelerEntity entity, InteractionHand hand) {
        ItemStack stack = entity.getItemInHand(hand);
        if (entity.isUsingItem() && entity.getUsedItemHand() == hand) {
            if (stack.canPerformAction(ItemAbilities.SHIELD_BLOCK)) {
                return HumanoidModel.ArmPose.BLOCK;
            }
            if (stack.getUseAnimation() == UseAnim.BOW) {
                return HumanoidModel.ArmPose.BOW_AND_ARROW;
            }
            if (stack.getUseAnimation() == UseAnim.CROSSBOW) {
                return HumanoidModel.ArmPose.CROSSBOW_CHARGE;
            }
        }
        if (stack.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(stack)) {
            return HumanoidModel.ArmPose.CROSSBOW_HOLD;
        }
        return stack.isEmpty() ? HumanoidModel.ArmPose.EMPTY : HumanoidModel.ArmPose.ITEM;
    }

    @Override
    public ResourceLocation getTextureLocation(TravelerEntity entity) {
        ResourceLocation texture = entity.getSkinTexture();
        if (Minecraft.getInstance().getResourceManager().getResource(texture).isPresent()) {
            return texture;
        }
        if (missingTextures.add(texture)) {
            TravelerMod.LOGGER.warn("Missing traveler texture {} for skin {}; rendering local fallback without changing identity",
                    texture, entity.getSkinId());
        }
        return entity.getArms() == Arms.SLIM ? SLIM_FALLBACK : CLASSIC_FALLBACK;
    }

    @Override
    protected boolean shouldShowName(TravelerEntity entity) {
        if (Minecraft.getInstance().screen instanceof TravelerScreen screen && screen.isPreviewing(entity)) {
            return false;
        }
        return super.shouldShowName(entity)
                || (entity == entityRenderDispatcher.crosshairPickEntity && Minecraft.renderNames()
                        && !entity.isInvisible() && !entity.isVehicle());
    }
}
