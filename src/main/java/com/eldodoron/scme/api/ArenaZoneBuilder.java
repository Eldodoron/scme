package com.eldodoron.scme.api;

import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Builder for {@link ArenaZone}. Uses distinct method names per parameter count
 * (avoiding same-arity {@code String} vs {@code ResourceLocation} / enum overloads) so both
 * Java callers and KubeJS/Rhino scripts resolve methods without ambiguity.
 */
public final class ArenaZoneBuilder {

    private final String id;
    private final ResourceLocation dimensionId;
    private int centerChunkX;
    private int centerChunkZ;
    @Nullable
    private ResourceLocation profileId;
    private String displayName;
    private ArenaShape shape = ArenaShape.CIRCLE;
    private int chunkRadius = 6;
    private int chunkRadiusZ = 6;
    private Integer enterRadiusBlocks;
    private Integer enterRadiusBlocksZ;
    private Integer exitRadiusBlocks;
    private Integer exitRadiusBlocksZ;
    private int minBlockY = -1024;
    private int maxBlockY = 1024;
    private int verticalExitBufferBlocks = 10;
    private boolean manualLock = false;
    private ArenaVisuals visuals = ArenaVisuals.EMPTY;
    private final Map<String, String> metadata = new LinkedHashMap<>();

    private ArenaZoneBuilder(String id, ResourceLocation dimensionId, int centerChunkX, int centerChunkZ) {
        this.id = Objects.requireNonNull(id, "id");
        this.dimensionId = Objects.requireNonNull(dimensionId, "dimensionId");
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        this.displayName = id;
        this.profileId = ArenaZone.inferProfileId(id);
    }

    public static ArenaZoneBuilder create(String id, ResourceLocation dimensionId, int centerChunkX, int centerChunkZ) {
        return new ArenaZoneBuilder(id, dimensionId, centerChunkX, centerChunkZ);
    }

    public static ArenaZoneBuilder fromZone(ArenaZone zone) {
        Objects.requireNonNull(zone, "zone");
        ArenaZoneBuilder b = new ArenaZoneBuilder(zone.id(), zone.dimensionId(), zone.centerChunkX(), zone.centerChunkZ());
        b.profileId = zone.profileId();
        b.displayName = zone.displayName();
        b.shape = zone.shape();
        b.chunkRadius = zone.chunkRadius();
        b.chunkRadiusZ = zone.chunkRadiusZ();
        b.enterRadiusBlocks = zone.enterRadiusBlocks();
        b.enterRadiusBlocksZ = zone.enterRadiusBlocksZ();
        b.exitRadiusBlocks = zone.exitRadiusBlocks();
        b.exitRadiusBlocksZ = zone.exitRadiusBlocksZ();
        b.minBlockY = zone.minBlockY();
        b.maxBlockY = zone.maxBlockY();
        b.verticalExitBufferBlocks = zone.verticalExitBufferBlocks();
        b.manualLock = zone.manualLock();
        b.visuals = zone.visuals();
        b.metadata.putAll(zone.metadata());
        return b;
    }

    public ArenaZoneBuilder profileId(@Nullable ResourceLocation profileId) {
        this.profileId = profileId;
        return this;
    }

    public ArenaZoneBuilder displayName(String displayName) {
        if (displayName != null && !displayName.isBlank()) {
            this.displayName = displayName;
        }
        return this;
    }

    public ArenaZoneBuilder centerChunk(int centerChunkX, int centerChunkZ) {
        this.centerChunkX = centerChunkX;
        this.centerChunkZ = centerChunkZ;
        return this;
    }

    public ArenaZoneBuilder shape(ArenaShape shape) {
        this.shape = shape != null ? shape : ArenaShape.CIRCLE;
        return this;
    }

    public ArenaZoneBuilder radius(int chunkRadius) {
        int clamped = Math.clamp(chunkRadius, 2, 32);
        this.chunkRadius = clamped;
        this.chunkRadiusZ = clamped;
        return this;
    }

    public ArenaZoneBuilder radiusXZ(int chunkRadiusX, int chunkRadiusZ) {
        this.chunkRadius = Math.clamp(chunkRadiusX, 2, 32);
        this.chunkRadiusZ = Math.clamp(chunkRadiusZ, 2, 32);
        return this;
    }

