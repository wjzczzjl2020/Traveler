package com.traveler.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;

public final class TravelerMana {
    public static final int ATTACK_INTERVAL_TICKS = 30;

    private final TravelerEntity traveler;
    private int current;
    private int regenTicks;
    private int combatTicks;
    private int attackTicks;
    private int drainTicks;
    private int harvestTicks;
    private int ultimateTicks;
    private int iceConeTicks;
    private int frostTombTicks;
    private int iceLanceTicks;
    private int blizzardTicks;
    private int iceSpikesTicks;
    private int glacierTicks;

    public int soulHarvestCooldown() { return harvestTicks; }
    public int ultimateCooldown() { return ultimateTicks; }
    public int iceConeCooldown() { return iceConeTicks; }
    public int frostTombCooldown() { return frostTombTicks; }
    public int iceLanceCooldown() { return iceLanceTicks; }
    public int blizzardCooldown() { return blizzardTicks; }
    public int iceSpikesCooldown() { return iceSpikesTicks; }
    public int glacierCooldown() { return glacierTicks; }

    void startUltimate() { ultimateTicks = 300; }

    void startIceCone(int cooldownTicks) {
        iceConeTicks = cooldownTicks;
        combatTicks = 100;
    }

    void startFrostTomb() {
        frostTombTicks = FrostMageAbility.FROST_TOMB.cooldownSeconds() * 20;
        combatTicks = 100;
    }

    void startIceLance() {
        iceLanceTicks = FrostMageAbility.ICE_LANCE.cooldownSeconds() * 20;
        combatTicks = 100;
    }

    void startBlizzard() {
        blizzardTicks = FrostMageAbility.BLIZZARD.cooldownSeconds() * 20;
        ultimateTicks = 300;
        combatTicks = 100;
    }

    void startIceSpikes() {
        iceSpikesTicks = FrostMageAbility.ICE_SPIKES.cooldownSeconds() * 20;
        combatTicks = 100;
    }

    void startGlacier() {
        glacierTicks = FrostMageAbility.GLACIER_SHATTER.cooldownSeconds() * 20;
        ultimateTicks = 300;
        combatTicks = 100;
    }

    void onSoulHarvest() {
        if (harvestTicks != 0 || !traveler.isAlive() || !isCaster()
                || traveler.getProgression().getLevel() < NecromancerAbility.SOUL_HARVEST.unlockLevel()) return;
        current = Math.min(maximum(), current + 5);
        harvestTicks = NecromancerAbility.SOUL_HARVEST.cooldownSeconds() * 20;
    }

