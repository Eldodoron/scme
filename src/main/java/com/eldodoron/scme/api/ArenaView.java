package com.eldodoron.scme.api;

import com.eldodoron.scme.core.ArenaShape;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Stable, read-only public contract representing a Spatial Chunk Management Engine (SCME) arena.
 * <p>
 * Uses standard JavaBean getters so both Java consumers and Rhino/KubeJS scripts
 * ({@code event.zone.displayName}, {@code event.zone.chunkRadius}, etc.) remain clean and
 * binary-compatible as internal fields evolve.
 */
public interface ArenaView {

    /** Unique live instance ID of this arena (e.g. {@code boss_struct:cataclysm:burning_arena:10_20} or entity UUID). */
    String getId();

    /** Optional profile/template ID (e.g. {@code cataclysm:burning_arena}), or {@code null} if unbound to a profile. */
    @Nullable
    ResourceLocation getProfileId();

    String getDisplayName();

    ResourceLocation getDimensionId();

    int getCenterChunkX();

    int getCenterChunkZ();

    int getChunkRadius();

    int getChunkRadiusZ();

    ArenaShape getShape();

    int getEnterRadiusBlocks();

    int getEnterRadiusBlocksZ();

    int getExitRadiusBlocks();

    int getExitRadiusBlocksZ();

    int getMinBlockY();

    int getMaxBlockY();

    int getVerticalExitBufferBlocks();

    boolean isManualLock();

    ArenaVisuals getVisuals();

    Map<String, String> getMetadata();

    @Nullable
    default String getMetadataValue(String key) {
        if (key == null) {
            return null;
        }
        return getMetadata().get(key);
    }

    default int getCenterBlockX() {
        return (getCenterChunkX() << 4) + 8;
    }

    default int getCenterBlockZ() {
        return (getCenterChunkZ() << 4) + 8;
    }
}
