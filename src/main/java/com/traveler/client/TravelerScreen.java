package com.traveler.client;

import com.traveler.TravelerNetwork;
import com.traveler.compat.TravelerCurios;
import com.traveler.entity.TravelerCombat;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.NecromancerAbility;
import com.traveler.entity.FrostMageAbility;
import com.traveler.entity.TravelerProgression;
import com.traveler.entity.TravelerProgression.BerserkerAbility;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerRoster;
import com.traveler.inventory.TravelerMenu;
import com.traveler.inventory.TravelerMenuLayout;
import com.traveler.worksite.TravelerWorksiteNetwork;
import com.traveler.worksite.TravelerWorksiteSettings;
import com.traveler.worksite.TravelerWorksiteSettings.Animal;
import com.traveler.worksite.TravelerWorksiteSettings.AnimalRule;
import com.traveler.worksite.TravelerWorksites;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

public class TravelerScreen extends AbstractContainerScreen<TravelerMenu> {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "traveler", "textures/gui/traveler_background.png");
    private static final BerserkerAbility[] BERSERKER_ABILITIES = BerserkerAbility.values();
    private static final int INK = 0xFF37281C;
    private static final int MUTED = 0xFF796345;
    // Footer lines sit on the darkest part of the parchment, so they need a stronger colour
    // than MUTED to stay legible.
    private static final int FOOTER = 0xFF4A3823;
    private static final int BORDER = 0xFF89613D;
    private static final int RULE = 0xFFBEA47A;
    private static final int TAB_ROLE = 0;
    private static final int TAB_SKILLS = 1;
    private static final int TAB_ROSTER = 2;
    private static final int TAB_WORKSITE = 3;
    private static final int SKILL_X = 158;
    private static final int SKILL_Y = 105;
    private static final int SKILL_WIDTH = 196;
    private static final int SKILL_HEIGHT = 41;
    private static final int SKILL_ROW_STEP = 43;
    private static final int SKILL_VISIBLE_ROWS = 4;
    private static final int[] SKILL_UNLOCK_LEVELS = {1, 1, 2, 3, 4, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int[] RANGER_SKILL_UNLOCK_LEVELS = {1, 1, 2, 3, 4, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16};
    private static final int SKILL_DETAIL_WIDTH = 138;
    private static final int SKILL_DETAIL_HEIGHT = 117;
    private static final int ROSTER_COLUMNS = 3;
    private static final int ROSTER_X = 156;
    private static final int ROSTER_Y = 105;
    private static final int ROSTER_CARD_WIDTH = 64;
    private static final int ROSTER_CARD_HEIGHT = 74;
    private static final int ROSTER_COLUMN_STEP = 65;
    private static final int ROSTER_ROW_STEP = 80;
    private static final int ROSTER_VIEW_WIDTH = 194;
    private static final int ROSTER_VIEW_HEIGHT = 175;
    private static final NecromancerAbility[] NECROMANCER_ABILITIES = NecromancerAbility.values();
    private static final FrostMageAbility[] FROST_MAGE_ABILITIES = FrostMageAbility.values();
    private static final Profession[] COMBAT_PROFESSIONS = {Profession.WARRIOR, Profession.RANGER, Profession.BERSERKER,
            Profession.NECROMANCER, Profession.FROST_MAGE};
    private static final Profession[] LIFE_PROFESSIONS = {Profession.FARMER, Profession.FISHER, Profession.LUMBERJACK,
            Profession.RANCHER, Profession.CHEF, Profession.BLACKSMITH, Profession.ALCHEMIST};
    private static final int PROFESSION_CARD_X = 158;
    private static final int PROFESSION_SECTION_WIDTH = 196;
    private static final int COMBAT_CARD_Y = 114;
    private static final int LIFE_CARD_Y = 200;
    private static final int PROFESSION_CARD_GAP = 4;
    private static final int PROFESSION_CARD_HEIGHT = 32;
    private static final int PROFESSION_CONFIRM_X = 188;
    private static final int PROFESSION_CANCEL_X = 280;
    private static final int PROFESSION_BUTTON_Y = 180;
    private static final String[] EQUIPMENT_KEYS = {"head", "chest", "legs", "feet", "mainhand", "offhand"};
    private final List<ParchmentButton> futureButtons = new ArrayList<>();
    private final List<ParchmentButton> reservedMovementButtons = new ArrayList<>();
    private final List<ParchmentButton> movementButtons = new ArrayList<>();
    private final List<ParchmentButton> tabButtons = new ArrayList<>();
    private ParchmentButton anchorButton;
    private ParchmentButton patrolDownButton;
    private ParchmentButton patrolUpButton;
    private ParchmentButton followDownButton;
    private ParchmentButton followUpButton;
    private ParchmentButton pickupButton;
    private ParchmentButton protectOwnerButton;
    private ParchmentButton seekHostilesButton;
    private ParchmentButton reviveRosterButton;
    private ParchmentButton reviveMountButton;
    private ParchmentButton deployButton;
    private ParchmentButton dismissButton;
    private ParchmentButton curiosButton;
    private ParchmentButton cosmeticButton;
    private ParchmentButton curiosPreviousButton;
    private ParchmentButton curiosNextButton;
    private ParchmentButton curiosCosmeticButton;
    private ParchmentButton lifeWorksiteButton;
    private ParchmentButton kitchenEditButton;
    private ParchmentButton kitchenCancelButton;
    private ParchmentButton kitchenAddInputButton;
    private ParchmentButton kitchenAddEquipmentButton;
    private ParchmentButton kitchenSelectOutputButton;
    private ParchmentButton kitchenClearOutputButton;
    private ParchmentButton kitchenMealsButton;
    private ParchmentButton kitchenPreviousButton;
    private ParchmentButton kitchenNextButton;
    private final ParchmentButton[] mealChoices = new ParchmentButton[6];
    private final ParchmentButton[] selectedMeals = new ParchmentButton[TravelerWorksiteSettings.MAX_COOKED_MEALS];
    private List<ResourceLocation> cookingChoices = List.of();
    private List<ResourceLocation> mealResults = List.of();
    private net.minecraft.client.gui.components.EditBox mealSearch;
    private String mealQuery = "";
    private boolean showingMeals;
    private int mealPage;
    private final ParchmentButton[] kitchenInputRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_INPUTS];
    private final ParchmentButton[] kitchenEquipmentRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_PROCESSORS];
    @Nullable private TravelerWorksiteNetwork.State kitchenState;
    private int kitchenRefreshTicks;
    private ParchmentButton smithEditButton;
    private ParchmentButton smithCancelButton;
    private ParchmentButton smithAddAnvilButton;
    private ParchmentButton smithAddInputButton;
    private ParchmentButton smithThresholdDownButton;
    private ParchmentButton smithThresholdUpButton;
    private ParchmentButton smithDevicesButton;
    private ParchmentButton smithSmeltListButton;
    private ParchmentButton smithAddSmelterButton;
    private ParchmentButton smithSmeltPreviousButton;
    private ParchmentButton smithSmeltNextButton;
    private final ParchmentButton[] smithAnvilRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_PROCESSORS];
    private final ParchmentButton[] smithInputRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_INPUTS];
    private final ParchmentButton[] smithSmelterRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_SMELTERS];
    private final ParchmentButton[] smeltChoices = new ParchmentButton[6];
    private final ParchmentButton[] selectedSmelts = new ParchmentButton[TravelerWorksiteSettings.MAX_SMELT_ITEMS];
    private List<ResourceLocation> smeltChoiceList = List.of();
    private List<ResourceLocation> smeltResults = List.of();
    private net.minecraft.client.gui.components.EditBox smeltSearch;
    private String smeltQuery = "";
    private boolean showingSmelters;
    private boolean showingSmeltList;
    private int smeltPage;
    @Nullable private TravelerWorksiteNetwork.State smithState;
    private int smithRefreshTicks;
    private ParchmentButton alchemyEditButton;
    private ParchmentButton alchemyCancelButton;
    private ParchmentButton alchemyAddStandButton;
    private ParchmentButton alchemyAddWaterButton;
    private ParchmentButton alchemyAddPlotButton;
    private ParchmentButton alchemyAddTableButton;
    private ParchmentButton alchemyAddMaterialButton;
    private ParchmentButton alchemyBrewViewButton;
    private ParchmentButton alchemyDevicesViewButton;
    private ParchmentButton alchemyPassiveViewButton;
    private ParchmentButton alchemyOrdersViewButton;
    private ParchmentButton alchemyAddOrderButton;
    private ParchmentButton alchemyOrderBackButton;
    private ParchmentButton alchemyOrderPrevButton;
    private ParchmentButton alchemyOrderNextButton;
    private final ParchmentButton[] alchemyOrderFormButtons = new ParchmentButton[3];
    private final ParchmentButton[] alchemyOrderChoices = new ParchmentButton[6];
    private net.minecraft.client.gui.components.EditBox alchemyOrderSearch;
    private boolean showingAlchemySearch;
    private String alchemyOrderQuery = "";
    private int alchemyOrderPage;
    private TravelerWorksiteSettings.PotionForm alchemyOrderTargetForm = TravelerWorksiteSettings.PotionForm.DRINK;
    private List<AlchemyOrderChoice> alchemyOrderAllChoices;
    private List<AlchemyOrderChoice> alchemyOrderResults = List.of();
    private final ParchmentButton[] alchemyOrderRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_ORDERS];
    private final ParchmentButton[] alchemyOrderDown = new ParchmentButton[TravelerWorksiteSettings.MAX_ORDERS];
    private final ParchmentButton[] alchemyOrderUp = new ParchmentButton[TravelerWorksiteSettings.MAX_ORDERS];
    private final ParchmentButton[] alchemyStandRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_STANDS];
    private final ParchmentButton[] alchemyWaterRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_WATERS];
    private final ParchmentButton[] alchemyPlotRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_PLOTS];
    private final ParchmentButton[] alchemyTableRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_TABLES];
    private final ParchmentButton[] alchemyMaterialRemove = new ParchmentButton[TravelerWorksiteSettings.MAX_ALCHEMY_MATERIALS];
    private final ParchmentButton[] alchemyPotionToggle = new ParchmentButton[TravelerWorksiteSettings.MAX_POTIONS];
    private final ParchmentButton[] alchemyPotionDown = new ParchmentButton[TravelerWorksiteSettings.MAX_POTIONS];
    private final ParchmentButton[] alchemyPotionUp = new ParchmentButton[TravelerWorksiteSettings.MAX_POTIONS];
    private static int rememberedAlchemyView;
    private int alchemyView = rememberedAlchemyView;
    @Nullable private TravelerWorksiteNetwork.State alchemyState;
    private int alchemyRefreshTicks;
    private final ParchmentButton[][] ranchAnimalButtons = new ParchmentButton[Animal.values().length][3];
    private final ParchmentButton[] ranchProductionButtons = new ParchmentButton[3];
    @Nullable private TravelerWorksiteNetwork.State ranchState;
    private int ranchRefreshTicks;
    private int selectedTab = TAB_ROLE;
    private int selectedSkill;
    private int skillFirstRow;
    private int skillDetailFirstLine;
    private int rosterRequestId;
    private Profession displayedProfession = Profession.NONE;
    @Nullable
    private Profession pendingProfession;
    private UUID selectedCharacterId;
    private double rosterScroll;
    private double rosterScrollTarget;
    @Nullable
    private TravelerEntity previewedTraveler;
    @Nullable
    private Component screenMessage;
    private int screenMessageTicks;
    protected float uiScale = 1.0F;

    public TravelerScreen(TravelerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        selectedTab = menu.getSelectedTab();
        imageWidth = TravelerMenuLayout.WIDTH + (menu.isCuriosOpen() ? menu.getCuriosLayout().panelWidth() + 8 : 0);
        imageHeight = TravelerMenuLayout.HEIGHT;
    }

    public static void receiveWorksiteState(TravelerWorksiteNetwork.State update) {
        if (net.minecraft.client.Minecraft.getInstance().screen instanceof TravelerWorksiteScreen) {
            TravelerWorksiteScreen.receive(update);
        } else if (net.minecraft.client.Minecraft.getInstance().screen instanceof TravelerScreen screen
                && screen.menu.containerId == update.menuId() && screen.selectedTab == TAB_SKILLS) {
            if (screen.menu.getProfession() == Profession.RANCHER) {
                screen.ranchState = update;
                 screen.updateRanchButtons();
            } else if (screen.menu.getProfession() == Profession.CHEF) {
                screen.kitchenState = update;
                screen.updateKitchenButtons();
            } else if (screen.menu.getProfession() == Profession.BLACKSMITH) {
                screen.smithState = update;
                screen.refreshSmeltChoices();
                screen.updateBlacksmithButtons();
            } else if (screen.menu.getProfession() == Profession.ALCHEMIST) {
                screen.alchemyState = update;
                screen.updateAlchemyButtons();
            } else {
                return;
            }
            if (!update.message().isEmpty()) {
                screen.showScreenMessage(Component.translatable("message.traveler.worksite." + update.message()));
            }
        }
    }

    @Override
    protected void init() {
        cancelProfessionChange();
        renaming = false;
        renameField = null;
        biographyOpen = false;
        int actualWidth = minecraft.getWindow().getGuiScaledWidth();
        int actualHeight = minecraft.getWindow().getGuiScaledHeight();
        uiScale = Math.min(1.0F, Math.min((actualWidth - 8.0F) / imageWidth, (actualHeight - 8.0F) / imageHeight));
        width = Mth.ceil(actualWidth / uiScale);
        height = Mth.ceil(actualHeight / uiScale);
        super.init();
        futureButtons.clear();
        reservedMovementButtons.clear();
        movementButtons.clear();
        tabButtons.clear();
        if (menu.isRosterOnly()) {
            selectedTab = TAB_ROSTER;
        }
        addTabButton(18, "tab.role", TAB_ROLE);
        addTabButton(60, "tab.skills", TAB_SKILLS);
        addTabButton(102, "tab.overview", TAB_ROSTER);
        addTabButton(144, "tab.worksite", 3);
        biographyButton = addRenderableWidget(new ParchmentButton(leftPos + 51, topPos + 248, 60, 14,
                text("biography.button"), button -> {
                    if (menu.getTraveler() != null) {
                        biographyOpen = true;
                        biographyScroll = 0;
                    }
                }, false, null));
        String[] modes = {"hold", "patrol", "follow", "leisure", "work"};
        int[] modeCommands = {TravelerMenu.SET_HOLD, TravelerMenu.SET_PATROL, TravelerMenu.SET_FOLLOW,
                TravelerMenu.SET_LEISURE, TravelerMenu.SET_WORK};
        for (int i = 0; i < modes.length; i++) {
            if (i < modeCommands.length) {
                ParchmentButton button = addCommandButton(376 + 29 * i, 118, 26, 13,
                        "mode." + modes[i], "mode." + modes[i] + ".hint", modeCommands[i]);
                button.stateful = true;
                movementButtons.add(button);
            } else {
                reservedMovementButtons.add(addFutureButton(376 + 29 * i, 118, 26, 13,
                        "mode." + modes[i], "behavior.future", false));
            }
        }
        anchorButton = addCommandButton(376, 155, 144, 13, "anchor", "anchor.hint", TravelerMenu.SET_ANCHOR);
        patrolDownButton = addCommandButton(488, 170, 14, 12, "decrease", "patrol_radius.hint", TravelerMenu.PATROL_RADIUS_DOWN);
        patrolUpButton = addCommandButton(506, 170, 14, 12, "increase", "patrol_radius.hint", TravelerMenu.PATROL_RADIUS_UP);
        followDownButton = addCommandButton(488, 184, 14, 12, "decrease", "follow_distance.hint", TravelerMenu.FOLLOW_DISTANCE_DOWN);
        followUpButton = addCommandButton(506, 184, 14, 12, "increase", "follow_distance.hint", TravelerMenu.FOLLOW_DISTANCE_UP);
        pickupButton = addCommandButton(376, 199, 46, 12,
                "combat.pickup", "combat.pickup.hint", TravelerMenu.TOGGLE_PICKUP);
        protectOwnerButton = addCommandButton(425, 199, 46, 12,
                "combat.protect_owner", "combat.protect_owner.hint", TravelerMenu.TOGGLE_PROTECT_OWNER);
        seekHostilesButton = addCommandButton(474, 199, 46, 12,
                "combat.seek_targets", "combat.seek_targets.hint", TravelerMenu.TOGGLE_SEEK_HOSTILES);
        pickupButton.stateful = true;
        protectOwnerButton.stateful = true;
        seekHostilesButton.stateful = true;
        reviveRosterButton = new ParchmentButton(leftPos + 474, topPos + 214, 46, 12,
                text("revive.button"), ignored -> reviveSelected(), false, text("revive.button"));
        addRenderableWidget(reviveRosterButton);
        reviveMountButton = addRenderableWidget(new ParchmentButton(leftPos + 494, topPos + 103, 26, 11,
                text("mount.revive.button"), ignored -> reviveMount(), false, text("mount.revive.hint")));
        deployButton = addRenderableWidget(new ParchmentButton(leftPos + 376, topPos + 214, 46, 12,
                text("roster.deploy"), ignored -> requestCommand(TravelerMenu.ROSTER_TOGGLE_DEPLOY),
                false, text("roster.deploy.hint")));
        dismissButton = addRenderableWidget(new ParchmentButton(leftPos + 425, topPos + 214, 46, 12,
                text("roster.dismiss"), ignored -> confirmDismiss(), false, text("roster.dismiss.hint")));
        cosmeticButton = addRenderableWidget(new ParchmentButton(leftPos + TravelerMenuLayout.HAND_X - 1,
                topPos + TravelerMenuLayout.EQUIPMENT_Y + 3 * TravelerMenuLayout.EQUIPMENT_STEP - 1,
                18, 18, text("cosmetic.entry"), ignored -> toggleCosmetic(), menu.isCosmeticOpen(),
                text("cosmetic.hint")) {
            @Override
            protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                drawSlot(graphics, getX() + 1, getY() + 1, !active);
                if (active && (selected || isHoveredOrFocused())) {
                    graphics.fill(getX() + 1, getY() + 1, getX() + 17, getY() + 17,
                            isHoveredOrFocused() ? 0x40FFFFFF : 0x30E9CE68);
                }
                drawCentered(graphics, getMessage(), getX() + 9, getY() + 5, 14, active ? INK : MUTED);
            }
        });
        curiosButton = addRenderableWidget(new ParchmentButton(leftPos + TravelerMenuLayout.HAND_X - 1,
                topPos + TravelerMenuLayout.CURIOS_ENTRY_Y - 1, 18, 18, text("curios.entry"),
                ignored -> requestView(TAB_ROLE, !menu.isCuriosOpen(), menu.getCuriosLayout().page(),
                        menu.getCuriosLayout().cosmetics()), menu.isCuriosOpen(), text("curios.hint")) {
            @Override
            protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
                drawSlot(graphics, getX() + 1, getY() + 1, !active);
                if (active && (selected || isHoveredOrFocused())) {
                    graphics.fill(getX() + 1, getY() + 1, getX() + 17, getY() + 17,
                            isHoveredOrFocused() ? 0x40FFFFFF : 0x30E9CE68);
                }
                drawCentered(graphics, getMessage(), getX() + 9, getY() + 5, 14, active ? INK : MUTED);
            }
        });
        int panelX = leftPos + TravelerMenuLayout.CURIOS_X;
        int panelWidth = menu.getCuriosLayout().panelWidth();
        curiosPreviousButton = addRenderableWidget(new ParchmentButton(panelX + 7, topPos + 101, 14, 14,
                Component.literal("<"), ignored -> requestView(TAB_ROLE, true, menu.getCuriosLayout().page() - 1,
                        menu.getCuriosLayout().cosmetics()), false, text("curios.previous")));
        curiosNextButton = addRenderableWidget(new ParchmentButton(panelX + panelWidth - 21, topPos + 101, 14, 14,
                Component.literal(">"), ignored -> requestView(TAB_ROLE, true, menu.getCuriosLayout().page() + 1,
                        menu.getCuriosLayout().cosmetics()), false, text("curios.next")));
        curiosCosmeticButton = addRenderableWidget(new ParchmentButton(panelX + 7, topPos + 270, panelWidth - 14, 12,
                text(menu.getCuriosLayout().cosmetics() ? "curios.functional" : "curios.cosmetic"),
                ignored -> requestView(TAB_ROLE, true, menu.getCuriosLayout().page(), !menu.getCuriosLayout().cosmetics()),
                false, text("curios.cosmetic.hint")));
        lifeWorksiteButton = addRenderableWidget(new ParchmentButton(leftPos + 180, topPos + 248, 152, 18,
                text("profession.life.open_worksite"), ignored -> handleLifeWorksiteButton(), false,
                text("profession.life.open_worksite.hint")));
        int[] ranchActions = {TravelerWorksiteNetwork.RANCH_TOGGLE, TravelerWorksiteNetwork.RANCH_TARGET_DOWN,
                TravelerWorksiteNetwork.RANCH_TARGET_UP};
        int[] ranchControlX = {162, 266, 325};
        for (int animal = 0; animal < Animal.values().length; animal++) {
            for (int control = 0; control < ranchActions.length; control++) {
                final int index = animal, action = ranchActions[control];
                ParchmentButton button = new ParchmentButton(leftPos + ranchControlX[control],
                        topPos + 140 + animal * 30, control == 0 ? 82 : 14, 16,
                        text(control == 0 ? "toggle.on" : control == 1 ? "decrease" : "increase"),
                        ignored -> requestRanchSetting(action, index), false, text("ranch.rules_hint"));
                button.stateful = control == 0;
                ranchAnimalButtons[animal][control] = addRenderableWidget(button);
            }
        }
        int[] productionActions = {TravelerWorksiteNetwork.RANCH_SHEARING,
                TravelerWorksiteNetwork.RANCH_EGG_COLLECTION, TravelerWorksiteNetwork.RANCH_EGG_HATCHING};
        String[] productionKeys = {"shearing", "egg_collection", "egg_hatching"};
        for (int i = 0; i < ranchProductionButtons.length; i++) {
            final int action = productionActions[i];
            ParchmentButton button = new ParchmentButton(leftPos + 376, topPos + 177 + i * 20, 144, 16,
                    Component.empty(), ignored -> requestRanchSetting(action, -1), false,
                    text("ranch." + productionKeys[i] + ".hint"));
            button.stateful = true;
            ranchProductionButtons[i] = addRenderableWidget(button);
        }
        if (selectedTab == TAB_SKILLS) {
            kitchenEditButton = kitchenButton(376, 212, 144, "edit", TravelerWorksiteNetwork.EDIT, -1);
            kitchenCancelButton = kitchenButton(376, 212, 144, "cancel", TravelerWorksiteNetwork.CANCEL, -1);
            kitchenAddInputButton = kitchenButton(158, 245, 92, "add_input", TravelerWorksiteNetwork.ADD_INPUT, -1);
            kitchenAddEquipmentButton = kitchenButton(258, 245, 96, "add_processor", TravelerWorksiteNetwork.ADD_PROCESSOR, -1);
            kitchenSelectOutputButton = kitchenButton(376, 155, 70, "select_output", TravelerWorksiteNetwork.SELECT_OUTPUT, -1);
            kitchenClearOutputButton = kitchenButton(450, 155, 70, "clear_output", TravelerWorksiteNetwork.CLEAR_OUTPUT, -1);
            kitchenMealsButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 263, 196, 15,
                    Component.empty(), ignored -> {
                        showingMeals = !showingMeals;
                        refreshCookingChoices();
                        updateKitchenButtons();
                    }, false, text("chef.meals.hint")));
            kitchenPreviousButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 245, 20, 14,
                    Component.literal("<"), ignored -> changeMealPage(-1), false, text("chef.meals.previous")));
            kitchenNextButton = addRenderableWidget(new ParchmentButton(leftPos + 334, topPos + 245, 20, 14,
                    Component.literal(">"), ignored -> changeMealPage(1), false, text("chef.meals.next")));
            for (int i = 0; i < mealChoices.length; i++) {
                final int row = i;
                mealChoices[i] = addRenderableWidget(new ParchmentButton(leftPos + 180, topPos + 121 + i * 20,
                        174, 17, Component.empty(), ignored -> clickMeal(row, false), false, null));
            }
            for (int i = 0; i < selectedMeals.length; i++) {
                final int row = i;
                selectedMeals[i] = addRenderableWidget(new ParchmentButton(leftPos + 376, topPos + 106 + i * 17,
                        144, 15, Component.empty(), ignored -> clickMeal(row, true), false, null));
            }
            for (int i = 0; i < kitchenInputRemove.length; i++) {
                kitchenInputRemove[i] = kitchenButton(232, 132 + i * 13, 18, "remove", TravelerWorksiteNetwork.REMOVE_INPUT, i);
            }
            for (int i = 0; i < kitchenEquipmentRemove.length; i++) {
                kitchenEquipmentRemove[i] = kitchenButton(336, 132 + i * 13, 18, "remove", TravelerWorksiteNetwork.REMOVE_PROCESSOR, i);
            }
            mealSearch = new net.minecraft.client.gui.components.EditBox(font, 162, 106, 188, 10, text("chef.meals.search"));
            mealSearch.setBordered(false);
            mealSearch.setTextColor(INK);
            mealSearch.setMaxLength(40);
            mealSearch.setHint(text("chef.meals.search"));
            mealSearch.setValue(mealQuery);
            mealSearch.setResponder(value -> {
                if (!mealQuery.equals(value)) {
                    mealQuery = value;
                    mealPage = 0;
                    refreshCookingChoices();
                    updateKitchenButtons();
                }
            });
            smithEditButton = smithButton(376, 212, 144, "smith.edit", TravelerWorksiteNetwork.EDIT, -1, "smith.edit.hint", 13);
            smithCancelButton = smithButton(376, 212, 144, "smith.cancel", TravelerWorksiteNetwork.CANCEL, -1, "smith.cancel.hint", 13);
            smithAddAnvilButton = smithButton(158, 245, 94, "smith.add_anvil", TravelerWorksiteNetwork.ADD_PROCESSOR, -1, "smith.add_anvil.hint", 13);
            smithAddInputButton = smithButton(258, 245, 96, "smith.add_input", TravelerWorksiteNetwork.ADD_INPUT, -1, "smith.add_input.hint", 13);
            smithThresholdDownButton = addRenderableWidget(new ParchmentButton(leftPos + 376, topPos + 120, 20, 16,
                    Component.literal("-"), ignored -> requestBlacksmithAction(TravelerWorksiteNetwork.REPAIR_THRESHOLD_DOWN, -1),
                    false, text("smith.threshold_down.hint")));
            smithThresholdUpButton = addRenderableWidget(new ParchmentButton(leftPos + 500, topPos + 120, 20, 16,
                    Component.literal("+"), ignored -> requestBlacksmithAction(TravelerWorksiteNetwork.REPAIR_THRESHOLD_UP, -1),
                    false, text("smith.threshold_up.hint")));
            for (int i = 0; i < smithAnvilRemove.length; i++) {
                smithAnvilRemove[i] = smithButton(232, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_PROCESSOR, i, "smith.remove.hint", 13);
            }
            for (int i = 0; i < smithInputRemove.length; i++) {
                smithInputRemove[i] = smithButton(336, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_INPUT, i, "smith.remove.hint", 13);
            }
            smithAddSmelterButton = smithButton(158, 245, 196, "smith.add_smelter",
                    TravelerWorksiteNetwork.ADD_SMELTER, -1, "smith.add_smelter.hint", 13);
            for (int i = 0; i < smithSmelterRemove.length; i++) {
                smithSmelterRemove[i] = smithButton(336, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_SMELTER, i, "smith.remove.hint", 13);
            }
            smithDevicesButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 263, 96, 15,
                    Component.empty(), ignored -> {
                        showingSmelters = !showingSmelters;
                        showingSmeltList = false;
                        updateBlacksmithButtons();
                    }, false, text("smith.smelters.hint")));
            smithSmeltListButton = addRenderableWidget(new ParchmentButton(leftPos + 258, topPos + 263, 96, 15,
                    Component.empty(), ignored -> {
                        showingSmeltList = !showingSmeltList;
                        showingSmelters = false;
                        refreshSmeltChoices();
                        updateBlacksmithButtons();
                    }, false, text("smith.smelt_list.hint")));
            smithSmeltPreviousButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 245, 20, 14,
                    Component.literal("<"), ignored -> changeSmeltPage(-1), false, text("smith.smelt.previous")));
            smithSmeltNextButton = addRenderableWidget(new ParchmentButton(leftPos + 334, topPos + 245, 20, 14,
                    Component.literal(">"), ignored -> changeSmeltPage(1), false, text("smith.smelt.next")));
            for (int i = 0; i < smeltChoices.length; i++) {
                final int row = i;
                smeltChoices[i] = addRenderableWidget(new ParchmentButton(leftPos + 180, topPos + 121 + i * 20,
                        174, 17, Component.empty(), ignored -> clickSmelt(row, false), false, null));
            }
            for (int i = 0; i < selectedSmelts.length; i++) {
                final int row = i;
                selectedSmelts[i] = addRenderableWidget(new ParchmentButton(leftPos + 376, topPos + 106 + i * 17,
                        144, 15, Component.empty(), ignored -> clickSmelt(row, true), false, null));
            }
            smeltSearch = new net.minecraft.client.gui.components.EditBox(font, 162, 106, 188, 10, text("smith.smelt.search"));
            smeltSearch.setBordered(false);
            smeltSearch.setTextColor(INK);
            smeltSearch.setMaxLength(40);
            smeltSearch.setHint(text("smith.smelt.search"));
            smeltSearch.setValue(smeltQuery);
            smeltSearch.setResponder(value -> {
                if (!smeltQuery.equals(value)) {
                    smeltQuery = value;
                    smeltPage = 0;
                    refreshSmeltChoices();
                    updateBlacksmithButtons();
                }
            });
        }
        if (selectedTab == TAB_SKILLS) {
            alchemyEditButton = alchemyButton(376, 212, 144, "alchemy.edit", TravelerWorksiteNetwork.EDIT, -1, "alchemy.edit.hint");
            alchemyCancelButton = alchemyButton(376, 212, 144, "alchemy.cancel", TravelerWorksiteNetwork.CANCEL, -1, "alchemy.cancel.hint");
            alchemyAddStandButton = alchemyButton(158, 234, 94, "alchemy.add_stand", TravelerWorksiteNetwork.ADD_STAND, -1, "alchemy.add_stand.hint");
            alchemyAddWaterButton = alchemyButton(258, 234, 96, "alchemy.add_water", TravelerWorksiteNetwork.ADD_WATER, -1, "alchemy.add_water.hint");
            alchemyAddPlotButton = alchemyButton(158, 234, 94, "alchemy.add_plot", TravelerWorksiteNetwork.ADD_PLOT, -1, "alchemy.add_plot.hint");
            alchemyAddTableButton = alchemyButton(258, 234, 96, "alchemy.add_table", TravelerWorksiteNetwork.ADD_TABLE, -1, "alchemy.add_table.hint");
            alchemyAddMaterialButton = alchemyButton(258, 218, 96, "alchemy.add_material", TravelerWorksiteNetwork.ADD_INPUT, -1, "alchemy.add_material.hint");
            for (int i = 0; i < alchemyStandRemove.length; i++) {
                alchemyStandRemove[i] = alchemyButton(232, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_STAND, i, "alchemy.remove.hint");
            }
            for (int i = 0; i < alchemyWaterRemove.length; i++) {
                alchemyWaterRemove[i] = alchemyButton(336, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_WATER, i, "alchemy.remove.hint");
            }
            for (int i = 0; i < alchemyPlotRemove.length; i++) {
                alchemyPlotRemove[i] = alchemyButton(232, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_PLOT, i, "alchemy.remove.hint");
            }
            for (int i = 0; i < alchemyTableRemove.length; i++) {
                alchemyTableRemove[i] = alchemyButton(336, 132 + i * 13, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_TABLE, i, "alchemy.remove.hint");
            }
            for (int i = 0; i < alchemyMaterialRemove.length; i++) {
                alchemyMaterialRemove[i] = alchemyButton(336, 171, 18, "worksite.remove",
                        TravelerWorksiteNetwork.REMOVE_INPUT, i, "alchemy.remove.hint");
            }
            for (int i = 0; i < alchemyPotionToggle.length; i++) {
                final int series = i;
                alchemyPotionToggle[i] = addRenderableWidget(new ParchmentButton(leftPos + 394, topPos + 103 + i * 18,
                        70, 16, Component.empty(), ignored -> requestAlchemyAction(TravelerWorksiteNetwork.POTION_TOGGLE, series),
                        false, Component.empty()));
                alchemyPotionDown[i] = addRenderableWidget(new ParchmentButton(leftPos + 468, topPos + 103 + i * 18,
                        14, 16, Component.literal("-"),
                        ignored -> requestAlchemyPotionTarget(series, TravelerWorksiteNetwork.POTION_TARGET_DOWN),
                        false, text("alchemy.target_down.hint")));
                alchemyPotionUp[i] = addRenderableWidget(new ParchmentButton(leftPos + 500, topPos + 103 + i * 18,
                        20, 16, Component.literal("+"),
                        ignored -> requestAlchemyPotionTarget(series, TravelerWorksiteNetwork.POTION_TARGET_UP),
                        false, text("alchemy.target_up.hint")));
            }
            alchemyBrewViewButton = alchemyViewButton(158, 248, 0, "alchemy.view_brew", "alchemy.view_brew.hint");
            alchemyDevicesViewButton = alchemyViewButton(258, 248, 1, "alchemy.view_devices", "alchemy.view_devices.hint");
            alchemyPassiveViewButton = alchemyViewButton(158, 263, 2, "alchemy.view_passive", "alchemy.view_passive.hint");
            alchemyOrdersViewButton = alchemyViewButton(258, 263, 3, "alchemy.view_orders", "alchemy.view_orders.hint");
            alchemyAddOrderButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 222, 196, 15,
                    text("alchemy.search_open"), ignored -> {
                        if (!canEditAlchemist() || !alchemyDraft()) return;
                        showingAlchemySearch = true;
                        refreshAlchemyOrderChoices();
                        updateAlchemyButtons();
                    }, false, text("alchemy.search_open.hint")));
            for (int i = 0; i < alchemyOrderFormButtons.length; i++) {
                final int formIndex = i;
                alchemyOrderFormButtons[i] = addRenderableWidget(new ParchmentButton(leftPos + 158 + (i % 3) * 66,
                        topPos + 119, 64, 12, Component.empty(), ignored -> {
                            var forms = TravelerWorksiteSettings.PotionForm.values();
                            if (formIndex >= 0 && formIndex < forms.length) {
                                alchemyOrderTargetForm = forms[formIndex];
                                alchemyOrderPage = 0;
                                refreshAlchemyOrderChoices();
                                updateAlchemyButtons();
                            }
                        }, false, null));
            }
            for (int i = 0; i < alchemyOrderChoices.length; i++) {
                final int row = i;
                alchemyOrderChoices[i] = addRenderableWidget(new ParchmentButton(leftPos + 180, topPos + 135 + i * 16,
                        174, 15, Component.empty(), ignored -> clickAlchemyOrderChoice(row), false, null));
            }
            alchemyOrderBackButton = addRenderableWidget(new ParchmentButton(leftPos + 158, topPos + 231, 94, 13,
                    text("alchemy.search_back"), ignored -> {
                        showingAlchemySearch = false;
                        updateAlchemyButtons();
                    }, false, text("alchemy.search_back.hint")));
            alchemyOrderPrevButton = addRenderableWidget(new ParchmentButton(leftPos + 256, topPos + 231, 18, 13,
                    Component.literal("<"), ignored -> changeAlchemyOrderPage(-1), false, text("alchemy.search_prev.hint")));
            alchemyOrderNextButton = addRenderableWidget(new ParchmentButton(leftPos + 334, topPos + 231, 20, 13,
                    Component.literal(">"), ignored -> changeAlchemyOrderPage(1), false, text("alchemy.search_next.hint")));
            alchemyOrderSearch = new net.minecraft.client.gui.components.EditBox(font, 162, 106, 188, 10,
                    text("alchemy.search.hint"));
            alchemyOrderSearch.setBordered(false);
            alchemyOrderSearch.setTextColor(INK);
            alchemyOrderSearch.setMaxLength(40);
            alchemyOrderSearch.setHint(text("alchemy.search.hint"));
            alchemyOrderSearch.setValue(alchemyOrderQuery);
            alchemyOrderSearch.setResponder(value -> {
                if (!alchemyOrderQuery.equals(value)) {
                    alchemyOrderQuery = value;
                    alchemyOrderPage = 0;
                    refreshAlchemyOrderChoices();
                    updateAlchemyButtons();
                }
            });
            for (int i = 0; i < alchemyOrderRemove.length; i++) {
                final int index = i;
                alchemyOrderDown[i] = addRenderableWidget(new ParchmentButton(leftPos + 270, topPos + 122 + i * 20,
                        14, 16, Component.literal("-"),
                        ignored -> requestAlchemyAction(TravelerWorksiteNetwork.ORDER_TARGET_DOWN, index),
                        false, text("alchemy.target_down.hint")));
                alchemyOrderUp[i] = addRenderableWidget(new ParchmentButton(leftPos + 308, topPos + 122 + i * 20,
                        16, 16, Component.literal("+"),
                        ignored -> requestAlchemyAction(TravelerWorksiteNetwork.ORDER_TARGET_UP, index),
                        false, text("alchemy.target_up.hint")));
                alchemyOrderRemove[i] = addRenderableWidget(new ParchmentButton(leftPos + 328, topPos + 122 + i * 20,
                        22, 16, Component.literal("×"),
                        ignored -> requestAlchemyAction(TravelerWorksiteNetwork.ORDER_REMOVE, index),
                        false, text("alchemy.order_remove.hint")));
            }
        }
        refreshRanchSettings();
        refreshKitchenSettings();
        refreshBlacksmithSettings();
        refreshAlchemySettings();
        addRenderableWidget(new ParchmentButton(leftPos + 476, topPos + 15, 48, 14,
                text("close"), button -> onClose(), false, null));
        updateSlotVisibility();
        updateCommandButtons();
        if (selectedTab == TAB_ROSTER) {
            refreshRoster();
        }
    }

    private void addTabButton(int x, String label, int tab) {
        ParchmentButton button = new ParchmentButton(leftPos + x, topPos + 28, 40, 13,
                text(label), ignored -> selectTab(tab), false, null);
        button.stateful = true;
        tabButtons.add(addRenderableWidget(button));
    }

    protected void selectTab(int tab) {
        if (tab == selectedTab || menu.isRosterOnly() && tab != TAB_ROSTER) {
            return;
        }
        if (tab == TAB_WORKSITE && !menu.getProfession().isLifeProfession()) {
            showScreenMessage(text("worksite.needs_profession"));
            if (menu.getProfession() == Profession.NONE && selectedTab != TAB_SKILLS) {
                requestView(TAB_SKILLS, false, menu.getCuriosLayout().page(), menu.getCuriosLayout().cosmetics());
            }
            return;
        }
        requestView(tab, false, menu.getCuriosLayout().page(), menu.getCuriosLayout().cosmetics());
    }

    private void requestView(int tab, boolean expanded, int page, boolean cosmetics) {
        cancelProfessionChange();
        TravelerNetwork.requestMenuView(menu.containerId, tab, expanded, page, cosmetics);
    }

    private void updateSlotVisibility() {
        menu.setInventoryVisible(selectedTab == TAB_ROLE && !menu.isRosterOnly());
        hoveredSlot = null;
    }

    private void refreshRoster() {
        rosterRequestId++;
        menu.beginRosterRequest(rosterRequestId);
        TravelerNetwork.requestRoster(menu.containerId, rosterRequestId);
    }

    protected void requestCommand(int command) {
        if (selectedTab == TAB_ROSTER) {
            TravelerRoster.Entry entry = selectedRosterEntry();
            boolean deployCommand = command == TravelerMenu.ROSTER_TOGGLE_DEPLOY;
            if (deployCommand ? canDeploySelectedEntry(entry) : canEditSelectedEntry(entry)) {
                TravelerNetwork.requestBehavior(menu.containerId, rosterRequestId, entry.characterId(), command);
            } else {
                showScreenMessage(text("behavior.too_far"));
            }
        } else if ((selectedTab == TAB_ROLE || selectedTab == TAB_WORKSITE) && !menu.isRosterOnly()) {
            if (withinEditRange(menu.getTraveler())) {
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, command);
            } else {
                showScreenMessage(text("behavior.too_far"));
            }
        }
    }

    private Component revivalHint(TravelerRoster.Entry entry) {
        return Component.translatable("gui.traveler.revive.material_hint",
                com.traveler.entity.TravelerRevival.revivalItem(Profession.fromId(entry.profession())).getDescription());
    }

    private void reviveSelected() {
        TravelerRoster.Entry entry = selectedRosterEntry();
        if (entry == null || entry.status() != TravelerRoster.Status.DEAD) {
            return;
        }
        var required = com.traveler.entity.TravelerRevival.revivalItem(Profession.fromId(entry.profession()));
        boolean hasMaterial = false;
        for (int slot = 0; slot < minecraft.player.getInventory().getContainerSize(); slot++) {
            if (minecraft.player.getInventory().getItem(slot).is(required)) {
                hasMaterial = true;
                break;
            }
        }
        if (!hasMaterial) {
            showScreenMessage(Component.translatable("gui.traveler.revive.requires_material", required.getDescription()));
            return;
        }
        TravelerNetwork.requestRevive(menu.containerId, rosterRequestId, entry.characterId());
    }
    private UUID dismissTarget;
    private boolean renaming;
    @Nullable private net.minecraft.client.gui.components.EditBox renameField;
    private ParchmentButton biographyButton;
    private boolean biographyOpen;
    private int biographyScroll;
    private int biographyMaxScroll;

    private void confirmDismiss() {
        if (selectedTab == TAB_ROSTER) {
            TravelerRoster.Entry entry = selectedRosterEntry();
            if (entry == null || !canEditSelectedEntry(entry)) {
                showScreenMessage(text("behavior.too_far"));
                return;
            }
            dismissTarget = entry.characterId();
        } else {
            // The role page has no roster entry; it acts on the companion the menu was opened for.
            if (!withinEditRange(menu.getTraveler())) {
                showScreenMessage(text("behavior.too_far"));
                return;
            }
            dismissTarget = menu.getTraveler().getCharacterId().orElse(null);
            if (dismissTarget == null) {
                return;
            }
        }
        setFocused(null);
        setDragging(false);
    }

    private void toggleCosmetic() {
        if (selectedTab != TAB_ROLE || menu.isRosterOnly() || !withinEditRange(menu.getTraveler())) {
            showScreenMessage(text("behavior.too_far"));
            return;
        }
        menu.setCosmeticOpen(!menu.isCosmeticOpen());
        minecraft.gameMode.handleInventoryButtonClick(menu.containerId, TravelerMenu.TOGGLE_COSMETIC);
        updateCommandButtons();
    }

    private void reviveMount() {        TravelerRoster.Entry entry = selectedTab == TAB_ROSTER ? selectedRosterEntry() : null;
        TravelerEntity traveler = selectedTab == TAB_ROLE ? menu.getTraveler() : null;
        if (entry == null ? traveler == null || traveler.getMountState() != 3 : !entry.mountDead()) {
            return;
        }
        UUID character = entry == null ? null : entry.characterId();
        boolean hasApple = false;
        for (int slot = 0; slot < minecraft.player.getInventory().getContainerSize(); slot++) {
            if (minecraft.player.getInventory().getItem(slot).is(Items.GOLDEN_APPLE)) {
                hasApple = true;
                break;
            }
        }
        if (!hasApple) {
            showScreenMessage(text("mount.revive.requires_apple"));
            return;
        }
        TravelerNetwork.requestMountRevive(menu.containerId, rosterRequestId, character);
    }

    private ParchmentButton addCommandButton(int x, int y, int width, int height, String label, String tooltip, int command) {
        ParchmentButton button = new ParchmentButton(leftPos + x, topPos + y, width, height,
                text(label), ignored -> requestCommand(command), false, text(tooltip));
        futureButtons.add(addRenderableWidget(button));
        return button;
    }

    private ParchmentButton addFutureButton(int x, int y, int width, int height, String label, String tooltip, boolean selected) {
        ParchmentButton button = new ParchmentButton(leftPos + x, topPos + y, width, height,
                text(label), ignored -> { }, selected, text(tooltip));
        button.active = false;
        futureButtons.add(addRenderableWidget(button));
        return button;
    }

    protected void updateCommandButtons() {
        boolean rolePage = selectedTab == TAB_ROLE && !menu.isRosterOnly();
        boolean worksitePage = selectedTab == TAB_WORKSITE && !menu.isRosterOnly();
        boolean companionPage = rolePage || worksitePage;
        TravelerRoster.Entry entry = selectedTab == TAB_ROSTER ? selectedRosterEntry() : null;
        boolean rosterPage = selectedTab == TAB_ROSTER && entry != null;
        boolean editable = companionPage ? withinEditRange(menu.getTraveler()) : rosterPage && canEditSelectedEntry(entry);
        curiosButton.visible = rolePage && menu.getCuriosLayout().available();
        curiosButton.active = editable;
        biographyButton.visible = rolePage && menu.getTraveler() != null;
        biographyButton.active = biographyButton.visible;
        curiosButton.selected = menu.isCuriosOpen();
        cosmeticButton.visible = rolePage;
        cosmeticButton.active = editable;
        cosmeticButton.selected = menu.isCosmeticOpen();
        curiosPreviousButton.visible = rolePage && menu.isCuriosOpen();
        curiosPreviousButton.active = editable && menu.getCuriosLayout().page() > 0;
        curiosNextButton.visible = rolePage && menu.isCuriosOpen();
        curiosNextButton.active = editable && menu.getCuriosLayout().page() + 1 < menu.getCuriosLayout().pages();
        curiosCosmeticButton.visible = rolePage && menu.isCuriosOpen() && menu.getCuriosLayout().hasCosmetics();
        curiosCosmeticButton.active = editable;
        lifeWorksiteButton.visible = selectedTab == TAB_SKILLS && menu.getProfession().isLifeProfession();
        TravelerEntity traveler = menu.getTraveler();
        lifeWorksiteButton.active = withinEditRange(traveler) && minecraft.player != null && traveler.canManage(minecraft.player);
        updateRanchButtons();
        updateKitchenButtons();
        updateBlacksmithButtons();
        updateAlchemyButtons();
        for (ParchmentButton button : futureButtons) {
            button.visible = companionPage || rosterPage;
        }
        for (int i = 0; i < tabButtons.size(); i++) {
            ParchmentButton button = tabButtons.get(i);
            button.selected = i == selectedTab;
            button.active = i == selectedTab || !menu.isRosterOnly() || i == TAB_ROSTER;
        }
        reviveRosterButton.visible = rosterPage && entry.status() == TravelerRoster.Status.DEAD;
        reviveRosterButton.active = reviveRosterButton.visible;
        if (reviveRosterButton.visible) {
            reviveRosterButton.explanation = revivalHint(entry);
        }
        // Roster actions work on both pages: the roster acts on the selected entry, the role page
        // acts on the companion this menu was opened for.
        boolean roleRecall = rolePage && traveler != null && traveler.isAlive();
        boolean deployable = rosterPage && entry.status() != TravelerRoster.Status.DEAD;
        deployButton.visible = deployable || roleRecall;
        deployButton.active = deployable ? canDeploySelectedEntry(entry) : roleRecall && editable;
        if (deployable) {
            deployButton.setMessage(text(entry.status() == TravelerRoster.Status.STORED
                    ? "roster.deploy" : "roster.recall"));
        } else if (roleRecall) {
            deployButton.setMessage(text("roster.recall"));
        }
        dismissButton.visible = rosterPage || roleRecall;
        dismissButton.active = deployable
                ? rosterPage && editable && entry.status() == TravelerRoster.Status.ALIVE
                : roleRecall && editable;
        dismissButton.explanation = text("roster.dismiss.hint");
        boolean mountDead = rolePage ? traveler != null && traveler.getMountState() == 3 : rosterPage && entry.mountDead();
        reviveMountButton.visible = (rolePage || rosterPage) && mountDead;
        reviveMountButton.active = reviveMountButton.visible && (rosterPage || editable);
        for (int i = 0; i < movementButtons.size(); i++) {
            ParchmentButton button = movementButtons.get(i);
            button.selected = rosterPage ? entry.mode().equalsIgnoreCase(new String[] {"hold", "patrol", "follow", "leisure", "work"}[i])
                    : companionPage && menu.getMovementMode() == new TravelerMovement.Mode[] {
                            TravelerMovement.Mode.HOLD, TravelerMovement.Mode.PATROL,
                            TravelerMovement.Mode.FOLLOW, TravelerMovement.Mode.LEISURE, TravelerMovement.Mode.WORK}[i];
            button.active = editable;
        }
        anchorButton.explanation = Component.empty().append(rosterPage ? rosterAnchorText(entry) : anchorText())
                .append("\n").append(text("anchor.hint"));
        boolean holdOrPatrol = rosterPage ? entry.mode().equalsIgnoreCase("hold") || entry.mode().equalsIgnoreCase("patrol")
                || entry.mode().equalsIgnoreCase("leisure")
                : companionPage && (menu.getMovementMode() == TravelerMovement.Mode.HOLD
                        || menu.getMovementMode() == TravelerMovement.Mode.PATROL
                        || menu.getMovementMode() == TravelerMovement.Mode.LEISURE);
        anchorButton.active = editable && holdOrPatrol;
        int patrolRadius = rosterPage ? entry.patrolRadius() : menu.getPatrolRadius();
        int followDistance = rosterPage ? entry.followDistance() : menu.getFollowDistance();
        patrolDownButton.active = editable && patrolRadius > 4;
        patrolUpButton.active = editable && patrolRadius < 64;
        followDownButton.active = editable && followDistance > 2;
        followUpButton.active = editable && followDistance < 16;
        updateToggleButton(pickupButton, "pickup", rosterPage ? entry.pickup() : companionPage && menu.isPickupEnabled(), editable);
        updateToggleButton(protectOwnerButton, "protect_owner", rosterPage ? entry.protect() : companionPage && menu.isProtectOwnerEnabled(), editable);
        updateToggleButton(seekHostilesButton, "seek_targets", rosterPage ? entry.seek() : companionPage && menu.isSeekHostilesEnabled(), editable);
        if (worksitePage) {
            configureWorksiteControls();
        } else {
            restoreCompanionControlBounds();
        }
    }

    private void restoreCompanionControlBounds() {
        for (int i = 0; i < movementButtons.size(); i++) {
            movementButtons.get(i).setBounds(leftPos + 376 + 29 * i, topPos + 118, 26, 13);
        }
        ParchmentButton[] toggles = {pickupButton, protectOwnerButton, seekHostilesButton};
        for (int i = 0; i < toggles.length; i++) {
            toggles[i].setBounds(leftPos + 376 + 49 * i, topPos + 199, 46, 12);
        }
        deployButton.setBounds(leftPos + 376, topPos + 214, 46, 12);
        dismissButton.setBounds(leftPos + 425, topPos + 214, 46, 12);
        reviveRosterButton.setBounds(leftPos + 474, topPos + 214, 46, 12);
    }

    protected void configureWorksiteControls() {
        for (ParchmentButton button : new ParchmentButton[] {anchorButton, patrolDownButton, patrolUpButton,
                followDownButton, followUpButton, reviveMountButton, reviveRosterButton, deployButton,
                dismissButton}) {
            button.visible = false;
            button.active = false;
        }
        for (int i = 0; i < movementButtons.size(); i++) {
            movementButtons.get(i).setBounds(leftPos + 376 + 29 * i, topPos + 249, 26, 14);
        }
        ParchmentButton[] toggles = {pickupButton, protectOwnerButton, seekHostilesButton};
        for (int i = 0; i < toggles.length; i++) {
            toggles[i].setBounds(leftPos + 376 + 49 * i, topPos + 267, 46, 14);
        }
    }

    private boolean kitchenSkillsPage() {
        return selectedTab == TAB_SKILLS && menu.getProfession() == Profession.CHEF && !menu.isRosterOnly();
    }

    private boolean kitchenDraft() {
        return kitchenState != null && !kitchenState.token().equals(TravelerWorksiteNetwork.NO_TOKEN);
    }

    @Nullable
    private TravelerWorksites.View boundKitchen() {
        return kitchenState == null || kitchenState.bound() == null ? null : kitchenState.sites().stream()
                .filter(site -> site.id().equals(kitchenState.bound()) && site.profession().equals(Profession.CHEF.id()))
                .findFirst().orElse(null);
    }

    private TravelerWorksiteSettings kitchenSettings() {
        if (kitchenDraft()) return kitchenState.settings();
        var site = boundKitchen();
        return site == null ? TravelerWorksiteSettings.defaults() : site.settings();
    }

    private boolean canEditKitchen() {
        TravelerEntity traveler = menu.getTraveler();
        return kitchenSkillsPage() && withinEditRange(traveler) && minecraft.player != null
                && traveler.canManage(minecraft.player);
    }

    private boolean kitchenPointsReady() {
        return kitchenDraft() && kitchenState.storage() != null && kitchenState.workplace() != null;
    }

    private void refreshKitchenSettings() {
        if (!canEditKitchen()) return;
        kitchenRefreshTicks = 40;
        refreshCookingChoices();
        TravelerWorksiteNetwork.request(menu.containerId, TravelerWorksiteNetwork.REFRESH, null,
                TravelerWorksiteNetwork.NO_TOKEN, Profession.CHEF.id(), List.of());
    }

    private ParchmentButton kitchenButton(int x, int y, int width, String name, int action, int index) {
        return addRenderableWidget(new ParchmentButton(leftPos + x, topPos + y, width, 13,
                text("worksite." + name), ignored -> requestKitchenAction(action, index), false,
                text("chef." + name + ".hint")));
    }

    private void requestKitchenAction(int action, int index) {
        if (!canEditKitchen() || kitchenState == null) return;
        var site = boundKitchen();
        if (action == TravelerWorksiteNetwork.EDIT ? kitchenDraft() || site == null : !kitchenDraft()) return;
        TravelerWorksiteNetwork.requestSetting(menu.containerId, action,
                kitchenDraft() ? kitchenState.draftSite() : site.id(), kitchenState.token(),
                Profession.CHEF.id(), List.of(), index);
    }

    private void refreshCookingChoices() {
        var traveler = menu.getTraveler();
        if (!showingMeals || traveler == null) return;
        cookingChoices = TravelerWorksiteSettings.cookingChoices(traveler);
        String query = mealQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            mealResults = cookingChoices;
        } else {
            List<ResourceLocation> filtered = new ArrayList<>();
            for (ResourceLocation id : cookingChoices) {
                Component name = BuiltInRegistries.ITEM.containsKey(id)
                        ? BuiltInRegistries.ITEM.get(id).getDescription() : Component.literal(id.toString());
                if (TravelerPinyin.matches(name.getString(), query)
                        || id.toString().toLowerCase(Locale.ROOT).contains(query)) {
                    filtered.add(id);
                }
            }
            mealResults = filtered;
        }
        mealPage = Mth.clamp(mealPage, 0, mealPages() - 1);
    }

    private int mealPages() {
        return Math.max(1, Math.ceilDiv(mealResults.size(), mealChoices.length));
    }

    private void changeMealPage(int step) {
        mealPage = Mth.clamp(mealPage + step, 0, mealPages() - 1);
        updateKitchenButtons();
    }

    private void clickMeal(int row, boolean fromSelection) {
        if (!showingMeals || !canEditKitchen() || !kitchenPointsReady()) return;
        var selected = kitchenState.settings().cookedMeals();
        var entries = fromSelection ? selected : mealResults;
        int index = fromSelection ? row : mealPage * mealChoices.length + row;
        if (index >= entries.size()) return;
        var id = entries.get(index);
        TravelerWorksiteNetwork.requestCookedMeal(menu.containerId, kitchenState.draftSite(), kitchenState.token(),
                id, !selected.contains(id));
    }

    private Component cookingListTitle(TravelerWorksiteSettings settings) {
        return Component.translatable("gui.traveler.chef.meals", settings.cookedMeals().size(),
                TravelerWorksiteSettings.MAX_COOKED_MEALS);
    }

    private void updateMealButtons(boolean show, boolean editable, TravelerWorksiteSettings settings) {
        kitchenMealsButton.visible = show;
        kitchenMealsButton.active = show && kitchenState != null;
        kitchenMealsButton.setMessage(showingMeals ? text("chef.meals.back") : cookingListTitle(settings));
        boolean visible = show && showingMeals;
        if (!visible && mealSearch != null) mealSearch.setFocused(false);
        kitchenPreviousButton.visible = kitchenNextButton.visible = visible;
        kitchenPreviousButton.active = visible && mealPage > 0;
        kitchenNextButton.active = visible && mealPage + 1 < mealPages();
        for (int i = 0; i < mealChoices.length; i++) {
            int index = mealPage * mealChoices.length + i;
            var button = mealChoices[i];
            button.visible = visible && index < mealResults.size();
            if (button.visible) updateMealRow(button, mealResults.get(index), settings.cookedMeals(), false, editable);
        }
        for (int i = 0; i < selectedMeals.length; i++) {
            var button = selectedMeals[i];
            button.visible = visible && i < settings.cookedMeals().size();
            if (button.visible) updateMealRow(button, settings.cookedMeals().get(i), settings.cookedMeals(), true, editable);
        }
    }

    private void updateMealRow(ParchmentButton button, ResourceLocation id, List<ResourceLocation> selected,
            boolean fromSelection, boolean editable) {
        boolean chosen = selected.contains(id);
        boolean unavailable = fromSelection && !cookingChoices.contains(id);
        boolean full = !chosen && selected.size() >= TravelerWorksiteSettings.MAX_COOKED_MEALS;
        button.active = editable && !full;
        button.stateful = button.selected = chosen && !fromSelection;
        Component name = BuiltInRegistries.ITEM.containsKey(id)
                ? BuiltInRegistries.ITEM.get(id).getDescription() : Component.literal(id.toString());
        String mark = fromSelection ? (unavailable ? "! " : editable ? "- " : "") : chosen ? "[x] " : "[ ] ";
        button.setMessage(Component.literal(mark).append(name));
        Component hint;
        if (unavailable) hint = Component.translatable("message.traveler.worksite.cooked_meal_invalid");
        else if (!canEditKitchen()) hint = text("behavior.too_far");
        else if (!editable) hint = text(boundKitchen() == null ? "chef.unbound" : "chef.meals.edit");
        else if (full) hint = Component.translatable("message.traveler.worksite.cooked_meal_limit");
        else hint = text(chosen ? "chef.meals.remove" : "chef.meals.add");
        button.explanation = Component.empty().append(name).append("\n").append(id.toString()).append("\n").append(hint);
    }

    private void updateKitchenButtons() {
        if (kitchenEditButton == null) return;
        boolean show = kitchenSkillsPage();
        boolean edit = canEditKitchen();
        boolean draft = kitchenDraft();
        boolean configure = show && !showingMeals && kitchenPointsReady();
        var settings = kitchenSettings();
        updateMealButtons(show, edit && kitchenPointsReady(), settings);
        var site = boundKitchen();
        kitchenEditButton.visible = show && !draft && site != null;
        kitchenEditButton.active = edit && site != null && minecraft.level != null
                && site.dimension().equals(minecraft.level.dimension().location());
        kitchenCancelButton.visible = show && draft;
        kitchenCancelButton.active = edit && draft;
        kitchenAddInputButton.visible = kitchenAddEquipmentButton.visible = configure;
        // Chef storage container and meal box are merged; no separate meal box selection.
        kitchenSelectOutputButton.visible = kitchenClearOutputButton.visible = false;
        kitchenSelectOutputButton.active = kitchenClearOutputButton.active = false;
        kitchenAddInputButton.active = edit && configure && settings.inputs().size() < TravelerWorksiteSettings.MAX_INPUTS;
        kitchenAddEquipmentButton.active = edit && configure && settings.processors().size() < TravelerWorksiteSettings.MAX_PROCESSORS;
        for (int i = 0; i < kitchenInputRemove.length; i++) {
            kitchenInputRemove[i].visible = configure && i < settings.inputs().size();
            kitchenInputRemove[i].active = edit && configure;
        }
        for (int i = 0; i < kitchenEquipmentRemove.length; i++) {
            kitchenEquipmentRemove[i].visible = configure && i < settings.processors().size();
            kitchenEquipmentRemove[i].active = edit && configure;
        }
        if (show) updateLifeWorksiteButton(kitchenState, draft);
    }

    private void handleLifeWorksiteButton() {
        if (kitchenSkillsPage() && kitchenDraft() && canSaveLifeDraft(kitchenState)) {
            saveLifeDraft(kitchenState, Profession.CHEF);
            return;
        }
        if (blacksmithSkillsPage() && blacksmithDraft() && canSaveLifeDraft(smithState)) {
            saveLifeDraft(smithState, Profession.BLACKSMITH);
            return;
        }
        if (alchemistSkillsPage() && alchemyDraft() && canSaveLifeDraft(alchemyState)) {
            saveLifeDraft(alchemyState, Profession.ALCHEMIST);
            return;
        }
        selectTab(TAB_WORKSITE);
    }

    private void saveLifeDraft(@Nullable TravelerWorksiteNetwork.State state, Profession profession) {
        if (state == null) return;
        TravelerWorksiteNetwork.requestSetting(menu.containerId, TravelerWorksiteNetwork.SAVE,
                state.draftSite(), state.token(), profession.id(), state.draftChunks(), -1);
    }

    private boolean canSaveLifeDraft(@Nullable TravelerWorksiteNetwork.State state) {
        if (state == null || state.draftSite() == null || state.storage() == null || state.workplace() == null) return false;
        List<Long> chunks = state.draftChunks();
        if (chunks.isEmpty()) return false;
        java.util.Set<Long> selected = new java.util.HashSet<>(chunks);
        if (!selected.contains(screenChunkAt(state.storage())) || !selected.contains(screenChunkAt(state.workplace()))) return false;
        TravelerWorksiteSettings settings = state.settings();
        for (BlockPos pos : settings.inputs()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.processors()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.smelters()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.alchemy().plots()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.alchemy().stands()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.alchemy().waters()) if (!selected.contains(screenChunkAt(pos))) return false;
        for (BlockPos pos : settings.alchemy().tables()) if (!selected.contains(screenChunkAt(pos))) return false;
        return settings.mealOutput() == null || selected.contains(screenChunkAt(settings.mealOutput()));
    }

    private static long screenChunkAt(BlockPos pos) {
        return net.minecraft.world.level.ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private void updateLifeWorksiteButton(@Nullable TravelerWorksiteNetwork.State state, boolean draft) {
        lifeWorksiteButton.setBounds(leftPos + 376, topPos + 258, 144, 18);
        if (!draft) {
            lifeWorksiteButton.setMessage(text("profession.life.open_worksite"));
            lifeWorksiteButton.explanation = text("profession.life.open_worksite.hint");
        } else if (canSaveLifeDraft(state)) {
            lifeWorksiteButton.setMessage(text("worksite.save_direct"));
            lifeWorksiteButton.explanation = text("worksite.save_direct.hint");
        } else {
            lifeWorksiteButton.setMessage(text("worksite.goto_save"));
            lifeWorksiteButton.explanation = text("worksite.goto_save.hint");
        }
    }

    private boolean blacksmithSkillsPage() {
        return selectedTab == TAB_SKILLS && menu.getProfession() == Profession.BLACKSMITH && !menu.isRosterOnly();
    }

    private boolean blacksmithDraft() {
        return smithState != null && !smithState.token().equals(TravelerWorksiteNetwork.NO_TOKEN);
    }

    @Nullable
    private TravelerWorksites.View boundBlacksmith() {
        return smithState == null || smithState.bound() == null ? null : smithState.sites().stream()
                .filter(site -> site.id().equals(smithState.bound()) && site.profession().equals(Profession.BLACKSMITH.id()))
                .findFirst().orElse(null);
    }

    private TravelerWorksiteSettings blacksmithSettings() {
        if (blacksmithDraft()) return smithState.settings();
        var site = boundBlacksmith();
        return site == null ? TravelerWorksiteSettings.defaults() : site.settings();
    }

    private boolean canEditBlacksmith() {
        TravelerEntity traveler = menu.getTraveler();
        return blacksmithSkillsPage() && withinEditRange(traveler) && minecraft.player != null
                && traveler.canManage(minecraft.player);
    }

    private void refreshBlacksmithSettings() {
        if (!canEditBlacksmith()) return;
        smithRefreshTicks = 40;
        if (showingSmeltList) refreshSmeltChoices();
        TravelerWorksiteNetwork.request(menu.containerId, TravelerWorksiteNetwork.REFRESH, null,
                TravelerWorksiteNetwork.NO_TOKEN, Profession.BLACKSMITH.id(), List.of());
    }

    private ParchmentButton smithButton(int x, int y, int width, String label, int action, int index, String hint, int height) {
        return addRenderableWidget(new ParchmentButton(leftPos + x, topPos + y, width, height,
                text(label), ignored -> requestBlacksmithAction(action, index), false, text(hint)));
    }

    private void requestBlacksmithAction(int action, int index) {
        if (!canEditBlacksmith() || smithState == null) return;
        var site = boundBlacksmith();
        if (action == TravelerWorksiteNetwork.EDIT ? blacksmithDraft() || site == null : !blacksmithDraft()) return;
        TravelerWorksiteNetwork.requestSetting(menu.containerId, action,
                blacksmithDraft() ? smithState.draftSite() : site.id(), smithState.token(),
                Profession.BLACKSMITH.id(), List.of(), index);
    }

    private boolean smithPointsReady() {
        return blacksmithDraft() && smithState != null && smithState.storage() != null && smithState.workplace() != null;
    }

    private void refreshSmeltChoices() {
        var traveler = menu.getTraveler();
        if (!showingSmeltList || traveler == null) return;
        smeltChoiceList = TravelerWorksiteSettings.smeltingChoices(traveler);
        String query = smeltQuery.trim().toLowerCase(Locale.ROOT);
        if (query.isEmpty()) {
            smeltResults = smeltChoiceList;
        } else {
            List<ResourceLocation> filtered = new ArrayList<>();
            for (ResourceLocation id : smeltChoiceList) {
                Component name = BuiltInRegistries.ITEM.containsKey(id)
                        ? BuiltInRegistries.ITEM.get(id).getDescription() : Component.literal(id.toString());
                if (TravelerPinyin.matches(name.getString(), query)
                        || id.toString().toLowerCase(Locale.ROOT).contains(query)) {
                    filtered.add(id);
                }
            }
            smeltResults = filtered;
        }
        smeltPage = Mth.clamp(smeltPage, 0, smeltPages() - 1);
    }

    private int smeltPages() {
        return Math.max(1, Math.ceilDiv(smeltResults.size(), smeltChoices.length));
    }

    private void changeSmeltPage(int step) {
        smeltPage = Mth.clamp(smeltPage + step, 0, smeltPages() - 1);
        updateBlacksmithButtons();
    }

    private void clickSmelt(int row, boolean fromSelection) {
        if (!showingSmeltList || !canEditBlacksmith() || !smithPointsReady()) return;
        var selected = smithState.settings().smeltItems();
        var entries = fromSelection ? selected : smeltResults;
        int index = fromSelection ? row : smeltPage * smeltChoices.length + row;
        if (index >= entries.size()) return;
        var id = entries.get(index);
        TravelerWorksiteNetwork.requestSmeltItem(menu.containerId, smithState.draftSite(), smithState.token(),
                id, !selected.contains(id));
    }

    private void updateSmeltButtons(boolean visible, boolean editable, TravelerWorksiteSettings settings) {
        if (smeltSearch != null && !visible) smeltSearch.setFocused(false);
        if (smithSmeltPreviousButton == null) return;
        smithSmeltPreviousButton.visible = smithSmeltNextButton.visible = visible;
        smithSmeltPreviousButton.active = visible && editable && smeltPage > 0;
        smithSmeltNextButton.active = visible && editable && smeltPage + 1 < smeltPages();
        for (int i = 0; i < smeltChoices.length; i++) {
            int index = smeltPage * smeltChoices.length + i;
            var button = smeltChoices[i];
            button.visible = visible && index < smeltResults.size();
            if (button.visible) updateSmeltRow(button, smeltResults.get(index), settings.smeltItems(), false, editable);
        }
        for (int i = 0; i < selectedSmelts.length; i++) {
            var button = selectedSmelts[i];
            button.visible = visible && i < settings.smeltItems().size();
            if (button.visible) updateSmeltRow(button, settings.smeltItems().get(i), settings.smeltItems(), true, editable);
        }
    }

    private void updateSmeltRow(ParchmentButton button, ResourceLocation id, List<ResourceLocation> selected,
            boolean fromSelection, boolean editable) {
        boolean chosen = selected.contains(id);
        boolean unavailable = fromSelection && !smeltChoiceList.isEmpty() && !smeltChoiceList.contains(id);
        boolean full = !chosen && selected.size() >= TravelerWorksiteSettings.MAX_SMELT_ITEMS;
        button.active = editable && !full;
        button.stateful = button.selected = chosen && !fromSelection;
        Component name = BuiltInRegistries.ITEM.containsKey(id)
                ? BuiltInRegistries.ITEM.get(id).getDescription() : Component.literal(id.toString());
        String mark = fromSelection ? (unavailable ? "! " : editable ? "- " : "") : chosen ? "[x] " : "[ ] ";
        button.setMessage(Component.literal(mark).append(name));
        Component hint;
        if (unavailable) hint = Component.translatable("message.traveler.worksite.smelt_item_invalid");
        else if (!canEditBlacksmith()) hint = text("behavior.too_far");
        else if (!editable) hint = text("smith.smelt.edit");
        else if (full) hint = Component.translatable("message.traveler.worksite.smelt_item_limit");
        else hint = text(chosen ? "smith.smelt.remove" : "smith.smelt.add");
        button.explanation = Component.empty().append(name).append("\n").append(id.toString()).append("\n").append(hint);
    }

    private void updateBlacksmithButtons() {
        if (smithEditButton == null) return;
        boolean show = blacksmithSkillsPage();
        boolean edit = canEditBlacksmith();
        boolean draft = blacksmithDraft();
        var settings = blacksmithSettings();
        var site = boundBlacksmith();
        boolean configure = show && draft;
        boolean listView = show && showingSmeltList;
        boolean smelterView = show && showingSmelters && !listView;
        boolean normalView = show && !listView && !smelterView;
        smithEditButton.visible = show && !draft && site != null;
        smithEditButton.active = edit && site != null && minecraft.level != null
                && site.dimension().equals(minecraft.level.dimension().location());
        smithCancelButton.visible = show && draft;
        smithCancelButton.active = edit && draft;
        smithAddAnvilButton.visible = smithAddInputButton.visible = normalView && configure;
        smithAddAnvilButton.active = edit && configure && settings.processors().size() < TravelerWorksiteSettings.MAX_PROCESSORS;
        smithAddInputButton.active = edit && configure && settings.inputs().size() < TravelerWorksiteSettings.MAX_INPUTS;
        for (int i = 0; i < smithAnvilRemove.length; i++) {
            smithAnvilRemove[i].visible = normalView && configure && i < settings.processors().size();
            smithAnvilRemove[i].active = edit && configure;
        }
        for (int i = 0; i < smithInputRemove.length; i++) {
            smithInputRemove[i].visible = normalView && configure && i < settings.inputs().size();
            smithInputRemove[i].active = edit && configure;
        }
        smithAddSmelterButton.visible = smelterView && configure;
        smithAddSmelterButton.active = edit && configure && settings.smelters().size() < TravelerWorksiteSettings.MAX_SMELTERS;
        for (int i = 0; i < smithSmelterRemove.length; i++) {
            smithSmelterRemove[i].visible = smelterView && configure && i < settings.smelters().size();
            smithSmelterRemove[i].active = edit && configure;
        }
        smithThresholdDownButton.visible = smithThresholdUpButton.visible = show && !listView;
        smithThresholdDownButton.active = edit && draft
                && settings.repairThreshold() > TravelerWorksiteSettings.MIN_REPAIR_THRESHOLD;
        smithThresholdUpButton.active = edit && draft
                && settings.repairThreshold() < TravelerWorksiteSettings.MAX_REPAIR_THRESHOLD;
        smithDevicesButton.visible = smithSmeltListButton.visible = show;
        smithDevicesButton.active = smithSmeltListButton.active = show;
        smithDevicesButton.setMessage(text(showingSmelters ? "smith.back_devices" : "smith.smelters_button"));
        smithSmeltListButton.setMessage(showingSmeltList ? text("smith.smelt.back")
                : Component.translatable("gui.traveler.smith.smelt_list_button", settings.smeltItems().size(),
                        TravelerWorksiteSettings.MAX_SMELT_ITEMS));
        updateSmeltButtons(listView, edit && draft && smithPointsReady(), settings);
        if (show) updateLifeWorksiteButton(smithState, draft);
    }

    private boolean alchemistSkillsPage() {
        return selectedTab == TAB_SKILLS && menu.getProfession() == Profession.ALCHEMIST && !menu.isRosterOnly();
    }

    private boolean alchemyDraft() {
        return alchemyState != null && !alchemyState.token().equals(TravelerWorksiteNetwork.NO_TOKEN);
    }

    @Nullable
    private TravelerWorksites.View boundAlchemy() {
        return alchemyState == null || alchemyState.bound() == null ? null : alchemyState.sites().stream()
                .filter(site -> site.id().equals(alchemyState.bound()) && site.profession().equals(Profession.ALCHEMIST.id()))
                .findFirst().orElse(null);
    }

    private TravelerWorksiteSettings alchemySettings() {
        if (alchemyDraft()) return alchemyState.settings();
        var site = boundAlchemy();
        return site == null ? TravelerWorksiteSettings.defaults() : site.settings();
    }

    private boolean canEditAlchemist() {
        TravelerEntity traveler = menu.getTraveler();
        return alchemistSkillsPage() && withinEditRange(traveler) && minecraft.player != null
                && traveler.canManage(minecraft.player);
    }

    private boolean alchemyPointsReady() {
        return alchemyDraft() && alchemyState != null && alchemyState.storage() != null && alchemyState.workplace() != null;
    }

    private void refreshAlchemySettings() {
        if (!canEditAlchemist()) return;
        alchemyRefreshTicks = 40;
        TravelerWorksiteNetwork.request(menu.containerId, TravelerWorksiteNetwork.REFRESH, null,
                TravelerWorksiteNetwork.NO_TOKEN, Profession.ALCHEMIST.id(), List.of());
    }

    private ParchmentButton alchemyButton(int x, int y, int width, String label, int action, int index, String hint) {
        int height = y == 234 || y == 236 || y == 250 ? 12 : 13;
        return addRenderableWidget(new ParchmentButton(leftPos + x, topPos + y, width, height,
                text(label), ignored -> requestAlchemyAction(action, index), false, text(hint)));
    }

    private ParchmentButton alchemyViewButton(int x, int y, int view, String label, String hint) {
        ParchmentButton button = addRenderableWidget(new ParchmentButton(leftPos + x, topPos + y, 96, 12,
                text(label), ignored -> {
                    if (view != 3 || alchemyView != 3) showingAlchemySearch = false;
                    alchemyView = view;
                    rememberedAlchemyView = view;
                    if (view == 3) refreshAlchemyOrderChoices();
                    updateAlchemyButtons();
                }, false, text(hint)));
        button.stateful = true;
        return button;
    }

    private record AlchemyOrderChoice(TravelerWorksiteSettings.PotionForm form, ResourceLocation potion,
            String name, ItemStack icon) { }

    /** 区分同名的普通/延长/强化药水，避免订单搜索与清单里看不出具体是哪一个。 */
    private static String alchemyPotionLabel(ItemStack icon, ResourceLocation potion) {
        String name = icon.getHoverName().getString();
        String path = potion.getPath();
        String tag = path.startsWith("long_") ? "延长" : path.startsWith("strong_") ? "强化" : "";
        if (tag.isEmpty() || name.contains(tag)) return name;
        if ("强化".equals(tag) && (name.contains("II") || name.contains("III"))) return name;
        return name + "·" + tag;
    }

    private void refreshAlchemyOrderChoices() {
        if (alchemyOrderAllChoices == null) {
            List<AlchemyOrderChoice> all = new ArrayList<>();
            for (var form : TravelerWorksiteSettings.PotionForm.values()) {
                for (ResourceLocation id : BuiltInRegistries.POTION.keySet()) {
                    if ("empty".equals(id.getPath())) continue;
                    var holder = BuiltInRegistries.POTION.getHolder(ResourceKey.create(Registries.POTION, id));
                    if (holder.isEmpty()) continue;
                    ItemStack icon = PotionContents.createItemStack(form.item, holder.get());
                    all.add(new AlchemyOrderChoice(form, id, alchemyPotionLabel(icon, id), icon));
                }
            }
            all.sort((a, b) -> {
                int byName = a.name().compareToIgnoreCase(b.name());
                return byName != 0 ? byName : a.potion().toString().compareTo(b.potion().toString());
            });
            alchemyOrderAllChoices = List.copyOf(all);
        }
        String query = alchemyOrderQuery.trim().toLowerCase(Locale.ROOT);
        List<AlchemyOrderChoice> filtered = new ArrayList<>();
        for (AlchemyOrderChoice choice : alchemyOrderAllChoices) {
            if (choice.form() != alchemyOrderTargetForm) continue;
            if (query.isEmpty()
                    || TravelerPinyin.matches(choice.name(), query)
                    || choice.potion().toString().toLowerCase(Locale.ROOT).contains(query)) {
                filtered.add(choice);
            }
        }
        alchemyOrderResults = filtered;
        alchemyOrderPage = Mth.clamp(alchemyOrderPage, 0, alchemyOrderPages() - 1);
    }

    private int alchemyOrderPages() {
        return Math.max(1, Math.ceilDiv(alchemyOrderResults.size(), alchemyOrderChoices.length));
    }

    private void changeAlchemyOrderPage(int step) {
        alchemyOrderPage = Mth.clamp(alchemyOrderPage + step, 0, alchemyOrderPages() - 1);
        updateAlchemyButtons();
    }

    private void clickAlchemyOrderChoice(int row) {
        if (!showingAlchemySearch || !canEditAlchemist() || alchemyState == null || !alchemyDraft()) return;
        int index = alchemyOrderPage * alchemyOrderChoices.length + row;
        if (index < 0 || index >= alchemyOrderResults.size()) return;
        AlchemyOrderChoice choice = alchemyOrderResults.get(index);
        TravelerWorksiteNetwork.requestAlchemyOrderPotion(menu.containerId, alchemyState.draftSite(),
                alchemyState.token(), choice.form(), choice.potion());
    }

    private void requestAlchemyAction(int action, int index) {
        if (!canEditAlchemist() || alchemyState == null) return;
        var site = boundAlchemy();
        if (action == TravelerWorksiteNetwork.EDIT ? alchemyDraft() || site == null : !alchemyDraft()) return;
        TravelerWorksiteNetwork.requestSetting(menu.containerId, action,
                alchemyDraft() ? alchemyState.draftSite() : site.id(), alchemyState.token(),
                Profession.ALCHEMIST.id(), List.of(), index);
    }

    private void requestAlchemyPotionTarget(int series, int action) {
        if (alchemyState == null) return;
        var rules = alchemyState.settings().alchemy().potions();
        ResourceLocation potion = TravelerProgression.ALCHEMY_POTION_SERIES.get(series);
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).potion().equals(potion)) {
                requestAlchemyAction(action, i);
                return;
            }
        }
    }

    private void updateAlchemyButtons() {
        if (alchemyEditButton == null) return;
        boolean show = alchemistSkillsPage();
        boolean edit = canEditAlchemist();
        boolean draft = alchemyDraft();
        var settings = alchemySettings();
        var alchemy = settings.alchemy();
        var site = boundAlchemy();
        boolean configure = show && draft;
        boolean brewView = show && alchemyView == 0;
        boolean devicesView = show && alchemyView == 1;
        boolean ordersView = show && alchemyView == 3;
        boolean searchView = ordersView && showingAlchemySearch;
        alchemyEditButton.visible = show && !draft && site != null;
        alchemyEditButton.active = edit && site != null && minecraft.level != null
                && site.dimension().equals(minecraft.level.dimension().location());
        alchemyCancelButton.visible = show && draft;
        alchemyCancelButton.active = edit && draft;
        alchemyBrewViewButton.visible = alchemyDevicesViewButton.visible = alchemyPassiveViewButton.visible
                = alchemyOrdersViewButton.visible = show;
        alchemyBrewViewButton.active = alchemyDevicesViewButton.active = alchemyPassiveViewButton.active
                = alchemyOrdersViewButton.active = show;
        alchemyBrewViewButton.selected = alchemyView == 0;
        alchemyDevicesViewButton.selected = alchemyView == 1;
        alchemyPassiveViewButton.selected = alchemyView == 2;
        alchemyOrdersViewButton.selected = alchemyView == 3;
        alchemyAddOrderButton.visible = ordersView && !showingAlchemySearch && configure;
        alchemyAddOrderButton.active = edit && configure && ordersView && !showingAlchemySearch
                && alchemy.orders().size() < TravelerWorksiteSettings.MAX_ORDERS;
        alchemyAddOrderButton.explanation = Component.empty().append(text("alchemy.search_open")).append("\n")
                .append(text(!draft ? "alchemy.toggle.edit"
                        : alchemy.orders().size() >= TravelerWorksiteSettings.MAX_ORDERS
                                ? "alchemy.order_limit_hint" : "alchemy.search_open.hint"));
        boolean orderRowMode = ordersView && !showingAlchemySearch;
        for (int i = 0; i < alchemyOrderRemove.length; i++) {
            boolean shown = orderRowMode && i < alchemy.orders().size();
            var order = shown ? alchemy.orders().get(i) : null;
            alchemyOrderRemove[i].visible = alchemyOrderDown[i].visible = alchemyOrderUp[i].visible = shown;
            alchemyOrderRemove[i].active = edit && configure && shown;
            alchemyOrderDown[i].active = alchemyOrderDown[i].visible && edit && configure
                    && order.target() > TravelerWorksiteSettings.MIN_POTION_TARGET;
            alchemyOrderUp[i].active = alchemyOrderUp[i].visible && edit && configure
                    && order.target() < TravelerWorksiteSettings.MAX_POTION_TARGET;
        }
        if (!searchView && alchemyOrderSearch != null) alchemyOrderSearch.setFocused(false);
        alchemyOrderBackButton.visible = alchemyOrderPrevButton.visible = alchemyOrderNextButton.visible = searchView;
        alchemyOrderBackButton.active = searchView;
        alchemyOrderPrevButton.active = searchView && alchemyOrderPage > 0;
        alchemyOrderNextButton.active = searchView && alchemyOrderPage + 1 < alchemyOrderPages();
        if (searchView && alchemyOrderResults.isEmpty() && alchemyOrderQuery.isEmpty() && alchemyOrderAllChoices == null) {
            refreshAlchemyOrderChoices();
        }
        var forms = TravelerWorksiteSettings.PotionForm.values();
        for (int i = 0; i < alchemyOrderFormButtons.length; i++) {
            var button = alchemyOrderFormButtons[i];
            boolean validForm = i < forms.length;
            button.visible = searchView && validForm;
            button.stateful = true;
            button.selected = validForm && forms[i] == alchemyOrderTargetForm;
            if (validForm) {
                var form = forms[i];
                button.setMessage(text("alchemy.form." + form.id));
                button.active = searchView && edit && draft;
                button.explanation = Component.empty().append(text("alchemy.form." + form.id)).append("\n")
                        .append(text("alchemy.form." + form.id + ".hint"));
            }
        }
        for (int i = 0; i < alchemyOrderChoices.length; i++) {
            var button = alchemyOrderChoices[i];
            int index = alchemyOrderPage * alchemyOrderChoices.length + i;
            boolean visible = searchView && index < alchemyOrderResults.size();
            button.visible = visible;
            if (!visible) continue;
            AlchemyOrderChoice choice = alchemyOrderResults.get(index);
            boolean exists = alchemy.orderIndex(choice.form(), choice.potion()) >= 0;
            boolean full = !exists && alchemy.orders().size() >= TravelerWorksiteSettings.MAX_ORDERS;
            button.stateful = button.selected = exists;
            button.setMessage(Component.literal((exists ? "[✓] " : "[+] ") + choice.name()));
            button.active = edit && configure && !exists && !full;
            Component hint = exists ? text("alchemy.search.exists")
                    : full ? text("alchemy.search.full")
                    : !draft ? text(site == null ? "alchemy.unbound" : "alchemy.toggle.edit") : !edit ? text("behavior.too_far") : text("alchemy.search.add_hint");
            button.explanation = Component.empty().append(choice.icon().getHoverName())
                    .append("\n").append(choice.potion().toString()).append("\n").append(hint);
        }
        alchemyAddStandButton.visible = alchemyAddWaterButton.visible = brewView && configure;
        alchemyAddStandButton.active = edit && configure && alchemy.stands().size() < TravelerWorksiteSettings.MAX_STANDS;
        alchemyAddWaterButton.active = edit && configure && alchemy.waters().size() < TravelerWorksiteSettings.MAX_WATERS;
        for (int i = 0; i < alchemyStandRemove.length; i++) {
            alchemyStandRemove[i].visible = brewView && configure && i < alchemy.stands().size();
            alchemyStandRemove[i].active = edit && configure;
        }
        for (int i = 0; i < alchemyWaterRemove.length; i++) {
            alchemyWaterRemove[i].visible = brewView && configure && i < alchemy.waters().size();
            alchemyWaterRemove[i].active = edit && configure;
        }
        alchemyAddPlotButton.visible = alchemyAddTableButton.visible = alchemyAddMaterialButton.visible = devicesView && configure;
        alchemyAddPlotButton.active = edit && configure && alchemy.plots().size() < TravelerWorksiteSettings.MAX_PLOTS;
        alchemyAddTableButton.active = edit && configure && alchemy.tables().size() < TravelerWorksiteSettings.MAX_TABLES;
        alchemyAddMaterialButton.active = edit && configure
                && settings.inputs().size() < TravelerWorksiteSettings.MAX_ALCHEMY_MATERIALS;
        for (int i = 0; i < alchemyPlotRemove.length; i++) {
            alchemyPlotRemove[i].visible = devicesView && configure && i < alchemy.plots().size();
            alchemyPlotRemove[i].active = edit && configure;
        }
        for (int i = 0; i < alchemyTableRemove.length; i++) {
            alchemyTableRemove[i].visible = devicesView && configure && i < alchemy.tables().size();
            alchemyTableRemove[i].active = edit && configure;
        }
        for (int i = 0; i < alchemyMaterialRemove.length; i++) {
            alchemyMaterialRemove[i].visible = devicesView && configure && i < settings.inputs().size();
            alchemyMaterialRemove[i].active = edit && configure;
        }
        int level = menu.getProfessionLevel();
        for (int i = 0; i < alchemyPotionToggle.length; i++) {
            ResourceLocation series = TravelerProgression.ALCHEMY_POTION_SERIES.get(i);
            var rule = alchemy.rule(series);
            int required = TravelerProgression.alchemyPotionUnlockLevel(series);
            boolean unlocked = level >= required;
            var toggle = alchemyPotionToggle[i];
            toggle.visible = show && !searchView;
            toggle.stateful = true;
            toggle.selected = rule != null;
            toggle.setMessage(Component.literal((rule != null ? "[x] " : "[ ] ")
                    + text("alchemy.potion." + series.getPath()).getString()));
            boolean canAdd = rule != null || unlocked && alchemy.potions().size() < TravelerWorksiteSettings.MAX_POTIONS;
            toggle.active = edit && draft && canAdd;
            Component potionName = TravelerWorksiteSettings.splashPotionStack(series).getHoverName();
            Component state = rule != null
                    ? Component.translatable("gui.traveler.alchemy.toggle_registered", rule.target())
                    : unlocked ? text("alchemy.toggle.add")
                    : Component.translatable("gui.traveler.alchemy.toggle_locked", required);
            Component hint = !canEditAlchemist() ? text("behavior.too_far")
                    : !draft ? text(site == null ? "alchemy.unbound" : "alchemy.toggle.edit")
                    : rule != null ? text("alchemy.toggle.remove")
                    : !unlocked ? Component.translatable("gui.traveler.alchemy.toggle_locked", required)
                    : alchemy.potions().size() >= TravelerWorksiteSettings.MAX_POTIONS
                            ? Component.translatable("gui.traveler.alchemy.toggle_limit", TravelerWorksiteSettings.MAX_POTIONS)
                            : text("alchemy.toggle.add");
            toggle.explanation = Component.empty().append(potionName).append("\n").append(state)
                    .append("\n").append(hint);
            var down = alchemyPotionDown[i];
            var up = alchemyPotionUp[i];
            down.visible = up.visible = show && !searchView && rule != null;
            down.active = edit && draft && rule != null
                    && rule.target() > TravelerWorksiteSettings.MIN_POTION_TARGET;
            up.active = edit && draft && rule != null
                    && rule.target() < TravelerWorksiteSettings.MAX_POTION_TARGET;
        }
        if (show) updateLifeWorksiteButton(alchemyState, draft);
    }

    private void renderAlchemySkillsPage(GuiGraphics graphics) {
        var settings = alchemySettings();
        var site = boundAlchemy();
        drawFitted(graphics, text(alchemyView == 3
                ? showingAlchemySearch ? "alchemy.search_title" : "alchemy.orders_title"
                : alchemyView == 2 ? "alchemy.passives_title"
                : alchemyView == 1 ? "alchemy.devices_title" : "alchemy.title"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        if (alchemyView == 2) {
            renderAlchemyPassives(graphics);
        } else if (alchemyView == 3 && showingAlchemySearch) {
            renderAlchemyOrderSearch(graphics);
        } else if (alchemyView == 3) {
            renderAlchemyOrders(graphics, settings);
        } else {
            drawFitted(graphics, text(alchemyState == null ? "alchemy.loading"
                    : alchemyDraft() ? "alchemy.draft" : site == null ? "alchemy.unbound" : "alchemy.bound"),
                    158, 105, 196, MUTED);
            if (alchemyView == 0) renderAlchemyBrewPoints(graphics, settings);
            else renderAlchemyDevicePoints(graphics, settings);
        }
        if (alchemyView == 3 && showingAlchemySearch) renderAlchemyOrderSelection(graphics, settings);
        else renderAlchemyCarryList(graphics, settings);
        Component statusText = text("worksite.status." + menu.getWorkStatus().name().toLowerCase(Locale.ROOT));
        var statusLines = font.split(statusText, 144);
        for (int i = 0; i < Math.min(2, statusLines.size()); i++) {
            graphics.drawString(font, statusLines.get(i), 376, 228 + i * 10, INK, false);
        }
    }

    private static ItemStack alchemyOrderStack(TravelerWorksiteSettings.PotionOrder order) {
        return BuiltInRegistries.POTION.getHolder(ResourceKey.create(Registries.POTION, order.potion()))
                .map(holder -> PotionContents.createItemStack(order.form().item, holder))
                .orElse(ItemStack.EMPTY);
    }

    private void renderAlchemyOrders(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        var orders = settings.alchemy().orders();
        drawFitted(graphics, text("alchemy.orders_hint"), 158, 105, 196, MUTED);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_ORDERS; i++) {
            int rowY = 121 + i * 20;
            drawRounded(graphics, 158, rowY - 1, 196, 18, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i >= orders.size()) continue;
            var order = orders.get(i);
            ItemStack icon = alchemyOrderStack(order);
            graphics.renderItem(icon, 160, rowY);
            drawFitted(graphics, Component.literal(alchemyPotionLabel(icon, order.potion())), 178, rowY + 4, 90, INK);
            drawCentered(graphics, Component.literal(Integer.toString(order.target())), 296, rowY + 4, 20, INK);
        }
    }

    private void renderAlchemyOrderSearch(GuiGraphics graphics) {
        drawRounded(graphics, 158, 103, 196, 15, alchemyOrderSearch != null && alchemyOrderSearch.isFocused()
                ? 0xFFF2DFAC : 0xFFE6D4B0);
        if (alchemyOrderSearch != null) alchemyOrderSearch.render(graphics, -1, -1, 0);
        int start = alchemyOrderPage * alchemyOrderChoices.length;
        for (int i = 0; i < alchemyOrderChoices.length && start + i < alchemyOrderResults.size(); i++) {
            graphics.renderItem(alchemyOrderResults.get(start + i).icon(), 160, 135 + i * 16);
        }
        if (alchemyOrderResults.isEmpty()) {
            drawCentered(graphics, text(alchemyOrderQuery.trim().isEmpty() ? "alchemy.search_empty" : "alchemy.search_no_match"),
                    256, 176, 192, MUTED);
        }
        drawCentered(graphics, Component.literal((alchemyOrderPage + 1) + " / " + alchemyOrderPages()),
                304, 234, 56, INK);
    }

    private void renderAlchemyOrderSelection(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        var orders = settings.alchemy().orders();
        drawFitted(graphics, Component.translatable("gui.traveler.alchemy.orders_selected", orders.size(),
                TravelerWorksiteSettings.MAX_ORDERS), 376, 88, 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_ORDERS; i++) {
            int rowY = 103 + i * 18;
            drawRounded(graphics, 376, rowY, 144, 16, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i >= orders.size()) continue;
            var order = orders.get(i);
            ItemStack icon = alchemyOrderStack(order);
            graphics.renderItem(icon, 378, rowY);
            drawFitted(graphics, Component.literal(alchemyPotionLabel(icon, order.potion())), 396, rowY + 3, 86, INK);
            drawFitted(graphics, Component.literal("×" + order.target()), 484, rowY + 3, 34, MUTED);
        }
    }

    private void renderAlchemyBrewPoints(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        var alchemy = settings.alchemy();
        drawFitted(graphics, text("alchemy.stands"), 158, 119, 94, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_STANDS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 158, y - 2, 94, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < alchemy.stands().size()) {
                BlockPos pos = alchemy.stands().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        161, y, 68, MUTED);
            }
        }
        drawFitted(graphics, text("alchemy.waters"), 258, 119, 96, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_WATERS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 258, y - 2, 96, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < alchemy.waters().size()) {
                BlockPos pos = alchemy.waters().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        261, y, 72, MUTED);
            }
        }
    }

    private void renderAlchemyDevicePoints(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        var alchemy = settings.alchemy();
        drawFitted(graphics, text("alchemy.plots"), 158, 119, 94, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_PLOTS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 158, y - 2, 94, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < alchemy.plots().size()) {
                BlockPos pos = alchemy.plots().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        161, y, 68, MUTED);
            }
        }
        drawFitted(graphics, text("alchemy.tables"), 258, 119, 96, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_TABLES; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 258, y - 2, 96, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < alchemy.tables().size()) {
                BlockPos pos = alchemy.tables().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        261, y, 72, MUTED);
            }
        }
        drawFitted(graphics, text("alchemy.material"), 258, 161, 96, INK);
        drawRounded(graphics, 258, 171, 96, 12, 0x55BEA47A);
        if (!settings.inputs().isEmpty()) {
            BlockPos pos = settings.inputs().getFirst();
            drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                    261, 173, 72, MUTED);
        }
        drawFitted(graphics, text("alchemy.storage"), 258, 190, 96, INK);
        drawRounded(graphics, 258, 200, 96, 12, 0x55BEA47A);
        BlockPos storagePos = alchemyDraft() && alchemyState != null ? alchemyState.storage()
                : boundAlchemy() == null ? null : boundAlchemy().storage();
        if (storagePos != null) {
            drawFitted(graphics, Component.literal(storagePos.getX() + ", " + storagePos.getY() + ", " + storagePos.getZ()),
                    261, 202, 72, MUTED);
        }
    }

    private static final String[] ALCHEMY_PASSIVE_KEYS = {"cooldown", "potions", "efficiency", "mastery"};
    private static final int[] ALCHEMY_PASSIVE_LEVELS = {1, 1,
            TravelerProgression.ALCHEMY_EFFICIENCY_UNLOCK_LEVEL, TravelerProgression.ALCHEMY_MASTERY_UNLOCK_LEVEL};
    private static final int ALCHEMY_PASSIVE_TOP = 116;
    private static final int ALCHEMY_PASSIVE_STEP = 30;
    private static final int ALCHEMY_PASSIVE_HEIGHT = 26;

    private Component alchemyPassiveSummary(int index) {
        int level = menu.getProfessionLevel();
        return index == 0
                ? Component.translatable("gui.traveler.alchemy.passive.cooldown_value",
                        TravelerProgression.alchemyThrowCooldownTicks(Math.max(1, level)) / 20)
                : text("alchemy.passive." + ALCHEMY_PASSIVE_KEYS[index] + ".summary");
    }

    private Component alchemyPassiveTooltip(int index) {
        int level = menu.getProfessionLevel();
        boolean active = level >= ALCHEMY_PASSIVE_LEVELS[index];
        return Component.empty()
                .append(text("alchemy.passive." + ALCHEMY_PASSIVE_KEYS[index]))
                .append(" · ")
                .append(text(active ? "alchemy.passive.active" : "alchemy.passive.locked"))
                .append("\n")
                .append(alchemyPassiveSummary(index));
    }

    private void renderAlchemyPassives(GuiGraphics graphics) {
        int level = menu.getProfessionLevel();
        drawFitted(graphics, Component.translatable("gui.traveler.alchemy.level", level,
                TravelerProgression.MAX_PROFESSION_LEVEL), 158, 105, 196, MUTED);
        for (int i = 0; i < ALCHEMY_PASSIVE_KEYS.length; i++) {
            int y = ALCHEMY_PASSIVE_TOP + i * ALCHEMY_PASSIVE_STEP;
            boolean active = level >= ALCHEMY_PASSIVE_LEVELS[i];
            drawRounded(graphics, 158, y, 196, ALCHEMY_PASSIVE_HEIGHT, BORDER);
            drawRounded(graphics, 159, y + 1, 194, ALCHEMY_PASSIVE_HEIGHT - 2, active ? 0xFFF2DFAC : 0xFFE6D4B0);
            drawFitted(graphics, text("alchemy.passive." + ALCHEMY_PASSIVE_KEYS[i]), 163, y + 8, 116, active ? INK : MUTED);
            drawRight(graphics, text(active ? "alchemy.passive.active" : "alchemy.passive.locked"),
                    350, y + 8, 46, active ? 0xFF3F6B3A : MUTED);
        }
    }

    private void renderAlchemyCarryList(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        var alchemy = settings.alchemy();
        drawFitted(graphics, Component.translatable("gui.traveler.alchemy.carry", alchemy.potions().size(),
                TravelerWorksiteSettings.MAX_POTIONS), 376, 88, 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        int level = menu.getProfessionLevel();
        for (int i = 0; i < TravelerWorksiteSettings.MAX_POTIONS; i++) {
            ResourceLocation series = TravelerProgression.ALCHEMY_POTION_SERIES.get(i);
            var rule = alchemy.rule(series);
            int rowY = 103 + i * 18;
            graphics.renderItem(TravelerWorksiteSettings.splashPotionStack(series), 376, rowY);
            if (rule != null) {
                drawCentered(graphics, Component.literal(Integer.toString(rule.target())), 491, rowY + 4, 16, INK);
            } else if (level < TravelerProgression.alchemyPotionUnlockLevel(series)) {
                drawCentered(graphics, Component.literal("Lv" + TravelerProgression.alchemyPotionUnlockLevel(series)),
                        491, rowY + 4, 20, MUTED);
            } else {
                drawCentered(graphics, Component.literal("—"), 491, rowY + 4, 16, MUTED);
            }
        }
    }

    private boolean ranchSkillsPage() {
        return selectedTab == TAB_SKILLS && menu.getProfession() == Profession.RANCHER && !menu.isRosterOnly();
    }

    @Nullable
    private TravelerWorksites.View boundRanch() {
        return ranchState == null || ranchState.bound() == null ? null : ranchState.sites().stream()
                .filter(site -> site.id().equals(ranchState.bound()) && site.profession().equals(Profession.RANCHER.id()))
                .findFirst().orElse(null);
    }

    private AnimalRule ranchRule(int index) {
        var site = boundRanch();
        var settings = site == null ? TravelerWorksiteSettings.defaults() : site.settings();
        return settings.animals().get(index);
    }

    private void refreshRanchSettings() {
        if (ranchSkillsPage()) {
            ranchRefreshTicks = 20;
            TravelerWorksiteNetwork.request(menu.containerId, TravelerWorksiteNetwork.RANCH_REFRESH, null,
                    TravelerWorksiteNetwork.NO_TOKEN, Profession.RANCHER.id(), List.of());
        }
    }

    private void requestRanchSetting(int action, int index) {
        var site = boundRanch();
        if (!ranchSkillsPage() || site == null || !withinEditRange(menu.getTraveler()) || minecraft.player == null
                || !menu.getTraveler().canManage(minecraft.player)) return;
        TravelerWorksiteNetwork.requestSetting(menu.containerId, action, site.id(),
                TravelerWorksiteNetwork.NO_TOKEN, Profession.RANCHER.id(), List.of(), index);
    }

    private void updateRanchButtons() {
        boolean visible = ranchSkillsPage();
        var site = boundRanch();
        boolean editable = visible && site != null && ranchState != null
                && ranchState.token().equals(TravelerWorksiteNetwork.NO_TOKEN)
                && withinEditRange(menu.getTraveler()) && minecraft.player != null
                && menu.getTraveler().canManage(minecraft.player);
        for (int i = 0; i < ranchAnimalButtons.length; i++) {
            AnimalRule rule = ranchRule(i);
            for (ParchmentButton button : ranchAnimalButtons[i]) {
                if (button == null) continue;
                button.visible = visible;
                button.active = editable;
                button.explanation = text("ranch.rules_hint");
            }
            if (ranchAnimalButtons[i][0] == null) continue;
            ranchAnimalButtons[i][0].selected = rule.enabled();
            ranchAnimalButtons[i][0].setMessage(Component.empty()
                    .append(text("worksite.animal." + rule.animal().name().toLowerCase(Locale.ROOT)))
                    .append(" ").append(text(rule.enabled() ? "toggle.on" : "toggle.off")));
            ranchAnimalButtons[i][1].active = editable && rule.target() > 0;
            ranchAnimalButtons[i][2].active = editable && rule.target() < TravelerWorksiteSettings.MAX_ANIMALS;
        }
        var settings = site == null ? TravelerWorksiteSettings.defaults() : site.settings();
        boolean[] enabled = {settings.shearing(), settings.eggCollection(), settings.eggHatching()};
        String[] keys = {"shearing", "egg_collection", "egg_hatching"};
        for (int i = 0; i < ranchProductionButtons.length; i++) {
            ParchmentButton button = ranchProductionButtons[i];
            if (button == null) continue;
            button.visible = visible;
            button.active = editable;
            button.selected = enabled[i];
            button.setMessage(Component.empty().append(text("ranch." + keys[i]))
                    .append(" ").append(text(enabled[i] ? "toggle.on" : "toggle.off")));
        }
        if (visible) lifeWorksiteButton.setBounds(leftPos + 376, topPos + 258, 144, 18);
    }

    @Nullable
    private TravelerRoster.Entry selectedRosterEntry() {
        List<TravelerRoster.Entry> entries = menu.getRosterEntries();
        if (entries.isEmpty()) {
            return null;
        }
        for (TravelerRoster.Entry entry : entries) {
            if (entry.characterId().equals(selectedCharacterId)) {
                return entry;
            }
        }
        selectedCharacterId = entries.get(0).characterId();
        return entries.get(0);
    }

    private boolean withinEditRange(@Nullable TravelerEntity target) {
        return target != null && target.isAlive() && !target.isRemoved() && minecraft.player != null
                && minecraft.player.level() == target.level() && minecraft.player.distanceToSqr(target) <= 32.0 * 32.0;
    }

    private boolean canEditSelectedEntry(@Nullable TravelerRoster.Entry entry) {
        return entry != null && withinEditRange(loadedEntryEntity(entry));
    }

    /**
     * Stored companions have no loaded entity, so range checks cannot apply. Deploying one only
     * needs the player to be valid; the server re-validates the roster entry and placement.
     */
    private boolean canDeploySelectedEntry(@Nullable TravelerRoster.Entry entry) {
        return entry != null && entry.status() != TravelerRoster.Status.DEAD
                && (entry.status() == TravelerRoster.Status.STORED || canEditSelectedEntry(entry));
    }

    private void updateToggleButton(ParchmentButton button, String key, boolean enabled, boolean editable) {
        Component state = text(enabled ? "toggle.on" : "toggle.off");
        button.selected = enabled;
        button.active = editable;
        button.setMessage(Component.translatable("gui.traveler.toggle", text("combat." + key), state));
        button.explanation = text("combat." + key + ".hint");
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateProfessionState();
        double maxScroll = maxRosterScroll();
        rosterScrollTarget = Mth.clamp(rosterScrollTarget, 0.0, maxScroll);
        rosterScroll = Mth.clamp(rosterScroll + (rosterScrollTarget - rosterScroll) * 0.35, 0.0, maxScroll);
        if (Math.abs(rosterScrollTarget - rosterScroll) < 0.1) {
            rosterScroll = rosterScrollTarget;
        }
        updateCommandButtons();
        int logicalMouseX = Mth.floor(mouseX / uiScale);
        int logicalMouseY = Mth.floor(mouseY / uiScale);
        graphics.pose().pushPose();
        graphics.pose().scale(uiScale, uiScale, 1.0F);
        super.render(graphics, logicalMouseX, logicalMouseY, partialTick);
        renderCurioToggles(graphics);
        renderTooltip(graphics, logicalMouseX, logicalMouseY);
        if (pendingProfession != null) {
            graphics.pose().pushPose();
            graphics.pose().translate(leftPos, topPos, 500.0F);
            renderProfessionConfirmation(graphics, logicalMouseX, logicalMouseY);
            graphics.pose().popPose();
        }
        if (dismissTarget != null) {
            graphics.pose().pushPose();
            graphics.pose().translate(leftPos, topPos, 500.0F);
            renderDismissConfirmation(graphics, logicalMouseX, logicalMouseY);
            graphics.pose().popPose();
        }
        if (renaming) {
            graphics.pose().pushPose();
            graphics.pose().translate(leftPos, topPos, 500.0F);
            renderRenamePopup(graphics, logicalMouseX, logicalMouseY);
            graphics.pose().popPose();
        }
        if (biographyOpen) {
            graphics.pose().pushPose();
            graphics.pose().translate(leftPos, topPos, 500.0F);
            renderBiography(graphics, logicalMouseX, logicalMouseY);
            graphics.pose().popPose();
        }
        graphics.pose().popPose();
    }

    private void renderCurioToggles(GuiGraphics graphics) {
        if (!menu.isCuriosOpen()) {
            return;
        }
        graphics.pose().pushPose();
        graphics.pose().translate(0, 0, 300);
        List<TravelerCurios.Entry> entries = menu.getCuriosLayout().entries();
        for (int index = 0; index < entries.size() && TravelerMenu.SLOT_COUNT + index < menu.slots.size(); index++) {
            TravelerCurios.Entry entry = entries.get(index);
            Slot slot = menu.slots.get(TravelerMenu.SLOT_COUNT + index);
            if (slot.isActive() && !entry.cosmetic() && entry.canToggleRender()) {
                int x = leftPos + slot.x + 11;
                int y = topPos + slot.y + 11;
                graphics.fill(x - 1, y - 1, x + 5, y + 5, BORDER);
                graphics.fill(x, y, x + 4, y + 4, entry.render() ? 0xFFE9CE68 : 0xFFD58B79);
            }
        }
        graphics.pose().popPose();
    }

    private int curioToggleAt(double mouseX, double mouseY) {
        if (!menu.isCuriosOpen()) {
            return -1;
        }
        List<TravelerCurios.Entry> entries = menu.getCuriosLayout().entries();
        for (int index = 0; index < entries.size() && TravelerMenu.SLOT_COUNT + index < menu.slots.size(); index++) {
            TravelerCurios.Entry entry = entries.get(index);
            Slot slot = menu.slots.get(TravelerMenu.SLOT_COUNT + index);
            if (slot.isActive() && !entry.cosmetic() && entry.canToggleRender()
                    && inside(mouseX, mouseY, leftPos + slot.x + 10, topPos + slot.y + 10, 6, 6)) {
                return index;
            }
        }
        return -1;
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.pose().pushPose();
        graphics.pose().translate(leftPos, topPos, 0.0F);
        graphics.blit(BACKGROUND, 0, 0, TravelerMenuLayout.WIDTH, imageHeight, 0.0F, 0.0F, 2048, 1152, 2048, 1152);
        if (selectedTab != TAB_ROLE || menu.isRosterOnly()) {
            renderRecordPage(graphics, mouseX, mouseY);
            graphics.pose().popPose();
            return;
        }
        drawPanel(graphics, 16, 44, 512, 32);
        drawPanel(graphics, 16, 82, 128, 204);
        drawPanel(graphics, 150, 82, 212, 88);
        drawPanel(graphics, 150, 176, 212, 110);
        if (!menu.isCosmeticOpen()) {
            drawBehaviorPanels(graphics);
        }
        if (menu.isCuriosOpen()) {
            TravelerCurios.Layout layout = menu.getCuriosLayout();
            drawPanel(graphics, TravelerMenuLayout.CURIOS_X, TravelerMenuLayout.CURIOS_Y, layout.panelWidth(), 204);
            drawCentered(graphics, text(layout.cosmetics() ? "curios.cosmetic" : "curios.title"),
                    TravelerMenuLayout.CURIOS_X + layout.panelWidth() / 2, 88, layout.panelWidth() - 14, INK);
            drawCentered(graphics, Component.translatable("gui.traveler.curios.page", layout.page() + 1, layout.pages()),
                    TravelerMenuLayout.CURIOS_X + layout.panelWidth() / 2, 104, layout.panelWidth() - 46, MUTED);
            if (layout.entries().isEmpty()) {
                graphics.drawWordWrap(font, text("curios.empty"), TravelerMenuLayout.CURIOS_X + 7,
                        TravelerMenuLayout.CURIOS_SLOTS_Y, layout.panelWidth() - 14, MUTED);
            }
        }
        drawRounded(graphics, 46, 114, 70, 127, 0xFFDAC79F);
        drawRounded(graphics, 57, 232, 48, 4, 0xFFAF956C);
        for (Slot slot : menu.slots) {
            if (slot.isActive()) {
                drawSlot(graphics, slot.x, slot.y, false);
            }
        }
        int cosmeticY = TravelerMenuLayout.EQUIPMENT_Y + 3 * TravelerMenuLayout.EQUIPMENT_STEP;
        if (menu.isCosmeticOpen()) {
            drawPanel(graphics, 368, 82, 160, 154);
            drawFitted(graphics, text("cosmetic.title"), 376, 88, 144, INK);
            drawCentered(graphics, text("cosmetic.slots"), 448, 104, 144, MUTED);
        } else {
            drawSlot(graphics, TravelerMenuLayout.HAND_X, cosmeticY, true);
        }
        graphics.hLine(24, 136, 99, RULE);
        graphics.hLine(158, 354, 100, RULE);
        graphics.hLine(158, 354, 194, RULE);
        graphics.hLine(186, 354, 255, RULE);
        graphics.hLine(376, 520, 100, RULE);
        TravelerEntity traveler = menu.getTraveler();
        if (traveler != null) {
            renderTraveler(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        }
        drawFitted(graphics, title, 20, 12, 410, INK);
        renderIdentity(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        drawFitted(graphics, text("equipment"), 24, 88, 112, INK);
        renderEquipmentLabels(graphics);
        if (traveler == null) {
            drawCentered(graphics, text("unavailable"), 81, 245, 68, MUTED);
        }
        drawFitted(graphics, text("supplies"), 158, 88, 112, INK);
        drawRight(graphics, text("supplies.capacity"), 354, 90, 80, MUTED);
        drawCentered(graphics, text("supplies.grid"), 170, 122, 28, MUTED);
        renderFoodStatus(graphics);
        drawFitted(graphics, text("inventory"), 158, 182, 100, INK);
        drawRight(graphics, text("inventory.transfer"), 354, 184, 88, MUTED);
        drawCentered(graphics, text("player_offhand"), TravelerMenuLayout.PLAYER_OFFHAND_X + 8,
                TravelerMenuLayout.PLAYER_OFFHAND_Y - 13, 26, MUTED);
        drawFitted(graphics, text("behavior"), 376, 88, 100, INK);
        if (traveler != null) {
            drawRight(graphics, withinEditRange(traveler) ? statusText() : text("behavior.too_far"),
                    520, 88, 60, withinEditRange(traveler) ? MUTED : 0xFF95452F);
        }
        // The mount shares the mode line: it is one short label and frees a whole panel below.
        drawFitted(graphics, Component.translatable("gui.traveler.movement.current", modeText()), 376, 104, 62, MUTED);
        drawRight(graphics, mountText(traveler), 520, 104, reviveMountButton.visible ? 58 : 74, MUTED);
        if (traveler != null) {
            drawLocation(graphics, traveler.level().dimension().location(), traveler.blockPosition());
        }
        drawFitted(graphics, Component.translatable("gui.traveler.patrol_radius", menu.getPatrolRadius()), 376, 171, 108, INK);
        drawFitted(graphics, Component.translatable("gui.traveler.follow_distance", menu.getFollowDistance(), menu.getFollowStartDistance()),
                376, 185, 108, INK);
        drawBindingAndMount(graphics, bedText(), chairText(), mountText(traveler));
        renderScreenMessage(graphics);
        graphics.pose().popPose();
    }

    private void renderRecordPage(GuiGraphics graphics, int mouseX, int mouseY) {
        TravelerRoster.Entry entry = selectedTab == TAB_ROSTER ? selectedRosterEntry() : null;
        TravelerEntity traveler = entry == null ? menu.getTraveler() : loadedEntryEntity(entry);
        drawPanel(graphics, 16, 44, 512, 32);
        drawPanel(graphics, 16, 82, 128, 204);
        drawPanel(graphics, 150, 82, 212, 204);
        if (selectedTab == TAB_SKILLS) {
            drawPanel(graphics, 368, 82, 160, 204);
        } else {
            drawBehaviorPanels(graphics);
        }
        drawFitted(graphics, title, 20, 12, 410, INK);
        if (entry == null) {
            renderIdentity(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        } else {
            renderRosterIdentity(graphics, entry);
        }
        drawFitted(graphics, text("preview"), 24, 88, 112, INK);
        graphics.hLine(24, 136, 100, RULE);
        drawRounded(graphics, 46, 114, 70, 127, 0xFFDAC79F);
        drawRounded(graphics, 57, 232, 48, 4, 0xFFAF956C);
        if (traveler != null) {
            renderTraveler(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        } else if (entry != null) {
            renderSkinHead(graphics, entry, 57, 149, 48);
        }
        drawCentered(graphics, text(traveler == null && entry == null ? "unavailable" : "preview"), 81, 245, 96, MUTED);
        graphics.drawWordWrap(font, text("overview.preview_hint"), 24, 261, 112, MUTED);
        if (selectedTab == TAB_SKILLS) {
            renderSkillsPage(graphics, mouseX, mouseY);
        } else {
            renderRosterPage(graphics, entry);
        }
        renderScreenMessage(graphics);
    }

    private boolean legionOpen;
    private int legionRefresh;
    private static final int CONTRACT_ROWS = 5;
    private int legionGroup;
    private int contractPage;
    private UUID contract;
    private net.minecraft.client.gui.components.EditBox contractName;

    private void legionRequest(int action, int slot) {
        TravelerEntity caster = menu.getTraveler();
        if (!withinEditRange(caster) || !caster.canManage(minecraft.player)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new TravelerNetwork.LegionRequest(
                menu.containerId, caster.getUUID(), action, contract == null ? new UUID(0, 0) : contract, slot,
                action == 3 ? contractName.getValue() : ""));
    }

    private void legionButton(GuiGraphics graphics, Component label, int x, int y, int width, boolean enabled) {
        drawRounded(graphics, x, y, width, 14, BORDER);
        drawRounded(graphics, x + 1, y + 1, width - 2, 12, enabled ? 0xFFF2DFAC : 0xFFDAC79F);
        drawCentered(graphics, label, x + width / 2, y + 3, width - 6, enabled ? INK : MUTED);
    }

    private void selectContract(net.minecraft.nbt.CompoundTag entry) {
        contract = entry.getUUID("Id");
        contractName = new net.minecraft.client.gui.components.EditBox(font, 379, 208, 92, 10, text("legion.rename"));
        contractName.setBordered(false);
        contractName.setTextColor(INK);
        contractName.setMaxLength(20);
        contractName.setValue(entry.getString("Name"));
    }

    private boolean confirmingRelease() {
        var view = menu.legionView();
        return view != null && view.hasUUID("Confirm") && view.getUUID("Confirm").equals(contract);
    }

    private boolean hasLegionGroup(int count) {
        if (legionGroup >= count) {
            legionGroup = Math.max(0, count - 1);
            contractPage = 0;
            contract = null;
            contractName = null;
        }
        return count > 0;
    }

    private void renderLegion(GuiGraphics graphics) {
        var view = menu.legionView();
        if (view == null || !withinEditRange(menu.getTraveler())) {
            drawFitted(graphics, text(view == null ? "legion.loading" : "behavior.too_far"), 158, 112, 196, MUTED);
            return;
        }
        var groups = view.getList("Groups", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (!hasLegionGroup(groups.size())) return;
        int limit = view.getInt("PerSource");
        boolean edit = !view.getBoolean("InCombat");
        int firstGroup = legionGroup / 9 * 9;
        int lastGroup = Math.min(firstGroup + 9, groups.size());
        drawFitted(graphics, Component.translatable("gui.traveler.legion.count", limit), 158, 88, 100, INK);
        for (int i = firstGroup; i < lastGroup; i++) {
            var species = groups.getCompound(i);
            int count = species.getList("Entries", net.minecraft.nbt.Tag.TAG_COMPOUND).size();
            int x = 157 + i % 3 * 67;
            int y = 104 + i % 9 / 3 * 17;
            drawRounded(graphics, x, y, 64, 15, i == legionGroup ? BORDER : 0xFFDAC79F);
            drawRounded(graphics, x + 1, y + 1, 62, 13, i == legionGroup ? 0xFFF2DFAC : 0xFFE6D4B0);
            drawFitted(graphics, contractSource(species), x + 3, y + 3, 40,
                    species.getBoolean("Missing") ? 0xFF95452F : count == 0 ? MUTED : INK);
            drawRight(graphics, Component.literal(count + "/" + limit), x + 61, y + 3, 17, count > limit ? 0xFF95452F : INK);
        }
        var group = groups.getCompound(legionGroup);
        var entries = group.getList("Entries", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (groups.size() > 9) {
            legionButton(graphics, Component.literal("<"), 157, 156, 18, firstGroup > 0);
            legionButton(graphics, Component.literal(">"), 337, 156, 18, lastGroup < groups.size());
        }
        if (entries.isEmpty()) {
            renderContractDetails(graphics, group, 0, limit);
            contract = null;
            contractName = null;
            graphics.drawWordWrap(font, text("legion.empty"), 158, 179, 194, MUTED);
            return;
        }
        int lastPage = (entries.size() - 1) / CONTRACT_ROWS;
        contractPage = Math.min(contractPage, lastPage);
        int first = contractPage * CONTRACT_ROWS;
        int end = Math.min(first + CONTRACT_ROWS, entries.size());
        if (lastPage > 0) {
            legionButton(graphics, Component.literal("<"), 157, 260, 18, contractPage > 0);
            drawCentered(graphics, Component.translatable("gui.traveler.legion.legacy", contractPage + 1, lastPage + 1),
                    256, 263, 156, 0xFF95452F);
            legionButton(graphics, Component.literal(">"), 337, 260, 18, contractPage < lastPage);
        }
        int selected = first;
        for (int i = first; i < end; i++) {
            if (entries.getCompound(i).getUUID("Id").equals(contract)) selected = i;
        }
        var entry = entries.getCompound(selected);
        if (!entry.getUUID("Id").equals(contract)) selectContract(entry);
        for (int i = first; i < end; i++) {
            var row = entries.getCompound(i);
            int y = 175 + (i - first) * 16;
            if (i == selected) drawRounded(graphics, 157, y, 198, 13, 0xFFF2DFAC);
            Component label = row.getString("Name").isEmpty() ? contractSource(row) : Component.literal(row.getString("Name"));
            boolean commander = row.getBoolean("Commander");
            if (commander) drawFitted(graphics, text("legion.commander"), 160, y + 2, 36, 0xFF95452F);
            drawFitted(graphics, label, commander ? 199 : 160, y + 2, commander ? 76 : 115, INK);
            int remaining = row.getInt("Recovery");
            boolean paused = row.getBoolean("Missing");
            drawRight(graphics, paused ? text("legion.paused")
                    : remaining > 0 ? Component.translatable("gui.traveler.legion.timer", (remaining + 19) / 20)
                    : text(row.getBoolean("Active") ? "legion.active" : "legion.reserve"), 332, y + 2, 51, paused ? 0xFF95452F : MUTED);
            drawRight(graphics, Component.literal(row.getInt("Slot") < 0 ? "—" : "#" + (row.getInt("Slot") + 1)), 352, y + 2, 17, INK);
        }
        renderContractDetails(graphics, entry, entries.size(), limit);
        drawFitted(graphics, Component.translatable("gui.traveler.health", decimal(entry.getFloat("Health")),
                decimal(entry.getFloat("MaxHealth"))), 376, 125, 144, INK);
        if (!entry.getBoolean("Missing")) drawFitted(graphics, text("legion.slots"), 376, 137, 144, INK);
        for (int i = 0; i < 5; i++) {
            boolean assigned = entry.getInt("Slot") == i;
            legionButton(graphics, Component.literal(assigned ? "[" + (i + 1) + "]" : Integer.toString(i + 1)),
                    376 + i * 29, 150, 27, edit && canAssignContract(entry, i));
        }
        legionButton(graphics, text("legion.remove"), 376, 168, 144, edit && entry.getInt("Slot") >= 0);
        legionButton(graphics, text("legion.pearl"), 376, 186, 144, edit && canRecoverContract(entry));
        if (!edit || confirmingRelease()) contractName.setFocused(false);
        drawRounded(graphics, 376, 205, 98, 14, contractName.isFocused() ? 0xFFF2DFAC : 0xFFE6D4B0);
        contractName.render(graphics, -1, -1, 0);
        legionButton(graphics, text("legion.rename"), 476, 205, 44, edit);
        if (confirmingRelease()) {
            drawFitted(graphics, text("legion.warning"), 376, 231, 144, 0xFF95452F);
            legionButton(graphics, text("legion.confirm"), 376, 257, 70, true);
            legionButton(graphics, text("legion.cancel"), 450, 257, 70, true);
        } else {
            legionButton(graphics, text("legion.release"), 376, 242, 144, edit);
            boolean unlocked = menu.getProfessionLevel() >= NecromancerAbility.NETHER_COMMANDER.unlockLevel();
            boolean assigned = entry.getInt("Slot") >= 0;
            String label = entry.getBoolean("Commander") ? "legion.demote" : entry.getBoolean("Missing") ? "legion.appoint"
                    : !unlocked ? "legion.commander_locked" : !assigned ? "legion.commander_slot" : "legion.appoint";
            legionButton(graphics, text(label), 376, 224, 144, edit && canChangeCommander(entry));
        }
    }

    private void renderContractDetails(GuiGraphics graphics, net.minecraft.nbt.CompoundTag data, int count, int limit) {
        String source = data.getString("Source");
        String template = data.getString("Template");
        boolean missing = data.getBoolean("Missing");
        drawCentered(graphics, Component.translatable("gui.traveler.legion.group", contractSource(data),
                data.getInt("Level"), count, limit), 256, 159, 156, missing ? 0xFF95452F : INK);
        drawFitted(graphics, Component.translatable("gui.traveler.legion.source", contractSource(data)), 376, 89, 144, INK);
        if (!template.isEmpty() && !template.equals(source)) {
            drawFitted(graphics, Component.translatable("gui.traveler.legion.appearance", entityName(template)), 376, 101, 144, MUTED);
        }
        drawFitted(graphics, Component.translatable("gui.traveler.legion.type", text("legion." + data.getString("Quality")),
                text(data.getBoolean("Ranged") ? "legion.ranged" : "legion.melee"), data.getInt("Level")), 376, 113, 144, MUTED);
        if (missing) drawFitted(graphics, text("legion.missing"), 376, 137, 144, 0xFF95452F);
    }

    private static Component entityName(String id) {
        String path = id.substring(Math.max(id.lastIndexOf(':'), id.lastIndexOf('/')) + 1);
        return Component.translatableWithFallback("entity." + id.replace(':', '.').replace('/', '.'), path.replace('_', ' '));
    }

    private static Component contractSource(net.minecraft.nbt.CompoundTag entry) {
        return entityName(entry.getString("Source"));
    }

    private boolean canAssignContract(net.minecraft.nbt.CompoundTag entry, int slot) {
        return !entry.getBoolean("Missing") && entry.getInt("Slot") != slot && menu.getProfessionLevel() >= entry.getInt("Level");
    }

    private static boolean canRecoverContract(net.minecraft.nbt.CompoundTag entry) {
        return !entry.getBoolean("Missing") && entry.getInt("Recovery") > 0;
    }

    private boolean canChangeCommander(net.minecraft.nbt.CompoundTag entry) {
        return entry.getBoolean("Commander") || (!entry.getBoolean("Missing") && entry.getInt("Slot") >= 0
                && menu.getProfessionLevel() >= NecromancerAbility.NETHER_COMMANDER.unlockLevel());
    }

    private void clickLegion(double x, double y) {
        if (contractName != null) contractName.setFocused(false);
        var view = menu.legionView();
        if (view == null || !withinEditRange(menu.getTraveler())) return;
        if (confirmingRelease()) {
            if (inside(x, y, 376, 257, 70, 14)) legionRequest(5, -1);
            if (inside(x, y, 450, 257, 70, 14)) legionRequest(7, -1);
            return;
        }
        var groups = view.getList("Groups", net.minecraft.nbt.Tag.TAG_COMPOUND);
        if (!hasLegionGroup(groups.size())) return;
        int firstGroup = legionGroup / 9 * 9;
        int nextGroup = legionGroup;
        for (int i = firstGroup; i < Math.min(firstGroup + 9, groups.size()); i++) {
            if (inside(x, y, 157 + i % 3 * 67, 104 + i % 9 / 3 * 17, 64, 15)) nextGroup = i;
        }
        if (firstGroup > 0 && inside(x, y, 157, 156, 18, 14)) nextGroup = firstGroup - 9;
        if (firstGroup + 9 < groups.size() && inside(x, y, 337, 156, 18, 14)) nextGroup = firstGroup + 9;
        if (nextGroup != legionGroup) {
            legionGroup = nextGroup;
            contractPage = 0;
            contract = null;
            contractName = null;
            return;
        }
        var entries = groups.getCompound(legionGroup).getList("Entries", net.minecraft.nbt.Tag.TAG_COMPOUND);
        int first = contractPage * CONTRACT_ROWS;
        if (first > 0 && inside(x, y, 157, 260, 18, 14)) {
            contractPage--;
            return;
        }
        if (first + CONTRACT_ROWS < entries.size() && inside(x, y, 337, 260, 18, 14)) {
            contractPage++;
            return;
        }
        for (int i = first; i < Math.min(first + CONTRACT_ROWS, entries.size()); i++) {
            if (inside(x, y, 157, 175 + (i - first) * 16, 198, 13)) {
                selectContract(entries.getCompound(i));
                return;
            }
        }
        if (contract == null || view.getBoolean("InCombat")) return;
        for (int i = first; i < Math.min(first + CONTRACT_ROWS, entries.size()); i++) {
            var entry = entries.getCompound(i);
            if (!entry.getUUID("Id").equals(contract)) continue;
            for (int slot = 0; slot < 5; slot++) {
                if (inside(x, y, 376 + slot * 29, 150, 27, 14) && canAssignContract(entry, slot)) legionRequest(1, slot);
            }
            if (inside(x, y, 376, 168, 144, 14) && entry.getInt("Slot") >= 0) legionRequest(2, -1);
            if (inside(x, y, 376, 186, 144, 14) && canRecoverContract(entry)) legionRequest(4, -1);
            if (inside(x, y, 376, 205, 98, 14)) {
                contractName.setFocused(true);
                contractName.mouseClicked(x, y, 0);
            }
            if (inside(x, y, 476, 205, 44, 14)) legionRequest(3, -1);
            if (inside(x, y, 376, 224, 144, 14) && canChangeCommander(entry)) {
                legionRequest(entry.getBoolean("Commander") ? 9 : 8, -1);
            }
            if (inside(x, y, 376, 242, 144, 14)) legionRequest(6, -1);
            return;
        }
    }

    private void renderSkillsPage(GuiGraphics graphics, int mouseX, int mouseY) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            legionButton(graphics, text(legionOpen ? "legion.back" : "legion.open"), 262, 86, 92, true);
            if (legionOpen) {
                renderLegion(graphics);
                return;
            }
        }
        if (menu.getProfession() == Profession.NONE) {
            renderProfessionCatalog(graphics, mouseX, mouseY);
            return;
        }
        if (menu.getProfession().isLifeProfession()) {
            renderLifeProfessionPage(graphics);
            return;
        }
        drawFitted(graphics, text("skills.page"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        boolean ranger = menu.getProfession() == Profession.RANGER;
        int count = unlockedSkillCount();
        if (count == 0) {
            graphics.drawWordWrap(font, text("skills.no_profession"), 162, 112, 188, MUTED);
            return;
        }
        selectedSkill = Mth.clamp(selectedSkill, 0, count - 1);
        skillFirstRow = Mth.clamp(skillFirstRow, 0, Math.max(0, count - SKILL_VISIBLE_ROWS));
        for (int i = skillFirstRow; i < Math.min(count, skillFirstRow + SKILL_VISIBLE_ROWS); i++) {
            int y = SKILL_Y + (i - skillFirstRow) * SKILL_ROW_STEP;
            drawRounded(graphics, SKILL_X, y, SKILL_WIDTH, SKILL_HEIGHT, i == selectedSkill ? 0xFFC3A05E : BORDER);
            drawRounded(graphics, SKILL_X + 1, y + 1, SKILL_WIDTH - 2, SKILL_HEIGHT - 2,
                    i == selectedSkill ? 0xFFF2DFAC : 0xFFE6D4B0);
            graphics.renderItem(skillIcon(i), 163, y + 11);
            drawFitted(graphics, skillTitle(i), 184, y + 3, 164, INK);
            drawFitted(graphics, Component.translatable("gui.traveler.skills.card_kind",
                    skillKind(i), skillUnlockLevel(i)), 184, y + 13, 164, MUTED);
            drawFitted(graphics, menu.getProfession() == Profession.NECROMANCER
                    ? necromancerSummary(NECROMANCER_ABILITIES[i])
                    : menu.getProfession() == Profession.FROST_MAGE
                    ? frostMageSummary(FROST_MAGE_ABILITIES[i])
                    : menu.getProfession() == Profession.BERSERKER
                    ? text("skills.berserker." + BERSERKER_ABILITIES[i].id() + ".summary")
                    : text(ranger && i == 1 && menu.getProfessionLevel() >= 11
                            ? "skills.ranger.string_awakening.replaced" : "skills.effect." + (ranger ? "ranger." : "") + i),
                    184, y + 23, 164, MUTED);
            if (!isPassiveSkill(i)) {
                drawFitted(graphics, skillStatusText(i), 184, y + 32, 164, MUTED);
            }
        }
        if (count > SKILL_VISIBLE_ROWS) {
            int trackHeight = SKILL_VISIBLE_ROWS * SKILL_ROW_STEP - 2;
            int thumbHeight = trackHeight * SKILL_VISIBLE_ROWS / count;
            int thumbY = SKILL_Y + (trackHeight - thumbHeight) * skillFirstRow / (count - SKILL_VISIBLE_ROWS);
            drawRounded(graphics, 356, SKILL_Y, 3, trackHeight, 0xFFCFB98E);
            drawRounded(graphics, 356, thumbY, 3, thumbHeight, BORDER);
        }
        drawFitted(graphics, skillTitle(selectedSkill), 376, 89, 144, INK);
        graphics.hLine(376, 520, 101, RULE);
        drawFitted(graphics, skillKind(selectedSkill),
                376, 107, 144, MUTED);
        var detailLines = font.split(skillDescription(selectedSkill), SKILL_DETAIL_WIDTH);
        int visibleLines = SKILL_DETAIL_HEIGHT / font.lineHeight;
        int maxDetailLine = Math.max(0, detailLines.size() - visibleLines);
        skillDetailFirstLine = Mth.clamp(skillDetailFirstLine, 0, maxDetailLine);
        for (int line = skillDetailFirstLine; line < Math.min(detailLines.size(), skillDetailFirstLine + visibleLines); line++) {
            graphics.drawString(font, detailLines.get(line), 376,
                    122 + (line - skillDetailFirstLine) * font.lineHeight, INK, false);
        }
        if (maxDetailLine > 0) {
            int thumbHeight = Math.max(8, SKILL_DETAIL_HEIGHT * visibleLines / detailLines.size());
            int thumbY = 122 + (SKILL_DETAIL_HEIGHT - thumbHeight) * skillDetailFirstLine / maxDetailLine;
            drawRounded(graphics, 517, 122, 3, SKILL_DETAIL_HEIGHT, 0xFFCFB98E);
            drawRounded(graphics, 517, thumbY, 3, thumbHeight, BORDER);
            drawFitted(graphics, text("skills.detail_scroll"), 376, 244, 144, MUTED);
        }
        if (!isPassiveSkill(selectedSkill)) {
            drawFitted(graphics, skillStatusText(selectedSkill), 376, 259, 144, MUTED);
        }
        if (ranger && selectedSkill == 4 && menu.getAerialMeleeImmunityTicks() > 0) {
            drawFitted(graphics, Component.translatable("gui.traveler.skills.ranger.aerial_shot.immunity",
                    decimal(menu.getAerialMeleeImmunityTicks() / 20.0F)), 376, 272, 144, MUTED);
        } else if (menu.getProfession() == Profession.WARRIOR && selectedSkill == 11 && menu.getGrandmasterTicks() > 0) {
            drawFitted(graphics, Component.translatable("gui.traveler.skills.grandmaster.cooldown",
                    decimal(menu.getGrandmasterCooldownTicks() / 20.0F)), 376, 272, 144, MUTED);
        }
    }

    private void renderLifeProfessionPage(GuiGraphics graphics) {
        if (menu.getProfession() == Profession.RANCHER) {
            renderRanchSkillsPage(graphics);
            return;
        }
        if (menu.getProfession() == Profession.CHEF) {
            renderChefSkillsPage(graphics);
            return;
        }
        if (menu.getProfession() == Profession.BLACKSMITH) {
            renderBlacksmithSkillsPage(graphics);
            return;
        }
        if (menu.getProfession() == Profession.ALCHEMIST) {
            renderAlchemySkillsPage(graphics);
            return;
        }
        drawFitted(graphics, text("profession.life.title"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        drawRounded(graphics, 164, 112, 184, 84, BORDER);
        drawRounded(graphics, 165, 113, 182, 82, 0xFFF2DFAC);
        renderProfessionIcon(graphics, menu.getProfession(), 244, 120, 24);
        drawCentered(graphics, professionText(), 256, 151, 170, INK);
        drawCentered(graphics, text("profession.life.fixed"), 256, 174, 170, MUTED);
        graphics.drawWordWrap(font, text("profession.life.summary"), 162, 210, 188, MUTED);
        drawFitted(graphics, text("profession.life.details_title"), 376, 89, 144, INK);
        graphics.hLine(376, 520, 101, RULE);
        graphics.drawWordWrap(font, Component.translatable("gui.traveler.profession.life.details", professionText()),
                376, 109, 142, MUTED);
        graphics.drawWordWrap(font, text("worksite.framework"), 376, 208, 142, MUTED);
    }

    private void renderChefSkillsPage(GuiGraphics graphics) {
        var settings = kitchenSettings();
        var site = boundKitchen();
        drawFitted(graphics, showingMeals ? cookingListTitle(settings) : text("chef.title"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        if (!showingMeals) {
            drawFitted(graphics, text(kitchenState == null ? "chef.loading"
                    : kitchenDraft() ? "chef.draft" : site == null ? "chef.unbound" : "chef.bound"), 158, 107, 196, MUTED);
            renderKitchenPoints(graphics, settings);
        } else {
            renderCookingChoices(graphics, settings);
        }
        drawFitted(graphics, text("worksite.status." + menu.getWorkStatus().name().toLowerCase(Locale.ROOT)),
                376, 230, 144, INK);
        if (site != null) drawFitted(graphics, Component.literal(site.dimension().getPath()), 376, 244, 144, MUTED);
    }

    private void renderCookingChoices(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        drawRounded(graphics, 158, 103, 196, 15, mealSearch != null && mealSearch.isFocused() ? 0xFFF2DFAC : 0xFFE6D4B0);
        if (mealSearch != null) mealSearch.render(graphics, -1, -1, 0);
        int start = mealPage * mealChoices.length;
        for (int i = 0; i < mealChoices.length && start + i < mealResults.size(); i++) {
            var item = BuiltInRegistries.ITEM.get(mealResults.get(start + i));
            graphics.renderItem(item.getDefaultInstance(), 159, 121 + i * 20);
        }
        if (mealResults.isEmpty()) {
            drawCentered(graphics, text(cookingChoices.isEmpty() ? "chef.meals.none" : "chef.meals.no_match"), 256, 172, 192, MUTED);
        }
        drawCentered(graphics, Component.literal((mealPage + 1) + " / " + mealPages()), 256, 248, 146, INK);
        drawFitted(graphics, text("chef.meals.selected"), 376, 88, 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        if (settings.cookedMeals().isEmpty()) {
            graphics.drawWordWrap(font, text("chef.meals.empty"), 376, 110, 144, MUTED);
        }
    }

    private void renderKitchenPoints(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        drawFitted(graphics, text("worksite.inputs"), 158, 119, 94, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_INPUTS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 158, y - 2, 94, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < settings.inputs().size()) {
                BlockPos pos = settings.inputs().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        161, y, 68, MUTED);
            }
        }
        drawFitted(graphics, text("worksite.kitchen"), 258, 119, 96, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_PROCESSORS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 258, y - 2, 96, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < settings.processors().size()) {
                BlockPos pos = settings.processors().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        261, y, 72, MUTED);
            }
        }
        drawFitted(graphics, text("chef.output"), 376, 109, 144, INK);
        drawRounded(graphics, 376, 126, 144, 20, 0x55BEA47A);
        BlockPos output = kitchenState != null && kitchenState.storage() != null
                ? kitchenState.storage() : settings.mealOutput();
        drawFitted(graphics, output == null ? text("chef.not_set")
                : Component.literal(output.getX() + ", " + output.getY() + ", " + output.getZ()),
                381, 132, 134, MUTED);
        graphics.drawWordWrap(font, text("chef.selection_hint"), 376, 172, 144, MUTED);
    }

    private void renderBlacksmithSkillsPage(GuiGraphics graphics) {
        var settings = blacksmithSettings();
        var site = boundBlacksmith();
        drawFitted(graphics, text(showingSmeltList ? "smith.smelt.title"
                : showingSmelters ? "smith.smelters_title" : "smith.title"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        if (showingSmeltList) {
            renderSmeltChoices(graphics, settings);
        } else {
            drawFitted(graphics, text(smithState == null ? "smith.loading"
                    : blacksmithDraft() ? "smith.draft" : site == null ? "smith.unbound" : "smith.bound"),
                    158, 107, 196, MUTED);
            if (showingSmelters) renderSmithSmelterList(graphics, settings);
            else renderBlacksmithPoints(graphics, settings);
            drawFitted(graphics, text("smith.threshold"), 376, 104, 144, INK);
            drawCentered(graphics, Component.translatable("gui.traveler.smith.threshold_value", settings.repairThreshold()),
                    448, 124, 96, INK);
            graphics.drawWordWrap(font, text(showingSmelters ? "smith.smelters_hint" : "smith.threshold_hint"),
                    376, 145, 142, MUTED);
            BlockPos storage = blacksmithDraft() && smithState != null ? smithState.storage()
                    : site == null ? null : site.storage();
            BlockPos workplace = blacksmithDraft() && smithState != null ? smithState.workplace()
                    : site == null ? null : site.workplace();
            drawFitted(graphics, Component.translatable("gui.traveler.smith.storage", position(storage)), 376, 184, 144, MUTED);
            drawFitted(graphics, Component.translatable("gui.traveler.smith.workplace", position(workplace)), 376, 196, 144, MUTED);
        }
        drawFitted(graphics, text("worksite.status." + menu.getWorkStatus().name().toLowerCase(Locale.ROOT)),
                376, 230, 144, INK);
        if (site != null) drawFitted(graphics, Component.literal(site.dimension().getPath()), 376, 244, 144, MUTED);
    }

    private void renderSmithSmelterList(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        drawFitted(graphics, text("smith.smelters"), 158, 119, 196, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_SMELTERS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 158, y - 2, 196, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < settings.smelters().size()) {
                BlockPos pos = settings.smelters().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        161, y, 170, MUTED);
            }
        }
    }

    private void renderSmeltChoices(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        drawRounded(graphics, 158, 103, 196, 15, smeltSearch != null && smeltSearch.isFocused() ? 0xFFF2DFAC : 0xFFE6D4B0);
        if (smeltSearch != null) smeltSearch.render(graphics, -1, -1, 0);
        int start = smeltPage * smeltChoices.length;
        for (int i = 0; i < smeltChoices.length && start + i < smeltResults.size(); i++) {
            var item = BuiltInRegistries.ITEM.get(smeltResults.get(start + i));
            graphics.renderItem(item.getDefaultInstance(), 159, 121 + i * 20);
        }
        if (smeltResults.isEmpty()) {
            drawCentered(graphics, text(smeltChoiceList.isEmpty() ? "smith.smelt.none" : "smith.smelt.no_match"), 256, 172, 192, MUTED);
        }
        drawCentered(graphics, Component.literal((smeltPage + 1) + " / " + smeltPages()), 256, 248, 146, INK);
        drawFitted(graphics, text("smith.smelt.selected"), 376, 88, 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        if (settings.smeltItems().isEmpty()) {
            graphics.drawWordWrap(font, text("smith.smelt.empty"), 376, 110, 144, MUTED);
        }
    }

    private void renderBlacksmithPoints(GuiGraphics graphics, TravelerWorksiteSettings settings) {
        drawFitted(graphics, text("smith.anvils"), 158, 119, 94, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_PROCESSORS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 158, y - 2, 94, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < settings.processors().size()) {
                BlockPos pos = settings.processors().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        161, y, 68, MUTED);
            }
        }
        drawFitted(graphics, text("smith.inputs"), 258, 119, 96, INK);
        for (int i = 0; i < TravelerWorksiteSettings.MAX_INPUTS; i++) {
            int y = 132 + i * 13;
            drawRounded(graphics, 258, y - 2, 96, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            if (i < settings.inputs().size()) {
                BlockPos pos = settings.inputs().get(i);
                drawFitted(graphics, Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ()),
                        261, y, 72, MUTED);
            }
        }
    }

    private static Component position(@Nullable BlockPos pos) {
        return pos == null ? text("worksite.unset")
                : Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
    }

    private void renderRanchSkillsPage(GuiGraphics graphics) {
        drawFitted(graphics, text("ranch.title"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        var site = boundRanch();
        String state = ranchState == null ? "ranch.loading" : site == null ? "ranch.unbound"
                : !ranchState.token().equals(TravelerWorksiteNetwork.NO_TOKEN) ? "ranch.draft"
                : "ranch.autosave";
        drawFitted(graphics, text(state), 158, 109, 196, site == null ? MUTED : INK);
        drawFitted(graphics, text("worksite.animals"), 162, 126, 82, INK);
        drawCentered(graphics, text("worksite.target"), 302, 126, 74, MUTED);
        for (int i = 0; i < Animal.values().length; i++) {
            int y = 138 + i * 30;
            drawRounded(graphics, 158, y, 196, 22, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
            AnimalRule rule = ranchRule(i);
            drawCentered(graphics, Component.literal(Integer.toString(rule.target())), 302, y + 6, 40, INK);
        }
        drawFitted(graphics, text("ranch.range"), 158, 267, 196, MUTED);
        drawFitted(graphics, text("ranch.details_title"), 376, 89, 144, INK);
        graphics.hLine(376, 520, 101, RULE);
        graphics.drawWordWrap(font, text("ranch.rules_hint"), 376, 109, 142, MUTED);
        drawFitted(graphics, text("worksite.status." + menu.getWorkStatus().name().toLowerCase(Locale.ROOT)),
                376, 242, 144, INK);
    }

    private void renderProfessionCatalog(GuiGraphics graphics, int mouseX, int mouseY) {
        drawFitted(graphics, text("profession.catalog"), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        boolean canChange = canChangeProfession();
        int localMouseX = mouseX - leftPos;
        int localMouseY = mouseY - topPos;
        renderProfessionSection(graphics, COMBAT_PROFESSIONS, COMBAT_CARD_Y, "profession.catalog.combat",
                localMouseX, localMouseY, canChange);
        renderProfessionSection(graphics, LIFE_PROFESSIONS, LIFE_CARD_Y, "profession.catalog.life",
                localMouseX, localMouseY, canChange);
        drawFitted(graphics, text("profession.catalog.details_title"), 376, 89, 144, INK);
        graphics.hLine(376, 520, 101, RULE);
        graphics.drawWordWrap(font, text("profession.catalog.details"), 376, 109, 142, MUTED);
        graphics.drawWordWrap(font, text("profession.catalog.no_token"), 376, 210, 142, INK);
        drawCentered(graphics, canChange ? text("profession.catalog.select") : professionUnavailableMessage(), 256, 275, 196,
                canChange ? MUTED : 0xFF95452F);
    }

    private void renderProfessionSection(GuiGraphics graphics, Profession[] professions, int y, String heading,
            int mouseX, int mouseY, boolean enabled) {
        drawFitted(graphics, text(heading), PROFESSION_CARD_X, y - 12, PROFESSION_SECTION_WIDTH, INK);
        int width = professionCardWidth(professions);
        for (int i = 0; i < professions.length; i++) {
            int x = professionCardX(professions, i);
            int cardY = y + i / professionColumns(professions) * (PROFESSION_CARD_HEIGHT + PROFESSION_CARD_GAP);
            renderProfessionCard(graphics, professions[i], x, cardY, width,
                    inside(mouseX, mouseY, x, cardY, width, PROFESSION_CARD_HEIGHT), enabled);
        }
    }

    private static int professionColumns(Profession[] professions) {
        return professions.length > 6 ? 4 : 3;
    }

    private static int professionCardWidth(Profession[] professions) {
        int columns = professionColumns(professions);
        return (PROFESSION_SECTION_WIDTH - PROFESSION_CARD_GAP * (columns - 1)) / columns;
    }

    private static int professionCardX(Profession[] professions, int index) {
        int width = professionCardWidth(professions);
        int columns = professionColumns(professions);
        int rowCount = Math.min(columns, professions.length - index / columns * columns);
        int rowWidth = rowCount * width + (rowCount - 1) * PROFESSION_CARD_GAP;
        return PROFESSION_CARD_X + (PROFESSION_SECTION_WIDTH - rowWidth) / 2
                + index % columns * (width + PROFESSION_CARD_GAP);
    }

    @Nullable
    private static Profession professionAt(double mouseX, double mouseY, Profession[] professions, int y) {
        int width = professionCardWidth(professions);
        for (int i = 0; i < professions.length; i++) {
            if (inside(mouseX, mouseY, professionCardX(professions, i),
                    y + i / professionColumns(professions) * (PROFESSION_CARD_HEIGHT + PROFESSION_CARD_GAP), width, PROFESSION_CARD_HEIGHT)) {
                return professions[i];
            }
        }
        return null;
    }

    private void renderProfessionCard(GuiGraphics graphics, Profession profession, int x, int y, int width,
            boolean hovered, boolean enabled) {
        int border = hovered && enabled ? 0xFFC3A05E : BORDER;
        drawRounded(graphics, x, y, width, PROFESSION_CARD_HEIGHT, border);
        drawRounded(graphics, x + 1, y + 1, width - 2, PROFESSION_CARD_HEIGHT - 2,
                hovered && enabled ? 0xFFF2DFAC : 0xFFE6D4B0);
        renderProfessionIcon(graphics, profession, x + (width - 16) / 2, y + 2, 16);
        drawCentered(graphics, text("profession." + profession.id()), x + width / 2, y + 20, width - 6,
                enabled ? INK : MUTED);
    }

    private void renderProfessionIcon(GuiGraphics graphics, Profession profession, int x, int y, int size) {
        ItemStack item = new ItemStack(switch (profession) {
            case WARRIOR -> Items.NETHERITE_SWORD;
            case RANGER -> Items.BOW;
            case BERSERKER -> Items.NETHERITE_AXE;
            case NECROMANCER -> Items.WITHER_SKELETON_SKULL;
            case FROST_MAGE -> Items.PACKED_ICE;
            case FARMER -> Items.WHEAT;
            case FISHER -> Items.FISHING_ROD;
            case LUMBERJACK -> Items.IRON_AXE;
            case RANCHER -> Items.SHEARS;
            case CHEF -> Items.COOKED_BEEF;
            case BLACKSMITH -> Items.ANVIL;
            case ALCHEMIST -> Items.BREWING_STAND;
            default -> Items.BOOK;
        });
        graphics.renderItem(item, x + (size - 16) / 2, y + (size - 16) / 2);
    }

    private void renderProfessionConfirmation(GuiGraphics graphics, int mouseX, int mouseY) {
        if (pendingProfession == null) {
            return;
        }
        graphics.fill(0, 0, imageWidth, imageHeight, 0x99000000);
        drawPanel(graphics, 126, 108, 292, 101);
        drawCentered(graphics, text("profession.confirm.title"), 272, 118, 274, INK);
        TravelerEntity traveler = menu.getTraveler();
        Component prompt = Component.translatable("gui.traveler.profession.confirm.message",
                traveler == null ? Component.translatable("entity.traveler.traveler") : traveler.getDisplayName(),
                text("profession." + pendingProfession.id()));
        graphics.drawWordWrap(font, prompt, 138, 140, 268, INK);
        int localMouseX = mouseX - leftPos;
        int localMouseY = mouseY - topPos;
        drawProfessionButton(graphics, PROFESSION_CONFIRM_X, text("profession.confirm.accept"),
                inside(localMouseX, localMouseY, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17));
        drawProfessionButton(graphics, PROFESSION_CANCEL_X, text("profession.confirm.cancel"),
                inside(localMouseX, localMouseY, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17));
    }

    private void drawProfessionButton(GuiGraphics graphics, int x, Component label, boolean hovered) {
        drawRounded(graphics, x, PROFESSION_BUTTON_Y, 76, 17, hovered ? 0xFFC3A05E : BORDER);
        drawRounded(graphics, x + 1, PROFESSION_BUTTON_Y + 1, 74, 15, hovered ? 0xFFF2DFAC : 0xFFE0CAA2);
        drawCentered(graphics, label, x + 38, PROFESSION_BUTTON_Y + 4, 70, INK);
    }

    private void renderDismissConfirmation(GuiGraphics graphics, int mouseX, int mouseY) {
        Component name = dismissTargetName();
        if (name == null) {
            dismissTarget = null;
            return;
        }
        graphics.fill(0, 0, imageWidth, imageHeight, 0x99000000);
        drawPanel(graphics, 126, 108, 292, 101);
        drawCentered(graphics, text("roster.dismiss.title"), 272, 118, 274, INK);
        // Two fixed lines: the question stays on one line and the consequence on the next.
        drawFitted(graphics, Component.translatable("gui.traveler.roster.dismiss.message", name),
                138, 140, 268, INK);
        drawFitted(graphics, text("roster.dismiss.detail"), 138, 154, 268, MUTED);
        int localMouseX = mouseX - leftPos;
        int localMouseY = mouseY - topPos;
        drawProfessionButton(graphics, PROFESSION_CONFIRM_X, text("roster.dismiss.accept"),
                inside(localMouseX, localMouseY, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17));
        drawProfessionButton(graphics, PROFESSION_CANCEL_X, text("roster.dismiss.cancel"),
                inside(localMouseX, localMouseY, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17));
    }

    /** Display name of the companion pending dismissal, or null when it is gone. */
    @Nullable
    private Component dismissTargetName() {
        if (dismissTarget == null) {
            return null;
        }
        if (selectedTab == TAB_ROSTER) {
            TravelerRoster.Entry entry = selectedRosterEntry();
            return entry != null && entry.characterId().equals(dismissTarget) ? entry.name() : null;
        }
        TravelerEntity traveler = menu.getTraveler();
        return traveler != null && traveler.getCharacterId().filter(dismissTarget::equals).isPresent()
                ? traveler.getDisplayName() : null;
    }

    private boolean canChangeProfession() {
        TravelerEntity traveler = menu.getTraveler();
        return selectedTab == TAB_SKILLS && menu.getProfession() == Profession.NONE
                && traveler != null && minecraft.player != null && traveler.canManage(minecraft.player);
    }

    private Component professionUnavailableMessage() {
        TravelerEntity traveler = menu.getTraveler();
        if (traveler == null || !traveler.isAlive() || traveler.isRemoved()) {
            return text("unavailable");
        }
        if (menu.getProfession() != Profession.NONE) {
            return Component.translatable("message.traveler.profession_already_set");
        }
        if (minecraft.player == null || !traveler.isOwnedBy(minecraft.player)) {
            return Component.translatable("message.traveler.not_owner");
        }
        return withinEditRange(traveler) ? text("profession.catalog.unavailable") : text("behavior.too_far");
    }

    private void updateProfessionState() {
        Profession profession = menu.getProfession();
        if (displayedProfession != profession) {
            displayedProfession = profession;
            selectedSkill = 0;
            skillFirstRow = 0;
            skillDetailFirstLine = 0;
            cancelProfessionChange();
        }
        if (pendingProfession != null && !canChangeProfession()) {
            cancelProfessionChange();
        }
        if (renaming && (selectedTab != TAB_ROLE || menu.isRosterOnly() || menu.getTraveler() == null)) {
            closeRename();
        }
        if (biographyOpen && (selectedTab != TAB_ROLE || menu.isRosterOnly() || menu.getTraveler() == null)) {
            biographyOpen = false;
        }
    }

    private void confirmProfessionChange() {
        Profession profession = pendingProfession;
        if (profession == null) {
            return;
        }
        cancelProfessionChange();
        if (!canChangeProfession() || minecraft.gameMode == null) {
            showScreenMessage(professionUnavailableMessage());
            return;
        }
        int command = switch (profession) {
            case WARRIOR -> TravelerMenu.CHANGE_TO_WARRIOR;
            case RANGER -> TravelerMenu.CHANGE_TO_RANGER;
            case BERSERKER -> TravelerMenu.CHANGE_TO_BERSERKER;
            case NECROMANCER -> TravelerMenu.CHANGE_TO_NECROMANCER;
            case FROST_MAGE -> TravelerMenu.CHANGE_TO_FROST_MAGE;
            case FARMER -> TravelerMenu.CHANGE_TO_FARMER;
            case FISHER -> TravelerMenu.CHANGE_TO_FISHER;
            case LUMBERJACK -> TravelerMenu.CHANGE_TO_LUMBERJACK;
            case RANCHER -> TravelerMenu.CHANGE_TO_RANCHER;
            case CHEF -> TravelerMenu.CHANGE_TO_CHEF;
            case BLACKSMITH -> TravelerMenu.CHANGE_TO_BLACKSMITH;
            case ALCHEMIST -> TravelerMenu.CHANGE_TO_ALCHEMIST;
            default -> -1;
        };
        if (command >= 0) {
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId, command);
        }
    }

    private void cancelProfessionChange() {
        pendingProfession = null;
    }

    private int unlockedSkillCount() {
        if (menu.getTraveler() == null) {
            return 0;
        }
        Profession profession = menu.getProfession();
        if (profession == Profession.NECROMANCER) {
            int count = 0;
            while (count < NECROMANCER_ABILITIES.length
                    && menu.getProfessionLevel() >= NECROMANCER_ABILITIES[count].unlockLevel()) {
                count++;
            }
            return count;
        }
        if (profession == Profession.FROST_MAGE) {
            int count = 0;
            while (count < FROST_MAGE_ABILITIES.length
                    && menu.getProfessionLevel() >= FROST_MAGE_ABILITIES[count].unlockLevel()) {
                count++;
            }
            return count;
        }
        if (profession == Profession.BERSERKER) {
            int count = 0;
            while (count < BERSERKER_ABILITIES.length
                    && menu.getProfessionLevel() >= BERSERKER_ABILITIES[count].unlockLevel()) {
                count++;
            }
            return count;
        }
        if (profession != Profession.WARRIOR && profession != Profession.RANGER) {
            return 0;
        }
        int[] unlockLevels = profession == Profession.RANGER ? RANGER_SKILL_UNLOCK_LEVELS : SKILL_UNLOCK_LEVELS;
        int count = 0;
        while (count < unlockLevels.length && menu.getProfessionLevel() >= unlockLevels[count]) {
            count++;
        }
        return count;
    }

    private Component skillKind(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            return text(switch (NECROMANCER_ABILITIES[skill].kind()) {
                case PASSIVE -> "skills.passive";
                case ACTIVE -> "skills.active";
                case ULTIMATE -> "skills.necromancer.ultimate";
            });
        }
        if (menu.getProfession() == Profession.FROST_MAGE) {
            return text(switch (FROST_MAGE_ABILITIES[skill].kind()) {
                case PASSIVE -> "skills.passive";
                case ACTIVE -> "skills.active";
                case ULTIMATE -> "skills.frost_mage.ultimate";
            });
        }
        return text(isActiveSkill(skill) ? "skills.active" : "skills.passive");
    }

    private Component frostMageSummary(FrostMageAbility ability) {
        if (ability.kind() == FrostMageAbility.Kind.PASSIVE) {
            return text("skills.frost_mage." + ability.id() + ".summary");
        }
        return Component.translatable("gui.traveler.skills.frost_mage.cost",
                ability.manaCost(), ability.cooldownSeconds());
    }

    private Component necromancerSummary(NecromancerAbility ability) {
        if (ability.kind() == NecromancerAbility.Kind.PASSIVE) {
            return text("skills.necromancer." + ability.id() + ".summary");
        }
        return Component.translatable(ability == NecromancerAbility.UNDEAD_SERVANTS
                ? "gui.traveler.skills.necromancer.per_unit" : "gui.traveler.skills.necromancer.cost",
                ability.manaCost(), ability.cooldownSeconds());
    }

    private int skillUnlockLevel(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) return NECROMANCER_ABILITIES[skill].unlockLevel();
        if (menu.getProfession() == Profession.FROST_MAGE) return FROST_MAGE_ABILITIES[skill].unlockLevel();
        return menu.getProfession() == Profession.BERSERKER ? BERSERKER_ABILITIES[skill].unlockLevel()
                : (menu.getProfession() == Profession.RANGER ? RANGER_SKILL_UNLOCK_LEVELS : SKILL_UNLOCK_LEVELS)[skill];
    }

    private boolean isPassiveSkill(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            return NECROMANCER_ABILITIES[skill].kind() == NecromancerAbility.Kind.PASSIVE;
        }
        if (menu.getProfession() == Profession.FROST_MAGE) {
            return FROST_MAGE_ABILITIES[skill].kind() == FrostMageAbility.Kind.PASSIVE;
        }
        if (menu.getProfession() == Profession.BERSERKER) {
            return !BERSERKER_ABILITIES[skill].isActive();
        }
        return !isActiveSkill(skill);
    }

    private boolean isActiveSkill(int skill) {
        if (menu.getProfession() == Profession.BERSERKER) {
            return BERSERKER_ABILITIES[skill].isActive();
        }
        if (menu.getProfession() == Profession.RANGER) {
            return skill == 0 || skill == 4 || skill == 8 || skill == 11 || skill == 13 || skill == 17;
        }
        return skill == 0 || skill == 5 || skill == 8 || skill == 11 || skill == 13 || skill == 17;
    }

    private ItemStack skillIcon(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            return new ItemStack(switch (NECROMANCER_ABILITIES[skill]) {
                case UNDEAD_SERVANTS -> Items.ZOMBIE_HEAD;
                case UNDEAD_PACT -> Items.WRITABLE_BOOK;
                case SOUL_DRAIN -> Items.SOUL_LANTERN;
                case BONE_ARMOR -> Items.LEATHER_CHESTPLATE;
                case PLAGUE_SWARM -> Items.FERMENTED_SPIDER_EYE;
                case BLOOD_AFFINITY -> Items.REDSTONE;
                case CARRION_BAIT -> Items.ROTTEN_FLESH;
                case SPREADING_DEATH -> Items.WITHER_ROSE;
                case BLOOD_SIPHON -> Items.WEEPING_VINES;
                case UNDEAD_ELITE -> Items.IRON_CHESTPLATE;
                case BLOOD_RESONANCE -> Items.REDSTONE_BLOCK;
                case BLOOD_RAIN -> Items.NETHER_WART;
                case SOUL_HARVEST -> Items.SOUL_CAMPFIRE;
                case BONE_PRISON -> Items.BONE_BLOCK;
                case IMMORTAL_LEGION -> Items.DIAMOND_CHESTPLATE;
                case SEPSIS -> Items.POISONOUS_POTATO;
                case NETHER_COMMANDER -> Items.WITHER_SKELETON_SKULL;
                case RETURN_OF_THE_DEAD -> Items.TOTEM_OF_UNDYING;
            });
        }
        if (menu.getProfession() == Profession.FROST_MAGE) {
            return new ItemStack(switch (FROST_MAGE_ABILITIES[skill]) {
                case FROST_MARK -> Items.SNOWBALL;
                case ICE_CONE -> Items.PRISMARINE_SHARD;
                case CHILL_SPREAD -> Items.POWDER_SNOW_BUCKET;
                case ICE_CRYSTAL_ECHO -> Items.AMETHYST_SHARD;
                case FROST_MASTERY -> Items.PACKED_ICE;
                case FROST_TOMB -> Items.BLUE_ICE;
                case CHILL_PENETRATION -> Items.POINTED_DRIPSTONE;
                case SHATTER_AFTERMATH -> Items.GLASS;
                case ICE_LANCE -> Items.PRISMARINE_CRYSTALS;
                case FROST_FOCUS -> Items.AMETHYST_CLUSTER;
                case FROST_CORE -> Items.HEART_OF_THE_SEA;
                case BLIZZARD -> Items.POWDER_SNOW_BUCKET;
                case DEEP_CHILL -> Items.BLUE_ICE;
                case ICE_SPIKES -> Items.POINTED_DRIPSTONE;
                case FREEZE_CONDUCTION -> Items.LIGHTNING_ROD;
                case PERMAFROST_FIELD -> Items.ICE;
                case ETERNAL_FROST_ECHO -> Items.ECHO_SHARD;
                case GLACIER_SHATTER -> Items.DIAMOND_BLOCK;
            });
        }
        if (menu.getProfession() == Profession.BERSERKER) {
            return new ItemStack(switch (skill) {
                case 0 -> Items.IRON_SWORD;
                case 1 -> Items.DIAMOND_SWORD;
                case 2 -> Items.LEATHER_BOOTS;
                case 3 -> Items.IRON_CHESTPLATE;
                case 4 -> Items.REDSTONE;
                case 5 -> Items.IRON_AXE;
                case 6 -> Items.GOLDEN_SWORD;
                case 7 -> Items.SHIELD;
                case 8 -> Items.GOAT_HORN;
                case 9 -> Items.DIAMOND_CHESTPLATE;
                case 10 -> Items.TOTEM_OF_UNDYING;
                case 11 -> Items.NETHER_STAR;
                case 12 -> Items.FLINT;
                case 13 -> Items.DIAMOND_AXE;
                case 14 -> Items.CLOCK;
                case 15 -> Items.RABBIT_FOOT;
                case 16 -> Items.NETHERITE_CHESTPLATE;
                default -> Items.NETHERITE_SWORD;
            });
        }
        if (menu.getProfession() == Profession.RANGER) {
            return new ItemStack(switch (skill) {
                case 0 -> Items.ARROW;
                case 1 -> Items.BOW;
                case 2 -> Items.FEATHER;
                case 3 -> Items.FLINT;
                case 4 -> Items.CROSSBOW;
                case 5 -> Items.PHANTOM_MEMBRANE;
                case 6 -> Items.TARGET;
                case 7 -> Items.ENDER_EYE;
                case 8 -> Items.SPECTRAL_ARROW;
                case 9 -> Items.IRON_PICKAXE;
                case 10 -> Items.TRIPWIRE_HOOK;
                case 11 -> Items.TIPPED_ARROW;
                case 12 -> Items.STRING;
                case 14 -> Items.TARGET;
                case 15 -> Items.SPIDER_EYE;
                case 16 -> Items.TOTEM_OF_UNDYING;
                case 17 -> Items.TRIDENT;
                default -> Items.CROSSBOW;
            });
        }
        return new ItemStack(switch (skill) {
            case 0 -> Items.DIAMOND_SWORD;
            case 1 -> Items.IRON_SWORD;
            case 2 -> Items.LEATHER_BOOTS;
            case 3 -> Items.IRON_CHESTPLATE;
            case 4 -> Items.SHIELD;
            case 5 -> Items.IRON_AXE;
            case 6 -> Items.GOLDEN_SWORD;
            case 7 -> Items.DIAMOND_CHESTPLATE;
            case 8 -> Items.IRON_PICKAXE;
            case 9 -> Items.ARROW;
            case 10 -> Items.TOTEM_OF_UNDYING;
            case 11 -> Items.NETHERITE_SWORD;
            case 12 -> Items.DIAMOND_AXE;
            case 13 -> Items.NETHERITE_BOOTS;
            case 14 -> Items.SWEET_BERRIES;
            case 15 -> Items.TRIPWIRE_HOOK;
            case 16 -> Items.NETHERITE_AXE;
            default -> Items.POINTED_DRIPSTONE;
        });
    }

    private Component skillTitle(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            return text("skills.necromancer." + NECROMANCER_ABILITIES[skill].id() + ".title");
        }
        if (menu.getProfession() == Profession.FROST_MAGE) {
            return text("skills.frost_mage." + FROST_MAGE_ABILITIES[skill].id() + ".title");
        }
        if (menu.getProfession() == Profession.BERSERKER) {
            return text("skills.berserker." + BERSERKER_ABILITIES[skill].id() + ".title");
        }
        if (menu.getProfession() == Profession.RANGER) {
            return text("skills.card." + switch (skill) {
                case 0 -> "ricochet";
                case 1 -> menu.getProfessionLevel() >= 11 ? "string_awakening_replaced" : "string_awakening";
                case 2 -> "wind_step";
                case 3 -> "sharp_arrowhead";
                case 4 -> "aerial_shot";
                case 5 -> "aerial_momentum";
                case 6 -> "bullseye";
                case 7 -> "ranger_intuition";
                case 8 -> "piercing_arrow";
                case 9 -> "armor_insight";
                case 10 -> "swift_reload";
                case 11 -> "arrow_rain";
                case 12 -> "full_draw";
                case 13 -> "hunter_shot";
                case 14 -> "weakpoint_insight";
                case 15 -> "fatal_precision";
                case 16 -> "not_dead";
                default -> "skystrike";
            });
        }
        return text("skills.card." + switch (skill) {
            case 0 -> "whirlwind";
            case 1 -> "training";
            case 2 -> "marching";
            case 3 -> "robust";
            case 4 -> "specialization";
            case 5 -> "brutal";
            case 6 -> "lightning";
            case 7 -> "armor";
            case 8 -> "armor_break";
            case 9 -> "precision_strike";
            case 10 -> "indomitable";
            case 11 -> "grandmaster";
            case 12 -> "melee_mastery";
            case 13 -> "war_stomp";
            case 14 -> "fire_oil";
            case 15 -> "attack_chain";
            case 16 -> "advanced_melee_mastery";
            default -> "earthshatter";
        });
    }

    /**
     * Skill text stays to what the ability does, how hard it hits and when it fires. Cooldown,
     * mount rules, growth tables and implementation notes live in the design documents instead.
     */
    private Component skillDescription(int skill) {
        if (menu.getProfession() == Profession.NECROMANCER) {
            return text("skills.necromancer." + NECROMANCER_ABILITIES[skill].id() + ".hint");
        }
        if (menu.getProfession() == Profession.FROST_MAGE) {
            return text("skills.frost_mage." + FROST_MAGE_ABILITIES[skill].id() + ".hint");
        }
        if (menu.getProfession() == Profession.BERSERKER) {
            return text("skills.berserker." + BERSERKER_ABILITIES[skill].id() + ".hint");
        }
        if (menu.getProfession() == Profession.RANGER) {
            return text("skills.ranger." + switch (skill) {
                case 0 -> "ricochet.hint";
                case 1 -> menu.getProfessionLevel() >= 11 ? "string_awakening.replaced_hint" : "string_awakening.hint";
                case 2 -> "wind_step.hint";
                case 3 -> "sharp_arrowhead.hint";
                case 4 -> "aerial_shot.hint";
                case 5 -> "aerial_momentum.hint";
                case 6 -> "bullseye.hint";
                case 7 -> "ranger_intuition.hint";
                case 8 -> "piercing_arrow.hint";
                case 9 -> "armor_insight.hint";
                case 10 -> "swift_reload.hint";
                case 11 -> "arrow_rain.hint";
                case 12 -> "full_draw.hint";
                case 13 -> "hunter_shot.hint";
                case 14 -> "weakpoint_insight.hint";
                case 15 -> "fatal_precision.hint";
                case 16 -> "not_dead.hint";
                default -> "skystrike.hint";
            });
        }
        return text("skills." + switch (skill) {
            case 0 -> "whirlwind.hint";
            case 1 -> "combat_training";
            case 2 -> "marching_step";
            case 3 -> "robust_physique";
            case 4 -> "warrior_specialization";
            case 5 -> "brutal_strike.hint";
            case 6 -> "lightning_strike";
            case 7 -> "armor_specialization";
            case 8 -> "armor_break.hint";
            case 9 -> "precision_strike";
            case 10 -> "indomitable.hint";
            case 11 -> "grandmaster.hint";
            case 12 -> "melee_mastery";
            case 13 -> "war_stomp.hint";
            case 14 -> "fire_oil.hint";
            case 15 -> "attack_chain.hint";
            case 16 -> "advanced_melee_mastery";
            default -> "earthshatter.hint";
        });
    }

    private void renderRosterPage(GuiGraphics graphics, @Nullable TravelerRoster.Entry selected) {
        List<TravelerRoster.Entry> entries = menu.getRosterEntries();
        drawFitted(graphics, Component.translatable("gui.traveler.overview.count", entries.size()), 158, 88, 196, INK);
        graphics.hLine(158, 354, 100, RULE);
        if (entries.isEmpty()) {
            graphics.drawWordWrap(font, text("overview.empty"), 162, 113, 184, MUTED);
        }
        enableLocalScissor(graphics, ROSTER_X, ROSTER_Y, ROSTER_VIEW_WIDTH, ROSTER_VIEW_HEIGHT);
        for (int index = 0; index < entries.size(); index++) {
            TravelerRoster.Entry entry = entries.get(index);
            int x = ROSTER_X + index % ROSTER_COLUMNS * ROSTER_COLUMN_STEP;
            int y = ROSTER_Y + index / ROSTER_COLUMNS * ROSTER_ROW_STEP - rosterScrollOffset();
            if (y + ROSTER_CARD_HEIGHT <= ROSTER_Y || y >= ROSTER_Y + ROSTER_VIEW_HEIGHT) {
                continue;
            }
            boolean isSelected = selected != null && selected.characterId().equals(entry.characterId());
            drawRounded(graphics, x, y, ROSTER_CARD_WIDTH, ROSTER_CARD_HEIGHT,
                    isSelected ? 0xFFAF812C : BORDER);
            drawRounded(graphics, x + 1, y + 1, ROSTER_CARD_WIDTH - 2, ROSTER_CARD_HEIGHT - 2,
                    isSelected ? 0xFFF3DFAC : 0xFFE4D2AF);
            TravelerEntity entity = loadedEntryEntity(entry);
            enableLocalScissor(graphics, x + 2, y + 2, ROSTER_CARD_WIDTH - 4, 44);
            if (entity != null) {
                renderCardEntity(graphics, entity, x + 32, y + 28);
            } else {
                renderSkinHead(graphics, entry, x + 20, y + 10, 24);
            }
            graphics.disableScissor();
            drawCentered(graphics, entry.name(), x + 32, y + 49, 58, INK);
            drawCentered(graphics, text("overview.status." + entry.status().name().toLowerCase(Locale.ROOT)),
                    x + 32, y + 62, 58, entry.status() == TravelerRoster.Status.DEAD ? 0xFF95452F : MUTED);
        }
        graphics.disableScissor();
        double maxScroll = maxRosterScroll();
        if (maxScroll > 0.0) {
            drawRounded(graphics, 352, ROSTER_Y, 3, ROSTER_VIEW_HEIGHT, 0xFFCFB98E);
            int thumb = Math.max(18, (int) (ROSTER_VIEW_HEIGHT * ROSTER_VIEW_HEIGHT / (ROSTER_VIEW_HEIGHT + maxScroll)));
            int y = ROSTER_Y + (int) ((ROSTER_VIEW_HEIGHT - thumb) * rosterScroll / maxScroll);
            drawRounded(graphics, 352, y, 3, thumb, BORDER);
        }
        if (selected != null) {
            renderRosterDetails(graphics, selected);
        }
    }

    private void renderRosterIdentity(GuiGraphics graphics, TravelerRoster.Entry entry) {
        drawFitted(graphics, entry.name(), 24, 50, 164, INK);
        drawFitted(graphics, Component.translatable("gui.traveler.overview.gender_status", text("gender." + entry.gender()),
                text("overview.status." + entry.status().name().toLowerCase(Locale.ROOT))), 24, 63, 164, MUTED);
        renderHealthBar(graphics, entry.health(), entry.maxHealth());
        Component profession = text("profession." + entry.profession());
        drawFitted(graphics, !leveledProfession(Profession.fromId(entry.profession())) ? profession
                : Component.translatable("gui.traveler.profession.level", profession, entry.level()),
                376, 50, 144, INK);
        drawFitted(graphics, Component.literal(entry.dimension().toString()), 376, 63, 144, MUTED);
    }

    private void renderHealthBar(GuiGraphics graphics, float health, float maxHealth) {
        renderResourceBar(graphics, 53, health, maxHealth, false,
                Component.translatable("gui.traveler.health", decimal(health), decimal(maxHealth)));
    }

    private void renderResourceBar(GuiGraphics graphics, int y, float current, float max, boolean mana, Component label) {
        drawRounded(graphics, 198, y, 158, 14, BORDER);
        drawRounded(graphics, 199, y + 1, 156, 12, mana ? 0xFF344761 : 0xFF73523E);
        int width = Mth.floor(154.0F * Mth.clamp(max > 0 ? current / max : 0, 0.0F, 1.0F));
        if (width > 0) {
            graphics.fillGradient(200, y + 2, 200 + width, y + 12,
                    mana ? 0xFF467EBD : 0xFFC55F43, mana ? 0xFF305A95 : 0xFFA54332);
        }
        drawCentered(graphics, label, 277, y + 3, 146, 0xFFFFF4DA);
    }

    private void renderRosterDetails(GuiGraphics graphics, TravelerRoster.Entry entry) {
        drawFitted(graphics, entry.name(), 376, 88, entry.status() == TravelerRoster.Status.DEAD ? 96 : 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        drawFitted(graphics, Component.translatable("gui.traveler.movement.current", text("mode." + entry.mode().toLowerCase(Locale.ROOT))),
                376, 104, 62, MUTED);
        drawRight(graphics, entry.mount() == null ? text("mount.none") : entry.mount(),
                520, 104, reviveMountButton.visible ? 58 : 74, MUTED);
        drawLocation(graphics, entry.dimension(), entry.pos());
        drawFitted(graphics, Component.translatable("gui.traveler.patrol_radius", entry.patrolRadius()), 376, 171, 108, INK);
        drawFitted(graphics, Component.translatable("gui.traveler.follow_distance", entry.followDistance(), entry.followStartDistance()),
                376, 185, 108, INK);
        if (entry.status() == TravelerRoster.Status.DEAD) {
            graphics.renderItem(new ItemStack(com.traveler.entity.TravelerRevival.revivalItem(
                    Profession.fromId(entry.profession()))), leftPos + 474, topPos + 86);
            drawFitted(graphics, revivalHint(entry), 394, 90, 76, 0xFF95452F);
        }
        drawBindingAndMount(graphics, rosterBedText(entry), rosterChairText(entry), entry.mount() == null ? text("mount.none") : entry.mount());
    }

    private void drawBehaviorPanels(GuiGraphics graphics) {
        drawPanel(graphics, 368, 82, 160, 154);
        drawPanel(graphics, 368, 242, 160, 44);
    }

    private void drawLocation(GuiGraphics graphics, ResourceLocation dimension, net.minecraft.core.BlockPos pos) {
        drawFitted(graphics, Component.translatable("gui.traveler.location.dimension", dimension.toString()), 376, 133, 144, MUTED);
        drawFitted(graphics, Component.translatable("gui.traveler.location.coordinates", pos.getX(), pos.getY(), pos.getZ()),
                376, 144, 144, MUTED);
    }

    private void drawBindingAndMount(GuiGraphics graphics, Component binding, Component chair, Component mount) {
        drawFitted(graphics, text("bindings.title"), 376, 249, 144, INK);
        drawFitted(graphics, binding, 376, 261, 144, MUTED);
        drawFitted(graphics, chair, 376, 272, 144, MUTED);
    }

    private Component rosterChairText(TravelerRoster.Entry entry) {
        if (entry.chair() == null) {
            return text("chair.unset");
        }
        return Component.translatable(entry.chair().dimension().location().equals(entry.dimension())
                        ? "gui.traveler.chair.coordinates" : "gui.traveler.chair.other_dimension",
                entry.chair().pos().getX(), entry.chair().pos().getY(), entry.chair().pos().getZ());
    }

    private Component rosterBedText(TravelerRoster.Entry entry) {
        if (entry.bed() == null) {
            return text("bed.unset");
        }
        return Component.translatable(entry.bed().dimension().location().equals(entry.dimension())
                        ? "gui.traveler.bed.coordinates" : "gui.traveler.bed.other_dimension",
                entry.bed().pos().getX(), entry.bed().pos().getY(), entry.bed().pos().getZ());
    }

    private Component rosterAnchorText(TravelerRoster.Entry entry) {
        if (entry.mode().equalsIgnoreCase("follow")) {
            return text("anchor.follow");
        }
        return entry.anchor() == null ? text("anchor.unset") : Component.translatable("gui.traveler.anchor.location",
                entry.anchor().dimension().location().toString(), entry.anchor().pos().getX(),
                entry.anchor().pos().getY(), entry.anchor().pos().getZ());
    }

    private int rosterScrollOffset() {
        return (int) Math.round(rosterScroll);
    }

    private double maxRosterScroll() {
        int rows = (menu.getRosterEntries().size() + ROSTER_COLUMNS - 1) / ROSTER_COLUMNS;
        return rows == 0 ? 0.0 : Math.max(0, (rows - 1) * ROSTER_ROW_STEP + ROSTER_CARD_HEIGHT - ROSTER_VIEW_HEIGHT);
    }

    @Nullable
    private TravelerEntity loadedEntryEntity(TravelerRoster.Entry entry) {
        return entry.status() == TravelerRoster.Status.ALIVE && minecraft.level != null && entry.entityId() >= 0
                && minecraft.level.dimension().location().equals(entry.dimension())
                && minecraft.level.getEntity(entry.entityId()) instanceof TravelerEntity traveler
                && traveler.isAlive() && !traveler.isRemoved() && minecraft.player != null
                && traveler.isOwnedBy(minecraft.player) ? traveler : null;
    }

    private void renderSkinHead(GuiGraphics graphics, TravelerRoster.Entry entry, int x, int y, int size) {
        ResourceLocation texture = entry.skinTexture();
        if (minecraft.getResourceManager().getResource(texture).isEmpty()) {
            texture = ResourceLocation.withDefaultNamespace(entry.arms().equals("slim")
                    ? "textures/entity/player/slim/alex.png" : "textures/entity/player/wide/steve.png");
        }
        graphics.blit(texture, x, y, size, size, 8.0F, 8.0F, 8, 8, 64, 64);
        graphics.blit(texture, x, y, size, size, 40.0F, 8.0F, 8, 8, 64, 64);
    }

    public boolean isPreviewing(TravelerEntity traveler) {
        return previewedTraveler == traveler;
    }

    private void renderCardEntity(GuiGraphics graphics, TravelerEntity traveler, int x, int y) {
        TravelerEntity previousPreview = previewedTraveler;
        previewedTraveler = traveler;
        float yaw = traveler.getYRot();
        float body = traveler.yBodyRot;
        float head = traveler.yHeadRot;
        float oldHead = traveler.yHeadRotO;
        traveler.setYRot(180.0F);
        traveler.yBodyRot = 180.0F;
        traveler.yHeadRot = 180.0F;
        traveler.yHeadRotO = 180.0F;
        try {
            InventoryScreen.renderEntityInInventory(graphics, x, y, 18.0F / traveler.getScale(),
                    new Vector3f(0.0F, traveler.getBbHeight() / 2.0F, 0.0F),
                    new Quaternionf().rotateZ(Mth.PI), null, traveler);
        } finally {
            previewedTraveler = previousPreview;
            traveler.setYRot(yaw);
            traveler.yBodyRot = body;
            traveler.yHeadRot = head;
            traveler.yHeadRotO = oldHead;
        }
    }

    private Component mountText(@Nullable TravelerEntity traveler) {
        return traveler == null ? text("mount.none") : traveler.getMountDescription();
    }

    private void renderScreenMessage(GuiGraphics graphics) {
        if (screenMessage != null && screenMessageTicks > 0) {
            drawRounded(graphics, 161, 77, 358, 16, 0xFFEAD8AA);
            drawCentered(graphics, screenMessage, 340, 81, 348, 0xFF95452F);
        }
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        updateProfessionState();
        if (legionOpen && --legionRefresh <= 0) {
            legionRefresh = 20;
            legionRequest(0, -1);
        }
        if (ranchSkillsPage() && --ranchRefreshTicks <= 0) refreshRanchSettings();
        if (kitchenSkillsPage() && --kitchenRefreshTicks <= 0) refreshKitchenSettings();
        if (blacksmithSkillsPage() && --smithRefreshTicks <= 0) refreshBlacksmithSettings();
        if (alchemistSkillsPage() && --alchemyRefreshTicks <= 0) refreshAlchemySettings();
        if (screenMessageTicks > 0) {
            screenMessageTicks--;
        }
    }

    private Component modeText() {
        return text("mode." + menu.getMovementMode().name().toLowerCase(Locale.ROOT));
    }

    private Component statusText() {
        TravelerCombat.Status status = menu.getCombatStatus();
        if (status != TravelerCombat.Status.IDLE) {
            return text("combat.status." + status.name().toLowerCase(Locale.ROOT));
        }
        var sleepStatus = menu.getSleepStatus();
        if (sleepStatus != com.traveler.entity.TravelerSleep.Status.INACTIVE
                && sleepStatus != com.traveler.entity.TravelerSleep.Status.DAYTIME) {
            return text("sleep.status." + sleepStatus.name().toLowerCase(Locale.ROOT));
        }
        if (menu.getMovementMode() == TravelerMovement.Mode.LEISURE) {
            var movementStatus = menu.getMovementStatus();
            if (movementStatus != TravelerMovement.Status.OWNER_OFFLINE
                    && movementStatus != TravelerMovement.Status.OWNER_OTHER_DIMENSION
                    && movementStatus != TravelerMovement.Status.OWNER_UNAVAILABLE
                    && movementStatus != TravelerMovement.Status.RETURNING) {
                return text("leisure.status." + menu.getLeisureStatus().name().toLowerCase(Locale.ROOT));
            }
        }
        return text("status." + menu.getMovementStatus().name().toLowerCase(Locale.ROOT));
    }

    private Component bedText() {
        if (menu.getBedDimensionState() == 0) {
            return text("bed.unset");
        }
        var pos = menu.getBedPosition();
        return Component.translatable(menu.getBedDimensionState() == 2 ? "gui.traveler.bed.other_dimension" : "gui.traveler.bed.coordinates",
                pos.getX(), pos.getY(), pos.getZ());
    }

    private Component chairText() {
        if (menu.getChairDimensionState() == 0) {
            return text("chair.unset");
        }
        var pos = menu.getChairPosition();
        return Component.translatable(menu.getChairDimensionState() == 2 ? "gui.traveler.chair.other_dimension" : "gui.traveler.chair.coordinates",
                pos.getX(), pos.getY(), pos.getZ());
    }

    private Component anchorText() {
        if (menu.getMovementMode() == TravelerMovement.Mode.FOLLOW) {
            return text("anchor.follow");
        }
        if (menu.getAnchorDimensionState() == 0) {
            return text("anchor.unset");
        }
        net.minecraft.core.BlockPos pos = menu.getAnchorPosition();
        return Component.translatable(menu.getAnchorDimensionState() == 2 ? "gui.traveler.anchor.other_dimension" : "gui.traveler.anchor.coordinates",
                pos.getX(), pos.getY(), pos.getZ());
    }

    private int renameButtonWidth() {
        return Math.max(18, font.width(text("rename.short")) + 6);
    }

    private int renameNameWidth() {
        return 164 - renameButtonWidth() - 4;
    }

    private int renameButtonX(Component name) {
        return 24 + Math.min(renameNameWidth(), font.width(name)) + 4;
    }

    private void openRename(TravelerEntity traveler) {
        if (traveler == null || minecraft.player == null || !withinEditRange(traveler)
                || !traveler.canManage(minecraft.player)) {
            showScreenMessage(text("behavior.too_far"));
            return;
        }
        renaming = true;
        renameField = new net.minecraft.client.gui.components.EditBox(font, 140, 148, 264, 10, text("rename.field"));
        renameField.setBordered(false);
        renameField.setTextColor(INK);
        renameField.setTextShadow(false);
        renameField.setMaxLength(com.traveler.entity.TravelerEntity.MAX_NAME_LENGTH);
        renameField.setValue(traveler.getTravelerName());
        renameField.setFocused(true);
        setFocused(renameField);
        setDragging(false);
    }

    private void closeRename() {
        renaming = false;
        if (renameField != null) {
            renameField.setFocused(false);
        }
        renameField = null;
        setFocused(null);
    }

    private void confirmRename() {
        TravelerEntity traveler = menu.getTraveler();
        String name = renameField == null ? "" : renameField.getValue().trim();
        if (minecraft != null) {
            minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                    net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
        }
        closeRename();
        if (traveler == null || minecraft.player == null || !withinEditRange(traveler)
                || !traveler.canManage(minecraft.player)) {
            showScreenMessage(text("behavior.too_far"));
            return;
        }
        if (name.isEmpty()) {
            showScreenMessage(text("rename.empty"));
            return;
        }
        if (!com.traveler.entity.TravelerEntity.isValidName(name)) {
            showScreenMessage(text("rename.too_long"));
            return;
        }
        if (!name.equals(traveler.getTravelerName())) {
            net.neoforged.neoforge.network.PacketDistributor.sendToServer(new TravelerNetwork.RenameRequest(
                    menu.containerId, traveler.getUUID(), name));
        }
    }

    private void renderRenamePopup(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.fill(0, 0, imageWidth, imageHeight, 0x99000000);
        drawPanel(graphics, 126, 108, 292, 101);
        drawCentered(graphics, text("rename.title"), 272, 118, 274, INK);
        drawFitted(graphics, text("rename.hint"), 138, 132, 268, MUTED);
        drawRounded(graphics, 137, 146, 270, 14,
                renameField != null && renameField.isFocused() ? 0xFFF2DFAC : 0xFFE6D4B0);
        if (renameField != null) {
            renameField.render(graphics, -1, -1, 0);
        }
        int localMouseX = mouseX - leftPos;
        int localMouseY = mouseY - topPos;
        drawProfessionButton(graphics, PROFESSION_CONFIRM_X, text("rename.accept"),
                inside(localMouseX, localMouseY, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17));
        drawProfessionButton(graphics, PROFESSION_CANCEL_X, text("rename.cancel"),
                inside(localMouseX, localMouseY, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17));
    }

    private Component biographyEntityName(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        if (key != null) {
            var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(key);
            if (type.isPresent()) {
                return type.get().getDescription();
            }
        }
        return Component.literal(id);
    }

    private Component biographyDimensionName(String id) {
        ResourceLocation key = ResourceLocation.tryParse(id);
        return key == null ? Component.literal(id) : Component.translatable(key.toLanguageKey("dimension"));
    }

    private Component biographyJoinNames(List<String> names) {
        if (names.size() == 1) {
            return Component.literal(names.get(0));
        }
        var result = Component.literal(names.get(0));
        for (int i = 1; i < names.size(); i++) {
            result = result.append(i == names.size() - 1 ? text("biography.and") : text("biography.separator"))
                    .append(names.get(i));
        }
        return result;
    }

    private Component biographyEvent(net.minecraft.nbt.CompoundTag event) {
        long day = event.getLong("Day") + 1;
        String type = event.getString("Type");
        String a = event.getString("A");
        String b = event.getString("B");
        String c = event.getString("C");
        String d = event.getString("D");
        switch (type) {
            case com.traveler.entity.TravelerBiography.EVENT_RECRUIT -> {
                Component player = a.isEmpty() ? text("biography.unknown_player") : Component.literal(a);
                return Component.translatable("gui.traveler.biography.event.recruit", day, Component.literal(b), player);
            }
            case com.traveler.entity.TravelerBiography.EVENT_DIMENSION -> {
                Component player = a.isEmpty() ? text("biography.unknown_player") : Component.literal(a);
                return Component.translatable("gui.traveler.biography.event.dimension", day, Component.literal(b),
                        player, biographyDimensionName(c));
            }
            case com.traveler.entity.TravelerBiography.EVENT_ELITE, com.traveler.entity.TravelerBiography.EVENT_BOSS -> {
                Component self = Component.literal(a);
                Component victim = biographyEntityName(c);
                List<String> others = b.isEmpty() ? List.of() : List.of(b.split("\n"));
                boolean boss = type.equals(com.traveler.entity.TravelerBiography.EVENT_BOSS);
                if (others.isEmpty()) {
                    return Component.translatable(boss ? "gui.traveler.biography.event.boss.solo"
                            : "gui.traveler.biography.event.elite.solo", day, self, victim);
                }
                return Component.translatable(boss ? "gui.traveler.biography.event.boss"
                        : "gui.traveler.biography.event.elite", day, self, biographyJoinNames(others), victim);
            }
            case com.traveler.entity.TravelerBiography.EVENT_DEATH -> {
                Component message = null;
                if (!b.isEmpty() && minecraft != null && minecraft.level != null) {
                    try {
                        message = Component.Serializer.fromJson(b, minecraft.level.registryAccess());
                    } catch (Exception ignored) {
                    }
                }
                if (message == null) {
                    Component enemy = !c.isEmpty() ? biographyEntityName(c)
                            : !d.isEmpty() ? Component.literal(d) : text("biography.unknown_enemy");
                    message = Component.translatable("gui.traveler.biography.death.default",
                            Component.literal(a), enemy);
                }
                return Component.translatable("gui.traveler.biography.event.dated", day, message);
            }
            case com.traveler.entity.TravelerBiography.EVENT_REVIVAL -> {
                Component reviver = b.isEmpty() ? text("biography.unknown_player") : Component.literal(b);
                return Component.translatable("gui.traveler.biography.event.revival", day, Component.literal(a),
                        reviver);
            }
            default -> {
                return Component.empty();
            }
        }
    }

    private void renderBiography(GuiGraphics graphics, int mouseX, int mouseY) {
        graphics.blit(BACKGROUND, 0, 0, TravelerMenuLayout.WIDTH, imageHeight, 0.0F, 0.0F, 2048, 1152, 2048, 1152);
        if (imageWidth > TravelerMenuLayout.WIDTH) {
            graphics.fill(TravelerMenuLayout.WIDTH, 0, imageWidth, imageHeight, 0xEAF4E5C8);
        }
        drawPanel(graphics, 16, 44, 512, 32);
        drawPanel(graphics, 16, 82, 128, 204);
        drawPanel(graphics, 150, 82, 378, 204);
        drawFitted(graphics, text("biography.title"), 20, 12, 410, INK);
        TravelerEntity traveler = menu.getTraveler();
        net.minecraft.nbt.CompoundTag bio = traveler == null ? new net.minecraft.nbt.CompoundTag() : traveler.biographyState();
        long currentDay = traveler == null ? 0L : Math.max(0L, traveler.level().getDayTime() / 24000L);
        long recruitDay = bio.contains("RecruitDay") ? bio.getLong("RecruitDay") : -1L;
        long served = recruitDay >= 0 ? Math.max(0L, currentDay - recruitDay) : 0L;
        int leftX = 24;
        int leftWidth = 112;
        int y = 90;
        drawFitted(graphics, text("biography.left"), leftX, y, leftWidth, INK);
        y += 15;
        drawFitted(graphics, Component.translatable("gui.traveler.biography.days", served), leftX, y, leftWidth, MUTED);
        y += 14;
        Component gender = traveler == null ? text("unavailable") : text("gender." + traveler.getGender().id());
        drawFitted(graphics, Component.translatable("gui.traveler.biography.gender", gender), leftX, y, leftWidth, MUTED);
        y += 14;
        drawFitted(graphics, Component.translatable("gui.traveler.biography.race", text("biography.race.human")),
                leftX, y, leftWidth, MUTED);
        y += 18;
        drawFitted(graphics, text("biography.kills"), leftX, y, leftWidth, INK);
        y += 14;
        drawFitted(graphics, Component.translatable("gui.traveler.biography.kills.normal", bio.getInt("NormalKills")),
                leftX, y, leftWidth, MUTED);
        y += 13;
        drawFitted(graphics, Component.translatable("gui.traveler.biography.kills.elite", bio.getInt("EliteKills")),
                leftX, y, leftWidth, MUTED);
        y += 13;
        drawFitted(graphics, Component.translatable("gui.traveler.biography.kills.boss", bio.getInt("BossKills")),
                leftX, y, leftWidth, MUTED);
        int rightX = 158;
        int rightWidth = 362;
        int ry = 90;
        drawFitted(graphics, text("biography.right"), rightX, ry, rightWidth, INK);
        ry += 16;
        net.minecraft.nbt.ListTag events = bio.getList("Events", net.minecraft.nbt.Tag.TAG_COMPOUND);
        int bottomLimit = 266;
        int lineStep = 10;
        List<List<net.minecraft.util.FormattedCharSequence>> wrappedEvents = new ArrayList<>();
        int totalLines = 0;
        for (int index = 0; index < events.size(); index++) {
            Component line = biographyEvent(events.getCompound(index));
            if (line.getString().isEmpty()) {
                continue;
            }
            List<net.minecraft.util.FormattedCharSequence> wrapped = font.split(line, rightWidth);
            if (!wrapped.isEmpty()) {
                wrappedEvents.add(wrapped);
                totalLines += wrapped.size();
            }
        }
        int visibleLines = Math.max(1, (bottomLimit - ry) / lineStep + 1);
        biographyMaxScroll = Math.max(0, totalLines - visibleLines);
        biographyScroll = Mth.clamp(biographyScroll, 0, biographyMaxScroll);
        int skip = biographyScroll;
        boolean drewAny = false;
        for (List<net.minecraft.util.FormattedCharSequence> wrapped : wrappedEvents) {
            boolean eventDrewAny = false;
            for (var line : wrapped) {
                if (skip > 0) {
                    skip--;
                    continue;
                }
                if (ry > bottomLimit) {
                    break;
                }
                graphics.drawString(font, line, rightX, ry, MUTED, false);
                ry += lineStep;
                drewAny = true;
                eventDrewAny = true;
            }
            if (ry > bottomLimit) {
                break;
            }
            if (eventDrewAny) {
                ry += 2;
            }
        }
        if (!drewAny) {
            drawFitted(graphics, text("biography.right.empty"), rightX, ry, rightWidth, MUTED);
        }
        if (biographyMaxScroll > 0) {
            drawFitted(graphics, text("biography.scroll_hint"), rightX, 273, rightWidth, MUTED);
        }
        int closeX = 480;
        int closeY = 27;
        int closeWidth = 48;
        int closeHeight = 13;
        boolean hovered = inside(mouseX - leftPos, mouseY - topPos, closeX, closeY, closeWidth, closeHeight);
        drawRounded(graphics, closeX, closeY, closeWidth, closeHeight, BORDER);
        drawRounded(graphics, closeX + 1, closeY + 1, closeWidth - 2, closeHeight - 2,
                hovered ? 0xFFE8CF9E : 0xFFE0CAA2);
        drawCentered(graphics, text("close"), closeX + closeWidth / 2, closeY + 2, closeWidth - 4, INK);
    }

    protected void renderIdentity(GuiGraphics graphics, @Nullable TravelerEntity traveler, int mouseX, int mouseY) {
        Component name = traveler == null ? Component.translatable("entity.traveler.traveler") : traveler.getDisplayName();
        boolean showRename = traveler != null && selectedTab == TAB_ROLE && !menu.isRosterOnly();
        int nameWidth = showRename ? renameNameWidth() : 164;
        drawFitted(graphics, name, 24, 50, nameWidth, INK);
        if (showRename) {
            int buttonX = renameButtonX(name);
            int buttonWidth = renameButtonWidth();
            boolean hovered = inside(mouseX, mouseY, buttonX, 49, buttonWidth, 11);
            drawRounded(graphics, buttonX, 49, buttonWidth, 11, BORDER);
            drawRounded(graphics, buttonX + 1, 50, buttonWidth - 2, 9, hovered ? 0xFFE8CF9E : 0xFFE0CAA2);
            drawCentered(graphics, text("rename.short"), buttonX + buttonWidth / 2, 51, buttonWidth - 4, INK);
        }
        boolean showMana = menu.getProfession() == Profession.NECROMANCER
                || menu.getProfession() == Profession.FROST_MAGE;
        float health = traveler == null ? 0 : traveler.getHealth();
        float maxHealth = traveler == null ? 0 : traveler.getMaxHealth();
        renderResourceBar(graphics, showMana ? 46 : 53, health, maxHealth, false, traveler == null
                ? text("unavailable") : Component.translatable("gui.traveler.health", decimal(health), decimal(maxHealth)));
        if (showMana) {
            renderResourceBar(graphics, 61, menu.getMana(), menu.getMaxMana(), true,
                    Component.translatable("gui.traveler.mana", menu.getMana(), menu.getMaxMana()));
        }
        drawFitted(graphics, !leveledProfession(menu.getProfession()) ? professionText()
                : Component.translatable("gui.traveler.profession.level", professionText(), menu.getProfessionLevel()),
                376, 50, 144, INK);
        drawFitted(graphics, experienceText(), 376, 63, 144, MUTED);
    }

    /** 有等级成长曲线的职业：战斗职业与炼金术师。 */
    private static boolean leveledProfession(Profession profession) {
        return profession.isCombatProfession() || profession == Profession.ALCHEMIST;
    }

    private Component professionText() {
        return text("profession." + menu.getProfession().id());
    }

    private Component experienceText() {
        if (menu.getProfession() == Profession.NONE) {
            return text("growth.no_profession");
        }
        if (menu.getProfession().isLifeProfession() && menu.getProfession() != Profession.ALCHEMIST) {
            return text("profession.life.growth");
        }
        int nextLevelExperience = menu.getNextLevelExperience();
        return nextLevelExperience <= 0
                ? text("growth.max_level")
                : Component.translatable("gui.traveler.growth.experience",
                        menu.getProfessionExperience(), nextLevelExperience);
    }

    private Component skillStatusText(int skill) {
        if (menu.getProfession() == Profession.FROST_MAGE) {
            FrostMageAbility ability = FROST_MAGE_ABILITIES[skill];
            return text(ability.implemented() ? "skills.frost_mage.auto_ready" : "skills.frost_mage.pending");
        }
        if (menu.getProfession() == Profession.NECROMANCER) {
            NecromancerAbility ability = NECROMANCER_ABILITIES[skill];
            if (!ability.implemented()) {
                return text(menu.getMana() < ability.manaCost()
                        ? "skills.necromancer.insufficient" : "skills.necromancer.pending");
            }
            boolean reserved = menu.getProfessionLevel() >= NecromancerAbility.BLOOD_SIPHON.unlockLevel()
                    && menu.getMana() >= ability.manaCost()
                    && menu.getMana() < ability.manaCost() + NecromancerAbility.BLOOD_SIPHON.manaCost();
            if (ability == NecromancerAbility.PLAGUE_SWARM || ability == NecromancerAbility.BLOOD_SIPHON
                    || ability == NecromancerAbility.BLOOD_RAIN || ability == NecromancerAbility.BONE_PRISON
                    || ability == NecromancerAbility.RETURN_OF_THE_DEAD) {
                int cooldown = switch (ability) {
                    case RETURN_OF_THE_DEAD -> Math.max(menu.getReturnCooldown(), menu.getUltimateCooldown());
                    case BLOOD_RAIN -> Math.max(menu.getRainCooldown(), menu.getUltimateCooldown());
                    case BLOOD_SIPHON -> menu.getSiphonCooldown();
                    case BONE_PRISON -> menu.getPrisonCooldown();
                    default -> menu.getSwarmCooldown();
                };
                if (cooldown > 0) return Component.translatable("gui.traveler.skills.necromancer.cooldown", decimal(cooldown / 20.0F));
                if (menu.getMana() < ability.manaCost()) return Component.translatable("gui.traveler.skills.necromancer.low_mana", ability.manaCost());
                if (reserved && ability == NecromancerAbility.RETURN_OF_THE_DEAD) return text("skills.necromancer.return_reserved");
                if (reserved && ability != NecromancerAbility.BLOOD_SIPHON) return text(
                        ability == NecromancerAbility.BONE_PRISON ? "skills.necromancer.prison_reserved" : "skills.necromancer.reserved");
                return text("skills.necromancer.auto_ready");
            }
            if (ability == NecromancerAbility.UNDEAD_SERVANTS) {
                int cooldown = menu.getServantCooldown();
                if (cooldown > 0) return Component.translatable("gui.traveler.skills.necromancer.cooldown", decimal(cooldown / 20.0F));
                if (reserved) return text("skills.necromancer.reserved");
                return text(menu.getMana() < ability.manaCost() ? "legion.low" : "legion.auto");
            }
            if ((ability == NecromancerAbility.BONE_ARMOR || ability == NecromancerAbility.UNDEAD_ELITE)
                    && menu.getProfessionLevel() >= NecromancerAbility.IMMORTAL_LEGION.unlockLevel()) return text("legion.immortal");
            if (ability == NecromancerAbility.BONE_ARMOR && menu.getProfessionLevel() >= 8) return text("legion.upgraded");
            if (ability != NecromancerAbility.SOUL_DRAIN && ability != NecromancerAbility.SOUL_HARVEST) return text("legion.enabled");
            int ticks = ability == NecromancerAbility.SOUL_HARVEST ? menu.getHarvestCooldown() : menu.getSoulDrainCooldown();
            return ticks > 0 ? Component.translatable("gui.traveler.skills.necromancer.cooldown", decimal(ticks / 20.0F))
                    : text("skills.necromancer.ready");
        }
        if (menu.getProfession() == Profession.BERSERKER) {
            BerserkerAbility ability = BERSERKER_ABILITIES[skill];
            if (!ability.isImplemented()) {
                return text("skills.berserker.status.pending");
            }
            if (ability == BerserkerAbility.WARCRY && menu.getBerserkerWarcryTicks() > 0) {
                return Component.translatable("gui.traveler.skills.berserker.status.active",
                        decimal(menu.getBerserkerWarcryTicks() / 20.0F));
            }
            if (ability == BerserkerAbility.RAGNAROK && menu.getBerserkerRagnarokTicks() > 0) {
                return Component.translatable("gui.traveler.skills.berserker.status.ragnarok",
                        decimal(menu.getBerserkerRagnarokTicks() / 20.0F),
                        decimal(menu.getBerserkerRagnarokExtendedTicks() / 20.0F));
            }
            if (ability.isActive()) {
                if (menu.isBerserkerCasting(ability)) {
                    return text("skills.berserker.status.casting");
                }
                int cooldown = menu.getBerserkerCooldownTicks(ability);
                if (cooldown > 0) {
                    return Component.translatable("gui.traveler.skills.berserker.status.cooldown", decimal(cooldown / 20.0F));
                }
                if (!ability.allowsMounted() && menu.getTraveler() != null && menu.getTraveler().isPassenger()) {
                    return text("skills.requires_dismount");
                }
                return text("skills.berserker.status.ready");
            }
            return switch (ability) {
                case DUAL_BLADE -> text("skills.berserker.status.dual_blade");
                case BLOOD_STEP -> text(menu.isBerserkerPursuing()
                        ? "skills.berserker.status.pursuing" : "skills.berserker.status.enabled");
                case ALTERNATING_ASSAULT -> text(menu.isBerserkerOffhandEmpowered()
                        ? "skills.berserker.status.offhand_empowered" : "skills.berserker.status.awaiting_mainhand");
                case BATTLE_HARDENED -> menu.getBerserkerBattleHardenedTicks() > 0
                        ? Component.translatable("gui.traveler.skills.berserker.status.battle_hardened",
                                decimal(menu.getBerserkerBattleHardenedTicks() / 20.0F))
                        : text("skills.berserker.status.awaiting_hit");
                case HOLD_THE_LINE -> Component.translatable("gui.traveler.skills.berserker.status.nearby_enemies",
                        menu.getBerserkerNearbyEnemyCount(), menu.getBerserkerNearbyEnemyCount() * 5);
                case UNYIELDING -> Component.translatable("gui.traveler.skills.berserker.status.unyielding",
                        menu.getBerserkerMissingHealthStacks(), menu.getBerserkerRagnarokTicks() > 0 ? 5 : 0,
                        (menu.getBerserkerMissingHealthStacks() + (menu.getBerserkerRagnarokTicks() > 0 ? 5 : 0)) * 3,
                        (menu.getBerserkerMissingHealthStacks() + (menu.getBerserkerRagnarokTicks() > 0 ? 5 : 0)) * 2);
                case RETALIATION -> menu.getBerserkerRetaliationTicks() > 0
                        ? Component.translatable("gui.traveler.skills.berserker.status.retaliation",
                                decimal(menu.getBerserkerRetaliationTicks() / 20.0F))
                        : menu.getBerserkerRetaliationCooldown() > 0
                                ? Component.translatable("gui.traveler.skills.berserker.status.cooldown",
                                        decimal(menu.getBerserkerRetaliationCooldown() / 20.0F))
                                : text("skills.berserker.status.awaiting_damage");
                case KILLING_TIME -> Component.translatable("gui.traveler.skills.berserker.status.killing_time",
                        menu.getBerserkerKillingTimeStacks(), menu.getBerserkerRagnarokTicks() > 0 ? 10 : 5,
                        decimal(menu.getBerserkerKillingTimeTicks() / 20.0F));
                case PURSUIT -> menu.getBerserkerPursuitTicks() > 0
                        ? Component.translatable(menu.isBerserkerPursuitAttackReady()
                                        ? "gui.traveler.skills.berserker.status.pursuit_ready"
                                        : "gui.traveler.skills.berserker.status.pursuit_spent",
                                decimal(menu.getBerserkerPursuitTicks() / 20.0F))
                        : menu.getBerserkerPursuitCooldown() > 0
                                ? Component.translatable("gui.traveler.skills.berserker.status.cooldown",
                                        decimal(menu.getBerserkerPursuitCooldown() / 20.0F))
                                : text("skills.berserker.status.awaiting_kill");
                case LAST_STAND -> Component.translatable("gui.traveler.skills.berserker.status.last_stand",
                        menu.getBerserkerLastStandPercent());
                default -> text("skills.berserker.status.enabled");
            };
        }
        if (menu.getProfession() == Profession.RANGER) {
            if (skill == 0) {
                if (menu.isRicochetCasting()) {
                    return text("skills.ranger.ricochet.casting");
                }
                int cooldown = menu.getRicochetCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.ricochet.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.ricochet.ready");
            }
            if (skill == 1 || skill == 12) {
                if (skill == 1 && menu.getProfessionLevel() >= 11) {
                    return text("skills.ranger.string_awakening.replaced");
                }
                return Component.translatable("gui.traveler.skills.ranger.string_awakening.stacks",
                        menu.getStringForceStacks(), menu.getStringForceLimit());
            }
            if (skill == 11) {
                if (menu.isArrowRainCasting()) {
                    return text("skills.ranger.arrow_rain.casting");
                }
                int cooldown = menu.getArrowRainCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.arrow_rain.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.arrow_rain.ready");
            }
            if (skill == 13) {
                if (menu.isHunterShotCasting()) {
                    return Component.translatable("gui.traveler.skills.ranger.hunter_shot.casting",
                            decimal(menu.getHunterShotChargeTicks() / 20.0F));
                }
                int cooldown = menu.getHunterShotCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.hunter_shot.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.hunter_shot.ready");
            }
            if (skill == 2) {
                int wait = menu.getWindStepWaitTicks();
                return menu.getProfessionLevel() >= 2 && wait == 0
                        ? text("skills.ranger.wind_step.active")
                        : Component.translatable("gui.traveler.skills.ranger.wind_step.waiting", decimal(wait / 20.0F));
            }
            if (skill == 4) {
                if (menu.getTraveler() != null && menu.getTraveler().isPassenger()) {
                    return text("skills.ranger.aerial_shot.requires_dismount");
                }
                if (menu.isAerialShotCasting()) {
                    return text("skills.ranger.aerial_shot.casting");
                }
                int cooldown = menu.getAerialShotCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.aerial_shot.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.aerial_shot.ready");
            }
            if (skill == 5) {
                int remaining = menu.getAerialMomentumTicks();
                return remaining > 0
                        ? Component.translatable("gui.traveler.skills.ranger.aerial_momentum.active", decimal(remaining / 20.0F))
                        : text("skills.ranger.aerial_momentum.waiting");
            }
            if (skill == 7) {
                int remaining = menu.getRangerIntuitionTicks();
                if (remaining > 0) {
                    return Component.translatable("gui.traveler.skills.ranger.ranger_intuition.active", decimal(remaining / 20.0F));
                }
                int cooldown = menu.getRangerIntuitionCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.ranger_intuition.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.ranger_intuition.waiting");
            }
            if (skill == 8) {
                if (menu.isPiercingArrowCasting()) {
                    return text("skills.ranger.piercing_arrow.casting");
                }
                int cooldown = menu.getPiercingArrowCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.piercing_arrow.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.piercing_arrow.ready");
            }
            if (skill == 16) {
                if (menu.getNotDeadTicks() > 0) {
                    return Component.translatable("gui.traveler.skills.ranger.not_dead.active",
                            decimal(menu.getNotDeadTicks() / 20.0F));
                }
                int cooldown = menu.getNotDeadCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.not_dead.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.not_dead.ready");
            }
            if (skill == 17) {
                if (menu.isSkystrikeCasting()) {
                    return text("skills.ranger.skystrike.casting");
                }
                int cooldown = menu.getSkystrikeCooldownTicks();
                return cooldown > 0
                        ? Component.translatable("gui.traveler.skills.ranger.skystrike.cooldown", decimal(cooldown / 20.0F))
                        : text("skills.ranger.skystrike.ready");
            }
            return text("skills.ranger.passive");
        }
        if (menu.getProfession() == Profession.WARRIOR && menu.getTraveler() != null && menu.getTraveler().getMountState() == 2
                && (skill == 0 || skill == 13 || skill == 17)) {
            return text("skills.requires_dismount");
        }
        if (skill == 10) {
            if (menu.getIndomitableTicks() > 0) {
                return Component.translatable("gui.traveler.skills.indomitable.active",
                        decimal(menu.getIndomitableTicks() / 20.0F));
            }
            return text(menu.isIndomitableUsed() ? "skills.indomitable.used" : "skills.indomitable.ready");
        }
        if (skill == 15) {
            return Component.translatable("gui.traveler.skills.attack_chain.progress", menu.getAttackChainCount());
        }
        if (!isActiveSkill(skill)) {
            return text("skills.unlocked");
        }
        String key = skill == 5 ? "brutal_strike" : skill == 8 ? "armor_break"
                : skill == 11 ? "grandmaster" : skill == 13 ? "war_stomp"
                : skill == 17 ? "earthshatter" : "whirlwind";
        boolean casting = skill == 5 ? menu.isBrutalStrikeCasting()
                : skill == 8 ? menu.isArmorBreakCasting()
                : skill == 11 ? menu.isGrandmasterCasting()
                : skill == 13 ? menu.isWarStompCasting()
                : skill == 17 ? menu.isEarthshatterCasting() : menu.isWhirlwindCasting();
        if (casting) {
            return text("skills." + key + ".casting");
        }
        if (skill == 11 && menu.getGrandmasterTicks() > 0) {
            return Component.translatable("gui.traveler.skills.grandmaster.active",
                    decimal(menu.getGrandmasterTicks() / 20.0F));
        }
        int cooldown = skill == 5 ? menu.getBrutalStrikeCooldownTicks()
                : skill == 8 ? menu.getArmorBreakCooldownTicks()
                : skill == 11 ? menu.getGrandmasterCooldownTicks()
                : skill == 13 ? menu.getWarStompCooldownTicks()
                : skill == 17 ? menu.getEarthshatterCooldownTicks() : menu.getWhirlwindCooldownTicks();
        return cooldown > 0
                ? Component.translatable("gui.traveler.skills." + key + ".cooldown", decimal(cooldown / 20.0F))
                : text("skills." + key + ".ready");
    }

    private void renderEquipmentLabels(GuiGraphics graphics) {
        for (int i = 0; i < 4; i++) {
            drawCentered(graphics, text("slot." + EQUIPMENT_KEYS[i]), TravelerMenuLayout.ARMOR_X + 8,
                    TravelerMenuLayout.EQUIPMENT_Y + i * TravelerMenuLayout.EQUIPMENT_STEP - 12, 28, MUTED);
        }
        for (int i = 0; i < 2; i++) {
            drawCentered(graphics, text("slot." + EQUIPMENT_KEYS[i + 4]), TravelerMenuLayout.HAND_X + 8,
                    TravelerMenuLayout.EQUIPMENT_Y + i * TravelerMenuLayout.EQUIPMENT_STEP - 12, 28, MUTED);
        }
        if (menu.getCuriosLayout().available()) {
            drawCentered(graphics, text("curios.title"), TravelerMenuLayout.HAND_X + 8,
                    TravelerMenuLayout.CURIOS_ENTRY_Y - 12, 28, MUTED);
        }
        drawCentered(graphics, text("cosmetic"), TravelerMenuLayout.HAND_X + 8,
                TravelerMenuLayout.EQUIPMENT_Y + 3 * TravelerMenuLayout.EQUIPMENT_STEP - 12, 28, MUTED);
    }

    private void renderFoodStatus(GuiGraphics graphics) {
        Component status;
        int color;
        if (menu.getFoodCooldownTicks() > 0) {
            status = Component.translatable("gui.traveler.food.cooldown", decimal(menu.getFoodCooldownTicks() / 20.0F));
            color = 0xFF926122;
        } else if (menu.hasUsableFood()) {
            status = text("food.ready");
            color = 0xFF38663B;
        } else {
            status = text("food.empty");
            color = 0xFF93533C;
        }
        drawFitted(graphics, status, 158, 159, 196, color);
    }

    protected void renderTraveler(GuiGraphics graphics, TravelerEntity traveler, int mouseX, int mouseY) {
        TravelerEntity previousPreview = previewedTraveler;
        previewedTraveler = traveler;
        float yaw = Mth.clamp((float) Math.atan((81.0F - mouseX) / 80.0F), -0.5F, 0.5F);
        float pitch = Mth.clamp((float) Math.atan((177.5F - mouseY) / 80.0F), -0.35F, 0.35F);
        float bodyRotation = traveler.yBodyRot;
        float rotation = traveler.getYRot();
        float xRotation = traveler.getXRot();
        float headRotation = traveler.yHeadRot;
        float oldHeadRotation = traveler.yHeadRotO;
        traveler.yBodyRot = 180.0F + yaw * 20.0F;
        traveler.setYRot(180.0F + yaw * 40.0F);
        traveler.setXRot(-pitch * 20.0F);
        traveler.yHeadRot = traveler.getYRot();
        traveler.yHeadRotO = traveler.getYRot();
        enableLocalScissor(graphics, 44, 112, 74, 129);
        try {
            Quaternionf camera = new Quaternionf().rotateX(pitch * 20.0F * Mth.DEG_TO_RAD);
            Quaternionf pose = new Quaternionf().rotateZ(Mth.PI).mul(camera);
            float entityScale = traveler.getScale();
            InventoryScreen.renderEntityInInventory(graphics, 81.0F, 177.5F, 54.0F / entityScale,
                    new Vector3f(0.0F, traveler.getBbHeight() / 2.0F + 0.0625F * entityScale, 0.0F),
                    pose, camera, traveler);
        } finally {
            graphics.disableScissor();
            previewedTraveler = previousPreview;
            traveler.yBodyRot = bodyRotation;
            traveler.setYRot(rotation);
            traveler.setXRot(xRotation);
            traveler.yHeadRot = headRotation;
            traveler.yHeadRotO = oldHeadRotation;
        }
    }

    @Override
    protected void renderLabels(GuiGraphics graphics, int mouseX, int mouseY) {
    }

    @Override
    protected void renderTooltip(GuiGraphics graphics, int mouseX, int mouseY) {
        if (pendingProfession != null || dismissTarget != null || renaming || biographyOpen
                || !menu.getCarried().isEmpty()) {
            return;
        }
        Component tooltip = getScreenTooltip(mouseX, mouseY);
        if ((hoveredSlot == null || !hoveredSlot.hasItem()) && tooltip == null) {
            return;
        }
        // Vanilla tooltip wrapping reads GuiGraphics dimensions rather than the screen's logical canvas.
        GuiGraphics tooltipGraphics = new GuiGraphics(minecraft, graphics.bufferSource()) {
            @Override
            public int guiWidth() {
                return TravelerScreen.this.width;
            }

            @Override
            public int guiHeight() {
                return TravelerScreen.this.height;
            }
        };
        tooltipGraphics.pose().last().pose().set(graphics.pose().last().pose());
        tooltipGraphics.pose().last().normal().set(graphics.pose().last().normal());
        if (hoveredSlot != null && hoveredSlot.hasItem() && curioToggleAt(mouseX, mouseY) < 0) {
            super.renderTooltip(tooltipGraphics, mouseX, mouseY);
        } else {
            tooltipGraphics.renderTooltip(font, font.split(tooltip, Math.min(240, width - 16)), mouseX, mouseY);
        }
    }

    @Nullable
    protected Component getScreenTooltip(int mouseX, int mouseY) {
        if (renaming || biographyOpen) {
            return null;
        }
        int renderToggle = curioToggleAt(mouseX, mouseY);
        if (renderToggle >= 0) {
            return text(menu.getCuriosLayout().entries().get(renderToggle).render() ? "curios.render.on" : "curios.render.off");
        }
        for (ParchmentButton button : List.of(curiosButton, curiosPreviousButton,
                curiosNextButton, curiosCosmeticButton, lifeWorksiteButton)) {
            if (button.visible && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                return button == lifeWorksiteButton && !button.active ? text("behavior.too_far") : button.explanation;
            }
        }
        if (kitchenSkillsPage() || blacksmithSkillsPage() || alchemistSkillsPage()) {
            for (var child : children()) {
                if (child instanceof ParchmentButton button && button.visible && button.explanation != null
                        && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                    return button.explanation;
                }
            }
        }
        if (alchemistSkillsPage()) {
            int ax = mouseX - leftPos;
            int ay = mouseY - topPos;
            if (alchemyView == 2) {
                for (int i = 0; i < ALCHEMY_PASSIVE_KEYS.length; i++) {
                    int cardY = ALCHEMY_PASSIVE_TOP + i * ALCHEMY_PASSIVE_STEP;
                    if (inside(ax, ay, 158, cardY, 196, ALCHEMY_PASSIVE_HEIGHT)) return alchemyPassiveTooltip(i);
                }
            }
            if (alchemyView == 3 && !showingAlchemySearch) {
                var orders = alchemySettings().alchemy().orders();
                for (int i = 0; i < orders.size(); i++) {
                    int rowY = 121 + i * 20;
                    if (inside(ax, ay, 158, rowY - 1, 196, 18)) {
                        var order = orders.get(i);
                        return Component.translatable("gui.traveler.alchemy.order_tip",
                                alchemyOrderStack(order).getHoverName(), order.target());
                    }
                }
            }
            if (inside(ax, ay, 376, 86, 144, 16) || inside(ax, ay, 376, 192, 144, 14)) {
                return text("alchemy.list_hint");
            }
            if (inside(ax, ay, 376, 226, 144, 24)) {
                Component statusText = text("worksite.status." + menu.getWorkStatus().name().toLowerCase(Locale.ROOT));
                var site = boundAlchemy();
                return site == null ? statusText
                        : Component.empty().append(statusText).append("\n")
                                .append(Component.literal(site.dimension().getPath()));
            }
        }
        for (ParchmentButton[] row : ranchAnimalButtons) {
            for (ParchmentButton button : row) {
                if (button != null && button.visible
                        && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                    if (ranchState == null) return text("ranch.loading");
                    if (boundRanch() == null) return text("ranch.unbound");
                    if (!ranchState.token().equals(TravelerWorksiteNetwork.NO_TOKEN)) return text("ranch.draft");
                    return withinEditRange(menu.getTraveler()) ? button.explanation : text("behavior.too_far");
                }
            }
        }
        for (ParchmentButton button : ranchProductionButtons) {
            if (button != null && button.visible
                    && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                if (ranchState == null) return text("ranch.loading");
                if (boundRanch() == null) return text("ranch.unbound");
                if (!ranchState.token().equals(TravelerWorksiteNetwork.NO_TOKEN)) return text("ranch.draft");
                return withinEditRange(menu.getTraveler()) ? button.explanation : text("behavior.too_far");
            }
        }
        if (hoveredSlot != null && hoveredSlot.index >= TravelerMenu.SLOT_COUNT && hoveredSlot.isActive()
                && hoveredSlot.index - TravelerMenu.SLOT_COUNT < menu.getCuriosLayout().entries().size()) {
            TravelerCurios.Entry curio = menu.getCuriosLayout().entries().get(hoveredSlot.index - TravelerMenu.SLOT_COUNT);
            return curio.active() ? Component.translatable("gui.traveler.curios.slot",
                    Component.translatable("curios.identifier." + curio.identifier()), curio.index() + 1)
                    : text("curios.inactive");
        }
        if (reviveMountButton.visible && inside(mouseX, mouseY, reviveMountButton.getX(), reviveMountButton.getY(),
                reviveMountButton.getWidth(), reviveMountButton.getHeight())) {
            return reviveMountButton.explanation;
        }
        if (reviveRosterButton.visible && inside(mouseX, mouseY, reviveRosterButton.getX(), reviveRosterButton.getY(),
                reviveRosterButton.getWidth(), reviveRosterButton.getHeight())) {
            return reviveRosterButton.explanation;
        }
        TravelerRoster.Entry entry = selectedTab == TAB_ROSTER ? selectedRosterEntry() : null;
        boolean rolePage = selectedTab == TAB_ROLE && !menu.isRosterOnly();
        boolean worksitePage = selectedTab == TAB_WORKSITE && !menu.isRosterOnly();
        boolean editable = rolePage || worksitePage ? withinEditRange(menu.getTraveler()) : entry != null && canEditSelectedEntry(entry);
        for (ParchmentButton button : futureButtons) {
            if (button.visible && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                return !editable && !reservedMovementButtons.contains(button)
                        ? text("behavior.too_far") : button.explanation;
            }
        }
        int x = mouseX - leftPos;
        int y = mouseY - topPos;
        if (rolePage || entry != null) {
            if (inside(x, y, 376, 169, 108, 14)) {
                return editable ? text("patrol_radius.hint") : text("behavior.too_far");
            }
            if (inside(x, y, 376, 184, 108, 14)) {
                return editable ? text("follow_distance.hint") : text("behavior.too_far");
            }
        }
        if (!rolePage) {
            return null;
        }
        if (hoveredSlot != null && hoveredSlot.isActive()) {
            if (hoveredSlot.index < EQUIPMENT_KEYS.length) {
                return text("slot." + EQUIPMENT_KEYS[hoveredSlot.index]);
            }
            if (hoveredSlot.x == TravelerMenuLayout.PLAYER_OFFHAND_X && hoveredSlot.y == TravelerMenuLayout.PLAYER_OFFHAND_Y) {
                return text("player_offhand.hint");
            }
            if (hoveredSlot.index < TravelerMenu.PLAYER_START) {
                return text("food.hint");
            }
        }
        return inside(x, y, 158, 158, 196, 11) ? text("food.hint") : null;
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        updateProfessionState();
        double logicalX = mouseX / uiScale;
        double logicalY = mouseY / uiScale;
        if (biographyOpen) {
            if (button == 0 && inside(logicalX - leftPos, logicalY - topPos, 480, 27, 48, 13)) {
                biographyOpen = false;
                if (minecraft != null) {
                    minecraft.getSoundManager().play(net.minecraft.client.resources.sounds.SimpleSoundInstance.forUI(
                            net.minecraft.sounds.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                }
            }
            return true;
        }
        if (pendingProfession != null) {
            double x = logicalX - leftPos;
            double y = logicalY - topPos;
            if (button == 0 && inside(x, y, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17)) {
                confirmProfessionChange();
            } else if (button == 0 && inside(x, y, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17)) {
                cancelProfessionChange();
            }
            return true;
        }
        if (dismissTarget != null) {
            double x = logicalX - leftPos;
            double y = logicalY - topPos;
            if (button == 0 && inside(x, y, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17)) {
                boolean valid = dismissTargetName() != null;
                dismissTarget = null;
                if (valid) {
                    requestCommand(TravelerMenu.ROSTER_DISMISS);
                }
            } else if (button == 0 && inside(x, y, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17)) {
                dismissTarget = null;
            }
            return true;
        }
        if (renaming) {
            double x = logicalX - leftPos;
            double y = logicalY - topPos;
            if (button == 0 && inside(x, y, PROFESSION_CONFIRM_X, PROFESSION_BUTTON_Y, 76, 17)) {
                confirmRename();
            } else if (button == 0 && inside(x, y, PROFESSION_CANCEL_X, PROFESSION_BUTTON_Y, 76, 17)) {
                closeRename();
            } else if (renameField != null) {
                renameField.mouseClicked(x, y, button);
            }
            return true;
        }
        if (button == 0 && selectedTab == TAB_SKILLS && legionOpen && menu.getProfession() == Profession.NECROMANCER
                && inside(logicalX - leftPos, logicalY - topPos, 157, 101, 364, 174)) {
            clickLegion(logicalX - leftPos, logicalY - topPos);
            return true;
        }
        if (button == 0 && selectedTab == TAB_SKILLS && showingMeals && kitchenSkillsPage() && mealSearch != null
                && inside(logicalX - leftPos, logicalY - topPos, 158, 103, 196, 15)) {
            if (!mealSearch.isFocused()) {
                setFocused(mealSearch);
                mealSearch.setFocused(true);
            }
            mealSearch.mouseClicked(logicalX - leftPos, logicalY - topPos, button);
            return true;
        }
        if (button == 0 && selectedTab == TAB_SKILLS && showingSmeltList && blacksmithSkillsPage() && smeltSearch != null
                && inside(logicalX - leftPos, logicalY - topPos, 158, 103, 196, 15)) {
            if (!smeltSearch.isFocused()) {
                setFocused(smeltSearch);
                smeltSearch.setFocused(true);
            }
            smeltSearch.mouseClicked(logicalX - leftPos, logicalY - topPos, button);
            return true;
        }
        if (button == 0 && selectedTab == TAB_SKILLS && alchemyView == 3 && showingAlchemySearch
                && alchemistSkillsPage() && alchemyOrderSearch != null
                && inside(logicalX - leftPos, logicalY - topPos, 158, 103, 196, 15)) {
            if (!alchemyOrderSearch.isFocused()) {
                setFocused(alchemyOrderSearch);
                alchemyOrderSearch.setFocused(true);
            }
            alchemyOrderSearch.mouseClicked(logicalX - leftPos, logicalY - topPos, button);
            return true;
        }
        int renderToggle = curioToggleAt(logicalX, logicalY);
        if (button == 0 && renderToggle >= 0 && menu.getCarried().isEmpty()) {
            TravelerNetwork.requestCurioRender(menu.containerId, TravelerMenu.SLOT_COUNT + renderToggle);
            return true;
        }
        if (selectedTab != TAB_ROLE || menu.isRosterOnly()) {
            if (button == 0 && selectedTab == TAB_SKILLS && mealSearch != null && mealSearch.isFocused()) {
                mealSearch.setFocused(false);
            }
            if (button == 0 && selectedTab == TAB_SKILLS && smeltSearch != null && smeltSearch.isFocused()) {
                smeltSearch.setFocused(false);
            }
            if (button == 0 && selectedTab == TAB_SKILLS && alchemyOrderSearch != null && alchemyOrderSearch.isFocused()) {
                alchemyOrderSearch.setFocused(false);
            }
            for (net.minecraft.client.gui.components.events.GuiEventListener child : children()) {
                if (child.mouseClicked(logicalX, logicalY, button)) {
                    setFocused(child);
                    if (button == 0) {
                        setDragging(true);
                    }
                    return true;
                }
            }
            double x = logicalX - leftPos;
            double y = logicalY - topPos;
            if (mealSearch != null && mealSearch.isFocused()) {
                mealSearch.setFocused(false);
            }
            if (smeltSearch != null && smeltSearch.isFocused()) {
                smeltSearch.setFocused(false);
            }
            if (alchemyOrderSearch != null && alchemyOrderSearch.isFocused()) {
                alchemyOrderSearch.setFocused(false);
            }
            if (button == 0 && selectedTab == TAB_SKILLS) {
                if (menu.getProfession() == Profession.NECROMANCER) {
                    if (inside(x, y, 262, 86, 92, 14)) {
                        if (!legionOpen && !withinEditRange(menu.getTraveler())) {
                            showScreenMessage(text("behavior.too_far"));
                            return true;
                        }
                        if (legionOpen && confirmingRelease()) legionRequest(7, -1);
                        legionOpen = !legionOpen;
                        contract = null;
                        contractName = null;
                        setFocused(null);
                        if (legionOpen) {
                            legionRefresh = 20;
                            legionRequest(0, -1);
                        }
                        return true;
                    }
                    if (legionOpen) {
                        clickLegion(x, y);
                        return true;
                    }
                }
                if (menu.getProfession() == Profession.NONE) {
                    Profession profession = professionAt(x, y, COMBAT_PROFESSIONS, COMBAT_CARD_Y);
                    if (profession == null) {
                        profession = professionAt(x, y, LIFE_PROFESSIONS, LIFE_CARD_Y);
                    }
                    if (profession != null) {
                        if (canChangeProfession()) {
                            pendingProfession = profession;
                            setFocused(null);
                            setDragging(false);
                        } else {
                            showScreenMessage(professionUnavailableMessage());
                        }
                    }
                    return true;
                }
                for (int index = skillFirstRow; index < Math.min(unlockedSkillCount(), skillFirstRow + SKILL_VISIBLE_ROWS); index++) {
                    int cardY = SKILL_Y + (index - skillFirstRow) * SKILL_ROW_STEP;
                    if (inside(x, y, SKILL_X, cardY, SKILL_WIDTH, SKILL_HEIGHT)) {
                        if (selectedSkill != index) {
                            selectedSkill = index;
                            skillDetailFirstLine = 0;
                        }
                        return true;
                    }
                }
            }
            if (button == 0 && selectedTab == TAB_ROSTER
                    && inside(x, y, ROSTER_X, ROSTER_Y, ROSTER_VIEW_WIDTH, ROSTER_VIEW_HEIGHT)) {
                List<TravelerRoster.Entry> entries = menu.getRosterEntries();
                for (int index = 0; index < entries.size(); index++) {
                    int cardX = ROSTER_X + index % ROSTER_COLUMNS * ROSTER_COLUMN_STEP;
                    int cardY = ROSTER_Y + index / ROSTER_COLUMNS * ROSTER_ROW_STEP - rosterScrollOffset();
                    if (inside(x, y, cardX, cardY, ROSTER_CARD_WIDTH, ROSTER_CARD_HEIGHT)) {
                        selectedCharacterId = entries.get(index).characterId();
                        updateCommandButtons();
                        return true;
                    }
                }
            }
            return true;
        }
        if (button == 0 && selectedTab == TAB_ROLE && !menu.isRosterOnly()) {
            TravelerEntity traveler = menu.getTraveler();
            if (traveler != null && inside(logicalX - leftPos, logicalY - topPos,
                    renameButtonX(traveler.getDisplayName()), 49, renameButtonWidth(), 11)) {
                openRename(traveler);
                return true;
            }
        }
        return super.mouseClicked(logicalX, logicalY, button);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        updateProfessionState();
        if (biographyOpen) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                biographyOpen = false;
            }
            return true;
        }
        if (pendingProfession != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                cancelProfessionChange();
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                confirmProfessionChange();
            }
            return true;
        }
        if (dismissTarget != null) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                dismissTarget = null;
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                boolean valid = dismissTargetName() != null;
                dismissTarget = null;
                if (valid) {
                    requestCommand(TravelerMenu.ROSTER_DISMISS);
                }
            }
            return true;
        }
        if (renaming) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                closeRename();
            } else if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                confirmRename();
            } else if (renameField != null) {
                renameField.keyPressed(keyCode, scanCode, modifiers);
            }
            return true;
        }
        if (mealSearch != null && mealSearch.isFocused() && kitchenSkillsPage() && showingMeals) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                mealSearch.setFocused(false);
                return true;
            }
            if (mealSearch.keyPressed(keyCode, scanCode, modifiers)) return true;
        }
        if (smeltSearch != null && smeltSearch.isFocused() && blacksmithSkillsPage() && showingSmeltList) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                smeltSearch.setFocused(false);
                return true;
            }
            if (smeltSearch.keyPressed(keyCode, scanCode, modifiers)) return true;
        }
        if (alchemyOrderSearch != null && alchemyOrderSearch.isFocused() && alchemistSkillsPage()
                && alchemyView == 3 && showingAlchemySearch) {
            if (keyCode == GLFW.GLFW_KEY_ESCAPE || keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                alchemyOrderSearch.setFocused(false);
                return true;
            }
            if (alchemyOrderSearch.keyPressed(keyCode, scanCode, modifiers)) return true;
        }
        if (legionOpen) {
            if (contractName != null && contractName.isFocused()) {
                if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
                    legionRequest(3, -1);
                    contractName.setFocused(false);
                } else if (keyCode == GLFW.GLFW_KEY_ESCAPE) contractName.setFocused(false);
                else contractName.keyPressed(keyCode, scanCode, modifiers);
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
                if (confirmingRelease()) legionRequest(7, -1);
                else legionOpen = false;
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean keyReleased(int keyCode, int scanCode, int modifiers) {
        return pendingProfession != null || dismissTarget != null || renaming || biographyOpen
                || super.keyReleased(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean charTyped(char codePoint, int modifiers) {
        if (renaming && renameField != null) return renameField.charTyped(codePoint, modifiers);
        if (mealSearch != null && mealSearch.isFocused() && kitchenSkillsPage() && showingMeals) {
            return mealSearch.charTyped(codePoint, modifiers);
        }
        if (smeltSearch != null && smeltSearch.isFocused() && blacksmithSkillsPage() && showingSmeltList) {
            return smeltSearch.charTyped(codePoint, modifiers);
        }
        if (alchemyOrderSearch != null && alchemyOrderSearch.isFocused() && alchemistSkillsPage()
                && alchemyView == 3 && showingAlchemySearch) {
            return alchemyOrderSearch.charTyped(codePoint, modifiers);
        }
        if (legionOpen && contractName != null && contractName.isFocused()) return contractName.charTyped(codePoint, modifiers);
        return pendingProfession != null || dismissTarget != null || biographyOpen || super.charTyped(codePoint, modifiers);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        return pendingProfession != null || dismissTarget != null || renaming || biographyOpen
                || super.mouseReleased(mouseX / uiScale, mouseY / uiScale, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        return pendingProfession != null || dismissTarget != null || renaming || biographyOpen
                || super.mouseDragged(mouseX / uiScale, mouseY / uiScale, button, dragX / uiScale, dragY / uiScale);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (legionOpen) return true;
        updateProfessionState();
        if (biographyOpen) {
            if (selectedTab == TAB_ROLE && inside(mouseX / uiScale - leftPos, mouseY / uiScale - topPos,
                    150, 82, 378, 204)) {
                biographyScroll = Mth.clamp(biographyScroll - (int) Math.signum(scrollY), 0,
                        Math.max(0, biographyMaxScroll));
            }
            return true;
        }
        if (pendingProfession != null || dismissTarget != null || renaming) {
            return true;
        }
        if (selectedTab == TAB_SKILLS) {
            if (inside(mouseX / uiScale - leftPos, mouseY / uiScale - topPos,
                    SKILL_X, SKILL_Y, SKILL_WIDTH + 5, SKILL_VISIBLE_ROWS * SKILL_ROW_STEP - 2)) {
                skillFirstRow = Mth.clamp(skillFirstRow - (int) Math.signum(scrollY),
                        0, Math.max(0, unlockedSkillCount() - SKILL_VISIBLE_ROWS));
            } else if (unlockedSkillCount() > 0
                    && inside(mouseX / uiScale - leftPos, mouseY / uiScale - topPos,
                            376, 122, 144, SKILL_DETAIL_HEIGHT + 14)) {
                int lineCount = font.split(skillDescription(selectedSkill), SKILL_DETAIL_WIDTH).size();
                skillDetailFirstLine = Mth.clamp(skillDetailFirstLine - (int) Math.signum(scrollY),
                        0, Math.max(0, lineCount - SKILL_DETAIL_HEIGHT / font.lineHeight));
            }
            return true;
        }
        if (selectedTab == TAB_ROSTER) {
            rosterScrollTarget = Mth.clamp(rosterScrollTarget - scrollY * 32.0, 0.0, maxRosterScroll());
            return true;
        }
        return super.mouseScrolled(mouseX / uiScale, mouseY / uiScale, scrollX, scrollY);
    }

    @Override
    public void mouseMoved(double mouseX, double mouseY) {
        if (pendingProfession == null && dismissTarget == null && !renaming && !biographyOpen) {
            super.mouseMoved(mouseX / uiScale, mouseY / uiScale);
        }
    }

    public void showReviveResult(boolean success) {
        showScreenMessage(text(success ? "revive.success" : "revive.failed"));
    }

    private void showScreenMessage(Component message) {
        screenMessage = message;
        screenMessageTicks = 80;
    }

    @Override
    protected void slotClicked(Slot slot, int slotId, int mouseButton, ClickType type) {
        if (selectedTab == TAB_ROLE && !menu.isRosterOnly()) {
            super.slotClicked(slot, slotId, mouseButton, type);
        }
    }

    protected void enableLocalScissor(GuiGraphics graphics, int x, int y, int width, int height) {
        graphics.enableScissor(Mth.ceil((leftPos + x) * uiScale), Mth.ceil((topPos + y) * uiScale),
                Mth.floor((leftPos + x + width) * uiScale), Mth.floor((topPos + y + height) * uiScale));
    }

    protected void drawFitted(GuiGraphics graphics, Component value, int x, int y, int maxWidth, int color) {
        float scale = Math.min(1.0F, (float) maxWidth / Math.max(1, font.width(value)));
        graphics.pose().pushPose();
        graphics.pose().translate(x, y, 0.0F);
        graphics.pose().scale(scale, scale, 1.0F);
        graphics.drawString(font, value, 0, 0, color, false);
        graphics.pose().popPose();
    }

    protected void drawCentered(GuiGraphics graphics, Component value, int centerX, int y, int maxWidth, int color) {
        int textWidth = Math.min(maxWidth, font.width(value));
        drawFitted(graphics, value, centerX - textWidth / 2, y, maxWidth, color);
    }

    protected void drawRight(GuiGraphics graphics, Component value, int right, int y, int maxWidth, int color) {
        drawFitted(graphics, value, right - Math.min(maxWidth, font.width(value)), y, maxWidth, color);
    }

    protected static void drawPanel(GuiGraphics graphics, int x, int y, int width, int height) {
        drawRounded(graphics, x + 1, y + 2, width, height, 0x99543723);
        drawRounded(graphics, x, y, width, height, BORDER);
        drawRounded(graphics, x + 1, y + 1, width - 2, height - 3, 0xEAF4E5C8);
        graphics.hLine(x + 4, x + width - 5, y + 2, 0xFFF9EDD1);
    }

    protected static void drawRounded(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.fill(x + 2, y, x + width - 2, y + height, color);
        graphics.fill(x, y + 2, x + width, y + height - 2, color);
        graphics.fill(x + 1, y + 1, x + width - 1, y + height - 1, color);
    }

    private static void drawSlot(GuiGraphics graphics, int x, int y, boolean disabled) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, disabled ? 0xFFA9987A : 0xFF765132);
        graphics.fill(x, y, x + 16, y + 16, disabled ? 0xFFD3C5A7 : 0xFFC8B083);
        graphics.hLine(x, x + 15, y, disabled ? 0xFFBAAA8B : 0xFF9C7A50);
        graphics.vLine(x, y, y + 15, disabled ? 0xFFBAAA8B : 0xFF9C7A50);
        graphics.hLine(x + 1, x + 15, y + 15, 0xFFE9D6AC);
        graphics.vLine(x + 15, y + 1, y + 14, 0xFFE9D6AC);
    }

    private static void drawLock(GuiGraphics graphics, int x, int y) {
        graphics.fill(x + 2, y, x + 6, y + 1, MUTED);
        graphics.fill(x + 1, y + 1, x + 2, y + 4, MUTED);
        graphics.fill(x + 6, y + 1, x + 7, y + 4, MUTED);
        graphics.fill(x, y + 4, x + 8, y + 10, MUTED);
        graphics.fill(x + 3, y + 6, x + 5, y + 8, 0xFFD3C5A7);
    }

    protected static boolean inside(double mouseX, double mouseY, int x, int y, int width, int height) {
        return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
    }

    protected static Component text(String key) {
        return Component.translatable("gui.traveler." + key);
    }

    private static String decimal(float value) {
        return String.format(Locale.ROOT, "%.1f", value);
    }

    protected class ParchmentButton extends Button {
        protected boolean selected;
        protected boolean stateful;
        @Nullable
        protected Component explanation;

        protected ParchmentButton(int x, int y, int width, int height, Component message, OnPress action,
                boolean selected, @Nullable Component explanation) {
            super(x, y, width, height, message, action, DEFAULT_NARRATION);
            this.selected = selected;
            this.explanation = explanation;
        }

        protected void setBounds(int x, int y, int width, int height) {
            setX(x);
            setY(y);
            this.width = width;
            this.height = height;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean highlighted = active && isHoveredOrFocused();
            int color;
            int borderColor;
            int textColor = INK;
            if (!active) {
                color = 0xFFC8C4B8;
                borderColor = 0xFF8A8579;
                textColor = 0xFF817D72;
            } else if (stateful && selected) {
                color = highlighted ? 0xFFF1DA82 : 0xFFE9CE68;
                borderColor = 0xFF927626;
            } else if (stateful) {
                color = highlighted ? 0xFFE09A87 : 0xFFD58B79;
                borderColor = 0xFF9C5344;
            } else {
                color = highlighted ? 0xFFE8CF9E : 0xFFE0CAA2;
                borderColor = BORDER;
            }
            drawRounded(graphics, getX(), getY(), getWidth(), getHeight(), borderColor);
            drawRounded(graphics, getX() + 1, getY() + 1, getWidth() - 2, getHeight() - 2, color);
            float scale = Math.min(1.0F, (float) (getWidth() - 6) / Math.max(1, font.width(getMessage())));
            int textY = getY() + Mth.floor((getHeight() - font.lineHeight * scale) / 2.0F);
            drawCentered(graphics, getMessage(), getX() + getWidth() / 2, textY, getWidth() - 6, textColor);
        }
    }
}
