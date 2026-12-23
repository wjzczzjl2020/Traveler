package com.traveler.entity;

import com.traveler.TravelerMod;
import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.AbstractSkeleton;
import net.minecraft.world.entity.monster.Bogged;
import net.minecraft.world.entity.monster.Drowned;
import net.minecraft.world.entity.monster.Husk;
import net.minecraft.world.entity.monster.Phantom;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Stray;
import net.minecraft.world.entity.monster.WitherSkeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.entity.monster.ZombifiedPiglin;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.Unbreakable;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTravelToDimensionEvent;
import net.neoforged.neoforge.event.entity.living.LivingConversionEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid = TravelerMod.MOD_ID)
public final class TravelerServants {
    private static final Map<Entity, Deployment> ACTIVE = new WeakHashMap<>();
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Item[][] EQUIPMENT = {
        {Items.AIR, Items.AIR, Items.AIR, Items.AIR},
        {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS},
        {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS},
        {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS}
    };

    private static final class Deployment {
        final WeakReference<TravelerEntity> owner;
        final int slot;
        final float baseHealth;
        int tier = -1;
        boolean commander;
        double cooldown;
        int repath;

        Deployment(TravelerEntity owner, int slot, float baseHealth) {
            this.owner = new WeakReference<>(owner);
            this.slot = slot;
            this.baseHealth = baseHealth;
        }
    }

    private static final String MODEL = "traveler:servant_model";

    public static void bindModel(Mob mob, net.minecraft.resources.ResourceLocation source) {
        mob.getPersistentData().putString(MODEL, source.toString());
        mob.refreshDimensions();
    }

    @SubscribeEvent
    public static void size(net.neoforged.neoforge.event.entity.EntityEvent.Size event) {
        if (!(event.getEntity() instanceof Mob mob) || !mob.getPersistentData().contains(MODEL)) return;
        var id = net.minecraft.resources.ResourceLocation.tryParse(mob.getPersistentData().getString(MODEL));
        if (id != null) net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(id)
                .ifPresent(type -> event.setNewSize(type.getDimensions()));
    }

