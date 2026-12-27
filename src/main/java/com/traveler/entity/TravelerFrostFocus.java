package com.traveler.entity;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/** Level 8 Frost Focus: four seconds without hostile damage grants one non-stacking empowered cast. */
public final class TravelerFrostFocus {
    public static final int REQUIRED_TICKS = 80;

    private static final class State {
        int quietTicks;
        boolean ready;
    }

    private static final Map<TravelerEntity, State> STATES = new WeakHashMap<>();

    private TravelerFrostFocus() {
    }

    public static boolean ready(TravelerEntity caster) {
        if (caster == null || !caster.getProgression().isFrostMage(8)) {
            return false;
        }
        State state = STATES.get(caster);
        return state != null && state.ready;
    }

    public static boolean consume(TravelerEntity caster) {
        if (!ready(caster)) {
            return false;
        }
        State state = STATES.get(caster);
        state.ready = false;
        state.quietTicks = 0;
        return true;
    }

    public static void clear(TravelerEntity caster) {
        if (caster != null) {
            STATES.remove(caster);
        }
    }

    public static void onEntityTick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof TravelerEntity traveler) || traveler.level().isClientSide) {
            return;
        }
        if (!traveler.getProgression().isFrostMage(8) || !traveler.isAlive() || traveler.isRemoved()
                || !traveler.isRecruited()) {
            STATES.remove(traveler);
            return;
        }
        State state = STATES.computeIfAbsent(traveler, ignored -> new State());
        if (!state.ready && state.quietTicks < REQUIRED_TICKS) {
            state.quietTicks++;
            if (state.quietTicks >= REQUIRED_TICKS) {
                state.ready = true;
            }
        }
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.isCanceled() || event.getAmount() <= 0.0F || event.getEntity().level().isClientSide
                || !(event.getEntity() instanceof TravelerEntity traveler)) {
            return;
        }
        var source = event.getSource().getEntity();
        if (source == null || source == traveler) {
            return;
        }
        if (source instanceof LivingEntity attacker && (traveler.isAlliedTo(attacker)
                || attacker.isAlliedTo(traveler)
                || attacker instanceof net.minecraft.world.entity.player.Player player && traveler.isOwnedBy(player)
                || attacker instanceof TravelerEntity companion && companion.isRecruited())) {
            return;
        }
        State state = STATES.get(traveler);
        if (state != null) {
            state.quietTicks = 0;
            state.ready = false;
        }
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof TravelerEntity traveler) {
            STATES.remove(traveler);
        }
    }

    public static void onDeath(LivingDeathEvent event) {
        if (!event.isCanceled() && !event.getEntity().level().isClientSide
                && event.getEntity() instanceof TravelerEntity traveler) {
            STATES.remove(traveler);
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        STATES.clear();
    }
}
