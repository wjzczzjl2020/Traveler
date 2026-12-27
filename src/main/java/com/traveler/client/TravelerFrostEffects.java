package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.traveler.TravelerMod;
import com.traveler.entity.TravelerEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.ParticleStatus;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/** Frost mage basic attack visuals, driven only by the synced frost cast state. */
final class TravelerFrostEffects {
    private static final int WHITE = 0xE9FBFF;
    private static final int ICE = 0xA9F4F2;
    private static final int BLUE = 0x65CFE5;
    private static final Vec3 Y = new Vec3(0.0, 1.0, 0.0);
    private static final RenderType LANCE = RenderType.entityCutoutNoCull(texture("frost_lance"));
    private static final RenderType SPEAR = RenderType.entityCutoutNoCull(texture("frost_spear"));
    private static final RenderType MOTE = RenderType.entityTranslucent(texture("frost_mote"));
    private static final RenderType MIST = RenderType.entityTranslucent(texture("frost_mist"));
    private static final RenderType SPLINTER = RenderType.entityTranslucent(texture("frost_splinter"));
    // FrostScene.tomb / Pen.iceBlock use these exact textures and translucent layers.
    private static final RenderType CAP = RenderType.entityTranslucent(texture("frost_ice_top"));
    private static final RenderType RIME = RenderType.entityTranslucent(texture("frost_rime"));
    private static final RenderType LINE = RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/white_concrete.png"));
    private static final RenderType FACE = RenderType.entityTranslucent(
            ResourceLocation.withDefaultNamespace("textures/block/ice.png"));
    private static final RenderType CHIP = RenderType.entityTranslucent(texture("frost_splinter"));
    private static final RenderType STAR = RenderType.entityTranslucent(texture("frost_mote"));
    private static final RenderType SHARD = RenderType.entityTranslucent(texture("frost_shard"));
    private static final RenderType SPIKE = RenderType.entityTranslucent(texture("frost_spike"));
    private static final java.util.Set<Long> TOMB_PUFFED = new java.util.HashSet<>();
    private static final java.util.Map<Long, java.util.List<Spike>> SPIKES = new java.util.HashMap<>();
    private static RenderType snow;

    private record Spike(Vec3 foot, Vec3 axis, int index, int wave) {
    }

    private TravelerFrostEffects() {
    }

    private static ResourceLocation texture(String name) {
        return ResourceLocation.fromNamespaceAndPath(TravelerMod.MOD_ID,
                "textures/effect/frost/" + name + ".png");
    }

    static void endBatch(MultiBufferSource.BufferSource buffers) {
        buffers.endBatch(LANCE);
        buffers.endBatch(SPEAR);
        buffers.endBatch(MOTE);
        buffers.endBatch(MIST);
        buffers.endBatch(SPLINTER);
        buffers.endBatch(CAP);
        buffers.endBatch(RIME);
        buffers.endBatch(LINE);
        buffers.endBatch(FACE);
        buffers.endBatch(CHIP);
        buffers.endBatch(STAR);
        buffers.endBatch(SHARD);
        buffers.endBatch(SPIKE);
        if (snow != null) {
            buffers.endBatch(snow);
        }
    }

    static boolean render(TravelerEntity caster, RenderLevelStageEvent event, MultiBufferSource buffers,
            float partial, ParticleStatus particles) {
        boolean drawn = false;
        CompoundTag state = caster.frostState();
        if (!state.isEmpty()) {
            drawn |= renderBolt(caster, state, event, buffers, partial, particles);
        }
        CompoundTag skill = caster.frostSkillState();
        if (!skill.isEmpty() && skill.getInt("Kind") > 0) {
            drawn |= renderSkill(caster, skill, event, buffers, partial, particles);
        }
        CompoundTag blizzard = caster.blizzardState();
        if (!blizzard.isEmpty()) {
            drawn |= renderBlizzard(caster, blizzard, event, buffers, partial, particles);
        }
        CompoundTag aura = caster.frostAuraState();
        if (!aura.isEmpty()) {
            drawn |= renderAura(caster, aura, event, buffers, partial, particles);
        }
        return drawn;
    }

