package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerWork.Status;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.neoforged.neoforge.event.EventHooks;

public final class TravelerCooking {
    private static final int MAX_FURNACE_BATCH = 16;

    private enum Kind { CRAFT, LOAD, REFUEL, UNLOAD, REMAINDER }

    private record FuelSupply(ItemStack stack, int available, int burnTime, int carried) {
        ItemStack fromSupplies(ItemStack fuel) {
            return fuel.copyWithCount(Math.min(carried, fuel.getCount()));
        }

        ItemStack forTime(long time, int existing) {
            int needed = (int)Math.min(Integer.MAX_VALUE, Math.max(0, (time + burnTime - 1) / burnTime - existing));
            return needed > 0 && needed <= available ? stack.copyWithCount(needed) : ItemStack.EMPTY;
        }
    }

    private record Source(@Nullable BlockPos pos, int slot, ItemStack stack) { }

    private record Plan(Kind kind, BlockPos device, ResourceLocation recipe, List<ItemStack> grid,
            int width, int height, List<ItemStack> consumed, List<ItemStack> products,
            List<ItemStack> remainders, ItemStack fuel, ItemStack personalFuel) { }

    private final TravelerEntity traveler;
    private final TravelerWorkInventory inventory;
    @Nullable private Plan plan;
    @Nullable private TravelerWorkTasks.Target lease;
    @Nullable private TravelerWorksiteSettings settings;
    @Nullable private RecipeManager recipes;
    @Nullable private Source fetching;
    private int craftCursor;
    private int cookingCursor;
    private int processorCursor;
    private int scanTicks;
    private int returnCursor;
    private int actionTicks;
    private int generation;
    private boolean queued;
    private Status idle = Status.CHEF_NO_RECIPE;

    public TravelerCooking(TravelerEntity traveler, TravelerWorkInventory inventory) {
        this.traveler = traveler;
        this.inventory = inventory;
    }

    private TravelerWorkTasks tasks() {
        return TravelerWorksites.get((ServerLevel) traveler.level()).tasks();
    }

    public boolean hasTask() {
        return plan != null;
    }

    public void interrupt() {
        if (traveler.level() instanceof ServerLevel && lease != null) tasks().release(traveler);
        lease = null;
        plan = null;
        fetching = null;
        queued = false;
        actionTicks = 0;
        scanTicks = 0;
        generation++;
    }

