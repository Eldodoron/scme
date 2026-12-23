package com.eldodoron.scme.network;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.DismissedArenaEntry;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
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

        registrar.playToClient(
                S2CDismissedArenasSyncPayload.TYPE,
                S2CDismissedArenasSyncPayload.STREAM_CODEC,
                S2CDismissedArenasSyncPayload::handle
        );

        registrar.playToServer(
                C2SDismissedArenaActionPayload.TYPE,
                C2SDismissedArenaActionPayload.STREAM_CODEC,
                C2SDismissedArenaActionPayload::handle
        );

        registrar.playToClient(
                S2CSyncDatapackArenasPayload.TYPE,
                S2CSyncDatapackArenasPayload.STREAM_CODEC,
                S2CSyncDatapackArenasPayload::handle
        );
    }

    public static boolean isScmeClient(ServerPlayer player) {
        return player != null
                && player.connection != null
                && player.connection.hasChannel(S2CArenaLockSyncPayload.TYPE);
    }

    /**
     * Determines whether the server should transmit a {@code ClientboundSetChunkCacheRadiusPacket}
     * to manage a player's client chunk-cache ring buffer during arena lock/unlock transitions.
     * <p>
     * SCME-enabled clients expand and restore {@code ClientChunkCache} directly via
     * {@link S2CArenaLockSyncPayload} and {@code ClientChunkCacheMixin} without mutating
     * {@code Options.serverRenderDistance} (avoiding dedicated-server renderer reload freezes).
     * Non-SCME (vanilla) clients still require server cache-radius packets to expand on enter
     * and restore {@code serverViewDistance} on exit/portal/death.
     */
    public static boolean shouldSendCacheRadiusPacket(boolean hasScmeChannel) {
        return !hasScmeChannel;
    }

    /**
     * Computes the {@code ClientboundSetChunkCacheRadiusPacket} radius for a non-SCME (vanilla) client:
     * {@code max(serverViewDistance, activeLock.chunkTrackingRadius())} while locked, or
     * {@code serverViewDistance} when unlocked/untracked.
     */
    public static int computeVanillaClientCacheRadius(int serverViewDistance, ArenaZone activeLock) {
        int base = Math.max(2, serverViewDistance);
        return activeLock != null ? Math.max(base, activeLock.chunkTrackingRadius()) : base;
    }

    /**
     * Returns {@code true} when {@code ClientChunkCache} is shrinking ({@code nextRadius < previousRadius})
     * and therefore MUST update its view center BEFORE resizing storage so chunks around the new center
     * are not silently discarded by {@code ClientChunkCache.updateViewRadius}.
     * When expanding ({@code nextRadius >= previousRadius}), storage should resize first so chunks around
     * the old center that overlap the new center are copied into the larger ring buffer.
     */
    public static boolean shouldRecenterBeforeCacheResize(int previousRadius, int nextRadius) {
        return nextRadius < previousRadius;
    }

    public static void sendLockSyncToClient(ServerPlayer player, ArenaZone zone) {
        sendLockSyncToClient(player, zone, ArenaDetector.getBossMatchedEntity(player));
    }

    public static void sendLockSyncToClient(ServerPlayer player, ArenaZone zone, String bossMatchedEntity) {
        if (isScmeClient(player)) {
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
        if (isScmeClient(player)) {
            PacketDistributor.sendToPlayer(player, S2CArenaLockSyncPayload.unlocked(releaseReason, bossMatchedEntity));
        }
    }

    public static void sendDismissedArenasSync(ServerPlayer player, List<DismissedArenaEntry> entries) {
        if (player != null
                && player.connection != null
                && player.connection.hasChannel(S2CDismissedArenasSyncPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, new S2CDismissedArenasSyncPayload(entries));
        }
    }

    public static void sendDatapackSync(ServerPlayer player, S2CSyncDatapackArenasPayload payload) {
        if (player != null
                && payload != null
                && player.connection != null
                && player.connection.hasChannel(S2CSyncDatapackArenasPayload.TYPE)) {
            PacketDistributor.sendToPlayer(player, payload);
        }
    }
}
