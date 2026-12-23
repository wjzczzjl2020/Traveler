package com.traveler.entity;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

public final class TravelerSoulData extends SavedData {
    public enum State {
        DEAD, ALIVE
    }

    public record SoulRecord(UUID soulId, UUID characterId, UUID entityId, UUID ownerId,
            ResourceKey<Level> dimension, BlockPos deathPos, long deathTime, String name, CompoundTag snapshot, State state) {
        public SoulRecord {
            deathPos = deathPos.immutable();
            snapshot = snapshot.copy();
        }

        @Override
        public CompoundTag snapshot() {
            return snapshot.copy();
        }
    }

    private static final Factory<TravelerSoulData> FACTORY = new Factory<>(TravelerSoulData::new, TravelerSoulData::load);
    private final Map<UUID, SoulRecord> byCharacter = new HashMap<>();
    private final Map<UUID, SoulRecord> bySoul = new HashMap<>();
    private final Set<UUID> reviving = new HashSet<>();
    private CompoundTag savedData = new CompoundTag();

    public static TravelerSoulData get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_souls");
    }

    @Nullable
    public SoulRecord getForCharacter(UUID characterId) {
        return byCharacter.get(characterId);
    }

    @Nullable
    public SoulRecord getSoul(UUID soulId) {
        return bySoul.get(soulId);
    }

    public Collection<SoulRecord> recordsForOwner(UUID ownerId) {
        return byCharacter.values().stream().filter(record -> record.ownerId().equals(ownerId)).toList();
    }

    @Nullable
    SoulRecord recordDeath(TravelerEntity traveler) {
        UUID characterId = traveler.getCharacterId().orElseThrow();
        SoulRecord previous = byCharacter.get(characterId);
        if (previous != null && (previous.state() == State.DEAD || !previous.entityId().equals(traveler.getUUID())
                || traveler.getRevivalId().filter(previous.soulId()::equals).isEmpty())) {
            return null;
        }
        if (previous != null) {
            bySoul.remove(previous.soulId());
        }
        SoulRecord record = new SoulRecord(UUID.randomUUID(), characterId, traveler.getUUID(),
                traveler.ownerId().orElseThrow(), traveler.level().dimension(), BlockPos.containing(traveler.getDeathPosition()),
                traveler.level().getGameTime(), traveler.getTravelerName(), traveler.createRevivalSnapshot(), State.DEAD);
        byCharacter.put(characterId, record);
        bySoul.put(record.soulId(), record);
        setDirty();
        return record;
    }

    boolean beginRevival(SoulRecord record) {
        return bySoul.get(record.soulId()) == record && record.state() == State.DEAD && reviving.add(record.soulId());
    }

    void finishRevival(SoulRecord record, boolean spawned) {
        reviving.remove(record.soulId());
        if (spawned) {
            SoulRecord alive = new SoulRecord(record.soulId(), record.characterId(), record.entityId(), record.ownerId(),
                    record.dimension(), record.deathPos(), record.deathTime(), record.name(), new CompoundTag(), State.ALIVE);
            byCharacter.put(alive.characterId(), alive);
            bySoul.put(alive.soulId(), alive);
            setDirty();
        }
    }

    public boolean accepts(TravelerEntity traveler) {
        if (!traveler.isAlive() || traveler.getCharacterId().isEmpty()) {
            return true;
        }
        SoulRecord record = byCharacter.get(traveler.getCharacterId().orElseThrow());
        return record == null || record.entityId().equals(traveler.getUUID())
                && traveler.ownerId().filter(record.ownerId()::equals).isPresent()
                && traveler.getRevivalId().filter(record.soulId()::equals).isPresent()
                && (record.state() == State.ALIVE || reviving.contains(record.soulId()));
    }

    private static TravelerSoulData load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerSoulData data = new TravelerSoulData();
        data.savedData = tag.copy();
        ListTag records = tag.getList("Records", Tag.TAG_COMPOUND);
        for (int index = 0; index < records.size(); index++) {
            CompoundTag entry = records.getCompound(index);
            ResourceLocation dimension = ResourceLocation.tryParse(entry.getString("Dimension"));
            if (dimension == null || !entry.hasUUID("SoulId") || !entry.hasUUID("CharacterId")
                    || !entry.hasUUID("EntityUUID") || !entry.hasUUID("OwnerUUID")) {
                continue;
            }
            State state;
            if (entry.getString("State").equals(State.DEAD.name())) {
                state = State.DEAD;
            } else if (entry.getString("State").equals(State.ALIVE.name())) {
                state = State.ALIVE;
            } else {
                continue;
            }
            CompoundTag snapshot = entry.getCompound("Snapshot");
            if (state == State.DEAD && !snapshot.contains("TravelerData", Tag.TAG_COMPOUND)) {
                continue;
            }
            SoulRecord record = new SoulRecord(entry.getUUID("SoulId"), entry.getUUID("CharacterId"),
                    entry.getUUID("EntityUUID"), entry.getUUID("OwnerUUID"),
                    ResourceKey.create(Registries.DIMENSION, dimension),
                    new BlockPos(entry.getInt("DeathX"), entry.getInt("DeathY"), entry.getInt("DeathZ")),
                    entry.getLong("DeathTime"), entry.getString("Name"), snapshot, state);
            if (!data.byCharacter.containsKey(record.characterId()) && !data.bySoul.containsKey(record.soulId())) {
                data.byCharacter.put(record.characterId(), record);
                data.bySoul.put(record.soulId(), record);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.merge(savedData.copy());
        tag.putInt("DataVersion", Math.max(1, tag.getInt("DataVersion")));
        ListTag records = new ListTag();
        for (SoulRecord record : byCharacter.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("SoulId", record.soulId());
            entry.putUUID("CharacterId", record.characterId());
            entry.putUUID("EntityUUID", record.entityId());
            entry.putUUID("OwnerUUID", record.ownerId());
            entry.putString("Dimension", record.dimension().location().toString());
            entry.putInt("DeathX", record.deathPos().getX());
            entry.putInt("DeathY", record.deathPos().getY());
            entry.putInt("DeathZ", record.deathPos().getZ());
            entry.putLong("DeathTime", record.deathTime());
            entry.putString("Name", record.name());
            entry.putString("State", record.state().name());
            if (record.state() == State.DEAD) {
                entry.put("Snapshot", record.snapshot());
            }
            records.add(entry);
        }
        tag.put("Records", records);
        return tag;
    }
}
