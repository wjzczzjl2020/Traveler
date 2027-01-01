package com.traveler.compat.jade;

import com.traveler.entity.TravelerCombat;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMovement;
import com.traveler.entity.TravelerProgression;
import com.traveler.entity.TravelerProgression.Profession;
import com.traveler.entity.TravelerSleep;
import com.traveler.entity.TravelerWork;
import java.util.Locale;
import javax.annotation.Nullable;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import snownee.jade.api.EntityAccessor;
import snownee.jade.api.IEntityComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.config.IPluginConfig;
import snownee.jade.api.ui.BoxStyle;
import snownee.jade.api.ui.IElement;
import snownee.jade.api.ui.IElementHelper;

/** 同伴的 Jade 实体信息：职业、法师法力、战斗职业经验与当前状态。 */
public final class TravelerJadeProvider implements IEntityComponentProvider, IServerDataProvider<EntityAccessor> {
    public static final TravelerJadeProvider INSTANCE = new TravelerJadeProvider();
    private static final ResourceLocation UID = ResourceLocation.fromNamespaceAndPath("traveler", "companion");
    private static final String PROFESSION = "TravelerProfession";
    private static final String LEVEL = "TravelerLevel";
    private static final String EXPERIENCE = "TravelerExperience";
    private static final String NEXT_EXPERIENCE = "TravelerNextExperience";
    private static final String MANA = "TravelerMana";
    private static final String MAX_MANA = "TravelerMaxMana";
    private static final String MODE = "TravelerMode";
    private static final String MOVEMENT_STATUS = "TravelerMovementStatus";
    private static final String WORK_STATUS = "TravelerWorkStatus";
    private static final String SLEEP_STATUS = "TravelerSleepStatus";
    private static final String COMBAT_STATUS = "TravelerCombatStatus";
    private static final String TARGET = "TravelerTarget";
    private static final int BLUE = 0x3B82F6;
    private static final int WHITE = 0xFFFFFF;

    private TravelerJadeProvider() {
    }

    @Override
    public ResourceLocation getUid() {
        return UID;
    }

    @Override
    public boolean enabledByDefault() {
        return true;
    }

    @Override
    public void appendServerData(CompoundTag data, EntityAccessor accessor) {
        if (!(accessor.getEntity() instanceof TravelerEntity traveler)) return;
        TravelerProgression progression = traveler.getProgression();
        data.putInt(PROFESSION, progression.getProfession().ordinal());
        data.putInt(LEVEL, progression.getLevel());
        data.putInt(EXPERIENCE, progression.getExperience());
        data.putInt(NEXT_EXPERIENCE, progression.getNextLevelExperience());
        data.putInt(MANA, traveler.mana().current());
        data.putInt(MAX_MANA, traveler.mana().maximum());
        data.putInt(MODE, traveler.getMovement().getMode().ordinal());
        data.putInt(MOVEMENT_STATUS, traveler.getMovement().getStatus().ordinal());
        data.putInt(WORK_STATUS, traveler.getWork().getStatus().ordinal());
        data.putInt(SLEEP_STATUS, traveler.getSleep().getStatus().ordinal());
        data.putInt(COMBAT_STATUS, traveler.getCombat().getStatus().ordinal());
        LivingEntity target = traveler.getTarget();
        if (target != null && target.isAlive()) {
            data.putString(TARGET, target.getDisplayName().getString());
        }
    }

    @Override
    public IElement getIcon(EntityAccessor accessor, IPluginConfig config, IElement currentIcon) {
        Profession profession = profession(accessor.getServerData());
        if (profession == null) return currentIcon;
        return IElementHelper.get().item(new ItemStack(iconItem(profession)));
    }

