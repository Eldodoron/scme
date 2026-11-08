package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.multiplayer.ClientChunkCache;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Prevents the client's {@link ClientChunkCache} circular storage ring-buffer from shrinking
 * below the active {@link ArenaZone}'s radius when the user lowers their Render Distance
 * slider (e.g. down to 2 chunks) while inside an Arena.
 */
@Mixin(ClientChunkCache.class)
public class ClientChunkCacheMixin {

    @ModifyVariable(method = "updateViewRadius", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int Scme$ensureArenaStorageRadius(int viewRadius) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null) {
            return Math.max(viewRadius, zone.chunkTrackingRadius());
        }
        return viewRadius;
    }

    @ModifyVariable(method = "updateViewCenter", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int Scme$lockViewCenterX(int x) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        return zone != null ? zone.centerChunkX() : x;
    }

    @ModifyVariable(method = "updateViewCenter", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private int Scme$lockViewCenterZ(int z) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        return zone != null ? zone.centerChunkZ() : z;
    }
}
