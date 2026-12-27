package com.traveler.entity;

import com.traveler.TravelerNetwork;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.Unit;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class TravelerRangedCombat {
    public static final double RANGE_SQUARED = 20.0 * 20.0;
    public static final int SHOT_INTERVAL = 24;
    public static final int RICOCHET_COOLDOWN = 120;
    public static final int PIERCING_ARROW_COOLDOWN = 240;
    public static final int STRING_FORCE_LIMIT = 10;
    public static final int FULL_STRING_FORCE_LIMIT = 15;
    public static final int ARROW_RAIN_COOLDOWN = 2400;
    public static final int HUNTER_SHOT_COOLDOWN = 320;
    public static final int HUNTER_SHOT_CHARGE = 40;
    public static final int SKYSTRIKE_COOLDOWN = 3600;
    public static final int AERIAL_SHOT_COOLDOWN = 200;
    public static final int AERIAL_SHOT_TAKEOFF_TICK = 6;
    public static final int AERIAL_SHOT_RELEASE_TICK = 12;
    public static final int AERIAL_SHOT_LANDING_TICK = 16;
    public static final int AERIAL_SHOT_DURATION = 28;
    public static final int AERIAL_MOMENTUM_DURATION = 80;
    public static final int RANGER_INTUITION_COOLDOWN = 200;
    public static final int RANGER_INTUITION_DURATION = 40;
    private static final int NOT_DEAD_DURATION = 80;
    private static final int NOT_DEAD_COOLDOWN = 1200;
    private static final int NOT_DEAD_AERIAL_COOLDOWN = 120;
    private static final int AERIAL_FLIGHT_TICKS = AERIAL_SHOT_LANDING_TICK - AERIAL_SHOT_TAKEOFF_TICK;
    private static final double AERIAL_ARC_HEIGHT = 3.0;
    private static final int WIND_STEP_DELAY = 40;
    private static final int COMBAT_TIMEOUT = 100;
    private static final ResourceLocation RANGER_SPEED = ResourceLocation.fromNamespaceAndPath("traveler", "ranger_speed");
    private static final ResourceLocation CAST_SPEED = ResourceLocation.fromNamespaceAndPath("traveler", "ranger_cast_speed");
    private final TravelerEntity traveler;
    private long nextShotTick;
    private int ricochetCooldownTicks;
    private int piercingArrowCooldownTicks;
    private int arrowRainCooldownTicks;
    private int hunterShotCooldownTicks;
    private int skystrikeCooldownTicks;
    private int notDeadTicks;
    private int notDeadCooldownTicks;
    @Nullable
    private LivingEntity skystrikeTarget;
    private ItemStack skystrikeWeapon = ItemStack.EMPTY;
    @Nullable
    private LivingEntity channeledTarget;
    private ItemStack channeledWeapon = ItemStack.EMPTY;
    private int channeledDrawTicks;
    private boolean channeledReleased;
    @Nullable
    private Vec3 arrowRainAim;
    private int aerialShotCooldownTicks;
    private int aerialMomentumTicks;
    private int rangerIntuitionCooldownTicks;
    private int rangerIntuitionTicks;
    @Nullable
    private LivingEntity aerialTarget;
    private ItemStack aerialWeapon = ItemStack.EMPTY;
    private boolean aerialReleased;
    private boolean aerialTakeoffProcessed;
    @Nullable
    private Vec3 aerialStart;
    @Nullable
    private Vec3 aerialLanding;
    @Nullable
    private Vec3 aerialExpectedPosition;
    private boolean aerialMoving;
    private boolean aerialMovementStarted;
    private boolean aerialRetreatEffectSent;
    private boolean aerialLanded;
    private long aerialEvadeUntilTick;
    private boolean aerialIntuitionRecorded;
    private boolean aerialRecoveryDrawing;
    private long aerialSourceGeneration;
    private boolean sourceActive;
    private int stringForceStacks;
    private long lastEffectiveTick;
    private long windStepReadyTick;
    @Nullable
    private UUID stateOwner;
    @Nullable
    private Level stateLevel;
    private long sourceGeneration;
    @Nullable
    private LivingEntity ricochetTarget;
    private ItemStack ricochetWeapon = ItemStack.EMPTY;
    private int ricochetDrawTicks;
    private boolean ricochetReleased;
    private long nextRepathTick;
    private long lookBackUntilTick;
    @Nullable
    private LivingEntity lookBackTarget;
    private boolean retreating;
    private boolean approaching;
    private ItemStack drawingWeapon = ItemStack.EMPTY;
    private boolean drawingMainHand;
    private int drawTicks;
    private Vec3 progressPosition = Vec3.ZERO;
    private long lastProgressTick;

    TravelerRangedCombat(TravelerEntity traveler) {
        this.traveler = traveler;
        stateLevel = traveler.level();
        lastEffectiveTick = traveler.level().getGameTime() - COMBAT_TIMEOUT;
        windStepReadyTick = traveler.level().getGameTime() + WIND_STEP_DELAY;
    }

    public void load(CompoundTag tag) {
        resetTransientState();
        ricochetCooldownTicks = Mth.clamp(tag.getInt("RicochetCooldownTicks"), 0, RICOCHET_COOLDOWN);
        piercingArrowCooldownTicks = Mth.clamp(tag.getInt("PiercingArrowCooldownTicks"), 0, PIERCING_ARROW_COOLDOWN);
        aerialShotCooldownTicks = Mth.clamp(tag.getInt("AerialShotCooldownTicks"), 0, AERIAL_SHOT_COOLDOWN);
        arrowRainCooldownTicks = Mth.clamp(tag.getInt("ArrowRainCooldownTicks"), 0, ARROW_RAIN_COOLDOWN);
        hunterShotCooldownTicks = Mth.clamp(tag.getInt("HunterShotCooldownTicks"), 0, HUNTER_SHOT_COOLDOWN);
        skystrikeCooldownTicks = Mth.clamp(tag.getInt("SkystrikeCooldownTicks"), 0, SKYSTRIKE_COOLDOWN);
        notDeadCooldownTicks = Mth.clamp(tag.getInt("NotDeadCooldownTicks"), 0, NOT_DEAD_COOLDOWN);
        notDeadTicks = 0;
        rangerIntuitionCooldownTicks = Mth.clamp(tag.getInt("RangerIntuitionCooldownTicks"), 0, RANGER_INTUITION_COOLDOWN);
        aerialMomentumTicks = 0;
        rangerIntuitionTicks = 0;
        nextShotTick = traveler.level().getGameTime() + Math.max(0, tag.getInt("ShotCooldownTicks"));
        int windWait = tag.contains("WindStepWaitTicks")
                ? Mth.clamp(tag.getInt("WindStepWaitTicks"), 0, WIND_STEP_DELAY) : WIND_STEP_DELAY;
        windStepReadyTick = traveler.level().getGameTime() + windWait;
        updateWindStep();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("RicochetCooldownTicks", ricochetCooldownTicks);
        tag.putInt("PiercingArrowCooldownTicks", piercingArrowCooldownTicks);
        tag.putInt("AerialShotCooldownTicks", aerialShotCooldownTicks);
        tag.putInt("ArrowRainCooldownTicks", arrowRainCooldownTicks);
        tag.putInt("HunterShotCooldownTicks", hunterShotCooldownTicks);
        tag.putInt("SkystrikeCooldownTicks", skystrikeCooldownTicks);
        tag.putInt("NotDeadCooldownTicks", notDeadCooldownTicks);
        tag.putInt("AerialMomentumTicks", aerialMomentumTicks);
        tag.putInt("RangerIntuitionCooldownTicks", rangerIntuitionCooldownTicks);
        tag.putInt("RangerIntuitionTicks", rangerIntuitionTicks);
        tag.putInt("ShotCooldownTicks", (int) Math.max(0L, nextShotTick - traveler.level().getGameTime()));
        tag.putInt("WindStepWaitTicks", getWindStepWaitTicks());
        return tag;
    }

    public void tickAbilities() {
        UUID owner = traveler.ownerId().orElse(null);
        boolean validSource = isValidSourceState();
        if (stateLevel != traveler.level() || !java.util.Objects.equals(stateOwner, owner)
                || sourceActive && !validSource) {
            resetTransientState();
        }
        sourceActive = validSource;
        if (ricochetCooldownTicks > 0) {
            ricochetCooldownTicks--;
        }
        if (piercingArrowCooldownTicks > 0) {
            piercingArrowCooldownTicks--;
        }
        if (aerialShotCooldownTicks > 0) {
            aerialShotCooldownTicks--;
        }
        if (arrowRainCooldownTicks > 0) {
            arrowRainCooldownTicks--;
        }
        if (hunterShotCooldownTicks > 0) {
            hunterShotCooldownTicks--;
        }
        if (skystrikeCooldownTicks > 0) {
            skystrikeCooldownTicks--;
        }
        if (notDeadCooldownTicks > 0) {
            notDeadCooldownTicks--;
        }
        if (rangerIntuitionCooldownTicks > 0) {
            rangerIntuitionCooldownTicks--;
        }
        aerialMomentumTicks = validSource && traveler.getProgression().getLevel() >= 4
                ? Math.max(0, aerialMomentumTicks - 1) : 0;
        rangerIntuitionTicks = validSource && traveler.getProgression().getLevel() >= 6
                ? Math.max(0, rangerIntuitionTicks - 1) : 0;
        notDeadTicks = validSource && traveler.getProgression().getLevel() >= 15
                ? Math.max(0, notDeadTicks - 1) : 0;
        expireStringForce();
        updateWindStep();
        if (traveler.isAerialShotCasting()) {
            tickAerialShot();
        } else if (traveler.isRicochetCasting() || traveler.isPiercingArrowCasting()) {
            tickSkillArrow();
        } else if (traveler.isArrowRainCasting() || traveler.isHunterShotCasting()) {
            tickChanneledShot();
        } else if (traveler.isSkystrikeCasting()) {
            tickSkystrike();
        }
        updateCastSpeed();
        if (lookBackTarget != null) {
            if (traveler.level().getGameTime() < lookBackUntilTick && canShootAt(lookBackTarget)) {
                faceTarget(lookBackTarget, traveler.getMainHandItem());
            } else {
                lookBackTarget = null;
            }
        }
    }

    private boolean isValidSourceState() {
        return traveler.isAlive() && !traveler.isRemoved() && traveler.isRecruited()
                && traveler.getProgression().isRanger() && !TravelerRoster.isStaleDeployment(traveler);
    }

    public void resetTransientState() {
        cancelCasting();
        stopDrawing();
        lookBackTarget = null;
        stringForceStacks = 0;
        aerialMomentumTicks = 0;
        rangerIntuitionTicks = 0;
        notDeadTicks = 0;
        lastEffectiveTick = traveler.level().getGameTime() - COMBAT_TIMEOUT;
        windStepReadyTick = traveler.level().getGameTime() + WIND_STEP_DELAY;
        stateOwner = traveler.ownerId().orElse(null);
        stateLevel = traveler.level();
        sourceGeneration++;
        updateWindStep();
    }

    public void recordReceivedDamage() {
        expireStringForce();
        windStepReadyTick = traveler.level().getGameTime() + WIND_STEP_DELAY;
        lastEffectiveTick = traveler.level().getGameTime();
        if (isValidSourceState() && traveler.getProgression().getLevel() >= 15 && traveler.isAlive()
                && traveler.getHealth() < traveler.getMaxHealth() * 0.2F && notDeadCooldownTicks == 0) {
            notDeadTicks = NOT_DEAD_DURATION;
            notDeadCooldownTicks = NOT_DEAD_COOLDOWN;
            aerialShotCooldownTicks = (int) Math.floor(aerialShotCooldownTicks * 0.6);
        }
        updateWindStep();
    }

    public void recordDealtDamage() {
        expireStringForce();
        lastEffectiveTick = traveler.level().getGameTime();
    }

    void recordOrdinaryArrowHit() {
        expireStringForce();
        stringForceStacks = Math.min(getStringForceLimit(), stringForceStacks + 1);
        recordDealtDamage();
    }

    private void expireStringForce() {
        if (!traveler.getProgression().isRanger() || !traveler.isAlive()
                || traveler.level().getGameTime() - lastEffectiveTick >= COMBAT_TIMEOUT) {
            stringForceStacks = 0;
        }
    }

    private void updateWindStep() {
        var speed = traveler.getAttribute(Attributes.MOVEMENT_SPEED);
        double bonus = (isWindStepActive() ? 0.1 : 0.0) + (isNotDeadActive() ? 0.3 : 0.0);
        var modifier = speed.getModifier(RANGER_SPEED);
        if (modifier != null && (bonus == 0.0 || modifier.amount() != bonus)) {
            speed.removeModifier(RANGER_SPEED);
            modifier = null;
        }
        if (bonus > 0.0 && modifier == null) {
            speed.addTransientModifier(new AttributeModifier(RANGER_SPEED, bonus,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    private boolean isNotDeadActive() {
        return traveler.isAlive() && traveler.getProgression().isRanger()
                && traveler.getProgression().getLevel() >= 15 && notDeadTicks > 0;
    }

    public int getNotDeadTicks() {
        return isNotDeadActive() ? notDeadTicks : 0;
    }

    public int getNotDeadCooldownTicks() {
        return notDeadCooldownTicks;
    }

    public double getRangerMovementSpeedMultiplier() {
        return 1.0 + (isWindStepActive() ? 0.1 : 0.0) + (isNotDeadActive() ? 0.3 : 0.0);
    }

    public int getRicochetCooldownTicks() {
        return ricochetCooldownTicks;
    }

    public int getPiercingArrowCooldownTicks() {
        return piercingArrowCooldownTicks;
    }

    public int getAerialShotCooldownTicks() {
        return aerialShotCooldownTicks;
    }

    public int getAerialMomentumTicks() {
        return aerialMomentumTicks;
    }

    public int getRangerIntuitionCooldownTicks() {
        return rangerIntuitionCooldownTicks;
    }

    public int getRangerIntuitionTicks() {
        return rangerIntuitionTicks;
    }

    public int getAerialMeleeImmunityTicks() {
        return isAerialEvadeActive()
                ? (int) Math.max(0L, aerialEvadeUntilTick - traveler.level().getGameTime()) : 0;
    }

    private boolean hasOrdinaryArrowBonus() {
        return aerialMomentumTicks > 0 || rangerIntuitionTicks > 0;
    }

    OrdinaryArrowBonuses consumeOrdinaryArrowBonuses() {
        OrdinaryArrowBonuses bonuses = new OrdinaryArrowBonuses(aerialMomentumTicks > 0 ? 0.3 : 0.0,
                rangerIntuitionTicks > 0);
        aerialMomentumTicks = 0;
        rangerIntuitionTicks = 0;
        return bonuses;
    }

    record OrdinaryArrowBonuses(double momentumBonus, boolean forcedCritical) {
    }

    void recordAerialArrowHit() {
        if (isValidSourceState() && traveler.getProgression().getLevel() >= 4) {
            aerialMomentumTicks = AERIAL_MOMENTUM_DURATION;
        }
    }

    public boolean isAerialMoving() {
        return aerialMoving;
    }

    private boolean isAerialEvadeActive() {
        return aerialMoving && traveler.isAerialShotCasting() && canAct() && isValidSourceState()
                && stateLevel == traveler.level()
                && java.util.Objects.equals(stateOwner, traveler.ownerId().orElse(null))
                && !traveler.isPassenger() && !traveler.isVehicle() && !traveler.onGround()
                && aerialSourceGeneration == sourceGeneration
                && aerialExpectedPosition != null && traveler.position().distanceToSqr(aerialExpectedPosition) <= 0.0025
                && traveler.level().getGameTime() < aerialEvadeUntilTick;
    }

    boolean canEvadeAerialMelee(DamageSource source) {
        if (!isAerialEvadeActive() || !(source.getEntity() instanceof LivingEntity attacker)
                || source.getDirectEntity() != attacker || !traveler.getCombat().isAllowedTarget(attacker)) {
            return false;
        }
        boolean directMelee = source.is(DamageTypes.MOB_ATTACK) || source.is(DamageTypes.MOB_ATTACK_NO_AGGRO)
                || source.is(DamageTypes.STING) || source.is(DamageTypes.PLAYER_ATTACK);
        return directMelee && !source.is(DamageTypeTags.IS_PROJECTILE) && !source.is(DamageTypeTags.IS_EXPLOSION)
                && !source.is(DamageTypeTags.IS_FIRE) && !source.is(DamageTypeTags.IS_FALL)
                && !source.is(DamageTypeTags.IS_DROWNING) && !source.is(DamageTypeTags.IS_LIGHTNING)
                && !source.is(DamageTypeTags.IS_FREEZING) && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                && !source.is(net.neoforged.neoforge.common.Tags.DamageTypes.IS_MAGIC)
                && !source.is(net.neoforged.neoforge.common.Tags.DamageTypes.IS_POISON)
                && !source.is(net.neoforged.neoforge.common.Tags.DamageTypes.IS_WITHER)
                && !source.is(net.neoforged.neoforge.common.Tags.DamageTypes.IS_ENVIRONMENT)
                && !source.is(net.neoforged.neoforge.common.Tags.DamageTypes.IS_TECHNICAL)
                && !source.is(DamageTypes.FLY_INTO_WALL) && !source.is(DamageTypes.IN_WALL)
                && !source.is(DamageTypes.CRAMMING) && !source.is(DamageTypes.FELL_OUT_OF_WORLD)
                && !source.is(DamageTypes.THORNS) && !source.is(DamageTypes.SONIC_BOOM);
    }

    void recordAerialMeleeEvade() {
        if (aerialIntuitionRecorded || traveler.getProgression().getLevel() < 6 || rangerIntuitionCooldownTicks > 0) {
            return;
        }
        aerialIntuitionRecorded = true;
        rangerIntuitionTicks = RANGER_INTUITION_DURATION;
        rangerIntuitionCooldownTicks = RANGER_INTUITION_COOLDOWN;
    }

    public int getStringForceStacks() {
        expireStringForce();
        return stringForceStacks;
    }

    public int getStringForceLimit() {
        return traveler.getProgression().getLevel() >= 11 ? FULL_STRING_FORCE_LIMIT : STRING_FORCE_LIMIT;
    }

    double getStringForceBonus() {
        return getStringForceStacks() * (traveler.getProgression().getLevel() >= 11 ? 0.02 : 0.01);
    }

    boolean consumeFullStringForce() {
        if (traveler.getProgression().getLevel() < 11 || getStringForceStacks() < FULL_STRING_FORCE_LIMIT) {
            return false;
        }
        stringForceStacks = 0;
        return true;
    }

    public int getArrowRainCooldownTicks() {
        return arrowRainCooldownTicks;
    }

    public int getHunterShotCooldownTicks() {
        return hunterShotCooldownTicks;
    }

    public int getSkystrikeCooldownTicks() {
        return skystrikeCooldownTicks;
    }

    public int getHunterShotChargeTicks() {
        return traveler.isHunterShotCasting() && !channeledReleased
                ? Math.max(0, HUNTER_SHOT_CHARGE - (int) traveler.getHunterShotAnimationTick(0.0F)) : 0;
    }

    void recordEnemyDeath(boolean killed) {
        if (!isValidSourceState() || traveler.getProgression().getLevel() < 9) {
            return;
        }
        double multiplier = killed ? 0.9 : 0.95;
        ricochetCooldownTicks = (int) Math.floor(ricochetCooldownTicks * multiplier);
        aerialShotCooldownTicks = (int) Math.floor(aerialShotCooldownTicks * multiplier);
        piercingArrowCooldownTicks = (int) Math.floor(piercingArrowCooldownTicks * multiplier);
        hunterShotCooldownTicks = (int) Math.floor(hunterShotCooldownTicks * multiplier);
    }

    private void updateCastSpeed() {
        var speed = traveler.getAttribute(Attributes.MOVEMENT_SPEED);
        double multiplier = traveler.isHunterShotCasting() ? 0.4 : traveler.isArrowRainCasting() ? 0.7 : 1.0;
        var modifier = speed.getModifier(CAST_SPEED);
        if (modifier != null && multiplier >= 1.0 || modifier != null && modifier.amount() != multiplier - 1.0) {
            speed.removeModifier(CAST_SPEED);
            modifier = null;
        }
        if (multiplier < 1.0 && modifier == null) {
            speed.addTransientModifier(new AttributeModifier(CAST_SPEED, multiplier - 1.0,
                    AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
    }

    double getCastingSpeedMultiplier() {
        return traveler.isHunterShotCasting() ? 0.4 : traveler.isArrowRainCasting() ? 0.7 : 1.0;
    }

    long getSourceGeneration() {
        return sourceGeneration;
    }

    public boolean isWindStepActive() {
        return traveler.isAlive() && traveler.getProgression().isRanger()
                && traveler.getProgression().getLevel() >= 2 && getWindStepWaitTicks() == 0;
    }

    public int getWindStepWaitTicks() {
        return (int) Math.max(0L, windStepReadyTick - traveler.level().getGameTime());
    }

    private boolean canAct() {
        return traveler.isAlive() && traveler.isRecruited() && traveler.getProgression().isRanger()
                && !traveler.isNoAi() && !traveler.isSleeping() && !traveler.isLeashed()
                && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler))
                && traveler.getMovement().isWithinCombatBoundary(traveler.position());
    }

    private boolean canShootAt(LivingEntity target) {
        return canAct() && traveler.getCombat().canEngage(target)
                && traveler.distanceToSqr(target) <= RANGE_SQUARED
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    private void beginAerialShot(LivingEntity target, ItemStack weapon) {
        stopDrawing();
        aerialTarget = target;
        aerialWeapon = weapon;
        aerialShotCooldownTicks = notDeadTicks > 0 ? NOT_DEAD_AERIAL_COOLDOWN : AERIAL_SHOT_COOLDOWN;
        aerialSourceGeneration = sourceGeneration;
        aerialReleased = false;
        aerialTakeoffProcessed = false;
        aerialIntuitionRecorded = false;
        traveler.getNavigation().stop();
        traveler.beginAerialShot();
        traveler.startUsingItem(InteractionHand.MAIN_HAND);
        drawingWeapon = weapon;
        drawingMainHand = true;
        drawTicks = 0;
    }

    private void tickAerialShot() {
        if (!canAct() || !isValidSourceState() || traveler.isPassenger() || traveler.isVehicle()
                || traveler.getProgression().getLevel() < 4 || aerialSourceGeneration != sourceGeneration
                || !aerialReleased && traveler.getMainHandItem() != aerialWeapon) {
            cancelCasting();
            return;
        }
        traveler.getNavigation().stop();
        LivingEntity target = aerialTarget;
        if (!aerialReleased && (target == null || !canShootAt(target) || !canLoad(aerialWeapon))) {
            cancelCasting();
            return;
        }
        float tick = traveler.getAerialShotAnimationTick(0.0F);
        if (tick < 0.0F) {
            boolean charged = aerialWeapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(aerialWeapon);
            int requiredTicks = aerialWeapon.getItem() instanceof CrossbowItem
                    ? charged ? 1 : CrossbowItem.getChargeDuration(aerialWeapon, traveler) : 20;
            drawTicks++;
            if (drawTicks >= requiredTicks && traveler.level().getGameTime() >= nextShotTick) {
                stopDrawing();
                faceTarget(target, aerialWeapon);
                traveler.startAerialShotAnimation();
            }
            return;
        }
        if (!aerialReleased) {
            faceTarget(target, aerialWeapon);
        }
        if (tick >= AERIAL_SHOT_TAKEOFF_TICK && !aerialTakeoffProcessed) {
            aerialTakeoffProcessed = true;
            aerialStart = traveler.position();
            aerialLanding = findAerialLanding(target);
            aerialExpectedPosition = aerialStart;
            aerialMoving = aerialLanding != null;
            if (aerialWeapon.getItem() instanceof BowItem) {
                traveler.startUsingItem(InteractionHand.MAIN_HAND);
                drawingWeapon = aerialWeapon;
                drawingMainHand = true;
            }
        }
        if (aerialMoving) {
            tickAerialMovement(tick);
        }
        if (aerialMovementStarted && !aerialMoving && !aerialLanded && traveler.onGround()) {
            aerialLanded = true;
            TravelerNetwork.sendAerialMovement(traveler, aerialStart, traveler.position(), true);
        }
        if (tick >= AERIAL_SHOT_RELEASE_TICK && !aerialReleased) {
            boolean charged = aerialWeapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(aerialWeapon);
            boolean full = hasFullStringForce();
            if (!canShootAt(target) || !shoot(target, aerialWeapon, charged, false, true, false, full, false, null)) {
                cancelCasting();
                return;
            }
            if (full) {
                consumeFullStringForce();
            }
            aerialReleased = true;
            nextShotTick = traveler.level().getGameTime() + SHOT_INTERVAL;
            stopDrawing();
        }
        if (aerialReleased && tick >= AERIAL_SHOT_LANDING_TICK && !aerialMoving) {
            tickAerialRecoveryDraw();
        }
        if (tick >= AERIAL_SHOT_DURATION) {
            if (!aerialRecoveryDrawing) {
                stopDrawing();
            }
            clearAerialCasting();
        }
    }

    private void tickAerialRecoveryDraw() {
        LivingEntity target = traveler.getTarget();
        ItemStack weapon = traveler.getMainHandItem();
        if (!hasOrdinaryArrowBonus() || target == null || !canShootAt(target) || !canLoad(weapon)
                || !traveler.onGround() || !traveler.getMovement().isSafeCombatPosition(traveler.blockPosition())) {
            if (aerialRecoveryDrawing) {
                stopDrawing();
            }
            return;
        }
        tickDrawing(weapon);
        aerialRecoveryDrawing = true;
    }

    @Nullable
    private Vec3 findAerialLanding(LivingEntity target) {
        if (!traveler.onGround() || traveler.isPassenger() || traveler.isVehicle()) {
            return null;
        }
        Vec3 start = traveler.position();
        Vec3 away = Vec3.ZERO;
        for (LivingEntity enemy : traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(8.0), traveler.getCombat()::canAffectWithSkill)) {
            Vec3 offset = start.subtract(enemy.position()).multiply(1.0, 0.0, 1.0);
            away = away.add(offset.scale(1.0 / Math.max(0.25, offset.lengthSqr())));
        }
        if (away.lengthSqr() < 0.01) {
            away = start.subtract(target.position()).multiply(1.0, 0.0, 1.0);
        }
        if (away.lengthSqr() < 0.01) {
            away = traveler.getLookAngle().multiply(-1.0, 0.0, -1.0);
        }
        away = away.normalize();
        for (double distance : new double[] {5.0, 4.0, 3.0, 2.0, 1.0}) {
            for (float angle : new float[] {0.0F, -0.35F, 0.35F}) {
                Vec3 landing = start.add(away.yRot(angle).scale(distance));
                if (isAerialGroundPathSafe(start, landing) && isAerialArcSafe(start, landing, 0.0, 1.0)) {
                    return landing;
                }
            }
        }
        return null;
    }

    private boolean isAerialGroundPathSafe(Vec3 start, Vec3 landing) {
        int steps = Math.max(1, Mth.ceil(start.distanceTo(landing) * 4.0));
        for (int step = 0; step <= steps; step++) {
            Vec3 point = start.lerp(landing, step / (double) steps);
            if (!traveler.getMovement().isSafeCombatPosition(BlockPos.containing(point))
                    || !isAerialSpaceClear(point)
                    || !traveler.level().getBlockCollisions(traveler,
                            traveler.getBoundingBox().move(point.subtract(traveler.position())).move(0.0, -0.05, 0.0))
                            .iterator().hasNext()) {
                return false;
            }
        }
        return true;
    }

    private Vec3 aerialPosition(Vec3 start, Vec3 landing, double progress) {
        double retreatProgress = Mth.clamp((progress * (AERIAL_FLIGHT_TICKS + 1.0)
                - (AERIAL_SHOT_RELEASE_TICK - AERIAL_SHOT_TAKEOFF_TICK))
                / (AERIAL_SHOT_LANDING_TICK - AERIAL_SHOT_RELEASE_TICK + 1.0), 0.0, 1.0);
        return start.lerp(landing, retreatProgress).add(0.0,
                4.0 * AERIAL_ARC_HEIGHT * progress * (1.0 - progress), 0.0);
    }

    private boolean isAerialArcSafe(Vec3 start, Vec3 landing, double from, double to) {
        int steps = Math.max(1, Mth.ceil((landing.distanceTo(start) + AERIAL_ARC_HEIGHT * 2.0) * (to - from) * 4.0));
        for (int step = 1; step <= steps; step++) {
            if (!isAerialSpaceClear(aerialPosition(start, landing, Mth.lerp(step / (double) steps, from, to)))) {
                return false;
            }
        }
        return true;
    }

    private boolean isAerialSpaceClear(Vec3 point) {
        if (!(traveler.level() instanceof ServerLevel level)
                || !traveler.getMovement().isWithinCombatBoundary(point)) {
            return false;
        }
        var box = traveler.getBoundingBox().move(point.subtract(traveler.position()));
        if (!level.getWorldBorder().isWithinBounds(box)
                || level.isOutsideBuildHeight(BlockPos.containing(box.minX, box.minY, box.minZ))
                || level.isOutsideBuildHeight(BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            return false;
        }
        for (int x = Mth.floor(box.minX) >> 4; x <= Mth.floor(box.maxX) >> 4; x++) {
            for (int z = Mth.floor(box.minZ) >> 4; z <= Mth.floor(box.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            var state = level.getBlockState(pos);
            if (state.is(net.minecraft.tags.BlockTags.FIRE) || state.is(net.minecraft.tags.BlockTags.PORTALS)
                    || state.is(net.minecraft.world.level.block.Blocks.POWDER_SNOW)
                    || state.is(net.minecraft.world.level.block.Blocks.SWEET_BERRY_BUSH)
                    || state.is(net.minecraft.world.level.block.Blocks.WITHER_ROSE)) {
                return false;
            }
        }
        return level.noCollision(traveler, box) && !level.containsAnyLiquid(box)
                && level.getEntities(traveler, box, entity -> entity.isAlive() && !entity.isSpectator()
                        && (entity instanceof LivingEntity || entity.canBeCollidedWith())).isEmpty();
    }

    private void tickAerialMovement(float tick) {
        if (aerialStart == null || aerialLanding == null || aerialExpectedPosition == null
                || traveler.position().distanceToSqr(aerialExpectedPosition) > 0.64
                || !isAerialGroundPathSafe(aerialStart, aerialLanding)) {
            stopAerialMovement();
            return;
        }
        double progress = Mth.clamp((tick - AERIAL_SHOT_TAKEOFF_TICK + 1.0) / (AERIAL_FLIGHT_TICKS + 1.0), 0.0, 1.0);
        double previous = Math.max(0.0, progress - 1.0 / (AERIAL_FLIGHT_TICKS + 1.0));
        if (!isAerialArcSafe(aerialStart, aerialLanding, previous, progress)) {
            stopAerialMovement();
            return;
        }
        Vec3 before = traveler.position();
        Vec3 next = aerialPosition(aerialStart, aerialLanding, progress);
        // 弧线与落点已逐段校验，直接定位可避免单tick碰撞判定把整段后撤提前终止。
        traveler.setPos(next.x, next.y, next.z);
        traveler.setDeltaMovement(Vec3.ZERO);
        traveler.setOnGround(progress >= 1.0);
        aerialExpectedPosition = traveler.position();
        Vec3 moved = traveler.position().subtract(before);
        if (aerialEvadeUntilTick == 0L && moved.lengthSqr() > 1.0E-7 && !traveler.onGround()) {
            aerialEvadeUntilTick = traveler.level().getGameTime() + AERIAL_FLIGHT_TICKS;
            aerialMovementStarted = true;
        }
        if (!aerialRetreatEffectSent && moved.horizontalDistanceSqr() > 1.0E-7) {
            aerialRetreatEffectSent = true;
            TravelerNetwork.sendAerialMovement(traveler, aerialStart, aerialLanding, false);
        }
        if (tick >= AERIAL_SHOT_LANDING_TICK || progress >= 1.0) {
            traveler.move(MoverType.SELF, new Vec3(0.0, -0.05, 0.0));
            traveler.resetFallDistance();
            aerialExpectedPosition = traveler.position();
            stopAerialMovement();
        }
    }

    private void stopAerialMovement() {
        aerialMoving = false;
        aerialEvadeUntilTick = 0L;
        traveler.setDeltaMovement(Vec3.ZERO);
    }

    private void beginSkillArrow(LivingEntity target, ItemStack weapon, boolean charged, boolean piercing) {
        ricochetTarget = target;
        ricochetWeapon = weapon;
        ricochetDrawTicks = weapon.getItem() instanceof CrossbowItem
                ? charged ? 1 : CrossbowItem.getChargeDuration(weapon, traveler) : 20;
        ricochetReleased = false;
        if (piercing) {
            piercingArrowCooldownTicks = PIERCING_ARROW_COOLDOWN;
            traveler.beginPiercingArrow();
        } else {
            ricochetCooldownTicks = RICOCHET_COOLDOWN;
            traveler.beginRicochet();
        }
        traveler.startUsingItem(InteractionHand.MAIN_HAND);
        drawingWeapon = weapon;
        drawingMainHand = true;
        drawTicks = 0;
    }

    private void beginChanneledShot(LivingEntity target, ItemStack weapon, boolean rain) {
        stopDrawing();
        channeledTarget = target;
        channeledWeapon = weapon;
        channeledReleased = false;
        boolean charged = weapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(weapon);
        channeledDrawTicks = weapon.getItem() instanceof CrossbowItem
                ? charged ? 1 : CrossbowItem.getChargeDuration(weapon, traveler) : 20;
        if (rain) {
            arrowRainAim = target.getBoundingBox().getCenter();
            arrowRainCooldownTicks = ARROW_RAIN_COOLDOWN;
            traveler.beginArrowRain();
        } else {
            hunterShotCooldownTicks = HUNTER_SHOT_COOLDOWN;
            traveler.beginHunterShot();
            TravelerNetwork.sendRangerHunterCharge(traveler, true);
        }
        traveler.startUsingItem(InteractionHand.MAIN_HAND);
        drawingWeapon = weapon;
        drawingMainHand = true;
        updateCastSpeed();
    }

    private void tickChanneledShot() {
        boolean rain = traveler.isArrowRainCasting();
        if (!canAct() || !isValidSourceState() || traveler.getProgression().getLevel() < (rain ? 10 : 12)) {
            cancelCasting();
            return;
        }
        if (channeledReleased) {
            if (!rain || !TravelerRangedProjectiles.tickArrowRain(traveler)) {
                cancelCasting();
            }
            return;
        }
        LivingEntity target = channeledTarget;
        if (target == null || !traveler.getCombat().canEngage(target)
                || traveler.getMainHandItem() != channeledWeapon || !canLoad(channeledWeapon)) {
            cancelCasting();
            return;
        }
        if (!rain && !canShootAt(target)) {
            cancelCasting();
            return;
        }
        faceTarget(target, channeledWeapon);
        float elapsed = rain ? traveler.getArrowRainAnimationTick(0.0F) : traveler.getHunterShotAnimationTick(0.0F);
        int required = rain ? channeledDrawTicks : Math.max(HUNTER_SHOT_CHARGE, channeledDrawTicks);
        if (elapsed < required || traveler.level().getGameTime() < nextShotTick) {
            return;
        }
        if (!canShootAt(target) || rain && (arrowRainAim == null
                || !TravelerRangedProjectiles.canStartArrowRain(traveler, arrowRainAim))) {
            cancelCasting();
            return;
        }
        boolean charged = channeledWeapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(channeledWeapon);
        boolean full = hasFullStringForce();
        if (!shoot(target, channeledWeapon, charged, false, false, false, full, !rain, rain ? arrowRainAim : null)) {
            cancelCasting();
            return;
        }
        channeledReleased = true;
        nextShotTick = traveler.level().getGameTime() + SHOT_INTERVAL;
        stopDrawing();
        if (full) {
            consumeFullStringForce();
        }
        if (!rain) {
            cancelCasting();
        }
    }

    @Nullable
    Vec3 getArrowRainAim() {
        return arrowRainAim;
    }

    public void interruptByHardControl() {
        if (traveler.isHunterShotCasting() && !channeledReleased) {
            hunterShotCooldownTicks = Math.min(hunterShotCooldownTicks, HUNTER_SHOT_COOLDOWN / 2);
        }
        cancelCasting();
    }

    private boolean hasFullStringForce() {
        return traveler.getProgression().getLevel() >= 11 && getStringForceStacks() >= FULL_STRING_FORCE_LIMIT;
    }

    private void tickSkillArrow() {
        if (!canAct() || traveler.getMainHandItem() != ricochetWeapon) {
            cancelCasting();
            return;
        }
        boolean piercing = traveler.isPiercingArrowCasting();
        float tick = piercing ? traveler.getPiercingArrowAnimationTick(0.0F) : traveler.getRicochetAnimationTick(0.0F);
        if (ricochetReleased) {
            if (tick >= ricochetDrawTicks + 4) {
                cancelCasting();
            }
            return;
        }
        LivingEntity target = ricochetTarget;
        if (target == null || piercing && traveler.getProgression().getLevel() < 7
                || !canShootAt(target) || !canLoad(ricochetWeapon)) {
            cancelCasting();
            return;
        }
        if (tick < ricochetDrawTicks || traveler.level().getGameTime() < nextShotTick) {
            return;
        }
        boolean charged = ricochetWeapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(ricochetWeapon);
        boolean full = hasFullStringForce();
        if (!shoot(target, ricochetWeapon, charged, !piercing, false, piercing, full, false, null)) {
            cancelCasting();
            return;
        }
        if (full) {
            consumeFullStringForce();
        }
        ricochetReleased = true;
        nextShotTick = traveler.level().getGameTime() + SHOT_INTERVAL;
        stopDrawing();
    }

    public void cancelCasting() {
        if (traveler.isRicochetCasting() || traveler.isAerialShotCasting() || traveler.isPiercingArrowCasting()
                || traveler.isArrowRainCasting() || traveler.isHunterShotCasting() || traveler.isSkystrikeCasting()) {
            stopDrawing();
        }
        if (traveler.isArrowRainCasting()) {
            TravelerRangedProjectiles.endArrowRain(traveler);
        }
        if (traveler.isHunterShotCasting()) {
            TravelerNetwork.sendRangerHunterCharge(traveler, false);
        }
        traveler.endRicochet();
        traveler.endPiercingArrow();
        traveler.endArrowRain();
        traveler.endHunterShot();
        traveler.endSkystrike();
        skystrikeTarget = null;
        skystrikeWeapon = ItemStack.EMPTY;
        ricochetTarget = null;
        ricochetWeapon = ItemStack.EMPTY;
        ricochetReleased = false;
        channeledTarget = null;
        channeledWeapon = ItemStack.EMPTY;
        channeledReleased = false;
        arrowRainAim = null;
        clearAerialCasting();
        updateCastSpeed();
    }

    private void clearAerialCasting() {
        traveler.endAerialShot();
        aerialTarget = null;
        aerialWeapon = ItemStack.EMPTY;
        aerialReleased = false;
        aerialTakeoffProcessed = false;
        aerialStart = null;
        aerialLanding = null;
        aerialExpectedPosition = null;
        aerialMoving = false;
        aerialMovementStarted = false;
        aerialRetreatEffectSent = false;
        aerialLanded = false;
        aerialEvadeUntilTick = 0L;
        aerialIntuitionRecorded = false;
        aerialRecoveryDrawing = false;
    }

    private boolean canLoad(ItemStack weapon) {
        if (!isRangedWeapon(weapon)) {
            return false;
        }
        ChargedProjectiles loaded = weapon.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        return weapon.getItem() instanceof CrossbowItem && !loaded.isEmpty()
                ? loaded.getItems().stream().allMatch(stack -> stack.getItem() instanceof ArrowItem)
                : !findAmmunition(traveler, weapon).isEmpty();
    }

    public static boolean isRangedWeapon(ItemStack stack) {
        return stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem;
    }

    public static ItemStack findAmmunition(TravelerEntity traveler, ItemStack weapon) {
        if (!(weapon.getItem() instanceof ProjectileWeaponItem projectileWeapon)) {
            return ItemStack.EMPTY;
        }
        var supported = projectileWeapon.getAllSupportedProjectiles(weapon);
        ItemStack offhand = traveler.getOffhandItem();
        if (offhand.getItem() instanceof ArrowItem && projectileWeapon.getSupportedHeldProjectiles(weapon).test(offhand)) {
            return offhand;
        }
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack stack = traveler.getSupplies().getItem(slot);
            if (stack.getItem() instanceof ArrowItem && supported.test(stack)) {
                return stack;
            }
        }
        return ItemStack.EMPTY;
    }

    boolean tick(LivingEntity target) {
        long now = traveler.level().getGameTime();
        double distance = traveler.distanceToSqr(target);
        boolean visible = distance <= RANGE_SQUARED && traveler.getMovement().hasLoadedLineOfSight(target);
        List<LivingEntity> threats = traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(8.0), enemy -> traveler.distanceToSqr(enemy) < 64.0
                        && traveler.getCombat().canAffectWithSkill(enemy)
                        && traveler.getMovement().hasLoadedLineOfSight(enemy));
        boolean wasRetreating = retreating;
        Vec3 position = TravelerMounts.isRiding(traveler) ? traveler.getVehicle().position() : traveler.position();
        double clearance = clearance(position, threats);
        boolean necromancer = traveler.getProgression().getProfession() == TravelerProgression.Profession.NECROMANCER;
        boolean frostMage = traveler.getProgression().isFrostMage();
        boolean caster = necromancer || frostMage;
        retreating = clearance < (caster || retreating ? 8.0 : 6.0);
        approaching = !retreating && distance > (caster || approaching ? 256.0 : 324.0);
        if (retreating != wasRetreating) {
            nextRepathTick = 0;
        }
        Path path = traveler.getNavigation().getPath();
        if (path != null && (!traveler.getMovement().isSafeCombatPath(path)
                || retreating && !isRetreatPath(path, threats, clearance))) {
            traveler.getNavigation().stop();
            nextRepathTick = 0;
        }
        if (!retreating && !approaching && visible) {
            traveler.getNavigation().stop();
        } else if (now >= nextRepathTick) {
            nextRepathTick = now + (retreating ? 5 : 10);
            Path positioning = findPosition(target, visible, threats);
            if (positioning == null) {
                traveler.getNavigation().stop();
            } else {
                traveler.getNavigation().moveTo(positioning,
                        traveler.getNavigationSpeed(TravelerMovement.SPRINT_SPEED));
            }
        }
        Path movement = traveler.getNavigation().getPath();
        if (retreating && movement != null && !movement.isDone()) {
            Vec3 next = movement.getNextEntityPos(traveler);
            traveler.getLookControl().setLookAt(next.x, traveler.getEyeY(), next.z);
        } else {
            traveler.getLookControl().setLookAt(target, 30.0F, 30.0F);
        }
        if (traveler.position().distanceToSqr(progressPosition) >= 0.25) {
            progressPosition = traveler.position();
            lastProgressTick = now;
        }
        if (necromancer && visible) {
            if (traveler.siphon().tryStart(target, true) || traveler.prison().tryStart(target, true)
                    || traveler.deadReturn().tryStart(target) || traveler.rain().tryStart(target)
                    || traveler.legion().tryStart(target) || traveler.swarm().tryStart(target)
                    || traveler.prison().tryStart(target, false) || traveler.siphon().tryStart(target, false)) {
                traveler.shadow().cancelCasting();
            } else {
                traveler.shadow().tryStart(target);
            }
        } else if (frostMage) {
            if (!traveler.frostSkills().tryStartSelfTomb(threats)) {
                if (visible && !traveler.frostSkills().tryStartGlacier(target)
                        && !traveler.frostSkills().tryStartBlizzard(target)
                        && !traveler.frostSkills().tryStartSpikes(threats, target)
                        && !traveler.frostSkills().tryStartLance(target)
                        && !traveler.frostSkills().tryStartTomb(target)
                        && !traveler.frostSkills().tryStartIceCone(target)) {
                    traveler.frostBolt().tryStart(target);
                }
            }
        } else if (!caster && !traveler.isRicochetCasting() && !traveler.isPiercingArrowCasting()
                && !traveler.isArrowRainCasting() && !traveler.isHunterShotCasting()
                && !traveler.isSkystrikeCasting()) {
            if (visible) {
                tickShooting(target, now, clearance < 6.0);
            } else {
                stopDrawing();
            }
        }
        return visible || !traveler.getNavigation().isDone() && now - lastProgressTick < 40;
    }

    private double clearance(Vec3 point, List<LivingEntity> threats) {
        return threats.stream().mapToDouble(enemy -> point.distanceTo(enemy.position())).min()
                .orElse(Double.POSITIVE_INFINITY);
    }

    private boolean isRetreatPath(Path path, List<LivingEntity> threats, double currentClearance) {
        BlockPos current = TravelerMounts.isRiding(traveler)
                ? traveler.getVehicle().blockPosition() : traveler.blockPosition();
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            BlockPos pos = path.getNodePos(index);
            if (!pos.equals(current) && clearance(Vec3.atBottomCenterOf(pos), threats) < currentClearance - 0.5) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private Path findPosition(LivingEntity target, boolean visible, List<LivingEntity> threats) {
        Vec3 away = traveler.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
        if (retreating) {
            away = Vec3.ZERO;
            for (LivingEntity enemy : threats) {
                Vec3 offset = traveler.position().subtract(enemy.position()).multiply(1.0, 0.0, 1.0);
                away = away.add(offset.scale(1.0 / Math.max(0.25, offset.lengthSqr())));
            }
        }
        if (away.lengthSqr() < 0.01) {
            away = traveler.position().subtract(target.position()).multiply(1.0, 0.0, 1.0);
        }
        if (away.lengthSqr() < 0.01) {
            away = new Vec3(1.0, 0.0, 0.0);
        }
        away = away.normalize();
        List<Vec3> candidates = new ArrayList<>();
        if (retreating) {
            for (double length : new double[] {4.0, 2.0}) {
                for (double angle : new double[] {0.0, -0.6, 0.6, -1.2, 1.2, -2.0, 2.0, Mth.PI}) {
                    candidates.add(traveler.position().add(away.yRot((float) angle).scale(length)));
                }
            }
        } else if (approaching) {
            Vec3 desired = target.position().add(away.scale(14.0));
            Vec3 offset = desired.subtract(traveler.position());
            Vec3 step = offset.lengthSqr() > 100.0 ? offset.normalize().scale(10.0) : offset;
            for (double angle : new double[] {0.0, -0.5, 0.5}) {
                candidates.add(traveler.position().add(step.yRot((float) angle)));
            }
        } else {
            for (double length : new double[] {4.0, 8.0}) {
                for (double angle : new double[] {-Mth.HALF_PI, Mth.HALF_PI, -0.7, 0.7, Mth.PI}) {
                    candidates.add(traveler.position().add(away.yRot((float) angle).scale(length)));
                }
            }
        }
        Vec3 position = TravelerMounts.isRiding(traveler) ? traveler.getVehicle().position() : traveler.position();
        double currentClearance = clearance(position, threats);
        List<BlockPos> positions = new ArrayList<>();
        for (Vec3 candidate : candidates) {
            for (int dy : new int[] {0, 1, -1}) {
                double groundY = TravelerMounts.isRiding(traveler) ? traveler.getVehicle().getY() : traveler.getY();
                BlockPos pos = BlockPos.containing(candidate.x, groundY + dy, candidate.z);
                Vec3 point = Vec3.atBottomCenterOf(pos);
                if ((retreating ? clearance(point, threats) < currentClearance + 0.5
                        : point.distanceToSqr(target.position()) < 36.0)
                        || !traveler.getMovement().isSafeCombatPosition(pos)) {
                    continue;
                }
                positions.add(pos);
            }
        }
        positions.sort(Comparator.comparingDouble(pos -> positionScore(pos, target, threats)));
        for (BlockPos pos : positions) {
            if (!retreating && !visible && !approaching && !canSeeFrom(pos, target)) {
                continue;
            }
            Path path = traveler.getNavigation().createPath(pos, 0);
            if (path != null && path.canReach() && path.getNodeCount() > 0
                    && traveler.getMovement().isSafeCombatPath(path)
                    && (!retreating || isRetreatPath(path, threats, currentClearance))) {
                return path;
            }
        }
        return null;
    }

    private double positionScore(BlockPos pos, LivingEntity target, List<LivingEntity> threats) {
        Vec3 point = Vec3.atBottomCenterOf(pos);
        double distance = point.distanceTo(target.position());
        double pressure = retreating ? threats.stream().mapToDouble(enemy -> {
            double proximity = Math.max(0.0, 8.0 - point.distanceTo(enemy.position()));
            return proximity * proximity * 4.0;
        }).sum() : 0.0;
        return pressure + Math.abs(distance - 12.0) + point.distanceTo(traveler.position()) * 0.15
                + (canSeeFrom(pos, target) ? 0.0 : retreating ? 4.0 : 20.0);
    }

    private boolean canSeeFrom(BlockPos pos, LivingEntity target) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        BlockPos there = target.blockPosition();
        for (int x = Math.min(pos.getX(), there.getX()) >> 4; x <= Math.max(pos.getX(), there.getX()) >> 4; x++) {
            for (int z = Math.min(pos.getZ(), there.getZ()) >> 4; z <= Math.max(pos.getZ(), there.getZ()) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        double eyeHeight = TravelerMounts.isRiding(traveler)
                ? traveler.getEyeY() - traveler.getVehicle().getY() : traveler.getEyeHeight();
        return level.clip(new ClipContext(Vec3.atBottomCenterOf(pos).add(0.0, eyeHeight, 0.0),
                target.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, traveler))
                .getType() == HitResult.Type.MISS;
    }

    private void tickShooting(LivingEntity target, long now, boolean closeThreat) {
        ItemStack weapon = traveler.getMainHandItem();
        if (!isRangedWeapon(weapon) || traveler.isSkillCasting()) {
            stopDrawing();
            return;
        }
        if (!canLoad(weapon)) {
            stopDrawing();
            return;
        }
        boolean charged = weapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(weapon);
        boolean ordinaryPriority = hasOrdinaryArrowBonus();
        if (aerialShotCooldownTicks == 0 && traveler.getProgression().getLevel() >= 4 && closeThreat
                && traveler.onGround() && !traveler.isPassenger() && !traveler.isVehicle() && canShootAt(target)) {
            beginAerialShot(target, weapon);
            return;
        }
        if (!ordinaryPriority && drawingWeapon.isEmpty() && skystrikeCooldownTicks == 0
                && traveler.getProgression().getLevel() >= 16 && canShootAt(target) && shouldUseSkystrike(target)) {
            skystrikeTarget = target;
            skystrikeWeapon = weapon;
            skystrikeCooldownTicks = SKYSTRIKE_COOLDOWN;
            traveler.beginSkystrike();
            return;
        }
        if (!ordinaryPriority && drawingWeapon.isEmpty() && piercingArrowCooldownTicks == 0
                && traveler.getProgression().getLevel() >= 7 && canShootAt(target) && shouldUsePiercingArrow(target)) {
            beginSkillArrow(target, weapon, charged, true);
            return;
        }
        if (!ordinaryPriority && drawingWeapon.isEmpty() && hunterShotCooldownTicks == 0
                && traveler.getProgression().getLevel() >= 12 && !closeThreat && canShootAt(target)) {
            beginChanneledShot(target, weapon, false);
            return;
        }
        if (!ordinaryPriority && drawingWeapon.isEmpty() && arrowRainCooldownTicks == 0
                && traveler.getProgression().getLevel() >= 10 && canShootAt(target)
                && shouldUseArrowRain(target)) {
            beginChanneledShot(target, weapon, true);
            return;
        }
        if (!ordinaryPriority && drawingWeapon.isEmpty() && ricochetCooldownTicks == 0 && canShootAt(target)) {
            beginSkillArrow(target, weapon, charged, false);
            return;
        }
        tickDrawing(weapon);
        int requiredTicks = weapon.getItem() instanceof CrossbowItem
                ? charged ? 1 : CrossbowItem.getChargeDuration(weapon, traveler) : 20;
        if (drawTicks < requiredTicks || now < nextShotTick) {
            return;
        }
        if (!traveler.getCombat().canEngage(target) || traveler.distanceToSqr(target) > RANGE_SQUARED
                || !traveler.getMovement().hasLoadedLineOfSight(target)) {
            stopDrawing();
            return;
        }
        boolean fired = shoot(target, weapon, charged, false, false, false);
        stopDrawing();
        if (fired) {
            nextShotTick = now + SHOT_INTERVAL;
        }
    }

    private void tickSkystrike() {
        LivingEntity target = skystrikeTarget;
        ItemStack weapon = skystrikeWeapon;
        if (target == null || weapon.isEmpty() || traveler.getMainHandItem() != weapon
                || !canShootAt(target) || !canLoad(weapon)) {
            cancelCasting();
            return;
        }
        if (drawingWeapon != weapon || !traveler.isUsingItem()
                || traveler.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            stopDrawing();
            skystrikeTarget = target;
            skystrikeWeapon = weapon;
            traveler.startUsingItem(InteractionHand.MAIN_HAND);
            drawingWeapon = weapon;
            drawingMainHand = true;
        }
        boolean charged = weapon.getItem() instanceof CrossbowItem && CrossbowItem.isCharged(weapon);
        faceTarget(target, weapon);
        drawTicks++;
        int requiredTicks = weapon.getItem() instanceof CrossbowItem
                ? charged ? 1 : CrossbowItem.getChargeDuration(weapon, traveler) : 20;
        if (drawTicks < requiredTicks || traveler.level().getGameTime() < nextShotTick) {
            return;
        }
        boolean full = hasFullStringForce();
        if (!shoot(target, weapon, charged, false, false, false, full, false, null, true)) {
            cancelCasting();
            return;
        }
        if (full) {
            consumeFullStringForce();
        }
        nextShotTick = traveler.level().getGameTime() + SHOT_INTERVAL;
        cancelCasting();
    }

    private boolean shouldUseSkystrike(LivingEntity target) {
        return TravelerExperience.isBoss(target) || TravelerExperience.isElite(target);
    }

    private boolean shouldUseArrowRain(LivingEntity target) {
        int targets = traveler.level().getEntitiesOfClass(LivingEntity.class, target.getBoundingBox().inflate(6.0),
                enemy -> enemy != target && traveler.getCombat().canAffectWithSkill(enemy)
                        && traveler.getMovement().hasLoadedLineOfSight(enemy)).size();
        return targets >= 1 && TravelerRangedProjectiles.canStartArrowRain(traveler, target.getBoundingBox().getCenter());
    }

    private boolean shouldUsePiercingArrow(LivingEntity target) {
        if (target.getArmorValue() >= 8 || !TravelerRangedProjectiles.hasBleed(traveler, target)) {
            return true;
        }
        Vec3 origin = traveler.getEyePosition().add(0.0, -0.1, 0.0);
        Vec3 end = origin.add(target.getBoundingBox().getCenter().subtract(origin).normalize().scale(20.0));
        if (!TravelerRangedProjectiles.allowedSegment(traveler, origin, end)) {
            return false;
        }
        Vec3 limit = traveler.level().clip(new ClipContext(origin, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, traveler)).getLocation();
        return !traveler.level().getEntitiesOfClass(LivingEntity.class,
                new net.minecraft.world.phys.AABB(origin, limit).inflate(0.3),
                enemy -> enemy != target && traveler.getCombat().canAffectWithSkill(enemy)
                        && enemy.getBoundingBox().inflate(0.3).clip(origin, limit).isPresent()).isEmpty();
    }

    private void faceTarget(LivingEntity target, ItemStack weapon) {
        Vec3 origin = traveler.getEyePosition().add(0.0, -0.1, 0.0);
        Vec3 aim = target.getBoundingBox().getCenter().subtract(origin);
        float speed = weapon.getItem() instanceof CrossbowItem ? 3.15F : 3.0F;
        double flightTicks = aim.length() / speed;
        Vec3 direction = traveler.isPiercingArrowCasting() || traveler.isArrowRainCasting() ? aim
                : aim.add(0.0, 0.025 * flightTicks * flightTicks, 0.0);
        float yaw = (float) (Mth.atan2(direction.z, direction.x) * Mth.RAD_TO_DEG) - 90.0F;
        traveler.setYRot(yaw);
        traveler.setYHeadRot(yaw);
        traveler.yBodyRot = yaw;
        if (traveler.isAerialShotCasting()) {
            traveler.setAerialShotYaw(yaw);
        }
        traveler.getLookControl().setLookAt(target, 360.0F, 360.0F);
        traveler.setXRot((float) -(Mth.atan2(direction.y, direction.horizontalDistance()) * Mth.RAD_TO_DEG));
    }

    private boolean shoot(LivingEntity target, ItemStack weapon, boolean charged, boolean ricochet, boolean aerial,
            boolean piercing) {
        return shoot(target, weapon, charged, ricochet, aerial, piercing, false, false, null);
    }

    private boolean shoot(LivingEntity target, ItemStack weapon, boolean charged, boolean ricochet, boolean aerial,
            boolean piercing, boolean fullStringForce, boolean hunter, @Nullable Vec3 rainAim) {
        return shoot(target, weapon, charged, ricochet, aerial, piercing, fullStringForce, hunter, rainAim, false);
    }

    private boolean shoot(LivingEntity target, ItemStack weapon, boolean charged, boolean ricochet, boolean aerial,
            boolean piercing, boolean fullStringForce, boolean hunter, @Nullable Vec3 rainAim, boolean skystrike) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        boolean rain = rainAim != null;
        ItemStack ammunition = findAmmunition(traveler, weapon);
        List<ItemStack> projectiles = charged ? List.of()
                : drawProjectiles(level, weapon, ammunition, ricochet || aerial || piercing || rain || skystrike);
        if (!charged && projectiles.isEmpty()) {
            return false;
        }
        if ((ricochet || aerial || piercing || rain || skystrike) && charged) {
            var loaded = weapon.get(DataComponents.CHARGED_PROJECTILES);
            weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(List.of(loaded.getItems().getFirst())));
        }
        traveler.getSupplies().setChanged();
        faceTarget(target, weapon);
        TravelerRangedProjectiles.beginShot(traveler, ricochet, aerial, piercing, skystrike,
                hunter ? 5 : skystrike ? 6 : rain ? 3 : piercing ? 2 : aerial ? 1 : ricochet ? 0 : -1,
                hunter ? 2.8 : skystrike ? 4.5 : rain ? 0.7 : piercing ? 1.3 : aerial ? 1.5 : ricochet ? 1.2 : 1.0,
                fullStringForce, hunter, rainAim);
        boolean fired;
        try {
            if (weapon.getItem() instanceof CrossbowItem crossbow) {
                if (!charged) {
                    weapon.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(projectiles));
                }
                crossbow.performShooting(level, traveler, InteractionHand.MAIN_HAND, weapon, 3.15F, 0.0F, null);
            } else if (weapon.getItem() instanceof BowItem bow) {
                float spread = EnchantmentHelper.processProjectileSpread(level, weapon, traveler, 0.0F);
                float step = projectiles.size() == 1 ? 0.0F : 2.0F * spread / (projectiles.size() - 1);
                float offset = (projectiles.size() - 1) % 2 * step / 2.0F;
                for (int index = 0; index < projectiles.size(); index++) {
                    ItemStack projectile = projectiles.get(index);
                    var arrow = ((ArrowItem) projectile.getItem()).createArrow(level, projectile, traveler, weapon);
                    arrow = bow.customArrow(arrow, projectile, weapon);
                    float angle = offset + (index % 2 == 0 ? 1.0F : -1.0F) * ((index + 1) / 2) * step;
                    Vec3 arrowAim = (rain ? rainAim : target.getBoundingBox().getCenter()).subtract(arrow.position());
                    double arrowFlightTicks = arrowAim.length() / 3.0;
                    // 穿心与箭雨引导箭无重力，直接指向目标点；其余保留抛物线补偿。
                    Vec3 arrowDirection = (piercing || rain ? arrowAim
                            : arrowAim.add(0.0, 0.025 * arrowFlightTicks * arrowFlightTicks, 0.0))
                            .yRot(angle * Mth.DEG_TO_RAD);
                    arrow.shoot(arrowDirection.x, arrowDirection.y, arrowDirection.z, 3.0F, 0.0F);
                    arrow.setCritArrow(false);
                    level.addFreshEntity(arrow);
                    weapon.hurtAndBreak(1, traveler, EquipmentSlot.MAINHAND);
                    if (weapon.isEmpty()) {
                        break;
                    }
                }
                level.playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(), SoundEvents.ARROW_SHOOT,
                        SoundSource.NEUTRAL, 1.0F, 1.0F / (traveler.getRandom().nextFloat() * 0.4F + 1.2F) + 0.5F);
            }
        } finally {
            fired = TravelerRangedProjectiles.endShot(traveler);
        }
        if (fired) {
            lookBackTarget = target;
            lookBackUntilTick = level.getGameTime() + 3;
        }
        return fired;
    }

    private void tickDrawing(ItemStack weapon) {
        if (drawingWeapon != weapon || !traveler.isUsingItem()
                || traveler.getUsedItemHand() != InteractionHand.MAIN_HAND) {
            stopDrawing();
            traveler.startUsingItem(InteractionHand.MAIN_HAND);
            drawingWeapon = weapon;
            drawingMainHand = true;
        }
        drawTicks++;
    }

    private void stopDrawing() {
        // 弓弩耗尽时手中栈已为空，须以独立拉弦标志停止，否则会卡在持续使用状态。
        if (drawingMainHand && traveler.isUsingItem()
                && traveler.getUsedItemHand() == InteractionHand.MAIN_HAND) {
            traveler.stopUsingItem();
        }
        drawingWeapon = ItemStack.EMPTY;
        drawingMainHand = false;
        drawTicks = 0;
        aerialRecoveryDrawing = false;
    }

    void stop() {
        stopDrawing();
        lookBackTarget = null;
        retreating = false;
        approaching = false;
        nextRepathTick = 0;
    }

    private List<ItemStack> drawProjectiles(ServerLevel level, ItemStack weapon, ItemStack ammunition, boolean singleArrow) {
        if (ammunition.isEmpty()) {
            return List.of();
        }
        int count = singleArrow ? 1 : EnchantmentHelper.processProjectileCount(level, weapon, traveler, 1);
        if (count <= 0) {
            return List.of();
        }
        boolean infinite = ammunition.is(Items.ARROW)
                && EnchantmentHelper.processAmmoUse(level, weapon, ammunition, 1) == 0;
        ItemStack projectile = ammunition.copyWithCount(1);
        if (!infinite) {
            ammunition.shrink(1);
        }
        List<ItemStack> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            ItemStack copy = projectile.copy();
            if (infinite || index > 0) {
                copy.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
            }
            result.add(copy);
        }
        return result;
    }
}
