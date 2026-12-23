package com.traveler.entity;

import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Tracks names and skin ids already handed out so a new companion never repeats one.
 * Entries are stored as strings rather than pool indices so editing the resource pools
 * cannot silently rebind an old record to a different name or skin.
 */
public final class TravelerIdentityUsage extends SavedData {
    private static final Factory<TravelerIdentityUsage> FACTORY =
            new Factory<>(TravelerIdentityUsage::new, TravelerIdentityUsage::load);
    private final Set<String> names = new HashSet<>();
    private final Set<String> skins = new HashSet<>();

    public static TravelerIdentityUsage get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, "traveler_used_identities");
    }

    public boolean nameUsed(String name) {
        return names.contains(name);
    }

    public boolean skinUsed(String skinId) {
        return skins.contains(skinId);
    }

    public void record(String name, String skinId) {
        boolean changed = names.add(name);
        changed |= skins.add(skinId);
        if (changed) {
            setDirty();
        }
    }

    private static TravelerIdentityUsage load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerIdentityUsage data = new TravelerIdentityUsage();
        read(tag.getList("Names", Tag.TAG_STRING), data.names);
        read(tag.getList("Skins", Tag.TAG_STRING), data.skins);
        return data;
    }

    private static void read(ListTag list, Set<String> target) {
        for (int index = 0; index < list.size(); index++) {
            String value = list.getString(index);
            if (!value.isEmpty()) {
                target.add(value);
            }
        }
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.put("Names", write(names));
        tag.put("Skins", write(skins));
        return tag;
    }

    private static ListTag write(Set<String> source) {
        ListTag list = new ListTag();
        for (String value : source) {
            list.add(net.minecraft.nbt.StringTag.valueOf(value));
        }
        return list;
    }
}
