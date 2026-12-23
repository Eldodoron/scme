package com.eldodoron.scme.mixin.client;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.client.renderer.SectionOcclusionGraph;
import net.minecraft.client.renderer.ViewArea;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import javax.annotation.Nullable;

/**
 * Decouples Vanilla's BFS occlusion graph boundary check from the camera's coordinates
 * while inside an Arena, evaluating the shape-aware boundary against the Arena Center instead.
 * <p>
 * The BFS seed still begins at the player's real camera eyes for accurate line-of-sight
 * occlusion culling, while allowing traversal all the way across the arena diameter (2 * R).
 */
@Mixin(SectionOcclusionGraph.class)
public class SectionOcclusionGraphMixin {

    @Shadow
    @Nullable
    private ViewArea viewArea;

    @Unique
    private boolean Scme$isSectionWithinArenaShape(ArenaZone zone, BlockPos cameraPos, int sectionX, int sectionZ) {
        int camSectionX = SectionPos.blockToSectionCoord(cameraPos.getX());
        int camSectionZ = SectionPos.blockToSectionCoord(cameraPos.getZ());
        int maxView = this.viewArea.getViewDistance();
        return ClientArenaState.isSectionWithinArenaView(zone, camSectionX, camSectionZ, sectionX, sectionZ, maxView);
    }

    @Inject(method = "isInViewDistance", at = @At("HEAD"), cancellable = true)
    private void Scme$checkArenaViewDistance(BlockPos cameraPos, BlockPos targetOrigin, CallbackInfoReturnable<Boolean> cir) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone != null && this.viewArea != null) {
            int sectionX = SectionPos.blockToSectionCoord(targetOrigin.getX());
            int sectionZ = SectionPos.blockToSectionCoord(targetOrigin.getZ());
            boolean inArena = Scme$isSectionWithinArenaShape(zone, cameraPos, sectionX, sectionZ);
            if (inArena || !ClientArenaState.isLockTransitionActive()) {
                cir.setReturnValue(inArena);
            }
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
            if (!Scme$isSectionWithinArenaShape(zone, cameraPos, sectionX, sectionZ)) {
                if (!ClientArenaState.isLockTransitionActive()) {
                    cir.setReturnValue(null);
                }
                return;
            }
            int maxVerticalBlocks = Math.max(this.viewArea.getViewDistance(), zone.chunkTrackingRadius() * 2 + 2) * 16;
            if (Mth.abs(cameraPos.getY() - targetOrigin.getY()) > maxVerticalBlocks) {
                cir.setReturnValue(null);
                return;
            }
            SectionRenderDispatcher.RenderSection candidate = ((ViewAreaAccessor) this.viewArea).Scme$invokeGetRenderSectionAt(targetOrigin);
            if (candidate == null || !candidate.getOrigin().equals(targetOrigin)) {
                cir.setReturnValue(null);
                return;
            }
            cir.setReturnValue(candidate);
        }
    }
}