    public void tick(BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        ServerLevel level = (ServerLevel) traveler.level();
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty()) {
            interrupt();
            wait.accept(Status.LIFE_UNAVAILABLE);
            return;
        }
        if (!EventHooks.canEntityGrief(level, traveler)) {
            interrupt();
            wait.accept(Status.GRIEFING_DISABLED);
            return;
        }
        if (settings != null && !settings.equals(view.settings()) || recipes != null && recipes != level.getRecipeManager()) {
            interrupt();
        }
        settings = view.settings();
        recipes = level.getRecipeManager();
        if (plan != null && (lease == null || !tasks().owns(traveler, lease) || !deviceMatches(plan))) {
            interrupt();
            wait.accept(Status.CHEF_RECHECK);
            return;
        }
        if (lease != null) tasks().heartbeat(traveler);
        if (plan == null && inventory.hasKitchen()) {
            returnIngredients(approach, wait);
            return;
        }
        if (inventory.hasCargo()) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            if (!approach.test(settings.mealOutput(), Status.RETURNING_STORAGE)) return;
            var result = inventory.serviceStorage(settings.mealOutput());
            wait.accept(result == TravelerWorkInventory.StorageResult.READY ? Status.WAITING
                    : result == TravelerWorkInventory.StorageResult.FULL ? Status.STORAGE_FULL : Status.STORAGE_MISSING);
            if (result != TravelerWorkInventory.StorageResult.READY) {
                idle = result == TravelerWorkInventory.StorageResult.FULL ? Status.STORAGE_FULL : Status.STORAGE_MISSING;
                scanTicks = 100;
            }
            return;
        }
        if (plan == null) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(idle);
                return;
            }
            idle = Status.CHEF_NO_RECIPE;
            select();
            scanTicks = plan == null ? 20 : 0;
            if (plan == null) {
                wait.accept(idle);
                return;
            }
        }
        List<ItemStack> missing = missing(plan.consumed());
        if (!missing.isEmpty()) {
            if (scanTicks > 0) {
                scanTicks--;
                wait.accept(Status.CHEF_TAKING);
                return;
            }
            // Never borrow part of a recipe: a later ingredient may not fit and would stay stranded.
            if (!inventory.canFit(missing)) {
                interrupt();
                idle = Status.CARRY_FULL;
                scanTicks = 100;
                wait.accept(idle);
                return;
            }
            for (ItemStack needed : missing) {
                if (fetching == null || !ItemStack.isSameItemSameComponents(fetching.stack(), needed)) fetching = findSource(needed);
                Source source = fetching;
                if (source == null) {
                    interrupt();
                    wait.accept(Status.CHEF_NO_INGREDIENTS);
                    return;
                }
                if (!inventory.canFit(List.of(needed.copyWithCount(Math.min(needed.getCount(), source.stack().getCount()))))) {
                    wait.accept(Status.CARRY_FULL);
                    return;
                }
                if (!approach.test(source.pos(), Status.CHEF_TAKING)) return;
                int amount = Math.min(needed.getCount(), source.stack().getCount());
                if (!inventory.takeKitchen(source.pos(), source.slot(), source.stack(), amount)) {
                    interrupt();
                    wait.accept(Status.CHEF_RECHECK);
                } else {
                    fetching = null;
                    scanTicks = 4;
                    wait.accept(Status.CHEF_TAKING);
                }
                return;
            }
        }
        Status active = switch (plan.kind()) {
            case CRAFT -> Status.CHEF_CRAFTING;
            case LOAD, REFUEL -> Status.CHEF_LOADING;
            case UNLOAD, REMAINDER -> Status.CHEF_COLLECTING;
        };
        if (!approach.test(plan.device(), active)) return;
        traveler.getLookControl().setLookAt(net.minecraft.world.phys.Vec3.atCenterOf(plan.device()));
        if (queued && !TravelerWorkScheduler.hasInteraction(traveler)) queued = false;
        wait.accept(active);
        if (queued || ++actionTicks < 20) return;
        queued = true;
        int expected = generation;
        Plan expectedPlan = plan;
        TravelerWorkScheduler.interact(traveler, () -> {
            if (generation != expected) return;
            queued = false;
            if (!eligible() || plan != expectedPlan || lease == null || !tasks().owns(traveler, lease)
                    || !approach.test(expectedPlan.device(), active)) return;
            Status result = perform(expectedPlan);
            interrupt();
            idle = result;
            scanTicks = result == Status.WAITING ? 0 : 20;
            wait.accept(result);
            if (result == Status.WAITING) traveler.swing(InteractionHand.MAIN_HAND);
        });
    }

    private boolean eligible() {
        return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi() && !traveler.isSleeping()
                && traveler.getTarget() == null && !traveler.isSkillCasting()
                && traveler.getProgression().getProfession() == Profession.CHEF
                && traveler.getMovement().getMode() == com.traveler.entity.TravelerMovement.Mode.WORK
                && Math.floorMod(traveler.level().getDayTime(), 24000L) < 12000L
                && TravelerWorksites.canWork(traveler)
                && TravelerWorksites.containsBox(traveler, traveler.getBoundingBox());
    }

    public void skipBlockedReturn(BlockPos input) {
        if (settings == null || settings.inputs().isEmpty()) return;
        int index = settings.inputs().indexOf(input);
        if (index >= 0) returnCursor = (index + 1) % settings.inputs().size();
    }

    private void returnIngredients(BiPredicate<BlockPos, Status> approach, Consumer<Status> wait) {
        if (scanTicks > 0) {
            scanTicks--;
            wait.accept(idle);
            return;
        }
        BlockPos input = settings.inputs().get(Math.floorMod(returnCursor, settings.inputs().size()));
        if (!approach.test(input, Status.CHEF_RETURNING)) return;
        var result = inventory.returnKitchen(input);
        wait.accept(Status.CHEF_RETURNING);
        if (result == TravelerWorkInventory.StorageResult.READY) {
            returnCursor = 0;
        } else if (++returnCursor >= settings.inputs().size()) {
            returnCursor = 0;
            scanTicks = 100;
            idle = result == TravelerWorkInventory.StorageResult.FULL ? Status.CHEF_REMAINDER_FULL : Status.STORAGE_MISSING;
            wait.accept(idle);
        }
    }

    private boolean validDevice(BlockPos pos) {
        if (!settings.processors().contains(pos) || !TravelerWorksites.contains(traveler, pos)) return false;
        var state = traveler.level().getBlockState(pos);
        return state.is(Blocks.CRAFTING_TABLE) || (state.is(Blocks.FURNACE) || state.is(Blocks.SMOKER))
                && traveler.level().getBlockEntity(pos) instanceof AbstractFurnaceBlockEntity;
    }

    private boolean deviceMatches(Plan current) {
        BlockPos pos = current.device();
        if (!validDevice(pos)) return false;
        boolean table = traveler.level().getBlockState(pos).is(Blocks.CRAFTING_TABLE);
        if (current.kind() == Kind.CRAFT || table) return current.kind() == Kind.CRAFT && table;
        if (current.kind() != Kind.UNLOAD && current.kind() != Kind.REMAINDER) {
            if (!current.fuel().isEmpty() && fuelPriority(current.fuel()) == 0) {
                for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
                    if (fuelPriority(traveler.getSupplies().getItem(slot)) > 0 && inventory.availableForPersonalUse(slot) > 0) return false;
                }
            }
            return true;
        }
        var furnace = (AbstractFurnaceBlockEntity) traveler.level().getBlockEntity(pos);
        if (current.kind() == Kind.UNLOAD) {
            ItemStack output = furnace.getItem(2);
            return meal(output) && ItemStack.isSameItemSameComponents(output, current.products().getFirst());
        }
        ItemStack remainder = furnace.getItem(1);
        return ItemStack.matches(remainder, current.remainders().getFirst()) && removableRemainder(pos, furnace, remainder);
    }

    private boolean removableRemainder(BlockPos pos, AbstractFurnaceBlockEntity furnace, ItemStack stack) {
        return !stack.isEmpty() && stack.getBurnTime(furnaceType(pos)) <= 0
                && furnace.canTakeItemThroughFace(1, stack, Direction.DOWN);
    }

    @Nullable
    private Container input(BlockPos pos) {
        return TravelerWorkInventory.containerAt((ServerLevel) traveler.level(), pos,
                point -> TravelerWorksites.contains(traveler, point));
    }

    private List<Source> sources() {
        List<Source> sources = new ArrayList<>();
        for (BlockPos pos : settings.inputs()) {
            Container container = input(pos);
            if (container == null) continue;
            for (int slot = 0; slot < container.getContainerSize(); slot++) {
                ItemStack stack = container.getItem(slot);
                if (!stack.isEmpty()) sources.add(new Source(pos, slot, stack.copy()));
            }
        }
        return sources;
    }

    @Nullable
    private Source findSource(ItemStack needed) {
        for (Source source : sources()) {
            if (ItemStack.isSameItemSameComponents(source.stack(), needed)) return source;
        }
        return null;
    }

    private List<ItemStack> missing(List<ItemStack> required) {
        List<ItemStack> remaining = new ArrayList<>();
        for (ItemStack stack : required) {
            if (stack.isEmpty()) continue;
            ItemStack existing = remaining.stream().filter(value -> ItemStack.isSameItemSameComponents(value, stack))
                    .findFirst().orElse(null);
            if (existing == null) remaining.add(stack.copy());
            else existing.grow(stack.getCount());
        }
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack carried = traveler.getSupplies().getItem(slot);
            int count = inventory.kitchenCount(slot);
            for (ItemStack needed : remaining) {
                if (!ItemStack.isSameItemSameComponents(carried, needed)) continue;
                int used = Math.min(count, needed.getCount());
                needed.shrink(used);
                count -= used;
            }
        }
        return remaining.stream().filter(stack -> !stack.isEmpty()).toList();
    }

    private boolean meal(ItemStack stack) {
        return !stack.isEmpty() && stack.getFoodProperties(traveler) != null;
    }

    private boolean selectedMeal(ItemStack stack) {
        return meal(stack) && settings.cookedMeals().contains(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private boolean room(List<ItemStack> products) {
        return inventory.canStoreOutputs(settings.mealOutput(), products, 0);
    }

    private boolean remainderRoom(List<ItemStack> stacks) {
        return remainderRoom(stacks, List.of());
    }

    // Withdrawals are simulated first: taking ingredients out can free the slots their containers return to.
    private boolean remainderRoom(List<ItemStack> stacks, List<ItemStack> withdrawals) {
        if (stacks.isEmpty()) return true;
        List<Container> containers = new ArrayList<>();
        List<List<ItemStack>> slots = new ArrayList<>();
        for (BlockPos pos : settings.inputs()) {
            Container container = input(pos);
            if (container == null) return false;
            containers.add(container);
            List<ItemStack> copy = new ArrayList<>();
            for (int slot = 0; slot < container.getContainerSize(); slot++) copy.add(container.getItem(slot).copy());
            slots.add(copy);
        }
        for (ItemStack withdrawal : withdrawals) {
            int left = withdrawal.getCount();
            for (List<ItemStack> copy : slots) {
                for (int slot = 0; slot < copy.size() && left > 0; slot++) {
                    ItemStack current = copy.get(slot);
                    if (current.isEmpty() || !ItemStack.isSameItemSameComponents(current, withdrawal)) continue;
                    int taken = Math.min(left, current.getCount());
                    current.shrink(taken);
                    left -= taken;
                }
            }
        }
        for (ItemStack stack : stacks) {
            int remaining = stack.getCount();
            for (int pass = 0; pass < 2 && remaining > 0; pass++) {
                for (int index = 0; index < containers.size() && remaining > 0; index++) {
                    Container container = containers.get(index);
                    List<ItemStack> copy = slots.get(index);
                    for (int slot = 0; slot < copy.size() && remaining > 0; slot++) {
                        ItemStack current = copy.get(slot);
                        if (!container.canPlaceItem(slot, stack) || (pass == 0
                                ? current.isEmpty() || !ItemStack.isSameItemSameComponents(current, stack) : !current.isEmpty())) continue;
                        int moved = Math.min(remaining, container.getMaxStackSize(stack) - current.getCount());
                        if (moved <= 0) continue;
                        if (current.isEmpty()) copy.set(slot, stack.copyWithCount(moved));
                        else current.grow(moved);
                        remaining -= moved;
                    }
                }
            }
            if (remaining > 0) return false;
        }
        return true;
    }

    private boolean claim(Plan candidate) {
        List<ItemStack> returns = new ArrayList<>(candidate.remainders());
        if (!candidate.fuel().isEmpty() && candidate.fuel().hasCraftingRemainingItem()) {
            returns.add(candidate.fuel().copyWithCount(1).getCraftingRemainingItem());
        }
        if (!remainderRoom(returns, candidate.consumed())) {
            idle = Status.CHEF_REMAINDER_FULL;
            return false;
        }
        lease = tasks().claimAt(traveler, candidate.device(), "chef");
        if (lease == null) return false;
        plan = candidate;
        return true;
    }

    private void select() {
        List<Source> sources = sources();
        List<BlockPos> processors = settings.processors();
        if (processors.isEmpty()) return;
        int count = processors.size();
        int start = Math.floorMod(processorCursor, count);
        processorCursor = (start + 1) % count;
        boolean checkedCraft = false;
        for (int i = 0; i < count; i++) {
            int index = (start + i) % count;
            BlockPos device = processors.get(index);
            if (!validDevice(device)) continue;
            boolean selected;
            if (traveler.level().getBlockState(device).is(Blocks.CRAFTING_TABLE)) {
                if (checkedCraft) continue;
                checkedCraft = true;
                selected = selectCraft(device, sources);
            } else {
                selected = selectFurnace(device, sources);
            }
            if (selected) {
                processorCursor = (index + 1) % count;
                return;
            }
        }
    }

    private boolean selectCraft(BlockPos device, List<Source> sources) {
        var all = recipes.getAllRecipesFor(RecipeType.CRAFTING);
        int[] budget = {4096};
        for (int i = 0, count = Math.min(32, all.size()); i < count && budget[0] > 0; i++) {
            RecipeHolder<CraftingRecipe> holder = all.get(Math.floorMod(craftCursor++, all.size()));
            CraftingRecipe recipe = holder.value();
            if (recipe.getClass() != ShapedRecipe.class && recipe.getClass() != ShapelessRecipe.class) continue;
            if (recipe.isSpecial() || !meal(recipe.getResultItem(traveler.registryAccess()))) continue;
            int width = recipe instanceof ShapedRecipe shaped ? shaped.getWidth() : 3;
            int height = recipe instanceof ShapedRecipe shaped ? shaped.getHeight() : 3;
            List<Ingredient> ingredients = recipe.getIngredients();
            if (width < 1 || height < 1 || width > 3 || height > 3 || ingredients.isEmpty() || ingredients.size() > 9) continue;
            List<ItemStack> grid = new ArrayList<>();
            for (int slot = 0; slot < width * height; slot++) grid.add(ItemStack.EMPTY);
            int[] counts = sources.stream().mapToInt(source -> source.stack().getCount()).toArray();
            if (!assign(ingredients, 0, sources, counts, grid, budget)) continue;
            CraftingInput input = CraftingInput.of(width, height, grid);
            var selected = recipes.getRecipeFor(RecipeType.CRAFTING, input, (ServerLevel) traveler.level());
            if (selected.isEmpty() || !selected.get().id().equals(holder.id()) || !recipe.matches(input, traveler.level())) continue;
            ItemStack result = recipe.assemble(input, traveler.registryAccess());
            if (!meal(result)) continue;
            List<ItemStack> remainder = recipe.getRemainingItems(input).stream().filter(stack -> !stack.isEmpty())
                    .map(ItemStack::copy).toList();
            if (!room(List.of(result))) {
                idle = Status.STORAGE_FULL;
                continue;
            }
            List<ItemStack> consumed = grid.stream().filter(stack -> !stack.isEmpty()).map(ItemStack::copy).toList();
            if (claim(new Plan(Kind.CRAFT, device, holder.id(), grid, width, height, consumed,
                    List.of(result.copy()), remainder, ItemStack.EMPTY, ItemStack.EMPTY))) return true;
        }
        return false;
    }

    private boolean assign(List<Ingredient> ingredients, int index, List<Source> sources, int[] counts,
            List<ItemStack> grid, int[] budget) {
        if (index >= ingredients.size()) return true;
        if (ingredients.get(index).isEmpty()) return assign(ingredients, index + 1, sources, counts, grid, budget);
        for (int source = 0; source < sources.size(); source++) {
            if (--budget[0] < 0) return false;
            if (counts[source] <= 0 || !ingredients.get(index).test(sources.get(source).stack())) continue;
            counts[source]--;
            grid.set(index, sources.get(source).stack().copyWithCount(1));
            if (assign(ingredients, index + 1, sources, counts, grid, budget)) return true;
            counts[source]++;
            grid.set(index, ItemStack.EMPTY);
        }
        return false;
    }

    private RecipeType<? extends AbstractCookingRecipe> furnaceType(BlockPos device) {
        return traveler.level().getBlockState(device).is(Blocks.SMOKER) ? RecipeType.SMOKING : RecipeType.SMELTING;
    }

    @Nullable
    private RecipeHolder<? extends AbstractCookingRecipe> cookingRecipe(BlockPos device, ItemStack stack) {
        var holder = recipes.getRecipeFor(furnaceType(device), new SingleRecipeInput(stack), (ServerLevel) traveler.level()).orElse(null);
        return holder != null && (holder.value().getClass() == SmeltingRecipe.class || holder.value().getClass() == SmokingRecipe.class)
                && holder.value().getRemainingItems(new SingleRecipeInput(stack)).stream().allMatch(ItemStack::isEmpty) ? holder : null;
    }

    private int burnTime(BlockPos device, ItemStack fuel) {
        int duration = fuel.getBurnTime(furnaceType(device));
        return traveler.level().getBlockState(device).is(Blocks.SMOKER) ? duration / 2 : duration;
    }

    private int litTime(BlockPos device) {
        var furnace = (AbstractFurnaceBlockEntity) traveler.level().getBlockEntity(device);
        return Math.max(0, furnace.saveWithoutMetadata(traveler.registryAccess()).getInt("BurnTime"));
    }

    private int fuelPriority(ItemStack stack) {
        if (stack.is(Items.COAL) || stack.is(Items.CHARCOAL)) return 2;
        return stack.is(Items.COAL_BLOCK) ? 1 : 0;
    }

    @Nullable
    private FuelSupply fuelSupply(BlockPos device, AbstractFurnaceBlockEntity furnace, List<Source> sources,
            ItemStack raw, int rawCount, long minimumTime) {
        List<Source> candidates = new ArrayList<>();
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack stack = traveler.getSupplies().getItem(slot);
            if (fuelPriority(stack) == 0) continue;
            int count = inventory.availableForPersonalUse(slot);
            if (count > 0) candidates.add(new Source(null, slot, stack.copyWithCount(count)));
        }
        int personalSlots = candidates.size();
        candidates.addAll(sources);
        ItemStack existing = furnace.getItem(1);
        FuelSupply best = null;
        for (Source candidate : candidates) {
            ItemStack stack = candidate.stack();
            if (personalSlots > 0 && fuelPriority(stack) == 0) continue;
            if (!existing.isEmpty() && !ItemStack.isSameItemSameComponents(existing, stack)) continue;
            int burn = burnTime(device, stack);
            if (burn <= 0 || !furnace.canPlaceItem(1, stack)) continue;
            if (best != null && (fuelPriority(best.stack()) > fuelPriority(stack)
                    || fuelPriority(best.stack()) == fuelPriority(stack) && best.burnTime() >= burn)) continue;
            int carried = sourceCount(candidates.subList(0, personalSlots), stack);
            int available = carried + sourceCount(sources, stack);
            if (ItemStack.isSameItemSameComponents(raw, stack)) available -= rawCount;
            available = Math.min(available, furnace.getMaxStackSize(stack) - existing.getCount());
            if (stack.hasCraftingRemainingItem()) available = Math.min(available, 1 - existing.getCount());
            if (available > 0 && (long)burn * (available + existing.getCount()) >= minimumTime) {
                best = new FuelSupply(stack, available, burn, carried);
            }
        }
        return best;
    }

    private static int sourceCount(List<Source> sources, ItemStack stack) {
        return sources.stream().filter(source -> ItemStack.isSameItemSameComponents(source.stack(), stack))
                .mapToInt(source -> source.stack().getCount()).sum();
    }

    private long storedBurnTime(BlockPos device, AbstractFurnaceBlockEntity furnace) {
        ItemStack fuel = furnace.getItem(1);
        return (long)litTime(device) + (long)burnTime(device, fuel) * fuel.getCount();
    }

    private int cookProgress(AbstractFurnaceBlockEntity furnace) {
        return Math.max(0, furnace.saveWithoutMetadata(traveler.registryAccess()).getInt("CookTime"));
    }

    private int collectionCount(ItemStack output) {
        for (int amount = output.getCount(); amount > 0; amount--) {
            List<ItemStack> portion = List.of(output.copyWithCount(amount));
            if (room(portion) && inventory.canFit(portion)) return amount;
        }
        return 0;
    }

    private boolean selectFurnace(BlockPos device, List<Source> sources) {
        AbstractFurnaceBlockEntity furnace = (AbstractFurnaceBlockEntity) traveler.level().getBlockEntity(device);
        ItemStack output = furnace.getItem(2);
        if (meal(output)) {
            int amount = collectionCount(output);
            if (amount > 0) {
                return claim(new Plan(Kind.UNLOAD, device, ResourceLocation.fromNamespaceAndPath("traveler", "furnace_output"),
                        List.of(), 0, 0, List.of(), List.of(output.copyWithCount(amount)), List.of(), ItemStack.EMPTY, ItemStack.EMPTY));
            }
            idle = room(List.of(output.copyWithCount(1))) ? Status.CARRY_FULL : Status.STORAGE_FULL;
        }
        ItemStack fuelSlot = furnace.getItem(1);
        if (removableRemainder(device, furnace, fuelSlot)) {
            if (!inventory.canFit(List.of(fuelSlot))) {
                idle = Status.CARRY_FULL;
                return false;
            }
            return claim(new Plan(Kind.REMAINDER, device, ResourceLocation.fromNamespaceAndPath("traveler", "furnace_remainder"),
                    List.of(), 0, 0, List.of(), List.of(), List.of(fuelSlot.copy()), ItemStack.EMPTY, ItemStack.EMPTY));
        }
        if (!output.isEmpty() || settings.cookedMeals().isEmpty()) return false;
        ItemStack existing = furnace.getItem(0);
        if (!existing.isEmpty()) {
            var holder = cookingRecipe(device, existing);
            if (holder == null) return false;
            ItemStack result = holder.value().assemble(new SingleRecipeInput(existing), traveler.registryAccess());
            if (!selectedMeal(result)) return false;
            if (!room(List.of(result))) {
                idle = Status.STORAGE_FULL;
                return false;
            }
            int cookTime = Math.max(1, holder.value().getCookingTime());
            int progress = Math.min(cookTime - 1, cookProgress(furnace));
            int next = cookTime - progress;
            if (storedBurnTime(device, furnace) >= next) {
                idle = Status.CHEF_FURNACE_BUSY;
                return false;
            }
            int lit = litTime(device);
            var supply = fuelSupply(device, furnace, sources, ItemStack.EMPTY, 0, next - lit);
            if (supply == null) {
                idle = Status.CHEF_NO_FUEL;
                return false;
            }
            int existingFuel = fuelSlot.getCount();
            long desired = (long)cookTime * Math.min(MAX_FURNACE_BATCH, existing.getCount()) - progress - lit;
            long max = (long)supply.burnTime() * (existingFuel + supply.available());
            ItemStack fuel = supply.forTime(Math.min(desired, max), existingFuel);
            ItemStack personal = supply.fromSupplies(fuel);
            ItemStack borrow = fuel.copyWithCount(fuel.getCount() - personal.getCount());
            if (!inventory.canFit(List.of(borrow))) {
                fuel = supply.forTime(next - lit, existingFuel);
                personal = supply.fromSupplies(fuel);
                borrow = fuel.copyWithCount(fuel.getCount() - personal.getCount());
            }
            if (fuel.isEmpty() || !inventory.canFit(List.of(borrow))) {
                idle = Status.CARRY_FULL;
                return false;
            }
            return claim(new Plan(Kind.REFUEL, device, holder.id(), List.of(existing.copyWithCount(1)), 1, 1,
                    borrow.isEmpty() ? List.of() : List.of(borrow), List.of(result.copy()), List.of(), fuel, personal));
        }
        for (int i = 0, count = Math.min(32, sources.size()); i < count; i++) {
            Source raw = sources.get(Math.floorMod(cookingCursor++, sources.size()));
            var holder = cookingRecipe(device, raw.stack());
            if (holder == null) continue;
            ItemStack one = raw.stack().copyWithCount(1);
            ItemStack result = holder.value().assemble(new SingleRecipeInput(one), traveler.registryAccess());
            if (!selectedMeal(result)) continue;
            int availableRaw = sourceCount(sources, one);
            int limit = Math.min(MAX_FURNACE_BATCH, Math.min(availableRaw, furnace.getMaxStackSize(one)));
            limit = Math.min(limit, furnace.getMaxStackSize(result) / result.getCount());
            int cookTime = Math.max(1, holder.value().getCookingTime());
            int lit = litTime(device);
            long stored = (long)lit + (long)burnTime(device, fuelSlot) * fuelSlot.getCount();
            var supply = fuelSupply(device, furnace, sources, one, 1, cookTime - lit);
            for (int amount = limit; amount > 0; amount--) {
                long time = (long)cookTime * amount;
                ItemStack fuel = ItemStack.EMPTY;
                ItemStack personal = ItemStack.EMPTY;
                if (stored < time) {
                    if (supply == null) {
                        idle = Status.CHEF_NO_FUEL;
                        continue;
                    }
                    fuel = supply.forTime(time - lit, fuelSlot.getCount());
                    personal = supply.fromSupplies(fuel);
                    if (fuel.isEmpty() || ItemStack.isSameItemSameComponents(one, fuel)
                            && amount + fuel.getCount() - personal.getCount() > availableRaw) continue;
                }
                if (!room(List.of(result.copyWithCount(result.getCount() * amount)))) {
                    idle = Status.STORAGE_FULL;
                    continue;
                }
                ItemStack material = one.copyWithCount(amount);
                ItemStack borrow = fuel.copyWithCount(fuel.getCount() - personal.getCount());
                List<ItemStack> consumed = borrow.isEmpty() ? List.of(material) : List.of(material, borrow);
                if (!inventory.canFit(consumed)) {
                    idle = Status.CARRY_FULL;
                    continue;
                }
                if (claim(new Plan(Kind.LOAD, device, holder.id(), List.of(material), 1, 1, consumed,
                        List.of(result.copy()), List.of(), fuel, personal))) return true;
                break;
            }
        }
        return false;
    }

    private boolean recipeCurrent(Plan current) {
        if (current.kind() == Kind.UNLOAD || current.kind() == Kind.REMAINDER) return true;
        var found = recipes.byKey(current.recipe());
        if (found.isEmpty()) return false;
        if (current.kind() == Kind.CRAFT) {
            if (!(found.get().value() instanceof CraftingRecipe recipe)
                    || recipe.getClass() != ShapedRecipe.class && recipe.getClass() != ShapelessRecipe.class) return false;
            CraftingInput input = CraftingInput.of(current.width(), current.height(), current.grid());
            var selected = recipes.getRecipeFor(RecipeType.CRAFTING, input, (ServerLevel) traveler.level());
            if (selected.isEmpty() || !selected.get().id().equals(current.recipe()) || !recipe.matches(input, traveler.level())) return false;
            if (!ItemStack.matches(recipe.assemble(input, traveler.registryAccess()), current.products().getFirst())) return false;
            List<ItemStack> remainder = recipe.getRemainingItems(input).stream().filter(stack -> !stack.isEmpty()).toList();
            return sameStacks(remainder, current.remainders());
        }
        var selected = cookingRecipe(current.device(), current.grid().getFirst());
        return selectedMeal(current.products().getFirst()) && selected != null
                && selected.id().equals(current.recipe()) && ItemStack.matches(
                selected.value().assemble(new SingleRecipeInput(current.grid().getFirst().copyWithCount(1)), traveler.registryAccess()),
                current.products().getFirst());
    }

    private static boolean sameStacks(List<ItemStack> first, List<ItemStack> second) {
        if (first.size() != second.size()) return false;
        for (int i = 0; i < first.size(); i++) if (!ItemStack.matches(first.get(i), second.get(i))) return false;
        return true;
    }

    private Status perform(Plan current) {
        var view = TravelerWorksites.view(traveler);
        if (view == null || !view.error().isEmpty() || !settings.equals(view.settings())
                || !deviceMatches(current) || !EventHooks.canEntityGrief(traveler.level(), traveler)
                || !recipeCurrent(current)) return Status.CHEF_RECHECK;
        if (current.kind() != Kind.UNLOAD) {
            List<ItemStack> products = current.products();
            if (current.kind() == Kind.LOAD) {
                ItemStack one = products.getFirst();
                products = List.of(one.copyWithCount(one.getCount() * current.grid().getFirst().getCount()));
            }
            if (!room(products)) return Status.STORAGE_FULL;
        }
        List<ItemStack> returns = new ArrayList<>(current.remainders());
        if (!current.fuel().isEmpty() && current.fuel().hasCraftingRemainingItem()) {
            returns.add(current.fuel().copyWithCount(1).getCraftingRemainingItem());
        }
        // Ingredients are already withdrawn here, so check the containers as they actually are now.
        if (!remainderRoom(returns)) return Status.CHEF_REMAINDER_FULL;
        if (current.kind() == Kind.CRAFT) {
            return inventory.finishKitchen(current.consumed(), current.products(), current.remainders(), () -> true)
                    ? Status.WAITING : Status.CARRY_FULL;
        }
        AbstractFurnaceBlockEntity furnace = (AbstractFurnaceBlockEntity) traveler.level().getBlockEntity(current.device());
        if (current.kind() == Kind.UNLOAD) {
            ItemStack result = furnace.getItem(2);
            ItemStack expected = current.products().getFirst();
            if (!meal(result) || !ItemStack.isSameItemSameComponents(result, expected)) return Status.CHEF_RECHECK;
            int amount = Math.min(result.getCount(), expected.getCount());
            List<ItemStack> portion = List.of(result.copyWithCount(amount));
            if (!room(portion)) return Status.STORAGE_FULL;
            return inventory.finishKitchen(List.of(), portion, List.of(), () -> {
                furnace.removeItem(2, amount);
                furnace.setChanged();
                return true;
            }) ? Status.WAITING : Status.CARRY_FULL;
        }
        if (current.kind() == Kind.REMAINDER) {
            ItemStack remainder = furnace.getItem(1);
            if (!ItemStack.matches(remainder, current.remainders().getFirst())
                    || !removableRemainder(current.device(), furnace, remainder)) return Status.CHEF_RECHECK;
            return inventory.finishKitchen(List.of(), List.of(), List.of(remainder.copy()), () -> {
                furnace.setItem(1, ItemStack.EMPTY);
                furnace.setChanged();
                return true;
            }) ? Status.WAITING : Status.CARRY_FULL;
        }
        ItemStack raw = furnace.getItem(0);
        if (!furnace.getItem(2).isEmpty() || (current.kind() == Kind.LOAD ? !raw.isEmpty()
                : raw.isEmpty() || !ItemStack.isSameItemSameComponents(raw, current.grid().getFirst()))) return Status.CHEF_FURNACE_BUSY;
        ItemStack fuel = current.fuel();
        ItemStack existingFuel = furnace.getItem(1);
        var holder = cookingRecipe(current.device(), current.grid().getFirst());
        if (holder == null) return Status.CHEF_RECHECK;
        int burnTime = burnTime(current.device(), fuel.isEmpty() ? existingFuel : fuel);
        int fuelCount = existingFuel.getCount() + fuel.getCount();
        long burnAvailable = (long)litTime(current.device()) + (long)burnTime * fuelCount;
        if ((!fuel.isEmpty() && (!existingFuel.isEmpty() && !ItemStack.isSameItemSameComponents(existingFuel, fuel)
                || burnTime <= 0 || !furnace.canPlaceItem(1, fuel)))
                || (fuel.isEmpty() && burnAvailable < Math.max(1, holder.value().getCookingTime()))
                || fuelCount > furnace.getMaxStackSize(fuel.isEmpty() ? existingFuel : fuel)) {
            return Status.CHEF_NO_FUEL;
        }
        if (current.kind() == Kind.LOAD && (!furnace.canPlaceItem(0, current.grid().getFirst())
                || current.grid().getFirst().getCount() > furnace.getMaxStackSize(current.grid().getFirst()))) return Status.CHEF_RECHECK;
        // The furnace creates its own fuel remainder when it ignites. Only REMAINDER can take it.
        return inventory.finishKitchen(current.consumed(), List.of(), List.of(), current.personalFuel(), () -> {
            if (!fuel.isEmpty()) furnace.setItem(1, fuel.copyWithCount(existingFuel.getCount() + fuel.getCount()));
            if (current.kind() == Kind.LOAD) furnace.setItem(0, current.grid().getFirst().copy());
            furnace.setChanged();
            return true;
        }) ? Status.WAITING : Status.CARRY_FULL;
    }
}
