package com.eldodoron.scme.core;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ArenaZoneBuilder;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable data representation of a Spatial Chunk Management Engine (SCME) Arena Zone.
 * <p>
 * Supports 4 geometric footprints ({@link ArenaShape#CIRCLE}, {@link ArenaShape#SQUARE},
 * {@link ArenaShape#DIAMOND}, {@link ArenaShape#RECTANGLE}), strict 3D {@code (X, Y, Z)}
 * activation & exit bounds, optional profile ID, visual overrides ({@link ArenaVisuals}),
 * and capped synced metadata. Implements the stable public {@link ArenaView} contract.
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
        boolean manualLock,
        @Nullable ResourceLocation profileId,
        ArenaVisuals visuals,
        Map<String, String> metadata
) implements ArenaView {

    public static final int MAX_METADATA_ENTRIES = 32;
    public static final int MAX_METADATA_KEY_LENGTH = 64;
    public static final int MAX_METADATA_VALUE_LENGTH = 128;

    private static final Codec<ArenaShape> SHAPE_CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ArenaShape parsed = ArenaShape.fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ArenaShape: " + raw);
            },
            ArenaShape::id
    );

    private record VerticalSpec(int minY, int maxY, int exitBuffer) {}

    private static final MapCodec<VerticalSpec> VERTICAL_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("min_block_y", -1024).forGetter(VerticalSpec::minY),
            Codec.INT.optionalFieldOf("max_block_y", 1024).forGetter(VerticalSpec::maxY),
            Codec.INT.optionalFieldOf("vertical_exit_buffer_blocks", 10).forGetter(VerticalSpec::exitBuffer)
    ).apply(i, VerticalSpec::new));

    private record ExtrasSpec(
            Optional<ResourceLocation> profileId,
            ArenaVisuals visuals,
            Map<String, String> metadata
    ) {}

    private static final MapCodec<ExtrasSpec> EXTRAS_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            ResourceLocation.CODEC.optionalFieldOf("profile_id").forGetter(ExtrasSpec::profileId),
            ArenaVisuals.CODEC.optionalFieldOf("visuals", ArenaVisuals.EMPTY).forGetter(ExtrasSpec::visuals),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("metadata", Map.of()).forGetter(ExtrasSpec::metadata)
    ).apply(i, ExtrasSpec::new));

    /**
     * Flat JSON Codec for static arena definitions (e.g. datapack {@code scme_arenas/<id>.json}).
     */
    public static final Codec<ArenaZone> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("id", "").forGetter(ArenaZone::id),
            Codec.STRING.optionalFieldOf("display_name", "").forGetter(ArenaZone::displayName),
            ResourceLocation.CODEC.fieldOf("dimension").forGetter(ArenaZone::dimensionId),
            Codec.INT.fieldOf("center_chunk_x").forGetter(ArenaZone::centerChunkX),
            Codec.INT.fieldOf("center_chunk_z").forGetter(ArenaZone::centerChunkZ),
            Codec.INT.optionalFieldOf("chunk_radius", 6).forGetter(ArenaZone::chunkRadius),
            Codec.INT.optionalFieldOf("chunk_radius_z").forGetter(z -> Optional.of(z.chunkRadiusZ())),
            SHAPE_CODEC.optionalFieldOf("shape", ArenaShape.CIRCLE).forGetter(ArenaZone::shape),
            Codec.INT.optionalFieldOf("enter_radius_blocks").forGetter(z -> Optional.of(z.enterRadiusBlocks())),
            Codec.INT.optionalFieldOf("enter_radius_blocks_z").forGetter(z -> Optional.of(z.enterRadiusBlocksZ())),
            Codec.INT.optionalFieldOf("exit_radius_blocks").forGetter(z -> Optional.of(z.exitRadiusBlocks())),
            Codec.INT.optionalFieldOf("exit_radius_blocks_z").forGetter(z -> Optional.of(z.exitRadiusBlocksZ())),
            VERTICAL_CODEC.forGetter(z -> new VerticalSpec(z.minBlockY(), z.maxBlockY(), z.verticalExitBufferBlocks())),
            EXTRAS_CODEC.forGetter(z -> new ExtrasSpec(Optional.ofNullable(z.profileId()), z.visuals(), z.metadata()))
    ).apply(instance, (id, displayName, dim, cx, cz, rx, optRz, shape, optEnterX, optEnterZ, optExitX, optExitZ, vert, extras) -> {
        int resolvedRx = Math.clamp(rx, 2, 32);
        int resolvedRz = shape == ArenaShape.RECTANGLE ? Math.clamp(optRz.orElse(resolvedRx), 2, 32) : resolvedRx;
        int enterX = optEnterX.orElse(resolvedRx * 16);
        int enterZ = shape == ArenaShape.RECTANGLE ? optEnterZ.orElse(resolvedRz * 16) : enterX;
        int exitX = optExitX.orElse(enterX + 16);
        int exitZ = shape == ArenaShape.RECTANGLE ? optExitZ.orElse(enterZ + 16) : exitX;
        String safeName = (displayName == null || displayName.isBlank()) ? id : displayName;
        return new ArenaZone(
                id,
                safeName,
                dim,
                cx,
                cz,
                resolvedRx,
                resolvedRz,
                shape,
                enterX,
                enterZ,
                exitX,
                exitZ,
                vert.minY(),
                vert.maxY(),
                vert.exitBuffer(),
                false,
                extras.profileId().orElse(inferProfileId(id)),
                extras.visuals(),
                extras.metadata()
        );
    }));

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
        visuals = visuals != null ? visuals : ArenaVisuals.EMPTY;
        metadata = sanitizeMetadata(metadata);
    }

    /**
     * Backwards-compatible 16-argument constructor. Infers {@code profileId} from standard
     * built-in zone IDs and initializes empty visuals and metadata.
     */
    public ArenaZone(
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
        this(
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
                manualLock,
                inferProfileId(id),
                ArenaVisuals.EMPTY,
                Map.of()
        );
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
     * Sanitizes and caps a metadata map to the strict wire-sync limits
     * ({@value #MAX_METADATA_ENTRIES} entries, key {@code <=} {@value #MAX_METADATA_KEY_LENGTH} chars,
     * value {@code <=} {@value #MAX_METADATA_VALUE_LENGTH} chars).
     */
    public static Map<String, String> sanitizeMetadata(@Nullable Map<String, String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Map.of();
        }
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : raw.entrySet()) {
            if (out.size() >= MAX_METADATA_ENTRIES) {
                break;
            }
            String k = entry.getKey();
            String v = entry.getValue();
            if (k == null || k.isEmpty() || v == null) {
                continue;
            }
            String cappedKey = k.length() > MAX_METADATA_KEY_LENGTH ? k.substring(0, MAX_METADATA_KEY_LENGTH) : k;
            String cappedVal = v.length() > MAX_METADATA_VALUE_LENGTH ? v.substring(0, MAX_METADATA_VALUE_LENGTH) : v;
            out.put(cappedKey, cappedVal);
        }
        return out.isEmpty() ? Map.of() : Collections.unmodifiableMap(out);
    }

    @Nullable
    public static ResourceLocation inferProfileId(@Nullable String zoneId) {
        if (zoneId == null || zoneId.isBlank()) {
            return null;
        }
        if (zoneId.startsWith("boss_struct:")) {
            int firstColon = zoneId.indexOf(':');
            int lastColon = zoneId.lastIndexOf(':');
            if (lastColon > firstColon) {
                String structStr = zoneId.substring(firstColon + 1, lastColon).toLowerCase(Locale.ROOT);
                return ResourceLocation.tryParse(structStr);
            }
        }
        if (zoneId.equals("end_main_island")) {
            return ResourceLocation.fromNamespaceAndPath("minecraft", "end_main_island");
        }
        if (zoneId.startsWith("chaos_island_")) {
            return ResourceLocation.fromNamespaceAndPath("draconicevolution", "chaos_island");
        }
        return null;
    }

    /**
     * Creates a mutable {@link ArenaZoneBuilder} pre-populated with every field of this zone.
     */
    public ArenaZoneBuilder toBuilder() {
        return ArenaZoneBuilder.fromZone(this);
    }

    /**
     * Returns a copy of this ArenaZone with its {@link #id()} replaced (useful for datapack loading).
     */
    public ArenaZone withId(String newId) {
        if (Objects.equals(this.id, newId)) {
            return this;
        }
        String newDisplay = (displayName == null || displayName.isBlank() || displayName.equals(this.id))
                ? newId : displayName;
        return new ArenaZone(
                newId, newDisplay, dimensionId, centerChunkX, centerChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                profileId != null ? profileId : inferProfileId(newId), visuals, metadata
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
                id, displayName, dimensionId, centerChunkX, centerChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manual,
                profileId, visuals, metadata
        );
    }

    /**
     * Returns a copy of this ArenaZone with updated {@link ArenaVisuals}.
     */
    public ArenaZone withVisuals(@Nullable ArenaVisuals newVisuals) {
        ArenaVisuals safe = newVisuals != null ? newVisuals : ArenaVisuals.EMPTY;
        if (this.visuals.equals(safe)) {
            return this;
        }
        return new ArenaZone(
                id, displayName, dimensionId, centerChunkX, centerChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                profileId, safe, metadata
        );
    }

    /**
     * Returns a copy of this ArenaZone with updated metadata (capped & immutable).
     */
    public ArenaZone withMetadata(@Nullable Map<String, String> newMetadata) {
        Map<String, String> sanitized = sanitizeMetadata(newMetadata);
        if (this.metadata.equals(sanitized)) {
            return this;
        }
        return new ArenaZone(
                id, displayName, dimensionId, centerChunkX, centerChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                profileId, visuals, sanitized
        );
    }

    /**
     * Returns a copy of this ArenaZone with a single metadata entry added or replaced.
     */
    public ArenaZone withMetadataEntry(String key, @Nullable String value) {
        if (key == null || key.isEmpty()) {
            return this;
        }
        Map<String, String> copy = new LinkedHashMap<>(this.metadata);
        if (value == null) {
            copy.remove(key);
        } else {
            copy.put(key, value);
        }
        return withMetadata(copy);
    }

    /**
     * Returns a copy of this ArenaZone with an explicit {@link #profileId()}.
     */
    public ArenaZone withProfileId(@Nullable ResourceLocation newProfileId) {
        if (Objects.equals(this.profileId, newProfileId)) {
            return this;
        }
        return new ArenaZone(
                id, displayName, dimensionId, centerChunkX, centerChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                newProfileId, visuals, metadata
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
                id, displayName, dimensionId, centerChunkX, centerChunkZ,
                rx, rz, effectiveShape,
                enterX, enterZ, exitX, exitZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                profileId, visuals, metadata
        );
    }

    /**
     * Returns a copy of this ArenaZone recentered to a new chunk coordinate while preserving
     * shape, radii, Y bounds, visuals, and metadata.
     */
    public ArenaZone withCenterChunk(int newCenterChunkX, int newCenterChunkZ) {
        if (this.centerChunkX == newCenterChunkX && this.centerChunkZ == newCenterChunkZ) {
            return this;
        }
        return new ArenaZone(
                id, displayName, dimensionId, newCenterChunkX, newCenterChunkZ,
                chunkRadius, chunkRadiusZ, shape,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                profileId, visuals, metadata
        );
    }

    // ---- ArenaView JavaBean implementation ----

    @Override
    public String getId() {
        return id;
    }

    @Override
    public @Nullable ResourceLocation getProfileId() {
        return profileId;
    }

    @Override
    public String getDisplayName() {
        return displayName;
    }

    @Override
    public ResourceLocation getDimensionId() {
        return dimensionId;
    }

    @Override
    public int getCenterChunkX() {
        return centerChunkX;
    }

    @Override
    public int getCenterChunkZ() {
        return centerChunkZ;
    }

    @Override
    public int getChunkRadius() {
        return chunkRadius;
    }

    @Override
    public int getChunkRadiusZ() {
        return chunkRadiusZ;
    }

    @Override
    public ArenaShape getShape() {
        return shape;
    }

    @Override
    public int getEnterRadiusBlocks() {
        return enterRadiusBlocks;
    }

    @Override
    public int getEnterRadiusBlocksZ() {
        return enterRadiusBlocksZ;
    }

    @Override
    public int getExitRadiusBlocks() {
        return exitRadiusBlocks;
    }

    @Override
    public int getExitRadiusBlocksZ() {
        return exitRadiusBlocksZ;
    }

    @Override
    public int getMinBlockY() {
        return minBlockY;
    }

    @Override
    public int getMaxBlockY() {
        return maxBlockY;
    }

    @Override
    public int getVerticalExitBufferBlocks() {
        return verticalExitBufferBlocks;
    }

    @Override
    public boolean isManualLock() {
        return manualLock;
    }

    @Override
    public ArenaVisuals getVisuals() {
        return visuals;
    }

    @Override
    public Map<String, String> getMetadata() {
        return metadata;
    }

    // ---- Geometry & chunk helpers ----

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

    /**
     * Computes the 3D Euclidean distance from {@code (px, py, pz)} to the nearest exit boundary
     * (horizontal perimeter walls, plus bounded floor/ceiling caps when vertical bounds are active).
     */
    public double distanceToExitEdgeBlocks(double px, double py, double pz) {
        double cx = centerBlockX();
        double cz = centerBlockZ();
        double rx = exitRadiusBlocks;
        double rz = exitRadiusBlocksZ;
        double dx = Math.abs(px - cx);
        double dz = Math.abs(pz - cz);

        double hDist = switch (shape) {
            case CIRCLE -> Math.abs(Math.hypot(dx, dz) - rx);
            case SQUARE -> {
                double dOutX = Math.max(0.0, dx - rx);
                double dOutZ = Math.max(0.0, dz - rx);
                if (dOutX > 0.0 || dOutZ > 0.0) {
                    yield Math.hypot(dOutX, dOutZ);
                }
                yield Math.min(rx - dx, rx - dz);
            }
            case RECTANGLE -> {
                double dOutX = Math.max(0.0, dx - rx);
                double dOutZ = Math.max(0.0, dz - rz);
                if (dOutX > 0.0 || dOutZ > 0.0) {
                    yield Math.hypot(dOutX, dOutZ);
                }
                yield Math.min(rx - dx, rz - dz);
            }
            case DIAMOND -> {
                double t = Math.clamp(0.5 + (dz - dx) / (2.0 * rx), 0.0, 1.0);
                double qx = rx * (1.0 - t);
                double qz = rx * t;
                yield Math.hypot(dx - qx, dz - qz);
            }
        };

        if (!hasBoundedVerticalRange()) {
            return hDist;
        }
        double vDist = Double.MAX_VALUE;
        if (maxBlockY < 500) {
            vDist = Math.min(vDist, Math.abs(py - (maxBlockY + verticalExitBufferBlocks + 1.0)));
        }
        if (minBlockY > -500) {
            vDist = Math.min(vDist, Math.abs(py - (minBlockY - verticalExitBufferBlocks)));
        }
        return Math.min(hDist, vDist);
    }
}
