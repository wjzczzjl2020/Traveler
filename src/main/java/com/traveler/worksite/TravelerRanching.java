package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork;
import com.traveler.worksite.TravelerWorksiteSettings.AnimalRule;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.Sheep;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.ThrownEgg;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;
import net.neoforged.neoforge.event.EventHooks;

public final class TravelerRanching {
    private static final int ANIMAL_LIMIT = 256;
    private static final int DROP_LIMIT = 128;
    private static final String DROP_OWNER = "TravelerRanchDropOwner";
    private static final int LEASE_TIMEOUT = 200;
    private static final String EGG_SITE = "TravelerRanchEggSite";
    private static final String EGG_EXPIRES = "TravelerRanchEggExpires";

    public enum Kind { BREED, CULL, PICKUP, SHEAR, HATCH }

    private record Key(ResourceLocation dimension, UUID entity) { }

    private record GateKey(ResourceLocation dimension, BlockPos pos) { }

    private static final class Cursor {
        private int animal;
        private int drop;
    }

    private static final class Ranch {
        private final UUID site;
        private final ResourceLocation dimension;
        private final TravelerWorksiteSettings settings;
        private final Map<UUID, Cursor> cursors = new HashMap<>();
        private List<Animal> animals = List.of();
        private List<ItemEntity> drops = List.of();
        private long scanned = Long.MIN_VALUE;
        private boolean overflow;

        private Ranch(TravelerWorksites.View view) {
            site = view.id();
            dimension = view.dimension();
            settings = view.settings();
        }
    }

    private static final class Lease {
        private final UUID site;
        private final UUID character;
        private final UUID worker;
        private final ResourceLocation dimension;
        private final Kind kind;
        private final UUID first;
        @Nullable private final UUID second;
        @Nullable private final TravelerWorksiteSettings.Animal animal;
        private int heartbeat;
        private boolean firstFed;
        private boolean cullStarted;
        private int outsideSince = -1;

        private Lease(TravelerEntity traveler, Kind kind, Entity first, @Nullable Animal second) {
            site = TravelerWorksites.siteId(traveler);
            character = traveler.getCharacterId().orElseThrow();
            worker = traveler.getUUID();
            dimension = traveler.level().dimension().location();
            this.kind = kind;
            this.first = first.getUUID();
            this.second = second == null ? null : second.getUUID();
            animal = first instanceof Animal livestock ? species(livestock) : null;
            heartbeat = ((ServerLevel) traveler.level()).getServer().getTickCount();
        }

        private UUID target() {
            return firstFed && second != null ? second : first;
        }
    }

    private final TravelerWorksites sites;
    private final Map<UUID, Ranch> ranches = new LinkedHashMap<>();
    private final ArrayDeque<UUID> scans = new ArrayDeque<>();
    private final Map<UUID, Lease> leases = new LinkedHashMap<>();
    private final Map<Key, Lease> occupied = new HashMap<>();
    private final LinkedHashMap<UUID, TravelerEntity> claims = new LinkedHashMap<>();
    private final ArrayDeque<UUID> leaseReviews = new ArrayDeque<>();
    private final Map<UUID, LinkedHashMap<Key, Integer>> blockedTargets = new HashMap<>();
    private final Map<UUID, ThrownEgg> flyingEggs = new HashMap<>();
    private final Map<GateKey, TravelerEntity> openedGates = new HashMap<>();
    @Nullable private Lease damaging;
    @Nullable private UUID shearingOwner;

    TravelerRanching(TravelerWorksites sites) {
        this.sites = sites;
    }

    public static void registerEvents(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(EventPriority.LOWEST, TravelerRanching::onDrops);
        bus.addListener(TravelerRanching::onEggJoin);
        bus.addListener(TravelerRanching::onEggTick);
        bus.addListener(EventPriority.LOWEST, TravelerRanching::onEggImpact);
    }

    private static void onEggJoin(EntityJoinLevelEvent event) {
        if (event.getLevel() instanceof ServerLevel level && !event.loadedFromDisk()
                && event.getEntity() instanceof ItemEntity drop) {
            UUID owner = TravelerWorksites.get(level).ranching().shearingOwner;
            if (owner != null && (drop.getTarget() == null || drop.getTarget().equals(owner))) {
                drop.getPersistentData().putUUID(DROP_OWNER, owner);
                drop.setTarget(owner);
            }
        }
        if (!event.getLevel().isClientSide() && event.loadedFromDisk()
                && event.getEntity() instanceof ThrownEgg egg && egg.getPersistentData().hasUUID(EGG_SITE)) {
            event.setCanceled(true);
        }
    }

    @Nullable
    private static TravelerWorksites.View eggView(ServerLevel level, ThrownEgg egg) {
        var tag = egg.getPersistentData();
        if (!tag.hasUUID(EGG_SITE)) return null;
        var view = TravelerWorksites.viewById(level, tag.getUUID(EGG_SITE));
        return view != null && view.settings().eggHatching()
                && view.profession().equals(Profession.RANCHER.id()) && view.error().isEmpty()
                && view.workingMembers() > 0 && view.dimension().equals(level.dimension().location())
                && view.settings().ranchMin() != null && view.settings().ranchMax() != null
                && view.settings().animals().stream().anyMatch(rule -> rule.animal() == TravelerWorksiteSettings.Animal.CHICKEN
                        && rule.enabled()) ? view : null;
    }

    private static boolean eggSpace(ServerLevel level, TravelerWorksites.View view, AABB box) {
        if (!inside(bounds(view.settings()), box) || !ticking(level, box)) return false;
        for (int x = net.minecraft.util.Mth.floor(box.minX) >> 4;
                x <= net.minecraft.util.Mth.floor(Math.nextDown(box.maxX)) >> 4; x++) {
            for (int z = net.minecraft.util.Mth.floor(box.minZ) >> 4;
                    z <= net.minecraft.util.Mth.floor(Math.nextDown(box.maxZ)) >> 4; z++) {
                if (!view.chunks().contains(net.minecraft.world.level.ChunkPos.asLong(x, z))) return false;
            }
        }
        return true;
    }

