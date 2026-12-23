package com.traveler.entity;

import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.CombatRules;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.SpectralArrow;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

public final class TravelerRangedProjectiles {
    private static final String SHOT_MARKER = "traveler:ranger_arrow";
    private static final ResourceKey<DamageType> BLEED_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "ranger_bleed"));
    private static final ResourceKey<DamageType> TRUE_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "ranger_true_damage"));
    private static final ResourceKey<DamageType> RAIN_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,
            ResourceLocation.fromNamespaceAndPath("traveler", "ranger_arrow_rain"));
    private static final Map<Projectile, Shot> SHOTS = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID, Bleed>> BLEEDS = new WeakHashMap<>();
    private static final Map<LivingEntity, Map<UUID, Vulnerability>> PERSONAL_VULNERABILITIES = new WeakHashMap<>();
    private static final Map<TravelerEntity, RainCast> RAIN_CASTS = new WeakHashMap<>();
    private static final ThreadLocal<Launch> LAUNCHING = new ThreadLocal<>();

    private TravelerRangedProjectiles() {
    }

    static void beginShot(TravelerEntity traveler, boolean ricochet, boolean aerial, boolean piercing, boolean skystrike,
            int effect, double multiplier, boolean empowered, boolean hunter, @Nullable Vec3 rainAim) {
        Cast cast = new Cast(traveler, ricochet, aerial, piercing, skystrike, effect, multiplier, empowered, hunter);
        cast.rainAim = rainAim;
        LAUNCHING.set(new Launch(cast));
    }

    static boolean canStartArrowRain(TravelerEntity caster, Vec3 aim) {
        return caster.getEyePosition().distanceToSqr(aim) <= 400.0
                && visibleSegment(caster, caster.getEyePosition(), aim)
                && rainGround(caster, aim) != null;
    }

    @Nullable
    private static Vec3 rainGround(TravelerEntity caster, Vec3 point) {
        Vec3 top = point.add(0.0, 0.05, 0.0);
        Vec3 bottom = point.add(0.0, -6.0, 0.0);
        if (!allowedSegment(caster, top, bottom)) {
            return null;
        }
        BlockHitResult hit = caster.level().clip(new ClipContext(top, bottom, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, caster));
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != net.minecraft.core.Direction.UP) {
            return null;
        }
        Vec3 ground = hit.getLocation();
        Vec3 start = ground.add(0.0, 0.08, 0.0);
        Vec3 sky = ground.add(0.0, 8.0, 0.0);
        return visibleSegment(caster, start, sky) && caster.level().getFluidState(BlockPos.containing(start)).isEmpty()
                && !caster.level().getBlockState(hit.getBlockPos()).is(net.minecraft.tags.BlockTags.FIRE)
                ? ground : null;
    }

    static boolean tickArrowRain(TravelerEntity caster) {
        RainCast rain = RAIN_CASTS.get(caster);
        if (rain == null || rain.failed || !validCastSource(rain.cast, caster.level())) {
            return false;
        }
        long now = caster.level().getGameTime();
        if (rain.center == null) {
            return !rain.guide.isRemoved() && now - rain.launchedAt < 20;
        }
        int due = Math.min(20, (int) ((now - rain.locatedAt + 1) * 20 / 50));
        while (rain.spawned < due) {
            spawnArrowRainArrow(rain, rain.spawned++);
        }
        if (rain.spawned < 20) {
            return true;
        }
        // 正常完成只解除施法占用，区域光环由客户端按动画时长自行淡出。
        RAIN_CASTS.remove(caster);
        return false;
    }

    private static void locateArrowRain(RainCast rain, Vec3 point) {
        rain.center = rainGround(rain.cast.caster, point);
        if (rain.center == null) {
            rain.failed = true;
            return;
        }
        rain.locatedAt = rain.cast.caster.level().getGameTime();
        TravelerNetwork.sendRangerRainArea(rain.cast.caster, rain.center, true);
    }

    private static void spawnArrowRainArrow(RainCast rain, int index) {
        Cast cast = rain.cast;
        TravelerEntity caster = cast.caster;
        if (!(caster.level() instanceof ServerLevel level) || rain.center == null) {
            return;
        }
        Vec3 center = rain.center;
        List<LivingEntity> enemies = level.getEntitiesOfClass(LivingEntity.class, new AABB(center, center).inflate(6.0),
                enemy -> caster.getCombat().canAffectWithSkill(enemy)
                        && enemy.position().subtract(center).horizontalDistanceSqr() <= 36.0
                        && cast.rainHits.getOrDefault(enemy.getUUID(), 0) < 6);
        Vec3 point;
        if (!enemies.isEmpty() && index % 4 != 3) {
            LivingEntity target = enemies.get(caster.getRandom().nextInt(enemies.size()));
            point = target.getBoundingBox().getCenter().add((caster.getRandom().nextDouble() - 0.5) * 0.8,
                    0.0, (caster.getRandom().nextDouble() - 0.5) * 0.8);
        } else {
            double angle = caster.getRandom().nextDouble() * Math.PI * 2.0;
            double radius = Math.sqrt(caster.getRandom().nextDouble()) * 4.0;
            point = center.add(Math.cos(angle) * radius, 0.0, Math.sin(angle) * radius);
        }
        Vec3 offset = point.subtract(center).multiply(1.0, 0.0, 1.0);
        if (offset.lengthSqr() > 16.0) {
            offset = offset.normalize().scale(4.0);
        }
        Vec3 origin = center.add(offset.x, 8.0, offset.z);
        if (!allowedSegment(caster, origin, origin.add(0.0, -12.0, 0.0))) {
            return;
        }
        AbstractArrow arrow = cast.spectral ? new RicochetSpectralArrow(level, cast) : new RicochetArrow(level, cast);
        CompoundTag template = cast.arrowTemplate.copy();
        // setPierceLevel 是 AbstractArrow 的私有方法，穿透等级只能经 NBT 设置。
        template.putByte("PierceLevel", (byte) 0);
        arrow.load(template);
        arrow.setPos(origin);
        arrow.setOwner(caster);
        arrow.setNoGravity(true);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        arrow.setCritArrow(false);
        arrow.shoot(0.0, -1.0, 0.0, 1.2F, 0.0F);
        arrow.getPersistentData().putBoolean(SHOT_MARKER, true);
        Shot shot = new Shot(cast, origin, 0, 12.0);
        shot.guide = false;
        shot.rainDrop = true;
        SHOTS.put(arrow, shot);
        if (level.addFreshEntity(arrow)) {
            TravelerNetwork.sendRangerArrowSegment(caster, arrow.getId(), origin, arrow.getDeltaMovement(), 0, 4);
        } else {
            SHOTS.remove(arrow);
        }
    }

    static void endArrowRain(TravelerEntity caster) {
        RainCast rain = RAIN_CASTS.remove(caster);
        if (rain != null && !rain.guide.isRemoved()) {
            rain.guide.discard();
        }
    }
    static boolean endShot(TravelerEntity traveler) {
        Launch launch = LAUNCHING.get();
        LAUNCHING.remove();
        if (launch == null || launch.cast.caster != traveler) {
            return false;
        }
        boolean fired = false;
        for (Projectile arrow : launch.arrows) {
            Shot shot = SHOTS.get(arrow);
            if (shot != null && !arrow.isRemoved() && traveler.level().getEntity(arrow.getId()) == arrow) {
                fired = true;
                if (shot.guide) {
                    RAIN_CASTS.put(traveler, new RainCast(shot.cast, arrow, traveler.level().getGameTime()));
                }
                if (shot.cast.isSkill()) {
                    TravelerNetwork.sendRangerArrowSegment(traveler, arrow.getId(), arrow.position(), arrow.getDeltaMovement(), 0,
                            shot.cast.effect());
                }
            }
        }
        if (fired && !launch.cast.isSkill()) {
            TravelerRangedCombat.OrdinaryArrowBonuses bonuses = traveler.getRangedCombat().consumeOrdinaryArrowBonuses();
            launch.cast.momentumBonus = bonuses.momentumBonus();
            launch.cast.forcedCritical = bonuses.forcedCritical();
        }
        return fired;
    }

    public static void onJoin(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof Projectile arrow)) {
            return;
        }
        if (SHOTS.containsKey(arrow)) {
            return;
        }
        if (arrow.getPersistentData().getBoolean(SHOT_MARKER)) {
            event.setCanceled(true);
            return;
        }
        Launch launch = LAUNCHING.get();
        if (launch == null || arrow.getOwner() != launch.cast.caster) {
            return;
        }
        if (!(arrow instanceof AbstractArrow standardArrow) || launch.cast.isSkill() && !launch.arrows.isEmpty()) {
            event.setCanceled(true);
            return;
        }
        standardArrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        standardArrow.setCritArrow(false);
        launch.cast.arrowTemplate = standardArrow.saveWithoutId(new CompoundTag());
        launch.cast.arrowTemplate.remove("UUID");
        launch.cast.arrowTemplate.putByte("PierceLevel", (byte) 0);
        launch.cast.spectral = standardArrow instanceof SpectralArrow;
        launch.cast.speed = standardArrow.getDeltaMovement().length();
        launch.cast.baseDamage = standardArrow.getBaseDamage();
        ItemStack weapon = standardArrow.getWeaponItem();
        launch.cast.weapon = weapon == null ? ItemStack.EMPTY : weapon.copy();
        if (launch.cast.isSkill() && !(standardArrow instanceof RicochetArrow)
                && !(standardArrow instanceof RicochetSpectralArrow)) {
            event.setCanceled(true);
            level.addFreshEntity(createSkillArrow(level, standardArrow, launch.cast));
            return;
        }
        arrow.getPersistentData().putBoolean(SHOT_MARKER, true);
        SHOTS.put(arrow, new Shot(launch.cast, arrow.position(), 0, 20.0));
        launch.arrows.add(arrow);
    }

    public static void onTickPre(EntityTickEvent.Pre event) {
        if (event.getEntity().level().isClientSide) {
            return;
        }
        if (event.getEntity() instanceof LivingEntity target) {
            tickBleeds(target);
        }
        if (!(event.getEntity() instanceof Projectile arrow)) {
            return;
        }
        Shot shot = SHOTS.get(arrow);
        if (shot == null) {
            return;
        }
        shot.distance += shot.lastPosition.distanceTo(arrow.position());
        shot.lastPosition = arrow.position();
        Vec3 motion = arrow.getDeltaMovement();
        double remaining = shot.range - shot.distance;
        if (!validSource(arrow, shot) || remaining <= 0.0001 || arrow.tickCount >= 100 || shot.finished) {
            arrow.discard();
            event.setCanceled(true);
            return;
        }
        shot.exhausted = motion.length() >= remaining;
        shot.unclippedMotion = motion;
        Vec3 step = shot.exhausted ? motion.normalize().scale(remaining) : motion;
        if (shot.guide) {
            RainCast rain = RAIN_CASTS.get(shot.cast.caster);
            if (rain == null || rain.cast != shot.cast || rain.failed
                    || arrow.level().getGameTime() - rain.launchedAt >= 20) {
                arrow.discard();
                event.setCanceled(true);
                return;
            }
            Vec3 toAim = shot.cast.rainAim.subtract(arrow.position());
            double speed = Math.max(0.6, motion.length());
            shot.guideReachesAim = toAim.length() <= speed + 0.05;
            step = shot.guideReachesAim ? toAim : toAim.normalize().scale(speed);
            arrow.setDeltaMovement(step);
        }
        if (!allowedSegment(shot.cast.caster, arrow.position(), arrow.position().add(step))) {
            arrow.discard();
            event.setCanceled(true);
            return;
        }
        if (shot.cast.piercing) {
            BlockHitResult block = arrow.level().clip(new ClipContext(arrow.position(), arrow.position().add(step),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, arrow));
            shot.blockHit = block.getType() == HitResult.Type.BLOCK ? block : null;
        }
        if (shot.exhausted || shot.guideReachesAim) {
            arrow.setDeltaMovement(step);
        }
    }

    public static void onTickPost(EntityTickEvent.Post event) {
        if (!event.getEntity().level().isClientSide && event.getEntity() instanceof Projectile arrow) {
            Shot shot = SHOTS.get(arrow);
            if (shot != null && shot.guide && shot.guideReachesAim && !arrow.isRemoved()
                    && validSource(arrow, shot)) {
                RainCast rain = RAIN_CASTS.get(shot.cast.caster);
                if (rain != null && rain.cast == shot.cast) {
                    locateArrowRain(rain, shot.cast.rainAim);
                }
                TravelerNetwork.sendRangerArrowImpact(shot.cast.caster, arrow.getId(), shot.cast.rainAim,
                        shot.unclippedMotion, 0, 3, false);
                shot.finished = true;
                arrow.discard();
                return;
            }
            // Vanilla drops the block result after piercing an entity in the same tick.
            if (shot != null && shot.cast.piercing && shot.blockHit != null && !shot.finished && !arrow.isRemoved()
                    && validSource(arrow, shot)) {
                Vec3 point = shot.blockHit.getLocation();
                TravelerNetwork.sendRangerArrowImpact(shot.cast.caster, arrow.getId(), point, shot.unclippedMotion, 0, 2, false);
                if (arrow instanceof RicochetArrow skillArrow) {
                    skillArrow.hitPiercingBlock(shot.blockHit);
                } else if (arrow instanceof RicochetSpectralArrow skillArrow) {
                    skillArrow.hitPiercingBlock(shot.blockHit);
                }
                arrow.setPos(point);
                shot.finished = true;
            }
            if (shot != null && (shot.exhausted || shot.finished)) {
                arrow.discard();
            }
        }
    }

    public static void onImpact(ProjectileImpactEvent event) {
        Projectile arrow = event.getProjectile();
        Shot shot = SHOTS.get(arrow);
        if (shot == null || arrow.level().isClientSide) {
            return;
        }
        Vec3 hit = event.getRayTraceResult().getLocation();
        if (event.getRayTraceResult() instanceof EntityHitResult entityHit) {
            // 原生实体命中结果只带脚底坐标，特效与后继须使用扫掠接触点。
            hit = entityHit.getEntity().getBoundingBox().inflate(0.3)
                    .clip(arrow.position(), arrow.position().add(arrow.getDeltaMovement())).orElse(hit);
        }
        shot.hitPosition = hit;
        boolean validPath = !shot.finished && validSource(arrow, shot)
                && shot.distance + shot.lastPosition.distanceTo(hit) <= shot.range + 0.0001
                && allowedSegment(shot.cast.caster, arrow.position(), hit);
        if (shot.guide) {
            RainCast rain = RAIN_CASTS.get(shot.cast.caster);
            if (rain != null && rain.cast == shot.cast) {
                boolean locates = validPath && event.getRayTraceResult() instanceof EntityHitResult entityHit
                        && entityHit.getEntity() instanceof LivingEntity target
                        && shot.cast.caster.getCombat().canAffectWithSkill(target);
                if (validPath && event.getRayTraceResult() instanceof BlockHitResult blockHit
                        && blockHit.getDirection() == net.minecraft.core.Direction.UP) {
                    Vec3 plannedGround = rainGround(shot.cast.caster, shot.cast.rainAim);
                    locates = plannedGround != null && plannedGround.distanceToSqr(hit) <= 0.04;
                }
                if (locates) {
                    locateArrowRain(rain, hit);
                } else {
                    rain.failed = true;
                }
            }
            if (validPath) {
                TravelerNetwork.sendRangerArrowImpact(shot.cast.caster, arrow.getId(), hit,
                        arrow.getDeltaMovement(), 0, 3, false);
            }
            event.setCanceled(true);
            arrow.discard();
            return;
        }
        boolean valid = validPath;
        if (event.getRayTraceResult() instanceof EntityHitResult entityHit) {
            Entity victim = entityHit.getEntity();
            valid &= victim instanceof LivingEntity living && shot.cast.caster.getCombat().canAffectWithSkill(living)
                    && shot.hitTargets.add(victim.getUUID());
            if (valid && shot.cast.ricochet) {
                valid = shot.cast.hitTargets.size() < 3 && shot.cast.hitTargets.add(victim.getUUID());
            } else if (valid && shot.cast.piercing) {
                valid = shot.cast.hitTargets.add(victim.getUUID());
            }
            if (shot.rainDrop || shot.cast.hunter || shot.cast.skystrike) {
                valid &= !shot.rainDrop || shot.cast.rainHits.getOrDefault(victim.getUUID(), 0) < 6;
                shot.finished = true;
            }
            if (valid) {
                if (shot.cast.ricochet) {
                    shot.finished = true;
                    arrow.setDeltaMovement(shot.unclippedMotion.normalize().scale(shot.cast.speed));
                    spawnRicochet(arrow, shot, hit);
                } else if (shot.exhausted && !shot.cast.piercing) {
                    arrow.setDeltaMovement(shot.unclippedMotion);
                }
            }
        } else {
            shot.finished = true;
        }
        if (validPath && shot.cast.isSkill()) {
            boolean continuesFlight = valid && !shot.finished
                    && (shot.cast.piercing || !shot.exhausted && shot.cast.aerial
                            && arrow instanceof AbstractArrow standardArrow && standardArrow.getPierceLevel() > 0);
            TravelerNetwork.sendRangerArrowImpact(shot.cast.caster, arrow.getId(), hit, arrow.getDeltaMovement(), shot.hop,
                    shot.effect(), continuesFlight);
        }
        if (!valid) {
            event.setCanceled(true);
            arrow.discard();
        }
    }

    private static AbstractArrow createSkillArrow(ServerLevel level, AbstractArrow original, Cast cast) {
        AbstractArrow skillArrow = original instanceof SpectralArrow
                ? new RicochetSpectralArrow(level, cast) : new RicochetArrow(level, cast);
        CompoundTag tag = original.saveWithoutId(new CompoundTag());
        tag.remove("UUID");
        if (cast.piercing) {
            tag.putByte("PierceLevel", (byte) 127);
        } else if (cast.hunter || cast.skystrike || cast.rainAim != null) {
            tag.putByte("PierceLevel", (byte) 0);
        }
        skillArrow.load(tag);
        skillArrow.setPos(original.position());
        skillArrow.setDeltaMovement(original.getDeltaMovement());
        skillArrow.setYRot(original.getYRot());
        skillArrow.setXRot(original.getXRot());
        skillArrow.setOwner(cast.caster);
        if (cast.piercing || cast.rainAim != null) {
            skillArrow.setNoGravity(true);
        }
        return skillArrow;
    }

    private static void spawnRicochet(Projectile previous, Shot shot, Vec3 origin) {
        Cast cast = shot.cast;
        if (!(previous.level() instanceof ServerLevel level) || cast.hitTargets.size() >= 3
                || !validSource(previous, shot)) {
            return;
        }
        LivingEntity next = level.getEntitiesOfClass(LivingEntity.class, new AABB(origin, origin).inflate(5.0),
                target -> !cast.hitTargets.contains(target.getUUID()) && cast.caster.getCombat().canAffectWithSkill(target)
                        && origin.distanceToSqr(target.getBoundingBox().getCenter()) <= 25.0
                        && visibleSegment(cast.caster, origin, target.getBoundingBox().getCenter()))
                .stream().sorted(Comparator.comparingDouble((LivingEntity target) -> target.getHealth()).reversed()
                        .thenComparingDouble(target -> origin.distanceToSqr(target.getBoundingBox().getCenter()))
                        .thenComparingInt(LivingEntity::getId)).findFirst().orElse(null);
        if (next == null) {
            return;
        }
        AbstractArrow arrow = cast.spectral ? new RicochetSpectralArrow(level, cast) : new RicochetArrow(level, cast);
        arrow.load(cast.arrowTemplate.copy());
        arrow.setPos(origin);
        arrow.setOwner(cast.caster);
        arrow.pickup = AbstractArrow.Pickup.DISALLOWED;
        arrow.setCritArrow(false);
        Vec3 aim = next.getBoundingBox().getCenter().subtract(origin);
        double flightTicks = aim.length() / cast.speed;
        Vec3 direction = aim.add(0.0, 0.025 * flightTicks * flightTicks, 0.0);
        arrow.shoot(direction.x, direction.y, direction.z, (float) cast.speed, 0.0F);
        arrow.getPersistentData().putBoolean(SHOT_MARKER, true);
        int hop = shot.hop + 1;
        SHOTS.put(arrow, new Shot(cast, origin, hop, 5.0));
        if (level.addFreshEntity(arrow)) {
            TravelerNetwork.sendRangerArrowSegment(cast.caster, arrow.getId(), origin, arrow.getDeltaMovement(), hop, 0);
        } else {
            SHOTS.remove(arrow);
        }
    }

    private static float snapshotDamage(Cast cast, ServerLevel level, LivingEntity target, DamageSource source) {
        double base = cast.weapon.isEmpty() ? cast.baseDamage
                : EnchantmentHelper.modifyDamage(level, cast.weapon, target, source, (float) cast.baseDamage);
        return Mth.ceil(Mth.clamp(cast.speed * base, 0.0, Integer.MAX_VALUE));
    }

    @Nullable
    private static DamageSource hurtSnapshotTarget(AbstractArrow arrow, EntityHitResult result, Cast cast) {
        if (!(arrow.level() instanceof ServerLevel level) || !(result.getEntity() instanceof LivingEntity target)) {
            return null;
        }
        Shot shot = SHOTS.get(arrow);
        if (shot == null || !validSource(arrow, shot) || !cast.caster.getCombat().canAffectWithSkill(target)) {
            return null;
        }
        DamageSource source = shot.rainDrop
                ? new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE).getOrThrow(RAIN_DAMAGE),
                        arrow, cast.caster)
                : arrow.damageSources().arrow(arrow, cast.caster);
        float damage = snapshotDamage(cast, level, target, source);
        TravelerArmorBreak.refreshArmor(target);
        cast.caster.setLastHurtMob(target);
        int fireTicks = target.getRemainingFireTicks();
        if (arrow.isOnFire() && target.getType() != EntityType.ENDERMAN) {
            target.igniteForSeconds(5.0F);
        }
        boolean hurt = target.hurt(source, damage);
        if (!hurt) {
            target.setRemainingFireTicks(fireTicks);
        }
        if (cast.piercing && target.isAlive() && shot.effectiveTargets.contains(target.getUUID())) {
            BLEEDS.computeIfAbsent(target, ignored -> new HashMap<>()).put(cast.caster.getUUID(),
                    new Bleed(cast, damage, level.getGameTime() + 20));
            if (cast.armorInsight) {
                target.addEffect(new MobEffectInstance(TravelerRegistries.ARMOR_INSIGHT, 100, 0, false, false, true), cast.caster);
                TravelerArmorBreak.sync(target);
            }
        }
        return hurt && target.getType() != EntityType.ENDERMAN ? source : null;
    }

    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (event.getEntity().level().isClientSide || !(event.getSource().getDirectEntity() instanceof Projectile arrow)) {
            return;
        }
        Shot shot = SHOTS.get(arrow);
        if (shot == null) {
            return;
        }
        UUID target = event.getEntity().getUUID();
        if (shot.guide || shot.rainDrop && shot.cast.rainHits.getOrDefault(target, 0) >= 6) {
            event.setCanceled(true);
            return;
        }
        if (!validSource(arrow, shot) || !shot.cast.caster.getCombat().canAffectWithSkill(event.getEntity())
                || !shot.hitTargets.contains(target) || !shot.damageTargets.add(target)) {
            event.setCanceled(true);
            return;
        }
        shot.damageSource = event.getSource();
        shot.directBaseDamage = shot.cast.isSkill()
                ? snapshotDamage(shot.cast, (ServerLevel) arrow.level(), event.getEntity(), event.getSource())
                : event.getAmount();
        boolean skystrikeBonus = shot.cast.skystrike && TravelerStun.isStunned(event.getEntity());
        double attackMultiplier = shot.cast.skillMultiplier + (skystrikeBonus ? 0.3 : 0.0);
        double critChance = !shot.cast.isSkill() && shot.cast.caster.getProgression().getLevel() >= 3 ? 0.05 : 0.0;
        if (critChance > 0.0 && shot.cast.weakpointInsight
                && (hasAnyBleed(event.getEntity()) || TravelerStun.isStunned(event.getEntity()))) {
            critChance += 0.1;
        }
        shot.criticalHit = shot.cast.forcedCritical || shot.criticalRoll < critChance;
        double multiplier = attackMultiplier
                * (1.0 + shot.cast.stringForceBonus + shot.cast.momentumBonus + conditionalBonus(shot.cast, event.getEntity()))
                * (shot.criticalHit ? shot.cast.criticalMultiplier : 1.0);
        event.setAmount((float) (shot.directBaseDamage * multiplier));
        if (shot.cast.piercing) {
            LivingEntity victim = event.getEntity();
            event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, reduction) -> {
                double currentBreak = TravelerArmorBreak.getReduction(victim);
                double attackBreak = Math.max(currentBreak, shot.cast.armorInsight ? 0.15 : 0.0);
                float effectiveArmor = (float) (victim.getAttributeValue(Attributes.ARMOR)
                        * (1.0 - attackBreak) / (1.0 - currentBreak) * 0.6);
                float damage = container.getNewDamage();
                return damage - CombatRules.getDamageAfterAbsorb(victim, damage, container.getSource(), effectiveArmor,
                        (float) victim.getAttributeValue(Attributes.ARMOR_TOUGHNESS));
            });
        }
    }

    private static double conditionalBonus(Cast cast, LivingEntity target) {
        double bonus = cast.weakpoint && target.getHealth() > target.getMaxHealth() * 0.7F ? 0.1 : 0.0;
        if (cast.weakpointInsight && (hasAnyBleed(target) || TravelerStun.isStunned(target))) {
            bonus += 0.15;
        }
        Map<UUID, Vulnerability> vulnerabilities = PERSONAL_VULNERABILITIES.get(target);
        Vulnerability vulnerability = vulnerabilities == null ? null : vulnerabilities.get(cast.caster.getUUID());
        if (vulnerability != null && validCastSource(vulnerability.cast, target.level())) {
            long now = target.level().getGameTime();
            if (vulnerability.hunterExpiresAt > now) {
                bonus += 0.25;
            }
            if (vulnerability.precisionExpiresAt > now) {
                bonus += 0.1;
            }
        }
        return bonus;
    }

    private static boolean hasAnyBleed(LivingEntity target) {
        Map<UUID, Bleed> sources = BLEEDS.get(target);
        return sources != null && sources.values().stream().anyMatch(bleed -> bleed.pulses > 0
                && validCastSource(bleed.cast, target.level())
                && bleed.cast.caster.getCombat().canAffectWithSkill(target));
    }

    public static void onDamage(LivingDamageEvent.Post event) {
        if (event.getEntity().level().isClientSide || !(event.getSource().getDirectEntity() instanceof Projectile arrow)) {
            return;
        }
        Shot shot = SHOTS.get(arrow);
        if (shot == null || !validSource(arrow, shot) || shot.damageSource != event.getSource()
                || !shot.cast.caster.getCombat().isAllowedTarget(event.getEntity())
                || event.getNewDamage() <= 0.0F && event.getReduction(DamageContainer.Reduction.ABSORPTION) <= 0.0F
                || !shot.effectiveTargets.add(event.getEntity().getUUID())) {
            return;
        }
        TravelerEntity caster = shot.cast.caster;
        caster.getRangedCombat().recordDealtDamage();
        if (shot.cast.aerial && !shot.cast.momentumGranted) {
            shot.cast.momentumGranted = true;
            caster.getRangedCombat().recordAerialArrowHit();
        } else if (!shot.cast.isSkill() && !shot.stringForceGranted) {
            shot.stringForceGranted = true;
            caster.getRangedCombat().recordOrdinaryArrowHit();
        }
        LivingEntity target = event.getEntity();
        if (shot.rainDrop) {
            shot.cast.rainHits.merge(target.getUUID(), 1, Integer::sum);
        }
        caster.getCombat().recordSuccessfulAttack(target);
        TravelerExperience.recordContribution(caster, target);
        if (shot.cast.hunter) {
            if (target.isAlive()) {
                applyPersonalVulnerability(shot.cast, target, true, false);
            }
            knockbackHunterTargets(shot, target);
        }
        if (target.isAlive() && caster.getProgression().getLevel() >= 14
                && (shot.cast.hunter || !shot.cast.isSkill() && shot.criticalHit)) {
            applyPersonalVulnerability(shot.cast, target, false, true);
        }
        if (shot.cast.skystrike && !shot.skystrikeResolved) {
            shot.skystrikeResolved = true;
            resolveSkystrike(shot, target);
        }
        if (shot.cast.empowered && !shot.cast.trueDamageUsed) {
            shot.cast.trueDamageUsed = true;
            if (target.isAlive() && caster.getCombat().canAffectWithSkill(target)) {
                float damage = Math.min(target.getMaxHealth() * 0.05F, shot.directBaseDamage * 2.0F);
                DamageSource source = new DamageSource(target.level().registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                        .getOrThrow(TRUE_DAMAGE), null, caster);
                target.hurt(source, damage);
            }
        }
    }

    private static void applyPersonalVulnerability(Cast cast, LivingEntity target, boolean hunter, boolean precision) {
        Map<UUID, Vulnerability> vulnerabilities = PERSONAL_VULNERABILITIES.computeIfAbsent(target,
                ignored -> new HashMap<>());
        Vulnerability vulnerability = vulnerabilities.get(cast.caster.getUUID());
        if (vulnerability == null || !validCastSource(vulnerability.cast, target.level())) {
            vulnerability = new Vulnerability(cast);
        }
        long now = target.level().getGameTime();
        if (hunter) {
            vulnerability.hunterExpiresAt = now + 80;
        }
        if (precision) {
            vulnerability.precisionExpiresAt = now + 60;
        }
        vulnerabilities.put(cast.caster.getUUID(), vulnerability);
    }

    private static void resolveSkystrike(Shot shot, LivingEntity primary) {
        Cast cast = shot.cast;
        TravelerEntity caster = cast.caster;
        if (!(caster.level() instanceof ServerLevel level) || !validCastSource(cast, level)) {
            return;
        }
        TravelerStun.apply(caster, primary, 60);
        Vec3 point = shot.hitPosition;
        DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                .getOrThrow(DamageTypes.ARROW), null, caster);
        for (LivingEntity target : level.getEntitiesOfClass(LivingEntity.class,
                new AABB(point, point).inflate(3.0), enemy -> enemy != primary
                        && caster.getCombat().canAffectWithSkill(enemy)
                        && enemy.getBoundingBox().distanceToSqr(point) <= 9.0
                        && visibleSegment(caster, point, enemy.getBoundingBox().getCenter())
                        && cast.hitTargets.add(enemy.getUUID()))) {
            float baseDamage = snapshotDamage(cast, level, target, source);
            float damage = (float) (baseDamage * 0.8
                    * (1.0 + cast.stringForceBonus + conditionalBonus(cast, target)));
            target.hurt(source, damage);
        }
    }

    private static void knockbackHunterTargets(Shot shot, LivingEntity primary) {
        TravelerEntity caster = shot.cast.caster;
        Vec3 point = shot.hitPosition;
        for (LivingEntity enemy : caster.level().getEntitiesOfClass(LivingEntity.class,
                new AABB(point, point).inflate(3.0), target -> caster.getCombat().canAffectWithSkill(target)
                        && target.getBoundingBox().distanceToSqr(point) <= 9.0
                        && visibleSegment(caster, point, target.getBoundingBox().getCenter()))) {
            Vec3 away = enemy.position().subtract(point).multiply(1.0, 0.0, 1.0);
            if (away.lengthSqr() < 1.0E-6 || enemy == primary) {
                away = primary.position().subtract(caster.position()).multiply(1.0, 0.0, 1.0);
            }
            if (away.lengthSqr() > 1.0E-6) {
                // 原版 knockback 以 -(x,z) 作为推动方向，取负值才能把目标推离命中点。
                enemy.knockback(0.4, -away.x, -away.z);
                enemy.hasImpulse = true;
            }
        }
    }

    static boolean hasBleed(TravelerEntity caster, LivingEntity target) {
        Map<UUID, Bleed> sources = BLEEDS.get(target);
        Bleed bleed = sources == null ? null : sources.get(caster.getUUID());
        return bleed != null && bleed.pulses > 0 && validCastSource(bleed.cast, target.level());
    }

    private static void tickBleeds(LivingEntity target) {
        Map<UUID, Bleed> sources = BLEEDS.get(target);
        if (sources == null || !(target.level() instanceof ServerLevel level)) {
            return;
        }
        if (!target.isAlive() || target.isRemoved()) {
            BLEEDS.remove(target);
            return;
        }
        var iterator = sources.values().iterator();
        while (iterator.hasNext()) {
            Bleed bleed = iterator.next();
            Cast cast = bleed.cast;
            if (!validCastSource(cast, level) || !cast.caster.getCombat().canAffectWithSkill(target)) {
                iterator.remove();
                continue;
            }
            if (level.getGameTime() >= bleed.nextPulseTick) {
                bleed.nextPulseTick = level.getGameTime() + 20;
                DamageSource source = new DamageSource(level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE)
                        .getOrThrow(BLEED_DAMAGE), null, cast.caster);
                float damage = (float) (bleed.baseDamage * 0.1
                        * (1.0 + cast.stringForceBonus + conditionalBonus(cast, target)));
                bleed.pulses--;
                target.hurt(source, damage);
            }
            if (bleed.pulses == 0) {
                iterator.remove();
            }
        }
        if (sources.isEmpty()) {
            BLEEDS.remove(target);
        }
    }

    private static boolean validSource(Projectile arrow, Shot shot) {
        return validCastSource(shot.cast, arrow.level()) && arrow.getOwner() == shot.cast.caster;
    }

    private static boolean validCastSource(Cast cast, Level world) {
        TravelerEntity caster = cast.caster;
        return world instanceof ServerLevel level && caster.level() == level && caster.isAlive()
                && !caster.isRemoved() && level.getEntity(caster.getUUID()) == caster
                && caster.getProgression().isRanger() && cast.owner != null
                && caster.ownerId().filter(cast.owner::equals).isPresent()
                && caster.getRangedCombat().getSourceGeneration() == cast.sourceGeneration
                && !TravelerRoster.isStaleDeployment(caster);
    }

    private static boolean visibleSegment(TravelerEntity caster, Vec3 start, Vec3 end) {
        return allowedSegment(caster, start, end) && caster.level().clip(new ClipContext(start, end,
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, caster)).getType() == HitResult.Type.MISS;
    }

    static boolean allowedSegment(TravelerEntity caster, Vec3 start, Vec3 end) {
        if (!(caster.level() instanceof ServerLevel level)) {
            return false;
        }
        int steps = Math.max(1, (int) Math.ceil(start.distanceTo(end) * 4.0));
        for (int step = 0; step <= steps; step++) {
            Vec3 point = start.lerp(end, step / (double) steps);
            BlockPos pos = BlockPos.containing(point);
            if (level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null
                    || !level.getWorldBorder().isWithinBounds(pos)
                    || !caster.getMovement().isWithinCombatBoundary(point)) {
                return false;
            }
        }
        return true;
    }

    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide()) {
            if (event.getEntity() instanceof Projectile arrow) {
                SHOTS.remove(arrow);
            } else if (event.getEntity() instanceof LivingEntity target) {
                BLEEDS.remove(target);
                PERSONAL_VULNERABILITIES.remove(target);
                if (target instanceof TravelerEntity caster) {
                    endArrowRain(caster);
                }
            }
        }
    }

    public static void onServerStopped(ServerStoppedEvent event) {
        SHOTS.clear();
        BLEEDS.clear();
        PERSONAL_VULNERABILITIES.clear();
        RAIN_CASTS.clear();
        LAUNCHING.remove();
    }

    private static final class RainCast {
        private final Cast cast;
        private final Projectile guide;
        private final long launchedAt;
        @Nullable
        private Vec3 center;
        private long locatedAt;
        private int spawned;
        private boolean failed;

        private RainCast(Cast cast, Projectile guide, long launchedAt) {
            this.cast = cast;
            this.guide = guide;
            this.launchedAt = launchedAt;
        }
    }

    private static final class Vulnerability {
        private final Cast cast;
        private long hunterExpiresAt;
        private long precisionExpiresAt;

        private Vulnerability(Cast cast) {
            this.cast = cast;
        }
    }

    private static final class Launch {
        private final Cast cast;
        private final List<Projectile> arrows = new ArrayList<>();

        private Launch(Cast cast) {
            this.cast = cast;
        }
    }

    private static final class Cast {
        private final TravelerEntity caster;
        @Nullable
        private final UUID owner;
        private final long sourceGeneration;
        private final boolean ricochet;
        private final boolean aerial;
        private final boolean piercing;
        private final boolean skystrike;
        private final int effectId;
        private final double skillMultiplier;
        private final boolean empowered;
        private final boolean hunter;
        private final boolean armorInsight;
        private final double stringForceBonus;
        private final double criticalMultiplier;
        private final boolean weakpoint;
        private final boolean weakpointInsight;
        private double momentumBonus;
        private boolean forcedCritical;
        private boolean momentumGranted;
        private boolean trueDamageUsed;
        private final Set<UUID> hitTargets = new HashSet<>();
        private final Map<UUID, Integer> rainHits = new HashMap<>();
        private CompoundTag arrowTemplate = new CompoundTag();
        private ItemStack weapon = ItemStack.EMPTY;
        private boolean spectral;
        private double speed;
        private double baseDamage;
        @Nullable
        private Vec3 rainAim;

        private Cast(TravelerEntity caster, boolean ricochet, boolean aerial, boolean piercing, boolean skystrike,
                int effectId, double skillMultiplier, boolean empowered, boolean hunter) {
            this.caster = caster;
            owner = caster.ownerId().orElse(null);
            sourceGeneration = caster.getRangedCombat().getSourceGeneration();
            this.ricochet = ricochet;
            this.aerial = aerial;
            this.piercing = piercing;
            this.skystrike = skystrike;
            this.effectId = effectId;
            this.skillMultiplier = skillMultiplier;
            this.empowered = empowered;
            this.hunter = hunter;
            armorInsight = piercing && caster.getProgression().getLevel() >= 8;
            stringForceBonus = caster.getRangedCombat().getStringForceBonus();
            criticalMultiplier = caster.getProgression().getLevel() >= 3 ? 1.6 : 1.5;
            weakpoint = caster.getProgression().getLevel() >= 5;
            weakpointInsight = caster.getProgression().getLevel() >= 13;
            forcedCritical = hunter;
        }

        private boolean isSkill() {
            return effectId >= 0;
        }

        private int effect() {
            return effectId;
        }
    }

    private static final class Bleed {
        private final Cast cast;
        private final float baseDamage;
        private int pulses = 6;
        private long nextPulseTick;

        private Bleed(Cast cast, float baseDamage, long nextPulseTick) {
            this.cast = cast;
            this.baseDamage = baseDamage;
            this.nextPulseTick = nextPulseTick;
        }
    }

    private static final class Shot {
        private final Cast cast;
        private final int hop;
        private final double range;
        private final float criticalRoll;
        private boolean criticalHit;
        private final Set<UUID> hitTargets = new HashSet<>();
        private final Set<UUID> damageTargets = new HashSet<>();
        private final Set<UUID> effectiveTargets = new HashSet<>();
        @Nullable
        private DamageSource damageSource;
        private boolean stringForceGranted;
        private boolean guide;
        private boolean guideReachesAim;
        private boolean rainDrop;
        private boolean skystrikeResolved;
        private float directBaseDamage;
        private Vec3 hitPosition;
        private Vec3 lastPosition;
        private double distance;
        private boolean exhausted;
        private boolean finished;
        private Vec3 unclippedMotion = Vec3.ZERO;
        @Nullable
        private BlockHitResult blockHit;

        private Shot(Cast cast, Vec3 position, int hop, double range) {
            this.cast = cast;
            this.hop = hop;
            this.range = range;
            criticalRoll = cast.caster.getRandom().nextFloat();
            guide = cast.rainAim != null;
            hitPosition = position;
            lastPosition = position;
        }

        private int effect() {
            return rainDrop ? 4 : cast.effect();
        }
    }

    private static final class RicochetArrow extends Arrow {
        private final Cast cast;

        private RicochetArrow(Level level, Cast cast) {
            super(TravelerRegistries.RICOCHET_ARROW.get(), level);
            this.cast = cast;
        }

        @Override
        protected boolean canHitEntity(Entity target) {
            return !cast.hitTargets.contains(target.getUUID()) && super.canHitEntity(target);
        }

        private void hitPiercingBlock(BlockHitResult result) {
            super.onHitBlock(result);
        }

        @Override
        protected void onHitEntity(EntityHitResult result) {
            if (!cast.piercing && cast.rainAim == null) {
                super.onHitEntity(result);
                return;
            }
            DamageSource source = hurtSnapshotTarget(this, result, cast);
            if (source != null && result.getEntity() instanceof LivingEntity target) {
                doKnockback(target, source);
                EnchantmentHelper.doPostAttackEffectsWithItemSource((ServerLevel) level(), target, source, getWeaponItem());
                doPostHurtEffects(target);
                playSound(SoundEvents.ARROW_HIT, 1.0F, 1.2F / (random.nextFloat() * 0.2F + 0.9F));
            }
        }
    }

    private static final class RicochetSpectralArrow extends SpectralArrow {
        private final Cast cast;

        private RicochetSpectralArrow(Level level, Cast cast) {
            super(TravelerRegistries.RICOCHET_SPECTRAL_ARROW.get(), level);
            this.cast = cast;
        }

        @Override
        protected boolean canHitEntity(Entity target) {
            return !cast.hitTargets.contains(target.getUUID()) && super.canHitEntity(target);
        }

        private void hitPiercingBlock(BlockHitResult result) {
            super.onHitBlock(result);
        }

        @Override
        protected void onHitEntity(EntityHitResult result) {
            if (!cast.piercing && cast.rainAim == null) {
                super.onHitEntity(result);
                return;
            }
            DamageSource source = hurtSnapshotTarget(this, result, cast);
            if (source != null && result.getEntity() instanceof LivingEntity target) {
                doKnockback(target, source);
                EnchantmentHelper.doPostAttackEffectsWithItemSource((ServerLevel) level(), target, source, getWeaponItem());
                doPostHurtEffects(target);
                playSound(SoundEvents.ARROW_HIT, 1.0F, 1.2F / (random.nextFloat() * 0.2F + 0.9F));
            }
        }
    }
}
