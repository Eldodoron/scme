package com.eldodoron.scme.core;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Transitional {@link ChunkTrackingView} used while smoothly wave-unloading outer chunks
 * ring-by-ring when entering an arena lock.
 * <p>
 * Combines the destination {@link ArenaChunkTrackingView} with the shrinking intersection
 * {@code retainedOldView ∩ Positioned(originCenter, currentRadius)}.
 * On tick 0 ({@code currentRadius == startRadius}), this covers {@code arenaView ∪ retainedOldView},
 * dropping zero outside chunks immediately while allowing any unloaded arena chunks to start
 * streaming in. Each subsequent tick decrements {@code currentRadius} by 1, peeling away only the
 * outermost ring until the view converges cleanly onto {@code arenaView}.
 */
public record EntryWaveChunkTrackingView(
        ArenaChunkTrackingView arenaView,
        ChunkPos originCenter,
        int currentRadius,
        ChunkTrackingView retainedOldView
) implements ChunkTrackingView {

    public EntryWaveChunkTrackingView {
        Objects.requireNonNull(arenaView, "arenaView");
        Objects.requireNonNull(originCenter, "originCenter");
        currentRadius = Math.max(0, currentRadius);
        if (retainedOldView instanceof EntryWaveChunkTrackingView nested) {
            retainedOldView = nested.arenaView();
        }
    }

    private int[] computeIntersectingOldBounds() {
        if (retainedOldView == null || retainedOldView == ChunkTrackingView.EMPTY) {
            return null;
        }
        int[] oldBounds = WaveChunkTrackingView.extractBounds(retainedOldView);
        if (oldBounds == null) {
            return null;
        }
        int shrinkMinX = originCenter.x - currentRadius - 1;
        int shrinkMaxX = originCenter.x + currentRadius + 1;
        int shrinkMinZ = originCenter.z - currentRadius - 1;
        int shrinkMaxZ = originCenter.z + currentRadius + 1;
        int minX = Math.max(oldBounds[0], shrinkMinX);
        int maxX = Math.min(oldBounds[1], shrinkMaxX);
        int minZ = Math.max(oldBounds[2], shrinkMinZ);
        int maxZ = Math.min(oldBounds[3], shrinkMaxZ);
        if (minX > maxX || minZ > maxZ) {
            return null;
        }
        return new int[]{minX, maxX, minZ, maxZ};
    }

    public int minX() {
        int[] oldBounds = computeIntersectingOldBounds();
        return oldBounds != null ? Math.min(arenaView.minX(), oldBounds[0]) : arenaView.minX();
    }

    public int maxX() {
        int[] oldBounds = computeIntersectingOldBounds();
        return oldBounds != null ? Math.max(arenaView.maxX(), oldBounds[1]) : arenaView.maxX();
    }

    public int minZ() {
        int[] oldBounds = computeIntersectingOldBounds();
        return oldBounds != null ? Math.min(arenaView.minZ(), oldBounds[2]) : arenaView.minZ();
    }

    public int maxZ() {
        int[] oldBounds = computeIntersectingOldBounds();
        return oldBounds != null ? Math.max(arenaView.maxZ(), oldBounds[3]) : arenaView.maxZ();
    }

    @Override
    public boolean contains(int x, int z, boolean includeOuterRing) {
        if (arenaView.contains(x, z, includeOuterRing)) {
            return true;
        }
        return retainedOldView != null
                && retainedOldView.contains(x, z, includeOuterRing)
                && ChunkTrackingView.isWithinDistance(originCenter.x, originCenter.z, currentRadius, x, z, includeOuterRing);
    }

    @Override
    public void forEach(Consumer<ChunkPos> action) {
        int minX = minX();
        int maxX = maxX();
        int minZ = minZ();
        int maxZ = maxZ();
        for (int x = minX; x <= maxX; x++) {
            for (int z = minZ; z <= maxZ; z++) {
                if (contains(x, z)) {
                    action.accept(new ChunkPos(x, z));
                }
            }
        }
    }
}
