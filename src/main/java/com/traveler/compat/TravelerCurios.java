package com.traveler.compat;

import com.traveler.entity.TravelerEntity;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;

/**
 * Curios 为可选依赖：本类不直接引用 Curios 类型，实际接线在 {@link CuriosCompat}。
 * 未安装 Curios 时入口与面板隐藏，其余功能不受影响。
 */
public final class TravelerCurios {
    private TravelerCurios() {
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded("curios");
    }

    public static void register(IEventBus bus) {
        if (isLoaded()) {
            CuriosCompat.register(bus);
        }
    }

    public static void restoreAttributes(TravelerEntity traveler) {
        if (isLoaded() && !traveler.level().isClientSide) {
            CuriosCompat.restoreAttributes(traveler);
        }
    }

    public static void dropAll(TravelerEntity traveler) {
        if (isLoaded()) {
            CuriosCompat.dropAll(traveler);
        }
    }

    public static Layout layout(TravelerEntity traveler, int page, boolean cosmetics) {
        return isLoaded() && traveler != null && !traveler.level().isClientSide
                ? CuriosCompat.layout(traveler, page, cosmetics) : Layout.EMPTY;
    }

    public static List<?> inventoryKey(TravelerEntity traveler) {
        return isLoaded() && traveler != null && !traveler.level().isClientSide
                ? CuriosCompat.inventoryKey(traveler) : List.of();
    }

    public static void addDamagedEquipment(TravelerEntity traveler, List<ItemStack> damaged) {
        if (isLoaded() && !traveler.level().isClientSide) {
            CuriosCompat.addDamagedEquipment(traveler, damaged);
        }
    }

    public static Slot createSlot(TravelerEntity traveler, Entry entry, int x, int y, BooleanSupplier active) {
        return CuriosCompat.createSlot(traveler, entry, x, y, active);
    }

    public static void toggleRender(TravelerEntity traveler, Entry entry) {
        if (isLoaded()) {
            CuriosCompat.toggleRender(traveler, entry);
        }
    }

    public record Entry(String identifier, int index, boolean cosmetic, ResourceLocation icon,
            int stackLimit, boolean canToggleRender, boolean render, boolean active) {
        private void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeUtf(identifier, 256);
            buffer.writeVarInt(index);
            buffer.writeBoolean(cosmetic);
            buffer.writeResourceLocation(icon);
            buffer.writeVarInt(stackLimit);
            buffer.writeBoolean(canToggleRender);
            buffer.writeBoolean(render);
            buffer.writeBoolean(active);
        }

        private static Entry read(RegistryFriendlyByteBuf buffer) {
            return new Entry(buffer.readUtf(256), buffer.readVarInt(), buffer.readBoolean(),
                    buffer.readResourceLocation(), buffer.readVarInt(), buffer.readBoolean(),
                    buffer.readBoolean(), buffer.readBoolean());
        }
    }

    public record Layout(boolean available, int page, int pages, int columns, boolean cosmetics,
            boolean hasCosmetics, List<Entry> entries) {
        public static final Layout EMPTY = new Layout(false, 0, 1, 1, false, false, List.of());

        public Layout {
            entries = List.copyOf(entries);
        }

        public int panelWidth() {
            return Math.max(100, 14 + 18 * columns);
        }

        public void write(RegistryFriendlyByteBuf buffer) {
            buffer.writeBoolean(available);
            buffer.writeVarInt(page);
            buffer.writeVarInt(pages);
            buffer.writeVarInt(columns);
            buffer.writeBoolean(cosmetics);
            buffer.writeBoolean(hasCosmetics);
            buffer.writeVarInt(entries.size());
            for (Entry entry : entries) {
                entry.write(buffer);
            }
        }

        public static Layout read(RegistryFriendlyByteBuf buffer) {
            boolean available = buffer.readBoolean();
            int page = buffer.readVarInt();
            int pages = buffer.readVarInt();
            int columns = buffer.readVarInt();
            boolean cosmetics = buffer.readBoolean();
            boolean hasCosmetics = buffer.readBoolean();
            int count = buffer.readVarInt();
            if (count < 0 || count > 64) {
                throw new io.netty.handler.codec.DecoderException("Invalid companion Curios slot count");
            }
            List<Entry> entries = new java.util.ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                entries.add(Entry.read(buffer));
            }
            if (page < 0 || pages < 1 || page >= pages || columns < 1 || columns > 8) {
                throw new io.netty.handler.codec.DecoderException("Invalid companion Curios layout");
            }
            return new Layout(available, page, pages, columns, cosmetics, hasCosmetics, entries);
        }
    }
}
