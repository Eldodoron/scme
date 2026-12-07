package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Prevents the client's {@link ClientChunkCache} circular storage ring-buffer from shrinking
 * below the active {@link ArenaZone}'s radius (or below the server's baseline view distance)
 * when entering/exiting arenas or adjusting Render Distance.
 */
@Mixin(ClientChunkCache.class)
public class ClientChunkCacheMixin {

    @Unique
    private int Scme$baseViewRadius = -1;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void Scme$captureInitialViewRadius(ClientLevel level, int viewDistance, CallbackInfo ci) {
        this.Scme$baseViewRadius = viewDistance;
    }

    @ModifyVariable(method = "updateViewRadius", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int Scme$ensureArenaStorageRadius(int viewRadius) {
        boolean internalResize = ClientArenaState.isInternalChunkCacheResize();
        if (!internalResize) {
            this.Scme$baseViewRadius = viewRadius;
        }
        int baseRadius = this.Scme$baseViewRadius > 0 ? this.Scme$baseViewRadius : viewRadius;
        ArenaZone zone = ClientArenaState.getActiveZone();
        boolean unlockActive = ClientArenaState.isUnlockTransitionActive();
        int lockEntryCacheRadius = ClientArenaState.getLockEntryCacheRadius();
        if (zone != null || unlockActive || internalResize) {
            Minecraft mc = Minecraft.getInstance();
            int effectiveRd = (mc != null && mc.options != null) ? mc.options.getEffectiveRenderDistance() : 12;
            return ClientArenaState.computeClientChunkCacheRadius(
                    viewRadius,
                    baseRadius,
                    effectiveRd,
                    zone,
                    unlockActive,
                    lockEntryCacheRadius
            );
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
