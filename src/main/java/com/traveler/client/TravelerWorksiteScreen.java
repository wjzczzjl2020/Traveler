package com.traveler.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.inventory.TravelerMenu;
import com.traveler.inventory.TravelerMenuLayout;
import com.traveler.worksite.TravelerWorksiteNetwork;
import com.traveler.worksite.TravelerWorksiteNetwork.MapState;
import com.traveler.worksite.TravelerWorksiteNetwork.State;
import com.traveler.worksite.TravelerWorksites;
import com.traveler.worksite.TravelerWorksiteSettings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.ChunkPos;
import org.lwjgl.glfw.GLFW;

public final class TravelerWorksiteScreen extends TravelerScreen {
    private static final ResourceLocation BACKGROUND = ResourceLocation.fromNamespaceAndPath(
            "traveler", "textures/gui/traveler_background.png");
    private static final int INK = 0xFF37281C;
    private static final int MUTED = 0xFF796345;
    private static final int FOOTER = 0xFF4A3823;
    private static final int BORDER = 0xFF89613D;
    private static final int RULE = 0xFFBEA47A;
    private static final int GRID_X = 166;
    private static final int GRID_Y = 105;
    private static final int CELL = 18;
    private static final int SIDE = TravelerWorksiteNetwork.MAP_SIDE;
    private static final int MAP_SIZE = TravelerWorksiteNetwork.MAP_PIXELS;
    private static final int SELECTED_COLOR = 0xFF67B56C;
    private final Set<Long> chunks = new LinkedHashSet<>();
    private final List<ParchmentButton> worksiteButtons = new ArrayList<>();
    private final List<ParchmentButton> mapButtons = new ArrayList<>();
    private final List<ParchmentButton> settingButtons = new ArrayList<>();
    private final ParchmentButton[] inputRemoveButtons = new ParchmentButton[8];
    private final ParchmentButton[] processorRemoveButtons = new ParchmentButton[8];
    private final ParchmentButton[] configTabs = new ParchmentButton[3];
    private ParchmentButton configButton;
    private ParchmentButton ranchButton;
    private ParchmentButton inputButton;
    private ParchmentButton processorButton;
    private ParchmentButton outputButton;
    private ParchmentButton clearOutputButton;
    private boolean configuration;
    private int configPage;
    private final ResourceLocation mapTextureId;
    @Nullable private State state;
    @Nullable private MapState mapState;
    @Nullable private DynamicTexture mapTexture;
    @Nullable private UUID selected;
    @Nullable private Component worksiteMessage;
    private UUID token = TravelerWorksiteNetwork.NO_TOKEN;
    private ParchmentButton previousSiteButton;
    private ParchmentButton nextSiteButton;
    private ParchmentButton siteButton;
    private ParchmentButton newButton;
    private ParchmentButton editButton;
    private ParchmentButton deleteButton;
    private ParchmentButton joinButton;
    private ParchmentButton unbindButton;
    private ParchmentButton reselectButton;
    private ParchmentButton saveButton;
    private ParchmentButton cancelButton;
    private int centerX;
    private int centerZ;
    private int mapRequestId;
    private int refreshTicks;
    private int messageTicks;
    private boolean requested;
    private boolean draggingMap;
    private boolean mapDragged;
    private double mapPressX;
    private double mapPressY;
    private int dragCenterX;
    private int dragCenterZ;

    public TravelerWorksiteScreen(TravelerMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = TravelerMenuLayout.WIDTH;
        imageHeight = TravelerMenuLayout.HEIGHT;
        menu.setInventoryVisible(false);
        mapTextureId = ResourceLocation.fromNamespaceAndPath("traveler", "worksite_map/" + menu.containerId);
        TravelerEntity traveler = menu.getTraveler();
        if (traveler != null) {
            centerX = traveler.chunkPosition().x;
            centerZ = traveler.chunkPosition().z;
        }
    }

    public static void receive(State update) {
        if (Minecraft.getInstance().screen instanceof TravelerWorksiteScreen screen
                && screen.menu.containerId == update.menuId()) {
            screen.accept(update);
        }
    }

    public static void receiveMap(MapState update) {
        if (Minecraft.getInstance().screen instanceof TravelerWorksiteScreen screen
                && screen.menu.containerId == update.menuId() && screen.mapRequestId == update.requestId()
                && screen.mapDimension().equals(update.dimension())) {
            screen.centerX = update.centerX();
            screen.centerZ = update.centerZ();
            screen.mapState = update;
            if (screen.mapTexture == null) {
                screen.mapTexture = new DynamicTexture(new NativeImage(MAP_SIZE, MAP_SIZE, false));
                screen.mapTexture.setFilter(false, false);
                Minecraft.getInstance().getTextureManager().register(screen.mapTextureId, screen.mapTexture);
            }
            NativeImage image = screen.mapTexture.getPixels();
            for (int z = 0; z < MAP_SIZE; z++) {
                for (int x = 0; x < MAP_SIZE; x++) {
                    image.setPixelRGBA(x, z, update.colors()[z * MAP_SIZE + x]);
                }
            }
            screen.mapTexture.upload();
        }
    }

    private void accept(State update) {
        UUID previousSelection = selected;
        UUID previousBound = state == null ? null : state.bound();
        ResourceLocation previousDimension = mapDimension();
        boolean changedDraft = !token.equals(update.token());
        state = update;
        if (update.bound() != null && !Objects.equals(previousBound, update.bound())) {
            selected = update.bound();
        }
        if (selected == null || update.sites().stream().noneMatch(view -> view.id().equals(selected))) {
            selected = update.bound() != null ? update.bound()
                    : update.sites().isEmpty() ? null : update.sites().getFirst().id();
        }
        if (changedDraft) {
            token = update.token();
            chunks.clear();
            chunks.addAll(update.draftChunks());
            if (drafting() && (profession() == Profession.CHEF || profession() == Profession.ALCHEMIST)) configuration = false;
            if (drafting() && profession() == Profession.BLACKSMITH && configuration && configPage == 0) configPage = 1;
            if (update.draftSite() != null) {
                selected = update.draftSite();
            }
        }
        if (!update.message().isEmpty()) {
            showWorksiteMessage(Component.translatable("message.traveler.worksite." + update.message()));
        }
        if (changedDraft || !Objects.equals(previousSelection, selected)
                || !previousDimension.equals(mapDimension())) {
            centerMap();
        } else if (mapRequestId == 0) {
            requestMap();
        }
        updateWorksiteButtons();
    }

