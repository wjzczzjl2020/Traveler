package com.traveler.entity;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerBedBindings extends SavedData {
    public record Binding(UUID characterId, UUID entityId, UUID ownerId, GlobalPos bed) {
    }

    private static final Factory<TravelerBedBindings> FACTORY = new Factory<>(
            TravelerBedBindings::new, TravelerBedBindings::load);
    private final Map<UUID, Binding> byCharacter = new HashMap<>();
    private final Map<GlobalPos, Binding> byBed = new HashMap<>();
    private final Map<GlobalPos, UUID> managedOccupancy = new HashMap<>();
    private CompoundTag savedData = new CompoundTag();

    public static TravelerBedBindings get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_beds");
    }

    @Nullable
    public Binding getForCharacter(UUID characterId) {
        return byCharacter.get(characterId);
    }

    @Nullable
    public Binding getAt(ResourceKey<Level> dimension, BlockPos pos) {
        return byBed.get(GlobalPos.of(dimension, pos));
    }

    public void bind(TravelerEntity traveler, BlockPos head) {
        UUID characterId = traveler.getCharacterId().orElseThrow();
        Binding previous = byCharacter.remove(characterId);
        if (previous != null) {
            byBed.remove(previous.bed());
        }
        Binding binding = new Binding(characterId, traveler.getUUID(), traveler.ownerId().orElseThrow(),
                GlobalPos.of(traveler.level().dimension(), head.immutable()));
        byCharacter.put(characterId, binding);
        byBed.put(binding.bed(), binding);
        setDirty();
    }

    public void unbind(Binding binding) {
        byCharacter.remove(binding.characterId());
        byBed.remove(binding.bed());
        setDirty();
    }

    public void markOccupied(Binding binding) {
        managedOccupancy.put(binding.bed(), binding.entityId());
        setDirty();
    }

    public boolean ownsOccupancy(GlobalPos bed, UUID entityId) {
        return entityId.equals(managedOccupancy.get(bed));
    }

    public boolean release(ServerLevel level, BlockPos head, UUID entityId) {
        GlobalPos bed = GlobalPos.of(level.dimension(), head);
        if (!ownsOccupancy(bed, entityId)) {
            return false;
        }
        boolean loaded = clearUnusedOccupancy(level, head, entityId);
        if (loaded && !byBed.containsKey(bed)) {
            managedOccupancy.remove(bed);
            setDirty();
        }
        return loaded;
    }

    public static boolean hasOtherSleeper(ServerLevel level, BlockPos head, @Nullable UUID excluded) {
        return !level.getEntitiesOfClass(LivingEntity.class, new AABB(head).inflate(2.0),
                entity -> !entity.isRemoved() && (excluded == null || !excluded.equals(entity.getUUID()))
                        && entity.getSleepingPos().filter(pos -> pos.equals(head)
                                || head.equals(TravelerSleep.findBedHead(level, pos))).isPresent()).isEmpty();
    }

    private static boolean clearUnusedOccupancy(ServerLevel level, BlockPos head, @Nullable UUID excluded) {
        if (!isLoaded(level, head) || !isLoaded(level, head.north()) || !isLoaded(level, head.south())
                || !isLoaded(level, head.east()) || !isLoaded(level, head.west())) {
            return false;
        }
        if (hasOtherSleeper(level, head, excluded)) {
            return false;
        }
        BlockState state = level.getBlockState(head);
        if (state.getBlock() instanceof BedBlock && state.getValue(BedBlock.PART) == BedPart.HEAD) {
            if (state.getValue(BedBlock.OCCUPIED)) {
                level.setBlock(head, state.setValue(BedBlock.OCCUPIED, false), 18);
            }
            BlockPos foot = head.relative(state.getValue(BedBlock.FACING).getOpposite());
            BlockState footState = level.getBlockState(foot);
            if (footState.is(state.getBlock()) && footState.getValue(BedBlock.PART) == BedPart.FOOT
                    && footState.getValue(BedBlock.FACING) == state.getValue(BedBlock.FACING)
                    && footState.getValue(BedBlock.OCCUPIED)) {
                level.setBlock(foot, footState.setValue(BedBlock.OCCUPIED, false), 18);
            }
        }
        return true;
    }

    static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        ServerLevel overworld = event.getServer().overworld();
        if (overworld.getGameTime() % 20 != 0) {
            return;
        }
        TravelerBedBindings data = get(overworld);
        Iterator<Map.Entry<GlobalPos, UUID>> iterator = data.managedOccupancy.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<GlobalPos, UUID> entry = iterator.next();
            ServerLevel level = event.getServer().getLevel(entry.getKey().dimension());
            if (level == null || !isLoaded(level, entry.getKey().pos())) {
                continue;
            }
            // Retain bound-bed evidence across unloads so a saved occupied flag can be repaired after restart.
            if (clearUnusedOccupancy(level, entry.getKey().pos(), null)
                    && !data.byBed.containsKey(entry.getKey())) {
                iterator.remove();
                data.setDirty();
            }
        }
    }

    private static TravelerBedBindings load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerBedBindings data = new TravelerBedBindings();
        data.savedData = tag.copy();
        ListTag bindings = tag.getList("Bindings", Tag.TAG_COMPOUND);
        for (int index = 0; index < bindings.size(); index++) {
            CompoundTag entry = bindings.getCompound(index);
            GlobalPos bed = readBed(entry);
            if (bed == null || !entry.hasUUID("CharacterId") || !entry.hasUUID("EntityUUID") || !entry.hasUUID("OwnerUUID")) {
                continue;
            }
            Binding binding = new Binding(entry.getUUID("CharacterId"), entry.getUUID("EntityUUID"), entry.getUUID("OwnerUUID"), bed);
            if (!data.byCharacter.containsKey(binding.characterId()) && !data.byBed.containsKey(bed)) {
                data.byCharacter.put(binding.characterId(), binding);
                data.byBed.put(bed, binding);
            }
        }
        ListTag occupancy = tag.getList("ManagedOccupancy", Tag.TAG_COMPOUND);
        for (int index = 0; index < occupancy.size(); index++) {
            CompoundTag entry = occupancy.getCompound(index);
            GlobalPos bed = readBed(entry);
            if (bed != null && entry.hasUUID("EntityUUID")) {
                data.managedOccupancy.put(bed, entry.getUUID("EntityUUID"));
            }
        }
        return data;
    }

    @Nullable
    private static GlobalPos readBed(CompoundTag tag) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        if (dimension == null || !tag.contains("X", Tag.TAG_ANY_NUMERIC)
                || !tag.contains("Y", Tag.TAG_ANY_NUMERIC) || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) {
            return null;
        }
        BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        return Math.abs((long) pos.getX()) <= 30000000L && Math.abs((long) pos.getZ()) <= 30000000L
                && Math.abs((long) pos.getY()) <= 30000000L
                ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), pos) : null;
    }

    public static CompoundTag writeBed(GlobalPos bed) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", bed.dimension().location().toString());
        tag.putInt("X", bed.pos().getX());
        tag.putInt("Y", bed.pos().getY());
        tag.putInt("Z", bed.pos().getZ());
        return tag;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.merge(savedData.copy());
        tag.putInt("DataVersion", Math.max(1, tag.getInt("DataVersion")));
        ListTag bindings = new ListTag();
        for (Binding binding : byCharacter.values()) {
            CompoundTag entry = writeBed(binding.bed());
            entry.putUUID("CharacterId", binding.characterId());
            entry.putUUID("EntityUUID", binding.entityId());
            entry.putUUID("OwnerUUID", binding.ownerId());
            bindings.add(entry);
        }
        tag.put("Bindings", bindings);
        ListTag occupancy = new ListTag();
        managedOccupancy.forEach((bed, entityId) -> {
            CompoundTag entry = writeBed(bed);
            entry.putUUID("EntityUUID", entityId);
            occupancy.add(entry);
        });
        tag.put("ManagedOccupancy", occupancy);
        return tag;
    }
}
