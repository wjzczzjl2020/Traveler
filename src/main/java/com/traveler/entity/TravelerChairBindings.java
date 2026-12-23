package com.traveler.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

public final class TravelerChairBindings extends SavedData {
    public record Binding(UUID characterId, UUID entityId, UUID ownerId, GlobalPos chair) {
    }

    private static final Factory<TravelerChairBindings> FACTORY = new Factory<>(
            TravelerChairBindings::new, TravelerChairBindings::load);
    private final Map<UUID, Binding> byCharacter = new HashMap<>();
    private final Map<GlobalPos, Binding> byChair = new HashMap<>();
    private CompoundTag savedData = new CompoundTag();

    public static TravelerChairBindings get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_chairs");
    }

    @Nullable
    public Binding getForCharacter(UUID characterId) {
        return byCharacter.get(characterId);
    }

    @Nullable
    public Binding getAt(ResourceKey<Level> dimension, BlockPos pos) {
        return byChair.get(GlobalPos.of(dimension, pos));
    }

    public void bind(TravelerEntity traveler, BlockPos pos) {
        UUID characterId = traveler.getCharacterId().orElseThrow();
        Binding previous = byCharacter.remove(characterId);
        if (previous != null) {
            byChair.remove(previous.chair());
        }
        Binding binding = new Binding(characterId, traveler.getUUID(), traveler.ownerId().orElseThrow(),
                GlobalPos.of(traveler.level().dimension(), pos.immutable()));
        byCharacter.put(characterId, binding);
        byChair.put(binding.chair(), binding);
        setDirty();
    }

    public void unbind(Binding binding) {
        if (byCharacter.remove(binding.characterId(), binding)) {
            byChair.remove(binding.chair(), binding);
            setDirty();
        }
    }

    private static TravelerChairBindings load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerChairBindings data = new TravelerChairBindings();
        data.savedData = tag.copy();
        ListTag bindings = tag.getList("Bindings", Tag.TAG_COMPOUND);
        for (int index = 0; index < bindings.size(); index++) {
            CompoundTag entry = bindings.getCompound(index);
            GlobalPos chair = TravelerRevival.readPosition(entry);
            if (chair == null || !entry.hasUUID("CharacterId") || !entry.hasUUID("EntityUUID") || !entry.hasUUID("OwnerUUID")) {
                continue;
            }
            Binding binding = new Binding(entry.getUUID("CharacterId"), entry.getUUID("EntityUUID"),
                    entry.getUUID("OwnerUUID"), chair);
            if (!data.byCharacter.containsKey(binding.characterId()) && !data.byChair.containsKey(chair)) {
                data.byCharacter.put(binding.characterId(), binding);
                data.byChair.put(chair, binding);
            }
        }
        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.merge(savedData.copy());
        tag.putInt("DataVersion", Math.max(1, tag.getInt("DataVersion")));
        ListTag bindings = new ListTag();
        for (Binding binding : byCharacter.values()) {
            CompoundTag entry = TravelerBedBindings.writeBed(binding.chair());
            entry.putUUID("CharacterId", binding.characterId());
            entry.putUUID("EntityUUID", binding.entityId());
            entry.putUUID("OwnerUUID", binding.ownerId());
            bindings.add(entry);
        }
        tag.put("Bindings", bindings);
        return tag;
    }
}
