package com.eldodoron.Scme.core;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Transitional {@link ChunkTrackingView} used while wave-loading outward after exiting an arena lock.
 * <p>
 * Combines the expanding player-centered wave disk ({@code currentRadius}) with the retained
 * intersection {@code retainedArenaView ∩ Positioned(center, targetRadius)}. This ensures already-loaded
 * arena chunks that remain inside the player's target view distance are never dropped on exit tick {@code T}
 * and then re-sent/re-meshed on ticks {@code T+1..T+N}, while newly exposed chunks outside the old arena
 * ramp smoothly by +3 chunks/tick.
 */
public record WaveChunkTrackingView(
        ChunkPos center,
        int currentRadius,
        int targetRadius,
        ArenaChunkTrackingView retainedArenaView
) implements ChunkTrackingView {

    public WaveChunkTrackingView {
        Objects.requireNonNull(center, "center");
        currentRadius = Math.max(0, currentRadius);
        targetRadius = Math.max(currentRadius, targetRadius);
    }

    private boolean hasIntersectingRetainedBounds() {
        if (retainedArenaView == null) {
            return false;
        }
        int rMinX = Math.max(retainedArenaView.minX(), center.x - targetRadius - 1);
        int rMaxX = Math.min(retainedArenaView.maxX(), center.x + targetRadius + 1);
        int rMinZ = Math.max(retainedArenaView.minZ(), center.z - targetRadius - 1);
        int rMaxZ = Math.min(retainedArenaView.maxZ(), center.z + targetRadius + 1);
        return rMinX <= rMaxX && rMinZ <= rMaxZ;
    }

    public int minX() {
        int waveMinX = center.x - currentRadius - 1;
        if (!hasIntersectingRetainedBounds()) {
            return waveMinX;
        }
        int rMinX = Math.max(retainedArenaView.minX(), center.x - targetRadius - 1);
        return Math.min(waveMinX, rMinX);
    }

    public int maxX() {
        int waveMaxX = center.x + currentRadius + 1;
        if (!hasIntersectingRetainedBounds()) {
            return waveMaxX;
        }
        int rMaxX = Math.min(retainedArenaView.maxX(), center.x + targetRadius + 1);
        return Math.max(waveMaxX, rMaxX);
    }

    public int minZ() {
        int waveMinZ = center.z - currentRadius - 1;
        if (!hasIntersectingRetainedBounds()) {
            return waveMinZ;
        }
        int rMinZ = Math.max(retainedArenaView.minZ(), center.z - targetRadius - 1);
        return Math.min(waveMinZ, rMinZ);
    }

    public int maxZ() {
        int waveMaxZ = center.z + currentRadius + 1;
        if (!hasIntersectingRetainedBounds()) {
            return waveMaxZ;
        }
        int rMaxZ = Math.min(retainedArenaView.maxZ(), center.z + targetRadius + 1);
        return Math.max(waveMaxZ, rMaxZ);
    }

    @Override
    public boolean contains(int x, int z, boolean includeOuterRing) {
        if (ChunkTrackingView.isWithinDistance(center.x, center.z, currentRadius, x, z, includeOuterRing)) {
            return true;
        }
        return retainedArenaView != null
                && retainedArenaView.contains(x, z, includeOuterRing)
                && ChunkTrackingView.isWithinDistance(center.x, center.z, targetRadius, x, z, includeOuterRing);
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

    public static boolean isCustomTrackingView(ChunkTrackingView view) {
        return view instanceof ArenaChunkTrackingView
                || view instanceof WaveChunkTrackingView
                || view instanceof EntryWaveChunkTrackingView;
    }

    /**
     * Extracts the tracking center chunk for {@link ArenaChunkTrackingView}, {@link WaveChunkTrackingView},
     * {@link EntryWaveChunkTrackingView}, or vanilla {@link ChunkTrackingView.Positioned}, or {@code null}
     * for views without a center (e.g. {@link #EMPTY}).
     */
    public static ChunkPos extractCenter(ChunkTrackingView view) {
        if (view instanceof EntryWaveChunkTrackingView entryView) {
            return entryView.arenaView().center();
        }
        if (view instanceof WaveChunkTrackingView waveView) {
            return waveView.center();
        }
        if (view instanceof ArenaChunkTrackingView arenaView) {
            return arenaView.center();
        }
        if (view instanceof ChunkTrackingView.Positioned positioned) {
            return positioned.center();
        }
        return null;
    }

    /**
     * Determines whether SCME must explicitly transmit a {@code ClientboundSetChunkCacheCenterPacket}
     * before calling {@code ChunkMap#applyChunkTrackingView(player, newView)}.
     * <p>
     * Vanilla's {@code ChunkMap#applyChunkTrackingView} only sends {@code ClientboundSetChunkCacheCenterPacket}
     * when {@code newView instanceof ChunkTrackingView.Positioned}. Custom views ({@link WaveChunkTrackingView}
     * and {@link ArenaChunkTrackingView}) therefore require an explicit center packet whenever the center changes.
     */
    public static boolean needsManualCenterPacket(ChunkTrackingView oldView, ChunkTrackingView newView) {
        if (!isCustomTrackingView(newView)) {
            return false;
        }
        ChunkPos newCenter = extractCenter(newView);
        if (newCenter == null) {
            return false;
        }
        ChunkPos oldCenter = extractCenter(oldView);
        return !newCenter.equals(oldCenter);
    }

    public static int[] extractBounds(ChunkTrackingView view) {
        if (view instanceof ArenaChunkTrackingView arenaView) {
            return new int[]{arenaView.minX(), arenaView.maxX(), arenaView.minZ(), arenaView.maxZ()};
        }
        if (view instanceof WaveChunkTrackingView waveView) {
            return new int[]{waveView.minX(), waveView.maxX(), waveView.minZ(), waveView.maxZ()};
        }
        if (view instanceof EntryWaveChunkTrackingView entryView) {
            return new int[]{entryView.minX(), entryView.maxX(), entryView.minZ(), entryView.maxZ()};
        }
        if (view instanceof ChunkTrackingView.Positioned pos) {
            int cx = pos.center().x;
            int cz = pos.center().z;
            int r = pos.viewDistance() + 1;
            return new int[]{cx - r, cx + r, cz - r, cz + r};
        }
        return null;
    }

    /**
     * Computes exact set deltas when either {@code oldView} or {@code newView} is an SCME custom
     * {@link ChunkTrackingView} ({@link ArenaChunkTrackingView} or {@link WaveChunkTrackingView})
     * and the two views' bounding boxes intersect.
     *
     * @return {@code true} if the difference was computed and vanilla {@link ChunkTrackingView#difference}
     *         should be cancelled; {@code false} to let vanilla handle the transition (e.g. disjoint or EMPTY views).
     */
    public static boolean tryComputeCustomDifference(
            ChunkTrackingView oldView,
            ChunkTrackingView newView,
            Consumer<ChunkPos> addConsumer,
            Consumer<ChunkPos> removeConsumer
    ) {
        if (oldView == null || newView == null) {
            return false;
        }
        if (!isCustomTrackingView(oldView) && !isCustomTrackingView(newView)) {
            return false;
        }
        if (oldView.equals(newView)) {
            return true;
        }

        int[] boundsOld = extractBounds(oldView);
        int[] boundsNew = extractBounds(newView);
        if (boundsOld == null || boundsNew == null) {
            return false;
        }

        boolean intersects = boundsOld[0] <= boundsNew[1]
                && boundsOld[1] >= boundsNew[0]
                && boundsOld[2] <= boundsNew[3]
                && boundsOld[3] >= boundsNew[2];

        if (!intersects) {
            return false;
        }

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
        return true;
    }

    /**
     * Executes the exact same difference pipeline used at runtime with {@code ChunkTrackingViewMixin}:
     * tries SCME custom set-delta calculation first and falls back to vanilla {@link ChunkTrackingView#difference}.
     */
    public static void difference(
            ChunkTrackingView oldView,
            ChunkTrackingView newView,
            Consumer<ChunkPos> addConsumer,
            Consumer<ChunkPos> removeConsumer
    ) {
        if (!tryComputeCustomDifference(oldView, newView, addConsumer, removeConsumer)) {
            ChunkTrackingView.difference(oldView, newView, addConsumer, removeConsumer);
        }
    }
}