    @Override
    protected void init() {
        super.init();
        worksiteButtons.clear();
        previousSiteButton = button(376, 126, 14, 14, Component.literal("<"), () -> selectSite(-1),
                text("worksite.previous"));
        siteButton = button(394, 126, 108, 14, text("worksite.site_none"), this::centerMap,
                text("worksite.map_center"));
        nextSiteButton = button(506, 126, 14, 14, Component.literal(">"), () -> selectSite(1),
                text("worksite.next"));
        newButton = button(376, 169, 46, 14, text("worksite.new"),
                () -> action(TravelerWorksiteNetwork.BEGIN), text("worksite.new"));
        editButton = button(425, 169, 46, 14, text("worksite.edit"),
                () -> action(TravelerWorksiteNetwork.EDIT), text("worksite.map_readonly"));
        deleteButton = button(474, 169, 46, 14, text("worksite.delete"),
                () -> action(TravelerWorksiteNetwork.DELETE), text("worksite.delete"));
        joinButton = button(376, 186, 46, 14, text("worksite.join"),
                () -> action(TravelerWorksiteNetwork.JOIN), text("worksite.join"));
        unbindButton = button(425, 186, 46, 14, text("worksite.unbind"),
                () -> action(TravelerWorksiteNetwork.UNBIND), text("worksite.unbind"));
        reselectButton = button(474, 186, 46, 14, text("worksite.reselect"),
                () -> action(TravelerWorksiteNetwork.RESELECT), text("worksite.reselect"));
        mapButtons.clear();
        settingButtons.clear();
        mapButtons.add(button(158, 271, 18, 12, Component.literal("<"), () -> moveMap(-1, 0), text("worksite.map_hint")));
        mapButtons.add(button(178, 271, 18, 12, Component.literal(">"), () -> moveMap(1, 0), text("worksite.map_hint")));
        mapButtons.add(button(198, 271, 18, 12, Component.literal("^"), () -> moveMap(0, -1), text("worksite.map_hint")));
        mapButtons.add(button(218, 271, 18, 12, Component.literal("v"), () -> moveMap(0, 1), text("worksite.map_hint")));
        mapButtons.add(button(240, 271, 40, 12, text("worksite.map_center"), this::centerMap, text("worksite.map_center")));
        configButton = button(312, 86, 42, 13, text("worksite.config"), () -> {
            if (siteProfession() == Profession.CHEF || siteProfession() == Profession.ALCHEMIST) {
                action(TravelerWorksiteNetwork.KITCHEN_OPEN);
            } else {
                configuration = !configuration;
                draggingMap = false;
                updateWorksiteButtons();
            }
        }, text("worksite.config_hint"));
        configButton.stateful = true;
        String[] pages = {"ranch", "inputs", "kitchen"};
        for (int i = 0; i < pages.length; i++) {
            final int page = i;
            configTabs[i] = button(158 + i * 66, 105, 64, 13, text("worksite." + pages[i]), () -> {
                configPage = page;
                updateWorksiteButtons();
            }, text("worksite.config_hint"));
            configTabs[i].stateful = true;
        }
        ranchButton = settingButton(286, 153, 68, 13, "worksite.ranch_reselect", TravelerWorksiteNetwork.SELECT_RANCH, -1);
        for (int i = 0; i < 8; i++) {
            inputRemoveButtons[i] = settingButton(336, 122 + i * 13, 18, 12, "worksite.remove",
                    TravelerWorksiteNetwork.REMOVE_INPUT, i);
            processorRemoveButtons[i] = settingButton(336, 122 + i * 13, 18, 12, "worksite.remove",
                    TravelerWorksiteNetwork.REMOVE_PROCESSOR, i);
        }
        inputButton = settingButton(158, 248, 100, 14, "worksite.add_input", TravelerWorksiteNetwork.ADD_INPUT, -1,
                "worksite.add_input.hint");
        processorButton = settingButton(158, 248, 65, 14, "worksite.add_processor", TravelerWorksiteNetwork.ADD_PROCESSOR, -1,
                "worksite.add_processor.hint");
        outputButton = settingButton(226, 248, 64, 14, "worksite.select_output", TravelerWorksiteNetwork.SELECT_OUTPUT, -1,
                "worksite.select_output.hint");
        clearOutputButton = settingButton(293, 248, 61, 14, "worksite.clear_output", TravelerWorksiteNetwork.CLEAR_OUTPUT, -1,
                "worksite.clear_output.hint");
        saveButton = button(282, 271, 34, 12, text("worksite.save"),
                () -> action(TravelerWorksiteNetwork.SAVE), text("worksite.save"));
        cancelButton = button(318, 271, 36, 12, text("worksite.cancel"),
                () -> action(TravelerWorksiteNetwork.CANCEL), text("worksite.cancel"));
        updateWorksiteButtons();
        if (!requested) {
            requested = true;
            action(TravelerWorksiteNetwork.REFRESH);
        }
    }

    private ParchmentButton button(int x, int y, int width, int height, Component label, Runnable run,
            @Nullable Component explanation) {
        ParchmentButton button = addRenderableWidget(new ParchmentButton(leftPos + x, topPos + y, width, height,
                label, ignored -> run.run(), false, explanation));
        worksiteButtons.add(button);
        return button;
    }

    private ParchmentButton settingButton(int x, int y, int width, int height, String label, int action, int index) {
        return settingButton(x, y, width, height, label, action, index, "worksite.config_hint");
    }

    private ParchmentButton settingButton(int x, int y, int width, int height, String label, int action, int index,
            String hint) {
        ParchmentButton button = button(x, y, width, height, text(label),
                () -> settingAction(action, index), text(hint));
        settingButtons.add(button);
        return button;
    }

    private void settingAction(int action, int index) {
        if (drafting()) {
            TravelerWorksiteNetwork.requestSetting(menu.containerId, action, selected, token, profession().id(),
                    new ArrayList<>(chunks), index);
        }
    }

    private Profession siteProfession() {
        TravelerWorksites.View view = selectedView();
        return drafting() || view == null ? profession() : Profession.fromId(view.profession());
    }

    private boolean lifeSettingsSite() {
        return siteProfession() == Profession.RANCHER || siteProfession() == Profession.CHEF
                || siteProfession() == Profession.BLACKSMITH || siteProfession() == Profession.ALCHEMIST;
    }

    private boolean alchemySite() {
        return siteProfession() == Profession.ALCHEMIST;
    }

    private boolean ranchSite() {
        return siteProfession() == Profession.RANCHER;
    }

