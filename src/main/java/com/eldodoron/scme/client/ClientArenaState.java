package com.eldodoron.scme.client;

import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.client.ScmeClientArenaEvent;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaChunkTrackingView;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.DismissedArenaEntry;
import com.eldodoron.scme.core.WaveLoadingController;
import com.eldodoron.scme.network.ModNetwork;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.common.NeoForge;

import java.util.ArrayList;
import java.util.List;

/**
 * Holds the client-side synchronized {@link ArenaZone} state and provides
 * fast, allocation-free helper methods for Vanilla and Sodium rendering Mixins.
 */
public final class ClientArenaState {

    public static final int UNLOCK_TRANSITION_DURATION = 16;
    public static final int LOCK_TRANSITION_BUFFER_TICKS = 4;
    public static final int MAX_LOCK_TRANSITION_CACHE_RADIUS = 48;

    private static volatile ArenaZone activeZone = null;
    private static volatile ArenaZone lastUnlockedZone = null;
    private static volatile ReleaseReason lastReleaseReason = ReleaseReason.UNKNOWN;
    private static volatile int unlockTransitionTicks = 0;
    private static volatile int lockTransitionTicks = 0;
    private static volatile int lockTransitionDuration = 0;
    private static volatile int lockEntryCacheRadius = 0;
    private static volatile boolean hudVisible = true;
    private static volatile boolean debugOverlayVisible = false;
    private static volatile boolean outlineVisible = false;
    private static volatile List<DismissedArenaEntry> dismissedArenas = List.of();
    private static final ThreadLocal<Integer> INTERNAL_CHUNK_CACHE_RESIZE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private ClientArenaState() {
    }

    public static ArenaZone getActiveZone() {
        return activeZone;
    }

    public static boolean isActive() {
        return activeZone != null;
    }