    private static boolean renderBolt(TravelerEntity caster, CompoundTag state, RenderLevelStageEvent event,
            MultiBufferSource buffers, float partial, ParticleStatus particles) {
        long now = caster.level().getGameTime();
        float age = now - state.getLong("Start") + partial;
        boolean charging = !state.contains("X");
        boolean ended = state.contains("Impact");
        boolean lost = state.getBoolean("Lost");
        boolean damaged = state.getBoolean("Damage");
        float elapsed = ended ? Math.max(0, now - state.getLong("Impact") + partial) : 0.0F;
        if (age < 0.0F || ended && elapsed >= 8.0F || !ended && age > 80.0F) {
            return false;
        }
        var camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Vec3 right = Vec3.directionFromRotation(0.0F, camera.getYRot()).cross(Y).normalize();
        Vec3 forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        Vec3 up = right.cross(forward).normalize();
        PoseStack.Pose pose = event.getPoseStack().last();
        int low = particles == ParticleStatus.MINIMAL ? 2 : particles == ParticleStatus.DECREASED ? 1 : 0;
        if (charging) {
            if (age >= 5.0F || !(Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(caster)
                    instanceof TravelerRenderer renderer)) {
                return false;
            }
            Vec3 point = renderer.modelFor(caster).frostAnchor(caster, age, partial).subtract(cameraPos);
            float grow = Mth.clamp(age / 5.0F, 0.0F, 1.0F);
            Vec3 dir = Vec3.directionFromRotation(caster.getXRot(), caster.yBodyRot);
            if (dir.lengthSqr() < 1.0E-6) {
                dir = forward;
            }
            dir = dir.normalize();
            weapon(pose, buffers.getBuffer(LANCE), point, dir, right, up, 0.22F * grow, 0.55F * grow, WHITE, grow);
            sprite(pose, buffers.getBuffer(MOTE), point.add(dir.scale(0.31 * 0.55 * grow)), right, up,
                    0.12F * grow, 0.12F * grow, WHITE, grow);
            for (int i = 0; i < 3 - low; i++) {
                double angle = age * 0.5 + i * 2.09;
                Vec3 around = radial(angle).scale(0.38 - 0.24 * grow);
                sprite(pose, buffers.getBuffer(MOTE), point.add(around), right, up,
                        0.09F, 0.09F, ICE, grow);
            }
            return true;
        }
        Vec3 position = new Vec3(state.getDouble("X"), state.getDouble("Y"), state.getDouble("Z")).subtract(cameraPos);
        Vec3 step = new Vec3(state.getFloat("DX"), state.getFloat("DY"), state.getFloat("DZ"));
        Vec3 axis = step.lengthSqr() > 1.0E-8 ? step.normalize() : forward;
        if (!ended) {
            position = position.add(step.scale(Mth.clamp(now - state.getLong("Tick") + partial, 0.0F, 1.0F)));
            weapon(pose, buffers.getBuffer(LANCE), position, axis, right, up, 0.22F, 0.55F, WHITE, 1.0F);
            for (int j = 1; j <= 4 - low; j++) {
                Vec3 trail = position.subtract(axis.scale(0.55F * 0.37F + j * 0.095F));
                sprite(pose, buffers.getBuffer(MIST), trail, right, up, 0.15F, 0.10F, BLUE, 0.55F - j * 0.1F);
            }
            return true;
        }
        float fade = Mth.clamp(elapsed / 6.0F, 0.0F, 1.0F);
        if (lost) {
            sprite(pose, buffers.getBuffer(MIST), position, right, up, 0.18F + 0.12F * fade, 0.14F + 0.08F * fade,
                    BLUE, (1.0F - fade) * 0.6F);
            return true;
        }
        sprite(pose, buffers.getBuffer(MOTE), position, right, up, 0.21F, 0.21F, damaged ? WHITE : ICE,
                (damaged ? 1.0F : 0.5F) * (1.0F - fade));
        if (damaged) {
            int chips = low == 2 ? 1 : 3;
            for (int j = 0; j < chips; j++) {
                Vec3 offset = radial(j * 2.4).scale(0.5F * fade).add(axis.scale(fade * 0.2F))
                        .add(0.0, 0.3 * Math.sin(Math.PI * fade), 0.0);
                sprite(pose, buffers.getBuffer(SPLINTER), position.add(offset), right, up, 0.14F, 0.18F, ICE,
                        1.0F - fade);
            }
        }
        return true;
    }

    private static void weapon(PoseStack.Pose pose, VertexConsumer vertices, Vec3 center, Vec3 axis, Vec3 right,
            Vec3 up, float width, float length, int rgb, float alpha) {
        if (alpha <= 0.0F || width <= 0.0F || length <= 0.0F) {
            return;
        }
        Vec3 x = axis.cross(right.cross(up));
        if (x.lengthSqr() < 0.01) {
            x = right;
        }
        x = x.normalize();
        Vec3 y = axis.scale(length);
        Vec3 z = axis.cross(x);
        if (z.lengthSqr() > 1.0E-8) {
            z = z.normalize();
            Vec3 d = z.scale(width);
            quad(pose, vertices, center.subtract(d.add(y).scale(0.5)), d, y, rgb, alpha);
        }
        Vec3 d = x.scale(width);
        quad(pose, vertices, center.subtract(d.add(y).scale(0.5)), d, y, rgb, alpha);
    }

    private static void sprite(PoseStack.Pose pose, VertexConsumer vertices, Vec3 center, Vec3 right, Vec3 up,
            float width, float height, int rgb, float alpha) {
        if (alpha <= 0.0F || width <= 0.0F || height <= 0.0F) {
            return;
        }
        Vec3 x = right.scale(width);
        Vec3 y = up.scale(height);
        quad(pose, vertices, center.subtract(x.add(y).scale(0.5)), x, y, rgb, alpha);
    }

    private static void quad(PoseStack.Pose pose, VertexConsumer vertices, Vec3 start, Vec3 x, Vec3 y,
            int rgb, float alpha) {
        if (alpha < 0.005F) {
            return;
        }
        int color = (Math.round(Mth.clamp(alpha, 0.0F, 1.0F) * 255.0F) << 24) | rgb;
        vertex(vertices, pose, start, 0.0F, 1.0F, color);
        vertex(vertices, pose, start.add(x), 1.0F, 1.0F, color);
        vertex(vertices, pose, start.add(x).add(y), 1.0F, 0.0F, color);
        vertex(vertices, pose, start.add(y), 0.0F, 0.0F, color);
    }

    private static void vertex(VertexConsumer vertices, PoseStack.Pose pose, Vec3 point, float u, float v, int color) {
        vertices.addVertex(pose, (float) point.x, (float) point.y, (float) point.z).setColor(color).setUv(u, v)
                .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(pose, 0.0F, 1.0F, 0.0F);
    }

    private static Vec3 radial(double angle) {
        return new Vec3(Math.cos(angle), 0.0, Math.sin(angle));
    }

    private static boolean renderSkill(TravelerEntity caster, CompoundTag skill, RenderLevelStageEvent event,
            MultiBufferSource buffers, float partial, ParticleStatus particles) {
        long now = caster.level().getGameTime();
        long start = skill.getLong("Start");
        long release = skill.getLong("Release");
        long end = skill.getLong("End");
        long stateEnd = skill.getLong("StateEnd");
        if (now > stateEnd + 2) {
            return false;
        }
        float age = now - start + partial;
        if (age < 0.0F) {
            return false;
        }
        int kind = skill.getInt("Kind");
        var camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Vec3 right = Vec3.directionFromRotation(0.0F, camera.getYRot()).cross(Y).normalize();
        Vec3 forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        Vec3 up = right.cross(forward).normalize();
        PoseStack.Pose pose = event.getPoseStack().last();
        int low = particles == ParticleStatus.MINIMAL ? 2 : particles == ParticleStatus.DECREASED ? 1 : 0;
        if (kind == 1) {
            return renderCone(caster, skill, pose, buffers, cameraPos, right, up, age, release - start, low);
        }
        if (kind == 4) {
            return renderLance(caster, skill, pose, buffers, cameraPos, right, up, partial, age, release - start, low);
        }
        if (kind == 5) {
            return false;
        }
        if (kind == 6) {
            return renderRift(caster, skill, pose, buffers, cameraPos, right, up, age, low, false,
                    skill.getBoolean("Echo"));
        }
        if (kind == 7) {
            return renderRift(caster, skill, pose, buffers, cameraPos, right, up, age, low, true, false);
        }
        return renderTomb(caster, skill, pose, buffers, cameraPos, right, up, partial, age, kind == 3,
                release - start, end - start, low);
    }

