package com.traveler.entity;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

public final class TravelerProgression {
    public enum Profession {
        NONE("none"), WARRIOR("warrior"), BERSERKER("berserker"), RANGER("ranger"),
        FARMER("farmer"), FISHER("fisher"), LUMBERJACK("lumberjack"), RANCHER("rancher"), CHEF("chef"),
        NECROMANCER("necromancer"), FROST_MAGE("frost_mage"), BLACKSMITH("blacksmith"), ALCHEMIST("alchemist");

        private final String id;

        Profession(String id) {
            this.id = id;
        }

        public String id() {
            return id;
        }

        public boolean isCombatProfession() {
            return this == WARRIOR || this == BERSERKER || this == RANGER || this == NECROMANCER
                    || this == FROST_MAGE;
        }

        /** 炼金术师是带等级成长的生活职业：既参与工作区轮转，也按经验升级。 */
        public boolean isLifeProfession() {
            return this == FARMER || this == FISHER || this == LUMBERJACK || this == RANCHER || this == CHEF
                    || this == BLACKSMITH || this == ALCHEMIST;
        }

        public static Profession fromId(String id) {
            for (Profession value : values()) {
                if (value.id.equals(id)) {
                    return value;
                }
            }
            return NONE;
        }
    }

    public enum BerserkerAbility {
        DUAL_BLADE("dual_blade", 1, 0),
        CROSS_CUT("cross_cut", 1, 120),
        BLOOD_STEP("blood_step", 2, 0),
        BOLD_BODY("bold_body", 3, 0),
        BLOODTHIRST("bloodthirst", 4, 0),
        CHARGE("charge", 4, 200),
        ALTERNATING_ASSAULT("alternating_assault", 5, 0),
        BATTLE_HARDENED("battle_hardened", 6, 0),
        WARCRY("warcry", 7, 300),
        HOLD_THE_LINE("hold_the_line", 8, 0),
        UNYIELDING("unyielding", 9, 0),
        RAGNAROK("ragnarok", 10, 2400),
        RETALIATION("retaliation", 11, 0),
        BLOOD_HEAVY("blood_heavy", 12, 320),
        KILLING_TIME("killing_time", 13, 0),
        PURSUIT("pursuit", 14, 0),
        LAST_STAND("last_stand", 15, 0),
        BLOOD_DANCE("blood_dance", 16, 3600);

        private final String id;
        private final int unlockLevel;
        private final int cooldownTicks;

        BerserkerAbility(String id, int unlockLevel, int cooldownTicks) {
            this.id = id;
            this.unlockLevel = unlockLevel;
            this.cooldownTicks = cooldownTicks;
        }

        public String id() {
            return id;
        }

        public int unlockLevel() {
            return unlockLevel;
        }

        public boolean isActive() {
            return cooldownTicks > 0;
        }

        public int cooldownTicks() {
            return cooldownTicks;
        }

        public boolean allowsMounted() {
            return this != CHARGE && this != BLOOD_DANCE;
        }

        public boolean isImplemented() {
            return true;
        }
    }

