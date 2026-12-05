package com.eldodoron.Scme.core;

import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;

import java.util.Objects;

/**
 * Immutable data representation of a Spatial Chunk Management Engine (SCME) Arena Zone.
 * <p>
 * Supports 4 geometric footprints ({@link ArenaShape#CIRCLE}, {@link ArenaShape#SQUARE},
 * {@link ArenaShape#DIAMOND}, {@link ArenaShape#RECTANGLE}) and strict 3D {@code (X, Y, Z)}
 * activation & exit bounds so underground or sky structures never spoil early and immediately
 * release when the player exits vertically or horizontally.
 */
public record ArenaZone(
        String id,
        String displayName,
        ResourceLocation dimensionId,
        int centerChunkX,
        int centerChunkZ,
        int chunkRadius,
        int chunkRadiusZ,
        ArenaShape shape,
        int enterRadiusBlocks,
        int enterRadiusBlocksZ,
        int exitRadiusBlocks,
        int exitRadiusBlocksZ,
        int minBlockY,
        int maxBlockY,
        int verticalExitBufferBlocks,
        boolean manualLock
) {
    public ArenaZone {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(dimensionId, "dimensionId");
        if (shape == null) {
            shape = ArenaShape.CIRCLE;
        }
        chunkRadius = Math.clamp(chunkRadius, 2, 32);
        chunkRadiusZ = shape == ArenaShape.RECTANGLE ? Math.clamp(chunkRadiusZ, 2, 32) : chunkRadius;
        enterRadiusBlocks = Math.max(12, enterRadiusBlocks);
        enterRadiusBlocksZ = shape == ArenaShape.RECTANGLE ? Math.max(12, enterRadiusBlocksZ) : enterRadiusBlocks;
        exitRadiusBlocks = Math.max(enterRadiusBlocks + 8, exitRadiusBlocks);
        exitRadiusBlocksZ = shape == ArenaShape.RECTANGLE ? Math.max(enterRadiusBlocksZ + 8, exitRadiusBlocksZ) : exitRadiusBlocks;
        if (maxBlockY < minBlockY) {
            int tmp = minBlockY;
            minBlockY = maxBlockY;
            maxBlockY = tmp;
        }
        verticalExitBufferBlocks = Math.clamp(verticalExitBufferBlocks, 4, 64);
    }

    /**
     * Convenience constructor for symmetric radial/square arenas with full vertical height.
     */
    public ArenaZone(
            String id,
            String displayName,
            ResourceLocation dimensionId,
            int centerChunkX,
            int centerChunkZ,
            int chunkRadius,
            int enterRadiusBlocks,
            int exitRadiusBlocks,
            boolean manualLock
    ) {
        this(
                id,
                displayName,
                dimensionId,
                centerChunkX,
                centerChunkZ,
                chunkRadius,
                chunkRadius,
                ArenaShape.CIRCLE,
                enterRadiusBlocks,
                enterRadiusBlocks,
                exitRadiusBlocks,
                exitRadiusBlocks,
                -1024,
                1024,
                10,
                manualLock
        );
    }

    /**
     * Returns a copy of this ArenaZone with its {@link #manualLock()} flag updated.
     */
    public ArenaZone withManualLock(boolean manual) {
        if (this.manualLock == manual) {
            return this;
        }
        return new ArenaZone(
                id,
                displayName,
                dimensionId,
                centerChunkX,
                centerChunkZ,
                chunkRadius,
                chunkRadiusZ,
                shape,
                enterRadiusBlocks,
                enterRadiusBlocksZ,
                exitRadiusBlocks,
                exitRadiusBlocksZ,
                minBlockY,
                maxBlockY,
                verticalExitBufferBlocks,
                manual
        );
    }

    /**
     * Returns a copy of this ArenaZone with a new {@link ArenaShape} and optional X/Z radii.
     */
    public ArenaZone withShape(ArenaShape newShape, int newRadiusX, int newRadiusZ) {
        ArenaShape effectiveShape = newShape != null ? newShape : ArenaShape.CIRCLE;
        int rx = Math.clamp(newRadiusX, 2, 32);
        int rz = effectiveShape == ArenaShape.RECTANGLE ? Math.clamp(newRadiusZ, 2, 32) : rx;
        int enterX = rx * 16;
        int enterZ = rz * 16;
        int hBufferX = Math.max(8, exitRadiusBlocks - enterRadiusBlocks);
        int hBufferZ = Math.max(8, exitRadiusBlocksZ - enterRadiusBlocksZ);
        int exitX = enterX + hBufferX;
        int exitZ = effectiveShape == ArenaShape.RECTANGLE ? enterZ + hBufferZ : exitX;
        return new ArenaZone(
                id,
                displayName,
                dimensionId,
                centerChunkX,
                centerChunkZ,
                rx,
                rz,
                effectiveShape,
                enterX,
                enterZ,
                exitX,
                exitZ,
                minBlockY,
                maxBlockY,
                verticalExitBufferBlocks,
                manualLock
        );
    }

    public int chunkTrackingRadiusX() {
        int minTrackingForExitX = (int) Math.ceil(exitRadiusBlocks / 16.0) + 2;
        return Math.clamp(Math.max(chunkRadius + 2, minTrackingForExitX), 3, 32);
    }

    public int chunkTrackingRadiusZ() {
        int minTrackingForExitZ = (int) Math.ceil(exitRadiusBlocksZ / 16.0) + 2;
        return Math.clamp(Math.max(chunkRadiusZ + 2, minTrackingForExitZ), 3, 32);
    }

    /**
     * Maximum tracking radius across X and Z (used for server DistanceManager ticket radius
     * and client ring-buffer storage capacity).
     */
    public int chunkTrackingRadius() {
        return Math.max(chunkTrackingRadiusX(), chunkTrackingRadiusZ());
    }

    public ArenaChunkTrackingView createTrackingView() {
        return ArenaChunkTrackingView.fromZone(this);
    }

    /**
     * Checks if a chunk (chunkX, chunkZ) is within the active renderable & tracked shape envelope.
     */
    public boolean containsRenderableChunk(int chunkX, int chunkZ) {
        return ArenaChunkTrackingView.contains(
                centerChunkX,
                centerChunkZ,
                chunkTrackingRadiusX(),
                chunkTrackingRadiusZ(),
                shape,
                chunkX,
                chunkZ,
                true
        );
    }

    public double distanceToCenterBlocks(double x, double z) {
        double dx = x - centerBlockX();
        double dz = z - centerBlockZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    public float farEdgeDistanceBlocks(double camX, double camZ) {
        double dx = Math.abs(camX - centerBlockX());
        double dz = Math.abs(camZ - centerBlockZ());
        double halfWidthX = (double) chunkTrackingRadiusX() * 16.0;
        double halfWidthZ = (double) chunkTrackingRadiusZ() * 16.0;
        return (float) Math.max(dx + halfWidthX, dz + halfWidthZ);
    }

    public float farCornerDistanceBlocks(double camX, double camZ) {
        double farX = Math.abs(camX - centerBlockX()) + (double) chunkTrackingRadiusX() * 16.0;
        double farZ = Math.abs(camZ - centerBlockZ()) + (double) chunkTrackingRadiusZ() * 16.0;
        return (float) Math.sqrt(farX * farX + farZ * farZ);
    }

    public ChunkPos centerChunk() {
        return new ChunkPos(centerChunkX, centerChunkZ);
    }

    public SectionPos centerSectionPos() {
        return SectionPos.of(centerChunkX, 0, centerChunkZ);
    }

    public ResourceKey<Level> dimensionKey() {
        return ResourceKey.create(Registries.DIMENSION, dimensionId);
    }

    public int centerBlockX() {
        return SectionPos.sectionToBlockCoord(centerChunkX, 8);
    }

    public int centerBlockZ() {
        return SectionPos.sectionToBlockCoord(centerChunkZ, 8);
    }

    /**
     * 3D activation check: verifies both vertical [minBlockY, maxBlockY] bounds (preventing
     * underground or sky spoilers) and shape-aware horizontal entry bounds.
     */
    public boolean shouldActivate(double playerX, double playerY, double playerZ) {
        if (playerY < minBlockY || playerY > maxBlockY) {
            return false;
        }
        return shouldActivate(playerX, playerZ);
    }

    /**
     * 2D horizontal activation check according to {@link #shape()}.
     */
    public boolean shouldActivate(double playerX, double playerZ) {
        double dx = Math.abs(playerX - centerBlockX());
        double dz = Math.abs(playerZ - centerBlockZ());
        return switch (shape) {
            case CIRCLE -> (dx * dx + dz * dz) <= (double) enterRadiusBlocks * enterRadiusBlocks;
            case SQUARE -> dx <= enterRadiusBlocks && dz <= enterRadiusBlocks;
            case DIAMOND -> (dx + dz) <= enterRadiusBlocks;
            case RECTANGLE -> dx <= enterRadiusBlocks && dz <= enterRadiusBlocksZ;
        };
    }

    /**
     * 3D hysteresis retention check: releases the lock immediately once the player exits
     * vertically beyond {@code [minBlockY - verticalExitBufferBlocks, maxBlockY + verticalExitBufferBlocks]}
     * (e.g. 8 blocks above/below an underground or sky structure) OR horizontally beyond the shape's exit bounds.
     */
    public boolean shouldStayActive(double playerX, double playerY, double playerZ) {
        if (playerY < (minBlockY - verticalExitBufferBlocks) || playerY > (maxBlockY + verticalExitBufferBlocks)) {
            return false;
        }
        return shouldStayActive(playerX, playerZ);
    }

    /**
     * 2D horizontal hysteresis retention check according to {@link #shape()}.
     */
    public boolean shouldStayActive(double playerX, double playerZ) {
        double dx = Math.abs(playerX - centerBlockX());
        double dz = Math.abs(playerZ - centerBlockZ());
        return switch (shape) {
            case CIRCLE -> (dx * dx + dz * dz) <= (double) exitRadiusBlocks * exitRadiusBlocks;
            case SQUARE -> dx <= exitRadiusBlocks && dz <= exitRadiusBlocks;
            case DIAMOND -> (dx + dz) <= exitRadiusBlocks;
            case RECTANGLE -> dx <= exitRadiusBlocks && dz <= exitRadiusBlocksZ;
        };
    }

    public boolean hasBoundedVerticalRange() {
        return minBlockY > -500 || maxBlockY < 500;
    }

    public boolean containsChunkSquare(int chunkX, int chunkZ) {
        return Math.abs(chunkX - centerChunkX) <= chunkRadius
                && Math.abs(chunkZ - centerChunkZ) <= chunkRadiusZ;
    }

    public boolean containsChunkCylindrical(int chunkX, int chunkZ) {
        return ArenaChunkTrackingView.contains(
                centerChunkX,
                centerChunkZ,
                chunkTrackingRadiusX(),
                chunkTrackingRadiusZ(),
                shape,
                chunkX,
                chunkZ,
                false
        );
    }

    public boolean containsPosition(double x, double z) {
        int cx = SectionPos.posToSectionCoord(x);
        int cz = SectionPos.posToSectionCoord(z);
        return containsRenderableChunk(cx, cz);
    }

    public int requiredClientCacheRadius(int normalServerViewDistance) {
        return Math.max(normalServerViewDistance, chunkTrackingRadius() * 2 + 2);
    }

    public float requiredEnvelopeDistanceBlocks(float normalRenderDistanceBlocks) {
        float arenaDiameterBlocks = (chunkTrackingRadius() * 2 + 2) * 16.0F;
        return Math.max(normalRenderDistanceBlocks, arenaDiameterBlocks);
    }

    /**
     * Total number of chunks in the primary footprint of this arena.
     */
    public int totalSquareChunks() {
        return switch (shape) {
            case CIRCLE, SQUARE -> {
                int side = chunkRadius * 2 + 1;
                yield side * side;
            }
            case RECTANGLE -> (chunkRadius * 2 + 1) * (chunkRadiusZ * 2 + 1);
            case DIAMOND -> 2 * chunkRadius * (chunkRadius + 1) + 1;
        };
    }
}