    private static boolean renderCone(TravelerEntity caster, CompoundTag skill, PoseStack.Pose pose,
            MultiBufferSource buffers, Vec3 cameraPos, Vec3 right, Vec3 up, float age, float releaseAge, int low) {
        var ends = skill.getList("Ends", 6);
        int count = ends.size() >= 21 ? ends.size() / 3 : (skill.getBoolean("Focus") ? 9 : 7);
        int half = count / 2;
        double step = 50.0 / half;
        Vec3 origin = new Vec3(skill.getDouble("X"), skill.getDouble("Y"), skill.getDouble("Z")).subtract(cameraPos);
        Vec3 aim = new Vec3(skill.getDouble("AX"), skill.getDouble("AY"), skill.getDouble("AZ"));
        if (aim.lengthSqr() < 1.0E-6) {
            aim = Vec3.directionFromRotation(caster.getXRot(), caster.getYRot());
        }
        aim = aim.normalize();
        Vec3 look = Vec3.directionFromRotation(0.0F, caster.getYRot());
        Vec3 casterRight = look.cross(Y);
        if (casterRight.lengthSqr() < 1.0E-6) {
            casterRight = right;
        }
        casterRight = casterRight.normalize();
        boolean drawn = false;
        if (age < releaseAge) {
            if (age <= 0.0F) {
                return false;
            }
            for (int i = -half; i <= half; i++) {
                double grow = ease((age - Math.abs(i) * 0.55) / Math.max(1.0F, releaseAge - 2.0F));
                if (grow <= 0.0) {
                    continue;
                }
                Vec3 axis = aim.yRot((float) Math.toRadians(i * step));
                Vec3 at = origin.add(casterRight.scale(0.135 * i)).add(axis.scale(0.14));
                double len = 0.76 * (1.0 - 0.067 * Math.abs(i));
                weapon(pose, buffers.getBuffer(LANCE), at, axis, right, up, 0.22F * (float) grow,
                        (float) (len * grow), WHITE, (float) grow);
                sprite(pose, buffers.getBuffer(STAR), at.add(axis.scale(0.31 * len * grow)), right, up,
                        0.12F, 0.12F, WHITE, (float) grow);
                drawn = true;
            }
            return drawn;
        }
        if (ends.size() < count * 3) {
            return false;
        }
        for (int i = -half; i <= half; i++) {
            double dt = age - releaseAge - Math.abs(i);
            Vec3 end = new Vec3(ends.getDouble((i + half) * 3), ends.getDouble((i + half) * 3 + 1),
                    ends.getDouble((i + half) * 3 + 2)).subtract(cameraPos);
            Vec3 axis = end.subtract(origin);
            double dist = axis.length();
            if (dist < 1.0E-4) {
                continue;
            }
            axis = axis.scale(1.0 / dist);
            double len = 0.76 * (1.0 - 0.067 * Math.abs(i));
            if (dt < 0.0) {
                double grow = ease((age - Math.abs(i) * 0.55) / Math.max(1.0F, releaseAge - 2.0F));
                Vec3 spawnAxis = aim.yRot((float) Math.toRadians(i * step));
                Vec3 at = origin.add(casterRight.scale(0.135 * i)).add(spawnAxis.scale(0.14));
                weapon(pose, buffers.getBuffer(LANCE), at, spawnAxis, right, up, 0.22F * (float) grow,
                        (float) (len * grow), WHITE, (float) grow);
                sprite(pose, buffers.getBuffer(STAR), at.add(spawnAxis.scale(0.31 * len * grow)), right, up,
                        0.12F, 0.12F, WHITE, (float) grow);
                drawn = true;
                continue;
            }
            double flight = dist / 1.07;
            if (dt < flight) {
                Vec3 at = origin.add(axis.scale(1.07 * dt));
                weapon(pose, buffers.getBuffer(LANCE), at, axis, right, up, 0.22F, (float) len,
                        i == 0 ? WHITE : ICE, 1.0F);
                for (int j = 1; j <= 4 - low; j++) {
                    Vec3 trail = at.subtract(axis.scale(len * 0.37 + j * 0.095));
                    sprite(pose, buffers.getBuffer(MIST), trail, right, up, 0.15F, 0.10F, BLUE, 0.55F - j * 0.1F);
                }
                drawn = true;
            } else {
                double f = (dt - flight) / 5.0;
                if (f >= 1.0) {
                    continue;
                }
                sprite(pose, buffers.getBuffer(STAR), end, right, up, 0.21F, 0.21F, WHITE, (float) (1.0 - f));
                int chips = low == 2 ? 1 : 3;
                for (int j = 0; j < chips; j++) {
                    Vec3 offset = radial(j * 2.4).scale(0.5 * f).add(axis.scale(f * 0.2))
                            .add(0.0, 0.3 * Math.sin(Math.PI * f), 0.0);
                    sprite(pose, buffers.getBuffer(CHIP), end.add(offset), right, up, 0.14F, 0.18F, ICE,
                            (float) (1.0 - f));
                }
                drawn = true;
            }
        }
        return drawn;
    }

