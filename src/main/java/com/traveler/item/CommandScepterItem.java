package com.traveler.item;

import com.traveler.TravelerRegistries;
import com.traveler.block.HighbackChairBlock;
import com.traveler.entity.TravelerLeisure;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerRevival;
import com.traveler.entity.TravelerRoster;
import com.traveler.entity.TravelerSleep;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

public final class CommandScepterItem extends Item {
    private static final String BIND_MODE = "BIND";
    private static final String RECALL_MODE = "RECALL";
    private static final String MODE_KEY = "Mode";
    private static final double GROUP_COMMAND_RANGE = 32.0;
    private static final int GROUP_COMMAND_COOLDOWN_TICKS = 10;
    private static final Map<ServerPlayer, Integer> LAST_GROUP_COMMAND_TICKS = new WeakHashMap<>();

    public static void cycleMode(ServerPlayer player, int direction) {
        if (!player.isAlive() || player.isSpectator() || !player.isShiftKeyDown() || direction == 0) {
            return;
        }
        ItemStack scepter = heldScepter(player);
        if (scepter.isEmpty()) {
            return;
        }
        String current = mode(scepter);
        String next = switch (current) {
            case BIND_MODE -> RECALL_MODE;
            case RECALL_MODE -> BIND_MODE;
            default -> {
                message(player, "message.traveler.command_scepter.unknown_mode");
                yield null;
            }
        };
        if (next == null) {
            return;
        }
        CustomData.update(DataComponents.CUSTOM_DATA, scepter, data -> {
            data.putString(MODE_KEY, next);
            data.remove("SelectionOwner");
            data.remove("Entity");
            data.remove("Character");
            data.remove("Dimension");
        });
        message(player, "message.traveler.command_scepter.mode_changed",
                Component.translatable("tooltip.traveler.command_scepter." + (next.equals(BIND_MODE) ? "bind_mode" : "recall_mode")));
    }

    public CommandScepterItem(Properties properties) {
        super(properties.component(DataComponents.CUSTOM_DATA, defaultData()));
    }

    private static CustomData defaultData() {
        CompoundTag data = new CompoundTag();
        data.putString("Mode", BIND_MODE);
        return CustomData.of(data);
    }

