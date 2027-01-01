package com.traveler;

import com.traveler.client.TravelerClientNetwork;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerRevival;
import com.traveler.entity.TravelerRoster;
import com.traveler.inventory.TravelerMenu;
import com.traveler.item.CommandScepterItem;
import com.traveler.network.CommandScepterModePayload;
import io.netty.handler.codec.DecoderException;
import java.util.List;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

public final class TravelerNetwork {
    private static final int MAX_TEXT_LENGTH = 128;

    private TravelerNetwork() {
    }

    public static void registerPayloads(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("51");
        registrar.playToClient(ServantModel.TYPE, ServantModel.CODEC, (model, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) context.enqueueWork(() -> com.traveler.client.ServantModels.receive(model));
        });
        registrar.playToServer(LegionRequest.TYPE, LegionRequest.CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof TravelerMenu menu
                    && menu.containerId == request.containerId()) menu.handleLegion(player, request);
        }));
        registrar.playToServer(RenameRequest.TYPE, RenameRequest.STREAM_CODEC, (request, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof TravelerMenu menu
                    && menu.containerId == request.containerId()) menu.handleRename(player, request);
        }));
        registrar.playToClient(LegionView.TYPE, LegionView.CODEC, (view, context) -> context.enqueueWork(() -> {
            if (context.player().containerMenu instanceof TravelerMenu menu && menu.containerId == view.containerId()
                    && menu.getSelectedTab() == 1 && menu.getTraveler() != null
                    && menu.getTraveler().getUUID().equals(view.caster())) menu.receiveLegion(view.snapshot());
        }));
        registrar.playToClient(BerserkerFeedback.TYPE, BerserkerFeedback.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveBerserkerFeedback(payload));
            }
        });
        com.traveler.worksite.TravelerWorksiteNetwork.register(registrar);
        registrar.playToClient(RangerArrowSegment.TYPE, RangerArrowSegment.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveRangerArrowSegment(payload));
            }
        });
        registrar.playToClient(RangerArrowImpact.TYPE, RangerArrowImpact.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveRangerArrowImpact(payload));
            }
        });
        registrar.playToClient(AerialMovement.TYPE, AerialMovement.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveAerialMovement(payload));
            }
        });
        registrar.playToClient(RangerRainArea.TYPE, RangerRainArea.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveRangerRainArea(payload));
            }
        });
        registrar.playToClient(RangerHunterCharge.TYPE, RangerHunterCharge.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveRangerHunterCharge(payload));
            }
        });
        registrar.playToClient(EarthshatterTakeoff.TYPE, EarthshatterTakeoff.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveEarthshatterTakeoff(payload));
            }
        });
        registrar.playToClient(EarthshatterImpact.TYPE, EarthshatterImpact.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveEarthshatterImpact(payload));
            }
        });
        registrar.playToClient(WarStompImpact.TYPE, WarStompImpact.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveWarStompImpact(payload));
            }
        });
        registrar.playToClient(StunState.TYPE, StunState.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveStunState(payload));
            }
        });
        registrar.playToClient(GrandmasterAttack.TYPE, GrandmasterAttack.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveGrandmasterAttack(payload));
            }
        });
        registrar.playToClient(BrutalImpact.TYPE, BrutalImpact.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveBrutalImpact(payload));
            }
        });
        registrar.playToClient(BrutalSlowState.TYPE, BrutalSlowState.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveBrutalSlow(payload));
            }
        });
        registrar.playToClient(ArmorBreakImpact.TYPE, ArmorBreakImpact.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveArmorBreakImpact(payload));
            }
        });
        registrar.playToClient(ArmorBreakState.TYPE, ArmorBreakState.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveArmorBreakState(payload));
            }
        });
        registrar.playToClient(FrostState.TYPE, FrostState.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveFrostState(payload));
            }
        });
        registrar.playToClient(SpeechMessage.TYPE, SpeechMessage.STREAM_CODEC, (payload, context) -> {
            if (FMLEnvironment.dist == Dist.CLIENT) {
                context.enqueueWork(() -> TravelerClientNetwork.receiveSpeech(context.player(), payload));
            }
        });
        registrar.playToServer(RequestRoster.TYPE, RequestRoster.STREAM_CODEC, TravelerNetwork::handleRosterRequest);
        registrar.playToClient(RosterUpdate.TYPE, RosterUpdate.STREAM_CODEC, TravelerNetwork::handleRosterUpdate);
        registrar.playToServer(ReviveRequest.TYPE, ReviveRequest.STREAM_CODEC, TravelerNetwork::handleReviveRequest);
        registrar.playToServer(MountReviveRequest.TYPE, MountReviveRequest.STREAM_CODEC, TravelerNetwork::handleMountReviveRequest);
        registrar.playToClient(ReviveFeedback.TYPE, ReviveFeedback.STREAM_CODEC, TravelerNetwork::handleReviveFeedback);
        registrar.playToServer(BehaviorRequest.TYPE, BehaviorRequest.STREAM_CODEC, TravelerNetwork::handleBehaviorRequest);
        registrar.playToServer(CommandScepterModePayload.TYPE, CommandScepterModePayload.STREAM_CODEC,
                TravelerNetwork::handleScepterModeRequest);
        registrar.playToServer(ScepterGroupMode.TYPE, ScepterGroupMode.STREAM_CODEC,
                TravelerNetwork::handleScepterGroupModeRequest);
        registrar.playToServer(OpenRoster.TYPE, OpenRoster.STREAM_CODEC, TravelerNetwork::handleOpenRoster);
        registrar.playToServer(MenuView.TYPE, MenuView.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof TravelerMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.changeView(player, payload.tab(), payload.open(), payload.page(), payload.cosmetics());
            }
        }));
        registrar.playToServer(CurioRender.TYPE, CurioRender.STREAM_CODEC, (payload, context) -> context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.containerMenu instanceof TravelerMenu menu
                    && menu.containerId == payload.containerId()) {
                menu.toggleCurioRender(player, payload.slot());
            }
        }));
    }

    public static void sendBerserkerFeedback(TravelerEntity caster, LivingEntity target, boolean taunt) {
        sendBerserkerFeedback(caster, target, taunt, 0.0F);
    }

    public static void sendBerserkerFeedback(TravelerEntity caster, LivingEntity target, boolean taunt, float healing) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new BerserkerFeedback(caster.getId(),
                caster.getUUID(), caster.getBerserkerSkillStart(), target.getId(), target.getUUID(),
                target.position().add(0.0, target.getBbHeight() * 0.65, 0.0), taunt, healing, false,
                caster.getBerserkerSkills().getActionHealing(), caster.level().getGameTime()));
    }

    public static void sendSpeech(ServerPlayer target, String speaker, String lineKey) {
        PacketDistributor.sendToPlayer(target, new SpeechMessage(speaker, lineKey));
    }

    public static void sendBerserkerDanceFinished(TravelerEntity caster, long castStart, float totalHealing) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new BerserkerFeedback(caster.getId(),
                caster.getUUID(), castStart, caster.getId(), caster.getUUID(),
                caster.position().add(0.0, caster.getBbHeight() * 0.67, 0.0), false, 0.0F, true,
                totalHealing, caster.level().getGameTime()));
    }

    public record BerserkerFeedback(int casterId, UUID casterUuid, long castStart, int targetId, UUID targetUuid,
            Vec3 point, boolean taunt, float healing, boolean finished, float totalHealing, long gameTime) implements CustomPacketPayload {
        public static final Type<BerserkerFeedback> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "berserker_feedback"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BerserkerFeedback> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.casterId());
                    buffer.writeUUID(payload.casterUuid());
                    buffer.writeLong(payload.castStart());
                    buffer.writeVarInt(payload.targetId());
                    buffer.writeUUID(payload.targetUuid());
                    buffer.writeDouble(payload.point().x);
                    buffer.writeDouble(payload.point().y);
                    buffer.writeDouble(payload.point().z);
                    buffer.writeBoolean(payload.taunt());
                    buffer.writeFloat(payload.healing());
                    buffer.writeBoolean(payload.finished());
                    buffer.writeFloat(payload.totalHealing());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new BerserkerFeedback(buffer.readVarInt(), buffer.readUUID(), buffer.readLong(),
                        buffer.readVarInt(), buffer.readUUID(), new Vec3(buffer.readDouble(), buffer.readDouble(),
                                buffer.readDouble()), buffer.readBoolean(), buffer.readFloat(), buffer.readBoolean(),
                        buffer.readFloat(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendRangerArrowSegment(TravelerEntity caster, int arrowId, Vec3 origin, Vec3 motion,
            int hop, int effect) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new RangerArrowSegment(arrowId, caster.level().getEntity(arrowId).getUUID(), origin, motion, hop,
                        caster.level().getGameTime(), effect));
    }

    public static void sendRangerArrowImpact(TravelerEntity caster, int arrowId, Vec3 point, Vec3 motion,
            int hop, int effect, boolean continuesFlight) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new RangerArrowImpact(arrowId, caster.level().getEntity(arrowId).getUUID(), point, motion, hop,
                        caster.level().getGameTime(), effect, continuesFlight));
    }

    public record RangerArrowSegment(int arrowId, UUID arrowUuid, Vec3 origin, Vec3 motion, int hop,
            long gameTime, int effect) implements CustomPacketPayload {
        public static final Type<RangerArrowSegment> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "ranger_arrow_segment"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RangerArrowSegment> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.arrowId());
                    buffer.writeUUID(payload.arrowUuid());
                    buffer.writeDouble(payload.origin().x);
                    buffer.writeDouble(payload.origin().y);
                    buffer.writeDouble(payload.origin().z);
                    buffer.writeDouble(payload.motion().x);
                    buffer.writeDouble(payload.motion().y);
                    buffer.writeDouble(payload.motion().z);
                    buffer.writeVarInt(payload.hop());
                    buffer.writeLong(payload.gameTime());
                    buffer.writeVarInt(payload.effect());
                }, buffer -> new RangerArrowSegment(buffer.readVarInt(), buffer.readUUID(),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readVarInt(), buffer.readLong(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RangerArrowImpact(int arrowId, UUID arrowUuid, Vec3 point, Vec3 motion, int hop,
            long gameTime, int effect, boolean continuesFlight) implements CustomPacketPayload {
        public static final Type<RangerArrowImpact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "ranger_arrow_impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RangerArrowImpact> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.arrowId());
                    buffer.writeUUID(payload.arrowUuid());
                    buffer.writeDouble(payload.point().x);
                    buffer.writeDouble(payload.point().y);
                    buffer.writeDouble(payload.point().z);
                    buffer.writeDouble(payload.motion().x);
                    buffer.writeDouble(payload.motion().y);
                    buffer.writeDouble(payload.motion().z);
                    buffer.writeVarInt(payload.hop());
                    buffer.writeLong(payload.gameTime());
                    buffer.writeVarInt(payload.effect());
                    buffer.writeBoolean(payload.continuesFlight());
                }, buffer -> new RangerArrowImpact(buffer.readVarInt(), buffer.readUUID(),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readVarInt(), buffer.readLong(), buffer.readVarInt(), buffer.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendAerialMovement(TravelerEntity caster, Vec3 origin, Vec3 destination, boolean landed) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new AerialMovement(origin, destination, landed, caster.level().getGameTime()));
    }

    public record AerialMovement(Vec3 origin, Vec3 destination, boolean landed, long gameTime)
            implements CustomPacketPayload {
        public static final Type<AerialMovement> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "aerial_movement"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AerialMovement> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeDouble(payload.origin().x);
                    buffer.writeDouble(payload.origin().y);
                    buffer.writeDouble(payload.origin().z);
                    buffer.writeDouble(payload.destination().x);
                    buffer.writeDouble(payload.destination().y);
                    buffer.writeDouble(payload.destination().z);
                    buffer.writeBoolean(payload.landed());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new AerialMovement(
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readBoolean(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendRangerRainArea(TravelerEntity caster, Vec3 center, boolean active) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new RangerRainArea(caster.getId(),
                caster.getUUID(), center, caster.level().getGameTime(), active));
    }

    public record RangerRainArea(int casterId, UUID casterUuid, Vec3 center, long gameTime, boolean active)
            implements CustomPacketPayload {
        public static final Type<RangerRainArea> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "ranger_rain_area"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RangerRainArea> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.casterId());
                    buffer.writeUUID(payload.casterUuid());
                    buffer.writeDouble(payload.center().x);
                    buffer.writeDouble(payload.center().y);
                    buffer.writeDouble(payload.center().z);
                    buffer.writeLong(payload.gameTime());
                    buffer.writeBoolean(payload.active());
                }, buffer -> new RangerRainArea(buffer.readVarInt(), buffer.readUUID(),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readLong(), buffer.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void sendRangerHunterCharge(TravelerEntity caster, boolean active) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster, new RangerHunterCharge(caster.getId(),
                caster.getUUID(), caster.level().getGameTime(), active));
    }

    public record RangerHunterCharge(int casterId, UUID casterUuid, long gameTime, boolean active)
            implements CustomPacketPayload {
        public static final Type<RangerHunterCharge> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "ranger_hunter_charge"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RangerHunterCharge> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.casterId());
                    buffer.writeUUID(payload.casterUuid());
                    buffer.writeLong(payload.gameTime());
                    buffer.writeBoolean(payload.active());
                }, buffer -> new RangerHunterCharge(buffer.readVarInt(), buffer.readUUID(), buffer.readLong(), buffer.readBoolean()));
        @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public static void sendEarthshatterTakeoff(TravelerEntity caster, Vec3 position, float yaw) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new EarthshatterTakeoff(position, yaw, caster.level().getGameTime()));
    }

    public static void sendEarthshatterImpact(TravelerEntity caster, Vec3 position, float yaw) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new EarthshatterImpact(position, yaw, caster.level().getGameTime()));
    }

    public record EarthshatterTakeoff(Vec3 position, float yaw, long gameTime) implements CustomPacketPayload {
        public static final Type<EarthshatterTakeoff> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "earthshatter_takeoff"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EarthshatterTakeoff> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeDouble(payload.position().x);
                    buffer.writeDouble(payload.position().y);
                    buffer.writeDouble(payload.position().z);
                    buffer.writeFloat(payload.yaw());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new EarthshatterTakeoff(
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readFloat(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record EarthshatterImpact(Vec3 position, float yaw, long gameTime) implements CustomPacketPayload {
        public static final Type<EarthshatterImpact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "earthshatter_impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, EarthshatterImpact> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeDouble(payload.position().x);
                    buffer.writeDouble(payload.position().y);
                    buffer.writeDouble(payload.position().z);
                    buffer.writeFloat(payload.yaw());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new EarthshatterImpact(
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readFloat(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendWarStompImpact(TravelerEntity caster, Vec3 position, float yaw) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new WarStompImpact(position, yaw, caster.level().getGameTime()));
    }

    public static void sendStunState(LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,
                new StunState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public static void sendStunState(ServerPlayer player, LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayer(player,
                new StunState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public record WarStompImpact(Vec3 position, float yaw, long gameTime) implements CustomPacketPayload {
        public static final Type<WarStompImpact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "war_stomp_impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, WarStompImpact> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeDouble(payload.position().x);
                    buffer.writeDouble(payload.position().y);
                    buffer.writeDouble(payload.position().z);
                    buffer.writeFloat(payload.yaw());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new WarStompImpact(
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readFloat(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record StunState(int entityId, UUID entityUuid, int remainingTicks) implements CustomPacketPayload {
        public static final Type<StunState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "stun_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, StunState> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entityId());
                    buffer.writeUUID(payload.entityUuid());
                    buffer.writeVarInt(payload.remainingTicks());
                }, buffer -> new StunState(buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendBrutalImpact(TravelerEntity caster, Vec3 center, float yaw, boolean mirrored) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new BrutalImpact(caster.getId(), center, yaw, mirrored, caster.level().getGameTime()));
    }

    public static void sendBrutalSlow(LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,
                new BrutalSlowState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public static void sendBrutalSlow(ServerPlayer player, LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayer(player, new BrutalSlowState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public static void sendGrandmasterAttack(TravelerEntity caster, boolean cooldownReduced) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new GrandmasterAttack(caster.getId(), caster.getUUID(), cooldownReduced, caster.level().getGameTime()));
    }

    public record GrandmasterAttack(int casterId, UUID casterUuid, boolean cooldownReduced, long gameTime)
            implements CustomPacketPayload {
        public static final Type<GrandmasterAttack> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "grandmaster_attack"));
        public static final StreamCodec<RegistryFriendlyByteBuf, GrandmasterAttack> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.casterId());
                    buffer.writeUUID(payload.casterUuid());
                    buffer.writeBoolean(payload.cooldownReduced());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new GrandmasterAttack(buffer.readVarInt(), buffer.readUUID(), buffer.readBoolean(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendArmorBreakImpact(TravelerEntity caster, Vec3 position) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(caster,
                new ArmorBreakImpact(position, caster.level().getGameTime()));
    }

    public static void sendArmorBreakState(LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,
                new ArmorBreakState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public static void sendArmorBreakState(ServerPlayer player, LivingEntity entity, int remainingTicks) {
        PacketDistributor.sendToPlayer(player,
                new ArmorBreakState(entity.getId(), entity.getUUID(), remainingTicks));
    }

    public record BrutalImpact(int casterId, Vec3 center, float yaw, boolean mirrored, long gameTime) implements CustomPacketPayload {
        public static final Type<BrutalImpact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "brutal_impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BrutalImpact> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.casterId());
                    buffer.writeDouble(payload.center().x);
                    buffer.writeDouble(payload.center().y);
                    buffer.writeDouble(payload.center().z);
                    buffer.writeFloat(payload.yaw());
                    buffer.writeBoolean(payload.mirrored());
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new BrutalImpact(buffer.readVarInt(),
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()),
                        buffer.readFloat(), buffer.readBoolean(), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record BrutalSlowState(int entityId, UUID entityUuid, int remainingTicks) implements CustomPacketPayload {
        public static final Type<BrutalSlowState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "brutal_slow_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BrutalSlowState> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entityId());
                    buffer.writeUUID(payload.entityUuid());
                    buffer.writeVarInt(payload.remainingTicks());
                }, buffer -> new BrutalSlowState(buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ArmorBreakImpact(Vec3 position, long gameTime) implements CustomPacketPayload {
        public static final Type<ArmorBreakImpact> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "armor_break_impact"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ArmorBreakImpact> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeDouble(payload.position().x);
                    buffer.writeDouble(payload.position().y);
                    buffer.writeDouble(payload.position().z);
                    buffer.writeLong(payload.gameTime());
                }, buffer -> new ArmorBreakImpact(
                        new Vec3(buffer.readDouble(), buffer.readDouble(), buffer.readDouble()), buffer.readLong()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ArmorBreakState(int entityId, UUID entityUuid, int remainingTicks) implements CustomPacketPayload {
        public static final Type<ArmorBreakState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "armor_break_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ArmorBreakState> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entityId());
                    buffer.writeUUID(payload.entityUuid());
                    buffer.writeVarInt(payload.remainingTicks());
                }, buffer -> new ArmorBreakState(buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void sendFrostState(LivingEntity entity, UUID casterUuid, int layers, int frozenTicks,
            int chillTicks, int echoTicks) {
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(entity,
                new FrostState(entity.getId(), entity.getUUID(), casterUuid, layers, frozenTicks, chillTicks,
                        echoTicks));
    }

    public static void sendFrostState(ServerPlayer player, LivingEntity entity, UUID casterUuid, int layers,
            int frozenTicks, int chillTicks, int echoTicks) {
        PacketDistributor.sendToPlayer(player,
                new FrostState(entity.getId(), entity.getUUID(), casterUuid, layers, frozenTicks, chillTicks,
                        echoTicks));
    }

    public record FrostState(int entityId, UUID entityUuid, UUID casterUuid, int layers, int frozenTicks,
            int chillTicks, int echoTicks) implements CustomPacketPayload {
        public static final Type<FrostState> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "frost_state"));
        public static final StreamCodec<RegistryFriendlyByteBuf, FrostState> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.entityId());
                    buffer.writeUUID(payload.entityUuid());
                    buffer.writeUUID(payload.casterUuid());
                    buffer.writeVarInt(payload.layers());
                    buffer.writeVarInt(payload.frozenTicks());
                    buffer.writeVarInt(payload.chillTicks());
                    buffer.writeVarInt(payload.echoTicks());
                }, buffer -> new FrostState(buffer.readVarInt(), buffer.readUUID(), buffer.readUUID(),
                        buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void requestMenuView(int containerId, int tab, boolean open, int page, boolean cosmetics) {
        PacketDistributor.sendToServer(new MenuView(containerId, tab, open, page, cosmetics));
    }

    public static void requestCurioRender(int containerId, int slot) {
        PacketDistributor.sendToServer(new CurioRender(containerId, slot));
    }

    public static void requestOpenRoster() {
        PacketDistributor.sendToServer(new OpenRoster());
    }

    private static void handleOpenRoster(OpenRoster payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player && player.isAlive() && !player.isSpectator()
                    && !(player.containerMenu instanceof TravelerMenu)) {
                TravelerMenu.openRoster(player);
            }
        });
    }

    public static void requestScepterMode(int direction) {
        PacketDistributor.sendToServer(new CommandScepterModePayload(direction));
    }

    public static void requestScepterGroupMode() {
        PacketDistributor.sendToServer(new ScepterGroupMode());
    }

    public static void requestRoster(int containerId, int requestId) {
        PacketDistributor.sendToServer(new RequestRoster(containerId, requestId));
    }

    public static void requestRevive(int containerId, int requestId, UUID characterId) {
        PacketDistributor.sendToServer(new ReviveRequest(containerId, requestId, characterId));
    }

    public static void requestMountRevive(int containerId, int requestId, @Nullable UUID characterId) {
        PacketDistributor.sendToServer(new MountReviveRequest(containerId, requestId, characterId));
    }

    public static void requestBehavior(int containerId, int requestId, UUID characterId, int command) {
        PacketDistributor.sendToServer(new BehaviorRequest(containerId, requestId, characterId, command));
    }

    private static void handleScepterModeRequest(CommandScepterModePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                CommandScepterItem.cycleMode(player, payload.direction());
            }
        });
    }

    private static void handleScepterGroupModeRequest(ScepterGroupMode payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer player) {
                CommandScepterItem.toggleNearbyModes(player);
            }
        });
    }

    private static void handleRosterRequest(RequestRoster payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof TravelerMenu menu)
                    || menu.containerId != payload.containerId() || !menu.canAccessRoster(player)) {
                return;
            }
            menu.beginRosterRequest(payload.requestId());
            menu.syncRoster(player);
        });
    }

    private static void handleReviveRequest(ReviveRequest payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof TravelerMenu menu)
                    || menu.containerId != payload.containerId() || !menu.canAccessRoster(player)
                    || !menu.isRosterRequest(payload.requestId())) {
                return;
            }
            boolean success = TravelerRevival.reviveFromGui(player, payload.characterId());
            PacketDistributor.sendToPlayer(player, new ReviveFeedback(menu.containerId, payload.requestId(), success));
            menu.syncRoster(player);
        });
    }

    private static void handleMountReviveRequest(MountReviveRequest payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof TravelerMenu menu)
                    || menu.containerId != payload.containerId() || !menu.canAccessRoster(player)) {
                return;
            }
            TravelerEntity traveler = menu.getTraveler();
            boolean role = menu.getSelectedTab() == 0 && payload.characterId() == null
                    && traveler != null && traveler.canManage(player);
            boolean roster = menu.getSelectedTab() == 2 && payload.characterId() != null
                    && menu.isRosterRequest(payload.requestId()) && TravelerRoster.entry(player, payload.characterId()) != null;
            if (!role && !roster) {
                return;
            }
            UUID character = role ? traveler.getCharacterId().orElse(null) : payload.characterId();
            if (character != null) {
                com.traveler.entity.TravelerMounts.reviveFromGui(player, character);
            }
            menu.syncRoster(player);
        });
    }

    private static void handleBehaviorRequest(BehaviorRequest payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer player)
                    || !(player.containerMenu instanceof TravelerMenu menu)
                    || menu.containerId != payload.containerId() || !menu.canAccessRoster(player)
                    || !menu.isRosterRequest(payload.requestId())) {
                return;
            }
            menu.applyRosterBehavior(player, payload.characterId(), payload.command());
            menu.syncRoster(player);
        });
    }

    public static void sendRoster(ServerPlayer player, int containerId, int requestId, List<TravelerRoster.Entry> entries) {
        PacketDistributor.sendToPlayer(player, RosterUpdate.start(containerId, requestId, entries.size()));
        for (int index = 0; index < entries.size(); index++) {
            PacketDistributor.sendToPlayer(player,
                    RosterUpdate.entry(containerId, requestId, index, entries.size(), entries.get(index)));
        }
    }

    private static void handleRosterUpdate(RosterUpdate payload, IPayloadContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            context.enqueueWork(() -> TravelerClientNetwork.receiveRoster(context.player(), payload));
        }
    }

    private static void handleReviveFeedback(ReviveFeedback payload, IPayloadContext context) {
        if (FMLEnvironment.dist == Dist.CLIENT) {
            context.enqueueWork(() -> TravelerClientNetwork.receiveReviveFeedback(context.player(), payload));
        }
    }

    private static String bounded(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private static void writeEntry(RegistryFriendlyByteBuf buffer, TravelerRoster.Entry entry) {
        buffer.writeUUID(entry.characterId());
        buffer.writeVarInt(entry.entityId());
        buffer.writeUtf(bounded(entry.name().getString(), MAX_TEXT_LENGTH), MAX_TEXT_LENGTH);
        buffer.writeUtf(bounded(entry.gender(), 32), 32);
        buffer.writeResourceLocation(entry.skinTexture());
        buffer.writeUtf(bounded(entry.arms(), 32), 32);
        buffer.writeUtf(bounded(entry.profession(), 32), 32);
        buffer.writeVarInt(entry.level());
        buffer.writeFloat(entry.health());
        buffer.writeFloat(entry.maxHealth());
        buffer.writeUtf(bounded(entry.mode(), 32), 32);
        buffer.writeResourceLocation(entry.dimension());
        buffer.writeBlockPos(entry.pos());
        buffer.writeBoolean(entry.bed() != null);
        if (entry.bed() != null) {
            buffer.writeResourceLocation(entry.bed().dimension().location());
            buffer.writeBlockPos(entry.bed().pos());
        }
        buffer.writeBoolean(entry.chair() != null);
        if (entry.chair() != null) {
            buffer.writeResourceLocation(entry.chair().dimension().location());
            buffer.writeBlockPos(entry.chair().pos());
        }
        buffer.writeBoolean(entry.mount() != null);
        if (entry.mount() != null) {
            net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC.encode(buffer, entry.mount());
        }
        buffer.writeBoolean(entry.mountDead());
        buffer.writeBoolean(entry.pickup());
        buffer.writeBoolean(entry.protect());
        buffer.writeBoolean(entry.seek());
        buffer.writeVarInt(entry.patrolRadius());
        buffer.writeVarInt(entry.followDistance());
        buffer.writeVarInt(entry.followStartDistance());
        buffer.writeBoolean(entry.anchor() != null);
        if (entry.anchor() != null) {
            buffer.writeResourceLocation(entry.anchor().dimension().location());
            buffer.writeBlockPos(entry.anchor().pos());
        }
        buffer.writeVarInt(entry.status().ordinal());
    }

    private static TravelerRoster.Entry readEntry(RegistryFriendlyByteBuf buffer) {
        UUID characterId = buffer.readUUID();
        int entityId = buffer.readVarInt();
        Component name = Component.literal(buffer.readUtf(MAX_TEXT_LENGTH));
        String gender = buffer.readUtf(32);
        ResourceLocation skinTexture = buffer.readResourceLocation();
        String arms = buffer.readUtf(32);
        String profession = buffer.readUtf(32);
        int level = buffer.readVarInt();
        float health = buffer.readFloat();
        float maxHealth = buffer.readFloat();
        String mode = buffer.readUtf(32);
        ResourceLocation dimension = buffer.readResourceLocation();
        BlockPos pos = buffer.readBlockPos();
        GlobalPos bed = null;
        if (buffer.readBoolean()) {
            ResourceKey<net.minecraft.world.level.Level> bedDimension = ResourceKey.create(
                    Registries.DIMENSION, buffer.readResourceLocation());
            bed = GlobalPos.of(bedDimension, buffer.readBlockPos());
        }
        GlobalPos chair = buffer.readBoolean() ? GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation()), buffer.readBlockPos()) : null;
        Component mount = buffer.readBoolean() ? net.minecraft.network.chat.ComponentSerialization.STREAM_CODEC.decode(buffer) : null;
        boolean mountDead = buffer.readBoolean();
        boolean pickup = buffer.readBoolean();
        boolean protect = buffer.readBoolean();
        boolean seek = buffer.readBoolean();
        int patrolRadius = buffer.readVarInt();
        int followDistance = buffer.readVarInt();
        int followStartDistance = buffer.readVarInt();
        GlobalPos anchor = buffer.readBoolean() ? GlobalPos.of(
                ResourceKey.create(Registries.DIMENSION, buffer.readResourceLocation()), buffer.readBlockPos()) : null;
        int statusId = buffer.readVarInt();
        TravelerRoster.Status[] statuses = TravelerRoster.Status.values();
        if (statusId < 0 || statusId >= statuses.length) {
            throw new DecoderException("Invalid traveler roster status");
        }
        return new TravelerRoster.Entry(characterId, entityId, name, gender, skinTexture, arms, profession, level,
                health, maxHealth, mode, dimension, pos, bed, chair, mount, mountDead, pickup, protect, seek,
                patrolRadius, followDistance, followStartDistance, anchor, statuses[statusId]);
    }

    public record ServantModel(int entityId, UUID uuid, ResourceLocation source) implements CustomPacketPayload {
        public static final Type<ServantModel> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "servant_model"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ServantModel> CODEC = StreamCodec.of((buf, model) -> {
            buf.writeVarInt(model.entityId());
            buf.writeUUID(model.uuid());
            buf.writeResourceLocation(model.source());
        }, buf -> new ServantModel(buf.readVarInt(), buf.readUUID(), buf.readResourceLocation()));
        @Override public Type<ServantModel> type() { return TYPE; }
    }

    public record LegionRequest(int containerId, UUID caster, int action, UUID id, int slot, String name)
            implements CustomPacketPayload {
        public static final Type<LegionRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "legion_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LegionRequest> CODEC = StreamCodec.of((buf, request) -> {
            buf.writeVarInt(request.containerId());
            buf.writeUUID(request.caster());
            buf.writeByte(request.action());
            buf.writeUUID(request.id());
            buf.writeByte(request.slot());
            buf.writeUtf(request.name(), 20);
        }, buf -> new LegionRequest(buf.readVarInt(), buf.readUUID(), buf.readByte(), buf.readUUID(), buf.readByte(), buf.readUtf(20)));
        @Override public Type<LegionRequest> type() { return TYPE; }
    }

    public record RenameRequest(int containerId, UUID travelerUuid, String name) implements CustomPacketPayload {
        public static final Type<RenameRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "rename_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RenameRequest> STREAM_CODEC = StreamCodec.of((buf, request) -> {
            buf.writeVarInt(request.containerId());
            buf.writeUUID(request.travelerUuid());
            buf.writeUtf(request.name(), 32);
        }, buf -> new RenameRequest(buf.readVarInt(), buf.readUUID(), buf.readUtf(32)));
        @Override public Type<RenameRequest> type() { return TYPE; }
    }

    public record LegionView(int containerId, UUID caster, net.minecraft.nbt.CompoundTag snapshot) implements CustomPacketPayload {
        public static final Type<LegionView> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "legion_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, LegionView> CODEC = StreamCodec.of((buf, view) -> {
            buf.writeVarInt(view.containerId());
            buf.writeUUID(view.caster());
            buf.writeNbt(view.snapshot());
        }, buf -> new LegionView(buf.readVarInt(), buf.readUUID(), buf.readNbt()));
        @Override public Type<LegionView> type() { return TYPE; }
    }

    public record MenuView(int containerId, int tab, boolean open, int page, boolean cosmetics) implements CustomPacketPayload {
        public static final Type<MenuView> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "menu_view"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MenuView> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.tab());
                    buffer.writeBoolean(payload.open());
                    buffer.writeVarInt(payload.page());
                    buffer.writeBoolean(payload.cosmetics());
                }, buffer -> new MenuView(buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean(),
                        buffer.readVarInt(), buffer.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record CurioRender(int containerId, int slot) implements CustomPacketPayload {
        public static final Type<CurioRender> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "curio_render"));
        public static final StreamCodec<RegistryFriendlyByteBuf, CurioRender> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.slot());
                }, buffer -> new CurioRender(buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ScepterGroupMode() implements CustomPacketPayload {
        public static final Type<ScepterGroupMode> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "scepter_group_mode"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ScepterGroupMode> STREAM_CODEC = StreamCodec.unit(new ScepterGroupMode());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record OpenRoster() implements CustomPacketPayload {
        public static final Type<OpenRoster> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "open_roster"));
        public static final StreamCodec<RegistryFriendlyByteBuf, OpenRoster> STREAM_CODEC = StreamCodec.unit(new OpenRoster());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RequestRoster(int containerId, int requestId) implements CustomPacketPayload {
        public static final Type<RequestRoster> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "request_roster"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RequestRoster> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                }, buffer -> new RequestRoster(buffer.readVarInt(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RosterUpdate(int containerId, int requestId, int index, int total,
            @Nullable TravelerRoster.Entry entry) implements CustomPacketPayload {
        public static final Type<RosterUpdate> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "roster_entry"));
        public static final StreamCodec<RegistryFriendlyByteBuf, RosterUpdate> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                    buffer.writeVarInt(payload.index());
                    buffer.writeVarInt(payload.total());
                    if (payload.entry() != null) {
                        writeEntry(buffer, payload.entry());
                    }
                }, buffer -> {
                    int containerId = buffer.readVarInt();
                    int requestId = buffer.readVarInt();
                    int index = buffer.readVarInt();
                    int total = buffer.readVarInt();
                    TravelerRoster.Entry entry = index < 0 ? null : readEntry(buffer);
                    return new RosterUpdate(containerId, requestId, index, total, entry);
                });

        public static RosterUpdate start(int containerId, int requestId, int total) {
            return new RosterUpdate(containerId, requestId, -1, total, null);
        }

        public static RosterUpdate entry(int containerId, int requestId, int index, int total, TravelerRoster.Entry entry) {
            return new RosterUpdate(containerId, requestId, index, total, entry);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record MountReviveRequest(int containerId, int requestId, @Nullable UUID characterId) implements CustomPacketPayload {
        public static final Type<MountReviveRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "revive_mount"));
        public static final StreamCodec<RegistryFriendlyByteBuf, MountReviveRequest> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                    buffer.writeBoolean(payload.characterId() != null);
                    if (payload.characterId() != null) {
                        buffer.writeUUID(payload.characterId());
                    }
                }, buffer -> new MountReviveRequest(buffer.readVarInt(), buffer.readVarInt(),
                        buffer.readBoolean() ? buffer.readUUID() : null));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ReviveRequest(int containerId, int requestId, UUID characterId) implements CustomPacketPayload {
        public static final Type<ReviveRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "revive_companion"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ReviveRequest> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                    buffer.writeUUID(payload.characterId());
                }, buffer -> new ReviveRequest(buffer.readVarInt(), buffer.readVarInt(), buffer.readUUID()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ReviveFeedback(int containerId, int requestId, boolean success) implements CustomPacketPayload {
        public static final Type<ReviveFeedback> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "revive_feedback"));
        public static final StreamCodec<RegistryFriendlyByteBuf, ReviveFeedback> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                    buffer.writeBoolean(payload.success());
                }, buffer -> new ReviveFeedback(buffer.readVarInt(), buffer.readVarInt(), buffer.readBoolean()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record SpeechMessage(String speaker, String lineKey) implements CustomPacketPayload {
        public static final Type<SpeechMessage> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "speech"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SpeechMessage> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeUtf(payload.speaker(), 64);
                    buffer.writeUtf(payload.lineKey(), 96);
                }, buffer -> new SpeechMessage(buffer.readUtf(64), buffer.readUtf(96)));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record BehaviorRequest(int containerId, int requestId, UUID characterId, int command) implements CustomPacketPayload {
        public static final Type<BehaviorRequest> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("traveler", "roster_behavior"));
        public static final StreamCodec<RegistryFriendlyByteBuf, BehaviorRequest> STREAM_CODEC = StreamCodec.of(
                (buffer, payload) -> {
                    buffer.writeVarInt(payload.containerId());
                    buffer.writeVarInt(payload.requestId());
                    buffer.writeUUID(payload.characterId());
                    buffer.writeVarInt(payload.command());
                }, buffer -> new BehaviorRequest(buffer.readVarInt(), buffer.readVarInt(), buffer.readUUID(), buffer.readVarInt()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
