package com.traveler.client;

import com.traveler.TravelerNetwork.BrutalImpact;
import com.traveler.TravelerNetwork.BrutalSlowState;
import com.traveler.TravelerNetwork.ArmorBreakImpact;
import com.traveler.TravelerNetwork.ArmorBreakState;
import com.traveler.TravelerNetwork.RosterUpdate;
import com.traveler.TravelerNetwork.ReviveFeedback;
import com.traveler.inventory.TravelerMenu;
import net.minecraft.world.entity.player.Player;

public final class TravelerClientNetwork {
    private TravelerClientNetwork() {
    }

    public static void receiveBerserkerFeedback(com.traveler.TravelerNetwork.BerserkerFeedback payload) {
        TravelerBerserkerEffects.receiveFeedback(payload);
    }

    public static void receiveRangerArrowSegment(com.traveler.TravelerNetwork.RangerArrowSegment payload) {
        TravelerRicochetEffects.receiveSegment(payload);
    }

    public static void receiveRangerArrowImpact(com.traveler.TravelerNetwork.RangerArrowImpact payload) {
        TravelerRicochetEffects.receiveImpact(payload);
    }

    public static void receiveRangerRainArea(com.traveler.TravelerNetwork.RangerRainArea payload) {
        TravelerRicochetEffects.receiveRainArea(payload);
    }

    public static void receiveRangerHunterCharge(com.traveler.TravelerNetwork.RangerHunterCharge payload) {
        TravelerRicochetEffects.receiveHunterCharge(payload);
    }

    public static void receiveAerialMovement(com.traveler.TravelerNetwork.AerialMovement payload) {
        TravelerRicochetEffects.receiveMovement(payload);
    }

    public static void receiveBrutalImpact(BrutalImpact payload) {
        TravelerBrutalStrikeEffects.receiveImpact(payload);
    }

    public static void receiveBrutalSlow(BrutalSlowState payload) {
        TravelerBrutalStrikeEffects.receiveSlow(payload);
    }

    public static void receiveArmorBreakImpact(ArmorBreakImpact payload) {
        TravelerArmorBreakEffects.receiveImpact(payload);
    }

    public static void receiveArmorBreakState(ArmorBreakState payload) {
        TravelerArmorBreakEffects.receiveState(payload);
    }

    public static void receiveFrostState(com.traveler.TravelerNetwork.FrostState payload) {
        TravelerFrostMarks.receiveState(payload);
    }

    public static void receiveEarthshatterTakeoff(com.traveler.TravelerNetwork.EarthshatterTakeoff payload) {
        TravelerEarthshatterEffects.receiveTakeoff(payload);
    }

    public static void receiveEarthshatterImpact(com.traveler.TravelerNetwork.EarthshatterImpact payload) {
        TravelerEarthshatterEffects.receiveImpact(payload);
    }

    public static void receiveWarStompImpact(com.traveler.TravelerNetwork.WarStompImpact payload) {
        TravelerWarStompEffects.receiveImpact(payload);
    }

    public static void receiveStunState(com.traveler.TravelerNetwork.StunState payload) {
        TravelerWarStompEffects.receiveState(payload);
    }

    public static void receiveGrandmasterAttack(com.traveler.TravelerNetwork.GrandmasterAttack payload) {
        TravelerGrandmasterEffects.receiveAttack(payload);
    }

    public static void receiveRoster(Player player, RosterUpdate payload) {
        if (!(player.containerMenu instanceof TravelerMenu menu) || menu.containerId != payload.containerId()) {
            return;
        }
        if (payload.index() < 0) {
            menu.beginRosterResponse(payload.requestId(), payload.total());
        } else if (payload.entry() != null) {
            menu.receiveRosterEntry(payload.requestId(), payload.index(), payload.entry());
        }
    }

    public static void receiveSpeech(Player player, com.traveler.TravelerNetwork.SpeechMessage payload) {
        if (player == null) {
            return;
        }
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable("chat.traveler.speech",
                payload.speaker(), net.minecraft.network.chat.Component.translatable(payload.lineKey())), false);
    }

    public static void receiveReviveFeedback(Player player, ReviveFeedback payload) {
        if (player.containerMenu instanceof TravelerMenu menu && menu.containerId == payload.containerId()
                && menu.isRosterRequest(payload.requestId())
                && net.minecraft.client.Minecraft.getInstance().screen instanceof TravelerScreen screen) {
            screen.showReviveResult(payload.success());
        }
    }
}