    public static boolean isDeveloperToolsEnabled() {
        return ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.ENABLE_DEVELOPER_TOOLS.get();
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

    public static boolean isSmoothChunkTransitionsEnabled() {
        return WaveLoadingController.isSmoothTransitionsEnabled();
    }

    /**
     * Computes the client lock-transition duration (in ticks) needed to cover the server's
     * ring-by-ring entry shrink wave plus a small network jitter buffer.
     * Returns {@code 0} if {@code effectiveRenderDistance <= stopRadius} (no outer chunks to peel away).
     */
    public static int computeLockTransitionDuration(
            ArenaZone zone,
            int playerChunkX,
            int playerChunkZ,
            int effectiveRenderDistance
    ) {
        if (zone == null) {
            return 0;
        }
        int stopRadius = WaveLoadingController.computeEntryStopRadius(zone, playerChunkX, playerChunkZ);
        if (effectiveRenderDistance <= stopRadius) {
            return 0;
        }
        int steps = effectiveRenderDistance - stopRadius;
        return Math.max(6, steps + LOCK_TRANSITION_BUFFER_TICKS);
    }

    /**
     * Computes the temporary {@code ClientChunkCache} ring-buffer radius needed during an entry
     * shrink transition so outer chunks centered around {@code (playerChunkX, playerChunkZ)} stay
     * {@code inRange} after the view center shifts to {@code zone.centerChunk()}.
     */
    public static int computeLockTransitionCacheRadius(
            ArenaZone zone,
            int playerChunkX,
            int playerChunkZ,
            int effectiveRenderDistance
    ) {
        if (zone == null) {
            return Math.max(2, effectiveRenderDistance);
        }
        int offset = Math.max(
                Math.abs(playerChunkX - zone.centerChunkX()),
                Math.abs(playerChunkZ - zone.centerChunkZ())
        );
        return Math.min(
                MAX_LOCK_TRANSITION_CACHE_RADIUS,
                Math.max(zone.chunkTrackingRadius(), effectiveRenderDistance + offset)
        );
    }

    /**
     * Starts or resets the client-side entry shrink transition metadata for {@code zone}.
     */
    public static void beginLockTransition(
            ArenaZone zone,
            int playerChunkX,
            int playerChunkZ,
            int effectiveRenderDistance
    ) {
        if (zone == null || !isSmoothChunkTransitionsEnabled()) {
            lockTransitionDuration = 0;
            lockTransitionTicks = 0;
            lockEntryCacheRadius = 0;
            return;
        }
        int duration = computeLockTransitionDuration(zone, playerChunkX, playerChunkZ, effectiveRenderDistance);
        if (duration <= 0) {
            lockTransitionDuration = 0;
            lockTransitionTicks = 0;
            lockEntryCacheRadius = 0;
            return;
        }
        lockTransitionDuration = duration;
        lockTransitionTicks = duration;
        lockEntryCacheRadius = computeLockTransitionCacheRadius(zone, playerChunkX, playerChunkZ, effectiveRenderDistance);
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
        return computeClientChunkCacheRadius(
                requestedRadius,
                serverBaseRadius,
                effectiveRenderDistance,
                zone,
                unlockTransitionActive,
                0
        );
    }

    /**
     * Overload of {@link #computeClientChunkCacheRadius(int, int, int, ArenaZone, boolean)} that also
     * preserves outer-ring storage capacity during an active entry shrink transition.
     */
    public static int computeClientChunkCacheRadius(
            int requestedRadius,
            int serverBaseRadius,
            int effectiveRenderDistance,
            ArenaZone zone,
            boolean unlockTransitionActive,
            int lockTransitionCacheRadius
    ) {
        int baseline = Math.max(requestedRadius, serverBaseRadius);
        if (zone != null) {
            int required = Math.max(baseline, Math.max(effectiveRenderDistance, zone.chunkTrackingRadius()));
            if (lockTransitionCacheRadius > 0) {
                required = Math.max(required, lockTransitionCacheRadius);
            }
            return required;
        }
        if (unlockTransitionActive) {
            return Math.max(baseline, effectiveRenderDistance);
        }
        return baseline;
    }

    private static void updateClientChunkCacheRadius(Minecraft mc, int radius) {
        runWithInternalChunkCacheResize(() -> mc.level.getChunkSource().updateViewRadius(radius));
    }

    public static ReleaseReason getLastReleaseReason() {
        return lastReleaseReason;
    }

    public static void setActiveZone(ArenaZone zone) {
        setActiveZone(zone, ReleaseReason.UNKNOWN);
    }

    public static void setActiveZone(ArenaZone zone, ReleaseReason releaseReason) {
        Minecraft mc = null;
        try {
            mc = Minecraft.getInstance();
        } catch (Throwable ignored) {
            // Headless unit-test environment without Minecraft client bootstrap
        }
        if (zone != null && mc != null && mc.level != null && !zone.dimensionId().equals(mc.level.dimension().location())) {
            clear();
            return;
        }
        ArenaZone previous = activeZone;
        ArenaZone previousUnlocked = lastUnlockedZone;
        ReleaseReason effectiveReason = releaseReason != null ? releaseReason : ReleaseReason.UNKNOWN;
        activeZone = zone;
        if (zone == null) {
            lastReleaseReason = effectiveReason;
        }

        boolean sameDimension = mc == null
                || (mc.level != null && mc.player != null && previous != null && previous.dimensionId().equals(mc.level.dimension().location()));
        double playerY = (mc != null && mc.player != null) ? mc.player.getY() : 64.0;
        com.eldodoron.scme.client.shader.ScmeShaderIntegration.updateFromZone(zone, playerY);
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.onArenaZoneChanged(
                previous, zone, previous != null && zone == null && sameDimension
        );

        if (zone != null) {
            lastUnlockedZone = null;
            unlockTransitionTicks = 0;
            if (previous == null || !previous.id().equals(zone.id())) {
                if (mc != null && mc.player != null && mc.level != null && mc.options != null) {
                    beginLockTransition(
                            zone,
                            mc.player.chunkPosition().x,
                            mc.player.chunkPosition().z,
                            mc.options.getEffectiveRenderDistance()
                    );
                } else {
                    lockTransitionTicks = 0;
                    lockTransitionDuration = 0;
                    lockEntryCacheRadius = 0;
                }
            }
        } else if (previous != null) {
            lockTransitionTicks = 0;
            lockTransitionDuration = 0;
            lockEntryCacheRadius = 0;
            if (sameDimension && isSmoothChunkTransitionsEnabled()) {
                lastUnlockedZone = previous;
                unlockTransitionTicks = UNLOCK_TRANSITION_DURATION;
            } else {
                lastUnlockedZone = null;
                unlockTransitionTicks = 0;
            }
        }

        if (mc != null && mc.level != null && mc.levelRenderer != null) {
            if (zone != null) {
                int targetCacheRadius = Math.max(zone.chunkTrackingRadius(), lockEntryCacheRadius);
                int prevRadius = previous != null
                        ? previous.chunkTrackingRadius()
                        : (previousUnlocked != null ? previousUnlocked.chunkTrackingRadius() : 0);
                if (ModNetwork.shouldRecenterBeforeCacheResize(prevRadius, targetCacheRadius)) {
                    mc.level.getChunkSource().updateViewCenter(zone.centerChunkX(), zone.centerChunkZ());
                    updateClientChunkCacheRadius(mc, targetCacheRadius);
                } else {
                    updateClientChunkCacheRadius(mc, targetCacheRadius);
                    mc.level.getChunkSource().updateViewCenter(zone.centerChunkX(), zone.centerChunkZ());
                }
                if (previous == null || !previous.id().equals(zone.id())) {
                    mc.levelRenderer.needsUpdate();
                    ArenaDebugRecorder.onArenaActivated(zone);
                }
            } else if (previous != null && mc.player != null) {
                mc.level.getChunkSource().updateViewCenter(mc.player.chunkPosition().x, mc.player.chunkPosition().z);
                if (!isSmoothChunkTransitionsEnabled() && mc.options != null) {
                    updateClientChunkCacheRadius(mc, mc.options.getEffectiveRenderDistance());
                }
                ArenaDebugRecorder.onArenaReleased(previous);
            }
        }

        // Fire ScmeClientArenaEvent lifecycle notifications
        if (previous == null && zone != null) {
            NeoForge.EVENT_BUS.post(new ScmeClientArenaEvent.LockChanged(null, zone, ReleaseReason.UNKNOWN));
        } else if (previous != null && zone == null) {
            NeoForge.EVENT_BUS.post(new ScmeClientArenaEvent.LockChanged(previous, null, effectiveReason));
        } else if (previous != null && zone != null) {
            if (!previous.id().equals(zone.id())) {
                NeoForge.EVENT_BUS.post(new ScmeClientArenaEvent.LockChanged(previous, zone, ReleaseReason.UNKNOWN));
            } else if (!previous.equals(zone)) {
                NeoForge.EVENT_BUS.post(new ScmeClientArenaEvent.Updated(previous, zone));
            }
        }
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.isPaused()) {
            return;
        }
        if (lockTransitionTicks > 0) {
            if (!isSmoothChunkTransitionsEnabled()) {
                lockTransitionTicks = 0;
            } else {
                lockTransitionTicks--;
            }
            if (lockTransitionTicks == 0) {
                int prevCacheRadius = lockEntryCacheRadius;
                lockEntryCacheRadius = 0;
                lockTransitionDuration = 0;
                if (activeZone != null && mc != null && mc.level != null && mc.options != null
                        && prevCacheRadius > Math.max(mc.options.getEffectiveRenderDistance(), activeZone.chunkTrackingRadius())) {
                    updateClientChunkCacheRadius(mc, activeZone.chunkTrackingRadius());
                }
            }
        }
        if (unlockTransitionTicks > 0) {
            if (!isSmoothChunkTransitionsEnabled()) {
                unlockTransitionTicks = 0;
            } else {
                unlockTransitionTicks--;
            }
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

    public static boolean isLockTransitionActive() {
        return activeZone != null && lockTransitionTicks > 0 && lockTransitionDuration > 0;
    }

    public static int getLockTransitionTicks() {
        return lockTransitionTicks;
    }

    public static int getLockTransitionDuration() {
        return lockTransitionDuration;
    }

    public static int getLockEntryCacheRadius() {
        return isLockTransitionActive() ? lockEntryCacheRadius : 0;
    }

    public static float getLockTransitionProgress(float partialTick) {
        if (lockTransitionTicks <= 0 || lockTransitionDuration <= 0) {
            return 1.0F;
        }
        float remaining = Math.max(0.0F, (float) lockTransitionTicks - partialTick);
        float progress = 1.0F - (remaining / (float) lockTransitionDuration);
        return Mth.clamp(progress, 0.0F, 1.0F);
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
        lockTransitionTicks = 0;
        lockTransitionDuration = 0;
        lockEntryCacheRadius = 0;
        com.eldodoron.scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.onArenaZoneChanged(null, null, false);
    }

    public static void resetToDefaults() {
        activeZone = null;
        lastUnlockedZone = null;
        unlockTransitionTicks = 0;
        lockTransitionTicks = 0;
        lockTransitionDuration = 0;
        lockEntryCacheRadius = 0;
        hudVisible = true;
        debugOverlayVisible = false;
        outlineVisible = false;
        dismissedArenas = List.of();
        com.eldodoron.scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.onArenaZoneChanged(null, null, false);
    }

    public static List<DismissedArenaEntry> getDismissedArenas() {
        return dismissedArenas;
    }

    public static void setDismissedArenas(List<DismissedArenaEntry> entries) {
        dismissedArenas = entries != null ? List.copyOf(entries) : List.of();
    }

    public static boolean isDismissedLocally(String dimensionId, String zoneId) {
        String key = DismissedArenaEntry.instanceKey(dimensionId, zoneId);
        if (key.isEmpty()) {
            return false;
        }
        for (DismissedArenaEntry entry : dismissedArenas) {
            if (entry.key().equals(key)) {
                return true;
            }
        }
        return false;
    }

    public static void addDismissedArenaLocal(DismissedArenaEntry entry) {
        if (entry == null || entry.key().isEmpty()) {
            return;
        }
        List<DismissedArenaEntry> current = dismissedArenas;
        List<DismissedArenaEntry> updated = new ArrayList<>(current.size() + 1);
        for (DismissedArenaEntry existing : current) {
            if (!existing.key().equals(entry.key())) {
                updated.add(existing);
            }
        }
        updated.add(entry);
        dismissedArenas = List.copyOf(updated);
    }

    public static void removeDismissedArenaLocal(String dimensionId, String zoneId) {
        String key = DismissedArenaEntry.instanceKey(dimensionId, zoneId);
        if (key.isEmpty()) {
            return;
        }
        List<DismissedArenaEntry> current = dismissedArenas;
        List<DismissedArenaEntry> updated = new ArrayList<>(current.size());
        boolean changed = false;
        for (DismissedArenaEntry existing : current) {
            if (existing.key().equals(key)) {
                changed = true;
            } else {
                updated.add(existing);
            }
        }
        if (changed) {
            dismissedArenas = List.copyOf(updated);
        }
    }

    public static void clearDismissedArenas() {
        dismissedArenas = List.of();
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
