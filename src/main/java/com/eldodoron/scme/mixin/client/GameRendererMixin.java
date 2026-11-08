package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Expands the client's effective fog & far-plane depth envelope to cover the full
 * Arena diameter (2 * R) while locked, ensuring the opposite rim of the island
 * never clips or fades into distance fog when standing on one edge looking across.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {

    @Shadow
    private float renderDistance;

    @Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true)
    private void Scme$expandArenaRenderDistanceEnvelope(CallbackInfoReturnable<Float> cir) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null && (!ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get())) {
            cir.setReturnValue(zone.requiredEnvelopeDistanceBlocks(this.renderDistance));
        }
    }

    @Inject(method = "getDepthFar", at = @At("HEAD"), cancellable = true)
    private void Scme$expandArenaDepthFar(CallbackInfoReturnable<Float> cir) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null && (!ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get())) {
            cir.setReturnValue(zone.requiredEnvelopeDistanceBlocks(this.renderDistance) * 4.0F);
        }
    }
}