    public ArenaZoneBuilder enterRadius(int enterRadiusBlocks) {
        this.enterRadiusBlocks = enterRadiusBlocks;
        this.enterRadiusBlocksZ = enterRadiusBlocks;
        return this;
    }

    public ArenaZoneBuilder enterRadiusXZ(int enterRadiusBlocksX, int enterRadiusBlocksZ) {
        this.enterRadiusBlocks = enterRadiusBlocksX;
        this.enterRadiusBlocksZ = enterRadiusBlocksZ;
        return this;
    }

    public ArenaZoneBuilder exitRadius(int exitRadiusBlocks) {
        this.exitRadiusBlocks = exitRadiusBlocks;
        this.exitRadiusBlocksZ = exitRadiusBlocks;
        return this;
    }

    public ArenaZoneBuilder exitRadiusXZ(int exitRadiusBlocksX, int exitRadiusBlocksZ) {
        this.exitRadiusBlocks = exitRadiusBlocksX;
        this.exitRadiusBlocksZ = exitRadiusBlocksZ;
        return this;
    }

    public ArenaZoneBuilder yBounds(int minBlockY, int maxBlockY) {
        this.minBlockY = minBlockY;
        this.maxBlockY = maxBlockY;
        return this;
    }

    public ArenaZoneBuilder verticalExitBuffer(int verticalExitBufferBlocks) {
        this.verticalExitBufferBlocks = verticalExitBufferBlocks;
        return this;
    }

    public ArenaZoneBuilder manualLock(boolean manualLock) {
        this.manualLock = manualLock;
        return this;
    }

    public ArenaZoneBuilder borderStyle(ArenaBorderStyle style) {
        this.visuals = this.visuals.toBuilder().borderStyle(style).build();
        return this;
    }

    public ArenaZoneBuilder borderColor(String color) {
        this.visuals = this.visuals.toBuilder().borderColor(color).build();
        return this;
    }

    public ArenaZoneBuilder borderAlpha(float alpha) {
        this.visuals = this.visuals.toBuilder().borderAlpha(alpha).build();
        return this;
    }

    public ArenaZoneBuilder visuals(@Nullable ArenaVisuals visuals) {
        this.visuals = visuals != null ? visuals : ArenaVisuals.EMPTY;
        return this;
    }

    public ArenaZoneBuilder meta(String key, @Nullable String value) {
        if (key != null && !key.isEmpty()) {
            if (value == null) {
                this.metadata.remove(key);
            } else {
                this.metadata.put(key, value);
            }
        }
        return this;
    }

    public ArenaZoneBuilder metadata(@Nullable Map<String, String> metadata) {
        this.metadata.clear();
        if (metadata != null) {
            this.metadata.putAll(metadata);
        }
        return this;
    }

    public ArenaZoneBuilder clearMetadata() {
        this.metadata.clear();
        return this;
    }

    public ArenaZone build() {
        ArenaShape effectiveShape = this.shape != null ? this.shape : ArenaShape.CIRCLE;
        int rx = Math.clamp(this.chunkRadius, 2, 32);
        int rz = effectiveShape == ArenaShape.RECTANGLE ? Math.clamp(this.chunkRadiusZ, 2, 32) : rx;
        int enterX = this.enterRadiusBlocks != null ? this.enterRadiusBlocks : rx * 16;
        int enterZ = effectiveShape == ArenaShape.RECTANGLE
                ? (this.enterRadiusBlocksZ != null ? this.enterRadiusBlocksZ : rz * 16)
                : enterX;
        int exitX = this.exitRadiusBlocks != null ? this.exitRadiusBlocks : enterX + 16;
        int exitZ = effectiveShape == ArenaShape.RECTANGLE
                ? (this.exitRadiusBlocksZ != null ? this.exitRadiusBlocksZ : enterZ + 16)
                : exitX;
        String effectiveName = (this.displayName != null && !this.displayName.isBlank()) ? this.displayName : this.id;
        return new ArenaZone(
                this.id,
                effectiveName,
                this.dimensionId,
                this.centerChunkX,
                this.centerChunkZ,
                rx,
                rz,
                effectiveShape,
                enterX,
                enterZ,
                exitX,
                exitZ,
                this.minBlockY,
                this.maxBlockY,
                this.verticalExitBufferBlocks,
                this.manualLock,
                this.profileId,
                this.visuals,
                this.metadata
        );
    }
}
