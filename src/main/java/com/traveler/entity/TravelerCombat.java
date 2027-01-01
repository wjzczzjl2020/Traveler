package com.traveler.entity;

import com.traveler.TravelerConfig;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ProjectileWeaponItem;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.entity.projectile.Projectile;
import net.neoforged.neoforge.common.ItemAbilities;
import net.minecraft.world.phys.Vec3;

public final class TravelerCombat extends Goal {
    public enum Status {
        IDLE, FIGHTING, UNREACHABLE
    }

    private static final TagKey<EntityType<?>> HOSTILES = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "hostile_targets"));
    private static final TagKey<EntityType<?>> EXCLUDED_HOSTILES = TagKey.create(Registries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "excluded_hostile_targets"));
    private static final TagKey<Item> BERSERKER_WEAPONS = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath("traveler", "berserker_weapons"));
    private InteractionHand nextAttackHand = InteractionHand.MAIN_HAND;
    private ItemStack mainAttributeStack = ItemStack.EMPTY;
    private ItemStack offAttributeStack = ItemStack.EMPTY;
    private ItemStack mainWeaponKey = ItemStack.EMPTY;
    private ItemStack offWeaponKey = ItemStack.EMPTY;
    private static final int ALCHEMIST_KITE_RETREAT = 12;
    private static final double ALCHEMIST_KITE_MIN = 4.0;
    private static final double ALCHEMIST_KITE_MAX = 6.5;
    private static final double ALCHEMIST_KITE_IDEAL = 5.5;
    private static final int MAX_THREATS = 32;
    private static final int SHIELD_REACTION_TICKS = 12;
    private final TravelerEntity traveler;
    private final TravelerRangedCombat ranged;
    private final Map<UUID, Threat> threats = new HashMap<>();
    private final Map<UUID, Long> blockedUntil = new HashMap<>();
    private boolean pickup = true;
    private boolean protectOwner = true;
    private boolean seekHostiles = true;
    private boolean rescan;
    private long lastEffectiveTick;
    private long unreachableSince = -1;
    private long lastProgressTick;
    private Vec3 progressPosition = Vec3.ZERO;
    private int repathTicks;
    private int attackTicks;
    private long shieldRaisedUntil;
    @Nullable
    private Vec3 shieldThreatPosition;
    @Nullable
    private LivingEntity recentAttacker;
    private long recentAttackerUntil;
    private Status status = Status.IDLE;

    public TravelerCombat(TravelerEntity traveler) {
        this.traveler = traveler;
        ranged = new TravelerRangedCombat(traveler);
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    public TravelerRangedCombat getRangedCombat() {
        return ranged;
    }

    public void load(CompoundTag tag, boolean recruited) {
        pickup = !tag.contains("PickupItems", Tag.TAG_ANY_NUMERIC) || tag.getBoolean("PickupItems");
        protectOwner = tag.contains("ProtectOwner", Tag.TAG_ANY_NUMERIC) ? tag.getBoolean("ProtectOwner") : recruited;
        seekHostiles = tag.contains("SeekHostiles", Tag.TAG_ANY_NUMERIC) ? tag.getBoolean("SeekHostiles") : recruited;
        clearTargets();
    }

    public CompoundTag save(CompoundTag tag) {
        tag.remove("SelfDefense");
        tag.putBoolean("PickupItems", pickup);
        tag.putBoolean("ProtectOwner", protectOwner);
        tag.putBoolean("SeekHostiles", seekHostiles);
        return tag;
    }

    public void recruit() {
        pickup = true;
        protectOwner = true;
        seekHostiles = true;
        clearTargets();
    }

    public boolean isPickupEnabled() {
        return pickup;
    }

    public boolean isProtectOwnerEnabled() {
        return protectOwner;
    }

    public boolean isSeekHostilesEnabled() {
        return seekHostiles;
    }

    public boolean togglePickup() {
        pickup = !pickup;
        return true;
    }

    public boolean toggleProtectOwner() {
        protectOwner = !protectOwner;
        if (!protectOwner) {
            for (Threat threat : threats.values()) {
                threat.ownerHurtUntil = 0;
                threat.ownerAttackUntil = 0;
            }
        }
        revalidate();
        return true;
    }

    public boolean toggleSeekHostiles() {
        seekHostiles = !seekHostiles;
        revalidate();
        return true;
    }

    private void revalidate() {
        LivingEntity target = traveler.getTarget();
        if (target != null && priority(target, now()) == Integer.MAX_VALUE) {
            dropTarget(target, false);
        }
        rescan = true;
    }

    public static boolean isBerserkerWeapon(ItemStack stack) {
        return !stack.isEmpty() && stack.is(BERSERKER_WEAPONS)
                && !(stack.getItem() instanceof ProjectileWeaponItem)
                && !stack.has(DataComponents.FOOD) && !stack.canPerformAction(ItemAbilities.SHIELD_BLOCK);
    }

    public InteractionHand getNextAttackHand() {
        boolean main = isBerserkerWeapon(traveler.getMainHandItem());
        boolean off = isBerserkerWeapon(traveler.getOffhandItem());
        return main && off ? nextAttackHand : off ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    public boolean isAttackReady() {
        return attackTicks == 0;
    }

    public void beginBerserkerAttack(InteractionHand hand, int interval) {
        attackTicks = interval;
        nextAttackHand = hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
    }

    public void handEquipmentChanged() {
        nextAttackHand = InteractionHand.MAIN_HAND;
        traveler.clearBerserkerSwing();
        traveler.getBerserkerSkills().onHandEquipmentChanged();
    }

    public void captureHandEquipment() {
        ItemStack main = traveler.getMainHandItem();
        ItemStack off = traveler.getOffhandItem();
        ItemStack mainKey = weaponKey(main);
        ItemStack offKey = weaponKey(off);
        if (!ItemStack.isSameItemSameComponents(mainKey, mainWeaponKey)
                || !ItemStack.isSameItemSameComponents(offKey, offWeaponKey)) {
            handEquipmentChanged();
            mainWeaponKey = mainKey;
            offWeaponKey = offKey;
        }
        mainAttributeStack = main.copy();
        offAttributeStack = off.copy();
    }

    public static boolean isSameHandEquipment(ItemStack first, ItemStack second) {
        return ItemStack.isSameItemSameComponents(weaponKey(first), weaponKey(second));
    }

    private static ItemStack weaponKey(ItemStack stack) {
        if (stack.isEmpty()) {
            return ItemStack.EMPTY;
        }
        ItemStack key = stack.copy();
        key.remove(DataComponents.DAMAGE);
        return key;
    }

    public double getMeleeAttributeValue(Holder<Attribute> type, InteractionHand hand) {
        AttributeInstance value = new AttributeInstance(type, ignored -> {});
        AttributeInstance current = traveler.getAttribute(type);
        if (current != null) {
            value.replaceFrom(current);
        } else {
            value.setBaseValue(traveler.getAttributeBaseValue(type));
        }
        removeHandModifiers(value, mainAttributeStack, EquipmentSlot.MAINHAND);
        removeHandModifiers(value, offAttributeStack, EquipmentSlot.OFFHAND);
        removeHandModifiers(value, traveler.getMainHandItem(), EquipmentSlot.MAINHAND);
        removeHandModifiers(value, traveler.getOffhandItem(), EquipmentSlot.OFFHAND);
        ItemStack weapon = traveler.getItemInHand(hand);
        if (isBerserkerWeapon(weapon)) {
            weapon.forEachModifier(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
                if (attribute.equals(type)) {
                    value.removeModifier(modifier.id());
                    value.addTransientModifier(modifier);
                }
            });
        }
        return value.getValue();
    }

    private static void removeHandModifiers(AttributeInstance value, ItemStack stack, EquipmentSlot slot) {
        stack.forEachModifier(slot, (attribute, modifier) -> {
            if (attribute.equals(value.getAttribute())) {
                value.removeModifier(modifier.id());
            }
        });
    }

    public void clearTargets() {
        nextAttackHand = InteractionHand.MAIN_HAND;
        traveler.clearBerserkerSwing();
        ranged.stop();
        traveler.getSkills().cancelCasting();
        clearShieldHold();
        recentAttacker = null;
        recentAttackerUntil = 0;
        traveler.setTarget(null);
        traveler.getNavigation().stop();
        threats.clear();
        blockedUntil.clear();
        rescan = true;
        unreachableSince = -1;
        repathTicks = 0;
        status = Status.IDLE;
    }

    @Nullable
    private ServerPlayer availableOwner() {
        if (traveler.level() instanceof ServerLevel level) {
            ServerPlayer owner = traveler.ownerId().map(level.getServer().getPlayerList()::getPlayer).orElse(null);
            if (owner != null && owner.level() == level && owner.isAlive() && !owner.isSpectator()) {
                return owner;
            }
        }
        return null;
    }

    public boolean isLegalTarget(LivingEntity target) {
        return isAllowedTarget(target) && target.isAlive() && target.canBeSeenAsEnemy();
    }

    public boolean isAllowedTarget(LivingEntity target) {
        if (target == traveler || target.level() != traveler.level() || target.isRemoved()
                || target instanceof Player || target.getType() == EntityType.ARMOR_STAND
                || TravelerServants.isServant(target)
                || traveler.isAlliedTo(target) || target.isAlliedTo(traveler)
                || target instanceof TravelerEntity companion && companion.isRecruited()
                || target instanceof TamableAnimal animal && animal.isTame()
                || target instanceof AbstractHorse horse && horse.isTamed()
                || target instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null) {
            return false;
        }
        ServerPlayer owner = availableOwner();
        return owner == null || !owner.isAlliedTo(target) && !target.isAlliedTo(owner);
    }

    private boolean withinBoundary(LivingEntity target) {
        return traveler.getMovement().isWithinCombatBoundary(traveler.position())
                && traveler.getMovement().isWithinCombatBoundary(target);
    }

    boolean isCounterThreat(LivingEntity target) {
        Threat threat = threats.get(target.getUUID());
        return threat != null && (threat.selfUntil > now()
                || protectOwner && threat.ownerHurtUntil > now() && availableOwner() != null);
    }

    public boolean isHostile(LivingEntity target) {
        if (target.getType() == EntityType.ZOMBIFIED_PIGLIN && traveler.mana().isCaster()) return false;
        return !target.getType().is(EXCLUDED_HOSTILES)
                && (target.getType().is(HOSTILES) || target instanceof Enemy && !(target instanceof NeutralMob));
    }

    public void recordSkillThreat(LivingEntity target) {
        recordThreat(target, 2);
    }

    public void recordSelfDamage(LivingEntity attacker) {
        recordThreat(attacker, 2);
        if (traveler.getTarget() == attacker) {
            lastEffectiveTick = now();
        }
        if (isAllowedTarget(attacker)) {
            recentAttacker = attacker;
            recentAttackerUntil = now() + SHIELD_REACTION_TICKS;
        }
    }

    public void recordOwnerDamage(LivingEntity attacker) {
        if (traveler.isRecruited() && protectOwner && availableOwner() != null) {
            recordThreat(attacker, 0);
        }
    }

    public void recordOwnerAttack(LivingEntity victim) {
        if (victim.getType() == EntityType.ZOMBIFIED_PIGLIN && traveler.mana().isCaster()) return;
        if (traveler.isRecruited() && protectOwner && availableOwner() != null) {
            recordThreat(victim, 1);
        }
    }

    private void recordThreat(LivingEntity target, int source) {
        if (!isLegalTarget(target) || !withinBoundary(target)) {
            return;
        }
        traveler.getSleep().interrupt();
        traveler.getLeisure().interrupt();
        traveler.getWork().interrupt();
        if (traveler.getProgression().getProfession().isLifeProfession()) {
            traveler.getWork().getInventory().equipForCombat();
        }
        long now = now();
        blockedUntil.remove(target.getUUID());
        Threat threat = threatFor(target);
        long until = now + TravelerConfig.COMBAT_TIMEOUT.get();
        switch (source) {
            case 0 -> threat.ownerHurtUntil = until;
            case 1 -> threat.ownerAttackUntil = until;
            default -> threat.selfUntil = until;
        }
        rescan = true;
    }

    public void recordSuccessfulAttack(LivingEntity target) {
        long now = now();
        if (traveler.getTarget() == target) {
            lastEffectiveTick = now;
        }
        Threat threat = threats.get(target.getUUID());
        if (threat == null) {
            return;
        }
        long until = now + TravelerConfig.COMBAT_TIMEOUT.get();
        if (threat.selfUntil > now) {
            threat.selfUntil = until;
        }
        if (threat.ownerHurtUntil > now) {
            threat.ownerHurtUntil = until;
        }
        if (threat.ownerAttackUntil > now) {
            threat.ownerAttackUntil = until;
        }
    }

    private Threat threatFor(LivingEntity target) {
        if (!threats.containsKey(target.getUUID()) && threats.size() >= MAX_THREATS) {
            threats.values().stream().filter(threat -> threat.target != traveler.getTarget())
                    .min(Comparator.comparingLong(Threat::expiresAt))
                    .ifPresent(threat -> threats.remove(threat.target.getUUID()));
        }
        return threats.computeIfAbsent(target.getUUID(), ignored -> new Threat(target));
    }

    private int priority(LivingEntity target, long now) {
        Threat threat = threats.get(target.getUUID());
        if (threat != null) {
            if (protectOwner && availableOwner() != null) {
                if (threat.ownerHurtUntil > now) {
                    return 0;
                }
                if (threat.ownerAttackUntil > now) {
                    return 1;
                }
            }
            if (threat.selfUntil > now) {
                return 2;
            }
            if (threat.discovered && traveler.isRecruited() && seekHostiles && isHostile(target)) {
                return 3;
            }
        }
        return Integer.MAX_VALUE;
    }

    public void updateTargets() {
        traveler.getMovement().prepareAnchors();
        long now = now();
        blockedUntil.entrySet().removeIf(entry -> entry.getValue() <= now);
        threats.values().removeIf(threat -> threat.target != traveler.getTarget()
                && (threat.expiresAt() <= now || !isLegalTarget(threat.target)));
        if (availableOwner() == null) {
            for (Threat threat : threats.values()) {
                threat.ownerHurtUntil = 0;
                threat.ownerAttackUntil = 0;
            }
        }
        LivingEntity current = traveler.getTarget();
        if (current != null && (!isLegalTarget(current) || !withinBoundary(current)
                || priority(current, now) == Integer.MAX_VALUE
                || now - lastEffectiveTick >= TravelerConfig.COMBAT_TIMEOUT.get()
                || unreachableSince >= 0 && now - unreachableSince >= TravelerConfig.UNREACHABLE_TIMEOUT.get())) {
            dropTarget(current, true);
            current = null;
        }
        int interval = TravelerConfig.TARGET_SCAN_INTERVAL.get();
        boolean scheduledScan = Math.floorMod(traveler.tickCount + traveler.getId(), interval) == 0;
        if (!rescan && !scheduledScan) {
            return;
        }
        rescan = false;
        Map<UUID, LivingEntity> candidates = new HashMap<>();
        for (Threat threat : threats.values()) {
            if (priority(threat.target, now) != Integer.MAX_VALUE) {
                candidates.put(threat.target.getUUID(), threat.target);
            }
        }
        if (scheduledScan && traveler.isRecruited() && seekHostiles && !traveler.isSleeping()) {
            double radius = TravelerConfig.TARGET_SEARCH_RADIUS.get();
            for (LivingEntity target : traveler.level().getEntitiesOfClass(LivingEntity.class,
                    traveler.getBoundingBox().inflate(radius), target -> traveler.distanceToSqr(target) <= radius * radius
                            && isHostile(target) && isLegalTarget(target) && withinBoundary(target)
                            && !passiveEnderman(target))) {
                candidates.put(target.getUUID(), target);
            }
        }
        int currentPriority = current == null ? Integer.MAX_VALUE : priority(current, now);
        List<LivingEntity> ordered = new ArrayList<>(candidates.values());
        ordered.removeIf(target -> blockedUntil.containsKey(target.getUUID()) || !isLegalTarget(target)
                || !withinBoundary(target));
        ordered.sort(Comparator.comparingInt((LivingEntity target) -> candidatePriority(target, now))
                .thenComparingDouble(traveler::distanceToSqr).thenComparingInt(LivingEntity::getId));
        int attempts = 0;
        for (LivingEntity target : ordered) {
            if (target == current || candidatePriority(target, now) >= currentPriority || attempts++ >= 4) {
                break;
            }
            if (!traveler.getMovement().hasLoadedLineOfSight(target)) {
                continue;
            }
            if (traveler.getVehicle() instanceof ChairSeatEntity) {
                traveler.getLeisure().interrupt();
            }
            repathTicks = 0;
            boolean rangedReach = usesRangedCombat()
                    && traveler.distanceToSqr(target) <= TravelerRangedCombat.RANGE_SQUARED;
            Path path = rangedReach ? null : pathTo(target);
            if (!rangedReach && !traveler.isWithinMeleeAttackRange(target) && path == null) {
                block(target);
                continue;
            }
            Threat threat = threatFor(target);
            if (traveler.isRecruited() && seekHostiles && isHostile(target)) {
                threat.discovered = true;
            }
            traveler.getNavigation().stop();
            traveler.setTarget(target);
            if (traveler.getTarget() != target) {
                continue;
            }
            if (traveler.isSleeping()) {
                traveler.getSleep().interrupt();
            }
            lastEffectiveTick = now;
            lastProgressTick = now;
            progressPosition = traveler.position();
            unreachableSince = -1;
            repathTicks = 0;
            status = Status.FIGHTING;
            break;
        }
    }

    /** Endermen are not proactively targeted in the End dimension; retaliation still works through threats. */
    private boolean passiveEnderman(LivingEntity target) {
        return target.getType() == EntityType.ENDERMAN
                && traveler.level().dimension().equals(net.minecraft.world.level.Level.END);
    }

    private int candidatePriority(LivingEntity target, long now) {
        int priority = priority(target, now);
        return priority != Integer.MAX_VALUE ? priority
                : traveler.isRecruited() && seekHostiles && isHostile(target) ? 3 : Integer.MAX_VALUE;
    }

    private void block(LivingEntity target) {
        if (blockedUntil.size() >= MAX_THREATS && !blockedUntil.containsKey(target.getUUID())) {
            blockedUntil.entrySet().stream().min(Map.Entry.comparingByValue())
                    .ifPresent(entry -> blockedUntil.remove(entry.getKey()));
        }
        blockedUntil.put(target.getUUID(), now() + TravelerConfig.TARGET_RETRY_DELAY.get());
    }

    private void dropTarget(LivingEntity target, boolean block) {
        ranged.stop();
        if (block) {
            block(target);
        }
        threats.remove(target.getUUID());
        traveler.setTarget(null);
        traveler.getNavigation().stop();
        unreachableSince = -1;
        repathTicks = 0;
        status = Status.IDLE;
    }

    @Nullable
    private Path pathTo(LivingEntity target) {
        traveler.getNavigation().stop();
        Vec3 offset = target.position().subtract(traveler.position());
        Vec3 destination = offset.lengthSqr() > 144.0
                ? traveler.position().add(offset.normalize().scale(12.0)) : target.position();
        return pathToPoint(destination);
    }

    @Nullable
    private Path pathToPoint(Vec3 destination) {
        if (!(traveler.level() instanceof ServerLevel level)
                || level.getChunkSource().getChunkNow((int) Math.floor(destination.x) >> 4,
                        (int) Math.floor(destination.z) >> 4) == null
                || !traveler.getMovement().isWithinCombatBoundary(destination)) {
            return null;
        }
        Path path = traveler.getNavigation().createPath(net.minecraft.core.BlockPos.containing(destination), 1);
        return path != null && path.canReach() && path.getNodeCount() > 0
                && traveler.getMovement().isCombatPathAllowed(path) ? path : null;
    }

    @Override
    public boolean canUse() {
        LivingEntity target = traveler.getTarget();
        return traveler.isAlive() && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler)
                && (usesRangedCombat() || target == null))
                && !traveler.isLeashed()
                && (traveler.isSkillCasting() || target != null && canEngage(target));
    }

    @Override
    public boolean canContinueToUse() {
        return canUse();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    public boolean usesRangedCombat() {
        return traveler.getProgression().isRanger() || traveler.mana().isMage();
    }

    /** 炼金术师只有主手真正持近战武器时才近身攻击；空手或持远程武器时改为保持投掷距离。 */
    public static boolean isAlchemistMeleeWeapon(ItemStack stack) {
        if (stack.isEmpty() || TravelerRangedCombat.isRangedWeapon(stack)
                || stack.getItem() instanceof ProjectileWeaponItem) {
            return false;
        }
        return isBerserkerWeapon(stack) || stack.is(Items.TRIDENT) || stack.is(Items.MACE);
    }

    private boolean alchemistKites() {
        return traveler.getProgression().isAlchemist() && !isAlchemistMeleeWeapon(traveler.getMainHandItem());
    }

    private void tickAlchemistKite(LivingEntity target) {
        traveler.getLookControl().setLookAt(target, 30.0F, 30.0F);
        double distance = Math.sqrt(traveler.distanceToSqr(target));
        if (distance >= ALCHEMIST_KITE_MIN && distance <= ALCHEMIST_KITE_MAX) {
            traveler.getNavigation().stop();
            repathTicks = 0;
            unreachableSince = -1;
            lastProgressTick = now();
            progressPosition = traveler.position();
            status = Status.FIGHTING;
            return;
        }
        if (repathTicks > 0) {
            repathTicks--;
            return;
        }
        repathTicks = ALCHEMIST_KITE_RETREAT;
        Vec3 horizontal = traveler.position().subtract(target.position());
        horizontal = new Vec3(horizontal.x, 0.0, horizontal.z);
        if (horizontal.lengthSqr() < 0.01) {
            horizontal = new Vec3(1.0, 0.0, 0.0);
        }
        horizontal = horizontal.normalize();
        Vec3 perpendicular = new Vec3(-horizontal.z, 0.0, horizontal.x);
        Vec3 destination;
        if (distance < ALCHEMIST_KITE_MIN) {
            destination = traveler.position().add(horizontal.scale(4.0));
        } else {
            destination = target.position().add(horizontal.scale(ALCHEMIST_KITE_IDEAL));
        }
        Path path = pathToPoint(destination);
        if (path == null) {
            Vec3 side = distance < ALCHEMIST_KITE_MIN
                    ? traveler.position().add(perpendicular.scale(3.0)).add(horizontal.scale(1.5))
                    : target.position().add(perpendicular.scale(ALCHEMIST_KITE_IDEAL));
            path = pathToPoint(side);
        }
        if (path != null && traveler.getNavigation().moveTo(path,
                traveler.getNavigationSpeed(TravelerMovement.SPRINT_SPEED))) {
            status = Status.FIGHTING;
            unreachableSince = -1;
            lastProgressTick = now();
            progressPosition = traveler.position();
        } else {
            traveler.getNavigation().stop();
            status = Status.UNREACHABLE;
        }
    }

    public boolean canEngage(LivingEntity target) {
        return traveler.isAlive() && isLegalTarget(target) && withinBoundary(target)
                && priority(target, now()) != Integer.MAX_VALUE;
    }

    public boolean canAffectWithSkill(LivingEntity target) {
        return traveler.isAlive() && isLegalTarget(target) && withinBoundary(target)
                && candidatePriority(target, now()) != Integer.MAX_VALUE
                && blockedUntil.getOrDefault(target.getUUID(), 0L) <= now();
    }

    @Override
    public void start() {
        traveler.getWork().interrupt();
        if (traveler.getProgression().getProfession().isLifeProfession()) {
            traveler.getWork().getInventory().equipForCombat();
        }
        repathTicks = 0;
        lastProgressTick = now();
        progressPosition = traveler.position();
    }

    @Override
    public void stop() {
        traveler.clearBerserkerSwing();
        ranged.stop();
        traveler.getNavigation().stop();
        repathTicks = 0;
    }

    @Override
    public void tick() {
        if (attackTicks > 0) {
            attackTicks--;
        }
        if (traveler.isSkillCasting() && !traveler.shadow().charging() && !traveler.frostBolt().charging()
                && !traveler.isRicochetCasting() && !traveler.isPiercingArrowCasting()
                && !traveler.isArrowRainCasting() && !traveler.isHunterShotCasting()
                && !traveler.isSkystrikeCasting()) {
            traveler.getNavigation().stop();
            status = Status.FIGHTING;
            return;
        }
        LivingEntity target = traveler.getTarget();
        if (target != null && !usesRangedCombat() && TravelerMounts.isRiding(traveler)) {
            TravelerMounts.store(traveler);
            if (TravelerMounts.isRiding(traveler)) {
                traveler.getNavigation().stop();
                return;
            }
        }
        if (target == null || !canEngage(target)
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler) || traveler.isLeashed()) {
            traveler.getNavigation().stop();
            return;
        }
        if (alchemistKites()) {
            tickAlchemistKite(target);
            return;
        }
        if (usesRangedCombat()) {
            if (ranged.tick(target)) {
                unreachableSince = -1;
                lastProgressTick = now();
                progressPosition = traveler.position();
                status = Status.FIGHTING;
            } else {
                markUnreachable();
            }
            return;
        }
        traveler.getLookControl().setLookAt(target, 30.0F, 30.0F);
        boolean inReach = traveler.isWithinMeleeAttackRange(target) && traveler.getMovement().hasLoadedLineOfSight(target);
        if (inReach && attackTicks == 0) clearShieldHold();
        if (attackTicks == 0 && traveler.getSkills().tryStartSkill(target)) {
            attackTicks = traveler.getMeleeAttackIntervalTicks();
            return;
        }
        if (repathTicks > 0) {
            repathTicks--;
        }
        if (inReach) {
            traveler.getNavigation().stop();
            unreachableSince = -1;
            lastProgressTick = now();
            progressPosition = traveler.position();
            status = Status.FIGHTING;
            if (attackTicks == 0) {
                traveler.stopUsingItem();
                if (traveler.getProgression().isBerserker(1)) {
                    traveler.doHurtTarget(target);
                } else {
                    attackTicks = traveler.getMeleeAttackIntervalTicks();
                    traveler.swing(InteractionHand.MAIN_HAND);
                    traveler.doHurtTarget(target);
                }
            }
            return;
        }
        Path currentPath = traveler.getNavigation().getPath();
        if (currentPath != null && !traveler.getMovement().isCombatPathAllowed(currentPath)) {
            traveler.getNavigation().stop();
            repathTicks = 0;
        }
        if (repathTicks == 0) {
            repathTicks = 20;
            Path path = pathTo(target);
            if (path == null || !traveler.getNavigation().moveTo(path,
                    traveler.getNavigationSpeed(TravelerMovement.SPRINT_SPEED))) {
                traveler.getNavigation().stop();
                markUnreachable();
            } else {
                status = unreachableSince >= 0 ? Status.UNREACHABLE : Status.FIGHTING;
            }
        }
        if (!traveler.getNavigation().isDone() && traveler.position().distanceToSqr(progressPosition) >= 1.0) {
            lastProgressTick = now();
            progressPosition = traveler.position();
            unreachableSince = -1;
            status = Status.FIGHTING;
        } else if (now() - lastProgressTick >= 20) {
            markUnreachable();
        }
    }

    private boolean meleeAttackReadyNow() {
        if (usesRangedCombat()) return false;
        LivingEntity target = traveler.getTarget();
        return target != null && attackTicks == 0 && traveler.isWithinMeleeAttackRange(target)
                && traveler.getMovement().hasLoadedLineOfSight(target);
    }

    public void updateShield() {
        if (!traveler.isAlive() || traveler.isNoAi() || traveler.isSleeping()
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler)
                || traveler.isLeashed() || traveler.isSkillCasting() || traveler.swinging
                || traveler.mana().isMage()
                || traveler.getProgression().isRanger() && TravelerRangedCombat.isRangedWeapon(traveler.getMainHandItem())
                || traveler.getSkills().getShieldCooldownTicks() > 0
                || meleeAttackReadyNow()
                || !traveler.getOffhandItem().canPerformAction(ItemAbilities.SHIELD_BLOCK)) {
            clearShieldHold();
            return;
        }
        long now = now();
        Vec3 threat = incomingThreat();
        if (threat != null) {
            shieldThreatPosition = threat;
            // Vanilla needs 5 ticks of use before a shield blocks, so hold briefly after the attack is spotted.
            shieldRaisedUntil = now + SHIELD_REACTION_TICKS;
        }
        if (shieldThreatPosition == null || shieldRaisedUntil <= now) {
            clearShieldHold();
            return;
        }
        float yaw = (float) (Mth.atan2(shieldThreatPosition.z - traveler.getZ(),
                shieldThreatPosition.x - traveler.getX()) * Mth.RAD_TO_DEG) - 90.0F;
        traveler.setYRot(yaw);
        traveler.setYHeadRot(yaw);
        traveler.yBodyRot = yaw;
        if (!traveler.isUsingItem()) {
            traveler.startUsingItem(InteractionHand.OFF_HAND);
        }
    }

    @Nullable
    private Vec3 incomingThreat() {
        Vec3 projectileThreat = incomingProjectile();
        return projectileThreat != null ? projectileThreat : swingingAttacker();
    }

    @Nullable
    private Vec3 incomingProjectile() {
        Vec3 threatPosition = null;
        double earliestImpact = 10.0;
        for (Projectile projectile : traveler.level().getEntitiesOfClass(Projectile.class,
                traveler.getBoundingBox().inflate(18.0))) {
            if (projectile.isRemoved() || projectile.getOwner() == traveler
                    || projectile.getOwner() instanceof LivingEntity owner && !isAllowedTarget(owner)) {
                continue;
            }
            Vec3 velocity = projectile.getDeltaMovement();
            if (velocity.lengthSqr() < 0.01) {
                continue;
            }
            Vec3 offset = traveler.getBoundingBox().getCenter().subtract(projectile.position());
            double ticks = offset.dot(velocity) / velocity.lengthSqr();
            if (ticks > 0.0 && ticks <= earliestImpact
                    && offset.subtract(velocity.scale(ticks)).lengthSqr() <= 1.5) {
                earliestImpact = ticks;
                threatPosition = projectile.position();
            }
        }
        return threatPosition;
    }

    @Nullable
    private Vec3 swingingAttacker() {
        if (recentAttacker != null && now() < recentAttackerUntil && recentAttacker.isAlive()
                && !recentAttacker.isRemoved() && recentAttacker.level() == traveler.level()
                && traveler.distanceToSqr(recentAttacker) <= 36.0 && isAllowedTarget(recentAttacker)) {
            return recentAttacker.position();
        }
        for (LivingEntity attacker : traveler.level().getEntitiesOfClass(LivingEntity.class,
                traveler.getBoundingBox().inflate(6.0))) {
            if (attacker == traveler || !attacker.swinging || traveler.distanceToSqr(attacker) > 36.0
                    || !traveler.getMovement().hasLoadedLineOfSight(attacker)) {
                continue;
            }
            if (attacker instanceof Mob mob) {
                if (mob.getTarget() != traveler || !isAllowedTarget(attacker)) {
                    continue;
                }
            } else if (attacker instanceof Player player) {
                if (traveler.isOwnedBy(player) || traveler.isAlliedTo(player) || player.isAlliedTo(traveler)) {
                    continue;
                }
            } else {
                continue;
            }
            return attacker.position();
        }
        return null;
    }

    private void clearShieldHold() {
        shieldRaisedUntil = 0;
        shieldThreatPosition = null;
        stopShield();
    }

    private void stopShield() {
        if (traveler.isUsingItem() && traveler.getUsedItemHand() == InteractionHand.OFF_HAND) {
            traveler.stopUsingItem();
        }
    }

    private void markUnreachable() {
        if (unreachableSince < 0) {
            unreachableSince = now();
        }
        status = Status.UNREACHABLE;
    }

    private long now() {
        return traveler.level().getGameTime();
    }

    public Status getStatus() {
        return status;
    }

    private static final class Threat {
        private final LivingEntity target;
        private long selfUntil;
        private long ownerHurtUntil;
        private long ownerAttackUntil;
        private boolean discovered;

        private Threat(LivingEntity target) {
            this.target = target;
        }

        private long expiresAt() {
            return Math.max(selfUntil, Math.max(ownerHurtUntil, ownerAttackUntil));
        }
    }
}
