package com.traveler.entity;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerTeleportation {
    private record PendingFollower(int nextAttemptTick, boolean waitingForSnapshot, TravelerEntity source, boolean immediate) {
    }

    private static final Map<UUID, Map<UUID, PendingFollower>> pendingFollowers = new HashMap<>();

    private TravelerTeleportation() {
    }

    public static void onChangedDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            followPlayer(player);
        }
    }

    public static void onRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (event.isEndConquered() && event.getEntity() instanceof ServerPlayer player) {
            followPlayer(player);
        }
    }

    public static void onPlayerLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof ServerPlayer player
                && player.getRemovalReason() == Entity.RemovalReason.CHANGED_DIMENSION
                && player.getHealth() > 0.0F && !player.isSpectator()) {
            queueFollowers(player, captureFollowers(player), false);
        }
    }

    public static void followPlayer(ServerPlayer player) {
        if (isPlayerAvailable(player)) {
            queueFollowers(player, captureFollowers(player), false);
        }
    }

    public static void followPlayerAfterWaystone(ServerPlayer player, List<TravelerEntity> companions) {
        if (!isPlayerAvailable(player)) {
            return;
        }
        queueFollowers(player, companions, true);
        Map<UUID, PendingFollower> followers = pendingFollowers.get(player.getUUID());
        if (followers != null) {
            processFollowers(player, followers, player.server.getTickCount());
            if (followers.isEmpty()) {
                pendingFollowers.remove(player.getUUID());
            }
        }
    }

    private static boolean isPlayerAvailable(ServerPlayer player) {
        return player.isAlive() && !player.isRemoved() && !player.wonGame && !player.isSpectator()
                && !player.isSleeping();
    }

    public static List<TravelerEntity> captureFollowers(ServerPlayer player) {
        List<TravelerEntity> companions = new ArrayList<>();
        for (TravelerEntity traveler : TravelerRoster.loadedCompanions(player)) {
            if (traveler.isAlive() && !traveler.isRemoved() && traveler.isOwnedBy(player)
                    && traveler.getMovement().getMode() == TravelerMovement.Mode.FOLLOW
                    && (!traveler.isPassenger() || TravelerMounts.isRiding(traveler)) && !traveler.isVehicle() && !traveler.isLeashed()) {
                traveler.saveWithoutId(new CompoundTag());
                companions.add(traveler);
            }
        }
        return companions;
    }

    private static void queueFollowers(ServerPlayer player, List<TravelerEntity> companions, boolean immediate) {
        Map<UUID, PendingFollower> followers = pendingFollowers.computeIfAbsent(player.getUUID(), ignored -> new HashMap<>());
        int tick = player.server.getTickCount();
        for (TravelerEntity traveler : companions) {
            if (traveler.isOwnedBy(player)) {
                traveler.getCharacterId().ifPresent(character -> followers.compute(character, (id, pending) ->
                        new PendingFollower(immediate || pending == null ? tick : pending.nextAttemptTick(),
                                pending != null && pending.waitingForSnapshot(), traveler,
                                immediate || pending != null && pending.immediate())));
            }
        }
        if (followers.isEmpty()) {
            pendingFollowers.remove(player.getUUID());
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        int tick = event.getServer().getTickCount();
        Iterator<Map.Entry<UUID, Map<UUID, PendingFollower>>> requests = pendingFollowers.entrySet().iterator();
        while (requests.hasNext()) {
            Map.Entry<UUID, Map<UUID, PendingFollower>> request = requests.next();
            ServerPlayer player = event.getServer().getPlayerList().getPlayer(request.getKey());
            if (player == null || player.getHealth() <= 0.0F || player.isSpectator()) {
                requests.remove();
                continue;
            }
            if (player.wonGame || player.isRemoved()) {
                continue;
            }
            processFollowers(player, request.getValue(), tick);
            if (request.getValue().isEmpty()) {
                requests.remove();
            }
        }
    }

    private static void processFollowers(ServerPlayer player, Map<UUID, PendingFollower> pending, int tick) {
        if (!isPlayerAvailable(player)) {
            return;
        }
        Boolean destinationReady = null;
        Iterator<Map.Entry<UUID, PendingFollower>> followers = pending.entrySet().iterator();
        while (followers.hasNext()) {
            Map.Entry<UUID, PendingFollower> follower = followers.next();
            PendingFollower request = follower.getValue();
            if (tick < request.nextAttemptTick()) {
                continue;
            }
            TravelerRoster.Entry view = TravelerRoster.entry(player, follower.getKey());
            if (view == null || view.status() != TravelerRoster.Status.ALIVE || !"FOLLOW".equals(view.mode())) {
                followers.remove();
                continue;
            }
            TravelerEntity source = request.source();
            TravelerEntity traveler = TravelerRoster.findLoaded(player, follower.getKey());
            if (traveler == null && !source.isRemoved() && source.isAlive() && source.isOwnedBy(player)
                    && source.getCharacterId().filter(follower.getKey()::equals).isPresent()
                    && !TravelerRoster.isStaleDeployment(source)) {
                traveler = source;
            }
            if (traveler != null && (traveler.getMovement().getMode() != TravelerMovement.Mode.FOLLOW
                    || traveler.isPassenger() && !TravelerMounts.isRiding(traveler)
                    || traveler.isVehicle() || traveler.isLeashed())) {
                followers.remove();
                continue;
            }
            if (traveler == null && !request.waitingForSnapshot()) {
                follower.setValue(new PendingFollower(tick + (request.immediate() ? 1 : 40), true, source,
                        request.immediate()));
                continue;
            }
            double followDistance = traveler == null ? 0.0 : traveler.getMovement().getFollowDistance();
            boolean arrived = traveler != null && traveler.level() == player.level()
                    && player.serverLevel().getEntity(traveler.getUUID()) == traveler
                    && traveler.distanceToSqr(player) <= followDistance * followDistance;
            if (!arrived && request.immediate()) {
                if (destinationReady == null) {
                    destinationReady = TravelerMovement.isFollowTeleportDestinationReady(player);
                }
                if (!destinationReady || (traveler == null
                        && !TravelerRoster.isFollowerSnapshotReadyAfterTeleport(player, follower.getKey()))) {
                    follower.setValue(new PendingFollower(tick + 1, request.waitingForSnapshot(),
                            traveler == null ? source : traveler, true));
                    continue;
                }
            }
            if (!arrived) {
                arrived = traveler != null ? traveler.getMovement().followOwnerAfterTeleport(player, request.immediate())
                        : TravelerRoster.restoreFollowerAfterTeleport(player, follower.getKey());
            }
            if (arrived) {
                followers.remove();
            } else {
                follower.setValue(new PendingFollower(tick + 40, traveler == null,
                        traveler == null ? source : traveler, false));
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        pendingFollowers.clear();
    }
}
