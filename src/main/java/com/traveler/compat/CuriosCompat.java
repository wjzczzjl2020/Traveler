package com.traveler.compat;

import com.google.common.collect.Multimap;
import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.items.SlotItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import top.theillusivec4.curios.api.CuriosApi;
import top.theillusivec4.curios.api.CuriosCapability;
import top.theillusivec4.curios.api.SlotAttribute;
import top.theillusivec4.curios.api.SlotContext;
import top.theillusivec4.curios.api.event.CurioChangeEvent;
import top.theillusivec4.curios.api.type.ISlotType;
import top.theillusivec4.curios.api.type.capability.ICuriosItemHandler;
import top.theillusivec4.curios.api.type.inventory.ICurioStacksHandler;
import top.theillusivec4.curios.api.type.inventory.IDynamicStackHandler;
import top.theillusivec4.curios.common.CuriosConfig;
import top.theillusivec4.curios.common.capability.CurioInventoryCapability;
import top.theillusivec4.curios.common.capability.CurioItemHandler;
import top.theillusivec4.curios.common.data.CuriosEntityManager;
import top.theillusivec4.curios.common.inventory.CurioStacksHandler;
import top.theillusivec4.curios.common.network.server.sync.SPacketSyncCurios;
import top.theillusivec4.curios.common.network.server.sync.SPacketSyncRender;

public final class CuriosCompat {
    private CuriosCompat() {
    }