    public static final int MAX_PROFESSION_LEVEL = 16;
    // 炼金术师被动节点与喷溅药水投掷冷却（1级12秒、5级10秒、16级8秒）。
    public static final int ALCHEMY_THROW_COOLDOWN_BASE_TICKS = 400;
    public static final int ALCHEMY_THROW_COOLDOWN_TICKS = 240;
    public static final int ALCHEMY_THROW_COOLDOWN_RANK_2 = 200;
    public static final int ALCHEMY_THROW_COOLDOWN_RANK_3 = 160;
    public static final int ALCHEMY_SPEED_UNLOCK_LEVEL = 5;
    public static final int ALCHEMY_STRENGTH_UNLOCK_LEVEL = 10;
    public static final int ALCHEMY_EFFICIENCY_UNLOCK_LEVEL = 10;
    public static final int ALCHEMY_MASTERY_UNLOCK_LEVEL = 16;
    public static final double ALCHEMY_MASTERY_DURATION_MULTIPLIER = 1.3;
    public static final double ALCHEMY_EFFICIENCY_BREW_TIME_MULTIPLIER = 0.8;
    public static final int ALCHEMY_EFFICIENCY_BOTTLING_YIELD = 3;
    public static final ResourceLocation POTION_HEALING = ResourceLocation.withDefaultNamespace("healing");
    public static final ResourceLocation POTION_REGENERATION = ResourceLocation.withDefaultNamespace("regeneration");
    public static final ResourceLocation POTION_SWIFTNESS = ResourceLocation.withDefaultNamespace("swiftness");
    public static final ResourceLocation POTION_FIRE_RESISTANCE = ResourceLocation.withDefaultNamespace("fire_resistance");
    public static final ResourceLocation POTION_STRENGTH = ResourceLocation.withDefaultNamespace("strength");
    /** 炼金携带清单允许登记的五种正面喷溅药水终品，按界面显示顺序排列。 */
    public static final List<ResourceLocation> ALCHEMY_POTION_SERIES = List.of(
            POTION_HEALING, POTION_REGENERATION, POTION_SWIFTNESS, POTION_FIRE_RESISTANCE, POTION_STRENGTH);
    private static final int[] EXPERIENCE_TO_NEXT_LEVEL = {
        100, 200, 220, 240, 260, 280, 300, 320, 340, 360, 380, 400, 420, 440, 460
    };
    private static final int REPAIR_PER_EXPERIENCE = 3;
    private static final int MENDING_REPAIR_PER_EXPERIENCE = 6;
    private static final ResourceLocation BERSERKER_TRAINING = ResourceLocation.fromNamespaceAndPath("traveler", "berserker_training");
    private static final ResourceLocation BOLD_BODY_HEALTH = ResourceLocation.fromNamespaceAndPath("traveler", "bold_body_health");
    private static final ResourceLocation COMBAT_TRAINING = ResourceLocation.fromNamespaceAndPath("traveler", "combat_training");
    private static final ResourceLocation MARCHING_STEP = ResourceLocation.fromNamespaceAndPath("traveler", "marching_step");
    private static final ResourceLocation ROBUST_HEALTH = ResourceLocation.fromNamespaceAndPath("traveler", "robust_health");
    private static final ResourceLocation ROBUST_KNOCKBACK = ResourceLocation.fromNamespaceAndPath("traveler", "robust_knockback");
    private static final ResourceLocation WARRIOR_SPECIALIZATION = ResourceLocation.fromNamespaceAndPath("traveler", "warrior_specialization");
    private static final ResourceLocation MELEE_MASTERY = ResourceLocation.fromNamespaceAndPath("traveler", "melee_mastery");
    private static final ResourceLocation ADVANCED_MELEE_MASTERY = ResourceLocation.fromNamespaceAndPath("traveler", "advanced_melee_mastery");
    private static final ResourceLocation LIGHTNING_STRIKE = ResourceLocation.fromNamespaceAndPath("traveler", "lightning_strike");
    private static final ResourceLocation ARMOR_SPECIALIZATION = ResourceLocation.fromNamespaceAndPath("traveler", "armor_specialization");
    private static final ResourceLocation ARMOR_SPECIALIZATION_TOUGHNESS = ResourceLocation.fromNamespaceAndPath("traveler", "armor_specialization_toughness");
    private static final EquipmentSlot[] REPAIR_SLOTS = {
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
        EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };
    private final TravelerEntity traveler;
    private CompoundTag savedData = new CompoundTag();
    private String professionId = Profession.NONE.id();
    private int level = 1;
    private int experience;
    private boolean blacksmithHammerGranted;

    public TravelerProgression(TravelerEntity traveler) {
        this.traveler = traveler;
    }

