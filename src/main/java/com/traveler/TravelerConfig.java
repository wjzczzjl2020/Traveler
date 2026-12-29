package com.traveler;

import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

public final class TravelerConfig {
    public static final ModConfigSpec SPEC;
    public static final ModConfigSpec.IntValue COOLDOWN_TICKS;
    public static final ModConfigSpec.DoubleValue MAX_HEALING;
    public static final ModConfigSpec.DoubleValue HEALING_MULTIPLIER;
    public static final ModConfigSpec.ConfigValue<String> DISABLED_FOODS_TAG;
    public static final ModConfigSpec.IntValue RECRUITMENT_COST;
    public static final ModConfigSpec.IntValue PATROL_RADIUS;
    public static final ModConfigSpec.IntValue FOLLOW_DISTANCE;
    public static final ModConfigSpec.IntValue FOLLOW_START_DISTANCE;
    public static final ModConfigSpec.IntValue HOLD_CHASE_DISTANCE;
    public static final ModConfigSpec.IntValue PATROL_COMBAT_EXTENSION;
    public static final ModConfigSpec.IntValue FOLLOW_COMBAT_DISTANCE;
    public static final ModConfigSpec.IntValue TARGET_SEARCH_RADIUS;
    public static final ModConfigSpec.IntValue TARGET_SCAN_INTERVAL;
    public static final ModConfigSpec.IntValue COMBAT_TIMEOUT;
    public static final ModConfigSpec.IntValue UNREACHABLE_TIMEOUT;
    public static final ModConfigSpec.IntValue TARGET_RETRY_DELAY;
    public static final ModConfigSpec.IntValue WORKSITE_CHUNK_LIMIT;
    public static final ModConfigSpec.IntValue WORKSITE_OWNER_LIMIT;
    public static final ModConfigSpec.BooleanValue WORKSITE_OWNER_LIMIT_MIGRATED;
    public static final ModConfigSpec.IntValue TREE_LOG_LIMIT;
    public static final ModConfigSpec.IntValue WORKSITE_MEMBER_LIMIT;
    public static final ModConfigSpec.IntValue RANCH_VOLUME_LIMIT;
    public static final ModConfigSpec.BooleanValue RANCH_EGG_HATCHING;
    public static final ModConfigSpec.IntValue RANCH_EGG_RESERVE;
    public static final ModConfigSpec.IntValue BLACKSMITH_FALLBACK_INGOTS;
    public static final ModConfigSpec.IntValue BLACKSMITH_EMERGENCY_PERCENT;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();
        COOLDOWN_TICKS = builder
                .comment("Ticks between successful food consumption; 0 permits eating every tick.")
                .defineInRange("cooldownTicks", 40, 0, Integer.MAX_VALUE);
        MAX_HEALING = builder
                .comment("Maximum health points restored by one food item; 0 disables food healing.")
                .defineInRange("maxHealing", 10.0, 0.0, Double.MAX_VALUE);
        HEALING_MULTIPLIER = builder
                .comment("Multiplies the food component's actual saturation gain, not its saturation modifier.")
                .defineInRange("healingMultiplier", 1.0, 0.0, Double.MAX_VALUE);
        DISABLED_FOODS_TAG = builder
                .comment("Item tag excluded from food healing, written as namespace:path without a leading #.")
                .define("disabledFoodsTag", "traveler:disabled_foods", TravelerConfig::isTagId);
        RECRUITMENT_COST = builder
                .comment("Items required to recruit a traveler; 0 permits free recruitment.")
                .defineInRange("recruitmentCost", 8, 0, Integer.MAX_VALUE);
        builder.push("movement");
        PATROL_RADIUS = builder.defineInRange("defaultPatrolRadius", 16, 4, 64);
        FOLLOW_DISTANCE = builder.defineInRange("defaultFollowDistance", 4, 2, 16);
        FOLLOW_START_DISTANCE = builder
                .comment("Must exceed the desired follow distance; smaller values are raised automatically.")
                .defineInRange("defaultFollowStartDistance", 8, 3, 32);
        HOLD_CHASE_DISTANCE = builder.defineInRange("holdChaseDistance", 24, 4, 128);
        PATROL_COMBAT_EXTENSION = builder.defineInRange("patrolCombatExtension", 8, 0, 32);
        FOLLOW_COMBAT_DISTANCE = builder.defineInRange("followCombatDistance", 24, 4, 128);
        builder.pop();
        builder.push("combat");
        TARGET_SEARCH_RADIUS = builder.defineInRange("searchRadius", 16, 4, 64);
        TARGET_SCAN_INTERVAL = builder.defineInRange("scanIntervalTicks", 20, 5, 100);
        COMBAT_TIMEOUT = builder.defineInRange("disengageTicks", 100, 20, 1200);
        UNREACHABLE_TIMEOUT = builder.defineInRange("unreachableTicks", 100, 20, 1200);
        TARGET_RETRY_DELAY = builder.defineInRange("retryDelayTicks", 100, 20, 1200);
        builder.pop();
        builder.push("worksites");
        WORKSITE_CHUNK_LIMIT = builder.defineInRange("chunksPerWorksite", 9, 1, 25);
        WORKSITE_OWNER_LIMIT = builder.defineInRange("worksitesPerOwner", 16, 1, 16);
        WORKSITE_OWNER_LIMIT_MIGRATED = builder
                .comment("Internal migration marker for raising the legacy default worksitesPerOwner value from 4 to 16.")
                .define("worksitesPerOwnerMigrated", false);
        TREE_LOG_LIMIT = builder.defineInRange("treeLogLimit", 200, 16, 1024);
        WORKSITE_MEMBER_LIMIT = builder.defineInRange("membersPerWorksite", 2, 1, 4);
        RANCH_VOLUME_LIMIT = builder.defineInRange("ranchVolumeLimit", 16384, 256, 16384);
        RANCH_EGG_HATCHING = builder
                .comment("Legacy egg-hatching default for ranches without a saved toggle; configure each ranch on its Skills page.")
                .define("ranchEggHatching", false);
        RANCH_EGG_RESERVE = builder.defineInRange("ranchEggReserve", 16, 0, 4096);
        BLACKSMITH_FALLBACK_INGOTS = builder
                .comment("Iron ingots needed to fully repair an item with no repair material by 4 damage tiers (8/16/24/32 by default).")
                .defineInRange("blacksmithFallbackIngots", 32, 4, 64);
        BLACKSMITH_EMERGENCY_PERCENT = builder
                .comment("Remaining durability percentage at or below which companions stow equipment in their supplies.")
                .defineInRange("blacksmithEmergencyPercent", 5, 1, 100);
        builder.pop();
        SPEC = builder.build();
    }

    private TravelerConfig() {
    }

    public static void migrateLegacyWorksiteOwnerLimit(ModConfig config) {
        if (config.getSpec() != SPEC || WORKSITE_OWNER_LIMIT_MIGRATED.get()) {
            return;
        }
        if (WORKSITE_OWNER_LIMIT.get() == 4) {
            WORKSITE_OWNER_LIMIT.set(16);
        }
        WORKSITE_OWNER_LIMIT_MIGRATED.set(true);
        SPEC.save();
    }

    public static int worksiteOwnerLimit() {
        int limit = WORKSITE_OWNER_LIMIT.get();
        if (!WORKSITE_OWNER_LIMIT_MIGRATED.get() && limit == 4) {
            return 16;
        }
        return limit;
    }

    private static boolean isTagId(Object value) {
        if (!(value instanceof String id)) {
            return false;
        }
        int separator = id.indexOf(':');
        return separator > 0 && separator < id.length() - 1 && ResourceLocation.tryParse(id) != null;
    }
}