    private static boolean renderLance(TravelerEntity caster, CompoundTag skill, PoseStack.Pose pose,
            MultiBufferSource buffers, Vec3 cameraPos, Vec3 right, Vec3 up, float partial, float age,
            float releaseAge, int low) {
        Vec3 origin = new Vec3(skill.getDouble("X"), skill.getDouble("Y"), skill.getDouble("Z")).subtract(cameraPos);
        Vec3 axis = new Vec3(skill.getDouble("AX"), skill.getDouble("AY"), skill.getDouble("AZ"));
        if (axis.lengthSqr() < 1.0E-6) {
            axis = Vec3.directionFromRotation(caster.getXRot(), caster.getYRot());
        }
        axis = axis.normalize();
        boolean focus = skill.getBoolean("Focus");
        float size = skill.getBoolean("Echo") ? 1.15F : 1.0F;
        if (age < releaseAge) {
            if (age < 4.0F) {
                return false;
            }
            double grow = ease((age - 4.0) / 2.5);
            if (grow <= 0.0) {
                return false;
            }
            Vec3 pos = caster.getPosition(partial).add(0.0, caster.getBbHeight() * 0.74, 0.0);
            var target = caster.level().getEntity(skill.getInt("Target"));
            Vec3 aimPoint = target instanceof net.minecraft.world.entity.LivingEntity living
                    ? living.getPosition(partial).add(0.0, living.getBbHeight() * 0.55, 0.0)
                    : pos.add(axis.scale(4.0));
            Vec3 dir = aimPoint.subtract(pos);
            if (dir.lengthSqr() < 1.0E-6) {
                dir = axis;
            }
            dir = dir.normalize();
            Vec3 look = Vec3.directionFromRotation(0.0F, caster.getYRot());
            Vec3 sideRight = look.cross(Y);
            if (sideRight.lengthSqr() < 1.0E-6) {
                sideRight = right;
            }
            sideRight = sideRight.normalize();
            double side = caster.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT ? -1.0 : 1.0;
            double swing = ease((Math.min(age, 9.0) - 8.0) / 1.6);
            double angle = -3.95 + 0.36 * ease((age - 4.0) / 4.0) + 2.04 * swing;
            Vec3 hand = pos.add(sideRight.scale(side * (0.37 - 0.1 * swing)))
                    .add(look.scale(-0.61 * Math.sin(angle) - 0.08 + 0.17 * swing))
                    .add(0.0, 0.04 - 0.61 * Math.cos(angle), 0.0);
            dir = aimPoint.subtract(hand).normalize();
            origin = hand.subtract(cameraPos);
            axis = dir;
            weapon(pose, buffers.getBuffer(SPEAR), origin, axis, right, up, 1.88F * (float) grow * size,
                    2.42F * (float) grow * size, WHITE, (float) grow);
            sprite(pose, buffers.getBuffer(STAR), origin.add(axis.scale(0.31 * 2.42 * grow * size)), right, up,
                    0.12F, 0.12F, WHITE, (float) grow);
            int orbit = low == 2 ? 1 : 3;
            for (int j = 0; j < orbit; j++) {
                sprite(pose, buffers.getBuffer(STAR), origin.add(radial(age * 0.5 + j * 2.09).scale(0.38 - 0.24 * grow)),
                        right, up, 0.09F, 0.09F, ICE, (float) grow);
            }
            return true;
        }
        if (!skill.contains("Impact")) {
            weapon(pose, buffers.getBuffer(SPEAR), origin, axis, right, up, 1.88F * size, 2.42F * size, WHITE, 1.0F);
            for (int j = 1; j <= 4 - low; j++) {
                Vec3 trail = origin.subtract(axis.scale(2.42 * 0.5 * size + j * 0.095));
                sprite(pose, buffers.getBuffer(MIST), trail, right, up, 0.15F, 0.10F, BLUE, 0.55F - j * 0.1F);
            }
            return true;
        }
        long start = skill.getLong("Start");
        long impact = skill.getLong("Impact");
        float f = (age - (impact - start)) / 5.0F;
        if (f >= 1.0F) {
            return false;
        }
        f = Math.max(0.0F, f);
        sprite(pose, buffers.getBuffer(STAR), origin, right, up, 0.43F * size, 0.43F * size, WHITE, 1.0F - f);
        int chips = low == 2 ? 4 : 10;
        for (int j = 0; j < chips; j++) {
            Vec3 offset = radial(j * 2.4).scale(0.5 * f * size).add(axis.scale(f * size))
                    .add(0.0, 0.3 * Math.sin(Math.PI * f), 0.0);
            sprite(pose, buffers.getBuffer(CHIP), origin.add(offset), right, up, 0.14F, 0.18F, ICE, 1.0F - f);
        }
        if (focus && skill.getBoolean("Damage")) {
            int sparks = low == 2 ? 3 : 8;
            for (int j = 0; j < sparks; j++) {
                double angle = j * (Math.PI * 2.0 / sparks);
                Vec3 at = origin.add(radial(angle).scale((0.8 + 1.2 * f) * size))
                        .add(0.0, 0.15 * Math.sin(Math.PI * f), 0.0);
                sprite(pose, buffers.getBuffer(CHIP), at, right, up, 0.14F, 0.18F, ICE, (1.0F - f) * 0.9F);
            }
        }
        return true;
    }

