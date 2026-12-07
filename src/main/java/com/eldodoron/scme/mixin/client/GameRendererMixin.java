package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Expands the client's effective fog & far-plane depth envelope to cover the full
 * Arena diameter (2 * R) while locked, and smoothly interpolates back to the player's
 * normal render distance across unlock transition ticks to eliminate far-plane clipping
 * snaps on arena exit.
 */
@Mixin(GameRenderer.class)
public class GameRendererMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Shadow
    private float renderDistance;

    @Unique
    private float Scme$computeEffectiveEnvelopeDistance() {
        if (ScmeConfig.COMMON_SPEC.isLoaded() && !ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get()) {
            return -1.0F;
        }
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null) {
            float targetDist = zone.requiredEnvelopeDistanceBlocks(this.renderDistance);
            if (ClientArenaState.isLockTransitionActive()) {
                float partialTick = (this.minecraft != null && this.minecraft.getTimer() != null)
                        ? this.minecraft.getTimer().getGameTimeDeltaPartialTick(true)
                        : 0.0F;
                float progress = ClientArenaState.getLockTransitionProgress(partialTick);
                return Mth.lerp(progress, this.renderDistance, targetDist);
            }
            return targetDist;
        }
        if (ClientArenaState.isUnlockTransitionActive()) {
            ArenaZone prev = ClientArenaState.getLastUnlockedZone();
            if (prev != null) {
                float startDist = prev.requiredEnvelopeDistanceBlocks(this.renderDistance);
                float partialTick = (this.minecraft != null && this.minecraft.getTimer() != null)
                        ? this.minecraft.getTimer().getGameTimeDeltaPartialTick(true)
                        : 0.0F;
                float progress = ClientArenaState.getUnlockTransitionProgress(partialTick);
                return Mth.lerp(progress, startDist, this.renderDistance);
            }
        }
        return -1.0F;
    }

    @Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true)
    private void Scme$expandArenaRenderDistanceEnvelope(CallbackInfoReturnable<Float> cir) {
        float envelope = Scme$computeEffectiveEnvelopeDistance();
        if (envelope > 0.0F) {
            cir.setReturnValue(envelope);
        }
    }

    @Inject(method = "getDepthFar", at = @At("HEAD"), cancellable = true)
    private void Scme$expandArenaDepthFar(CallbackInfoReturnable<Float> cir) {
        float envelope = Scme$computeEffectiveEnvelopeDistance();
        if (envelope > 0.0F) {
            cir.setReturnValue(envelope * 4.0F);
        }
    }
}
