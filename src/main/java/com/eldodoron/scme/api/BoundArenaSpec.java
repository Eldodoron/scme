package com.eldodoron.scme.api;

import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Specification for an entity-bound ephemeral (or chunk-persistent) SCME arena bound
 * via {@link ScmeApi#bindArenaToEntity(net.minecraft.world.entity.LivingEntity, BoundArenaSpec)}.
 */
public record BoundArenaSpec(
        String idPrefix,
        @Nullable ResourceLocation profileId,
        String displayName,
        ArenaShape shape,
        int chunkRadius,
        int chunkRadiusZ,
        int enterRadiusBlocks,
        int enterRadiusBlocksZ,
        int exitRadiusBlocks,
        int exitRadiusBlocksZ,
        int minBlockY,
        int maxBlockY,
        int verticalExitBufferBlocks,
        AnchorMode anchorMode,
        int recenterThresholdBlocks,
        int recenterCooldownTicks,
        ShrinkPolicy recenterShrinkPolicy,
        boolean persistent,
        boolean requireBossActive,
        ArenaVisuals visuals,
        Map<String, String> metadata
) {
    /** Sentinel default used by NeoForge's {@code AttachmentType} default supplier; never represents an active binding. */
    public static final BoundArenaSpec EMPTY_SENTINEL = new BoundArenaSpec(
            "__scme_empty_sentinel__", null, "", ArenaShape.CIRCLE,
            6, 6, 96, 96, 112, 112, -1024, 1024, 10,
            AnchorMode.FIXED_AT_BIND, 48, 40, ShrinkPolicy.GRACE_BOUNDARY,
            false, false, ArenaVisuals.EMPTY, Map.of()
    );

    private static final Codec<ArenaShape> SHAPE_CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ArenaShape parsed = ArenaShape.fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ArenaShape: " + raw);
            },
            ArenaShape::id
    );

    private record BoundsSpec(
            ArenaShape shape,
            int rx, int rz,
            int enterX, int enterZ,
            int exitX, int exitZ,
            int minY, int maxY, int vExit
    ) {}

    private static final MapCodec<BoundsSpec> BOUNDS_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            SHAPE_CODEC.optionalFieldOf("shape", ArenaShape.CIRCLE).forGetter(BoundsSpec::shape),
            Codec.INT.optionalFieldOf("chunk_radius", 6).forGetter(BoundsSpec::rx),
            Codec.INT.optionalFieldOf("chunk_radius_z", 6).forGetter(BoundsSpec::rz),
            Codec.INT.optionalFieldOf("enter_radius_blocks", 96).forGetter(BoundsSpec::enterX),
            Codec.INT.optionalFieldOf("enter_radius_blocks_z", 96).forGetter(BoundsSpec::enterZ),
            Codec.INT.optionalFieldOf("exit_radius_blocks", 112).forGetter(BoundsSpec::exitX),
            Codec.INT.optionalFieldOf("exit_radius_blocks_z", 112).forGetter(BoundsSpec::exitZ),
            Codec.INT.optionalFieldOf("min_block_y", -1024).forGetter(BoundsSpec::minY),
            Codec.INT.optionalFieldOf("max_block_y", 1024).forGetter(BoundsSpec::maxY),
            Codec.INT.optionalFieldOf("vertical_exit_buffer_blocks", 10).forGetter(BoundsSpec::vExit)
    ).apply(i, BoundsSpec::new));

    private record AnchorSpec(
            AnchorMode anchorMode,
            int recenterThresholdBlocks,
            int recenterCooldownTicks,
            ShrinkPolicy recenterShrinkPolicy,
            boolean persistent,
            boolean requireBossActive
    ) {}

    private static final MapCodec<AnchorSpec> ANCHOR_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            AnchorMode.CODEC.optionalFieldOf("anchor_mode", AnchorMode.FIXED_AT_BIND).forGetter(AnchorSpec::anchorMode),
            Codec.INT.optionalFieldOf("recenter_threshold_blocks", 48).forGetter(AnchorSpec::recenterThresholdBlocks),
            Codec.INT.optionalFieldOf("recenter_cooldown_ticks", 40).forGetter(AnchorSpec::recenterCooldownTicks),
            ShrinkPolicy.CODEC.optionalFieldOf("recenter_shrink_policy", ShrinkPolicy.GRACE_BOUNDARY).forGetter(AnchorSpec::recenterShrinkPolicy),
            Codec.BOOL.optionalFieldOf("persistent", false).forGetter(AnchorSpec::persistent),
            Codec.BOOL.optionalFieldOf("require_boss_active", false).forGetter(AnchorSpec::requireBossActive)
    ).apply(i, AnchorSpec::new));

    public static final Codec<BoundArenaSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            Codec.STRING.optionalFieldOf("id_prefix", "").forGetter(BoundArenaSpec::idPrefix),
            ResourceLocation.CODEC.optionalFieldOf("profile_id").forGetter(s -> Optional.ofNullable(s.profileId())),
            Codec.STRING.optionalFieldOf("display_name", "Boss Arena").forGetter(BoundArenaSpec::displayName),
            BOUNDS_CODEC.forGetter(s -> new BoundsSpec(
                    s.shape(), s.chunkRadius(), s.chunkRadiusZ(),
                    s.enterRadiusBlocks(), s.enterRadiusBlocksZ(),
                    s.exitRadiusBlocks(), s.exitRadiusBlocksZ(),
                    s.minBlockY(), s.maxBlockY(), s.verticalExitBufferBlocks()
            )),
            ANCHOR_CODEC.forGetter(s -> new AnchorSpec(
                    s.anchorMode(), s.recenterThresholdBlocks(), s.recenterCooldownTicks(),
                    s.recenterShrinkPolicy(), s.persistent(), s.requireBossActive()
            )),
            ArenaVisuals.CODEC.optionalFieldOf("visuals", ArenaVisuals.EMPTY).forGetter(BoundArenaSpec::visuals),
            Codec.unboundedMap(Codec.STRING, Codec.STRING).optionalFieldOf("metadata", Map.of()).forGetter(BoundArenaSpec::metadata)
    ).apply(instance, (prefix, profileId, displayName, b, a, visuals, meta) -> new BoundArenaSpec(
            prefix,
            profileId.orElse(null),
            displayName,
            b.shape(),
            b.rx(),
            b.rz(),
            b.enterX(),
            b.enterZ(),
            b.exitX(),
            b.exitZ(),
            b.minY(),
            b.maxY(),
            b.vExit(),
            a.anchorMode(),
            a.recenterThresholdBlocks(),
            a.recenterCooldownTicks(),
            a.recenterShrinkPolicy(),
            a.persistent(),
            a.requireBossActive(),
            visuals,
            meta
    )));

    public BoundArenaSpec {
        idPrefix = idPrefix != null ? idPrefix.trim() : "";
        displayName = (displayName != null && !displayName.isBlank()) ? displayName : "Boss Arena";
        shape = shape != null ? shape : ArenaShape.CIRCLE;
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
        anchorMode = anchorMode != null ? anchorMode : AnchorMode.FIXED_AT_BIND;
        recenterThresholdBlocks = Math.max(16, recenterThresholdBlocks);
        recenterCooldownTicks = Math.max(1, recenterCooldownTicks);
        recenterShrinkPolicy = recenterShrinkPolicy != null ? recenterShrinkPolicy : ShrinkPolicy.GRACE_BOUNDARY;
        visuals = visuals != null ? visuals : ArenaVisuals.EMPTY;
        metadata = ArenaZone.sanitizeMetadata(metadata);
    }

    public boolean isSentinel() {
        return "__scme_empty_sentinel__".equals(idPrefix);
    }

    public String resolveInstanceId(UUID entityUuid) {
        String uuidStr = entityUuid.toString();
        if (idPrefix.isEmpty()) {
            return "entity_bound:" + uuidStr;
        }
        return "entity_bound:" + idPrefix + ":" + uuidStr;
    }

    public ArenaZone createZone(UUID entityUuid, ResourceLocation dimensionId, int centerChunkX, int centerChunkZ) {
        return new ArenaZone(
                resolveInstanceId(entityUuid),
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
                false,
                profileId,
                visuals,
                metadata
        );
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private String idPrefix = "";
        @Nullable
        private ResourceLocation profileId;
        private String displayName = "Boss Arena";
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
        private AnchorMode anchorMode = AnchorMode.FIXED_AT_BIND;
        private int recenterThresholdBlocks = 48;
        private int recenterCooldownTicks = 40;
        private ShrinkPolicy recenterShrinkPolicy = ShrinkPolicy.GRACE_BOUNDARY;
        private boolean persistent = false;
        private boolean requireBossActive = false;
        private ArenaVisuals visuals = ArenaVisuals.EMPTY;
        private final Map<String, String> metadata = new LinkedHashMap<>();

        private Builder() {
        }

        public Builder idPrefix(String idPrefix) {
            this.idPrefix = idPrefix != null ? idPrefix : "";
            return this;
        }

        public Builder profileId(@Nullable ResourceLocation profileId) {
            this.profileId = profileId;
            return this;
        }

        public Builder displayName(String displayName) {
            if (displayName != null && !displayName.isBlank()) {
                this.displayName = displayName;
            }
            return this;
        }

        public Builder shape(ArenaShape shape) {
            this.shape = shape != null ? shape : ArenaShape.CIRCLE;
            return this;
        }

        public Builder radius(int chunkRadius) {
            int clamped = Math.clamp(chunkRadius, 2, 32);
            this.chunkRadius = clamped;
            this.chunkRadiusZ = clamped;
            return this;
        }

        public Builder radiusXZ(int chunkRadiusX, int chunkRadiusZ) {
            this.chunkRadius = Math.clamp(chunkRadiusX, 2, 32);
            this.chunkRadiusZ = Math.clamp(chunkRadiusZ, 2, 32);
            return this;
        }

        public Builder enterRadius(int enterRadiusBlocks) {
            this.enterRadiusBlocks = enterRadiusBlocks;
            this.enterRadiusBlocksZ = enterRadiusBlocks;
            return this;
        }

        public Builder enterRadiusXZ(int enterRadiusBlocksX, int enterRadiusBlocksZ) {
            this.enterRadiusBlocks = enterRadiusBlocksX;
            this.enterRadiusBlocksZ = enterRadiusBlocksZ;
            return this;
        }

        public Builder exitRadius(int exitRadiusBlocks) {
            this.exitRadiusBlocks = exitRadiusBlocks;
            this.exitRadiusBlocksZ = exitRadiusBlocks;
            return this;
        }

        public Builder exitRadiusXZ(int exitRadiusBlocksX, int exitRadiusBlocksZ) {
            this.exitRadiusBlocks = exitRadiusBlocksX;
            this.exitRadiusBlocksZ = exitRadiusBlocksZ;
            return this;
        }

        public Builder yBounds(int minBlockY, int maxBlockY) {
            this.minBlockY = minBlockY;
            this.maxBlockY = maxBlockY;
            return this;
        }

        public Builder verticalExitBuffer(int blocks) {
            this.verticalExitBufferBlocks = blocks;
            return this;
        }

        public Builder anchorMode(AnchorMode anchorMode) {
            this.anchorMode = anchorMode != null ? anchorMode : AnchorMode.FIXED_AT_BIND;
            return this;
        }

        public Builder recenterThreshold(int blocks) {
            this.recenterThresholdBlocks = blocks;
            return this;
        }

        public Builder recenterCooldownTicks(int ticks) {
            this.recenterCooldownTicks = ticks;
            return this;
        }

        public Builder recenterShrinkPolicy(ShrinkPolicy policy) {
            this.recenterShrinkPolicy = policy != null ? policy : ShrinkPolicy.GRACE_BOUNDARY;
            return this;
        }

        public Builder persistent(boolean persistent) {
            this.persistent = persistent;
            return this;
        }

        public Builder requireBossActive(boolean requireBossActive) {
            this.requireBossActive = requireBossActive;
            return this;
        }

        public Builder borderStyle(ArenaBorderStyle style) {
            this.visuals = this.visuals.toBuilder().borderStyle(style).build();
            return this;
        }

        public Builder borderColor(String color) {
            this.visuals = this.visuals.toBuilder().borderColor(color).build();
            return this;
        }

        public Builder borderAlpha(float alpha) {
            this.visuals = this.visuals.toBuilder().borderAlpha(alpha).build();
            return this;
        }

        public Builder visuals(@Nullable ArenaVisuals visuals) {
            this.visuals = visuals != null ? visuals : ArenaVisuals.EMPTY;
            return this;
        }

        public Builder meta(String key, @Nullable String value) {
            if (key != null && !key.isEmpty()) {
                if (value == null) {
                    this.metadata.remove(key);
                } else {
                    this.metadata.put(key, value);
                }
            }
            return this;
        }

        public Builder metadata(@Nullable Map<String, String> metadata) {
            this.metadata.clear();
            if (metadata != null) {
                this.metadata.putAll(metadata);
            }
            return this;
        }

        public BoundArenaSpec build() {
            int rx = Math.clamp(chunkRadius, 2, 32);
            int rz = shape == ArenaShape.RECTANGLE ? Math.clamp(chunkRadiusZ, 2, 32) : rx;
            int enterX = enterRadiusBlocks != null ? enterRadiusBlocks : rx * 16;
            int enterZ = shape == ArenaShape.RECTANGLE
                    ? (enterRadiusBlocksZ != null ? enterRadiusBlocksZ : rz * 16)
                    : enterX;
            int exitX = exitRadiusBlocks != null ? exitRadiusBlocks : enterX + 16;
            int exitZ = shape == ArenaShape.RECTANGLE
                    ? (exitRadiusBlocksZ != null ? exitRadiusBlocksZ : enterZ + 16)
                    : exitX;
            return new BoundArenaSpec(
                    idPrefix,
                    profileId,
                    displayName,
                    shape,
                    rx,
                    rz,
                    enterX,
                    enterZ,
                    exitX,
                    exitZ,
                    minBlockY,
                    maxBlockY,
                    verticalExitBufferBlocks,
                    anchorMode,
                    recenterThresholdBlocks,
                    recenterCooldownTicks,
                    recenterShrinkPolicy,
                    persistent,
                    requireBossActive,
                    visuals,
                    metadata
            );
        }
    }
}
