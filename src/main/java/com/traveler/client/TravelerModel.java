package com.traveler.client;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMounts;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import org.joml.Quaternionf;

final class TravelerModel extends PlayerModel<TravelerEntity> {
    private final ModelPart root;
    private final TravelerWhirlwindAnimation whirlwind;
    private final TravelerBrutalStrikeAnimation brutalStrike;
    private final TravelerArmorBreakAnimation armorBreak;
    private final TravelerGrandmasterAnimation grandmaster;
    private final TravelerWarStompAnimation warStomp;
    private final TravelerEarthshatterAnimation earthshatter;
    private final TravelerAerialShotAnimation aerialShot;
    private final TravelerBedrockAnimation summon;
    private final TravelerBedrockAnimation swarm;
    private final TravelerBedrockAnimation siphon;
    private final TravelerBedrockAnimation rain;
    private final TravelerBedrockAnimation prison, deadReturn;
    private final TravelerBedrockAnimation shadow;
    private final TravelerBedrockAnimation frost;
    private final TravelerBedrockAnimation frostCone;
    private final TravelerBedrockAnimation frostTomb;
    private final TravelerBedrockAnimation frostTombSelf;
    private final TravelerBedrockAnimation frostLance;
    private final TravelerBedrockAnimation frostBlizzard;
    private final TravelerBedrockAnimation frostSpikes;
    private final TravelerBedrockAnimation frostGlacier;
    private final TravelerBerserkerAnimation berserker;
    private TravelerBedrockAnimation berserkerAnimation;
    private float berserkerTick = -1.0F;
    private float aerialShotTick = -1.0F;
    private float earthshatterTick = -1.0F;
    private float warStompTick = -1.0F;
    private float grandmasterTick = -1.0F;
    private float whirlwindTick = -1.0F;
    private float brutalStrikeTick = -1.0F;
    private float armorBreakTick = -1.0F;
    private boolean mirrored;
    private final Quaternionf whirlwindBillboardRotation = new Quaternionf();

