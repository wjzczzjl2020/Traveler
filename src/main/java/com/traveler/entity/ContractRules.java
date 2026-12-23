package com.traveler.entity;

import com.google.gson.JsonObject;
import com.traveler.TravelerMod;
import java.io.IOException;
import java.io.Reader;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.tags.EntityTypeTags;
import net.minecraft.tags.TagKey;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.neoforged.neoforge.event.AddReloadListenerEvent;

public final class ContractRules extends SimplePreparableReloadListener<ContractRules.Thresholds> {
    record Candidate(String source, String name, String quality, int level, boolean ranged, float baseHealth) {}
    record Thresholds(double common, double special, double elite) {}
    private static final Thresholds DEFAULT = new Thresholds(20, 40, 80);
    private static volatile Thresholds thresholds = DEFAULT;
    private static final ResourceLocation SETTINGS = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "contract_thresholds.json");
    private static final TagKey<EntityType<?>> EXCLUDED = tag("excluded");
    private static final TagKey<EntityType<?>> UNDEAD = tag("undead");
    private static final TagKey<EntityType<?>> COMMON = tag("common");
    private static final TagKey<EntityType<?>> SPECIAL = tag("special");
    private static final TagKey<EntityType<?>> ELITE = tag("elite");
    private static final TagKey<EntityType<?>> MELEE = tag("melee");
    private static final TagKey<EntityType<?>> RANGED = tag("ranged");
    private static final List<TagKey<EntityType<?>>> LEVELS = IntStream.rangeClosed(1, TravelerProgression.MAX_PROFESSION_LEVEL)
            .mapToObj(i -> tag("level_" + i)).toList();

    private static TagKey<EntityType<?>> tag(String suffix) {
        return TagKey.create(Registries.ENTITY_TYPE, ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "contract_" + suffix));
    }

    public static void addReloadListener(AddReloadListenerEvent event) {
        event.addListener(new ContractRules());
    }

    @Override
    protected Thresholds prepare(ResourceManager manager, ProfilerFiller profiler) {
        var resource = manager.getResource(SETTINGS);
        if (resource.isEmpty()) return DEFAULT;
        try (Reader reader = resource.get().openAsReader()) {
            JsonObject json = GsonHelper.parse(reader);
            double common = GsonHelper.getAsDouble(json, "common");
            double special = GsonHelper.getAsDouble(json, "special");
            double elite = GsonHelper.getAsDouble(json, "elite");
            if (!(0 < common && common < special && special < elite && Double.isFinite(elite))) {
                throw new IllegalArgumentException(SETTINGS + " requires 0 < common < special < elite");
            }
            return new Thresholds(common, special, elite);
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read " + SETTINGS, e);
        }
    }

    @Override
    protected void apply(Thresholds loaded, ResourceManager manager, ProfilerFiller profiler) {
        thresholds = loaded;
    }

    record Result(Candidate candidate, String reason) {
        void submit(TravelerEntity caster) {
            if (candidate != null) {
                caster.legion().recruit(candidate);
            } else {
                caster.ownerId().map(caster.getServer().getPlayerList()::getPlayer).ifPresent(owner ->
                        owner.displayClientMessage(Component.translatable(reason), true));
            }
        }
    }

    static Result snapshot(LivingEntity victim) {
        EntityType<?> type = victim.getType();
        if (!(victim instanceof Mob mob) || victim instanceof TravelerEntity || TravelerServants.isServant(victim)
                || mob.getSpawnType() == net.minecraft.world.entity.MobSpawnType.MOB_SUMMONED
                || TravelerExperience.isBoss(victim) || type.is(EXCLUDED)
                || !type.is(EntityTypeTags.UNDEAD) && !type.is(UNDEAD)) return null;
        var attribute = victim.getAttribute(Attributes.MAX_HEALTH);
        double health = attribute == null ? 0 : attribute.getBaseValue();
        if (!Double.isFinite(health) || health <= 0) return new Result(null, "message.traveler.legion.invalid_health");
        String source = BuiltInRegistries.ENTITY_TYPE.getKey(type).toString();
        TravelerLegion.Species original = TravelerLegion.SPECIES.get(source);
        Thresholds limits = thresholds;
        String quality;
        if (type.is(ELITE)) quality = "elite";
        else if (type.is(SPECIAL)) quality = "special";
        else if (type.is(COMMON)) quality = "common";
        else if (original != null) quality = original.quality();
        else if (health <= limits.common()) quality = "common";
        else if (health <= limits.special()) quality = "special";
        else if (health <= limits.elite()) quality = "elite";
        else return new Result(null, "message.traveler.legion.unrated");

        int level = original != null ? original.level() : switch (quality) {
            case "common" -> 1;
            case "special" -> 5;
            default -> 10;
        };
        for (int i = LEVELS.size(); i > 0; i--) {
            if (type.is(LEVELS.get(i - 1))) {
                level = i;
                break;
            }
        }
        float base = (float) switch (quality) {
            case "common" -> Math.clamp(health, 12.0, 20.0);
            case "special" -> Math.min(health, 24.0);
            default -> Math.min(health, 30.0);
        };
        boolean ranged = !type.is(MELEE) && (type.is(RANGED)
                || (original != null ? original.ranged() : victim instanceof RangedAttackMob));
        String name = victim.hasCustomName() ? victim.getName().getString() : "";
        return new Result(new Candidate(source, name, quality, level, ranged, base), null);
    }
}
