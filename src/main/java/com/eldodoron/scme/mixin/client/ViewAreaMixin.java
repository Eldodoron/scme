package com.eldodoron.scme.mixin.client;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.core.ArenaZone;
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
            net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
            double camDistChunks = 0.0;
            if (mc != null && mc.player != null) {
                double dx = mc.player.getX() - lock.centerBlockX();
                double dz = mc.player.getZ() - lock.centerBlockZ();
                camDistChunks = Math.hypot(dx, dz) / 16.0;
            }
            int requiredRadius = lock.chunkTrackingRadius() + (int) Math.ceil(camDistChunks);
            return Math.max(viewDistanceChunks, requiredRadius);
        }
        return viewDistanceChunks;
    }
}
