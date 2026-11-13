package com.eldodoron.Scme.client;

import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkTrackingView;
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

    public static void setActiveZone(ArenaZone zone) {
        ArenaZone previous = activeZone;
        activeZone = zone;

        Minecraft mc = Minecraft.getInstance();
        double playerY = (mc != null && mc.player != null) ? mc.player.getY() : 64.0;
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(zone, playerY);
        if (zone == null) {
            com.eldodoron.Scme.client.shader.BayerChunkDissolveController.clear();
        }

        if (mc != null && mc.level != null && mc.levelRenderer != null) {
            if (zone != null) {
                lastUnlockedZone = null;
                unlockTransitionTicks = 0;
                // Ensure the client chunk storage ring-buffer can hold the full arena even if RD is 2
                int currentRd = mc.options != null ? mc.options.getEffectiveRenderDistance() : 12;
                if (currentRd < zone.chunkTrackingRadius()) {
                    mc.level.getChunkSource().updateViewRadius(zone.chunkTrackingRadius());
                }
                // Immediately center the client chunk storage & ViewArea on the arena center
                mc.level.getChunkSource().updateViewCenter(zone.centerChunkX(), zone.centerChunkZ());
                // Wipe occlusion graph on lock only when zone transitions from null or arena ID changes
                if (previous == null || !previous.id().equals(zone.id())) {
                    mc.levelRenderer.needsUpdate();
                }
            } else if (previous != null && mc.player != null) {
                // Re-center on the player's actual chunk position when unlocking
                mc.level.getChunkSource().updateViewCenter(mc.player.chunkPosition().x, mc.player.chunkPosition().z);
                ArenaDebugRecorder.onArenaReleased(previous);
                lastUnlockedZone = previous;
                unlockTransitionTicks = UNLOCK_TRANSITION_DURATION;
                // NOTE: DO NOT call mc.levelRenderer.needsUpdate() on unlock!
                // Calling needsUpdate() here wipes the client occlusion graph and forces an expensive BFS rebuild (750ms freeze).
                // Incoming chunks already update visibility incrementally via ClientLevel.onChunkLoaded(chunkPos).
            }
        }
    }

    public static void onClientTick() {
        if (unlockTransitionTicks > 0) {
            unlockTransitionTicks--;
            if (unlockTransitionTicks == 0) {
                lastUnlockedZone = null;
            }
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
        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.clear();
    }

    public static void resetToDefaults() {
        activeZone = null;
        lastUnlockedZone = null;
        unlockTransitionTicks = 0;
        hudVisible = true;
        debugOverlayVisible = false;
        outlineVisible = false;
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.clear();
    }

    /**
     * Checks if a candidate section origin is within the active Arena's cylindrical
     * ChunkTrackingView footprint (used by Vanilla's SectionOcclusionGraph).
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
