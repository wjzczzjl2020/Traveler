package com.traveler.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork;
import com.traveler.TravelerRegistries;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.minecraft.util.GsonHelper;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

public final class TravelerRicochetEffects {
    private static final ResourceLocation EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_ricochet_effects.json");
    private static final ResourceLocation AERIAL_EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_aerial_shot_effects.json");
    private static final ResourceLocation PIERCING_EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_piercing_arrow_effects.json");
    private static final ResourceLocation RAIN_EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_arrow_rain_effects.json");
    private static final ResourceLocation DEAD_EYE_EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_deadeye_effects.json");
    private static final ResourceLocation SKYSTRIKE_EFFECT_DATA = ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
            "animations/ranger_skystrike_effects.json");
    private static final RenderType PALETTE = TravelerSummonEffects.spellLayer(
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/ranger_light.png"));
    private static final RenderType FIELD_PALETTE = TravelerSummonEffects.spellLayer(
            ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID, "textures/effect/ranger_field.png"));
    private static final float ARROW_LENGTH_SCALE = 1.3F;
    private static final float ARROW_WIDTH_SCALE = 6.0F;
    private static final float TRACE_WIDTH_SCALE = 10.0F;
    private static final float SKYSTRIKE_LENGTH_SCALE = 2.0F;
    private static final double IMPACT_TIME_SCALE = 1.35;
    private static final int TRACE_FADE_TICKS = 12;
    private static final int SPAWN_GRACE_TICKS = 6;
    private static final int MAX_FLIGHT_TICKS = 40;
    private static final Map<Integer, Flight> FLIGHTS = new HashMap<>();
    private static final Map<ArrowKey, Long> ENDED = new HashMap<>();
    private static final List<Trail> TRAILS = new ArrayList<>();
    private static final List<Impact> IMPACTS = new ArrayList<>();
    private static final List<Movement> MOVEMENTS = new ArrayList<>();
    private static final List<Landing> LANDINGS = new ArrayList<>();
    private static final Map<Integer, RainArea> RAIN_AREAS = new HashMap<>();
    private static final Map<Integer, HunterCharge> HUNTER_CHARGES = new HashMap<>();
    private static ClientLevel currentLevel;
    private static EffectData data;
    private static EffectData aerialData;
    private static EffectData piercingData;
    private static EffectData rainArrowData;
    private static EffectData deadeyeData;
    private static EffectData skystrikeData;
    private static List<AnimatedPart> rainAreaParts = List.of();
    private static List<AnimatedPart> deadeyeChargeParts = List.of();
    private static List<AnimatedPart> skystrikeImpactParts = List.of();

    private TravelerRicochetEffects() {
    }

    public static void registerReloadListeners(RegisterClientReloadListenersEvent event) {
        event.registerReloadListener((ResourceManagerReloadListener) TravelerRicochetEffects::reloadResources);
    }

    private static void reloadResources(ResourceManager resources) {
        try (Reader reader = resources.openAsReader(EFFECT_DATA);
                Reader aerialReader = resources.openAsReader(AERIAL_EFFECT_DATA);
                Reader piercingReader = resources.openAsReader(PIERCING_EFFECT_DATA);
                Reader rainReader = resources.openAsReader(RAIN_EFFECT_DATA);
                Reader deadeyeReader = resources.openAsReader(DEAD_EYE_EFFECT_DATA);
                Reader skystrikeReader = resources.openAsReader(SKYSTRIKE_EFFECT_DATA)) {
            JsonObject rain = GsonHelper.parse(rainReader);
            JsonObject deadeye = GsonHelper.parse(deadeyeReader);
            JsonObject skystrike = GsonHelper.parse(skystrikeReader);
            data = new EffectData(GsonHelper.parse(reader), 0);
            aerialData = new EffectData(GsonHelper.parse(aerialReader), 1);
            piercingData = new EffectData(GsonHelper.parse(piercingReader), 2);
            rainArrowData = new EffectData(rain, 3);
            deadeyeData = new EffectData(deadeye, 5);
            skystrikeData = new EffectData(skystrike, 6);
            skystrikeImpactParts = List.of(
                    animatedPart(skystrike, "impact_wave_1", false, 0.7),
                    animatedPart(skystrike, "impact_wave_2", false, 0.7),
                    animatedPart(skystrike, "impact_wave_3", false, 0.7));
            rainAreaParts = List.of(
                    animatedPart(rain, "dark_field", true),
                    animatedPart(rain, "range_ring_6_blocks", false));
            deadeyeChargeParts = List.of(
                    animatedPart(deadeye, "charge_rune_1", false),
                    animatedPart(deadeye, "charge_rune_2", false),
                    animatedPart(deadeye, "charge_rune_3", false),
                    animatedPart(deadeye, "charge_core", false));
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load traveler ranger effects", exception);
        }
    }

    private static AnimatedPart animatedPart(JsonObject source, String group, boolean field) {
        double units = GsonHelper.getAsDouble(source.getAsJsonObject("asset")
                .getAsJsonObject("coordinate_contract"), "model_units_per_block");
        JsonObject tracks = source.getAsJsonObject("keyframes");
        JsonArray track = tracks.getAsJsonArray(group);
        return new AnimatedPart(EffectData.readMesh(source, group, units),
                EffectData.groupOrigin(source, group).scale(1.0 / units), new ScaleTrack(track, 0.0),
                new RotationTrack(track), field);
    }

    private static AnimatedPart animatedPart(JsonObject source, String group, boolean field, double startTime) {
        double units = GsonHelper.getAsDouble(source.getAsJsonObject("asset")
                .getAsJsonObject("coordinate_contract"), "model_units_per_block");
        JsonArray track = source.getAsJsonObject("keyframes").getAsJsonArray(group);
        return new AnimatedPart(EffectData.readMesh(source, group, units), Vec3.ZERO,
                new ScaleTrack(track, startTime), new RotationTrack(track), field);
    }

    public static void receiveRainArea(TravelerNetwork.RangerRainArea payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        RainArea old = RAIN_AREAS.get(payload.casterId());
        if (!payload.active()) {
            if (old != null && old.casterUuid().equals(payload.casterUuid())) {
                RAIN_AREAS.remove(payload.casterId());
            }
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        if (old != null && old.casterUuid().equals(payload.casterUuid())) {
            RAIN_AREAS.put(payload.casterId(), new RainArea(payload.casterId(), payload.casterUuid(),
                    payload.center(), old.startedAt()));
        } else if (rainArrowData != null && age < rainArrowData.animationLength * 20.0) {
            RAIN_AREAS.put(payload.casterId(), new RainArea(payload.casterId(), payload.casterUuid(),
                    payload.center(), level.getGameTime() - age));
        }
    }

    public static void receiveHunterCharge(TravelerNetwork.RangerHunterCharge payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null) {
            return;
        }
        HunterCharge old = HUNTER_CHARGES.get(payload.casterId());
        if (!payload.active()) {
            if (old != null && old.casterUuid().equals(payload.casterUuid())) {
                HUNTER_CHARGES.remove(payload.casterId());
            }
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        if (old != null && old.casterUuid().equals(payload.casterUuid())) {
            return;
        }
        if (age < 40) {
            HUNTER_CHARGES.put(payload.casterId(),
                    new HunterCharge(payload.casterId(), payload.casterUuid(), level.getGameTime() - age));
        }
    }

    public static void receiveSegment(TravelerNetwork.RangerArrowSegment payload) {
        ClientLevel level = synchronizeLevel();
        EffectData effects = effectData(payload.effect());
        if (level == null || effects == null || payload.hop() < 0 || payload.hop() >= effects.hops.size()) {
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        ArrowKey key = new ArrowKey(payload.arrowId(), payload.arrowUuid(), payload.hop(), payload.effect());
        Flight existing = FLIGHTS.get(payload.arrowId());
        if (age >= MAX_FLIGHT_TICKS || ENDED.containsKey(key) || existing != null && existing.key.equals(key)) {
            return;
        }
        FLIGHTS.put(payload.arrowId(), new Flight(key, payload.origin(), payload.motion(),
                level.getGameTime() - age, level.getGameTime()));
    }

    public static void receiveImpact(TravelerNetwork.RangerArrowImpact payload) {
        ClientLevel level = synchronizeLevel();
        EffectData effects = effectData(payload.effect());
        if (level == null || effects == null || payload.hop() < 0 || payload.hop() >= effects.hops.size()) {
            return;
        }
        ArrowKey key = new ArrowKey(payload.arrowId(), payload.arrowUuid(), payload.hop(), payload.effect());
        boolean continuingPierce = payload.continuesFlight();
        if (!continuingPierce && ENDED.putIfAbsent(key, level.getGameTime() + MAX_FLIGHT_TICKS) != null) {
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        Flight flight = FLIGHTS.get(payload.arrowId());
        if (!continuingPierce && flight != null && flight.key.equals(key)) {
            FLIGHTS.remove(payload.arrowId());
            flight.finish(payload.point());
            if (age < TRACE_FADE_TICKS) {
                TRAILS.add(new Trail(List.copyOf(flight.points), payload.effect(), level.getGameTime() - age));
            }
        }
        if (age < impactDuration(effects, payload.effect(), payload.hop())) {
            IMPACTS.add(new Impact(payload.point(), payload.motion(), payload.hop(), payload.effect(),
                    level.getGameTime() - age));
        }
    }

    private static double impactDuration(EffectData effects, int effect, int hop) {
        double duration = effects.hops.get(hop).hit.duration();
        if (effect == 6) {
            duration = Math.max(duration, skystrikeImpactParts.stream()
                    .mapToDouble(part -> part.scale().duration()).max().orElse(duration));
        }
        return duration * 20.0 * IMPACT_TIME_SCALE;
    }

    public static void receiveMovement(TravelerNetwork.AerialMovement payload) {
        ClientLevel level = synchronizeLevel();
        if (level == null || aerialData == null) {
            return;
        }
        long age = Math.max(0L, level.getGameTime() - payload.gameTime());
        MovementData movement = aerialData.movement;
        if (payload.landed()) {
            if (age < movement.landingScale.duration() * 20.0) {
                LANDINGS.add(new Landing(payload.destination(), level.getGameTime() - age));
            }
        } else if (payload.origin().distanceToSqr(payload.destination()) > 1.0E-8
                && age < movement.duration * 20.0) {
            MOVEMENTS.add(new Movement(payload.origin(), payload.destination(), level.getGameTime() - age));
        }
    }

    public static void onProjectileImpact(ProjectileImpactEvent event) {
        Entity arrow = event.getProjectile();
        if (!arrow.level().isClientSide) {
            return;
        }
        ClientLevel level = synchronizeLevel();
        if (level == null || arrow.level() != level) {
            return;
        }
        Flight flight = FLIGHTS.get(arrow.getId());
        if (arrow.getType() == TravelerRegistries.RICOCHET_ARROW.get()
                || arrow.getType() == TravelerRegistries.RICOCHET_SPECTRAL_ARROW.get()
                || flight != null && flight.key.uuid().equals(arrow.getUUID())
                || ENDED.entrySet().stream().anyMatch(entry -> entry.getKey().id() == arrow.getId()
                        && entry.getKey().uuid().equals(arrow.getUUID()) && entry.getValue() > level.getGameTime())) {
            // Hit filtering is server-owned; vanilla client arrows must not predict those hits again.
            event.setCanceled(true);
        }
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        ClientLevel level = synchronizeLevel();
        if (level == null || data == null || aerialData == null || piercingData == null
                || rainArrowData == null || deadeyeData == null || skystrikeData == null) {
            return;
        }
        FLIGHTS.values().removeIf(flight -> {
            if (!flight.expired(level)) {
                return false;
            }
            if (flight.points.size() > 1) {
                TRAILS.add(new Trail(List.copyOf(flight.points), flight.key.effect(), level.getGameTime()));
            }
            return true;
        });
        TRAILS.removeIf(trail -> level.getGameTime() - trail.startedAt() >= TRACE_FADE_TICKS);
        IMPACTS.removeIf(impact -> level.getGameTime() - impact.startedAt()
                >= impactDuration(effectData(impact.effect()), impact.effect(), impact.hop()));
        MOVEMENTS.removeIf(movement -> level.getGameTime() - movement.startedAt() >= aerialData.movement.duration * 20.0);
        LANDINGS.removeIf(landing -> level.getGameTime() - landing.startedAt()
                >= aerialData.movement.landingScale.duration() * 20.0);
        ENDED.values().removeIf(expiresAt -> expiresAt <= level.getGameTime());
        RAIN_AREAS.values().removeIf(area -> level.getGameTime() - area.startedAt() >= rainArrowData.animationLength * 20.0
                || !matchesEntity(level, area.casterId(), area.casterUuid()));
        HUNTER_CHARGES.values().removeIf(charge -> level.getGameTime() - charge.startedAt() >= 40
                || !matchesEntity(level, charge.casterId(), charge.casterUuid()));
    }

    public static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() == currentLevel) {
            clear();
            currentLevel = null;
        }
    }

    public static void renderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) {
            return;
        }
        ClientLevel level = synchronizeLevel();
        if (level == null || data == null || aerialData == null || piercingData == null
                || rainArrowData == null || deadeyeData == null || skystrikeData == null
                || FLIGHTS.isEmpty() && TRAILS.isEmpty() && IMPACTS.isEmpty() && MOVEMENTS.isEmpty() && LANDINGS.isEmpty()
                        && RAIN_AREAS.isEmpty() && HUNTER_CHARGES.isEmpty()) {
            return;
        }
        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        double now = level.getGameTime() + partialTick;
        PoseStack poseStack = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        MultiBufferSource.BufferSource buffers = Minecraft.getInstance().renderBuffers().bufferSource();
        poseStack.pushPose();
        poseStack.translate(-camera.x, -camera.y, -camera.z);
        for (Flight flight : FLIGHTS.values()) {
            AbstractArrow arrow = findArrow(level, flight.key);
            if (arrow == null) {
                continue;
            }
            Vec3 point = arrow.getPosition(partialTick);
            Vec3 motion = arrow.getDeltaMovement();
            if (motion.lengthSqr() < 1.0E-8) {
                motion = flight.initialMotion;
            }
            Basis basis = new Basis(motion);
            EffectData effects = effectData(flight.key.effect());
            Hop hop = effects.hops.get(flight.key.hop());
            double age = Math.max(0.0, (now - flight.startedAt) / 20.0);
            float arrowScale = hop.arrow.sample(Math.min(age, hop.arrowHold));
            // 鹰击巨箭只放大长度与尾翼，横向沿用通用倍率，避免变成厚板。
            float lengthScale = flight.key.effect() == 6 ? SKYSTRIKE_LENGTH_SCALE : 1.0F;
            renderMesh(poseStack, buffers, effects.arrow, point, basis,
                    arrowScale * ARROW_LENGTH_SCALE * lengthScale,
                    arrowScale * ARROW_WIDTH_SCALE, arrowScale * ARROW_WIDTH_SCALE);
            renderMesh(poseStack, buffers, effects.arrow, point, basis,
                    arrowScale * ARROW_LENGTH_SCALE * lengthScale * 1.04,
                    arrowScale * ARROW_WIDTH_SCALE * 1.6,
                    arrowScale * ARROW_WIDTH_SCALE * 1.6, 0.22F);
            if (effects.arrowDetail != null) {
                renderMesh(poseStack, buffers, effects.arrowDetail, point, basis,
                        arrowScale * ARROW_LENGTH_SCALE * lengthScale,
                        arrowScale, arrowScale);
            }
            float traceScale = Math.max(0.65F, hop.trace.sample(age));
            float coreScale = hop.core == null ? 0.0F : Math.max(0.65F, hop.core.sample(age));
            for (int index = 1; index + 1 < flight.points.size(); index++) {
                renderTrace(poseStack, buffers, effects, flight.points.get(index - 1), flight.points.get(index),
                        traceScale, coreScale);
            }
            int last = Math.max(0, flight.points.size() - 2);
            renderTrace(poseStack, buffers, effects, flight.points.get(last), point, traceScale, coreScale);
        }
        for (Trail trail : TRAILS) {
            float scale = (float) Mth.clamp(1.0 - (now - trail.startedAt()) / TRACE_FADE_TICKS, 0.0, 1.0);
            for (int index = 1; index < trail.points().size(); index++) {
                renderTrace(poseStack, buffers, effectData(trail.effect()), trail.points().get(index - 1),
                        trail.points().get(index), scale, scale);
            }
        }
        for (Impact impact : IMPACTS) {
            EffectData effects = effectData(impact.effect());
            double age = Math.max(0.0, (now - impact.startedAt()) / 20.0);
            Basis basis = new Basis(impact.motion());
            if (impact.effect() == 6) {
                float impactScale = effects.hops.get(impact.hop()).hit
                        .sample(age / IMPACT_TIME_SCALE) * 1.5F;
                renderMesh(poseStack, buffers, effects.hit, impact.position(), basis,
                        impactScale, impactScale, impactScale);
                Basis groundBasis = new Basis(new Vec3(1.0, 0.0, 0.0));
                for (AnimatedPart part : skystrikeImpactParts) {
                    float scale = part.scale().sample(age / IMPACT_TIME_SCALE) * 1.5F;
                    renderMesh(poseStack, buffers, part.mesh(), impact.position(), groundBasis,
                            scale, scale, scale);
                }
            } else {
                float scale = effects.hops.get(impact.hop()).hit.sample(age / IMPACT_TIME_SCALE) * 1.5F;
                renderMesh(poseStack, buffers, effects.hit, impact.position(), basis, scale, scale, scale);
            }
        }
        for (Movement movement : MOVEMENTS) {
            Basis basis = new Basis(movement.origin().subtract(movement.destination()));
            double lengthScale = movement.origin().distanceTo(movement.destination()) / aerialData.movement.retreatLength;
            double age = Math.max(0.0, (now - movement.startedAt()) / 20.0);
            for (MovingMesh part : aerialData.movement.parts) {
                float scale = part.scale().sample(age);
                Vec3 pivot = movement.origin().add(basis.forward().scale(part.origin().x * lengthScale))
                        .add(basis.up().scale(part.origin().y)).add(basis.right().scale(part.origin().z));
                renderMesh(poseStack, buffers, part.mesh(), pivot, basis, lengthScale * scale, scale, scale);
            }
        }
        for (Landing landing : LANDINGS) {
            float scale = aerialData.movement.landingScale.sample(Math.max(0.0, (now - landing.startedAt()) / 20.0));
            renderMesh(poseStack, buffers, aerialData.movement.landing,
                    landing.position().add(0.0, aerialData.movement.landingHeight, 0.0),
                    new Basis(new Vec3(1.0, 0.0, 0.0)), scale, scale, scale);
        }
        for (RainArea area : RAIN_AREAS.values()) {
            Entity caster = level.getEntity(area.casterId());
            if (caster == null || caster.isRemoved() || !caster.getUUID().equals(area.casterUuid())) {
                continue;
            }
            double age = Math.max(0.0, now - area.startedAt()) / 20.0;
            Vec3 fieldOrigin = area.center();
            for (AnimatedPart part : rainAreaParts) {
                renderAnimatedPart(poseStack, buffers, part, fieldOrigin,
                        new Basis(new Vec3(1.0, 0.0, 0.0)), age);
            }
        }
        for (HunterCharge charge : HUNTER_CHARGES.values()) {
            Entity caster = level.getEntity(charge.casterId());
            if (!(caster instanceof net.minecraft.world.entity.LivingEntity living) || caster.isRemoved()
                    || !caster.getUUID().equals(charge.casterUuid())) {
                continue;
            }
            Vec3 look = living.getLookAngle();
            Vec3 horizontal = new Vec3(look.x, 0.0, look.z);
            if (horizontal.lengthSqr() < 1.0E-8) {
                horizontal = new Vec3(0.0, 0.0, -1.0);
            }
            Basis basis = new Basis(horizontal);
            Vec3 casterPosition = caster.getPosition(partialTick);
            double age = Math.max(0.0, now - charge.startedAt()) / 20.0;
            for (AnimatedPart part : deadeyeChargeParts) {
                Vec3 origin = casterPosition.add(basis.forward().scale(part.origin().x))
                        .add(0.0, part.origin().y, 0.0).add(basis.right().scale(part.origin().z));
                renderAnimatedPart(poseStack, buffers, part, origin, basis, age);
            }
        }
        buffers.endBatch(PALETTE);
        buffers.endBatch(FIELD_PALETTE);
        poseStack.popPose();
    }

    private static void renderAnimatedPart(PoseStack poseStack, MultiBufferSource buffers, AnimatedPart part,
            Vec3 origin, Basis basis, double age) {
        float scale = part.scale().sample(age);
        if (scale <= 0.0F) {
            return;
        }
        Mesh mesh = rotateMesh(part.mesh(), part.rotation().sample(age));
        renderMesh(poseStack, buffers, mesh, origin, basis, scale, scale, scale, 1.0F,
                part.field() ? FIELD_PALETTE : PALETTE);
    }

    private static Mesh rotateMesh(Mesh mesh, Vec3 rotation) {
        if (rotation.lengthSqr() < 1.0E-8) {
            return mesh;
        }
        double x = Math.toRadians(rotation.x);
        double y = Math.toRadians(rotation.y);
        double z = Math.toRadians(rotation.z);
        List<Vec3> vertices = mesh.vertices().stream().map(point -> {
            double cy = Math.cos(x), sy = Math.sin(x);
            Vec3 rotated = new Vec3(point.x, point.y * cy - point.z * sy, point.y * sy + point.z * cy);
            cy = Math.cos(y);
            sy = Math.sin(y);
            rotated = new Vec3(rotated.x * cy + rotated.z * sy, rotated.y, -rotated.x * sy + rotated.z * cy);
            cy = Math.cos(z);
            sy = Math.sin(z);
            return new Vec3(rotated.x * cy - rotated.y * sy, rotated.x * sy + rotated.y * cy, rotated.z);
        }).toList();
        return new Mesh(vertices, mesh.faces());
    }

    private static void renderTrace(PoseStack poseStack, MultiBufferSource buffers, EffectData effects,
            Vec3 from, Vec3 to, float traceScale, float coreScale) {
        Vec3 direction = to.subtract(from);
        if (direction.lengthSqr() < 1.0E-8) {
            return;
        }
        Basis basis = new Basis(direction);
        double lengthScale = direction.length() / effects.traceLength;
        renderMesh(poseStack, buffers, effects.trace, from, basis, lengthScale,
                traceScale * TRACE_WIDTH_SCALE, traceScale * TRACE_WIDTH_SCALE);
        if (effects.core != null) {
            renderMesh(poseStack, buffers, effects.core, from, basis, lengthScale,
                    coreScale * TRACE_WIDTH_SCALE, coreScale * TRACE_WIDTH_SCALE);
        }
    }

    private static void renderMesh(PoseStack poseStack, MultiBufferSource buffers, Mesh mesh, Vec3 origin,
            Basis basis, double forwardScale, double upScale, double rightScale) {
        renderMesh(poseStack, buffers, mesh, origin, basis, forwardScale, upScale, rightScale, 1.0F);
    }

    private static void renderMesh(PoseStack poseStack, MultiBufferSource buffers, Mesh mesh, Vec3 origin,
            Basis basis, double forwardScale, double upScale, double rightScale, float alpha) {
        renderMesh(poseStack, buffers, mesh, origin, basis, forwardScale, upScale, rightScale, alpha, PALETTE);
    }

    private static void renderMesh(PoseStack poseStack, MultiBufferSource buffers, Mesh mesh, Vec3 origin,
            Basis basis, double forwardScale, double upScale, double rightScale, float alpha, RenderType renderType) {
        if (forwardScale <= 0.0 || upScale <= 0.0 || rightScale <= 0.0) {
            return;
        }
        List<Vec3> points = mesh.vertices().stream().map(point -> origin
                .add(basis.forward().scale(point.x * forwardScale))
                .add(basis.up().scale(point.y * upScale))
                .add(basis.right().scale(point.z * rightScale))).toList();
        VertexConsumer vertices = buffers.getBuffer(renderType);
        PoseStack.Pose pose = poseStack.last();
        float tile = renderType == FIELD_PALETTE ? 4.0F : 8.0F;
        float textureSize = renderType == FIELD_PALETTE ? 16.0F : 32.0F;
        for (Face face : mesh.faces()) {
            Vec3 first = points.get(face.indices()[0]);
            Vec3 normal = points.get(face.indices()[1]).subtract(first)
                    .cross(points.get(face.indices()[2]).subtract(first)).normalize();
            float u = (face.palette() % 4 * tile + tile * 0.375F) / textureSize;
            float v = (face.palette() / 4 * tile + tile * 0.375F) / textureSize;
            for (int index = 0; index < 4; index++) {
                Vec3 point = points.get(face.indices()[Math.min(index, face.indices().length - 1)]);
                vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z)
                        .setColor(1.0F, 1.0F, 1.0F, alpha).setUv(u, v).setOverlay(OverlayTexture.NO_OVERLAY)
                        .setLight(LightTexture.FULL_BRIGHT).setNormal(pose, (float) normal.x, (float) normal.y,
                                (float) normal.z);
            }
        }
    }

    private static EffectData effectData(int effect) {
        return switch (effect) {
            case 0 -> data;
            case 1 -> aerialData;
            case 2 -> piercingData;
            case 3, 4 -> rainArrowData;
            case 5 -> deadeyeData;
            case 6 -> skystrikeData;
            default -> null;
        };
    }

    private static AbstractArrow findArrow(ClientLevel level, ArrowKey key) {
        Entity entity = level.getEntity(key.id());
        return entity instanceof AbstractArrow arrow && !arrow.isRemoved() && arrow.getUUID().equals(key.uuid())
                ? arrow : null;
    }

    private static ClientLevel synchronizeLevel() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != currentLevel) {
            clear();
            currentLevel = level;
        }
        return level;
    }

    private static void clear() {
        FLIGHTS.clear();
        ENDED.clear();
        TRAILS.clear();
        IMPACTS.clear();
        MOVEMENTS.clear();
        LANDINGS.clear();
        RAIN_AREAS.clear();
        HUNTER_CHARGES.clear();
    }

    private static boolean matchesEntity(ClientLevel level, int entityId, UUID uuid) {
        Entity entity = level.getEntity(entityId);
        return entity != null && !entity.isRemoved() && entity.getUUID().equals(uuid);
    }

    private static Vec3 vector(JsonArray array) {
        return new Vec3(array.get(0).getAsDouble(), array.get(1).getAsDouble(), array.get(2).getAsDouble());
    }

    private record ArrowKey(int id, UUID uuid, int hop, int effect) {
    }

    private record Trail(List<Vec3> points, int effect, long startedAt) {
    }

    private record Impact(Vec3 position, Vec3 motion, int hop, int effect, long startedAt) {
    }

    private record Movement(Vec3 origin, Vec3 destination, long startedAt) {
    }

    private record Landing(Vec3 position, long startedAt) {
    }

    private record RainArea(int casterId, UUID casterUuid, Vec3 center, long startedAt) {
    }

    private record HunterCharge(int casterId, UUID casterUuid, long startedAt) {
    }

    private record AnimatedPart(Mesh mesh, Vec3 origin, ScaleTrack scale, RotationTrack rotation, boolean field) {
    }

    private record Face(int[] indices, int palette) {
    }

    private record Mesh(List<Vec3> vertices, List<Face> faces) {
    }

    private record Basis(Vec3 forward, Vec3 up, Vec3 right) {
        private Basis(Vec3 direction) {
            this(direction.normalize(), direction.normalize().cross(
                    Math.abs(direction.normalize().y) > 0.99 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(0.0, 1.0, 0.0)));
        }

        private Basis(Vec3 forward, Vec3 right) {
            this(forward, right.normalize().cross(forward), right.normalize());
        }
    }

    private static final class Flight {
        private final ArrowKey key;
        private final Vec3 initialMotion;
        private final long startedAt;
        private final long receivedAt;
        private final List<Vec3> points = new ArrayList<>();
        private boolean seen;
        private int stationaryTicks;

        private Flight(ArrowKey key, Vec3 origin, Vec3 motion, long startedAt, long receivedAt) {
            this.key = key;
            initialMotion = motion;
            this.startedAt = startedAt;
            this.receivedAt = receivedAt;
            points.add(origin);
        }

        private void finish(Vec3 point) {
            while (points.size() > 1 && points.getLast().subtract(point).dot(initialMotion) > 0.0) {
                points.removeLast();
            }
            if (points.getLast().distanceToSqr(point) > 1.0E-8) {
                points.add(point);
            }
        }

        private boolean expired(ClientLevel level) {
            if (level.getGameTime() - startedAt >= MAX_FLIGHT_TICKS) {
                return true;
            }
            AbstractArrow arrow = findArrow(level, key);
            if (arrow == null) {
                return seen || level.getGameTime() - receivedAt >= SPAWN_GRACE_TICKS;
            }
            Vec3 point = arrow.position();
            if (point.distanceToSqr(points.getLast()) > 1.0E-8) {
                points.add(point);
                stationaryTicks = 0;
            } else if (seen && ++stationaryTicks >= 2) {
                return true;
            }
            seen = true;
            return false;
        }
    }

    private record ScaleKey(double time, float scale) {
    }

    private record ScaleTrack(List<ScaleKey> keys) {
        private ScaleTrack(JsonArray source, double start) {
            this(source.asList().stream().map(JsonElement::getAsJsonObject).filter(key -> key.has("scale"))
                    .map(key -> new ScaleKey(GsonHelper.getAsDouble(key, "time") - start,
                            GsonHelper.getAsFloat(key, "scale"))).toList());
        }

        private float sample(double age) {
            ScaleKey previous = keys.getFirst();
            for (int index = 1; index < keys.size(); index++) {
                ScaleKey next = keys.get(index);
                if (age < next.time()) {
                    float weight = (float) Mth.clamp((age - previous.time()) / (next.time() - previous.time()), 0.0, 1.0);
                    return Mth.lerp(weight, previous.scale(), next.scale());
                }
                previous = next;
            }
            return previous.scale();
        }

        private double duration() {
            return keys.getLast().time();
        }
    }

    private record RotationKey(double time, Vec3 rotation) {
    }

    // rotation 是可选关键帧字段，缺失时沿用上一个已知角度。
    private record RotationTrack(List<RotationKey> keys) {
        private RotationTrack(JsonArray source) {
            this(readRotationKeys(source));
        }

        private static List<RotationKey> readRotationKeys(JsonArray source) {
            List<RotationKey> keys = new ArrayList<>();
            Vec3 previous = Vec3.ZERO;
            for (JsonElement element : source) {
                JsonObject key = element.getAsJsonObject();
                if (key.has("rotation")) {
                    previous = vector(key.getAsJsonArray("rotation"));
                }
                keys.add(new RotationKey(GsonHelper.getAsDouble(key, "time"), previous));
            }
            return List.copyOf(keys);
        }

        private Vec3 sample(double age) {
            RotationKey previous = keys.getFirst();
            for (int index = 1; index < keys.size(); index++) {
                RotationKey next = keys.get(index);
                if (age < next.time()) {
                    float weight = (float) Mth.clamp((age - previous.time()) / (next.time() - previous.time()), 0.0, 1.0);
                    return new Vec3(Mth.lerp(weight, previous.rotation().x, next.rotation().x),
                            Mth.lerp(weight, previous.rotation().y, next.rotation().y),
                            Mth.lerp(weight, previous.rotation().z, next.rotation().z));
                }
                previous = next;
            }
            return previous.rotation();
        }
    }

    private record Hop(ScaleTrack arrow, double arrowHold, ScaleTrack trace, ScaleTrack core, ScaleTrack hit) {
        private Hop(JsonArray arrowTrack, JsonArray traceTrack, JsonArray coreTrack, JsonArray hitTrack) {
            this(arrowTrack, traceTrack, coreTrack, hitTrack, arrowTrack.asList().stream()
                    .map(JsonElement::getAsJsonObject).filter(key -> key.has("position"))
                    .mapToDouble(key -> GsonHelper.getAsDouble(key, "time")).max().orElseThrow());
        }

        private Hop(JsonArray arrowTrack, JsonArray traceTrack, JsonArray coreTrack, JsonArray hitTrack, double hitStart) {
            this(new ScaleTrack(arrowTrack, departure(arrowTrack)), arrowTrack.asList().stream()
                            .map(JsonElement::getAsJsonObject).filter(key -> key.has("scale") && key.get("scale").getAsFloat() == 1.0F)
                            .mapToDouble(key -> GsonHelper.getAsDouble(key, "time") - departure(arrowTrack)).max().orElseThrow(),
                    new ScaleTrack(traceTrack, departure(arrowTrack)),
                    coreTrack == null ? null : new ScaleTrack(coreTrack, departure(arrowTrack)),
                    new ScaleTrack(hitTrack, hitStart));
        }

        private static double departure(JsonArray arrowTrack) {
            return arrowTrack.asList().stream().map(JsonElement::getAsJsonObject).filter(key -> key.has("position"))
                    .mapToDouble(key -> GsonHelper.getAsDouble(key, "time")).min().orElseThrow();
        }
    }

    private record MovingMesh(Mesh mesh, Vec3 origin, ScaleTrack scale) {
    }

    private static final class MovementData {
        private final List<MovingMesh> parts;
        private final Mesh landing;
        private final ScaleTrack landingScale;
        private final double retreatLength;
        private final double landingHeight;
        private final double duration;

        private MovementData(JsonObject source, double units) {
            JsonObject tracks = source.getAsJsonObject("keyframes");
            List<MovingMesh> meshes = new ArrayList<>();
            for (String group : List.of("retreat_arc", "wind_echo_0", "wind_echo_1", "wind_echo_2")) {
                meshes.add(new MovingMesh(EffectData.readMesh(source, group, units),
                        EffectData.groupOrigin(source, group).scale(1.0 / units),
                        new ScaleTrack(tracks.getAsJsonArray(group), 0.0)));
            }
            parts = List.copyOf(meshes);
            duration = parts.stream().mapToDouble(part -> part.scale().duration()).max().orElseThrow();
            Vec3 landingOrigin = EffectData.groupOrigin(source, "landing_ring").scale(1.0 / units);
            retreatLength = -landingOrigin.x;
            landingHeight = landingOrigin.y;
            landing = EffectData.readMesh(source, "landing_ring", units);
            JsonArray track = tracks.getAsJsonArray("landing_ring");
            landingScale = new ScaleTrack(track, 0.8);
        }
    }

    private static final class EffectData {
        private final Mesh arrow;
        @Nullable
        private final Mesh arrowDetail;
        private final Mesh trace;
        private final Mesh core;
        private final Mesh hit;
        private final double traceLength;
        private final double animationLength;
        private final List<Hop> hops;
        private final MovementData movement;

        private EffectData(JsonObject source, int effect) {
            double units = GsonHelper.getAsDouble(source.getAsJsonObject("asset")
                    .getAsJsonObject("coordinate_contract"), "model_units_per_block");
            animationLength = GsonHelper.getAsDouble(source.getAsJsonObject("asset"), "animation_length");
            JsonObject tracks = source.getAsJsonObject("keyframes");
            Mesh detail = null;
            if (effect == 3 || effect == 4) {
                JsonArray arrowTrack = tracks.getAsJsonArray("falling_arrow_01");
                JsonArray traceTrack = tracks.getAsJsonArray("central_streak_0");
                JsonArray hitTrack = tracks.getAsJsonArray("landing_flash_01");
                arrow = readMesh(source, "falling_arrow_01", units);
                Mesh authoredTrace = readMesh(source, "central_streak_0", units);
                trace = new Mesh(authoredTrace.vertices().stream()
                        .map(point -> new Vec3(-point.y, point.x, point.z)).toList(), authoredTrace.faces());
                core = null;
                hit = readMesh(source, "landing_flash_01", units);
                hops = List.of(new Hop(arrowTrack, traceTrack, null, hitTrack));
                movement = null;
            } else if (effect == 6) {
                JsonArray arrowTrack = tracks.getAsJsonArray("skystrike_spear");
                JsonArray traceTrack = tracks.getAsJsonArray("skystrike_trail");
                JsonArray hitTrack = tracks.getAsJsonArray("skystrike_impact");
                arrow = readMesh(source, "skystrike_spear", units);
                detail = readMesh(source, "thin_wing_traces", units);
                trace = readMesh(source, "skystrike_trail", units);
                core = null;
                hit = readMesh(source, "skystrike_impact", units);
                double hitStart = hitTrack.asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(key -> key.has("scale") && GsonHelper.getAsFloat(key, "scale") == 0.0F
                                && GsonHelper.getAsDouble(key, "time") > 0.0)
                        .mapToDouble(key -> GsonHelper.getAsDouble(key, "time")).min().orElseThrow();
                hops = List.of(new Hop(arrowTrack, traceTrack, null, hitTrack, hitStart));
                movement = null;
            } else if (effect == 5) {
                JsonArray arrowTrack = tracks.getAsJsonArray("charged_arrow");
                JsonArray traceTrack = tracks.getAsJsonArray("charged_release");
                JsonArray hitTrack = tracks.getAsJsonArray("deadeye_hit");
                arrow = readMesh(source, "charged_arrow", units);
                trace = readMesh(source, "charged_release", units);
                core = null;
                hit = readMesh(source, "deadeye_hit", units);
                hops = List.of(new Hop(arrowTrack, traceTrack, null, hitTrack));
                movement = null;
            } else if (effect == 2) {
                arrow = readMesh(source, "piercing_arrow", units);
                trace = readMesh(source, "penetration_blue", units);
                core = readMesh(source, "penetration_core", units);
                hit = readMesh(source, "armor_break_1", units);
                JsonArray hitTrack = tracks.getAsJsonArray("armor_break_1");
                double hitStart = hitTrack.asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(key -> key.has("scale") && GsonHelper.getAsFloat(key, "scale") == 0.0F
                                && GsonHelper.getAsDouble(key, "time") > 0.0)
                        .mapToDouble(key -> GsonHelper.getAsDouble(key, "time")).min().orElseThrow();
                hops = List.of(new Hop(tracks.getAsJsonArray("piercing_arrow"),
                        tracks.getAsJsonArray("penetration_blue"), tracks.getAsJsonArray("penetration_core"),
                        hitTrack, hitStart));
                movement = null;
            } else if (effect == 1) {
                arrow = readMesh(source, "aerial_arrow", units);
                JsonArray arrowTrack = tracks.getAsJsonArray("aerial_arrow");
                List<Vec3> path = arrowTrack.asList().stream().map(JsonElement::getAsJsonObject)
                        .filter(key -> key.has("position")).map(key -> vector(key.getAsJsonArray("position"))).toList();
                Basis authoredDirection = new Basis(path.getLast().subtract(path.getFirst()));
                Mesh authoredTrace = readMesh(source, "forward_trace", units);
                trace = new Mesh(authoredTrace.vertices().stream().map(point -> new Vec3(
                        point.dot(authoredDirection.forward()), point.dot(authoredDirection.up()),
                        point.dot(authoredDirection.right()))).toList(), authoredTrace.faces());
                core = null;
                hit = readMesh(source, "aerial_hit", units);
                hops = List.of(new Hop(arrowTrack, tracks.getAsJsonArray("forward_trace"), null,
                        tracks.getAsJsonArray("aerial_hit")));
                movement = new MovementData(source, units);
            } else {
                arrow = readMesh(source, "arrow_hop_1", units);
                trace = readMesh(source, "trace_1", units);
                core = readMesh(source, "trace_core_1", units);
                hit = readMesh(source, "hit_1", units);
                List<Hop> hopList = new ArrayList<>();
                for (int index = 1; index <= 3; index++) {
                    hopList.add(new Hop(tracks.getAsJsonArray("arrow_hop_" + index),
                            tracks.getAsJsonArray("trace_" + index), tracks.getAsJsonArray("trace_core_" + index),
                            tracks.getAsJsonArray("hit_" + index)));
                }
                hops = List.copyOf(hopList);
                movement = null;
            }
            arrowDetail = detail;
            traceLength = trace.vertices().stream().mapToDouble(point -> point.x).max().orElseThrow();
        }

        private static Vec3 groupOrigin(JsonObject source, String group) {
            return source.getAsJsonArray("groups").asList().stream().map(JsonElement::getAsJsonObject)
                    .filter(entry -> GsonHelper.getAsString(entry, "name").equals(group))
                    .map(entry -> vector(entry.getAsJsonArray("origin"))).findFirst().orElseThrow();
        }

        private static Mesh readMesh(JsonObject source, String group, double units) {
            Vec3 origin = groupOrigin(source, group);
            JsonObject mesh = source.getAsJsonArray("geometry").asList().stream().map(JsonElement::getAsJsonObject)
                    .filter(entry -> GsonHelper.getAsString(entry, "group").equals(group)).findFirst().orElseThrow();
            List<Vec3> vertices = mesh.getAsJsonArray("vertices").asList().stream()
                    .map(entry -> vector(entry.getAsJsonArray()).subtract(origin).scale(1.0 / units)).toList();
            List<Face> faces = new ArrayList<>();
            JsonArray palette = mesh.getAsJsonArray("palette_indices");
            JsonArray sourceFaces = mesh.getAsJsonArray("faces");
            for (int index = 0; index < sourceFaces.size(); index++) {
                faces.add(new Face(sourceFaces.get(index).getAsJsonArray().asList().stream()
                        .mapToInt(JsonElement::getAsInt).toArray(), palette.get(index).getAsInt()));
            }
            return new Mesh(vertices, List.copyOf(faces));
        }
    }
}
