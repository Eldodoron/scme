package com.eldodoron.scme.api;

import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaColorUtil;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * Strongly typed structure profile specification for programmatic mod registrations,
 * datapack JSON ({@code scme_structure_profiles/<id>.json}), and KubeJS scripts.
 * Avoids fragile delimiter-string serialization.
 */
public record StructureProfileSpec(
        ResourceLocation structureId,
        String displayName,
        ArenaShape shape,
        int horizontalEnterPaddingBlocks,
        int horizontalExitBufferBlocks,
        int verticalEnterPaddingBlocks,
        int verticalExitBufferBlocks,
        int extraSkyHeadroomBlocks,
        int customChunkRadiusX,
        int customChunkRadiusZ,
        Optional<ArenaActivationMode.Mode> defaultMode,
        ArenaVisuals visuals
) {
    private static final Codec<ArenaShape> SHAPE_CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ArenaShape parsed = ArenaShape.fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ArenaShape: " + raw);
            },
            ArenaShape::id
    );

    private static final Codec<ArenaActivationMode.Mode> MODE_CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ArenaActivationMode.Mode parsed = ArenaActivationMode.Mode.fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ArenaActivationMode.Mode: " + raw);
            },
            ArenaActivationMode.Mode::id
    );

    private record PaddingSpec(int hEnter, int hExit, int vEnter, int vExit, int skyHeadroom) {}

    private static final MapCodec<PaddingSpec> PADDING_CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            Codec.INT.optionalFieldOf("horizontal_enter_padding", 2).forGetter(PaddingSpec::hEnter),
            Codec.INT.optionalFieldOf("horizontal_exit_buffer", 16).forGetter(PaddingSpec::hExit),
            Codec.INT.optionalFieldOf("vertical_enter_padding", 0).forGetter(PaddingSpec::vEnter),
            Codec.INT.optionalFieldOf("vertical_exit_buffer", 10).forGetter(PaddingSpec::vExit),
            Codec.INT.optionalFieldOf("extra_sky_headroom", 12).forGetter(PaddingSpec::skyHeadroom)
    ).apply(i, PaddingSpec::new));

    private static final ResourceLocation PLACEHOLDER_ID = ResourceLocation.fromNamespaceAndPath("scme", "unspecified");

    /**
     * Codec for datapack JSON and network serialization.
     * {@code structure_id} is optional in JSON so datapack loaders can default it to the file's resource ID.
     */
    public static final Codec<StructureProfileSpec> CODEC = RecordCodecBuilder.create(instance -> instance.group(
            ResourceLocation.CODEC.optionalFieldOf("structure_id", PLACEHOLDER_ID).forGetter(StructureProfileSpec::structureId),
            Codec.STRING.optionalFieldOf("display_name", "").forGetter(StructureProfileSpec::displayName),
            SHAPE_CODEC.optionalFieldOf("shape", ArenaShape.SQUARE).forGetter(StructureProfileSpec::shape),
            PADDING_CODEC.forGetter(s -> new PaddingSpec(
                    s.horizontalEnterPaddingBlocks(),
                    s.horizontalExitBufferBlocks(),
                    s.verticalEnterPaddingBlocks(),
                    s.verticalExitBufferBlocks(),
                    s.extraSkyHeadroomBlocks()
            )),
            Codec.INT.optionalFieldOf("custom_chunk_radius_x", 0).forGetter(StructureProfileSpec::customChunkRadiusX),
            Codec.INT.optionalFieldOf("custom_chunk_radius_z", 0).forGetter(StructureProfileSpec::customChunkRadiusZ),
            MODE_CODEC.optionalFieldOf("default_mode").forGetter(StructureProfileSpec::defaultMode),
            ArenaVisuals.CODEC.optionalFieldOf("visuals", ArenaVisuals.EMPTY).forGetter(StructureProfileSpec::visuals)
    ).apply(instance, (structId, name, shape, pad, rx, rz, mode, vis) -> new StructureProfileSpec(
            structId,
            name,
            shape,
            pad.hEnter(),
            pad.hExit(),
            pad.vEnter(),
            pad.vExit(),
            pad.skyHeadroom(),
            rx,
            rz,
            mode,
            vis
    )));

    public StructureProfileSpec {
        Objects.requireNonNull(structureId, "structureId");
        shape = shape != null ? shape : ArenaShape.SQUARE;
        displayName = (displayName == null || displayName.isBlank())
                ? StructureArenaProfiles.formatFriendlyName(structureId.toString())
                : displayName;
        horizontalEnterPaddingBlocks = Math.max(0, horizontalEnterPaddingBlocks);
        horizontalExitBufferBlocks = Math.max(8, horizontalExitBufferBlocks);
        verticalEnterPaddingBlocks = Math.max(0, verticalEnterPaddingBlocks);
        verticalExitBufferBlocks = Math.clamp(verticalExitBufferBlocks, 4, 64);
        extraSkyHeadroomBlocks = Math.clamp(extraSkyHeadroomBlocks, 0, 128);
        customChunkRadiusX = customChunkRadiusX <= 0 ? 0 : Math.clamp(customChunkRadiusX, 2, 32);
        customChunkRadiusZ = shape == ArenaShape.RECTANGLE
                ? (customChunkRadiusZ <= 0 ? 0 : Math.clamp(customChunkRadiusZ, 2, 32))
                : customChunkRadiusX;
        defaultMode = defaultMode != null ? defaultMode : Optional.empty();
        visuals = visuals != null ? visuals : ArenaVisuals.EMPTY;
    }

    public boolean hasPlaceholderStructureId() {
        return PLACEHOLDER_ID.equals(this.structureId);
    }

    public StructureProfileSpec withStructureId(ResourceLocation newStructureId) {
        Objects.requireNonNull(newStructureId, "newStructureId");
        String nextName = displayName.isBlank()
                || displayName.equals(StructureArenaProfiles.formatFriendlyName(this.structureId.toString()))
                ? StructureArenaProfiles.formatFriendlyName(newStructureId.toString())
                : displayName;
        return new StructureProfileSpec(
                newStructureId, nextName, shape,
                horizontalEnterPaddingBlocks, horizontalExitBufferBlocks,
                verticalEnterPaddingBlocks, verticalExitBufferBlocks, extraSkyHeadroomBlocks,
                customChunkRadiusX, customChunkRadiusZ, defaultMode, visuals
        );
    }

    public StructureProfileSpec withDefaultMode(Optional<ArenaActivationMode.Mode> newDefaultMode) {
        return new StructureProfileSpec(
                structureId, displayName, shape,
                horizontalEnterPaddingBlocks, horizontalExitBufferBlocks,
                verticalEnterPaddingBlocks, verticalExitBufferBlocks, extraSkyHeadroomBlocks,
                customChunkRadiusX, customChunkRadiusZ,
                newDefaultMode != null ? newDefaultMode : Optional.empty(),
                visuals
        );
    }

    public Builder toBuilder() {
        Builder b = builder(structureId)
                .displayName(displayName)
                .shape(shape)
                .horizontalPadding(horizontalEnterPaddingBlocks, horizontalExitBufferBlocks)
                .verticalPadding(verticalEnterPaddingBlocks, verticalExitBufferBlocks)
                .extraSkyHeadroom(extraSkyHeadroomBlocks)
                .customRadiusXZ(customChunkRadiusX, customChunkRadiusZ)
                .visuals(visuals);
        defaultMode.ifPresent(b::defaultMode);
        return b;
    }

    /**
     * Converts this public spec into SCME's internal {@link StructureArenaProfiles.Profile}.
     */
    public StructureArenaProfiles.Profile toProfile() {
        ArenaBorderStyle style = visuals.borderStyle().orElse(ArenaBorderStyle.DEFAULT);
        int color = visuals.borderColor()
                .map(c -> ArenaColorUtil.parseColor(c, StructureArenaProfiles.UNSET_COLOR))
                .orElse(StructureArenaProfiles.UNSET_COLOR);
        float alpha = visuals.borderAlpha().orElse(StructureArenaProfiles.UNSET_ALPHA);
        return new StructureArenaProfiles.Profile(
                structureId.toString(),
                displayName,
                shape,
                horizontalEnterPaddingBlocks,
                horizontalExitBufferBlocks,
                verticalEnterPaddingBlocks,
                verticalExitBufferBlocks,
                extraSkyHeadroomBlocks,
                customChunkRadiusX,
                customChunkRadiusZ,
                style,
                color,
                alpha
        );
    }

    public static StructureProfileSpec fromProfile(
            StructureArenaProfiles.Profile profile,
            Optional<ArenaActivationMode.Mode> defaultMode
    ) {
        Objects.requireNonNull(profile, "profile");
        ResourceLocation id = ResourceLocation.tryParse(profile.structureId());
        if (id == null) {
            id = ResourceLocation.fromNamespaceAndPath("minecraft", profile.structureId().replaceAll("[^a-z0-9_.-]", "_"));
        }
        ArenaVisuals.Builder vb = ArenaVisuals.builder();
        if (profile.borderStyle() != null && profile.borderStyle() != ArenaBorderStyle.DEFAULT) {
            vb.borderStyle(profile.borderStyle());
        }
        if (profile.borderColor() >= 0) {
            vb.borderColor(ArenaColorUtil.formatHex(profile.borderColor()));
        }
        if (profile.borderAlpha() >= 0.0f) {
            vb.borderAlpha(profile.borderAlpha());
        }
        return new StructureProfileSpec(
                id,
                profile.friendlyName(),
                profile.preferredShape(),
                profile.horizontalEnterPaddingBlocks(),
                profile.horizontalExitBufferBlocks(),
                profile.verticalEnterPaddingBlocks(),
                profile.verticalExitBufferBlocks(),
                profile.extraSkyHeadroomBlocks(),
                profile.customChunkRadiusX(),
                profile.customChunkRadiusZ(),
                defaultMode != null ? defaultMode : Optional.empty(),
                vb.build()
        );
    }

    public static Builder builder(ResourceLocation structureId) {
        return new Builder(structureId);
    }

    // JavaBean getters for Rhino / KubeJS interop
    public ResourceLocation getStructureId() { return structureId; }
    public String getDisplayName() { return displayName; }
    public ArenaShape getShape() { return shape; }
    public int getHorizontalEnterPaddingBlocks() { return horizontalEnterPaddingBlocks; }
    public int getHorizontalExitBufferBlocks() { return horizontalExitBufferBlocks; }
    public int getVerticalEnterPaddingBlocks() { return verticalEnterPaddingBlocks; }
    public int getVerticalExitBufferBlocks() { return verticalExitBufferBlocks; }
    public int getExtraSkyHeadroomBlocks() { return extraSkyHeadroomBlocks; }
    public int getCustomChunkRadiusX() { return customChunkRadiusX; }
    public int getCustomChunkRadiusZ() { return customChunkRadiusZ; }
    public Optional<ArenaActivationMode.Mode> getDefaultMode() { return defaultMode; }
    public ArenaVisuals getVisuals() { return visuals; }

    public static final class Builder {
        private final ResourceLocation structureId;
        private String displayName = "";
        private ArenaShape shape = ArenaShape.SQUARE;
        private int horizontalEnterPaddingBlocks = 2;
        private int horizontalExitBufferBlocks = 16;
        private int verticalEnterPaddingBlocks = 0;
        private int verticalExitBufferBlocks = 10;
        private int extraSkyHeadroomBlocks = 12;
        private int customChunkRadiusX = 0;
        private int customChunkRadiusZ = 0;
        @Nullable
        private ArenaActivationMode.Mode defaultMode;
        private ArenaVisuals visuals = ArenaVisuals.EMPTY;

        private Builder(ResourceLocation structureId) {
            this.structureId = Objects.requireNonNull(structureId, "structureId");
        }

        public Builder displayName(String displayName) {
            this.displayName = displayName != null ? displayName : "";
            return this;
        }

        public Builder shape(ArenaShape shape) {
            this.shape = shape != null ? shape : ArenaShape.SQUARE;
            return this;
        }

        public Builder horizontalEnterPadding(int blocks) {
            this.horizontalEnterPaddingBlocks = blocks;
            return this;
        }

        public Builder horizontalExitBuffer(int blocks) {
            this.horizontalExitBufferBlocks = blocks;
            return this;
        }

        public Builder horizontalPadding(int enterBlocks, int exitBufferBlocks) {
            this.horizontalEnterPaddingBlocks = enterBlocks;
            this.horizontalExitBufferBlocks = exitBufferBlocks;
            return this;
        }

        public Builder verticalEnterPadding(int blocks) {
            this.verticalEnterPaddingBlocks = blocks;
            return this;
        }

        public Builder verticalExitBuffer(int blocks) {
            this.verticalExitBufferBlocks = blocks;
            return this;
        }

        public Builder verticalPadding(int enterBlocks, int exitBufferBlocks) {
            this.verticalEnterPaddingBlocks = enterBlocks;
            this.verticalExitBufferBlocks = exitBufferBlocks;
            return this;
        }

        public Builder extraSkyHeadroom(int blocks) {
            this.extraSkyHeadroomBlocks = blocks;
            return this;
        }

        public Builder customRadius(int chunkRadius) {
            this.customChunkRadiusX = chunkRadius;
            this.customChunkRadiusZ = chunkRadius;
            return this;
        }

        public Builder customRadiusXZ(int chunkRadiusX, int chunkRadiusZ) {
            this.customChunkRadiusX = chunkRadiusX;
            this.customChunkRadiusZ = chunkRadiusZ;
            return this;
        }

        public Builder defaultMode(@Nullable ArenaActivationMode.Mode mode) {
            this.defaultMode = mode;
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

        public StructureProfileSpec build() {
            return new StructureProfileSpec(
                    structureId,
                    displayName,
                    shape,
                    horizontalEnterPaddingBlocks,
                    horizontalExitBufferBlocks,
                    verticalEnterPaddingBlocks,
                    verticalExitBufferBlocks,
                    extraSkyHeadroomBlocks,
                    customChunkRadiusX,
                    customChunkRadiusZ,
                    Optional.ofNullable(defaultMode),
                    visuals
            );
        }
    }
}
