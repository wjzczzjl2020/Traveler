package com.traveler;

import com.traveler.block.HighbackChairBlock;
import com.traveler.block.JoiningTableBlock;
import com.traveler.entity.ChairSeatEntity;
import com.traveler.entity.TravelerBrutalSlow;
import com.traveler.entity.TravelerArmorBreak;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerFishingHook;
import com.traveler.inventory.TravelerMenu;
import com.traveler.item.CommandScepterItem;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tier;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.common.DeferredSpawnEggItem;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;

public final class TravelerRegistries {
    private static final DeferredRegister<EntityType<?>> ENTITY_TYPES = DeferredRegister.create(Registries.ENTITY_TYPE, TravelerMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TravelerMod.MOD_ID);
    private static final DeferredRegister<net.minecraft.world.level.block.Block> BLOCKS = DeferredRegister.create(Registries.BLOCK, TravelerMod.MOD_ID);
    public static final DeferredHolder<net.minecraft.world.level.block.Block, HighbackChairBlock> GOLDEN_HIGHBACK_CHAIR = BLOCKS.register("golden_highback_chair",
            () -> new HighbackChairBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
                    .strength(2.5F).sound(net.minecraft.world.level.block.SoundType.WOOD).noOcclusion().ignitedByLava()));
    public static final DeferredHolder<net.minecraft.world.level.block.Block, JoiningTableBlock> GOLDEN_JOINING_TABLE = BLOCKS.register("golden_joining_table",
            () -> new JoiningTableBlock(net.minecraft.world.level.block.state.BlockBehaviour.Properties.of()
                    .strength(2.5F).sound(net.minecraft.world.level.block.SoundType.WOOD).noOcclusion().ignitedByLava()));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> HIGHBACK_CHAIR_ITEM = ITEMS.register("golden_highback_chair",
            () -> new net.minecraft.world.item.BlockItem(GOLDEN_HIGHBACK_CHAIR.get(), new Item.Properties()));
    public static final DeferredItem<net.minecraft.world.item.BlockItem> JOINING_TABLE_ITEM = ITEMS.register("golden_joining_table",
            () -> new net.minecraft.world.item.BlockItem(GOLDEN_JOINING_TABLE.get(), new Item.Properties()));
    private static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, TravelerMod.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, TravelerMod.MOD_ID);
    private static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, TravelerMod.MOD_ID);
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, TravelerMod.MOD_ID);
    public static final DeferredHolder<SoundEvent, SoundEvent> BRUTAL_HEAVY_CUT = SOUNDS.register("brutal_heavy_cut",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "brutal_heavy_cut")));
    public static final DeferredHolder<SoundEvent, SoundEvent> BRUTAL_BONE_CRACK = SOUNDS.register("brutal_bone_crack",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "brutal_bone_crack")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARMOR_BREAK_CRACK = SOUNDS.register("armor_break_crack",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "armor_break_crack")));
    public static final DeferredHolder<SoundEvent, SoundEvent> GRANDMASTER_METAL_RESONANCE = SOUNDS.register("grandmaster_metal_resonance",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "grandmaster_metal_resonance")));
    public static final DeferredHolder<SoundEvent, SoundEvent> WAR_STOMP_IMPACT = SOUNDS.register("war_stomp_impact",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "war_stomp_impact")));
    public static final DeferredHolder<SoundEvent, SoundEvent> WAR_STOMP_EARTH_RUMBLE = SOUNDS.register("war_stomp_earth_rumble",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "war_stomp_earth_rumble")));
    public static final DeferredHolder<SoundEvent, SoundEvent> EARTHSHATTER_TAKEOFF = SOUNDS.register("earthshatter_takeoff",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "earthshatter_takeoff")));
    public static final DeferredHolder<SoundEvent, SoundEvent> EARTHSHATTER_IMPACT = SOUNDS.register("earthshatter_impact",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "earthshatter_impact")));
    public static final DeferredHolder<SoundEvent, SoundEvent> EARTHSHATTER_EARTH_CRACK = SOUNDS.register("earthshatter_earth_crack",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "earthshatter_earth_crack")));
    public static final DeferredHolder<MobEffect, com.traveler.entity.TravelerFireOil> FIRE_OIL = EFFECTS.register("fire_oil", com.traveler.entity.TravelerFireOil::new);
    public static final DeferredHolder<MobEffect, com.traveler.entity.TravelerStun> STUN = EFFECTS.register("stun", com.traveler.entity.TravelerStun::new);
    public static final DeferredHolder<MobEffect, com.traveler.entity.TravelerPlague> DECAY = EFFECTS.register("decay", com.traveler.entity.TravelerPlague::new);
    public static final DeferredHolder<MobEffect, TravelerBrutalSlow> BRUTAL_SLOW = EFFECTS.register("brutal_slow", TravelerBrutalSlow::new);
    public static final DeferredHolder<MobEffect, TravelerArmorBreak> ARMOR_BREAK = EFFECTS.register("armor_break", TravelerArmorBreak::new);
    public static final DeferredHolder<MobEffect, TravelerArmorBreak> ARMOR_INSIGHT = EFFECTS.register("armor_insight", TravelerArmorBreak::new);

    public static final DeferredHolder<MenuType<?>, MenuType<TravelerMenu>> TRAVELER_MENU = MENUS.register("traveler",
            () -> IMenuTypeExtension.create(TravelerMenu::new));
    public static final DeferredHolder<EntityType<?>, EntityType<TravelerEntity>> TRAVELER = ENTITY_TYPES.register("traveler",
            () -> EntityType.Builder.of(TravelerEntity::new, MobCategory.CREATURE)
                    .sized(0.6F, 1.8F)
                    .eyeHeight(1.62F)
                    .vehicleAttachment(new net.minecraft.world.phys.Vec3(0.0, 10.0 / 16.0, 0.0))
                    .clientTrackingRange(10)
                    .build(TravelerMod.MOD_ID + ":traveler"));
    public static final DeferredHolder<EntityType<?>, EntityType<Arrow>> RICOCHET_ARROW = ENTITY_TYPES.register("ricochet_arrow",
            () -> EntityType.Builder.<Arrow>of(Arrow::new, MobCategory.MISC).sized(0.5F, 0.5F)
                    .noSummon().clientTrackingRange(4).updateInterval(1).build(TravelerMod.MOD_ID + ":ricochet_arrow"));
    public static final DeferredHolder<EntityType<?>, EntityType<SpectralArrow>> RICOCHET_SPECTRAL_ARROW = ENTITY_TYPES.register(
            "ricochet_spectral_arrow", () -> EntityType.Builder.<SpectralArrow>of(SpectralArrow::new, MobCategory.MISC)
                    .sized(0.5F, 0.5F).noSummon().clientTrackingRange(4).updateInterval(1)
                    .build(TravelerMod.MOD_ID + ":ricochet_spectral_arrow"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.traveler.entity.TravelerAlchemyPotion>> ALCHEMY_POTION =
            ENTITY_TYPES.register("alchemy_potion",
                    () -> EntityType.Builder.<com.traveler.entity.TravelerAlchemyPotion>of(
                            com.traveler.entity.TravelerAlchemyPotion::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F).clientTrackingRange(4).updateInterval(10)
                            .build(TravelerMod.MOD_ID + ":alchemy_potion"));
    public static final DeferredHolder<EntityType<?>, EntityType<TravelerFishingHook>> TRAVELER_FISHING_HOOK =
            ENTITY_TYPES.register("traveler_fishing_hook",
                    () -> EntityType.Builder.<TravelerFishingHook>of(TravelerFishingHook::new, MobCategory.MISC)
                            .sized(0.25F, 0.25F).noSummon().clientTrackingRange(4).updateInterval(1)
                            .build(TravelerMod.MOD_ID + ":traveler_fishing_hook"));
    public static final DeferredHolder<EntityType<?>, EntityType<ChairSeatEntity>> CHAIR_SEAT = ENTITY_TYPES.register("chair_seat",
            () -> EntityType.Builder.<ChairSeatEntity>of(ChairSeatEntity::new, MobCategory.MISC)
                    .sized(0.01F, 0.01F).noSummon().fireImmune().clientTrackingRange(10).updateInterval(1)
                    .build(TravelerMod.MOD_ID + ":chair_seat"));
    public static final DeferredItem<DeferredSpawnEggItem> TRAVELER_SPAWN_EGG = ITEMS.register("traveler_spawn_egg",
            () -> new DeferredSpawnEggItem(TRAVELER, 0x8C7355, 0xDBC99F, new Item.Properties()));
    public static final DeferredItem<CommandScepterItem> COMMAND_SCEPTER = ITEMS.register("command_scepter",
            () -> new CommandScepterItem(new Item.Properties().stacksTo(1)));
    /** 铁匠锤：耐久同铁斧（250），近战伤害与攻速同石斧。 */
    private static final Tier BLACKSMITH_HAMMER_TIER = new Tier() {
        @Override
        public int getUses() {
            return 250;
        }

        @Override
        public float getSpeed() {
            return 4.0F;
        }

        @Override
        public float getAttackDamageBonus() {
            return 1.0F;
        }

        @Override
        public TagKey<Block> getIncorrectBlocksForDrops() {
            return BlockTags.INCORRECT_FOR_STONE_TOOL;
        }

        @Override
        public int getEnchantmentValue() {
            return 14;
        }

        @Override
        public Ingredient getRepairIngredient() {
            return Ingredient.of(Items.IRON_INGOT);
        }
    };
    public static final DeferredItem<PickaxeItem> BLACKSMITH_HAMMER = ITEMS.register("blacksmith_hammer",
            () -> new PickaxeItem(BLACKSMITH_HAMMER_TIER, new Item.Properties().stacksTo(1)
                    .attributes(PickaxeItem.createAttributes(BLACKSMITH_HAMMER_TIER, 7.0F, -3.2F))));
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TRAVELER_TAB = CREATIVE_TABS.register("traveler",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.traveler"))
                    .withTabsBefore(CreativeModeTabs.SPAWN_EGGS)
                    .icon(() -> TRAVELER_SPAWN_EGG.get().getDefaultInstance())
                    .displayItems((parameters, output) -> {
                        output.accept(TRAVELER_SPAWN_EGG.get());
                        output.accept(COMMAND_SCEPTER.get());
                        output.accept(BLACKSMITH_HAMMER.get());
                        output.accept(HIGHBACK_CHAIR_ITEM.get());
                        output.accept(JOINING_TABLE_ITEM.get());
                    })
                    .build());

    private TravelerRegistries() {
    }

    public static void register(IEventBus modEventBus) {
        ENTITY_TYPES.register(modEventBus);
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);
        MENUS.register(modEventBus);
        SOUNDS.register(modEventBus);
        EFFECTS.register(modEventBus);
        modEventBus.addListener(TravelerRegistries::createAttributes);
    }

    private static void createAttributes(EntityAttributeCreationEvent event) {
        event.put(TRAVELER.get(), TravelerEntity.createAttributes().build());
    }
}