    private static boolean renderTomb(TravelerEntity caster, CompoundTag skill, PoseStack.Pose pose,
            MultiBufferSource buffers, Vec3 cameraPos, Vec3 right, Vec3 up, float partial, float age, boolean self,
            float releaseAge, float endAge, int low) {
        float tombAge = age - releaseAge;
        if (tombAge < 0.0F) {
            return false;
        }
        float endTombAge = endAge - releaseAge;
        if (tombAge >= endTombAge + 5.0F) {
            return false;
        }
        Vec3 foot;
        float width;
        float height;
        if (self) {
            foot = caster.getPosition(partial).subtract(cameraPos).add(0.0, 0.025, 0.0);
            width = caster.getBbWidth();
            height = caster.getBbHeight();
        } else {
            var target = caster.level().getEntity(skill.getInt("Target"));
            if (target instanceof net.minecraft.world.entity.LivingEntity living && living.isAlive()) {
                foot = living.getPosition(partial).subtract(cameraPos).add(0.0, 0.025, 0.0);
                width = living.getBbWidth();
                height = living.getBbHeight();
            } else {
                foot = new Vec3(skill.getDouble("X"), skill.getDouble("Y"), skill.getDouble("Z"))
                        .subtract(cameraPos).add(0.0, 0.025, 0.0);
                width = 0.68F;
                height = 1.84F;
            }
        }
        long start = skill.getLong("Start");
        long key = ((long) caster.getId() << 32) ^ start;
        if (tombAge < 1.0F && TOMB_PUFFED.add(key)) {
            if (TOMB_PUFFED.size() > 512) {
                TOMB_PUFFED.clear();
                TOMB_PUFFED.add(key);
            }
            Vec3 puff = foot.add(cameraPos).subtract(0.0, 0.025, 0.0);
            int flakes = low == 2 ? 16 : 64;
            for (int i = 0; i < flakes; i++) {
                Vec3 d = radial(i * Math.PI / 32.0);
                caster.level().addParticle(net.minecraft.core.particles.ParticleTypes.SNOWFLAKE,
                        puff.x + 0.52 * d.x, puff.y + 0.13, puff.z + 0.52 * d.z, 0.34 * d.x, 0.055, 0.34 * d.z);
            }
        }
        float grow = ease(tombAge / 5.0F);
        if (grow <= 0.0F) {
            return false;
        }
        float breakup = ease((tombAge - endTombAge) / 5.0F);
        float radius = Math.max(0.64F, width * 0.5F + 0.29F);
        float h = (height + 0.38F) * grow;
        float a = 1.0F - breakup;
        // Pen.iceBlock: top cap, four outward faces and the thin top edge line.
        Vec3 top = foot.add(-radius, h, -radius);
        quad(pose, buffers.getBuffer(CAP), top, new Vec3(0.0, 0.0, 2.0 * radius), new Vec3(2.0 * radius, 0.0, 0.0),
                0xFFFFFF, 0.97F * a);
        for (int i = 0; i < 4; i++) {
            Vec3 out = radial(i * Math.PI / 2.0);
            Vec3 edge = out.cross(Y).scale(2.0 * radius);
            Vec3 base = foot.add(out.scale(radius)).subtract(edge.scale(0.5));
            if (Vec3.ZERO.subtract(base).dot(out) <= 0.0) {
                continue;
            }
            quad(pose, buffers.getBuffer(RIME), base, edge, Y.scale(h),
                    i % 2 == 0 ? 0xB2D7EE : 0xF0FFFF, 0.72F * a);
            quad(pose, buffers.getBuffer(LINE), base.add(out.scale(0.003)).add(0.0, h * 0.94, 0.0), edge,
                    Y.scale(h * 0.06), WHITE, 0.8F * a);
        }
        if (self) {
            int stars = low == 2 ? 3 : low == 1 ? 6 : 9;
            for (int i = 0; i < stars; i++) {
                double f = (tombAge * 0.039 + i * 0.111) % 1.0;
                Vec3 at = foot.add(radial(i * 2.4).scale(radius + 0.32)).add(0.0, height * f, 0.0);
                sprite(pose, buffers.getBuffer(STAR), at, right, up, 0.18F, 0.18F, WHITE,
                        (float) (Math.sin(f * Math.PI) * a));
            }
        }
        if (breakup > 0.0F) {
            int perSide = low == 2 ? 2 : low == 1 ? 3 : 4;
            for (int i = 0; i < 4; i++) {
                Vec3 out = radial(i * Math.PI / 2.0);
                Vec3 along = out.cross(Y);
                Vec3 base = foot.add(out.scale(radius));
                for (int j = 0; j < perSide; j++) {
                    double k = perSide == 4 ? j : j * (3.0 / Math.max(1, perSide - 1));
                    Vec3 at = base.add(along.scale(radius * (k * 0.48 - 1.0)))
                            .add(out.scale(1.37 * breakup))
                            .add(0.0, height * (0.22 + 0.21 * k) * (1.0 - breakup), 0.0);
                    sprite(pose, buffers.getBuffer(CHIP), at, right, up, 0.24F, 0.32F, ICE, 1.0F - breakup);
                }
            }
        }
        if (tombAge >= endTombAge) {
            int tiles = low == 2 ? 16 : low == 1 ? 24 : 32;
            for (int j = 0; j < tiles; j++) {
                double angle = tiles == 32 ? j * Math.PI / 16.0 : j * (Math.PI * 2.0 / tiles);
                Vec3 at = foot.add(radial(angle).scale(5.0 * breakup));
                float size = 0.23F;
                quad(pose, buffers.getBuffer(FACE), at.add(-size * 0.5, 0.0, size * 0.5),
                        new Vec3(size, 0.0, 0.0), new Vec3(0.0, 0.0, -size), ICE, 1.0F - breakup);
            }
        }
        return true;
    }