    public static void register(IEventBus bus) {
        bus.addListener(CuriosCompat::registerCapabilities);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CuriosCompat::addReloadListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CuriosCompat::onDatapackSync);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        // An empty player layout must still expose the attachment so removed slots can be emptied.
        event.registerEntity(CuriosCapability.INVENTORY, TravelerRegistries.TRAVELER.get(),
                (traveler, context) -> new CurioInventoryCapability(traveler));
        event.registerEntity(CuriosCapability.ITEM_HANDLER, TravelerRegistries.TRAVELER.get(),
                (traveler, context) -> new CurioItemHandler(traveler));
    }

    public static void installClientManager() {
        CuriosEntityManager.CLIENT = new TravelerEntitySlotsManager();
    }

    private static void addReloadListener(AddReloadListenerEvent event) {
        // The inherited loader owns its map, including the fields used by Curios' static sync packets.
        CuriosEntityManager.SERVER = new TravelerEntitySlotsManager();
        event.addListener(CuriosEntityManager.SERVER);
    }

    private static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() != null) {
            return;
        }
        for (ServerLevel level : event.getPlayerList().getServer().getAllLevels()) {
            for (Entity entity : level.getAllEntities()) {
                if (entity instanceof TravelerEntity traveler && traveler.isAlive()) {
                    refreshInventory(traveler);
                }
            }
        }
    }

    private static void refreshInventory(TravelerEntity traveler) {
        CuriosApi.getCuriosInventory(traveler).ifPresent(handler -> {
            // Settle pending resizes first; a stale snapshot could otherwise restore already-returned items.
            for (ICurioStacksHandler slots : handler.getCurios().values()) {
                slots.getStacks();
                slots.getCosmeticStacks();
                slots.update();
            }
            handler.handleInvalidStacks();
            Tag saved = handler.writeTag().copy();
            List<Equipped> applied = new ArrayList<>();
            List<IDynamicStackHandler> inventories = new ArrayList<>();
            handler.getCurios().forEach((identifier, slots) -> {
                IDynamicStackHandler stacks = slots.getStacks();
                inventories.add(stacks);
                inventories.add(slots.getCosmeticStacks());
                for (int index = 0; index < stacks.getSlots(); index++) {
                    ItemStack appliedStack = stacks.getStackInSlot(index);
                    if (!appliedStack.isEmpty() && isActive(slots, index)) {
                        applied.add(new Equipped(new SlotContext(identifier, traveler, index, false,
                                isRendered(slots, index)), appliedStack));
                    }
                }
            });
            for (IDynamicStackHandler stacks : inventories) {
                for (int index = 0; index < stacks.getSlots(); index++) {
                    stacks.setStackInSlot(index, ItemStack.EMPTY);
                }
            }
            for (Equipped equipped : applied) {
                SlotContext context = equipped.context();
                modifiers(context, equipped.stack()).forEach((attribute, modifier) -> {
                    if (!(attribute.value() instanceof SlotAttribute)) {
                        var instance = traveler.getAttribute(attribute);
                        if (instance != null) {
                            instance.removeModifier(modifier.id());
                        }
                    }
                });
                NeoForge.EVENT_BUS.post(new CurioChangeEvent(traveler, context.identifier(),
                        context.index(), equipped.stack(), ItemStack.EMPTY));
                CuriosApi.getCurio(equipped.stack()).ifPresent(curio ->
                        curio.onUnequip(context, ItemStack.EMPTY));
            }
            handler.readTag(saved);
            // readTag only stages the data; reset() performs the rebuild against the new slot layout.
            handler.reset();
            restoreAttributes(traveler);
            CuriosApi.getCuriosInventory(traveler).ifPresent(refreshed -> {
                refreshed.handleInvalidStacks();
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(traveler,
                        new SPacketSyncCurios(traveler.getId(), refreshed.getCurios()));
            });
            traveler.setHealth(Math.min(traveler.getHealth(), traveler.getMaxHealth()));
        });
    }

    private static boolean isActive(ICurioStacksHandler slots, int index) {
        NonNullList<Boolean> activeStates = slots.getActiveStates();
        return activeStates.isEmpty() || activeStates.size() > index && activeStates.get(index);
    }

    private static boolean isRendered(ICurioStacksHandler slots, int index) {
        NonNullList<Boolean> renders = slots.getRenders();
        return renders.isEmpty() || renders.size() > index && renders.get(index);
    }

    private static Multimap<Holder<Attribute>, AttributeModifier> modifiers(SlotContext context, ItemStack stack) {
        return CuriosApi.getAttributeModifiers(context, CuriosApi.getSlotId(context), stack);
    }

    public static void restoreAttributes(TravelerEntity traveler) {
        CuriosApi.getCuriosInventory(traveler).ifPresent(handler -> {
            protectInventories(handler);
            handler.getCurios().forEach((identifier, slots) -> {
                IDynamicStackHandler stacks = slots.getStacks();
                if (!slots.hasCosmetic()) {
                    IDynamicStackHandler cosmetics = slots.getCosmeticStacks();
                    for (int index = 0; index < cosmetics.getSlots(); index++) {
                        ItemStack stack = cosmetics.getStackInSlot(index);
                        if (!stack.isEmpty()) {
                            cosmetics.setStackInSlot(index, ItemStack.EMPTY);
                            handler.loseInvalidStack(stack);
                        }
                    }
                }
                for (int index = 0; index < stacks.getSlots(); index++) {
                    if (!isActive(slots, index)) {
                        continue;
                    }
                    ItemStack stack = stacks.getStackInSlot(index);
                    if (!stack.isEmpty()) {
                        SlotContext context = new SlotContext(identifier, traveler, index, false,
                                isRendered(slots, index));
                        modifiers(context, stack).forEach((attribute, modifier) -> {
                            if (!(attribute.value() instanceof SlotAttribute)) {
                                var instance = traveler.getAttribute(attribute);
                                if (instance != null) {
                                    instance.addOrUpdateTransientModifier(modifier);
                                }
                            }
                        });
                    }
                }
            });
        });
    }

    public static void dropAll(TravelerEntity traveler) {
        CuriosApi.getCuriosInventory(traveler).ifPresent(handler -> {
            handler.handleInvalidStacks();
            handler.getCurios().values().forEach(slots -> {
                dropStacks(traveler, slots.getStacks());
                dropStacks(traveler, slots.getCosmeticStacks());
            });
        });
    }

    private static void dropStacks(TravelerEntity traveler, IDynamicStackHandler stacks) {
        for (int index = 0; index < stacks.getSlots(); index++) {
            ItemStack stack = stacks.getStackInSlot(index);
            stacks.setStackInSlot(index, ItemStack.EMPTY);
            if (!stack.isEmpty()) {
                traveler.spawnAtLocation(stack);
            }
        }
    }

    public static void addDamagedEquipment(TravelerEntity traveler, List<ItemStack> damaged) {
        CuriosApi.getCuriosInventory(traveler).ifPresent(handler ->
                handler.getCurios().values().forEach(slots -> {
                    IDynamicStackHandler stacks = slots.getStacks();
                    for (int index = 0; index < stacks.getSlots(); index++) {
                        ItemStack stack = stacks.getStackInSlot(index);
                        if (isActive(slots, index) && stack.isDamageableItem() && stack.isDamaged()) {
                            damaged.add(stack);
                        }
                    }
                }));
    }

    public static List<?> inventoryKey(TravelerEntity traveler) {
        return CuriosApi.getCuriosInventory(traveler)
                .map(handler -> handler.getCurios().values().stream()
                        .map(ICurioStacksHandler::getStacks).toList())
                .orElse(List.of());
    }

    public static TravelerCurios.Layout layout(TravelerEntity traveler, int page, boolean cosmetics) {
        ICuriosItemHandler handler = CuriosApi.getCuriosInventory(traveler).orElse(null);
        if (handler == null) {
            return TravelerCurios.Layout.EMPTY;
        }
        int perPage = CuriosConfig.SERVER.maxSlotsPerPage.get();
        int visible = handler.getVisibleSlots();
        int pages = Math.max(1, (visible + perPage - 1) / perPage);
        int selected = Math.clamp(page, 0, pages - 1);
        int count = Math.min(perPage, visible - selected * perPage);
        int columns = count == 0 ? 1 : Math.clamp((count + 7) / 8,
                Math.min(count, CuriosConfig.SERVER.minimumColumns.get()), 8);
        boolean hasCosmetics = handler.getCurios().values().stream().anyMatch(ICurioStacksHandler::hasCosmetic);
        boolean showCosmetics = cosmetics && hasCosmetics;
        List<TravelerCurios.Entry> entries = new ArrayList<>();
        int ordinal = 0;
        for (var row : handler.getCurios().entrySet()) {
            ICurioStacksHandler slots = row.getValue();
            if (!slots.isVisible()) {
                continue;
            }
            for (int index = 0; index < slots.getSlots(); index++) {
                if (ordinal >= selected * perPage && ordinal < (selected + 1) * perPage) {
                    boolean cosmetic = showCosmetics && slots.hasCosmetic();
                    ResourceLocation icon = cosmetic
                            ? ResourceLocation.fromNamespaceAndPath("curios", "slot/empty_cosmetic_slot")
                            : CuriosApi.getSlot(row.getKey(), traveler.level()).map(ISlotType::getIcon).orElseThrow();
                    IDynamicStackHandler stacks = cosmetic ? slots.getCosmeticStacks() : slots.getStacks();
                    entries.add(new TravelerCurios.Entry(row.getKey(), index, cosmetic, icon, stacks.getSlotLimit(index),
                            slots.canToggleRendering(), isRendered(slots, index), isActive(slots, index)));
                }
                ordinal++;
            }
        }
        return new TravelerCurios.Layout(true, selected, pages, columns, showCosmetics, hasCosmetics, entries);
    }

    public static Slot createSlot(TravelerEntity traveler, TravelerCurios.Entry entry, int x, int y,
            BooleanSupplier active) {
        ICurioStacksHandler slots = CuriosApi.getCuriosInventory(traveler)
                .flatMap(handler -> handler.getStacksHandler(entry.identifier())).orElse(null);
        if (slots == null) {
            throw new IllegalStateException("Curios slot type disappeared: " + entry.identifier());
        }
        IDynamicStackHandler stacks = entry.cosmetic() ? slots.getCosmeticStacks() : slots.getStacks();
        return new SlotItemHandler(stacks, entry.index(), x, y) {
            private boolean current() {
                return active.getAsBoolean() && CuriosApi.getCuriosInventory(traveler)
                        .flatMap(handler -> handler.getStacksHandler(entry.identifier()))
                        .filter(value -> value == slots && entry.index() < value.getSlots()).isPresent();
            }

            @Override
            public boolean isActive() {
                return current();
            }

            @Override
            public boolean mayPlace(ItemStack stack) {
                return current() && super.mayPlace(stack);
            }

            @Override
            public boolean mayPickup(Player player) {
                return current() && super.mayPickup(player);
            }

            @Override
            public void setByPlayer(ItemStack stack, ItemStack previous) {
                super.setByPlayer(stack, previous);
                if (!stack.isEmpty() && !ItemStack.matches(stack, previous)) {
                    SlotContext context = new SlotContext(entry.identifier(), traveler, entry.index(),
                            entry.cosmetic(), entry.render());
                    CuriosApi.getCurio(stack).ifPresent(curio -> curio.onEquipFromUse(context));
                }
            }
        }.setBackground(InventoryMenu.BLOCK_ATLAS, entry.icon());
    }

    public static void toggleRender(TravelerEntity traveler, TravelerCurios.Entry entry) {
        CuriosApi.getCuriosInventory(traveler)
                .flatMap(handler -> handler.getStacksHandler(entry.identifier()))
                .ifPresent(slots -> {
                    NonNullList<Boolean> renders = slots.getRenders();
                    if (entry.index() < 0 || entry.index() >= renders.size()) {
                        return;
                    }
                    boolean render = !renders.get(entry.index());
                    renders.set(entry.index(), render);
                    PacketDistributor.sendToPlayersTrackingEntityAndSelf(traveler,
                            new SPacketSyncRender(traveler.getId(), entry.identifier(), entry.index(), render));
                });
    }

    private static void protectInventories(ICuriosItemHandler handler) {
        Map<String, ICurioStacksHandler> replacement = new LinkedHashMap<>();
        boolean changed = false;
        for (var row : handler.getCurios().entrySet()) {
            ICurioStacksHandler original = row.getValue();
            if (original instanceof CompanionStacks || original.getClass() != CurioStacksHandler.class) {
                replacement.put(row.getKey(), original);
                continue;
            }
            var state = original.serializeNBT();
            int size = state.getCompound("Stacks").getInt("Size");
            int baseSize = state.contains("SavedBaseSize") ? state.getInt("SavedBaseSize") : size;
            CompanionStacks protectedSlots = new CompanionStacks(handler, row.getKey(), size,
                    baseSize, original);
            protectedSlots.deserializeNBT(state);
            // Leave previousStacks empty so Curios applies attributes and fires onEquip once on the
            // next tick, exactly as it does for a freshly deserialized native handler. Never query the
            // old handler here: that would trigger its pending resize and could hand out stacks twice.
            replacement.put(row.getKey(), protectedSlots);
            changed = true;
        }
        if (changed) {
            handler.setCurios(replacement);
            // Curios compares stacks handlers by identifier, so stale instances must be dropped explicitly.
            handler.getUpdatingInventories().clear();
            handler.getUpdatingInventories().addAll(replacement.values());
        }
    }

    private static final class CompanionStacks extends CurioStacksHandler {
        private final ICuriosItemHandler inventory;
        private final IDynamicStackHandler cosmetics;
        private final int baseSize;
        private boolean updating;
        private int deferredTick = -1;

        private CompanionStacks(ICuriosItemHandler inventory, String identifier, int size, int baseSize,
                ICurioStacksHandler original) {
            super(inventory, identifier, size, original.isVisible(), original.hasCosmetic(),
                    original.canToggleRendering(), original.getDropRule());
            this.inventory = inventory;
            this.baseSize = baseSize;
            cosmetics = super.getCosmeticStacks();
        }

        @Override
        public void clearCachedModifiers() {
            super.clearCachedModifiers();
            // Native defers one tick after clearing cached modifiers; the private tick marker cannot be
            // read, so mirror it here or the extra slots would be resized away before being re-applied.
            deferredTick = wearerTick();
        }

        private int wearerTick() {
            var wearer = inventory.getWearer();
            return wearer == null ? -1 : wearer.tickCount;
        }

        @Override
        public void update() {
            if (updating || deferredTick >= 0 && deferredTick == wearerTick()) {
                return;
            }
            if (cosmetics == null) {
                super.update();
                return;
            }
            updating = true;
            List<Overflow> overflow = new ArrayList<>();
            try {
                double size = baseSize;
                for (AttributeModifier modifier : getModifiersByOperation(AttributeModifier.Operation.ADD_VALUE)) {
                    size += modifier.amount();
                }
                for (AttributeModifier modifier : getModifiersByOperation(AttributeModifier.Operation.ADD_MULTIPLIED_BASE)) {
                    size += baseSize * modifier.amount();
                }
                for (AttributeModifier modifier : getModifiersByOperation(AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL)) {
                    size *= modifier.amount();
                }
                // Curios 9.6.1 truncates cosmetic stacks without returning their overflow.
                for (int index = (int) Math.max(0, size); index < cosmetics.getSlots(); index++) {
                    ItemStack stack = cosmetics.getStackInSlot(index);
                    if (!stack.isEmpty()) {
                        overflow.add(new Overflow(index, stack));
                        cosmetics.setStackInSlot(index, ItemStack.EMPTY);
                    }
                }
                super.update();
            } finally {
                for (Overflow entry : overflow) {
                    if (entry.index() < cosmetics.getSlots() && cosmetics.getStackInSlot(entry.index()).isEmpty()) {
                        cosmetics.setStackInSlot(entry.index(), entry.stack());
                    } else {
                        inventory.loseInvalidStack(entry.stack());
                    }
                }
                updating = false;
            }
        }
    }

    private record Overflow(int index, ItemStack stack) {
    }

    private record Equipped(SlotContext context, ItemStack stack) {
    }

    private static final class TravelerEntitySlotsManager extends CuriosEntityManager {
        @Override
        public Map<String, ISlotType> getEntitySlots(EntityType<?> type) {
            return super.getEntitySlots(type == TravelerRegistries.TRAVELER.get() ? EntityType.PLAYER : type);
        }
    }
}
