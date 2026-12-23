package com.eldodoron.scme.client;

import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.network.S2CArenaLockSyncPayload;
import com.eldodoron.scme.network.S2CDismissedArenasSyncPayload;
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
                ClientArenaState.setActiveZone(payload.toArenaZone(), ReleaseReason.UNKNOWN);
            } else {
                ArenaDebugRecorder.recordReleaseReason(payload.releaseReason());
                ArenaDebugRecorder.recordBossMatchedEntity(payload.bossMatchedEntity());
                ClientArenaState.setActiveZone(null, ReleaseReason.fromString(payload.releaseReason()));
            }
        });
    }

    public static void handleDismissedArenasSync(S2CDismissedArenasSyncPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientArenaState.setDismissedArenas(payload.entries()));
    }
}