    public void load(CompoundTag tag) {
        savedData = tag.copy();
        professionId = tag.contains("Profession", Tag.TAG_STRING) ? tag.getString("Profession") : Profession.NONE.id();
        blacksmithHammerGranted = tag.getBoolean("BlacksmithHammerGranted");
        level = 1;
        experience = 0;
        if (hasLevelProgression()) {
            level = Math.clamp(tag.getInt("Level"), 1, MAX_PROFESSION_LEVEL);
            experience = Math.max(0, tag.getInt("Experience"));
            normalizeExperience();
        }
        refreshAttributes(false);
    }

    public CompoundTag save() {
        CompoundTag tag = savedData.copy();
        if (professionId.equals(Profession.NONE.id()) || hasLevelProgression() || getProfession().isLifeProfession()) {
            tag.putString("Profession", professionId);
            tag.putInt("Level", level);
            tag.putInt("Experience", experience);
        }
        if (blacksmithHammerGranted) {
            tag.putBoolean("BlacksmithHammerGranted", true);
        }
        return tag;
    }

    public boolean becomeProfession(Profession profession) {
        if (traveler.level().isClientSide || !traveler.isRecruited() || !traveler.isAlive()
                || !professionId.equals(Profession.NONE.id())
                || !profession.isCombatProfession() && !profession.isLifeProfession()) {
            return false;
        }
        professionId = profession.id();
        level = 1;
        experience = 0;
        traveler.mana().initialize();
        traveler.getCombat().clearTargets();
        refreshAttributes(true);
        if (profession == Profession.BLACKSMITH) {
            giveBlacksmithHammer();
        }
        return true;
    }

    /** 旧存档中的铁匠在读档后补发一次铁匠锤；已发放过的存档不重复补发。 */
    public void ensureBlacksmithHammer() {
        if (traveler.level().isClientSide || getProfession() != Profession.BLACKSMITH
                || blacksmithHammerGranted) return;
        giveBlacksmithHammer();
    }

    private void giveBlacksmithHammer() {
        blacksmithHammerGranted = true;
        ItemStack hammer = new ItemStack(com.traveler.TravelerRegistries.BLACKSMITH_HAMMER.get());
        ItemStack main = traveler.getMainHandItem();
        if (com.traveler.worksite.TravelerWorkInventory.isBlacksmithHammer(main)) return;
        for (int slot = 0; slot < traveler.getSupplies().getContainerSize(); slot++) {
            ItemStack stack = traveler.getSupplies().getItem(slot);
            if (!com.traveler.worksite.TravelerWorkInventory.isBlacksmithHammer(stack)) continue;
            ItemStack existing = stack.split(1);
            traveler.getSupplies().setItem(slot, main);
            traveler.getSupplies().setChanged();
            traveler.setItemSlot(EquipmentSlot.MAINHAND, existing);
            return;
        }
        if (!main.isEmpty()) {
            ItemStack remainder = traveler.getSupplies().addItem(main.copy());
            if (!remainder.isEmpty()) traveler.spawnAtLocation(remainder);
            traveler.getSupplies().setChanged();
        }
        traveler.setItemSlot(EquipmentSlot.MAINHAND, hammer);
    }

    public boolean setProfessionLevel(int targetLevel) {
        if (traveler.level().isClientSide || !traveler.isRecruited() || !traveler.isAlive()
                || !hasLevelProgression()) {
            return false;
        }
        int oldLevel = level;
        level = Math.clamp(targetLevel, 1, MAX_PROFESSION_LEVEL);
        experience = 0;
        if (level != oldLevel) {
            traveler.mana().rescale(oldLevel, level);
        }
        refreshAttributes(true);
        return true;
    }

    public void awardCombatExperience(int amount) {
        if (traveler.level().isClientSide || !traveler.isRecruited() || !traveler.isAlive() || amount <= 0) {
            return;
        }
        if (hasLevelProgression() && level < MAX_PROFESSION_LEVEL) {
            int oldLevel = level;
            experience = (int) Math.min(Integer.MAX_VALUE, (long) experience + amount);
            normalizeExperience();
            if (level != oldLevel) {
                traveler.mana().rescale(oldLevel, level);
                refreshAttributes(true);
                if (traveler.level() instanceof ServerLevel serverLevel) {
                    ServerPlayer owner = traveler.ownerId()
                            .map(uuid -> serverLevel.getServer().getPlayerList().getPlayer(uuid)).orElse(null);
                    if (owner != null) {
                        owner.sendSystemMessage(Component.translatable("message.traveler.level.up",
                                traveler.getDisplayName(), level,
                                Component.translatable("gui.traveler.profession." + getProfession().id()))
                                .withStyle(ChatFormatting.GOLD));
                    }
                }
            }
        }
        repairEquipment(amount);
    }

