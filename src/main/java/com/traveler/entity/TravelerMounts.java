package com.traveler.entity;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import com.traveler.worksite.TravelerWorksites;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.animal.camel.Camel;
import net.minecraft.world.entity.animal.horse.AbstractHorse;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerMounts extends SavedData {
    public enum State {
        STORED, ACTIVE, DEAD
    }

    public enum BindResult {
        BOUND, UNSUPPORTED, NOT_TAMED, NOT_OWNER, NO_SADDLE, OCCUPIED, ALREADY_BOUND, UNAVAILABLE
    }

    private static final Factory<TravelerMounts> FACTORY = new Factory<>(TravelerMounts::new, TravelerMounts::load);
    private static final String CHARACTER_KEY = "traveler:mount_character";
    private static final String DEPLOYMENT_KEY = "traveler:mount_deployment";
    private static final int REVIVAL_TICKS = 30 * 60 * 20;
    private final Map<UUID, Mount> byCharacter = new HashMap<>();
    private final Map<UUID, Mount> byMount = new HashMap<>();
    private final Map<UUID, UUID> released = new HashMap<>();
    private final Map<UUID, AbstractHorse> active = new HashMap<>();
    private final Map<UUID, Entity> spawning = new HashMap<>();
    private CompoundTag savedData = new CompoundTag();

    private static final class Mount {
        private final UUID character;
        private final UUID companion;
        private final UUID owner;
        private final UUID uuid;
        private CompoundTag snapshot;
        private State state = State.STORED;
        private UUID deployment = UUID.randomUUID();
        private GlobalPos position;
        private long reviveAt;
        private int nextAttemptTick;
        private boolean camelControlled;
        private String name;

        private Mount(UUID character, UUID companion, UUID owner, UUID uuid, CompoundTag snapshot,
                GlobalPos position, String name) {
            this.character = character;
            this.companion = companion;
            this.owner = owner;
            this.uuid = uuid;
            this.snapshot = snapshot;
            this.position = position;
            this.name = name;
        }
    }

    public static TravelerMounts get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_mounts");
    }

    public static boolean isSupported(Entity entity) {
        return entity instanceof AbstractHorse && (entity.getType() == EntityType.HORSE || entity.getType() == EntityType.CAMEL
                || entity.getType() == EntityType.DONKEY || entity.getType() == EntityType.MULE);
    }

    /** 仅远程/魔法职业（游侠、死灵法师）可以骑乘坐骑作战，其余职业进入战斗时下马。 */
    public static boolean canFightMounted(TravelerEntity traveler) {
        return traveler.getCombat().usesRangedCombat();
    }

    @Nullable
    private Mount binding(TravelerEntity traveler) {
        Mount mount = traveler.getCharacterId().map(byCharacter::get).orElse(null);
        return mount != null && mount.companion.equals(traveler.getUUID())
                && traveler.ownerId().filter(mount.owner::equals).isPresent() ? mount : null;
    }

    public static boolean isRiding(TravelerEntity traveler) {
        if (!(traveler.getVehicle() instanceof AbstractHorse horse) || !isSupported(horse)
                || horse.getFirstPassenger() != traveler || !horse.isTamed() || !horse.isSaddled()
                || horse.getControllingPassenger() != traveler) {
            return false;
        }
        if (traveler.level().isClientSide) {
            return traveler.getMountState() == 2;
        }
        if (!(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        Mount mount = get(level).binding(traveler);
        return mount != null && mount.state == State.ACTIVE && mount.uuid.equals(horse.getUUID())
                && accepts(mount, horse);
    }

    private static boolean accepts(Mount mount, Entity entity) {
        CompoundTag data = entity.getPersistentData();
        return data.hasUUID(CHARACTER_KEY) && mount.character.equals(data.getUUID(CHARACTER_KEY))
                && data.hasUUID(DEPLOYMENT_KEY) && mount.deployment.equals(data.getUUID(DEPLOYMENT_KEY));
    }

    public static BindResult bind(ServerPlayer player, TravelerEntity traveler, Entity entity) {
        if (!isSupported(entity)) {
            return BindResult.UNSUPPORTED;
        }
        AbstractHorse horse = (AbstractHorse) entity;
        if (!traveler.canManage(player) || !horse.isAlive() || horse.isRemoved() || horse.level() != player.level()
                || !player.canInteractWithEntity(horse, 1.0) || horse.isBaby() || horse.isNoAi()
                || TravelerRoster.isStaleDeployment(traveler)) {
            return BindResult.UNAVAILABLE;
        }
        if (!horse.isTamed()) {
            return BindResult.NOT_TAMED;
        }
        if (!player.getUUID().equals(horse.getOwnerUUID())) {
            return BindResult.NOT_OWNER;
        }
        if (!horse.isSaddled()) {
            return BindResult.NO_SADDLE;
        }
        if (horse.isVehicle() || horse.isPassenger() || horse.isLeashed()) {
            return BindResult.OCCUPIED;
        }
        TravelerMounts data = get(player.serverLevel());
        if (data.binding(traveler) != null || data.byMount.containsKey(horse.getUUID())) {
            return BindResult.ALREADY_BOUND;
        }
        Mount mount = new Mount(traveler.getCharacterId().orElseThrow(), traveler.getUUID(), player.getUUID(),
                horse.getUUID(), snapshot(horse), GlobalPos.of(horse.level().dimension(), horse.blockPosition()),
                horse.getDisplayName().getString());
        data.byCharacter.put(mount.character, mount);
        data.byMount.put(mount.uuid, mount);
        horse.discard();
        data.setDirty();
        synchronize(traveler, mount);
        TravelerRoster.recordAlive(traveler);
        return BindResult.BOUND;
    }

    public static boolean unbind(ServerPlayer player, TravelerEntity traveler) {
        if (!traveler.canManage(player) || TravelerRoster.isStaleDeployment(traveler)) {
            return false;
        }
        TravelerMounts data = get(player.serverLevel());
        Mount mount = data.binding(traveler);
        if (mount == null || mount.state == State.DEAD || !store(traveler)) {
            return false;
        }
        AbstractHorse horse = data.create(mount, player.serverLevel(), false);
        if (horse == null || !placeNear(horse, traveler, false) || !data.add(mount, horse)) {
            return false;
        }
        horse.getPersistentData().remove(CHARACTER_KEY);
        horse.getPersistentData().remove(DEPLOYMENT_KEY);
        UUID release = UUID.randomUUID();
        horse.getPersistentData().putUUID("traveler:mount_release", release);
        data.released.put(mount.uuid, release);
        data.active.remove(mount.uuid);
        data.byMount.remove(mount.uuid);
        data.byCharacter.remove(mount.character);
        data.setDirty();
        traveler.setMountInfo(Component.empty(), 0, 0);
        TravelerRoster.recordAlive(traveler);
        return true;
    }

    /**
     * Drops the stored mount binding for a companion that is being dismissed. Unlike
     * {@link #unbind(ServerPlayer, TravelerEntity)} this releases nothing into the world; the
     * stored horse snapshot is simply discarded with the roster entry.
     */
    public static void forget(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return;
        }
        TravelerMounts data = get(level);
        Mount mount = data.binding(traveler);
        if (mount == null) {
            return;
        }
        data.active.remove(mount.uuid);
        data.byMount.remove(mount.uuid);
        data.byCharacter.remove(mount.character);
        data.released.remove(mount.uuid);
        data.setDirty();
        traveler.setMountInfo(Component.empty(), 0, 0);
    }

    public static void serverTick(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isRecruited()) {
            return;
        }
        TravelerMounts data = get(level);
        Mount mount = data.binding(traveler);
        if (mount == null) {
            traveler.setMountInfo(Component.empty(), 0, 0);
            return;
        }
        data.reviveWhenReady(level, mount);
        boolean wanted = wantsMount(traveler);
        if (!wanted && mount.state == State.ACTIVE) {
            store(traveler);
        } else if (wanted && !traveler.isSkillCasting() && mount.state != State.DEAD) {
            int tick = level.getServer().getTickCount();
            if (tick >= mount.nextAttemptTick) {
                mount.nextAttemptTick = tick + 20;
                AbstractHorse horse = data.find(level, mount);
                if (mount.state == State.ACTIVE && horse == null && data.canRecover(level, mount)) {
                    mount.state = State.STORED;
                    mount.deployment = UUID.randomUUID();
                    data.setDirty();
                }
                if (horse != null && mount.state == State.ACTIVE && horse.isAlive()) {
                    if (horse.level() == level && horse.distanceToSqr(traveler) <= 16.0
                            && (horse.getPassengers().isEmpty() || horse.getFirstPassenger() == traveler)) {
                        if (!traveler.isPassenger() && horse.isSaddled() && horse.isTamed()
                                && traveler.startRiding(horse)) {
                            horse.positionRider(traveler);
                        }
                    } else if (store(traveler)) {
                        horse = null;
                    }
                }
                if (mount.state == State.STORED && !traveler.isPassenger()) {
                    horse = data.create(mount, level, true);
                    if (horse != null && placeNear(horse, traveler, true) && data.add(mount, horse)) {
                        if (!traveler.startRiding(horse)) {
                            store(traveler);
                        } else {
                            horse.positionRider(traveler);
                        }
                    }
                }
            }
        }
        synchronize(traveler, mount);
    }

    private static boolean wantsMount(TravelerEntity traveler) {
        if (!traveler.isAlive() || traveler.isRemoved() || traveler.isNoAi() || traveler.isSleeping()
                || traveler.isLeashed() || traveler.isVehicle()
                || traveler.isPassenger() && !isRiding(traveler)) {
            return false;
        }
        ServerLevel level = (ServerLevel) traveler.level();
        ServerPlayer owner = traveler.ownerId().map(level.getServer().getPlayerList()::getPlayer).orElse(null);
        if (owner == null || owner.level() != level || !owner.isAlive() || owner.isSpectator()
                || owner.isRemoved() || owner.isSleeping()) {
            return false;
        }
        if (traveler.getTarget() != null && !canFightMounted(traveler)) {
            return false;
        }
        return switch (traveler.getMovement().getMode()) {
            case FOLLOW -> owner.getVehicle() instanceof LivingEntity;
            case PATROL -> Math.floorMod(level.getDayTime(), 24000L) < 12000L || traveler.getTarget() != null;
            default -> false;
        };
    }

    static boolean teleportRiding(TravelerEntity traveler, BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level) || !isRiding(traveler)) {
            return false;
        }
        AbstractHorse horse = (AbstractHorse) traveler.getVehicle();
        Vec3 destination = Vec3.atBottomCenterOf(pos);
        if (!horse.isAlive() || horse.isNoAi() || horse.isLeashed() || horse.isPassenger()
                || horse.getPassengers().size() != 1 || !level.isPositionEntityTicking(pos)
                || !isSafePosition(level, horse, traveler, destination, true)) {
            return false;
        }
        Vec3 previousPosition = horse.position();
        Vec3 previousRiderPosition = traveler.position();
        horse.teleportTo(destination.x, destination.y, destination.z);
        if (horse.isRemoved() || traveler.isRemoved() || level.getEntity(horse.getUUID()) != horse
                || level.getEntity(traveler.getUUID()) != traveler || traveler.getVehicle() != horse) {
            horse.teleportTo(previousPosition.x, previousPosition.y, previousPosition.z);
            traveler.moveTo(previousRiderPosition, traveler.getYRot(), traveler.getXRot());
            return false;
        }
        horse.stopInPlace();
        horse.setDeltaMovement(Vec3.ZERO);
        horse.fallDistance = 0.0F;
        horse.setPortalCooldown();
        traveler.getMovement().completeFollowTeleport();
        level.getChunkSource().removeEntity(traveler);
        level.getChunkSource().removeEntity(horse);
        level.getChunkSource().addEntity(horse);
        level.getChunkSource().addEntity(traveler);
        level.getChunkSource().broadcast(horse,
                new net.minecraft.network.protocol.game.ClientboundSetPassengersPacket(horse));
        TravelerMounts data = get(level);
        data.capture(data.binding(traveler), horse);
        TravelerRoster.recordAlive(traveler);
        return true;
    }

    public static boolean store(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        TravelerMounts data = get(level);
        Mount mount = data.binding(traveler);
        return mount == null || data.store(level, mount, traveler);
    }

    public static boolean storeUnloaded(ServerLevel level, UUID owner, UUID character, UUID companion) {
        TravelerMounts data = get(level);
        Mount mount = data.byCharacter.get(character);
        return mount == null || mount.owner.equals(owner) && mount.companion.equals(companion)
                && data.store(level, mount, null);
    }

    private boolean store(ServerLevel level, Mount mount, @Nullable TravelerEntity traveler) {
        if (mount.state != State.ACTIVE) {
            return true;
        }
        AbstractHorse horse = find(level, mount);
        if (horse == null) {
            if (!canRecover(level, mount)) {
                return false;
            }
        } else {
            if (!horse.isAlive() || horse.isLeashed()
                    || horse.getPassengers().stream().anyMatch(passenger -> passenger != traveler)) {
                return false;
            }
            if (traveler != null && traveler.getVehicle() == horse) {
                traveler.getNavigation().stop();
                traveler.stopRiding();
                if (traveler.getVehicle() == horse) {
                    return false;
                }
            }
            capture(mount, horse);
        }
        mount.state = State.STORED;
        mount.deployment = UUID.randomUUID();
        active.remove(mount.uuid);
        setDirty();
        if (horse != null) {
            horse.discard();
        }
        return true;
    }

    @Nullable
    private AbstractHorse find(ServerLevel level, Mount mount) {
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            Entity entity = candidate.getEntity(mount.uuid);
            if (entity instanceof AbstractHorse horse && !horse.isRemoved() && accepts(mount, horse)) {
                active.put(mount.uuid, horse);
                return horse;
            }
        }
        AbstractHorse cached = active.get(mount.uuid);
        return cached != null && !cached.isRemoved() && accepts(mount, cached) ? cached : null;
    }

    private boolean canRecover(ServerLevel level, Mount mount) {
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.getEntity(mount.uuid) != null) {
                return false;
            }
        }
        ServerLevel source = level.getServer().getLevel(mount.position.dimension());
        BlockPos pos = mount.position.pos();
        return source != null && source.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null;
    }

    @Nullable
    private AbstractHorse create(Mount mount, ServerLevel level, boolean controlled) {
        CompoundTag tag = mount.snapshot.copy();
        tag.remove("Passengers");
        tag.remove("leash");
        tag.remove("Leash");
        tag.putUUID("UUID", mount.uuid);
        Entity entity = EntityType.loadEntityRecursive(tag, level, loaded -> loaded);
        if (!(entity instanceof AbstractHorse horse) || !isSupported(horse) || !horse.isTamed()
                || !mount.owner.equals(horse.getOwnerUUID()) || controlled && !horse.isSaddled()) {
            return null;
        }
        horse.setHealth(Math.max(1.0F, horse.getHealth()));
        horse.deathTime = 0;
        horse.hurtTime = 0;
        horse.fallDistance = 0.0F;
        horse.setDeltaMovement(Vec3.ZERO);
        horse.setPersistenceRequired();
        horse.setPortalCooldown();
        horse.getPersistentData().putUUID(CHARACTER_KEY, mount.character);
        horse.getPersistentData().putUUID(DEPLOYMENT_KEY, mount.deployment);
        if (horse instanceof Camel camel) {
            camel.standUpInstantly();
        }
        return horse;
    }

    private boolean add(Mount mount, AbstractHorse horse) {
        ServerLevel level = (ServerLevel) horse.level();
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.getEntity(mount.uuid) != null) {
                return false;
            }
        }
        State previous = mount.state;
        mount.state = State.ACTIVE;
        spawning.put(mount.uuid, horse);
        try {
            if (!level.addFreshEntity(horse) || horse.isRemoved() || level.getEntity(mount.uuid) != horse) {
                if (!horse.isRemoved() && level.getEntity(mount.uuid) == horse) {
                    horse.discard();
                }
                mount.state = previous;
                return false;
            }
            active.put(mount.uuid, horse);
            capture(mount, horse);
            return true;
        } finally {
            spawning.remove(mount.uuid);
        }
    }

    private static boolean placeNear(AbstractHorse horse, TravelerEntity traveler, boolean rider) {
        for (int radius = 1; radius <= 4; radius++) {
            for (int dy : new int[] {0, 1, -1, 2, -2}) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        Vec3 position = Vec3.atBottomCenterOf(traveler.blockPosition().offset(dx, dy, dz));
                        horse.moveTo(position, traveler.getYRot(), 0.0F);
                        if (((ServerLevel) horse.level()).isPositionEntityTicking(BlockPos.containing(position))
                                && isSafePosition(horse, traveler, position, rider)) {
                            return true;
                        }
                    }
                }
            }
        }
        return false;
    }

    public static boolean hasRidingSpace(TravelerEntity traveler, BlockPos pos) {
        if (!isRiding(traveler)) {
            return true;
        }
        AbstractHorse horse = (AbstractHorse) traveler.getVehicle();
        ServerLevel level = (ServerLevel) horse.level();
        Vec3 position = Vec3.atBottomCenterOf(pos);
        Vec3 offset = position.subtract(horse.position());
        Vec3 feet = horse.getPassengerRidingPosition(traveler).subtract(traveler.getVehicleAttachmentPoint(horse)).add(offset);
        AABB box = horse.getBoundingBox().move(offset)
                .minmax(traveler.getDimensions(traveler.getPose()).makeBoundingBox(feet));
        if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && !TravelerWorksites.containsBox(traveler, box)) {
            return false;
        }
        if (level.isOutsideBuildHeight(BlockPos.containing(box.maxX, box.maxY, box.maxZ))
                || !level.getWorldBorder().isWithinBounds(box)) {
            return false;
        }
        for (int x = net.minecraft.util.Mth.floor(box.minX) >> 4; x <= net.minecraft.util.Mth.floor(box.maxX) >> 4; x++) {
            for (int z = net.minecraft.util.Mth.floor(box.minZ) >> 4; z <= net.minecraft.util.Mth.floor(box.maxZ) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return !level.getBlockCollisions(horse, box).iterator().hasNext() && !level.containsAnyLiquid(box);
    }

    public static boolean isSafePosition(AbstractHorse horse, TravelerEntity traveler, Vec3 position, boolean rider) {
        return isSafePosition((ServerLevel) horse.level(), horse, traveler, position, rider);
    }

    public static boolean isSafePosition(ServerLevel level, AbstractHorse horse, TravelerEntity traveler, Vec3 position, boolean rider) {
        AABB box = horse.getBoundingBox().move(position.subtract(horse.position()));
        if (rider) {
            Vec3 feet = horse.getPassengerRidingPosition(traveler).subtract(traveler.getVehicleAttachmentPoint(horse))
                    .add(position.subtract(horse.position()));
            box = box.minmax(traveler.getDimensions(traveler.getPose()).makeBoundingBox(feet));
        }
        if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && !TravelerWorksites.containsBox(traveler, box)) {
            return false;
        }
        BlockPos min = BlockPos.containing(box.minX - 1, box.minY - 1, box.minZ - 1);
        BlockPos max = BlockPos.containing(box.maxX + 1, box.maxY + 1, box.maxZ + 1);
        if (level.isOutsideBuildHeight(min) || level.isOutsideBuildHeight(max)
                || !level.getWorldBorder().isWithinBounds(box)) {
            return false;
        }
        for (int x = min.getX() >> 4; x <= max.getX() >> 4; x++) {
            for (int z = min.getZ() >> 4; z <= max.getZ() >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        BlockPos floor = BlockPos.containing(position).below();
        if (!level.getBlockState(floor).entityCanStandOn(level, floor, horse) || !level.noCollision(horse, box)
                || level.containsAnyLiquid(box)
                || !level.getEntities(horse, box, entity -> entity != traveler && entity.isAlive()
                        && !entity.isSpectator() && (entity instanceof LivingEntity || entity.canBeCollidedWith())).isEmpty()) {
            return false;
        }
        for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
            var state = level.getBlockState(pos);
            if (!state.getFluidState().isEmpty() || state.is(net.minecraft.tags.BlockTags.FIRE)
                    || state.is(net.minecraft.tags.BlockTags.PORTALS) || state.is(Blocks.MAGMA_BLOCK)
                    || state.is(Blocks.CAMPFIRE) || state.is(Blocks.SOUL_CAMPFIRE) || state.is(Blocks.CACTUS)
                    || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.SWEET_BERRY_BUSH)
                    || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POINTED_DRIPSTONE)) {
                return false;
            }
        }
        return true;
    }

    public static boolean isDead(ServerLevel level, UUID owner, UUID character, UUID companion) {
        Mount mount = get(level).byCharacter.get(character);
        return mount != null && mount.state == State.DEAD && mount.owner.equals(owner) && mount.companion.equals(companion);
    }

    public static boolean reviveFromGui(ServerPlayer player, UUID character) {
        if (!player.isAlive() || player.isSpectator() || TravelerRoster.entry(player, character) == null) {
            return false;
        }
        TravelerMounts data = get(player.serverLevel());
        Mount mount = data.byCharacter.get(character);
        if (mount == null || !mount.owner.equals(player.getUUID())) {
            return false;
        }
        data.reviveWhenReady(player.serverLevel(), mount);
        if (mount.state != State.DEAD) {
            return false;
        }
        ItemStack apple = ItemStack.EMPTY;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = player.getInventory().getItem(slot);
            if (candidate.is(Items.GOLDEN_APPLE)) {
                apple = candidate;
                break;
            }
        }
        if (apple.isEmpty()) {
            player.displayClientMessage(Component.translatable("message.traveler.mount.require_apple"), true);
            return false;
        }
        data.revive(player.serverLevel(), mount);
        apple.shrink(1);
        player.getInventory().setChanged();
        TravelerEntity traveler = TravelerRoster.findLoaded(player, character);
        if (traveler != null) {
            synchronize(traveler, mount);
        }
        player.displayClientMessage(Component.translatable("message.traveler.mount.revived", name(mount)), true);
        return true;
    }

    private void reviveWhenReady(ServerLevel level, Mount mount) {
        if (mount.state == State.DEAD && level.getServer().overworld().getGameTime() >= mount.reviveAt) {
            revive(level, mount);
        }
    }

    private void revive(ServerLevel level, Mount mount) {
        AbstractHorse corpse = find(level, mount);
        if (corpse != null && !corpse.isAlive()) {
            corpse.discard();
        }
        Entity restored = EntityType.loadEntityRecursive(mount.snapshot.copy(), level, entity -> entity);
        if (restored instanceof AbstractHorse horse) {
            horse.setHealth(horse.getMaxHealth());
            horse.clearFire();
            horse.removeAllEffects();
            horse.setAbsorptionAmount(0.0F);
            mount.snapshot = snapshot(horse);
        }
        mount.state = State.STORED;
        mount.deployment = UUID.randomUUID();
        mount.reviveAt = 0;
        mount.nextAttemptTick = 0;
        active.remove(mount.uuid);
        setDirty();
    }

    @Nullable
    public static Component description(ServerLevel level, UUID owner, UUID character, UUID companion) {
        TravelerMounts data = get(level);
        Mount mount = data.byCharacter.get(character);
        if (mount == null || !mount.owner.equals(owner) || !mount.companion.equals(companion)) {
            return null;
        }
        int seconds = (int) Math.max(0, (mount.reviveAt - level.getServer().overworld().getGameTime() + 19) / 20);
        Component mountName = name(mount);
        return switch (mount.state) {
            case DEAD -> Component.translatable("gui.traveler.mount.dead", mountName, seconds / 60, seconds % 60);
            case ACTIVE -> {
                AbstractHorse horse = data.find(level, mount);
                boolean riding = horse != null && horse.getFirstPassenger() instanceof TravelerEntity traveler
                        && isRiding(traveler);
                yield Component.translatable(riding ? "gui.traveler.mount.riding" : "gui.traveler.mount.summoned", mountName);
            }
            case STORED -> Component.translatable("gui.traveler.mount.stored", mountName);
        };
    }

    private static Component name(Mount mount) {
        if (mount.snapshot.contains("CustomName", Tag.TAG_STRING)) {
            return Component.literal(mount.name);
        }
        String id = mount.snapshot.getString("id");
        String path = id.contains(":") ? id.substring(id.indexOf(':') + 1) : id;
        return Component.translatable("entity.minecraft." + path);
    }

    private static void synchronize(TravelerEntity traveler, Mount mount) {
        long now = ((ServerLevel) traveler.level()).getServer().overworld().getGameTime();
        int seconds = (int) Math.max(0, (mount.reviveAt - now + 19) / 20);
        traveler.setMountInfo(name(mount), mount.state == State.DEAD ? 3
                : isRiding(traveler) ? 2 : mount.state == State.ACTIVE ? 4 : 1, seconds);
    }

    public static CompoundTag mirror(TravelerEntity traveler) {
        CompoundTag tag = new CompoundTag();
        if (traveler.level() instanceof ServerLevel level) {
            Mount mount = get(level).binding(traveler);
            if (mount != null) {
                tag.putUUID("UUID", mount.uuid);
                tag.putString("State", mount.state.name());
            }
        }
        return tag;
    }

    private static CompoundTag snapshot(AbstractHorse horse) {
        CompoundTag tag = horse.saveWithoutId(new CompoundTag());
        tag.putString("id", BuiltInRegistries.ENTITY_TYPE.getKey(horse.getType()).toString());
        for (String key : List.of("Passengers", "leash", "Leash", "Motion", "FallDistance", "HurtTime", "DeathTime", "PortalCooldown")) {
            tag.remove(key);
        }
        return tag;
    }

    private void capture(Mount mount, AbstractHorse horse) {
        mount.snapshot = snapshot(horse);
        mount.name = horse.getDisplayName().getString();
        mount.position = GlobalPos.of(horse.level().dimension(), horse.blockPosition());
        setDirty();
    }

    public static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isSupported(event.getEntity())) {
            return;
        }
        AbstractHorse horse = (AbstractHorse) event.getEntity();
        TravelerMounts data = get(level);
        Mount mount = data.byMount.get(horse.getUUID());
        if (data.spawning.get(horse.getUUID()) == horse) {
            return;
        }
        if (mount != null) {
            if (mount.state != State.ACTIVE || !accepts(mount, horse)) {
                event.setCanceled(true);
                return;
            }
            data.active.put(mount.uuid, horse);
        } else if (horse.getPersistentData().hasUUID(CHARACTER_KEY)
                || data.released.containsKey(horse.getUUID())
                        && (!horse.getPersistentData().hasUUID("traveler:mount_release")
                                || !data.released.get(horse.getUUID()).equals(horse.getPersistentData().getUUID("traveler:mount_release")))) {
            event.setCanceled(true);
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !isSupported(event.getEntity())) {
            return;
        }
        AbstractHorse horse = (AbstractHorse) event.getEntity();
        TravelerMounts data = get(level);
        Mount mount = data.byMount.get(horse.getUUID());
        if (mount != null && mount.state == State.ACTIVE && accepts(mount, horse) && horse.getHealth() > 0.0F) {
            data.capture(mount, horse);
        }
    }

    @SuppressWarnings("unchecked")
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof AbstractHorse horse) || !(horse.level() instanceof ServerLevel level)) {
            return;
        }
        Mount mount = get(level).byMount.get(horse.getUUID());
        if (mount == null || mount.state != State.ACTIVE || !accepts(mount, horse)) {
            return;
        }
        boolean controlled = horse.getFirstPassenger() instanceof TravelerEntity traveler && isRiding(traveler)
                && horse.getControllingPassenger() == traveler;
        if (controlled) {
            horse.setEating(false);
            horse.setStanding(false);
            var path = horse.getNavigation().getPath();
            if (path != null && !path.isDone() && horse.getFirstPassenger() instanceof TravelerEntity rider
                    && !hasRidingSpace(rider, path.getNextNodePos())) {
                horse.getNavigation().stop();
            }
            for (var goal : horse.goalSelector.getAvailableGoals()) {
                if (goal.isRunning() && goal.getFlags().stream().anyMatch(flag -> flag == Goal.Flag.MOVE
                        || flag == Goal.Flag.LOOK || flag == Goal.Flag.JUMP)) {
                    goal.stop();
                }
            }
            horse.goalSelector.setControlFlag(Goal.Flag.MOVE, false);
            horse.goalSelector.setControlFlag(Goal.Flag.LOOK, false);
            horse.goalSelector.setControlFlag(Goal.Flag.JUMP, false);
        }
        if (horse instanceof Camel camel) {
            if (controlled) {
                net.minecraft.world.entity.ai.Brain<Camel> brain = (net.minecraft.world.entity.ai.Brain<Camel>) camel.getBrain();
                if (!mount.camelControlled) {
                    brain.stopAll(level, camel);
                }
                // CamelAi restores activities after each tick; suppress them before the next brain tick.
                brain.getActiveActivities().clear();
                if (camel.isCamelSitting()) {
                    camel.standUpInstantly();
                }
            }
            mount.camelControlled = controlled;
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof AbstractHorse horse) || !(horse.level() instanceof ServerLevel level)
                || !isSupported(horse) || !horse.isAlive()) {
            return;
        }
        if (horse instanceof Camel && horse.getOwnerUUID() == null && horse.getFirstPassenger() instanceof ServerPlayer player) {
            horse.tameWithName(player);
        }
        TravelerMounts data = get(level);
        Mount mount = data.byMount.get(horse.getUUID());
        if (mount != null && mount.state == State.ACTIVE && accepts(mount, horse) && horse.tickCount % 20 == 0) {
            data.capture(mount, horse);
            if (horse.getPassengers().isEmpty()) {
                data.store(level, mount, null);
            }
        }
    }

    public static void onMount(EntityMountEvent event) {
        if (!event.isMounting() || !(event.getEntityBeingMounted().level() instanceof ServerLevel level)) {
            return;
        }
        Mount mount = get(level).byMount.get(event.getEntityBeingMounted().getUUID());
        if (mount != null && (!(event.getEntityMounting() instanceof TravelerEntity traveler)
                || get(level).binding(traveler) != mount || mount.state != State.ACTIVE
                || !mount.companion.equals(traveler.getUUID()) || !accepts(mount, event.getEntityBeingMounted()))) {
            event.setCanceled(true);
        }
    }

    public static void onInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide || !isSupported(event.getTarget())) {
            return;
        }
        if (get((ServerLevel) event.getLevel()).byMount.containsKey(event.getTarget().getUUID())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
        }
    }

    public static void onDeath(LivingDeathEvent event) {
        if (event.isCanceled() || !(event.getEntity() instanceof AbstractHorse horse)
                || !(horse.level() instanceof ServerLevel level)) {
            return;
        }
        TravelerMounts data = get(level);
        Mount mount = data.byMount.get(horse.getUUID());
        if (mount == null || mount.state != State.ACTIVE || !accepts(mount, horse)) {
            return;
        }
        data.capture(mount, horse);
        mount.state = State.DEAD;
        mount.reviveAt = level.getServer().overworld().getGameTime() + REVIVAL_TICKS;
        data.setDirty();
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(mount.owner);
        if (owner != null) {
            owner.displayClientMessage(Component.translatable("message.traveler.mount.died", name(mount)), false);
        }
    }

    public static void onDrops(LivingDropsEvent event) {
        if (isManagedDeath(event.getEntity())) {
            event.getDrops().clear();
        }
    }

    public static void onExperience(LivingExperienceDropEvent event) {
        if (isManagedDeath(event.getEntity())) {
            event.setDroppedExperience(0);
        }
    }

    private static boolean isManagedDeath(LivingEntity entity) {
        if (!(entity.level() instanceof ServerLevel level)) {
            return false;
        }
        Mount mount = get(level).byMount.get(entity.getUUID());
        return mount != null && mount.state == State.DEAD && accepts(mount, entity);
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 20 == 0) {
            ServerLevel level = event.getServer().overworld();
            TravelerMounts data = get(level);
            for (Mount mount : data.byCharacter.values()) {
                data.reviveWhenReady(level, mount);
            }
        }
    }

    private static TravelerMounts load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerMounts data = new TravelerMounts();
        data.savedData = tag.copy();
        ListTag rows = tag.getList("Mounts", Tag.TAG_COMPOUND);
        for (int index = 0; index < rows.size(); index++) {
            CompoundTag row = rows.getCompound(index);
            GlobalPos pos = TravelerRevival.readPosition(row.getCompound("Position"));
            CompoundTag snapshot = row.getCompound("Snapshot");
            if (pos == null || !row.hasUUID("Character") || !row.hasUUID("Companion") || !row.hasUUID("Owner")
                    || !row.hasUUID("UUID") || !row.hasUUID("Deployment") || snapshot.isEmpty()
                    || !List.of("minecraft:horse", "minecraft:camel", "minecraft:donkey", "minecraft:mule")
                            .contains(snapshot.getString("id"))) {
                continue;
            }
            Mount mount = new Mount(row.getUUID("Character"), row.getUUID("Companion"), row.getUUID("Owner"),
                    row.getUUID("UUID"), snapshot.copy(), pos, row.getString("Name"));
            try {
                mount.state = State.valueOf(row.getString("State"));
            } catch (IllegalArgumentException exception) {
                continue;
            }
            mount.deployment = row.getUUID("Deployment");
            mount.reviveAt = row.getLong("ReviveAt");
            if (!data.byCharacter.containsKey(mount.character) && !data.byMount.containsKey(mount.uuid)) {
                data.byCharacter.put(mount.character, mount);
                data.byMount.put(mount.uuid, mount);
            }
        }
        ListTag releases = tag.getList("Released", Tag.TAG_COMPOUND);
        for (int index = 0; index < releases.size(); index++) {
            CompoundTag row = releases.getCompound(index);
            if (row.hasUUID("UUID") && row.hasUUID("Release")) {
                data.released.put(row.getUUID("UUID"), row.getUUID("Release"));
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.merge(savedData.copy());
        tag.putInt("DataVersion", Math.max(1, tag.getInt("DataVersion")));
        ListTag rows = new ListTag();
        for (Mount mount : byCharacter.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Character", mount.character);
            row.putUUID("Companion", mount.companion);
            row.putUUID("Owner", mount.owner);
            row.putUUID("UUID", mount.uuid);
            row.putUUID("Deployment", mount.deployment);
            row.putString("Name", mount.name);
            row.putString("State", mount.state.name());
            row.putLong("ReviveAt", mount.reviveAt);
            row.put("Position", TravelerBedBindings.writeBed(mount.position));
            row.put("Snapshot", mount.snapshot.copy());
            rows.add(row);
        }
        tag.put("Mounts", rows);
        ListTag releases = new ListTag();
        released.forEach((uuid, release) -> {
            CompoundTag row = new CompoundTag();
            row.putUUID("UUID", uuid);
            row.putUUID("Release", release);
            releases.add(row);
        });
        tag.put("Released", releases);
        return tag;
    }
}
