package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.client.TravelerWorksiteScreen;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerRoster;
import com.traveler.inventory.TravelerMenu;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class TravelerWorksiteNetwork {
    public static final int REFRESH = 0, BEGIN = 1, EDIT = 2, SAVE = 3, JOIN = 4,
            UNBIND = 5, DELETE = 6, FORCE_ON = 7, CANCEL = 8, FORCE_OFF = 9, RESELECT = 10,
            ADD_INPUT = 11, ADD_PROCESSOR = 12, SELECT_OUTPUT = 13, SELECT_RANCH = 14,
            REMOVE_INPUT = 15, REMOVE_PROCESSOR = 16, CLEAR_OUTPUT = 17,
            RANCH_TOGGLE = 18, RANCH_TARGET_DOWN = 19, RANCH_TARGET_UP = 20,
            RANCH_SHEARING = 21, RANCH_EGG_COLLECTION = 22, RANCH_REFRESH = 23, RANCH_EGG_HATCHING = 24,
            KITCHEN_OPEN = 25, ADD_COOKED_MEAL = 26, REMOVE_COOKED_MEAL = 27,
            ADD_SMELT_ITEM = 28, REMOVE_SMELT_ITEM = 29,
            REPAIR_THRESHOLD_DOWN = 30, REPAIR_THRESHOLD_UP = 31,
            ADD_SMELTER = 32, REMOVE_SMELTER = 33,
            ADD_PLOT = 34, REMOVE_PLOT = 35, ADD_WATER = 36, REMOVE_WATER = 37,
            ADD_TABLE = 38, REMOVE_TABLE = 39, ADD_STAND = 40, REMOVE_STAND = 41,
            POTION_TOGGLE = 42, POTION_TARGET_DOWN = 43, POTION_TARGET_UP = 44,
            ORDER_ADD_FROM_HAND = 45, ORDER_REMOVE = 46, ORDER_TARGET_DOWN = 47, ORDER_TARGET_UP = 48,
            ORDER_ADD_POTION = 49;
    public static final UUID NO_TOKEN = new UUID(0L, 0L);
    public static final int MAP_SIDE = 9, MAP_CHUNK_PIXELS = 16, MAP_PIXELS = MAP_SIDE * MAP_CHUNK_PIXELS;
    private static final Map<UUID, MapRequest> MAP_REQUESTS = new HashMap<>();

    private TravelerWorksiteNetwork() {
    }

    public static void register(PayloadRegistrar registrar) {
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteSetup::onTick);
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteSetup::onLogout);
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteSetup::onDimensionChange);
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteNetwork::onMapTick);
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteNetwork::onMapLogout);
        NeoForge.EVENT_BUS.addListener(TravelerWorksiteNetwork::onMapDimensionChange);
        registrar.playToServer(MapRequest.TYPE, MapRequest.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player
                    && TravelerWorksiteSetup.managed(player, payload.menuId()) != null) {
                MAP_REQUESTS.put(player.getUUID(), payload);
            }
        }));
        registrar.playToClient(MapState.TYPE, MapState.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerWorksiteScreen.receiveMap(payload));
            }
        });
        registrar.playToServer(Action.TYPE, Action.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)) {
                return;
            }
            if (payload.action() >= RANCH_TOGGLE && payload.action() <= RANCH_EGG_HATCHING) {
                TravelerEntity rancher = managedRancher(player, payload.menuId());
                if (rancher == null) return;
                String result = "";
                if (payload.action() != RANCH_REFRESH) {
                    if (TravelerWorksiteSetup.current(player, rancher) != null) {
                        result = "ranch_draft";
                    } else {
                        result = payload.site() == null ? "invalid"
                                : TravelerWorksites.get(player.serverLevel()).configureRanch(player, rancher,
                                        payload.site(), payload.action(), payload.index());
                    }
                }
                if (!result.isEmpty()) {
                    player.displayClientMessage(Component.translatable("message.traveler.worksite." + result), true);
                }
                send(player, rancher, payload.menuId(), result);
                return;
            }
            TravelerEntity traveler = TravelerWorksiteSetup.managed(player, payload.menuId());
            boolean skillsPage = traveler == null;
            if (skillsPage) {
                traveler = TravelerWorksiteSetup.managed(player, payload.menuId(), 1);
                if (traveler == null) return;
                Profession profession = traveler.getProgression().getProfession();
                if (profession != Profession.CHEF && profession != Profession.BLACKSMITH
                        && profession != Profession.ALCHEMIST) return;
            }
            int action = payload.action();
            boolean chef = traveler.getProgression().getProfession() == Profession.CHEF;
            boolean blacksmith = traveler.getProgression().getProfession() == Profession.BLACKSMITH;
            boolean alchemist = traveler.getProgression().getProfession() == Profession.ALCHEMIST;
            boolean mealSetting = action == ADD_COOKED_MEAL || action == REMOVE_COOKED_MEAL;
            if (mealSetting && (!skillsPage || !chef)) return;
            boolean smeltItemSetting = action == ADD_SMELT_ITEM || action == REMOVE_SMELT_ITEM;
            if (smeltItemSetting && (!skillsPage || !blacksmith)) return;
            boolean alchemySetting = action >= ADD_PLOT && action <= ORDER_ADD_POTION;
            if (alchemySetting && (!skillsPage || !alchemist)) return;
            boolean materialSetting = action == ADD_INPUT || action == REMOVE_INPUT;
            boolean equipmentSetting = materialSetting || action == ADD_PROCESSOR || action == REMOVE_PROCESSOR;
            boolean smelterSetting = action == ADD_SMELTER || action == REMOVE_SMELTER;
            if (smelterSetting && !blacksmith) return;
            boolean thresholdSetting = action == REPAIR_THRESHOLD_DOWN || action == REPAIR_THRESHOLD_UP;
            if (thresholdSetting && !blacksmith) return;
            boolean kitchenSetting = mealSetting || equipmentSetting || smelterSetting
                    || action == SELECT_OUTPUT || action == CLEAR_OUTPUT;
            boolean itemSetting = mealSetting || smeltItemSetting;
            if (skillsPage) {
                if (action != REFRESH && action != EDIT && action != CANCEL
                        && !(action == SAVE && (chef || blacksmith || alchemist))
                        && !(chef && kitchenSetting)
                        && !(alchemist && (alchemySetting || materialSetting))
                        && !(blacksmith && (equipmentSetting || smelterSetting || thresholdSetting || smeltItemSetting))) return;
            } else if ((chef || alchemist) && kitchenSetting) {
                return;
            }
            var sites = TravelerWorksites.get(player.serverLevel());
            TravelerWorksites.View view = payload.site() == null ? null : sites.views(player).stream()
                    .filter(site -> site.id().equals(payload.site())).findFirst().orElse(null);
            var activeDraft = TravelerWorksiteSetup.current(player, traveler);
            if (action == SAVE || action == CANCEL || action == RESELECT || itemSetting
                    || thresholdSetting || smelterSetting || action >= ADD_INPUT && action <= CLEAR_OUTPUT
                    || alchemySetting
                    || action == KITCHEN_OPEN && activeDraft != null) {
                if (activeDraft == null || !activeDraft.token.equals(payload.token())
                        || itemSetting && !java.util.Objects.equals(activeDraft.site, payload.site())) {
                    send(player, traveler, payload.menuId(), "expired");
                    return;
                }
                if (!skillsPage) {
                    activeDraft.chunks.clear();
                    activeDraft.chunks.addAll(payload.chunks());
                }
            }
            String result = "";
            switch (action) {
                case REFRESH -> { }
                case KITCHEN_OPEN -> {
                    if (!chef && !alchemist) return;
                    if (activeDraft != null && (activeDraft.storage == null || activeDraft.workplace == null)) return;
                    ((TravelerMenu) player.containerMenu).changeView(player, 1, false, 0, false);
                }
                case BEGIN -> result = TravelerWorksiteSetup.begin(player, traveler,
                        Profession.fromId(payload.profession()), null);
                case EDIT -> {
                    var bound = skillsPage ? TravelerWorksites.view(traveler) : null;
                    if (view == null || skillsPage && (activeDraft != null || bound == null || !bound.id().equals(view.id()))) {
                        result = "invalid";
                    } else {
                        result = TravelerWorksiteSetup.begin(player, traveler, Profession.fromId(view.profession()), view);
                        if (result.isEmpty() && (chef || traveler.getProgression().getProfession() == Profession.ALCHEMIST)
                                && !skillsPage) {
                            ((TravelerMenu) player.containerMenu).changeView(player, 1, false, 0, false);
                        }
                    }
                }
                case SAVE -> {
                    var draft = TravelerWorksiteSetup.current(player, traveler);
                    if (draft == null || !draft.token.equals(payload.token())
                            || draft.storage == null || draft.workplace == null) {
                        result = "expired";
                    } else {
                        var saveChunks = new LinkedHashSet<>(payload.chunks());
                        if (skillsPage) {
                            saveChunks.clear();
                            saveChunks.addAll(draft.chunks);
                        }
                        result = sites.register(player, traveler, draft.site, draft.profession,
                                draft.storage, draft.workplace, draft.farmMin, draft.farmMax, draft.settings,
                                saveChunks);
                        if (result.isEmpty()) {
                            if (draft.profession == Profession.ALCHEMIST) {
                                var missing = TravelerAlchemy.missingMaterialsFor(player.serverLevel(), traveler,
                                        draft.settings.alchemy(), draft.settings.inputs(), draft.storage);
                                if (!missing.isEmpty()
                                        && TravelerAlchemy.hasNearbyCollaboratingSmith(player.serverLevel(), traveler)) {
                                    int bottles = 0;
                                    for (var stack : missing) {
                                        if (stack.is(net.minecraft.world.item.Items.GLASS_BOTTLE)) bottles += stack.getCount();
                                    }
                                    if (bottles > 0) {
                                        traveler.getWork().getAlchemy().requestCollaborativeGlass(bottles);
                                    }
                                }
                            }
                            TravelerWorksiteSetup.cancel(player);
                        }
                    }
                }
                case JOIN -> result = view == null ? "invalid" : sites.join(player, traveler, view.id());
                case UNBIND -> result = sites.unbind(player, traveler);
                case DELETE -> result = view == null ? "invalid" : sites.delete(player, traveler, view.id());
                // Legacy clients may still send the removed force-loading actions; ignore them.
                case FORCE_ON, FORCE_OFF -> { }
                case CANCEL -> TravelerWorksiteSetup.cancel(player);
                case RESELECT -> TravelerWorksiteSetup.reselect(player, traveler);
                case ADD_COOKED_MEAL, REMOVE_COOKED_MEAL ->
                    result = payload.meal() == null ? "cooked_meal_invalid"
                            : TravelerWorksiteSetup.configureCookedMeal(player, traveler, action == ADD_COOKED_MEAL, payload.meal());
                case ADD_SMELT_ITEM, REMOVE_SMELT_ITEM ->
                    result = payload.meal() == null ? "smelt_item_invalid"
                            : TravelerWorksiteSetup.configureSmeltItem(player, traveler, action == ADD_SMELT_ITEM, payload.meal());
                case ORDER_ADD_POTION ->
                    result = payload.meal() == null ? "order_invalid"
                            : TravelerWorksiteSetup.configureOrderPotion(player, traveler, payload.index(), payload.meal());
                case ADD_INPUT, ADD_PROCESSOR, SELECT_OUTPUT, SELECT_RANCH, REMOVE_INPUT, REMOVE_PROCESSOR,
                        CLEAR_OUTPUT, REPAIR_THRESHOLD_DOWN, REPAIR_THRESHOLD_UP, ADD_SMELTER, REMOVE_SMELTER,
                        ADD_PLOT, REMOVE_PLOT, ADD_WATER, REMOVE_WATER, ADD_TABLE, REMOVE_TABLE,
                        ADD_STAND, REMOVE_STAND, POTION_TOGGLE, POTION_TARGET_DOWN, POTION_TARGET_UP,
                        ORDER_ADD_FROM_HAND, ORDER_REMOVE, ORDER_TARGET_DOWN, ORDER_TARGET_UP ->
                    result = TravelerWorksiteSetup.configure(player, traveler, payload.action(), payload.index());
                default -> result = "invalid";
            }
            if (!result.isEmpty()) {
                player.displayClientMessage(Component.translatable("message.traveler.worksite." + result), true);
            }
            if (TravelerWorksiteSetup.managed(player, payload.menuId(), skillsPage ? 1 : 3) != null) {
                send(player, traveler, payload.menuId(), result);
            }
        }));
        registrar.playToClient(State.TYPE, State.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> com.traveler.client.TravelerScreen.receiveWorksiteState(payload));
            }
        });
    }

    @Nullable
    private static TravelerEntity managedRancher(ServerPlayer player, int menuId) {        if (!(player.containerMenu instanceof TravelerMenu menu) || menu.containerId != menuId
                || menu.getSelectedTab() != 1 || !menu.stillValid(player)) return null;
        TravelerEntity traveler = menu.getTraveler();
        return traveler != null && traveler.canManage(player) && !TravelerRoster.isStaleDeployment(traveler)
                && traveler.getProgression().getProfession() == Profession.RANCHER ? traveler : null;
    }

    private static void onMapTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % 5 != 0 || MAP_REQUESTS.isEmpty()) {
            return;
        }
        Map<UUID, MapRequest> requests = new HashMap<>(MAP_REQUESTS);
        MAP_REQUESTS.clear();
        requests.forEach((id, request) -> {
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(id);
            if (player != null) sendMap(player, request);
        });
    }

    private static void onMapLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        MAP_REQUESTS.remove(event.getEntity().getUUID());
    }

    private static void onMapDimensionChange(PlayerEvent.PlayerChangedDimensionEvent event) {
        MAP_REQUESTS.remove(event.getEntity().getUUID());
    }

    private static void sendMap(ServerPlayer player, MapRequest request) {
        TravelerEntity traveler = TravelerWorksiteSetup.managed(player, request.menuId());
        if (traveler == null) return;
        var draft = TravelerWorksiteSetup.current(player, traveler);
        Profession current = traveler.getProgression().getProfession();
        Profession profession = draft == null ? current : draft.profession;
        if (!current.isLifeProfession() || current != profession) return;
        ServerLevel level = player.serverLevel();
        BlockPos storage = draft == null ? null : draft.storage;
        BlockPos anchor = storage == null ? traveler.blockPosition() : storage;
        if (draft == null && request.site() != null) {
            var view = TravelerWorksites.get(level).views(player).stream()
                    .filter(site -> site.id().equals(request.site())).findFirst().orElse(null);
            if (view == null || !Profession.fromId(view.profession()).isLifeProfession()) return;
            level = player.server.getLevel(ResourceKey.create(Registries.DIMENSION, view.dimension()));
            if (level == null) return;
            storage = view.storage();
            anchor = storage;
        }
        int anchorX = anchor.getX() >> 4, anchorZ = anchor.getZ() >> 4;
        int centerX = Mth.clamp(request.centerX(), anchorX - 8, anchorX + 8);
        int centerZ = Mth.clamp(request.centerZ(), anchorZ - 8, anchorZ + 8);
        byte[] flags = new byte[MAP_SIDE * MAP_SIDE];
        int[] colors = new int[MAP_PIXELS * MAP_PIXELS];
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int row = 0; row < MAP_SIDE; row++) {
            for (int column = 0; column < MAP_SIDE; column++) {
                int cx = centerX + column - MAP_SIDE / 2, cz = centerZ + row - MAP_SIDE / 2;
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk != null) {
                    int cellFlags = 1;
                    if (level.isPositionEntityTicking(new BlockPos(cx << 4, level.getMinBuildHeight(), cz << 4))) {
                        cellFlags |= 2;
                    }
                    if (storage != null && Math.abs((long) cx - (storage.getX() >> 4)) <= 4
                            && Math.abs((long) cz - (storage.getZ() >> 4)) <= 4 && withinMapBorder(level, cx, cz)) {
                        cellFlags |= 4;
                    }
                    flags[row * MAP_SIDE + column] = (byte) cellFlags;
                }
                for (int z = 0; z < MAP_CHUNK_PIXELS; z++) {
                    for (int x = 0; x < MAP_CHUNK_PIXELS; x++) {
                        int px = column * MAP_CHUNK_PIXELS + x, pz = row * MAP_CHUNK_PIXELS + z;
                        colors[pz * MAP_PIXELS + px] = chunk == null
                                ? ((x / 4 + z / 4) % 2 == 0 ? 0xFF69717C : 0xFF77818C)
                                : sampleMapColor(chunk, x, z, pos);
                    }
                }
            }
        }
        PacketDistributor.sendToPlayer(player, new MapState(request.menuId(), request.requestId(),
                level.dimension().location(), centerX, centerZ, flags, colors));
    }

    private static boolean withinMapBorder(ServerLevel level, int cx, int cz) {
        long minX = (long) cx << 4, minZ = (long) cz << 4;
        if (minX < -30000000L || minZ < -30000000L || minX + 15 >= 30000000L || minZ + 15 >= 30000000L) {
            return false;
        }
        int y = level.getMinBuildHeight();
        return level.getWorldBorder().isWithinBounds(new BlockPos((int) minX, y, (int) minZ))
                && level.getWorldBorder().isWithinBounds(new BlockPos((int) minX + 15, y, (int) minZ + 15));
    }

    private static int sampleMapColor(LevelChunk chunk, int x, int z, BlockPos.MutableBlockPos pos) {
        int height = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
        int minimum = chunk.getMinBuildHeight();
        int y = height;
        for (int depth = 0; depth < 64 && y >= minimum; depth++, y--) {
            pos.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
            MapColor color = chunk.getBlockState(pos).getMapColor(chunk, pos);
            if (color != MapColor.NONE) {
                int north = z == 0 ? height : chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z - 1);
                MapColor.Brightness brightness = north < minimum || north == height ? MapColor.Brightness.NORMAL
                        : height > north ? MapColor.Brightness.HIGH : MapColor.Brightness.LOW;
                return color.calculateRGBColor(brightness);
            }
        }
        return 0xFFACC2D4;
    }

    private static void send(ServerPlayer player, TravelerEntity traveler, int menuId, String message) {
        var draft = TravelerWorksiteSetup.current(player, traveler);
        var bound = TravelerWorksites.view(traveler);
        PacketDistributor.sendToPlayer(player, new State(menuId,
                TravelerConfig.WORKSITE_CHUNK_LIMIT.get(), TravelerConfig.worksiteOwnerLimit(),
                TravelerConfig.WORKSITE_MEMBER_LIMIT.get(),
                TravelerWorksites.get(player.serverLevel()).views(player),
                bound == null ? null : bound.id(), draft == null ? NO_TOKEN : draft.token,
                draft == null ? null : draft.site, draft == null ? traveler.getProgression().getProfession().id()
                        : draft.profession.id(), draft == null ? null : draft.storage,
                draft == null ? null : draft.workplace, draft == null ? null : draft.farmMin,
                draft == null ? null : draft.farmMax,
                draft == null ? TravelerWorksiteSettings.defaults() : draft.settings,
                draft == null ? List.of() : List.copyOf(draft.chunks), message));
    }

    public static void requestMap(int menuId, int requestId, @Nullable UUID site, int centerX, int centerZ) {
        PacketDistributor.sendToServer(new MapRequest(menuId, requestId, site, centerX, centerZ));
    }

    public static void request(int menuId, int action, @Nullable UUID site, UUID token,
            String profession, List<Long> chunks) {
        requestSetting(menuId, action, site, token, profession, chunks, -1);
    }

    public static void requestSetting(int menuId, int action, @Nullable UUID site, UUID token,
            String profession, List<Long> chunks, int index) {
        PacketDistributor.sendToServer(new Action(menuId, action, site, token, profession, chunks, index, null));
    }

    public static void requestCookedMeal(int menuId, @Nullable UUID site, UUID token, ResourceLocation meal, boolean add) {
        PacketDistributor.sendToServer(new Action(menuId, add ? ADD_COOKED_MEAL : REMOVE_COOKED_MEAL,
                site, token, Profession.CHEF.id(), List.of(), -1, meal));
    }

    public static void requestSmeltItem(int menuId, @Nullable UUID site, UUID token, ResourceLocation item, boolean add) {
        PacketDistributor.sendToServer(new Action(menuId, add ? ADD_SMELT_ITEM : REMOVE_SMELT_ITEM,
                site, token, Profession.BLACKSMITH.id(), List.of(), -1, item));
    }

    /** 炼金工坊设置动作（点位增删、携带清单开关与目标数量）；index 为列表下标或药水系列序号。 */
    public static void requestAlchemySetting(int menuId, @Nullable UUID site, UUID token, int action, int index) {
        PacketDistributor.sendToServer(new Action(menuId, action, site, token, Profession.ALCHEMIST.id(),
                List.of(), index, null));
    }

    /** 玩家订单新增：index 为成品形态序号（0 普通 / 1 喷溅 / 2 滞留），potion 为药水注册表 ID。 */
    public static void requestAlchemyOrderPotion(int menuId, @Nullable UUID site, UUID token,
            TravelerWorksiteSettings.PotionForm form, ResourceLocation potion) {
        PacketDistributor.sendToServer(new Action(menuId, ORDER_ADD_POTION, site, token, Profession.ALCHEMIST.id(),
                List.of(), form.ordinal(), potion));
    }

    private static void writeUuid(RegistryFriendlyByteBuf buffer, @Nullable UUID value) {
        buffer.writeBoolean(value != null);
        if (value != null) buffer.writeUUID(value);
    }

    @Nullable
    private static UUID readUuid(RegistryFriendlyByteBuf buffer) {
        return buffer.readBoolean() ? buffer.readUUID() : null;
    }

    private static void writePos(RegistryFriendlyByteBuf buffer, @Nullable BlockPos pos) {
        buffer.writeBoolean(pos != null);
        if (pos != null) buffer.writeBlockPos(pos);
    }

    @Nullable
    private static BlockPos readPos(RegistryFriendlyByteBuf buffer) {
        return buffer.readBoolean() ? buffer.readBlockPos() : null;
    }

    private static List<Long> readChunks(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > 25) throw new DecoderException("Invalid worksite chunk count");
        List<Long> result = new ArrayList<>(count);
        for (int i = 0; i < count; i++) result.add(buffer.readLong());
        return List.copyOf(result);
    }

    private static void writeChunks(RegistryFriendlyByteBuf buffer, List<Long> chunks) {
        buffer.writeVarInt(chunks.size());
        for (long chunk : chunks) buffer.writeLong(chunk);
    }

    private static void writePositions(RegistryFriendlyByteBuf buffer, List<BlockPos> positions) {
        buffer.writeVarInt(positions.size());
        for (BlockPos pos : positions) buffer.writeBlockPos(pos);
    }

    private static List<BlockPos> readPositions(RegistryFriendlyByteBuf buffer, int limit) {
        int count = buffer.readVarInt();
        if (count < 0 || count > limit) throw new DecoderException("Invalid worksite position count");
        List<BlockPos> positions = new ArrayList<>(count);
        for (int i = 0; i < count; i++) positions.add(buffer.readBlockPos());
        return List.copyOf(positions);
    }

    private static void writeSettings(RegistryFriendlyByteBuf buffer, TravelerWorksiteSettings settings) {
        writePos(buffer, settings.ranchMin());
        writePos(buffer, settings.ranchMax());
        buffer.writeVarInt(settings.animals().size());
        for (var rule : settings.animals()) {
            buffer.writeEnum(rule.animal());
            buffer.writeBoolean(rule.enabled());
            buffer.writeVarInt(rule.target());
        }
        writePositions(buffer, settings.inputs());
        writePositions(buffer, settings.processors());
        writePos(buffer, settings.mealOutput());
        buffer.writeBoolean(settings.shearing());
        buffer.writeBoolean(settings.eggCollection());
        buffer.writeBoolean(settings.eggHatching());
        buffer.writeVarInt(settings.cookedMeals().size());
        for (ResourceLocation meal : settings.cookedMeals()) buffer.writeResourceLocation(meal);
        buffer.writeVarInt(settings.repairThreshold());
        writePositions(buffer, settings.smelters());
        buffer.writeVarInt(settings.smeltItems().size());
        for (ResourceLocation item : settings.smeltItems()) buffer.writeResourceLocation(item);
        var alchemy = settings.alchemy();
        writePositions(buffer, alchemy.plots());
        writePositions(buffer, alchemy.stands());
        writePositions(buffer, alchemy.waters());
        writePositions(buffer, alchemy.tables());
        buffer.writeVarInt(alchemy.potions().size());
        for (TravelerWorksiteSettings.PotionRule rule : alchemy.potions()) {
            buffer.writeResourceLocation(rule.potion());
            buffer.writeVarInt(rule.target());
        }
        buffer.writeVarInt(alchemy.orders().size());
        for (TravelerWorksiteSettings.PotionOrder order : alchemy.orders()) {
            buffer.writeEnum(order.form());
            buffer.writeResourceLocation(order.potion());
            buffer.writeVarInt(order.target());
        }
    }

    private static List<ResourceLocation> readCookedMeals(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > TravelerWorksiteSettings.MAX_COOKED_MEALS) {
            throw new DecoderException("Invalid cooked meal count");
        }
        List<ResourceLocation> meals = new ArrayList<>(count);
        for (int i = 0; i < count; i++) meals.add(buffer.readResourceLocation());
        return meals;
    }

    private static TravelerWorksiteSettings readSettings(RegistryFriendlyByteBuf buffer) {
        BlockPos min = readPos(buffer), max = readPos(buffer);
        int count = buffer.readVarInt();
        if (count != TravelerWorksiteSettings.Animal.values().length) throw new DecoderException("Invalid animal rule count");
        List<TravelerWorksiteSettings.AnimalRule> rules = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            var animal = buffer.readEnum(TravelerWorksiteSettings.Animal.class);
            boolean enabled = buffer.readBoolean();
            int target = buffer.readVarInt();
            if (animal.ordinal() != i || target < 0
                    || target > TravelerWorksiteSettings.MAX_ANIMALS) throw new DecoderException("Invalid animal rule");
            rules.add(new TravelerWorksiteSettings.AnimalRule(animal, enabled, target));
        }
        List<BlockPos> inputs = readPositions(buffer, TravelerWorksiteSettings.MAX_INPUTS);
        List<BlockPos> processors = readPositions(buffer, TravelerWorksiteSettings.MAX_PROCESSORS);
        BlockPos mealOutput = readPos(buffer);
        boolean shearing = buffer.readBoolean();
        boolean eggCollection = buffer.readBoolean();
        boolean eggHatching = buffer.readBoolean();
        List<ResourceLocation> cookedMeals = readCookedMeals(buffer);
        int repairThreshold = buffer.readVarInt();
        if (repairThreshold < TravelerWorksiteSettings.MIN_REPAIR_THRESHOLD
                || repairThreshold > TravelerWorksiteSettings.MAX_REPAIR_THRESHOLD) {
            throw new DecoderException("Invalid repair threshold");
        }
        List<BlockPos> smelters = readPositions(buffer, TravelerWorksiteSettings.MAX_SMELTERS);
        List<ResourceLocation> smeltItems = readSmeltItems(buffer);
        List<BlockPos> plots = readPositions(buffer, TravelerWorksiteSettings.MAX_PLOTS);
        List<BlockPos> stands = readPositions(buffer, TravelerWorksiteSettings.MAX_STANDS);
        List<BlockPos> waters = readPositions(buffer, TravelerWorksiteSettings.MAX_WATERS);
        List<BlockPos> tables = readPositions(buffer, TravelerWorksiteSettings.MAX_TABLES);
        List<TravelerWorksiteSettings.PotionRule> potions = readPotionRules(buffer);
        List<TravelerWorksiteSettings.PotionOrder> orders = readPotionOrders(buffer);
        return new TravelerWorksiteSettings(min, max, rules, inputs, processors, mealOutput,
                shearing, eggCollection, eggHatching, cookedMeals, repairThreshold, smelters, smeltItems,
                new TravelerWorksiteSettings.Alchemy(plots, stands, waters, tables, potions, orders));
    }

    private static List<TravelerWorksiteSettings.PotionOrder> readPotionOrders(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > TravelerWorksiteSettings.MAX_ORDERS) {
            throw new DecoderException("Invalid alchemy potion order count");
        }
        List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(count);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (int i = 0; i < count; i++) {
            var form = buffer.readEnum(TravelerWorksiteSettings.PotionForm.class);
            ResourceLocation potion = buffer.readResourceLocation();
            int target = buffer.readVarInt();
            if (potion == null || target < TravelerWorksiteSettings.MIN_POTION_TARGET
                    || target > TravelerWorksiteSettings.MAX_POTION_TARGET
                    || !seen.add(form.name() + "|" + potion)) {
                throw new DecoderException("Invalid alchemy potion order");
            }
            orders.add(new TravelerWorksiteSettings.PotionOrder(form, potion, target));
        }
        return orders;
    }

    private static List<TravelerWorksiteSettings.PotionRule> readPotionRules(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > TravelerWorksiteSettings.MAX_POTIONS) {
            throw new DecoderException("Invalid alchemy potion rule count");
        }
        List<TravelerWorksiteSettings.PotionRule> rules = new ArrayList<>(count);
        java.util.Set<ResourceLocation> seen = new java.util.HashSet<>();
        for (int i = 0; i < count; i++) {
            ResourceLocation potion = buffer.readResourceLocation();
            int target = buffer.readVarInt();
            if (!com.traveler.entity.TravelerProgression.isAlchemyPotionSeries(potion)
                    || target < TravelerWorksiteSettings.MIN_POTION_TARGET
                    || target > TravelerWorksiteSettings.MAX_POTION_TARGET
                    || !seen.add(potion)) {
                throw new DecoderException("Invalid alchemy potion rule");
            }
            rules.add(new TravelerWorksiteSettings.PotionRule(potion, target));
        }
        return rules;
    }

    private static List<ResourceLocation> readSmeltItems(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count < 0 || count > TravelerWorksiteSettings.MAX_SMELT_ITEMS) {
            throw new DecoderException("Invalid smelt item count");
        }
        List<ResourceLocation> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) items.add(buffer.readResourceLocation());
        return items;
    }

    private static byte[] readMapFlags(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count != MAP_SIDE * MAP_SIDE) throw new DecoderException("Invalid worksite map flag count");
        byte[] flags = new byte[count];
        buffer.readBytes(flags);
        return flags;
    }

    private static int[] readMapColors(RegistryFriendlyByteBuf buffer) {
        int count = buffer.readVarInt();
        if (count != MAP_PIXELS * MAP_PIXELS) throw new DecoderException("Invalid worksite map color count");
        int[] colors = new int[count];
        for (int i = 0; i < count; i++) colors[i] = buffer.readInt();
        return colors;
    }

    public record MapRequest(int menuId, int requestId, @Nullable UUID site, int centerX, int centerZ)
            implements CustomPacketPayload {
        public static final Type<MapRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "worksite_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MapRequest> STREAM_CODEC = StreamCodec.of((buffer, payload) -> {
            buffer.writeVarInt(payload.menuId());
            buffer.writeVarInt(payload.requestId());
            writeUuid(buffer, payload.site());
            buffer.writeInt(payload.centerX());
            buffer.writeInt(payload.centerZ());
        }, buffer -> new MapRequest(buffer.readVarInt(), buffer.readVarInt(), readUuid(buffer),
                buffer.readInt(), buffer.readInt()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record MapState(int menuId, int requestId, ResourceLocation dimension, int centerX, int centerZ,
            byte[] flags, int[] colors) implements CustomPacketPayload {
        public static final Type<MapState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "worksite_map_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MapState> STREAM_CODEC = StreamCodec.of((buffer, payload) -> {
            if (payload.flags().length != MAP_SIDE * MAP_SIDE || payload.colors().length != MAP_PIXELS * MAP_PIXELS) {
                throw new EncoderException("Invalid worksite map dimensions");
            }
            buffer.writeVarInt(payload.menuId());
            buffer.writeVarInt(payload.requestId());
            buffer.writeResourceLocation(payload.dimension());
            buffer.writeInt(payload.centerX());
            buffer.writeInt(payload.centerZ());
            buffer.writeVarInt(payload.flags().length);
            buffer.writeBytes(payload.flags());
            buffer.writeVarInt(payload.colors().length);
            for (int color : payload.colors()) buffer.writeInt(color);
        }, buffer -> new MapState(buffer.readVarInt(), buffer.readVarInt(), buffer.readResourceLocation(),
                buffer.readInt(), buffer.readInt(), readMapFlags(buffer), readMapColors(buffer)));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record Action(int menuId, int action, @Nullable UUID site, UUID token, String profession,
            List<Long> chunks, int index, @Nullable ResourceLocation meal) implements CustomPacketPayload {
        public static final Type<Action> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "worksite_action"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Action> STREAM_CODEC = StreamCodec.of((buffer, payload) -> {
            buffer.writeVarInt(payload.menuId());
            buffer.writeVarInt(payload.action());
            writeUuid(buffer, payload.site());
            buffer.writeUUID(payload.token());
            buffer.writeUtf(payload.profession(), 32);
            writeChunks(buffer, payload.chunks());
            buffer.writeVarInt(payload.index());
            buffer.writeBoolean(payload.meal() != null);
            if (payload.meal() != null) buffer.writeResourceLocation(payload.meal());
        }, buffer -> new Action(buffer.readVarInt(), buffer.readVarInt(), readUuid(buffer), buffer.readUUID(),
                buffer.readUtf(32), readChunks(buffer), buffer.readVarInt(),
                buffer.readBoolean() ? buffer.readResourceLocation() : null));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record State(int menuId, int chunkLimit, int ownerLimit, int memberLimit,
            List<TravelerWorksites.View> sites, @Nullable UUID bound, UUID token, @Nullable UUID draftSite,
            String profession, @Nullable BlockPos storage, @Nullable BlockPos workplace,
            @Nullable BlockPos farmMin, @Nullable BlockPos farmMax, TravelerWorksiteSettings settings,
            List<Long> draftChunks, String message)
            implements CustomPacketPayload {
        public static final Type<State> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "worksite_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, State> STREAM_CODEC = StreamCodec.of((buffer, payload) -> {
            buffer.writeVarInt(payload.menuId());
            buffer.writeVarInt(payload.chunkLimit());
            buffer.writeVarInt(payload.ownerLimit());
            buffer.writeVarInt(payload.memberLimit());
            // Wire compatibility: the removed force-loading counter stays in the packet as a zero.
            buffer.writeVarInt(0);
            buffer.writeVarInt(payload.sites().size());
            for (var view : payload.sites()) {
                buffer.writeUUID(view.id());
                buffer.writeUtf(view.profession(), 32);
                buffer.writeResourceLocation(view.dimension());
                buffer.writeBlockPos(view.storage());
                buffer.writeBlockPos(view.workplace());
                writeChunks(buffer, view.chunks());
                buffer.writeVarInt(view.members());
                buffer.writeVarInt(view.workingMembers());
                // Wire compatibility: removed force-loading state and chunk counters stay false/zero.
                buffer.writeBoolean(false);
                buffer.writeUtf(view.error(), 128);
                buffer.writeVarInt(0);
                buffer.writeVarInt(0);
                writePos(buffer, view.farmMin());
                writePos(buffer, view.farmMax());
                writeSettings(buffer, view.settings());
            }
            writeUuid(buffer, payload.bound());
            buffer.writeUUID(payload.token());
            writeUuid(buffer, payload.draftSite());
            buffer.writeUtf(payload.profession(), 32);
            writePos(buffer, payload.storage());
            writePos(buffer, payload.workplace());
            writePos(buffer, payload.farmMin());
            writePos(buffer, payload.farmMax());
            writeSettings(buffer, payload.settings());
            writeChunks(buffer, payload.draftChunks());
            buffer.writeUtf(payload.message(), 128);
        }, buffer -> {
            int menu = buffer.readVarInt(), chunks = buffer.readVarInt(), owners = buffer.readVarInt(), members = buffer.readVarInt();
            buffer.readVarInt();
            int count = buffer.readVarInt();
            if (count < 0 || count > 16) throw new DecoderException("Invalid worksite count");
            List<TravelerWorksites.View> views = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                UUID id = buffer.readUUID();
                String profession = buffer.readUtf(32);
                ResourceLocation dimension = buffer.readResourceLocation();
                BlockPos storage = buffer.readBlockPos();
                BlockPos workplace = buffer.readBlockPos();
                List<Long> chunkList = readChunks(buffer);
                int memberCount = buffer.readVarInt();
                int workingCount = buffer.readVarInt();
                buffer.readBoolean();
                String error = buffer.readUtf(128);
                buffer.readVarInt();
                buffer.readVarInt();
                BlockPos farmMin = readPos(buffer);
                BlockPos farmMax = readPos(buffer);
                views.add(new TravelerWorksites.View(id, profession, dimension, storage, workplace, chunkList,
                        memberCount, workingCount, error, farmMin, farmMax, readSettings(buffer)));
            }
            return new State(menu, chunks, owners, members, List.copyOf(views), readUuid(buffer), buffer.readUUID(),
                    readUuid(buffer), buffer.readUtf(32), readPos(buffer), readPos(buffer), readPos(buffer), readPos(buffer),
                    readSettings(buffer), readChunks(buffer), buffer.readUtf(128));
        });
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }
}