    private static boolean renderBlizzard(TravelerEntity caster, CompoundTag skill, RenderLevelStageEvent event,
            MultiBufferSource buffers, float partial, ParticleStatus particles) {
        long castStart = skill.getLong("CastStart");
        if (castStart <= 0) {
            return false;
        }
        float t = (caster.level().getGameTime() - castStart) + partial;
        if (t < 0.0F) {
            return false;
        }
        double e = t - 24.0;
        double a = ease(t / 7.0) * ease((128.0 - e) / 8.0);
        double build = ease((t - 5.0) / 14.0);
        var camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Vec3 right = Vec3.directionFromRotation(0.0F, camera.getYRot()).cross(Y).normalize();
        Vec3 forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        Vec3 up = right.cross(forward).normalize();
        PoseStack.Pose pose = event.getPoseStack().last();
        int low = particles == ParticleStatus.MINIMAL ? 2 : particles == ParticleStatus.DECREASED ? 1 : 0;
        Vec3 ground = new Vec3(skill.getDouble("X"), skill.getDouble("Y"), skill.getDouble("Z")).subtract(cameraPos);
        double roof = skill.getDouble("Roof");
        for (int i = 0; i < 24; i++) {
            double angle = i % 3 * 2.094 + i / 3 * 0.23 * build + t * 0.028;
            double r = 7.0 - 4.0 * build + (i % 5) * 0.66 * build;
            Vec3 at = ground.add(radial(angle).scale(r)).add(0.0, roof * (0.88 + 0.045 * Math.sin(i * 4.2)), 0.0);
            sprite(pose, buffers.getBuffer(MIST), at, right, up, (float) (2.7 + build * 1.65),
                    (float) Math.min(roof * 0.28, 1.65), i % 3 == 0 ? 0x315A91 : BLUE, (float) (0.73 * a));
            sprite(pose, buffers.getBuffer(MIST), at.add(0.0, roof * 0.052, 0.0), right, up, 2.94F,
                    (float) Math.min(roof * 0.2, 1.18), WHITE, (float) (0.46 * a));
        }
        if (e < 0.0) {
            return true;
        }
        double opacity = a * ease(e / 6.0);
        double gust = Math.pow(0.5 + 0.5 * Math.cos(e * Math.PI / 10.0), 4.0);
        int snowCount = 680 - 215 * low;
        RenderType snow = snowLayer();
        for (int i = 0; i < snowCount; i++) {
            double r = 6.65 * Math.sqrt((i * 0.754878 + 0.13) % 1.0);
            double layer = (i * 0.56984) % 1.0;
            double angle = 2.39996 * i + e * 2.0 * (0.037 + 0.022 * layer + 0.025 / (1.0 + r))
                    + 0.08 * Math.sin(e * 0.31);
            Vec3 at = ground.add(radial(angle).scale(r + 0.18 * Math.sin(i + e * 0.08)))
                    .add(0.0, roof * (0.08 + 0.72 * layer + 0.05 * Math.sin(i + e * 0.12)), 0.0);
            double size = 0.16 + 0.13 * ((i * 0.367) % 1.0) + 0.05 * gust;
            sprite(pose, buffers.getBuffer(snow), at, right, up, (float) size, (float) size, WHITE,
                    (float) (opacity * (0.86 + 0.14 * Math.sin(i + e * 0.3))));
            if (i % 9 == 0) {
                sprite(pose, buffers.getBuffer(CHIP), at.add(0.0, 0.12, 0.16), right, up, 0.21F, 0.29F, ICE,
                        (float) (opacity * (0.72 + 0.28 * gust)));
            }
        }
        return true;
    }

    private static boolean renderAura(TravelerEntity caster, CompoundTag aura, RenderLevelStageEvent event,
            MultiBufferSource buffers, float partial, ParticleStatus particles) {
        long now = caster.level().getGameTime();
        var camera = event.getCamera();
        Vec3 cameraPos = camera.getPosition();
        Vec3 right = Vec3.directionFromRotation(0.0F, camera.getYRot()).cross(Y).normalize();
        Vec3 forward = Vec3.directionFromRotation(camera.getXRot(), camera.getYRot());
        Vec3 up = right.cross(forward).normalize();
        PoseStack.Pose pose = event.getPoseStack().last();
        int low = particles == ParticleStatus.MINIMAL ? 2 : particles == ParticleStatus.DECREASED ? 1 : 0;
        boolean drawn = false;
        if (aura.getBoolean("Domain")) {
            Vec3 base = caster.getPosition(partial).subtract(cameraPos);
            double spin = (now + partial) * 0.012;
            int motes = low == 2 ? 8 : low == 1 ? 12 : 18;
            for (int i = 0; i < motes; i++) {
                double angle = spin + i * (Math.PI * 2.0 / motes);
                double r = 3.0 - 0.18 * Math.sin(i * 2.3 + now * 0.05);
                Vec3 at = base.add(radial(angle).scale(r))
                        .add(0.0, 0.08 + 0.05 * Math.sin(i * 1.7 + now * 0.08), 0.0);
                sprite(pose, buffers.getBuffer(MOTE), at, right, up, 0.16F, 0.16F, BLUE, 0.42F);
                if (low == 0 && i % 3 == 0) {
                    sprite(pose, buffers.getBuffer(RIME), at.add(0.0, 0.02, 0.0), right, up, 0.42F, 0.30F, ICE,
                            0.20F);
                }
            }
            drawn = true;
        }
        long echoUntil = aura.getLong("EchoUntil");
        if (echoUntil > now) {
            Vec3 base = caster.getPosition(partial).subtract(cameraPos);
            double bob = 0.10 * Math.sin((now + partial) * 0.16);
            double side = Math.max(0.4, caster.getBbWidth()) * 0.5 + 0.34;
            Vec3 crystal = base.add(side, caster.getBbHeight() + 0.28 + bob, 0.0);
            sprite(pose, buffers.getBuffer(SHARD), crystal, right, up, 0.20F, 0.32F, WHITE, 0.95F);
            sprite(pose, buffers.getBuffer(MOTE), crystal, right, up, 0.34F, 0.34F, ICE, 0.45F);
            if (low == 0) {
                for (int i = 0; i < 3; i++) {
                    double angle = now * 0.10 + i * 2.09;
                    Vec3 orbit = crystal.add(Math.cos(angle) * 0.24, 0.08 * Math.sin(angle * 1.7),
                            Math.sin(angle) * 0.24);
                    sprite(pose, buffers.getBuffer(MOTE), orbit, right, up, 0.10F, 0.10F, ICE, 0.72F);
                }
            }
            drawn = true;
        }
        return drawn;
    }

