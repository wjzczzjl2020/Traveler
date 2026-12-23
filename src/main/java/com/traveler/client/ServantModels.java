package com.traveler.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.logging.LogUtils;
import com.traveler.TravelerMod;
import com.traveler.TravelerNetwork.ServantModel;
import com.traveler.entity.TravelerServants;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderLivingEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

@EventBusSubscriber(modid = TravelerMod.MOD_ID, value = Dist.CLIENT)
public final class ServantModels {
    private static final Map<Mob, Mob> MODELS = new WeakHashMap<>();

    private static final Map<java.util.UUID, ServantModel> PENDING = new java.util.HashMap<>();

    private ServantModels() {}

    @SubscribeEvent
    public static void joined(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent event) {
        if (event.getLevel().isClientSide() && event.getEntity() instanceof Mob mob) {
            ServantModel packet = PENDING.remove(mob.getUUID());
            if (packet != null && packet.entityId() == mob.getId()) bind(mob, packet);
        }
    }

    @SubscribeEvent
    public static void unload(net.neoforged.neoforge.event.level.LevelEvent.Unload event) {
        if (event.getLevel().isClientSide()) {
            PENDING.clear();
            MODELS.clear();
        }
    }

    public static void receive(ServantModel packet) {
        var level = Minecraft.getInstance().level;
        if (level == null) return;
        if (level.getEntity(packet.entityId()) instanceof Mob servant && servant.getUUID().equals(packet.uuid())) {
            bind(servant, packet);
        } else {
            PENDING.put(packet.uuid(), packet);
        }
    }

    private static void bind(Mob servant, ServantModel packet) {
        var level = servant.level();
        var type = BuiltInRegistries.ENTITY_TYPE.getOptional(packet.source()).orElse(null);
        if (type == null) return;
        TravelerServants.bindModel(servant, packet.source());
        try {
            // Never add the visual instance to the level or run its AI and lifecycle callbacks.
            if (!(type.create(level) instanceof Mob model)) return;
            for (EquipmentSlot slot : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
                if (!model.getItemBySlot(slot).isEmpty()) model.setItemSlot(slot, ItemStack.EMPTY);
            }
            update(servant, model);
            MODELS.put(servant, model);
        } catch (RuntimeException | LinkageError error) {
            LogUtils.getLogger().warn("Cannot create servant appearance for {}", packet.source(), error);
        }
    }

    @SubscribeEvent
    public static void leave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) MODELS.remove(event.getEntity());
    }

    @SubscribeEvent
    public static void tick(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob servant) || !servant.level().isClientSide) return;
        Mob model = MODELS.get(servant);
        if (model == null) return;
        try {
            update(servant, model);
        } catch (RuntimeException | LinkageError error) {
            MODELS.remove(servant);
            LogUtils.getLogger().warn("Cannot animate servant {}", model.getType(), error);
        }
    }

    private static void update(Mob servant, Mob model) {
        model.tickCount = servant.tickCount;
        model.setPos(servant.getX(), servant.getY(), servant.getZ());
        model.xo = servant.xo;
        model.yo = servant.yo;
        model.zo = servant.zo;
        model.xOld = servant.xOld;
        model.yOld = servant.yOld;
        model.zOld = servant.zOld;
        model.setDeltaMovement(servant.getDeltaMovement());
        model.setOnGround(servant.onGround());
        model.setPose(servant.getPose());
        model.setYRot(servant.getYRot());
        model.setXRot(servant.getXRot());
        model.yRotO = servant.yRotO;
        model.xRotO = servant.xRotO;
        model.yBodyRot = servant.yBodyRot;
        model.yBodyRotO = servant.yBodyRotO;
        model.yHeadRot = servant.yHeadRot;
        model.yHeadRotO = servant.yHeadRotO;
        model.walkAnimation.update(servant.walkAnimation.speed(), 1.0F);
        model.setAggressive(servant.isAggressive());
        model.setSprinting(servant.isSprinting());
        model.swinging = servant.swinging;
        model.swingTime = servant.swingTime;
        model.swingingArm = servant.swingingArm;
        model.attackAnim = servant.attackAnim;
        model.oAttackAnim = servant.oAttackAnim;
        model.hurtTime = servant.hurtTime;
        model.deathTime = servant.deathTime;
        model.setHealth(model.getMaxHealth() * servant.getHealth() / servant.getMaxHealth());
        model.setInvisible(servant.isInvisible());
        model.setCustomName(servant.getCustomName());
        model.setCustomNameVisible(servant.isCustomNameVisible());
    }

    @SubscribeEvent
    public static void render(RenderLivingEvent.Pre<?, ?> event) {
        if (!(event.getEntity() instanceof Mob servant)) return;
        Mob model = MODELS.get(servant);
        if (model == null) return;
        try {
            var renderer = Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(model);
            if (renderer == null) return;
            PoseStack stack = new PoseStack();
            stack.last().pose().set(event.getPoseStack().last().pose());
            stack.last().normal().set(event.getPoseStack().last().normal());
            float partial = event.getPartialTick();
            renderer.render(model, Mth.rotLerp(partial, servant.yRotO, servant.getYRot()), partial,
                    stack, event.getMultiBufferSource(), event.getPackedLight());
            event.setCanceled(true);
        } catch (RuntimeException | LinkageError error) {
            MODELS.remove(servant);
            LogUtils.getLogger().warn("Cannot render servant {}", model.getType(), error);
        }
    }
}
