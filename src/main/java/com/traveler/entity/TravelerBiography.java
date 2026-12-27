package com.traveler.entity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.locale.Language;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Persistent per-companion biography milestones, synced to clients through entity data. */
public final class TravelerBiography {
    public static final String EVENT_RECRUIT = "recruit";
    public static final String EVENT_DIMENSION = "dimension";
    public static final String EVENT_ELITE = "elite";
    public static final String EVENT_BOSS = "boss";
    public static final String EVENT_DEATH = "death";
    public static final String EVENT_REVIVAL = "revival";
    private static final int MAX_EVENTS = 64;

    private long recruitDay = -1;
    private int normalKills;
    private int eliteKills;
    private int bossKills;
    private String lastDimension = "";
    private final List<Event> events = new ArrayList<>();
    private final Set<String> visitedDimensions = new LinkedHashSet<>();
    private final Set<String> recordedElites = new LinkedHashSet<>();
    private final Set<String> recordedBosses = new LinkedHashSet<>();

    private static final class Event {
        final long day;
        final String type;
        final String a;
        final String b;
        final String c;
        final String d;

        Event(long day, String type, String a, String b, String c, String d) {
            this.day = day;
            this.type = type;
            this.a = a;
            this.b = b;
            this.c = c;
            this.d = d;
        }
    }

    public static long currentDay(ServerLevel level) {
        return Math.max(0L, level.getDayTime() / 24000L);
    }

    public void ensureRecruited(TravelerEntity traveler) {
        if (!(traveler.level() instanceof ServerLevel level) || !traveler.isRecruited()) {
            return;
        }
        if (recruitDay < 0) {
            recruitDay = currentDay(level);
            String dimension = level.dimension().location().toString();
            lastDimension = dimension;
            visitedDimensions.add(dimension);
            addEvent(new Event(recruitDay, EVENT_RECRUIT, ownerName(level, traveler), traveler.getTravelerName(), "", ""));
        } else if (lastDimension.isEmpty()) {
            lastDimension = level.dimension().location().toString();
            visitedDimensions.add(lastDimension);
        }
    }

    public void recordKill(ServerLevel level, LivingEntity victim, TravelerEntity self, List<TravelerEntity> participants) {
        long day = currentDay(level);
        String victimType = typeId(victim);
        if (TravelerExperience.isBoss(victim)) {
            bossKills++;
            if (recordedBosses.add(victimType)) {
                addKillEvent(day, EVENT_BOSS, victimType, level, self, participants);
            }
        } else if (victim.getMaxHealth() >= 80.0F) {
            eliteKills++;
            if (recordedElites.add(victimType)) {
                addKillEvent(day, EVENT_ELITE, victimType, level, self, participants);
            }
        } else {
            normalKills++;
        }
    }

    private void addKillEvent(long day, String type, String victimType, ServerLevel level, TravelerEntity self,
            List<TravelerEntity> participants) {
        List<String> others = new ArrayList<>();
        String owner = ownerName(level, self);
        if (!owner.isEmpty()) {
            others.add(owner);
        }
        for (TravelerEntity participant : participants) {
            if (participant == self) {
                continue;
            }
            String name = participant.getTravelerName();
            if (!name.isEmpty() && !others.contains(name)) {
                others.add(name);
            }
        }
        addEvent(new Event(day, type, self.getTravelerName(), String.join("\n", others), victimType, ""));
    }

    public void recordDimension(ServerLevel level, TravelerEntity self) {
        String dimension = level.dimension().location().toString();
        if (dimension.equals(lastDimension)) {
            return;
        }
        lastDimension = dimension;
        if (visitedDimensions.add(dimension) && !dimension.equals("minecraft:overworld")) {
            addEvent(new Event(currentDay(level), EVENT_DIMENSION, ownerName(level, self), self.getTravelerName(),
                    dimension, ""));
        }
    }

