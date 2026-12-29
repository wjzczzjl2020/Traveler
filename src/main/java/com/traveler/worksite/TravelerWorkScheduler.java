package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

public final class TravelerWorkScheduler {
    private static final Map<MinecraftServer, TravelerWorkScheduler> SERVERS = new WeakHashMap<>();
    private final LinkedHashMap<UUID, LinkedHashMap<UUID, Request>> paths = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, LinkedHashMap<UUID, Request>> interactions = new LinkedHashMap<>();

    private record Request(TravelerEntity traveler, UUID site, Runnable action, boolean meal) {
        private boolean valid() {
            return traveler.isAlive() && !traveler.isRemoved() && !traveler.isNoAi()
                    && traveler.getTarget() == null && !traveler.isSkillCasting()
                    && (meal || traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                            && TravelerWorksites.canWork(traveler) && site.equals(TravelerWorksites.siteId(traveler)))
                    && traveler.level() instanceof ServerLevel level && level.isPositionEntityTicking(traveler.blockPosition());
        }
    }

    private TravelerWorkScheduler() {
    }

    private static TravelerWorkScheduler get(TravelerEntity traveler) {
        return SERVERS.computeIfAbsent(((ServerLevel) traveler.level()).getServer(), unused -> new TravelerWorkScheduler());
    }

    public static void path(TravelerEntity traveler, Runnable action) {
        enqueue(traveler, action, true);
    }

    public static void mealPath(TravelerEntity traveler, UUID kitchen, Runnable action) {
        if (!(traveler.level() instanceof ServerLevel) || traveler.getCharacterId().isEmpty()) return;
        get(traveler).paths.computeIfAbsent(kitchen, unused -> new LinkedHashMap<>()).putIfAbsent(
                traveler.getCharacterId().orElseThrow(), new Request(traveler, kitchen, action, true));
    }

    /** 顾客同伴前往铁匠铺送修/取回的寻路登记，不要求其自身处于工作模式。 */
    public static void tripPath(TravelerEntity traveler, UUID site, Runnable action) {
        if (!(traveler.level() instanceof ServerLevel) || traveler.getCharacterId().isEmpty()) return;
        get(traveler).paths.computeIfAbsent(site, unused -> new LinkedHashMap<>()).putIfAbsent(
                traveler.getCharacterId().orElseThrow(), new Request(traveler, site, action, true));
    }

    public static void interact(TravelerEntity traveler, Runnable action) {
        enqueue(traveler, action, false);
    }

    private static void enqueue(TravelerEntity traveler, Runnable action, boolean path) {
        if (!(traveler.level() instanceof ServerLevel) || traveler.getCharacterId().isEmpty()) {
            return;
        }
        UUID site = TravelerWorksites.siteId(traveler);
        if (site == null) {
            return;
        }
        TravelerWorkScheduler scheduler = get(traveler);
        var queue = path ? scheduler.paths : scheduler.interactions;
        queue.computeIfAbsent(site, unused -> new LinkedHashMap<>()).putIfAbsent(
                traveler.getCharacterId().orElseThrow(), new Request(traveler, site, action, false));
    }

    public static boolean hasPath(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) return false;
        TravelerWorkScheduler scheduler = SERVERS.get(level.getServer());
        UUID character = traveler.getCharacterId().orElseThrow();
        return scheduler != null && scheduler.paths.values().stream().anyMatch(queue -> queue.containsKey(character));
    }

    public static boolean hasInteraction(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) return false;
        TravelerWorkScheduler scheduler = SERVERS.get(level.getServer());
        UUID character = traveler.getCharacterId().orElseThrow();
        return scheduler != null && scheduler.interactions.values().stream().anyMatch(queue -> queue.containsKey(character));
    }

    public static void cancel(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || traveler.getCharacterId().isEmpty()) {
            return;
        }
        TravelerWorkScheduler scheduler = SERVERS.get(level.getServer());
        if (scheduler != null) {
            UUID character = traveler.getCharacterId().orElseThrow();
            scheduler.paths.values().forEach(queue -> queue.remove(character));
            scheduler.interactions.values().forEach(queue -> queue.remove(character));
            scheduler.paths.values().removeIf(Map::isEmpty);
            scheduler.interactions.values().removeIf(Map::isEmpty);
        }
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        TravelerWorkScheduler scheduler = SERVERS.get(event.getServer());
        if (scheduler != null) {
            drain(scheduler.paths, 2);
            drain(scheduler.interactions, 4);
        }
    }

    private static void drain(LinkedHashMap<UUID, LinkedHashMap<UUID, Request>> queue, int budget) {
        int remaining = queue.values().stream().mapToInt(Map::size).sum();
        while (budget > 0 && remaining-- > 0 && !queue.isEmpty()) {
            UUID site = queue.keySet().iterator().next();
            LinkedHashMap<UUID, Request> members = queue.remove(site);
            UUID character = members.keySet().iterator().next();
            Request request = members.remove(character);
            if (!members.isEmpty()) {
                queue.put(site, members);
            }
            if (request.valid()) {
                budget--;
                request.action.run();
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SERVERS.remove(event.getServer());
    }
}
