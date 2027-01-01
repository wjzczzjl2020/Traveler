package com.traveler.inventory;

import com.mojang.datafixers.util.Pair;
import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import com.traveler.compat.TravelerCurios;
import com.traveler.entity.TravelerCombat;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerFood;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerProgression;
import com.traveler.entity.TravelerRoster;
import com.traveler.entity.TravelerSleep;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import javax.annotation.Nullable;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentEffectComponents;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

public final class TravelerMenu extends AbstractContainerMenu {
    public static final int EQUIPMENT_START = 0;
    public static final int SUPPLIES_START = 6;
    public static final int PLAYER_START = 33;
    public static final int HOTBAR_START = 60;
    public static final int PLAYER_OFFHAND = 69;
    public static final int COSMETIC_START = 70;
    public static final int SLOT_COUNT = 74;
    public static final int SET_HOLD = 0;
    public static final int SET_PATROL = 1;
    public static final int SET_FOLLOW = 2;
    public static final int SET_ANCHOR = 3;
    public static final int PATROL_RADIUS_DOWN = 4;
    public static final int PATROL_RADIUS_UP = 5;
    public static final int FOLLOW_DISTANCE_DOWN = 6;
    public static final int FOLLOW_DISTANCE_UP = 7;
    public static final int TOGGLE_PICKUP = 8;
    public static final int TOGGLE_PROTECT_OWNER = 9;
    public static final int TOGGLE_SEEK_HOSTILES = 10;
    public static final int SET_LEISURE = 11;
    public static final int CHANGE_TO_WARRIOR = 12;
    public static final int CHANGE_TO_RANGER = 13;
    public static final int SET_WORK = 14;
    public static final int CHANGE_TO_FARMER = 15;
    public static final int CHANGE_TO_FISHER = 16;
    public static final int CHANGE_TO_LUMBERJACK = 17;
    public static final int CHANGE_TO_BERSERKER = 18;
    public static final int CHANGE_TO_RANCHER = 19;
    public static final int CHANGE_TO_CHEF = 20;
    public static final int CHANGE_TO_NECROMANCER = 21;
    public static final int ROSTER_TOGGLE_DEPLOY = 22;
    public static final int ROSTER_DISMISS = 23;
    public static final int TOGGLE_COSMETIC = 24;
    public static final int CHANGE_TO_FROST_MAGE = 25;
    public static final int CHANGE_TO_BLACKSMITH = 26;
    public static final int CHANGE_TO_ALCHEMIST = 27;
    private static final int DATA_COUNT = 112;
    public int getReturnCooldown() { return Math.max(0, data.get(111)); }
    public int getRainCooldown() { return Math.max(0, data.get(107)); }
    public int getUltimateCooldown() { return Math.max(0, data.get(108)); }
    public int getHarvestCooldown() { return Math.max(0, data.get(109)); }
    public int getPrisonCooldown() { return Math.max(0, data.get(110)); }
    public int getSiphonCooldown() { return Math.max(0, data.get(106)); }
    public int getSwarmCooldown() { return Math.max(0, data.get(105)); }
    private UUID pendingRelease;
    private long releaseExpiry;
    private long nextLegionRefresh;
    private net.minecraft.nbt.CompoundTag legionView;

    public net.minecraft.nbt.CompoundTag legionView() { return legionView; }
    public void receiveLegion(net.minecraft.nbt.CompoundTag view) { legionView = view; }
    public int getServantCooldown() { return Math.max(0, data.get(104)); }
    private static final double EDIT_DISTANCE_SQUARED = 32.0 * 32.0;
    private final Inventory playerInventory;
    @Nullable
    private final TravelerEntity traveler;
    private final ContainerData data;
    private final Map<Integer, TravelerRoster.Entry> rosterEntries = new TreeMap<>();
    private int rosterRequestId = -1;
    private int rosterEntryCount;
    private int rosterSyncTicks;
    @Nullable
    private List<TravelerRoster.Entry> sentRosterEntries;
    private boolean inventoryVisible = true;
    private boolean cosmeticOpen;
    private final int selectedTab;
    private final boolean curiosOpen;
    private final TravelerCurios.Layout curiosLayout;
    private final List<?> curiosInventoryKey;
    private boolean reopenScheduled;

    public int getSelectedTab() {
        return selectedTab;
    }

    public boolean isCuriosOpen() {
        return curiosOpen && selectedTab == 0 && !isRosterOnly();
    }

    public boolean isCosmeticOpen() {
        return cosmeticOpen && selectedTab == 0 && !isRosterOnly();
    }

    public void setCosmeticOpen(boolean open) {
        cosmeticOpen = open;
    }

    public TravelerCurios.Layout getCuriosLayout() {
        return curiosLayout;
    }

    public boolean isRosterOnly() {
        return traveler == null;
    }

    public void setInventoryVisible(boolean visible) {
        inventoryVisible = visible;
    }

    private Slot visibleSlot(Container container, int index, int x, int y) {
        return new Slot(container, index, x, y) {
            @Override
            public boolean isActive() {
                return inventoryVisible;
            }
        };
    }

    public TravelerMenu(int containerId, Inventory inventory, RegistryFriendlyByteBuf buffer) {
        this(containerId, inventory, findTraveler(inventory, buffer.readVarInt()),
                buffer.readVarInt(), buffer.readBoolean(), TravelerCurios.Layout.read(buffer));
    }

    private TravelerMenu(int containerId, Inventory inventory, @Nullable TravelerEntity traveler,
            int tab, boolean open, TravelerCurios.Layout layout) {
        this(containerId, inventory, traveler,
                traveler == null || inventory.player.level().isClientSide ? new SimpleContainer(6) : new TravelerEquipmentContainer(traveler),
                traveler == null || inventory.player.level().isClientSide ? new SimpleContainer(27) : traveler.getSupplies(),
                traveler == null || inventory.player.level().isClientSide
                        ? new SimpleContainer(TravelerEntity.COSMETIC_SLOTS) : new TravelerCosmeticContainer(traveler),
                inventory.player.level().isClientSide ? new SimpleContainerData(DATA_COUNT) : createData(traveler),
                tab, open, layout);
    }

    public static void open(ServerPlayer player, @Nullable TravelerEntity traveler) {
        open(player, traveler, traveler == null ? 2 : 0, false, 0, false);
    }

    private static void open(ServerPlayer player, @Nullable TravelerEntity traveler, int tab,
            boolean expanded, int page, boolean cosmetics) {
        TravelerCurios.Layout layout = TravelerCurios.layout(traveler, page, cosmetics);
        boolean open = expanded && layout.available() && tab == 0 && traveler != null;
        player.openMenu(new SimpleMenuProvider(
                (containerId, inventory, opener) -> new TravelerMenu(containerId, inventory, traveler, tab, open, layout),
                Component.translatable("menu.traveler.title")), buffer -> {
                    buffer.writeVarInt(traveler == null ? -1 : traveler.getId());
                    buffer.writeVarInt(tab);
                    buffer.writeBoolean(open);
                    layout.write(buffer);
                });
    }