    public void recordDeath(ServerLevel level, TravelerEntity self, DamageSource source, @Nullable LivingEntity target) {
        long day = currentDay(level);
        Component message = source.getLocalizedDeathMessage(self);
        String key = message.getContents() instanceof TranslatableContents contents ? contents.getKey() : "";
        boolean generic = key.isEmpty() || key.equals("death.attack.generic") || key.equals("death.attack.genericKill")
                || key.equals("death.attack.generic.player") || !Language.getInstance().has(key);
        String json = generic ? "" : Component.Serializer.toJson(message, level.registryAccess());
        String enemyType = "";
        String enemyName = "";
        Entity attacker = source.getEntity();
        if (attacker instanceof Player player) {
            enemyName = player.getGameProfile().getName();
        } else if (attacker instanceof LivingEntity living) {
            enemyType = typeId(living);
        } else if (target != null) {
            enemyType = typeId(target);
        }
        addEvent(new Event(day, EVENT_DEATH, self.getTravelerName(), json, enemyType, enemyName));
    }

    public void recordRevival(ServerLevel level, TravelerEntity self, String reviverName) {
        addEvent(new Event(currentDay(level), EVENT_REVIVAL, self.getTravelerName(),
                reviverName == null ? "" : reviverName, "", ""));
    }

    private void addEvent(Event event) {
        events.add(event);
        if (events.size() > MAX_EVENTS) {
            events.remove(0);
        }
    }

    private static String ownerName(ServerLevel level, TravelerEntity traveler) {
        UUID owner = traveler.ownerId().orElse(null);
        if (owner == null) {
            return "";
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(owner);
        return player == null ? "" : player.getGameProfile().getName();
    }

    private static String typeId(Entity entity) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        return id == null ? "" : id.toString();
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("RecruitDay", recruitDay);
        tag.putInt("NormalKills", normalKills);
        tag.putInt("EliteKills", eliteKills);
        tag.putInt("BossKills", bossKills);
        if (!lastDimension.isEmpty()) {
            tag.putString("LastDimension", lastDimension);
        }
        tag.put("VisitedDimensions", stringList(visitedDimensions));
        tag.put("RecordedElites", stringList(recordedElites));
        tag.put("RecordedBosses", stringList(recordedBosses));
        ListTag list = new ListTag();
        for (Event event : events) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Day", event.day);
            entry.putString("Type", event.type);
            entry.putString("A", event.a);
            entry.putString("B", event.b);
            entry.putString("C", event.c);
            entry.putString("D", event.d);
            list.add(entry);
        }
        tag.put("Events", list);
        return tag;
    }

    private static ListTag stringList(Set<String> values) {
        ListTag list = new ListTag();
        for (String value : values) {
            list.add(StringTag.valueOf(value));
        }
        return list;
    }

    public void load(CompoundTag tag) {
        recruitDay = tag.contains("RecruitDay") ? tag.getLong("RecruitDay") : -1L;
        normalKills = tag.getInt("NormalKills");
        eliteKills = tag.getInt("EliteKills");
        bossKills = tag.getInt("BossKills");
        lastDimension = tag.getString("LastDimension");
        visitedDimensions.clear();
        readStringList(tag.getList("VisitedDimensions", Tag.TAG_STRING), visitedDimensions);
        recordedElites.clear();
        readStringList(tag.getList("RecordedElites", Tag.TAG_STRING), recordedElites);
        recordedBosses.clear();
        readStringList(tag.getList("RecordedBosses", Tag.TAG_STRING), recordedBosses);
        events.clear();
        ListTag list = tag.getList("Events", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            events.add(new Event(entry.getLong("Day"), entry.getString("Type"), entry.getString("A"),
                    entry.getString("B"), entry.getString("C"), entry.getString("D")));
        }
    }

    private static void readStringList(ListTag list, Set<String> target) {
        for (int i = 0; i < list.size(); i++) {
            target.add(list.getString(i));
        }
    }
}
