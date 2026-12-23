package com.traveler.client;

import com.traveler.entity.TravelerEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Necromancer spell audio. The server never sends sound packets for these skills; the client
 * derives every cue from the synced cast state, so audio stays in sync with the visuals and needs
 * no extra network traffic.
 */
public final class TravelerSpellAudio {
    private static final double AUDIBLE_SQR = 1600.0;
    /** A cue fires only within this many ticks of its state timestamp, so late joins stay quiet. */
    private static final long CUE_WINDOW = 5;

    private static final Map<TravelerEntity, TravelerSpellAudio> voices = new WeakHashMap<>();
    private final Map<String, Long> lastCue = new HashMap<>();
    private Loop buzz;
    private Loop rain;

    private TravelerSpellAudio() {
    }

    public static void onClientTick(net.neoforged.neoforge.client.event.ClientTickEvent.Post event) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            voices.clear();
            return;
        }
        if (client.isPaused()) {
            return;
        }
        Vec3 camera = client.gameRenderer.getMainCamera().getPosition();
        long now = client.level.getGameTime();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof TravelerEntity traveler) || !traveler.isAlive()
                    || traveler.isInvisible() || TravelerRenderer.isMenuPreview(traveler)) {
                continue;
            }
            if (traveler.distanceToSqr(camera) > AUDIBLE_SQR) {
                continue;
            }
            voices.computeIfAbsent(traveler, ignored -> new TravelerSpellAudio()).update(traveler, now);
        }
    }

    public static void onLevelUnload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        voices.clear();
    }

    private static void play(Vec3 at, SoundEvent sound, float volume, float pitch) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null) {
            return;
        }
        client.level.playLocalSound(at.x, at.y, at.z, sound, SoundSource.PLAYERS, volume, pitch, false);
    }

    /** True once per timestamp, and only while that timestamp is still fresh. */
    private boolean cue(String key, long now, long time) {
        if (time < 0 || now < time || now - time > CUE_WINDOW) {
            return false;
        }
        Long previous = lastCue.put(key, time);
        return previous == null || previous != time;
    }

    private Loop sustain(Loop loop, SoundEvent sound, Vec3 at, float volume, float pitch) {
        if (loop == null || loop.isStopped()) {
            loop = new Loop(sound, at, volume, pitch);
            Minecraft.getInstance().getSoundManager().play(loop);
        } else {
            loop.move(at);
        }
        return loop;
    }

    private static Vec3 point(CompoundTag tag) {
        return new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z"));
    }

    private void update(TravelerEntity traveler, long now) {
        Vec3 origin = traveler.position();
        updateSummon(traveler, origin, now);
        updateSwarm(traveler, origin, now);
        updateSiphon(traveler, origin, now);
        updateShadow(traveler, origin, now);
        updatePrison(traveler, origin, now);
        updateReturn(traveler, origin, now);
        updateRain(traveler, origin, now);
    }

    private void updateSummon(TravelerEntity traveler, Vec3 origin, long now) {
        long start = traveler.getSummonStart();
        if (start < 0) {
            return;
        }
        if (cue("summon", now, start)) {
            play(origin, SoundEvents.EVOKER_PREPARE_SUMMON, 0.55F, 0.76F);
        }
        if (cue("summonBones", now, start + 14)) {
            play(origin, SoundEvents.SKELETON_AMBIENT, 0.48F, 0.82F);
        }
    }

    private void updateSwarm(TravelerEntity traveler, Vec3 origin, long now) {
        if (cue("swarm", now, traveler.swarmStart())) {
            play(origin, SoundEvents.EVOKER_CAST_SPELL, 0.36F, 1.44F);
        }
        Entity host = traveler.swarmHost() < 0 ? null : traveler.level().getEntity(traveler.swarmHost());
        if (host == null || !host.isAlive()) {
            return;
        }
        Vec3 at = host.getBoundingBox().getCenter();
        buzz = sustain(buzz, SoundEvents.BEE_LOOP, at, 0.32F, 1.83F);
        if (cue("swarmBite", now, traveler.swarmHit())) {
            play(at, SoundEvents.BEE_STING, 0.23F, 1.62F);
        }
    }

    private void updateSiphon(TravelerEntity traveler, Vec3 origin, long now) {
        if (traveler.siphonTargetId() <= 0) {
            return;
        }
        long start = traveler.siphonStart();
        if (cue("siphon", now, start)) {
            play(origin, SoundEvents.ILLUSIONER_CAST_SPELL, 0.46F, 0.72F);
        }
        int hits = traveler.siphonHits();
        if (hits > 0) {
            long stamp = start + hits;
            if (cue("siphonDrain", now, stamp)) {
                play(origin, SoundEvents.HONEY_DRINK, 0.24F, 1.32F);
            }
        }
    }

    private void updateShadow(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.shadowState();
        if (state.isEmpty()) {
            return;
        }
        if (cue("shadowBolt", now, state.getLong("Start") + 5)) {
            play(origin, SoundEvents.WITHER_SHOOT, 0.24F, 1.72F);
        }
        if (state.contains("Impact") && state.contains("X") && cue("shadowHit", now, state.getLong("Impact"))) {
            play(point(state), SoundEvents.SOUL_SAND_BREAK, 0.45F, 0.83F);
        }
    }

    private void updatePrison(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.prisonState();
        if (state.isEmpty()) {
            return;
        }
        long start = state.getLong("Start");
        if (cue("prisonBind", now, start)) {
            play(origin, SoundEvents.EVOKER_CAST_SPELL, 0.42F, 0.78F);
        }
        if (cue("prisonSnap", now, start + 12)) {
            Vec3 at = state.contains("Y") ? point(state) : origin;
            play(at, SoundEvents.BONE_BLOCK_BREAK, 0.92F, 0.72F);
            play(at, SoundEvents.IRON_TRAPDOOR_CLOSE, 0.45F, 0.64F);
        }
    }

    private void updateReturn(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.returnState();
        if (state.isEmpty()) {
            return;
        }
        long start = state.getLong("Start");
        if (cue("returnGate", now, start)) {
            play(origin, SoundEvents.BEACON_ACTIVATE, 0.6F, 0.58F);
        }
        if (cue("returnArrive", now, start + 36)) {
            play(origin, SoundEvents.TOTEM_USE, 0.43F, 0.78F);
        }
    }

    private void updateRain(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.rainState();
        if (state.isEmpty()) {
            return;
        }
        Vec3 center = point(state);
        long start = state.getLong("Start");
        long age = Math.max(state.getInt("Age"), now - start);
        if (cue("rainCloud", now, start)) {
            play(center, SoundEvents.EVOKER_PREPARE_ATTACK, 0.49F, 0.64F);
        }
        if (age >= 34 && age < 230) {
            rain = sustain(rain, SoundEvents.WEATHER_RAIN, center, 0.58F, 0.83F);
        }
        int pulse = state.getInt("Age");
        if (pulse >= 44 && (pulse - 44) % 20 == 0 && cue("rainDrops", now, start + pulse)) {
            ListTag drops = state.getList("Drops", 10);
            for (int i = 0; i < Math.min(3, drops.size()); i++) {
                play(point(drops.getCompound(i)), SoundEvents.POINTED_DRIPSTONE_DRIP_WATER, 0.68F, 0.66F + i * 0.13F);
            }
            play(center, SoundEvents.SLIME_SQUISH_SMALL, 0.32F, 0.81F);
        }
    }

    /** Looping cue that the client re-arms every tick; it stops on its own when state goes quiet. */
    private static final class Loop extends AbstractTickableSoundInstance {
        private int remaining = 4;

        private Loop(SoundEvent sound, Vec3 at, float volume, float pitch) {
            super(sound, SoundSource.PLAYERS, RandomSource.create());
            looping = true;
            this.volume = volume;
            this.pitch = pitch;
            move(at);
        }

        private void move(Vec3 at) {
            x = at.x;
            y = at.y;
            z = at.z;
            remaining = 4;
        }

        @Override
        public void tick() {
            if (--remaining <= 0) {
                stop();
            }
        }
    }
}
