package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TridentItem;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.ItemAbilities;

public final class TravelerWorkInventory {
    public enum StorageResult {
        READY, FULL, MISSING, UNAVAILABLE, NO_TOOL, NO_SPARE, OLD_TOOL_BLOCKED, NO_SUPPLIES, CARRY_FULL
    }

    private final TravelerEntity traveler;
    private final int[] cargo = new int[27];
    private final int[] kitchen = new int[27];
    private final int[] observedCounts = new int[27];
    private final ItemStack[] observedStacks = new ItemStack[27];
    private final Item[] observedItems = new Item[27];
    private final DataComponentMap[] observedComponents = new DataComponentMap[27];
    private final Map<Item, Integer> reservations = new HashMap<>();
    private boolean changing;
    private int combatSlot = -1;
    private String combatSignature = "";
    private int workSlot = -1;

    public TravelerWorkInventory(TravelerEntity traveler) {
        this.traveler = traveler;
        rememberSlots();
        traveler.getSupplies().addListener(container -> {
            if (!changing) {
                reconcileCargo();
            }
        });
    }

    public CompoundTag save() {
        reconcileCargo();
        CompoundTag tag = new CompoundTag();
        ListTag products = new ListTag();
        for (int slot = 0; slot < cargo.length; slot++) {
            if (cargo[slot] > 0) {
                CompoundTag product = new CompoundTag();
                product.putInt("Slot", slot);
                product.putInt("Count", cargo[slot]);
                product.putInt("Observed", observedCounts[slot]);
                product.putString("Signature", signature(supplies().getItem(slot)));
                products.add(product);
            }
        }
        tag.put("Cargo", products);
        ListTag ingredients = new ListTag();
        for (int slot = 0; slot < kitchen.length; slot++) {
            if (kitchen[slot] <= 0) continue;
            CompoundTag entry = new CompoundTag();
            entry.putInt("Slot", slot);
            entry.putInt("Count", kitchen[slot]);
            entry.putString("Signature", signature(supplies().getItem(slot)));
            ingredients.add(entry);
        }
        tag.put("Kitchen", ingredients);
        ListTag reserved = new ListTag();
        reservations.forEach((item, count) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("Item", BuiltInRegistries.ITEM.getKey(item).toString());
            entry.putInt("Count", count);
            reserved.add(entry);
        });
        tag.put("Reservations", reserved);
        tag.putInt("CombatSlot", combatSlot);
        tag.putString("CombatSignature", combatSignature);
        tag.putInt("WorkSlot", workSlot);
        return tag;
    }

    public void load(CompoundTag tag) {
        reservations.clear();
        java.util.Arrays.fill(cargo, 0);
        java.util.Arrays.fill(kitchen, 0);
        rememberSlots();
        ListTag products = tag.getList("Cargo", Tag.TAG_COMPOUND);
        for (int index = 0; index < products.size(); index++) {
            CompoundTag product = products.getCompound(index);
            int slot = product.getInt("Slot");
            if (slot >= 0 && slot < cargo.length && product.getInt("Observed") == observedCounts[slot]
                    && product.getString("Signature").equals(signature(supplies().getItem(slot)))) {
                cargo[slot] = Math.clamp(product.getInt("Count"), 0, observedCounts[slot]);
            }
        }
        ListTag ingredients = tag.getList("Kitchen", Tag.TAG_COMPOUND);
        for (int index = 0; index < ingredients.size(); index++) {
            CompoundTag entry = ingredients.getCompound(index);
            int slot = entry.getInt("Slot");
            if (slot >= 0 && slot < kitchen.length
                    && entry.getString("Signature").equals(signature(supplies().getItem(slot)))) {
                kitchen[slot] = Math.clamp(entry.getInt("Count"), 0, observedCounts[slot] - cargo[slot]);
            }
        }
        ListTag reserved = tag.getList("Reservations", Tag.TAG_COMPOUND);
        for (int index = 0; index < reserved.size(); index++) {
            CompoundTag entry = reserved.getCompound(index);
            ResourceLocation id = ResourceLocation.tryParse(entry.getString("Item"));
            if (id != null && BuiltInRegistries.ITEM.containsKey(id) && entry.getInt("Count") > 0) {
                reservations.put(BuiltInRegistries.ITEM.get(id), entry.getInt("Count"));
            }
        }
        combatSlot = tag.contains("CombatSlot") ? tag.getInt("CombatSlot") : -1;
        combatSignature = tag.getString("CombatSignature");
        workSlot = tag.contains("WorkSlot") ? tag.getInt("WorkSlot") : -1;
    }

    public int cargoPercent() {
        reconcileCargo();
        int occupied = 0;
        int capacity = 0;
        for (int slot = 0; slot < cargo.length; slot++) {
            int amount = transferableCargo(slot);
            if (amount > 0) {
                occupied++;
                capacity++;
            } else if (supplies().getItem(slot).isEmpty()) {
                capacity++;
            }
        }
        return capacity == 0 ? 100 : (occupied * 100 + capacity - 1) / capacity;
    }

    public boolean hasCargo() {
        reconcileCargo();
        for (int slot = 0; slot < cargo.length; slot++) {
            if (transferableCargo(slot) > 0) {
                return true;
            }
        }
        return false;
    }

    /** 27 格补给背包中已有物品的格数（包含采集物与随身物资）。 */
    public int occupiedSlots() {
        reconcileCargo();
        int occupied = 0;
        for (int slot = 0; slot < cargo.length; slot++) {
            if (!supplies().getItem(slot).isEmpty()) {
                occupied++;
            }
        }
        return occupied;
    }

    public boolean canFit(List<ItemStack> stacks) {
        List<ItemStack> simulation = new ArrayList<>(cargo.length);
        for (int slot = 0; slot < cargo.length; slot++) {
            simulation.add(supplies().getItem(slot).copy());
        }
        for (ItemStack stack : stacks) {
            int remaining = stack.getCount();
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int slot = 0; slot < simulation.size() && remaining > 0; slot++) {
                    ItemStack current = simulation.get(slot);
                    if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                            : !current.isEmpty()) {
                        continue;
                    }
                    int moved = Math.min(remaining, supplies().getMaxStackSize(stack) - current.getCount());
                    if (moved > 0) {
                        if (current.isEmpty()) {
                            simulation.set(slot, stack.copyWithCount(moved));
                        } else {
                            current.grow(moved);
                        }
                        remaining -= moved;
                    }
                }
            }
            if (remaining > 0) {
                return false;
            }
        }
        return true;
    }

    public boolean collect(List<ItemStack> stacks) {
        if (traveler.level().isClientSide || !canFit(stacks)) {
            return false;
        }
        reconcileCargo();
        changing = true;
        try {
            for (ItemStack stack : stacks) {
                int remaining = stack.getCount();
                for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                    for (int slot = 0; slot < cargo.length && remaining > 0; slot++) {
                        ItemStack current = supplies().getItem(slot);
                        if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                                : !current.isEmpty()) {
                            continue;
                        }
                        int moved = Math.min(remaining, supplies().getMaxStackSize(stack) - current.getCount());
                        if (moved > 0) {
                            if (current.isEmpty()) {
                                supplies().setItem(slot, stack.copyWithCount(moved));
                            } else {
                                current.grow(moved);
                            }
                            cargo[slot] += moved;
                            remaining -= moved;
                        }
                    }
                }
            }
            supplies().setChanged();
            rememberSlots();
            return true;
        } finally {
            changing = false;
        }
    }

    public boolean commit(List<ItemStack> stacks, BooleanSupplier worldChange) {
        if (traveler.level().isClientSide) {
            return false;
        }
        reconcileCargo();
        List<ItemStack> before = new ArrayList<>(cargo.length);
        for (int slot = 0; slot < cargo.length; slot++) {
            before.add(supplies().getItem(slot).copy());
        }
        int[] previousCargo = cargo.clone();
        Map<Item, Integer> previousReservations = new HashMap<>(reservations);
        if (!collect(stacks)) {
            return false;
        }
        boolean committed = false;
        try {
            // Drops are already carried; a failed callback must leave the world unchanged.
            committed = worldChange.getAsBoolean();
            return committed;
        } finally {
            if (!committed) {
                changing = true;
                try {
                    reservations.clear();
                    reservations.putAll(previousReservations);
                    for (int slot = 0; slot < cargo.length; slot++) {
                        supplies().setItem(slot, before.get(slot));
                        cargo[slot] = previousCargo[slot];
                    }
                    supplies().setChanged();
                    rememberSlots();
                } finally {
                    changing = false;
                }
            }
        }
    }

    public boolean isStorageAvailable(BlockPos storage) {
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)) {
            return false;
        }
        return storageForWork(storage) != null;
    }

    @Nullable
    private Container storageForWork(BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)) return null;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.dimension().equals(level.dimension().location())
                || !view.storage().equals(pos) && !((profession() == Profession.RANCHER || profession() == Profession.CHEF)
                        && pos.equals(view.settings().mealOutput()))) return null;
        if ((profession() == Profession.RANCHER || profession() == Profession.CHEF) && !view.error().isEmpty()) return null;
        if (profession() == Profession.BLACKSMITH
                && level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity) return null;
        return storageContainer(level, pos);
    }

    public StorageResult serviceStorage(BlockPos storage) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isAlive()
                || !TravelerWorksites.canWork(traveler)) {
            return StorageResult.UNAVAILABLE;
        }
        TravelerWorksites.View binding = TravelerWorksites.view(traveler);
        if (binding == null || !binding.dimension().equals(level.dimension().location())
                || !binding.storage().equals(storage)
                    && !((profession() == Profession.RANCHER || profession() == Profession.CHEF) && storage.equals(binding.settings().mealOutput()))) {
            return StorageResult.MISSING;
        }
        if (!TravelerWorksites.contains(traveler, storage)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || traveler.distanceToSqr(Vec3.atCenterOf(storage)) > 9.0) {
            return StorageResult.UNAVAILABLE;
        }
        Container container = storageForWork(storage);
        if (container == null) {
            return StorageResult.MISSING;
        }
        reconcileCargo();
        changing = true;
        try {
            for (int slot = 0; slot < cargo.length; slot++) {
                unloadSlot(container, slot);
            }
            rememberSlots();
        } finally {
            changing = false;
        }
        if (hasCargo()) {
            return StorageResult.FULL;
        }
        if (profession() == Profession.RANCHER || profession() == Profession.CHEF
                || profession() == Profession.BLACKSMITH || profession() == Profession.ALCHEMIST) return StorageResult.READY;
        if (equipForWork()) {
            return replenish(container);
        }
        int spare = findStorageTool(container);
        boolean replacing = findWorkTool(true) >= 0 || isWorkTool(traveler.getMainHandItem());
        if (spare < 0) {
            return replacing ? StorageResult.NO_SPARE : StorageResult.NO_TOOL;
        }
        equipWorkTool(true);
        ItemStack old = traveler.getMainHandItem();
        int empty = firstEmptySlot();
        if (!old.isEmpty() && empty < 0 && (!isWorkTool(old) || !canStore(container, old))) {
            return StorageResult.OLD_TOOL_BLOCKED;
        }
        changing = true;
        try {
            if (!old.isEmpty()) {
                traveler.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
                if (empty >= 0) {
                    supplies().setItem(empty, old);
                    cargo[empty] = 0;
                    if (isWeapon(old) && !isWorkTool(old)) {
                        combatSlot = empty;
                        combatSignature = signature(old);
                    }
                } else {
                    store(container, old);
                }
            }
            ItemStack replacement = container.removeItem(spare, 1);
            traveler.setItemSlot(EquipmentSlot.MAINHAND, replacement);
            container.setChanged();
            supplies().setChanged();
            rememberSlots();
        } finally {
            changing = false;
        }
        return replenish(container);
    }

    public boolean needsSupplies() {
        for (var entry : reservations.entrySet()) {
            if (carriedCount(entry.getKey()) < entry.getValue()) return true;
        }
        return false;
    }

    public int carriedCount(Item item) {
        int count = 0;
        for (int slot = 0; slot < cargo.length; slot++) {
            ItemStack stack = supplies().getItem(slot);
            if (stack.is(item)) count += stack.getCount();
        }
        return count;
    }

    public boolean consumeSeed(Item item, ItemStack preferred) {
        if (traveler.level().isClientSide || carriedCount(item) < 1) {
            return false;
        }
        reconcileCargo();
        changing = true;
        try {
            for (int pass = 0; pass < 2; pass++) {
                for (int slot = 0; slot < cargo.length; slot++) {
                    ItemStack stack = supplies().getItem(slot);
                    if (!stack.is(item) || pass == 0
                            && (cargo[slot] <= 0 || preferred.isEmpty()
                            || !ItemStack.isSameItemSameComponents(stack, preferred))) {
                        continue;
                    }
                    supplies().removeItem(slot, 1);
                    cargo[slot] = Math.max(0, cargo[slot] - 1);
                    reserve(item, Math.min(1, carriedCount(item)));
                    supplies().setChanged();
                    rememberSlots();
                    return true;
                }
            }
            return false;
        } finally {
            changing = false;
        }
    }

    private StorageResult replenish(Container container) {
        for (var entry : reservations.entrySet()) {
            int missing = entry.getValue() - carriedCount(entry.getKey());
            for (int slot = 0; slot < container.getContainerSize() && missing > 0; slot++) {
                ItemStack source = container.getItem(slot);
                if (!source.is(entry.getKey())) continue;
                int capacity = 0;
                for (int index = 0; index < cargo.length; index++) {
                    ItemStack current = supplies().getItem(index);
                    if (current.isEmpty() || ItemStack.isSameItemSameComponents(current, source)) {
                        capacity += Math.max(0, supplies().getMaxStackSize(source) - current.getCount());
                    }
                }
                int amount = Math.min(Math.min(missing, source.getCount()), capacity);
                if (amount <= 0) return StorageResult.CARRY_FULL;
                ItemStack moved = container.removeItem(slot, amount);
                collect(List.of(moved));
                missing -= moved.getCount();
                container.setChanged();
            }
            if (missing > 0) return StorageResult.NO_SUPPLIES;
        }
        return StorageResult.READY;
    }

    public int emptyCarrySlots() {
        int count = 0;
        for (int slot = 0; slot < cargo.length; slot++) {
            if (supplies().getItem(slot).isEmpty()) count++;
        }
        return count;
    }

    public BlockPos outputStorage(BlockPos mainStorage) {
        if ((profession() == Profession.RANCHER || profession() == Profession.CHEF)) {
            var view = TravelerWorksites.view(traveler);
            if (view != null && view.settings().mealOutput() != null) return view.settings().mealOutput();
        }
        return mainStorage;
    }

    public boolean canStoreRanchOutputs(BlockPos pos, List<ItemStack> probe, int requiredEmptySlots) {
        reconcileCargo();
        List<ItemStack> deliveries = new ArrayList<>();
        for (int slot = 0; slot < cargo.length; slot++) {
            int amount = transferableCargo(slot);
            if (amount > 0) deliveries.add(supplies().getItem(slot).copyWithCount(amount));
        }
        deliveries.addAll(probe);
        return canStoreOutputs(pos, deliveries, requiredEmptySlots);
    }

    boolean canStoreOutputs(BlockPos pos, List<ItemStack> stacks, int requiredEmptySlots) {
        Container container = storageForWork(pos);
        if (container == null) return false;
        List<ItemStack> simulation = new ArrayList<>(container.getContainerSize());
        for (int slot = 0; slot < container.getContainerSize(); slot++) simulation.add(container.getItem(slot).copy());
        for (ItemStack stack : stacks) {
            int remaining = stack.getCount();
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int slot = 0; slot < simulation.size() && remaining > 0; slot++) {
                    ItemStack current = simulation.get(slot);
                    if (!container.canPlaceItem(slot, stack)
                            || (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                                    : !current.isEmpty())) continue;
                    int moved = Math.min(remaining, container.getMaxStackSize(stack) - current.getCount());
                    if (moved <= 0) continue;
                    if (current.isEmpty()) simulation.set(slot, stack.copyWithCount(moved));
                    else current.grow(moved);
                    remaining -= moved;
                }
            }
            if (remaining > 0) return false;
        }
        return requiredEmptySlots == 0 || simulation.stream().filter(ItemStack::isEmpty).count() >= requiredEmptySlots;
    }

    public int matchingSupplies(Predicate<ItemStack> predicate) {
        int count = 0;
        for (int slot = 0; slot < cargo.length; slot++) {
            ItemStack stack = supplies().getItem(slot);
            if (!stack.isEmpty() && predicate.test(stack)) count += stack.getCount();
        }
        return count;
    }

    public void reserveMatching(Predicate<ItemStack> predicate, int amount) {
        reservations.clear();
        for (int slot = 0; slot < cargo.length && amount > 0; slot++) {
            ItemStack stack = supplies().getItem(slot);
            if (stack.isEmpty() || !predicate.test(stack)) continue;
            int count = Math.min(amount, stack.getCount());
            reservations.merge(stack.getItem(), count, Integer::sum);
            amount -= count;
        }
    }

    public boolean consumeSupply(Predicate<ItemStack> predicate) {
        if (traveler.level().isClientSide) return false;
        reconcileCargo();
        changing = true;
        try {
            for (int slot = 0; slot < cargo.length; slot++) {
                ItemStack stack = supplies().getItem(slot);
                if (stack.isEmpty() || !predicate.test(stack)) continue;
                Item item = stack.getItem();
                supplies().removeItem(slot, 1);
                cargo[slot] = Math.max(0, cargo[slot] - 1);
                reserve(item, Math.max(0, reservedCount(item) - 1));
                supplies().setChanged();
                rememberSlots();
                return true;
            }
            return false;
        } finally {
            changing = false;
        }
    }

    @Nullable
    public BlockPos inputWith(Predicate<ItemStack> predicate, @Nullable BlockPos after) {
        if (!(traveler.level() instanceof ServerLevel level)) return null;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) return null;
        var inputs = view.settings().inputs();
        int start = after == null ? 0 : inputs.indexOf(after) + 1;
        for (int i = 0; i < inputs.size(); i++) {
            BlockPos pos = inputs.get((start + i) % inputs.size());
            Container container = storageContainer(level, pos);
            if (container == null) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (!stack.isEmpty() && predicate.test(stack)) return pos;
            }
        }
        return null;
    }

    public StorageResult takeInput(BlockPos pos, Predicate<ItemStack> predicate, int amount) {
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || traveler.distanceToSqr(Vec3.atCenterOf(pos)) > 9.0) return StorageResult.UNAVAILABLE;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty() || !view.settings().inputs().contains(pos)) {
            return StorageResult.UNAVAILABLE;
        }
        Container container = storageContainer(level, pos);
        if (container == null) return StorageResult.MISSING;
        for (int slot = 0; slot < container.getContainerSize() && amount > 0; slot++) {
            ItemStack stack = container.getItem(slot);
            if (stack.isEmpty() || !predicate.test(stack)) continue;
            ItemStack portion = stack.copyWithCount(Math.min(amount, stack.getCount()));
            if (!canFit(List.of(portion))) return StorageResult.CARRY_FULL;
            reconcileCargo();
            int[] previousCargo = cargo.clone();
            ItemStack moved = container.removeItem(slot, portion.getCount());
            collect(List.of(moved));
            System.arraycopy(previousCargo, 0, cargo, 0, cargo.length);
            amount -= moved.getCount();
            container.setChanged();
        }
        return amount <= 0 ? StorageResult.READY : StorageResult.NO_SUPPLIES;
    }

    public int kitchenCount(int slot) {
        reconcileCargo();
        return kitchen[slot];
    }

    public boolean hasKitchen() {
        reconcileCargo();
        for (int count : kitchen) if (count > 0) return true;
        return false;
    }

    /** 补给出货位中尚未被工作搬运位占用的物品（用于工单在途核对）。 */
    public List<ItemStack> kitchenStacks() {
        reconcileCargo();
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < kitchen.length; slot++) {
            if (kitchen[slot] > 0) stacks.add(supplies().getItem(slot).copyWithCount(kitchen[slot]));
        }
        return stacks;
    }

    /** 补给中已标记为待回箱/成品的物品（用于工单在途核对与完工登记）。 */
    public List<ItemStack> cargoStacks() {
        reconcileCargo();
        List<ItemStack> stacks = new ArrayList<>();
        for (int slot = 0; slot < cargo.length; slot++) {
            int amount = transferableCargo(slot);
            if (amount > 0) stacks.add(supplies().getItem(slot).copyWithCount(amount));
        }
        return stacks;
    }

    public static boolean isBlacksmithHammer(ItemStack stack) {
        return !stack.isEmpty() && stack.is(com.traveler.TravelerRegistries.BLACKSMITH_HAMMER.get());
    }

    public boolean holdsHammer() {
        return isBlacksmithHammer(traveler.getMainHandItem());
    }

    /** 铁匠只有主手持有铁匠锤时才能修补；锤子在补给或副手时先换回主手。 */
    public boolean equipHammer() {
        if (traveler.level().isClientSide) return holdsHammer();
        if (holdsHammer()) return true;
        reconcileCargo();
        for (int slot = 0; slot < cargo.length; slot++) {
            if (kitchen[slot] > 0) continue;
            if (!isBlacksmithHammer(supplies().getItem(slot))) continue;
            swapHand(slot);
            return holdsHammer();
        }
        if (isBlacksmithHammer(traveler.getOffhandItem())) {
            ItemStack off = traveler.getOffhandItem();
            ItemStack main = traveler.getMainHandItem();
            traveler.setItemSlot(EquipmentSlot.MAINHAND, off);
            traveler.setItemSlot(EquipmentSlot.OFFHAND, main);
            return holdsHammer();
        }
        return false;
    }

    /** 极低耐久判定：剩余耐久不超过配置百分比（向上取整且至少 1 点）。 */
    public static boolean emergencyLow(ItemStack stack) {
        if (stack.isEmpty() || !stack.isDamageableItem() || !stack.isDamaged()) return false;
        int max = stack.getMaxDamage();
        int remaining = max - stack.getDamageValue();
        int percent = TravelerConfig.BLACKSMITH_EMERGENCY_PERCENT.get();
        long threshold = Math.max(1L, ((long) max * percent + 99L) / 100L);
        return remaining <= threshold;
    }

    public boolean isSupplySlotBusy(int slot) {
        if (slot < 0 || slot >= cargo.length) return true;
        reconcileCargo();
        return kitchen[slot] > 0 || cargo[slot] > 0 || reservedInSlot(slot) > 0;
    }

    /** 应急收纳：寻找可放入且未被工作搬运占用的补给格，满则返回 -1。 */
    public int emergencySupplySlot(ItemStack stack) {
        reconcileCargo();
        int empty = -1;
        for (int slot = 0; slot < cargo.length; slot++) {
            if (kitchen[slot] > 0 || cargo[slot] > 0 || reservedInSlot(slot) > 0) continue;
            ItemStack current = supplies().getItem(slot);
            if (current.isEmpty()) {
                if (empty < 0) empty = slot;
            } else if (ItemStack.isSameItemSameComponents(current, stack)
                    && current.getCount() + stack.getCount() <= supplies().getMaxStackSize(current)) {
                return slot;
            }
        }
        return empty;
    }

    public boolean storeEmergencySupply(int slot, ItemStack stack) {
        if (traveler.level().isClientSide || stack.isEmpty() || slot < 0 || slot >= cargo.length) return false;
        reconcileCargo();
        if (kitchen[slot] > 0 || cargo[slot] > 0 || reservedInSlot(slot) > 0) return false;
        ItemStack current = supplies().getItem(slot);
        if (current.isEmpty()) {
            supplies().setItem(slot, stack.copy());
        } else if (ItemStack.isSameItemSameComponents(current, stack)
                && current.getCount() + stack.getCount() <= supplies().getMaxStackSize(current)) {
            current.grow(stack.getCount());
        } else {
            return false;
        }
        supplies().setChanged();
        rememberSlots();
        return true;
    }

    /** 送修取回：寻找未被工作搬运占用、可放入装备的补给格。 */
    public int freeSupplySlotFor(ItemStack stack) {
        reconcileCargo();
        int empty = -1;
        for (int slot = 0; slot < cargo.length; slot++) {
            if (kitchen[slot] > 0 || cargo[slot] > 0 || reservedInSlot(slot) > 0) continue;
            ItemStack current = supplies().getItem(slot);
            if (current.isEmpty()) {
                if (empty < 0) empty = slot;
            } else if (ItemStack.isSameItemSameComponents(current, stack)
                    && current.getCount() + stack.getCount() <= supplies().getMaxStackSize(current)) {
                return slot;
            }
        }
        return empty;
    }

    public boolean storeSupply(int slot, ItemStack stack) {
        if (traveler.level().isClientSide || stack.isEmpty() || slot < 0 || slot >= cargo.length) return false;
        reconcileCargo();
        if (kitchen[slot] > 0 || cargo[slot] > 0 || reservedInSlot(slot) > 0) return false;
        ItemStack current = supplies().getItem(slot);
        if (current.isEmpty()) {
            supplies().setItem(slot, stack.copy());
        } else if (ItemStack.isSameItemSameComponents(current, stack)
                && current.getCount() + stack.getCount() <= supplies().getMaxStackSize(current)) {
            current.grow(stack.getCount());
        } else {
            return false;
        }
        supplies().setChanged();
        rememberSlots();
        return true;
    }

    public boolean takeKitchen(BlockPos pos, int slot, ItemStack expected, int amount) {
        Profession currentProfession = profession();
        if (currentProfession != Profession.CHEF && currentProfession != Profession.BLACKSMITH
                && currentProfession != Profession.ALCHEMIST) return false;
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || traveler.distanceToSqr(Vec3.atCenterOf(pos)) > 9.0) return false;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) return false;
        boolean workBox = (currentProfession == Profession.BLACKSMITH || currentProfession == Profession.ALCHEMIST)
                && pos.equals(view.storage());
        if (!view.settings().inputs().contains(pos) && !workBox) return false;
        Container source = storageContainer(level, pos);
        if (source == null || slot < 0 || slot >= source.getContainerSize() || amount <= 0) return false;
        ItemStack stack = source.getItem(slot);
        if (!ItemStack.isSameItemSameComponents(stack, expected) || stack.getCount() < amount
                || !canFit(List.of(stack.copyWithCount(amount)))) return false;
        reconcileCargo();
        changing = true;
        try {
            addKitchen(source.removeItem(slot, amount));
            source.setChanged();
            supplies().setChanged();
            rememberSlots();
            return true;
        } finally {
            changing = false;
        }
    }

    /** 炼金术师从储存箱（炼金箱）取出战斗用药水到随身物品栏（不占厨房标记，不会被当作原料退回）。 */
    public boolean takePersonalFromStorage(BlockPos pos, int slot, ItemStack expected, int amount) {
        if (profession() != Profession.ALCHEMIST) return false;
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || traveler.distanceToSqr(Vec3.atCenterOf(pos)) > 9.0) return false;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty() || !pos.equals(view.storage())) return false;
        Container source = storageContainer(level, pos);
        if (source == null || slot < 0 || slot >= source.getContainerSize() || amount <= 0) return false;
        ItemStack stack = source.getItem(slot);
        if (!ItemStack.isSameItemSameComponents(stack, expected) || stack.getCount() < amount
                || !canFit(List.of(stack.copyWithCount(amount)))) return false;
        reconcileCargo();
        changing = true;
        try {
            ItemStack portion = source.removeItem(slot, amount);
            ItemStack leftover = supplies().addItem(portion);
            if (!leftover.isEmpty()) {
                source.setItem(slot, leftover);
                return false;
            }
            source.setChanged();
            supplies().setChanged();
            rememberSlots();
            return true;
        } finally {
            changing = false;
        }
    }

    public StorageResult returnKitchen(BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)
                || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                || traveler.distanceToSqr(Vec3.atCenterOf(pos)) > 9.0) return StorageResult.UNAVAILABLE;
        var view = TravelerWorksites.view(traveler);
        if (view == null) return StorageResult.UNAVAILABLE;
        boolean alchemistOrSmith = profession() == Profession.BLACKSMITH || profession() == Profession.ALCHEMIST;
        if (!view.error().isEmpty() && !alchemistOrSmith) return StorageResult.UNAVAILABLE;
        if (!view.settings().inputs().contains(pos)
                && !(alchemistOrSmith && pos.equals(view.storage()))) return StorageResult.UNAVAILABLE;
        if (profession() == Profession.BLACKSMITH
                && level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity) return StorageResult.MISSING;
        Container container = storageContainer(level, pos);
        if (container == null) return StorageResult.MISSING;
        reconcileCargo();
        changing = true;
        try {
            for (int slot = 0; slot < kitchen.length; slot++) {
                ItemStack portion = supplies().getItem(slot).copyWithCount(kitchen[slot]);
                int before = portion.getCount();
                store(container, portion);
                int moved = before - portion.getCount();
                supplies().getItem(slot).shrink(moved);
                kitchen[slot] -= moved;
            }
            supplies().setChanged();
            rememberSlots();
        } finally {
            changing = false;
        }
        return hasKitchen() ? StorageResult.FULL : StorageResult.READY;
    }

    public boolean finishKitchen(List<ItemStack> consumed, List<ItemStack> products, List<ItemStack> remainders,
            BooleanSupplier worldChange) {
        return finishKitchen(consumed, products, remainders, ItemStack.EMPTY, worldChange);
    }

    public boolean canFinishKitchen(List<ItemStack> consumed, List<ItemStack> products) {
        reconcileCargo();
        int[] simulatedKitchen = kitchen.clone();
        List<ItemStack> simulated = new ArrayList<>(cargo.length);
        for (int slot = 0; slot < cargo.length; slot++) simulated.add(supplies().getItem(slot).copy());
        for (ItemStack required : consumed) {
            int left = required.getCount();
            for (int slot = 0; slot < simulatedKitchen.length && left > 0; slot++) {
                ItemStack current = simulated.get(slot);
                if (!ItemStack.isSameItemSameComponents(current, required)) continue;
                int moved = Math.min(left, simulatedKitchen[slot]);
                current.shrink(moved);
                simulatedKitchen[slot] -= moved;
                left -= moved;
            }
            if (left > 0) return false;
        }
        for (ItemStack stack : products) {
            int remaining = stack.getCount();
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int slot = 0; slot < simulated.size() && remaining > 0; slot++) {
                    ItemStack current = simulated.get(slot);
                    if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                            : !current.isEmpty()) continue;
                    int moved = Math.min(remaining, supplies().getMaxStackSize(stack) - current.getCount());
                    if (moved <= 0) continue;
                    if (current.isEmpty()) simulated.set(slot, stack.copyWithCount(moved));
                    else current.grow(moved);
                    remaining -= moved;
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    boolean finishKitchen(List<ItemStack> consumed, List<ItemStack> products, List<ItemStack> remainders,
            ItemStack personalFuel, BooleanSupplier worldChange) {
        if (traveler.level().isClientSide) return false;
        reconcileCargo();
        List<ItemStack> before = new ArrayList<>();
        for (int slot = 0; slot < kitchen.length; slot++) before.add(supplies().getItem(slot).copy());
        int[] previousKitchen = kitchen.clone();
        int[] previousCargo = cargo.clone();
        boolean committed = false;
        changing = true;
        try {
            for (ItemStack required : consumed) {
                int left = required.getCount();
                for (int slot = 0; slot < kitchen.length && left > 0; slot++) {
                    ItemStack current = supplies().getItem(slot);
                    if (!ItemStack.isSameItemSameComponents(current, required)) continue;
                    int moved = Math.min(left, kitchen[slot]);
                    current.shrink(moved);
                    kitchen[slot] -= moved;
                    left -= moved;
                }
                if (left > 0) return false;
            }
            int fuelLeft = personalFuel.getCount();
            for (int slot = 0; slot < kitchen.length && fuelLeft > 0; slot++) {
                ItemStack current = supplies().getItem(slot);
                if (!ItemStack.isSameItemSameComponents(current, personalFuel)) continue;
                int moved = Math.min(fuelLeft, availableForPersonalUse(slot));
                current.shrink(moved);
                fuelLeft -= moved;
            }
            if (fuelLeft > 0) return false;
            List<ItemStack> added = new ArrayList<>(products);
            added.addAll(remainders);
            if (!canFit(added)) return false;
            for (ItemStack remainder : remainders) addKitchen(remainder.copy());
            for (ItemStack product : products) {
                ItemStack left = product.copy();
                for (int pass = 0; pass < 2 && !left.isEmpty(); pass++) {
                    for (int slot = 0; slot < cargo.length && !left.isEmpty(); slot++) {
                        ItemStack current = supplies().getItem(slot);
                        if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, left)
                                : !current.isEmpty()) continue;
                        int moved = Math.min(left.getCount(), supplies().getMaxStackSize(left) - current.getCount());
                        if (moved <= 0) continue;
                        if (current.isEmpty()) supplies().setItem(slot, left.copyWithCount(moved));
                        else current.grow(moved);
                        cargo[slot] += moved;
                        left.shrink(moved);
                    }
                }
            }
            committed = worldChange.getAsBoolean();
            return committed;
        } finally {
            if (!committed) {
                for (int slot = 0; slot < kitchen.length; slot++) supplies().setItem(slot, before.get(slot));
                System.arraycopy(previousKitchen, 0, kitchen, 0, kitchen.length);
                System.arraycopy(previousCargo, 0, cargo, 0, cargo.length);
            }
            supplies().setChanged();
            rememberSlots();
            changing = false;
        }
    }

    private void addKitchen(ItemStack stack) {
        for (int pass = 0; pass < 2 && !stack.isEmpty(); pass++) {
            for (int slot = 0; slot < kitchen.length && !stack.isEmpty(); slot++) {
                ItemStack current = supplies().getItem(slot);
                if (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                        : !current.isEmpty()) continue;
                int moved = Math.min(stack.getCount(), supplies().getMaxStackSize(stack) - current.getCount());
                if (moved <= 0) continue;
                if (current.isEmpty()) supplies().setItem(slot, stack.copyWithCount(moved));
                else current.grow(moved);
                kitchen[slot] += moved;
                stack.shrink(moved);
            }
        }
    }

    public boolean hasShears() {
        return usableShears(traveler.getMainHandItem()) || usableShears(traveler.getOffhandItem())
                || matchingSupplies(TravelerWorkInventory::usableShears) > 0
                || inputWith(TravelerWorkInventory::usableShears, null) != null;
    }

    public boolean equipShears() {
        return !traveler.level().isClientSide && (usableShears(traveler.getMainHandItem())
                || usableShears(traveler.getOffhandItem()) || equipWorkTool(false));
    }

    public static boolean usableShears(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(net.minecraft.world.item.Items.SHEARS)
                || stack.canPerformAction(ItemAbilities.SHEARS_DIG)) && !lowDurability(stack);
    }

    public StorageResult takeShears(BlockPos pos) {
        if (equipShears()) return StorageResult.READY;
        InteractionHand hand = isWorkTool(traveler.getMainHandItem()) && lowDurability(traveler.getMainHandItem())
                ? InteractionHand.MAIN_HAND : isWorkTool(traveler.getOffhandItem()) && lowDurability(traveler.getOffhandItem())
                        ? InteractionHand.OFF_HAND : null;
        int oldSlot = hand == null ? findWorkTool(true) : -1;
        ItemStack old = hand != null ? traveler.getItemInHand(hand)
                : oldSlot >= 0 ? supplies().getItem(oldSlot) : ItemStack.EMPTY;
        if (!old.isEmpty()) {
            if (!(traveler.level() instanceof ServerLevel level) || !TravelerWorksites.canWork(traveler)
                    || !TravelerWorksites.containsBox(traveler, traveler.getBoundingBox())
                    || traveler.distanceToSqr(Vec3.atCenterOf(pos)) > 9.0) return StorageResult.UNAVAILABLE;
            var view = TravelerWorksites.view(traveler);
            if (view == null || !view.error().isEmpty() || !view.settings().inputs().contains(pos)) {
                return StorageResult.UNAVAILABLE;
            }
            Container container = storageContainer(level, pos);
            if (container == null) return StorageResult.MISSING;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                if (!usableShears(container.getItem(slot)) || !canStore(container, old, slot)) continue;
                ItemStack replacement = container.removeItem(slot, 1);
                if (hand != null) {
                    traveler.setItemSlot(hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND,
                            replacement);
                } else {
                    reconcileCargo();
                    changing = true;
                    try {
                        supplies().setItem(oldSlot, replacement);
                        cargo[oldSlot] = 0;
                        supplies().setChanged();
                        rememberSlots();
                    } finally {
                        changing = false;
                    }
                }
                store(container, old);
                container.setChanged();
                return equipShears() ? StorageResult.READY : StorageResult.NO_TOOL;
            }
        }
        StorageResult result = takeInput(pos, TravelerWorkInventory::usableShears, 1);
        return result == StorageResult.READY && equipShears() ? StorageResult.READY : result;
    }

    public int registeredEggCount() {
        if (!(traveler.level() instanceof ServerLevel level)) return -1;
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) return -1;
        int count = matchingSupplies(stack -> stack.is(net.minecraft.world.item.Items.EGG));
        for (BlockPos pos : view.settings().inputs()) {
            Container container = storageContainer(level, pos);
            if (container == null) return -1;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (stack.is(net.minecraft.world.item.Items.EGG)) count += stack.getCount();
            }
        }
        return count;
    }

    public StorageResult takeHatchingEgg(BlockPos pos) {
        return registeredEggCount() <= TravelerConfig.RANCH_EGG_RESERVE.get() ? StorageResult.NO_SUPPLIES
                : takeInput(pos, stack -> stack.is(net.minecraft.world.item.Items.EGG), 1);
    }

    public boolean needsTool() {
        return profession() != Profession.RANCHER && profession() != Profession.CHEF
                && profession() != Profession.BLACKSMITH && profession() != Profession.ALCHEMIST
                && !isWorkTool(traveler.getMainHandItem()) && findWorkTool(true) < 0;
    }

    public boolean needsReplacement() {
        if (profession() == Profession.FARMER || (profession() == Profession.RANCHER || profession() == Profession.CHEF)
                || profession() == Profession.BLACKSMITH || profession() == Profession.ALCHEMIST) {
            return false;
        }
        ItemStack held = traveler.getMainHandItem();
        if (isWorkTool(held)) {
            return lowDurability(held);
        }
        int slot = findWorkTool(true);
        return slot >= 0 && lowDurability(supplies().getItem(slot));
    }

    public boolean equipForWork() {
        if (traveler.level().isClientSide) return false;
        if (profession() == Profession.BLACKSMITH) return equipHammer();
        return (profession() == Profession.RANCHER || profession() == Profession.CHEF
                || profession() == Profession.ALCHEMIST) || equipWorkTool(false);
    }

    public void equipForCombat() {
        if (traveler.level().isClientSide || !profession().isLifeProfession()) {
            return;
        }
        ItemStack held = traveler.getMainHandItem();
        if (!isWorkTool(held) && isWeapon(held)) {
            return;
        }
        reconcileCargo();
        int slot = -1;
        if (combatSlot >= 0 && combatSlot < cargo.length && cargo[combatSlot] == 0 && kitchen[combatSlot] == 0
                && combatSignature.equals(signature(supplies().getItem(combatSlot)))
                && isWeapon(supplies().getItem(combatSlot))
                && !emergencyLow(supplies().getItem(combatSlot))) {
            slot = combatSlot;
        }
        if (slot < 0) {
            for (int index = 0; index < cargo.length; index++) {
                ItemStack candidate = supplies().getItem(index);
                if (cargo[index] == 0 && kitchen[index] == 0 && isWeapon(candidate) && !isWorkTool(candidate)
                        && !emergencyLow(candidate)) {
                    slot = index;
                    break;
                }
            }
        }
        if (slot >= 0) {
            swapHand(slot);
            workSlot = slot;
        }
    }

    public int mealSlot(ItemStack meal) {
        if (meal.isEmpty() || reservedCount(meal.getItem()) > carriedCount(meal.getItem())) return -1;
        int empty = -1;
        for (int slot = 0; slot < cargo.length; slot++) {
            ItemStack stack = supplies().getItem(slot);
            if (stack.isEmpty()) {
                if (empty < 0) empty = slot;
            } else if (cargo[slot] == 0 && kitchen[slot] == 0 && ItemStack.isSameItemSameComponents(stack, meal)
                    && stack.getCount() < supplies().getMaxStackSize(meal)) return slot;
        }
        return empty;
    }

    public int availableForPersonalUse(int slot) {
        if (slot < 0 || slot >= cargo.length) {
            return 0;
        }
        int count = supplies().getItem(slot).getCount();
        return profession().isLifeProfession()
                ? Math.max(0, count - reservedInSlot(slot) - kitchen[slot] - (profession() == Profession.CHEF ? cargo[slot] : 0)) : count;
    }

    /** 只消耗槽位中的私人物品部分，保留厨师工作货舱与厨房原料计数。 */
    public boolean consumePersonal(int slot, int amount) {
        if (traveler.level().isClientSide || amount <= 0 || slot < 0 || slot >= cargo.length) return false;
        reconcileCargo();
        if (availableForPersonalUse(slot) < amount) return false;
        ItemStack stack = supplies().getItem(slot);
        if (stack.isEmpty()) return false;
        changing = true;
        try {
            stack.shrink(amount);
            if (stack.isEmpty()) supplies().setItem(slot, ItemStack.EMPTY);
            supplies().setChanged();
            rememberSlots();
            return true;
        } finally {
            changing = false;
        }
    }

    public void reserve(Item item, int count) {
        if (count <= 0) {
            reservations.remove(item);
        } else {
            reservations.put(item, count);
        }
    }

    public int reservedCount(Item item) {
        return reservations.getOrDefault(item, 0);
    }

    public void releaseMissingReservations() {
        reservations.replaceAll((item, count) -> Math.min(count, carriedCount(item)));
        reservations.values().removeIf(count -> count <= 0);
    }

    public void clearReservations() {
        reservations.clear();
    }

    public static final int MAIN_HAND_TOOL = 27;
    public static final int OFF_HAND_TOOL = 28;

    /** 查找厨师当前主手/副手或补给栏中未被厨房计划占用的工具槽位。 */
    public int findToolSlot(Predicate<ItemStack> predicate) {
        reconcileCargo();
        ItemStack main = traveler.getMainHandItem();
        if (!main.isEmpty() && predicate.test(main)) return MAIN_HAND_TOOL;
        ItemStack off = traveler.getOffhandItem();
        if (!off.isEmpty() && predicate.test(off)) return OFF_HAND_TOOL;
        for (int slot = 0; slot < cargo.length; slot++) {
            if (kitchen[slot] > 0) continue;
            ItemStack stack = supplies().getItem(slot);
            if (!stack.isEmpty() && !emergencyLow(stack) && predicate.test(stack)) return slot;
        }
        return -1;
    }

    public ItemStack toolStack(int slot) {
        if (slot == MAIN_HAND_TOOL) return traveler.getMainHandItem();
        if (slot == OFF_HAND_TOOL) return traveler.getOffhandItem();
        return slot >= 0 && slot < cargo.length ? supplies().getItem(slot) : ItemStack.EMPTY;
    }

    public void setToolStack(int slot, ItemStack stack) {
        if (slot == MAIN_HAND_TOOL) {
            traveler.setItemSlot(EquipmentSlot.MAINHAND, stack);
        } else if (slot == OFF_HAND_TOOL) {
            traveler.setItemSlot(EquipmentSlot.OFFHAND, stack);
        } else if (slot >= 0 && slot < cargo.length) {
            supplies().setItem(slot, stack);
            supplies().setChanged();
        }
    }

    public boolean isWorkTool(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        return switch (profession()) {
            case FARMER -> stack.is(ItemTags.HOES) || stack.canPerformAction(ItemAbilities.HOE_TILL)
                    || com.traveler.compat.TravelerFarmersDelight.isKnife(stack);
            case FISHER -> stack.getItem() instanceof FishingRodItem;
            case LUMBERJACK -> stack.is(ItemTags.AXES) || stack.canPerformAction(ItemAbilities.AXE_STRIP);
            case RANCHER -> stack.is(net.minecraft.world.item.Items.SHEARS) || stack.canPerformAction(ItemAbilities.SHEARS_DIG);
            case BLACKSMITH -> isBlacksmithHammer(stack);
            default -> false;
        };
    }

    private boolean equipWorkTool(boolean allowLow) {
        ItemStack held = traveler.getMainHandItem();
        if (isWorkTool(held) && !emergencyLow(held)
                && (allowLow || profession() == Profession.FARMER || !lowDurability(held))) {
            return true;
        }
        int slot = findWorkTool(allowLow);
        if (slot < 0) {
            return false;
        }
        boolean rememberWeapon = isWeapon(held) && !isWorkTool(held);
        swapHand(slot);
        if (rememberWeapon) {
            combatSlot = slot;
            combatSignature = signature(supplies().getItem(slot));
        }
        workSlot = -1;
        return true;
    }

    private int findWorkTool(boolean allowLow) {
        if (workSlot >= 0 && workSlot < cargo.length && usableTool(supplies().getItem(workSlot), allowLow)) {
            return workSlot;
        }
        for (int slot = 0; slot < cargo.length; slot++) {
            if (usableTool(supplies().getItem(slot), allowLow)) {
                return slot;
            }
        }
        return -1;
    }

    private boolean usableTool(ItemStack stack, boolean allowLow) {
        return isWorkTool(stack) && !emergencyLow(stack)
                && (allowLow || profession() == Profession.FARMER || !lowDurability(stack));
    }

    private static boolean lowDurability(ItemStack stack) {
        return stack.isDamageableItem()
                && (long) (stack.getMaxDamage() - stack.getDamageValue()) * 10 < stack.getMaxDamage();
    }

    private static boolean isWeapon(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(ItemTags.SWORDS) || stack.is(ItemTags.AXES)
                || isBlacksmithHammer(stack)
                || stack.getItem() instanceof BowItem || stack.getItem() instanceof CrossbowItem
                || stack.getItem() instanceof TridentItem);
    }

    private void swapHand(int slot) {
        reconcileCargo();
        changing = true;
        try {
            ItemStack selected = supplies().removeItemNoUpdate(slot);
            ItemStack previous = traveler.getMainHandItem();
            traveler.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            supplies().setItem(slot, previous);
            traveler.setItemSlot(EquipmentSlot.MAINHAND, selected);
            cargo[slot] = 0;
            supplies().setChanged();
            rememberSlots();
        } finally {
            changing = false;
        }
    }

    @Nullable
    private Container storageContainer(ServerLevel level, BlockPos pos) {
        return containerAt(level, pos, point -> TravelerWorksites.contains(traveler, point));
    }

    @Nullable
    public static Container containerAt(ServerLevel level, BlockPos pos, Predicate<BlockPos> allowed) {
        List<BlockPos> positions = containerPositions(level, pos, allowed);
        if (positions.isEmpty()) return null;
        Container first = containerAtPoint(level, positions.getFirst());
        if (first == null) return null;
        if (positions.size() == 1) return first;
        Container second = containerAtPoint(level, positions.get(1));
        return second == null ? null : new CompoundContainer(first, second);
    }

    @Nullable
    private static Container containerAtPoint(ServerLevel level, BlockPos pos) {
        // 农夫乐事篮子/橱柜优先走其注册的 IItemHandler 能力，保留容器自身的槽位与冷却规则。
        if (com.traveler.compat.TravelerFarmersDelight.isSupportedContainerBlock(level.getBlockState(pos).getBlock())) {
            var handler = level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, null);
            if (handler != null) return new com.traveler.compat.ItemHandlerContainer(level, pos, handler);
        }
        return level.getBlockEntity(pos) instanceof Container container ? container : null;
    }

    private static boolean isContainerPoint(ServerLevel level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof Container) return true;
        return com.traveler.compat.TravelerFarmersDelight.isSupportedContainerBlock(level.getBlockState(pos).getBlock())
                && level.getCapability(net.neoforged.neoforge.capabilities.Capabilities.ItemHandler.BLOCK, pos, null) != null;
    }

    public static List<BlockPos> containerPositions(ServerLevel level, BlockPos pos, Predicate<BlockPos> allowed) {
        if (!availableContainerPoint(level, pos, allowed) || !isContainerPoint(level, pos)) {
            return List.of();
        }
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
            return List.of(pos.immutable());
        }
        BlockPos partner = pos.relative(ChestBlock.getConnectedDirection(state));
        if (!availableContainerPoint(level, partner, allowed)) {
            return List.of();
        }
        BlockState other = level.getBlockState(partner);
        if (other.getBlock() != state.getBlock() || other.getValue(ChestBlock.TYPE) == ChestType.SINGLE
                || other.getValue(ChestBlock.TYPE) == state.getValue(ChestBlock.TYPE)
                || other.getValue(ChestBlock.FACING) != state.getValue(ChestBlock.FACING)
                || !partner.relative(ChestBlock.getConnectedDirection(other)).equals(pos)
                || !isContainerPoint(level, partner)) {
            return List.of();
        }
        return List.of(pos.immutable(), partner.immutable());
    }

    private static boolean availableContainerPoint(ServerLevel level, BlockPos pos, Predicate<BlockPos> allowed) {
        return allowed.test(pos) && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.isPositionEntityTicking(pos);
    }

    private void unloadSlot(Container container, int sourceSlot) {
        int remaining = transferableCargo(sourceSlot);
        for (int pass = 0; pass < 2 && remaining > 0; pass++) {
            for (int targetSlot = 0; targetSlot < container.getContainerSize() && remaining > 0; targetSlot++) {
                ItemStack source = supplies().getItem(sourceSlot);
                ItemStack target = container.getItem(targetSlot);
                if (!container.canPlaceItem(targetSlot, source)
                        || (pass == 0 ? target.isEmpty() || !ItemStack.isSameItemSameComponents(source, target)
                                : !target.isEmpty())) {
                    continue;
                }
                int amount = Math.min(remaining, container.getMaxStackSize(source) - target.getCount());
                if (amount > 0) {
                    ItemStack moved = supplies().removeItem(sourceSlot, amount);
                    if (target.isEmpty()) {
                        container.setItem(targetSlot, moved);
                    } else {
                        target.grow(moved.getCount());
                    }
                    cargo[sourceSlot] -= moved.getCount();
                    remaining -= moved.getCount();
                    container.setChanged();
                }
            }
        }
    }

    private int findStorageTool(Container container) {
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack stack = container.getItem(slot);
            if (isWorkTool(stack) && (profession() == Profession.FARMER || !lowDurability(stack))) {
                return slot;
            }
        }
        return -1;
    }

    private static boolean canStore(Container container, ItemStack stack) {
        return canStore(container, stack, -1);
    }

    private static boolean canStore(Container container, ItemStack stack, int takingSlot) {
        int remaining = stack.getCount();
        for (int slot = 0; slot < container.getContainerSize(); slot++) {
            ItemStack current = container.getItem(slot);
            int count = current.getCount() - (slot == takingSlot ? 1 : 0);
            if (container.canPlaceItem(slot, stack)
                    && (count == 0 || ItemStack.isSameItemSameComponents(current, stack))) {
                remaining -= Math.max(0, container.getMaxStackSize(stack) - count);
                if (remaining <= 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void store(Container container, ItemStack stack) {
        for (int pass = 0; pass < 2 && !stack.isEmpty(); pass++) {
            for (int slot = 0; slot < container.getContainerSize() && !stack.isEmpty(); slot++) {
                ItemStack current = container.getItem(slot);
                if (!container.canPlaceItem(slot, stack)
                        || (pass == 0 ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack)
                                : !current.isEmpty())) {
                    continue;
                }
                int amount = Math.min(stack.getCount(), container.getMaxStackSize(stack) - current.getCount());
                if (amount > 0) {
                    if (current.isEmpty()) {
                        container.setItem(slot, stack.split(amount));
                    } else {
                        current.grow(amount);
                        stack.shrink(amount);
                    }
                    container.setChanged();
                }
            }
        }
    }

    private int firstEmptySlot() {
        for (int slot = 0; slot < cargo.length; slot++) {
            if (supplies().getItem(slot).isEmpty()) {
                return slot;
            }
        }
        return -1;
    }

    private int transferableCargo(int slot) {
        if (profession() == Profession.ALCHEMIST) return alchemyTransferable(slot);
        return profession() == Profession.CHEF || profession() == Profession.BLACKSMITH
                ? cargo[slot] : Math.min(cargo[slot], availableForPersonalUse(slot));
    }

    /**
     * 炼金术师：战斗携带清单（alchemy.potions）目标数量内的喷溅药水受保护、留在随身；
     * 玩家订单成品（alchemy.orders）与超出战斗清单目标的喷溅药水作为可回箱搬运位，存入炼金箱（储存箱）。
     */
    private int alchemyTransferable(int slot) {
        int amount = cargo[slot];
        if (amount <= 0) return 0;
        ItemStack stack = supplies().getItem(slot);
        if (!stack.is(net.minecraft.world.item.Items.SPLASH_POTION)) return amount;
        ResourceLocation series = TravelerAlchemy.basePotionSeries(stack);
        if (series == null) return amount;
        var view = traveler.level() instanceof ServerLevel ? TravelerWorksites.view(traveler) : null;
        if (view == null) return amount;
        var rule = view.settings().alchemy().rule(series);
        if (rule == null) return amount;
        int before = 0;
        for (int index = 0; index < slot; index++) {
            ItemStack other = supplies().getItem(index);
            if (other.is(net.minecraft.world.item.Items.SPLASH_POTION)
                    && series.equals(TravelerAlchemy.basePotionSeries(other))) {
                before += other.getCount();
            }
        }
        int keep = Math.max(0, rule.target() - before);
        return Math.max(0, amount - Math.min(keep, amount));
    }

    private int reservedInSlot(int slot) {
        ItemStack stack = supplies().getItem(slot);
        if (stack.isEmpty()) {
            return 0;
        }
        int remaining = reservedCount(stack.getItem());
        for (int index = 0; index < slot && remaining > 0; index++) {
            ItemStack previous = supplies().getItem(index);
            if (previous.is(stack.getItem())) {
                remaining -= previous.getCount();
            }
        }
        return Math.min(stack.getCount(), Math.max(0, remaining));
    }

    private void reconcileCargo() {
        for (int slot = 0; slot < cargo.length; slot++) {
            ItemStack current = supplies().getItem(slot);
            if (current != observedStacks[slot] || current.getItem() != observedItems[slot]
                    || !sameComponents(current.getComponents(), observedComponents[slot])) {
                cargo[slot] = 0;
                kitchen[slot] = 0;
            } else {
                int removed = Math.max(0, observedCounts[slot] - current.getCount());
                int removedCargo = Math.min(cargo[slot], removed);
                cargo[slot] -= removedCargo;
                kitchen[slot] = Math.max(0, kitchen[slot] - (removed - removedCargo));
            }
        }
        rememberSlots();
    }

    private void rememberSlots() {
        for (int slot = 0; slot < cargo.length; slot++) {
            ItemStack current = supplies().getItem(slot);
            observedStacks[slot] = current;
            observedCounts[slot] = current.getCount();
            observedItems[slot] = current.getItem();
            if (!sameComponents(current.getComponents(), observedComponents[slot])) {
                observedComponents[slot] = DataComponentMap.builder().addAll(current.getComponents()).build();
            }
        }
    }

    private static boolean sameComponents(DataComponentMap first, @Nullable DataComponentMap second) {
        if (second == null || !first.keySet().equals(second.keySet())) {
            return false;
        }
        for (var type : first.keySet()) {
            if (!Objects.equals(first.get(type), second.get(type))) {
                return false;
            }
        }
        return true;
    }

    private String signature(ItemStack stack) {
        if (stack.isEmpty()) {
            return "";
        }
        try {
            byte[] data = stack.copyWithCount(1).save(traveler.registryAccess()).toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private Profession profession() {
        return traveler.getProgression().getProfession();
    }

    private SimpleContainer supplies() {
        return traveler.getSupplies();
    }
}
