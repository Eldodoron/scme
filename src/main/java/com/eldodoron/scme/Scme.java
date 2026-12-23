package com.eldodoron.scme;

import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.command.ArenaLockCommand;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaVetoTracker;
import com.eldodoron.scme.core.EntityBoundArenaManager;
import com.eldodoron.scme.core.PlayerDismissedArenas;
import com.eldodoron.scme.core.ScmeAttachments;
import com.eldodoron.scme.core.WaveLoadingController;
import com.eldodoron.scme.datapack.ScmeDatapackReloadListener;
import com.eldodoron.scme.network.ModNetwork;
import com.eldodoron.scme.network.S2CSyncDatapackArenasPayload;
import com.mojang.logging.LogUtils;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.LivingEntity;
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
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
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
        ScmeAttachments.register(modEventBus);

        modEventBus.addListener(ModNetwork::registerPayloadHandlers);
        modEventBus.addListener(this::onConfigReload);

        if (FMLEnvironment.dist == Dist.CLIENT) {
            com.eldodoron.scme.client.ClientEvents.registerClientMod(modEventBus, modContainer);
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
        public static void onAddReloadListeners(AddReloadListenerEvent event) {
            ScmeDatapackReloadListener.register(event);
        }

        @SubscribeEvent
        public static void onDatapackSync(OnDatapackSyncEvent event) {
            S2CSyncDatapackArenasPayload payload = S2CSyncDatapackArenasPayload.fromCurrentServerState();
            event.getRelevantPlayers().forEach(player -> ModNetwork.sendDatapackSync(player, payload));
        }

        @SubscribeEvent
        public static void onServerTick(ServerTickEvent.Post event) {
            EntityBoundArenaManager.onServerTick(event.getServer());
        }

        @SubscribeEvent
        public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living) {
                EntityBoundArenaManager.onEntityJoinLevel(living);
            }
        }

        @SubscribeEvent
        public static void onEntityLeaveLevel(EntityLeaveLevelEvent event) {
            if (!event.getLevel().isClientSide() && event.getEntity() instanceof LivingEntity living) {
                EntityBoundArenaManager.onEntityLeaveLevel(living);
            }
        }

        @SubscribeEvent
        public static void onServerStopped(ServerStoppedEvent event) {
            ArenaLockManager.clearAll();
            WaveLoadingController.clear();
            EntityBoundArenaManager.clearAll();
            ArenaDetector.clearRuntimeArenas();
            ArenaDetector.clearRecentBossPresence();
            ArenaDetector.clearStructureBoxCache();
            ArenaVetoTracker.clearAll();
            ArenaActivationMode.resetRuntimeOverrides();
            ScmeApi.clearReloadData();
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
