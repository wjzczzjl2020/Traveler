package com.traveler.worksite;

import com.traveler.compat.TravelerFarmersDelight;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression;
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
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SmeltingRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public record TravelerWorksiteSettings(@Nullable BlockPos ranchMin, @Nullable BlockPos ranchMax,
        List<AnimalRule> animals, List<BlockPos> inputs, List<BlockPos> processors, @Nullable BlockPos mealOutput,
        boolean shearing, boolean eggCollection, boolean eggHatching, List<ResourceLocation> cookedMeals,
        int repairThreshold, List<BlockPos> smelters, List<ResourceLocation> smeltItems, Alchemy alchemy) {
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
    // 炼金工坊点位与携带清单上限（沿用既有工作区点位数量级：种植区 8、酿造台 4、水源 4、工作台 2、材料箱 1、清单 5 条）。
    public static final int MAX_PLOTS = 8;
    public static final int MAX_STANDS = 4;
    public static final int MAX_WATERS = 4;
    public static final int MAX_TABLES = 2;
    public static final int MAX_ALCHEMY_MATERIALS = 1;
    public static final int MAX_POTIONS = 5;
    public static final int MAX_ORDERS = 5;
    public static final int MIN_POTION_TARGET = 1;
    public static final int MAX_POTION_TARGET = 64;
    public static final int DEFAULT_POTION_TARGET = 3;
    public static final int POTION_TARGET_STEP = 1;

    public enum Animal {
        PIG, COW, SHEEP, CHICKEN
    }

    public record AnimalRule(Animal animal, boolean enabled, int target) {
    }

    /** 炼金携带清单条目（战斗用）：正面喷溅药水终品所属的药水系列 + 目标持有数量（1—64）。 */
    public record PotionRule(ResourceLocation potion, int target) {
        public PotionRule {
            potion = potion == null ? TravelerProgression.POTION_HEALING : potion;
            target = Math.clamp(target, MIN_POTION_TARGET, MAX_POTION_TARGET);
        }
    }

    /** 玩家订单药水的成品形态：普通/喷溅/滞留。 */
    public enum PotionForm {
        DRINK("potion", Items.POTION),
        SPLASH("splash_potion", Items.SPLASH_POTION),
        LINGERING("lingering_potion", Items.LINGERING_POTION);

        public final String id;
        public final Item item;

        PotionForm(String id, Item item) {
            this.id = id;
            this.item = item;
        }

        public ItemStack defaultStack() {
            return new ItemStack(item);
        }

        @Nullable
        public static PotionForm fromId(String id) {
            for (PotionForm form : values()) if (form.id.equals(id)) return form;
            return null;
        }

        @Nullable
        public static PotionForm fromItem(ItemStack stack) {
            for (PotionForm form : values()) if (stack.is(form.item)) return form;
            return null;
        }
    }

    /** 玩家订单条目：任意原版药水 + 形态（普通/喷溅/滞留）+ 目标数量（1—64）。 */
    public record PotionOrder(PotionForm form, ResourceLocation potion, int target) {
        public PotionOrder {
            form = form == null ? PotionForm.DRINK : form;
            potion = potion == null ? TravelerProgression.POTION_HEALING : potion;
            target = Math.clamp(target, MIN_POTION_TARGET, MAX_POTION_TARGET);
        }
    }

    /** 炼金工坊专属点位：灵魂沙种植地块、酿造台、水源（水方块或盛水炼药锅）、工作台、战斗携带清单与玩家订单清单。 */
    public record Alchemy(List<BlockPos> plots, List<BlockPos> stands, List<BlockPos> waters,
            List<BlockPos> tables, List<PotionRule> potions, List<PotionOrder> orders) {
        public static final Alchemy EMPTY = new Alchemy(List.of(), List.of(), List.of(), List.of(), List.of(), List.of());

        public Alchemy {
            plots = plots == null ? List.of() : plots.stream().map(BlockPos::immutable).toList();
            stands = stands == null ? List.of() : stands.stream().map(BlockPos::immutable).toList();
            waters = waters == null ? List.of() : waters.stream().map(BlockPos::immutable).toList();
            tables = tables == null ? List.of() : tables.stream().map(BlockPos::immutable).toList();
            List<PotionRule> distinct = new ArrayList<>();
            if (potions != null) {
                Set<ResourceLocation> seen = new HashSet<>();
                for (PotionRule rule : potions) {
                    if (rule == null || rule.potion() == null || !seen.add(rule.potion())) continue;
                    distinct.add(rule);
                    if (distinct.size() >= MAX_POTIONS) break;
                }
            }
            potions = List.copyOf(distinct);
            List<PotionOrder> distinctOrders = new ArrayList<>();
            if (orders != null) {
                Set<String> seen = new HashSet<>();
                for (PotionOrder order : orders) {
                    if (order == null || order.potion() == null || !seen.add(order.form().name() + "|" + order.potion())) continue;
                    distinctOrders.add(order);
                    if (distinctOrders.size() >= MAX_ORDERS) break;
                }
            }
            orders = List.copyOf(distinctOrders);
        }

        public boolean isEmpty() {
            return plots.isEmpty() && stands.isEmpty() && waters.isEmpty() && tables.isEmpty()
                    && potions.isEmpty() && orders.isEmpty();
        }

        public Alchemy withPlots(List<BlockPos> newPlots) {
            return new Alchemy(newPlots, stands, waters, tables, potions, orders);
        }

        public Alchemy withStands(List<BlockPos> newStands) {
            return new Alchemy(plots, newStands, waters, tables, potions, orders);
        }

        public Alchemy withWaters(List<BlockPos> newWaters) {
            return new Alchemy(plots, stands, newWaters, tables, potions, orders);
        }

        public Alchemy withTables(List<BlockPos> newTables) {
            return new Alchemy(plots, stands, waters, newTables, potions, orders);
        }

        public Alchemy withPotions(List<PotionRule> newPotions) {
            return new Alchemy(plots, stands, waters, tables, newPotions, orders);
        }

        public Alchemy withOrders(List<PotionOrder> newOrders) {
            return new Alchemy(plots, stands, waters, tables, potions, newOrders);
        }

        @Nullable
        public PotionRule rule(ResourceLocation potion) {
            for (PotionRule rule : potions) {
                if (rule.potion().equals(potion)) return rule;
            }
            return null;
        }

        public int orderIndex(PotionForm form, ResourceLocation potion) {
            for (int i = 0; i < orders.size(); i++) {
                if (orders.get(i).form() == form && orders.get(i).potion().equals(potion)) return i;
            }
            return -1;
        }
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
        alchemy = alchemy == null ? Alchemy.EMPTY : alchemy;
    }

    public TravelerWorksiteSettings withCookedMeals(List<ResourceLocation> meals) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, meals, repairThreshold, smelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withMealOutput(@Nullable BlockPos output) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, output,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withInputs(List<BlockPos> newInputs) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, newInputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withProcessors(List<BlockPos> newProcessors) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, newProcessors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withRepairThreshold(int threshold) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, threshold, smelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withSmelters(List<BlockPos> newSmelters) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, newSmelters, smeltItems, alchemy);
    }

    public TravelerWorksiteSettings withSmeltItems(List<ResourceLocation> items) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, items, alchemy);
    }

    public TravelerWorksiteSettings withAlchemy(Alchemy newAlchemy) {
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems,
                newAlchemy == null ? Alchemy.EMPTY : newAlchemy);
    }

    /** 炼金水源判定：流动水不可，需为水源方块或盛水炼药锅。 */
    public static boolean isAlchemyWaterSource(BlockState state) {
        if (state.is(Blocks.WATER)) {
            return state.getFluidState().isSource();
        }
        return state.is(Blocks.WATER_CAULDRON);
    }

    /** 携带清单药水系列对应的喷溅药水终品图标/物品。 */
    public static ItemStack splashPotionStack(ResourceLocation series) {
        ItemStack stack = new ItemStack(Items.SPLASH_POTION);
        BuiltInRegistries.POTION.getHolder(ResourceKey.create(Registries.POTION, series))
                .ifPresent(holder -> stack.set(DataComponents.POTION_CONTENTS, new PotionContents(holder)));
        return stack;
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
                List.of(), List.of(), Alchemy.EMPTY);
    }
}