    private void normalizeExperience() {
        while (level < MAX_PROFESSION_LEVEL && experience >= getNextLevelExperience()) {
            experience -= getNextLevelExperience();
            level++;
        }
        if (level >= MAX_PROFESSION_LEVEL) {
            experience = 0;
        }
    }

    private void refreshAttributes(boolean preserveRatio) {
        if (traveler.level().isClientSide) {
            return;
        }
        AttributeInstance health = traveler.getAttribute(Attributes.MAX_HEALTH);
        float currentHealth = traveler.getHealth();
        float previousMaximum = traveler.getMaxHealth();
        double professionHealth = 20.0 + (level - 1) * switch (getProfession()) {
            case BERSERKER -> 4.0;
            case WARRIOR -> 3.0;
            case NECROMANCER -> 2.0;
            case FROST_MAGE -> 2.0;
            case ALCHEMIST -> 1.0;
            default -> 0.0;
        };
        health.setBaseValue(professionHealth);
        updateModifier(health, BOLD_BODY_HEALTH, isBerserker(3) ? 0.2 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        AttributeInstance attack = traveler.getAttribute(Attributes.ATTACK_DAMAGE);
        AttributeInstance speed = traveler.getAttribute(Attributes.MOVEMENT_SPEED);
        AttributeInstance attackSpeed = traveler.getAttribute(Attributes.ATTACK_SPEED);
        AttributeInstance resistance = traveler.getAttribute(Attributes.KNOCKBACK_RESISTANCE);
        updateModifier(attack, COMBAT_TRAINING, isWarrior(1) ? 1.0 : 0.0, Operation.ADD_VALUE);
        updateModifier(attack, BERSERKER_TRAINING, isBerserker(1) ? 1.0 + (level - 1) * 0.4 : 0.0, Operation.ADD_VALUE);
        updateModifier(speed, MARCHING_STEP, isWarrior(2) ? 0.1 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        double robustBonus = isWarrior(3) ? professionHealth * 0.2 : 0.0;
        if (isWarrior(16)) {
            robustBonus = Math.ceil((professionHealth + robustBonus) / 10.0) * 10.0 - professionHealth;
        }
        updateModifier(health, ROBUST_HEALTH, robustBonus, Operation.ADD_VALUE);
        updateModifier(resistance, ROBUST_KNOCKBACK, isWarrior(3) ? 0.3 : 0.0, Operation.ADD_VALUE);
        updateModifier(attack, WARRIOR_SPECIALIZATION, isWarrior(4) ? 2.0 : 0.0, Operation.ADD_VALUE);
        updateModifier(attack, MELEE_MASTERY, isWarrior(11) ? 2.0 : 0.0, Operation.ADD_VALUE);
        updateModifier(attack, ADVANCED_MELEE_MASTERY, isWarrior(15) ? 2.0 : 0.0, Operation.ADD_VALUE);
        updateModifier(attackSpeed, LIGHTNING_STRIKE, isWarrior(5) ? 0.1 : 0.0, Operation.ADD_MULTIPLIED_TOTAL);
        refreshArmorSpecialization();
        traveler.setHealth(preserveRatio && previousMaximum > 0.0F
                ? currentHealth / previousMaximum * traveler.getMaxHealth() : currentHealth);
    }

    public void refreshArmorSpecialization() {
        if (traveler.level().isClientSide) {
            return;
        }
        AttributeInstance armor = traveler.getAttribute(Attributes.ARMOR);
        double baseline = isWarrior(6) ? armorWithoutSpecialization(armor) : 0.0;
        double armorBonus = baseline >= 20.0 ? 6.0 : baseline >= 10.0 ? 3.0 : 0.0;
        updateModifier(armor, ARMOR_SPECIALIZATION, armorBonus, Operation.ADD_VALUE);
        updateModifier(traveler.getAttribute(Attributes.ARMOR_TOUGHNESS), ARMOR_SPECIALIZATION_TOUGHNESS,
                baseline >= 20.0 ? 2.0 : 0.0, Operation.ADD_VALUE);
    }

    private static double armorWithoutSpecialization(AttributeInstance armor) {
        var modifiers = armor.getModifiers();
        double base = armor.getBaseValue();
        for (AttributeModifier modifier : modifiers) {
            if (!modifier.id().equals(ARMOR_SPECIALIZATION) && modifier.operation() == Operation.ADD_VALUE) {
                base += modifier.amount();
            }
        }
        double value = base;
        for (AttributeModifier modifier : modifiers) {
            if (!modifier.id().equals(ARMOR_SPECIALIZATION) && modifier.operation() == Operation.ADD_MULTIPLIED_BASE) {
                value += base * modifier.amount();
            }
        }
        for (AttributeModifier modifier : modifiers) {
            if (!modifier.id().equals(ARMOR_SPECIALIZATION) && modifier.operation() == Operation.ADD_MULTIPLIED_TOTAL) {
                value *= 1.0 + modifier.amount();
            }
        }
        return armor.getAttribute().value().sanitizeValue(value);
    }

    private static void updateModifier(AttributeInstance attribute, ResourceLocation id, double amount, Operation operation) {
        AttributeModifier current = attribute.getModifier(id);
        if (amount == 0.0) {
            if (current != null) {
                attribute.removeModifier(id);
            }
        } else if (current == null || current.amount() != amount || current.operation() != operation) {
            if (current != null) {
                attribute.removeModifier(id);
            }
            attribute.addTransientModifier(new AttributeModifier(id, amount, operation));
        }
    }

    public boolean isWarrior(int requiredLevel) {
        return getProfession() == Profession.WARRIOR && level >= requiredLevel;
    }

    public boolean isRanger() {
        return getProfession() == Profession.RANGER;
    }

    public boolean isBerserker(int requiredLevel) {
        return getProfession() == Profession.BERSERKER && level >= requiredLevel;
    }

    public boolean isFrostMage() {
        return getProfession() == Profession.FROST_MAGE;
    }

    public boolean isFrostMage(int requiredLevel) {
        return isFrostMage() && level >= requiredLevel;
    }

    public boolean hasLevelProgression() {
        return getProfession().isCombatProfession() || getProfession() == Profession.ALCHEMIST;
    }

    public boolean isAlchemist() {
        return getProfession() == Profession.ALCHEMIST;
    }

    public boolean isAlchemist(int requiredLevel) {
        return isAlchemist() && level >= requiredLevel;
    }

    /** 药水系列（如 healing）的解锁等级；非炼金清单内的药水返回 0。 */
    public static int alchemyPotionUnlockLevel(ResourceLocation potion) {
        if (POTION_HEALING.equals(potion) || POTION_REGENERATION.equals(potion)) return 1;
        if (POTION_SWIFTNESS.equals(potion) || POTION_FIRE_RESISTANCE.equals(potion)) {
            return ALCHEMY_SPEED_UNLOCK_LEVEL;
        }
        if (POTION_STRENGTH.equals(potion)) return ALCHEMY_STRENGTH_UNLOCK_LEVEL;
        return 0;
    }

    public static boolean isAlchemyPotionSeries(ResourceLocation potion) {
        return alchemyPotionUnlockLevel(potion) > 0;
    }

    public boolean isAlchemyPotionUnlocked(ResourceLocation potion) {
        int required = alchemyPotionUnlockLevel(potion);
        return isAlchemist() && required > 0 && level >= required;
    }

    /** 该等级下可登记的炼金药水系列。 */
    public static List<ResourceLocation> alchemyPotionsAtLevel(int professionLevel) {
        List<ResourceLocation> unlocked = new ArrayList<>();
        for (ResourceLocation potion : ALCHEMY_POTION_SERIES) {
            if (professionLevel >= alchemyPotionUnlockLevel(potion)) unlocked.add(potion);
        }
        return unlocked;
    }

    public List<ResourceLocation> unlockedAlchemyPotions() {
        return isAlchemist() ? alchemyPotionsAtLevel(level) : List.of();
    }

    /** 喷溅药水投掷冷却（普通职业 20 秒）；炼金术师 1级12秒、5级10秒、16级8秒。 */
    public int potionThrowCooldownTicks() {
        return isAlchemist() ? alchemyThrowCooldownTicks(level) : ALCHEMY_THROW_COOLDOWN_BASE_TICKS;
    }

    public static int alchemyThrowCooldownTicks(int professionLevel) {
        if (professionLevel >= ALCHEMY_MASTERY_UNLOCK_LEVEL) return ALCHEMY_THROW_COOLDOWN_RANK_3;
        if (professionLevel >= ALCHEMY_SPEED_UNLOCK_LEVEL) return ALCHEMY_THROW_COOLDOWN_RANK_2;
        return ALCHEMY_THROW_COOLDOWN_TICKS;
    }

    /** 10级酿造效率：酿造轮次耗时倍率。 */
    public double alchemyBrewTimeMultiplier() {
        return isAlchemist(ALCHEMY_EFFICIENCY_UNLOCK_LEVEL) ? ALCHEMY_EFFICIENCY_BREW_TIME_MULTIPLIER : 1.0;
    }

    /** 10级酿造效率：净水装瓶一次产出的水瓶数量。 */
    public int alchemyBottlingYield() {
        return isAlchemist(ALCHEMY_EFFICIENCY_UNLOCK_LEVEL) ? ALCHEMY_EFFICIENCY_BOTTLING_YIELD : 1;
    }

    /**
     * 16级自酿精通：自己酿造的正面喷溅药水对主人与同伴的持续类正面效果时长倍率。
     * 瞬时治疗效果（治疗）由使用方判断不受影响。
     */
    public double alchemyPositiveDurationMultiplier() {
        return isAlchemist(ALCHEMY_MASTERY_UNLOCK_LEVEL) ? ALCHEMY_MASTERY_DURATION_MULTIPLIER : 1.0;
    }

    public double getMovementMultiplier() {
        return isWarrior(2) ? 1.1 : 1.0;
    }

    private void repairEquipment(int repairExperience) {
        List<ItemStack> damaged = new ArrayList<>();
        for (EquipmentSlot slot : REPAIR_SLOTS) {
            ItemStack stack = traveler.getItemBySlot(slot);
            if (stack.isDamageableItem() && stack.isDamaged()) {
                damaged.add(stack);
            }
        }
        com.traveler.compat.TravelerCurios.addDamagedEquipment(traveler, damaged);
        if (damaged.isEmpty()) {
            return;
        }
        Holder<Enchantment> mending = traveler.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.MENDING);
        while (repairExperience > 0 && !damaged.isEmpty()) {
            int index = traveler.getRandom().nextInt(damaged.size());
            ItemStack stack = damaged.get(index);
            int repair = stack.getEnchantmentLevel(mending) > 0 ? MENDING_REPAIR_PER_EXPERIENCE : REPAIR_PER_EXPERIENCE;
            stack.setDamageValue(Math.max(0, stack.getDamageValue() - repair));
            repairExperience--;
            if (!stack.isDamaged()) {
                damaged.remove(index);
            }
        }
    }

    public Profession getProfession() {
        return Profession.fromId(professionId);
    }

    public int getLevel() {
        return level;
    }

    public int getExperience() {
        return experience;
    }

    public int getNextLevelExperience() {
        return hasLevelProgression() && level < MAX_PROFESSION_LEVEL
                ? EXPERIENCE_TO_NEXT_LEVEL[level - 1] : 0;
    }
}
