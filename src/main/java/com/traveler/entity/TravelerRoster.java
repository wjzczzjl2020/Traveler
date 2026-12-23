package com.traveler.entity;

import com.traveler.TravelerMod;
import com.traveler.TravelerRegistries;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

public final class TravelerRoster extends SavedData {
    public enum Status {
        ALIVE, STORED, DEAD
    }

    public record Entry(UUID characterId, int entityId, Component name, String gender, ResourceLocation skinTexture,
            String arms, String profession, int level, float health, float maxHealth, String mode,
            ResourceLocation dimension, BlockPos pos, @Nullable GlobalPos bed, @Nullable GlobalPos chair, @Nullable Component mount,
            boolean mountDead, boolean pickup, boolean protect, boolean seek, int patrolRadius, int followDistance, int followStartDistance,
            @Nullable GlobalPos anchor, Status status) {
    }

    public record Stored(UUID characterId, UUID entityUuid, CompoundTag snapshot) {
    }

    private record Companion(UUID entityUuid, Entry view, @Nullable UUID deployment, @Nullable CompoundTag snapshot) {
    }

    private static final Factory<TravelerRoster> FACTORY = new Factory<>(TravelerRoster::new, TravelerRoster::load);
    private final Map<UUID, Map<UUID, Companion>> owners = new HashMap<>();
    private final Map<UUID, TravelerEntity> releasing = new HashMap<>();

