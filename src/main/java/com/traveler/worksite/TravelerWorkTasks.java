package com.traveler.worksite;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.NoteBlockEvent;
import net.neoforged.neoforge.event.level.PistonEvent;
import net.neoforged.neoforge.event.level.block.CreateFluidSourceEvent;
import net.neoforged.neoforge.event.level.block.CropGrowEvent;

public final class TravelerWorkTasks {
    private static final int CLAIM_BUDGET = 16;
    private static final int REGISTRATION_BUDGET = 16;
    private static final int REVIEW_BUDGET = 32;
    private static final int LEASE_TIMEOUT = 200;

    public enum Phase { UNEXECUTED, WORLD_CHANGED, ACCOUNTED }

    public record Target(UUID site, ResourceLocation dimension, BlockPos pos, String kind) {
        public Target {
            pos = pos.immutable();
        }
    }

    public record Candidate(BlockPos pos, String kind) {
        public Candidate {
            pos = pos.immutable();
        }
    }

    public record Recovery(Target target, @Nullable UUID character, Phase phase, int progress) { }

    @FunctionalInterface
    public interface Validator {
        boolean valid(ServerLevel level, Target target);
    }

    private record Key(ResourceLocation dimension, BlockPos pos) {
        private Key {
            pos = pos.immutable();
        }
    }

    private record Registration(UUID site, ResourceLocation dimension, Iterator<Candidate> candidates) { }

    private static final class Task {
        private final Key key;
        private final Map<UUID, String> offers = new LinkedHashMap<>();
        private Phase phase = Phase.UNEXECUTED;
        private Target target;
        private UUID character;
        private UUID entity;
        private int heartbeat;
        private int progress;

        private Task(Key key) {
            this.key = key;
        }
    }

    private final TravelerWorksites sites;
    private final Map<Key, Task> tasks = new LinkedHashMap<>();
    private final Map<UUID, ArrayDeque<Key>> candidates = new HashMap<>();
    private final Map<UUID, Task> leases = new HashMap<>();
    private final Map<String, Validator> validators = new HashMap<>();
    private final ArrayDeque<Key> reviews = new ArrayDeque<>();
    private final ArrayDeque<Key> changedReviews = new ArrayDeque<>();
    private final java.util.Set<Key> changedKeys = new java.util.HashSet<>();
    private final ArrayDeque<Registration> registrations = new ArrayDeque<>();
    private final ArrayDeque<UUID> leaseReviews = new ArrayDeque<>();

    TravelerWorkTasks(TravelerWorksites sites) {
        this.sites = sites;
    }

    public void validator(String kind, Validator validator) {
        validators.put(kind, validator);
    }

    public void enqueue(UUID site, ResourceLocation dimension, Iterator<Candidate> batch) {
        registrations.addLast(new Registration(site, dimension, batch));
    }

    public void offer(UUID site, ResourceLocation dimension, BlockPos pos, String kind) {
        if (kind.isBlank() || !sites.taskRegistered(site, dimension, pos)) {
            return;
        }
        Key key = new Key(dimension, pos);
        Task task = tasks.get(key);
        if (task != null && task.phase == Phase.ACCOUNTED && task.entity == null) {
            remove(task);
            task = null;
        }
        if (task == null) {
            task = new Task(key);
            tasks.put(key, task);
            reviews.addLast(key);
        }
        if (!task.offers.containsKey(site)) {
            candidates.computeIfAbsent(site, unused -> new ArrayDeque<>()).addLast(key);
        }
        String previous = task.offers.put(site, kind);
        if (!kind.equals(previous)) {
            sites.setDirty();
        }
    }