    private TravelerWorksiteSettings settings() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? state.settings() : view == null ? TravelerWorksiteSettings.defaults() : view.settings();
    }

    private void updateConfigButtons(boolean editable) {
        boolean chef = siteProfession() == Profession.CHEF;
        boolean blacksmith = siteProfession() == Profession.BLACKSMITH;
        boolean alchemist = siteProfession() == Profession.ALCHEMIST;
        if (!lifeSettingsSite() || chef || alchemist) configuration = false;
        if (configuration && blacksmith && configPage == 0) configPage = 1;
        configButton.visible = lifeSettingsSite();
        configButton.active = chef || alchemist ? editable && (!drafting() || state.storage() != null && state.workplace() != null) : editable;
        configButton.selected = configuration;
        configButton.setMessage(text(chef ? "worksite.kitchen_skills"
                : alchemist ? "worksite.alchemy_skills"
                : configuration ? "worksite.map_tab" : "worksite.config"));
        configButton.explanation = text(chef ? "worksite.kitchen_skills_hint"
                : alchemist ? "worksite.alchemy_skills_hint" : "worksite.config_hint");
        for (ParchmentButton button : mapButtons) button.visible = !configuration;
        for (ParchmentButton button : settingButtons) {
            button.visible = false;
            button.active = editable && drafting();
        }
        for (int i = 0; i < configTabs.length; i++) {
            configTabs[i].visible = !chef && !alchemist && configuration && (i != 0 || ranchSite());
            configTabs[i].selected = configPage == i;
            configTabs[i].active = true;
        }
        configTabs[1].setMessage(text(blacksmith ? "worksite.blacksmith_inputs" : "worksite.inputs"));
        configTabs[2].setMessage(text(ranchSite() ? "worksite.output"
                : blacksmith ? "worksite.blacksmith_anvils" : "worksite.kitchen"));
        inputButton.setMessage(text(blacksmith ? "worksite.blacksmith_add_input" : "worksite.add_input"));
        inputButton.explanation = text(blacksmith ? "worksite.blacksmith_add_input.hint" : "worksite.add_input.hint");
        processorButton.setMessage(text(blacksmith ? "worksite.blacksmith_add_anvil" : "worksite.add_processor"));
        processorButton.explanation = text(blacksmith ? "worksite.blacksmith_add_processor.hint" : "worksite.add_processor.hint");
        if (chef || alchemist || !configuration) return;
        boolean modify = editable && drafting();
        if (configPage == 0) {
            ranchButton.visible = true;
        } else if (configPage == 1) {
            inputButton.visible = true;
            inputButton.active = modify && settings().inputs().size() < TravelerWorksiteSettings.MAX_INPUTS;
            for (int i = 0; i < inputRemoveButtons.length; i++) {
                inputRemoveButtons[i].visible = i < settings().inputs().size();
            }
        } else {
            processorButton.visible = !ranchSite();
            outputButton.visible = clearOutputButton.visible = !blacksmith;
            processorButton.active = modify && settings().processors().size() < TravelerWorksiteSettings.MAX_PROCESSORS;
            clearOutputButton.active = !blacksmith && modify && settings().mealOutput() != null;
            for (int i = 0; i < processorRemoveButtons.length; i++) {
                processorRemoveButtons[i].visible = !ranchSite() && i < settings().processors().size();
            }
        }
    }

    private void updateWorksiteButtons() {
        if (siteButton == null) {
            return;
        }
        List<TravelerWorksites.View> sites = state == null ? List.of() : state.sites();
        TravelerWorksites.View view = selectedView();
        int index = view == null ? -1 : sites.indexOf(view);
        boolean editable = menu.getTraveler() != null && minecraft.player != null
                && menu.getTraveler().canManage(minecraft.player);
        boolean life = profession().isLifeProfession();
        boolean matching = view != null && view.profession().equals(profession().id())
                && minecraft.level != null && view.dimension().equals(minecraft.level.dimension().location());
        previousSiteButton.active = editable && !drafting() && index > 0;
        nextSiteButton.active = editable && !drafting() && index + 1 < sites.size();
        siteButton.active = view != null || drafting();
        siteButton.setMessage(view == null ? text("worksite.site_none")
                : Component.translatable("gui.traveler.worksite.site_label", index + 1, sites.size()));
        siteButton.stateful = true;
        siteButton.selected = view != null && state != null && view.id().equals(state.bound());
        siteButton.explanation = view == null ? text("worksite.site_none") : Component.empty()
                .append(Component.translatable("gui.traveler.worksite.row", text("profession." + view.profession()),
                        view.chunks().size(), view.members(), view.workingMembers()))
                .append("\n").append(Component.literal(view.dimension().toString()))
                .append("\n").append(text("worksite.map_center"));
        newButton.active = editable && state != null && life && !drafting() && state.bound() == null
                && sites.size() < state.ownerLimit();
        newButton.explanation = state != null && sites.size() >= state.ownerLimit()
                ? Component.translatable("gui.traveler.worksite.owner_limit", state.ownerLimit()) : text("worksite.new");
        editButton.active = editable && matching && !drafting();
        deleteButton.active = editable && view != null && !drafting();
        joinButton.active = editable && matching && !drafting() && state != null && state.bound() == null
                && view.members() < state.memberLimit();
        unbindButton.active = editable && state != null && state.bound() != null && !drafting();
        reselectButton.active = editable && drafting();
        Component missing = lifeRequirement();
        saveButton.active = editable && drafting() && state.storage() != null && state.workplace() != null
                && !chunks.isEmpty() && chunks.size() <= state.chunkLimit()
                && chunks.contains(chunkAt(state.storage())) && chunks.contains(chunkAt(state.workplace()))
                && farmChunksSelected() && missing == null;
        saveButton.explanation = missing != null ? missing
                : drafting() && farmSite() && !hasFarmRange() ? text("worksite.farm_reselect")
                : drafting() && ranchSite() && !validRanchRange() ? text("worksite.ranch_required")
                : drafting() && !farmChunksSelected() ? text("worksite.settings_chunks_required") : text("worksite.save");
        cancelButton.active = editable && drafting();
        updateConfigButtons(editable);
    }

    private void selectSite(int offset) {
        if (state == null || drafting()) {
            return;
        }
        List<TravelerWorksites.View> sites = state.sites();
        int next = sites.indexOf(selectedView()) + offset;
        if (next >= 0 && next < sites.size()) {
            selected = sites.get(next).id();
            centerMap();
            updateWorksiteButtons();
        }
    }

    private Profession profession() {
        return state == null ? menu.getProfession() : Profession.fromId(state.profession());
    }

    private void action(int action) {
        TravelerWorksiteNetwork.request(menu.containerId, action, selected, token, profession().id(), new ArrayList<>(chunks));
    }

    private void requestMap() {
        if (state != null) {
            BlockPos anchor = mapAnchor();
            centerX = Mth.clamp(centerX, (anchor.getX() >> 4) - 8, (anchor.getX() >> 4) + 8);
            centerZ = Mth.clamp(centerZ, (anchor.getZ() >> 4) - 8, (anchor.getZ() >> 4) + 8);
            TravelerWorksiteNetwork.requestMap(menu.containerId, ++mapRequestId, selected, centerX, centerZ);
        }
    }

    private void centerMap() {
        BlockPos anchor = mapAnchor();
        centerX = anchor.getX() >> 4;
        centerZ = anchor.getZ() >> 4;
        requestMap();
    }

    private void moveMap(int x, int z) {
        setMapCenter(centerX + x, centerZ + z);
    }

    private void setMapCenter(int x, int z) {
        BlockPos anchor = mapAnchor();
        int nextX = Mth.clamp(x, (anchor.getX() >> 4) - 8, (anchor.getX() >> 4) + 8);
        int nextZ = Mth.clamp(z, (anchor.getZ() >> 4) - 8, (anchor.getZ() >> 4) + 8);
        if (nextX != centerX || nextZ != centerZ) {
            centerX = nextX;
            centerZ = nextZ;
            requestMap();
        }
    }

    private boolean drafting() {
        return state != null && !state.token().equals(TravelerWorksiteNetwork.NO_TOKEN);
    }

    @Nullable
    private TravelerWorksites.View selectedView() {
        return state == null || selected == null ? null : state.sites().stream()
                .filter(view -> view.id().equals(selected)).findFirst().orElse(null);
    }

    @Nullable
    private BlockPos storage() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? state.storage() : view == null ? null : view.storage();
    }

    @Nullable
    private BlockPos workplace() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? state.workplace() : view == null ? null : view.workplace();
    }

    private boolean farmSite() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? profession() == Profession.FARMER
                : view != null && view.profession().equals(Profession.FARMER.id());
    }

    @Nullable
    private BlockPos farmMin() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? state.farmMin() : view == null ? null : view.farmMin();
    }

    @Nullable
    private BlockPos farmMax() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? state.farmMax() : view == null ? null : view.farmMax();
    }

    private boolean hasFarmRange() {
        return farmMin() != null && farmMax() != null;
    }

    private boolean farmChunk(int x, int z) {
        BlockPos min = farmMin(), max = farmMax();
        return farmSite() && min != null && max != null
                && x >= min.getX() >> 4 && x <= max.getX() >> 4
                && z >= min.getZ() >> 4 && z <= max.getZ() >> 4;
    }

    private boolean ranchChunk(int x, int z) {
        BlockPos min = settings().ranchMin(), max = settings().ranchMax();
        return ranchSite() && min != null && max != null
                && x >= Math.min(min.getX(), max.getX()) >> 4 && x <= Math.max(min.getX(), max.getX()) >> 4
                && z >= Math.min(min.getZ(), max.getZ()) >> 4 && z <= Math.max(min.getZ(), max.getZ()) >> 4;
    }

    private boolean validRanchRange() {
        BlockPos min = settings().ranchMin(), max = settings().ranchMax();
        if (min == null || max == null) return false;
        long width = Math.abs((long) max.getX() - min.getX()) + 1;
        long height = Math.abs((long) max.getY() - min.getY()) + 1;
        long depth = Math.abs((long) max.getZ() - min.getZ()) + 1;
        return width <= TravelerWorksiteSettings.MAX_HORIZONTAL && depth <= TravelerWorksiteSettings.MAX_HORIZONTAL
                && height <= TravelerWorksiteSettings.MAX_HEIGHT && width * height * depth <= TravelerWorksiteSettings.MAX_VOLUME;
    }

    private boolean registeredChunk(int x, int z) {
        TravelerWorksiteSettings settings = settings();
        return lifeSettingsSite() && (settings.inputs().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.processors().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.smelters().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.alchemy().plots().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.alchemy().stands().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.alchemy().waters().stream().anyMatch(pos -> isChunk(pos, x, z))
                || settings.alchemy().tables().stream().anyMatch(pos -> isChunk(pos, x, z))
                || isChunk(settings.mealOutput(), x, z));
    }

    private boolean requiredChunk(int x, int z) {
        return isChunk(storage(), x, z) || isChunk(workplace(), x, z) || farmChunk(x, z)
                || ranchChunk(x, z) || registeredChunk(x, z);
    }

    @Nullable
    private Component lifeRequirement() {
        if (!drafting()) return null;
        if (profession() == Profession.CHEF) {
            if (settings().inputs().isEmpty()) return text("worksite.chef_input");
            if (settings().processors().isEmpty()) return text("worksite.chef_device");
            if (storage() == null || workplace() == null || !chunks.contains(chunkAt(storage()))
                    || !chunks.contains(chunkAt(workplace())) || !farmChunksSelected()) return text("worksite.chef_chunks");
            return null;
        }
        if (profession() == Profession.BLACKSMITH) {
            if (settings().processors().isEmpty()) return text("worksite.blacksmith_anvil");
            if (storage() == null || workplace() == null || !chunks.contains(chunkAt(storage()))
                    || !chunks.contains(chunkAt(workplace())) || !farmChunksSelected()) return text("worksite.blacksmith_chunks");
            return null;
        }
        if (profession() == Profession.ALCHEMIST) {
            if (settings().alchemy().stands().isEmpty()) return text("worksite.alchemy_stand");
            if (storage() == null || workplace() == null || !chunks.contains(chunkAt(storage()))
                    || !chunks.contains(chunkAt(workplace())) || !farmChunksSelected()) return text("worksite.alchemy_chunks");
            return null;
        }
        return null;
    }

    private boolean farmChunksSelected() {
        BlockPos min = farmSite() ? farmMin() : ranchSite() ? settings().ranchMin() : null;
        BlockPos max = farmSite() ? farmMax() : ranchSite() ? settings().ranchMax() : null;
        if (farmSite() && !hasFarmRange() || ranchSite() && !validRanchRange()) return false;
        if (min != null && max != null) {
            for (int z = Math.min(min.getZ(), max.getZ()) >> 4; z <= Math.max(min.getZ(), max.getZ()) >> 4; z++) {
                for (int x = Math.min(min.getX(), max.getX()) >> 4; x <= Math.max(min.getX(), max.getX()) >> 4; x++) {
                    if (!chunks.contains(ChunkPos.asLong(x, z))) return false;
                }
            }
        }
        if (lifeSettingsSite()) {
            for (BlockPos pos : settings().inputs()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().processors()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().smelters()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().alchemy().plots()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().alchemy().stands()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().alchemy().waters()) if (!chunks.contains(chunkAt(pos))) return false;
            for (BlockPos pos : settings().alchemy().tables()) if (!chunks.contains(chunkAt(pos))) return false;
            if (settings().mealOutput() != null && !chunks.contains(chunkAt(settings().mealOutput()))) return false;
        }
        return true;
    }

    private Component ranchSize() {
        BlockPos min = settings().ranchMin(), max = settings().ranchMax();
        if (min == null || max == null) return text("worksite.ranch_required");
        long width = Math.abs((long) max.getX() - min.getX()) + 1;
        long height = Math.abs((long) max.getY() - min.getY()) + 1;
        long depth = Math.abs((long) max.getZ() - min.getZ()) + 1;
        return Component.translatable("gui.traveler.worksite.ranch_dimensions", width, height, depth, width * height * depth);
    }

    private Component farmSize() {
        BlockPos min = farmMin(), max = farmMax();
        return min == null || max == null ? text("worksite.farm_reselect")
                : Component.translatable("gui.traveler.worksite.farm_dimensions", max.getX() - min.getX() + 1,
                        max.getY() - min.getY() + 1, max.getZ() - min.getZ() + 1);
    }

    private BlockPos mapAnchor() {
        BlockPos storage = storage();
        return storage != null ? storage : menu.getTraveler() == null ? BlockPos.ZERO : menu.getTraveler().blockPosition();
    }

    private ResourceLocation mapDimension() {
        TravelerWorksites.View view = selectedView();
        return !drafting() && view != null ? view.dimension() : minecraft.level.dimension().location();
    }

    private Set<Long> shownChunks() {
        TravelerWorksites.View view = selectedView();
        return drafting() ? chunks : view == null ? Set.of() : new HashSet<>(view.chunks());
    }

    private boolean hasMap() {
        return mapState != null && mapTexture != null && mapState.centerX() == centerX && mapState.centerZ() == centerZ
                && mapState.dimension().equals(mapDimension());
    }

    private int mapFlags(int col, int row) {
        return hasMap() ? mapState.flags()[row * SIDE + col] & 0xFF : 0;
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (messageTicks > 0) {
            messageTicks--;
        }
        if (++refreshTicks >= 40) {
            refreshTicks = 0;
            action(TravelerWorksiteNetwork.REFRESH);
            requestMap();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        updateWorksiteButtons();
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    protected void renderBg(GuiGraphics graphics, float partialTick, int mouseX, int mouseY) {
        graphics.pose().pushPose();
        graphics.pose().translate(leftPos, topPos, 0.0F);
        graphics.blit(BACKGROUND, 0, 0, imageWidth, imageHeight, 0.0F, 0.0F, 2048, 1152, 2048, 1152);
        drawPanel(graphics, 16, 44, 512, 32);
        drawPanel(graphics, 16, 82, 128, 204);
        drawPanel(graphics, 150, 82, 212, 204);
        drawPanel(graphics, 368, 82, 160, 146);
        drawPanel(graphics, 368, 234, 160, 52);
        drawFitted(graphics, title, 20, 12, 410, INK);
        TravelerEntity traveler = menu.getTraveler();
        renderIdentity(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        renderPreview(graphics, traveler, mouseX - leftPos, mouseY - topPos);
        if (configuration) {
            renderConfiguration(graphics);
        } else {
            renderMap(graphics, mouseX - leftPos, mouseY - topPos);
        }
        renderSettings(graphics, traveler);
        drawFitted(graphics, footer(), 24, 279, 496, messageTicks > 0 ? 0xFF95452F : FOOTER);
        graphics.pose().popPose();
    }

    private void renderPreview(GuiGraphics graphics, @Nullable TravelerEntity traveler, int mouseX, int mouseY) {
        drawFitted(graphics, text("preview"), 24, 88, 112, INK);
        graphics.hLine(24, 136, 100, RULE);
        drawRounded(graphics, 46, 114, 70, 127, 0xFFDAC79F);
        drawRounded(graphics, 57, 232, 48, 4, 0xFFAF956C);
        if (traveler != null) {
            renderTraveler(graphics, traveler, mouseX, mouseY);
        }
        drawCentered(graphics, text(traveler == null ? "unavailable" : "preview"), 81, 245, 96, MUTED);
        graphics.fill(24, 259, 30, 265, SELECTED_COLOR);
        drawFitted(graphics, text("worksite.selected"), 33, 258, 46, MUTED);
        graphics.fill(83, 259, 89, 265, 0xFF8A806F);
        drawFitted(graphics, text("worksite.unloaded"), 92, 258, 44, MUTED);
        int[] colors = {0xFFFFFFFF, 0xFF75D5E9, 0xFFFFC852, 0xFFDE8765};
        String[] labels = {"map_player", "map_traveler", "map_storage", "map_workplace"};
        for (int i = 0; i < labels.length; i++) {
            int x = 24 + i * 28;
            drawMarker(graphics, x + 3, 274, colors[i], i);
            drawFitted(graphics, text("worksite." + labels[i]), x + 8, 271, 19, MUTED);
        }
    }

    private void renderMap(GuiGraphics graphics, int mouseX, int mouseY) {
        drawFitted(graphics, text("worksite.map"), 158, 88, 92, INK);
        drawRight(graphics, Component.translatable("gui.traveler.worksite.count", shownChunks().size(),
                state == null ? 9 : state.chunkLimit()), lifeSettingsSite() ? 306 : 354, 89,
                lifeSettingsSite() ? 52 : 100, MUTED);
        graphics.hLine(158, 354, 100, RULE);
        graphics.fill(GRID_X - 1, GRID_Y - 1, GRID_X + SIDE * CELL + 1, GRID_Y + SIDE * CELL + 1, BORDER);
        if (hasMap()) {
            graphics.blit(mapTextureId, GRID_X, GRID_Y, SIDE * CELL, SIDE * CELL, 0.0F, 0.0F,
                    MAP_SIZE, MAP_SIZE, MAP_SIZE, MAP_SIZE);
        }
        Set<Long> shown = shownChunks();
        for (int row = 0; row < SIDE; row++) {
            for (int col = 0; col < SIDE; col++) {
                int cx = centerX + col - SIDE / 2;
                int cz = centerZ + row - SIDE / 2;
                int x = GRID_X + col * CELL;
                int y = GRID_Y + row * CELL;
                int flags = mapFlags(col, row);
                if ((flags & 1) == 0) {
                    graphics.fill(x, y, x + CELL, y + CELL, (col + row) % 2 == 0 ? 0xFFAAA08B : 0xFF9B927F);
                    graphics.hLine(x + 6, x + 11, y + 9, 0xFF7C7465);
                } else if (drafting() && (flags & 4) == 0) {
                    graphics.fill(x, y, x + CELL, y + CELL, 0x66000000);
                }
                graphics.hLine(x, x + CELL - 1, y, 0x6660523D);
                graphics.vLine(x, y, y + CELL - 1, 0x6660523D);
                if (shown.contains(ChunkPos.asLong(cx, cz))) {
                    graphics.fill(x + 1, y + 1, x + CELL - 1, y + CELL - 1, 0x334FA557);
                    outline(graphics, x, y, CELL, CELL, SELECTED_COLOR);
                    outline(graphics, x + 1, y + 1, CELL - 2, CELL - 2, 0xAA9BD583);
                } else if (requiredChunk(cx, cz)) {
                    outline(graphics, x, y, CELL, CELL, 0xFFEBC466);
                }
                if (inside(mouseX, mouseY, x, y, CELL, CELL)) {
                    outline(graphics, x, y, CELL, CELL, 0xFFFFE2A3);
                }
            }
        }
        drawMapMarker(graphics, storage(), 0xFFFFC852, 2);
        drawMapMarker(graphics, workplace(), 0xFFDE8765, 3);
        if (lifeSettingsSite()) {
            for (BlockPos pos : settings().inputs()) drawMapMarker(graphics, pos, 0xFF99C6E8, 4);
            for (BlockPos pos : settings().processors()) drawMapMarker(graphics, pos, 0xFFCA9DE0, 5);
            for (BlockPos pos : settings().alchemy().plots()) drawMapMarker(graphics, pos, 0xFFB5654F, 7);
            for (BlockPos pos : settings().alchemy().stands()) drawMapMarker(graphics, pos, 0xFFB48CE0, 8);
            for (BlockPos pos : settings().alchemy().waters()) drawMapMarker(graphics, pos, 0xFF6FC3E8, 9);
            for (BlockPos pos : settings().alchemy().tables()) drawMapMarker(graphics, pos, 0xFFD9B36C, 10);
            if (settings().mealOutput() != null && !settings().mealOutput().equals(storage())) {
                drawMapMarker(graphics, settings().mealOutput(), 0xFFFFE6A5, 6);
            }
        }
        if (minecraft.level != null && minecraft.level.dimension().location().equals(mapDimension())) {
            if (minecraft.player != null) {
                drawMapMarker(graphics, minecraft.player.blockPosition(), 0xFFFFFFFF, 0);
            }
            if (menu.getTraveler() != null) {
                drawMapMarker(graphics, menu.getTraveler().blockPosition(), 0xFF75D5E9, 1);
            }
        }
        drawFitted(graphics, text("worksite.map_north"), 333, 108, 22, MUTED);
        if (!hasMap()) {
            drawRounded(graphics, GRID_X + 21, GRID_Y + 73, SIDE * CELL - 42, 16, 0xEAF4E5C8);
            drawCentered(graphics, text("worksite.terrain_pending"), GRID_X + SIDE * CELL / 2, GRID_Y + 77,
                    SIDE * CELL - 50, INK);
        }
    }

    private void renderConfiguration(GuiGraphics graphics) {
        drawFitted(graphics, text("worksite.config_title"), 158, 88, 148, INK);
        graphics.hLine(158, 354, 100, RULE);
        if (configPage == 0) {
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.ranch_min", position(settings().ranchMin())),
                    158, 124, 196, MUTED);
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.ranch_max", position(settings().ranchMax())),
                    158, 137, 196, MUTED);
            drawFitted(graphics, ranchSize(), 158, 154, 124, validRanchRange() ? MUTED : 0xFF95452F);
            graphics.drawWordWrap(font, text("ranch.worksite_hint"), 158, 181, 196, MUTED);
        } else {
            List<BlockPos> positions = configPage == 1 ? settings().inputs() : settings().processors();
            if (configPage == 2 && ranchSite()) {
                graphics.drawWordWrap(font, text("worksite.ranch_output_hint"), 158, 127, 196, MUTED);
            } else for (int i = 0; i < 8; i++) {
                int y = 124 + i * 13;
                drawRounded(graphics, 158, y - 2, 174, 12, i % 2 == 0 ? 0x55BEA47A : 0x33BEA47A);
                drawFitted(graphics, Component.translatable("gui.traveler.worksite.registered_row", i + 1,
                        position(i < positions.size() ? positions.get(i) : null)), 161, y, 169, MUTED);
            }
            if (configPage == 1) {
                drawFitted(graphics, text(siteProfession() == Profession.BLACKSMITH
                        ? "worksite.blacksmith_input_hint" : "worksite.input_hint"), 158, 230, 196, MUTED);
            } else if (siteProfession() == Profession.BLACKSMITH) {
                drawFitted(graphics, text("worksite.blacksmith_anvil_hint"), 158, 230, 196, MUTED);
            } else {
                drawFitted(graphics, Component.translatable("gui.traveler.worksite.output_position",
                        position(settings().mealOutput())), 158, 230, 196, MUTED);
            }
        }
        drawFitted(graphics, text(drafting() ? "worksite.config_draft" : "worksite.config_readonly"), 158, 274, 120, MUTED);
    }

    private void renderSettings(GuiGraphics graphics, @Nullable TravelerEntity traveler) {
        drawFitted(graphics, text("worksite.settings"), 376, 88, 144, INK);
        graphics.hLine(376, 520, 100, RULE);
        drawFitted(graphics, text("profession." + profession().id()), 376, 103, 62, INK);
        drawRight(graphics, Component.literal(traveler == null ? mapDimension().getPath()
                : traveler.level().dimension().location().getPath()), 520, 103, 78, MUTED);
        drawFitted(graphics, Component.translatable("gui.traveler.worksite.position_short",
                position(traveler == null ? null : traveler.blockPosition())), 376, 114, 144, MUTED);
        drawFitted(graphics, Component.translatable("gui.traveler.worksite.storage", position(storage())), 376, 144, 144, MUTED);
        drawFitted(graphics, farmSite() ? farmSize()
                : Component.translatable("gui.traveler.worksite.workplace", position(workplace())), 376, 155, 144, MUTED);
        if (siteProfession() == Profession.BLACKSMITH) {
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.repair_threshold",
                    settings().repairThreshold()), 376, 166, 144, MUTED);
        }
        if (state != null) {
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.limits", state.sites().size(),
                    state.ownerLimit(), state.memberLimit()), 376, 219, 144, MUTED);
        }
        drawFitted(graphics, text("worksite.status." + menu.getWorkStatus().name().toLowerCase(java.util.Locale.ROOT)),
                376, 240, 144, INK);
        drawFitted(graphics, Component.translatable("gui.traveler.worksite.cargo", menu.getWorkCargoPercent()),
                376, 251, 144, MUTED);
        if (farmSite()) {
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.farm_min", position(farmMin())),
                    376, 262, 144, MUTED);
            drawFitted(graphics, Component.translatable("gui.traveler.worksite.farm_max", position(farmMax())),
                    376, 273, 144, MUTED);
        }
    }

    private Component footer() {
        TravelerEntity traveler = menu.getTraveler();
        if (traveler != null && minecraft.player != null && !traveler.canManage(minecraft.player)) {
            return text("behavior.too_far");
        }
        if (worksiteMessage != null && messageTicks > 0) {
            return worksiteMessage;
        }
        if (farmSite() && !hasFarmRange()) {
            return text("worksite.farm_reselect");
        }
        if (ranchSite() && !validRanchRange()) {
            return text("worksite.ranch_required");
        }
        Component missing = lifeRequirement();
        if (missing != null) return missing;
        TravelerWorksites.View view = selectedView();
        if (!drafting() && view != null && !view.error().isEmpty()) {
            return Component.translatable("message.traveler.worksite." + view.error());
        }
        if (drafting() && !farmChunksSelected()) {
            return text(farmSite() ? "worksite.farm_chunks_required" : "worksite.settings_chunks_required");
        }
        if (configuration) return text(drafting() ? "worksite.config_hint" : "worksite.config_readonly");
        return Component.empty().append(text(drafting() ? "worksite.map_hint" : "worksite.map_readonly"))
                .append(" · ").append(text(connected(shownChunks()) ? "worksite.connected" : "worksite.disconnected"));
    }

    private void showWorksiteMessage(Component message) {
        worksiteMessage = message;
        messageTicks = 100;
    }

    private void drawMapMarker(GuiGraphics graphics, @Nullable BlockPos pos, int color, int type) {
        if (pos == null) {
            return;
        }
        int col = (pos.getX() >> 4) - centerX + SIDE / 2;
        int row = (pos.getZ() >> 4) - centerZ + SIDE / 2;
        if (col >= 0 && col < SIDE && row >= 0 && row < SIDE) {
            // Chunk-corner badges keep nearby markers from covering each other.
            int x = GRID_X + col * CELL + (type % 2 == 0 ? 4 : CELL - 5);
            int y = GRID_Y + row * CELL + (type < 2 ? CELL - 5 : 4);
            drawMarker(graphics, x, y, color, type);
        }
    }

    private static void drawMarker(GuiGraphics graphics, int x, int y, int color, int type) {
        if (type < 2) {
            graphics.fill(x - 3, y - 1, x + 4, y + 2, 0xFF423322);
            graphics.fill(x - 1, y - 3, x + 2, y + 4, 0xFF423322);
            graphics.fill(x - 2, y, x + 3, y + 1, color);
            graphics.fill(x, y - 2, x + 1, y + 3, color);
            if (type == 0) {
                graphics.fill(x - 1, y - 1, x + 2, y + 2, color);
            }
        } else {
            graphics.fill(x - 3, y - 3, x + 4, y + 4, 0xFF423322);
            graphics.fill(x - 2, y - 2, x + 3, y + 3, color);
            if (type == 2) {
                graphics.hLine(x - 2, x + 2, y, 0xFF8A581E);
                graphics.fill(x, y, x + 1, y + 2, 0xFFFFE6A5);
            } else {
                graphics.fill(x, y - 1, x + 1, y + 2, 0xFFFFEDD4);
                graphics.hLine(x - 1, x + 1, y, 0xFFFFEDD4);
            }
        }
    }

    private static void outline(GuiGraphics graphics, int x, int y, int width, int height, int color) {
        graphics.hLine(x, x + width - 1, y, color);
        graphics.hLine(x, x + width - 1, y + height - 1, color);
        graphics.vLine(x, y, y + height - 1, color);
        graphics.vLine(x + width - 1, y, y + height - 1, color);
    }

    @Override
    @Nullable
    protected Component getScreenTooltip(int mouseX, int mouseY) {
        int x = mouseX - leftPos;
        int y = mouseY - topPos;
        for (ParchmentButton button : worksiteButtons) {
            if (button.visible && inside(mouseX, mouseY, button.getX(), button.getY(), button.getWidth(), button.getHeight())) {
                return button.explanation;
            }
        }
        if (configuration && inside(x, y, 158, 122, 196, 141)) {
            if (configPage == 0) {
                return Component.empty().append(ranchSize()).append("\n")
                        .append(Component.translatable("gui.traveler.worksite.ranch_min", position(settings().ranchMin())))
                        .append("\n").append(Component.translatable("gui.traveler.worksite.ranch_max", position(settings().ranchMax())))
                        .append("\n").append(text("worksite.settings_chunks_required"));
            }
            List<BlockPos> points = configPage == 1 ? settings().inputs() : settings().processors();
            int row = (y - 122) / 13;
            boolean blacksmith = siteProfession() == Profession.BLACKSMITH;
            if (y < 226 && row < points.size() && (configPage == 1 || !ranchSite())) {
                String key = blacksmith ? (configPage == 1 ? "registered_material" : "registered_anvil")
                        : (configPage == 1 ? "registered_input" : "registered_processor");
                return Component.translatable("gui.traveler.worksite." + key, position(points.get(row)));
            }
            return configPage == 1 ? text(blacksmith ? "worksite.blacksmith_input_hint" : "worksite.input_hint")
                    : blacksmith ? text("worksite.blacksmith_anvil_hint")
                    : Component.translatable("gui.traveler.worksite.output_position", position(settings().mealOutput()));
        }
        if (!configuration && inside(x, y, GRID_X, GRID_Y, CELL * SIDE, CELL * SIDE)) {
            int col = (x - GRID_X) / CELL;
            int row = (y - GRID_Y) / CELL;
            int cx = centerX + col - SIDE / 2;
            int cz = centerZ + row - SIDE / 2;
            int flags = mapFlags(col, row);
            Component tooltip = Component.empty().append(Component.translatable("gui.traveler.worksite.chunk", cx, cz,
                    Component.empty())).append("\n").append(text((flags & 1) == 0 ? "worksite.unloaded"
                            : (flags & 2) != 0 ? "worksite.map_chunk_ticking" : "worksite.map_chunk_idle"));
            if (isChunk(storage(), cx, cz)) {
                tooltip = Component.empty().append(tooltip).append("\n")
                        .append(Component.translatable("gui.traveler.worksite.storage", position(storage())));
            }
            if (isChunk(workplace(), cx, cz)) {
                tooltip = Component.empty().append(tooltip).append("\n")
                        .append(Component.translatable("gui.traveler.worksite.workplace", position(workplace())));
            }
            if (farmChunk(cx, cz)) {
                tooltip = Component.empty().append(tooltip).append("\n").append(farmSize())
                        .append("\n").append(text("worksite.farm_chunks_required"));
            }
            if (ranchChunk(cx, cz)) {
                tooltip = Component.empty().append(tooltip).append("\n").append(ranchSize())
                        .append("\n").append(text("worksite.settings_chunks_required"));
            }
            if (lifeSettingsSite()) {
                boolean blacksmith = siteProfession() == Profession.BLACKSMITH;
                for (BlockPos pos : settings().inputs()) if (isChunk(pos, cx, cz)) {
                    tooltip = Component.empty().append(tooltip).append("\n")
                            .append(Component.translatable("gui.traveler.worksite."
                                    + (blacksmith ? "registered_material" : "registered_input"), position(pos)));
                }
                for (BlockPos pos : settings().processors()) if (isChunk(pos, cx, cz)) {
                    tooltip = Component.empty().append(tooltip).append("\n")
                            .append(Component.translatable("gui.traveler.worksite."
                                    + (blacksmith ? "registered_anvil" : "registered_processor"), position(pos)));
                }
                if (settings().mealOutput() != null && !settings().mealOutput().equals(storage())
                        && isChunk(settings().mealOutput(), cx, cz)) {
                    tooltip = Component.empty().append(tooltip).append("\n")
                            .append(Component.translatable("gui.traveler.worksite.output_position", position(settings().mealOutput())));
                }
            }
            String hint = !drafting() ? "map_readonly" : farmSite() && !hasFarmRange() ? "farm_reselect"
                    : ranchSite() && !validRanchRange() ? "ranch_required"
                    : chunks.contains(ChunkPos.asLong(cx, cz))
                    ? requiredChunk(cx, cz) ? "map_required" : "map_chunk_remove"
                    : (flags & 4) == 0 ? "map_chunk_outside" : "map_chunk_select";
            return Component.empty().append(tooltip).append("\n").append(text("worksite." + hint));
        }
        if (inside(x, y, 24, 257, 112, 24)) {
            return Component.empty().append(text("worksite.map_legend")).append("\n")
                    .append(text("worksite.selected")).append(" / ").append(text("worksite.unloaded")).append("\n")
                    .append(text("worksite.map_player")).append(" / ").append(text("worksite.map_traveler")).append(" / ")
                    .append(text("worksite.map_storage")).append(" / ").append(text("worksite.map_workplace"));
        }
        if (inside(x, y, 158, 87, 196, 14)) {
            return configuration ? text("worksite.config_hint") : Component.empty()
                    .append(Component.literal(mapDimension().toString())).append("\n").append(text("worksite.map_hint"));
        }
        if (inside(x, y, 376, 102, 144, 22)) {
            TravelerEntity traveler = menu.getTraveler();
            return Component.empty().append(text("profession." + profession().id())).append("\n")
                    .append(Component.literal(traveler == null ? mapDimension().toString()
                            : traveler.level().dimension().location().toString()));
        }
        if (inside(x, y, 376, 143, 144, 23)) {
            Component tooltip = Component.empty()
                    .append(Component.translatable("gui.traveler.worksite.storage", position(storage())));
            return farmSite() ? Component.empty().append(tooltip).append("\n").append(farmSize())
                    .append("\n").append(Component.translatable("gui.traveler.worksite.farm_min", position(farmMin())))
                    .append("\n").append(Component.translatable("gui.traveler.worksite.farm_max", position(farmMax())))
                    : Component.empty().append(tooltip).append("\n")
                            .append(Component.translatable("gui.traveler.worksite.workplace", position(workplace())));
        }
        if (farmSite() && inside(x, y, 376, 261, 144, 22)) {
            return Component.empty().append(farmSize()).append("\n")
                    .append(Component.translatable("gui.traveler.worksite.farm_min", position(farmMin())))
                    .append("\n").append(Component.translatable("gui.traveler.worksite.farm_max", position(farmMax())))
                    .append("\n").append(text("worksite.farm_chunks_required"));
        }
        if (inside(x, y, 376, 238, 144, 22)) {
            return Component.empty().append(text("worksite.status."
                    + menu.getWorkStatus().name().toLowerCase(java.util.Locale.ROOT))).append("\n")
                    .append(Component.translatable("gui.traveler.worksite.cargo", menu.getWorkCargoPercent()));
        }
        if (inside(x, y, 376, 217, 144, 11) && state != null) {
            TravelerWorksites.View view = selectedView();
            Component tooltip = Component.translatable("gui.traveler.worksite.limits", state.sites().size(),
                    state.ownerLimit(), state.memberLimit());
            return view == null ? tooltip : Component.empty().append(tooltip).append("\n")
                    .append(Component.translatable("gui.traveler.worksite.members", view.members(), state.memberLimit(),
                            view.workingMembers()));
        }
        if (inside(x, y, 24, 289, 496, 13)) {
            return Component.empty().append(footer()).append("\n").append(text("worksite.framework"));
        }
        return super.getScreenTooltip(mouseX, mouseY);
    }

    private void toggleChunk(double mouseX, double mouseY) {
        int col = Mth.floor((mouseX / uiScale - leftPos - GRID_X) / CELL);
        int row = Mth.floor((mouseY / uiScale - topPos - GRID_Y) / CELL);
        if (col < 0 || col >= SIDE || row < 0 || row >= SIDE) {
            return;
        }
        if (!drafting()) {
            showWorksiteMessage(text("worksite.map_readonly"));
            return;
        }
        if (farmSite() && !hasFarmRange()) {
            showWorksiteMessage(text("worksite.farm_reselect"));
            return;
        }
        if (ranchSite() && !validRanchRange()) {
            showWorksiteMessage(text("worksite.ranch_required"));
            return;
        }
        int cx = centerX + col - SIDE / 2;
        int cz = centerZ + row - SIDE / 2;
        long chunk = ChunkPos.asLong(cx, cz);
        if (chunks.contains(chunk)) {
            if (requiredChunk(cx, cz)) {
                showWorksiteMessage(text(farmChunk(cx, cz) ? "worksite.farm_chunks_required" : "worksite.map_required"));
            } else {
                chunks.remove(chunk);
            }
        } else if ((mapFlags(col, row) & 1) == 0) {
            showWorksiteMessage(text("worksite.unloaded"));
        } else if ((mapFlags(col, row) & 4) == 0) {
            showWorksiteMessage(text("worksite.map_chunk_outside"));
        } else if (chunks.size() >= state.chunkLimit()) {
            showWorksiteMessage(text("worksite.map_limit"));
        } else {
            chunks.add(chunk);
        }
        updateWorksiteButtons();
    }

    private static Component position(@Nullable BlockPos pos) {
        return pos == null ? text("worksite.unset")
                : Component.literal(pos.getX() + ", " + pos.getY() + ", " + pos.getZ());
    }

    private static long chunkAt(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static boolean isChunk(@Nullable BlockPos pos, int x, int z) {
        return pos != null && pos.getX() >> 4 == x && pos.getZ() >> 4 == z;
    }

    private static boolean connected(Set<Long> chunks) {
        if (chunks.isEmpty()) {
            return true;
        }
        Set<Long> found = new HashSet<>();
        ArrayDeque<Long> queue = new ArrayDeque<>();
        queue.add(chunks.iterator().next());
        while (!queue.isEmpty()) {
            long current = queue.removeFirst();
            if (!found.add(current)) {
                continue;
            }
            ChunkPos pos = new ChunkPos(current);
            for (long neighbor : new long[] {ChunkPos.asLong(pos.x - 1, pos.z), ChunkPos.asLong(pos.x + 1, pos.z),
                    ChunkPos.asLong(pos.x, pos.z - 1), ChunkPos.asLong(pos.x, pos.z + 1)}) {
                if (chunks.contains(neighbor) && !found.contains(neighbor)) {
                    queue.add(neighbor);
                }
            }
        }
        return found.size() == chunks.size();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (!configuration && button == 0 && inside(mouseX / uiScale - leftPos, mouseY / uiScale - topPos,
                GRID_X, GRID_Y, SIDE * CELL, SIDE * CELL)) {
            draggingMap = true;
            mapDragged = false;
            setFocused(null);
            setDragging(true);
            mapPressX = mouseX;
            mapPressY = mouseY;
            dragCenterX = centerX;
            dragCenterZ = centerZ;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (draggingMap && button == 0) {
            double x = (mapPressX - mouseX) / uiScale;
            double y = (mapPressY - mouseY) / uiScale;
            if (Math.abs(x) > 3.0 || Math.abs(y) > 3.0) {
                mapDragged = true;
            }
            if (mapDragged) {
                setMapCenter(dragCenterX + (int) Math.round(x / CELL), dragCenterZ + (int) Math.round(y / CELL));
            }
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (draggingMap && button == 0) {
            draggingMap = false;
            if (!mapDragged) {
                toggleChunk(mouseX, mouseY);
            }
            setDragging(false);
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (!configuration && inside(mouseX / uiScale - leftPos, mouseY / uiScale - topPos, GRID_X, GRID_Y, CELL * SIDE, CELL * SIDE)) {
            moveMap(hasShiftDown() ? -(int) Math.signum(scrollY) : 0,
                    hasShiftDown() ? 0 : -(int) Math.signum(scrollY));
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (configuration) return super.keyPressed(keyCode, scanCode, modifiers);
        switch (keyCode) {
            case GLFW.GLFW_KEY_LEFT -> moveMap(-1, 0);
            case GLFW.GLFW_KEY_RIGHT -> moveMap(1, 0);
            case GLFW.GLFW_KEY_UP -> moveMap(0, -1);
            case GLFW.GLFW_KEY_DOWN -> moveMap(0, 1);
            default -> { return super.keyPressed(keyCode, scanCode, modifiers); }
        }
        return true;
    }

    @Override
    public void removed() {
        if (mapTexture != null) {
            minecraft.getTextureManager().release(mapTextureId);
            mapTexture = null;
        }
        super.removed();
    }
}
