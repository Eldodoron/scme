package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.core.ArenaChunkTrackingView;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Ensures {@link ChunkTrackingView#difference} computes an exact set delta
 * when transitioning between Vanilla's {@link ChunkTrackingView.Positioned} and our
 * shape-aware {@link ArenaChunkTrackingView} ({@code CIRCLE}, {@code SQUARE}, {@code DIAMOND}, {@code RECTANGLE}).
 */
@Mixin(ChunkTrackingView.class)
public interface ChunkTrackingViewMixin {

    @Inject(method = "difference", at = @At("HEAD"), cancellable = true)
    private static void Scme$onDifferenceWithArenaShape(
            ChunkTrackingView oldView,
            ChunkTrackingView newView,
            Consumer<ChunkPos> addConsumer,
            Consumer<ChunkPos> removeConsumer,
            CallbackInfo ci
    ) {
        if (!(oldView instanceof ArenaChunkTrackingView) && !(newView instanceof ArenaChunkTrackingView)) {
            return;
        }
        if (oldView.equals(newView)) {
            ci.cancel();
            return;
        }

        int[] boundsOld = Scme$extractBounds(oldView);
        int[] boundsNew = Scme$extractBounds(newView);
        if (boundsOld == null || boundsNew == null) {
            return;
        }

        boolean intersects = boundsOld[0] <= boundsNew[1]
                && boundsOld[1] >= boundsNew[0]
                && boundsOld[2] <= boundsNew[3]
                && boundsOld[3] >= boundsNew[2];

        if (intersects) {
            int minX = Math.min(boundsOld[0], boundsNew[0]);
            int maxX = Math.max(boundsOld[1], boundsNew[1]);
            int minZ = Math.min(boundsOld[2], boundsNew[2]);
            int maxZ = Math.max(boundsOld[3], boundsNew[3]);

            for (int x = minX; x <= maxX; x++) {
                for (int z = minZ; z <= maxZ; z++) {
                    boolean inOld = oldView.contains(x, z);
                    boolean inNew = newView.contains(x, z);
                    if (inOld != inNew) {
                        if (inNew) {
                            addConsumer.accept(new ChunkPos(x, z));
                        } else {
                            removeConsumer.accept(new ChunkPos(x, z));
                        }
                    }
                }
            }
            ci.cancel();
        }
    }

    @Unique
    private static int[] Scme$extractBounds(ChunkTrackingView view) {
        if (view instanceof ArenaChunkTrackingView arenaView) {
            return new int[]{arenaView.minX(), arenaView.maxX(), arenaView.minZ(), arenaView.maxZ()};
        }
        if (view instanceof ChunkTrackingView.Positioned pos) {
            int cx = pos.center().x;
            int cz = pos.center().z;
            int r = pos.viewDistance() + 1;
            return new int[]{cx - r, cx + r, cz - r, cz + r};
        }
        return null;
    }
}
