package com.traveler.entity;

import com.traveler.block.HighbackChairBlock;
import java.util.HashMap;
import java.util.List;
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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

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

    /** 椅子方块被破坏时立即解除绑定。 */
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled() || !(event.getLevel() instanceof ServerLevel level)) return;
        BlockPos base = HighbackChairBlock.basePos(level, event.getPos());
        if (base == null) return;
        TravelerChairBindings data = get(level);
        Binding binding = data.getAt(level.dimension(), base);
        if (binding == null) return;
        data.unbind(binding);
        notifyCompanion(level, binding);
    }

    /** 定期检查已加载区块中的绑定椅子，椅子已不存在时自动解除绑定并让同伴离开椅子。 */
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (Math.floorMod(server.overworld().getGameTime(), 20L) != 0) return;
        TravelerChairBindings data = get(server.overworld());
        if (data.byCharacter.isEmpty()) return;
        for (Binding binding : List.copyOf(data.byCharacter.values())) {
            ServerLevel level = server.getLevel(binding.chair().dimension());
            if (level == null) continue;
            BlockPos base = binding.chair().pos();
            if (!TravelerBedBindings.isLoaded(level, base)) continue;
            if (base.equals(HighbackChairBlock.basePos(level, base))) continue;
            data.unbind(binding);
            notifyCompanion(level, binding);
        }
    }

    private static void notifyCompanion(ServerLevel level, Binding binding) {
        if (level.getEntity(binding.entityId()) instanceof TravelerEntity companion
                && companion.getCharacterId().filter(binding.characterId()::equals).isPresent()
                && companion.ownerId().filter(binding.ownerId()::equals).isPresent()) {
            companion.getLeisure().onOwnerCommand();
            companion.getNavigation().stop();
            TravelerRoster.recordAlive(companion);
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