    private static boolean renderRift(TravelerEntity caster, CompoundTag skill, PoseStack.Pose pose,
            MultiBufferSource buffers, Vec3 cameraPos, Vec3 right, Vec3 up, float age, int low, boolean big,
            boolean echo) {
        long start = skill.getLong("Start");
        Vec3 groundWorld = new Vec3(skill.getDouble("X"), skill.getDouble("Y"), skill.getDouble("Z"));
        float t = age;
        if (t < 0.0F || t > (big ? 126.0F : 34.0F)) {
            return false;
        }
        Vec3 ground = groundWorld.subtract(cameraPos);
        double dt = t - (big ? 30.0 : 14.0);
        double radius = big ? 10.0 : (echo ? 4.6 : 4.0);
        double grow = ease((t - (big ? 6.0 : 1.0)) / (big ? 21.0 : 10.0));
        double fade = ease(((big ? 95.0 : 17.0) - dt) / (big ? 44.0 : 8.0));
        if (fade > 0.0) {
            int arms = big ? 9 : 6;
            int steps = big ? 25 : 12;
            for (int i = 0; i < arms; i++) {
                Vec3 axis = radial(i * 2.0 * Math.PI / arms + 0.11 * Math.sin(i * 3.0));
                Vec3 side = axis.cross(Y);
                Vec3 prev = ground;
                double width = big ? 0.21 : 0.155;
                double old = 0.0;
                double slope = Math.tan(Math.PI / arms - 0.11);
                int last = (int) Math.ceil(steps * grow);
                for (int j = 1; j <= last; j++) {
                    double f0 = Math.min(1.0, steps * grow - j + 1.0);
                    double offset = (0.24 * Math.sin(j * 1.37 + i) + 0.13 * Math.sin(j * 4.17 + i * 7.0))
                            * Math.min(1.0, j * 0.46);
                    double reach = radius * j / steps;
                    double limit = reach * slope;
                    double size = Math.min(limit,
                            width * (1.0 - 0.96 * (double) j / steps) * (0.88 + 0.21 * Math.sin(j * 2.0 + i)));
                    offset = Math.max(size - limit, Math.min(limit - size, offset));
                    Vec3 next = surface(groundWorld, cameraPos, caster, axis.scale(reach).add(side.scale(offset)));
                    Vec3 at = prev.lerp(next, f0);
                    size = old + (size - old) * f0;
                    crack(pose, buffers.getBuffer(LINE), prev, at, side, old, size, fade);
                    if (j % 5 == 3) {
                        Vec3 lateral = side.scale(j % 2 == 0 ? 1 : -1);
                        Vec3 dir = axis.add(lateral).normalize();
                        double length = (big ? 1.05 : 0.54) * ease((steps * grow - j) / 2.0);
                        Vec3 rel = at.add(cameraPos).subtract(groundWorld);
                        Vec3 mid = surface(groundWorld, cameraPos, caster,
                                rel.add(lateral.scale(0.45 * length)).add(axis.scale(0.19 * length)));
                        Vec3 tip = surface(groundWorld, cameraPos, caster, rel.add(dir.scale(length)));
                        crack(pose, buffers.getBuffer(LINE), at, mid, dir.cross(Y), size * 0.6, size * 0.34, fade);
                        crack(pose, buffers.getBuffer(LINE), mid, tip, dir.cross(Y), size * 0.34, 0.0, fade);
                    }
                    prev = at;
                    old = size;
                }
            }
        }
        for (Spike spike : spikesFor(caster, groundWorld, start, big, echo)) {
            if (big) {
                if (t <= 18.0F || t >= 125.0F || 25.0 * ease((t - 6.0) / 21.0) < spike.index()) {
                    continue;
                }
                double f = ease((t - 30.0 - spike.index() * 0.09) / 5.0);
                double h = 0.38 * ease((t - 18.0) / 10.0) + f * (1.1 + 0.41 * (spike.index() % 3));
                double width = 0.56 + f * 0.69;
                double alpha = ease((125.0 - t) / 44.0);
                Vec3 vector = spike.axis().scale(h * 0.14).add(0.0, h, 0.0);
                Vec3 foot = spike.foot().subtract(cameraPos);
                spike(pose, buffers.getBuffer(SPIKE), foot, vector, width, alpha);
                if (dt >= 0.0 && dt < 12.0 && low < 2) {
                    Vec3 at = foot.add(spike.axis().scale(f * 1.2)).add(0.0, h + 0.24, 0.0);
                    sprite(pose, buffers.getBuffer(CHIP), at, right, up, 0.23F, 0.30F, BLUE,
                            (float) (1.0 - dt / 12.0));
                }
                continue;
            }
            double spikeAge = t - 14.0 - 2.0 * spike.wave();
            if (spikeAge <= 0.0 || spikeAge >= 12.0) {
                continue;
            }
            double f = ease(spikeAge / 3.0);
            double alpha = 1.0 - ease((spikeAge - 7.0) / 5.0);
            double h = (1.12 - spike.wave() * 0.21 + 0.11 * Math.sin(spike.index() * 8.0)) * f * alpha
                    * (echo ? 1.12 : 1.0);
            double width = 0.57 * f * (echo ? 1.08 : 1.0);
            Vec3 vector = spike.axis().scale(h * 0.23).add(0.0, h, 0.0);
            Vec3 foot = spike.foot().subtract(cameraPos);
            spike(pose, buffers.getBuffer(SPIKE), foot, vector, width, alpha);
            double crackAlpha = 1.0 - alpha;
            if (crackAlpha > 0.0) {
                for (int j = 0; j < 3; j++) {
                    Vec3 p = foot.add(radial(j * 2.1).scale(0.63 * crackAlpha)).add(0.0, h, 0.0);
                    sprite(pose, buffers.getBuffer(CHIP), p, right, up, 0.15F, 0.18F, ICE,
                            (float) (1.0 - crackAlpha));
                }
            }
        }
        return true;
    }

    private static java.util.List<Spike> spikesFor(TravelerEntity caster, Vec3 centerWorld, long start, boolean big,
            boolean echo) {
        long key = (((long) caster.getId() << 32) ^ start) ^ (big ? 0x5A5A5A5AL : 0L) ^ (echo ? 0x3C3C3C3CL : 0L);
        var cached = SPIKES.get(key);
        if (cached != null) {
            return cached;
        }
        if (SPIKES.size() > 64) {
            SPIKES.clear();
        }
        var list = new java.util.ArrayList<Spike>();
        if (big) {
            for (int i = 0; i < 9; i++) {
                Vec3 axis = radial(i * 2.0 * Math.PI / 9.0 + 0.11 * Math.sin(i * 3.0));
                Vec3 side = axis.cross(Y);
                for (int j = 2; j <= 25; j += 4) {
                    double offset = 0.24 * Math.sin(j * 1.37 + i) + 0.13 * Math.sin(j * 4.17 + i * 7.0);
                    Vec3 at = centerWorld.add(axis.scale(10.0 * j / 25.0)).add(side.scale(offset));
                    addSpike(caster, list, at, axis, j, 0);
                }
            }
        } else {
            for (int wave = 0; wave < 3; wave++) {
                int count = 1 + wave * 7;
                for (int i = 0; i < count; i++) {
                    Vec3 dir = radial(i * 2.0 * Math.PI / count + wave * 0.49);
                    double spread = wave * (1.61 + 0.15 * Math.sin(i * 7.0)) * (echo ? 1.12 : 1.0);
                    Vec3 at = centerWorld.add(dir.scale(spread));
                    addSpike(caster, list, at, dir, i, wave);
                }
            }
        }
        SPIKES.put(key, list);
        return list;
    }

