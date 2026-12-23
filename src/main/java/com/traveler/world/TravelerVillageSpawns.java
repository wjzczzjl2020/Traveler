package com.traveler.world;

import com.traveler.TravelerMod;
import com.traveler.TravelerRegistries;
import com.traveler.entity.TravelerEntity;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Iterator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Places one wild Traveler in every newly generated village.
 *
 * <p>Chunks saved before this mod was installed are skipped on purpose: only villages whose chunks
 * are still unsaved count as new, so installing the mod never back-fills an existing world.
 */
public final class TravelerVillageSpawns {
    private static final String VILLAGE_PREFIX = "village_";
    private static final int MAX_PENDING = 64;
    private static final int RETRY_DELAY_TICKS = 40;
    private static final int MAX_ATTEMPTS = 6;
    private static final int MEETING_SEARCH_RADIUS = 4;
    private static final int MEETING_SEARCH_DEPTH = 8;
    private static final Deque<Pending> PENDING = new ArrayDeque<>();

    private TravelerVillageSpawns() {
    }

    public static void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !event.isNewChunk()) {
            return;
        }
        // Fires on the async chunk-generation thread, so only record the request here.
        ChunkAccess chunk = event.getChunk();
        if (!chunk.getPersistedStatus().isOrAfter(ChunkStatus.STRUCTURE_STARTS)) {
            return;
        }
        ChunkPos chunkPos = chunk.getPos();
        for (StructureStart start : chunk.getAllStarts().values()) {
            if (!start.isValid() || !isVillage(level, start.getStructure())) {
                continue;
            }
            if (PENDING.size() >= MAX_PENDING || isQueued(level, chunkPos)) {
                return;
            }
            PENDING.add(new Pending(level, chunkPos, start.getBoundingBox()));
            return;
        }
    }

    private static boolean isVillage(ServerLevel level, Structure structure) {
        ResourceLocation id = level.registryAccess().registryOrThrow(Registries.STRUCTURE).getKey(structure);
        return id != null && id.getPath().startsWith(VILLAGE_PREFIX);
    }

    private static boolean isQueued(ServerLevel level, ChunkPos pos) {
        for (Pending pending : PENDING) {
            if (pending.level == level && pending.chunk.equals(pos)) {
                return true;
            }
        }
        return false;
    }

    public static void onServerTick(ServerTickEvent.Post event) {
        if (PENDING.isEmpty()) {
            return;
        }
        Iterator<Pending> iterator = PENDING.iterator();
        while (iterator.hasNext()) {
            Pending pending = iterator.next();
            if (pending.delay > 0) {
                pending.delay--;
                continue;
            }
            if (place(pending)) {
                iterator.remove();
            } else if (++pending.attempts >= MAX_ATTEMPTS) {
                TravelerMod.LOGGER.debug("Gave up placing a traveler in the village at {}", pending.chunk);
                iterator.remove();
            } else {
                pending.delay = RETRY_DELAY_TICKS;
            }
        }
    }

    public static void onServerStopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) {
        PENDING.clear();
    }

    private static boolean place(Pending pending) {
        ServerLevel level = pending.level;
        BlockPos pos = findSurface(level, pending.box);
        if (pos == null) {
            return false;
        }
        TravelerEntity traveler = TravelerRegistries.TRAVELER.get().create(level);
        if (traveler == null) {
            return false;
        }
        traveler.moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, level.random.nextFloat() * 360.0F, 0.0F);
        if (!traveler.initializeIdentity()) {
            TravelerMod.LOGGER.warn("No unused traveler identity remains; skipping village spawn at {}", pos);
            traveler.discard();
            return true;
        }
        if (!level.addFreshEntity(traveler)) {
            traveler.discard();
            return false;
        }
        TravelerMod.LOGGER.debug("Placed a wild traveler in the village at {}", pos);
        return true;
    }

    private static BlockPos findSurface(ServerLevel level, BoundingBox box) {
        // Prefer the village meeting point (the bell), matching where iron golems gather.
        BlockPos meeting = findMeetingPoint(level, box);
        BlockPos anchor = meeting != null ? meeting : box.getCenter();
        BlockPos nearMeeting = findSurfaceNear(level, anchor, meeting != null ? MEETING_SEARCH_RADIUS : 6);
        if (nearMeeting != null) {
            return nearMeeting;
        }
        int minX = box.minX();
        int minZ = box.minZ();
        int width = Math.max(1, box.getXSpan());
        int depth = Math.max(1, box.getZSpan());
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = minX + level.random.nextInt(width);
            int z = minZ + level.random.nextInt(depth);
            if (!level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z))) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos pos = new BlockPos(x, y, z);
            if (level.isLoaded(pos) && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
                    && level.getBlockState(pos.below()).isSolidRender(level, pos.below())) {
                return pos;
            }
        }
        // Fall back to the village centre so a densely built layout still gets its companion.
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, anchor.getX(), anchor.getZ());
        BlockPos pos = new BlockPos(anchor.getX(), y, anchor.getZ());
        return level.isLoaded(pos) && level.isEmptyBlock(pos) ? pos : null;
    }

    @javax.annotation.Nullable
    private static BlockPos findMeetingPoint(ServerLevel level, BoundingBox box) {
        BlockPos center = box.getCenter();
        ChunkPos minChunk = new ChunkPos(box.minX() >> 4, box.minZ() >> 4);
        ChunkPos maxChunk = new ChunkPos(box.maxX() >> 4, box.maxZ() >> 4);
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        PoiManager pois = level.getPoiManager();
        for (int chunkX = minChunk.x; chunkX <= maxChunk.x; chunkX++) {
            for (int chunkZ = minChunk.z; chunkZ <= maxChunk.z; chunkZ++) {
                if (!level.getChunkSource().hasChunk(chunkX, chunkZ)) {
                    continue;
                }
                var records = pois.getInChunk(holder -> holder.is(PoiTypes.MEETING), new ChunkPos(chunkX, chunkZ),
                        PoiManager.Occupancy.ANY);
                var iterator = records.iterator();
                while (iterator.hasNext()) {
                    BlockPos pos = iterator.next().getPos();
                    if (pos.getX() < box.minX() || pos.getX() > box.maxX()
                            || pos.getY() < box.minY() || pos.getY() > box.maxY()
                            || pos.getZ() < box.minZ() || pos.getZ() > box.maxZ()) {
                        continue;
                    }
                    double distance = pos.distSqr(center);
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = pos.immutable();
                    }
                }
            }
        }
        return best;
    }

    @javax.annotation.Nullable
    private static BlockPos findSurfaceNear(ServerLevel level, BlockPos anchor, int radius) {
        BlockPos best = null;
        double bestDistance = Double.MAX_VALUE;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz > radius * radius) {
                    continue;
                }
                int x = anchor.getX() + dx;
                int z = anchor.getZ() + dz;
                if (!level.getChunkSource().hasChunk(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z))) {
                    continue;
                }
                for (int dy = 0; dy >= -MEETING_SEARCH_DEPTH; dy--) {
                    BlockPos pos = new BlockPos(x, anchor.getY() + dy, z);
                    if (level.isOutsideBuildHeight(pos) || !level.isLoaded(pos)) {
                        break;
                    }
                    if (level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
                            && level.getBlockState(pos.below()).isSolidRender(level, pos.below())) {
                        double distance = dx * dx + dz * dz + dy * dy * 0.25;
                        if (distance < bestDistance) {
                            bestDistance = distance;
                            best = pos.immutable();
                        }
                        break;
                    }
                }
            }
        }
        return best;
    }

    private static final class Pending {
        private final ServerLevel level;
        private final ChunkPos chunk;
        private final BoundingBox box;
        private int delay;
        private int attempts;

        private Pending(ServerLevel level, ChunkPos chunk, BoundingBox box) {
            this.level = level;
            this.chunk = chunk;
            this.box = box;
        }
    }
}
