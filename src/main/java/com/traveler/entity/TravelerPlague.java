package com.traveler.entity;

import com.traveler.TravelerMod;
import com.traveler.TravelerRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingHealEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid = TravelerMod.MOD_ID)
public final class TravelerPlague extends MobEffect {
    private static final String DECAY = "traveler:decay";
    private static final String AFFINITY = "traveler:blood_affinity";

    public TravelerPlague() {
        super(MobEffectCategory.HARMFUL, 0x748A39);
    }

    public static boolean isDecayed(LivingEntity target) {
        return target.hasEffect(TravelerRegistries.DECAY);
    }

    private static boolean valid(TravelerEntity caster, LivingEntity target) {
        return caster.level() instanceof ServerLevel && caster.isAlive() && caster.isRecruited()
                && caster.mana().isCaster() && caster.getProgression().getLevel() >= NecromancerAbility.PLAGUE_SWARM.unlockLevel()
                && caster.getCombat().canAffectWithSkill(target) && !TravelerRoster.isStaleDeployment(caster);
    }

    public static void apply(TravelerEntity caster, LivingEntity target) {
        apply(caster, target, caster.mana().spellPower());
    }

    private static void apply(TravelerEntity caster, LivingEntity target, float power) {
        if (!valid(caster, target)) return;
        int duration = caster.getProgression().getLevel() >= NecromancerAbility.SPREADING_DEATH.unlockLevel() ? 160 : 120;
        boolean fresh = !isDecayed(target);
        target.addEffect(new MobEffectInstance(TravelerRegistries.DECAY, duration, 0, false, false, true), caster);
        if (!isDecayed(target)) return;

        CompoundTag data = target.getPersistentData();
        CompoundTag state = fresh ? new CompoundTag() : data.getCompound(DECAY);
        ListTag sources = state.getList("Sources", Tag.TAG_COMPOUND);
        CompoundTag source = null;
        for (int i = 0; i < sources.size(); i++) {
            CompoundTag entry = sources.getCompound(i);
            if (caster.getUUID().equals(entry.getUUID("Source"))) {
                source = entry;
                break;
            }
        }
        if (source == null) {
            source = new CompoundTag();
            source.putUUID("Source", caster.getUUID());
            sources.add(source);
            state.put("Sources", sources);
        }
        source.putFloat("Damage", power * 0.20F);
        source.putInt("Ticks", duration);
        data.put(DECAY, state);
    }