    private static void onEggTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ThrownEgg egg) || !(egg.level() instanceof ServerLevel level)
                || !egg.getPersistentData().hasUUID(EGG_SITE)) return;
        var view = eggView(level, egg);
        AABB movement = egg.getBoundingBox().minmax(egg.getBoundingBox().move(egg.getDeltaMovement()));
        boolean allowed = view != null && !egg.isRemoved()
                && level.getGameTime() < egg.getPersistentData().getLong(EGG_EXPIRES)
                && eggSpace(level, view, egg.getBoundingBox()) && ticking(level, movement);
        if (allowed) {
            Vec3 destination = egg.position().add(egg.getDeltaMovement());
            var hit = level.clip(new net.minecraft.world.level.ClipContext(egg.position(), destination,
                    net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, egg));
            Vec3 end = hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK ? hit.getLocation() : destination;
            movement = egg.getBoundingBox().minmax(egg.getBoundingBox().move(end.subtract(egg.position())));
            allowed = eggSpace(level, view, movement);
        }
        if (!allowed) {
            event.setCanceled(true);
            egg.discard();
        }
    }

    private static void onEggImpact(ProjectileImpactEvent event) {
        if (!(event.getProjectile() instanceof ThrownEgg egg) || !(egg.level() instanceof ServerLevel level)
                || !egg.getPersistentData().hasUUID(EGG_SITE)) return;
        event.setCanceled(true);
        TravelerRanching data = TravelerWorksites.get(level).ranching();
        data.flyingEggs.remove(egg.getUUID());
        var view = eggView(level, egg);
        if (!egg.isRemoved() && level.getGameTime() < egg.getPersistentData().getLong(EGG_EXPIRES)
                && view != null && eggSpace(level, view, egg.getBoundingBox()) && level.random.nextInt(8) == 0) {
            int hatchlings = level.random.nextInt(32) == 0 ? 4 : 1;
            Ranch ranch = data.ranch(view);
            scan(level, ranch);
            AnimalRule rule = rule(ranch, TravelerWorksiteSettings.Animal.CHICKEN);
            boolean belowTarget = rule != null && data.expected(ranch, rule.animal(), null) < rule.target();
            for (int i = 0; belowTarget && i < hatchlings; i++) {
                var chick = EntityType.CHICKEN.create(level);
                if (chick == null) break;
                chick.setAge(-24000);
                chick.moveTo(egg.getX(), egg.getY(), egg.getZ(), egg.getYRot(), 0.0F);
                if (!chick.fudgePositionAfterSizeChange(EntityDimensions.fixed(0.0F, 0.0F))) break;
                if (!eggSpace(level, view, chick.getBoundingBox()) || !level.noCollision(chick, chick.getBoundingBox())
                        || level.containsAnyLiquid(chick.getBoundingBox()) || !data.canHatchAt(level, chick, egg)) break;
                if (!level.addFreshEntity(chick)) break;
            }
        }
        level.broadcastEntityEvent(egg, (byte)3);
        egg.discard();
    }

    private static void onDrops(LivingDropsEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel level)) return;
        TravelerRanching data = TravelerWorksites.get(level).ranching();
        Lease lease = data.damaging;
        if (lease == null || !lease.dimension.equals(level.dimension().location())
                || !lease.first.equals(event.getEntity().getUUID())
                || !(event.getSource().getEntity() instanceof TravelerEntity traveler)
                || !lease.worker.equals(traveler.getUUID())) return;
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) return;
        for (ItemEntity drop : event.getDrops()) {
            if (drop.getTarget() != null && !owner.equals(drop.getTarget())) continue;
            drop.getPersistentData().putUUID(DROP_OWNER, owner);
            drop.setTarget(owner);
        }
    }

    public void openedGate(TravelerEntity traveler, BlockPos pos) {
        openedGates.put(new GateKey(traveler.level().dimension().location(), pos.immutable()), traveler);
    }

    public boolean ownsGate(TravelerEntity traveler, BlockPos pos) {
        return openedGates.get(new GateKey(traveler.level().dimension().location(), pos)) == traveler;
    }

    public void releaseGate(TravelerEntity traveler, BlockPos pos) {
        openedGates.remove(new GateKey(traveler.level().dimension().location(), pos), traveler);
    }

    public void gateChanged(ServerLevel level, BlockPos pos) {
        openedGates.remove(new GateKey(level.dimension().location(), pos));
    }

    public List<net.minecraft.world.phys.shapes.VoxelShape> gateCollisions(ServerLevel level, @Nullable Entity entity, AABB box) {
        if (openedGates.isEmpty()) return List.of();
        List<net.minecraft.world.phys.shapes.VoxelShape> shapes = new ArrayList<>();
        var iterator = openedGates.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next();
            GateKey key = entry.getKey();
            if (!key.dimension.equals(level.dimension().location())
                    || !box.intersects(new AABB(key.pos).expandTowards(0.0, 0.5, 0.0))) continue;
            // Do not freeze an animal that was already standing in the open gateway.
            if (entity != null && entity.getBoundingBox().intersects(new AABB(key.pos).inflate(0.05))) continue;
            TravelerEntity traveler = entry.getValue();
            if (traveler.level() != level
                    || !(traveler.getNavigation() instanceof com.traveler.entity.TravelerWorkNavigation navigation)
                    || !navigation.guardsGate(key.pos)) {
                iterator.remove();
                continue;
            }
            var shape = level.getBlockState(key.pos).setValue(net.minecraft.world.level.block.FenceGateBlock.OPEN, false)
                    .getCollisionShape(level, key.pos).move(key.pos.getX(), key.pos.getY(), key.pos.getZ());
            if (box.intersects(shape.bounds())) shapes.add(shape);
        }
        return shapes;
    }

    public void configure(UUID site) {
        removeSite(site);
    }

    public void removeSite(UUID site) {
        ranches.remove(site);
        scans.remove(site);
        claims.values().removeIf(traveler -> site.equals(TravelerWorksites.siteId(traveler)));
        for (Lease lease : List.copyOf(leases.values())) {
            if (lease.site.equals(site)) releaseCharacter(lease.character);
        }
    }

    private Ranch ranch(TravelerWorksites.View view) {
        Ranch ranch = ranches.get(view.id());
        if (ranch == null || !ranch.settings.equals(view.settings()) || !ranch.dimension.equals(view.dimension())) {
            removeSite(view.id());
            ranch = new Ranch(view);
            ranches.put(view.id(), ranch);
            scans.addLast(view.id());
        }
        return ranch;
    }

    public int tick(MinecraftServer server, int budget) {
        flyingEggs.values().removeIf(egg -> {
            if (!egg.isRemoved() && egg.level().getGameTime() >= egg.getPersistentData().getLong(EGG_EXPIRES)) {
                egg.discard();
            }
            return egg.isRemoved();
        });
        if (server.getTickCount() % 40 == 0) {
            openedGates.entrySet().removeIf(entry -> {
                TravelerEntity traveler = entry.getValue();
                return !(traveler.getNavigation() instanceof com.traveler.entity.TravelerWorkNavigation navigation)
                        || !entry.getKey().dimension.equals(traveler.level().dimension().location())
                        || !navigation.guardsGate(entry.getKey().pos);
            });
            blockedTargets.values().forEach(blocked -> blocked.entrySet().removeIf(entry -> entry.getValue() <= server.getTickCount()));
            blockedTargets.values().removeIf(Map::isEmpty);
        }
        int spent = 0;
        if (budget > 0 && !scans.isEmpty()) {
            UUID site = scans.removeFirst();
            Ranch ranch = ranches.get(site);
            if (ranch != null) {
                scans.addLast(site);
                ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                        net.minecraft.core.registries.Registries.DIMENSION, ranch.dimension));
                var view = level == null ? null : TravelerWorksites.viewById(level, site);
                if (view == null || !view.settings().equals(ranch.settings)) {
                    removeSite(site);
                } else {
                    ranch.cursors.keySet().removeIf(worker -> !(level.getEntity(worker) instanceof TravelerEntity traveler)
                            || !site.equals(TravelerWorksites.siteId(traveler)));
                    if (view.workingMembers() > 0 && view.error().isEmpty()
                            && (ranch.scanned == Long.MIN_VALUE || server.getTickCount() - ranch.scanned >= 40)) {
                        scan(level, ranch);
                    } else if (view.workingMembers() == 0 || !view.error().isEmpty()) {
                        ranch.scanned = Long.MIN_VALUE;
                        ranch.animals = List.of();
                        ranch.drops = List.of();
                    }
                }
            }
            spent++;
        }
        return spent;
    }

    int reviewBudget() {
        return Math.min(8, leaseReviews.size());
    }

    void review(MinecraftServer server, int budget) {
        for (int i = 0, count = Math.min(budget, leaseReviews.size()); i < count; i++) {
            UUID character = leaseReviews.removeFirst();
            Lease lease = leases.get(character);
            if (lease == null) continue;
            ServerLevel level = server.getLevel(net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION, lease.dimension));
            if (level == null || server.getTickCount() - lease.heartbeat >= LEASE_TIMEOUT
                    || !(level.getEntity(lease.worker) instanceof TravelerEntity traveler) || !owns(traveler)) {
                releaseCharacter(character);
            } else {
                leaseReviews.addLast(character);
            }
        }
    }

    private static AABB bounds(TravelerWorksiteSettings settings) {
        BlockPos a = settings.ranchMin();
        BlockPos b = settings.ranchMax();
        return new AABB(Math.min(a.getX(), b.getX()), Math.min(a.getY(), b.getY()), Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1.0, Math.max(a.getY(), b.getY()) + 1.0,
                Math.max(a.getZ(), b.getZ()) + 1.0);
    }

    private static boolean inside(AABB outer, AABB inner) {
        return inner.minX >= outer.minX && inner.minY >= outer.minY && inner.minZ >= outer.minZ
                && inner.maxX <= outer.maxX && inner.maxY <= outer.maxY && inner.maxZ <= outer.maxZ;
    }

    private static boolean inside(AABB outer, Vec3 point) {
        return point.x >= outer.minX && point.x <= outer.maxX
                && point.y >= outer.minY && point.y <= outer.maxY
                && point.z >= outer.minZ && point.z <= outer.maxZ;
    }

    private static boolean ticking(ServerLevel level, AABB box) {
        if (!level.getWorldBorder().isWithinBounds(box) || box.minY < level.getMinBuildHeight()
                || box.maxY > level.getMaxBuildHeight()) return false;
        for (int x = net.minecraft.util.Mth.floor(box.minX) >> 4;
                x <= net.minecraft.util.Mth.floor(Math.nextDown(box.maxX)) >> 4; x++) {
            for (int z = net.minecraft.util.Mth.floor(box.minZ) >> 4;
                    z <= net.minecraft.util.Mth.floor(Math.nextDown(box.maxZ)) >> 4; z++) {
                BlockPos pos = new BlockPos(x << 4, net.minecraft.util.Mth.floor(box.minY), z << 4);
                if (level.getChunkSource().getChunkNow(x, z) == null || !level.isPositionEntityTicking(pos)) return false;
            }
        }
        return true;
    }

    private static void scan(ServerLevel level, Ranch ranch) {
        AABB area = bounds(ranch.settings);
        List<Animal> animals = new ArrayList<>();
        level.getEntities(EntityTypeTest.forClass(Animal.class), area, entity -> true, animals, ANIMAL_LIMIT + 1);
        ranch.overflow = animals.size() > ANIMAL_LIMIT;
        ranch.animals = animals.stream().filter(entity -> entity.isAlive() && !entity.isRemoved()
                && species(entity) != null && inside(area, entity.getBoundingBox())).toList();
        List<ItemEntity> drops = new ArrayList<>();
        var sites = TravelerWorksites.get(level);
        level.getEntities(EntityTypeTest.forClass(ItemEntity.class), area, drop -> drop.isAlive() && !drop.isRemoved()
                && !drop.hasPickUpDelay() && !drop.getItem().isEmpty()
                && (drop.getPersistentData().hasUUID(DROP_OWNER) || drop.getItem().is(Items.EGG))
                && (!drop.getItem().is(Items.EGG) || ranch.settings.eggCollection()
                        && rule(ranch, TravelerWorksiteSettings.Animal.CHICKEN) != null)
                && inside(area, drop.getBoundingBox()) && ticking(level, drop.getBoundingBox())
                && sites.ranchDropRecipient(ranch.site, drop.getPersistentData().hasUUID(DROP_OWNER)
                        ? drop.getPersistentData().getUUID(DROP_OWNER) : null, drop.getTarget()), drops, DROP_LIMIT);
        ranch.drops = List.copyOf(drops);
        ranch.scanned = level.getServer().getTickCount();
    }

    @Nullable
    private static TravelerWorksiteSettings.Animal species(Animal animal) {
        if (animal.getType() == EntityType.PIG) return TravelerWorksiteSettings.Animal.PIG;
        if (animal.getType() == EntityType.COW) return TravelerWorksiteSettings.Animal.COW;
        if (animal.getType() == EntityType.SHEEP) return TravelerWorksiteSettings.Animal.SHEEP;
        if (animal.getType() == EntityType.CHICKEN) return TravelerWorksiteSettings.Animal.CHICKEN;
        return null;
    }

    private static boolean protectedAnimal(Animal animal) {
        return animal.isBaby() || animal.hasCustomName() || animal.isLeashed() || animal.isPassenger()
                || animal.isVehicle() || animal.isNoAi() || animal.isInvulnerable()
                || animal instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null;
    }

    private static boolean breedable(Animal animal) {
        return !protectedAnimal(animal) && animal.getAge() == 0 && animal.canFallInLove();
    }

    @Nullable
    private static AnimalRule rule(Ranch ranch, @Nullable TravelerWorksiteSettings.Animal animal) {
        return ranch.settings.animals().stream().filter(value -> value.animal() == animal && value.enabled())
                .findFirst().orElse(null);
    }

    public boolean has(TravelerEntity traveler) {
        return traveler.getCharacterId().map(leases::containsKey).orElse(false);
    }

    @Nullable
    private Lease lease(TravelerEntity traveler) {
        return traveler.getCharacterId().map(leases::get).orElse(null);
    }

    public boolean owns(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return lease != null && traveler.isAlive() && !traveler.isRemoved()
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && traveler.getProgression().getProfession() == Profession.RANCHER
                && TravelerWorksites.canWork(traveler) && lease.site.equals(TravelerWorksites.siteId(traveler))
                && lease.worker.equals(traveler.getUUID()) && lease.dimension.equals(traveler.level().dimension().location())
                && occupied.get(new Key(lease.dimension, lease.first)) == lease
                && (lease.second == null || occupied.get(new Key(lease.dimension, lease.second)) == lease);
    }

    public void heartbeat(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        if (lease != null && owns(traveler)) lease.heartbeat = ((ServerLevel) traveler.level()).getServer().getTickCount();
        else release(traveler);
    }

    public void release(TravelerEntity traveler) {
        traveler.getCharacterId().ifPresent(character -> claims.computeIfPresent(character,
                (id, waiting) -> waiting == traveler ? null : waiting));
        Lease lease = lease(traveler);
        if (lease != null && lease.worker.equals(traveler.getUUID())) releaseCharacter(lease.character);
    }

    public void releaseCharacter(UUID character) {
        claims.remove(character);
        Lease lease = leases.remove(character);
        if (lease == null) return;
        occupied.remove(new Key(lease.dimension, lease.first), lease);
        if (lease.second != null) occupied.remove(new Key(lease.dimension, lease.second), lease);
        leaseReviews.remove(character);
    }

    public void defer(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        if (lease == null) return;
        var blocked = blockedTargets.computeIfAbsent(lease.character, id -> new LinkedHashMap<>());
        int now = ((ServerLevel) traveler.level()).getServer().getTickCount();
        blocked.entrySet().removeIf(entry -> entry.getValue() <= now);
        if (blocked.size() >= 16) blocked.remove(blocked.keySet().iterator().next());
        blocked.put(new Key(lease.dimension, lease.target()), now + 200);
    }

    private boolean available(TravelerEntity traveler, Entity entity) {
        if (!free(entity)) return false;
        UUID character = traveler.getCharacterId().orElseThrow();
        var blocked = blockedTargets.get(character);
        if (blocked == null) return true;
        int now = ((ServerLevel) traveler.level()).getServer().getTickCount();
        blocked.entrySet().removeIf(entry -> entry.getValue() <= now);
        if (blocked.isEmpty()) blockedTargets.remove(character);
        return !blocked.containsKey(new Key(entity.level().dimension().location(), entity.getUUID()));
    }

    private boolean free(Entity entity) {
        return !occupied.containsKey(new Key(entity.level().dimension().location(), entity.getUUID()));
    }

    private void take(TravelerEntity traveler, Kind kind, Entity first, @Nullable Animal second) {
        Lease lease = new Lease(traveler, kind, first, second);
        leases.put(lease.character, lease);
        occupied.put(new Key(lease.dimension, lease.first), lease);
        if (lease.second != null) occupied.put(new Key(lease.dimension, lease.second), lease);
        leaseReviews.addLast(lease.character);
    }

    private int population(Ranch ranch, TravelerWorksiteSettings.Animal animal) {
        return (int) ranch.animals.stream().filter(entity -> entity.isAlive() && species(entity) == animal).count();
    }

    private int expected(Ranch ranch, TravelerWorksiteSettings.Animal animal, @Nullable Lease except) {
        Set<UUID> reserved = new HashSet<>();
        if (except != null) {
            reserved.add(except.first);
            reserved.add(except.second);
        }
        int pending = 0;
        for (Lease lease : leases.values()) {
            if (lease == except || lease.kind != Kind.BREED || lease.animal != animal
                    || !lease.dimension.equals(ranch.dimension)) continue;
            // Overlapping ranches share animals and must also share unborn reservations.
            boolean intersects = ranch.animals.stream().anyMatch(entity -> entity.getUUID().equals(lease.first)
                    || entity.getUUID().equals(lease.second));
            if (!intersects) continue;
            reserved.add(lease.first);
            reserved.add(lease.second);
            pending++;
        }
        long love = ranch.animals.stream().filter(entity -> entity.isAlive() && species(entity) == animal
                && entity.isInLove() && !reserved.contains(entity.getUUID())).count();
        return population(ranch, animal) + pending + (int) (love / 2)
                + (animal == TravelerWorksiteSettings.Animal.CHICKEN ? hatchingCapacity(ranch, except, null) : 0);
    }

    private int hatchingCapacity(Ranch ranch, @Nullable Lease except, @Nullable ThrownEgg impact) {
        int reserved = 0;
        AABB area = bounds(ranch.settings);
        for (ThrownEgg egg : flyingEggs.values()) {
            if (egg == impact || egg.isRemoved() || !egg.level().dimension().location().equals(ranch.dimension)
                    || egg.level().getGameTime() >= egg.getPersistentData().getLong(EGG_EXPIRES)) continue;
            var view = eggView((ServerLevel) egg.level(), egg);
            if (view != null && area.intersects(bounds(view.settings()))) reserved += 4;
        }
        for (Lease lease : leases.values()) {
            Ranch other = ranches.get(lease.site);
            if (lease != except && lease.kind == Kind.HATCH && lease.dimension.equals(ranch.dimension)
                    && other != null && area.intersects(bounds(other.settings))) reserved += 4;
        }
        return reserved;
    }

    private boolean canHatch(Ranch ranch, @Nullable Lease self) {
        AnimalRule rule = rule(ranch, TravelerWorksiteSettings.Animal.CHICKEN);
        if (!ranch.settings.eggHatching() || ranch.overflow || rule == null) return false;
        int count = expected(ranch, rule.animal(), self);
        return count + 4 <= rule.target();
    }

    private boolean canHatchAt(ServerLevel level, Animal chick, ThrownEgg impact) {
        for (var view : sites.ranchViews(level)) {
            if (view.settings().ranchMin() == null || view.settings().ranchMax() == null
                    || !bounds(view.settings()).intersects(chick.getBoundingBox())) continue;
            Ranch ranch = ranch(view);
            AnimalRule rule = rule(ranch, TravelerWorksiteSettings.Animal.CHICKEN);
            if (rule == null) continue;
            if (!view.error().isEmpty() || !ticking(level, bounds(view.settings()))) return false;
            scan(level, ranch);
            int reserved = hatchingCapacity(ranch, null, impact);
            int otherExpected = expected(ranch, rule.animal(), null) - hatchingCapacity(ranch, null, null);
            if (ranch.overflow || otherExpected + reserved + 1 > rule.target()) return false;
        }
        return true;
    }

    private boolean canCull(Ranch ranch, Animal animal, @Nullable Lease self) {
        var type = species(animal);
        AnimalRule rule = rule(ranch, type);
        if (rule == null || !breedable(animal)) return false;
        int reserved = 0;
        Set<UUID> claimed = new HashSet<>();
        for (Lease lease : leases.values()) {
            if (lease != self && lease.kind == Kind.CULL && lease.animal == type && lease.dimension.equals(ranch.dimension)
                    && ranch.animals.stream().anyMatch(entity -> entity.getUUID().equals(lease.first))) {
                reserved++;
                claimed.add(lease.first);
            }
        }
        long breedingAdults = ranch.animals.stream().filter(entity -> entity.isAlive() && species(entity) == type
                && breedable(entity) && !claimed.contains(entity.getUUID())).count();
        return population(ranch, type) - reserved > rule.target() && breedingAdults > 2;
    }

    public void request(TravelerEntity traveler) {
        if (has(traveler) || !eligible(traveler)) return;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) return;
        ranch(view);
        claims.putIfAbsent(traveler.getCharacterId().orElseThrow(), traveler);
    }

    public boolean requested(TravelerEntity traveler) {
        return traveler.getCharacterId().map(claims::containsKey).orElse(false);
    }

    private static boolean eligible(TravelerEntity traveler) {
        return traveler.level() instanceof ServerLevel && traveler.isAlive() && !traveler.isRemoved()
                && traveler.getCharacterId().isPresent() && !traveler.isNoAi() && traveler.getTarget() == null
                && !traveler.isSleeping() && !traveler.isSkillCasting()
                && traveler.getProgression().getProfession() == Profession.RANCHER
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && Math.floorMod(traveler.level().getDayTime(), 24000L) < 12000L
                && TravelerWorksites.canWork(traveler);
    }

    int candidateBudget() {
        return claims.isEmpty() ? 0 : 8;
    }

    void reviewCandidates(int budget) {
        if (claims.isEmpty() || budget <= 0) return;
        UUID character = claims.keySet().iterator().next();
        TravelerEntity traveler = claims.remove(character);
        if (eligible(traveler)) claim(traveler, budget);
    }

    private void claim(TravelerEntity traveler, int budget) {
        if (has(traveler)) return;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) return;
        Ranch ranch = ranch(view);
        if (ranch.scanned == Long.MIN_VALUE) return;
        Cursor cursor = ranch.cursors.computeIfAbsent(traveler.getUUID(), worker -> new Cursor());
        for (int i = 0, count = Math.min(4, ranch.drops.size()); i < count && budget > 0; i++) {
            ItemEntity drop = ranch.drops.get(Math.floorMod(cursor.drop++, ranch.drops.size()));
            budget--;
            if (available(traveler, drop) && pickupAllowed(traveler, drop)) {
                take(traveler, Kind.PICKUP, drop, null);
                return;
            }
        }
        if (ranch.overflow) return;
        List<Animal> checked = new ArrayList<>();
        int count = Math.min(Math.max(0, budget - 1), ranch.animals.size());
        for (int i = 0; i < count; i++) {
            Animal animal = ranch.animals.get(Math.floorMod(cursor.animal++, ranch.animals.size()));
            budget--;
            if (available(traveler, animal) && animalAllowed(traveler, ranch, animal)) checked.add(animal);
        }
        checked.sort(java.util.Comparator.comparingDouble((Animal animal) -> traveler.distanceToSqr(animal)));
        var inventory = traveler.getWork().getInventory();
        Sheep wool = null;
        Animal fed = null, mate = null;
        int best = Integer.MAX_VALUE;
        var counts = new java.util.EnumMap<TravelerWorksiteSettings.Animal, Integer>(TravelerWorksiteSettings.Animal.class);
        var food = new java.util.EnumMap<TravelerWorksiteSettings.Animal, Integer>(TravelerWorksiteSettings.Animal.class);
        // A slice can miss the only woolly sheep or the only pair with food for many rounds.
        for (Animal first : ranch.animals) {
            AnimalRule rule = rule(ranch, species(first));
            if (rule == null || !available(traveler, first) || !animalAllowed(traveler, ranch, first)) continue;
            if (ranch.settings.shearing() && first instanceof Sheep sheep && sheep.readyForShearing()
                    && (wool == null || traveler.distanceToSqr(sheep) < traveler.distanceToSqr(wool))) wool = sheep;
            boolean resume = first.getAge() == 0 && first.isInLove();
            if (!resume && !breedable(first) || counts.computeIfAbsent(rule.animal(),
                    type -> expected(ranch, type, null)) > rule.target()) continue;
            int needed = resume ? 1 : 2;
            boolean supplied = food.computeIfAbsent(rule.animal(), type -> inventory.matchingSupplies(first::isFood)) >= needed;
            int priority = supplied ? needed : needed + 2;
            if (priority > best || priority == best && traveler.distanceToSqr(first) >= traveler.distanceToSqr(fed)) continue;
            Animal second = partner(traveler, ranch, first);
            if (second == null) continue;
            best = priority;
            fed = first;
            mate = second;
        }
        if (wool != null && best != 1 && inventory.hasShears()) {
            take(traveler, Kind.SHEAR, wool, null);
            return;
        }
        if (fed != null) {
            take(traveler, Kind.BREED, fed, mate);
            lease(traveler).firstFed = fed.isInLove();
            return;
        }
        if (canHatch(ranch, null) && available(traveler, traveler)
                && inventory.registeredEggCount() > TravelerConfig.RANCH_EGG_RESERVE.get()) {
            take(traveler, Kind.HATCH, traveler, null);
            return;
        }
        for (Animal first : checked) {
            if (canCull(ranch, first, null)) {
                take(traveler, Kind.CULL, first, null);
                return;
            }
        }
        if (wool != null) take(traveler, Kind.SHEAR, wool, null);
    }

    private boolean hasFeedingTarget(TravelerEntity traveler, Ranch ranch) {
        Lease self = lease(traveler);
        for (var type : TravelerWorksiteSettings.Animal.values()) {
            AnimalRule rule = rule(ranch, type);
            if (rule == null || expected(ranch, type, self) > rule.target()) continue;
            for (Animal first : ranch.animals) {
                if (species(first) == type && available(traveler, first) && animalAllowed(traveler, ranch, first)
                        && (breedable(first) || first.getAge() == 0 && first.isInLove())
                        && partner(traveler, ranch, first) != null) return true;
            }
        }
        return false;
    }

    @Nullable
    private Animal partner(TravelerEntity traveler, Ranch ranch, Animal first) {
        return ranch.animals.stream().filter(second -> second != first && available(traveler, second)
                && second.getType() == first.getType() && breedable(second)
                && first.distanceToSqr(second) <= 64.0 && animalAllowed(traveler, ranch, second)).findFirst().orElse(null);
    }

    private static boolean animalAllowed(TravelerEntity traveler, Ranch ranch, Animal animal) {
        return animal.isAlive() && !animal.isRemoved() && !protectedAnimal(animal)
                && animal.level() == traveler.level() && inside(bounds(ranch.settings), animal.getBoundingBox())
                && TravelerWorksites.containsBox(traveler, animal.getBoundingBox());
    }

    public boolean pickupAllowed(TravelerEntity traveler, ItemEntity drop) {
        if (drop.isRemoved() || !drop.isAlive() || drop.hasPickUpDelay() || drop.getItem().isEmpty()
                || drop.level() != traveler.level()
                || drop.getPersistentData().hasUUID(DROP_OWNER)
                        && !traveler.ownerId().filter(drop.getPersistentData().getUUID(DROP_OWNER)::equals).isPresent()
                || !drop.getPersistentData().hasUUID(DROP_OWNER) && !drop.getItem().is(Items.EGG)
                || drop.getTarget() != null && !drop.getTarget().equals(traveler.getUUID())
                    && !traveler.ownerId().filter(drop.getTarget()::equals).isPresent()) return false;
        Ranch ranch = ranches.get(TravelerWorksites.siteId(traveler));
        return ranch != null && (!drop.getItem().is(Items.EGG)
                        || ranch.settings.eggCollection() && rule(ranch, TravelerWorksiteSettings.Animal.CHICKEN) != null)
                && inside(bounds(ranch.settings), drop.getBoundingBox())
                && TravelerWorksites.containsBox(traveler, drop.getBoundingBox())
                // A drop straddling the fence keeps its box partly inside, so the worker would walk
                // out through the gate and stall against the fence. Require its centre inside too.
                && inside(bounds(ranch.settings), drop.position());
    }

    public static boolean isRanchDrop(ItemEntity item) {
        return item.getPersistentData().hasUUID(DROP_OWNER);
    }

    public static boolean canMergeDrops(ItemEntity first, ItemEntity second) {
        boolean marked = isRanchDrop(first);
        if (marked != isRanchDrop(second)) return false;
        return !marked || first.getPersistentData().getUUID(DROP_OWNER)
                .equals(second.getPersistentData().getUUID(DROP_OWNER));
    }

    @Nullable
    public Entity target(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return !owns(traveler) ? null : ((ServerLevel) traveler.level()).getEntity(lease.target());
    }

    @Nullable
    public Kind kind(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return lease == null ? null : lease.kind;
    }

    public int foodNeeded(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return lease == null || lease.kind != Kind.BREED ? 0 : lease.firstFed ? 1 : 2;
    }

    public boolean isFood(TravelerEntity traveler, ItemStack stack) {
        return target(traveler) instanceof Animal animal && animal.isFood(stack);
    }

    public static boolean hasLineOfSight(TravelerEntity traveler, Entity entity) {
        return hasLineOfSight(traveler, entity, traveler.getEyePosition());
    }

    private static boolean hasLineOfSight(TravelerEntity traveler, Entity entity, Vec3 start) {
        if (entity.level() != traveler.level()) return false;
        var end = entity.getEyePosition();
        var area = new AABB(start, end).inflate(0.001);
        if (!TravelerWorksites.containsBox(traveler, area)) return false;
        return traveler.level().clip(new net.minecraft.world.level.ClipContext(start, end,
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, traveler)).getType()
                == net.minecraft.world.phys.HitResult.Type.MISS;
    }

    public static double interactionRange(Entity entity) {
        return entity instanceof ItemEntity ? 1.5 : 2.5;
    }

    public static boolean inReach(TravelerEntity traveler, Entity entity) {
        return inReach(traveler, entity, traveler.position());
    }

    public static boolean inReach(TravelerEntity traveler, Entity entity, Vec3 position) {
        double range = interactionRange(entity);
        Vec3 eye = position.add(traveler.getEyePosition().subtract(traveler.position()));
        return position.distanceToSqr(entity.position()) <= range * range
                && Math.abs(position.y - entity.getY()) <= 1.5 && hasLineOfSight(traveler, entity, eye);
    }

    public boolean valid(TravelerEntity traveler) {
        if (!owns(traveler)) return false;
        var view = TravelerWorksites.view(traveler);
        Lease lease = lease(traveler);
        Ranch ranch = ranches.get(lease.site);
        if (view == null || !view.error().isEmpty() || ranch == null || !ranch.settings.equals(view.settings())) return false;
        Entity entity = target(traveler);
        if (lease.kind == Kind.HATCH) return entity == traveler && canHatch(ranch, lease);
        if (lease.kind == Kind.PICKUP) return entity instanceof ItemEntity item && pickupAllowed(traveler, item);
        if (!(entity instanceof Animal animal) || !animal.isAlive() || animal.isRemoved()
                || protectedAnimal(animal) || animal.level() != traveler.level()
                || rule(ranch, species(animal)) == null) return false;
        if (!animalAllowed(traveler, ranch, animal)) {
            if (!lease.cullStarted || lease.kind != Kind.CULL) return false;
            int now = ((ServerLevel) traveler.level()).getServer().getTickCount();
            if (lease.outsideSince < 0) lease.outsideSince = now;
            return now - lease.outsideSince < 200 && breedable(animal);
        }
        lease.outsideSince = -1;
        if (lease.kind == Kind.SHEAR) return ranch.settings.shearing()
                && animal instanceof Sheep sheep && sheep.readyForShearing();
        if (!breedable(animal)) return false;
        if (lease.kind == Kind.CULL) return true;
        Entity partner = ((ServerLevel) traveler.level()).getEntity(lease.firstFed ? lease.first : lease.second);
        return partner instanceof Animal mate && animalAllowed(traveler, ranch, mate) && mate.getAge() == 0
                && mate.getType() == animal.getType() && mate.distanceToSqr(animal) <= 64.0
                && (lease.firstFed ? mate.isInLove() : breedable(mate));
    }

    public boolean finishingCull(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return owns(traveler) && lease.kind == Kind.CULL && lease.cullStarted;
    }

    public boolean targetOutside(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        return owns(traveler) && lease.kind == Kind.CULL && lease.outsideSince >= 0;
    }

    public TravelerWork.Status idleStatus(TravelerEntity traveler) {
        Ranch ranch = ranches.get(TravelerWorksites.siteId(traveler));
        if (ranch == null || ranch.scanned == Long.MIN_VALUE) return TravelerWork.Status.RANCH_SCANNING;
        return ranch.overflow ? TravelerWork.Status.RANCH_LIMIT : TravelerWork.Status.WAITING;
    }

    // Capacity probes never enter an inventory; native death creates the only drops.
    public List<ItemStack> capacityProbe(TravelerEntity traveler) {
        Lease lease = lease(traveler);
        Entity target = target(traveler);
        if (lease == null) return List.of();
        if (target instanceof ItemEntity item) return List.of(item.getItem().copy());
        if (lease.kind == Kind.SHEAR && target instanceof Sheep sheep) {
            return List.of(new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                    ResourceLocation.withDefaultNamespace(sheep.getColor().getName() + "_wool")), 3));
        }
        if (lease.kind != Kind.CULL || lease.animal == null) return List.of();
        List<ItemStack> result = new ArrayList<>();
        switch (lease.animal) {
            case PIG -> result.add(new ItemStack(net.minecraft.world.item.Items.PORKCHOP, 64));
            case COW -> {
                result.add(new ItemStack(net.minecraft.world.item.Items.BEEF, 64));
                result.add(new ItemStack(net.minecraft.world.item.Items.LEATHER, 64));
            }
            case SHEEP -> {
                result.add(new ItemStack(net.minecraft.world.item.Items.MUTTON, 64));
                if (target instanceof net.minecraft.world.entity.animal.Sheep sheep && !sheep.isSheared()) {
                    result.add(new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(
                            ResourceLocation.withDefaultNamespace(sheep.getColor().getName() + "_wool")), 64));
                }
            }
            case CHICKEN -> {
                result.add(new ItemStack(net.minecraft.world.item.Items.CHICKEN, 64));
                result.add(new ItemStack(net.minecraft.world.item.Items.FEATHER, 64));
            }
        }
        if (target != null && target.isOnFire() && !result.isEmpty()) {
            result.set(0, new ItemStack(switch (lease.animal) {
                case PIG -> net.minecraft.world.item.Items.COOKED_PORKCHOP;
                case COW -> net.minecraft.world.item.Items.COOKED_BEEF;
                case SHEEP -> net.minecraft.world.item.Items.COOKED_MUTTON;
                case CHICKEN -> net.minecraft.world.item.Items.COOKED_CHICKEN;
            }, 64));
        }
        return result;
    }

    private boolean sharedLimits(ServerLevel level, Ranch current, Animal animal, Lease self) {
        Entity mate = self.second == null ? null : level.getEntity(
                animal.getUUID().equals(self.first) ? self.second : self.first);
        for (var view : sites.ranchViews(level)) {
            if (view.id().equals(current.site) || view.settings().ranchMin() == null
                    || view.settings().ranchMax() == null) continue;
            AABB area = bounds(view.settings());
            if (!inside(area, animal.getBoundingBox())
                    && (mate == null || !inside(area, mate.getBoundingBox()))) continue;
            AnimalRule otherRule = view.settings().animals().stream().filter(value -> value.enabled()
                    && value.animal() == self.animal).findFirst().orElse(null);
            if (otherRule == null) continue;
            if (!view.error().isEmpty() || !ticking(level, area)) return false;
            Ranch other = ranch(view);
            scan(level, other);
            if (other.overflow) return false;
            if (self.kind == Kind.CULL && !canCull(other, animal, self)) return false;
            if (self.kind == Kind.BREED && expected(other, self.animal, self) > otherRule.target()) return false;
        }
        return true;
    }

    public boolean perform(TravelerEntity traveler, UUID expectedTarget) {
        Entity target = target(traveler);
        if (target == null || !target.getUUID().equals(expectedTarget) || !valid(traveler) || !inReach(traveler, target)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())) return false;
        Lease lease = lease(traveler);
        Ranch ranch = ranches.get(lease.site);
        var inventory = traveler.getWork().getInventory();
        BlockPos storage = TravelerWorksites.storage(traveler);
        int requiredSlots = lease.kind == Kind.BREED ? 1 : 0;
        var probe = capacityProbe(traveler);
        if (storage == null || !inventory.isStorageAvailable(storage)
                || !inventory.canStoreRanchOutputs(inventory.outputStorage(storage), probe, requiredSlots)
                || inventory.emptyCarrySlots() < requiredSlots || !inventory.canFit(probe)) return false;
        if (lease.kind == Kind.PICKUP) {
            ItemEntity item = (ItemEntity) target;
            if (!inventory.collect(List.of(item.getItem().copy()))) return false;
            traveler.onItemPickup(item);
            traveler.take(item, item.getItem().getCount());
            item.discard();
            release(traveler);
            return true;
        }
        if (lease.kind == Kind.HATCH) return throwEgg(traveler, lease, ranch);
        scan((ServerLevel) traveler.level(), ranch);
        if (ranch.overflow || !ticking((ServerLevel) traveler.level(), bounds(ranch.settings))) return false;
        Animal animal = (Animal) target;
        if (!animalAllowed(traveler, ranch, animal)) return false;
        if (lease.kind == Kind.SHEAR) return shear(traveler, (Sheep) animal, ranch);
        if (!sharedLimits((ServerLevel) traveler.level(), ranch, animal, lease)) {
            release(traveler);
            return false;
        }
        if (lease.kind == Kind.BREED) {
            AnimalRule rule = rule(ranch, lease.animal);
            if (rule == null || expected(ranch, lease.animal, lease) > rule.target()
                    || !inventory.consumeSupply(animal::isFood)) return false;
            animal.setInLove(null);
            traveler.swing(InteractionHand.MAIN_HAND);
            if (lease.firstFed) release(traveler);
            else lease.firstFed = true;
            return true;
        }
        if (!canCull(ranch, animal, lease) || !lease.cullStarted && hasFeedingTarget(traveler, ranch)) {
            release(traveler);
            return false;
        }
        boolean hit;
        float health = animal.getHealth();
        damaging = lease;
        try {
            hit = animal.hurt(traveler.damageSources().mobAttack(traveler), 4.0F);
        } finally {
            damaging = null;
        }
        if (hit && animal.getHealth() < health) lease.cullStarted = true;
        traveler.swing(InteractionHand.MAIN_HAND);
        if (!animal.isAlive() || animal.isRemoved()) {
            release(traveler);
            ranch.scanned = Long.MIN_VALUE;
            scans.remove(ranch.site);
            scans.addFirst(ranch.site);
        }
        return hit;
    }

    private boolean shear(TravelerEntity traveler, Sheep sheep, Ranch ranch) {
        if (!ranch.settings.shearing() || !EventHooks.canEntityGrief(traveler.level(), traveler)
                || !traveler.getWork().getInventory().equipShears() || !sheep.readyForShearing()) return false;
        InteractionHand hand = TravelerWorkInventory.usableShears(traveler.getMainHandItem())
                ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        shearingOwner = traveler.ownerId().orElseThrow();
        try {
            sheep.shear(SoundSource.NEUTRAL);
        } finally {
            shearingOwner = null;
        }
        sheep.gameEvent(GameEvent.SHEAR, traveler);
        traveler.getItemInHand(hand).hurtAndBreak(1, traveler,
                hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
        traveler.swing(hand);
        release(traveler);
        ranch.scanned = Long.MIN_VALUE;
        return true;
    }

    public boolean hatchReady(TravelerEntity traveler) {
        Ranch ranch = ranches.get(TravelerWorksites.siteId(traveler));
        if (ranch == null) return false;
        AABB area = bounds(ranch.settings);
        AABB body = traveler.getBoundingBox().inflate(0.5, 0.0, 0.5);
        return inside(area, body) && TravelerWorksites.containsBox(traveler, body)
                && com.traveler.entity.TravelerWorkNavigation.standPosition(traveler, traveler.blockPosition(), true) != null;
    }

    @Nullable
    public BlockPos hatchingStand(TravelerEntity traveler) {
        Ranch ranch = ranches.get(TravelerWorksites.siteId(traveler));
        if (ranch == null) return null;
        AABB area = bounds(ranch.settings);
        BlockPos center = BlockPos.containing(area.getCenter());
        BlockPos best = null;
        double distance = Double.MAX_VALUE;
        for (int y = net.minecraft.util.Mth.floor(area.minY); y < area.maxY; y++) {
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    BlockPos pos = new BlockPos(center.getX() + x, y, center.getZ() + z);
                    Vec3 point = com.traveler.entity.TravelerWorkNavigation.standPosition(traveler, pos, true);
                    if (point == null || !inside(area, traveler.getDimensions(net.minecraft.world.entity.Pose.STANDING)
                            .makeBoundingBox(point).inflate(0.5, 0.0, 0.5))) continue;
                    if (point.distanceToSqr(traveler.position()) < distance) {
                        best = pos;
                        distance = point.distanceToSqr(traveler.position());
                    }
                }
            }
        }
        return best;
    }

    private boolean throwEgg(TravelerEntity traveler, Lease lease, Ranch ranch) {
        ServerLevel level = (ServerLevel) traveler.level();
        scan(level, ranch);
        if (!EventHooks.canEntityGrief(level, traveler) || !canHatch(ranch, lease) || !hatchReady(traveler)
                || hasFeedingTarget(traveler, ranch) || !ticking(level, bounds(ranch.settings))) return false;
        var inventory = traveler.getWork().getInventory();
        if (inventory.registeredEggCount() <= TravelerConfig.RANCH_EGG_RESERVE.get()
                || inventory.matchingSupplies(stack -> stack.is(Items.EGG)) < 1) return false;
        for (var view : sites.ranchViews(level)) {
            if (view.id().equals(ranch.site) || view.settings().ranchMin() == null || view.settings().ranchMax() == null
                    || !bounds(view.settings()).intersects(bounds(ranch.settings))) continue;
            Ranch other = ranch(view);
            if (rule(other, TravelerWorksiteSettings.Animal.CHICKEN) == null) continue;
            if (!view.error().isEmpty() || !ticking(level, bounds(view.settings()))) return false;
            scan(level, other);
            AnimalRule rule = rule(other, TravelerWorksiteSettings.Animal.CHICKEN);
            if (other.overflow || expected(other, rule.animal(), lease) + 4 > rule.target()) return false;
        }
        ThrownEgg egg = new ThrownEgg(level, traveler);
        egg.setPos(traveler.getX(), traveler.getY() + 1.0, traveler.getZ());
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack stack = traveler.getSupplies().getItem(slot);
            if (stack.is(Items.EGG)) {
                egg.setItem(stack.copyWithCount(1));
                break;
            }
        }
        egg.getPersistentData().putUUID(EGG_SITE, ranch.site);
        egg.getPersistentData().putLong(EGG_EXPIRES, level.getGameTime() + 40);
        egg.shoot(0.0, -1.0, 0.0, 0.5F, 0.0F);
        if (!level.addFreshEntity(egg)) return false;
        if (!inventory.consumeSupply(stack -> stack.is(Items.EGG))) {
            egg.discard();
            return false;
        }
        flyingEggs.put(egg.getUUID(), egg);
        level.playSound(null, traveler.getX(), traveler.getY(), traveler.getZ(), SoundEvents.EGG_THROW,
                SoundSource.NEUTRAL, 0.5F, 0.4F / (level.random.nextFloat() * 0.4F + 0.8F));
        traveler.swing(InteractionHand.MAIN_HAND);
        release(traveler);
        return true;
    }
}
