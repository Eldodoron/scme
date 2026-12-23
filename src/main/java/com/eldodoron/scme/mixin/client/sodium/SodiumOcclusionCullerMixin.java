package com.eldodoron.scme.mixin.client.sodium;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.core.ArenaZone;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller;
import net.caffeinemc.mods.sodium.client.render.viewport.CameraTransform;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Sodium 0.6+ Compatibility Mixin for {@link OcclusionCuller}.
 * <p>
 * Keeps Sodium's BFS occlusion traversal starting at the player's real camera eyes
 * ({@code viewport.getChunkCoord()}), while redirecting {@code isWithinRenderDistance}
 * to evaluate against the active {@link ArenaZone}'s fixed center coordinates.
 */
@Pseudo
@Mixin(value = OcclusionCuller.class, remap = false)
public class SodiumOcclusionCullerMixin {

    @Inject(method = "isWithinRenderDistance", at = @At("HEAD"), cancellable = true, require = 0)
    private static void Scme$checkArenaBoundsInSodium(
            CameraTransform camera,
            RenderSection section,
            float maxDistance,
            CallbackInfoReturnable<Boolean> cir
    ) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null) {
            boolean withinArena = ClientArenaState.isSodiumSectionWithinArena(
                    section.getChunkX(),
                    section.getChunkZ(),
                    section.getOriginY(),
                    camera.intY,
                    maxDistance
            );
            if (withinArena || !ClientArenaState.isLockTransitionActive()) {
                cir.setReturnValue(withinArena);
            }
        }
    }
}
