package com.traveler.worksite;

import com.traveler.compat.TravelerFarmersDelight;
import com.traveler.entity.TravelerEntity;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;

public record TravelerWorksiteSettings(@Nullable BlockPos ranchMin, @Nullable BlockPos ranchMax,
        List<AnimalRule> animals, List<BlockPos> inputs, List<BlockPos> processors, @Nullable BlockPos mealOutput,
        boolean shearing, boolean eggCollection, boolean eggHatching, List<ResourceLocation> cookedMeals,
        int repairThreshold, List<BlockPos> smelters, List<ResourceLocation> smeltItems) {
    public static final int MAX_COOKED_MEALS = 6;
    public static final int MAX_ANIMALS = 64;
    public static final int MAX_INPUTS = 8;
    public static final int MAX_PROCESSORS = 8;
    public static final int MAX_SMELTERS = 8;
    public static final int MAX_SMELT_ITEMS = 6;
    public static final int MAX_HORIZONTAL = 32;
    public static final int MAX_HEIGHT = 16;
    public static final int MAX_VOLUME = 16384;
    public static final int DEFAULT_REPAIR_THRESHOLD = 20;
    public static final int MIN_REPAIR_THRESHOLD = 5;
    public static final int MAX_REPAIR_THRESHOLD = 90;
    public static final int REPAIR_THRESHOLD_STEP = 5;

    public enum Animal {
        PIG, COW, SHEEP, CHICKEN
    }

    public record AnimalRule(Animal animal, boolean enabled, int target) {
    }

    public TravelerWorksiteSettings {
        ranchMin = ranchMin == null ? null : ranchMin.immutable();
        ranchMax = ranchMax == null ? null : ranchMax.immutable();
        animals = List.copyOf(animals);
        inputs = inputs.stream().map(BlockPos::immutable).toList();
        processors = processors.stream().map(BlockPos::immutable).toList();
        mealOutput = mealOutput == null ? null : mealOutput.immutable();
        cookedMeals = cookedMeals.stream().distinct().limit(MAX_COOKED_MEALS).toList();
        smelters = smelters.stream().map(BlockPos::immutable).toList();
        smeltItems = smeltItems.stream().distinct().limit(MAX_SMELT_ITEMS).toList();
    }

    public TravelerWorksiteSettings withCookedMeals(List<ResourceLocation> meals) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, meals, repairThreshold, smelters, smeltItems);
    }

    public TravelerWorksiteSettings withMealOutput(@Nullable BlockPos output) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, output,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems);
    }

    public TravelerWorksiteSettings withInputs(List<BlockPos> newInputs) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, newInputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems);
    }

    public TravelerWorksiteSettings withProcessors(List<BlockPos> newProcessors) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, newProcessors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems);
    }

    public TravelerWorksiteSettings withRepairThreshold(int threshold) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, threshold, smelters, smeltItems);
    }

    public TravelerWorksiteSettings withSmelters(List<BlockPos> newSmelters) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, newSmelters, smeltItems);
    }

    public TravelerWorksiteSettings withSmeltItems(List<ResourceLocation> items) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, items);
    }

    public static List<ResourceLocation> cookingChoices(TravelerEntity traveler) {
        var recipes = traveler.level().getRecipeManager();
        List<net.minecraft.world.item.ItemStack> results = new ArrayList<>();
        recipes.getAllRecipesFor(RecipeType.SMELTING).stream()
                .filter(holder -> holder.value().getClass() == SmeltingRecipe.class)
                .forEach(holder -> results.add(holder.value().getResultItem(traveler.registryAccess())));
        recipes.getAllRecipesFor(RecipeType.SMOKING).stream()
                .filter(holder -> holder.value().getClass() == SmokingRecipe.class)
                .forEach(holder -> results.add(holder.value().getResultItem(traveler.registryAccess())));
        for (var holder : TravelerFarmersDelight.cookingRecipes(recipes)) {
            results.add(holder.value().getResultItem(traveler.registryAccess()));
        }
        for (var holder : TravelerFarmersDelight.cuttingRecipes(recipes)) {
            results.add(holder.value().getResultItem(traveler.registryAccess()));
        }
        return results.stream()
                .filter(stack -> !stack.isEmpty() && stack.getFoodProperties(traveler) != null)
                .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()))
                .distinct().sorted().toList();
    }

    /** 铁匠可登记的熔炼成品：SMELTING 与 BLASTING 配方成品，排除食物。 */
    public static List<ResourceLocation> smeltingChoices(TravelerEntity traveler) {
        var recipes = traveler.level().getRecipeManager();
        List<ItemStack> results = new ArrayList<>();
        recipes.getAllRecipesFor(RecipeType.SMELTING)
                .forEach(holder -> results.add(holder.value().getResultItem(traveler.registryAccess())));
        recipes.getAllRecipesFor(RecipeType.BLASTING)
                .forEach(holder -> results.add(holder.value().getResultItem(traveler.registryAccess())));
        return results.stream()
                .filter(stack -> !stack.isEmpty() && stack.getFoodProperties(traveler) == null)
                .map(stack -> BuiltInRegistries.ITEM.getKey(stack.getItem()))
                .distinct().sorted().toList();
    }

    /** 两种成品之间是否存在直接或传递的熔炼关系（谁可烧成谁）。 */
    public static boolean sameSmeltChain(RecipeManager recipes, HolderLookup.Provider registries,
            ResourceLocation first, ResourceLocation second) {
        if (first == null || second == null || first.equals(second)) return false;
        Map<ResourceLocation, Set<ResourceLocation>> edges = new HashMap<>();
        collectSmeltEdges(recipes, registries, edges);
        return reachable(edges, first, second) || reachable(edges, second, first);
    }

    public static boolean sameSmeltChain(TravelerEntity traveler, ResourceLocation first, ResourceLocation second) {
        return sameSmeltChain(traveler.level().getRecipeManager(), traveler.registryAccess(), first, second);
    }

    public static boolean smeltChainConflict(RecipeManager recipes, HolderLookup.Provider registries,
            List<ResourceLocation> selected) {
        for (int i = 0; i < selected.size(); i++) {
            for (int j = i + 1; j < selected.size(); j++) {
                if (sameSmeltChain(recipes, registries, selected.get(i), selected.get(j))) return true;
            }
        }
        return false;
    }

    private static void collectSmeltEdges(RecipeManager recipes, HolderLookup.Provider registries,
            Map<ResourceLocation, Set<ResourceLocation>> edges) {
        for (RecipeHolder<SmeltingRecipe> holder : recipes.getAllRecipesFor(RecipeType.SMELTING)) {
            addSmeltEdges(holder.value(), registries, edges);
        }
        for (RecipeHolder<BlastingRecipe> holder : recipes.getAllRecipesFor(RecipeType.BLASTING)) {
            addSmeltEdges(holder.value(), registries, edges);
        }
    }

    private static void addSmeltEdges(Recipe<?> recipe, HolderLookup.Provider registries,
            Map<ResourceLocation, Set<ResourceLocation>> edges) {
        ItemStack result = recipe.getResultItem(registries);
        if (result.isEmpty()) return;
        ResourceLocation out = BuiltInRegistries.ITEM.getKey(result.getItem());
        for (Ingredient ingredient : recipe.getIngredients()) {
            if (ingredient.isEmpty()) continue;
            for (ItemStack input : ingredient.getItems()) {
                if (input.isEmpty()) continue;
                ResourceLocation in = BuiltInRegistries.ITEM.getKey(input.getItem());
                edges.computeIfAbsent(in, unused -> new HashSet<>()).add(out);
            }
        }
    }

    private static boolean reachable(Map<ResourceLocation, Set<ResourceLocation>> edges,
            ResourceLocation from, ResourceLocation to) {
        ArrayDeque<ResourceLocation> queue = new ArrayDeque<>();
        Set<ResourceLocation> seen = new HashSet<>();
        queue.add(from);
        seen.add(from);
        while (!queue.isEmpty()) {
            ResourceLocation current = queue.removeFirst();
            if (current.equals(to)) return true;
            for (ResourceLocation next : edges.getOrDefault(current, Set.of())) {
                if (seen.add(next)) queue.addLast(next);
            }
        }
        return false;
    }

    public static BlockPos ranchTop(BlockPos lower, BlockPos upper) {
        // The scepter selects the floor block itself, below the animal's feet.
        return upper.getY() >= lower.getY() + 2 ? upper : new BlockPos(upper.getX(), lower.getY() + 2, upper.getZ());
    }

    public static TravelerWorksiteSettings defaults() {
        return new TravelerWorksiteSettings(null, null,
                List.of(new AnimalRule(Animal.PIG, true, 8), new AnimalRule(Animal.COW, true, 8),
                        new AnimalRule(Animal.SHEEP, true, 8), new AnimalRule(Animal.CHICKEN, true, 8)),
                List.of(), List.of(), null, true, true, false, List.of(), DEFAULT_REPAIR_THRESHOLD,
                List.of(), List.of());
    }
}
