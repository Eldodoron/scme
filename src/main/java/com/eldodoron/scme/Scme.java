package com.eldodoron.Scme;

import com.eldodoron.Scme.client.ClientEvents;
import com.eldodoron.Scme.command.ArenaLockCommand;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaActivationMode;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.WaveLoadingController;
import com.eldodoron.Scme.network.ModNetwork;
import com.mojang.logging.LogUtils;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import org.slf4j.Logger;

/**
 * Main entrypoint for Spatial Chunk Management Engine (SCME) on NeoForge 1.21.1.
 *
 * @author eldodoron
 */
@Mod(Scme.MODID)
public class Scme {
    public static final String MODID = "scme";
    public static final Logger LOGGER = LogUtils.getLogger();

    public Scme(IEventBus modEventBus, ModContainer modContainer) {
        modContainer.registerConfig(ModConfig.Type.COMMON, ScmeConfig.COMMON_SPEC);

        modEventBus.addListener(ModNetwork::registerPayloadHandlers);
        modEventBus.addListener(this::onConfigReload);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            ClientEvents.registerConfigScreen(modContainer);
            modEventBus.addListener(ClientEvents::registerKeyMappings);
            modEventBus.addListener(ClientEvents::registerGuiLayers);
            modEventBus.addListener(com.eldodoron.Scme.client.border.ArenaBorderRenderTypes::onRegisterShaders);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onDebugText);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onClientLogout);
            NeoForge.EVENT_BUS.addListener(ClientEvents::onChunkLoad);
            NeoForge.EVENT_BUS.addListener(com.eldodoron.Scme.client.ArenaOutlineRenderer::onRenderLevelStage);
            NeoForge.EVENT_BUS.addListener(com.eldodoron.Scme.client.border.ArenaBorderRenderer::onRenderLevelStage);
        }

        LOGGER.info("[SCME] Initialized Spatial Chunk Management Engine (SCME).");
    }

    private void onConfigReload(ModConfigEvent event) {
        if (event.getConfig().getSpec() == ScmeConfig.COMMON_SPEC) {
            ArenaDetector.reloadConfigArenas();
            net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                ArenaLockCommand.refreshCommandTreeForAll(server);
            }
        }
    }

    @EventBusSubscriber(modid = MODID)
    public static class CommonEvents {

        @SubscribeEvent
        public static void onRegisterCommands(RegisterCommandsEvent event) {
            ArenaLockCommand.register(event.getDispatcher());
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            ArenaLockManager.clearAll();
            WaveLoadingController.clear();
            ArenaDetector.clearRecentBossPresence();
            ArenaDetector.clearStructureBoxCache();
            ArenaActivationMode.resetRuntimeOverrides();
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
            java.util.UUID uuid = event.getEntity().getUUID();
            ArenaLockManager.clearPlayerState(uuid);
            WaveLoadingController.removeTransition(uuid);
            ArenaDetector.clearPlayerBossState(uuid);
        }

        @SubscribeEvent
        public static void onLivingDeath(LivingDeathEvent event) {
            ArenaDetector.onEntityDeath(event.getEntity());
        }
    }
}