    @Nullable
    public Target claim(TravelerEntity traveler, Set<Target> deferred) {
        if (!(traveler.level() instanceof ServerLevel level) || !eligible(traveler)) {
            release(traveler);
            return null;
        }
        UUID character = traveler.getCharacterId().orElseThrow();
        Task previous = leases.get(character);
        if (previous != null) {
            if (previous.phase == Phase.UNEXECUTED && owns(traveler, previous.target)
                    && !deferred.contains(previous.target)) {
                heartbeat(traveler);
                return previous.target;
            }
            release(traveler);
        }
        UUID site = TravelerWorksites.siteId(traveler);
        ArrayDeque<Key> queue = candidates.get(site);
        if (queue == null) {
            return null;
        }
        int budget = Math.min(CLAIM_BUDGET, queue.size());
        for (int i = 0; i < budget; i++) {
            Key key = queue.removeFirst();
            Task task = tasks.get(key);
            if (task == null || !task.offers.containsKey(site)) {
                continue;
            }
            queue.addLast(key);
            if (task.phase != Phase.UNEXECUTED || task.entity != null
                    || !TravelerWorksites.contains(traveler, key.pos())) {
                continue;
            }
            Target target = new Target(site, key.dimension(), key.pos(), task.offers.get(site));
            if (deferred.contains(target)) continue;
            Validator validator = validators.get(target.kind());
            if (validator != null && !validator.valid(level, target)) {
                task.offers.remove(site);
                queue.remove(key);
                if (task.offers.isEmpty()) remove(task);
                sites.setDirty();
                continue;
            }
            task.target = target;
            task.character = character;
            task.entity = traveler.getUUID();
            task.heartbeat = level.getServer().getTickCount();
            leases.put(character, task);
            leaseReviews.addLast(character);
            sites.setDirty();
            return target;
        }
        return null;
    }

    @Nullable
    public Target claimAt(TravelerEntity traveler, BlockPos pos, String kind) {
        if (!(traveler.level() instanceof ServerLevel level) || !eligible(traveler)) return null;
        UUID character = traveler.getCharacterId().orElseThrow();
        if (leases.containsKey(character)) return null;
        UUID site = TravelerWorksites.siteId(traveler);
        offer(site, level.dimension().location(), pos, kind);
        Task task = tasks.get(new Key(level.dimension().location(), pos));
        if (task == null || task.entity != null || task.phase != Phase.UNEXECUTED
                || !kind.equals(task.offers.get(site)) || !TravelerWorksites.contains(traveler, pos)) return null;
        task.target = new Target(site, level.dimension().location(), pos, kind);
        task.character = character;
        task.entity = traveler.getUUID();
        task.heartbeat = level.getServer().getTickCount();
        leases.put(character, task);
        leaseReviews.addLast(character);
        sites.setDirty();
        return task.target;
    }

    public void release(TravelerEntity traveler) {
        UUID character = traveler.getCharacterId().orElse(null);
        Task task = character == null ? null : leases.get(character);
        if (task != null && traveler.getUUID().equals(task.entity)) {
            releaseCharacter(character);
        }
    }

    public void releaseCharacter(UUID character) {
        Task task = leases.remove(character);
        if (task != null) {
            task.entity = null;
            leaseReviews.remove(character);
        }
    }

    public void releaseSite(UUID site) {
        refreshSite(site, true);
        candidates.remove(site);
        registrations.removeIf(batch -> batch.site().equals(site));
    }

    public void refreshSite(UUID site) {
        refreshSite(site, false);
        registrations.removeIf(batch -> batch.site().equals(site));
    }

    private void refreshSite(UUID site, boolean deleted) {
        for (Task task : List.copyOf(tasks.values())) {
            if (task.target != null && task.target.site().equals(site) && task.entity != null) {
                releaseCharacter(task.character);
            }
            if (task.offers.containsKey(site)
                    && (deleted || !sites.taskRegistered(site, task.key.dimension(), task.key.pos()))) {
                task.offers.remove(site);
                sites.setDirty();
                if (task.offers.isEmpty() && task.phase == Phase.UNEXECUTED) {
                    remove(task);
                }
            }
        }
    }

