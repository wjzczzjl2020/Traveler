package com.traveler.entity;

import com.traveler.TravelerNetwork;
import java.util.Arrays;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import org.jetbrains.annotations.Nullable;

/**
 * Server-side companion speech selection. Each companion keeps the last picked line index per
 * category so the same line is not repeated twice in a row, plus runtime-only cooldown deadlines
 * that are intentionally not persisted and reset when the entity is reloaded.
 */
public final class TravelerSpeech {
    public enum Category {
        RECRUIT_EARLY("speech.traveler.recruit_early", 20, 0),
        RECRUIT_LATE("speech.traveler.recruit_late", 20, 0),
        RECRUIT_SUCCESS("speech.traveler.recruit_success", 20, 0),
        ELITE("speech.traveler.elite", 20, 600),
        BOSS("speech.traveler.boss", 20, 600),
        HUNGRY("speech.traveler.hungry", 20, 1200),
        REVIVE("speech.traveler.revive", 20, 0);

        public final String langKey;
        public final int lineCount;
        public final int cooldownTicks;

        Category(String langKey, int lineCount, int cooldownTicks) {
            this.langKey = langKey;
            this.lineCount = lineCount;
            this.cooldownTicks = cooldownTicks;
        }

        public String lineKey(int index) {
            return langKey + "." + index;
        }
    }

    /** Retained for readability at call sites: the owner must be online in the same dimension within this range. */
    public static final double OWNER_SPEAK_DISTANCE = 64.0;

    private final int[] lastIndex;
    private final long[] cooldownUntil;

    public TravelerSpeech() {
        int categories = Category.values().length;
        lastIndex = new int[categories];
        cooldownUntil = new long[categories];
        Arrays.fill(lastIndex, -1);
    }

    public void reset() {
        Arrays.fill(lastIndex, -1);
        Arrays.fill(cooldownUntil, 0L);
    }

    public boolean isCoolingDown(Category category, long gameTime) {
        return category.cooldownTicks > 0 && gameTime < cooldownUntil[category.ordinal()];
    }

    public int getLastIndex(Category category) {
        return lastIndex[category.ordinal()];
    }

    /** Picks a line index, avoiding the previous index when the pool has more than one line. */
    public int selectLine(Category category, RandomSource random) {
        int slot = category.ordinal();
        int count = category.lineCount;
        int pick;
        if (count <= 1) {
            pick = 0;
        } else {
            pick = random.nextInt(count - 1);
            if (lastIndex[slot] >= 0 && pick >= lastIndex[slot]) {
                pick++;
            }
        }
        lastIndex[slot] = pick;
        return pick;
    }

    /**
     * Picks a line for the companion and sends it to the target player's chat. Returns false when
     * the category is still cooling down or the target is missing.
     */
    public boolean speak(TravelerEntity speaker, @Nullable ServerPlayer target, Category category) {
        if (target == null || speaker.level().isClientSide) {
            return false;
        }
        long gameTime = speaker.level().getGameTime();
        if (isCoolingDown(category, gameTime)) {
            return false;
        }
        int pick = selectLine(category, speaker.getRandom());
        if (category.cooldownTicks > 0) {
            cooldownUntil[category.ordinal()] = gameTime + category.cooldownTicks;
        }
        TravelerNetwork.sendSpeech(target, speaker.getDisplayName().getString(), category.lineKey(pick + 1));
        return true;
    }

    /** Returns the companion's owner when online in the same dimension and within range, otherwise null. */
    @Nullable
    public static ServerPlayer nearbyOwner(TravelerEntity companion, double maxDistance) {
        if (!(companion.level() instanceof ServerLevel level)) {
            return null;
        }
        UUID ownerId = companion.ownerId().orElse(null);
        if (ownerId == null) {
            return null;
        }
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(ownerId);
        if (owner == null || owner.level() != level) {
            return null;
        }
        return owner.distanceToSqr(companion) <= maxDistance * maxDistance ? owner : null;
    }
}
