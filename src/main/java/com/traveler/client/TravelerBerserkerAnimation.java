package com.traveler.client;

import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerMounts;
import com.traveler.entity.TravelerProgression.BerserkerAbility;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.HumanoidArm;

final class TravelerBerserkerAnimation {
    private static final String PREFIX = "animation.traveler.berserker.";
    private final Map<String, TravelerBedrockAnimation> clips = new HashMap<>();

    TravelerBerserkerAnimation(ResourceManager resources, boolean slim) {
        String file = slim ? "traveler_berserker_active_slim.animation.json"
                : "traveler_berserker_active.animation.json";
        for (String action : new String[] {"cross_cut", "charge_enter", "charge_loop", "charge_stop", "warcry",
                "ragnarok_cast", "blood_heavy", "blood_dance"}) {
            for (String weapons : new String[] {"single", "dual"}) {
                for (String arm : new String[] {"right", "left"}) {
                    String clip = action + "." + weapons + "." + arm;
                    clips.put(clip, new TravelerBedrockAnimation(resources, file, PREFIX + clip));
                    if (!action.startsWith("charge_") && !action.equals("blood_dance")) {
                        String mounted = clip + ".mounted";
                        clips.put(mounted, new TravelerBedrockAnimation(resources, file, PREFIX + mounted));
                    }
                }
            }
        }
    }

    static boolean isActive(TravelerEntity entity) {
        int id = entity.getBerserkerSkillId();
        return entity.isAlive() && !entity.isSleeping() && !entity.isNoAi()
                && (id == BerserkerAbility.CROSS_CUT.ordinal() + 1
                        || id == BerserkerAbility.CHARGE.ordinal() + 1
                        || id == BerserkerAbility.WARCRY.ordinal() + 1
                        || id == BerserkerAbility.RAGNAROK.ordinal() + 1
                        || id == BerserkerAbility.BLOOD_HEAVY.ordinal() + 1
                        || id == BerserkerAbility.BLOOD_DANCE.ordinal() + 1 && !TravelerMounts.isRiding(entity));
    }

    TravelerBedrockAnimation animation(TravelerEntity entity) {
        boolean charge = entity.getBerserkerSkillId() == BerserkerAbility.CHARGE.ordinal() + 1;
        boolean dance = entity.getBerserkerSkillId() == BerserkerAbility.BLOOD_DANCE.ordinal() + 1;
        String action = charge ? switch (entity.getBerserkerSkillPhase()) {
            case 0 -> "charge_enter";
            case 1 -> "charge_loop";
            default -> "charge_stop";
        } : dance ? "blood_dance"
                : entity.getBerserkerSkillId() == BerserkerAbility.CROSS_CUT.ordinal() + 1 ? "cross_cut"
                : entity.getBerserkerSkillId() == BerserkerAbility.RAGNAROK.ordinal() + 1 ? "ragnarok_cast"
                : entity.getBerserkerSkillId() == BerserkerAbility.BLOOD_HEAVY.ordinal() + 1 ? "blood_heavy" : "warcry";
        String clip = action + (entity.isBerserkerSkillDualWield() ? ".dual." : ".single.")
                + (entity.getBerserkerSkillWeaponArm() == HumanoidArm.LEFT ? "left" : "right");
        if (!charge && !dance && TravelerMounts.isRiding(entity)) {
            clip += ".mounted";
        }
        return clips.get(clip);
    }

    float tick(TravelerEntity entity, float partialTick) {
        float tick = entity.getBerserkerSkillAnimationTick(partialTick);
        if (entity.getBerserkerSkillId() == BerserkerAbility.CHARGE.ordinal() + 1) {
            return switch (entity.getBerserkerSkillPhase()) {
                case 0 -> Math.min(tick, 6.0F);
                case 1 -> tick % 8.0F;
                default -> Math.min(tick, 10.0F);
            };
        }
        float duration = entity.getBerserkerSkillId() == BerserkerAbility.BLOOD_DANCE.ordinal() + 1 ? 40.0F
                : entity.getBerserkerSkillId() == BerserkerAbility.RAGNAROK.ordinal() + 1 ? 16.0F
                : entity.getBerserkerSkillId() == BerserkerAbility.BLOOD_HEAVY.ordinal() + 1 ? 20.0F : 18.0F;
        return Math.min(tick, duration);
    }
}