    public static void registerEvents(IEventBus bus) {
        bus.addListener(BlockEvent.BreakEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.EntityPlaceEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.NeighborNotifyEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.FluidPlaceBlockEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.FarmlandTrampleEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.PortalSpawnEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockEvent.BlockToolModificationEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(BlockDropsEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(NoteBlockEvent.Change.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(NoteBlockEvent.Play.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(PistonEvent.Pre.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(PistonEvent.Post.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(CreateFluidSourceEvent.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(CropGrowEvent.Pre.class, TravelerWorkTasks::onBlockChanged);
        bus.addListener(CropGrowEvent.Post.class, TravelerWorkTasks::onBlockChanged);
    }

    private static void onBlockChanged(BlockEvent event) {
        if (event.getLevel() instanceof ServerLevel level) {
            TravelerWorksites data = TravelerWorksites.get(level);
            data.tasks().changed(level.dimension().location(), event.getPos());
            data.farming().changed(level.dimension().location(), event.getPos());
        }
    }

    public void changed(ResourceLocation dimension, BlockPos pos) {
        Key key = new Key(dimension, pos);
        if (tasks.containsKey(key) && changedKeys.add(key)) changedReviews.addLast(key);
    }

    public void withdraw(UUID site, ResourceLocation dimension, BlockPos pos) {
        Task task = tasks.get(new Key(dimension, pos));
        if (task == null || !task.offers.containsKey(site)) return;
        if (task.entity != null && task.target.site().equals(site)) releaseCharacter(task.character);
        task.offers.remove(site);
        ArrayDeque<Key> queue = candidates.get(site);
        if (queue != null) queue.remove(task.key);
        if (task.offers.isEmpty() && task.phase == Phase.UNEXECUTED) remove(task);
        sites.setDirty();
    }

    public void invalidate(ResourceLocation dimension, BlockPos pos) {
        Task task = tasks.get(new Key(dimension, pos));
        if (task == null) {
            return;
        }
        if (task.entity != null) {
            releaseCharacter(task.character);
        }
        if (task.phase == Phase.UNEXECUTED) {
            remove(task);
        }
    }

    public boolean owns(TravelerEntity traveler, Target target) {
        if (target == null || !eligible(traveler)) {
            return false;
        }
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        return task != null && target.equals(task.target) && traveler.getUUID().equals(task.entity)
                && traveler.getCharacterId().filter(id -> id.equals(task.character)).isPresent()
                && target.site().equals(TravelerWorksites.siteId(traveler))
                && TravelerWorksites.contains(traveler, target.pos());
    }

    public Phase phase(Target target) {
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        return task == null ? Phase.ACCOUNTED : task.phase;
    }

    public boolean advance(TravelerEntity traveler, Target target, Phase expected, Phase next) {
        if (!owns(traveler, target) || !(expected == Phase.UNEXECUTED && next == Phase.WORLD_CHANGED
                || expected == Phase.WORLD_CHANGED && next == Phase.ACCOUNTED)) {
            return false;
        }
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        if (task.phase != expected) {
            return false;
        }
        task.phase = next;
        sites.setDirty();
        return true;
    }

    public int progress(Target target) {
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        return task == null ? 0 : task.progress;
    }

    public boolean progress(TravelerEntity traveler, Target target, int progress) {
        if (!owns(traveler, target)) {
            return false;
        }
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        if (progress < task.progress) {
            return false;
        }
        task.progress = progress;
        sites.setDirty();
        return true;
    }

    public boolean nextStep(TravelerEntity traveler, Target target) {
        if (!owns(traveler, target) || phase(target) != Phase.ACCOUNTED) {
            return false;
        }
        Task task = tasks.get(new Key(target.dimension(), target.pos()));
        task.progress++;
        task.phase = Phase.UNEXECUTED;
        sites.setDirty();
        return true;
    }

    public void complete(TravelerEntity traveler, Target target) {
        if (owns(traveler, target) && phase(target) == Phase.ACCOUNTED) {
            remove(tasks.get(new Key(target.dimension(), target.pos())));
        }
    }

    public void heartbeat(TravelerEntity traveler) {
        UUID character = traveler.getCharacterId().orElse(null);
        Task task = character == null ? null : leases.get(character);
        if (task != null && owns(traveler, task.target) && traveler.level() instanceof ServerLevel level) {
            task.heartbeat = level.getServer().getTickCount();
        } else {
            release(traveler);
        }
    }

    public boolean hasRecovery(TravelerEntity traveler) {
        UUID character = traveler.getCharacterId().orElse(null);
        UUID site = TravelerWorksites.siteId(traveler);
        return tasks.values().stream().anyMatch(task -> task.phase == Phase.WORLD_CHANGED
                && (character != null && character.equals(task.character)
                || site != null && (task.offers.containsKey(site)
                || task.target != null && site.equals(task.target.site()))));
    }

    public List<Recovery> recoveries(int limit) {
        List<Recovery> result = new ArrayList<>();
        for (Task task : tasks.values()) {
            if (result.size() >= Math.min(Math.max(limit, 0), 64)) {
                break;
            }
            if (task.phase != Phase.UNEXECUTED && task.target != null) {
                result.add(new Recovery(task.target, task.character, task.phase, task.progress));
            }
        }
        return List.copyOf(result);
    }

    public void tick(MinecraftServer server) {
        int registrationBudget = REGISTRATION_BUDGET;
        while (registrationBudget > 0 && !registrations.isEmpty()) {
            registrationBudget--;
            Registration batch = registrations.removeFirst();
            if (batch.candidates().hasNext()) {
                Candidate candidate = batch.candidates().next();
                offer(batch.site(), batch.dimension(), candidate.pos(), candidate.kind());
                registrations.addLast(batch);
            }
        }
        registrationBudget -= sites.trees().tick(server, Math.min(8, registrationBudget));
        registrationBudget -= sites.ranching().tick(server, registrationBudget);
        sites.farming().tick(server, registrationBudget);
        if (Math.floorMod(server.getTickCount(), 40) != 0) {
            return;
        }
        int ranchLeaseBudget = sites.ranching().reviewBudget();
        sites.ranching().review(server, ranchLeaseBudget);
        int leaseBudget = Math.min(REVIEW_BUDGET - ranchLeaseBudget, leaseReviews.size());
        for (int i = 0; i < leaseBudget; i++) {
            UUID character = leaseReviews.removeFirst();
            Task task = leases.get(character);
            if (task == null) {
                continue;
            }
            ServerLevel level = level(server, task.key.dimension());
            if (level == null || !(level.getEntity(task.entity) instanceof TravelerEntity traveler)
                    || !owns(traveler, task.target) || server.getTickCount() - task.heartbeat >= LEASE_TIMEOUT) {
                releaseCharacter(character);
            } else {
                leaseReviews.addLast(character);
            }
        }
        int ranchCandidateBudget = sites.ranching().candidateBudget();
        sites.ranching().reviewCandidates(ranchCandidateBudget);
        int remainingReviews = REVIEW_BUDGET - ranchCandidateBudget;
        int budget = Math.min(remainingReviews - Math.min(remainingReviews, sites.farming().reviewBudget()),
                reviews.size() + changedReviews.size());
        sites.farming().review(server, remainingReviews - budget);
        for (int i = 0; i < budget && (!reviews.isEmpty() || !changedReviews.isEmpty()); i++) {
            boolean changed = !changedReviews.isEmpty() && (i % 2 == 0 || reviews.isEmpty());
            Key key = changed ? changedReviews.removeFirst() : reviews.removeFirst();
            if (changed) changedKeys.remove(key);
            Task task = tasks.get(key);
            if (task == null) {
                continue;
            }
            if (!changed) reviews.addLast(key);
            if (task.phase != Phase.UNEXECUTED) {
                continue;
            }
            ServerLevel level = level(server, key.dimension());
            if (level == null) {
                continue;
            }
            if (level.isOutsideBuildHeight(key.pos()) || !level.getWorldBorder().isWithinBounds(key.pos())) {
                invalidate(key.dimension(), key.pos());
                continue;
            }
            if (!ticking(level, key.pos())) {
                continue;
            }
            Iterator<Map.Entry<UUID, String>> iterator = task.offers.entrySet().iterator();
            if (iterator.hasNext()) {
                Map.Entry<UUID, String> offer = iterator.next();
                UUID site = offer.getKey();
                String kind = offer.getValue();
                iterator.remove();
                Target target = new Target(site, key.dimension(), key.pos(), kind);
                Validator validator = validators.get(kind);
                if (sites.taskRegistered(site, key.dimension(), key.pos())
                        && (validator == null || validator.valid(level, target))) {
                    task.offers.put(site, kind);
                } else {
                    sites.setDirty();
                }
            }
            if (task.offers.isEmpty()) {
                remove(task);
            } else if (task.entity != null && !task.offers.containsKey(task.target.site())) {
                releaseCharacter(task.character);
            }
        }
    }

    private static boolean eligible(TravelerEntity traveler) {
        return traveler.isAlive() && !traveler.isRemoved()
                && traveler.getMovement().getMode() == TravelerMovement.Mode.WORK
                && TravelerWorksites.canWork(traveler);
    }

    private static boolean ticking(ServerLevel level, BlockPos pos) {
        return !level.isOutsideBuildHeight(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null
                && level.isPositionEntityTicking(pos);
    }

    @Nullable
    private static ServerLevel level(MinecraftServer server, ResourceLocation dimension) {
        return server.getLevel(ResourceKey.create(Registries.DIMENSION, dimension));
    }

    private void remove(Task task) {
        if (task.entity != null) {
            releaseCharacter(task.character);
        }
        tasks.remove(task.key);
        reviews.remove(task.key);
        changedKeys.remove(task.key);
        changedReviews.remove(task.key);
        for (UUID site : task.offers.keySet()) {
            ArrayDeque<Key> queue = candidates.get(site);
            if (queue != null) {
                queue.remove(task.key);
            }
        }
        sites.setDirty();
    }

    public void load(CompoundTag tag) {
        tasks.clear();
        candidates.clear();
        leases.clear();
        reviews.clear();
        changedReviews.clear();
        changedKeys.clear();
        leaseReviews.clear();
        registrations.clear();
        ListTag rows = tag.getList("Candidates", Tag.TAG_COMPOUND);
        for (int i = 0; i < rows.size(); i++) {
            CompoundTag row = rows.getCompound(i);
            ResourceLocation dimension = ResourceLocation.tryParse(row.getString("Dimension"));
            if (dimension == null || !row.contains("Position", Tag.TAG_LONG)) {
                continue;
            }
            Key key = new Key(dimension, BlockPos.of(row.getLong("Position")));
            Task task = new Task(key);
            try {
                task.phase = Phase.valueOf(row.getString("Phase"));
            } catch (IllegalArgumentException exception) {
                task.phase = Phase.WORLD_CHANGED;
            }
            task.progress = Math.max(0, row.getInt("Progress"));
            task.character = row.hasUUID("Character") ? row.getUUID("Character") : null;
            if (row.hasUUID("Site") && !row.getString("Kind").isBlank()) {
                task.target = new Target(row.getUUID("Site"), dimension, key.pos(), row.getString("Kind"));
            }
            ListTag offers = row.getList("Offers", Tag.TAG_COMPOUND);
            for (int j = 0; j < offers.size(); j++) {
                CompoundTag offer = offers.getCompound(j);
                if (offer.hasUUID("Site") && !offer.getString("Kind").isBlank()
                        && sites.taskRegistered(offer.getUUID("Site"), dimension, key.pos())) {
                    task.offers.put(offer.getUUID("Site"), offer.getString("Kind"));
                }
            }
            if (task.phase == Phase.ACCOUNTED || task.phase == Phase.UNEXECUTED && task.offers.isEmpty()) {
                continue;
            }
            Task previous = tasks.get(key);
            if (previous != null && previous.phase.ordinal() >= task.phase.ordinal()) {
                continue;
            }
            tasks.put(key, task);
        }
        for (Task task : tasks.values()) {
            reviews.addLast(task.key);
            for (UUID site : task.offers.keySet()) {
                candidates.computeIfAbsent(site, unused -> new ArrayDeque<>()).addLast(task.key);
            }
        }
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("DataVersion", 1);
        ListTag rows = new ListTag();
        for (Task task : tasks.values()) {
            CompoundTag row = new CompoundTag();
            row.putString("Dimension", task.key.dimension().toString());
            row.putLong("Position", task.key.pos().asLong());
            row.putString("Phase", task.phase.name());
            row.putInt("Progress", task.progress);
            if (task.character != null) {
                row.putUUID("Character", task.character);
            }
            if (task.target != null) {
                row.putUUID("Site", task.target.site());
                row.putString("Kind", task.target.kind());
            }
            ListTag offers = new ListTag();
            for (Map.Entry<UUID, String> offer : task.offers.entrySet()) {
                CompoundTag value = new CompoundTag();
                value.putUUID("Site", offer.getKey());
                value.putString("Kind", offer.getValue());
                offers.add(value);
            }
            row.put("Offers", offers);
            rows.add(row);
        }
        tag.put("Candidates", rows);
        return tag;
    }
}
