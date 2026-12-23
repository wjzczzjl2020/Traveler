package com.traveler.entity;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class TravelerLegion {
    private static final int SIZE = 5;
    private static final int PER_SOURCE = 5;
    private static final int COST = NecromancerAbility.UNDEAD_SERVANTS.manaCost();
    private static final int COOLDOWN = NecromancerAbility.UNDEAD_SERVANTS.cooldownSeconds() * 20;
    private static final int[] HEIGHTS = {0, 1, -1};
    private static final int[] ANGLES = {0, -48, 48, -110, 110};
    private static final int[] OFFSETS = {0, 24, -24, 48, -48, 90, -90, 180};

    record Species(EntityType<?> type, int level, boolean ranged, String quality) {
        Species(EntityType<?> type, int level, boolean ranged) {
            this(type, level, ranged, level == 1 ? "common" : level < 10 ? "special" : "elite");
        }
        int recoveryTicks() { return "common".equals(quality) ? 1200 : "special".equals(quality) ? 3600 : 6000; }
    }

    static final Map<String, Species> SPECIES = Map.of(
            "minecraft:zombie", new Species(EntityType.ZOMBIE, 1, false),
            "minecraft:skeleton", new Species(EntityType.SKELETON, 1, true),
            "minecraft:husk", new Species(EntityType.HUSK, 3, false),
            "minecraft:drowned", new Species(EntityType.DROWNED, 4, false),
            "minecraft:stray", new Species(EntityType.STRAY, 5, true),
            "minecraft:bogged", new Species(EntityType.BOGGED, 6, true),
            "minecraft:zombified_piglin", new Species(EntityType.ZOMBIFIED_PIGLIN, 8, false),
            "minecraft:wither_skeleton", new Species(EntityType.WITHER_SKELETON, 10, false),
            "minecraft:phantom", new Species(EntityType.PHANTOM, 12, false));

    private static final class Member {
        final UUID id;
        final String source;
        final Species species;
        String name = "";
        float ratio = 1;
        long recoverAt;
        Mob mob;

        final String template;
        final float baseHealth;
        final boolean missing;

        Member(UUID id, String source) {
            this(id, source, SPECIES.get(source), 0);
        }

        Member(UUID id, String source, Species species, float baseHealth) {
            this.id = id;
            this.source = source;
            this.species = species;
            this.template = BuiltInRegistries.ENTITY_TYPE.getKey(species.type()).toString();
            this.baseHealth = baseHealth;
            this.missing = !BuiltInRegistries.ENTITY_TYPE.containsKey(net.minecraft.resources.ResourceLocation.parse(source));
        }

        static Member contract(UUID id, String source, String quality, int level, boolean ranged, float health) {
            Species original = SPECIES.get(source);
            EntityType<?> type = original != null && original.ranged() == ranged ? original.type()
                    : ranged ? EntityType.SKELETON : EntityType.ZOMBIE;
            return new Member(id, source, new Species(type, level, ranged, quality), health);
        }

        net.minecraft.world.entity.EntityDimensions dimensions() {
            return BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(source)).getDimensions();
        }

        Component deploymentName() {
            if (!name.isEmpty()) return Component.literal(name);
            if (source.equals(template) || missing) return null;
            return BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(source)).getDescription();
        }

        float healthRatio() {
            return mob == null ? ratio : Math.clamp(mob.getHealth() / mob.getMaxHealth(), 0.0F, 1.0F);
        }

        boolean recovering(long now) {
            if (recoverAt > now) return true;
            if (recoverAt > 0) {
                ratio = 1;
                recoverAt = 0;
            }
            return false;
        }
    }

    private final TravelerEntity traveler;
    private final Map<UUID, Member> contracts = new LinkedHashMap<>();
    private final Member[] basics = new Member[SIZE];
    private final Member[] formation = new Member[SIZE];
    private final Member[] active = new Member[SIZE];
    private final Member[] pending = new Member[SIZE];
    private Vec3[] points = new Vec3[SIZE];
    private long start = -1;
    private int success = -1;
    private int cooldown;
    private int retry;
    private int idle;
    private long nextBaitScan;
    private java.util.List<LivingEntity> bait = java.util.List.of();

    LivingEntity preferredTarget(Mob servant, LivingEntity fallback) {
        if (level() < 5 || TravelerPlague.isDecayed(fallback)) return fallback;
        long time = traveler.level().getGameTime();
        if (time >= nextBaitScan) {
            nextBaitScan = time + 5;
            bait = traveler.level().getEntitiesOfClass(LivingEntity.class, traveler.getBoundingBox().inflate(20),
                    TravelerPlague::isDecayed);
        }
        LivingEntity best = fallback;
        double nearest = Double.POSITIVE_INFINITY;
        for (LivingEntity candidate : bait) {
            double distance = servant.distanceToSqr(candidate);
            if (distance < nearest && traveler.distanceToSqr(candidate) <= TravelerRangedCombat.RANGE_SQUARED
                    && TravelerPlague.isDecayed(candidate) && traveler.getCombat().canAffectWithSkill(candidate)
                    && traveler.getMovement().hasLoadedLineOfSight(candidate)
                    && TravelerServants.loaded((ServerLevel) traveler.level(), servant.blockPosition(), candidate.blockPosition())
                    && servant.hasLineOfSight(candidate)) {
                nearest = distance;
                best = candidate;
            }
        }
        return best;
    }

    public TravelerLegion(TravelerEntity traveler) {
        this.traveler = traveler;
        for (int i = 0; i < SIZE; i++) {
            basics[i] = new Member(null, i < 3 ? "minecraft:zombie" : "minecraft:skeleton");
        }
    }

    private long now() {
        return traveler.level() instanceof ServerLevel level ? level.getServer().overworld().getGameTime() : 0;
    }

    private int level() { return traveler.getProgression().getLevel(); }
    public boolean casting() { return start >= 0; }
    public int cooldown() { return cooldown; }

    private Member commander;
    private long strengthUntil;

    public long strengthUntil() { return strengthUntil; }
    boolean strengthened() { return traveler.level().getGameTime() < strengthUntil; }

    private boolean commands(Member member) {
        return member != null && member == commander && level() >= NecromancerAbility.NETHER_COMMANDER.unlockLevel();
    }

    private int recoveryTicks(Member member) {
        return commands(member) ? 6000 : member.species.recoveryTicks();
    }

    public Mob deployedAt(int slot) {
        Member member = active[slot];
        if (member == null || !member.mob.isAlive() || member.mob.level() != traveler.level()
                || !traveler.getMovement().isWithinCombatBoundary(member.mob)) return null;
        return member.mob;
    }

    public int fallenCount() {
        int count = 0;
        long time = now();
        for (Member member : formation) if (member != null && !member.missing && member.species.level() <= level() && member.recovering(time)) count++;
        return count;
    }

    public int livingCount() {
        int count = 0;
        for (int slot = 0; slot < SIZE; slot++) if (deployedAt(slot) != null) count++;
        return count;
    }

    public boolean badlyHurt() {
        int living = 0, wounded = 0;
        for (int slot = 0; slot < SIZE; slot++) {
            Mob mob = deployedAt(slot);
            if (mob == null) continue;
            living++;
            if (mob.getHealth() <= mob.getMaxHealth() * 0.4F) wounded++;
        }
        return wounded >= 2 && wounded * 2 > living;
    }

    public int[] returnDead() {
        int[] results = new int[SIZE];
        if (!available() || casting() || level() < NecromancerAbility.RETURN_OF_THE_DEAD.unlockLevel()) return results;
        strengthUntil = traveler.level().getGameTime() + 400;
        long time = now();
        double angle = Math.toRadians(traveler.getYRot() + 90);
        for (int slot = 0; slot < SIZE; slot++) {
            Mob survivor = deployedAt(slot);
            if (survivor == null) recall(slot);
            Member member = formation[slot];
            if (member != null && !member.missing && member.species.level() <= level() && member.recovering(time)) {
                member.recoverAt = 0;
                member.ratio = 0.7F;
                results[slot] = 3;
                Vec3 point = findPoint(slot, member, angle);
                if (point != null) {
                    Mob revived = TravelerServants.spawn(traveler, slot, member.template, member.source, member.baseHealth, member.deploymentName(), member.ratio, point, commands(member));
                    if (revived != null) {
                        if (available() && revived.isAlive() && formation[slot] == member) {
                            recall(slot);
                            member.mob = revived;
                            active[slot] = member;
                            results[slot] = 2;
                            continue;
                        }
                        revived.discard();
                    }
                }
            }
            if (survivor != null && survivor.isAlive()) {
                survivor.heal(survivor.getMaxHealth() * 0.3F);
                if (results[slot] == 0) results[slot] = 1;
            }
        }
        return results;
    }

    private boolean available() {
        return traveler.level() instanceof ServerLevel && traveler.mana().isCaster() && traveler.isAlive()
                && traveler.isRecruited() && !TravelerRoster.isStaleDeployment(traveler);
    }

    private boolean interrupted() {
        return traveler.isNoAi() || traveler.isLeashed() || traveler.isSleeping() || TravelerStun.isStunned(traveler)
                || !traveler.getMovement().isWithinCombatBoundary(traveler.position())
                || traveler.isPassenger() && !TravelerMounts.isRiding(traveler);
    }

    public void tick() {
        if (!traveler.mana().isCaster() || traveler.level().isClientSide) return;
        if (cooldown > 0) cooldown--;
        if (retry > 0) retry--;
        if (!available()) {
            withdraw();
            return;
        }
        if (casting()) {
            long elapsed = traveler.level().getGameTime() - start;
            if (interrupted() || elapsed >= 24) cancelCasting();
            else if (elapsed >= 14 && success < 0) commit();
        }
        if (traveler.mana().inCombat()) idle = 0;
        else if (idle <= 500 && ++idle > 500) withdraw();
        for (int i = 0; i < SIZE; i++) {
            Member member = active[i];
            if (member == null) continue;
            Mob mob = member.mob;
            if (mob.isDeadOrDying()) onDeath(mob);
            else if (mob.isRemoved() || mob.level() != traveler.level() || level() < member.species.level()
                    || !traveler.getMovement().isWithinCombatBoundary(mob)) recall(i);
        }
    }

    Mob resonanceTarget() {
        Mob best = null;
        float lowest = 1.0F;
        for (Member member : active) {
            if (member == null) continue;
            Mob mob = member.mob;
            if (!mob.isAlive() || mob.level() != traveler.level() || traveler.distanceToSqr(mob) > 256
                    || !traveler.getMovement().isWithinCombatBoundary(mob)) continue;
            float ratio = mob.getHealth() / mob.getMaxHealth();
            if (ratio < lowest && traveler.getMovement().hasLoadedLineOfSight(mob)) {
                lowest = ratio;
                best = mob;
            }
        }
        return best;
    }

    private Member candidate(int slot) {
        Member selected = formation[slot];
        if (selected == null || selected.missing || selected.species.level() > level() || selected.recovering(now())) selected = basics[slot];
        return active[slot] == null || active[slot] == basics[slot] && selected != basics[slot] ? selected : null;
    }

    public boolean tryStart(LivingEntity target) {
        if (casting() || cooldown > 0 || retry > 0 || traveler.mana().routineBudget() < COST || !available()
                || interrupted() || traveler.isOtherSkillCasting() || target == null || !traveler.getCombat().canEngage(target)
                || traveler.distanceToSqr(target) > TravelerRangedCombat.RANGE_SQUARED
                || !traveler.getMovement().hasLoadedLineOfSight(target)) return false;
        int count = 0;
        int budget = traveler.mana().routineBudget() / COST;
        Vec3 facing = target.position().subtract(traveler.position());
        double angle = Math.atan2(facing.z, facing.x);
        boolean needFront = true;
        for (Member member : active) if (member != null && !member.species.ranged()) needFront = false;
        for (int pass = 0; pass < 4 && count < budget; pass++) {
            boolean basicPass = pass >= 2;
            boolean frontPass = pass % 2 == 0;
            if (frontPass && !needFront) continue;
            for (int i = 0; i < SIZE && count < budget; i++) {
                Member member = candidate(i);
                if (member == null || pending[i] != null || (member.id == null) != basicPass
                        || frontPass && member.species.ranged()) continue;
                Vec3 point = findPoint(i, member, angle);
                if (point == null) continue;
                pending[i] = member;
                points[i] = point;
                count++;
                if (!member.species.ranged()) needFront = false;
                if (frontPass) break;
            }
        }
        if (count == 0) {
            retry = 20;
            return false;
        }
        start = traveler.level().getGameTime();
        success = -1;
        traveler.getNavigation().stop();
        traveler.getLookControl().setLookAt(target, 30, 30);
        traveler.syncSummon(start, points, success);
        return true;
    }

    private Vec3 findPoint(int slot, Member member, double angle) {
        Vec3 origin = traveler.isPassenger() ? traveler.getVehicle().position() : traveler.position();
        double radius = Math.min(5, Math.max(2.5, member.dimensions().width() + 0.75));
        for (int offset : OFFSETS) {
            double direction = angle + Math.toRadians(ANGLES[slot] + offset);
            BlockPos center = BlockPos.containing(origin.add(radius * Math.cos(direction), 0, radius * Math.sin(direction)));
            for (int dy : HEIGHTS) {
                Vec3 point = Vec3.atBottomCenterOf(center.offset(0, dy, 0));
                if (member.species.type() == EntityType.PHANTOM) point = point.add(0, 1, 0);
                boolean taken = false;
                for (int i = 0; i < SIZE; i++) {
                    if (points[i] != null && (points[i].subtract(point).horizontalDistanceSqr() < 1.44
                            || pending[i].dimensions().makeBoundingBox(points[i]).intersects(member.dimensions().makeBoundingBox(point)))) {
                        taken = true;
                        break;
                    }
                }
                if (!taken && safe(member, point)) return point;
            }
        }
        return null;
    }

    private boolean safe(Member member, Vec3 point) {
        if (!(traveler.level() instanceof ServerLevel world) || traveler.distanceToSqr(point) > 36) return false;
        BlockPos pos = BlockPos.containing(point);
        BlockPos ground = member.species.type() == EntityType.PHANTOM ? pos.below() : pos;
        if (!world.isPositionEntityTicking(pos) || !traveler.getMovement().isSafeCombatPosition(ground)
                || !traveler.getMovement().isWithinCombatBoundary(point)) return false;
        AABB box = member.dimensions().makeBoundingBox(point);
        if (!TravelerServants.loaded(world, BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) return false;
        if (box.maxY > world.getMaxBuildHeight() || !world.getWorldBorder().isWithinBounds(box)
                || !world.noCollision(null, box) || world.containsAnyLiquid(box)
                || !world.getEntities((net.minecraft.world.entity.Entity) null, box, e -> e.isAlive() && !e.isSpectator()
                        && (e instanceof LivingEntity || e.canBeCollidedWith())).isEmpty()) return false;
        Vec3 eye = traveler.getEyePosition();
        for (int i = 1; i <= 12; i++) {
            BlockPos sample = BlockPos.containing(eye.lerp(point, i / 12.0));
            if (world.getChunkSource().getChunkNow(sample.getX() >> 4, sample.getZ() >> 4) == null) return false;
        }
        return world.clip(new ClipContext(eye, point.add(0, 0.15, 0), ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, traveler)).getType() == HitResult.Type.MISS;
    }

    private void commit() {
        success = 0;
        for (int i = 0; i < SIZE; i++) {
            Member member = pending[i];
            if (member == null || candidate(i) != member || member.mob != null || traveler.mana().routineBudget() < COST
                    || !safe(member, points[i])) continue;
            Mob mob = TravelerServants.spawn(traveler, i, member.template, member.source, member.baseHealth, member.deploymentName(), member.ratio, points[i], commands(member));
            if (mob == null) continue;
            if (!casting() || !available() || !mob.isAlive() || !traveler.mana().trySpend(COST)) {
                mob.discard();
                if (!casting()) return;
                continue;
            }
            recall(i);
            member.mob = mob;
            active[i] = member;
            success |= 1 << i;
            cooldown = COOLDOWN;
        }
        if (success == 0) retry = 20;
        traveler.syncSummon(start, points, success);
    }

    public void cancelCasting() {
        if (!casting()) return;
        if (success < 0) retry = 20;
        start = -1;
        success = -1;
        Arrays.fill(pending, null);
        points = new Vec3[SIZE];
        traveler.syncSummon(-1, points, -1);
    }

    public boolean owns(Mob mob) {
        for (Member member : active) if (member != null && member.mob == mob) return true;
        return false;
    }

    private void detach(Member member, boolean dead) {
        for (int i = 0; i < SIZE; i++) if (active[i] == member) active[i] = null;
        if (dead) {
            member.ratio = member.id == null ? 1 : 0;
            if (member.id != null) member.recoverAt = now() + recoveryTicks(member);
        } else member.ratio = member.healthRatio();
        member.mob = null;
    }

    private void recall(int slot) {
        Member member = active[slot];
        if (member == null) return;
        Mob mob = member.mob;
        detach(member, mob.isDeadOrDying());
        if (!mob.isRemoved()) mob.discard();
    }

    public void onDeath(Mob mob) {
        for (Member member : active) if (member != null && member.mob == mob) detach(member, true);
    }

    public void onLeave(Mob mob) {
        for (Member member : active) if (member != null && member.mob == mob) detach(member, mob.isDeadOrDying());
    }

    public void withdraw() {
        cancelCasting();
        bait = java.util.List.of();
        strengthUntil = 0;
        nextBaitScan = 0;
        for (int slot = 0; slot < SIZE; slot++) recall(slot);
    }

    boolean full(String source) {
        return contracts.values().stream().filter(member -> member.source.equals(source)).limit(PER_SOURCE).count() >= PER_SOURCE;
    }

    void recruit(ContractRules.Candidate candidate) {
        if (!available() || full(candidate.source())) return;
        String source = candidate.source();
        Component description = BuiltInRegistries.ENTITY_TYPE.get(net.minecraft.resources.ResourceLocation.parse(source)).getDescription();
        ServerPlayer owner = ((ServerLevel) traveler.level()).getServer().getPlayerList()
                .getPlayer(traveler.ownerId().orElseThrow());
        if (level() < candidate.level()) {
            if (owner != null) owner.displayClientMessage(Component.translatable("message.traveler.legion.level", candidate.level()), true);
            return;
        }
        Member member = Member.contract(UUID.randomUUID(), source, candidate.quality(), candidate.level(),
                candidate.ranged(), candidate.baseHealth());
        member.name = cleanName(candidate.name());
        contracts.put(member.id, member);
        TravelerRoster.recordAlive(traveler);
        if (owner != null) owner.displayClientMessage(Component.translatable("message.traveler.legion.recruited",
                member.name.isEmpty() ? description : Component.literal(member.name)), true);
    }

    private static String cleanName(String name) {
        String stripped = name.strip();
        return stripped.length() <= 20 && stripped.chars().noneMatch(c -> c == 167 || Character.isISOControl(c)) ? stripped : "";
    }

    private int slotOf(Member member) {
        for (int i = 0; i < SIZE; i++) if (formation[i] == member) return i;
        return -1;
    }

    private void move(Member member, int slot) {
        int previous = slotOf(member);
        if (previous >= 0) {
            recall(previous);
            formation[previous] = null;
        }
        if (slot >= 0) {
            recall(slot);
            if (formation[slot] == commander) commander = null;
            formation[slot] = member;
        } else if (commander == member) commander = null;
    }

    public void manage(ServerPlayer player, int action, UUID id, int slot, String name) {
        if (!available() || !traveler.canManage(player) || traveler.mana().inCombat()) return;
        Member member = contracts.get(id);
        if (member == null || member.missing && (action == 1 || action == 4 || action == 8)) return;
        switch (action) {
            case 1 -> {
                if (slot < 0 || slot >= SIZE || slotOf(member) == slot || level() < member.species.level()) return;
                move(member, slot);
            }
            case 2 -> move(member, -1);
            case 3 -> {
                String clean = cleanName(name);
                if (!name.isBlank() && clean.isEmpty()) return;
                member.name = clean;
                if (member.mob != null) member.mob.setCustomName(member.deploymentName());
            }
            case 4 -> {
                if (!member.recovering(now())) return;
                ItemStack pearl = ItemStack.EMPTY;
                for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
                    ItemStack item = player.getInventory().getItem(i);
                    if (item.is(Items.ENDER_PEARL)) {
                        pearl = item;
                        break;
                    }
                }
                if (pearl.isEmpty()) {
                    player.displayClientMessage(Component.translatable("message.traveler.legion.pearl"), true);
                    return;
                }
                member.recoverAt = 0;
                member.ratio = 1;
                pearl.shrink(1);
                player.getInventory().setChanged();
            }
            case 5 -> {
                move(member, -1);
                contracts.remove(id);
            }
            case 8, 9 -> {
                if (level() < NecromancerAbility.NETHER_COMMANDER.unlockLevel() || slotOf(member) < 0
                        || (action == 9) != (member == commander)) return;
                Member previous = commander;
                commander = action == 8 ? member : null;
                if (previous != null && previous.mob != null) TravelerServants.rank(previous.mob, level(), false);
                if (commander != null && commander.mob != null) TravelerServants.rank(commander.mob, level(), true);
            }
            default -> { return; }
        }
        TravelerRoster.recordAlive(traveler);
    }

    private CompoundTag describe(Member member) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("Id", member.id);
        tag.putString("Source", member.source);
        tag.putInt("Level", member.species.level());
        tag.putString("Quality", member.species.quality());
        tag.putBoolean("Ranged", member.species.ranged());
        tag.putFloat("BaseHealth", member.baseHealth);
        tag.putString("Name", member.name);
        tag.putBoolean("Commander", member == commander);
        tag.putInt("Slot", slotOf(member));
        return tag;
    }

    public CompoundTag snapshot() {
        CompoundTag result = new CompoundTag();
        result.putBoolean("InCombat", traveler.mana().inCombat());
        result.putInt("PerSource", PER_SOURCE);
        ListTag groups = new ListTag();
        Map<String, ListTag> members = new LinkedHashMap<>();
        Map<String, Species> catalog = new LinkedHashMap<>();
        SPECIES.keySet().stream().sorted(java.util.Comparator.comparingInt((String id) -> SPECIES.get(id).level())
                .thenComparing(java.util.Comparator.naturalOrder())).forEach(id -> catalog.put(id, SPECIES.get(id)));
        for (Member member : contracts.values()) catalog.putIfAbsent(member.source, member.species);
        catalog.forEach((source, species) -> {
            CompoundTag group = new CompoundTag();
            group.putString("Source", source);
            group.putBoolean("Missing", !BuiltInRegistries.ENTITY_TYPE.containsKey(net.minecraft.resources.ResourceLocation.parse(source)));
            group.putInt("Level", species.level());
            group.putBoolean("Ranged", species.ranged());
            group.putString("Quality", species.quality());
            ListTag entries = new ListTag();
            members.put(source, entries);
            group.put("Entries", entries);
            groups.add(group);
        });
        long time = now();
        for (Member member : contracts.values()) {
            member.recovering(time);
            CompoundTag tag = describe(member);
            float max = member.mob == null ? TravelerServants.maximum(member.template, member.baseHealth, level(), commands(member)) : member.mob.getMaxHealth();
            tag.putFloat("MaxHealth", max);
            tag.putFloat("Health", max * member.healthRatio());
            tag.putInt("Recovery", Math.clamp(member.recoverAt - time, 0, 6000));
            tag.putBoolean("Active", member.mob != null);
            tag.putBoolean("Missing", member.missing);
            tag.putString("Template", member.template);
            members.get(member.source).add(tag);
        }
        result.put("Groups", groups);
        return result;
    }

    public CompoundTag save() {
        CompoundTag result = new CompoundTag();
        result.putInt("Cooldown", cooldown);
        ListTag entries = new ListTag();
        for (Member member : contracts.values()) {
            CompoundTag tag = describe(member);
            boolean dying = member.mob != null && member.mob.isDeadOrDying();
            tag.putLong("RecoverAt", dying ? now() + recoveryTicks(member) : member.recoverAt);
            tag.putFloat("Ratio", member.healthRatio());
            entries.add(tag);
        }
        result.put("Entries", entries);
        for (int i = 0; i < SIZE; i++) {
            float ratio = basics[i].healthRatio();
            result.putFloat("Basic" + i, ratio > 0 ? ratio : 1);
        }
        return result;
    }

    private static float ratio(float value) {
        return Float.isFinite(value) && value > 0 && value <= 1 ? value : 1;
    }

    public void load(CompoundTag tag) {
        withdraw();
        commander = null;
        contracts.clear();
        Arrays.fill(formation, null);
        idle = retry = 0;
        cooldown = Math.clamp(tag.getInt("Cooldown"), 0, COOLDOWN);
        for (int i = 0; i < SIZE; i++) basics[i].ratio = ratio(tag.getFloat("Basic" + i));
        ListTag entries = tag.getList("Entries", Tag.TAG_COMPOUND);
        // The quota only applies to new recruits. Older rosters may exceed it.
        for (int i = 0; i < entries.size(); i++) {
            CompoundTag entry = entries.getCompound(i);
            String source = entry.getString("Source");
            if (!entry.hasUUID("Id") || net.minecraft.resources.ResourceLocation.tryParse(source) == null) continue;
            UUID id = entry.getUUID("Id");
            if (contracts.containsKey(id)) continue;
            Member member;
            if (!entry.contains("Quality") && SPECIES.containsKey(source)) {
                member = new Member(id, source);
            } else {
                String quality = entry.getString("Quality");
                int cap = switch (quality) {
                    case "common" -> 20;
                    case "special" -> 24;
                    case "elite" -> 30;
                    default -> 0;
                };
                int required = entry.getInt("Level");
                float health = entry.getFloat("BaseHealth");
                if (cap == 0 || required < 1 || required > 16 || !Float.isFinite(health) || health < 0
                        || health == 0 && !SPECIES.containsKey(source)) continue;
                member = Member.contract(id, source, quality, required, entry.getBoolean("Ranged"), Math.min(cap, health));
            }
            member.name = cleanName(entry.getString("Name"));
            member.recoverAt = Math.max(0, entry.getLong("RecoverAt"));
            member.ratio = member.recoverAt > 0 ? 0 : ratio(entry.getFloat("Ratio"));
            contracts.put(id, member);
            int slot = entry.getInt("Slot");
            if (slot >= 0 && slot < SIZE && formation[slot] == null) {
                move(member, slot);
                if (commander == null && entry.getBoolean("Commander")) commander = member;
            }
        }
    }
}
