package com.traveler.compat;

import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerTeleportation;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;

public final class WaystonesCompat {
    private static final Map<Object, Map<UUID, List<TravelerEntity>>> preparedFollowers = new IdentityHashMap<>();

    private WaystonesCompat() {
    }

    public static void initialize() {
        if (!ModList.get().isLoaded("waystones")) {
            return;
        }
        try {
            Class<?> balm = Class.forName("net.blay09.mods.balm.api.Balm");
            Class<?> events = Class.forName("net.blay09.mods.balm.api.event.BalmEvents");
            Class<?> before = Class.forName("net.blay09.mods.waystones.api.event.WaystoneTeleportEntityEvent$Pre");
            Class<?> complete = Class.forName("net.blay09.mods.waystones.api.event.WaystoneTeleportEvent$Complete");
            Method beforeContext = before.getMethod("getContext");
            Method getEntity = before.getMethod("getEntity");
            Method completeContext = complete.getMethod("getContext");
            Method getTeleportedEntities = complete.getMethod("getTeleportedEntities");
            Method onEvent = events.getMethod("onEvent", Class.class, Consumer.class);
            Object eventBus = balm.getMethod("getEvents").invoke(null);
            Consumer<Object> beforeListener = event -> beforeTeleport(event, beforeContext, getEntity);
            Consumer<Object> completeListener = event -> onTeleportComplete(event, completeContext, getTeleportedEntities);
            onEvent.invoke(eventBus, before, beforeListener);
            onEvent.invoke(eventBus, complete, completeListener);
            TravelerMod.LOGGER.info("Waystones follower teleport compatibility enabled");
        } catch (ReflectiveOperationException | LinkageError exception) {
            TravelerMod.LOGGER.error("Could not register Waystones follower teleport compatibility", exception);
        }
    }

    private static void beforeTeleport(Object event, Method getContext, Method getEntity) {
        try {
            if (getEntity.invoke(event) instanceof ServerPlayer player) {
                preparedFollowers.computeIfAbsent(getContext.invoke(event), ignored -> new HashMap<>())
                        .put(player.getUUID(), TravelerTeleportation.captureFollowers(player));
            }
        } catch (ReflectiveOperationException exception) {
            TravelerMod.LOGGER.error("Could not capture followers before Waystones teleport", exception);
        }
    }

    private static void onTeleportComplete(Object event, Method getContext, Method getTeleportedEntities) {
        try {
            Map<UUID, List<TravelerEntity>> followers = preparedFollowers.remove(getContext.invoke(event));
            List<?> entities = (List<?>) getTeleportedEntities.invoke(event);
            for (Object entity : entities) {
                if (entity instanceof ServerPlayer player) {
                    List<TravelerEntity> companions = followers == null ? null : followers.get(player.getUUID());
                    Runnable follow = () -> TravelerTeleportation.followPlayerAfterWaystone(player,
                            companions == null ? TravelerTeleportation.captureFollowers(player) : companions);
                    if (player.server.isSameThread()) {
                        follow.run();
                    } else {
                        player.server.execute(follow);
                    }
                }
            }
        } catch (ReflectiveOperationException exception) {
            TravelerMod.LOGGER.error("Could not read successful Waystones teleports", exception);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        preparedFollowers.clear();
    }
}