    private static void addSpike(TravelerEntity caster, java.util.List<Spike> list, Vec3 at, Vec3 dir, int index,
            int wave) {
        Vec3 hit = caster.level().clip(new net.minecraft.world.level.ClipContext(
                at.add(0.0, 1.38, 0.0), at.add(0.0, -2.0, 0.0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, caster)).getLocation();
        if (hit.y > at.y - 1.99) {
            list.add(new Spike(hit.add(0.0, 0.044, 0.0), dir, index, wave));
        }
    }

    private static Vec3 surface(Vec3 groundWorld, Vec3 cameraPos, TravelerEntity caster, Vec3 offset) {
        Vec3 at = groundWorld.add(offset);
        Vec3 hit = caster.level().clip(new net.minecraft.world.level.ClipContext(
                at.add(0.0, 1.38, 0.0), at.add(0.0, -2.0, 0.0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER,
                net.minecraft.world.level.ClipContext.Fluid.NONE, caster)).getLocation();
        double y = hit.y <= at.y - 1.99 ? at.y : hit.y + 0.044;
        return new Vec3(at.x, y, at.z).subtract(cameraPos);
    }

    private static RenderType snowLayer() {
        if (snow != null) {
            return snow;
        }
        try (var reader = Minecraft.getInstance().getResourceManager()
                .openAsReader(ResourceLocation.withDefaultNamespace("particles/snowflake.json"))) {
            var frames = com.google.gson.JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("textures");
            var id = ResourceLocation.parse(frames.get(frames.size() / 2).getAsString());
            String path = id.getPath();
            var file = id.withPath("textures/" + (path.startsWith("particle/") ? path : "particle/" + path) + ".png");
            snow = Minecraft.getInstance().getResourceManager().getResource(file).isPresent()
                    ? RenderType.entityTranslucent(file) : STAR;
        } catch (Exception ignored) {
            snow = STAR;
        }
        return snow;
    }

    private static void crack(PoseStack.Pose pose, VertexConsumer v, Vec3 from, Vec3 to, Vec3 side,
            double w0, double w1, double a) {
        if (a < 0.005 || from.distanceToSqr(to) < 1.0E-8) {
            return;
        }
        int alpha = ((int) (255 * Math.min(1.0, a))) << 24;
        for (int sign = -1; sign <= 1; sign += 2) {
            Vec3 x = side.scale(sign * w0);
            Vec3 y = side.scale(sign * w1);
            vertex(v, pose, from.add(x), 0.0F, 1.0F, alpha | 0x10204A);
            vertex(v, pose, to.add(y), 1.0F, 1.0F, alpha | 0x10204A);
            vertex(v, pose, to.add(y.scale(0.38)), 1.0F, 0.0F, alpha | 0x297BBD);
            vertex(v, pose, from.add(x.scale(0.38)), 0.0F, 0.0F, alpha | 0x297BBD);
            vertex(v, pose, from.add(x.scale(0.38)), 0.0F, 1.0F, alpha | 0x58CCFF);
            vertex(v, pose, to.add(y.scale(0.38)), 1.0F, 1.0F, alpha | 0x58CCFF);
            vertex(v, pose, to, 1.0F, 0.0F, alpha | 0xFFFFFF);
            vertex(v, pose, from, 0.0F, 0.0F, alpha | 0xFFFFFF);
        }
    }

    private static void spike(PoseStack.Pose pose, VertexConsumer out, Vec3 foot, Vec3 v, double width,
            double alpha) {
        if (alpha < 0.005 || v.y < 0.001) {
            return;
        }
        Vec3 across = v.cross(Y).normalize();
        if (across.lengthSqr() < 0.1) {
            across = new Vec3(1.0, 0.0, 0.0);
        }
        Vec3 depth = Y.cross(across);
        Vec3 base = foot.add(0.0, -0.055, 0.0);
        Vec3 tip = foot.add(v);
        Vec3 shoulder = base.lerp(tip, 0.53);
        Vec3 first = across.scale(width * 0.39);
        Vec3 edge = first;
        Vec3 bottom = base.add(edge);
        Vec3 mid = shoulder.add(edge.scale(0.64));
        for (int i = 0; i < 6; i++) {
            double angle = (i + 1) * Math.PI / 3.0;
            edge = i == 5 ? first : across.scale(Math.cos(angle) * width * 0.39)
                    .add(depth.scale(Math.sin(angle) * width * 0.39));
            Vec3 nextBottom = base.add(edge);
            Vec3 nextMid = shoulder.add(edge.scale(0.64));
            int color = ((int) (255 * Math.min(1.0, alpha)) << 24) | switch (i) {
                case 0, 4 -> 0xFFFFFF;
                case 2, 5 -> 0x99CAFA;
                default -> 0xCDEAFF;
            };
            vertex(out, pose, bottom, 3.3F / 16.0F, 13.8F / 16.0F, color);
            vertex(out, pose, nextBottom, 9.2F / 16.0F, 13.8F / 16.0F, color);
            vertex(out, pose, nextMid, 10.1F / 16.0F, 7.5F / 16.0F, color);
            vertex(out, pose, mid, 5.2F / 16.0F, 7.5F / 16.0F, color);
            vertex(out, pose, mid, 5.2F / 16.0F, 7.5F / 16.0F, color);
            vertex(out, pose, nextMid, 10.1F / 16.0F, 7.5F / 16.0F, color);
            vertex(out, pose, tip, 10.7F / 16.0F, 2.2F / 16.0F, color);
            vertex(out, pose, tip, 10.7F / 16.0F, 2.2F / 16.0F, color);
            bottom = nextBottom;
            mid = nextMid;
        }
    }

    private static float ease(double t) {
        double x = Math.max(0.0, Math.min(1.0, t));
        return (float) (x * x * (3.0 - 2.0 * x));
    }
}