    @SubscribeEvent
    public static void beforeTick(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof LivingEntity target) || !(target.level() instanceof ServerLevel level)) return;
        CompoundTag data = target.getPersistentData();
        if (!data.contains(DECAY)) return;
        if (!target.isAlive() || !isDecayed(target)) {
            data.remove(DECAY);
            return;
        }
        CompoundTag state = data.getCompound(DECAY);
        ListTag sources = state.getList("Sources", Tag.TAG_COMPOUND);
        TravelerEntity caster = null;
        float strongest = 0;
        int winner = -1;
        for (int i = 0; i < sources.size();) {
            CompoundTag entry = sources.getCompound(i);
            int ticks = entry.getInt("Ticks");
            if (ticks <= 0 || !(level.getEntity(entry.getUUID("Source")) instanceof TravelerEntity current)
                    || !valid(current, target)) {
                sources.remove(i);
                continue;
            }
            entry.putInt("Ticks", ticks - 1);
            if (caster == null || entry.getFloat("Damage") > strongest) {
                caster = current;
                strongest = entry.getFloat("Damage");
                winner = i;
            }
            i++;
        }
        if (caster == null) {
            target.removeEffect(TravelerRegistries.DECAY);
            data.remove(DECAY);
            return;
        }
        // Keep the incumbent first so equal damage never transfers leech credit.
        if (winner > 0) sources.add(0, sources.remove(winner));
        // Pulse before vanilla expires the effect, including tick 120 or 160.
        int elapsed = state.getInt("Elapsed") + 1;
        state.putInt("Elapsed", elapsed % 20);
        if (elapsed == 20) damage(caster, target, strongest);
    }

    @SubscribeEvent
    public static void reduceOutgoingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getSource().getEntity() instanceof LivingEntity attacker)
                || !(attacker.level() instanceof ServerLevel level) || !isDecayed(attacker)) return;
        ListTag sources = attacker.getPersistentData().getCompound(DECAY).getList("Sources", Tag.TAG_COMPOUND);
        for (int i = 0; i < sources.size(); i++) {
            CompoundTag entry = sources.getCompound(i);
            if (entry.getInt("Ticks") > 0 && level.getEntity(entry.getUUID("Source")) instanceof TravelerEntity caster
                    && caster.getProgression().getLevel() >= NecromancerAbility.SEPSIS.unlockLevel() && valid(caster, attacker)) {
                event.setAmount(event.getAmount() * (TravelerExperience.isBoss(attacker) ? 0.925F : 0.85F));
                return;
            }
        }
    }

    @SubscribeEvent
    public static void reduceHealing(LivingHealEvent event) {
        LivingEntity target = event.getEntity();
        if (target.level() instanceof ServerLevel && isDecayed(target) && event.getAmount() > 0.0F) {
            event.setAmount(event.getAmount() * (TravelerExperience.isBoss(target) ? 0.85F : 0.50F));
        }
    }

    public static boolean bite(TravelerEntity caster, LivingEntity target) {
        return valid(caster, target) && damage(caster, target, caster.mana().spellPower() * 0.30F);
    }

    static boolean rainDrop(TravelerEntity caster, LivingEntity target, float power) {
        if (!valid(caster, target) || !damage(caster, target, power * 0.60F)) return false;
        if (target.isAlive()) apply(caster, target, power);
        return true;
    }

    private static boolean damage(TravelerEntity caster, LivingEntity target, float amount) {
        float health = target.getHealth();
        float absorption = target.getAbsorptionAmount();
        if (!pulse(caster, target, amount)) return false;
        float lost = health - target.getHealth();
        if (lost > 0.0F) leech(caster, lost, Float.MAX_VALUE);
        return lost > 0.0F || target.getAbsorptionAmount() < absorption;
    }

    static boolean pulse(TravelerEntity caster, LivingEntity target, float amount) {
        int cooldown = target.invulnerableTime;
        float previous = target.lastHurt;
        // Independent pulses must neither inherit nor replace the previous attack's cooldown and threshold.
        try {
            target.invulnerableTime = 0;
            return target.hurt(caster.damageSources().indirectMagic(null, caster), amount);
        } finally {
            target.invulnerableTime = cooldown;
            target.lastHurt = previous;
        }
    }

    static void leech(TravelerEntity caster, float lost, float budget) {
        if (!caster.isAlive() || caster.getHealth() >= caster.getMaxHealth()
                || caster.getProgression().getLevel() < NecromancerAbility.BLOOD_AFFINITY.unlockLevel()) return;
        long now = caster.level().getGameTime();
        ListTag heals = caster.getPersistentData().getList(AFFINITY, Tag.TAG_COMPOUND);
        float remaining = caster.getMaxHealth() * 0.02F;
        for (int i = heals.size() - 1; i >= 0; i--) {
            CompoundTag heal = heals.getCompound(i);
            if (now - heal.getLong("Tick") >= 20) heals.remove(i);
            else remaining -= heal.getFloat("Amount");
        }
        if (remaining <= 0.0F || budget <= 0.0F) return;
        float before = caster.getHealth();
        caster.heal(Math.min(budget, Math.min(remaining, lost * 0.08F)));
        float gained = caster.getHealth() - before;
        if (gained <= 0.0F) return;
        CompoundTag entry;
        if (!heals.isEmpty() && heals.getCompound(heals.size() - 1).getLong("Tick") == now) {
            entry = heals.getCompound(heals.size() - 1);
        } else {
            entry = new CompoundTag();
            entry.putLong("Tick", now);
            heals.add(entry);
        }
        entry.putFloat("Amount", entry.getFloat("Amount") + gained);
        caster.getPersistentData().put(AFFINITY, heals);
    }
}
