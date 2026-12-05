package com.eldodoron.Scme.client;

import com.eldodoron.Scme.core.ArenaChunkTrackingView;
import com.eldodoron.Scme.core.ArenaZone;
import com.eldodoron.Scme.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/**
 * Holds the client-side synchronized {@link ArenaZone} state and provides
 * fast, allocation-free helper methods for Vanilla and Sodium rendering Mixins.
 */
public final class ClientArenaState {

    public static final int UNLOCK_TRANSITION_DURATION = 16;

    private static volatile ArenaZone activeZone = null;
    private static volatile ArenaZone lastUnlockedZone = null;
    private static volatile int unlockTransitionTicks = 0;
    private static volatile boolean hudVisible = true;
    private static volatile boolean debugOverlayVisible = false;
    private static volatile boolean outlineVisible = false;
    private static final ThreadLocal<Integer> INTERNAL_CHUNK_CACHE_RESIZE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private ClientArenaState() {
    }

    public static ArenaZone getActiveZone() {
        return activeZone;
    }

    public static boolean isActive() {
        return activeZone != null;
    }

    public static boolean isHudVisible() {
        return hudVisible;
    }

    public static void setHudVisible(boolean visible) {
        hudVisible = visible;
    }

    public static boolean toggleHudVisible() {
        hudVisible = !hudVisible;
        return hudVisible;
    }

    public static boolean isDebugOverlayVisible() {
        return debugOverlayVisible;
    }

    public static void setDebugOverlayVisible(boolean visible) {
        debugOverlayVisible = visible;
    }

    public static boolean toggleDebugOverlayVisible() {
        debugOverlayVisible = !debugOverlayVisible;
        return debugOverlayVisible;
    }

    public static boolean isOutlineVisible() {
        return outlineVisible;
    }

    public static void setOutlineVisible(boolean visible) {
        outlineVisible = visible;
    }

    public static boolean toggleOutlineVisible() {
        outlineVisible = !outlineVisible;
        return outlineVisible;
    }

    public static boolean isInternalChunkCacheResize() {
        return INTERNAL_CHUNK_CACHE_RESIZE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} while marking the current thread as performing an internal SCME
     * {@code ClientChunkCache} resize so {@code ClientChunkCacheMixin} does not overwrite the
     * server's baseline view distance.
     */
    public static void runWithInternalChunkCacheResize(Runnable action) {
        int prev = INTERNAL_CHUNK_CACHE_RESIZE_DEPTH.get();
        INTERNAL_CHUNK_CACHE_RESIZE_DEPTH.set(prev + 1);
        try {
            action.run();
        } finally {
            if (prev <= 0) {
                INTERNAL_CHUNK_CACHE_RESIZE_DEPTH.remove();
            } else {
                INTERNAL_CHUNK_CACHE_RESIZE_DEPTH.set(prev);
            }
        }
    }

    /**
     * Computes the effective {@code ClientChunkCache} view radius so the ring buffer always
     * accommodates the active arena without shrinking below the server's baseline chunk-cache radius.
     */
    public static int computeClientChunkCacheRadius(
            int requestedRadius,
            int serverBaseRadius,
            int effectiveRenderDistance,
            ArenaZone zone,
            boolean unlockTransitionActive
    ) {
        int baseline = Math.max(requestedRadius, serverBaseRadius);
        if (zone != null) {
            return Math.max(baseline, Math.max(effectiveRenderDistance, zone.chunkTrackingRadius()));
        }
        if (unlockTransitionActive) {
            return Math.max(baseline, effectiveRenderDistance);
        }
        return baseline;
    }

    private static void updateClientChunkCacheRadius(Minecraft mc, int radius) {
        runWithInternalChunkCacheResize(() -> mc.level.getChunkSource().updateViewRadius(radius));
    }

