package com.traveler.entity;

import com.traveler.TravelerConfig;
import com.traveler.compat.TravelerCurios;
import com.traveler.entity.TravelerIdentity.Arms;
import com.traveler.entity.TravelerIdentity.Gender;
import com.traveler.inventory.TravelerMenu;
import com.traveler.item.CommandScepterItem;
import java.util.Optional;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.EnchantmentTarget;
import net.minecraft.world.item.DiggerItem;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.ItemAbilities;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.LookAtPlayerGoal;
import net.minecraft.world.entity.ai.goal.RandomLookAroundGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ServerLevelAccessor;
import net.minecraft.world.level.pathfinder.PathType;

public final class TravelerEntity extends PathfinderMob implements OwnableEntity {
    public static final int DATA_VERSION = 34;
    public static final int COSMETIC_SLOTS = 4;
    private static final EntityDataAccessor<ItemStack> COSMETIC_HEAD = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<ItemStack> COSMETIC_CHEST = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<ItemStack> COSMETIC_LEGS = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<ItemStack> COSMETIC_FEET = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<CompoundTag> RETURN_STATE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> RAIN = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> SHADOW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> FROST = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> FROST_SKILL = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> FROST_AURA = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> BIOGRAPHY = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> BLIZZARD = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> SIPHON = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> SWARM = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> SUMMON = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<CompoundTag> PRISON = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPOUND_TAG);
    private static final EntityDataAccessor<Integer> BERSERKER_SKILL = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> BERSERKER_SKILL_PHASE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> BERSERKER_SKILL_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> BERSERKER_SKILL_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> BERSERKER_SKILL_OFFHAND = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BERSERKER_SKILL_DUAL = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> BERSERKER_SKILL_LEFT = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> BERSERKER_SWING_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> BERSERKER_SWING_DURATION = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> BERSERKER_SWING_OFFHAND = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> RAGNAROK_END = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> RAGNAROK_PULSE_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> RAGNAROK_PULSE_KIND = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FISHING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> FISHING_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> FISHING_REEL = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Component> MOUNT_NAME = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.COMPONENT);
    private static final EntityDataAccessor<Integer> MOUNT_STATE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MOUNT_REVIVAL_SECONDS = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final double BASE_MOVEMENT_SPEED = Math.sqrt(0.1);
    private static final ResourceLocation FARMER_WATER_SPEED_ID = ResourceLocation.fromNamespaceAndPath("traveler", "farmer_water_speed");
    private static final AttributeModifier FARMER_WATER_SPEED = new AttributeModifier(
            FARMER_WATER_SPEED_ID, 0.08, Operation.ADD_VALUE);
    private static final float FARMER_WATER_PATH_MALUS = 1.5F;
    private static final String DATA_KEY = "TravelerData";
    private static final EntityDataAccessor<String> NAME = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> GENDER = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_ID = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> SKIN_TEXTURE = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> ARMS = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Optional<UUID>> OWNER = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.OPTIONAL_UUID);
    private static final EntityDataAccessor<Boolean> WHIRLWIND_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> WHIRLWIND_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> WHIRLWIND_IMPACT = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> WHIRLWIND_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> BRUTAL_STRIKE_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> BRUTAL_STRIKE_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> BRUTAL_STRIKE_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> ARMOR_BREAK_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> ARMOR_BREAK_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> ARMOR_BREAK_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> GRANDMASTER_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> GRANDMASTER_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> GRANDMASTER_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> GRANDMASTER_TICKS = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> WAR_STOMP_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> WAR_STOMP_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> WAR_STOMP_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> EARTHSHATTER_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> EARTHSHATTER_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> EARTHSHATTER_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> RICOCHET_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> RICOCHET_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> AERIAL_SHOT_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> AERIAL_SHOT_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Float> AERIAL_SHOT_YAW = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Boolean> PIERCING_ARROW_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> PIERCING_ARROW_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> ARROW_RAIN_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> ARROW_RAIN_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> HUNTER_SHOT_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Long> HUNTER_SHOT_START = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Boolean> SKYSTRIKE_CASTING = SynchedEntityData.defineId(TravelerEntity.class, EntityDataSerializers.BOOLEAN);
    private static final ResourceKey<DamageType> FOLLOW_UP_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "follow_up"));
    private static final ResourceLocation PRECISION_STRIKE_MODIFIER = ResourceLocation.fromNamespaceAndPath("traveler", "precision_strike");
    private float meleeDamageMultiplier = 1.0F;
    @Nullable
    private ItemStack attackingWeapon;
    @Nullable
    private InteractionHand attackingHand;
    @Nullable
    private LivingEntity berserkerAttackTarget;
    private InteractionHand berserkerAttackHand = InteractionHand.MAIN_HAND;
    private long berserkerAttackContact;
    private float berserkerAttackMultiplier = 1.0F;
    @Nullable
    private LivingEntity meleeDamageTarget;
    @Nullable
    private DamageSource meleeDamageSource;
    private boolean meleeDamageApplied;
    @Nullable
    private LivingEntity armorBreakDamageTarget;
    @Nullable
    private DamageSource armorBreakDamageSource;
    private boolean armorBreakDamageApplied;
    @Nullable
    private LivingEntity brutalStrikeDamageTarget;
    @Nullable
    private DamageSource brutalStrikeDamageSource;
    private boolean brutalStrikeDamageApplied;

    @Nullable
    private TravelerIdentity identity;
    private final SimpleContainer supplies = new SimpleContainer(27);
    private final TravelerMovement movement = new TravelerMovement(this);
    private final TravelerCombat combat = new TravelerCombat(this);
    private final TravelerAlchemyCombat alchemyCombat = new TravelerAlchemyCombat(this);
    private final TravelerMana mana = new TravelerMana(this);
    private final TravelerBloodRain rain = new TravelerBloodRain(this);
    private final TravelerShadowBolt shadow = new TravelerShadowBolt(this);
    private final TravelerFrostBolt frostBolt = new TravelerFrostBolt(this);
    private final TravelerFrostSkills frostSkills = new TravelerFrostSkills(this);
    private final TravelerBiography biography = new TravelerBiography();
    private final TravelerSpeech speech = new TravelerSpeech();
    private final TravelerSiphon siphon = new TravelerSiphon(this);
    private final TravelerSwarm swarm = new TravelerSwarm(this);
    private final TravelerDeadReturn deadReturn = new TravelerDeadReturn(this);
    private final TravelerBonePrison prison = new TravelerBonePrison(this);
    private final TravelerLegion legion = new TravelerLegion(this);
    private final TravelerProgression progression = new TravelerProgression(this);
    private final TravelerSkills skills = new TravelerSkills(this);
    private final TravelerBerserkerSkills berserkerSkills = new TravelerBerserkerSkills(this);
    private final TravelerSleep sleep = new TravelerSleep(this);
    private final TravelerLeisure leisure = new TravelerLeisure(this);
    private final TravelerWork work = new TravelerWork(this);
    private int foodCooldownTicks;
    private int recruitProgress;
    private boolean deathLootDropped;
    @Nullable
    private net.minecraft.world.phys.Vec3 deathPosition;
    @Nullable
    private GlobalPos lastSafePosition;
    @Nullable
    private Mob workNavigationMob;
    @Nullable
    private net.minecraft.world.entity.ai.navigation.PathNavigation workNavigation;
    private CompoundTag savedData = new CompoundTag();
    private int dataVersion = DATA_VERSION;

    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        return new TravelerWorkNavigation(this, level);
    }

    @Override
    public net.minecraft.world.entity.ai.navigation.PathNavigation getNavigation() {
        // Mob's constructor calls registerGoals() before subclass field initialisers run,
        // so goal constructors reach this method while movement is still null.
        if (movement == null) {
            return super.getNavigation();
        }
        if (movement.getMode() == TravelerMovement.Mode.WORK && TravelerMounts.isRiding(this)
                && getVehicle() instanceof Mob mount) {
            if (workNavigation == null || workNavigationMob != mount) {
                workNavigationMob = mount;
                workNavigation = new TravelerWorkNavigation(mount, level());
            }
            return workNavigation;
        }
        workNavigationMob = null;
        workNavigation = null;
        return super.getNavigation();
    }

    public TravelerEntity(EntityType<? extends TravelerEntity> entityType, Level level) {
        super(entityType, level);
        setPersistenceRequired();
        goalSelector.addGoal(1, combat);
        goalSelector.addGoal(2, sleep);
        goalSelector.addGoal(3, new TravelerRepairTrip(this));
        goalSelector.addGoal(3, new TravelerMealGoal(this));
        goalSelector.addGoal(4, leisure);
        goalSelector.addGoal(4, work);
        goalSelector.addGoal(5, movement);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, BASE_MOVEMENT_SPEED)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.ATTACK_SPEED, 4.0)
                .add(Attributes.ENTITY_INTERACTION_RANGE, 3.0)
                .add(Attributes.WATER_MOVEMENT_EFFICIENCY, 0.0)
                .add(Attributes.FOLLOW_RANGE, 16.0);
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
        goalSelector.addGoal(6, new LookAtPlayerGoal(this, Player.class, 8.0F));
        goalSelector.addGoal(7, new RandomLookAroundGoal(this));
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(COSMETIC_HEAD, ItemStack.EMPTY);
        builder.define(COSMETIC_CHEST, ItemStack.EMPTY);
        builder.define(COSMETIC_LEGS, ItemStack.EMPTY);
        builder.define(COSMETIC_FEET, ItemStack.EMPTY);
        builder.define(BERSERKER_SKILL, 0);
        builder.define(BERSERKER_SKILL_PHASE, 0);
        builder.define(BERSERKER_SKILL_START, -1L);
        builder.define(BERSERKER_SKILL_YAW, 0.0F);
        builder.define(BERSERKER_SKILL_OFFHAND, false);
        builder.define(BERSERKER_SKILL_DUAL, false);
        builder.define(BERSERKER_SKILL_LEFT, false);
        builder.define(BERSERKER_SWING_START, -100L);
        builder.define(BERSERKER_SWING_DURATION, 0);
        builder.define(BERSERKER_SWING_OFFHAND, false);
        builder.define(RAGNAROK_END, 0L);
        builder.define(RAGNAROK_PULSE_START, -100L);
        builder.define(RAGNAROK_PULSE_KIND, 0);
        builder.define(NAME, "");
        builder.define(GENDER, Gender.MALE.id());
        builder.define(SKIN_ID, TravelerIdentity.DEFAULT_SKIN_ID.toString());
        builder.define(SKIN_TEXTURE, TravelerIdentity.DEFAULT_SKIN_TEXTURE.toString());
        builder.define(ARMS, Arms.CLASSIC.id());
        builder.define(RAIN, new CompoundTag());
        builder.define(SHADOW, new CompoundTag());
        builder.define(FROST, new CompoundTag());
        builder.define(FROST_SKILL, new CompoundTag());
        builder.define(FROST_AURA, new CompoundTag());
        builder.define(BIOGRAPHY, new CompoundTag());
        builder.define(BLIZZARD, new CompoundTag());
        builder.define(SIPHON, new CompoundTag());
        builder.define(SWARM, new CompoundTag());
        builder.define(SUMMON, new CompoundTag());
        builder.define(RETURN_STATE, new CompoundTag());
        builder.define(PRISON, new CompoundTag());
        builder.define(OWNER, Optional.empty());
        builder.define(FISHING, false);
        builder.define(FISHING_START, -100L);
        builder.define(FISHING_REEL, false);
        builder.define(MOUNT_NAME, Component.empty());
        builder.define(MOUNT_STATE, 0);
        builder.define(MOUNT_REVIVAL_SECONDS, 0);
        builder.define(WHIRLWIND_CASTING, false);
        builder.define(WHIRLWIND_START, 0L);
        builder.define(WHIRLWIND_IMPACT, false);
        builder.define(WHIRLWIND_YAW, 0.0F);
        builder.define(BRUTAL_STRIKE_CASTING, false);
        builder.define(BRUTAL_STRIKE_START, 0L);
        builder.define(BRUTAL_STRIKE_YAW, 0.0F);
        builder.define(ARMOR_BREAK_CASTING, false);
        builder.define(ARMOR_BREAK_START, 0L);
        builder.define(ARMOR_BREAK_YAW, 0.0F);
        builder.define(GRANDMASTER_CASTING, false);
        builder.define(GRANDMASTER_START, 0L);
        builder.define(GRANDMASTER_YAW, 0.0F);
        builder.define(GRANDMASTER_TICKS, 0);
        builder.define(WAR_STOMP_CASTING, false);
        builder.define(WAR_STOMP_START, 0L);
        builder.define(WAR_STOMP_YAW, 0.0F);
        builder.define(EARTHSHATTER_CASTING, false);
        builder.define(EARTHSHATTER_START, 0L);
        builder.define(EARTHSHATTER_YAW, 0.0F);
        builder.define(RICOCHET_CASTING, false);
        builder.define(RICOCHET_START, 0L);
        builder.define(AERIAL_SHOT_CASTING, false);
        builder.define(AERIAL_SHOT_START, -1L);
        builder.define(AERIAL_SHOT_YAW, 0.0F);
        builder.define(PIERCING_ARROW_CASTING, false);
        builder.define(PIERCING_ARROW_START, 0L);
        builder.define(ARROW_RAIN_CASTING, false);
        builder.define(ARROW_RAIN_START, -1L);
        builder.define(HUNTER_SHOT_CASTING, false);
        builder.define(HUNTER_SHOT_START, -1L);
        builder.define(SKYSTRIKE_CASTING, false);
    }

    @Override
    @Nullable
    public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
            MobSpawnType spawnType, @Nullable SpawnGroupData spawnGroupData) {
        SpawnGroupData result = super.finalizeSpawn(level, difficulty, spawnType, spawnGroupData);
        // Spawn eggs may save and reload entity data before the entity joins the level.
        initializeIdentity();
        return result;
    }
    /**
     * Assigns a fresh identity when this entity has none.
     *
     * @return true when an identity is present afterwards; false means the name or skin pool is
     *         exhausted, so callers must not let the entity enter the level.
     */
    public boolean initializeIdentity() {
        if (level().isClientSide) {
            return identity != null;
        }
        if (identity != null) {
            return true;
        }
        if (!(level() instanceof ServerLevel serverLevel)) {
            return false;
        }
        TravelerIdentity created = TravelerIdentityPools.createIdentity(getRandom(),
                TravelerIdentityUsage.get(serverLevel));
        if (created == null) {
            com.traveler.TravelerMod.LOGGER.warn(
                    "Traveler identity pools are exhausted; refusing to spawn a new companion at {}",
                    blockPosition());
            return false;
        }
        setIdentity(created);
        movement.prepareAnchors();
        return true;
    }

    private void setIdentity(TravelerIdentity value) {
        identity = value;
        entityData.set(NAME, value.name());
        entityData.set(GENDER, value.gender().id());
        entityData.set(SKIN_ID, value.skinId().toString());
        entityData.set(SKIN_TEXTURE, value.skinTexture().toString());
        entityData.set(ARMS, value.arms().id());
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (identity == null) {
            return;
        }
        CompoundTag data = savedData.copy();
        data.putInt("DataVersion", dataVersion);
        CompoundTag identityTag = data.getCompound("Identity").copy();
        identity.save(identityTag);
        data.put("Identity", identityTag);
        if (ownerId().isPresent()) {
            data.putUUID("OwnerUUID", ownerId().orElseThrow());
        } else {
            data.remove("OwnerUUID");
        }
        CompoundTag suppliesTag = data.getCompound("Supplies").copy();
        ContainerHelper.saveAllItems(suppliesTag, supplies.getItems(), registryAccess());
        data.put("Supplies", suppliesTag);
        data.putInt("FoodCooldownTicks", foodCooldownTicks);
        data.putInt("RecruitProgress", recruitProgress);
        data.putBoolean("DeathLootDropped", deathLootDropped);
        if (lastSafePosition != null) {
            data.put("LastSafePosition", TravelerBedBindings.writeBed(lastSafePosition));
        } else {
            data.remove("LastSafePosition");
        }
        data.put("Behavior", combat.save(movement.save()));
        data.put("Progression", progression.save());
        if (mana.isMage()) {
            data.put("Mana", mana.save());
        }
        if (mana.isNecromancer()) {
            data.put("Legion", legion.save());
        }
        data.put("Skills", skills.save());
        data.put("Sleep", sleep.save());
        data.put("Leisure", leisure.save());
        data.put("Work", work.save());
        data.put("Cosmetic", saveCosmetics());
        data.put("Mount", TravelerMounts.mirror(this));
        data.put("Biography", biography.save());
        tag.put(DATA_KEY, data);
        TravelerRoster.recordSaved(this, tag);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        stopFishing();
        endArrowRain();
        endHunterShot();
        endSkystrike();
        frostSkills.clear();
        BlockPos loadedSleepingPos = getSleepingPos().orElse(null);
        clearSleepingPos();
        setPose(net.minecraft.world.entity.Pose.STANDING);
        setPersistenceRequired();
        supplies.clearContent();
        foodCooldownTicks = 0;
        recruitProgress = 0;
        speech.reset();
        deathLootDropped = false;
        lastSafePosition = null;
        entityData.set(OWNER, Optional.empty());
        savedData = new CompoundTag();
        dataVersion = DATA_VERSION;
        int savedVersion = 1;
        if (tag.contains(DATA_KEY, Tag.TAG_COMPOUND)) {
            savedData = tag.getCompound(DATA_KEY).copy();
            savedVersion = savedData.contains("DataVersion", Tag.TAG_ANY_NUMERIC)
                    ? savedData.getInt("DataVersion") : 1;
            dataVersion = Math.max(savedVersion, DATA_VERSION);
            entityData.set(OWNER, savedData.hasUUID("OwnerUUID")
                    ? Optional.of(savedData.getUUID("OwnerUUID")) : Optional.empty());
            ContainerHelper.loadAllItems(savedData.getCompound("Supplies"), supplies.getItems(), registryAccess());
            foodCooldownTicks = Math.max(0, savedData.getInt("FoodCooldownTicks"));
            recruitProgress = Math.max(0, savedData.getInt("RecruitProgress"));
            deathLootDropped = savedData.getBoolean("DeathLootDropped");
            lastSafePosition = TravelerRevival.readPosition(savedData.getCompound("LastSafePosition"));
            setIdentity(TravelerIdentity.load(savedData.getCompound("Identity"), getUUID(), savedVersion));
        } else if (tag.hasUUID("UUID")) {
            // Saved entities without identity data receive stable defaults, never a new random identity.
            setIdentity(TravelerIdentity.load(new CompoundTag(), getUUID(), DATA_VERSION));
        }
        movement.load(savedData.getCompound("Behavior"), isRecruited());
        combat.load(savedData.getCompound("Behavior"), isRecruited());
        legion.withdraw();
        progression.load(savedData.getCompound("Progression"));
        mana.load(savedData.getCompound("Mana"));
        legion.load(savedData.getCompound("Legion"));
        skills.load(savedData.getCompound("Skills"));
        sleep.load(savedData.getCompound("Sleep"));
        leisure.load(savedData.getCompound("Leisure"));
        work.load(savedData.getCompound("Work"));
        biography.load(savedData.getCompound("Biography"));
        loadCosmetics(savedData.getCompound("Cosmetic"));
        if (!level().isClientSide) {
            if (savedVersion < 6 && getAttribute(Attributes.MOVEMENT_SPEED).getBaseValue() == 0.25) {
                getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(BASE_MOVEMENT_SPEED);
            }
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                getItemBySlot(slot).forEachModifier(slot, (attribute, modifier) -> {
                    var instance = getAttribute(attribute);
                    if (instance != null) {
                        instance.removeModifier(modifier.id());
                        instance.addTransientModifier(modifier);
                    }
                });
            }
            TravelerCurios.restoreAttributes(this);
            progression.refreshArmorSpecialization();
            if (tag.contains("Health", Tag.TAG_ANY_NUMERIC)) {
                setHealth(tag.getFloat("Health"));
            }
            if (tag.contains("AbsorptionAmount", Tag.TAG_ANY_NUMERIC)) {
                setAbsorptionAmount(tag.getFloat("AbsorptionAmount"));
            }
            if (loadedSleepingPos != null && movement.getMode() == TravelerMovement.Mode.WORK
                    && com.traveler.worksite.TravelerWorksites.canWork(this)) {
                setSleepingPos(loadedSleepingPos);
                setPose(net.minecraft.world.entity.Pose.SLEEPING);
            }
            biography.ensureRecruited(this);
            syncBiography();
        }
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        if (!isAlive() || !player.isAlive() || player.isSpectator() || player.level() != level()
                || !player.canInteractWithEntity(this, 1.0) || TravelerRoster.isStaleDeployment(this)) {
            return InteractionResult.FAIL;
        }
        InteractionResult command = CommandScepterItem.selectCompanion(player, hand, this);
        if (command != InteractionResult.PASS) {
            return command;
        }
        if (isRecruited()) {
            if (!level().isClientSide && player instanceof ServerPlayer serverPlayer) {
                if (!isOwnedBy(player)) {
                    player.displayClientMessage(Component.translatable("message.traveler.not_owner"), true);
                } else {
                    TravelerMenu.open(serverPlayer, this);
                }
            }
            return InteractionResult.sidedSuccess(level().isClientSide);
        }
        if (!level().isClientSide) {
            int cost = TravelerConfig.RECRUITMENT_COST.get();
            ServerPlayer serverPlayer = player instanceof ServerPlayer sp ? sp : null;
            if (cost <= 0) {
                tameWithName(player);
                player.displayClientMessage(Component.translatable("message.traveler.recruit_success", getDisplayName()), true);
                speech.speak(this, serverPlayer, TravelerSpeech.Category.RECRUIT_SUCCESS);
            } else {
                ItemStack payment = ItemStack.EMPTY;
                for (InteractionHand paymentHand : InteractionHand.values()) {
                    ItemStack candidate = player.getItemInHand(paymentHand);
                    if (candidate.is(Items.GOLD_INGOT) && !candidate.isEmpty()) {
                        payment = candidate;
                        break;
                    }
                }
                if (payment.isEmpty()) {
                    player.displayClientMessage(Component.translatable("message.traveler.recruit_cost", cost), true);
                } else {
                    payment.shrink(1);
                    int progress = Math.min(cost, recruitProgress + 1);
                    if (progress >= cost) {
                        recruitProgress = 0;
                        tameWithName(player);
                        player.displayClientMessage(Component.translatable("message.traveler.recruit_success", getDisplayName()), true);
                        speech.speak(this, serverPlayer, TravelerSpeech.Category.RECRUIT_SUCCESS);
                    } else {
                        recruitProgress = progress;
                        speech.speak(this, serverPlayer, progress * 2 <= cost
                                ? TravelerSpeech.Category.RECRUIT_EARLY : TravelerSpeech.Category.RECRUIT_LATE);
                    }
                }
            }
        }
        return InteractionResult.sidedSuccess(level().isClientSide);
    }

    @Override
    public void tick() {
        if (!level().isClientSide) {
            if (TravelerRoster.isStaleDeployment(this)) {
                discard();
                return;
            }
            progression.refreshArmorSpecialization();
            progression.ensureBlacksmithHammer();
            TravelerMounts.serverTick(this);
            if (TravelerMounts.isRiding(this)) {
                navigation.stop();
                if (movement.getMode() == TravelerMovement.Mode.WORK && getVehicle() instanceof Mob mount) {
                    mount.getNavigation().stop();
                }
            }
            movement.serverTick();
            if (isRemoved()) {
                return;
            }
            leisure.serverTick();
            sleep.serverTick();
            work.serverTick();
            TravelerRepairTrip.emergencyStore(this);
            if (isAlive() && tickCount % 20 == 0 && TravelerRevival.isSafePosition(this, blockPosition())) {
                lastSafePosition = GlobalPos.of(level().dimension(), blockPosition().immutable());
            }
        }
        super.tick();
        if (!level().isClientSide && navigation instanceof TravelerWorkNavigation workNavigation) {
            workNavigation.closeGatesAfterMove();
        }
        if (!level().isClientSide && isAlive() && movement.getMode() == TravelerMovement.Mode.WORK
                && TravelerMounts.isRiding(this)) {
            getNavigation().tick();
        }
    }

    public void animateFishing(boolean reel) {
        entityData.set(FISHING, !reel);
        entityData.set(FISHING_REEL, reel);
        entityData.set(FISHING_START, level().getGameTime());
        swing(InteractionHand.MAIN_HAND);
    }

    public void stopFishing() {
        entityData.set(FISHING, false);
        entityData.set(FISHING_START, -100L);
    }

    public boolean isFishing() {
        return entityData.get(FISHING);
    }

    public boolean isReelingFishing() {
        return entityData.get(FISHING_REEL);
    }

    public float fishingAnimationTick(float partialTick) {
        return (float)(level().getGameTime() - entityData.get(FISHING_START)) + partialTick;
    }

    @Override
    public void setHealth(float health) {
        super.setHealth(health);
        if (berserkerSkills != null && !level().isClientSide) berserkerSkills.refreshHealthAttributes();
    }

    @Override
    public void aiStep() {
        if (!level().isClientSide) {
            if (isAlive() && mana.isMage()) {
                mana.tick();
                if (mana.isNecromancer()) {
                    legion.tick();
                    swarm.tick();
                    siphon.tick();
                    rain.tick();
                    prison.tick();
                    deadReturn.tick();
                    shadow.tick();
                }
                if (progression.isFrostMage()) {
                    frostSkills.tick();
                    frostBolt.tick();
                }
            }
            if (progression.isBerserker(1)) {
                combat.captureHandEquipment();
                berserkerSkills.refreshAttributes();
            }
            if (entityData.get(BERSERKER_SWING_DURATION) > 0
                    && (!isAlive() || isNoAi() || isSleeping() || isLeashed() || isSkillCasting()
                            || isPassenger() && !TravelerMounts.isRiding(this)
                            || getTarget() == null || !combat.canEngage(getTarget())
                            || level().getGameTime() - entityData.get(BERSERKER_SWING_START)
                                    >= entityData.get(BERSERKER_SWING_DURATION))) {
                clearBerserkerSwing();
            }
        }
        // PathfinderMob does not advance the vanilla swing clock.
        updateSwingTime();
        if (!level().isClientSide) {
            updateFarmerWaterMovement();
        }
        super.aiStep();
        if (!level().isClientSide && isAlive()) {
            tickBerserkerAttack();
            skills.tick();
            combat.updateShield();
            if (foodCooldownTicks > 0) {
                foodCooldownTicks--;
            }
            alchemyCombat.tick();
            if (isRecruited() && foodCooldownTicks == 0 && !isSleeping()) {
                TravelerFood.tryEat(this);
            }
            if (isRecruited() && combat.isPickupEnabled() && !isNoAi() && !isSleeping()) {
                collectNearbyItems();
            }
            if (frostSkills.isSelfTombbing()) {
                navigation.stop();
                net.minecraft.world.phys.Vec3 motion = getDeltaMovement();
                setDeltaMovement(0.0, motion.y, 0.0);
            }
        }
    }

    @Override
    protected void customServerAiStep() {
        super.customServerAiStep();
        combat.updateTargets();
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return super.canAttack(target) && combat.isLegalTarget(target);
    }

    @Override
    public ItemStack getProjectile(ItemStack weapon) {
        return progression.isRanger() && TravelerRangedCombat.isRangedWeapon(weapon)
                ? TravelerRangedCombat.findAmmunition(this, weapon) : super.getProjectile(weapon);
    }

    @Override
    public int getUseItemRemainingTicks() {
        if (level().isClientSide && isAerialShotCasting() && isUsingItem()
                && getUseItem() == getMainHandItem() && getMainHandItem().getItem() instanceof net.minecraft.world.item.BowItem) {
            float tick = getAerialShotAnimationTick(0.0F);
            if (tick >= TravelerRangedCombat.AERIAL_SHOT_TAKEOFF_TICK && tick < TravelerRangedCombat.AERIAL_SHOT_RELEASE_TICK) {
                // Only the client bow pose follows the animation; the server retains the real use clock.
                int drawn = Mth.clamp((int) ((tick - TravelerRangedCombat.AERIAL_SHOT_TAKEOFF_TICK) * 4.0F), 0, 20);
                return getUseItem().getUseDuration(this) - drawn;
            }
        }
        return super.getUseItemRemainingTicks();
    }

    @Override
    public boolean doHurtTarget(Entity target) {
        if (level().isClientSide || combat.usesRangedCombat() || isNoAi() || isSleeping() || isSkillCasting()
                || isPassenger() && !TravelerMounts.isRiding(this) || isLeashed()
                || !(target instanceof LivingEntity living) || !combat.canEngage(living)
                || !isWithinMeleeAttackRange(living) || !movement.hasLoadedLineOfSight(living)) {
            return false;
        }
        if (progression.isBerserker(1)) {
            return combat.isAttackReady() && hurtBerserkerTarget(living, combat.getNextAttackHand());
        }
        skills.beginMeleeAction();
        return hurtTargetWithPrecision(living);
    }

    private boolean hurtBerserkerTarget(LivingEntity target, InteractionHand hand) {
        int interval = getMeleeAttackIntervalTicks(hand);
        stopUsingItem();
        combat.beginBerserkerAttack(hand, interval);
        faceBerserkerTarget(target);
        if (!beginBerserkerSwing(hand, interval)) return false;
        berserkerAttackTarget = target;
        berserkerAttackHand = hand;
        berserkerAttackMultiplier = berserkerSkills.beginBasicAttack(target, hand);
        int duration = entityData.get(BERSERKER_SWING_DURATION);
        // The vanilla swing reaches its forward contact during the first third of the cycle.
        berserkerAttackContact = level().getGameTime() + Math.min(duration - 1, Math.max(1, Math.round(duration / 3.0F)));
        return true;
    }

    private void tickBerserkerAttack() {
        LivingEntity target = berserkerAttackTarget;
        if (target == null) return;
        if (!progression.isBerserker(1) || isNoAi() || isSleeping() || isLeashed() || isSkillCasting()
                || isPassenger() && !TravelerMounts.isRiding(this) || getTarget() != target
                || !combat.canEngage(target) || !movement.hasLoadedLineOfSight(target)) {
            clearBerserkerSwing();
            return;
        }
        if (level().getGameTime() < berserkerAttackContact) return;
        InteractionHand hand = berserkerAttackHand;
        float multiplier = berserkerAttackMultiplier;
        boolean inReach = isWithinMeleeAttackRange(target);
        berserkerAttackTarget = null;
        if (!inReach) return;
        boolean hit = hurtBerserkerWeaponTarget(target, hand, multiplier, null, faceBerserkerTarget(target));
        berserkerSkills.finishBasicAttack(target, hand, hit);
    }

    boolean hurtBerserkerSkillTarget(LivingEntity target, InteractionHand hand, float multiplier, Object action) {
        if (level().isClientSide || !progression.isBerserker(1) || !isSkillCasting()
                || !combat.canAffectWithSkill(target) || !movement.hasLoadedLineOfSight(target)
                || !TravelerCombat.isBerserkerWeapon(getItemInHand(hand))) return false;
        return hurtBerserkerWeaponTarget(target, hand, multiplier, action, getBerserkerSkillYaw());
    }

    private float faceBerserkerTarget(LivingEntity target) {
        float yaw = (float) (Mth.atan2(target.getZ() - getZ(), target.getX() - getX()) * Mth.RAD_TO_DEG) - 90.0F;
        setYRot(yaw);
        setYHeadRot(yaw);
        yBodyRot = yaw;
        return yaw;
    }

    private boolean hurtBerserkerWeaponTarget(LivingEntity target, InteractionHand hand, float multiplier,
            @Nullable Object action, float yaw) {
        if (!(level() instanceof ServerLevel level)) return false;
        ItemStack held = getItemInHand(hand);
        boolean armed = TravelerCombat.isBerserkerWeapon(held);
        ItemStack weapon = armed ? held : ItemStack.EMPTY;
        EquipmentSlot slot = hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
        attackingWeapon = weapon;
        attackingHand = hand;
        meleeDamageTarget = target;
        meleeDamageSource = null;
        meleeDamageApplied = false;
        meleeDamageMultiplier = multiplier + berserkerSkills.getLastStandPercent() / 100.0F;
        try {
            DamageSource source = action == null ? damageSources().mobAttack(this)
                    : new BerserkerDamageSource(damageSources().mobAttack(this), this, action, target.getLastDamageSource());
            float damage = EnchantmentHelper.modifyDamage(level, weapon, target, source,
                    (float) combat.getMeleeAttributeValue(Attributes.ATTACK_DAMAGE, hand));
            float healthBefore = target.getHealth();
            boolean contact = target.hurt(source, damage);
            float healthDamage = Math.max(0.0F, Math.min(healthBefore, healthBefore - target.getHealth()));
            boolean effectiveHit = meleeDamageApplied && healthDamage > 0.0F;
            if (effectiveHit) {
                if (source instanceof BerserkerDamageSource skillSource) skillSource.effective = true;
                float restored = berserkerSkills.onMeleeHit(healthDamage);
                TravelerExperience.recordBerserkerHit(this, target);
                if (action != null && isSkillCasting()) {
                    float healing = getBerserkerSkillId() == TravelerProgression.BerserkerAbility.BLOOD_HEAVY.ordinal() + 1
                            || getBerserkerSkillId() == TravelerProgression.BerserkerAbility.BLOOD_DANCE.ordinal() + 1
                            ? restored : 0.0F;
                    com.traveler.TravelerNetwork.sendBerserkerFeedback(this, target, false, healing);
                    if (healing > 0.0F) level.playSound(null, getX(), getY(), getZ(),
                            SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.NEUTRAL, 0.35F, 0.75F);
                }
            }
            if (contact) {
                float knockback = EnchantmentHelper.modifyKnockback(level, weapon, target, source,
                        (float) combat.getMeleeAttributeValue(Attributes.ATTACK_KNOCKBACK, hand));
                if (knockback > 0.0F) {
                    target.knockback(knockback * 0.5F, Mth.sin(yaw * Mth.DEG_TO_RAD), -Mth.cos(yaw * Mth.DEG_TO_RAD));
                    setDeltaMovement(getDeltaMovement().multiply(0.6, 1.0, 0.6));
                }
                EnchantmentHelper.doPostAttackEffectsWithItemSource(level, target, source, null);
                EnchantedItemInUse itemInUse = new EnchantedItemInUse(weapon, slot, this);
                EnchantmentHelper.runIterationOnItem(weapon, (enchantment, enchantmentLevel) -> {
                    if (enchantment.value().matchingSlot(EquipmentSlot.MAINHAND)
                            || enchantment.value().matchingSlot(slot)) {
                        enchantment.value().doPostAttack(level, enchantmentLevel, itemInUse,
                                EnchantmentTarget.ATTACKER, target, source);
                    }
                });
                if (!weapon.isEmpty() && getItemInHand(hand) == held) {
                    weapon.hurtAndBreak(weapon.getItem() instanceof DiggerItem ? 2 : 1, this, slot);
                }
                setLastHurtMob(target);
            }
            if (action == null) level.playSound(null, getX(), getY(), getZ(), effectiveHit ? SoundEvents.PLAYER_ATTACK_STRONG
                    : SoundEvents.PLAYER_ATTACK_WEAK, SoundSource.NEUTRAL, 0.65F, 1.0F);
            if (armed && (weapon.isEmpty() || held != getItemInHand(hand))) combat.handEquipmentChanged();
            return effectiveHit;
        } finally {
            attackingWeapon = null;
            attackingHand = null;
            meleeDamageTarget = null;
            meleeDamageSource = null;
            meleeDamageApplied = false;
            meleeDamageMultiplier = 1.0F;
        }
    }

    private static final class BerserkerDamageSource extends DamageSource {
        private final Object action;
        private final boolean sameAction;
        private boolean effective;

        private BerserkerDamageSource(DamageSource source, TravelerEntity caster, Object action,
                @Nullable DamageSource previous) {
            super(source.typeHolder(), caster);
            this.action = action;
            sameAction = previous instanceof BerserkerDamageSource hit && hit.action == action
                    && hit.getEntity() == caster && hit.effective;
        }

        @Override
        public boolean is(net.minecraft.tags.TagKey<DamageType> tag) {
            // Only an effective earlier segment of this cast can bypass its own hurt cooldown.
            return sameAction && tag.equals(net.minecraft.tags.DamageTypeTags.BYPASSES_COOLDOWN) || super.is(tag);
        }
    }

    @Override
    public ItemStack getWeaponItem() {
        return attackingWeapon != null ? attackingWeapon : super.getWeaponItem();
    }

    @Nullable
    public InteractionHand getAttackingHand() {
        return attackingHand;
    }

    private boolean hurtTargetWithPrecision(LivingEntity target) {
        return hurtTargetWithPrecision(target, 1.0F);
    }

    private boolean hurtTargetWithPrecision(LivingEntity target, float multiplier) {
        AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
        double penetration = progression.isWarrior(8) ? (isGrandmasterActive() ? 0.4 : 0.3) : 0.0;
        boolean modified = armor != null && penetration > 0.0 && armor.getModifier(PRECISION_STRIKE_MODIFIER) == null;
        if (modified) {
            armor.addTransientModifier(new AttributeModifier(PRECISION_STRIKE_MODIFIER,
                    -penetration, Operation.ADD_MULTIPLIED_TOTAL));
        }
        meleeDamageTarget = target;
        meleeDamageSource = null;
        meleeDamageApplied = false;
        meleeDamageMultiplier = multiplier;
        boolean hit;
        try {
            super.doHurtTarget(target);
            hit = meleeDamageApplied;
        } finally {
            meleeDamageTarget = null;
            meleeDamageSource = null;
            meleeDamageApplied = false;
            meleeDamageMultiplier = 1.0F;
            if (modified) {
                armor.removeModifier(PRECISION_STRIKE_MODIFIER);
            }
        }
        if (hit) {
            skills.onMeleeAttack(target);
        }
        return hit;
    }

    float getMeleeDamageMultiplier() {
        return meleeDamageMultiplier;
    }

    void hurtFollowUpTarget(LivingEntity target) {
        if (!(level() instanceof ServerLevel level) || !progression.isWarrior(14)
                || !combat.canAffectWithSkill(target) || !movement.hasLoadedLineOfSight(target)) {
            return;
        }
        DamageSource source = new DamageSource(registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(FOLLOW_UP_DAMAGE), this);
        float damage = EnchantmentHelper.modifyDamage(level, getWeaponItem(), target, source,
                (float) getAttributeValue(Attributes.ATTACK_DAMAGE));
        damage *= 0.7F * (isGrandmasterActive() ? 1.1F : 1.0F);
        AttributeInstance armor = target.getAttribute(Attributes.ARMOR);
        boolean modified = armor != null && armor.getModifier(PRECISION_STRIKE_MODIFIER) == null;
        if (modified) {
            armor.addTransientModifier(new AttributeModifier(PRECISION_STRIKE_MODIFIER,
                    isGrandmasterActive() ? -0.4 : -0.3, Operation.ADD_MULTIPLIED_TOTAL));
        }
        try {
            target.hurt(source, damage);
        } finally {
            if (modified) {
                armor.removeModifier(PRECISION_STRIKE_MODIFIER);
            }
        }
    }

    boolean beginMeleeDamage(LivingEntity target, DamageSource source) {
        if (meleeDamageTarget != target || meleeDamageSource != null
                || source.getDirectEntity() != this || !source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)) {
            return false;
        }
        meleeDamageSource = source;
        return true;
    }

    void confirmMeleeDamage(LivingEntity target, DamageSource source) {
        if (meleeDamageTarget == target && meleeDamageSource == source) {
            meleeDamageApplied = true;
        }
    }

    boolean isWithinBerserkerMeleeRange(LivingEntity target, InteractionHand hand) {
        InteractionHand previous = attackingHand;
        attackingHand = hand;
        try {
            return isWithinMeleeAttackRange(target);
        } finally {
            attackingHand = previous;
        }
    }

    @Override
    protected net.minecraft.world.phys.AABB getAttackBoundingBox() {
        var box = super.getAttackBoundingBox();
        double reach = getAttributeValue(Attributes.ENTITY_INTERACTION_RANGE);
        if (progression.isBerserker(1)) {
            InteractionHand hand = attackingHand != null ? attackingHand
                    : berserkerAttackTarget != null ? berserkerAttackHand : combat.getNextAttackHand();
            reach = combat.getMeleeAttributeValue(Attributes.ENTITY_INTERACTION_RANGE, hand);
        }
        double bonus = reach - 3.0;
        var expanded = net.minecraft.world.phys.AABB.ofSize(box.getCenter(), Math.max(0.01, box.getXsize() + bonus * 2.0),
                box.getYsize(), Math.max(0.01, box.getZsize() + bonus * 2.0));
        return TravelerMounts.isRiding(this)
                ? new net.minecraft.world.phys.AABB(expanded.minX, getVehicle().getBoundingBox().minY, expanded.minZ,
                        expanded.maxX, expanded.maxY, expanded.maxZ) : expanded;
    }

    boolean hurtWhirlwindTarget(LivingEntity target) {
        return !level().isClientSide && isWhirlwindCasting()
                && skills.canHitWhirlwind(target) && hurtTargetWithPrecision(target);
    }

    boolean hurtBrutalStrikeTarget(LivingEntity target, net.minecraft.world.phys.Vec3 center) {
        if (level().isClientSide || !isBrutalStrikeCasting() || !skills.canHitBrutalStrike(target, center)) {
            return false;
        }
        brutalStrikeDamageTarget = target;
        brutalStrikeDamageSource = null;
        brutalStrikeDamageApplied = false;
        try {
            hurtTargetWithPrecision(target);
            return brutalStrikeDamageApplied;
        } finally {
            brutalStrikeDamageTarget = null;
            brutalStrikeDamageSource = null;
            brutalStrikeDamageApplied = false;
        }
    }

    boolean hurtArmorBreakTarget(LivingEntity target) {
        if (level().isClientSide || !isArmorBreakCasting() || !skills.canStrikePrimary(target)) {
            return false;
        }
        armorBreakDamageTarget = target;
        armorBreakDamageSource = null;
        armorBreakDamageApplied = false;
        try {
            hurtTargetWithPrecision(target);
            return armorBreakDamageApplied;
        } finally {
            armorBreakDamageTarget = null;
            armorBreakDamageSource = null;
            armorBreakDamageApplied = false;
        }
    }

    boolean beginArmorBreakDamage(LivingEntity target, DamageSource source) {
        if (armorBreakDamageTarget != target || armorBreakDamageSource != null
                || source.getDirectEntity() != this || !source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)) {
            return false;
        }
        armorBreakDamageSource = source;
        return true;
    }

    void confirmArmorBreakDamage(LivingEntity target, DamageSource source) {
        if (armorBreakDamageTarget == target && armorBreakDamageSource == source) {
            armorBreakDamageApplied = true;
        }
    }

    boolean beginBrutalStrikeDamage(LivingEntity target, DamageSource source) {
        if (brutalStrikeDamageTarget != target || brutalStrikeDamageSource != null
                || source.getDirectEntity() != this || !source.is(net.minecraft.world.damagesource.DamageTypes.MOB_ATTACK)) {
            return false;
        }
        brutalStrikeDamageSource = source;
        return true;
    }

    void confirmBrutalStrikeDamage(LivingEntity target, DamageSource source) {
        if (brutalStrikeDamageTarget == target && brutalStrikeDamageSource == source) {
            brutalStrikeDamageApplied = true;
        }
    }

    @Override
    public void travel(net.minecraft.world.phys.Vec3 input) {
        if (isEarthshatterCasting() && getEarthshatterAnimationTick(0.0F) <= TravelerSkills.EARTHSHATTER_FLIGHT_TICKS
                || !level().isClientSide && getRangedCombat().isAerialMoving()) {
            setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            return;
        }
        super.travel(input);
    }

    boolean hurtEarthshatterTarget(LivingEntity target) {
        return !level().isClientSide && isEarthshatterCasting()
                && skills.canHitEarthshatter(target) && hurtTargetWithPrecision(target, 2.0F);
    }

    void beginEarthshatter(float yaw) {
        entityData.set(EARTHSHATTER_START, level().getGameTime());
        entityData.set(EARTHSHATTER_YAW, yaw);
        entityData.set(EARTHSHATTER_CASTING, true);
    }

    void endEarthshatter() {
        entityData.set(EARTHSHATTER_CASTING, false);
    }

    public boolean isEarthshatterCasting() {
        return entityData.get(EARTHSHATTER_CASTING);
    }

    public float getEarthshatterYaw() {
        return entityData.get(EARTHSHATTER_YAW);
    }

    public float getEarthshatterAnimationTick(float partialTick) {
        return isEarthshatterCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(EARTHSHATTER_START)) + partialTick : -1.0F;
    }

    boolean hurtWarStompTarget(LivingEntity target) {
        return !level().isClientSide && isWarStompCasting()
                && skills.canHitWarStomp(target) && hurtTargetWithPrecision(target);
    }

    void beginWarStomp(float yaw) {
        entityData.set(WAR_STOMP_START, level().getGameTime());
        entityData.set(WAR_STOMP_YAW, yaw);
        entityData.set(WAR_STOMP_CASTING, true);
    }

    void endWarStomp() {
        entityData.set(WAR_STOMP_CASTING, false);
    }

    public boolean isWarStompCasting() {
        return entityData.get(WAR_STOMP_CASTING);
    }

    public float getWarStompYaw() {
        return entityData.get(WAR_STOMP_YAW);
    }

    public float getWarStompAnimationTick(float partialTick) {
        return isWarStompCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(WAR_STOMP_START)) + partialTick : -1.0F;
    }

    void beginGrandmaster(float yaw) {
        entityData.set(GRANDMASTER_START, level().getGameTime());
        entityData.set(GRANDMASTER_YAW, yaw);
        entityData.set(GRANDMASTER_CASTING, true);
    }

    void endGrandmaster() {
        entityData.set(GRANDMASTER_CASTING, false);
    }

    public boolean isGrandmasterCasting() {
        return entityData.get(GRANDMASTER_CASTING);
    }

    public float getGrandmasterYaw() {
        return entityData.get(GRANDMASTER_YAW);
    }

    public float getGrandmasterAnimationTick(float partialTick) {
        return isGrandmasterCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(GRANDMASTER_START)) + partialTick : -1.0F;
    }

    void setGrandmasterTicks(int ticks) {
        entityData.set(GRANDMASTER_TICKS, ticks);
    }

    public int getGrandmasterTicks() {
        return entityData.get(GRANDMASTER_TICKS);
    }

    public boolean isGrandmasterActive() {
        return isAlive() && getGrandmasterTicks() > 0;
    }

    public float getGrandmasterBuffAnimationTick(float partialTick) {
        return isGrandmasterActive() ? TravelerSkills.GRANDMASTER_EFFECT_DURATION - getGrandmasterTicks() + partialTick : -1.0F;
    }

    void beginArmorBreak(float yaw) {
        entityData.set(ARMOR_BREAK_START, level().getGameTime());
        entityData.set(ARMOR_BREAK_YAW, yaw);
        entityData.set(ARMOR_BREAK_CASTING, true);
    }

    void endArmorBreak() {
        entityData.set(ARMOR_BREAK_CASTING, false);
    }

    public boolean isArmorBreakCasting() {
        return entityData.get(ARMOR_BREAK_CASTING);
    }

    public float getArmorBreakYaw() {
        return entityData.get(ARMOR_BREAK_YAW);
    }

    public float getArmorBreakAnimationTick(float partialTick) {
        return isArmorBreakCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(ARMOR_BREAK_START)) + partialTick : -1.0F;
    }

    void beginBrutalStrike(float yaw) {
        entityData.set(BRUTAL_STRIKE_START, level().getGameTime());
        entityData.set(BRUTAL_STRIKE_YAW, yaw);
        entityData.set(BRUTAL_STRIKE_CASTING, true);
    }

    void endBrutalStrike() {
        entityData.set(BRUTAL_STRIKE_CASTING, false);
    }

    public boolean isBrutalStrikeCasting() {
        return entityData.get(BRUTAL_STRIKE_CASTING);
    }

    void beginRicochet() {
        entityData.set(RICOCHET_START, level().getGameTime());
        entityData.set(RICOCHET_CASTING, true);
    }

    void endRicochet() {
        entityData.set(RICOCHET_CASTING, false);
    }

    public boolean isRicochetCasting() {
        return entityData.get(RICOCHET_CASTING);
    }

    public float getRicochetAnimationTick(float partialTick) {
        return isRicochetCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(RICOCHET_START)) + partialTick : -1.0F;
    }

    void beginAerialShot() {
        entityData.set(AERIAL_SHOT_START, -1L);
        entityData.set(AERIAL_SHOT_CASTING, true);
    }

    void startAerialShotAnimation() {
        entityData.set(AERIAL_SHOT_START, level().getGameTime());
    }

    void endAerialShot() {
        entityData.set(AERIAL_SHOT_CASTING, false);
        entityData.set(AERIAL_SHOT_START, -1L);
    }

    public boolean isAerialShotCasting() {
        return entityData.get(AERIAL_SHOT_CASTING);
    }

    void setAerialShotYaw(float yaw) {
        entityData.set(AERIAL_SHOT_YAW, yaw);
    }

    public float getAerialShotYaw() {
        return entityData.get(AERIAL_SHOT_YAW);
    }

    public float getAerialShotAnimationTick(float partialTick) {
        long start = entityData.get(AERIAL_SHOT_START);
        return isAerialShotCasting() && isAlive() && start >= 0L
                ? Math.max(0L, level().getGameTime() - start) + partialTick : -1.0F;
    }

    void beginPiercingArrow() {
        entityData.set(PIERCING_ARROW_START, level().getGameTime());
        entityData.set(PIERCING_ARROW_CASTING, true);
    }

    void endPiercingArrow() {
        entityData.set(PIERCING_ARROW_CASTING, false);
    }

    public boolean isPiercingArrowCasting() {
        return entityData.get(PIERCING_ARROW_CASTING);
    }

    public float getPiercingArrowAnimationTick(float partialTick) {
        return isPiercingArrowCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(PIERCING_ARROW_START)) + partialTick : -1.0F;
    }

    void beginArrowRain() {
        entityData.set(ARROW_RAIN_START, level().getGameTime());
        entityData.set(ARROW_RAIN_CASTING, true);
    }

    void endArrowRain() {
        entityData.set(ARROW_RAIN_CASTING, false);
        entityData.set(ARROW_RAIN_START, -1L);
    }

    public boolean isArrowRainCasting() {
        return entityData.get(ARROW_RAIN_CASTING);
    }

    public float getArrowRainAnimationTick(float partialTick) {
        long start = entityData.get(ARROW_RAIN_START);
        return isArrowRainCasting() && isAlive() && start >= 0L
                ? Math.max(0L, level().getGameTime() - start) + partialTick : -1.0F;
    }

    void beginHunterShot() {
        entityData.set(HUNTER_SHOT_START, level().getGameTime());
        entityData.set(HUNTER_SHOT_CASTING, true);
    }

    void endHunterShot() {
        entityData.set(HUNTER_SHOT_CASTING, false);
        entityData.set(HUNTER_SHOT_START, -1L);
    }

    public boolean isHunterShotCasting() {
        return entityData.get(HUNTER_SHOT_CASTING);
    }

    public float getHunterShotAnimationTick(float partialTick) {
        long start = entityData.get(HUNTER_SHOT_START);
        return isHunterShotCasting() && isAlive() && start >= 0L
                ? Math.max(0L, level().getGameTime() - start) + partialTick : -1.0F;
    }

    void beginSkystrike() {
        entityData.set(SKYSTRIKE_CASTING, true);
    }

    void endSkystrike() {
        entityData.set(SKYSTRIKE_CASTING, false);
    }

    public boolean isSkystrikeCasting() {
        return entityData.get(SKYSTRIKE_CASTING);
    }

    void beginBerserkerSkillPose(boolean dualWield, InteractionHand weaponHand) {
        entityData.set(BERSERKER_SKILL_DUAL, dualWield);
        HumanoidArm arm = weaponHand == InteractionHand.MAIN_HAND ? getMainArm() : getMainArm().getOpposite();
        entityData.set(BERSERKER_SKILL_LEFT, arm == HumanoidArm.LEFT);
    }

    void syncBerserkerSkill(TravelerProgression.BerserkerAbility ability, int phase, long start, float yaw,
            InteractionHand hand) {
        entityData.set(BERSERKER_SKILL_START, start);
        entityData.set(BERSERKER_SKILL_PHASE, phase);
        entityData.set(BERSERKER_SKILL_YAW, yaw);
        entityData.set(BERSERKER_SKILL_OFFHAND, hand == InteractionHand.OFF_HAND);
        entityData.set(BERSERKER_SKILL, ability.ordinal() + 1);
    }

    void endBerserkerSkill() {
        entityData.set(BERSERKER_SKILL, 0);
        entityData.set(BERSERKER_SKILL_PHASE, 0);
        entityData.set(BERSERKER_SKILL_START, -1L);
        entityData.set(BERSERKER_SKILL_YAW, 0.0F);
        entityData.set(BERSERKER_SKILL_OFFHAND, false);
    }

    void syncRagnarokState(long end) { entityData.set(RAGNAROK_END, end); }
    void pulseRagnarok(int kind) {
        entityData.set(RAGNAROK_PULSE_START, level().getGameTime());
        entityData.set(RAGNAROK_PULSE_KIND, kind);
    }
    void clearRagnarokPulse() {
        entityData.set(RAGNAROK_PULSE_START, -100L);
        entityData.set(RAGNAROK_PULSE_KIND, 0);
    }
    public long getRagnarokEnd() { return entityData.get(RAGNAROK_END); }
    public long getRagnarokPulseStart() { return entityData.get(RAGNAROK_PULSE_START); }
    public int getRagnarokPulseKind() { return entityData.get(RAGNAROK_PULSE_KIND); }
    public boolean isRagnarokActive() { return isAlive() && getRagnarokEnd() > level().getGameTime(); }

    public int getBerserkerSkillId() { return entityData.get(BERSERKER_SKILL); }
    public long getBerserkerSkillStart() { return entityData.get(BERSERKER_SKILL_START); }
    public boolean isBerserkerSkillDualWield() { return entityData.get(BERSERKER_SKILL_DUAL); }
    public HumanoidArm getBerserkerSkillWeaponArm() {
        return entityData.get(BERSERKER_SKILL_LEFT) ? HumanoidArm.LEFT : HumanoidArm.RIGHT;
    }
    public int getBerserkerSkillPhase() { return entityData.get(BERSERKER_SKILL_PHASE); }
    public float getBerserkerSkillYaw() { return entityData.get(BERSERKER_SKILL_YAW); }
    public InteractionHand getBerserkerSkillHand() {
        return entityData.get(BERSERKER_SKILL_OFFHAND) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }
    public float getBerserkerSkillAnimationTick(float partialTick) {
        return getBerserkerSkillId() == 0 ? -1.0F
                : Math.max(0L, level().getGameTime() - entityData.get(BERSERKER_SKILL_START)) + partialTick;
    }

    public TravelerLegion legion() { return legion; }

    void syncSummon(long start, net.minecraft.world.phys.Vec3[] points, int successMask) {
        CompoundTag cast = new CompoundTag();
        if (start >= 0) {
            cast.putLong("Start", start);
            cast.putInt("Mask", successMask);
            for (int i = 0; i < points.length; i++) {
                var point = points[i];
                if (point == null) continue;
                cast.putDouble("X" + i, point.x);
                cast.putDouble("Y" + i, point.y);
                cast.putDouble("Z" + i, point.z);
            }
        }
        entityData.set(SUMMON, cast);
    }

    public long getSummonStart() {
        CompoundTag cast = entityData.get(SUMMON);
        return cast.isEmpty() ? -1L : cast.getLong("Start");
    }

    public boolean isSummoning() { return getSummonStart() >= 0; }

    public int getSummonMask() {
        CompoundTag cast = entityData.get(SUMMON);
        return cast.isEmpty() ? -1 : cast.getInt("Mask");
    }

    public net.minecraft.world.phys.Vec3 getSummonPoint(int slot) {
        CompoundTag cast = entityData.get(SUMMON);
        return cast.contains("X" + slot) ? new net.minecraft.world.phys.Vec3(
                cast.getDouble("X" + slot), cast.getDouble("Y" + slot), cast.getDouble("Z" + slot)) : null;
    }

    TravelerBloodRain rain() { return rain; }
    public int getRainCooldown() { return rain.cooldown(); }
    void syncRain(CompoundTag state) { entityData.set(RAIN, state); }
    public CompoundTag rainState() { return entityData.get(RAIN); }
    TravelerDeadReturn deadReturn() { return deadReturn; }
    public int returnTicks() { return deadReturn.cooldown(); }
    void syncReturn(CompoundTag state) { entityData.set(RETURN_STATE, state); }
    public CompoundTag returnState() { return entityData.get(RETURN_STATE); }
    TravelerBonePrison prison() { return prison; }
    public int getPrisonCooldown() { return prison.cooldown(); }
    void syncPrison(CompoundTag state) { entityData.set(PRISON, state); }
    public CompoundTag prisonState() { return entityData.get(PRISON); }
    TravelerShadowBolt shadow() { return shadow; }
    void syncShadow(CompoundTag state) { entityData.set(SHADOW, state); }
    public CompoundTag shadowState() { return entityData.get(SHADOW); }
    TravelerFrostBolt frostBolt() { return frostBolt; }
    void syncFrost(CompoundTag state) { entityData.set(FROST, state); }
    public CompoundTag frostState() { return entityData.get(FROST); }
    TravelerFrostSkills frostSkills() { return frostSkills; }
    void syncFrostSkill(CompoundTag state) { entityData.set(FROST_SKILL, state); }
    public CompoundTag frostSkillState() { return entityData.get(FROST_SKILL); }
    void syncFrostAura(CompoundTag state) { entityData.set(FROST_AURA, state); }
    public CompoundTag frostAuraState() { return entityData.get(FROST_AURA); }
    public TravelerBiography getBiography() { return biography; }
    public CompoundTag biographyState() { return entityData.get(BIOGRAPHY); }
    void syncBiography() {
        if (!level().isClientSide) {
            entityData.set(BIOGRAPHY, biography.save());
        }
    }
    void syncBlizzard(CompoundTag state) { entityData.set(BLIZZARD, state); }
    public CompoundTag blizzardState() { return entityData.get(BLIZZARD); }
    TravelerSiphon siphon() { return siphon; }
    public int getSiphonCooldown() { return siphon.cooldown(); }
    void syncSiphon(CompoundTag state) { entityData.set(SIPHON, state); }
    public int siphonTargetId() { return entityData.get(SIPHON).getInt("Target"); }
    public long siphonStart() {
        CompoundTag state = entityData.get(SIPHON);
        return state.contains("Start") ? state.getLong("Start") : -1;
    }
    public int siphonHits() { return entityData.get(SIPHON).getInt("Hits"); }
    public int siphonBreakTick() {
        CompoundTag state = entityData.get(SIPHON);
        return state.contains("Break") ? state.getInt("Break") : -1;
    }

    public TravelerSwarm swarm() { return swarm; }
    void syncSwarm(CompoundTag state) { entityData.set(SWARM, state); }
    private long swarmTime(String key) {
        CompoundTag state = entityData.get(SWARM);
        return state.contains(key) ? state.getLong(key) : -1;
    }
    public long swarmStart() { return swarmTime("Start"); }
    public int swarmTarget() {
        CompoundTag state = entityData.get(SWARM);
        return state.contains("Target") ? state.getInt("Target") : -1;
    }
    public int swarmHost() {
        CompoundTag state = entityData.get(SWARM);
        return state.contains("Host") ? state.getInt("Host") : -1;
    }
    public boolean swarmTransferred() { return entityData.get(SWARM).getBoolean("Transferred"); }
    public long swarmAttached() { return swarmTime("Attached"); }
    public long swarmHit() { return swarmTime("Hit"); }
    public long swarmEnd() { return swarmTime("End"); }
    public net.minecraft.world.phys.Vec3 swarmOrigin() {
        CompoundTag state = entityData.get(SWARM);
        return new net.minecraft.world.phys.Vec3(state.getDouble("X"), state.getDouble("Y"), state.getDouble("Z"));
    }

    public boolean isSkillCasting() {
        return shadowState().getBoolean("Casting") || frostState().getBoolean("Casting")
                || frostSkillState().getBoolean("Casting") || isOtherSkillCasting();
    }

    boolean isOtherSkillCasting() {
        return returnState().getBoolean("Casting") || rainState().getBoolean("Casting") || prisonState().getBoolean("Casting")
                || frostSkillState().getBoolean("Casting")
                || siphonStart() >= 0 && siphonBreakTick() < 0 || swarmStart() >= 0 || isSummoning() || getBerserkerSkillId() != 0 || isWhirlwindCasting() || isBrutalStrikeCasting() || isArmorBreakCasting()
                || isGrandmasterCasting() || isWarStompCasting() || isEarthshatterCasting()
                || isRicochetCasting() || isAerialShotCasting() || isPiercingArrowCasting()
                || isArrowRainCasting() || isHunterShotCasting() || isSkystrikeCasting();
    }

    public float getBrutalStrikeYaw() {
        return entityData.get(BRUTAL_STRIKE_YAW);
    }

    public float getBrutalStrikeAnimationTick(float partialTick) {
        return isBrutalStrikeCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(BRUTAL_STRIKE_START)) + partialTick : -1.0F;
    }

    void beginWhirlwind(float yaw) {
        entityData.set(WHIRLWIND_START, level().getGameTime());
        entityData.set(WHIRLWIND_YAW, yaw);
        entityData.set(WHIRLWIND_IMPACT, false);
        entityData.set(WHIRLWIND_CASTING, true);
    }

    void markWhirlwindImpact() {
        entityData.set(WHIRLWIND_IMPACT, true);
    }

    void endWhirlwind() {
        entityData.set(WHIRLWIND_CASTING, false);
        entityData.set(WHIRLWIND_IMPACT, false);
    }

    public boolean isWhirlwindCasting() {
        return entityData.get(WHIRLWIND_CASTING);
    }

    public boolean isWhirlwindImpact() {
        return entityData.get(WHIRLWIND_IMPACT);
    }

    public float getWhirlwindYaw() {
        return entityData.get(WHIRLWIND_YAW);
    }

    public float getWhirlwindAnimationTick(float partialTick) {
        return isWhirlwindCasting() && isAlive()
                ? Math.max(0L, level().getGameTime() - entityData.get(WHIRLWIND_START)) + partialTick : -1.0F;
    }

    public int getMountState() {
        return entityData.get(MOUNT_STATE);
    }

    public Component getMountDescription() {
        Component name = entityData.get(MOUNT_NAME);
        int seconds = entityData.get(MOUNT_REVIVAL_SECONDS);
        return switch (getMountState()) {
            case 1 -> Component.translatable("gui.traveler.mount.stored", name);
            case 2 -> Component.translatable("gui.traveler.mount.riding", name);
            case 4 -> Component.translatable("gui.traveler.mount.summoned", name);
            case 3 -> Component.translatable("gui.traveler.mount.dead", name, seconds / 60, seconds % 60);
            default -> Component.translatable("gui.traveler.mount.none");
        };
    }

    void setMountInfo(Component name, int state, int revivalSeconds) {
        entityData.set(MOUNT_NAME, name);
        entityData.set(MOUNT_STATE, state);
        entityData.set(MOUNT_REVIVAL_SECONDS, revivalSeconds);
    }

    /**
     * 农民在水中的移动加成：仅在农民职业且处于水中时提高游泳效率（约接近陆地步行速度），
     * 并降低寻路对水面的代价，便于进入一格深的水田；其他职业与离开水面后立即恢复。
     */
    private void updateFarmerWaterMovement() {
        boolean farmer = getProgression().getProfession() == TravelerProgression.Profession.FARMER;
        AttributeInstance efficiency = getAttribute(Attributes.WATER_MOVEMENT_EFFICIENCY);
        if (efficiency != null) {
            boolean active = farmer && isInWater();
            if (active && !efficiency.hasModifier(FARMER_WATER_SPEED_ID)) {
                efficiency.addTransientModifier(FARMER_WATER_SPEED);
            } else if (!active && efficiency.hasModifier(FARMER_WATER_SPEED_ID)) {
                efficiency.removeModifier(FARMER_WATER_SPEED_ID);
            }
        }
        float malus = farmer ? FARMER_WATER_PATH_MALUS : PathType.WATER.getMalus();
        if (getPathfindingMalus(PathType.WATER) != malus) {
            setPathfindingMalus(PathType.WATER, malus);
        }
    }

    public double getNavigationSpeed(double speed) {
        if (TravelerMounts.isRiding(this)) {
            LivingEntity mount = (LivingEntity) getVehicle();
            double movementSpeed = mount.getAttributeValue(Attributes.MOVEMENT_SPEED);
            if (movementSpeed <= 0.0) {
                return 0.0;
            }
            double riddenSpeed = movementSpeed * speed * speed;
            if (mount instanceof net.minecraft.world.entity.animal.camel.Camel camel) {
                riddenSpeed = movementSpeed + (speed > TravelerMovement.WALK_SPEED && camel.getJumpCooldown() == 0 ? 0.1 : 0.0);
            }
            riddenSpeed *= getRangedCombat().getRangerMovementSpeedMultiplier();
            riddenSpeed *= getRangedCombat().getCastingSpeedMultiplier();
            // Mob.setSpeed scales both acceleration and forward input; player riding uses full forward input.
            return Math.sqrt(riddenSpeed) / movementSpeed;
        }
        double multiplier = getAttributeValue(Attributes.MOVEMENT_SPEED) / BASE_MOVEMENT_SPEED;
        return multiplier > 0.0 ? speed / Math.sqrt(multiplier) : 0.0;
    }

    public int getMeleeAttackIntervalTicks() {
        return progression.isBerserker(1) ? getMeleeAttackIntervalTicks(combat.getNextAttackHand())
                : Math.max(1, Mth.ceil(20.0 / Math.max(0.01, getAttributeValue(Attributes.ATTACK_SPEED))));
    }

    public int getMeleeAttackIntervalTicks(InteractionHand hand) {
        double speed = progression.isBerserker(1) ? combat.getMeleeAttributeValue(Attributes.ATTACK_SPEED, hand)
                : getAttributeValue(Attributes.ATTACK_SPEED);
        return Math.max(1, Mth.ceil(20.0 / Math.max(0.01, speed)));
    }

    private boolean beginBerserkerSwing(InteractionHand hand, int interval) {
        clearBerserkerSwing();
        ItemStack held = getItemInHand(hand);
        if ((!held.isEmpty() && held.onEntitySwing(this, hand)) || getItemInHand(hand) != held) {
            return false;
        }
        entityData.set(BERSERKER_SWING_OFFHAND, hand == InteractionHand.OFF_HAND);
        entityData.set(BERSERKER_SWING_DURATION, Math.min(interval, Math.max(1, super.getCurrentSwingDuration())));
        entityData.set(BERSERKER_SWING_START, level().getGameTime());
        swingingArm = hand;
        swinging = true;
        swingTime = 0;
        return true;
    }

    public void clearBerserkerSwing() {
        berserkerAttackTarget = null;
        if (entityData.get(BERSERKER_SWING_DURATION) == 0) {
            return;
        }
        if (!level().isClientSide) {
            entityData.set(BERSERKER_SWING_DURATION, 0);
        }
        swinging = false;
        swingTime = 0;
        attackAnim = 0.0F;
        oAttackAnim = 0.0F;
    }

    @Override
    public int getCurrentSwingDuration() {
        int duration = entityData.get(BERSERKER_SWING_DURATION);
        return duration > 0 ? duration : super.getCurrentSwingDuration();
    }

    @Override
    public float getAttackAnim(float partialTick) {
        int duration = entityData.get(BERSERKER_SWING_DURATION);
        if (duration == 0) {
            return super.getAttackAnim(partialTick);
        }
        if (!isAlive() || isSleeping() || isNoAi() || isSkillCasting()) {
            return 0.0F;
        }
        float elapsed = level().getGameTime() - entityData.get(BERSERKER_SWING_START) + partialTick;
        swingingArm = entityData.get(BERSERKER_SWING_OFFHAND) ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        return elapsed >= 0.0F && elapsed < duration ? elapsed / duration : 0.0F;
    }

    @Override
    public void onEquipItem(EquipmentSlot slot, ItemStack oldItem, ItemStack newItem) {
        super.onEquipItem(slot, oldItem, newItem);
        if (!level().isClientSide && combat != null && (slot == EquipmentSlot.MAINHAND || slot == EquipmentSlot.OFFHAND)
                && !TravelerCombat.isSameHandEquipment(oldItem, newItem)) {
            combat.handEquipmentChanged();
        }
    }

    @Override
    protected void hurtArmor(DamageSource damageSource, float damageAmount) {
        doHurtEquipment(damageSource, damageAmount, EquipmentSlot.FEET, EquipmentSlot.LEGS,
                EquipmentSlot.CHEST, EquipmentSlot.HEAD);
    }

    @Override
    protected void hurtHelmet(DamageSource damageSource, float damageAmount) {
        doHurtEquipment(damageSource, damageAmount, EquipmentSlot.HEAD);
    }

    @Override
    protected void hurtCurrentlyUsedShield(float damage) {
        if (!level().isClientSide && damage >= 3.0F
                && getUseItem().canPerformAction(ItemAbilities.SHIELD_BLOCK)) {
            EquipmentSlot slot = getUsedItemHand() == InteractionHand.MAIN_HAND
                    ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND;
            ItemStack shield = getUseItem();
            shield.hurtAndBreak(1 + Mth.floor(damage), this, slot);
            if (shield.isEmpty()) {
                stopUsingItem();
            }
        }
    }

    @Override
    protected void blockUsingShield(LivingEntity attacker) {
        super.blockUsingShield(attacker);
        if (!level().isClientSide && attacker.getMainHandItem().canDisableShield(getUseItem(), this, attacker)) {
            skills.disableShield();
            stopUsingItem();
            level().broadcastEntityEvent(this, (byte) 30);
        }
    }

    @Override
    public void stopSleeping() {
        if (level().isClientSide) {
            super.stopSleeping();
        } else if (movement.getMode() == TravelerMovement.Mode.WORK && isSleeping()) {
            wakeWithinWorksite();
        } else if (sleep.releaseOccupancy()) {
            super.stopSleeping();
        } else {
            clearSleepingPos();
            setPose(net.minecraft.world.entity.Pose.STANDING);
        }
    }

    public boolean wakeWithinWorksite() {
        if (!isSleeping()) {
            return true;
        }
        net.minecraft.world.phys.Vec3 wakePosition = sleep.findWorkWakePosition();
        if (wakePosition == null || !sleep.releaseWorkOccupancy()) {
            sleep.onWorkWakeBlocked();
            return false;
        }
        clearSleepingPos();
        super.stopSleeping();
        setPos(wakePosition.x, wakePosition.y, wakePosition.z);
        setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        fallDistance = 0.0F;
        return true;
    }

    @Override
    public void onRemovedFromLevel() {
        if (!level().isClientSide) {
            rain.clear();
            shadow.clear();
            frostBolt.clear();
            frostSkills.clear();
            siphon.clear();
            swarm.clear();
            prison.clear();
            deadReturn.clear();
            legion.withdraw();
            clearBerserkerSwing();
            work.interrupt();
            if (navigation instanceof TravelerWorkNavigation workNavigation) workNavigation.releaseGates();
            getRangedCombat().resetTransientState();
            berserkerSkills.resetTransientState();
            TravelerFrost.clearCaster(this);
            TravelerFrost.clearTarget(this);
            TravelerFrostFocus.clear(this);
        }
        sleep.onRemoved();
        super.onRemovedFromLevel();
    }

    @Override
    public void die(DamageSource source) {
        if (TravelerRoster.isStaleDeployment(this)) {
            discard();
            return;
        }
        if (!level().isClientSide) {
            if (level() instanceof ServerLevel serverLevel) {
                biography.recordDeath(serverLevel, this, source, getTarget());
                syncBiography();
            }
            work.interrupt();
            com.traveler.worksite.TravelerWorksites.onDeath(this);
            if (movement.getMode() == TravelerMovement.Mode.WORK) {
                movement.setMode(TravelerMovement.Mode.FOLLOW);
            }
            TravelerMounts.store(this);
        }
        if (!level().isClientSide && !deathLootDropped) {
            deathPosition = position();
        }
        skills.cancelCasting();
        if (!level().isClientSide) {
            rain.clear();
            shadow.clear();
            frostBolt.clear();
            frostSkills.clear();
            siphon.clear();
            swarm.clear();
            prison.clear();
            deadReturn.clear();
            legion.withdraw();
            getRangedCombat().resetTransientState();
            berserkerSkills.onDeath();
            TravelerFrost.clearCaster(this);
            TravelerFrost.clearTarget(this);
            TravelerFrostFocus.clear(this);
        }
        stopUsingItem();
        leisure.interrupt();
        sleep.interrupt();
        super.die(source);
    }

    @Override
    public boolean canPickUpLoot() {
        return false;
    }

    private void collectNearbyItems() {
        for (ItemEntity item : level().getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(1.0, 0.5, 1.0))) {
            if (movement.getMode() == TravelerMovement.Mode.WORK
                    && progression.getProfession() == TravelerProgression.Profession.RANCHER
                    && (com.traveler.worksite.TravelerRanching.isRanchDrop(item) || item.getItem().is(Items.EGG)
                    || !com.traveler.worksite.TravelerWorksites.containsBox(this, item.getBoundingBox())
                    || !com.traveler.worksite.TravelerRanching.hasLineOfSight(this, item))) continue;
            UUID recipient = item.getTarget();
            if (item.isRemoved() || item.hasPickUpDelay() || item.getItem().isEmpty()
                    || recipient != null && !recipient.equals(getUUID()) && !ownerId().filter(recipient::equals).isPresent()) {
                continue;
            }
            ItemStack stack = item.getItem();
            int originalCount = stack.getCount();
            ItemStack remainder = supplies.addItem(stack);
            int collected = originalCount - remainder.getCount();
            if (collected <= 0) {
                continue;
            }
            onItemPickup(item);
            take(item, collected);
            level().playSound(null, getX(), getY(), getZ(), SoundEvents.ITEM_PICKUP, SoundSource.NEUTRAL,
                    0.2F, ((getRandom().nextFloat() - getRandom().nextFloat()) * 0.7F + 1.0F) * 2.0F);
            if (remainder.isEmpty()) {
                item.discard();
            } else {
                item.setItem(remainder);
            }
        }
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean recentlyHit) {
        // dropEquipment owns all carried-item drops, including when doMobLoot is disabled.
    }

    @Override
    protected void dropEquipment() {
        if (deathLootDropped) {
            return;
        }
        deathLootDropped = true;
        if (level() instanceof ServerLevel && isRecruited()) {
            TravelerRevival.recordDeath(this);
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            ItemStack stack = getItemBySlot(slot);
            setItemSlot(slot, ItemStack.EMPTY);
            if (!stack.isEmpty()) {
                spawnAtLocation(stack);
            }
        }
        for (int slot = 0; slot < supplies.getContainerSize(); slot++) {
            ItemStack stack = supplies.removeItemNoUpdate(slot);
            if (!stack.isEmpty()) {
                spawnAtLocation(stack);
            }
        }
        TravelerCurios.dropAll(this);
        super.dropEquipment();
    }

    public boolean isRecruited() {
        return ownerId().isPresent();
    }

    public boolean isTamed() {
        return isRecruited();
    }

    /**
     * Tames and recruits this companion following the same flow as vanilla horse taming:
     * assign ownership, replay the taming heart event, and grant the vanilla "Best Friends Forever" advancement.
     */
    public boolean tameWithName(Player player) {
        if (level().isClientSide || isRecruited() || !(player instanceof ServerPlayer serverPlayer)) {
            return false;
        }
        entityData.set(OWNER, Optional.of(player.getUUID()));
        recruitProgress = 0;
        combat.recruit();
        movement.recruit();
        biography.ensureRecruited(this);
        syncBiography();
        TravelerRoster.recordAlive(this);
        var advancement = serverPlayer.server.getAdvancements()
                .get(ResourceLocation.withDefaultNamespace("husbandry/tame_an_animal"));
        if (advancement != null) {
            serverPlayer.getAdvancements().award(advancement, "tamed_animal");
        }
        level().broadcastEntityEvent(this, (byte) 18);
        return true;
    }

    @Override
    public void handleEntityEvent(byte id) {
        if (id == 18) {
            for (int i = 0; i < 7; i++) {
                double dx = random.nextGaussian() * 0.02;
                double dy = random.nextGaussian() * 0.02;
                double dz = random.nextGaussian() * 0.02;
                level().addParticle(ParticleTypes.HEART, getRandomX(1.0), getRandomY() + 0.5, getRandomZ(1.0),
                        dx, dy, dz);
            }
        } else {
            super.handleEntityEvent(id);
        }
    }

    private CompoundTag saveCosmetics() {
        CompoundTag tag = new CompoundTag();
        for (int index = 0; index < COSMETIC_SLOTS; index++) {
            ItemStack stack = getCosmeticItem(index);
            if (!stack.isEmpty()) {
                tag.put("Slot" + index, stack.save(registryAccess()));
            }
        }
        return tag;
    }

    private void loadCosmetics(CompoundTag tag) {
        for (int index = 0; index < COSMETIC_SLOTS; index++) {
            String key = "Slot" + index;
            ItemStack stack = tag.contains(key, Tag.TAG_COMPOUND)
                    ? ItemStack.parse(registryAccess(), tag.getCompound(key)).orElse(ItemStack.EMPTY)
                    : ItemStack.EMPTY;
            setCosmeticItem(index, stack);
        }
    }

    private static final EquipmentSlot[] COSMETIC_SLOTS_ORDER = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
    };

    /** Maps a cosmetic slot index (0-3) to the armour slot it dresses. */
    public static EquipmentSlot cosmeticSlot(int index) {
        return COSMETIC_SLOTS_ORDER[index];
    }

    public ItemStack getCosmeticItem(int index) {
        return switch (index) {
            case 0 -> entityData.get(COSMETIC_HEAD);
            case 1 -> entityData.get(COSMETIC_CHEST);
            case 2 -> entityData.get(COSMETIC_LEGS);
            case 3 -> entityData.get(COSMETIC_FEET);
            default -> ItemStack.EMPTY;
        };
    }

    public void setCosmeticItem(int index, ItemStack stack) {
        EntityDataAccessor<ItemStack> accessor = switch (index) {
            case 0 -> COSMETIC_HEAD;
            case 1 -> COSMETIC_CHEST;
            case 2 -> COSMETIC_LEGS;
            case 3 -> COSMETIC_FEET;
            default -> null;
        };
        if (accessor != null) {
            entityData.set(accessor, stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(1));
        }
    }

    /** Cosmetic index for an armour slot, or -1 when the slot holds no cosmetic. */
    public static int cosmeticIndex(EquipmentSlot slot) {
        return switch (slot) {
            case HEAD -> 0;
            case CHEST -> 1;
            case LEGS -> 2;
            case FEET -> 3;
            default -> -1;
        };
    }

    /**
     * Client-side switch used while the armour layer renders. The cosmetic stacks live outside
     * {@code armorItems}, so swapping only the render lookup keeps every attribute and durability
     * calculation on the real equipment.
     */
    private static boolean renderingCosmetics;

    public static void beginCosmeticRender() {
        renderingCosmetics = true;
    }

    public static void endCosmeticRender() {
        renderingCosmetics = false;
    }

    public static boolean isRenderingCosmetics() {
        return renderingCosmetics;
    }

    @Override
    public ItemStack getItemBySlot(EquipmentSlot slot) {
        if (renderingCosmetics && level().isClientSide) {
            int index = cosmeticIndex(slot);
            if (index >= 0) {
                ItemStack cosmetic = getCosmeticItem(index);
                if (!cosmetic.isEmpty()) {
                    return cosmetic;
                }
            }
        }
        return super.getItemBySlot(slot);
    }

    /**
     * Releases this companion back into the wild: ownership, roster entry and every binding are
     * cleared, but the entity, its identity, equipment and supplies stay intact so the player can
     * recruit it again later.
     */
    public boolean dismiss(Player player) {
        if (level().isClientSide || !(level() instanceof ServerLevel serverLevel)
                || !isOwnedBy(player) || isRemoved() || !isAlive() || TravelerRoster.isStaleDeployment(this)) {
            return false;
        }
        UUID character = getCharacterId().orElse(null);
        if (character == null) {
            return false;
        }
        UUID owner = ownerId().orElseThrow();
        var bed = sleep.getBinding();
        if (bed != null) {
            TravelerBedBindings.get(serverLevel).unbind(bed);
        }
        var chair = leisure.getBinding();
        if (chair != null) {
            TravelerChairBindings.get(serverLevel).unbind(chair);
        }
        TravelerMounts.forget(this);
        legion.withdraw();
        TravelerRoster.forget(serverLevel, owner, character);
        com.traveler.worksite.TravelerWorksites.removeOrdersForCustomer(serverLevel, character);
        entityData.set(OWNER, Optional.empty());
        combat.clearTargets();
        setTarget(null);
        getNavigation().stop();
        movement.setMode(TravelerMovement.Mode.HOLD);
        setPersistenceRequired();
        return true;
    }

    public boolean isOwnedBy(Player player) {
        return ownerId().filter(player.getUUID()::equals).isPresent();
    }

    public boolean canManage(Player player) {
        return isAlive() && !isRemoved() && player.isAlive() && !player.isSpectator()
                && player.level() == level() && isOwnedBy(player)
                && player.distanceToSqr(this) <= 32.0 * 32.0;
    }

    public TravelerMovement getMovement() {
        return movement;
    }

    public TravelerCombat getCombat() {
        return combat;
    }

    public TravelerRangedCombat getRangedCombat() {
        return combat.getRangedCombat();
    }

    public TravelerMana mana() { return mana; }

    public TravelerProgression getProgression() {
        return progression;
    }

    public TravelerBerserkerSkills getBerserkerSkills() {
        return berserkerSkills;
    }

    public TravelerSkills getSkills() {
        return skills;
    }

    public TravelerSleep getSleep() {
        return sleep;
    }

    public TravelerLeisure getLeisure() {
        return leisure;
    }

    public TravelerWork getWork() {
        return work;
    }

    public SimpleContainer getSupplies() {
        return supplies;
    }

    public int getRecruitProgress() {
        return recruitProgress;
    }

    /** Speaks to this companion's owner when online, in the same dimension and within 64 blocks. */
    public boolean speakToOwner(TravelerSpeech.Category category) {
        return speech.speak(this, TravelerSpeech.nearbyOwner(this, TravelerSpeech.OWNER_SPEAK_DISTANCE), category);
    }

    public boolean speakTo(ServerPlayer target, TravelerSpeech.Category category) {
        return speech.speak(this, target, category);
    }

    public int getFoodCooldownTicks() {
        return foodCooldownTicks;
    }

    public void setFoodCooldownTicks(int ticks) {
        foodCooldownTicks = Math.max(0, ticks);
    }

    @Override
    public boolean removeWhenFarAway(double distanceToClosestPlayer) {
        return false;
    }

    @Override
    protected Component getTypeName() {
        String name = getTravelerName();
        return name.isEmpty() ? super.getTypeName() : Component.literal(name);
    }

    public String getTravelerName() {
        return entityData.get(NAME);
    }

    /** Renames this companion on the server; keeps the character id, gender, skin and arms unchanged. */
    public boolean rename(String name) {
        if (level().isClientSide || identity == null || name == null) {
            return false;
        }
        String clean = name.strip();
        if (!isValidName(clean)) {
            return false;
        }
        identity = new TravelerIdentity(identity.characterId(), clean, identity.gender(), identity.skinId(),
                identity.skinTexture(), identity.arms());
        entityData.set(NAME, clean);
        return true;
    }

    /** Up to 32 Latin letters or 16 CJK characters: full-width characters count as two units. */
    public static boolean isValidName(String name) {
        if (name == null || name.isEmpty() || name.length() > MAX_NAME_LENGTH
                || name.chars().anyMatch(Character::isISOControl)) {
            return false;
        }
        int units = 0;
        for (int i = 0; i < name.length(); i++) {
            units += name.charAt(i) >= 0x2E80 ? 2 : 1;
        }
        return units <= MAX_NAME_LENGTH;
    }

    public static final int MAX_NAME_LENGTH = 32;

    public Gender getGender() {
        return Gender.fromId(entityData.get(GENDER));
    }

    public ResourceLocation getSkinId() {
        return ResourceLocation.parse(entityData.get(SKIN_ID));
    }

    public ResourceLocation getSkinTexture() {
        return ResourceLocation.parse(entityData.get(SKIN_TEXTURE));
    }

    public Arms getArms() {
        return Arms.fromId(entityData.get(ARMS));
    }

    public Optional<UUID> getCharacterId() {
        return identity == null ? Optional.empty() : Optional.of(identity.characterId());
    }

    public Optional<UUID> ownerId() {
        return entityData.get(OWNER);
    }

    @Override
    @Nullable
    public UUID getOwnerUUID() {
        return entityData.get(OWNER).orElse(null);
    }

    /** Copies this companion's saved state onto a freshly created entity when following the owner across dimensions. */
    public void restoreFrom(Entity other) {
        CompoundTag tag = other.saveWithoutId(new CompoundTag());
        tag.putUUID("UUID", other.getUUID());
        load(tag);
        setUUID(other.getUUID());
    }

    public CompoundTag createRevivalSnapshot() {
        initializeIdentity();
        CompoundTag entityTag = saveWithoutId(new CompoundTag());
        CompoundTag snapshot = new CompoundTag();
        CompoundTag data = entityTag.getCompound(DATA_KEY).copy();
        data.remove("Supplies");
        data.remove("DeathLootDropped");
        data.remove("Work");
        snapshot.put(DATA_KEY, data);
        snapshot.putUUID("UUID", getUUID());
        for (String key : java.util.List.of("attributes", "Attributes", "active_effects", "ActiveEffects", "AbsorptionAmount",
                "CustomName", "CustomNameVisible", "LeftHanded", "NoAI", "Silent", "Invulnerable", "Glowing", "Tags")) {
            Tag value = entityTag.get(key);
            if (value != null) {
                snapshot.put(key, value.copy());
            }
        }
        TravelerStun.prepareRevivalSnapshot(this, snapshot);
        return snapshot;
    }

    @Nullable
    UUID getDeploymentId() {
        return savedData.hasUUID("DeploymentId") ? savedData.getUUID("DeploymentId") : null;
    }

    void setDeploymentId(UUID id) {
        savedData.putUUID("DeploymentId", id);
    }

    public Optional<UUID> getRevivalId() {
        return savedData.hasUUID("RevivalId") ? Optional.of(savedData.getUUID("RevivalId")) : Optional.empty();
    }

    public net.minecraft.world.phys.Vec3 getDeathPosition() {
        return deathPosition == null ? position() : deathPosition;
    }

    public Optional<GlobalPos> getLastSafePosition() {
        return Optional.ofNullable(lastSafePosition);
    }

    public int getDataVersion() {
        return dataVersion;
    }
}
