package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ArenaZoneBuilder;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Rhino/KubeJS-safe non-record wrapper around {@link ArenaView} / {@link ArenaZone}.
 * <p>
 * Java {@code record} accessors ({@code id()}, {@code profileId()}, {@code displayName()}, etc.)
 * shadow JavaBean property resolution in Rhino's {@code JavaMembers.reflect}, causing property
 * reads such as {@code zone.id} or {@code zone.displayName} in JavaScript to evaluate to native
 * function objects instead of values. This class intentionally exposes only JavaBean getters
 * ({@code get*}/{@code is*}) plus {@link #toBuilder()} so Rhino resolves every property cleanly.
 */
public final class KubeArenaView implements ArenaView {

    private final ArenaView delegate;

    public KubeArenaView(ArenaView delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    @Nullable
    public static KubeArenaView wrap(@Nullable ArenaView view) {
        if (view == null) {
            return null;
        }
        if (view instanceof KubeArenaView existing) {
            return existing;
        }
        return new KubeArenaView(view);
    }

    public static List<KubeArenaView> wrapList(@Nullable Collection<? extends ArenaView> views) {
        if (views == null || views.isEmpty()) {
            return List.of();
        }
        List<KubeArenaView> result = new ArrayList<>(views.size());
        for (ArenaView view : views) {
            if (view != null) {
                result.add(wrap(view));
            }
        }
        return Collections.unmodifiableList(result);
    }

    public static Map<String, KubeArenaView> wrapMap(@Nullable Map<String, ? extends ArenaView> zones) {
        if (zones == null || zones.isEmpty()) {
            return Map.of();
        }
        Map<String, KubeArenaView> result = new LinkedHashMap<>(zones.size());
        for (Map.Entry<String, ? extends ArenaView> entry : zones.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                result.put(entry.getKey(), wrap(entry.getValue()));
            }
        }
        return Collections.unmodifiableMap(result);
    }

    ArenaView unwrap() {
        return delegate;
    }

    @Nullable
    ArenaZone unwrapZone() {
        return delegate instanceof ArenaZone zone ? zone : null;
    }

    public ArenaZoneBuilder toBuilder() {
        if (delegate instanceof ArenaZone zone) {
            return zone.toBuilder();
        }
        return ScmeApi.arenaBuilder(
                        delegate.getId(),
                        delegate.getDimensionId(),
                        delegate.getCenterChunkX(),
                        delegate.getCenterChunkZ()
                )
                .profileId(delegate.getProfileId())
                .displayName(delegate.getDisplayName())
                .shape(delegate.getShape())
                .radiusXZ(delegate.getChunkRadius(), delegate.getChunkRadiusZ())
                .enterRadiusXZ(delegate.getEnterRadiusBlocks(), delegate.getEnterRadiusBlocksZ())
                .exitRadiusXZ(delegate.getExitRadiusBlocks(), delegate.getExitRadiusBlocksZ())
                .yBounds(delegate.getMinBlockY(), delegate.getMaxBlockY())
                .verticalExitBuffer(delegate.getVerticalExitBufferBlocks())
                .manualLock(delegate.isManualLock())
                .visuals(delegate.getVisuals())
                .metadata(delegate.getMetadata());
    }

    @Override
    public String getId() {
        return delegate.getId();
    }

    @Override
    @Nullable
    public ResourceLocation getProfileId() {
        return delegate.getProfileId();
    }

    @Override
    public String getDisplayName() {
        return delegate.getDisplayName();
    }

    @Override
    public ResourceLocation getDimensionId() {
        return delegate.getDimensionId();
    }

    @Override
    public int getCenterChunkX() {
        return delegate.getCenterChunkX();
    }

    @Override
    public int getCenterChunkZ() {
        return delegate.getCenterChunkZ();
    }

    @Override
    public int getChunkRadius() {
        return delegate.getChunkRadius();
    }

    @Override
    public int getChunkRadiusZ() {
        return delegate.getChunkRadiusZ();
    }

    @Override
    public ArenaShape getShape() {
        return delegate.getShape();
    }

    @Override
    public int getEnterRadiusBlocks() {
        return delegate.getEnterRadiusBlocks();
    }

    @Override
    public int getEnterRadiusBlocksZ() {
        return delegate.getEnterRadiusBlocksZ();
    }

    @Override
    public int getExitRadiusBlocks() {
        return delegate.getExitRadiusBlocks();
    }

    @Override
    public int getExitRadiusBlocksZ() {
        return delegate.getExitRadiusBlocksZ();
    }

    @Override
    public int getMinBlockY() {
        return delegate.getMinBlockY();
    }

    @Override
    public int getMaxBlockY() {
        return delegate.getMaxBlockY();
    }

    @Override
    public int getVerticalExitBufferBlocks() {
        return delegate.getVerticalExitBufferBlocks();
    }

    @Override
    public boolean isManualLock() {
        return delegate.isManualLock();
    }

    @Override
    public ArenaVisuals getVisuals() {
        return delegate.getVisuals();
    }

    @Override
    public Map<String, String> getMetadata() {
        return delegate.getMetadata();
    }

    @Override
    @Nullable
    public String getMetadataValue(String key) {
        return delegate.getMetadataValue(key);
    }

    @Override
    public int getCenterBlockX() {
        return delegate.getCenterBlockX();
    }

    @Override
    public int getCenterBlockZ() {
        return delegate.getCenterBlockZ();
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (o instanceof KubeArenaView other) {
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
