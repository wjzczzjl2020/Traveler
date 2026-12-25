package com.traveler.compat;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.fml.ModList;

/**
 * 农夫乐事（Farmer's Delight）可选兼容入口。
 *
 * <p>本类不引用任何农夫乐事类型，只通过 NeoForge 的模组列表、原版注册表与
 * {@code DataComponents.FOOD} 读取食物数据。未安装农夫乐事时所有查询返回 false，
 * 不加载其类、不注册事件，Traveler 既有行为不变。</p>
 *
 * <p>1.1.0-1 食物兼容只复用 {@code TravelerFood} 的治疗、冷却、禁食标签与容器返还规则：
 * 读取食物真实的 {@link FoodProperties}，不复制农夫乐事食物实现、资源或玩家专属效果。</p>
 */
public final class TravelerFarmersDelight {
    public static final String MOD_ID = "farmersdelight";
    private static final String NAMESPACE = "farmersdelight";
    /** 农夫乐事刀具标签；1.1.0-2 起农民可将刀具作为工作工具手持，用于水稻落穗等刀具掉落。 */
    private static final TagKey<Item> KNIVES = TagKey.create(Registries.ITEM,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "tools/knives"));
    private static final ResourceLocation COOKING_TYPE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "cooking");
    private static final ResourceLocation CUTTING_TYPE = ResourceLocation.fromNamespaceAndPath(MOD_ID, "cutting");
    private static final TagKey<Block> HEAT_SOURCES = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "heat_sources"));
    private static final TagKey<Block> HEAT_CONDUCTORS = TagKey.create(Registries.BLOCK,
            ResourceLocation.fromNamespaceAndPath(MOD_ID, "heat_conductors"));

    private TravelerFarmersDelight() {
    }

    public static boolean isKnife(ItemStack stack) {
        return isLoaded() && !stack.isEmpty() && stack.is(KNIVES);
    }

    /**
     * 1.1.0-3 支持的农夫乐事工作容器：篮子与各类橱柜。
     * 烹饪锅、砧板采用独立加工流程，不在此容器白名单内。
     */
    public static boolean isSupportedContainerBlock(Block block) {
        if (!isLoaded()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        if (!NAMESPACE.equals(id.getNamespace())) return false;
        String path = id.getPath();
        return path.equals("basket") || path.equals("wooden_basket") || path.equals("bamboo_basket")
                || path.endsWith("_cabinet");
    }

    public static boolean isLoaded() {
        return ModList.get().isLoaded(MOD_ID);
    }

    /** 1.1.0-4：通过方块注册表 ID 识别农夫乐事烹饪锅，不引用其方块类。 */
    public static boolean isCookingPot(BlockState state) {
        if (!isLoaded()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return NAMESPACE.equals(id.getNamespace()) && "cooking_pot".equals(id.getPath());
    }

    public static boolean isCookingPotRecipe(Recipe<?> recipe) {
        return isLoaded() && recipe != null
                && COOKING_TYPE.equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()));
    }

    /** 读取农夫乐事烹饪配方列表；未安装或配方类型缺失时返回空列表。 */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static List<RecipeHolder<?>> cookingRecipes(RecipeManager manager) {
        if (!isLoaded()) return List.of();
        RecipeType type = BuiltInRegistries.RECIPE_TYPE.get(COOKING_TYPE);
        if (type == null) return List.of();
        List<?> all = manager.getAllRecipesFor(type);
        List<RecipeHolder<?>> result = new ArrayList<>();
        for (Object entry : all) {
            if (entry instanceof RecipeHolder<?> holder) result.add(holder);
        }
        return result;
    }

    /**
     * 烹饪锅成品所需容器（碗、瓶子、南瓜等）。
     * 优先调用农夫乐事配方公开的 getOutputContainer，缺失时回退到成品的合成返还物。
     */
    public static ItemStack outputContainer(Recipe<?> recipe, ItemStack result) {
        if (!isCookingPotRecipe(recipe)) return ItemStack.EMPTY;
        try {
            Object value = recipe.getClass().getMethod("getOutputContainer").invoke(recipe);
            if (value instanceof ItemStack stack) return stack.copy();
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return result.isEmpty() ? ItemStack.EMPTY : result.copyWithCount(1).getCraftingRemainingItem().copy();
    }

    /** 按农夫乐事加热规则读取下方热源/导热方块，不直接引用其接口或类。 */
    public static boolean isPotHeated(ServerLevel level, BlockPos pos) {
        if (!isLoaded()) return false;
        BlockState below = level.getBlockState(pos.below());
        if (heatedBy(below)) return true;
        return below.is(HEAT_CONDUCTORS) && heatedBy(level.getBlockState(pos.below(2)));
    }

    private static boolean heatedBy(BlockState state) {
        if (!state.is(HEAT_SOURCES)) return false;
        return !state.hasProperty(BlockStateProperties.LIT) || state.getValue(BlockStateProperties.LIT);
    }

    /**
     * 烹饪锅消耗原料后由农夫乐事自身弹出的残余容器（桶、碗、玻璃瓶等）。
     * 仅读取原版物品返还属性与农夫乐事公开规则，不引用其类型；用于厨师把残余容器收回登记输入箱。
     */
    public static ItemStack potIngredientRemainder(ItemStack stack) {
        if (!isLoaded() || stack.isEmpty()) return ItemStack.EMPTY;
        ItemStack single = stack.copyWithCount(1);
        if (single.hasCraftingRemainingItem()) {
            ItemStack remainder = single.getCraftingRemainingItem().copy();
            if (!remainder.isEmpty()) return remainder;
        }
        if (single.is(Items.POWDER_SNOW_BUCKET) || single.is(Items.AXOLOTL_BUCKET) || single.is(Items.COD_BUCKET)
                || single.is(Items.PUFFERFISH_BUCKET) || single.is(Items.SALMON_BUCKET)
                || single.is(Items.TROPICAL_FISH_BUCKET)) {
            return new ItemStack(Items.BUCKET);
        }
        if (single.is(Items.SUSPICIOUS_STEW) || single.is(Items.MUSHROOM_STEW)
                || single.is(Items.RABBIT_STEW) || single.is(Items.BEETROOT_SOUP)) {
            return new ItemStack(Items.BOWL);
        }
        if (single.is(Items.POTION) || single.is(Items.SPLASH_POTION)
                || single.is(Items.LINGERING_POTION) || single.is(Items.EXPERIENCE_BOTTLE)) {
            return new ItemStack(Items.GLASS_BOTTLE);
        }
        return ItemStack.EMPTY;
    }

    /** 1.1.0-5：通过方块注册表 ID 识别农夫乐事砧板，不引用其方块类。 */
    public static boolean isCuttingBoard(BlockState state) {
        if (!isLoaded()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        return NAMESPACE.equals(id.getNamespace()) && "cutting_board".equals(id.getPath());
    }

    public static boolean isCuttingRecipe(Recipe<?> recipe) {
        return isLoaded() && recipe != null
                && CUTTING_TYPE.equals(BuiltInRegistries.RECIPE_TYPE.getKey(recipe.getType()));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public static List<RecipeHolder<?>> cuttingRecipes(RecipeManager manager) {
        if (!isLoaded()) return List.of();
        RecipeType type = BuiltInRegistries.RECIPE_TYPE.get(CUTTING_TYPE);
        if (type == null) return List.of();
        List<?> all = manager.getAllRecipesFor(type);
        List<RecipeHolder<?>> result = new ArrayList<>();
        for (Object entry : all) {
            if (entry instanceof RecipeHolder<?> holder) result.add(holder);
        }
        return result;
    }

    /** 通过配方公开的 getTool() 校验工具，不复制农夫乐事配方实现。 */
    public static boolean cuttingToolMatches(Recipe<?> recipe, ItemStack tool) {
        if (!isCuttingRecipe(recipe) || tool.isEmpty()) return false;
        try {
            Object value = recipe.getClass().getMethod("getTool").invoke(recipe);
            if (value instanceof Ingredient ingredient) return ingredient.test(tool);
        } catch (ReflectiveOperationException | RuntimeException ignored) {
        }
        return false;
    }

    /** 农夫乐事砧板是否处于“工具被雕刻在板上”的状态。 */
    public static boolean cuttingBoardCarving(BlockEntity blockEntity) {
        if (!isLoaded()) return false;
        try {
            Object value = blockEntity.getClass().getMethod("isItemCarvingBoard").invoke(blockEntity);
            return value instanceof Boolean flag && flag;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    /**
     * 调用砧板自身的公开加工入口。农夫乐事自己的发射器逻辑同样以 player=null 调用，
     * 因此不会触发玩家统计、消息、成就或使用 FakePlayer；配方、随机掉落和工具耐久
     * 全部由砧板方块实体自身处理。
     */
    public static boolean cuttingBoardProcess(BlockEntity blockEntity, ItemStack tool) {
        if (!isLoaded()) return false;
        try {
            Object value = blockEntity.getClass()
                    .getMethod("processStoredItemUsingTool", ItemStack.class, Player.class)
                    .invoke(blockEntity, tool, null);
            return value instanceof Boolean success && success;
        } catch (ReflectiveOperationException | RuntimeException ignored) {
            return false;
        }
    }

    public static boolean isFarmersDelightItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return NAMESPACE.equals(id.getNamespace());
    }

    /**
     * 是否为已安装农夫乐事时、带有真实食物组件的农夫乐事食物。
     * 饮料等没有 {@code DataComponents.FOOD} 的自定义消耗品不在此列。
     */
    public static boolean isFarmersDelightFood(ItemStack stack) {
        return isLoaded() && isFarmersDelightItem(stack) && stack.has(DataComponents.FOOD);
    }

    /**
     * 容器返还：优先使用食物组件声明的转化容器，其次使用物品自带的合成返还物。
     * 农夫乐事的碗装食物与瓶装食物均在物品属性中声明了合成返还物，因此无需复制其实现。
     * 若返还物与刚消耗的食物完全相同，则视为无返还，避免不消耗却反复治疗。
     */
    public static ItemStack remainder(ItemStack consumed, FoodProperties food) {
        ItemStack remainder = food.usingConvertsTo().map(ItemStack::copy)
                .orElseGet(() -> consumed.copyWithCount(1).getCraftingRemainingItem().copy());
        if (remainder.isEmpty() || ItemStack.isSameItemSameComponents(remainder, consumed.copyWithCount(1))) {
            return ItemStack.EMPTY;
        }
        return remainder;
    }
}
