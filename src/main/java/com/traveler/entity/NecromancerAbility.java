package com.traveler.entity;

import java.util.Locale;

public enum NecromancerAbility {
    UNDEAD_SERVANTS(1, Kind.ACTIVE, 6, 20),
    UNDEAD_PACT(1),
    SOUL_DRAIN(2, Kind.PASSIVE, 0, 2),
    BONE_ARMOR(3),
    PLAGUE_SWARM(4, Kind.ACTIVE, 20, 10),
    BLOOD_AFFINITY(4),
    CARRION_BAIT(5),
    SPREADING_DEATH(6),
    BLOOD_SIPHON(7, Kind.ACTIVE, 20, 12),
    UNDEAD_ELITE(8),
    BLOOD_RESONANCE(9),
    BLOOD_RAIN(10, Kind.ULTIMATE, 60, 120),
    SOUL_HARVEST(11, Kind.PASSIVE, 0, 2),
    BONE_PRISON(12, Kind.ACTIVE, 30, 18),
    IMMORTAL_LEGION(13),
    SEPSIS(14),
    NETHER_COMMANDER(15),
    RETURN_OF_THE_DEAD(16, Kind.ULTIMATE, 80, 180);

    public enum Kind { PASSIVE, ACTIVE, ULTIMATE }

    private final int unlockLevel;
    private final Kind kind;
    private final int manaCost;
    private final int cooldownSeconds;

    NecromancerAbility(int unlockLevel) {
        this(unlockLevel, Kind.PASSIVE, 0, 0);
    }

    NecromancerAbility(int unlockLevel, Kind kind, int manaCost, int cooldownSeconds) {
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
        return true;
    }
}
