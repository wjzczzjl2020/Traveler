package com.traveler.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.LivingEntity;

public final class TravelerMana {
    private final TravelerEntity traveler;
    private int current;
    private int regenTicks;
    private int combatTicks;
    private int attackTicks;
    private int drainTicks;
    private int harvestTicks;
    private int ultimateTicks;

    public int soulHarvestCooldown() { return harvestTicks; }
    public int ultimateCooldown() { return ultimateTicks; }

    void startUltimate() { ultimateTicks = 300; }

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

    private static int capacity(int level) {
        return 100 + 8 * (level - 1);
    }

    public int maximum() {
        return isCaster() ? capacity(traveler.getProgression().getLevel()) : 0;
    }

    public int current() { return current; }
    public int soulDrainCooldown() { return drainTicks; }

    void initialize() {
        current = maximum();
        regenTicks = combatTicks = attackTicks = drainTicks = harvestTicks = ultimateTicks = 0;
    }

    void rescale(int oldLevel, int newLevel) {
        if (isCaster()) current = Math.round((float) current * capacity(newLevel) / capacity(oldLevel));
    }

    int routineBudget() {
        NecromancerAbility siphon = NecromancerAbility.BLOOD_SIPHON;
        return traveler.getProgression().getLevel() >= siphon.unlockLevel()
                ? Math.max(0, current - siphon.manaCost()) : current;
    }

    boolean trySpend(int amount) {
        if (traveler.level().isClientSide || !isCaster() || amount < 0 || current < amount) return false;
        current -= amount;
        return true;
    }

    void recordCombat(LivingEntity opponent) {
        if (isCaster() && traveler.getCombat().isAllowedTarget(opponent)) combatTicks = 100;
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

    boolean canAttack() { return isCaster() && attackTicks == 0; }

    void startAttack() {
        attackTicks = 36;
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
        attackTicks = Math.clamp(tag.getInt("ShadowBoltTicks"), 0, 36);
        drainTicks = Math.clamp(tag.getInt("SoulDrainTicks"), 0, NecromancerAbility.SOUL_DRAIN.cooldownSeconds() * 20);
    }
}
