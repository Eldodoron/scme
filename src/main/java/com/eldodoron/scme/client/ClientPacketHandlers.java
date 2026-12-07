package com.eldodoron.Scme.client;

import com.eldodoron.Scme.network.S2CArenaLockSyncPayload;
import com.eldodoron.Scme.network.S2CDismissedArenasSyncPayload;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Handles incoming clientbound packets for SCME on logical client.
 */
public final class ClientPacketHandlers {

    private ClientPacketHandlers() {
    }

    public static void handleArenaLockSync(S2CArenaLockSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.locked()) {
                ArenaDebugRecorder.recordBossMatchedEntity(payload.bossMatchedEntity());
                ArenaDebugRecorder.recordReleaseReason("NONE");
                ClientArenaState.setActiveZone(payload.toArenaZone());
            } else {
                ArenaDebugRecorder.recordReleaseReason(payload.releaseReason());
                ArenaDebugRecorder.recordBossMatchedEntity(payload.bossMatchedEntity());
                ClientArenaState.setActiveZone(null);
            }
        });
    }

    public static void handleDismissedArenasSync(S2CDismissedArenasSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientArenaState.setDismissedArenas(payload.entries()));
    }
}
