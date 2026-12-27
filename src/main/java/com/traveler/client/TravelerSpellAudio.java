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
        updateFrost(traveler, origin, now);
        updateFrostSkill(traveler, origin, now);
        updateBlizzard(traveler, origin, now);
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

    private void updateFrost(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.frostState();
        if (state.isEmpty()) {
            return;
        }
        long start = state.getLong("Start");
        if (cue("frostCharge", now, start)) {
            play(origin, SoundEvents.AMETHYST_BLOCK_CHIME, 0.42F, 1.8F);
        }
        if (cue("frostRelease", now, start + 5)) {
            play(origin, SoundEvents.TRIDENT_THROW.value(), 0.45F, 1.65F);
        }
        if (state.contains("Impact") && state.contains("X") && cue("frostHit", now, state.getLong("Impact"))) {
            boolean damaged = state.getBoolean("Damage");
            play(point(state), SoundEvents.GLASS_BREAK, damaged ? 0.28F : 0.16F, damaged ? 1.6F : 1.3F);
        }
    }

    private void updateFrostSkill(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.frostSkillState();
        if (state.isEmpty() || state.getInt("Kind") <= 0) {
            return;
        }
        int kind = state.getInt("Kind");
        long start = state.getLong("Start");
        if (kind == 1) {
            if (cue("frostConeCharge", now, start)) {
                play(origin, SoundEvents.AMETHYST_BLOCK_CHIME, 0.42F, 1.1F);
            }
            if (cue("frostConeRelease", now, start + 8)) {
                play(origin, SoundEvents.TRIDENT_THROW.value(), 0.45F, 1.65F);
            }
            if (cue("frostConeRelease2", now, start + 10)) {
                play(origin, SoundEvents.TRIDENT_THROW.value(), 0.45F, 1.65F);
            }
            Vec3 aim = frostAim(traveler, state);
            long hitTime = start + 8 + (long) Math.ceil(traveler.position().add(0.0, 1.3, 0.0).distanceTo(aim) / 1.07);
            if (cue("frostConeHit", now, hitTime)) {
                play(aim, SoundEvents.GLASS_BREAK, 0.28F, 1.6F);
            }
            return;
        }
        if (kind == 4) {
            if (cue("frostLanceCharge", now, start)) {
                play(origin, SoundEvents.AMETHYST_BLOCK_CHIME, 0.42F, 1.1F);
            }
            if (cue("frostLanceRelease", now, start + 9)) {
                play(origin, SoundEvents.TRIDENT_THROW.value(), 0.83F, 0.86F);
            }
            if (state.contains("Impact") && cue("frostLanceHit", now, state.getLong("Impact"))) {
                play(point(state), SoundEvents.GLASS_BREAK, 0.55F, 0.93F);
            }
            return;
        }
        if (kind == 5) {
            if (cue("blizzardWind", now, start + 4)) {
                play(origin, SoundEvents.ELYTRA_FLYING, 0.45F, 0.67F);
            }
            return;
        }
        if (kind == 6) {
            Vec3 center = point(state);
            if (cue("spikes0", now, start)) {
                play(center, SoundEvents.CALCITE_BREAK, 0.65F, 1.18F);
            }
            if (cue("spikes7", now, start + 7)) {
                play(center, SoundEvents.CALCITE_BREAK, 0.65F, 1.075F);
            }
            if (cue("spikesBurst", now, start + 14)) {
                play(center, SoundEvents.GLASS_BREAK, 0.84F, 0.73F);
            }
            if (cue("spikesEnd", now, start + 28)) {
                play(center, SoundEvents.AMETHYST_BLOCK_BREAK, 0.44F, 1.34F);
            }
            return;
        }
        if (kind == 7) {
            Vec3 center = point(state);
            if (cue("glacierCharge", now, start)) {
                play(origin, SoundEvents.AMETHYST_BLOCK_CHIME, 0.42F, 1.1F);
            }
            for (int t = 0; t < 30; t += 7) {
                if (cue("glacierCrack" + t, now, start + t)) {
                    play(center, SoundEvents.CALCITE_BREAK, 0.65F, (float) (1.18 - 0.015 * t));
                }
            }
            if (cue("glacierBurst", now, start + 30)) {
                play(center, SoundEvents.GLASS_BREAK, 0.84F, 0.73F);
                play(center, SoundEvents.AMETHYST_BLOCK_BREAK, 0.68F, 0.68F);
            }
            if (cue("glacierEnd", now, start + 99)) {
                play(center, SoundEvents.AMETHYST_BLOCK_BREAK, 0.44F, 1.34F);
            }
            return;
        }
        long cast = state.getLong("Release") > 0 ? state.getLong("Release") : start;
        if (cue("frostTombStart", now, cast)) {
            play(origin, SoundEvents.PLAYER_HURT_FREEZE, 0.65F, 0.75F);
        }
        if (cue("frostTombPlace", now, cast + 4)) {
            play(origin, SoundEvents.AMETHYST_BLOCK_PLACE, 0.87F, 0.64F);
        }
        long end = state.getLong("End");
        if (cue("frostTombBreak", now, end)) {
            play(origin, SoundEvents.GLASS_BREAK, 0.76F, 0.86F);
        }
    }

    private void updateBlizzard(TravelerEntity traveler, Vec3 origin, long now) {
        CompoundTag state = traveler.blizzardState();
        if (state.isEmpty() || state.getInt("Rounds") >= 6) {
            return;
        }
        long next = state.getLong("Next");
        if (next > 0 && cue("blizzardRound", now, next)) {
            long castStart = state.getLong("CastStart");
            double t = next - castStart;
            play(point(state), SoundEvents.POWDER_SNOW_BREAK, 0.87F, (float) (0.64 + 0.12 * Math.sin(t)));
        }
    }

    private static Vec3 frostAim(TravelerEntity traveler, CompoundTag state) {
        Entity target = traveler.level().getEntity(state.getInt("Target"));
        if (target instanceof net.minecraft.world.entity.LivingEntity living) {
            return living.position().add(0.0, living.getBbHeight() * 0.55, 0.0);
        }
        var ends = state.getList("Ends", 6);
        if (ends.size() >= 3) {
            int mid = (ends.size() / 3 / 2) * 3;
            return new Vec3(ends.getDouble(mid), ends.getDouble(mid + 1), ends.getDouble(mid + 2));
        }
        return traveler.position().add(traveler.getLookAngle().scale(10.0));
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