    @SubscribeEvent
    public static void track(net.neoforged.neoforge.event.entity.player.PlayerEvent.StartTracking event) {
        if (!(event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player)
                || !(event.getTarget() instanceof Mob mob) || !mob.getPersistentData().contains(MODEL)) return;
        var id = net.minecraft.resources.ResourceLocation.parse(mob.getPersistentData().getString(MODEL));
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new com.traveler.TravelerNetwork.ServantModel(mob.getId(), mob.getUUID(), id));
    }

    private TravelerServants() {}

    public static boolean isServant(Entity entity) {
        return entity instanceof Mob && !entity.level().isClientSide && ACTIVE.containsKey(entity);
    }

    public static TravelerEntity caster(Entity entity) {
        if (!(entity instanceof Mob) || entity.level().isClientSide) return null;
        Deployment state = ACTIVE.get(entity);
        return state == null ? null : state.owner.get();
    }

    public static int slot(Entity entity) {
        Deployment state = isServant(entity) ? ACTIVE.get(entity) : null;
        return state == null ? -1 : state.slot;
    }

    private static int tier(int level) {
        if (level >= NecromancerAbility.IMMORTAL_LEGION.unlockLevel()) return 3;
        return level >= NecromancerAbility.UNDEAD_ELITE.unlockLevel() ? 2
                : level >= NecromancerAbility.BONE_ARMOR.unlockLevel() ? 1 : 0;
    }

    private static float attackMultiplier(Deployment state) {
        return (state.tier == 3 ? 1.35F : state.tier == 2 ? 1.20F : 1.0F) + (state.commander ? 0.3F : 0);
    }

    private static float resolveBaseHealth(String template, float baseHealth) {
        if (Float.isFinite(baseHealth) && baseHealth > 0) return baseHealth;
        return "minecraft:bogged".equals(template) ? 16 : 20;
    }

    public static float maximum(String template, float baseHealth, int level, boolean commander) {
        return maximum(resolveBaseHealth(template, baseHealth), level, commander);
    }

    private static float maximum(float baseHealth, int level, boolean commander) {
        float scaled = baseHealth * (1.0F + 0.2F * tier(level) + (commander ? 0.5F : 0));
        return (float) Attributes.MAX_HEALTH.value().sanitizeValue(scaled);
    }

    public static Mob spawn(TravelerEntity owner, int slot, String template, String source, float baseHealth, Component name, float ratio,
                            Vec3 feet, boolean commander) {
        if (!(owner.level() instanceof ServerLevel level) || !owner.isAlive() || !owner.isRecruited()
                || !owner.mana().isCaster() || slot < 0 || slot >= 5 || !(ratio > 0 && ratio <= 1)
                || !owner.getMovement().isWithinCombatBoundary(feet)) return null;
        Mob mob = create(level, template);
        if (mob == null) return null;
        if (!template.equals(source)) bindModel(mob, net.minecraft.resources.ResourceLocation.parse(source));
        mob.moveTo(feet.x, feet.y, feet.z, owner.getYRot(), 0);
        AABB box = mob.getBoundingBox();
        if (!safe(level, owner, mob, feet) || !level.noCollision(mob, box)
                || !level.getEntities(mob, box, e -> e.isAlive() && !e.isSpectator()
                && (e instanceof LivingEntity || e.canBeCollidedWith())).isEmpty()) return null;
        mob.setPersistenceRequired();
        mob.setCanPickUpLoot(false);
        mob.goalSelector.removeAllGoals(goal -> true);
        mob.targetSelector.removeAllGoals(goal -> true);
        if (mob instanceof Phantom) {
            mob.setNoAi(true);
            mob.setNoGravity(true);
        }
        if (mob.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE) != null) {
            mob.getAttribute(Attributes.SPAWN_REINFORCEMENTS_CHANCE).setBaseValue(0);
        }
        if (name != null) mob.setCustomName(name);
        Deployment state = new Deployment(owner, slot, resolveBaseHealth(template, baseHealth));
        state.commander = commander;
        equip(mob, state, owner.getProgression().getLevel(), ratio);
        boolean replacing = owner.legion().deployedAt(slot) != null;
        if (!replacing) ACTIVE.put(mob, state);
        if (!level.addFreshEntity(mob)) {
            ACTIVE.remove(mob);
            return null;
        }
        if (replacing) ACTIVE.put(mob, state);
        return mob;
    }

    // Keep vanilla spawn packets and models, but never persist a second copy alongside the legion.
    private static Mob create(ServerLevel level, String template) {
        return switch (template) {
            case "minecraft:zombie" -> new Zombie(EntityType.ZOMBIE, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
            };
            case "minecraft:husk" -> new Husk(EntityType.HUSK, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
            };
            case "minecraft:drowned" -> new Drowned(EntityType.DROWNED, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
            };
            case "minecraft:zombified_piglin" -> new ZombifiedPiglin(EntityType.ZOMBIFIED_PIGLIN, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
                @Override protected void customServerAiStep() {}
            };
            case "minecraft:skeleton" -> new Skeleton(EntityType.SKELETON, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
                @Override public void reassessWeaponGoal() {}
            };
            case "minecraft:stray" -> new Stray(EntityType.STRAY, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
                @Override public void reassessWeaponGoal() {}
            };
            case "minecraft:bogged" -> new Bogged(EntityType.BOGGED, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
                @Override public void reassessWeaponGoal() {}
                @Override public boolean readyForShearing() { return false; }
            };
            case "minecraft:wither_skeleton" -> new WitherSkeleton(EntityType.WITHER_SKELETON, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
                @Override public void reassessWeaponGoal() {}
            };
            case "minecraft:phantom" -> new Phantom(EntityType.PHANTOM, level) {
                @Override public boolean shouldBeSaved() { return false; }
                @Override protected boolean isSunBurnTick() { return false; }
                @Override protected boolean canRide(Entity vehicle) { return false; }
                @Override public boolean canTakeItem(ItemStack stack) { return false; }
                @Override protected boolean shouldDespawnInPeaceful() { return false; }
                @Override protected boolean shouldDropLoot() { return false; }
                @Override public boolean shouldDropExperience() { return false; }
            };
            default -> null;
        };
    }

    private static boolean ranged(Mob mob) {
        return mob instanceof AbstractSkeleton && !(mob instanceof WitherSkeleton);
    }

    static void rank(Mob mob, int level, boolean commander) {
        Deployment state = ACTIVE.get(mob);
        if (state == null || !mob.isAlive()) return;
        state.commander = commander;
        equip(mob, state, level, mob.getHealth() / mob.getMaxHealth());
    }

    private static void equip(Mob mob, Deployment state, int level, float ratio) {
        state.tier = tier(level);
        mob.getAttribute(Attributes.KNOCKBACK_RESISTANCE).setBaseValue(state.commander ? 0.2 : 0);
        mob.getAttribute(Attributes.MAX_HEALTH).setBaseValue(maximum(state.baseHealth, level, state.commander));
        mob.setHealth(mob.getMaxHealth() * ratio);
        if (mob instanceof Phantom || mob.getPersistentData().contains(MODEL)) {
            for (EquipmentSlot slot : ARMOR) setGear(mob, slot, Items.AIR);
            mob.getAttribute(Attributes.ARMOR).setBaseValue(switch (state.tier) {
                case 3 -> 20;
                case 2 -> 15;
                case 1 -> 7;
                default -> 0;
            });
            mob.getAttribute(Attributes.ARMOR_TOUGHNESS).setBaseValue(state.tier == 3 ? 8 : 0);
            if (mob instanceof Phantom) return;
        } else {
            for (int i = 0; i < ARMOR.length; i++) setGear(mob, ARMOR[i], EQUIPMENT[state.tier][i]);
        }
        Item weapon = ranged(mob) ? Items.BOW : state.tier == 3 ? Items.DIAMOND_SWORD : state.tier == 2 ? Items.IRON_SWORD
                : state.tier == 1 || mob instanceof WitherSkeleton ? Items.STONE_SWORD
                : mob instanceof ZombifiedPiglin ? Items.GOLDEN_SWORD : Items.AIR;
        setGear(mob, EquipmentSlot.MAINHAND, weapon);
    }

    private static void setGear(Mob mob, EquipmentSlot slot, Item item) {
        ItemStack stack = item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item);
        if (!stack.isEmpty()) stack.set(DataComponents.UNBREAKABLE, new Unbreakable(false));
        mob.setItemSlot(slot, stack);
        mob.setDropChance(slot, 0);
    }

    private static boolean active(TravelerEntity owner, Mob mob) {
        return owner != null && owner.isAlive() && owner.isRecruited() && owner.level() == mob.level()
                && owner.mana().isCaster() && owner.legion().owns(mob) && !TravelerRoster.isStaleDeployment(owner);
    }

    private static boolean canHit(TravelerEntity owner, Mob mob, LivingEntity target) {
        return target != null && !isServant(target) && active(owner, mob) && mob.isAlive()
                && owner.getMovement().isWithinCombatBoundary(mob) && owner.getCombat().canAffectWithSkill(target);
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
        Deployment state = ACTIVE.get(mob);
        if (state == null || !mob.isAlive()) return;
        TravelerEntity owner = state.owner.get();
        if (!active(owner, mob) || !owner.getMovement().isWithinCombatBoundary(mob)) {
            mob.discard();
            return;
        }
        int rank = owner.getProgression().getLevel();
        if (tier(rank) != state.tier) equip(mob, state, rank, mob.getHealth() / mob.getMaxHealth());
        boolean boosted = owner.legion().strengthened();
        if (state.cooldown > 0) state.cooldown = Math.max(0, state.cooldown - (boosted ? 1.3 : 1));
        mob.getNavigation().setSpeedModifier(groundSpeed(owner, mob));
        if (state.repath > 0) state.repath--;
        if (TravelerStun.isStunned(mob) || owner.isNoAi() || owner.isSleeping()) {
            mob.getNavigation().stop();
            mob.setAggressive(false);
            return;
        }
        LivingEntity target = owner.getTarget();
        if (!canHit(owner, mob, target)) target = null;
        else target = owner.legion().preferredTarget(mob, target);
        mob.setAggressive(target != null);
        LivingEntity focus = target == null ? owner : target;
        mob.getLookControl().setLookAt(focus, 35, 30);
        boolean visible = target != null && loaded(level, mob.blockPosition(), target.blockPosition())
                && mob.hasLineOfSight(target);
        boolean inReach = visible && (ranged(mob) ? mob.distanceToSqr(target) <= 256
                : mob instanceof Phantom ? mob.distanceToSqr(target.getBoundingBox().getCenter()) < 3
                : mob.isWithinMeleeAttackRange(target));
        if (inReach && state.cooldown == 0) {
            mob.swing(InteractionHand.MAIN_HAND);
            if (ranged(mob)) shoot(level, mob, target, state);
            else melee(mob, target, state);
        }
        if (mob instanceof Phantom) {
            Vec3 aim = target == null || state.cooldown > 8 || !visible
                    ? focus.position().add(0, 3, 0) : focus.getBoundingBox().getCenter();
            steer(level, owner, mob, aim, target != null && state.cooldown <= 8 ? 0.55 : 0.30);
        } else if (inReach || target == null && mob.distanceToSqr(owner) < 9) {
            mob.getNavigation().stop();
        } else if (mob instanceof Drowned && (mob.isInWater() || focus.isInWater())
                && loaded(level, mob.blockPosition(), focus.blockPosition()) && mob.hasLineOfSight(focus)) {
            mob.getNavigation().stop();
            steer(level, owner, mob, focus.position(), 0.23);
        } else {
            pursue(level, owner, mob, focus, state);
        }
    }

    private static double groundSpeed(TravelerEntity owner, Mob mob) {
        return (mob instanceof ZombifiedPiglin ? 1.35 : 1.12) * (owner.legion().strengthened() ? 1.2 : 1);
    }

    private static void steer(ServerLevel level, TravelerEntity owner, Mob mob, Vec3 aim, double speed) {
        if (owner.legion().strengthened()) speed *= 1.2;
        Vec3 delta = aim.subtract(mob.position());
        Vec3 step = delta.lengthSqr() < speed * speed ? delta : delta.normalize().scale(speed);
        if (!safe(level, owner, mob, mob.position().add(step)) || !level.noCollision(mob, mob.getBoundingBox().move(step))) {
            step = Vec3.ZERO;
        }
        mob.setDeltaMovement(step);
        mob.setYRot((float) Math.toDegrees(Math.atan2(-delta.x, delta.z)));
        mob.setYBodyRot(mob.getYRot());
        mob.setXRot((float) -Math.toDegrees(Math.atan2(delta.y, delta.horizontalDistance())));
        mob.hasImpulse = true;
    }

    private static void pursue(ServerLevel level, TravelerEntity owner, Mob mob, LivingEntity focus, Deployment state) {
        Path path = mob.getNavigation().getPath();
        if (path != null && !path.isDone() && !validPath(level, owner, mob, path)) mob.getNavigation().stop();
        if (state.repath > 0) return;
        state.repath = 10 + state.slot;
        int radius = (int) Math.ceil(mob.getAttributeValue(Attributes.FOLLOW_RANGE)) + 9;
        BlockPos start = mob.blockPosition();
        if (!loaded(level, start.offset(-radius, 0, -radius), start.offset(radius, 0, radius))) return;
        Path next = mob.getNavigation().createPath(focus.blockPosition(), 1);
        if (next != null && validPath(level, owner, mob, next)) {
            mob.getNavigation().moveTo(next, groundSpeed(owner, mob));
        }
    }

    private static boolean validPath(ServerLevel level, TravelerEntity owner, Mob mob, Path path) {
        int previousY = mob.getBlockY();
        for (int i = path.getNextNodeIndex(); i < path.getNodeCount(); i++) {
            BlockPos pos = path.getNodePos(i);
            if (Math.abs(previousY - pos.getY()) > 1 || !safe(level, owner, mob, Vec3.atBottomCenterOf(pos))) return false;
            previousY = pos.getY();
        }
        return true;
    }

    static boolean loaded(ServerLevel level, BlockPos a, BlockPos b) {
        for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= Math.max(a.getX(), b.getX()) >> 4; x++) {
            for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= Math.max(a.getZ(), b.getZ()) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) return false;
            }
        }
        return true;
    }

    private static boolean safe(ServerLevel level, TravelerEntity owner, Mob mob, Vec3 feet) {
        BlockPos pos = BlockPos.containing(feet);
        AABB box = mob.getBoundingBox().move(feet.subtract(mob.position()));
        BlockPos min = BlockPos.containing(box.minX, box.minY, box.minZ);
        BlockPos max = BlockPos.containing(Math.nextDown(box.maxX), Math.nextDown(box.maxY), Math.nextDown(box.maxZ));
        var border = level.getWorldBorder();
        if (!loaded(level, min, max) || !level.isPositionEntityTicking(pos)
                || box.minX < border.getMinX() || box.maxX > border.getMaxX()
                || box.minZ < border.getMinZ() || box.maxZ > border.getMaxZ()
                || !owner.getMovement().isWithinCombatBoundary(feet) || level.isOutsideBuildHeight(max)
                || level.isOutsideBuildHeight(min.below())) return false;
        for (BlockPos test : BlockPos.betweenClosed(min.below(), max)) {
            var block = level.getBlockState(test);
            if (block.is(BlockTags.PORTALS) || block.is(BlockTags.FIRE) || block.is(Blocks.CACTUS)
                    || block.is(Blocks.CAMPFIRE) || block.is(Blocks.SOUL_CAMPFIRE) || block.is(Blocks.MAGMA_BLOCK)
                    || block.is(Blocks.POWDER_SNOW) || block.is(Blocks.POINTED_DRIPSTONE)
                    || block.is(Blocks.SWEET_BERRY_BUSH) || block.is(Blocks.WITHER_ROSE)
                    || !block.getFluidState().isEmpty() && !(mob instanceof Drowned && block.getFluidState().is(FluidTags.WATER))) return false;
        }
        return mob instanceof Phantom || mob instanceof Drowned && level.getFluidState(pos).is(FluidTags.WATER)
                || level.getBlockState(pos.below()).entityCanStandOn(level, pos.below(), mob);
    }

    private static void melee(Mob mob, LivingEntity target, Deployment state) {
        state.cooldown = mob instanceof ZombifiedPiglin ? 15 : mob instanceof Phantom ? 36 : 20;
        float damage = mob instanceof WitherSkeleton ? 6 : mob instanceof Phantom ? 5 : mob instanceof ZombifiedPiglin ? 4 : 3;
        if (target.hurt(mob.damageSources().mobAttack(mob), damage * attackMultiplier(state)) && target.isAlive()) {
            if (mob instanceof Husk) target.addEffect(new MobEffectInstance(MobEffects.HUNGER, 140), mob);
            if (mob instanceof WitherSkeleton) target.addEffect(new MobEffectInstance(MobEffects.WITHER, 100), mob);
        }
    }

    private static void shoot(ServerLevel level, Mob mob, LivingEntity target, Deployment state) {
        state.cooldown = 32;
        ServantArrow arrow = new ServantArrow(level, mob);
        Vec3 aim = target.getBoundingBox().getCenter().subtract(arrow.position());
        arrow.shoot(aim.x, aim.y + aim.horizontalDistance() * 0.12, aim.z, 1.6F, 1);
        arrow.setBaseDamage(2.0 * attackMultiplier(state));
        if (mob instanceof Stray) arrow.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100));
        if (mob instanceof Bogged) arrow.addEffect(new MobEffectInstance(MobEffects.POISON, 80));
        if (level.addFreshEntity(arrow)) mob.playSound(SoundEvents.SKELETON_SHOOT, 1, 1);
    }

    private static final class ServantArrow extends Arrow {
        private final Mob shooter;

        ServantArrow(ServerLevel level, Mob shooter) {
            super(level, shooter, new ItemStack(Items.ARROW), shooter.getMainHandItem());
            this.shooter = shooter;
            pickup = AbstractArrow.Pickup.DISALLOWED;
        }

        @Override public boolean shouldBeSaved() { return false; }

        @Override public void tick() {
            TravelerEntity owner = caster(shooter);
            Vec3 next = position().add(getDeltaMovement());
            if (!shooter.isAlive() || !active(owner, shooter) || tickCount >= 40
                    || !level().hasChunkAt(BlockPos.containing(next)) || !owner.getMovement().isWithinCombatBoundary(next)) {
                discard();
                return;
            }
            super.tick();
        }

        @Override protected boolean canHitEntity(Entity target) {
            return super.canHitEntity(target) && (!(target instanceof LivingEntity living)
                    || caster(shooter).getCombat().isAllowedTarget(living));
        }

        @Override protected void onHitEntity(EntityHitResult hit) {
            if (hit.getEntity() instanceof LivingEntity victim && canHit(caster(shooter), shooter, victim)) super.onHitEntity(hit);
            discard();
        }

        @Override protected void onHitBlock(BlockHitResult hit) { discard(); }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void damage(LivingIncomingDamageEvent event) {
        Entity source = event.getSource().getEntity();
        LivingEntity victim = event.getEntity();
        if (source instanceof Mob mob && isServant(mob)) {
            TravelerEntity owner = caster(mob);
            if (!canHit(owner, mob, victim)) event.setCanceled(true);
            else {
                float bonus = owner.getProgression().getLevel() >= NecromancerAbility.CARRION_BAIT.unlockLevel()
                        && TravelerPlague.isDecayed(victim) ? 0.15F : 0.0F;
                if (TravelerBonePrison.vulnerable(owner, victim)) bonus += 0.25F;
                if (owner.legion().strengthened()) event.setAmount(event.getAmount() * 1.4F);
                if (bonus > 0) event.setAmount(event.getAmount() * (1.0F + bonus));
            }
        }
        if (isServant(victim)) {
            TravelerEntity owner = caster(victim);
            if (source instanceof LivingEntity attacker && (owner == null || isServant(attacker)
                    || !owner.getCombat().isAllowedTarget(attacker))) event.setCanceled(true);
            else if (owner != null && owner.legion().strengthened()) event.setAmount(event.getAmount() * 0.8F);
        }
    }

    @SubscribeEvent public static void conversion(LivingConversionEvent.Pre event) {
        if (isServant(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent public static void travel(EntityTravelToDimensionEvent event) {
        if (isServant(event.getEntity()) || event.getEntity() instanceof ServantArrow) event.setCanceled(true);
    }

    @SubscribeEvent public static void drops(LivingDropsEvent event) {
        if (isServant(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent public static void experience(LivingExperienceDropEvent event) {
        if (isServant(event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent public static void interact(PlayerInteractEvent.EntityInteract event) {
        if (isServant(event.getTarget())) event.setCanceled(true);
    }
}