    public static void setActiveZone(ArenaZone zone) {
        Minecraft mc = Minecraft.getInstance();
        if (zone != null && mc != null && mc.level != null && !zone.dimensionId().equals(mc.level.dimension().location())) {
            clear();
            return;
        }
        ArenaZone previous = activeZone;
        ArenaZone previousUnlocked = lastUnlockedZone;
        activeZone = zone;

        double playerY = (mc != null && mc.player != null) ? mc.player.getY() : 64.0;
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(zone, playerY);

        if (zone != null) {
            lastUnlockedZone = null;
            unlockTransitionTicks = 0;
        } else if (previous != null) {
            boolean sameDimension = mc == null
                    || (mc.level != null && mc.player != null && previous.dimensionId().equals(mc.level.dimension().location()));
            if (sameDimension) {
                lastUnlockedZone = previous;
                unlockTransitionTicks = UNLOCK_TRANSITION_DURATION;
            } else {
                lastUnlockedZone = null;
                unlockTransitionTicks = 0;
            }
        }

        if (mc != null && mc.level != null && mc.levelRenderer != null) {
            if (zone != null) {
                // Always invoke updateViewRadius(zone.chunkTrackingRadius()): ClientChunkCache.updateViewRadius
                // is a no-op if storage.chunkRadius already matches, and ClientChunkCacheMixin clamps to
                // max(baseViewRadius, viewRadius, effectiveRd, zone.chunkTrackingRadius()) — ensuring the client
                // ring buffer expands without mutating Options.serverRenderDistance on dedicated servers.
                // When shrinking from a larger arena to a smaller arena at another center, recenter BEFORE resizing
                // so ClientChunkCache.updateViewRadius does not discard chunks around the new arena center.
                int prevRadius = previous != null
                        ? previous.chunkTrackingRadius()
                        : (previousUnlocked != null ? previousUnlocked.chunkTrackingRadius() : 0);
                if (ModNetwork.shouldRecenterBeforeCacheResize(prevRadius, zone.chunkTrackingRadius())) {
                    mc.level.getChunkSource().updateViewCenter(zone.centerChunkX(), zone.centerChunkZ());
                    updateClientChunkCacheRadius(mc, zone.chunkTrackingRadius());
                } else {
                    updateClientChunkCacheRadius(mc, zone.chunkTrackingRadius());
                    mc.level.getChunkSource().updateViewCenter(zone.centerChunkX(), zone.centerChunkZ());
                }
                // Wipe occlusion graph & trigger debug telemetry only when entering a new arena
                if (previous == null || !previous.id().equals(zone.id())) {
                    mc.levelRenderer.needsUpdate();
                    ArenaDebugRecorder.onArenaActivated(zone);
                }
            } else if (previous != null && mc.player != null) {
                // Re-center on the player's actual chunk position when unlocking
                mc.level.getChunkSource().updateViewCenter(mc.player.chunkPosition().x, mc.player.chunkPosition().z);
                ArenaDebugRecorder.onArenaReleased(previous);
                // NOTE: DO NOT call mc.levelRenderer.needsUpdate() on unlock!
                // Calling needsUpdate() here wipes the client occlusion graph and forces an expensive BFS rebuild (750ms freeze).
                // Incoming chunks already update visibility incrementally via ClientLevel.onChunkLoaded(chunkPos).
            }
        }
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.isPaused()) {
            return;
        }
        if (unlockTransitionTicks > 0) {
            unlockTransitionTicks--;
            if (unlockTransitionTicks == 0) {
                lastUnlockedZone = null;
                if (activeZone == null && mc != null && mc.level != null && mc.options != null) {
                    updateClientChunkCacheRadius(mc, mc.options.getEffectiveRenderDistance());
                }
            }
        }
    }

    /**
     * Clears both active and in-flight unlock-transition arena state when the client unloads a level
     * ({@code newDimensionId == null}) or enters a different dimension than either the active zone
     * or the recently unlocked zone.
     */
    public static void clearIfDimensionMismatch(ResourceLocation newDimensionId) {
        if (newDimensionId == null) {
            clear();
            return;
        }
        ArenaZone active = activeZone;
        if (active != null && !active.dimensionId().equals(newDimensionId)) {
            clear();
            return;
        }
        ArenaZone lastUnlocked = lastUnlockedZone;
        if (lastUnlocked != null && !lastUnlocked.dimensionId().equals(newDimensionId)) {
            clear();
        }
    }

    public static boolean isUnlockTransitionActive() {
        return activeZone == null && lastUnlockedZone != null && unlockTransitionTicks > 0;
    }

    public static ArenaZone getLastUnlockedZone() {
        return lastUnlockedZone;
    }

    public static int getUnlockTransitionTicks() {
        return unlockTransitionTicks;
    }

    public static float getUnlockTransitionProgress(float partialTick) {
        if (unlockTransitionTicks <= 0) {
            return 1.0F;
        }
        float remaining = Math.max(0.0F, (float) unlockTransitionTicks - partialTick);
        float progress = 1.0F - (remaining / (float) UNLOCK_TRANSITION_DURATION);
        return Mth.clamp(progress, 0.0F, 1.0F);
    }

    public static void clear() {
        activeZone = null;
        lastUnlockedZone = null;
        unlockTransitionTicks = 0;
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
    }

    public static void resetToDefaults() {
        activeZone = null;
        lastUnlockedZone = null;
        unlockTransitionTicks = 0;
        hudVisible = true;
        debugOverlayVisible = false;
        outlineVisible = false;
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
    }

    /**
     * Checks if a candidate section origin is within the active Arena's renderable
     * shape footprint.
     */
    public static boolean isSectionInArenaViewDistance(BlockPos sectionOrigin, int fallbackViewDistance) {
        ArenaZone zone = activeZone;
        if (zone == null) {
            return false;
        }
        int sectionX = SectionPos.blockToSectionCoord(sectionOrigin.getX());
        int sectionZ = SectionPos.blockToSectionCoord(sectionOrigin.getZ());
        return zone.containsRenderableChunk(sectionX, sectionZ);
    }

    /**
     * Checks if a section coordinate is within the active arena's full tracked shape AND within
     * the camera-relative {@code ViewArea} capacity {@code maxView} (preventing modulo wraparound
     * glitches without culling chunks under the player's feet on the arena rim when {@code RD < trackR}).
     */
    public static boolean isSectionWithinArenaView(
            ArenaZone zone,
            int camSectionX,
            int camSectionZ,
            int sectionX,
            int sectionZ,
            int maxView
    ) {
        if (zone == null || maxView < 0) {
            return false;
        }
        if (Math.abs(sectionX - camSectionX) > maxView || Math.abs(sectionZ - camSectionZ) > maxView) {
            return false;
        }
        return ArenaChunkTrackingView.contains(
                zone.centerChunkX(),
                zone.centerChunkZ(),
                zone.chunkTrackingRadiusX(),
                zone.chunkTrackingRadiusZ(),
                zone.shape(),
                sectionX,
                sectionZ,
                false
        );
    }

    /**
     * Checks if a chunk coordinate (chunkX, chunkZ) and Y origin are within the active
     * Arena's bounds (used by Sodium's OcclusionCuller).
     */
    public static boolean isSodiumSectionWithinArena(int chunkX, int chunkZ, int originY, int cameraIntY, float maxDistance) {
        ArenaZone zone = activeZone;
        if (zone == null) {
            return false;
        }
        if (!zone.containsRenderableChunk(chunkX, chunkZ)) {
            return false;
        }
        int dy = Math.abs(originY - cameraIntY);
        float maxVertical = Math.max(maxDistance, (zone.chunkTrackingRadius() * 2 + 2) * 16.0F);
        return dy < maxVertical;
    }
}