    private static TravelerRoster get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_roster");
    }

    public static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof TravelerEntity traveler)
                || !traveler.isRecruited()) {
            return;
        }
        TravelerRoster roster = get(level);
        UUID character = traveler.getCharacterId().orElse(null);
        if (character != null && roster.releasing.get(character) == traveler) {
            return;
        }
        if (isStaleDeployment(traveler, roster)) {
            event.setCanceled(true);
        } else if (traveler.isAlive() && !roster.isAwaitingRevival(traveler)) {
            recordAlive(traveler);
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!(event.getEntity() instanceof TravelerEntity traveler) || !(event.getLevel() instanceof ServerLevel level)
                || traveler.getHealth() <= 0.0F || !traveler.isRecruited()) {
            return;
        }
        TravelerRoster roster = get(level);
        Companion saved = roster.saved(traveler);
        if (saved != null && saved.view().status() == Status.ALIVE && !isStaleDeployment(traveler, roster)
                && saved.view().dimension().equals(level.dimension().location())
                && traveler.getRemovalReason() != Entity.RemovalReason.DISCARDED) {
            if (traveler.getRemovalReason() == null && traveler.getMovement().getMode() == TravelerMovement.Mode.FOLLOW) {
                traveler.saveWithoutId(new CompoundTag());
            } else {
                recordAlive(traveler);
            }
        }
    }

    public static void onLevelSave(LevelEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel level && (get(level).isDirty() || TravelerMounts.get(level).isDirty())) {
            // Vanilla saves world data before writing this dimension's entities.
            level.getServer().overworld().getDataStorage().save();
        }
    }

    private boolean isAwaitingRevival(TravelerEntity traveler) {
        Companion saved = saved(traveler);
        return saved != null && saved.view().status() == Status.DEAD;
    }

    @Nullable
    private Companion saved(TravelerEntity traveler) {
        UUID owner = traveler.ownerId().orElse(null);
        UUID character = traveler.getCharacterId().orElse(null);
        Map<UUID, Companion> companions = owners.get(owner);
        return companions == null ? null : companions.get(character);
    }

    public static boolean isStaleDeployment(TravelerEntity traveler) {
        return traveler.isRecruited() && traveler.level() instanceof ServerLevel level
                && isStaleDeployment(traveler, get(level));
    }

    private static boolean isStaleDeployment(TravelerEntity traveler, TravelerRoster roster) {
        Companion saved = roster.saved(traveler);
        return saved != null && (saved.view().status() == Status.STORED
                || !saved.entityUuid().equals(traveler.getUUID())
                || !Objects.equals(saved.deployment(), traveler.getDeploymentId()));
    }

    public static void recordAlive(TravelerEntity traveler) {
        record(traveler, Status.ALIVE, null);
    }

    public static boolean recordStored(TravelerEntity traveler) {
        return storeCompanion(traveler, false);
    }

    /**
     * Stores one companion for later deployment.
     *
     * @param anyMode true when the player explicitly recalls this single companion from the roster,
     *                which is allowed in any movement mode; false keeps the bulk recall rule that
     *                only following companions are swept up.
     */
    public static boolean storeCompanion(TravelerEntity traveler, boolean anyMode) {
        if (!(traveler.level() instanceof ServerLevel) || !traveler.isAlive() || traveler.isRemoved()
                || !traveler.isRecruited() || traveler.getCharacterId().isEmpty()
                || !anyMode && traveler.getMovement().getMode() != TravelerMovement.Mode.FOLLOW
                || isStaleDeployment(traveler) || !TravelerMounts.store(traveler)) {
            return false;
        }
        traveler.legion().withdraw();
        record(traveler, Status.STORED, snapshot(traveler.saveWithoutId(new CompoundTag())));
        return true;
    }

    public static void recordDead(TravelerEntity traveler) {
        record(traveler, Status.DEAD, null);
    }

    /** Drops every roster trace of one companion so it stops appearing in the overview. */
    public static boolean forget(ServerLevel level, UUID ownerId, UUID characterId) {
        TravelerRoster roster = get(level);
        Map<UUID, Companion> companions = roster.owners.get(ownerId);
        if (companions == null || companions.remove(characterId) == null) {
            return false;
        }
        if (companions.isEmpty()) {
            roster.owners.remove(ownerId);
        }
        roster.setDirty();
        return true;
    }

    static void recordSaved(TravelerEntity traveler, CompoundTag tag) {
        if (traveler.isRecruited() && traveler.isAlive() && traveler.level() instanceof ServerLevel level) {
            TravelerRoster roster = get(level);
            if (isStaleDeployment(traveler, roster) || roster.isAwaitingRevival(traveler)) {
                return;
            }
            CompoundTag snapshot = traveler.getMovement().getMode() == TravelerMovement.Mode.FOLLOW ? snapshot(tag) : null;
            record(traveler, Status.ALIVE, snapshot);
        }
    }

    private static CompoundTag snapshot(CompoundTag tag) {
        CompoundTag data = tag.copy();
        for (String key : List.of("Passengers", "leash", "Leash", "SleepingX", "SleepingY", "SleepingZ",
                "Motion", "FallDistance", "Fire", "PortalCooldown", "HurtTime", "HurtByTimestamp", "DeathTime")) {
            data.remove(key);
        }
        return data;
    }

    private static void record(TravelerEntity traveler, Status status, @Nullable CompoundTag snapshot) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return;
        }
        UUID owner = traveler.ownerId().orElse(null);
        UUID character = traveler.getCharacterId().orElse(null);
        if (owner == null || character == null) {
            return;
        }
        TravelerRoster roster = get(level);
        Entry view = fromEntity(traveler, character, -1, status);
        Map<UUID, Companion> companions = roster.owners.computeIfAbsent(owner, id -> new HashMap<>());
        Companion previous = companions.get(character);
        UUID deployment = traveler.getDeploymentId();
        if (snapshot == null && status == Status.ALIVE && previous != null && previous.view().status() == Status.ALIVE
                && Objects.equals(previous.deployment(), deployment) && "FOLLOW".equals(view.mode())
                && previous.view().dimension().equals(view.dimension())) {
            snapshot = previous.snapshot();
        }
        companions.put(character, new Companion(traveler.getUUID(), view, deployment, snapshot));
        roster.setDirty();
    }

    public static int storeUnloadedFollowers(ServerPlayer player) {
        int count = 0;
        for (var row : ownedBy(player).entrySet()) {
            Companion saved = row.getValue();
            Entry view = saved.view();
            if (view.status() == Status.ALIVE && saved.snapshot() != null
                    && "FOLLOW".equals(view.mode()) && findLoaded(player, saved) == null
                    && TravelerMounts.storeUnloaded(player.serverLevel(), player.getUUID(), view.characterId(), saved.entityUuid())) {
                Entry stored = new Entry(view.characterId(), -1, view.name(), view.gender(), view.skinTexture(),
                        view.arms(), view.profession(), view.level(), view.health(), view.maxHealth(), view.mode(),
                        view.dimension(), view.pos(), view.bed(), view.chair(), null, view.mountDead(), view.pickup(), view.protect(), view.seek(),
                        view.patrolRadius(), view.followDistance(), view.followStartDistance(), view.anchor(), Status.STORED);
                row.setValue(new Companion(saved.entityUuid(), stored, saved.deployment(), saved.snapshot()));
                count++;
            }
        }
        if (count > 0) {
            get(player.serverLevel()).setDirty();
        }
        return count;
    }

    public static List<Stored> stored(ServerPlayer player) {
        List<Stored> result = new ArrayList<>();
        ownedBy(player).forEach((id, companion) -> {
            if (companion.view().status() == Status.STORED && companion.snapshot() != null) {
                result.add(new Stored(id, companion.entityUuid(), companion.snapshot().copy()));
            }
        });
        result.sort(Comparator.comparing(Stored::characterId));
        return result;
    }

    public static boolean release(ServerPlayer player, Stored stored, TravelerEntity traveler) {
        ServerLevel level = player.serverLevel();
        TravelerRoster roster = get(level);
        Companion saved = ownedBy(player).get(stored.characterId());
        if (saved == null || saved.view().status() != Status.STORED || !saved.entityUuid().equals(stored.entityUuid())
                || traveler.level() != level || !traveler.isAlive() || !traveler.getUUID().equals(stored.entityUuid())
                || !traveler.isOwnedBy(player) || traveler.getCharacterId().filter(stored.characterId()::equals).isEmpty()
                || roster.releasing.putIfAbsent(stored.characterId(), traveler) != null) {
            return false;
        }
        try {
            traveler.setDeploymentId(UUID.randomUUID());
            if (!level.addFreshEntity(traveler) || traveler.isRemoved() || !traveler.isAlive()) {
                return false;
            }
            recordAlive(traveler);
            return true;
        } finally {
            roster.releasing.remove(stored.characterId());
        }
    }

    /**
     * Creates the entity for one stored companion and places it near the player.
     *
     * @return true when the companion entered the world and the roster now records it as alive.
     */
    public static boolean deploy(ServerPlayer player, Stored stored) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator()) {
            return false;
        }
        CompoundTag snapshot = stored.snapshot().copy();
        CompoundTag data = snapshot.getCompound("TravelerData");
        if (!data.hasUUID("OwnerUUID") || !player.getUUID().equals(data.getUUID("OwnerUUID"))
                || !data.getCompound("Identity").hasUUID("CharacterId")
                || !stored.characterId().equals(data.getCompound("Identity").getUUID("CharacterId"))
                || findLoaded(player, ownedBy(player).get(stored.characterId())) != null) {
            return false;
        }
        TravelerEntity companion = TravelerRegistries.TRAVELER.get().create(level);
        if (companion == null) {
            return false;
        }
        companion.load(snapshot);
        companion.setUUID(stored.entityUuid());
        if (!companion.isAlive() || !companion.isOwnedBy(player)
                || companion.getCharacterId().filter(stored.characterId()::equals).isEmpty()) {
            companion.discard();
            return false;
        }
        companion.setDeltaMovement(Vec3.ZERO);
        for (BlockPos position : deploymentPositions(player.blockPosition())) {
            if (!isSafePosition(companion, position)) {
                continue;
            }
            Vec3 spawn = Vec3.atBottomCenterOf(position);
            companion.moveTo(spawn.x, spawn.y, spawn.z, player.getYRot(), 0.0F);
            if (release(player, stored, companion)) {
                return true;
            }
            break;
        }
        companion.discard();
        return false;
    }

    private static List<BlockPos> deploymentPositions(BlockPos center) {
        List<BlockPos> positions = new ArrayList<>();
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy : new int[] {0, 1, -1}) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) == radius) {
                            positions.add(center.offset(dx, dy, dz));
                        }
                    }
                }
            }
        }
        return positions;
    }

    private static boolean isSafePosition(TravelerEntity traveler, BlockPos position) {
        if (!(traveler.level() instanceof ServerLevel level) || !level.isLoaded(position)) {
            return false;
        }
        return TravelerRevival.isSafePosition(traveler, position);
    }

    static boolean transfer(TravelerEntity source, TravelerEntity destination) {
        ServerLevel level = (ServerLevel) destination.level();
        TravelerRoster roster = get(level);
        UUID character = source.getCharacterId().orElse(null);
        if (character == null || source.isRemoved() || !source.isAlive()
                || isStaleDeployment(source, roster) || roster.isAwaitingRevival(source)
                || !source.getUUID().equals(destination.getUUID())
                || roster.releasing.putIfAbsent(character, destination) != null) {
            return false;
        }
        try {
            destination.setDeploymentId(UUID.randomUUID());
            // Commit the new deployment only after the destination accepts the entity.
            if (!level.addFreshEntity(destination) || destination.isRemoved() || !destination.isAlive()
                    || level.getEntity(destination.getUUID()) != destination) {
                if (level.getEntity(destination.getUUID()) == destination) {
                    destination.discard();
                }
                return false;
            }
            source.remove(Entity.RemovalReason.CHANGED_DIMENSION);
            recordAlive(destination);
            return true;
        } finally {
            roster.releasing.remove(character);
        }
    }

    static boolean isFollowerSnapshotReadyAfterTeleport(ServerPlayer player, UUID character) {
        return followerRestoreSource(player, ownedBy(player).get(character)) != null;
    }

    @Nullable
    private static ServerLevel followerRestoreSource(ServerPlayer player, @Nullable Companion saved) {
        if (saved == null || saved.view().status() != Status.ALIVE || !"FOLLOW".equals(saved.view().mode())
                || saved.snapshot() == null) {
            return null;
        }
        ServerLevel level = player.serverLevel();
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            if (candidate.getEntity(saved.entityUuid()) != null) {
                return null;
            }
        }
        ServerLevel source = level.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, saved.view().dimension()));
        if (source == null || source.getChunkSource().getChunkNow(saved.view().pos().getX() >> 4,
                saved.view().pos().getZ() >> 4) != null) {
            return null;
        }
        return source;
    }

    static boolean restoreFollowerAfterTeleport(ServerPlayer player, UUID character) {
        Companion saved = ownedBy(player).get(character);
        ServerLevel source = followerRestoreSource(player, saved);
        if (source == null) {
            return false;
        }
        ServerLevel level = player.serverLevel();
        TravelerEntity destination = TravelerRegistries.TRAVELER.get().create(source);
        if (destination == null) {
            return false;
        }
        destination.load(saved.snapshot().copy());
        if (!destination.isAlive() || destination.isNoAi() || !destination.isOwnedBy(player)
                || !destination.getUUID().equals(saved.entityUuid())
                || destination.getCharacterId().filter(character::equals).isEmpty()
                || destination.getMovement().getMode() != TravelerMovement.Mode.FOLLOW) {
            return false;
        }
        if (source != level) {
            return destination.getMovement().tryTeleportNear(player);
        }
        BlockPos pos = destination.getMovement().findFollowTeleportPosition(player);
        if (pos == null) {
            return false;
        }
        destination.moveTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(pos), player.getYRot(), 0.0F);
        destination.getMovement().completeFollowTeleport();
        TravelerRoster roster = get(level);
        if (roster.releasing.putIfAbsent(character, destination) != null) {
            return false;
        }
        try {
            destination.setDeploymentId(UUID.randomUUID());
            if (!level.addFreshEntity(destination) || destination.isRemoved() || !destination.isAlive()
                    || level.getEntity(destination.getUUID()) != destination) {
                if (level.getEntity(destination.getUUID()) == destination) {
                    destination.discard();
                }
                return false;
            }
            recordAlive(destination);
            return true;
        } finally {
            roster.releasing.remove(character);
        }
    }

    public static List<Entry> entries(ServerPlayer player) {
        List<Entry> entries = new ArrayList<>();
        for (Companion companion : ownedBy(player).values()) {
            entries.add(view(player, companion));
        }
        entries.sort(Comparator.comparing((Entry entry) -> entry.name().getString(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Entry::characterId));
        return entries;
    }

    @Nullable
    public static Entry entry(ServerPlayer player, UUID character) {
        Companion companion = ownedBy(player).get(character);
        return companion == null ? null : view(player, companion);
    }

    public static List<TravelerEntity> loadedCompanions(ServerPlayer player) {
        List<TravelerEntity> loaded = new ArrayList<>();
        for (Companion companion : ownedBy(player).values()) {
            TravelerEntity traveler = findLoaded(player, companion);
            if (traveler != null) {
                loaded.add(traveler);
            }
        }
        return loaded;
    }

    @Nullable
    public static TravelerEntity findLoaded(ServerPlayer player, UUID character) {
        Companion companion = ownedBy(player).get(character);
        return companion == null ? null : findLoaded(player, companion);
    }

    private static Map<UUID, Companion> ownedBy(ServerPlayer player) {
        return get(player.serverLevel()).owners.getOrDefault(player.getUUID(), Map.of());
    }

    @Nullable
    private static TravelerEntity findLoaded(ServerPlayer player, Companion companion) {
        Entry view = companion.view();
        if (view.status() != Status.ALIVE) {
            return null;
        }
        ServerLevel level = player.serverLevel().getServer().getLevel(ResourceKey.create(Registries.DIMENSION, view.dimension()));
        if (level != null && level.getEntity(companion.entityUuid()) instanceof TravelerEntity traveler
                && traveler.isAlive() && !traveler.isRemoved() && traveler.isOwnedBy(player)
                && traveler.getCharacterId().filter(view.characterId()::equals).isPresent()
                && Objects.equals(companion.deployment(), traveler.getDeploymentId())) {
            return traveler;
        }
        return null;
    }

    private static Entry view(ServerPlayer player, Companion companion) {
        Entry view = companion.view();
        TravelerEntity traveler = findLoaded(player, companion);
        if (traveler != null) {
            return fromEntity(traveler, view.characterId(), traveler.level() == player.level() ? traveler.getId() : -1,
                    Status.ALIVE);
        }
        TravelerBedBindings.Binding binding = TravelerBedBindings.get(player.serverLevel()).getForCharacter(view.characterId());
        GlobalPos bed = binding != null && binding.ownerId().equals(player.getUUID())
                && binding.entityId().equals(companion.entityUuid()) ? binding.bed() : null;
        TravelerChairBindings.Binding chairBinding = TravelerChairBindings.get(player.serverLevel()).getForCharacter(view.characterId());
        GlobalPos chair = chairBinding != null && chairBinding.ownerId().equals(player.getUUID())
                && chairBinding.entityId().equals(companion.entityUuid()) ? chairBinding.chair() : null;
        return new Entry(view.characterId(), -1, view.name(), view.gender(), view.skinTexture(), view.arms(),
                view.profession(), view.level(), view.health(), view.maxHealth(), view.mode(),
                view.dimension(), view.pos(), bed, chair,
                TravelerMounts.description(player.serverLevel(), player.getUUID(), view.characterId(), companion.entityUuid()),
                TravelerMounts.isDead(player.serverLevel(), player.getUUID(), view.characterId(), companion.entityUuid()),
                view.pickup(), view.protect(), view.seek(),
                view.patrolRadius(), view.followDistance(), view.followStartDistance(), view.anchor(), view.status());
    }

    private static Entry fromEntity(TravelerEntity traveler, UUID character, int entityId, Status status) {
        var binding = traveler.getSleep().getBinding();
        var chairBinding = traveler.getLeisure().getBinding();
        TravelerMovement movement = traveler.getMovement();
        TravelerMovement.Anchor selectedAnchor = movement.getSelectedAnchor();
        GlobalPos anchor = selectedAnchor == null ? null
                : GlobalPos.of(selectedAnchor.dimension(), BlockPos.containing(selectedAnchor.position()));
        return new Entry(character, entityId, traveler.getDisplayName(), traveler.getGender().id(),
                traveler.getSkinTexture(), traveler.getArms().id(), traveler.getProgression().getProfession().id(),
                traveler.getProgression().getLevel(), status == Status.DEAD ? 0.0F : traveler.getHealth(),
                traveler.getMaxHealth(), traveler.getMovement().getMode().name(), traveler.level().dimension().location(),
                traveler.blockPosition(), binding == null ? null : binding.bed(),
                chairBinding == null ? null : chairBinding.chair(),
                TravelerMounts.description((ServerLevel) traveler.level(), traveler.ownerId().orElseThrow(),
                        character, traveler.getUUID()),
                TravelerMounts.isDead((ServerLevel) traveler.level(), traveler.ownerId().orElseThrow(),
                        character, traveler.getUUID()),
                traveler.getCombat().isPickupEnabled(), traveler.getCombat().isProtectOwnerEnabled(),
                traveler.getCombat().isSeekHostilesEnabled(), movement.getPatrolRadius(), movement.getFollowDistance(),
                movement.getFollowStartDistance(), anchor, status);
    }

    private static TravelerRoster load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerRoster roster = new TravelerRoster();
        ListTag rows = tag.getList("Companions", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(row.getString("Dimension"));
            ResourceLocation texture = ResourceLocation.tryParse(row.getString("SkinTexture"));
            if (dimension == null || texture == null || !row.hasUUID("Owner") || !row.hasUUID("Character")
                    || !row.hasUUID("Entity")) {
                continue;
            }
            try {
                UUID character = row.getUUID("Character");
                Component name = Component.Serializer.fromJson(row.getString("Name"), registries);
                Component mount = row.contains("Mount", Tag.TAG_STRING)
                        ? Component.Serializer.fromJson(row.getString("Mount"), registries) : null;
                if (name == null) {
                    continue;
                }
                Entry entry = new Entry(character, -1, name, row.getString("Gender"), texture, row.getString("Arms"),
                        row.getString("Profession"), row.getInt("Level"), row.getFloat("Health"), row.getFloat("MaxHealth"),
                        row.getString("Mode"), dimension, BlockPos.of(row.getLong("Position")), null, null, mount,
                        row.getBoolean("MountDead"), row.getBoolean("Pickup"), row.getBoolean("Protect"), row.getBoolean("Seek"),
                        row.contains("PatrolRadius", Tag.TAG_ANY_NUMERIC) ? row.getInt("PatrolRadius") : 16,
                        row.contains("FollowDistance", Tag.TAG_ANY_NUMERIC) ? row.getInt("FollowDistance") : 4,
                        row.contains("FollowStartDistance", Tag.TAG_ANY_NUMERIC) ? row.getInt("FollowStartDistance") : 8,
                        TravelerRevival.readPosition(row.getCompound("Anchor")), Status.valueOf(row.getString("Status")));
                UUID deployment = row.hasUUID("Deployment") ? row.getUUID("Deployment") : null;
                CompoundTag snapshot = row.contains("Snapshot", Tag.TAG_COMPOUND) ? row.getCompound("Snapshot") : null;
                roster.owners.computeIfAbsent(row.getUUID("Owner"), id -> new HashMap<>())
                        .put(character, new Companion(row.getUUID("Entity"), entry, deployment, snapshot));
            } catch (IllegalArgumentException | com.google.gson.JsonParseException exception) {
                TravelerMod.LOGGER.warn("Ignoring unreadable companion roster entry", exception);
            }
        }
        return roster;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", 1);
        ListTag rows = new ListTag();
        owners.forEach((owner, companions) -> companions.values().forEach(companion -> {
            Entry view = companion.view();
            CompoundTag row = new CompoundTag();
            row.putUUID("Owner", owner);
            row.putUUID("Character", view.characterId());
            row.putUUID("Entity", companion.entityUuid());
            row.putString("Name", Component.Serializer.toJson(view.name(), registries));
            row.putString("Gender", view.gender());
            row.putString("SkinTexture", view.skinTexture().toString());
            row.putString("Arms", view.arms());
            row.putString("Profession", view.profession());
            row.putInt("Level", view.level());
            row.putFloat("Health", view.health());
            row.putFloat("MaxHealth", view.maxHealth());
            row.putString("Mode", view.mode());
            row.putString("Dimension", view.dimension().toString());
            row.putLong("Position", view.pos().asLong());
            if (view.mount() != null) {
                row.putString("Mount", Component.Serializer.toJson(view.mount(), registries));
            }
            row.putBoolean("MountDead", view.mountDead());
            row.putBoolean("Pickup", view.pickup());
            row.putBoolean("Protect", view.protect());
            row.putBoolean("Seek", view.seek());
            row.putInt("PatrolRadius", view.patrolRadius());
            row.putInt("FollowDistance", view.followDistance());
            row.putInt("FollowStartDistance", view.followStartDistance());
            if (view.anchor() != null) {
                row.put("Anchor", TravelerBedBindings.writeBed(view.anchor()));
            }
            row.putString("Status", view.status().name());
            if (companion.deployment() != null) {
                row.putUUID("Deployment", companion.deployment());
            }
            if (companion.snapshot() != null) {
                row.put("Snapshot", companion.snapshot().copy());
            }
            rows.add(row);
        }));
        tag.put("Companions", rows);
        return tag;
    }
}