    @Override
    public void appendTooltip(ITooltip tooltip, EntityAccessor accessor, IPluginConfig config) {
        if (!(accessor.getEntity() instanceof TravelerEntity)) return;
        CompoundTag data = accessor.getServerData();
        Profession profession = profession(data);
        if (profession == null) return;
        if (profession == Profession.NONE) {
            tooltip.add(Component.translatable("tooltip.traveler.profession.none"));
        } else if (profession.isCombatProfession() || profession == Profession.ALCHEMIST) {
            tooltip.add(Component.translatable("tooltip.traveler.profession.level",
                    Component.translatable("gui.traveler.profession." + profession.id()), data.getInt(LEVEL)));
        } else {
            tooltip.add(Component.translatable("tooltip.traveler.profession.life",
                    Component.translatable("gui.traveler.profession." + profession.id())));
        }
        int maxMana = data.getInt(MAX_MANA);
        if (maxMana > 0) {
            int mana = Math.clamp(data.getInt(MANA), 0, maxMana);
            tooltip.add(bar(Component.translatable("tooltip.traveler.mana", mana, maxMana),
                    (float) mana / maxMana));
        }
        if (profession.isCombatProfession() || profession == Profession.ALCHEMIST) {
            int next = data.getInt(NEXT_EXPERIENCE);
            if (next <= 0) {
                tooltip.add(Component.translatable("tooltip.traveler.experience_max"));
            } else {
                int experience = Math.clamp(data.getInt(EXPERIENCE), 0, next);
                tooltip.add(bar(Component.translatable("tooltip.traveler.experience", experience, next),
                        (float) experience / next));
            }
        }
        Component status = status(data);
        if (status != null) tooltip.add(status);
    }

    private static IElement bar(Component text, float progress) {
        IElementHelper helper = IElementHelper.get();
        return helper.progress(Math.clamp(progress, 0.0F, 1.0F), text,
                helper.progressStyle().color(BLUE).textColor(WHITE), BoxStyle.getNestedBox(), true);
    }

    @Nullable
    private static Component status(CompoundTag data) {
        TravelerMovement.Mode mode = enumValue(TravelerMovement.Mode.class, data, MODE);
        if (mode == null) return null;
        TravelerMovement.Status movement = enumValue(TravelerMovement.Status.class, data, MOVEMENT_STATUS);
        TravelerWork.Status work = enumValue(TravelerWork.Status.class, data, WORK_STATUS);
        TravelerSleep.Status sleep = enumValue(TravelerSleep.Status.class, data, SLEEP_STATUS);
        TravelerCombat.Status combat = enumValue(TravelerCombat.Status.class, data, COMBAT_STATUS);
        String target = data.getString(TARGET);
        if (combat == TravelerCombat.Status.FIGHTING || !target.isEmpty()) {
            return target.isEmpty() ? Component.translatable("tooltip.traveler.status.combat")
                    : Component.translatable("tooltip.traveler.status.combat_target", target);
        }
        if (sleep != null && sleep != TravelerSleep.Status.INACTIVE && sleep != TravelerSleep.Status.DAYTIME) {
            return Component.translatable("gui.traveler.sleep.status." + sleep.name().toLowerCase(Locale.ROOT));
        }
        if (mode == TravelerMovement.Mode.WORK && work != null) {
            return Component.translatable("gui.traveler.worksite.status." + work.name().toLowerCase(Locale.ROOT));
        }
        if (mode == TravelerMovement.Mode.UNAVAILABLE) {
            return movement == null ? Component.translatable("gui.traveler.mode.unavailable")
                    : Component.translatable("gui.traveler.status." + movement.name().toLowerCase(Locale.ROOT));
        }
        return Component.translatable("gui.traveler.mode." + mode.name().toLowerCase(Locale.ROOT));
    }

    @Nullable
    private static Profession profession(CompoundTag data) {
        if (!data.contains(PROFESSION, Tag.TAG_INT)) return null;
        Profession[] values = Profession.values();
        int ordinal = data.getInt(PROFESSION);
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
    }

    @Nullable
    private static <T extends Enum<T>> T enumValue(Class<T> type, CompoundTag data, String key) {
        if (!data.contains(key, Tag.TAG_INT)) return null;
        T[] values = type.getEnumConstants();
        if (values == null) return null;
        int ordinal = data.getInt(key);
        return ordinal >= 0 && ordinal < values.length ? values[ordinal] : null;
    }

    private static Item iconItem(Profession profession) {
        return switch (profession) {
            case WARRIOR -> Items.NETHERITE_SWORD;
            case RANGER -> Items.BOW;
            case BERSERKER -> Items.NETHERITE_AXE;
            case NECROMANCER -> Items.WITHER_SKELETON_SKULL;
            case FROST_MAGE -> Items.PACKED_ICE;
            case FARMER -> Items.WHEAT;
            case FISHER -> Items.FISHING_ROD;
            case LUMBERJACK -> Items.IRON_AXE;
            case RANCHER -> Items.SHEARS;
            case CHEF -> Items.COOKED_BEEF;
            case BLACKSMITH -> Items.ANVIL;
            case ALCHEMIST -> Items.BREWING_STAND;
            default -> Items.BOOK;
        };
    }
}