    public static void openRoster(ServerPlayer player) {
        open(player, null);
    }

    public static void openWorksite(ServerPlayer player, TravelerEntity traveler) {
        openLifeTab(player, traveler, 3);
    }

    public static void openKitchenSkills(ServerPlayer player, TravelerEntity traveler) {
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.CHEF) {
            openLifeTab(player, traveler, 1);
        }
    }

    public static void openBlacksmithSkills(ServerPlayer player, TravelerEntity traveler) {
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH) {
            openLifeTab(player, traveler, 1);
        }
    }

    public static void openAlchemistSkills(ServerPlayer player, TravelerEntity traveler) {
        if (traveler.getProgression().getProfession() == TravelerProgression.Profession.ALCHEMIST) {
            openLifeTab(player, traveler, 1);
        }
    }

    private static void openLifeTab(ServerPlayer player, TravelerEntity traveler, int tab) {
        if (traveler.canManage(player) && player.level() == traveler.level()
                && player.distanceToSqr(traveler) <= EDIT_DISTANCE_SQUARED) {
            if (!traveler.getProgression().getProfession().isLifeProfession()) {
                player.displayClientMessage(Component.translatable("gui.traveler.worksite.needs_profession"), true);
                return;
            }
            open(player, traveler, tab, false, 0, false);
        }
    }

    public void changeView(ServerPlayer player, int tab, boolean open, int page, boolean cosmetics) {
        if (!canAccessRoster(player) || tab < 0 || tab > 3 || page < 0
                || isRosterOnly() && tab != 2
                || tab == 3 && (traveler == null || !traveler.canManage(player) || !withinEditRange(player, traveler))) {
            return;
        }
        if (tab == 3 && !traveler.getProgression().getProfession().isLifeProfession()) {
            player.displayClientMessage(Component.translatable("gui.traveler.worksite.needs_profession"), true);
            return;
        }
        if (open && (traveler == null || !traveler.canManage(player) || !curiosLayout.available())) {
            return;
        }
        reopen(player, tab, open, page, cosmetics);
    }

    private void reopen(ServerPlayer player, int tab, boolean expanded, int page, boolean cosmetics) {
        ItemStack carried = getCarried();
        setCarried(ItemStack.EMPTY);
        open(player, traveler, tab, expanded, page, cosmetics);
        player.containerMenu.setCarried(carried);
        player.containerMenu.broadcastChanges();
    }

    public void toggleCurioRender(ServerPlayer player, int slotIndex) {
        if (!canAccessRoster(player) || !isCuriosOpen() || traveler == null || !traveler.canManage(player)
                || !isCurrentCuriosLayout() || slotIndex < SLOT_COUNT || slotIndex >= slots.size()) {
            return;
        }
        TravelerCurios.Entry entry = curiosLayout.entries().get(slotIndex - SLOT_COUNT);
        if (!entry.cosmetic() && entry.canToggleRender()) {
            TravelerCurios.toggleRender(traveler, entry);
            reopen(player, selectedTab, true, curiosLayout.page(), curiosLayout.cosmetics());
        }
    }

    private boolean isCurrentCuriosLayout() {
        if (traveler == null || !isCuriosOpen()) {
            return true;
        }
        return curiosInventoryKey.equals(TravelerCurios.inventoryKey(traveler))
                && curiosLayout.equals(TravelerCurios.layout(traveler, curiosLayout.page(), curiosLayout.cosmetics()));
    }

    private static ContainerData createData(@Nullable TravelerEntity traveler) {
        if (traveler == null) {
            return new SimpleContainerData(DATA_COUNT);
        }
        return new ContainerData() {
            @Override
            public int get(int index) {
                TravelerMovement movement = traveler.getMovement();
                TravelerMovement.Anchor anchor = movement.getSelectedAnchor();
                BlockPos pos = anchor == null ? BlockPos.ZERO : BlockPos.containing(anchor.position());
                var binding = traveler.getSleep().getBinding();
                BlockPos bedPos = binding == null ? BlockPos.ZERO : binding.bed().pos();
                var chairBinding = traveler.getLeisure().getBinding();
                BlockPos chairPos = chairBinding == null ? BlockPos.ZERO : chairBinding.chair().pos();
                return switch (index) {
                    case 0 -> traveler.getFoodCooldownTicks() & 0xFFFF;
                    case 1 -> traveler.getFoodCooldownTicks() >>> 16;
                    case 2 -> TravelerFood.hasUsableFood(traveler) ? 1 : 0;
                    case 3 -> movement.getMode().ordinal();
                    case 4 -> movement.getPatrolRadius();
                    case 5 -> movement.getFollowDistance();
                    case 6 -> movement.getFollowStartDistance();
                    case 7 -> movement.getStatus().ordinal();
                    case 8 -> anchor == null ? 0 : anchor.dimension().equals(traveler.level().dimension()) ? 1 : 2;
                    case 9 -> pos.getX() & 0xFFFF;
                    case 10 -> pos.getX() >>> 16;
                    case 11 -> pos.getY() & 0xFFFF;
                    case 12 -> pos.getY() >>> 16;
                    case 13 -> pos.getZ() & 0xFFFF;
                    case 14 -> pos.getZ() >>> 16;
                    case 15 -> traveler.getCombat().isPickupEnabled() ? 1 : 0;
                    case 16 -> traveler.getCombat().isProtectOwnerEnabled() ? 1 : 0;
                    case 17 -> traveler.getCombat().isSeekHostilesEnabled() ? 1 : 0;
                    case 18 -> traveler.getCombat().getStatus().ordinal();
                    case 19 -> traveler.getProgression().getProfession().ordinal();
                    case 20 -> traveler.getProgression().getLevel();
                    case 21 -> traveler.getProgression().getExperience();
                    case 22 -> traveler.getProgression().getNextLevelExperience();
                    case 23 -> traveler.getSkills().getWhirlwindCooldownTicks();
                    case 24 -> traveler.isWhirlwindCasting() ? 1 : 0;
                    case 25 -> traveler.getSleep().getStatus().ordinal();
                    case 26 -> binding == null ? 0 : binding.bed().dimension().equals(traveler.level().dimension()) ? 1 : 2;
                    case 27 -> bedPos.getX() & 0xFFFF;
                    case 28 -> bedPos.getX() >>> 16;
                    case 29 -> bedPos.getY() & 0xFFFF;
                    case 30 -> bedPos.getY() >>> 16;
                    case 31 -> bedPos.getZ() & 0xFFFF;
                    case 32 -> bedPos.getZ() >>> 16;
                    case 33 -> traveler.getSkills().getBrutalStrikeCooldownTicks();
                    case 34 -> traveler.isBrutalStrikeCasting() ? 1 : 0;
                    case 35 -> traveler.getSkills().getArmorBreakCooldownTicks();
                    case 36 -> traveler.isArmorBreakCasting() ? 1 : 0;
                    case 37 -> traveler.getSkills().getGrandmasterCooldownTicks();
                    case 38 -> traveler.isGrandmasterCasting() ? 1 : 0;
                    case 39 -> traveler.getSkills().getGrandmasterTicks();
                    case 40 -> traveler.getSkills().getIndomitableTicks();
                    case 41 -> traveler.getSkills().isIndomitableUsed() ? 1 : 0;
                    case 42 -> traveler.getSkills().getWarStompCooldownTicks();
                    case 43 -> traveler.isWarStompCasting() ? 1 : 0;
                    case 44 -> traveler.getSkills().getEarthshatterCooldownTicks();
                    case 45 -> traveler.isEarthshatterCasting() ? 1 : 0;
                    case 46 -> traveler.getSkills().getAttackChainCount();
                    case 47 -> traveler.getLeisure().getStatus().ordinal();
                    case 48 -> chairBinding == null ? 0 : chairBinding.chair().dimension().equals(traveler.level().dimension()) ? 1 : 2;
                    case 49 -> chairPos.getX() & 0xFFFF;
                    case 50 -> chairPos.getX() >>> 16;
                    case 51 -> chairPos.getY() & 0xFFFF;
                    case 52 -> chairPos.getY() >>> 16;
                    case 53 -> chairPos.getZ() & 0xFFFF;
                    case 54 -> chairPos.getZ() >>> 16;
                    case 55 -> traveler.getRangedCombat().getRicochetCooldownTicks();
                    case 56 -> traveler.isRicochetCasting() ? 1 : 0;
                    case 57 -> traveler.getRangedCombat().getStringForceStacks();
                    case 58 -> traveler.getRangedCombat().getWindStepWaitTicks();
                    case 59 -> traveler.getRangedCombat().getAerialShotCooldownTicks();
                    case 60 -> traveler.isAerialShotCasting() ? 1 : 0;
                    case 61 -> traveler.getRangedCombat().getAerialMomentumTicks();
                    case 62 -> traveler.getRangedCombat().getRangerIntuitionCooldownTicks();
                    case 63 -> traveler.getRangedCombat().getRangerIntuitionTicks();
                    case 64 -> traveler.getRangedCombat().getAerialMeleeImmunityTicks();
                    case 65 -> traveler.getRangedCombat().getPiercingArrowCooldownTicks();
                    case 66 -> traveler.isPiercingArrowCasting() ? 1 : 0;
                    case 67 -> traveler.getRangedCombat().getArrowRainCooldownTicks();
                    case 68 -> traveler.isArrowRainCasting() ? 1 : 0;
                    case 69 -> traveler.getRangedCombat().getHunterShotCooldownTicks();
                    case 70 -> traveler.isHunterShotCasting() ? 1 : 0;
                    case 71 -> traveler.getRangedCombat().getHunterShotChargeTicks();
                    case 72 -> traveler.getRangedCombat().getSkystrikeCooldownTicks();
                    case 73 -> traveler.getRangedCombat().getNotDeadCooldownTicks();
                    case 74 -> traveler.getRangedCombat().getNotDeadTicks();
                    case 75 -> traveler.isSkystrikeCasting() ? 1 : 0;
                    case 76 -> traveler.getWork().getStatus().ordinal();
                    case 77 -> traveler.getWork().getInventory().cargoPercent();
                    case 78 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.CROSS_CUT);
                    case 79 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.CHARGE);
                    case 80 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.WARCRY);
                    case 81 -> traveler.getBerserkerSkills().getCastingAbilityId();
                    case 82 -> traveler.getBerserkerSkills().getWarcryTicks();
                    case 83 -> traveler.getBerserkerSkills().getBattleHardenedTicks();
                    case 84 -> traveler.getBerserkerSkills().isOffhandEmpowered() ? 1 : 0;
                    case 85 -> traveler.getBerserkerSkills().getNearbyEnemyCount();
                    case 86 -> traveler.getBerserkerSkills().isPursuing() ? 1 : 0;
                    case 87 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.RAGNAROK);
                    case 88 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.BLOOD_HEAVY);
                    case 89 -> traveler.getBerserkerSkills().getMissingHealthStacks();
                    case 90 -> traveler.getBerserkerSkills().getRagnarokTicks();
                    case 91 -> traveler.getBerserkerSkills().getRetaliationTicks();
                    case 92 -> traveler.getBerserkerSkills().getRetaliationCooldown();
                    case 93 -> traveler.getBerserkerSkills().getRagnarokExtendedTicks();
                    case 94 -> traveler.getBerserkerSkills().getCooldownTicks(TravelerProgression.BerserkerAbility.BLOOD_DANCE);
                    case 95 -> traveler.getBerserkerSkills().getKillingTimeStacks();
                    case 96 -> traveler.getBerserkerSkills().getKillingTimeTicks();
                    case 97 -> traveler.getBerserkerSkills().getPursuitTicks();
                    case 98 -> traveler.getBerserkerSkills().isPursuitAttackReady() ? 1 : 0;
                    case 99 -> traveler.getBerserkerSkills().getPursuitCooldown();
                    case 100 -> traveler.getBerserkerSkills().getLastStandPercent();
                    case 101 -> traveler.mana().current();
                    case 102 -> traveler.mana().maximum();
                    case 103 -> traveler.mana().soulDrainCooldown();
                    case 104 -> traveler.legion().cooldown();
                    case 105 -> traveler.swarm().cooldown();
                    case 106 -> traveler.getSiphonCooldown();
                    case 107 -> traveler.getRainCooldown();
                    case 108 -> traveler.mana().ultimateCooldown();
                    case 109 -> traveler.mana().soulHarvestCooldown();
                    case 110 -> traveler.getPrisonCooldown();
                    case 111 -> traveler.returnTicks();
                    default -> 0;
                };
            }

            @Override
            public void set(int index, int value) {
            }

            @Override
            public int getCount() {
                return DATA_COUNT;
            }
        };
    }

    private TravelerMenu(int containerId, Inventory inventory, @Nullable TravelerEntity traveler,
            Container equipment, Container supplies, Container cosmetic, ContainerData data, int tab,
            boolean expanded, TravelerCurios.Layout layout) {
        super(TravelerRegistries.TRAVELER_MENU.get(), containerId);
        playerInventory = inventory;
        this.traveler = traveler;
        this.data = data;
        selectedTab = traveler == null ? 2 : tab;
        inventoryVisible = selectedTab == 0;
        curiosOpen = expanded;
        curiosLayout = layout;
        curiosInventoryKey = TravelerCurios.inventoryKey(traveler);
        checkContainerSize(equipment, 6);
        checkContainerSize(supplies, 27);
        checkContainerSize(cosmetic, TravelerEntity.COSMETIC_SLOTS);
        checkContainerDataCount(data, DATA_COUNT);        for (int index = 0; index < 6; index++) {
            int row = index < 4 ? index : index - 4;
            int x = index < 4 ? TravelerMenuLayout.ARMOR_X : TravelerMenuLayout.HAND_X;
            addSlot(new EquipmentMenuSlot(equipment, index, x,
                    TravelerMenuLayout.EQUIPMENT_Y + row * TravelerMenuLayout.EQUIPMENT_STEP));
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(visibleSlot(supplies, row * 9 + column,
                        TravelerMenuLayout.INVENTORY_X + column * TravelerMenuLayout.SLOT_STEP,
                        TravelerMenuLayout.SUPPLIES_Y + row * TravelerMenuLayout.SLOT_STEP));
            }
        }
        for (int row = 0; row < 3; row++) {
            for (int column = 0; column < 9; column++) {
                addSlot(visibleSlot(inventory, 9 + row * 9 + column,
                        TravelerMenuLayout.INVENTORY_X + column * TravelerMenuLayout.SLOT_STEP,
                        TravelerMenuLayout.PLAYER_Y + row * TravelerMenuLayout.SLOT_STEP));
            }
        }
        for (int column = 0; column < 9; column++) {
            addSlot(visibleSlot(inventory, column,
                    TravelerMenuLayout.INVENTORY_X + column * TravelerMenuLayout.SLOT_STEP,
                    TravelerMenuLayout.HOTBAR_Y));
        }
        addSlot(new Slot(inventory, 40, TravelerMenuLayout.PLAYER_OFFHAND_X, TravelerMenuLayout.PLAYER_OFFHAND_Y) {
            @Override
            public boolean isActive() {
                return inventoryVisible;
            }

            @Override
            public void setByPlayer(ItemStack newStack, ItemStack oldStack) {
                inventory.player.onEquipItem(EquipmentSlot.OFFHAND, oldStack, newStack);
                super.setByPlayer(newStack, oldStack);
            }

            @Override
            public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                return Pair.of(InventoryMenu.BLOCK_ATLAS, InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD);
            }
        });
        for (int index = 0; index < TravelerEntity.COSMETIC_SLOTS; index++) {
            final int cosmeticIndex = index;
            addSlot(new Slot(cosmetic, index,
                    TravelerMenuLayout.COSMETIC_X + index * TravelerMenuLayout.SLOT_STEP,
                    TravelerMenuLayout.COSMETIC_Y) {
                @Override
                public boolean isActive() {
                    return inventoryVisible && cosmeticOpen;
                }

                @Override
                public int getMaxStackSize() {
                    return 1;
                }

                @Override
                public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                    return Pair.of(InventoryMenu.BLOCK_ATLAS, switch (TravelerEntity.cosmeticSlot(cosmeticIndex)) {
                        case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
                        case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
                        case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
                        default -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
                    });
                }
            });
        }
        if (isCuriosOpen()) {
            SimpleContainer clientCurios = new SimpleContainer(layout.entries().size());
            for (int index = 0; index < layout.entries().size(); index++) {
                TravelerCurios.Entry entry = layout.entries().get(index);
                int x = TravelerMenuLayout.CURIOS_X + 7 + index % layout.columns() * 18;
                int y = TravelerMenuLayout.CURIOS_SLOTS_Y + index / layout.columns() * 18;
                if (inventory.player.level().isClientSide) {
                    final int entryIndex = index;
                    addSlot(new Slot(clientCurios, entryIndex, x, y) {
                        @Override
                        public boolean isActive() {
                            return inventoryVisible;
                        }

                        @Override
                        public int getMaxStackSize() {
                            return entry.stackLimit();
                        }

                        @Override
                        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
                            return Pair.of(InventoryMenu.BLOCK_ATLAS, entry.icon());
                        }
                    });
                } else if (traveler != null) {
                    addSlot(TravelerCurios.createSlot(traveler, entry, x, y,
                            () -> inventoryVisible && isCuriosOpen() && traveler.canManage(inventory.player)));
                }
            }
        }
        addDataSlots(data);
    }

    @Nullable
    private static TravelerEntity findTraveler(Inventory inventory, int entityId) {
        return inventory.player.level().getEntity(entityId) instanceof TravelerEntity traveler ? traveler : null;
    }

    @Override
    public boolean stillValid(Player player) {
        if (player != playerInventory.player || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        return traveler == null || traveler.isOwnedBy(player);
    }

    @Override
    public boolean clickMenuButton(Player player, int id) {
        if (id == TOGGLE_COSMETIC) {
            if (player.level().isClientSide || !canUseSession(player) || traveler == null
                    || !traveler.canManage(player) || selectedTab != 0) {
                return false;
            }
            cosmeticOpen = !cosmeticOpen;
            return true;
        }
        if (player.level().isClientSide || !canUseSession(player) || traveler == null || traveler.isRemoved()
                || !traveler.isAlive() || !traveler.canManage(player) || TravelerRoster.isStaleDeployment(traveler)
                || !isBehaviorCommand(id) && !isProfessionCommand(id) && !isSelfRosterCommand(id)) {
            return false;
        }
        if (!withinEditRange(player, traveler)) {
            sendTooFar(player);
            return false;
        }
        if (isSelfRosterCommand(id)) {
            if (!(player instanceof ServerPlayer serverPlayer) || traveler.getCharacterId().isEmpty()) {
                return false;
            }
            return id == ROSTER_DISMISS
                    ? dismissCompanion(serverPlayer, traveler.getCharacterId().orElseThrow())
                    : toggleDeployment(serverPlayer, traveler.getCharacterId().orElseThrow());
        }
        return isProfessionCommand(id) ? changeProfession(player, id) : applyBehavior(traveler, id);
    }

    /** Roster actions that target the companion this menu is already open on. */
    private static boolean isSelfRosterCommand(int id) {
        return id == ROSTER_TOGGLE_DEPLOY || id == ROSTER_DISMISS;
    }

    private static boolean isBehaviorCommand(int id) {
        return id >= SET_HOLD && id <= SET_LEISURE || id == SET_WORK;
    }

    private static boolean isProfessionCommand(int id) {
        return id == CHANGE_TO_WARRIOR || id == CHANGE_TO_RANGER || id == CHANGE_TO_BERSERKER
                || id == CHANGE_TO_FARMER || id == CHANGE_TO_FISHER || id == CHANGE_TO_LUMBERJACK
                || id == CHANGE_TO_RANCHER || id == CHANGE_TO_CHEF || id == CHANGE_TO_NECROMANCER
                || id == CHANGE_TO_FROST_MAGE || id == CHANGE_TO_BLACKSMITH || id == CHANGE_TO_ALCHEMIST;
    }

    private boolean changeProfession(Player player, int id) {
        if (selectedTab != 1) {
            return false;
        }
        if (traveler.getProgression().getProfession() != TravelerProgression.Profession.NONE) {
            player.displayClientMessage(Component.translatable("message.traveler.profession_already_set"), true);
            return false;
        }
        TravelerProgression.Profession profession = switch (id) {
            case CHANGE_TO_WARRIOR -> TravelerProgression.Profession.WARRIOR;
            case CHANGE_TO_RANGER -> TravelerProgression.Profession.RANGER;
            case CHANGE_TO_BERSERKER -> TravelerProgression.Profession.BERSERKER;
            case CHANGE_TO_FARMER -> TravelerProgression.Profession.FARMER;
            case CHANGE_TO_FISHER -> TravelerProgression.Profession.FISHER;
            case CHANGE_TO_LUMBERJACK -> TravelerProgression.Profession.LUMBERJACK;
            case CHANGE_TO_RANCHER -> TravelerProgression.Profession.RANCHER;
            case CHANGE_TO_NECROMANCER -> TravelerProgression.Profession.NECROMANCER;
            case CHANGE_TO_FROST_MAGE -> TravelerProgression.Profession.FROST_MAGE;
            case CHANGE_TO_CHEF -> TravelerProgression.Profession.CHEF;
            case CHANGE_TO_BLACKSMITH -> TravelerProgression.Profession.BLACKSMITH;
            case CHANGE_TO_ALCHEMIST -> TravelerProgression.Profession.ALCHEMIST;
            default -> TravelerProgression.Profession.NONE;
        };
        if (!traveler.getProgression().becomeProfession(profession)) {
            return false;
        }
        TravelerRoster.recordAlive(traveler);
        player.displayClientMessage(Component.translatable("message.traveler.profession.changed",
                traveler.getDisplayName(), Component.translatable("gui.traveler.profession." + profession.id())), true);
        return true;
    }

    public void handleLegion(ServerPlayer player, TravelerNetwork.LegionRequest request) {
        if (!canUseSession(player) || selectedTab != 1 || traveler == null || !traveler.isAlive()
                || !traveler.getUUID().equals(request.caster()) || !traveler.canManage(player)
                || !traveler.isOwnedBy(player) || TravelerRoster.isStaleDeployment(traveler)
                || traveler.getProgression().getProfession() != TravelerProgression.Profession.NECROMANCER
                || !withinEditRange(player, traveler)) return;
        int action = request.action();
        long now = player.level().getGameTime();
        if (action < 0 || action > 9 || action == 0 && now < nextLegionRefresh) return;
        if (action == 0) nextLegionRefresh = now + 5;
        var view = traveler.legion().snapshot();
        if (view.getBoolean("InCombat") || now >= releaseExpiry) pendingRelease = null;
        if (action != 0) {
            boolean confirmed = request.id().equals(pendingRelease);
            pendingRelease = null;
            if (!view.getBoolean("InCombat") && action != 7) {
                if (action == 6) {
                    pendingRelease = request.id();
                    releaseExpiry = now + 200;
                } else if ((action != 5 || confirmed) && (action != 1 || request.slot() >= 0 && request.slot() < 5)) {
                    traveler.legion().manage(player, action, request.id(), request.slot(), request.name());
                    view = traveler.legion().snapshot();
                }
            }
        }
        if (pendingRelease != null) view.putUUID("Confirm", pendingRelease);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                new TravelerNetwork.LegionView(containerId, traveler.getUUID(), view));
    }

    private boolean withinEditRange(Player player, TravelerEntity target) {
        return player.level() == target.level() && player.distanceToSqr(target) <= EDIT_DISTANCE_SQUARED;
    }

    private static void sendTooFar(Player player) {
        if (!player.level().isClientSide) {
            player.displayClientMessage(Component.translatable("message.traveler.too_far"), true);
        }
    }

    private static boolean applyBehavior(TravelerEntity target, int id) {
        TravelerMovement movement = target.getMovement();
        boolean changed = switch (id) {
            case SET_HOLD -> movement.setMode(TravelerMovement.Mode.HOLD);
            case SET_PATROL -> movement.setMode(TravelerMovement.Mode.PATROL);
            case SET_FOLLOW -> movement.setMode(TravelerMovement.Mode.FOLLOW);
            case SET_LEISURE -> movement.setMode(TravelerMovement.Mode.LEISURE);
            case SET_WORK -> com.traveler.worksite.TravelerWorksites.canWork(target)
                    && movement.setMode(TravelerMovement.Mode.WORK);
            case SET_ANCHOR -> movement.setAnchorHere();
            case PATROL_RADIUS_DOWN -> movement.adjustPatrolRadius(-2);
            case PATROL_RADIUS_UP -> movement.adjustPatrolRadius(2);
            case FOLLOW_DISTANCE_DOWN -> movement.adjustFollowDistance(-1);
            case FOLLOW_DISTANCE_UP -> movement.adjustFollowDistance(1);
            case TOGGLE_PICKUP -> target.getCombat().togglePickup();
            case TOGGLE_PROTECT_OWNER -> target.getCombat().toggleProtectOwner();
            case TOGGLE_SEEK_HOSTILES -> target.getCombat().toggleSeekHostiles();
            default -> false;
        };
        if (changed) {
            target.getSleep().interrupt();
            target.getLeisure().onOwnerCommand();
            TravelerRoster.recordAlive(target);
        }
        return changed;
    }

    public boolean canAccessRoster(Player player) {
        return stillValid(player) && player.containerMenu == this;
    }

    @Override
    public void broadcastChanges() {
        super.broadcastChanges();
        if (playerInventory.player instanceof ServerPlayer player && player.containerMenu == this
                && !reopenScheduled && traveler != null && traveler.canManage(player) && !isCurrentCuriosLayout()) {
            // Reopening from inside broadcastChanges would replace the menu being synced; defer one tick.
            reopenScheduled = true;
            player.server.execute(() -> {
                if (player.containerMenu == this && traveler.canManage(player)) {
                    reopen(player, selectedTab, curiosOpen, curiosLayout.page(), curiosLayout.cosmetics());
                }
            });
        }
        if (playerInventory.player instanceof ServerPlayer serverPlayer && ++rosterSyncTicks >= 20) {
            rosterSyncTicks = 0;
            syncRoster(serverPlayer);
        }
    }

    public void syncRoster(ServerPlayer player) {
        if (rosterRequestId < 0 || !canAccessRoster(player)) {
            return;
        }
        List<TravelerRoster.Entry> entries = TravelerRoster.entries(player);
        if (!entries.equals(sentRosterEntries)) {
            sentRosterEntries = entries;
            TravelerNetwork.sendRoster(player, containerId, rosterRequestId, entries);
        }
    }

    public void beginRosterRequest(int requestId) {
        rosterRequestId = requestId;
        rosterEntryCount = 0;
        rosterEntries.clear();
        sentRosterEntries = null;
    }

    public boolean isRosterRequest(int requestId) {
        return rosterRequestId == requestId;
    }

    public void beginRosterResponse(int requestId, int total) {
        if (rosterRequestId == requestId) {
            rosterEntryCount = Math.max(0, total);
            rosterEntries.clear();
        }
    }

    public void receiveRosterEntry(int requestId, int index, TravelerRoster.Entry entry) {
        if (rosterRequestId == requestId && index >= 0 && index < rosterEntryCount) {
            rosterEntries.put(index, entry);
        }
    }

    public List<TravelerRoster.Entry> getRosterEntries() {
        return List.copyOf(rosterEntries.values());
    }

    public void handleRename(ServerPlayer player, TravelerNetwork.RenameRequest request) {
        TravelerEntity target = traveler;
        if (target == null || !target.getUUID().equals(request.travelerUuid()) || !target.isAlive() || target.isRemoved()
                || !target.isOwnedBy(player) || target.level() != player.level()
                || !withinEditRange(player, target) || !target.canManage(player)) {
            player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
            return;
        }
        if (!target.rename(request.name())) {
            player.displayClientMessage(Component.translatable("message.traveler.rename_invalid"), true);
            return;
        }
        TravelerRoster.recordAlive(target);
    }

    public boolean applyRosterBehavior(ServerPlayer player, UUID characterId, int id) {
        if (!canAccessRoster(player) || !isRosterCommand(id)) {
            return false;
        }
        if (id == ROSTER_TOGGLE_DEPLOY || id == ROSTER_DISMISS) {
            return applyRosterAction(player, characterId, id);
        }
        TravelerEntity target = TravelerRoster.findLoaded(player, characterId);
        if (target == null) {
            player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
            return false;
        }
        if (!target.isAlive() || !target.isOwnedBy(player)) {
            player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
            return false;
        }
        if (!withinEditRange(player, target)) {
            sendTooFar(player);
            return false;
        }
        return applyBehavior(target, id);
    }

    private boolean applyRosterAction(ServerPlayer player, UUID characterId, int id) {
        if (id == ROSTER_TOGGLE_DEPLOY) {
            return toggleDeployment(player, characterId);
        }
        return dismissCompanion(player, characterId);
    }

    private boolean toggleDeployment(ServerPlayer player, UUID characterId) {
        TravelerRoster.Entry entry = TravelerRoster.entry(player, characterId);
        if (entry == null) {
            player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
            return false;
        }
        if (entry.status() == TravelerRoster.Status.ALIVE) {
            TravelerEntity loaded = TravelerRoster.findLoaded(player, characterId);
            if (loaded == null || !withinEditRange(player, loaded)) {
                player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
                return false;
            }
            if (!TravelerRoster.storeCompanion(loaded, true)) {
                player.displayClientMessage(Component.translatable("message.traveler.roster.recall_failed"), true);
                return false;
            }
            loaded.discard();
            player.displayClientMessage(Component.translatable("message.traveler.roster.recalled", entry.name()), true);
            return true;
        }
        if (entry.status() == TravelerRoster.Status.STORED) {
            var stored = TravelerRoster.stored(player).stream()
                    .filter(row -> row.characterId().equals(characterId)).findFirst().orElse(null);
            if (stored == null) {
                player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
                return false;
            }
            if (!TravelerRoster.deploy(player, stored)) {
                player.displayClientMessage(Component.translatable("message.traveler.command_scepter.no_safe_release"), true);
                return false;
            }
            player.displayClientMessage(Component.translatable("message.traveler.roster.deployed", entry.name()), true);
            return true;
        }
        player.displayClientMessage(Component.translatable("message.traveler.roster.not_deployable"), true);
        return false;
    }

    private boolean dismissCompanion(ServerPlayer player, UUID characterId) {
        TravelerEntity loaded = TravelerRoster.findLoaded(player, characterId);
        if (loaded == null) {
            player.displayClientMessage(Component.translatable("message.traveler.roster.dismiss_unloaded"), true);
            return false;
        }
        if (!withinEditRange(player, loaded)) {
            sendTooFar(player);
            return false;
        }
        Component name = loaded.getDisplayName();
        if (!loaded.dismiss(player)) {
            player.displayClientMessage(Component.translatable("message.traveler.unavailable"), true);
            return false;
        }
        player.displayClientMessage(Component.translatable("message.traveler.roster.dismissed", name), true);
        return true;
    }

    private static boolean isRosterCommand(int id) {
        return isBehaviorCommand(id) || id == ROSTER_TOGGLE_DEPLOY || id == ROSTER_DISMISS;
    }

    @Override
    public void clicked(int slotId, int button, ClickType clickType, Player player) {
        if (!inventoryVisible || !canUseSession(player) || traveler == null || !traveler.canManage(player)
                || slotId >= slots.size() || slotId >= 0 && !slots.get(slotId).isActive()
                || !player.level().isClientSide && !isCurrentCuriosLayout()) {
            return;
        }
        if (!withinEditRange(player, traveler)) {
            sendTooFar(player);
            return;
        }
        if (slotId < 0) {
            boolean outsidePickup = slotId == -999 && clickType == ClickType.PICKUP;
            int dragPhase = getQuickcraftHeader(button);
            boolean outsideDrag = slotId == -999 && clickType == ClickType.QUICK_CRAFT
                    && (dragPhase == 0 || dragPhase == 2);
            if (!outsidePickup && !outsideDrag) {
                return;
            }
        }
        super.clicked(slotId, button, clickType, player);
    }

    @Override
    public boolean canDragTo(Slot slot) {
        return inventoryVisible && slot.isActive() && super.canDragTo(slot);
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return inventoryVisible && slot.isActive() && super.canTakeItemForPickAll(stack, slot);
    }

    private boolean canUseSession(Player player) {
        return stillValid(player) && (player.level().isClientSide || player.containerMenu == this);
    }

    @Override
    public ItemStack quickMoveStack(Player player, int index) {
        if (!inventoryVisible || !canUseSession(player) || traveler == null || !traveler.canManage(player)
                || index < 0 || index >= slots.size() || !slots.get(index).isActive()
                || !player.level().isClientSide && !isCurrentCuriosLayout()) {
            return ItemStack.EMPTY;
        }
        if (!withinEditRange(player, traveler)) {
            sendTooFar(player);
            return ItemStack.EMPTY;
        }
        Slot source = slots.get(index);
        if (!source.hasItem() || !source.mayPickup(player)) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = source.getItem();
        ItemStack original = stack.copy();
        if (index >= COSMETIC_START && index < SLOT_COUNT) {
            // Cosmetic slots always hand their item back to the player, never to the real equipment.
            moveItemStackTo(stack, PLAYER_START, PLAYER_OFFHAND, true);
        } else if (index < PLAYER_START || index >= SLOT_COUNT) {
            moveItemStackTo(stack, PLAYER_START, PLAYER_OFFHAND, true);
        } else {
            if (isCuriosOpen() && !curiosLayout.cosmetics()) {
                moveItemStackTo(stack, SLOT_COUNT, slots.size(), false);
            }
            int equipmentIndex = preferredEquipmentSlot(stack);
            if (equipmentIndex >= 0 && !slots.get(equipmentIndex).hasItem() && slots.get(equipmentIndex).mayPlace(stack)) {
                moveItemStackTo(stack, equipmentIndex, equipmentIndex + 1, false);
            }
            if (!stack.isEmpty()) {
                moveItemStackTo(stack, SUPPLIES_START, PLAYER_START, false);
            }
            if (stack.getCount() == original.getCount()) {
                if (index >= PLAYER_START && index < HOTBAR_START) {
                    moveItemStackTo(stack, HOTBAR_START, PLAYER_OFFHAND, false);
                } else {
                    moveItemStackTo(stack, PLAYER_START, HOTBAR_START, false);
                    if (index == PLAYER_OFFHAND && !stack.isEmpty()) {
                        moveItemStackTo(stack, HOTBAR_START, PLAYER_OFFHAND, false);
                    }
                }
            }
        }
        if (stack.getCount() == original.getCount()) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            source.setByPlayer(ItemStack.EMPTY);
        } else {
            source.setChanged();
        }
        source.onTake(player, stack);
        return original;
    }

    private int preferredEquipmentSlot(ItemStack stack) {
        if (traveler == null || stack.getFoodProperties(traveler) != null) {
            return -1;
        }
        EquipmentSlot preferred = traveler.getEquipmentSlotForItem(stack);
        for (int index = EQUIPMENT_START; index < SUPPLIES_START; index++) {
            if (TravelerEquipmentContainer.equipmentSlot(index) == preferred) {
                return preferred != EquipmentSlot.MAINHAND || stack.isDamageableItem() ? index : -1;
            }
        }
        return -1;
    }

    @Nullable
    public TravelerEntity getTraveler() {
        return traveler;
    }

    public int getFoodCooldownTicks() {
        return (data.get(0) & 0xFFFF) | ((data.get(1) & 0xFFFF) << 16);
    }

    public boolean hasUsableFood() {
        return data.get(2) != 0;
    }

    public TravelerMovement.Mode getMovementMode() {
        int value = data.get(3);
        TravelerMovement.Mode[] modes = TravelerMovement.Mode.values();
        return value >= 0 && value < modes.length ? modes[value] : TravelerMovement.Mode.UNAVAILABLE;
    }

    public int getPatrolRadius() {
        return data.get(4);
    }

    public int getFollowDistance() {
        return data.get(5);
    }

    public int getFollowStartDistance() {
        return data.get(6);
    }

    public TravelerMovement.Status getMovementStatus() {
        int value = data.get(7);
        TravelerMovement.Status[] statuses = TravelerMovement.Status.values();
        return value >= 0 && value < statuses.length ? statuses[value] : TravelerMovement.Status.WAITING;
    }

    public com.traveler.entity.TravelerWork.Status getWorkStatus() {
        int value = data.get(76);
        var statuses = com.traveler.entity.TravelerWork.Status.values();
        return value >= 0 && value < statuses.length ? statuses[value] : com.traveler.entity.TravelerWork.Status.INACTIVE;
    }

    public int getWorkCargoPercent() {
        return Math.clamp(data.get(77), 0, 100);
    }

    public boolean isPickupEnabled() {
        return data.get(15) != 0;
    }

    public boolean isProtectOwnerEnabled() {
        return data.get(16) != 0;
    }

    public boolean isSeekHostilesEnabled() {
        return data.get(17) != 0;
    }

    public TravelerCombat.Status getCombatStatus() {
        int value = data.get(18);
        TravelerCombat.Status[] statuses = TravelerCombat.Status.values();
        return value >= 0 && value < statuses.length ? statuses[value] : TravelerCombat.Status.IDLE;
    }

    public TravelerProgression.Profession getProfession() {
        int value = data.get(19);
        TravelerProgression.Profession[] professions = TravelerProgression.Profession.values();
        return value >= 0 && value < professions.length ? professions[value] : TravelerProgression.Profession.NONE;
    }

    public int getMana() { return Math.clamp(data.get(101), 0, getMaxMana()); }
    public int getMaxMana() { return Math.max(0, data.get(102)); }
    public int getSoulDrainCooldown() { return Math.max(0, data.get(103)); }

    public int getProfessionLevel() {
        return Math.max(1, data.get(20));
    }

    public int getProfessionExperience() {
        return Math.max(0, data.get(21));
    }

    public int getNextLevelExperience() {
        return Math.max(0, data.get(22));
    }

    public int getWhirlwindCooldownTicks() {
        return Math.max(0, data.get(23));
    }

    public boolean isWhirlwindCasting() {
        return data.get(24) != 0;
    }

    public int getBrutalStrikeCooldownTicks() {
        return Math.max(0, data.get(33));
    }

    public boolean isBrutalStrikeCasting() {
        return data.get(34) != 0;
    }

    public int getArmorBreakCooldownTicks() {
        return Math.max(0, data.get(35));
    }

    public boolean isArmorBreakCasting() {
        return data.get(36) != 0;
    }

    public int getGrandmasterCooldownTicks() {
        return Math.max(0, data.get(37));
    }

    public boolean isGrandmasterCasting() {
        return data.get(38) != 0;
    }

    public int getGrandmasterTicks() {
        return Math.max(0, data.get(39));
    }

    public int getIndomitableTicks() {
        return Math.max(0, data.get(40));
    }

    public boolean isIndomitableUsed() {
        return data.get(41) != 0;
    }

    public int getWarStompCooldownTicks() {
        return Math.max(0, data.get(42));
    }

    public boolean isWarStompCasting() {
        return data.get(43) != 0;
    }

    public int getEarthshatterCooldownTicks() {
        return Math.max(0, data.get(44));
    }

    public boolean isEarthshatterCasting() {
        return data.get(45) != 0;
    }

    public int getAttackChainCount() {
        return Math.max(0, Math.min(2, data.get(46)));
    }

    public int getRicochetCooldownTicks() {
        return Math.max(0, data.get(55));
    }

    public boolean isRicochetCasting() {
        return data.get(56) != 0;
    }

    public int getStringForceStacks() {
        return Math.max(0, Math.min(getStringForceLimit(), data.get(57)));
    }

    public int getStringForceLimit() {
        return getProfessionLevel() >= 11 ? 15 : 10;
    }

    public int getWindStepWaitTicks() {
        return Math.max(0, data.get(58));
    }

    public int getAerialShotCooldownTicks() {
        return Math.max(0, data.get(59));
    }

    public boolean isAerialShotCasting() {
        return data.get(60) != 0;
    }

    public int getAerialMomentumTicks() {
        return Math.max(0, data.get(61));
    }

    public int getRangerIntuitionCooldownTicks() {
        return Math.max(0, data.get(62));
    }

    public int getRangerIntuitionTicks() {
        return Math.max(0, data.get(63));
    }

    public int getAerialMeleeImmunityTicks() {
        return Math.max(0, data.get(64));
    }

    public int getPiercingArrowCooldownTicks() {
        return Math.max(0, data.get(65));
    }

    public boolean isPiercingArrowCasting() {
        return data.get(66) != 0;
    }

    public int getArrowRainCooldownTicks() {
        return Math.max(0, data.get(67));
    }

    public boolean isArrowRainCasting() {
        return data.get(68) != 0;
    }

    public int getHunterShotCooldownTicks() {
        return Math.max(0, data.get(69));
    }

    public boolean isHunterShotCasting() {
        return data.get(70) != 0;
    }

    public int getHunterShotChargeTicks() {
        return Math.max(0, data.get(71));
    }

    public int getSkystrikeCooldownTicks() {
        return Math.max(0, data.get(72));
    }

    public int getNotDeadCooldownTicks() {
        return Math.max(0, data.get(73));
    }

    public int getNotDeadTicks() {
        return Math.max(0, data.get(74));
    }

    public boolean isSkystrikeCasting() {
        return data.get(75) != 0;
    }

    public int getBerserkerCooldownTicks(TravelerProgression.BerserkerAbility ability) {
        int index = switch (ability) {
            case CROSS_CUT -> 78;
            case CHARGE -> 79;
            case WARCRY -> 80;
            case RAGNAROK -> 87;
            case BLOOD_HEAVY -> 88;
            case BLOOD_DANCE -> 94;
            default -> -1;
        };
        return index < 0 ? 0 : Math.max(0, data.get(index));
    }

    public boolean isBerserkerCasting(TravelerProgression.BerserkerAbility ability) {
        return data.get(81) == ability.ordinal() + 1;
    }

    public int getBerserkerWarcryTicks() {
        return Math.max(0, data.get(82));
    }

    public int getBerserkerBattleHardenedTicks() {
        return Math.max(0, data.get(83));
    }

    public boolean isBerserkerOffhandEmpowered() {
        return data.get(84) != 0;
    }

    public int getBerserkerNearbyEnemyCount() {
        return Math.clamp(data.get(85), 0, 6);
    }

    public boolean isBerserkerPursuing() {
        return data.get(86) != 0;
    }

    public int getBerserkerMissingHealthStacks() { return Math.clamp(data.get(89), 0, 9); }
    public int getBerserkerRagnarokTicks() { return Math.max(0, data.get(90)); }
    public int getBerserkerRetaliationTicks() { return Math.max(0, data.get(91)); }
    public int getBerserkerRetaliationCooldown() { return Math.max(0, data.get(92)); }
    public int getBerserkerRagnarokExtendedTicks() { return Math.max(0, data.get(93)); }
    public int getBerserkerKillingTimeStacks() { return Math.clamp(data.get(95), 0, 10); }
    public int getBerserkerKillingTimeTicks() { return Math.max(0, data.get(96)); }
    public int getBerserkerPursuitTicks() { return Math.max(0, data.get(97)); }
    public boolean isBerserkerPursuitAttackReady() { return data.get(98) != 0; }
    public int getBerserkerPursuitCooldown() { return Math.max(0, data.get(99)); }
    public int getBerserkerLastStandPercent() { return Math.clamp(data.get(100), 0, 25); }

    public int getAnchorDimensionState() {
        return data.get(8);
    }

    public BlockPos getAnchorPosition() {
        return new BlockPos(readCoordinate(9), readCoordinate(11), readCoordinate(13));
    }

    public TravelerSleep.Status getSleepStatus() {
        int value = data.get(25);
        TravelerSleep.Status[] statuses = TravelerSleep.Status.values();
        return value >= 0 && value < statuses.length ? statuses[value] : TravelerSleep.Status.INACTIVE;
    }

    public int getBedDimensionState() {
        return data.get(26);
    }

    public BlockPos getBedPosition() {
        return new BlockPos(readCoordinate(27), readCoordinate(29), readCoordinate(31));
    }

    public com.traveler.entity.TravelerLeisure.Status getLeisureStatus() {
        int value = data.get(47);
        var statuses = com.traveler.entity.TravelerLeisure.Status.values();
        return value >= 0 && value < statuses.length ? statuses[value] : com.traveler.entity.TravelerLeisure.Status.INACTIVE;
    }

    public int getChairDimensionState() {
        return data.get(48);
    }

    public BlockPos getChairPosition() {
        return new BlockPos(readCoordinate(49), readCoordinate(51), readCoordinate(53));
    }

    private int readCoordinate(int index) {
        return (data.get(index) & 0xFFFF) | ((data.get(index + 1) & 0xFFFF) << 16);
    }

    private final class EquipmentMenuSlot extends Slot {
        private final EquipmentSlot equipmentSlot;

        private EquipmentMenuSlot(Container container, int index, int x, int y) {
            super(container, index, x, y);
            equipmentSlot = TravelerEquipmentContainer.equipmentSlot(index);
        }

        @Override
        public boolean isActive() {
            return inventoryVisible;
        }

        @Override
        public boolean mayPlace(ItemStack stack) {
            return !equipmentSlot.isArmor() || (traveler != null && stack.canEquip(equipmentSlot, traveler));
        }

        @Override
        public int getMaxStackSize() {
            return equipmentSlot.isArmor() ? 1 : super.getMaxStackSize();
        }

        @Override
        public boolean mayPickup(Player player) {
            return !equipmentSlot.isArmor() || player.isCreative()
                    || !EnchantmentHelper.has(getItem(), EnchantmentEffectComponents.PREVENT_ARMOR_CHANGE);
        }

        @Override
        @Nullable
        public Pair<ResourceLocation, ResourceLocation> getNoItemIcon() {
            ResourceLocation icon = switch (equipmentSlot) {
                case HEAD -> InventoryMenu.EMPTY_ARMOR_SLOT_HELMET;
                case CHEST -> InventoryMenu.EMPTY_ARMOR_SLOT_CHESTPLATE;
                case LEGS -> InventoryMenu.EMPTY_ARMOR_SLOT_LEGGINGS;
                case FEET -> InventoryMenu.EMPTY_ARMOR_SLOT_BOOTS;
                case OFFHAND -> InventoryMenu.EMPTY_ARMOR_SLOT_SHIELD;
                default -> null;
            };
            return icon == null ? null : Pair.of(InventoryMenu.BLOCK_ATLAS, icon);
        }
    }
}
