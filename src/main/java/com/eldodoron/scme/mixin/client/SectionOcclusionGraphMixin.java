package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * Decouples Vanilla's BFS occlusion graph boundary check from the camera's coordinates
 * while inside an Arena, evaluating the boundary against the Arena Center instead.
 * <p>
 * The BFS seed still begins at the player's real camera eyes for accurate line-of-sight
 * occlusion culling, while allowing traversal all the way across the arena diameter (2 * R).
 */
@Mixin(SectionOcclusionGraph.class)
public class SectionOcclusionGraphMixin {

    @Shadow
    @Nullable
    private ViewArea viewArea;

    @Inject(method = "isInViewDistance", at = @At("HEAD"), cancellable = true)
    private void Scme$checkArenaViewDistance(BlockPos cameraPos, BlockPos targetOrigin, CallbackInfoReturnable<Boolean> cir) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null && this.viewArea != null) {
            int sectionX = SectionPos.blockToSectionCoord(targetOrigin.getX());
            int sectionZ = SectionPos.blockToSectionCoord(targetOrigin.getZ());
            int effectiveRadius = Math.min(zone.chunkTrackingRadius(), this.viewArea.getViewDistance());
            boolean inside = ChunkTrackingView.isInViewDistance(
                    zone.centerChunkX(),
                    zone.centerChunkZ(),
                    effectiveRadius,
                    sectionX,
                    sectionZ
            );
            cir.setReturnValue(inside);
        }
    }

    @Inject(method = "getRelativeFrom", at = @At("HEAD"), cancellable = true)
    private void Scme$getRelativeFromInArena(
            BlockPos cameraPos,
            SectionRenderDispatcher.RenderSection section,
            Direction direction,
            CallbackInfoReturnable<SectionRenderDispatcher.RenderSection> cir
    ) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null && this.viewArea != null) {
            BlockPos targetOrigin = section.getRelativeOrigin(direction);
            int sectionX = SectionPos.blockToSectionCoord(targetOrigin.getX());
            int sectionZ = SectionPos.blockToSectionCoord(targetOrigin.getZ());
            int effectiveRadius = Math.min(zone.chunkTrackingRadius(), this.viewArea.getViewDistance());
            if (!ChunkTrackingView.isInViewDistance(zone.centerChunkX(), zone.centerChunkZ(), effectiveRadius, sectionX, sectionZ)) {
                cir.setReturnValue(null);
                return;
            }
            int maxVerticalBlocks = Math.max(this.viewArea.getViewDistance(), zone.chunkRadius() * 2 + 2) * 16;
            if (Mth.abs(cameraPos.getY() - targetOrigin.getY()) > maxVerticalBlocks) {
                cir.setReturnValue(null);
                return;
            }
            cir.setReturnValue(((ViewAreaAccessor) this.viewArea).Scme$invokeGetRenderSectionAt(targetOrigin));
        }
    }
}
