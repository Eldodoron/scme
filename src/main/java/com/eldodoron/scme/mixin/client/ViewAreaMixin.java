package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.renderer.ViewArea;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * Anchors Vanilla's {@link ViewArea} 3D modulo VBO grid to the Arena Center while locked
 * and ensures its grid radius is never smaller than the Arena's radius even if the user
 * sets Render Distance to 2 chunks.
 */
@Mixin(ViewArea.class)
public class ViewAreaMixin {

    @ModifyVariable(method = "setViewDistance", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private int Scme$ensureArenaViewDistance(int viewDistanceChunks) {
        ArenaZone lock = ClientArenaState.getActiveZone();
        if (lock != null) {
            return Math.max(viewDistanceChunks, lock.chunkTrackingRadius());
        }
        return viewDistanceChunks;
    }

    @ModifyVariable(method = "repositionCamera", at = @At("HEAD"), ordinal = 0, argsOnly = true)
    private double Scme$lockCameraX(double originalX) {
        ArenaZone lock = ClientArenaState.getActiveZone();
        return lock != null ? (double) lock.centerBlockX() : originalX;
    }

    @ModifyVariable(method = "repositionCamera", at = @At("HEAD"), ordinal = 1, argsOnly = true)
    private double Scme$lockCameraZ(double originalZ) {
        ArenaZone lock = ClientArenaState.getActiveZone();
        return lock != null ? (double) lock.centerBlockZ() : originalZ;
    }
}
