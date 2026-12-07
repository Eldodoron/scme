package com.eldodoron.Scme;

import com.eldodoron.Scme.command.ArenaLockCommand;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaActivationMode;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.PlayerDismissedArenas;
import com.eldodoron.Scme.core.WaveLoadingController;
import com.eldodoron.Scme.network.ModNetwork;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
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
            com.eldodoron.Scme.client.ClientEvents.registerClientMod(modEventBus, modContainer);
        }

        LOGGER.info("[SCME] Initialized Spatial Chunk Management Engine (SCME).");
    }

    private void onConfigReload(ModConfigEvent event) {
        if (event instanceof ModConfigEvent.Unloading) {
            return;
        }
        if (event.getConfig().getSpec() == ScmeConfig.COMMON_SPEC) {
            ArenaDetector.reloadConfigArenas();
            MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
            if (server != null) {
                server.execute(() -> ArenaLockCommand.refreshCommandTreeForAll(server));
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
            PlayerDismissedArenas.clearAll();
        }

        @SubscribeEvent
        public static void onPlayerLoggedIn(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedInEvent event) {
            if (event.getEntity() instanceof net.minecraft.server.level.ServerPlayer serverPlayer) {
                PlayerDismissedArenas.syncToPlayer(serverPlayer);
            }
        }

        @SubscribeEvent
        public static void onPlayerLoggedOut(net.neoforged.neoforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent event) {
            java.util.UUID uuid = event.getEntity().getUUID();
            ArenaLockManager.clearPlayerState(uuid);
            WaveLoadingController.removeTransition(uuid);
            ArenaDetector.clearPlayerBossState(uuid);
        }

        @SubscribeEvent(priority = EventPriority.LOWEST)
        public static void onLivingDeath(LivingDeathEvent event) {
            if (!event.isCanceled()) {
                ArenaDetector.onEntityDeath(event.getEntity());
            }
        }
    }
}
