package com.traveler.worksite;

import com.traveler.TravelerConfig;
import com.traveler.compat.TravelerFarmersDelight;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerProgression;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerWorksites extends SavedData {
    private static final String DATA_NAME = "traveler_worksites";
    private static final int DATA_VERSION = 11;
    private static final int RANCH_TARGET_VERSION = 6;
    private static final int SETUP_RADIUS = 4;
    private static final Factory<TravelerWorksites> FACTORY = new Factory<>(TravelerWorksites::new, TravelerWorksites::load);

    private static final int MAX_REPAIR_ORDERS = 64;

    public record RepairOrder(UUID id, UUID site, UUID customer, String signature, String origin, boolean fixed) { }

    public record View(UUID id, String profession, ResourceLocation dimension, BlockPos storage, BlockPos workplace,
            List<Long> chunks, int members, int workingMembers, String error,
            @Nullable BlockPos farmMin, @Nullable BlockPos farmMax, TravelerWorksiteSettings settings) {
        public View {
            chunks = List.copyOf(chunks);
        }
    }

    private static final class Member {
        private final UUID character;
        private UUID entity;
        private boolean working;

        private Member(UUID character, UUID entity, boolean working) {
            this.character = character;
            this.entity = entity;
            this.working = working;
        }
    }

    private static final class Worksite {
        private final UUID id;
        private final UUID owner;
        private final String profession;
        private final ResourceKey<Level> dimension;
        private final long establishedAt;
        private BlockPos storage;
        private BlockPos workplace;
        @Nullable private BlockPos farmMin;
        @Nullable private BlockPos farmMax;
        private TravelerWorksiteSettings settings = TravelerWorksiteSettings.defaults();
        private boolean settingsInvalid;
        private final LinkedHashSet<Long> chunks;
        private final Map<UUID, Member> members = new LinkedHashMap<>();
        private final List<RepairOrder> repairOrders = new ArrayList<>();

        private Worksite(UUID id, UUID owner, String profession, ResourceKey<Level> dimension,
                BlockPos storage, BlockPos workplace, Set<Long> chunks, long establishedAt) {
            this.id = id;
            this.owner = owner;
            this.profession = profession;
            this.dimension = dimension;
            this.establishedAt = Math.max(0L, establishedAt);
            this.storage = storage.immutable();
            this.workplace = workplace.immutable();
            this.chunks = new LinkedHashSet<>(chunks);
        }

        private int workingMembers() {
            return (int) members.values().stream().filter(member -> member.working).count();
        }
    }

    private int dataVersion = DATA_VERSION;
    private final Map<UUID, Worksite> worksites = new LinkedHashMap<>();
    private final Map<UUID, UUID> memberWorksites = new HashMap<>();
    private final TravelerWorkTasks tasks = new TravelerWorkTasks(this);
    private final TravelerFarming farming = new TravelerFarming(this);
    private final TravelerTrees trees = new TravelerTrees(this);
    private final TravelerFishing fishing = new TravelerFishing(this);
    private final TravelerRanching ranching = new TravelerRanching(this);

    public static TravelerWorksites get(ServerLevel level) {
        return level.getServer().overworld().getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public TravelerWorkTasks tasks() {
        return tasks;
    }

    public TravelerFarming farming() {
        return farming;
    }

    public TravelerTrees trees() {
        return trees;
    }

    boolean ranchDropRecipient(UUID siteId, @Nullable UUID owner, @Nullable UUID recipient) {
        Worksite site = worksites.get(siteId);
        return site != null && (owner == null || site.owner.equals(owner))
                && (recipient == null || site.owner.equals(recipient)
                        || site.members.values().stream().anyMatch(member -> member.entity.equals(recipient)));
    }

    List<View> ranchViews(ServerLevel level) {
        return worksites.values().stream().filter(site -> site.dimension.equals(level.dimension())
                && site.profession.equals(TravelerProgression.Profession.RANCHER.id()))
                .map(site -> view(site, level)).toList();
    }

    public record MealBox(UUID site, BlockPos pos) { }

    public List<MealBox> nearbyMeals(TravelerEntity traveler, double range) {
        List<MealBox> boxes = new ArrayList<>();
        for (Worksite site : worksites.values()) {
            BlockPos pos = site.settings.mealOutput();
            if (pos != null && traveler.distanceToSqr(Vec3.atCenterOf(pos)) <= range * range
                    && isKitchenOf(site, traveler)) boxes.add(new MealBox(site.id, pos));
        }
        boxes.sort(java.util.Comparator.comparingDouble(box -> traveler.distanceToSqr(Vec3.atCenterOf(box.pos()))));
        return boxes;
    }

    private static boolean isKitchenOf(Worksite site, TravelerEntity traveler) {
        return site != null && site.profession.equals(TravelerProgression.Profession.CHEF.id())
                && site.dimension.equals(traveler.level().dimension()) && traveler.ownerId().filter(site.owner::equals).isPresent()
                && !site.settingsInvalid;
    }

    @Nullable
    public Container mealContainer(TravelerEntity traveler, MealBox box) {
        Worksite kitchen = worksites.get(box.site());
        if (!(traveler.level() instanceof ServerLevel level) || !isKitchenOf(kitchen, traveler)
                || !box.pos().equals(kitchen.settings.mealOutput()) || !view(kitchen, level).error().isEmpty()) return null;
        boolean working = traveler.getMovement().getMode() == TravelerMovement.Mode.WORK;
        return TravelerWorkInventory.containerAt(level, box.pos(), point -> kitchen.chunks.contains(chunkAt(point))
                && isEntityTicking(level, chunkAt(point)) && (!working || contains(traveler, point)));
    }

    public List<Long> chunksOf(UUID siteId) {
        Worksite site = worksites.get(siteId);
        return site == null ? List.of() : List.copyOf(site.chunks);
    }

    public List<RepairOrder> repairOrdersFor(UUID customer) {
        List<RepairOrder> result = new ArrayList<>();
        for (Worksite site : worksites.values()) {
            if (!site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())) continue;
            for (RepairOrder order : site.repairOrders) {
                if (order.customer().equals(customer)) result.add(order);
            }
        }
        return result;
    }

    public boolean canAddRepairOrders(UUID siteId, int count) {
        Worksite site = worksites.get(siteId);
        return site != null && site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                && site.repairOrders.size() + Math.max(0, count) <= MAX_REPAIR_ORDERS;
    }

    public void addRepairOrder(UUID siteId, UUID customer, String signature, String origin) {
        Worksite site = worksites.get(siteId);
        if (site == null || !site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                || signature.isEmpty() || signature.length() > 4096 || !validRepairOrigin(origin)
                || site.repairOrders.size() >= MAX_REPAIR_ORDERS) return;
        site.repairOrders.add(new RepairOrder(UUID.randomUUID(), site.id, customer, signature, origin, false));
        setDirty();
    }

    public void markRepairFixed(UUID siteId, String signature) {
        Worksite site = worksites.get(siteId);
        if (site == null || signature == null || signature.isEmpty()) return;
        for (int i = 0; i < site.repairOrders.size(); i++) {
            RepairOrder order = site.repairOrders.get(i);
            if (!order.fixed() && order.signature().equals(signature)) {
                site.repairOrders.set(i, new RepairOrder(order.id(), order.site(), order.customer(),
                        order.signature(), order.origin(), true));
                setDirty();
                return;
            }
        }
    }

    public void removeRepairOrder(UUID siteId, UUID orderId) {
        Worksite site = worksites.get(siteId);
        if (site != null && site.repairOrders.removeIf(order -> order.id().equals(orderId))) {
            setDirty();
        }
    }

    public void removeRepairOrdersForCustomer(UUID customer) {
        boolean changed = false;
        for (Worksite site : worksites.values()) {
            changed |= site.repairOrders.removeIf(order -> order.customer().equals(customer));
        }
        if (changed) setDirty();
    }

    public static void removeOrdersForCustomer(ServerLevel level, UUID customer) {
        get(level).removeRepairOrdersForCustomer(customer);
    }

    private static boolean validRepairOrigin(String origin) {
        if ("SUPPLIES".equals(origin)) return true;
        for (var slot : net.minecraft.world.entity.EquipmentSlot.values()) {
            if (slot.name().equals(origin)) return true;
        }
        return false;
    }

    /** 返回铁匠铺视图；不要求配置有效，调用方自行检查 error。 */
    @Nullable
    public View blacksmithSite(UUID siteId, @Nullable UUID owner, ServerLevel level) {
        Worksite site = siteId == null ? null : worksites.get(siteId);
        if (site == null || !site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                || !site.dimension.equals(level.dimension())
                || owner != null && !site.owner.equals(owner)) return null;
        return view(site, level);
    }

    public List<View> blacksmithViews(UUID owner, ServerLevel level) {
        List<View> result = new ArrayList<>();
        for (Worksite site : worksites.values()) {
            if (!site.owner.equals(owner) || !site.dimension.equals(level.dimension())
                    || !site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())) continue;
            View view = view(site, level);
            if (!view.error().isEmpty() || !hasLiveBlacksmith(site, level)) continue;
            result.add(view);
        }
        return result;
    }

    public boolean hasLiveBlacksmith(UUID siteId, ServerLevel level) {
        Worksite site = worksites.get(siteId);
        return site != null && site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                && hasLiveBlacksmith(site, level);
    }

    private static boolean hasLiveBlacksmith(Worksite site, ServerLevel level) {
        for (Member member : site.members.values()) {
            Entity entity = level.getEntity(member.entity);
            if (entity instanceof TravelerEntity traveler && traveler.isAlive() && !traveler.isRemoved()
                    && traveler.level() == level
                    && traveler.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH) {
                return true;
            }
        }
        return false;
    }

    /** 铁匠铺箱内是否有铁匠正在处理（计划、搬运位或待回箱）该签名的装备。 */
    public boolean repairInFlight(UUID siteId, ServerLevel level, String signature) {
        Worksite site = worksites.get(siteId);
        if (site == null || signature == null || signature.isEmpty()) return false;
        for (Member member : site.members.values()) {
            Entity entity = level.getEntity(member.entity);
            if (entity instanceof TravelerEntity traveler && traveler.isAlive() && !traveler.isRemoved()
                    && traveler.level() == level
                    && traveler.getProgression().getProfession() == TravelerProgression.Profession.BLACKSMITH
                    && traveler.getWork().smithingHolds(level, signature)) {
                return true;
            }
        }
        return false;
    }

    public boolean sitePointLoaded(ServerLevel level, UUID siteId, BlockPos pos) {
        Worksite site = worksites.get(siteId);
        return site != null && site.dimension.equals(level.dimension())
                && site.chunks.contains(chunkAt(pos)) && isEntityTicking(level, chunkAt(pos))
                && !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos);
    }

    @Nullable
    public static Container repairContainer(ServerLevel level, UUID siteId, BlockPos pos) {
        TravelerWorksites data = get(level);
        Worksite site = siteId == null ? null : data.worksites.get(siteId);
        if (site == null || !site.dimension.equals(level.dimension())
                || !site.chunks.contains(chunkAt(pos))) return null;
        return TravelerWorkInventory.containerAt(level, pos,
                point -> site.chunks.contains(chunkAt(point)) && isEntityTicking(level, chunkAt(point)));
    }

    List<UUID> lumberSites(ResourceLocation dimension, BlockPos pos) {
        return worksites.values().stream().filter(site -> site.dimension.location().equals(dimension)
                && site.profession.equals(TravelerProgression.Profession.LUMBERJACK.id())
                && site.chunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4)))
                .map(site -> site.id).toList();
    }

    boolean lumberSite(UUID id, ResourceLocation dimension, BlockPos pos) {
        Worksite site = worksites.get(id);
        return site != null && site.profession.equals(TravelerProgression.Profession.LUMBERJACK.id())
                && site.dimension.location().equals(dimension)
                && site.chunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4));
    }

    /** 工作区建立时的世界游戏时间，用于只采伐建立之后成长的树。 */
    long establishedAt(UUID id) {
        Worksite site = worksites.get(id);
        return site == null ? Long.MAX_VALUE : site.establishedAt;
    }

    public TravelerRanching ranching() {
        return ranching;
    }

    public TravelerFishing fishing() {
        return fishing;
    }

    boolean taskRegistered(UUID siteId, ResourceLocation dimension, BlockPos pos) {
        Worksite site = worksites.get(siteId);
        return site != null && site.dimension.location().equals(dimension)
                && site.chunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4))
                && (!site.profession.equals(TravelerProgression.Profession.FARMER.id())
                    || farming.contains(siteId, dimension, pos))
                && (!site.profession.equals(TravelerProgression.Profession.FISHER.id())
                    || site.workplace.equals(pos))
                && (!site.profession.equals(TravelerProgression.Profession.CHEF.id())
                    || site.settings.processors().contains(pos))
                && (!site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                    || site.settings.processors().contains(pos) || site.settings.smelters().contains(pos))
                && (!site.profession.equals(TravelerProgression.Profession.ALCHEMIST.id())
                    || site.settings.alchemy().plots().contains(pos) || site.settings.alchemy().stands().contains(pos)
                    || site.settings.alchemy().waters().contains(pos) || site.settings.alchemy().tables().contains(pos));
    }

    public List<View> views(ServerPlayer player) {
        return worksites.values().stream().filter(site -> site.owner.equals(player.getUUID()))
                .map(site -> view(site, player.server.getLevel(site.dimension))).toList();
    }

    @Nullable
    public static View view(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return null;
        }
        TravelerWorksites data = get(level);
        Worksite site = data.siteFor(traveler.getCharacterId().orElseThrow());
        return site == null ? null : data.view(site, level.getServer().getLevel(site.dimension));
    }

    @Nullable
    public static View viewById(ServerLevel level, UUID siteId) {
        TravelerWorksites data = get(level);
        Worksite site = data.worksites.get(siteId);
        return site == null || !site.dimension.equals(level.dimension()) ? null : data.view(site, level);
    }

    @Nullable
    private Worksite siteFor(UUID character) {
        UUID id = memberWorksites.get(character);
        return id == null ? null : worksites.get(id);
    }

    private View view(Worksite site, @Nullable ServerLevel level) {
        List<Long> chunks = List.copyOf(site.chunks);
        View result = new View(site.id, site.profession, site.dimension.location(), site.storage, site.workplace,
                chunks, site.members.size(), site.workingMembers(),
                site.settingsInvalid ? "life_settings" : "", site.farmMin, site.farmMax, site.settings);
        if (result.error().isEmpty() && lifeSettings(site.profession)) {
            String error = level == null ? "invalid_dimension"
                    : settingsError(level, result, site.owner, site.id);
            if (!error.isEmpty()) {
                result = new View(result.id(), result.profession(), result.dimension(), result.storage(), result.workplace(),
                        result.chunks(), result.members(), result.workingMembers(), error,
                        result.farmMin(), result.farmMax(), result.settings());
            }
        }
        return result;
    }

    public String register(ServerPlayer player, TravelerEntity traveler, @Nullable UUID siteId,
            TravelerProgression.Profession profession, BlockPos storage, BlockPos workplace,
            @Nullable BlockPos farmMin, @Nullable BlockPos farmMax, TravelerWorksiteSettings settings, Set<Long> chunks) {
        ServerLevel level = player.serverLevel();
        UUID character = traveler.getCharacterId().orElse(null);
        if (character == null || !player.isAlive() || player.isSpectator() || !traveler.isAlive() || traveler.isRemoved()
                || traveler.distanceToSqr(player) > 1024.0 || !traveler.canManage(player) || traveler.level() != level
                || !profession.isLifeProfession()) {
            return "unavailable";
        }
        TravelerProgression.Profession current = traveler.getProgression().getProfession();
        if (current != profession) {
            return "profession";
        }
        Worksite site = siteId == null ? null : worksites.get(siteId);
        if (siteId != null && (site == null || !site.owner.equals(player.getUUID()))) {
            return "invalid";
        }
        if (site != null && (!site.dimension.equals(level.dimension()) || !site.profession.equals(profession.id()))) {
            return "profession";
        }
        if (site != null && profession == TravelerProgression.Profession.RANCHER) {
            settings = new TravelerWorksiteSettings(settings.ranchMin(), settings.ranchMax(), site.settings.animals(),
                    settings.inputs(), settings.processors(), settings.mealOutput(), site.settings.shearing(),
                    site.settings.eggCollection(), site.settings.eggHatching(), site.settings.cookedMeals(),
                    settings.repairThreshold(), settings.smelters(), settings.smeltItems(), settings.alchemy());
        }
        settings = normalizeChefSettings(profession.id(), storage, settings);
        if (chunks.isEmpty() || chunks.size() > TravelerConfig.WORKSITE_CHUNK_LIMIT.get()) {
            return "chunk_limit";
        }
        if (!validPoint(level, player, storage) || !validPoint(level, player, workplace)) {
            return "point_unavailable";
        }
        if (!chunks.contains(ChunkPos.asLong(storage.getX() >> 4, storage.getZ() >> 4))
                || !chunks.contains(ChunkPos.asLong(workplace.getX() >> 4, workplace.getZ() >> 4))) {
            return "required_chunks";
        }
        for (long packed : chunks) {
            ChunkPos pos = new ChunkPos(packed);
            if (!withinBorder(level, pos) || level.getChunkSource().getChunkNow(pos.x, pos.z) == null) {
                return "chunk_unavailable";
            }
            if (!withinSetupRange(storage, pos)) {
                return "point_unavailable";
            }
        }
        TravelerFarming.Range farm = null;
        if (profession == TravelerProgression.Profession.FARMER) {
            farm = TravelerFarming.range(farmMin, farmMax);
            if (farm == null) return "farm_range";
            if (!validPoint(level, player, farm.min()) || !validPoint(level, player, farm.max())
                    || level.isOutsideBuildHeight(farm.min().below())) return "point_unavailable";
            for (int x = farm.min().getX() >> 4; x <= farm.max().getX() >> 4; x++) {
                for (int z = farm.min().getZ() >> 4; z <= farm.max().getZ() >> 4; z++) {
                    if (!chunks.contains(ChunkPos.asLong(x, z))) return "farm_chunks";
                }
            }
            workplace = farm.min();
        }
        if (lifeSettings(profession.id())) {
            String settingsProblem = settingsShapeError(profession.id(), storage, workplace, chunks, settings,
                    TravelerConfig.RANCH_VOLUME_LIMIT.get());
            if (!settingsProblem.isEmpty()) return settingsProblem;
            if (!settings.cookedMeals().isEmpty() && (profession != TravelerProgression.Profession.CHEF
                    || !TravelerWorksiteSettings.cookingChoices(traveler).containsAll(settings.cookedMeals()))) {
                return "cooked_meal_invalid";
            }
            if (profession == TravelerProgression.Profession.BLACKSMITH && !settings.smeltItems().isEmpty()) {
                if (!TravelerWorksiteSettings.smeltingChoices(traveler).containsAll(settings.smeltItems())) {
                    return "smelt_item_invalid";
                }
                if (TravelerWorksiteSettings.smeltChainConflict(level.getRecipeManager(),
                        traveler.registryAccess(), settings.smeltItems())) return "smelt_chain";
            }
            for (BlockPos point : settingPoints(settings)) {
                if (!validPoint(level, player, point)) return "point_unavailable";
            }
            View proposed = new View(site == null ? UUID.randomUUID() : site.id, profession.id(),
                    level.dimension().location(), storage, workplace, List.copyOf(chunks), 0, 0, "",
                    farmMin, farmMax, settings);
            settingsProblem = settingsError(level, proposed, player.getUUID(), site == null ? null : site.id);
            if (!settingsProblem.isEmpty()) return settingsProblem;
            Predicate<BlockPos> allowed = point -> chunks.contains(chunkAt(point)) && validPoint(level, player, point);
            for (BlockPos point : containerPoints(storage, settings)) {
                if (TravelerWorkInventory.containerPositions(level, point, allowed).isEmpty()) return "point_unavailable";
            }
        } else {
            settings = TravelerWorksiteSettings.defaults();
        }
        long ownerSiteCount = worksites.values().stream().filter(value -> value.owner.equals(player.getUUID())).count();
        if (site == null && ownerSiteCount >= TravelerConfig.worksiteOwnerLimit()) {
            return "site_limit";
        }
        Worksite previous = siteFor(character);
        if (previous != null && (site == null || !previous.id.equals(site.id))) {
            return "member_bound";
        }
        if (site != null && !site.members.containsKey(character)
                && site.members.size() >= TravelerConfig.WORKSITE_MEMBER_LIMIT.get()) {
            return "member_limit";
        }
        if (level.getBlockEntity(storage) == null || !(level.getBlockEntity(storage) instanceof net.minecraft.world.Container)) {
            return "storage";
        }
        if (site != null && !chunks.containsAll(site.chunks) && !wakeWorkingMembers(site, player.server)) {
            return "wake_blocked";
        }
        if (site == null) {
            site = new Worksite(siteId == null ? UUID.randomUUID() : siteId, player.getUUID(), profession.id(),
                    level.dimension(), storage, workplace, chunks, level.getGameTime());
            worksites.put(site.id, site);
        } else {
            site.storage = storage.immutable();
            site.workplace = workplace.immutable();
            site.chunks.clear();
            site.chunks.addAll(chunks);
            for (Member member : site.members.values()) {
                TravelerEntity loaded = findLoaded(player.server, member.entity);
                if (loaded != null) {
                    loaded.getWork().interrupt();
                    loaded.getWork().getInventory().clearReservations();
                }
            }
        }
        site.settings = settings;
        site.settingsInvalid = false;
        site.farmMin = farm == null ? null : farm.min();
        site.farmMax = farm == null ? null : farm.max();
        farming.configure(site.id, site.dimension.location(), site.farmMin, site.farmMax);
        tasks.refreshSite(site.id);
        trees.configure(site.id);
        ranching.configure(site.id);
        site.members.put(character, new Member(character, traveler.getUUID(),
                traveler.getMovement().getMode() == TravelerMovement.Mode.WORK));
        memberWorksites.put(character, site.id);
        setDirty();
        return "";
    }

    public String join(ServerPlayer player, TravelerEntity traveler, UUID siteId) {
        Worksite site = worksites.get(siteId);
        UUID character = traveler.getCharacterId().orElse(null);
        if (site == null || !site.owner.equals(player.getUUID()) || character == null
                || !traveler.canManage(player) || traveler.level() != player.level()
                || !site.dimension.equals(traveler.level().dimension())) {
            return "unavailable";
        }
        TravelerProgression.Profession profession = TravelerProgression.Profession.fromId(site.profession);
        TravelerProgression.Profession current = traveler.getProgression().getProfession();
        if (!profession.isLifeProfession() || current != profession) {
            return "profession";
        }
        UUID prior = memberWorksites.get(character);
        if (prior != null && !prior.equals(siteId)) {
            return "member_bound";
        }
        if (!site.members.containsKey(character) && site.members.size() >= TravelerConfig.WORKSITE_MEMBER_LIMIT.get()) {
            return "member_limit";
        }
        site.members.put(character, new Member(character, traveler.getUUID(),
                traveler.getMovement().getMode() == TravelerMovement.Mode.WORK));
        memberWorksites.put(character, siteId);
        setDirty();
        return "";
    }

    /** 炼金订单完成后自动移除指定序号的玩家订单（按从大到小排列的序号逐项删除）。 */
    public boolean removeAlchemyOrders(TravelerEntity traveler, List<Integer> indexes) {
        if (!(traveler.level() instanceof ServerLevel level) || indexes == null || indexes.isEmpty()) return false;
        UUID character = traveler.getCharacterId().orElse(null);
        Worksite site = character == null ? null : siteFor(character);
        Member member = site == null || character == null ? null : site.members.get(character);
        if (site == null || member == null || !member.entity.equals(traveler.getUUID())
                || !site.dimension.equals(level.dimension())
                || !site.profession.equals(TravelerProgression.Profession.ALCHEMIST.id())
                || traveler.getProgression().getProfession() != TravelerProgression.Profession.ALCHEMIST) {
            return false;
        }
        var settings = site.settings;
        List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>(settings.alchemy().orders());
        List<TravelerWorksiteSettings.PotionOrder> kept = new ArrayList<>();
        Set<Integer> drop = new HashSet<>(indexes);
        for (int i = 0; i < orders.size(); i++) {
            if (!drop.contains(i)) kept.add(orders.get(i));
        }
        if (kept.size() == orders.size()) return false;
        site.settings = settings.withAlchemy(settings.alchemy().withOrders(kept));
        setDirty();
        return true;
    }

    public String configureRanch(ServerPlayer player, TravelerEntity traveler, UUID siteId, int action, int index) {
        UUID character = traveler.getCharacterId().orElse(null);
        Worksite site = character == null ? null : siteFor(character);
        Member member = site == null ? null : site.members.get(character);
        if (site == null || !site.id.equals(siteId) || !site.owner.equals(player.getUUID())
                || member == null || !member.entity.equals(traveler.getUUID()) || !traveler.canManage(player)
                || !site.dimension.equals(player.level().dimension())
                || !site.profession.equals(TravelerProgression.Profession.RANCHER.id())
                || traveler.getProgression().getProfession() != TravelerProgression.Profession.RANCHER) {
            return "invalid";
        }
        if (site.settingsInvalid) return "life_settings";
        var settings = site.settings;
        List<TravelerWorksiteSettings.AnimalRule> rules = new ArrayList<>(settings.animals());
        boolean shearing = settings.shearing(), eggCollection = settings.eggCollection(), eggHatching = settings.eggHatching();
        switch (action) {
            case TravelerWorksiteNetwork.RANCH_TOGGLE, TravelerWorksiteNetwork.RANCH_TARGET_DOWN,
                    TravelerWorksiteNetwork.RANCH_TARGET_UP -> {
                if (index < 0 || index >= rules.size()) return "animal_rules";
                var rule = rules.get(index);
                int target = rule.target();
                boolean enabled = rule.enabled();
                if (action == TravelerWorksiteNetwork.RANCH_TOGGLE) enabled = !enabled;
                else target += action == TravelerWorksiteNetwork.RANCH_TARGET_UP ? 1 : -1;
                if (target < 0 || target > TravelerWorksiteSettings.MAX_ANIMALS) return "animal_rules";
                rules.set(index, new TravelerWorksiteSettings.AnimalRule(rule.animal(), enabled, target));
            }
            case TravelerWorksiteNetwork.RANCH_SHEARING -> shearing = !shearing;
            case TravelerWorksiteNetwork.RANCH_EGG_COLLECTION -> eggCollection = !eggCollection;
            case TravelerWorksiteNetwork.RANCH_EGG_HATCHING -> eggHatching = !eggHatching;
            default -> { return "invalid"; }
        }
        site.settings = new TravelerWorksiteSettings(settings.ranchMin(), settings.ranchMax(), rules,
                settings.inputs(), settings.processors(), settings.mealOutput(), shearing, eggCollection, eggHatching,
                settings.cookedMeals(), settings.repairThreshold(), settings.smelters(), settings.smeltItems(),
                settings.alchemy());
        for (Member worker : site.members.values()) {
            TravelerEntity loaded = findLoaded(player.server, worker.entity);
            if (loaded != null) {
                loaded.getWork().interrupt();
                loaded.getNavigation().stop();
                loaded.getWork().getInventory().clearReservations();
            }
        }
        ranching.configure(site.id);
        setDirty();
        return "";
    }

    public String unbind(ServerPlayer player, TravelerEntity traveler) {
        UUID character = traveler.getCharacterId().orElse(null);
        Worksite site = character == null ? null : siteFor(character);
        if (site == null || !site.owner.equals(player.getUUID()) || !traveler.canManage(player)) {
            return "invalid";
        }
        if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && !traveler.getMovement().setMode(TravelerMovement.Mode.FOLLOW)) {
            return "wake_blocked";
        }
        traveler.getWork().interrupt();
        traveler.getWork().getInventory().clearReservations();
        tasks.releaseCharacter(character);
        ranching.releaseCharacter(character);
        removeRepairOrdersForCustomer(character);
        site.members.remove(character);
        memberWorksites.remove(character);
        setDirty();
        return "";
    }

    public String delete(ServerPlayer player, TravelerEntity traveler, UUID siteId) {
        Worksite site = worksites.get(siteId);
        if (site == null || !site.owner.equals(player.getUUID()) || !traveler.canManage(player)) {
            return "invalid";
        }
        MinecraftServer server = player.server;
        if (!wakeWorkingMembers(site, server)) {
            return "wake_blocked";
        }
        tasks.releaseSite(site.id);
        farming.remove(site.id);
        trees.removeSite(site.id);
        ranching.removeSite(site.id);
        for (Member member : site.members.values()) {
            memberWorksites.remove(member.character);
            TravelerEntity loaded = findLoaded(server, member.entity);
            if (loaded != null) {
                loaded.getWork().interrupt();
                loaded.getWork().getInventory().clearReservations();
                if (loaded.getMovement().getMode() == TravelerMovement.Mode.WORK) {
                    loaded.getMovement().setMode(TravelerMovement.Mode.FOLLOW);
                }
            }
        }
        worksites.remove(site.id);
        setDirty();
        return "";
    }

    private static boolean wakeWorkingMembers(Worksite site, MinecraftServer server) {
        List<TravelerEntity> sleepers = new ArrayList<>();
        for (Member member : site.members.values()) {
            TravelerEntity loaded = findLoaded(server, member.entity);
            if (loaded != null && loaded.getMovement().getMode() == TravelerMovement.Mode.WORK && loaded.isSleeping()) {
                if (loaded.getSleep().findWorkWakePosition() == null) {
                    return false;
                }
                sleepers.add(loaded);
            }
        }
        for (TravelerEntity sleeper : sleepers) {
            if (!sleeper.wakeWithinWorksite()) {
                return false;
            }
        }
        return true;
    }

    public static void onModeChanged(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return;
        }
        TravelerWorksites data = get(level);
        data.tasks.release(traveler);
        data.ranching.release(traveler);
        Worksite site = data.siteFor(traveler.getCharacterId().orElseThrow());
        if (site == null) {
            return;
        }
        Member member = site.members.get(traveler.getCharacterId().orElseThrow());
        if (member == null || !member.entity.equals(traveler.getUUID())) {
            return;
        }
        member.working = traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && canWork(traveler);
        data.setDirty();
    }

    public static void onDeath(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return;
        }
        TravelerWorksites data = get(level);
        data.tasks.release(traveler);
        data.ranching.release(traveler);
        UUID character = traveler.getCharacterId().orElseThrow();
        data.removeRepairOrdersForCustomer(character);
        Worksite site = data.siteFor(character);
        if (site == null) {
            return;
        }
        Member member = site.members.get(character);
        if (member != null && member.working) {
            member.working = false;
            data.setDirty();
        }
    }

    public static boolean canWork(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()
                || !traveler.getProgression().getProfession().isLifeProfession()) {
            return false;
        }
        TravelerWorksites data = get(level);
        Worksite site = data.siteFor(traveler.getCharacterId().orElseThrow());
        if (site == null || !site.dimension.equals(level.dimension())
                || !site.profession.equals(traveler.getProgression().getProfession().id())) {
            return false;
        }
        Member member = site.members.get(traveler.getCharacterId().orElseThrow());
        return member != null && member.entity.equals(traveler.getUUID());
    }

    public static boolean contains(TravelerEntity traveler, BlockPos pos) {
        if (!(traveler.level() instanceof ServerLevel level) || !level.getWorldBorder().isWithinBounds(pos)
                || level.isOutsideBuildHeight(pos)) {
            return false;
        }
        Worksite site = get(level).siteFor(traveler.getCharacterId().orElse(null));
        if (site == null || !site.dimension.equals(level.dimension())
                || !site.chunks.contains(ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4))
                || level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null) {
            return false;
        }
        return level.isPositionEntityTicking(pos);
    }

    public static boolean contains(TravelerEntity traveler, Vec3 pos) {
        return contains(traveler, BlockPos.containing(pos));
    }

    public static boolean containsBox(TravelerEntity traveler, AABB box) {
        if (!(traveler.level() instanceof ServerLevel level) || !level.getWorldBorder().isWithinBounds(box)
                || box.minY < level.getMinBuildHeight() || box.maxY > level.getMaxBuildHeight()) {
            return false;
        }
        int minX = net.minecraft.util.Mth.floor(box.minX) >> 4;
        int maxX = net.minecraft.util.Mth.floor(Math.nextDown(box.maxX)) >> 4;
        int minZ = net.minecraft.util.Mth.floor(box.minZ) >> 4;
        int maxZ = net.minecraft.util.Mth.floor(Math.nextDown(box.maxZ)) >> 4;
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                BlockPos sample = new BlockPos(Math.max(x << 4, net.minecraft.util.Mth.floor(box.minX)),
                        net.minecraft.util.Mth.floor(box.minY), Math.max(z << 4, net.minecraft.util.Mth.floor(box.minZ)));
                if (!contains(traveler, sample)) {
                    return false;
                }
            }
        }
        return true;
    }

    @Nullable
    public static BlockPos workplace(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return null;
        }
        Worksite site = get(level).siteFor(traveler.getCharacterId().orElse(null));
        return site == null ? null : site.workplace;
    }

    @Nullable
    public static BlockPos storage(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return null;
        }
        Worksite site = get(level).siteFor(traveler.getCharacterId().orElse(null));
        return site == null ? null : site.storage;
    }

    @Nullable
    public static UUID siteId(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return null;
        }
        Worksite site = get(level).siteFor(traveler.getCharacterId().orElse(null));
        return site == null ? null : site.id;
    }

    private static boolean isEntityTicking(ServerLevel level, long chunk) {
        return level.getChunkSource().getChunkNow(ChunkPos.getX(chunk), ChunkPos.getZ(chunk)) != null
                && level.isPositionEntityTicking(new BlockPos(ChunkPos.getX(chunk) << 4,
                        level.getMinBuildHeight(), ChunkPos.getZ(chunk) << 4));
    }

    private void offerFishingTasks() {
        for (Worksite site : worksites.values()) {
            if (site.profession.equals(TravelerProgression.Profession.FISHER.id())) {
                tasks.offer(site.id, site.dimension.location(), site.workplace, TravelerFishing.KIND);
            }
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        TravelerWorksites data = get(event.getServer().overworld());
        data.offerFishingTasks();
        data.tasks.tick(event.getServer());
    }

    public static void onEntityJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof TravelerEntity traveler)
                || traveler.getCharacterId().isEmpty()) {
            return;
        }
        TravelerWorksites data = get(level);
        Worksite site = data.siteFor(traveler.getCharacterId().orElseThrow());
        if (site == null) {
            traveler.getWork().getInventory().clearReservations();
            if (traveler.getMovement().getMode() == TravelerMovement.Mode.WORK) {
                traveler.getMovement().setMode(TravelerMovement.Mode.FOLLOW);
            }
            return;
        }
        Member member = site.members.get(traveler.getCharacterId().orElseThrow());
        if (member != null) {
            if (!member.entity.equals(traveler.getUUID())) {
                member.entity = traveler.getUUID();
                data.setDirty();
            }
            boolean working = traveler.getMovement().getMode() == TravelerMovement.Mode.WORK && canWork(traveler);
            if (member.working != working) {
                member.working = working;
                data.setDirty();
            }
        }
    }

    public static void onEntityLeave(EntityLeaveLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof TravelerEntity traveler)
                || traveler.getCharacterId().isEmpty()) {
            return;
        }
        get(level).tasks.release(traveler);
        get(level).ranching.release(traveler);
        if (!traveler.isAlive() || traveler.getHealth() <= 0.0F) {
            onDeath(traveler);
        }
    }

    public static void onLevelSave(LevelEvent.Save event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TravelerWorksites data = get(level);
            if (data.isDirty()) {
                level.getServer().overworld().getDataStorage().save();
            }
        }
    }

    private static boolean lifeSettings(String profession) {
        return profession.equals("rancher") || profession.equals("chef") || profession.equals("blacksmith")
                || profession.equals("alchemist");
    }

    private static long chunkAt(BlockPos pos) {
        return ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
    }

    private static List<BlockPos> settingPoints(TravelerWorksiteSettings settings) {
        List<BlockPos> points = new ArrayList<>(settings.inputs());
        points.addAll(settings.processors());
        points.addAll(settings.smelters());
        TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
        points.addAll(alchemy.plots());
        points.addAll(alchemy.stands());
        points.addAll(alchemy.waters());
        points.addAll(alchemy.tables());
        if (settings.ranchMin() != null) points.add(settings.ranchMin());
        if (settings.ranchMax() != null) points.add(settings.ranchMax());
        if (settings.mealOutput() != null) points.add(settings.mealOutput());
        return points;
    }

    private static List<BlockPos> containerPoints(BlockPos storage, TravelerWorksiteSettings settings) {
        List<BlockPos> points = new ArrayList<>(settings.inputs());
        points.add(storage);
        if (settings.mealOutput() != null && !settings.mealOutput().equals(storage)) points.add(settings.mealOutput());
        return points;
    }

    /** Chef storage container and meal box are merged: the bound storage container is the meal box. */
    private static TravelerWorksiteSettings normalizeChefSettings(String profession, BlockPos storage,
            @Nullable TravelerWorksiteSettings settings) {
        if (settings == null || !TravelerProgression.Profession.CHEF.id().equals(profession)) return settings;
        return storage.equals(settings.mealOutput()) ? settings : settings.withMealOutput(storage);
    }

    private static boolean storedPoint(BlockPos point) {
        return point.getX() >= -30000000 && point.getX() < 30000000
                && point.getZ() >= -30000000 && point.getZ() < 30000000
                && point.getY() >= -2048 && point.getY() < 2048;
    }

    private static String settingsShapeError(String profession, BlockPos storage, BlockPos workplace, Set<Long> chunks,
            @Nullable TravelerWorksiteSettings settings, int volumeLimit) {
        if (settings == null || !storedPoint(storage) || !storedPoint(workplace) || chunks.isEmpty() || chunks.size() > 25) {
            return "life_settings";
        }
        if (settings.animals().size() != TravelerWorksiteSettings.Animal.values().length) return "animal_rules";
        for (int index = 0; index < settings.animals().size(); index++) {
            TravelerWorksiteSettings.AnimalRule rule = settings.animals().get(index);
            if (rule.animal() != TravelerWorksiteSettings.Animal.values()[index] || rule.target() < 0
                    || rule.target() > TravelerWorksiteSettings.MAX_ANIMALS) {
                return "animal_rules";
            }
        }
        if (settings.inputs().size() > TravelerWorksiteSettings.MAX_INPUTS) return "input_limit";
        if (settings.processors().size() > TravelerWorksiteSettings.MAX_PROCESSORS) return "processor_limit";
        if (settings.smelters().size() > TravelerWorksiteSettings.MAX_SMELTERS) return "smelter_limit";
        if (settings.smeltItems().size() > TravelerWorksiteSettings.MAX_SMELT_ITEMS) return "smelt_item_limit";
        if (new HashSet<>(settings.inputs()).size() != settings.inputs().size()
                || new HashSet<>(settings.processors()).size() != settings.processors().size()
                || new HashSet<>(settings.smelters()).size() != settings.smelters().size()
                || new HashSet<>(settings.smeltItems()).size() != settings.smeltItems().size()
                || settings.inputs().stream().anyMatch(settings.processors()::contains)
                || settings.inputs().stream().anyMatch(settings.smelters()::contains)
                || settings.processors().stream().anyMatch(settings.smelters()::contains)
                || settings.smelters().contains(storage)
                || settings.mealOutput() != null && (settings.inputs().contains(settings.mealOutput())
                        || settings.processors().contains(settings.mealOutput())
                        || settings.smelters().contains(settings.mealOutput()))) return "container_overlap";
        if (profession.equals("chef") && (settings.inputs().isEmpty() || settings.processors().isEmpty())) return "life_settings";
        if (profession.equals("chef") && !storage.equals(settings.mealOutput())) return "meal_output";
        if (settings.repairThreshold() < TravelerWorksiteSettings.MIN_REPAIR_THRESHOLD
                || settings.repairThreshold() > TravelerWorksiteSettings.MAX_REPAIR_THRESHOLD) return "life_settings";
        if (profession.equals("blacksmith")) {
            if (settings.processors().isEmpty() || !settings.processors().contains(workplace)
                    || settings.mealOutput() != null) return "life_settings";
        } else if (profession.equals("alchemist")) {
            if (!settings.smelters().isEmpty() || !settings.smeltItems().isEmpty()
                    || !settings.processors().isEmpty() || settings.mealOutput() != null) return "life_settings";
            TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
            if (alchemy.plots().size() > TravelerWorksiteSettings.MAX_PLOTS) return "plot_limit";
            if (alchemy.stands().size() > TravelerWorksiteSettings.MAX_STANDS) return "stand_limit";
            if (alchemy.waters().size() > TravelerWorksiteSettings.MAX_WATERS) return "water_limit";
            if (alchemy.tables().size() > TravelerWorksiteSettings.MAX_TABLES) return "table_limit";
            if (alchemy.potions().size() > TravelerWorksiteSettings.MAX_POTIONS) return "potion_limit";
            if (settings.inputs().size() > TravelerWorksiteSettings.MAX_ALCHEMY_MATERIALS) return "material_limit";
            if (new HashSet<>(alchemy.plots()).size() != alchemy.plots().size()
                    || new HashSet<>(alchemy.stands()).size() != alchemy.stands().size()
                    || new HashSet<>(alchemy.waters()).size() != alchemy.waters().size()
                    || new HashSet<>(alchemy.tables()).size() != alchemy.tables().size()) return "container_overlap";
            Set<ResourceLocation> potions = new HashSet<>();
            for (TravelerWorksiteSettings.PotionRule rule : alchemy.potions()) {
                if (!TravelerProgression.isAlchemyPotionSeries(rule.potion())
                        || rule.target() < TravelerWorksiteSettings.MIN_POTION_TARGET
                        || rule.target() > TravelerWorksiteSettings.MAX_POTION_TARGET
                        || !potions.add(rule.potion())) return "potion_invalid";
            }
            if (alchemy.orders().size() > TravelerWorksiteSettings.MAX_ORDERS) return "order_limit";
            Set<String> orders = new HashSet<>();
            for (TravelerWorksiteSettings.PotionOrder order : alchemy.orders()) {
                if (order.potion() == null || order.target() < TravelerWorksiteSettings.MIN_POTION_TARGET
                        || order.target() > TravelerWorksiteSettings.MAX_POTION_TARGET
                        || !net.minecraft.core.registries.BuiltInRegistries.POTION.getOptional(
                                ResourceKey.create(Registries.POTION, order.potion())).isPresent()
                        || !orders.add(order.form().name() + "|" + order.potion())) return "order_invalid";
            }
            if (alchemy.stands().isEmpty() || !alchemy.stands().contains(workplace)) return "life_settings";
        } else if (!settings.smelters().isEmpty() || !settings.smeltItems().isEmpty()
                || !settings.alchemy().isEmpty()) {
            return "life_settings";
        }
        if ((settings.ranchMin() == null) != (settings.ranchMax() == null)
                || profession.equals("rancher") && settings.ranchMin() == null) return "ranch_range";
        if (!chunks.contains(chunkAt(storage)) || !chunks.contains(chunkAt(workplace))) return "life_settings";
        for (long chunk : chunks) {
            ChunkPos pos = new ChunkPos(chunk);
            long x = (long) pos.x << 4;
            long z = (long) pos.z << 4;
            if (x < -30000000L || x + 15 >= 30000000L || z < -30000000L || z + 15 >= 30000000L
                    || !withinSetupRange(storage, pos)) return "life_settings";
        }
        for (BlockPos point : settingPoints(settings)) {
            if (!storedPoint(point)) return "point_unavailable";
        }
        for (BlockPos point : settings.inputs()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        for (BlockPos point : settings.processors()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        for (BlockPos point : settings.smelters()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
        for (BlockPos point : alchemy.plots()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        for (BlockPos point : alchemy.stands()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        for (BlockPos point : alchemy.waters()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        for (BlockPos point : alchemy.tables()) {
            if (!chunks.contains(chunkAt(point))) return "life_settings";
        }
        if (settings.mealOutput() != null && !chunks.contains(chunkAt(settings.mealOutput()))) return "meal_output";
        if (settings.ranchMin() != null) {
            BlockPos a = settings.ranchMin();
            BlockPos b = settings.ranchMax();
            long width = Math.abs((long) a.getX() - b.getX()) + 1;
            long height = Math.abs((long) a.getY() - b.getY()) + 1;
            long depth = Math.abs((long) a.getZ() - b.getZ()) + 1;
            if (width > TravelerWorksiteSettings.MAX_HORIZONTAL || depth > TravelerWorksiteSettings.MAX_HORIZONTAL
                    || height > TravelerWorksiteSettings.MAX_HEIGHT || width * height * depth > volumeLimit
                    || width * height * depth > TravelerWorksiteSettings.MAX_VOLUME) return "ranch_range";
            for (int x = Math.min(a.getX(), b.getX()) >> 4; x <= Math.max(a.getX(), b.getX()) >> 4; x++) {
                for (int z = Math.min(a.getZ(), b.getZ()) >> 4; z <= Math.max(a.getZ(), b.getZ()) >> 4; z++) {
                    if (!chunks.contains(ChunkPos.asLong(x, z))) return "ranch_chunks";
                }
            }
        }
        return "";
    }

    public static String settingsError(ServerLevel level, View view, @Nullable UUID owner, @Nullable UUID ownSiteId) {
        if (!lifeSettings(view.profession())) return "";
        if (view.error().equals("life_settings")) return "life_settings";
        if (!level.dimension().location().equals(view.dimension())) return "invalid_dimension";
        Set<Long> chunks = new LinkedHashSet<>(view.chunks());
        if (chunks.size() != view.chunks().size()) return "life_settings";
        String shapeError = settingsShapeError(view.profession(), view.storage(), view.workplace(), chunks,
                view.settings(), TravelerConfig.RANCH_VOLUME_LIMIT.get());
        if (!shapeError.isEmpty()) return shapeError;
        if (owner != null && sharedSmelter(level, owner, ownSiteId, view)) return "smelter_shared";
        List<BlockPos> points = settingPoints(view.settings());
        points.add(view.storage());
        points.add(view.workplace());
        for (BlockPos point : points) {
            if (level.isOutsideBuildHeight(point) || !level.getWorldBorder().isWithinBounds(point)) return "point_unavailable";
        }
        for (long chunk : chunks) {
            if (!withinBorder(level, new ChunkPos(chunk))) return "point_unavailable";
            if (!isEntityTicking(level, chunk)) return "chunk_unavailable";
        }
        Predicate<BlockPos> allowed = point -> chunks.contains(chunkAt(point)) && !level.isOutsideBuildHeight(point)
                && level.getWorldBorder().isWithinBounds(point) && isEntityTicking(level, chunkAt(point));
        for (BlockPos point : containerPoints(view.storage(), view.settings())) {
            BlockState state = level.getBlockState(point);
            if (state.getBlock() instanceof ChestBlock && state.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                BlockPos partner = point.relative(ChestBlock.getConnectedDirection(state));
                if (!isEntityTicking(level, chunkAt(partner))) return "chunk_unavailable";
                if (!chunks.contains(chunkAt(partner)) || level.isOutsideBuildHeight(partner)
                        || !level.getWorldBorder().isWithinBounds(partner)) return "point_unavailable";
            }
        }
        boolean blacksmith = view.profession().equals("blacksmith");
        for (BlockPos point : view.settings().processors()) {
            BlockState state = level.getBlockState(point);
            if (blacksmith) {
                if (!state.is(BlockTags.ANVIL)) return "processor";
            } else if (!state.is(Blocks.FURNACE) && !state.is(Blocks.SMOKER) && !state.is(Blocks.CRAFTING_TABLE)
                    && !TravelerFarmersDelight.isCookingPot(state)
                    && !TravelerFarmersDelight.isCuttingBoard(state)) return "processor";
        }
        if (blacksmith) {
            for (BlockPos point : view.settings().smelters()) {
                BlockState state = level.getBlockState(point);
                if ((!state.is(Blocks.FURNACE) && !state.is(Blocks.BLAST_FURNACE))
                        || !(level.getBlockEntity(point) instanceof AbstractFurnaceBlockEntity)) return "smelter";
            }
        }
        if (view.profession().equals(TravelerProgression.Profession.ALCHEMIST.id())) {
            TravelerWorksiteSettings.Alchemy alchemy = view.settings().alchemy();
            for (BlockPos point : alchemy.stands()) {
                if (!level.getBlockState(point).is(Blocks.BREWING_STAND)) return "brew_stand";
            }
            for (BlockPos point : alchemy.waters()) {
                if (!TravelerWorksiteSettings.isAlchemyWaterSource(level.getBlockState(point))) return "water_source";
            }
            for (BlockPos point : alchemy.tables()) {
                if (!level.getBlockState(point).is(Blocks.CRAFTING_TABLE)) return "crafting_table";
            }
            for (BlockPos point : alchemy.plots()) {
                if (!level.getBlockState(point).is(Blocks.SOUL_SAND)) return "plot";
            }
        }
        Set<BlockPos> storageParts = new HashSet<>();
        if (blacksmith && level.getBlockEntity(view.storage()) instanceof net.minecraft.world.Container) {
            storageParts.addAll(TravelerWorkInventory.containerPositions(level, view.storage(), allowed));
            if (storageParts.isEmpty()) return "storage";
        }
        Set<BlockPos> inputs = new HashSet<>();
        for (BlockPos point : view.settings().inputs()) {
            if (level.getBlockEntity(point) instanceof AbstractFurnaceBlockEntity) return "storage";
            List<BlockPos> occupied = TravelerWorkInventory.containerPositions(level, point, allowed);
            if (occupied.isEmpty()) return "storage";
            for (BlockPos part : occupied) {
                if (!inputs.add(part)) return "container_overlap";
                if (blacksmith && storageParts.contains(part)) return "container_overlap";
            }
        }
        for (BlockPos point : view.settings().processors()) {
            if (inputs.contains(point)) return "container_overlap";
        }
        if (level.getBlockEntity(view.storage()) instanceof AbstractFurnaceBlockEntity
                || TravelerWorkInventory.containerAt(level, view.storage(), allowed) == null) return "storage";
        if (view.settings().mealOutput() != null && !view.settings().mealOutput().equals(view.storage())) {
            BlockPos output = view.settings().mealOutput();
            if (level.getBlockEntity(output) instanceof AbstractFurnaceBlockEntity) return "storage";
            List<BlockPos> occupied = TravelerWorkInventory.containerPositions(level, output, allowed);
            if (occupied.isEmpty()) return "meal_output";
            for (BlockPos part : occupied) {
                if (inputs.contains(part) || view.settings().processors().contains(part)) return "container_overlap";
            }
        }
        return "";
    }

    private static boolean sharedSmelter(ServerLevel level, UUID owner, @Nullable UUID ownSiteId, View view) {
        TravelerWorksites data = get(level);
        if (view.profession().equals(TravelerProgression.Profession.BLACKSMITH.id())) {
            for (BlockPos point : view.settings().smelters()) {
                if (data.smelterConflictsWithChef(owner, view.dimension(), point, ownSiteId)) return true;
            }
        } else if (view.profession().equals(TravelerProgression.Profession.CHEF.id())) {
            for (BlockPos point : view.settings().processors()) {
                if (data.smelterConflictsWithBlacksmith(owner, view.dimension(), point, ownSiteId)) return true;
            }
        }
        return false;
    }

    /** 指定方块是否已被同一主人在同维度的厨师厨房登记为设备。 */
    public boolean smelterConflictsWithChef(UUID owner, ResourceLocation dimension, BlockPos pos, @Nullable UUID ignoreSite) {
        for (Worksite site : worksites.values()) {
            if (site.owner.equals(owner) && !site.id.equals(ignoreSite)
                    && site.dimension.location().equals(dimension)
                    && site.profession.equals(TravelerProgression.Profession.CHEF.id())
                    && site.settings.processors().contains(pos)) return true;
        }
        return false;
    }

    /** 指定方块是否已被同一主人其他铁匠铺登记为熔炉或高炉。 */
    public boolean smelterConflictsWithBlacksmith(UUID owner, ResourceLocation dimension, BlockPos pos, @Nullable UUID ignoreSite) {
        for (Worksite site : worksites.values()) {
            if (site.owner.equals(owner) && !site.id.equals(ignoreSite)
                    && site.dimension.location().equals(dimension)
                    && site.profession.equals(TravelerProgression.Profession.BLACKSMITH.id())
                    && site.settings.smelters().contains(pos)) return true;
        }
        return false;
    }

    private static boolean validPoint(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.mayInteract(player, pos);
    }

    // The setup grid is centred on the storage chunk, so bound it server-side to the same window.
    private static boolean withinSetupRange(BlockPos storage, ChunkPos chunk) {
        return Math.abs((long) chunk.x - (storage.getX() >> 4)) <= SETUP_RADIUS
                && Math.abs((long) chunk.z - (storage.getZ() >> 4)) <= SETUP_RADIUS;
    }

    private static boolean withinBorder(ServerLevel level, ChunkPos chunk) {
        long minX = (long) chunk.x << 4;
        long minZ = (long) chunk.z << 4;
        long maxX = minX + 15;
        long maxZ = minZ + 15;
        if (minX < -30000000L || minZ < -30000000L || maxX >= 30000000L || maxZ >= 30000000L) {
            return false;
        }
        int y = level.getMinBuildHeight();
        return level.getWorldBorder().isWithinBounds(new BlockPos((int) minX, y, (int) minZ))
                && level.getWorldBorder().isWithinBounds(new BlockPos((int) maxX, y, (int) maxZ));
    }

    @Nullable
    private static TravelerEntity findLoaded(MinecraftServer server, UUID entityId) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity entity = level.getEntity(entityId);
            if (entity instanceof TravelerEntity traveler && !traveler.isRemoved()) {
                return traveler;
            }
        }
        return null;
    }

    private static TravelerWorksites load(CompoundTag tag, HolderLookup.Provider registries) {
        TravelerWorksites data = new TravelerWorksites();
        data.dataVersion = Math.max(DATA_VERSION, tag.getInt("DataVersion"));
        ListTag rows = tag.getList("Worksites", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(row.getString("Dimension"));
            GlobalPos storage = readPosition(row.getCompound("Storage"));
            GlobalPos workplace = readPosition(row.getCompound("Workplace"));
            long[] chunks = row.getLongArray("Chunks");
            if (!row.hasUUID("Id") || !row.hasUUID("Owner") || dimension == null || storage == null || workplace == null
                    || !storage.dimension().location().equals(dimension) || !workplace.dimension().location().equals(dimension)
                    || chunks.length == 0 || chunks.length > 25) {
                continue;
            }
            LinkedHashSet<Long> chunkSet = new LinkedHashSet<>();
            for (long chunk : chunks) {
                chunkSet.add(chunk);
            }
            if (!TravelerProgression.Profession.fromId(row.getString("Profession")).isLifeProfession()
                    || data.worksites.containsKey(row.getUUID("Id"))
                    || !chunkSet.contains(ChunkPos.asLong(storage.pos().getX() >> 4, storage.pos().getZ() >> 4))
                    || !chunkSet.contains(ChunkPos.asLong(workplace.pos().getX() >> 4, workplace.pos().getZ() >> 4))) {
                continue;
            }
            Worksite site = new Worksite(row.getUUID("Id"), row.getUUID("Owner"), row.getString("Profession"),
                    ResourceKey.create(Registries.DIMENSION, dimension), storage.pos(), workplace.pos(), chunkSet,
                    row.getLong("EstablishedAt"));
            TravelerFarming.Range farm = row.contains("FarmMin", Tag.TAG_LONG) && row.contains("FarmMax", Tag.TAG_LONG)
                    && site.profession.equals(TravelerProgression.Profession.FARMER.id())
                    ? TravelerFarming.range(BlockPos.of(row.getLong("FarmMin")), BlockPos.of(row.getLong("FarmMax"))) : null;
            if (farm != null && farm.min().getY() > -2048 && farm.max().getY() < 2047
                    && farm.min().equals(site.workplace)) {
                boolean covered = true;
                for (int x = farm.min().getX() >> 4; x <= farm.max().getX() >> 4; x++) {
                    for (int z = farm.min().getZ() >> 4; z <= farm.max().getZ() >> 4; z++) {
                        covered &= site.chunks.contains(ChunkPos.asLong(x, z));
                    }
                }
                if (covered) {
                    site.farmMin = farm.min();
                    site.farmMax = farm.max();
                }
            }
            data.farming.configure(site.id, dimension, site.farmMin, site.farmMax);
            if (lifeSettings(site.profession)) {
                TravelerWorksiteSettings settings = row.contains("Settings", Tag.TAG_COMPOUND)
                        ? readSettings(row.getCompound("Settings"), dimension, tag.getInt("DataVersion")) : null;
                if (settings != null && site.profession.equals(TravelerProgression.Profession.CHEF.id())
                        && !site.storage.equals(settings.mealOutput())) {
                    settings = settings.withMealOutput(site.storage);
                    data.setDirty();
                }
                site.settingsInvalid = row.contains("SettingsInvalid")
                        && (!row.contains("SettingsInvalid", Tag.TAG_BYTE) || row.getByte("SettingsInvalid") != 0);
                if (settings == null || !settingsShapeError(site.profession, site.storage, site.workplace, site.chunks,
                        settings, TravelerWorksiteSettings.MAX_VOLUME).isEmpty() || chunks.length != chunkSet.size()) {
                    site.settingsInvalid = true;
                } else {
                    if (site.profession.equals(TravelerProgression.Profession.RANCHER.id())
                            && settings.ranchMax().getY() >= settings.ranchMin().getY()
                            && settings.ranchMax().getY() - settings.ranchMin().getY() < 2) {
                        BlockPos top = TravelerWorksiteSettings.ranchTop(settings.ranchMin(), settings.ranchMax());
                        if (storedPoint(top)) {
                            settings = new TravelerWorksiteSettings(settings.ranchMin(), top, settings.animals(),
                                    settings.inputs(), settings.processors(), settings.mealOutput(), settings.shearing(),
                                    settings.eggCollection(), settings.eggHatching(), settings.cookedMeals(),
                                    settings.repairThreshold(), settings.smelters(), settings.smeltItems(),
                                    settings.alchemy());
                            data.setDirty();
                        }
                    }
                    site.settings = settings;
                }
                if (site.settingsInvalid) site.settings = TravelerWorksiteSettings.defaults();
            }
            ListTag members = row.getList("Members", Tag.TAG_COMPOUND);
            for (int memberIndex = 0; memberIndex < members.size(); memberIndex++) {
                CompoundTag memberTag = members.getCompound(memberIndex);
                if (!memberTag.hasUUID("Character") || !memberTag.hasUUID("Entity")) {
                    continue;
                }
                Member member = new Member(memberTag.getUUID("Character"), memberTag.getUUID("Entity"),
                        memberTag.getBoolean("Working"));
                if (!data.memberWorksites.containsKey(member.character)
                        && site.members.putIfAbsent(member.character, member) == null) {
                    data.memberWorksites.put(member.character, site.id);
                }
            }
            ListTag orders = row.getList("RepairOrders", Tag.TAG_COMPOUND);
            for (int orderIndex = 0; orderIndex < orders.size()
                    && site.repairOrders.size() < MAX_REPAIR_ORDERS; orderIndex++) {
                CompoundTag orderTag = orders.getCompound(orderIndex);
                if (!orderTag.hasUUID("Id") || !orderTag.hasUUID("Customer")) continue;
                String signature = orderTag.getString("Item");
                String origin = orderTag.getString("Origin");
                if (signature.isEmpty() || signature.length() > 4096 || !validRepairOrigin(origin)) continue;
                UUID orderId = orderTag.getUUID("Id");
                boolean duplicate = false;
                for (RepairOrder order : site.repairOrders) {
                    if (order.id().equals(orderId)) {
                        duplicate = true;
                        break;
                    }
                }
                if (duplicate) continue;
                site.repairOrders.add(new RepairOrder(orderId, site.id, orderTag.getUUID("Customer"),
                        signature, origin, orderTag.getBoolean("Fixed")));
            }
            data.worksites.put(site.id, site);
        }
        data.farming.load(tag.getCompound("Farming"));
        data.tasks.load(tag.getCompound("Tasks"));
        data.trees.load(tag.getCompound("Trees"), registries);
        if (tag.getInt("DataVersion") < DATA_VERSION) data.setDirty();
        return data;
    }

    @Nullable
    private static TravelerWorksiteSettings readSettings(CompoundTag tag, ResourceLocation dimension, int version) {
        boolean legacy = version < RANCH_TARGET_VERSION;
        if (!tag.contains("Dimension", Tag.TAG_STRING)
                || !dimension.toString().equals(tag.getString("Dimension"))
                || !compoundList(tag, "Animals", 4) || tag.getList("Animals", Tag.TAG_COMPOUND).size() != 4
                || !compoundList(tag, "Inputs", TravelerWorksiteSettings.MAX_INPUTS)
                || !compoundList(tag, "Processors", TravelerWorksiteSettings.MAX_PROCESSORS)) return null;
        List<TravelerWorksiteSettings.AnimalRule> animals = new ArrayList<>();
        ListTag rules = tag.getList("Animals", Tag.TAG_COMPOUND);
        for (int index = 0; index < rules.size(); index++) {
            CompoundTag rule = rules.getCompound(index);
            TravelerWorksiteSettings.Animal animal = TravelerWorksiteSettings.Animal.values()[index];
            if (!rule.contains("Animal", Tag.TAG_STRING) || !rule.getString("Animal").equals(animal.name())
                    || !rule.contains("Enabled", Tag.TAG_BYTE) || rule.getByte("Enabled") < 0 || rule.getByte("Enabled") > 1) return null;
            int target;
            if (rule.contains("Target")) {
                if (!rule.contains("Target", Tag.TAG_INT)) return null;
                target = rule.getInt("Target");
            } else {
                if (!legacy || !rule.contains("Minimum", Tag.TAG_INT) || !rule.contains("Maximum", Tag.TAG_INT)
                        || rule.getInt("Minimum") < 0 || rule.getInt("Minimum") >= rule.getInt("Maximum")) return null;
                target = rule.getInt("Maximum");
            }
            if (target < 0 || target > TravelerWorksiteSettings.MAX_ANIMALS) return null;
            animals.add(new TravelerWorksiteSettings.AnimalRule(animal, rule.getBoolean("Enabled"), target));
        }
        BlockPos ranchMin = null;
        BlockPos ranchMax = null;
        if (tag.contains("RanchMin") || tag.contains("RanchMax")) {
            ranchMin = readSettingPoint(tag, "RanchMin", dimension);
            ranchMax = readSettingPoint(tag, "RanchMax", dimension);
            if (ranchMin == null || ranchMax == null) return null;
        }
        List<BlockPos> inputs = readSettingPoints(tag.getList("Inputs", Tag.TAG_COMPOUND), dimension);
        List<BlockPos> processors = readSettingPoints(tag.getList("Processors", Tag.TAG_COMPOUND), dimension);
        if (inputs == null || processors == null) return null;
        BlockPos output = tag.contains("MealOutput") ? readSettingPoint(tag, "MealOutput", dimension) : null;
        if (tag.contains("MealOutput") && output == null) return null;
        for (String key : List.of("Shearing", "EggCollection", "EggHatching")) {
            if (!tag.contains(key)) {
                if (!legacy) return null;
            } else if (!tag.contains(key, Tag.TAG_BYTE) || tag.getByte(key) < 0 || tag.getByte(key) > 1) return null;
        }
        List<ResourceLocation> cookedMeals = new ArrayList<>();
        if (version >= 7 && tag.contains("CookedMeals")) {
            if (!(tag.get("CookedMeals") instanceof ListTag meals)
                    || meals.size() > TravelerWorksiteSettings.MAX_COOKED_MEALS
                    || !meals.isEmpty() && meals.getElementType() != Tag.TAG_STRING) return null;
            for (int i = 0; i < meals.size(); i++) {
                ResourceLocation meal = ResourceLocation.tryParse(meals.getString(i));
                if (meal == null || meal.getPath().isEmpty()) return null;
                cookedMeals.add(meal);
            }
        }
        int repairThreshold = TravelerWorksiteSettings.DEFAULT_REPAIR_THRESHOLD;
        if (tag.contains("RepairThreshold", Tag.TAG_INT)) {
            repairThreshold = tag.getInt("RepairThreshold");
            if (repairThreshold < TravelerWorksiteSettings.MIN_REPAIR_THRESHOLD
                    || repairThreshold > TravelerWorksiteSettings.MAX_REPAIR_THRESHOLD) return null;
        } else if (tag.contains("RepairThreshold")) {
            return null;
        }
        List<BlockPos> smelters = new ArrayList<>();
        List<ResourceLocation> smeltItems = new ArrayList<>();
        if (version >= 9) {
            if (tag.contains("Smelters")) {
                if (!compoundList(tag, "Smelters", TravelerWorksiteSettings.MAX_SMELTERS)) return null;
                List<BlockPos> points = readSettingPoints(tag.getList("Smelters", Tag.TAG_COMPOUND), dimension);
                if (points == null) return null;
                smelters.addAll(points);
            }
            if (tag.contains("SmeltItems")) {
                if (!(tag.get("SmeltItems") instanceof ListTag items)
                        || items.size() > TravelerWorksiteSettings.MAX_SMELT_ITEMS
                        || !items.isEmpty() && items.getElementType() != Tag.TAG_STRING) return null;
                for (int i = 0; i < items.size(); i++) {
                    ResourceLocation id = ResourceLocation.tryParse(items.getString(i));
                    if (id == null || id.getPath().isEmpty()) return null;
                    smeltItems.add(id);
                }
            }
        }
        TravelerWorksiteSettings.Alchemy alchemy = TravelerWorksiteSettings.Alchemy.EMPTY;
        if (version >= 10) {
            if (!compoundList(tag, "Plots", TravelerWorksiteSettings.MAX_PLOTS)
                    || !compoundList(tag, "Stands", TravelerWorksiteSettings.MAX_STANDS)
                    || !compoundList(tag, "Waters", TravelerWorksiteSettings.MAX_WATERS)
                    || !compoundList(tag, "Tables", TravelerWorksiteSettings.MAX_TABLES)
                    || !compoundList(tag, "Potions", TravelerWorksiteSettings.MAX_POTIONS)) return null;
            List<BlockPos> plots = readSettingPoints(tag.getList("Plots", Tag.TAG_COMPOUND), dimension);
            List<BlockPos> stands = readSettingPoints(tag.getList("Stands", Tag.TAG_COMPOUND), dimension);
            List<BlockPos> waters = readSettingPoints(tag.getList("Waters", Tag.TAG_COMPOUND), dimension);
            List<BlockPos> tables = readSettingPoints(tag.getList("Tables", Tag.TAG_COMPOUND), dimension);
            if (plots == null || stands == null || waters == null || tables == null) return null;
            List<TravelerWorksiteSettings.PotionRule> potions = new ArrayList<>();
            ListTag rulesTag = tag.getList("Potions", Tag.TAG_COMPOUND);
            Set<ResourceLocation> seenPotions = new HashSet<>();
            for (int index = 0; index < rulesTag.size(); index++) {
                CompoundTag entry = rulesTag.getCompound(index);
                if (!entry.contains("Potion", Tag.TAG_STRING) || !entry.contains("Target", Tag.TAG_INT)) return null;
                ResourceLocation potion = ResourceLocation.tryParse(entry.getString("Potion"));
                int target = entry.getInt("Target");
                if (potion == null || !TravelerProgression.isAlchemyPotionSeries(potion)
                        || target < TravelerWorksiteSettings.MIN_POTION_TARGET
                        || target > TravelerWorksiteSettings.MAX_POTION_TARGET
                        || !seenPotions.add(potion)) return null;
                potions.add(new TravelerWorksiteSettings.PotionRule(potion, target));
            }
            List<TravelerWorksiteSettings.PotionOrder> orders = new ArrayList<>();
            if (version >= 11 && tag.contains("Orders")) {
                if (!compoundList(tag, "Orders", TravelerWorksiteSettings.MAX_ORDERS)) return null;
                ListTag ordersTag = tag.getList("Orders", Tag.TAG_COMPOUND);
                Set<String> seenOrders = new HashSet<>();
                for (int index = 0; index < ordersTag.size(); index++) {
                    CompoundTag entry = ordersTag.getCompound(index);
                    if (!entry.contains("Form", Tag.TAG_STRING) || !entry.contains("Potion", Tag.TAG_STRING)
                            || !entry.contains("Target", Tag.TAG_INT)) return null;
                    var form = TravelerWorksiteSettings.PotionForm.fromId(entry.getString("Form"));
                    ResourceLocation potion = ResourceLocation.tryParse(entry.getString("Potion"));
                    int target = entry.getInt("Target");
                    if (form == null || potion == null || target < TravelerWorksiteSettings.MIN_POTION_TARGET
                            || target > TravelerWorksiteSettings.MAX_POTION_TARGET
                            || !seenOrders.add(form.name() + "|" + potion)) return null;
                    orders.add(new TravelerWorksiteSettings.PotionOrder(form, potion, target));
                }
            }
            alchemy = new TravelerWorksiteSettings.Alchemy(plots, stands, waters, tables, potions, orders);
        }
        return new TravelerWorksiteSettings(ranchMin, ranchMax, animals, inputs, processors, output,
                !tag.contains("Shearing") || tag.getBoolean("Shearing"),
                !tag.contains("EggCollection") || tag.getBoolean("EggCollection"),
                tag.contains("EggHatching") ? tag.getBoolean("EggHatching") : TravelerConfig.RANCH_EGG_HATCHING.get(),
                cookedMeals, repairThreshold, smelters, smeltItems, alchemy);
    }

    private static boolean compoundList(CompoundTag tag, String key, int maximum) {
        return tag.get(key) instanceof ListTag list && list.size() <= maximum
                && (list.isEmpty() || list.getElementType() == Tag.TAG_COMPOUND);
    }

    @Nullable
    private static BlockPos readSettingPoint(CompoundTag tag, String key, ResourceLocation dimension) {
        if (!tag.contains(key, Tag.TAG_COMPOUND)) return null;
        GlobalPos point = readPosition(tag.getCompound(key));
        return point != null && point.dimension().location().equals(dimension) && storedPoint(point.pos())
                ? point.pos() : null;
    }

    @Nullable
    private static List<BlockPos> readSettingPoints(ListTag list, ResourceLocation dimension) {
        List<BlockPos> points = new ArrayList<>();
        Set<BlockPos> unique = new HashSet<>();
        for (int index = 0; index < list.size(); index++) {
            GlobalPos point = readPosition(list.getCompound(index));
            if (point == null || !point.dimension().location().equals(dimension) || !storedPoint(point.pos())
                    || !unique.add(point.pos())) return null;
            points.add(point.pos());
        }
        return points;
    }

    private static CompoundTag writeSettings(ResourceKey<Level> dimension, TravelerWorksiteSettings settings) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", dimension.location().toString());
        if (settings.ranchMin() != null && settings.ranchMax() != null) {
            tag.put("RanchMin", writePosition(dimension, settings.ranchMin()));
            tag.put("RanchMax", writePosition(dimension, settings.ranchMax()));
        }
        ListTag animals = new ListTag();
        for (TravelerWorksiteSettings.AnimalRule rule : settings.animals()) {
            CompoundTag animal = new CompoundTag();
            animal.putString("Animal", rule.animal().name());
            animal.putBoolean("Enabled", rule.enabled());
            animal.putInt("Target", rule.target());
            animals.add(animal);
        }
        tag.put("Animals", animals);
        tag.putBoolean("Shearing", settings.shearing());
        tag.putBoolean("EggCollection", settings.eggCollection());
        tag.putBoolean("EggHatching", settings.eggHatching());
        ListTag inputs = new ListTag();
        for (BlockPos point : settings.inputs()) inputs.add(writePosition(dimension, point));
        tag.put("Inputs", inputs);
        ListTag processors = new ListTag();
        for (BlockPos point : settings.processors()) processors.add(writePosition(dimension, point));
        tag.put("Processors", processors);
        if (settings.mealOutput() != null) tag.put("MealOutput", writePosition(dimension, settings.mealOutput()));
        ListTag meals = new ListTag();
        for (ResourceLocation meal : settings.cookedMeals()) meals.add(StringTag.valueOf(meal.toString()));
        tag.put("CookedMeals", meals);
        tag.putInt("RepairThreshold", settings.repairThreshold());
        ListTag smelters = new ListTag();
        for (BlockPos point : settings.smelters()) smelters.add(writePosition(dimension, point));
        tag.put("Smelters", smelters);
        ListTag smeltItems = new ListTag();
        for (ResourceLocation item : settings.smeltItems()) smeltItems.add(StringTag.valueOf(item.toString()));
        tag.put("SmeltItems", smeltItems);
        TravelerWorksiteSettings.Alchemy alchemy = settings.alchemy();
        ListTag plots = new ListTag();
        for (BlockPos point : alchemy.plots()) plots.add(writePosition(dimension, point));
        tag.put("Plots", plots);
        ListTag stands = new ListTag();
        for (BlockPos point : alchemy.stands()) stands.add(writePosition(dimension, point));
        tag.put("Stands", stands);
        ListTag waters = new ListTag();
        for (BlockPos point : alchemy.waters()) waters.add(writePosition(dimension, point));
        tag.put("Waters", waters);
        ListTag tables = new ListTag();
        for (BlockPos point : alchemy.tables()) tables.add(writePosition(dimension, point));
        tag.put("Tables", tables);
        ListTag potions = new ListTag();
        for (TravelerWorksiteSettings.PotionRule rule : alchemy.potions()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Potion", rule.potion().toString());
            entry.putInt("Target", rule.target());
            potions.add(entry);
        }
        tag.put("Potions", potions);
        ListTag orders = new ListTag();
        for (TravelerWorksiteSettings.PotionOrder order : alchemy.orders()) {
            CompoundTag entry = new CompoundTag();
            entry.putString("Form", order.form().id);
            entry.putString("Potion", order.potion().toString());
            entry.putInt("Target", order.target());
            orders.add(entry);
        }
        tag.put("Orders", orders);
        return tag;
    }

    @Nullable
    private static GlobalPos readPosition(CompoundTag tag) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        if (dimension == null || !tag.contains("Dimension", Tag.TAG_STRING) || !tag.contains("X", Tag.TAG_INT)
                || !tag.contains("Y", Tag.TAG_INT) || !tag.contains("Z", Tag.TAG_INT)) {
            return null;
        }
        BlockPos pos = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        return Math.abs((long) pos.getX()) <= 30000000L && Math.abs((long) pos.getY()) <= 30000000L
                && Math.abs((long) pos.getZ()) <= 30000000L
                ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), pos) : null;
    }

    private static CompoundTag writePosition(ResourceKey<Level> dimension, BlockPos pos) {
        CompoundTag tag = new CompoundTag();
        tag.putString("Dimension", dimension.location().toString());
        tag.putInt("X", pos.getX());
        tag.putInt("Y", pos.getY());
        tag.putInt("Z", pos.getZ());
        return tag;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putInt("DataVersion", dataVersion);
        ListTag rows = new ListTag();
        for (Worksite site : worksites.values()) {
            CompoundTag row = new CompoundTag();
            row.putUUID("Id", site.id);
            row.putUUID("Owner", site.owner);
            row.putString("Profession", site.profession);
            row.putString("Dimension", site.dimension.location().toString());
            row.put("Storage", writePosition(site.dimension, site.storage));
            row.put("Workplace", writePosition(site.dimension, site.workplace));
            row.putLong("EstablishedAt", site.establishedAt);
            row.put("Settings", writeSettings(site.dimension, site.settings));
            row.putBoolean("SettingsInvalid", site.settingsInvalid);
            if (site.farmMin != null && site.farmMax != null) {
                row.putLong("FarmMin", site.farmMin.asLong());
                row.putLong("FarmMax", site.farmMax.asLong());
            }
            row.putLongArray("Chunks", site.chunks.stream().mapToLong(Long::longValue).toArray());
            ListTag members = new ListTag();
            for (Member member : site.members.values()) {
                CompoundTag memberTag = new CompoundTag();
                memberTag.putUUID("Character", member.character);
                memberTag.putUUID("Entity", member.entity);
                memberTag.putBoolean("Working", member.working);
                members.add(memberTag);
            }
            row.put("Members", members);
            if (!site.repairOrders.isEmpty()) {
                ListTag orders = new ListTag();
                for (RepairOrder order : site.repairOrders) {
                    CompoundTag orderTag = new CompoundTag();
                    orderTag.putUUID("Id", order.id());
                    orderTag.putUUID("Customer", order.customer());
                    orderTag.putString("Item", order.signature());
                    orderTag.putString("Origin", order.origin());
                    orderTag.putBoolean("Fixed", order.fixed());
                    orders.add(orderTag);
                }
                row.put("RepairOrders", orders);
            }
            rows.add(row);
        }
        tag.put("Worksites", rows);
        tag.put("Tasks", tasks.save());
        tag.put("Farming", farming.save());
        tag.put("Trees", trees.save());
        return tag;
    }
}