    TravelerMana(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    boolean isCaster() {
        return traveler.getProgression().getProfession() == TravelerProgression.Profession.NECROMANCER;
    }

    boolean isNecromancer() {
        return isCaster();
    }

    boolean isMage() {
        TravelerProgression.Profession profession = traveler.getProgression().getProfession();
        return profession == TravelerProgression.Profession.NECROMANCER
                || profession == TravelerProgression.Profession.FROST_MAGE;
    }

    private static int capacity(int level) {
        return 100 + 8 * (level - 1);
    }

    public int maximum() {
        return isMage() ? capacity(traveler.getProgression().getLevel()) : 0;
    }

    public int current() { return current; }
    public int soulDrainCooldown() { return drainTicks; }

    void initialize() {
        current = maximum();
        regenTicks = combatTicks = attackTicks = drainTicks = harvestTicks = ultimateTicks = 0;
        iceConeTicks = frostTombTicks = iceLanceTicks = blizzardTicks = iceSpikesTicks = glacierTicks = 0;
    }

    void rescale(int oldLevel, int newLevel) {
        if (isMage()) current = Math.round((float) current * capacity(newLevel) / capacity(oldLevel));
    }

    int routineBudget() {
        NecromancerAbility siphon = NecromancerAbility.BLOOD_SIPHON;
        return traveler.getProgression().getLevel() >= siphon.unlockLevel()
                ? Math.max(0, current - siphon.manaCost()) : current;
    }

    boolean trySpend(int amount) {
        if (traveler.level().isClientSide || !isMage() || amount < 0 || current < amount) return false;
        current -= amount;
        return true;
    }

    void recordCombat(LivingEntity opponent) {
        if (isMage() && traveler.getCombat().isAllowedTarget(opponent)) combatTicks = 100;
    }

    public boolean inCombat() {
        LivingEntity target = traveler.getTarget();
        return combatTicks > 0 || traveler.isSkillCasting()
                || target != null && traveler.getCombat().canEngage(target);
    }

    void tick() {
        if (attackTicks > 0) attackTicks--;
        if (drainTicks > 0) drainTicks--;
        if (harvestTicks > 0) harvestTicks--;
        if (ultimateTicks > 0) ultimateTicks--;
        if (iceConeTicks > 0) iceConeTicks--;
        if (frostTombTicks > 0) frostTombTicks--;
        if (iceLanceTicks > 0) iceLanceTicks--;
        if (blizzardTicks > 0) blizzardTicks--;
        if (iceSpikesTicks > 0) iceSpikesTicks--;
        if (glacierTicks > 0) glacierTicks--;
        LivingEntity target = traveler.getTarget();
        if (traveler.isSkillCasting() || target != null && traveler.getCombat().canEngage(target)) {
            combatTicks = 100;
        } else if (combatTicks > 0) {
            combatTicks--;
        }
        if (++regenTicks >= 20) {
            regenTicks = 0;
            current = Math.min(maximum(), current + (combatTicks > 0 ? 2 : 8));
        }
    }

    float spellPower() {
        return 4.0F + 0.4F * (traveler.getProgression().getLevel() - 1);
    }

    boolean canAttack() { return isMage() && attackTicks == 0; }

    void startAttack() {
        attackTicks = ATTACK_INTERVAL_TICKS;
        combatTicks = 100;
    }

    void onShadowHit(int castLevel) {
        NecromancerAbility drain = NecromancerAbility.SOUL_DRAIN;
        if (castLevel >= drain.unlockLevel() && drainTicks == 0 && traveler.isAlive()) {
            current = Math.min(maximum(), current + 2);
            drainTicks = drain.cooldownSeconds() * 20;
        }
    }

    CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("Current", current);
        tag.putInt("RegenTicks", regenTicks);
        tag.putInt("CombatTicks", combatTicks);
        tag.putInt("ShadowBoltTicks", attackTicks);
        tag.putInt("IceConeTicks", iceConeTicks);
        tag.putInt("FrostTombTicks", frostTombTicks);
        tag.putInt("IceLanceTicks", iceLanceTicks);
        tag.putInt("BlizzardTicks", blizzardTicks);
        tag.putInt("IceSpikesTicks", iceSpikesTicks);
        tag.putInt("GlacierTicks", glacierTicks);
        tag.putInt("RainTicks", traveler.getRainCooldown());
        tag.putInt("PrisonTicks", traveler.getPrisonCooldown());
        tag.putInt("ReturnTicks", traveler.returnTicks());
        tag.putInt("UltimateTicks", ultimateTicks);
        tag.putInt("HarvestTicks", harvestTicks);
        tag.putInt("SiphonTicks", traveler.getSiphonCooldown());
        tag.putInt("SwarmTicks", traveler.swarm().cooldown());
        tag.putInt("SoulDrainTicks", drainTicks);
        return tag;
    }

    void load(CompoundTag tag) {
        traveler.rain().load(tag.getInt("RainTicks"));
        traveler.deadReturn().load(tag.getInt("ReturnTicks"));
        traveler.prison().load(tag.getInt("PrisonTicks"));
        ultimateTicks = Math.clamp(tag.getInt("UltimateTicks"), 0, 300);
        harvestTicks = Math.clamp(tag.getInt("HarvestTicks"), 0, NecromancerAbility.SOUL_HARVEST.cooldownSeconds() * 20);
        traveler.siphon().load(tag.getInt("SiphonTicks"));
        traveler.swarm().load(tag.getInt("SwarmTicks"));
        current = Math.clamp(tag.getInt("Current"), 0, maximum());
        regenTicks = Math.clamp(tag.getInt("RegenTicks"), 0, 19);
        combatTicks = Math.clamp(tag.getInt("CombatTicks"), 0, 100);
        attackTicks = Math.clamp(tag.getInt("ShadowBoltTicks"), 0, ATTACK_INTERVAL_TICKS);
        iceConeTicks = Math.clamp(tag.getInt("IceConeTicks"), 0, FrostMageAbility.ICE_CONE.cooldownSeconds() * 20);
        frostTombTicks = Math.clamp(tag.getInt("FrostTombTicks"), 0, FrostMageAbility.FROST_TOMB.cooldownSeconds() * 20);
        iceLanceTicks = Math.clamp(tag.getInt("IceLanceTicks"), 0, FrostMageAbility.ICE_LANCE.cooldownSeconds() * 20);
        blizzardTicks = Math.clamp(tag.getInt("BlizzardTicks"), 0, FrostMageAbility.BLIZZARD.cooldownSeconds() * 20);
        iceSpikesTicks = Math.clamp(tag.getInt("IceSpikesTicks"), 0, FrostMageAbility.ICE_SPIKES.cooldownSeconds() * 20);
        glacierTicks = Math.clamp(tag.getInt("GlacierTicks"), 0, FrostMageAbility.GLACIER_SHATTER.cooldownSeconds() * 20);
        drainTicks = Math.clamp(tag.getInt("SoulDrainTicks"), 0, NecromancerAbility.SOUL_DRAIN.cooldownSeconds() * 20);
    }
}
