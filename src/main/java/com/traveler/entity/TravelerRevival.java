package com.traveler.entity;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerSoulData.SoulRecord;
import com.traveler.entity.TravelerSoulData.State;
import com.traveler.inventory.TravelerMenu;
import java.util.Locale;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.PathType;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

public final class TravelerRevival {
    private static final double LEVEL_COMMAND_RANGE = 32.0;
    private enum Result {
        SUCCESS, REQUIRE_MATERIAL, NOT_OWNER, INVALID_SOUL,
        NO_SPACE, ALREADY_ALIVE, SPAWN_FAILED, UNAVAILABLE
    }

    private TravelerRevival() {
    }

    public static void recordDeath(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isRecruited()) {
            return;
        }
        SoulRecord record = TravelerSoulData.get(level).recordDeath(traveler);
        if (record == null) {
            return;
        }
        TravelerRoster.recordDead(traveler);
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(record.ownerId());
        if (owner != null) {
            owner.sendSystemMessage(Component.translatable("message.traveler.revival.death", record.name(),
                    revivalItem(profession(record)).getDescription()));
        }
    }

    public static net.minecraft.world.item.Item revivalItem(TravelerProgression.Profession profession) {
        return Items.TOTEM_OF_UNDYING;
    }

    private static TravelerProgression.Profession profession(SoulRecord record) {
        return TravelerProgression.Profession.fromId(record.snapshot().getCompound("TravelerData")
                .getCompound("Progression").getString("Profession"));
    }

    public static boolean reviveFromGui(ServerPlayer player, UUID characterId) {
        SoulRecord record = TravelerSoulData.get(player.serverLevel()).getForCharacter(characterId);
        if (record == null) {
            return report(player, Result.INVALID_SOUL);
        }
        if (!record.ownerId().equals(player.getUUID())) return report(player, Result.NOT_OWNER);
        if (record.state() != State.DEAD) return report(player, Result.ALREADY_ALIVE);
        var required = revivalItem(profession(record));
        ItemStack material = ItemStack.EMPTY;
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack candidate = player.getInventory().getItem(slot);
            if (candidate.is(required)) {
                material = candidate;
                break;
            }
        }
        if (material.isEmpty()) {
            return report(player, Result.REQUIRE_MATERIAL);
        }
        Result result = revive(player, record, material, null);
        if (result != Result.SUCCESS) return report(player, result);
        player.displayClientMessage(Component.translatable("message.traveler.revival.success", required.getDescription()), true);
        return true;
    }

    private static Result revive(ServerPlayer player, SoulRecord record, ItemStack material, @Nullable BlockPos preferredPosition) {
        if (!player.isAlive() || player.isSpectator()) {
            return Result.UNAVAILABLE;
        }
        if (!record.ownerId().equals(player.getUUID())) {
            return Result.NOT_OWNER;
        }
        if (record.state() != State.DEAD) {
            return Result.ALREADY_ALIVE;
        }
        var required = revivalItem(profession(record));
        if (material.isEmpty() || !material.is(required)) {
            return Result.REQUIRE_MATERIAL;
        }
        ServerLevel level = player.serverLevel();
        for (ServerLevel candidate : level.getServer().getAllLevels()) {
            Entity existing = candidate.getEntity(record.entityId());
            if (existing != null && !existing.isRemoved()) {
                return existing.isAlive() ? Result.ALREADY_ALIVE : Result.UNAVAILABLE;
            }
        }
        TravelerEntity revived = TravelerRegistries.TRAVELER.get().create(level);
        if (revived == null) {
            return Result.SPAWN_FAILED;
        }
        CompoundTag snapshot = record.snapshot();
        net.minecraft.nbt.ListTag positionTag = new net.minecraft.nbt.ListTag();
        for (double coordinate : new double[] {player.getX(), player.getY(), player.getZ()}) {
            positionTag.add(net.minecraft.nbt.DoubleTag.valueOf(coordinate));
        }
        snapshot.put("Pos", positionTag);
        snapshot.getCompound("TravelerData").putUUID("RevivalId", record.soulId());
        revived.load(snapshot);
        if (revived.getMovement().getMode() == TravelerMovement.Mode.WORK) {
            revived.getMovement().setMode(TravelerMovement.Mode.FOLLOW);
        }
        if (revived.getCharacterId().filter(record.characterId()::equals).isEmpty()
                || revived.ownerId().filter(record.ownerId()::equals).isEmpty()) {
            return Result.INVALID_SOUL;
        }
        revived.setUUID(record.entityId());
        revived.setHealth(revived.getMaxHealth());
        revived.clearFire();
        revived.setAirSupply(revived.getMaxAirSupply());
        revived.setDeltaMovement(Vec3.ZERO);
        BlockPos position = findSafePosition(player, revived, preferredPosition);
        if (position == null) {
            return Result.NO_SPACE;
        }
        revived.moveTo(Vec3.atBottomCenterOf(position), player.getYRot(), 0.0F);
        TravelerSoulData data = TravelerSoulData.get(level);
        if (!data.beginRevival(record)) {
            return Result.ALREADY_ALIVE;
        }
        boolean spawned = false;
        try {
            spawned = level.addFreshEntity(revived) && !revived.isRemoved() && revived.isAlive()
                    && level.getEntity(record.entityId()) == revived;
        } finally {
            data.finishRevival(record, spawned);
        }
        if (!spawned) {
            return Result.SPAWN_FAILED;
        }
        material.shrink(1);
        player.getInventory().setChanged();
        revived.getBiography().recordRevival(level, revived, player.getGameProfile().getName());
        revived.syncBiography();
        revived.speakTo(player, TravelerSpeech.Category.REVIVE);
        TravelerRoster.recordAlive(revived);
        level.playSound(null, revived.blockPosition(), SoundEvents.TOTEM_USE, SoundSource.NEUTRAL, 0.7F, 1.1F);
        return Result.SUCCESS;
    }

    @Nullable
    private static BlockPos findSafePosition(ServerPlayer player, TravelerEntity traveler, @Nullable BlockPos preferred) {
        if (preferred != null) {
            return isSafePosition(traveler, preferred) ? preferred.immutable() : null;
        }
        BlockPos center = player.blockPosition();
        for (int radius = 1; radius <= 3; radius++) {
            for (int dy : new int[] {0, 1, -1}) {
                for (int dx = -radius; dx <= radius; dx++) {
                    for (int dz = -radius; dz <= radius; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                            continue;
                        }
                        BlockPos pos = center.offset(dx, dy, dz);
                        if (player.serverLevel().mayInteract(player, pos) && isSafePosition(traveler, pos)) {
                            return pos;
                        }
                    }
                }
            }
        }
        return null;
    }

    public static boolean isSafePosition(TravelerEntity traveler, BlockPos pos) {
        Vec3 destination = Vec3.atBottomCenterOf(pos);
        AABB box = traveler.getBoundingBox().move(destination.subtract(traveler.position()));
        return isSafePosition(traveler, pos, box);
    }

    static boolean isSafePosition(TravelerEntity traveler, BlockPos pos, AABB box) {
        if (!(traveler.level() instanceof ServerLevel level)) {
            return false;
        }
        AABB checked = box.inflate(1.0);
        if (level.isOutsideBuildHeight(BlockPos.containing(checked.minX, checked.minY, checked.minZ))
                || level.isOutsideBuildHeight(BlockPos.containing(checked.maxX, checked.maxY, checked.maxZ))) {
            return false;
        }
        for (int x = ((int) Math.floor(checked.minX)) >> 4; x <= ((int) Math.floor(checked.maxX)) >> 4; x++) {
            for (int z = ((int) Math.floor(checked.minZ)) >> 4; z <= ((int) Math.floor(checked.maxZ)) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        if (!level.getWorldBorder().isWithinBounds(box)
                || !level.getBlockState(pos.below()).entityCanStandOn(level, pos.below(), traveler)
                || WalkNodeEvaluator.getPathTypeStatic(traveler, pos) != PathType.WALKABLE
                || !level.noCollision(traveler, box) || level.containsAnyLiquid(box)
                || !level.getEntities(traveler, box, entity -> entity.isAlive() && !entity.isSpectator()
                        && (entity instanceof net.minecraft.world.entity.LivingEntity || entity.canBeCollidedWith())).isEmpty()) {
            return false;
        }
        for (BlockPos nearby : BlockPos.betweenClosed(BlockPos.containing(checked.minX, checked.minY, checked.minZ),
                BlockPos.containing(checked.maxX, checked.maxY, checked.maxZ))) {
            BlockState state = level.getBlockState(nearby);
            if (!state.getFluidState().isEmpty() || state.is(net.minecraft.tags.BlockTags.FIRE)
                    || state.is(Blocks.MAGMA_BLOCK) || net.minecraft.world.level.block.CampfireBlock.isLitCampfire(state)
                    || state.is(Blocks.CACTUS) || state.is(Blocks.POWDER_SNOW)
                    || state.is(Blocks.SWEET_BERRY_BUSH) || state.is(Blocks.WITHER_ROSE)
                    || state.is(Blocks.POINTED_DRIPSTONE) || state.is(net.minecraft.tags.BlockTags.PORTALS)) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    public static GlobalPos readPosition(CompoundTag tag) {
        ResourceLocation dimension = ResourceLocation.tryParse(tag.getString("Dimension"));
        if (dimension == null || !tag.contains("X", Tag.TAG_ANY_NUMERIC)
                || !tag.contains("Y", Tag.TAG_ANY_NUMERIC) || !tag.contains("Z", Tag.TAG_ANY_NUMERIC)) {
            return null;
        }
        BlockPos position = new BlockPos(tag.getInt("X"), tag.getInt("Y"), tag.getInt("Z"));
        return Math.abs((long) position.getX()) <= 30000000L && Math.abs((long) position.getZ()) <= 30000000L
                && Math.abs((long) position.getY()) <= 30000000L
                ? GlobalPos.of(ResourceKey.create(Registries.DIMENSION, dimension), position) : null;
    }

    private static boolean report(ServerPlayer player, Result result) {
        player.displayClientMessage(Component.translatable("message.traveler.revival."
                + result.name().toLowerCase(Locale.ROOT)), true);
        return result == Result.SUCCESS;
    }

    public static void registerCommands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("traveler")
                .then(Commands.literal("roster").executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    if (!player.isAlive() || player.isSpectator()) {
                        report(player, Result.UNAVAILABLE);
                        return 0;
                    }
                    TravelerMenu.openRoster(player);
                    return 1;
                }))
                .then(Commands.literal("level")
                        .requires(source -> source.getEntity() instanceof ServerPlayer player && player.isCreative())
                        .then(Commands.literal("set")
                                .then(Commands.argument("level", IntegerArgumentType.integer(1, TravelerProgression.MAX_PROFESSION_LEVEL))
                                        .executes(context -> setLevel(context.getSource().getPlayerOrException(),
                                                IntegerArgumentType.getInteger(context, "level")))))
                        .then(Commands.literal("up").executes(context -> adjustLevel(context.getSource(), 1)))
                        .then(Commands.literal("down").executes(context -> adjustLevel(context.getSource(), -1))))
                .then(Commands.literal("souls").executes(context -> listSouls(context.getSource().getPlayerOrException()))));
    }

    private static int adjustLevel(CommandSourceStack source, int delta) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        TravelerEntity traveler = targetedTraveler(player);
        if (traveler == null) {
            player.displayClientMessage(Component.translatable("message.traveler.level.no_target"), true);
            return 0;
        }
        return applyLevel(player, traveler, traveler.getProgression().getLevel() + delta);
    }

    private static int setLevel(ServerPlayer player, int level) {
        TravelerEntity traveler = targetedTraveler(player);
        if (traveler == null) {
            player.displayClientMessage(Component.translatable("message.traveler.level.no_target"), true);
            return 0;
        }
        return applyLevel(player, traveler, level);
    }

    private static int applyLevel(ServerPlayer player, TravelerEntity traveler, int level) {
        if (!traveler.isRecruited()) {
            player.displayClientMessage(Component.translatable("message.traveler.level.not_recruited"), true);
            return 0;
        }
        if (!traveler.getProgression().hasLevelProgression()) {
            player.displayClientMessage(Component.translatable("message.traveler.level.no_profession"), true);
            return 0;
        }
        if (!traveler.getProgression().setProfessionLevel(level)) {
            return 0;
        }
        TravelerRoster.recordAlive(traveler);
        int actual = traveler.getProgression().getLevel();
        player.displayClientMessage(Component.translatable("message.traveler.level.success",
                traveler.getDisplayName(), actual), true);
        return actual;
    }

    /** Creative-only debug helper: resolves the companion under the player's crosshair. */
    @Nullable
    private static TravelerEntity targetedTraveler(ServerPlayer player) {
        Vec3 eye = player.getEyePosition();
        Vec3 reach = eye.add(player.getViewVector(1.0F).scale(LEVEL_COMMAND_RANGE));
        AABB search = player.getBoundingBox().expandTowards(reach.subtract(eye)).inflate(1.0);
        EntityHitResult hit = ProjectileUtil.getEntityHitResult(player, eye, reach, search,
                entity -> entity instanceof TravelerEntity, LEVEL_COMMAND_RANGE * LEVEL_COMMAND_RANGE);
        return hit != null && hit.getEntity() instanceof TravelerEntity traveler && traveler.isAlive()
                && !traveler.isRemoved() && traveler.level() == player.level() ? traveler : null;
    }

    private static int listSouls(ServerPlayer player) {
        int count = 0;
        for (SoulRecord record : TravelerSoulData.get(player.serverLevel()).recordsForOwner(player.getUUID())) {
            if (record.state() == State.DEAD) {
                player.sendSystemMessage(Component.translatable("message.traveler.revival.soul_entry", record.name(),
                        record.characterId().toString(), record.dimension().location().toString(),
                        record.deathPos().getX(), record.deathPos().getY(), record.deathPos().getZ()));
                count++;
            }
        }
        if (count == 0) {
            player.sendSystemMessage(Component.translatable("message.traveler.revival.no_souls"));
        }
        return count;
    }
}
