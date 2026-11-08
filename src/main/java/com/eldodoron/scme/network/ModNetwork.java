package com.eldodoron.Scme.network;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

/**
 * Registers network payloads for Spatial Chunk Management Engine (SCME).
 * Marked {@code optional()} so the mod can also run on server-only or client-only setups gracefully.
 */
public final class ModNetwork {

    private ModNetwork() {
    }

    public static void registerPayloadHandlers(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar(Scme.MODID).versioned("1.0.0").optional();

        registrar.playToClient(
                S2CArenaLockSyncPayload.TYPE,
                S2CArenaLockSyncPayload.STREAM_CODEC,
                S2CArenaLockSyncPayload::handle
        );

        registrar.playToServer(
                C2SToggleQuickLockPayload.TYPE,
                C2SToggleQuickLockPayload.STREAM_CODEC,
                C2SToggleQuickLockPayload::handle
        );
    }

    public static void sendLockSyncToClient(ServerPlayer player, ArenaZone zone) {
        sendLockSyncToClient(player, zone, ArenaDetector.getBossMatchedEntity(player));
    }

    public static void sendLockSyncToClient(ServerPlayer player, ArenaZone zone, String bossMatchedEntity) {
        if (player.connection != null && player.connection.hasChannel(S2CArenaLockSyncPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, S2CArenaLockSyncPayload.fromZone(zone, bossMatchedEntity));
        }
    }

    public static void sendUnlockSyncToClient(ServerPlayer player) {
        sendUnlockSyncToClient(player, "UNKNOWN", ArenaDetector.getBossMatchedEntity(player));
    }

    public static void sendUnlockSyncToClient(ServerPlayer player, String releaseReason) {
        sendUnlockSyncToClient(player, releaseReason, ArenaDetector.getBossMatchedEntity(player));
    }

    public static void sendUnlockSyncToClient(ServerPlayer player, String releaseReason, String bossMatchedEntity) {
        if (player.connection != null && player.connection.hasChannel(S2CArenaLockSyncPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, S2CArenaLockSyncPayload.unlocked(releaseReason, bossMatchedEntity));
        }
    }
}