    TravelerModel(ModelPart root, boolean slim, TravelerWhirlwindAnimation whirlwind,
            TravelerBrutalStrikeAnimation brutalStrike, TravelerArmorBreakAnimation armorBreak,
            TravelerGrandmasterAnimation grandmaster, TravelerWarStompAnimation warStomp,
            TravelerEarthshatterAnimation earthshatter, TravelerAerialShotAnimation aerialShot,
            net.minecraft.server.packs.resources.ResourceManager resources) {
        super(root, slim);
        this.root = root;
        this.whirlwind = whirlwind;
        this.brutalStrike = brutalStrike;
        this.armorBreak = armorBreak;
        this.grandmaster = grandmaster;
        this.warStomp = warStomp;
        this.earthshatter = earthshatter;
        this.aerialShot = aerialShot;
        this.berserker = new TravelerBerserkerAnimation(resources, slim);
        String necromancer = slim ? "traveler_necromancer_slim.animation.json" : "traveler_necromancer_classic.animation.json";
        this.summon = new TravelerBedrockAnimation(resources, necromancer, "animation.traveler.necromancer.undead_servants");
        this.swarm = new TravelerBedrockAnimation(resources, necromancer, "animation.traveler.necromancer.plague_swarm");
        String blood = slim ? "traveler_necromancer_blood_slim.animation.json" : "traveler_necromancer_blood_classic.animation.json";
        this.siphon = new TravelerBedrockAnimation(resources, blood, "animation.traveler.necromancer.blood_siphon");
        this.rain = new TravelerBedrockAnimation(resources, blood, "animation.traveler.necromancer.blood_rain");
        String bone = slim ? "traveler_necromancer_bone_slim.animation.json" : "traveler_necromancer_bone_classic.animation.json";
        this.prison = new TravelerBedrockAnimation(resources, bone, "animation.traveler.necromancer.bone_prison");
        this.deadReturn = new TravelerBedrockAnimation(resources, bone, "animation.traveler.necromancer.return_of_the_dead");
        this.shadow = new TravelerBedrockAnimation(resources, slim ? "traveler_necromancer_shadow_slim.animation.json"
                : "traveler_necromancer_shadow_classic.animation.json", "animation.traveler.necromancer.shadow_bolt");
        this.frost = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_slim.animation.json"
                : "traveler_frost_classic.animation.json", "animation.traveler.frost.ice_shard");
        this.frostCone = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_cone_slim.animation.json"
                : "traveler_frost_cone_classic.animation.json", "animation.traveler.frost.ice_cone");
        String tomb = slim ? "traveler_frost_tomb_slim.animation.json" : "traveler_frost_tomb_classic.animation.json";
        this.frostTomb = new TravelerBedrockAnimation(resources, tomb, "animation.traveler.frost.frost_tomb");
        this.frostTombSelf = new TravelerBedrockAnimation(resources, tomb, "animation.traveler.frost.frost_tomb_self");
        this.frostLance = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_lance_slim.animation.json"
                : "traveler_frost_lance_classic.animation.json", "animation.traveler.frost.ice_lance");
        this.frostBlizzard = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_blizzard_slim.animation.json"
                : "traveler_frost_blizzard_classic.animation.json", "animation.traveler.frost.blizzard");
        this.frostSpikes = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_spikes_slim.animation.json"
                : "traveler_frost_spikes_classic.animation.json", "animation.traveler.frost.ice_spikes");
        this.frostGlacier = new TravelerBedrockAnimation(resources, slim ? "traveler_frost_glacier_slim.animation.json"
                : "traveler_frost_glacier_classic.animation.json", "animation.traveler.frost.glacier_shatter");
    }

    net.minecraft.world.phys.Vec3 siphonAnchor(TravelerEntity entity, float tick, float partial, boolean chest) {
        return spellAnchor(entity, tick, partial, chest, siphon);
    }

    net.minecraft.world.phys.Vec3 shadowAnchor(TravelerEntity entity, float tick, float partial) {
        return spellAnchor(entity, tick, partial, false, shadow);
    }

    net.minecraft.world.phys.Vec3 frostAnchor(TravelerEntity entity, float tick, float partial) {
        return spellAnchor(entity, tick, partial, false, frost);
    }

    private net.minecraft.world.phys.Vec3 spellAnchor(TravelerEntity entity, float tick, float partial, boolean chest,
            TravelerBedrockAnimation animation) {
        boolean left = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
        boolean slim = entity.getArms() == com.traveler.entity.TravelerIdentity.Arms.SLIM;
        ModelPart part = chest ? body : left ? leftArm : rightArm;
        var saved = part.storePose();
        animation.apply(part, chest ? "body" : "right_arm", tick, left);
        if (chest && TravelerMounts.isRiding(entity)) part.xRot *= 0.6F;
        float yaw = net.minecraft.util.Mth.rotLerp(partial, entity.yBodyRotO, entity.yBodyRot);
        var pose = new com.mojang.blaze3d.vertex.PoseStack();
        pose.mulPose(com.mojang.math.Axis.YP.rotationDegrees(180 - yaw));
        float scale = entity.getScale();
        pose.scale(-scale, -scale, scale);
        pose.translate(0, -1.501, 0);
        part.translateAndRotate(pose);
        part.loadPose(saved);
        float x = chest ? 0.1F : (slim ? -0.5F : -1F) * (left ? -1 : 1);
        float y = chest ? 4 : animation == shadow || animation == frost ? 10 : 9.85F;
        var offset = pose.last().pose().transformPosition(new org.joml.Vector3f(x, y, chest ? -2.48F : 0).div(16));
        if (animation == shadow || animation == frost) {
            offset.add(new org.joml.Vector3f(0, 0, 0.15F * scale).rotateY(-yaw * net.minecraft.util.Mth.DEG_TO_RAD));
        }
        return entity.getPosition(partial).add(offset.x, offset.y, offset.z);
    }

    void setBerserkerSkill(TravelerEntity entity, float partialTick) {
        if (TravelerBerserkerAnimation.isActive(entity)) {
            berserkerAnimation = berserker.animation(entity);
            berserkerTick = berserker.tick(entity, partialTick);
        } else {
            berserkerAnimation = null;
            berserkerTick = -1.0F;
        }
    }

    boolean isBerserkerSkillAnimating() {
        return berserkerTick >= 0.0F;
    }

    float berserkerRootYaw() {
        return berserkerAnimation.rootYaw(berserkerTick);
    }

    void setAerialShotTick(float tick, boolean mirrored) {
        aerialShotTick = tick >= 0.0F && tick < TravelerAerialShotAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float aerialShotTick() {
        return aerialShotTick;
    }

    void setEarthshatterTick(float tick, boolean mirrored) {
        earthshatterTick = tick >= 0.0F && tick < TravelerEarthshatterAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float earthshatterTick() {
        return earthshatterTick;
    }

    void setWarStompTick(float tick) {
        warStompTick = tick >= 0.0F && tick < TravelerWarStompAnimation.LENGTH_TICKS ? tick : -1.0F;
    }

    float warStompTick() {
        return warStompTick;
    }

    void setGrandmasterTick(float tick, boolean mirrored) {
        grandmasterTick = tick >= 0.0F && tick < TravelerGrandmasterAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float grandmasterTick() {
        return grandmasterTick;
    }

    float grandmasterRootYaw() {
        return grandmaster.rootYaw(grandmasterTick) * (mirrored ? -1.0F : 1.0F);
    }

    void setBrutalStrikeTick(float tick, boolean mirrored) {
        brutalStrikeTick = tick >= 0.0F && tick < TravelerBrutalStrikeAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float brutalStrikeTick() {
        return brutalStrikeTick;
    }

    float brutalStrikeRootYaw() {
        return brutalStrike.rootYaw(brutalStrikeTick) * (mirrored ? -1.0F : 1.0F);
    }

    void setArmorBreakTick(float tick, boolean mirrored) {
        armorBreakTick = tick >= 0.0F && tick < TravelerArmorBreakAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float armorBreakTick() {
        return armorBreakTick;
    }

    float armorBreakRootYaw() {
        return armorBreak.rootYaw(armorBreakTick) * (mirrored ? -1.0F : 1.0F);
    }

    void setWhirlwindTick(float tick, boolean mirrored) {
        whirlwindTick = tick >= 0.0F && tick < TravelerWhirlwindAnimation.LENGTH_TICKS ? tick : -1.0F;
        this.mirrored = mirrored;
    }

    float whirlwindTick() {
        return whirlwindTick;
    }

    float whirlwindRootYaw() {
        return whirlwind.rootYaw(whirlwindTick) * (mirrored ? -1.0F : 1.0F);
    }

    boolean whirlwindMirrored() {
        return mirrored;
    }

    void setWhirlwindBillboardRotation(Quaternionf rotation) {
        whirlwindBillboardRotation.set(rotation).conjugate();
    }

    Quaternionf whirlwindBillboardRotation() {
        return whirlwindBillboardRotation;
    }

    @Override
    public void setupAnim(TravelerEntity entity, float limbSwing, float limbSwingAmount, float ageInTicks,
            float netHeadYaw, float headPitch) {
        root.getAllParts().forEach(ModelPart::resetPose);
        super.setupAnim(entity, limbSwing, limbSwingAmount, ageInTicks, netHeadYaw, headPitch);
        boolean summoning = entity.isSummoning();
        net.minecraft.nbt.CompoundTag frostSkill = entity.frostSkillState();
        int frostKind = frostSkill.getInt("Kind");
        if (frostKind > 0) {
            int duration = frostKind == 1 ? 18 : frostKind == 2 ? 20 : frostKind == 3 ? 35 : frostKind == 4 ? 16
                    : frostKind == 5 ? 32 : frostKind == 6 ? 22 : frostKind == 7 ? 36 : 0;
            float skillTick = (entity.level().getGameTime() - frostSkill.getLong("Start"))
                    + (ageInTicks - entity.tickCount);
            if (duration > 0 && skillTick >= 0.0F && skillTick < duration) {
                TravelerBedrockAnimation cast = frostKind == 1 ? frostCone : frostKind == 2 ? frostTomb
                        : frostKind == 3 ? frostTombSelf : frostKind == 4 ? frostLance
                        : frostKind == 5 ? frostBlizzard : frostKind == 6 ? frostSpikes : frostGlacier;
                boolean left = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
                cast.apply(head, "head", skillTick, left);
                cast.apply(body, "body", skillTick, left);
                if (TravelerMounts.isRiding(entity)) body.xRot *= 0.6F;
                cast.apply(rightArm, left ? "left_arm" : "right_arm", skillTick, left);
                cast.apply(leftArm, left ? "right_arm" : "left_arm", skillTick, left);
                hat.copyFrom(head);
                jacket.copyFrom(body);
                rightSleeve.copyFrom(rightArm);
                leftSleeve.copyFrom(leftArm);
                return;
            }
        }
        boolean draining = entity.siphonTargetId() != 0 && entity.siphonBreakTick() < 0;
        boolean raining = entity.rainState().getBoolean("Casting");
        boolean shooting = entity.shadowState().getBoolean("Casting");
        boolean frosting = entity.frostState().getBoolean("Casting");
        boolean imprisoning = entity.prisonState().getBoolean("Casting");
        boolean returning = entity.returnState().getBoolean("Casting");
        if ((returning || imprisoning || raining || shooting || frosting || draining || summoning || entity.swarmStart() >= 0) && entity.isAlive()) {
            long start = returning ? entity.returnState().getLong("Start")
                    : imprisoning ? entity.prisonState().getLong("Start") : raining ? entity.rainState().getLong("Start")
                    : shooting ? entity.shadowState().getLong("Start") : frosting ? entity.frostState().getLong("Start")
                    : draining ? entity.siphonStart() : summoning ? entity.getSummonStart() : entity.swarmStart();
            float tick = (entity.level().getGameTime() - start) + (ageInTicks - entity.tickCount);
            int duration = returning ? 40 : imprisoning ? 20 : raining ? 36 : shooting ? 10 : frosting ? 10
                    : draining ? 72 : summoning ? 24 : 16;
            if (tick >= 0.0F && tick < duration) {
                TravelerBedrockAnimation cast = returning ? deadReturn : imprisoning ? prison : raining ? rain : shooting ? shadow
                        : frosting ? frost : draining ? siphon : summoning ? summon : swarm;
                boolean left = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT;
                cast.apply(head, "head", tick, left);
                cast.apply(body, "body", tick, left);
                if (TravelerMounts.isRiding(entity)) body.xRot *= 0.6F;
                cast.apply(rightArm, left ? "left_arm" : "right_arm", tick, left);
                cast.apply(leftArm, left ? "right_arm" : "left_arm", tick, left);
                hat.copyFrom(head);
                jacket.copyFrom(body);
                rightSleeve.copyFrom(rightArm);
                leftSleeve.copyFrom(leftArm);
                return;
            }
        }
        float fishingTick = entity.fishingAnimationTick(ageInTicks - entity.tickCount);
        if ((entity.isFishing() || fishingTick >= 0.0F && fishingTick < 12.0F)
                && entity.getMainHandItem().canPerformAction(net.neoforged.neoforge.common.ItemAbilities.FISHING_ROD_CAST)
                && !entity.isSleeping() && !entity.isAggressive()) {
            ModelPart arm = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? rightArm : leftArm;
            float side = entity.getMainArm() == net.minecraft.world.entity.HumanoidArm.RIGHT ? 1.0F : -1.0F;
            float motion = fishingTick >= 0.0F && fishingTick < 12.0F
                    ? net.minecraft.util.Mth.sin(fishingTick / 12.0F * (float)Math.PI) : 0.0F;
            arm.xRot = -0.75F - motion * (entity.isReelingFishing() ? 1.3F : 2.0F);
            arm.yRot = -0.15F * side;
            arm.zRot = 0.08F * side;
            rightSleeve.copyFrom(rightArm);
            leftSleeve.copyFrom(leftArm);
        }
        if (berserkerTick < 0.0F && aerialShotTick < 0.0F && earthshatterTick < 0.0F && warStompTick < 0.0F
                && whirlwindTick < 0.0F && brutalStrikeTick < 0.0F && armorBreakTick < 0.0F && grandmasterTick < 0.0F) {
            return;
        }
        TravelerBedrockAnimation animation = berserkerTick >= 0.0F ? berserkerAnimation
                : aerialShotTick >= 0.0F ? aerialShot : earthshatterTick >= 0.0F ? earthshatter
                : warStompTick >= 0.0F ? warStomp : grandmasterTick >= 0.0F ? grandmaster
                : armorBreakTick >= 0.0F ? armorBreak : brutalStrikeTick >= 0.0F ? brutalStrike : whirlwind;
        float tick = berserkerTick >= 0.0F ? berserkerTick
                : aerialShotTick >= 0.0F ? aerialShotTick : earthshatterTick >= 0.0F ? earthshatterTick
                : warStompTick >= 0.0F ? warStompTick : grandmasterTick >= 0.0F ? grandmasterTick
                : armorBreakTick >= 0.0F ? armorBreakTick : brutalStrikeTick >= 0.0F ? brutalStrikeTick : whirlwindTick;
        boolean animationMirrored = berserkerTick < 0.0F && warStompTick < 0.0F && mirrored;
        animation.apply(head, "head", tick, animationMirrored);
        animation.apply(body, "body", tick, animationMirrored);
        animation.apply(rightArm, animationMirrored ? "left_arm" : "right_arm", tick, animationMirrored);
        animation.apply(leftArm, animationMirrored ? "right_arm" : "left_arm", tick, animationMirrored);
        if (!TravelerMounts.isRiding(entity)) {
            animation.apply(rightLeg, animationMirrored ? "left_leg" : "right_leg", tick, animationMirrored);
            animation.apply(leftLeg, animationMirrored ? "right_leg" : "left_leg", tick, animationMirrored);
        }
        hat.copyFrom(head);
        jacket.copyFrom(body);
        rightSleeve.copyFrom(rightArm);
        leftSleeve.copyFrom(leftArm);
        rightPants.copyFrom(rightLeg);
        leftPants.copyFrom(leftLeg);
    }
}
