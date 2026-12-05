package com.eldodoron.Scme.core;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.function.Consumer;

/**
 * Shape-aware implementation of {@link ChunkTrackingView} supporting {@link ArenaShape#CIRCLE},
 * {@link ArenaShape#SQUARE}, {@link ArenaShape#DIAMOND}, and {@link ArenaShape#RECTANGLE}.
 * <p>
 * When {@code includeOuterRing = true}, includes the exact 1-chunk Chebyshev neighbor border
 * required by Sodium's {@code ChunkTracker} so that all chunks inside the shape are compiled.
 */
public record ArenaChunkTrackingView(
        ChunkPos center,
        int trackRadiusX,
        int trackRadiusZ,
        ArenaShape shape
) implements ChunkTrackingView {

    public static ArenaChunkTrackingView fromZone(ArenaZone zone) {
        return new ArenaChunkTrackingView(
                zone.centerChunk(),
                zone.chunkTrackingRadiusX(),
                zone.chunkTrackingRadiusZ(),
                zone.shape()
        );
    }

    public int minX() {
        return center.x - trackRadiusX - 1;
    }

    public int maxX() {
        return center.x + trackRadiusX + 1;
    }

    public int minZ() {
        return center.z - trackRadiusZ - 1;
    }

    public int maxZ() {
        return center.z + trackRadiusZ + 1;
    }

    public static boolean contains(
            int centerChunkX,
            int centerChunkZ,
            int trackRadiusX,
            int trackRadiusZ,
            ArenaShape shape,
            int x,
            int z,
            boolean includeOuterRing
    ) {
        int dx = Math.abs(x - centerChunkX);
        int dz = Math.abs(z - centerChunkZ);

        return switch (shape) {
            case CIRCLE -> ChunkTrackingView.isWithinDistance(
                    centerChunkX,
                    centerChunkZ,
                    trackRadiusX,
                    x,
                    z,
                    includeOuterRing
            );
            case SQUARE -> {
                int r = trackRadiusX + (includeOuterRing ? 1 : 0);
                yield dx <= r && dz <= r;
            }
            case DIAMOND -> {
                if (includeOuterRing) {
                    // Exact 1-chunk Chebyshev neighbor shell so all 3x3 neighbors of the diamond compile in Sodium
                    int innerDx = Math.max(0, dx - 1);
                    int innerDz = Math.max(0, dz - 1);
                    yield (innerDx + innerDz) <= trackRadiusX;
                } else {
                    yield (dx + dz) <= trackRadiusX;
                }
            }
            case RECTANGLE -> {
                int rx = trackRadiusX + (includeOuterRing ? 1 : 0);
                int rz = trackRadiusZ + (includeOuterRing ? 1 : 0);
                yield dx <= rx && dz <= rz;
            }
        };
    }

    public boolean matchesZone(ArenaZone zone) {
        return zone != null
                && center.x == zone.centerChunkX()
                && center.z == zone.centerChunkZ()
                && trackRadiusX == zone.chunkTrackingRadiusX()
                && trackRadiusZ == zone.chunkTrackingRadiusZ()
                && shape == zone.shape();
    }

    @Override
    public boolean contains(int x, int z, boolean includeOuterRing) {
        return contains(center.x, center.z, trackRadiusX, trackRadiusZ, shape, x, z, includeOuterRing);
    }

    @Override
    public void forEach(Consumer<ChunkPos> action) {
        for (int x = minX(); x <= maxX(); x++) {
            for (int z = minZ(); z <= maxZ(); z++) {
                if (contains(x, z)) {
                    action.accept(new ChunkPos(x, z));
                }
            }
        }
    }
}
