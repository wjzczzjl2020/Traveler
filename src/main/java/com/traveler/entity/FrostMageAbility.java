package com.traveler.entity;

import java.util.Locale;

public enum FrostMageAbility {
    FROST_MARK(1),
    ICE_CONE(1, Kind.ACTIVE, 15, 6),
    CHILL_SPREAD(2),
    ICE_CRYSTAL_ECHO(3),
    FROST_MASTERY(4),
    FROST_TOMB(4, Kind.ACTIVE, 25, 12),
    CHILL_PENETRATION(5),
    SHATTER_AFTERMATH(6),
    ICE_LANCE(7, Kind.ACTIVE, 20, 8),
    FROST_FOCUS(8),
    FROST_CORE(9),
    BLIZZARD(10, Kind.ULTIMATE, 60, 120),
    DEEP_CHILL(11),
    ICE_SPIKES(12, Kind.ACTIVE, 25, 15),
    FREEZE_CONDUCTION(13),
    PERMAFROST_FIELD(14),
    ETERNAL_FROST_ECHO(15),
    GLACIER_SHATTER(16, Kind.ULTIMATE, 90, 180);

    public enum Kind { PASSIVE, ACTIVE, ULTIMATE }

    private final int unlockLevel;
    private final Kind kind;
    private final int manaCost;
    private final int cooldownSeconds;

    FrostMageAbility(int unlockLevel) {
        this(unlockLevel, Kind.PASSIVE, 0, 0);
    }

    FrostMageAbility(int unlockLevel, Kind kind, int manaCost, int cooldownSeconds) {
        this.unlockLevel = unlockLevel;
        this.kind = kind;
        this.manaCost = manaCost;
        this.cooldownSeconds = cooldownSeconds;
    }

    public String id() { return name().toLowerCase(Locale.ROOT); }
    public int unlockLevel() { return unlockLevel; }
    public Kind kind() { return kind; }
    public int manaCost() { return manaCost; }
    public int cooldownSeconds() { return cooldownSeconds; }
    public boolean implemented() {
        return switch (this) {
            case FROST_MARK, ICE_CONE, CHILL_SPREAD, ICE_CRYSTAL_ECHO, FROST_MASTERY, FROST_TOMB,
                    CHILL_PENETRATION, SHATTER_AFTERMATH, ICE_LANCE, FROST_FOCUS,
                    FROST_CORE, BLIZZARD, DEEP_CHILL, ICE_SPIKES,
                    FREEZE_CONDUCTION, PERMAFROST_FIELD, ETERNAL_FROST_ECHO, GLACIER_SHATTER -> true;
            default -> false;
        };
    }
}
