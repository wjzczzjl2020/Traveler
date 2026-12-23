package com.traveler.entity;

import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerProgression.BerserkerAbility;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.TargetGoal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.MobEffectEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class TravelerBerserkerSkills {
    public static final int CROSS_CUT_DURATION = 18;
    public static final int CHARGE_ENTER_TICKS = 6;
    public static final int CHARGE_STOP_TICKS = 10;
    public static final int WARCRY_DURATION = 18;
    public static final int RAGNAROK_DURATION = 16;
    public static final int BLOOD_HEAVY_DURATION = 20;
    public static final int BLOOD_DANCE_DURATION = 40;
    private static final int[] BLOOD_DANCE_CONTACTS = {4, 9, 14, 19, 24, 29, 34};
    private static final int PURSUIT_DURATION = 80;
    private static final int PURSUIT_COOLDOWN = 120;
    private static final double DANCE_STEP = 0.12;
    private static final double DANCE_MAX_DISTANCE = 2.0;
    private static final int RAGNAROK_BASE_TICKS = 400;
    private static final int RAGNAROK_MAX_TICKS = 800;
    private static final int RETALIATION_COOLDOWN = 100;
    private static final double SECTOR_RADIUS = 3.0;
    private static final double SECTOR_MIN_DOT = Math.cos(Math.toRadians(50.0));
    private static final double CHARGE_RANGE = 6.0;
    private static final double CHARGE_SPEED = 0.6;
    private static final double NEARBY_RADIUS = 5.0;
    private static final int MAX_NEARBY_ENEMIES = 6;
    private static final int WARCRY_EFFECT_TICKS = 200;
    private static final ResourceLocation BLOOD_STEP = id("blood_step");
    private static final ResourceLocation BOLD_BODY = id("bold_body_knockback");
    private static final ResourceLocation WARCRY_SPEED = id("warcry_attack_speed");
    private static final ResourceLocation UNYIELDING_SPEED = id("unyielding_attack_speed");
    private static final ResourceLocation RAGNAROK_SPEED = id("ragnarok_movement_speed");
    private static final ResourceLocation KILLING_TIME_SPEED = id("killing_time_attack_speed");
    private static final ResourceLocation PURSUIT_SPEED = id("pursuit_movement_speed");
    private static final ResourceLocation HOLD_THE_LINE = id("hold_the_line");
    private static final TagKey<EntityType<?>> TAUNT_IMMUNE = TagKey.create(Registries.ENTITY_TYPE, id("taunt_immune"));
    private static final Map<Mob, Taunt> TAUNTS = new WeakHashMap<>();
    private final TravelerEntity traveler;
    private int crossCutCooldown;
    private int chargeCooldown;
    private int warcryCooldown;
    private int warcryTicks;
    private int ragnarokCooldown;
    private int bloodHeavyCooldown;
    private int ragnarokTicks;
    private int ragnarokElapsed;
    private int ragnarokExtended;
    private int retaliationCooldown;
    private int bloodDanceCooldown;
    private int pursuitCooldown;
    private int killingTimeStacks;
    private long killingTimeUntil;
    private long pursuitUntil;
    private boolean pursuitAttackReady;
    private boolean actionStacked;
    private double danceDistance;
    private long retaliationUntil;
    private boolean actionRenewed;
    private long battleHardenedUntil;
    private int quietTicks;
    private int regenerationTicks;
    private long lastActivityTick = Long.MIN_VALUE;
    private int nearbyEnemyCount;
    private boolean pursuing;
    @Nullable
    private UUID empoweredTarget;
    @Nullable
    private BerserkerAbility casting;
    @Nullable
    private LivingEntity primary;
    private int phase;
    private long phaseStart;
    private float yaw;
    private int hitMask;
    private boolean dualWield;
    private InteractionHand singleHand = InteractionHand.MAIN_HAND;
    private Object action = new Object();
    private float healingBudget;
    private float healingUsed;
    private Vec3 chargeDirection = Vec3.ZERO;
    private Vec3 chargeEnd = Vec3.ZERO;
    private double chargeDistance;
    private final Set<UUID> chargedTargets = new HashSet<>();

    public TravelerBerserkerSkills(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    public void load(CompoundTag tag) {
        resetTransientState();
        crossCutCooldown = Mth.clamp(tag.getInt("CrossCutCooldown"), 0, BerserkerAbility.CROSS_CUT.cooldownTicks());
        chargeCooldown = Mth.clamp(tag.getInt("ChargeCooldown"), 0, BerserkerAbility.CHARGE.cooldownTicks());
        warcryCooldown = Mth.clamp(tag.getInt("WarcryCooldown"), 0, BerserkerAbility.WARCRY.cooldownTicks());
        warcryTicks = traveler.getProgression().isBerserker(7)
                ? Mth.clamp(tag.getInt("WarcryTicks"), 0, WARCRY_EFFECT_TICKS) : 0;
        ragnarokCooldown = Mth.clamp(tag.getInt("RagnarokCooldown"), 0, BerserkerAbility.RAGNAROK.cooldownTicks());
        bloodHeavyCooldown = Mth.clamp(tag.getInt("BloodHeavyCooldown"), 0, BerserkerAbility.BLOOD_HEAVY.cooldownTicks());
        retaliationCooldown = Mth.clamp(tag.getInt("RetaliationCooldown"), 0, RETALIATION_COOLDOWN);
        bloodDanceCooldown = Mth.clamp(tag.getInt("BloodDanceCooldown"), 0, BerserkerAbility.BLOOD_DANCE.cooldownTicks());
        pursuitCooldown = Mth.clamp(tag.getInt("PursuitCooldown"), 0, PURSUIT_COOLDOWN);
        ragnarokElapsed = Mth.clamp(tag.getInt("RagnarokElapsed"), 0, RAGNAROK_MAX_TICKS);
        ragnarokExtended = Mth.clamp(tag.getInt("RagnarokExtended"), 0, RAGNAROK_MAX_TICKS - RAGNAROK_BASE_TICKS);
        ragnarokTicks = traveler.getProgression().isBerserker(10)
                ? Mth.clamp(tag.getInt("RagnarokTicks"), 0,
                        Math.max(0, RAGNAROK_BASE_TICKS + ragnarokExtended - ragnarokElapsed)) : 0;
        traveler.syncRagnarokState(ragnarokTicks > 0 ? now() + ragnarokTicks : 0L);
        traveler.clearRagnarokPulse();
        if (isRagnarokActive()) clearSupportedControls();
        refreshAttributes();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("CrossCutCooldown", crossCutCooldown);
        tag.putInt("ChargeCooldown", chargeCooldown);
        tag.putInt("WarcryCooldown", warcryCooldown);
        tag.putInt("WarcryTicks", warcryTicks);
        tag.putInt("RagnarokCooldown", ragnarokCooldown);
        tag.putInt("BloodHeavyCooldown", bloodHeavyCooldown);
        tag.putInt("RagnarokTicks", ragnarokTicks);
        tag.putInt("RagnarokElapsed", ragnarokElapsed);
        tag.putInt("RagnarokExtended", ragnarokExtended);
        tag.putInt("RetaliationCooldown", retaliationCooldown);
        tag.putInt("BloodDanceCooldown", bloodDanceCooldown);
        tag.putInt("PursuitCooldown", pursuitCooldown);
        return tag;
    }

    public void tick() {
        if (crossCutCooldown > 0) crossCutCooldown--;
        if (chargeCooldown > 0) chargeCooldown--;
        if (warcryCooldown > 0) warcryCooldown--;
        if (warcryTicks > 0) warcryTicks--;
        if (ragnarokCooldown > 0) ragnarokCooldown--;
        if (bloodHeavyCooldown > 0) bloodHeavyCooldown--;
        if (retaliationCooldown > 0) retaliationCooldown--;
        if (bloodDanceCooldown > 0) bloodDanceCooldown--;
        if (pursuitCooldown > 0) pursuitCooldown--;
        if (!traveler.getProgression().isBerserker(13) || now() >= killingTimeUntil) killingTimeStacks = 0;
        if (!traveler.getProgression().isBerserker(14) || now() >= pursuitUntil) {
            pursuitUntil = 0L;
            pursuitAttackReady = false;
        }
        if (!traveler.getProgression().isBerserker(11)) retaliationUntil = 0L;
        if (ragnarokTicks > 0) {
            ragnarokElapsed++;
            ragnarokTicks--;
            if (ragnarokTicks == 0 || !traveler.getProgression().isBerserker(10)) endRagnarok();
        }
        if (isRagnarokActive()) clearSupportedControls();
        if (!traveler.getProgression().isBerserker(7)) warcryTicks = 0;
        LivingEntity target = traveler.getTarget();
        if (empoweredTarget != null && (target == null || !empoweredTarget.equals(target.getUUID())
                || !traveler.getCombat().canEngage(target) || !hasDualWeapons()
                || !traveler.getMovement().hasLoadedLineOfSight(target))) empoweredTarget = null;
        refreshAttributes();
        if (casting != null) tickCasting();
        tickRegeneration();
    }

    public void refreshAttributes() {
        if (traveler.level().isClientSide) return;
        boolean active = traveler.isAlive() && traveler.getProgression().isBerserker(1);
        LivingEntity target = traveler.getTarget();
        pursuing = active && traveler.getProgression().isBerserker(2) && canAct() && casting == null
                && target != null && traveler.getCombat().canEngage(target)
                && !traveler.isWithinMeleeAttackRange(target)
                && !traveler.getNavigation().isDone() && traveler.getNavigation().getPath() != null
                && traveler.getMovement().isCombatPathAllowed(traveler.getNavigation().getPath())
                && traveler.getMovement().hasLoadedLineOfSight(target);
        nearbyEnemyCount = active && traveler.getProgression().isBerserker(8) ? nearbyEnemies().size() : 0;
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), BLOOD_STEP, pursuing ? 0.1 : 0.0,
                Operation.ADD_MULTIPLIED_TOTAL);
        refreshHealthAttributes();
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), WARCRY_SPEED,
                active && warcryTicks > 0 ? 0.1 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), RAGNAROK_SPEED,
                isRagnarokActive() ? 0.1 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        killingTimeStacks = Math.min(killingTimeStacks, getKillingTimeLimit());
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), KILLING_TIME_SPEED,
                getKillingTimeStacks() * 0.02, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), PURSUIT_SPEED,
                getPursuitTicks() > 0 ? 0.2 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.ARMOR), HOLD_THE_LINE, nearbyEnemyCount * 0.05,
                Operation.ADD_MULTIPLIED_TOTAL);
    }

    public void refreshHealthAttributes() {
        if (traveler.level().isClientSide) return;
        updateModifier(traveler.getAttribute(Attributes.KNOCKBACK_RESISTANCE), BOLD_BODY,
                traveler.isAlive() && traveler.getProgression().isBerserker(3)
                        && traveler.getHealth() < traveler.getMaxHealth() * 0.5F ? 0.4 : 0.0, Operation.ADD_VALUE);
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), UNYIELDING_SPEED,
                getUnyieldingStacks() * 0.03, Operation.ADD_MULTIPLIED_TOTAL);
    }

    private static void updateModifier(@Nullable AttributeInstance attribute, ResourceLocation id,
            double amount, Operation operation) {
        if (attribute == null) return;
        AttributeModifier current = attribute.getModifier(id);
        if (current != null && current.amount() == amount && current.operation() == operation) return;
        if (current != null) attribute.removeModifier(id);
        if (amount != 0.0) attribute.addTransientModifier(new AttributeModifier(id, amount, operation));
    }

    private List<LivingEntity> nearbyEnemies() {
        List<LivingEntity> enemies = traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(NEARBY_RADIUS), enemy -> traveler.distanceToSqr(enemy) <= 25.0
                        && traveler.getCombat().canAffectWithSkill(enemy)
                        && traveler.getMovement().hasLoadedLineOfSight(enemy));
        enemies.sort(Comparator.comparingDouble((LivingEntity enemy) -> traveler.distanceToSqr(enemy)).thenComparingInt(LivingEntity::getId));
        return enemies.size() <= MAX_NEARBY_ENEMIES ? enemies : enemies.subList(0, MAX_NEARBY_ENEMIES);
    }

    public boolean tryStartSkill(LivingEntity target) {
        if (!canAct() || traveler.isSkillCasting() || !traveler.getCombat().canEngage(target)
                || !traveler.getMovement().hasLoadedLineOfSight(target) || !hasWeapon()) return false;
        if (traveler.getProgression().isBerserker(12) && bloodHeavyCooldown == 0
                && traveler.getHealth() < traveler.getMaxHealth() * 0.7F && canHeavyStrike(target, yawTo(target))) {
            startBloodHeavy(target);
            return true;
        }
        if (traveler.getProgression().isBerserker(10) && ragnarokCooldown == 0 && !isRagnarokActive()
                && traveler.distanceToSqr(target) <= 25.0
                && (TravelerExperience.isBoss(target) || TravelerExperience.isElite(target) || nearbyEnemies().size() >= 3)) {
            start(BerserkerAbility.RAGNAROK, target);
            ragnarokCooldown = BerserkerAbility.RAGNAROK.cooldownTicks();
            return true;
        }
        if (traveler.getProgression().isBerserker(7) && warcryCooldown == 0 && warcryTicks == 0
                && traveler.distanceToSqr(target) <= 25.0
                && (nearbyEnemies().size() >= 2 || traveler.getHealth() < traveler.getMaxHealth() * 0.8F
                        || target instanceof Mob mob && mob.getTarget() != traveler && canTaunt(mob))) {
            start(BerserkerAbility.WARCRY, target);
            warcryCooldown = BerserkerAbility.WARCRY.cooldownTicks();
            return true;
        }
        if (traveler.getProgression().isBerserker(16) && bloodDanceCooldown == 0 && canStartBloodDance(target)) {
            start(BerserkerAbility.BLOOD_DANCE, target);
            bloodDanceCooldown = BerserkerAbility.BLOOD_DANCE.cooldownTicks();
            healingBudget = traveler.getMaxHealth() * 0.2F;
            return true;
        }
        if (traveler.getProgression().isBerserker(4) && chargeCooldown == 0 && !traveler.isPassenger()
                && traveler.getHealth() >= traveler.getMaxHealth() * 0.35F
                && !traveler.isWithinMeleeAttackRange(target) && traveler.distanceToSqr(target) <= 64.0) {
            Vec3 destination = findChargeEnd(target);
            if (destination != null) {
                start(BerserkerAbility.CHARGE, target);
                chargeEnd = destination;
                Vec3 delta = chargeEnd.subtract(traveler.position());
                chargeDirection = new Vec3(delta.x, 0.0, delta.z).normalize();
                chargeCooldown = BerserkerAbility.CHARGE.cooldownTicks();
                return true;
            }
        }
        if (traveler.getProgression().isBerserker(12) && bloodHeavyCooldown == 0
                && canHeavyStrike(target, yawTo(target))
                && (crossCutCooldown > 0 || nearbyEnemies().stream().filter(enemy -> inSector(enemy, yawTo(target))).count() < 2)) {
            startBloodHeavy(target);
            return true;
        }
        if (crossCutCooldown == 0 && inSector(target, yawTo(target))) {
            start(BerserkerAbility.CROSS_CUT, target);
            crossCutCooldown = BerserkerAbility.CROSS_CUT.cooldownTicks();
            return true;
        }
        return false;
    }

    private boolean canStartBloodDance(LivingEntity target) {
        return !traveler.isPassenger() && traveler.onGround() && !traveler.isInWater() && !traveler.isInLava()
                && traveler.getHealth() >= traveler.getMaxHealth() * 0.35F
                && canHeavyStrike(target, yawTo(target))
                && isSafeChargePosition(traveler.position())
                && (TravelerExperience.isBoss(target) || TravelerExperience.isElite(target)
                        || nearbyEnemies().stream().filter(enemy -> inSector(enemy, yawTo(target))).count() >= 2);
    }

    private void startBloodHeavy(LivingEntity target) {
        start(BerserkerAbility.BLOOD_HEAVY, target);
        bloodHeavyCooldown = BerserkerAbility.BLOOD_HEAVY.cooldownTicks();
        healingBudget = traveler.getMaxHealth() * 0.1F;
    }

    private boolean canHeavyStrike(LivingEntity target, float facing) {
        InteractionHand hand = TravelerCombat.isBerserkerWeapon(traveler.getMainHandItem())
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        return inSector(target, facing) && traveler.isWithinBerserkerMeleeRange(target, hand);
    }

    private void start(BerserkerAbility ability, LivingEntity target) {
        traveler.stopUsingItem();
        traveler.getNavigation().stop();
        traveler.clearBerserkerSwing();
        empoweredTarget = null;
        casting = ability;
        primary = target;
        phase = 0;
        phaseStart = now();
        hitMask = 0;
        yaw = ability == BerserkerAbility.RAGNAROK ? traveler.getYRot() : yawTo(target);
        dualWield = hasDualWeapons();
        singleHand = TravelerCombat.isBerserkerWeapon(traveler.getMainHandItem())
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        chargedTargets.clear();
        chargeDistance = 0.0;
        danceDistance = 0.0;
        beginAction();
        traveler.beginBerserkerSkillPose(dualWield, singleHand);
        syncPhase(singleHand);
    }

    private void tickCasting() {
        if (!canAct() || casting == null || !traveler.getProgression().isBerserker(casting.unlockLevel())
                || !casting.allowsMounted() && traveler.isPassenger() || !hasWeapon()
                || primary == null || !traveler.getCombat().canEngage(primary)
                || !traveler.getMovement().hasLoadedLineOfSight(primary)) {
            cancelCasting();
            return;
        }
        traveler.getNavigation().stop();
        long elapsed = now() - phaseStart;
        if (casting == BerserkerAbility.BLOOD_HEAVY && elapsed < 6) {
            yaw = yawTo(primary);
            syncPhase(singleHand);
        } else if (casting == BerserkerAbility.RAGNAROK) {
            yaw = traveler.getYRot();
            syncPhase(singleHand);
        } else if (casting == BerserkerAbility.BLOOD_DANCE) {
            if (!traveler.onGround() || traveler.isInWater() || traveler.isInLava()
                    || !isSafeChargePosition(traveler.position())) {
                cancelCasting();
                return;
            }
            boolean contactWindow = false;
            for (int contact : BLOOD_DANCE_CONTACTS) {
                if (elapsed >= contact - 1 && elapsed <= contact) contactWindow = true;
            }
            if (!contactWindow && elapsed < 34) yaw = Mth.approachDegrees(yaw, yawTo(primary), 12.0F);
            syncPhase(singleHand);
        }
        if (casting != BerserkerAbility.RAGNAROK) {
            traveler.setYRot(yaw);
            traveler.setYHeadRot(yaw);
            traveler.yBodyRot = yaw;
        }
        if (casting == BerserkerAbility.CROSS_CUT) {
            if (elapsed >= 6 && (hitMask & 1) == 0) {
                hitMask |= 1;
                phase = 1;
                strikeSector(dualWield ? InteractionHand.MAIN_HAND : singleHand, 0.7F);
            }
            if (casting == BerserkerAbility.CROSS_CUT && elapsed >= 12 && (hitMask & 2) == 0) {
                hitMask |= 2;
                phase = 2;
                strikeSector(dualWield ? InteractionHand.OFF_HAND : singleHand, 0.7F);
            }
            if (elapsed >= CROSS_CUT_DURATION) cancelCasting();
        } else if (casting == BerserkerAbility.WARCRY) {
            if (elapsed >= 6 && (hitMask & 1) == 0) {
                hitMask |= 1;
                warcryTicks = WARCRY_EFFECT_TICKS;
                phase = 1;
                syncPhase(singleHand);
                traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                        net.minecraft.sounds.SoundEvents.RAVAGER_ROAR, net.minecraft.sounds.SoundSource.NEUTRAL, 0.4F, 1.5F);
                applyTaunts();
                refreshAttributes();
            }
            if (elapsed >= WARCRY_DURATION) cancelCasting();
        } else if (casting == BerserkerAbility.CHARGE) {
            tickCharge(elapsed);
        } else if (casting == BerserkerAbility.RAGNAROK) {
            if (elapsed >= 4 && (hitMask & 1) == 0) {
                hitMask |= 1;
                phase = 1;
                syncPhase(singleHand);
                activateRagnarok();
            }
            if (elapsed >= RAGNAROK_DURATION) cancelCasting();
        } else if (casting == BerserkerAbility.BLOOD_HEAVY) {
            if (elapsed >= 8 && (hitMask & 1) == 0) {
                hitMask |= 1;
                phase = 1;
                syncPhase(singleHand);
                traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                        net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 0.65F);
                if (canHeavyStrike(primary, yaw) && traveler.hurtBerserkerSkillTarget(primary, singleHand, 1.8F, action)) {
                    traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                            net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_STRONG, net.minecraft.sounds.SoundSource.NEUTRAL, 0.8F, 0.65F);
                }
            }
            if (elapsed >= BLOOD_HEAVY_DURATION) cancelCasting();
        } else if (casting == BerserkerAbility.BLOOD_DANCE) {
            if (elapsed < 34) stepBloodDance();
            for (int index = 0; index < BLOOD_DANCE_CONTACTS.length && casting == BerserkerAbility.BLOOD_DANCE; index++) {
                if (elapsed == BLOOD_DANCE_CONTACTS[index] && (hitMask & (1 << index)) == 0) {
                    hitMask |= 1 << index;
                    phase = index + 1;
                    InteractionHand hand = dualWield && index % 2 == 1
                            ? InteractionHand.OFF_HAND : singleHand;
                    strikeSector(hand, index == 6 ? 1.2F : 0.55F);
                }
            }
            if (casting == BerserkerAbility.BLOOD_DANCE && elapsed >= BLOOD_DANCE_DURATION) {
                long finishedStart = phaseStart;
                float restored = healingUsed;
                cancelCasting();
                if (restored > 0.0F) {
                    com.traveler.TravelerNetwork.sendBerserkerDanceFinished(traveler, finishedStart, restored);
                    traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                            net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP,
                            net.minecraft.sounds.SoundSource.NEUTRAL, 0.45F, 0.65F);
                }
            }
        }
    }

    private void stepBloodDance() {
        if (danceDistance >= DANCE_MAX_DISTANCE || traveler.isWithinBerserkerMeleeRange(primary, singleHand)) return;
        Vec3 direction = new Vec3(-Math.sin(yaw * Mth.DEG_TO_RAD), 0.0, Math.cos(yaw * Mth.DEG_TO_RAD));
        Vec3 offset = primary.position().subtract(traveler.position());
        double forward = offset.dot(direction) - (traveler.getBbWidth() + primary.getBbWidth()) * 0.5 - 0.2;
        double distance = Math.min(DANCE_STEP, Math.min(DANCE_MAX_DISTANCE - danceDistance, forward));
        if (distance <= 0.0) return;
        Vec3 start = traveler.position();
        Vec3 step = direction.scale(distance);
        for (int sample = 1; sample <= 3; sample++) {
            if (!isSafeChargePosition(start.add(step.scale(sample / 3.0)))) return;
        }
        traveler.move(MoverType.SELF, step);
        traveler.setDeltaMovement(new Vec3(0.0, traveler.getDeltaMovement().y, 0.0));
        Vec3 actual = traveler.position().subtract(start);
        danceDistance += Math.sqrt(actual.x * actual.x + actual.z * actual.z);
    }

    private void strikeSector(InteractionHand hand, float multiplier) {
        if (!TravelerCombat.isBerserkerWeapon(traveler.getItemInHand(hand))) {
            cancelCasting();
            return;
        }
        syncPhase(hand);
        List<LivingEntity> enemies = traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(SECTOR_RADIUS, 1.5, SECTOR_RADIUS), enemy -> inSector(enemy, yaw));
        enemies.sort(Comparator.comparingDouble((LivingEntity enemy) -> traveler.distanceToSqr(enemy)).thenComparingInt(LivingEntity::getId));
        BerserkerAbility ability = casting;
        boolean finisher = ability == BerserkerAbility.BLOOD_DANCE && phase == 7;
        traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, net.minecraft.sounds.SoundSource.NEUTRAL,
                finisher ? 0.85F : 0.65F, finisher ? 0.6F : 0.85F);
        boolean hit = false;
        for (LivingEntity enemy : enemies) {
            if (casting != ability) break;
            if (ability == BerserkerAbility.BLOOD_DANCE && !traveler.isWithinBerserkerMeleeRange(enemy, hand)) continue;
            float damage = finisher ? multiplier + 0.8F * Mth.clamp(1.0F - enemy.getHealth() / enemy.getMaxHealth(), 0.0F, 1.0F)
                    : multiplier;
            hit |= traveler.hurtBerserkerSkillTarget(enemy, hand, damage, action);
        }
        if (hit) traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_STRONG, net.minecraft.sounds.SoundSource.NEUTRAL, 0.65F, 0.9F);
    }

    private boolean inSector(LivingEntity target, float facing) {
        double dx = target.getX() - traveler.getX();
        double dz = target.getZ() - traveler.getZ();
        double distance = dx * dx + dz * dz;
        return distance <= SECTOR_RADIUS * SECTOR_RADIUS && Math.abs(target.getY() - traveler.getY()) <= 1.5
                && (distance < 1.0E-7 || (-Math.sin(facing * Mth.DEG_TO_RAD) * dx
                        + Math.cos(facing * Mth.DEG_TO_RAD) * dz) / Math.sqrt(distance) >= SECTOR_MIN_DOT)
                && traveler.getCombat().canAffectWithSkill(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    @Nullable
    private Vec3 findChargeEnd(LivingEntity target) {
        if (!traveler.onGround() || traveler.isInWater() || traveler.isInLava()
                || Math.abs(target.getY() - traveler.getY()) > 0.5) return null;
        Vec3 offset = target.position().subtract(traveler.position());
        Vec3 direction = new Vec3(offset.x, 0.0, offset.z).normalize();
        double distance = Math.min(CHARGE_RANGE, Math.sqrt(offset.x * offset.x + offset.z * offset.z)
                - (traveler.getBbWidth() + target.getBbWidth()) * 0.5 - 0.2);
        if (distance < 1.0) return null;
        Vec3 start = traveler.position();
        for (double step = 0.2; step <= distance + 0.2; step += 0.2) {
            if (!isSafeChargePosition(start.add(direction.scale(Math.min(step, distance))))) return null;
        }
        return start.add(direction.scale(distance));
    }

    private boolean isSafeChargePosition(Vec3 position) {
        if (!(traveler.level() instanceof ServerLevel level) || Math.abs(position.y - traveler.getY()) > 0.01) return false;
        AABB box = traveler.getBoundingBox().move(position.subtract(traveler.position()));
        AABB checked = box.inflate(0.15, 0.05, 0.15);
        if (!level.getWorldBorder().isWithinBounds(box)
                || level.isOutsideBuildHeight(BlockPos.containing(box.minX, box.minY - 1.0, box.minZ))
                || level.isOutsideBuildHeight(BlockPos.containing(box.maxX, box.maxY, box.maxZ))) return false;
        for (int x = Mth.floor(checked.minX) >> 4; x <= Mth.floor(checked.maxX) >> 4; x++) {
            for (int z = Mth.floor(checked.minZ) >> 4; z <= Mth.floor(checked.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        if (!level.noCollision(traveler, box) || level.containsAnyLiquid(box)) return false;
        for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(checked.minX, box.minY - 0.1, checked.minZ),
                BlockPos.containing(checked.maxX, box.maxY, checked.maxZ))) {
            if (!traveler.getMovement().isWithinCombatBoundary(Vec3.atBottomCenterOf(pos))) return false;
            var state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(net.minecraft.tags.BlockTags.FIRE)
                    || state.is(net.minecraft.tags.BlockTags.PORTALS) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)
                    || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)) return false;
        }
        for (double dx : new double[] {-traveler.getBbWidth() * 0.45, traveler.getBbWidth() * 0.45}) {
            for (double dz : new double[] {-traveler.getBbWidth() * 0.45, traveler.getBbWidth() * 0.45}) {
                BlockPos feet = BlockPos.containing(position.add(dx, 0.05, dz));
                if (!level.getBlockState(feet.below()).entityCanStandOn(level, feet.below(), traveler)
                        || WalkNodeEvaluator.getPathTypeStatic(traveler, feet) != PathType.WALKABLE) return false;
            }
        }
        return true;
    }

    private void tickCharge(long elapsed) {
        if (!traveler.onGround() || traveler.isInWater() || traveler.isInLava()) {
            cancelCasting();
            return;
        }
        if (phase == 0 && elapsed >= CHARGE_ENTER_TICKS) {
            setPhase(1);
        } else if (phase == 1) {
            Vec3 offset = chargeEnd.subtract(traveler.position());
            double remaining = Math.min(CHARGE_RANGE - chargeDistance,
                    offset.x * chargeDirection.x + offset.z * chargeDirection.z);
            if (elapsed >= 12 || remaining <= 0.05 || traveler.isWithinMeleeAttackRange(primary)) {
                setPhase(2);
                return;
            }
            Vec3 step = chargeDirection.scale(Math.min(CHARGE_SPEED, remaining));
            Vec3 start = traveler.position();
            for (int sample = 1; sample <= 3; sample++) {
                if (!isSafeChargePosition(start.add(step.scale(sample / 3.0)))) {
                    setPhase(2);
                    return;
                }
            }
            traveler.move(MoverType.SELF, step);
            traveler.setDeltaMovement(new Vec3(0.0, traveler.getDeltaMovement().y, 0.0));
            Vec3 end = traveler.position();
            double movedX = end.x - start.x;
            double movedZ = end.z - start.z;
            chargeDistance += Math.sqrt(movedX * movedX + movedZ * movedZ);
            if (end.distanceToSqr(start.add(step)) > 0.0025) {
                setPhase(2);
                return;
            }
            hitChargePath(start, end);
        } else if (phase == 2) {
            if (elapsed >= 5 && (hitMask & 1) == 0) {
                hitMask |= 1;
                strikeSector(dualWield ? InteractionHand.MAIN_HAND : singleHand, 1.2F);
            }
            if (elapsed >= CHARGE_STOP_TICKS) cancelCasting();
        }
    }

    private void hitChargePath(Vec3 start, Vec3 end) {
        AABB swept = traveler.getBoundingBox().minmax(traveler.getBoundingBox().move(start.subtract(end))).inflate(0.35, 0.0, 0.35);
        List<LivingEntity> enemies = traveler.level().getEntitiesOfClass(LivingEntity.class, swept,
                enemy -> !chargedTargets.contains(enemy.getUUID()) && traveler.getCombat().canAffectWithSkill(enemy)
                        && traveler.getMovement().hasLoadedLineOfSight(enemy));
        enemies.sort(Comparator.comparingDouble((LivingEntity enemy) -> traveler.distanceToSqr(enemy)).thenComparingInt(LivingEntity::getId));
        for (LivingEntity enemy : enemies) {
            if (casting != BerserkerAbility.CHARGE) break;
            chargedTargets.add(enemy.getUUID());
            traveler.hurtBerserkerSkillTarget(enemy, dualWield ? InteractionHand.MAIN_HAND : singleHand, 0.7F, action);
        }
    }

    private void setPhase(int value) {
        phase = value;
        phaseStart = now();
        traveler.setDeltaMovement(new Vec3(0.0, traveler.getDeltaMovement().y, 0.0));
        syncPhase(dualWield ? InteractionHand.MAIN_HAND : singleHand);
    }

    private void syncPhase(InteractionHand hand) {
        if (casting != null) traveler.syncBerserkerSkill(casting, phase, phaseStart, yaw, hand);
    }

    public void cancelCasting() {
        boolean charging = casting == BerserkerAbility.CHARGE;
        casting = null;
        primary = null;
        chargedTargets.clear();
        hitMask = 0;
        traveler.endBerserkerSkill();
        if (charging) traveler.setDeltaMovement(new Vec3(0.0, traveler.getDeltaMovement().y, 0.0));
    }

    public void onHandEquipmentChanged() {
        empoweredTarget = null;
        cancelCasting();
    }

    public void resetTransientState() {
        cancelCasting();
        empoweredTarget = null;
        retaliationUntil = 0L;
        killingTimeStacks = 0;
        killingTimeUntil = 0L;
        pursuitUntil = 0L;
        pursuitAttackReady = false;
        actionStacked = false;
        actionRenewed = false;
        healingBudget = 0.0F;
        healingUsed = 0.0F;
        danceDistance = 0.0;
        battleHardenedUntil = 0;
        quietTicks = 0;
        regenerationTicks = 0;
        lastActivityTick = Long.MIN_VALUE;
        pursuing = false;
        nearbyEnemyCount = 0;
        releaseTaunts(traveler);
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), BLOOD_STEP, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.KNOCKBACK_RESISTANCE), BOLD_BODY, 0.0, Operation.ADD_VALUE);
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), WARCRY_SPEED, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), UNYIELDING_SPEED, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), RAGNAROK_SPEED, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), KILLING_TIME_SPEED, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), PURSUIT_SPEED, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        updateModifier(traveler.getAttribute(Attributes.ARMOR), HOLD_THE_LINE, 0.0, Operation.ADD_MULTIPLIED_TOTAL);
    }

    public void onDeath() {
        traveler.clearBerserkerSwing();
        warcryTicks = 0;
        ragnarokTicks = 0;
        traveler.syncRagnarokState(0L);
        traveler.clearRagnarokPulse();
        resetTransientState();
    }

    public void beginAction() {
        action = new Object();
        actionRenewed = false;
        actionStacked = false;
        healingBudget = traveler.getMaxHealth() * 0.06F;
        healingUsed = 0.0F;
    }

    public float beginBasicAttack(LivingEntity target, InteractionHand hand) {
        beginAction();
        boolean empowered = traveler.getProgression().isBerserker(5) && hand == InteractionHand.OFF_HAND
                && hasDualWeapons() && target.getUUID().equals(empoweredTarget);
        empoweredTarget = null;
        boolean retaliation = getRetaliationTicks() > 0;
        retaliationUntil = 0L;
        boolean pursuit = isPursuitAttackReady();
        pursuitAttackReady = false;
        return 1.0F + (empowered ? 0.2F : 0.0F) + (retaliation ? 0.25F : 0.0F) + (pursuit ? 0.3F : 0.0F);
    }

    public void finishBasicAttack(LivingEntity target, InteractionHand hand, boolean effective) {
        if (effective && hand == InteractionHand.MAIN_HAND && traveler.getProgression().isBerserker(5)
                && hasDualWeapons() && traveler.getCombat().isLegalTarget(target)) empoweredTarget = target.getUUID();
    }

    public float onMeleeHit(float healthDamage) {
        if (!traveler.getProgression().isBerserker(1) || healthDamage <= 0.0F) return 0.0F;
        recordCombatActivity();
        if (traveler.getProgression().isBerserker(13)) {
            if (now() >= killingTimeUntil) killingTimeStacks = 0;
            if (!actionStacked) {
                actionStacked = true;
                killingTimeStacks = Math.min(getKillingTimeLimit(), killingTimeStacks + 1);
            }
            killingTimeUntil = now() + 80;
            updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), KILLING_TIME_SPEED,
                    getKillingTimeStacks() * 0.02, Operation.ADD_MULTIPLIED_TOTAL);
        }
        if (traveler.getProgression().isBerserker(6)) battleHardenedUntil = now() + 40;
        float lifesteal = (traveler.getProgression().isBerserker(4) ? 0.03F : 0.0F)
                + (warcryTicks > 0 ? 0.1F : 0.0F) + getUnyieldingStacks() * 0.02F
                + (casting == BerserkerAbility.BLOOD_HEAVY ? 0.2F : 0.0F);
        renewRagnarok();
        float healing = Math.min(healthDamage * lifesteal, Math.min(healingBudget - healingUsed,
                traveler.getMaxHealth() - traveler.getHealth()));
        if (healing <= 0.0F || !traveler.isAlive()) return 0.0F;
        float before = traveler.getHealth();
        traveler.heal(healing);
        float restored = Math.max(0.0F, traveler.getHealth() - before);
        if (restored > healingBudget - healingUsed) {
            restored = Math.max(0.0F, healingBudget - healingUsed);
            traveler.setHealth(before + restored);
        }
        healingUsed += restored;
        return restored;
    }

    public void onReceivedDamage(DamageSource source, float healthDamage) {
        if (!traveler.getProgression().isBerserker(11) || !traveler.isAlive() || healthDamage <= 0.0F
                || retaliationCooldown > 0 || !(source.getEntity() instanceof LivingEntity attacker)
                || !traveler.getCombat().isAllowedTarget(attacker)
                || !(source.getDirectEntity() == attacker
                        && (source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)
                                || source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK_NO_AGGRO)
                                || source.is(net.minecraft.world.damagesource.DamageTypes.PLAYER_ATTACK))
                        || source.getDirectEntity() instanceof net.minecraft.world.entity.projectile.Projectile
                                && source.is(DamageTypeTags.IS_PROJECTILE))) return;
        retaliationUntil = now() + 60;
        retaliationCooldown = RETALIATION_COOLDOWN;
    }

    private void activateRagnarok() {
        ragnarokTicks = RAGNAROK_BASE_TICKS;
        ragnarokElapsed = 0;
        ragnarokExtended = 0;
        traveler.syncRagnarokState(now() + ragnarokTicks);
        traveler.pulseRagnarok(1);
        clearSupportedControls();
        refreshAttributes();
        traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                net.minecraft.sounds.SoundEvents.RAVAGER_ROAR, net.minecraft.sounds.SoundSource.NEUTRAL, 0.45F, 0.75F);
    }

    private void renewRagnarok() {
        if (!isRagnarokActive() || actionRenewed) return;
        actionRenewed = true;
        int added = Math.min(60, Math.min(RAGNAROK_MAX_TICKS - RAGNAROK_BASE_TICKS - ragnarokExtended,
                RAGNAROK_MAX_TICKS - ragnarokElapsed - ragnarokTicks));
        if (added <= 0) return;
        ragnarokTicks += added;
        ragnarokExtended += added;
        traveler.syncRagnarokState(traveler.getRagnarokEnd() + added);
        traveler.pulseRagnarok(ragnarokExtended == RAGNAROK_MAX_TICKS - RAGNAROK_BASE_TICKS ? 3 : 2);
    }

    private void endRagnarok() {
        ragnarokTicks = 0;
        killingTimeStacks = Math.min(killingTimeStacks, 5);
        updateModifier(traveler.getAttribute(Attributes.ATTACK_SPEED), KILLING_TIME_SPEED,
                getKillingTimeStacks() * 0.02, Operation.ADD_MULTIPLIED_TOTAL);
        traveler.syncRagnarokState(0L);
        traveler.pulseRagnarok(4);
        traveler.level().playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(),
                net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_WEAK, net.minecraft.sounds.SoundSource.NEUTRAL, 0.3F, 0.6F);
    }

    private static boolean isSupportedControl(MobEffectInstance effect) {
        return effect.is(TravelerRegistries.STUN) || effect.is(TravelerRegistries.BRUTAL_SLOW)
                || effect.is(MobEffects.MOVEMENT_SLOWDOWN) || effect.is(MobEffects.LEVITATION);
    }

    private void clearSupportedControls() {
        for (MobEffectInstance effect : new ArrayList<>(traveler.getActiveEffects())) {
            if (isSupportedControl(effect)) traveler.removeEffect(effect.getEffect());
        }
        TravelerStun.sync(traveler);
    }

    public static void onEffectApplicable(MobEffectEvent.Applicable event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof TravelerEntity traveler
                && traveler.getBerserkerSkills().isRagnarokActive() && isSupportedControl(event.getEffectInstance())) {
            event.setResult(MobEffectEvent.Applicable.Result.DO_NOT_APPLY);
        }
    }

    public float reduceDamage(DamageSource source, float damage) {
        if (!traveler.getProgression().isBerserker(1) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)
                || source.is(DamageTypeTags.BYPASSES_EFFECTS)) return damage;
        if (getBattleHardenedTicks() > 0) damage *= 0.92F;
        if (warcryTicks > 0) damage *= 0.85F;
        return damage;
    }

    public void recordCombatActivity() {
        quietTicks = 0;
        regenerationTicks = 0;
        lastActivityTick = now();
    }

    private void tickRegeneration() {
        if (!traveler.getProgression().isBerserker(2) || !traveler.isAlive()) return;
        LivingEntity target = traveler.getTarget();
        if (lastActivityTick == now() || target != null && traveler.getCombat().canEngage(target)) {
            quietTicks = 0;
            regenerationTicks = 0;
        } else if (quietTicks < 100) {
            quietTicks++;
            regenerationTicks = 0;
        } else if (++regenerationTicks >= 20) {
            regenerationTicks = 0;
            traveler.heal(1.0F);
        }
    }

    private boolean canAct() {
        return traveler.isAlive() && !traveler.isNoAi() && !traveler.isSleeping() && !traveler.isLeashed()
                && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler))
                && traveler.getProgression().isBerserker(1)
                && traveler.getMovement().isWithinCombatBoundary(traveler.position());
    }

    private boolean hasWeapon() {
        return TravelerCombat.isBerserkerWeapon(traveler.getMainHandItem())
                || TravelerCombat.isBerserkerWeapon(traveler.getOffhandItem());
    }

    private boolean hasDualWeapons() {
        return TravelerCombat.isBerserkerWeapon(traveler.getMainHandItem())
                && TravelerCombat.isBerserkerWeapon(traveler.getOffhandItem());
    }

    private boolean canTaunt(Mob mob) {
        return !mob.isNoAi() && !(mob instanceof NeutralMob) && !TravelerExperience.isBoss(mob)
                && !mob.getType().is(TAUNT_IMMUNE) && traveler.getCombat().canAffectWithSkill(mob)
                && mob.canAttack(traveler) && mob.targetSelector.getAvailableGoals().stream()
                        .anyMatch(goal -> goal.getGoal() instanceof TargetGoal);
    }

    private boolean isTauntPathAllowed(Mob mob, Path path) {
        if (!path.canReach() || !traveler.getMovement().isCombatPathAllowed(path)) return false;
        int previousY = mob.blockPosition().getY();
        for (int index = path.getNextNodeIndex(); index < path.getNodeCount(); index++) {
            var node = path.getNode(index);
            BlockPos pos = new BlockPos(node.x, node.y, node.z);
            if (Math.abs(pos.getY() - previousY) > 1
                    || WalkNodeEvaluator.getPathTypeStatic(mob, pos) != PathType.WALKABLE
                    || !mob.level().getBlockState(pos.below()).entityCanStandOn(mob.level(), pos.below(), mob)) return false;
            previousY = pos.getY();
        }
        return true;
    }

    private void applyTaunts() {
        int selected = 0;
        List<Mob> candidates = new ArrayList<>(traveler.level().getEntitiesOfClass(Mob.class,
                traveler.getBoundingBox().inflate(NEARBY_RADIUS), mob -> traveler.distanceToSqr(mob) <= 25.0
                        && canTaunt(mob) && traveler.getMovement().hasLoadedLineOfSight(mob)));
        candidates.sort(Comparator.comparingDouble((Mob mob) -> traveler.distanceToSqr(mob)).thenComparingInt(Mob::getId));
        for (Mob mob : candidates) {
            if (selected >= MAX_NEARBY_ENEMIES) break;
            Taunt previous = TAUNTS.get(mob);
            if (previous != null && previous.caster != traveler && validTaunt(mob, previous)) continue;
            Path path = mob.getNavigation().createPath(traveler, 0);
            if (path == null || !isTauntPathAllowed(mob, path)) continue;
            Taunt taunt = new Taunt(traveler, now() + WARCRY_EFFECT_TICKS);
            TAUNTS.put(mob, taunt);
            mob.setTarget(traveler);
            if (mob.getTarget() != traveler) {
                TAUNTS.remove(mob);
                continue;
            }
            selected++;
            com.traveler.TravelerNetwork.sendBerserkerFeedback(traveler, mob, true);
            traveler.getCombat().recordSkillThreat(mob);
        }
    }

    private static boolean validTaunt(Mob mob, Taunt taunt) {
        TravelerEntity caster = taunt.caster;
        return mob.isAlive() && !mob.isRemoved() && !mob.isNoAi() && caster.isAlive() && !caster.isRemoved()
                && caster.level() == mob.level() && caster.level().getGameTime() < taunt.until
                && caster.getBerserkerSkills().canAct() && caster.getBerserkerSkills().warcryTicks > 0
                && caster.getBerserkerSkills().canTaunt(mob) && caster.distanceToSqr(mob) <= 25.0
                && caster.getMovement().hasLoadedLineOfSight(mob)
                && (mob.getNavigation().getPath() == null
                        || caster.getBerserkerSkills().isTauntPathAllowed(mob, mob.getNavigation().getPath()));
    }

    private static void clearTaunt(Mob mob, Taunt taunt) {
        TAUNTS.remove(mob);
        if (mob.getTarget() == taunt.caster) {
            mob.setTarget(null);
            mob.getNavigation().stop();
        }
    }

    private static void releaseTaunts(TravelerEntity caster) {
        for (Map.Entry<Mob, Taunt> entry : new ArrayList<>(TAUNTS.entrySet())) {
            if (entry.getValue().caster == caster) clearTaunt(entry.getKey(), entry.getValue());
        }
    }

    public static void onChangeTarget(LivingChangeTargetEvent event) {
        if (event.getEntity().level().isClientSide || !(event.getEntity() instanceof Mob mob)
                || event.getTargetType() != LivingChangeTargetEvent.LivingTargetType.MOB_TARGET) return;
        Taunt taunt = TAUNTS.get(mob);
        if (taunt != null && validTaunt(mob, taunt)) event.setNewAboutToBeSetTarget(taunt.caster);
    }

    public static void onEntityTick(EntityTickEvent.Pre event) {
        if (event.getEntity().level().isClientSide || !(event.getEntity() instanceof Mob mob)) return;
        Taunt taunt = TAUNTS.get(mob);
        if (taunt == null) return;
        if (!validTaunt(mob, taunt)) clearTaunt(mob, taunt);
        else if (mob.getTarget() != taunt.caster) mob.setTarget(taunt.caster);
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) return;
        if (event.getEntity() instanceof TravelerEntity caster) releaseTaunts(caster);
        if (event.getEntity() instanceof Mob mob && TAUNTS.containsKey(mob)) clearTaunt(mob, TAUNTS.get(mob));
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        TAUNTS.clear();
    }

    public void recordEnemyDeath() {
        if (!traveler.isAlive() || !traveler.isRecruited() || !traveler.getProgression().isBerserker(14)
                || pursuitCooldown > 0) return;
        pursuitUntil = now() + PURSUIT_DURATION;
        pursuitAttackReady = true;
        pursuitCooldown = PURSUIT_COOLDOWN;
        updateModifier(traveler.getAttribute(Attributes.MOVEMENT_SPEED), PURSUIT_SPEED, 0.2, Operation.ADD_MULTIPLIED_TOTAL);
    }

    public int getKillingTimeLimit() { return isRagnarokActive() ? 10 : 5; }
    public int getKillingTimeStacks() {
        return traveler.isAlive() && traveler.getProgression().isBerserker(13) && now() < killingTimeUntil
                ? Math.min(killingTimeStacks, getKillingTimeLimit()) : 0;
    }
    public int getKillingTimeTicks() {
        return getKillingTimeStacks() > 0 ? (int) Math.max(0L, killingTimeUntil - now()) : 0;
    }
    public int getPursuitTicks() {
        return traveler.isAlive() && traveler.getProgression().isBerserker(14)
                ? (int) Math.max(0L, pursuitUntil - now()) : 0;
    }
    public boolean isPursuitAttackReady() { return getPursuitTicks() > 0 && pursuitAttackReady; }
    public int getPursuitCooldown() { return pursuitCooldown; }
    public int getLastStandPercent() {
        if (!traveler.isAlive() || !traveler.getProgression().isBerserker(15)) return 0;
        return traveler.getHealth() < traveler.getMaxHealth() * 0.25F ? 25
                : traveler.getHealth() < traveler.getMaxHealth() * 0.5F ? 15 : 0;
    }
    public float getActionHealing() { return healingUsed; }

    public int getCooldownTicks(BerserkerAbility ability) {
        return switch (ability) {
            case CROSS_CUT -> crossCutCooldown;
            case CHARGE -> chargeCooldown;
            case WARCRY -> warcryCooldown;
            case RAGNAROK -> ragnarokCooldown;
            case BLOOD_HEAVY -> bloodHeavyCooldown;
            case BLOOD_DANCE -> bloodDanceCooldown;
            default -> 0;
        };
    }

    public int getCastingAbilityId() {
        return casting == null ? 0 : casting.ordinal() + 1;
    }

    public int getMissingHealthStacks() {
        if (!traveler.isAlive() || !traveler.getProgression().isBerserker(9)) return 0;
        double missing = 1.0 - traveler.getHealth() / (double) traveler.getMaxHealth();
        return Mth.clamp(Mth.floor(missing * 10.0 + 1.0E-6), 0, 9);
    }
    public int getUnyieldingStacks() { return getMissingHealthStacks() + (isRagnarokActive() ? 5 : 0); }
    public boolean isRagnarokActive() {
        return traveler.isAlive() && traveler.getProgression().isBerserker(10)
                && ragnarokTicks > 0 && traveler.getRagnarokEnd() > now();
    }
    public int getRagnarokTicks() { return isRagnarokActive() ? ragnarokTicks : 0; }
    public int getRagnarokExtendedTicks() { return isRagnarokActive() ? ragnarokExtended : 0; }
    public int getRetaliationTicks() {
        return traveler.isAlive() && traveler.getProgression().isBerserker(11)
                ? (int) Math.max(0L, retaliationUntil - now()) : 0;
    }
    public int getRetaliationCooldown() { return retaliationCooldown; }
    public int getWarcryTicks() { return warcryTicks; }
    public int getBattleHardenedTicks() {
        return traveler.getProgression().isBerserker(6) ? (int) Math.max(0L, battleHardenedUntil - now()) : 0;
    }
    public boolean isOffhandEmpowered() { return empoweredTarget != null; }
    public int getNearbyEnemyCount() { return nearbyEnemyCount; }
    public boolean isPursuing() { return pursuing; }

    private float yawTo(LivingEntity target) {
        return (float) (Mth.atan2(target.getZ() - traveler.getZ(), target.getX() - traveler.getX()) * Mth.RAD_TO_DEG) - 90.0F;
    }

    private long now() { return traveler.level().getGameTime(); }
    private static ResourceLocation id(String value) { return ResourceLocation.fromNamespaceAndPath("traveler", value); }
    private record Taunt(TravelerEntity caster, long until) {}
}