    public static InteractionResult selectCompanion(Player player, InteractionHand hand, TravelerEntity traveler) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.PASS;
        }
        ItemStack scepter = heldScepter(player);
        if (scepter.isEmpty()) {
            return InteractionResult.PASS;
        }
        if (player.level().isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (isRecallMode(scepter)) {
            return InteractionResult.PASS;
        }
        if (!isBindingMode(scepter)) {
            message(player, "message.traveler.command_scepter.unknown_mode");
            return InteractionResult.CONSUME;
        }
        clearSelection(scepter);
        if (!player.isAlive() || player.isSpectator() || traveler.level() != player.level()
                || !traveler.isAlive() || traveler.isRemoved() || !player.canInteractWithEntity(traveler, 1.0)) {
            message(player, "message.traveler.command_scepter.unavailable");
        } else if (!traveler.isRecruited()) {
            message(player, "message.traveler.command_scepter.not_recruited");
        } else if (!traveler.isOwnedBy(player)) {
            message(player, "message.traveler.not_owner");
        } else if (player.isShiftKeyDown() && player instanceof ServerPlayer serverPlayer) {
            message(player, com.traveler.entity.TravelerMounts.unbind(serverPlayer, traveler)
                    ? "message.traveler.mount.unbound" : "message.traveler.mount.cannot_unbind");
        } else {
            UUID character = traveler.getCharacterId().orElse(null);
            if (character == null) {
                message(player, "message.traveler.command_scepter.unavailable");
            } else {
                traveler.getLeisure().onOwnerCommand();
                CustomData.update(DataComponents.CUSTOM_DATA, scepter, data -> {
                    data.putUUID("SelectionOwner", player.getUUID());
                    data.putUUID("Entity", traveler.getUUID());
                    data.putUUID("Character", character);
                    data.putString("Dimension", traveler.level().dimension().location().toString());
                });
                message(player, "message.traveler.command_scepter.selected", traveler.getDisplayName());
            }
        }
        return InteractionResult.CONSUME;
    }

    public static void onRightClickEntity(PlayerInteractEvent.EntityInteract event) {
        Player player = event.getEntity();
        ItemStack scepter = heldScepter(player);
        if (scepter.isEmpty() || !isBindingMode(scepter) || event.getTarget() instanceof TravelerEntity
                || !(event.getTarget() instanceof net.minecraft.world.entity.LivingEntity)) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (event.getHand() != InteractionHand.MAIN_HAND || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (!com.traveler.entity.TravelerMounts.isSupported(event.getTarget())) {
            message(player, "message.traveler.mount.unsupported");
            return;
        }
        CompoundTag selection = scepter.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!selection.hasUUID("SelectionOwner") || !selection.hasUUID("Entity") || !selection.hasUUID("Character")) {
            message(player, "message.traveler.command_scepter.no_selection");
            return;
        }
        Entity selected = serverPlayer.serverLevel().getEntity(selection.getUUID("Entity"));
        if (!player.getUUID().equals(selection.getUUID("SelectionOwner"))
                || !player.level().dimension().location().toString().equals(selection.getString("Dimension"))
                || !(selected instanceof TravelerEntity traveler) || !traveler.canManage(player)
                || traveler.getCharacterId().filter(selection.getUUID("Character")::equals).isEmpty()) {
            clearSelection(scepter);
            message(player, "message.traveler.command_scepter.invalid_selection");
            return;
        }
        var result = com.traveler.entity.TravelerMounts.bind(serverPlayer, traveler, event.getTarget());
        if (result == com.traveler.entity.TravelerMounts.BindResult.BOUND) {
            clearSelection(scepter);
            message(player, "message.traveler.mount.bound", traveler.getDisplayName(), event.getTarget().getDisplayName());
        } else {
            message(player, "message.traveler.mount." + result.name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        Player player = event.getEntity();
        ItemStack scepter = heldScepter(player);
        if (scepter.isEmpty()) {
            return;
        }
        if (isBindingMode(scepter) && event.getHand() == InteractionHand.MAIN_HAND
                && player instanceof ServerPlayer serverPlayer
                && com.traveler.worksite.TravelerWorksiteSetup.selectBlock(serverPlayer, event.getPos())) {
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            return;
        }
        if (isRecallMode(scepter)) {
            if (!player.isShiftKeyDown()) {
                return;
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
            if (event.getHand() == InteractionHand.MAIN_HAND && player instanceof ServerPlayer serverPlayer) {
                releaseRecalled(serverPlayer, event.getPos());
            }
            return;
        }
        if (!isBindingMode(scepter) || !isLoadedBed(event.getLevel(), event.getPos())
                && !isLoadedChair(event.getLevel(), event.getPos())) {
            return;
        }
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.sidedSuccess(event.getLevel().isClientSide));
        if (event.getHand() == InteractionHand.MAIN_HAND && player instanceof ServerPlayer serverPlayer) {
            bindSelected(serverPlayer, scepter, event.getPos());
        }
    }

    public static void onLeftClickBlock(PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        ItemStack scepter = heldScepter(player);
        if (scepter.isEmpty() || !isBindingMode(scepter) || !isLoadedBed(event.getLevel(), event.getPos())
                && !isLoadedChair(event.getLevel(), event.getPos())) {
            return;
        }
        event.setCanceled(true);
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START
                || !(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (isLoadedChair(event.getLevel(), event.getPos())) {
            BlockPos base = HighbackChairBlock.basePos(event.getLevel(), event.getPos());
            switch (TravelerLeisure.unbind(serverPlayer, event.getPos())) {
                case UNBOUND -> message(player, "message.traveler.command_scepter.chair_unbound", base.getX(), base.getY(), base.getZ());
                case NOT_BOUND -> message(player, "message.traveler.command_scepter.chair_not_bound");
                case NOT_OWNER -> message(player, "message.traveler.not_owner");
                case INVALID_CHAIR -> message(player, "message.traveler.command_scepter.invalid_chair");
            }
            return;
        }
        BlockPos head = checkedBed(serverPlayer, event.getPos());
        if (head == null) {
            return;
        }
        switch (TravelerSleep.unbind(serverPlayer, event.getPos())) {
            case UNBOUND -> message(player, "message.traveler.command_scepter.unbound", head.getX(), head.getY(), head.getZ());
            case NOT_BOUND -> message(player, "message.traveler.command_scepter.not_bound");
            case NOT_OWNER -> message(player, "message.traveler.not_owner");
            case INVALID_BED -> message(player, "message.traveler.command_scepter.invalid_bed");
            case WAKE_BLOCKED -> message(player, "message.traveler.worksite.wake_blocked");
        }
    }

    private static void bindSelected(ServerPlayer player, ItemStack scepter, BlockPos clickedPos) {
        if (!isBindingMode(scepter)) {
            message(player, "message.traveler.command_scepter.unknown_mode");
            return;
        }
        boolean chair = isLoadedChair(player.serverLevel(), clickedPos);
        BlockPos head = chair ? HighbackChairBlock.basePos(player.serverLevel(), clickedPos) : checkedBed(player, clickedPos);
        if (head == null) {
            if (chair) {
                message(player, "message.traveler.command_scepter.invalid_chair");
            }
            return;
        }
        CompoundTag data = scepter.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!data.contains("SelectionOwner") && !data.contains("Entity")
                && !data.contains("Character") && !data.contains("Dimension")) {
            message(player, "message.traveler.command_scepter.no_selection");
            return;
        }
        if (!data.hasUUID("SelectionOwner") || !data.hasUUID("Entity") || !data.hasUUID("Character")
                || !player.getUUID().equals(data.getUUID("SelectionOwner"))
                || !player.level().dimension().location().toString().equals(data.getString("Dimension"))) {
            clearSelection(scepter);
            message(player, "message.traveler.command_scepter.invalid_selection");
            return;
        }
        ServerLevel level = player.serverLevel();
        Entity selected = level.getEntity(data.getUUID("Entity"));
        if (!(selected instanceof TravelerEntity traveler) || !traveler.isAlive() || traveler.isRemoved()
                || traveler.level() != level || !traveler.isOwnedBy(player)
                || traveler.getCharacterId().filter(data.getUUID("Character")::equals).isEmpty()) {
            clearSelection(scepter);
            message(player, "message.traveler.command_scepter.invalid_selection");
            return;
        }
        if (chair) {
            switch (traveler.getLeisure().bind(player, clickedPos)) {
                case BOUND -> {
                    clearSelection(scepter);
                    message(player, "message.traveler.command_scepter.chair_bound", traveler.getDisplayName(),
                            head.getX(), head.getY(), head.getZ());
                }
                case INVALID_CHAIR -> message(player, "message.traveler.command_scepter.invalid_chair");
                case OCCUPIED -> message(player, "message.traveler.chair.occupied");
                case CLAIMED -> message(player, "message.traveler.command_scepter.chair_claimed");
                case UNAVAILABLE -> message(player, "message.traveler.command_scepter.unavailable");
            }
            return;
        }
        switch (traveler.getSleep().bind(player, clickedPos)) {
            case BOUND -> {
                clearSelection(scepter);
                message(player, "message.traveler.command_scepter.bound", traveler.getDisplayName(),
                        head.getX(), head.getY(), head.getZ());
            }
            case INVALID_BED -> message(player, "message.traveler.command_scepter.invalid_bed");
            case OCCUPIED -> message(player, "message.traveler.command_scepter.bed_occupied");
            case CLAIMED -> message(player, "message.traveler.command_scepter.bed_claimed");
            case UNAVAILABLE -> message(player, "message.traveler.command_scepter.unavailable");
        }
    }

    public static void toggleNearbyModes(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !player.isShiftKeyDown()
                || !isRecallMode(heldScepter(player))) {
            return;
        }
        Integer lastTick = LAST_GROUP_COMMAND_TICKS.get(player);
        if (lastTick != null && player.tickCount - lastTick < GROUP_COMMAND_COOLDOWN_TICKS) {
            return;
        }
        LAST_GROUP_COMMAND_TICKS.put(player, player.tickCount);
        ServerLevel level = player.serverLevel();
        if (!isAirUse(level, player)) {
            return;
        }
        List<TravelerEntity> companions = level.getEntitiesOfClass(TravelerEntity.class,
                player.getBoundingBox().inflate(GROUP_COMMAND_RANGE), companion -> companion.level() == level
                        && companion.isAlive() && !companion.isRemoved() && companion.isRecruited()
                        && companion.isOwnedBy(player)
                        && player.distanceToSqr(companion) <= GROUP_COMMAND_RANGE * GROUP_COMMAND_RANGE
                        && (companion.getMovement().getMode() == TravelerMovement.Mode.FOLLOW
                                || companion.getMovement().getMode() == TravelerMovement.Mode.LEISURE));
        if (companions.isEmpty()) {
            message(player, "message.traveler.command_scepter.no_nearby_modes");
            return;
        }
        TravelerMovement.Mode next = companions.stream()
                .anyMatch(companion -> companion.getMovement().getMode() == TravelerMovement.Mode.FOLLOW)
                        ? TravelerMovement.Mode.LEISURE : TravelerMovement.Mode.FOLLOW;
        int changed = 0;
        for (TravelerEntity companion : companions) {
            if (companion.getMovement().getMode() != next && companion.getMovement().setMode(next)) {
                TravelerRoster.recordAlive(companion);
                changed++;
            }
        }
        message(player, "message.traveler.command_scepter.nearby_modes_changed", changed,
                Component.translatable(next == TravelerMovement.Mode.LEISURE
                        ? "gui.traveler.mode.leisure" : "gui.traveler.mode.follow"));
    }

    private static void recallFollowing(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator()) {
            message(player, "message.traveler.command_scepter.unavailable");
            return;
        }
        int recalled = TravelerRoster.storeUnloadedFollowers(player);
        for (TravelerEntity companion : TravelerRoster.loadedCompanions(player)) {
            if (!companion.isAlive() || companion.isRemoved() || !companion.isOwnedBy(player)
                    || companion.getMovement().getMode() != TravelerMovement.Mode.FOLLOW) {
                continue;
            }
            if (TravelerRoster.recordStored(companion)) {
                companion.discard();
                recalled++;
            }
        }
        message(player, recalled == 0 ? "message.traveler.command_scepter.nothing_to_recall"
                : "message.traveler.command_scepter.recalled", recalled);
    }

    private static void releaseRecalled(ServerPlayer player, BlockPos clickedPos) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || !level.hasChunkAt(clickedPos)
                || !player.canInteractWithBlock(clickedPos, 0.0) || !level.mayInteract(player, clickedPos)) {
            message(player, "message.traveler.command_scepter.unavailable");
            return;
        }
        List<TravelerRoster.Stored> storedCompanions = TravelerRoster.stored(player);
        if (storedCompanions.isEmpty()) {
            message(player, "message.traveler.command_scepter.none_stored");
            return;
        }
        int released = 0;
        List<BlockPos> positions = releasePositions(clickedPos);
        for (TravelerRoster.Stored stored : storedCompanions) {
            CompoundTag snapshot = stored.snapshot().copy();
            CompoundTag data = snapshot.getCompound("TravelerData");
            if (!data.hasUUID("OwnerUUID") || !player.getUUID().equals(data.getUUID("OwnerUUID"))
                    || !data.getCompound("Identity").hasUUID("CharacterId")
                    || !stored.characterId().equals(data.getCompound("Identity").getUUID("CharacterId"))
                    || hasLoadedEntity(player, stored.entityUuid())) {
                continue;
            }
            TravelerEntity companion = TravelerRegistries.TRAVELER.get().create(level);
            if (companion == null) {
                continue;
            }
            companion.load(snapshot);
            companion.setUUID(stored.entityUuid());
            if (!companion.isAlive() || !companion.isOwnedBy(player)
                    || companion.getMovement().getMode() != TravelerMovement.Mode.FOLLOW
                    || companion.getCharacterId().filter(stored.characterId()::equals).isEmpty()) {
                continue;
            }
            companion.setDeltaMovement(Vec3.ZERO);
            boolean added = false;
            for (BlockPos position : positions) {
                Vec3 spawn = Vec3.atBottomCenterOf(position);
                companion.moveTo(spawn.x, spawn.y, spawn.z, player.getYRot(), 0.0F);
                if (!canReleaseAt(player, companion, position)) {
                    continue;
                }
                if (TravelerRoster.release(player, stored, companion)) {
                    released++;
                    added = true;
                }
                break;
            }
            if (!added) {
                companion.discard();
            }
        }
        message(player, released == 0 ? "message.traveler.command_scepter.no_safe_release"
                : "message.traveler.command_scepter.released", released);
    }

    private static boolean hasLoadedEntity(ServerPlayer player, UUID entityId) {
        for (ServerLevel level : player.serverLevel().getServer().getAllLevels()) {
            Entity existing = level.getEntity(entityId);
            if (existing != null && !existing.isRemoved()) {
                return true;
            }
        }
        return false;
    }

    private static List<BlockPos> releasePositions(BlockPos clickedPos) {
        List<BlockPos> positions = new ArrayList<>();
        BlockPos center = clickedPos.above();
        for (int radius = 0; radius <= 3; radius++) {
            for (int x = -radius; x <= radius; x++) {
                for (int z = -radius; z <= radius; z++) {
                    if (Math.max(Math.abs(x), Math.abs(z)) == radius) {
                        positions.add(center.offset(x, 0, z));
                    }
                }
            }
        }
        return positions;
    }

    private static boolean canReleaseAt(ServerPlayer player, TravelerEntity companion, BlockPos position) {
        ServerLevel level = player.serverLevel();
        if (level.isOutsideBuildHeight(position) || !level.hasChunkAt(position)
                || !player.canInteractWithBlock(position, 0.0) || !level.mayInteract(player, position)) {
            return false;
        }
        AABB bounds = companion.getBoundingBox();
        return TravelerRevival.isSafePosition(companion, position)
                && level.getEntities(companion, bounds, Entity::isAlive).isEmpty();
    }

    @Nullable
    private static BlockPos checkedBed(ServerPlayer player, BlockPos clickedPos) {
        ServerLevel level = player.serverLevel();
        if (!player.isAlive() || player.isSpectator() || !level.hasChunkAt(clickedPos)
                || !player.canInteractWithBlock(clickedPos, 0.0) || !level.mayInteract(player, clickedPos)) {
            message(player, "message.traveler.command_scepter.unavailable");
            return null;
        }
        BlockPos head = TravelerSleep.findBedHead(level, clickedPos);
        if (head == null) {
            message(player, "message.traveler.command_scepter.invalid_bed");
            return null;
        }
        BlockPos foot = head.relative(level.getBlockState(head).getValue(BedBlock.FACING).getOpposite());
        if (!level.mayInteract(player, head) || !level.mayInteract(player, foot)) {
            message(player, "message.traveler.command_scepter.unavailable");
            return null;
        }
        return head;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand usedHand) {
        ItemStack usedStack = player.getItemInHand(usedHand);
        // 炼金水源选点：直接右键水面（原版方块射线命中空气/水）时补一次含流体射线选点。
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer && isBindingMode(usedStack)
                && !player.isShiftKeyDown()
                && com.traveler.worksite.TravelerWorksiteSetup.selectWaterInSight(serverPlayer)) {
            return InteractionResultHolder.sidedSuccess(usedStack, false);
        }
        if (!player.isShiftKeyDown() || !isAirUse(level, player)) {
            return InteractionResultHolder.pass(usedStack);
        }
        if (!level.isClientSide) {
            if (!player.isAlive() || player.isSpectator()) {
                message(player, "message.traveler.command_scepter.unavailable");
            } else if (isBindingMode(usedStack)) {
                if (player instanceof ServerPlayer serverPlayer) {
                    com.traveler.worksite.TravelerWorksiteSetup.cancel(serverPlayer);
                }
                clearSelection(usedStack);
                message(player, "message.traveler.command_scepter.cleared");
            } else if (isRecallMode(usedStack) && player instanceof ServerPlayer serverPlayer) {
                recallFollowing(serverPlayer);
            } else {
                message(player, "message.traveler.command_scepter.unknown_mode");
            }
        }
        return InteractionResultHolder.sidedSuccess(usedStack, level.isClientSide);
    }

    private static boolean isAirUse(Level level, Player player) {
        Vec3 eye = player.getEyePosition();
        Vec3 direction = player.calculateViewVector(player.getXRot(), player.getYRot());
        Vec3 end = eye.add(direction.scale(player.blockInteractionRange()));
        double entityRange = player.entityInteractionRange();
        Vec3 entityEnd = eye.add(direction.scale(entityRange));
        Vec3 checkedEnd = eye.add(direction.scale(Math.max(player.blockInteractionRange(), entityRange)));
        boolean loaded = BlockGetter.traverseBlocks(eye, checkedEnd, level,
                (reader, pos) -> reader.hasChunkAt(pos) ? null : Boolean.FALSE, reader -> Boolean.TRUE);
        return loaded && level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player))
                .getType() == HitResult.Type.MISS
                && ProjectileUtil.getEntityHitResult(player, eye, entityEnd,
                        player.getBoundingBox().expandTowards(direction.scale(entityRange)).inflate(1.0),
                        entity -> !entity.isSpectator() && entity.isPickable(), entityRange * entityRange) == null;
    }

    @Override
    public boolean canAttackBlock(BlockState state, Level level, BlockPos pos, Player player) {
        return !(state.getBlock() instanceof BedBlock) && !(state.getBlock() instanceof HighbackChairBlock);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        if (isBindingMode(stack)) {
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.bind_mode").withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.select").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.bed").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.mount").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.clear").withStyle(ChatFormatting.GRAY));
        } else if (isRecallMode(stack)) {
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.recall_mode").withStyle(ChatFormatting.GOLD));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.recall").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.release").withStyle(ChatFormatting.GRAY));
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.nearby_modes").withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("tooltip.traveler.command_scepter.unknown_mode").withStyle(ChatFormatting.RED));
        }
        tooltip.add(Component.translatable("tooltip.traveler.command_scepter.switch_mode").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static String mode(ItemStack stack) {
        return stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag().getString(MODE_KEY);
    }

    private static boolean isBindingMode(ItemStack stack) {
        return BIND_MODE.equals(mode(stack));
    }

    public static boolean isRecallMode(ItemStack stack) {
        return stack.getItem() instanceof CommandScepterItem && RECALL_MODE.equals(mode(stack));
    }

    private static ItemStack heldScepter(Player player) {
        if (player.getMainHandItem().getItem() instanceof CommandScepterItem) {
            return player.getMainHandItem();
        }
        return player.getOffhandItem().getItem() instanceof CommandScepterItem ? player.getOffhandItem() : ItemStack.EMPTY;
    }

    private static boolean isLoadedBed(Level level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockState(pos).getBlock() instanceof BedBlock;
    }

    private static boolean isLoadedChair(Level level, BlockPos pos) {
        return level.hasChunkAt(pos) && level.getBlockState(pos).getBlock() instanceof HighbackChairBlock;
    }

    private static void clearSelection(ItemStack scepter) {
        CustomData.update(DataComponents.CUSTOM_DATA, scepter, data -> {
            data.remove("SelectionOwner");
            data.remove("Entity");
            data.remove("Character");
            data.remove("Dimension");
        });
    }

    private static void message(Player player, String key, Object... args) {
        Component text = Component.translatable(key, args);
        if (key.endsWith("bound") || key.endsWith("chair_bound") || key.endsWith("unbound")
                || key.endsWith("chair_unbound")) {
            // Bind confirmations are easy to miss: keep them in chat with a bright style and
            // echo them on the action bar for immediate feedback.
            player.sendSystemMessage(text.copy().withStyle(ChatFormatting.GOLD));
            player.displayClientMessage(text.copy().withStyle(ChatFormatting.YELLOW), true);
            return;
        }
        player.displayClientMessage(text, true);
    }
}
