package com.traveler;

import com.mojang.logging.LogUtils;
import com.traveler.compat.TravelerCurios;
import com.traveler.compat.WaystonesCompat;
import com.traveler.entity.TravelerBedBindings;
import com.traveler.entity.TravelerBrutalSlow;
import com.traveler.entity.TravelerArmorBreak;
import com.traveler.entity.TravelerCombatEvents;
import com.traveler.entity.TravelerEntity;
import com.traveler.entity.TravelerExperience;
import com.traveler.entity.TravelerIdentityPools;
import com.traveler.entity.TravelerRevival;
import com.traveler.entity.TravelerRangedProjectiles;
import com.traveler.entity.TravelerRoster;
import com.traveler.entity.TravelerStun;
import com.traveler.entity.TravelerSoulData;
import com.traveler.entity.TravelerTeleportation;
import com.traveler.item.CommandScepterItem;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import org.slf4j.Logger;

@Mod(TravelerMod.MOD_ID)
public final class TravelerMod {
    public static final String MOD_ID = "traveler";
    public static final Logger LOGGER = LogUtils.getLogger();

    public TravelerMod(IEventBus modEventBus, ModContainer modContainer) {
        TravelerRegistries.register(modEventBus);
        TravelerCurios.register(modEventBus);
        modContainer.registerConfig(ModConfig.Type.SERVER, TravelerConfig.SPEC);
        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onConfigLoading);
        modEventBus.addListener(TravelerNetwork::registerPayloads);
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerWorksites::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerWorksites::onEntityLeave);
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerWorksites::onLevelSave);
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerWorkScheduler::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerWorkScheduler::onServerStopped);
        com.traveler.worksite.TravelerWorkTasks.registerEvents(NeoForge.EVENT_BUS);
        com.traveler.worksite.TravelerRanching.registerEvents(NeoForge.EVENT_BUS);
        com.traveler.worksite.TravelerFarming.registerAction();
        com.traveler.worksite.TravelerFishing.registerAction();
        com.traveler.worksite.TravelerTrees.registerAction();
        NeoForge.EVENT_BUS.addListener(com.traveler.worksite.TravelerTrees::onChunkUnload);
        NeoForge.EVENT_BUS.addListener(TravelerIdentityPools::addReloadListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TravelerStun::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(TravelerStun::onEntityTickPre);
        NeoForge.EVENT_BUS.addListener(TravelerStun::onEntityTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerStun::onEffectApplicable);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerStun::onEffectExpired);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerStun::onDeath);
        NeoForge.EVENT_BUS.addListener(TravelerStun::onStartTracking);
        NeoForge.EVENT_BUS.addListener(TravelerStun::onLeave);
        NeoForge.EVENT_BUS.addListener(TravelerStun::onServerStopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TravelerRangedProjectiles::onJoin);
        NeoForge.EVENT_BUS.addListener(TravelerRangedProjectiles::onTickPre);
        NeoForge.EVENT_BUS.addListener(TravelerRangedProjectiles::onTickPost);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TravelerRangedProjectiles::onImpact);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TravelerRangedProjectiles::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(TravelerRangedProjectiles::onDamage);
        NeoForge.EVENT_BUS.addListener(TravelerRangedProjectiles::onLeave);
        NeoForge.EVENT_BUS.addListener(TravelerRangedProjectiles::onServerStopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerBerserkerSkills::onEffectApplicable);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerBerserkerSkills::onChangeTarget);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerBerserkerSkills::onEntityTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerBerserkerSkills::onLeave);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerBerserkerSkills::onServerStopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, TravelerCombatEvents::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerCombatEvents::onDamageReduction);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalSlow::onEntityTick);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalSlow::onStartTracking);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalSlow::onLeave);
        NeoForge.EVENT_BUS.addListener(TravelerBrutalSlow::onServerStopped);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreak::onEntityTick);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreak::onStartTracking);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreak::onLeave);
        NeoForge.EVENT_BUS.addListener(TravelerArmorBreak::onServerStopped);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFireOil::onMobEffectAdded);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFireOil::onEntityTick);
        NeoForge.EVENT_BUS.addListener(TravelerCombatEvents::onDamage);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerExperience::beforeDamage);
        NeoForge.EVENT_BUS.addListener(TravelerExperience::onDamage);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.ContractRules::addReloadListener);
        NeoForge.EVENT_BUS.addListener(TravelerExperience::onLeave);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, TravelerExperience::onDeath);
        NeoForge.EVENT_BUS.addListener(TravelerExperience::onServerTick);
        NeoForge.EVENT_BUS.addListener(TravelerBedBindings::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerChairBindings::onServerTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerChairBindings::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(TravelerExperience::onServerStopped);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerWorkHostiles::onJoin);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, this::onEntityJoinLevel);
        NeoForge.EVENT_BUS.addListener(TravelerRoster::onLeave);
        NeoForge.EVENT_BUS.addListener(TravelerRoster::onLevelSave);
        NeoForge.EVENT_BUS.addListener(TravelerTeleportation::onPlayerLeave);
        NeoForge.EVENT_BUS.addListener(TravelerTeleportation::onChangedDimension);
        NeoForge.EVENT_BUS.addListener(TravelerTeleportation::onRespawn);
        NeoForge.EVENT_BUS.addListener(TravelerTeleportation::onServerTick);
        NeoForge.EVENT_BUS.addListener(TravelerTeleportation::onServerStopped);
        NeoForge.EVENT_BUS.addListener(WaystonesCompat::onServerStopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerMounts::onJoin);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onLeave);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onEntityTickPre);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onEntityTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onMount);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerMounts::onDeath);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerMounts::onDrops);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onExperience);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerMounts::onServerTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGH, CommandScepterItem::onRightClickEntity);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerMounts::onInteract);
        NeoForge.EVENT_BUS.addListener(TravelerRevival::registerCommands);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onEntityTickPre);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onEntityTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onStartTracking);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onLeave);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onDeath);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrost::onServerStopped);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrostSkills::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrostFocus::onEntityTick);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, com.traveler.entity.TravelerFrostFocus::onIncomingDamage);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrostFocus::onLeave);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrostFocus::onDeath);
        NeoForge.EVENT_BUS.addListener(com.traveler.entity.TravelerFrostFocus::onServerStopped);
        NeoForge.EVENT_BUS.addListener(com.traveler.world.TravelerVillageSpawns::onChunkLoad);
        NeoForge.EVENT_BUS.addListener(com.traveler.world.TravelerVillageSpawns::onServerTick);
        NeoForge.EVENT_BUS.addListener(com.traveler.world.TravelerVillageSpawns::onServerStopped);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CommandScepterItem::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, CommandScepterItem::onLeftClickBlock);
        LOGGER.info("Traveler {} loading", modContainer.getModInfo().getVersion());
    }

    private void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof TravelerEntity traveler) {
            // Tracking may send the first spawn packet before onAddedToLevel runs.
            if (!traveler.initializeIdentity()) {
                // No unused name/skin pair remains, so this companion must never enter the world.
                event.setCanceled(true);
                traveler.discard();
                return;
            }
            if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                    && !TravelerSoulData.get(level).accepts(traveler)) {
                event.setCanceled(true);
                return;
            }
            TravelerRoster.onJoin(event);
            if (!event.isCanceled()) {
                com.traveler.worksite.TravelerWorksites.onEntityJoin(event);
                TravelerCurios.restoreAttributes(traveler);
                traveler.getProgression().refreshArmorSpecialization();
            }
        }
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(WaystonesCompat::initialize);
        LOGGER.info("Traveler common setup complete");
    }

    private void onConfigLoading(ModConfigEvent.Loading event) {
        TravelerConfig.migrateLegacyWorksiteOwnerLimit(event.getConfig());
    }
}
