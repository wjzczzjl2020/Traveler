package com.traveler.worksite;

import com.traveler.compat.TravelerFarmersDelight;
import com.traveler.entity.TravelerEntity;
import java.util.ArrayList;
import java.util.List;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;

public record TravelerWorksiteSettings(@Nullable BlockPos ranchMin, @Nullable BlockPos ranchMax,
        List<AnimalRule> animals, List<BlockPos> inputs, List<BlockPos> processors, @Nullable BlockPos mealOutput,
        boolean shearing, boolean eggCollection, boolean eggHatching, List<ResourceLocation> cookedMeals) {
    public static final int MAX_COOKED_MEALS = 6;
    public static final int MAX_ANIMALS = 64;
    public static final int MAX_INPUTS = 8;
    public static final int MAX_PROCESSORS = 8;
    public static final int MAX_HORIZONTAL = 32;
    public static final int MAX_HEIGHT = 16;
    public static final int MAX_VOLUME = 16384;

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
    }

    public TravelerWorksiteSettings withCookedMeals(List<ResourceLocation> meals) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, meals);
    }

    public TravelerWorksiteSettings withMealOutput(@Nullable BlockPos output) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, output,
                shearing, eggCollection, eggHatching, cookedMeals);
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

    public static BlockPos ranchTop(BlockPos lower, BlockPos upper) {
        // The scepter selects the floor block itself, below the animal's feet.
        return upper.getY() >= lower.getY() + 2 ? upper : new BlockPos(upper.getX(), lower.getY() + 2, upper.getZ());
    }

    public static TravelerWorksiteSettings defaults() {
        return new TravelerWorksiteSettings(null, null,
                List.of(new AnimalRule(Animal.PIG, true, 8), new AnimalRule(Animal.COW, true, 8),
                        new AnimalRule(Animal.SHEEP, true, 8), new AnimalRule(Animal.CHICKEN, true, 8)),
                List.of(), List.of(), null, true, true, false, List.of());
    }
}
