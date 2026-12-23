package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Non-record JavaBean wrapper around {@link StructureProfileSpec} for Rhino / KubeJS 7.2.
 * <p>
 * Exposes only JavaBean getter methods ({@code getStructureId()}, {@code getDisplayName()}, etc.)
 * without record accessors ({@code structureId()}, {@code displayName()}) so Rhino creates
 * JS bean properties ({@code spec.displayName}, {@code spec.shape}, {@code spec.borderColor}).
 */
public final class KubeStructureProfileView {

    private final StructureProfileSpec delegate;

    private KubeStructureProfileView(StructureProfileSpec delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Nullable
    public static KubeStructureProfileView wrap(@Nullable StructureProfileSpec spec) {
        return spec != null ? new KubeStructureProfileView(spec) : null;
    }

    public static Map<ResourceLocation, KubeStructureProfileView> wrapMap(
            @Nullable Map<ResourceLocation, StructureProfileSpec> map
    ) {
        if (map == null || map.isEmpty()) {
            return Collections.emptyMap();
        }
        Map<ResourceLocation, KubeStructureProfileView> wrapped = new LinkedHashMap<>(map.size());
        map.forEach((k, v) -> {
            if (k != null && v != null) {
                wrapped.put(k, new KubeStructureProfileView(v));
            }
        });
        return Collections.unmodifiableMap(wrapped);
    }

    StructureProfileSpec unwrap() {
        return delegate;
    }

    public ResourceLocation getStructureId() {
        return delegate.structureId();
    }

    public String getDisplayName() {
        return delegate.displayName();
    }

    public ArenaShape getShape() {
        return delegate.shape();
    }

    public int getHorizontalEnterPaddingBlocks() {
        return delegate.horizontalEnterPaddingBlocks();
    }

    public int getHorizontalExitBufferBlocks() {
        return delegate.horizontalExitBufferBlocks();
    }

    public int getVerticalEnterPaddingBlocks() {
        return delegate.verticalEnterPaddingBlocks();
    }

    public int getVerticalExitBufferBlocks() {
        return delegate.verticalExitBufferBlocks();
    }

    public int getExtraSkyHeadroomBlocks() {
        return delegate.extraSkyHeadroomBlocks();
    }

    public int getCustomChunkRadiusX() {
        return delegate.customChunkRadiusX();
    }

    public int getCustomChunkRadiusZ() {
        return delegate.customChunkRadiusZ();
    }

    @Nullable
    public ArenaActivationMode.Mode getDefaultMode() {
        return delegate.defaultMode().orElse(null);
    }

    public ArenaVisuals getVisuals() {
        return delegate.visuals();
    }

    @Nullable
    public ArenaBorderStyle getBorderStyle() {
        return delegate.visuals().borderStyle().orElse(null);
    }

    @Nullable
    public String getBorderColor() {
        return delegate.visuals().borderColor().orElse(null);
    }

    @Nullable
    public Float getBorderAlpha() {
        return delegate.visuals().borderAlpha().orElse(null);
    }

    public StructureProfileSpec.Builder toBuilder() {
        return delegate.toBuilder();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o instanceof KubeStructureProfileView other) {
            return delegate.equals(other.delegate);
        }
        return delegate.equals(o);
    }

    @Override
    public int hashCode() {
        return delegate.hashCode();
    }

    @Override
    public String toString() {
        return delegate.toString();
    }
}
