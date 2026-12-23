package com.eldodoron.scme.mixin.client.sodium;

import com.eldodoron.scme.client.ArenaDebugRecorder;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.core.ArenaZone;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium 0.6+ / 0.8+ Compatibility Mixin for {@link RenderSectionManager}.
 * <p>
 * 1. Expands Sodium's {@code getRenderDistance()} and {@code getSearchDistance()} while inside
 *    an active Arena so that even if the user sets Render Distance to 2 chunks (or 32 chunks),
 *    the entire island is rendered edge-to-edge.
 * 2. Ensures {@code isSectionVisible(int, int, int)} returns {@code true} when an entity
 *    (such as the player in 3rd-person F5 or a flying boss) is in an uncompiled/void chunk
 *    outside the island's {@link RenderSection} table, preventing characters from turning invisible.
 * 3. Smoothly interpolates searchDistance across unlock transition ticks to avoid visual pop-in.
 */
@Pseudo
@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class SodiumRenderSectionManagerMixin {

    @Shadow
    @Final
    private int renderDistance;

    @Shadow
    protected abstract RenderSection getRenderSection(int x, int y, int z);

    @Unique
    private float Scme$computeArenaEnvelopeDistance() {
        float normalBlocks = (float) this.renderDistance * 16.0F;
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null) {
            float searchDist = zone.requiredEnvelopeDistanceBlocks(normalBlocks);
            Minecraft mc = Minecraft.getInstance();
            if (mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null) {
                Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
                searchDist = Math.max(searchDist, zone.farCornerDistanceBlocks(cam.x, cam.z) + 32.0F);
            }
            return searchDist;
        } else if (ClientArenaState.isUnlockTransitionActive()) {
            ArenaZone prev = ClientArenaState.getLastUnlockedZone();
            float startDist = prev != null ? prev.requiredEnvelopeDistanceBlocks(normalBlocks) : normalBlocks;
            Minecraft mc = Minecraft.getInstance();
            if (prev != null && mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null) {
                Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
                startDist = Math.max(startDist, prev.farCornerDistanceBlocks(cam.x, cam.z) + 32.0F);
            }
            float partialTick = (mc != null && mc.getTimer() != null)
                    ? mc.getTimer().getGameTimeDeltaPartialTick(true)
                    : 0.0F;
            float progress = ClientArenaState.getUnlockTransitionProgress(partialTick);
            return Mth.lerp(progress, startDist, normalBlocks);
        }
        return normalBlocks;
    }

    @Inject(method = "getRenderDistance", at = @At("HEAD"), cancellable = true, require = 0)
    private void Scme$expandSodiumRenderDistance(CallbackInfoReturnable<Float> cir) {
        if (ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) {
            cir.setReturnValue(Scme$computeArenaEnvelopeDistance());
        }
    }

    @Inject(method = "getSearchDistance", at = @At("HEAD"), cancellable = true, require = 0)
    private void Scme$expandSodiumSearchDistance(CallbackInfoReturnable<Float> cir) {
        float dist = Scme$computeArenaEnvelopeDistance();
        ArenaDebugRecorder.recordSodiumSearchDistance(dist);
        if (ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) {
            cir.setReturnValue(dist);
        }
    }

    @Inject(method = "isSectionVisible", at = @At("HEAD"), cancellable = true, require = 0)
    private void Scme$keepEntitiesVisibleOutsideCompiledSections(
            int x, int y, int z, CallbackInfoReturnable<Boolean> cir
    ) {
        if ((ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive())
                && this.getRenderSection(x, y, z) == null) {
            cir.setReturnValue(true);
        }
    }
}
