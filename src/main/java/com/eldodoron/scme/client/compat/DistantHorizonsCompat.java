package com.eldodoron.scme.client.compat;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.fml.ModList;

/**
 * Classloading-safe facade for optional Distant Horizons integration.
 * <p>
 * Contains zero direct imports from {@code com.seibel.distanthorizons.*}, so SCME runs cleanly
 * even when Distant Horizons is not installed.
 */
public final class DistantHorizonsCompat {

    public static final int PERIODIC_SYNC_INTERVAL_TICKS = 20;
    public static final int SODIUM_SETTLE_BUFFER_TICKS = 8;
    public static final int EXIT_PUSHBACK_SAFETY_LAG_CHUNKS = 3;
    public static final int EXIT_PUSHBACK_STALL_TICKS = 60;
    public static final int EXIT_PUSHBACK_MAX_TICKS = 300;
    public static final int EXIT_PUSHBACK_PROBE_INTERVAL_TICKS = 2;
    public static final float EXIT_PUSHBACK_MAX_OVERDRAW = 0.85F;
    public static final float FORWARD_ARC_DOT_THRESHOLD = -0.25F;
    public static final float SHADER_DH_FAR_OVERRIDE_BLOCKS = 1.0F;

    private static final BlockPos.MutableBlockPos SCRATCH_PROBE_POS = new BlockPos.MutableBlockPos();

    static final ExitPushbackController EXIT_PUSHBACK = new ExitPushbackController();

    private static volatile boolean initialized = false;
    private static volatile boolean dhLoaded = false;
    private static volatile boolean dhApiReady = false;
    private static volatile String dhApiVersion = "N/A";
    private static volatile boolean dhDisablingVanillaFog = false;
    private static volatile boolean dhVanillaFogOverrideActive = false;
    private static volatile boolean dhRenderingOverrideActive = false;
    private static volatile boolean dhOverdrawOverrideActive = false;
    private static volatile boolean dhVanillaFadeOverrideActive = false;
    private static volatile boolean dhDitherFadeOverrideActive = false;
    private static volatile boolean lastLodFrameCanceled = false;
    private static volatile int lastCapturedDhFogColorRgb = -1;
    private static int periodicSyncTickCounter = 0;
    private static boolean lastTickSuppressState = false;
    private static boolean lastTickAdjustVisibleState = false;

    private DistantHorizonsCompat() {
    }

    /**
     * Detects Distant Horizons at client startup and registers the version-safe bridge if present.
     */
    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        boolean modLoaded = false;
        try {
            modLoaded = ModList.get() != null && ModList.get().isLoaded("distanthorizons");
        } catch (Throwable ignored) {
        }
        if (!modLoaded) {
            dhLoaded = false;
            return;
        }
        dhLoaded = true;
        try {
            DistantHorizonsBridge.register();
        } catch (Throwable t) {
            Scme.LOGGER.warn("[SCME] Failed to initialize Distant Horizons compatibility bridge; disabling DH integration", t);
            dhLoaded = false;
            dhApiReady = false;
        }
    }

    public static boolean isHideLodsInArenaEnabled() {
        return ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.get();
    }

    /**
     * Returns {@code true} only while locked in an active arena and configured to hide DH LODs.
     * Immediately returns {@code false} upon unlock (including during unlock transitions) so DH LODs
     * resume right away while real chunks wave-load back in.
     */
    public static boolean shouldSuppressDhLods() {
        return shouldSuppressDhLods(ClientArenaState.isActive(), isHideLodsInArenaEnabled());
    }

    public static boolean shouldSuppressDhLods(boolean arenaActive, boolean hideLodsConfig) {
        return arenaActive && hideLodsConfig;
    }

    /**
     * Returns {@code true} while locked in an active arena and keeping DH LODs visible, OR while
     * progressively pushing DH LODs back during an arena exit transition so incoming chunks render
     * on top of solid LODs with no transparency holes.
     */
    public static boolean shouldAdjustVisibleDhLods() {
        return shouldAdjustVisibleDhLods(
                ClientArenaState.isActive(),
                isHideLodsInArenaEnabled(),
                EXIT_PUSHBACK.isActive()
        );
    }

    public static boolean shouldAdjustVisibleDhLods(boolean arenaActive, boolean hideLodsConfig) {
        return shouldAdjustVisibleDhLods(arenaActive, hideLodsConfig, false);
    }

    public static boolean shouldAdjustVisibleDhLods(
            boolean arenaActive,
            boolean hideLodsConfig,
            boolean exitPushbackActive
    ) {
        return (arenaActive && !hideLodsConfig) || (!arenaActive && exitPushbackActive);
    }

    /**
     * Computes the {@code far} uniform override for Iris's {@code IrisLodRenderProgram} so shaderpack
     * {@code dh_terrain} / {@code dh_water} near-LOD dither cutoffs do not carve transparent rings
     * around smaller locked arenas, or {@code -1.0F} when Iris's normal {@code far} should be used.
     */
    public static float computeShaderDhFarOverride(float vanillaFarBlocks) {
        return computeShaderDhFarOverride(
                ClientArenaState.isActive(),
                isHideLodsInArenaEnabled(),
                EXIT_PUSHBACK.isActive(),
                EXIT_PUSHBACK.getTargetOverdraw(),
                vanillaFarBlocks
        );
    }

    public static float computeShaderDhFarOverride(
            boolean arenaActive,
            boolean hideLodsConfig,
            boolean exitPushbackActive,
            float exitPushbackOverdraw,
            float vanillaFarBlocks
    ) {
        if (!shouldAdjustVisibleDhLods(arenaActive, hideLodsConfig, exitPushbackActive)) {
            return -1.0F;
        }
        if (arenaActive) {
            return SHADER_DH_FAR_OVERRIDE_BLOCKS;
        }
        float clampedOverdraw = Math.clamp(exitPushbackOverdraw, 0.0F, 1.0F);
        return Math.max(
                SHADER_DH_FAR_OVERRIDE_BLOCKS,
                Math.max(SHADER_DH_FAR_OVERRIDE_BLOCKS, vanillaFarBlocks) * clampedOverdraw
        );
    }

    /**
     * Handles arena lock/unlock transitions for DH overrides:
     * <ul>
     *     <li>On same-dimension unlock when DH is loaded, starts progressive LOD pushback with the
     *     8-tick Sodium settle buffer rather than snapping DH's near-clip plane outward immediately.</li>
     *     <li>On lock, re-entry, clear, or dimension change, cancels any pending exit pushback.</li>
     * </ul>
     */
    public static void onArenaZoneChanged(ArenaZone previous, ArenaZone next, boolean sameDimensionOnUnlock) {
        if (next != null || !sameDimensionOnUnlock) {
            EXIT_PUSHBACK.cancel();
        } else if (previous != null && dhLoaded) {
            EXIT_PUSHBACK.start();
        }
        syncState();
    }

    /**
     * Returns {@code true} when Distant Horizons is active, LODs remain visible inside the arena,
     * and DH is configured to disable vanilla fog — signaling SCME to preserve DH's disabled fog
     * bounds so no vanilla fog seam appears between real chunks and distant LODs.
     */
    public static boolean shouldPreserveDhDisabledVanillaFog() {
        return shouldPreserveDhDisabledVanillaFog(dhLoaded, dhApiReady, isHideLodsInArenaEnabled(), dhDisablingVanillaFog);
    }

    public static boolean shouldPreserveDhDisabledVanillaFog(
            boolean isDhLoaded,
            boolean isApiReady,
            boolean hideLodsConfig,
            boolean isDhDisablingVanillaFog
    ) {
        return isDhLoaded && isApiReady && !hideLodsConfig && isDhDisablingVanillaFog;
    }

    /**
     * Resolves terrain fog start/end bounds inside an arena when Distant Horizons may have pushed
     * vanilla fog far away to prevent a seam before LOD terrain.
     */
    public static float[] resolveArenaTerrainFogBounds(
            float currentStart,
            float currentEnd,
            float arenaStart,
            float arenaEnd,
            boolean preserveDhDisabledVanillaFog
    ) {
        float[] out = new float[2];
        resolveArenaTerrainFogBounds(currentStart, currentEnd, arenaStart, arenaEnd, preserveDhDisabledVanillaFog, out);
        return out;
    }

    public static void resolveArenaTerrainFogBounds(
            float currentStart,
            float currentEnd,
            float arenaStart,
            float arenaEnd,
            boolean preserveDhDisabledVanillaFog,
            float[] out
    ) {
        if (preserveDhDisabledVanillaFog) {
            float resolvedStart = Math.max(currentStart, arenaStart);
            float resolvedEnd = Math.max(currentEnd, arenaEnd);
            if (resolvedEnd < resolvedStart) {
                resolvedEnd = resolvedStart;
            }
            out[0] = resolvedStart;
            out[1] = resolvedEnd;
            return;
        }
        out[0] = arenaStart;
        out[1] = arenaEnd;
    }

    static boolean shouldSyncOnPeriodicTick(
            boolean currentSuppress,
            boolean previousSuppress,
            int tickCounter,
            int intervalTicks
    ) {
        return shouldSyncOnPeriodicTick(currentSuppress, previousSuppress, false, false, tickCounter, intervalTicks);
    }

    static boolean shouldSyncOnPeriodicTick(
            boolean currentSuppress,
            boolean previousSuppress,
            boolean currentAdjustVisible,
            boolean previousAdjustVisible,
            int tickCounter,
            int intervalTicks
    ) {
        return currentSuppress != previousSuppress
                || currentAdjustVisible != previousAdjustVisible
                || tickCounter >= intervalTicks;
    }

    /**
     * Drives exit-transition LOD pushback (probing every 2 ticks with an 8-tick Sodium settle buffer)
     * and throttles steady-state DH config verification to once per second (every 20 ticks).
     */
    public static void onClientTick() {
        if (!dhLoaded) {
            return;
        }
        if (ClientArenaState.isActive() && EXIT_PUSHBACK.isActive()) {
            EXIT_PUSHBACK.cancel();
        }
        if (EXIT_PUSHBACK.isActive()) {
            Minecraft mc = Minecraft.getInstance();
            if (mc == null || mc.level == null || mc.player == null || mc.options == null) {
                EXIT_PUSHBACK.cancel();
                syncState();
                return;
            }
            if (mc.isPaused()) {
                return;
            }
            int effectiveRd = Math.max(2, mc.options.getEffectiveRenderDistance());
            int rawRadius = EXIT_PUSHBACK.getLastProbedRadius();
            if (EXIT_PUSHBACK.shouldProbeThisTick()) {
                ClientChunkCache chunkSource = mc.level.getChunkSource();
                float cameraYawDeg = mc.gameRenderer != null && mc.gameRenderer.getMainCamera() != null
                        ? mc.gameRenderer.getMainCamera().getYRot()
                        : mc.player.getYRot();
                rawRadius = ExitPushbackController.probeLiveSurfaceRadius(
                        mc.level,
                        chunkSource,
                        mc.levelRenderer,
                        mc.player.chunkPosition().x,
                        mc.player.chunkPosition().z,
                        effectiveRd,
                        cameraYawDeg
                );
                EXIT_PUSHBACK.setLastProbedRadius(rawRadius);
            }
            int renderedSections = mc.levelRenderer != null ? mc.levelRenderer.countRenderedSections() : -1;
            boolean pushbackSteppedOrCompleted = EXIT_PUSHBACK.tick(rawRadius, effectiveRd, renderedSections);
            if (pushbackSteppedOrCompleted) {
                syncState();
                return;
            }
        }
        boolean suppress = shouldSuppressDhLods();
        boolean adjustVisible = shouldAdjustVisibleDhLods();
        periodicSyncTickCounter++;
        if (shouldSyncOnPeriodicTick(
                suppress, lastTickSuppressState,
                adjustVisible, lastTickAdjustVisibleState,
                periodicSyncTickCounter, PERIODIC_SYNC_INTERVAL_TICKS)) {
            lastTickSuppressState = suppress;
            lastTickAdjustVisibleState = adjustVisible;
            periodicSyncTickCounter = 0;
            syncState();
        }
    }

    /**
     * Synchronizes DH's API override states with the current arena lock, exit pushback, and config toggle.
     */
    public static void syncState() {
        if (!dhLoaded) {
            return;
        }
        boolean suppress = shouldSuppressDhLods();
        boolean adjustVisible = shouldAdjustVisibleDhLods();
        float desiredOverdraw = ClientArenaState.isActive() ? 0.0F : EXIT_PUSHBACK.getTargetOverdraw();
        lastTickSuppressState = suppress;
        lastTickAdjustVisibleState = adjustVisible;
        periodicSyncTickCounter = 0;
        try {
            DistantHorizonsBridge.syncAllOverrides(suppress, adjustVisible, desiredOverdraw);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Clears transient state and restores DH's user-configured settings on logout.
     */
    public static void clearState() {
        EXIT_PUSHBACK.cancel();
        lastLodFrameCanceled = false;
        periodicSyncTickCounter = 0;
        lastTickSuppressState = false;
        lastTickAdjustVisibleState = false;
        if (!dhLoaded) {
            return;
        }
        try {
            DistantHorizonsBridge.syncAllOverrides(false, false, 0.0F);
        } catch (Throwable ignored) {
        }
    }

    public static boolean isLoaded() {
        return dhLoaded;
    }

    public static boolean isApiReady() {
        return dhApiReady;
    }

    public static String getApiVersion() {
        return dhApiVersion;
    }

    public static boolean isDhDisablingVanillaFog() {
        return dhDisablingVanillaFog;
    }

    public static boolean isVanillaFogOverrideActive() {
        return dhVanillaFogOverrideActive;
    }

    public static boolean isRenderingOverrideActive() {
        return dhRenderingOverrideActive;
    }

    public static boolean isOverdrawOverrideActive() {
        return dhOverdrawOverrideActive;
    }

    public static boolean isVanillaFadeOverrideActive() {
        return dhVanillaFadeOverrideActive;
    }

    public static boolean isDitherFadeOverrideActive() {
        return dhDitherFadeOverrideActive;
    }

    public static boolean isExitPushbackActive() {
        return EXIT_PUSHBACK.isActive();
    }

    public static int getExitPushbackSettledChunks() {
        return EXIT_PUSHBACK.getSettledRadiusChunks();
    }

    public static int getExitPushbackRawCompiledChunks() {
        return EXIT_PUSHBACK.getLastProbedRadius();
    }

    public static float getExitPushbackTargetOverdraw() {
        return EXIT_PUSHBACK.getTargetOverdraw();
    }

    public static boolean wasLastLodFrameCanceled() {
        return lastLodFrameCanceled;
    }

    public static int getLastCapturedDhFogColorRgb() {
        return lastCapturedDhFogColorRgb;
    }

    static void markApiReady(boolean ready) {
        dhApiReady = ready;
    }

    static void setApiVersion(String version) {
        dhApiVersion = (version != null && !version.isBlank()) ? version : "N/A";
    }

    static void recordVanillaFogState(boolean disablingVanillaFog, boolean overrideActive) {
        dhDisablingVanillaFog = disablingVanillaFog;
        dhVanillaFogOverrideActive = overrideActive;
    }

    static void recordOverrideStates(
            boolean renderingOverrideActive,
            boolean overdrawOverrideActive,
            boolean vanillaFadeOverrideActive,
            boolean ditherFadeOverrideActive
    ) {
        dhRenderingOverrideActive = renderingOverrideActive;
        dhOverdrawOverrideActive = overdrawOverrideActive;
        dhVanillaFadeOverrideActive = vanillaFadeOverrideActive;
        dhDitherFadeOverrideActive = ditherFadeOverrideActive;
    }

    static void recordLodFrameCanceled(boolean canceled) {
        lastLodFrameCanceled = canceled;
    }

    static void recordCapturedDhFogColor(int rgb) {
        lastCapturedDhFogColorRgb = rgb & 0xFFFFFF;
    }

    static void resetForTest() {
        EXIT_PUSHBACK.cancel();
        initialized = false;
        dhLoaded = false;
        dhApiReady = false;
        dhApiVersion = "N/A";
        dhDisablingVanillaFog = false;
        dhVanillaFogOverrideActive = false;
        dhRenderingOverrideActive = false;
        dhOverdrawOverrideActive = false;
        dhVanillaFadeOverrideActive = false;
        dhDitherFadeOverrideActive = false;
        lastLodFrameCanceled = false;
        lastCapturedDhFogColorRgb = -1;
        periodicSyncTickCounter = 0;
        lastTickSuppressState = false;
        lastTickAdjustVisibleState = false;
    }

    @FunctionalInterface
    interface ChunkPresenceProbe {
        boolean isLoaded(int chunkX, int chunkZ);
    }

    @FunctionalInterface
    interface ChunkMeshProbe {
        boolean isReady(int chunkX, int chunkZ, boolean requireCompiledMesh);
    }

    /**
     * Tracks progressive DH overdraw pushback after exiting an arena, using an 8-direction
     * circular probe (RAM chunks in all directions + compiled surface meshes in the camera's
     * forward ~210-degree arc) delayed through a fixed 8-tick FIFO settle buffer for Sodium
     * mesh compilation, a 3-second stall timeout ({@link #EXIT_PUSHBACK_STALL_TICKS}), and a
     * 15-second hard ceiling ({@link #EXIT_PUSHBACK_MAX_TICKS}). Zero per-tick heap allocations.
     */
    static final class ExitPushbackController {

        private static final double INV_SQRT_2 = 0.70710678D;
        private static final float INV_SQRT_2_F = 0.70710678F;
        private static final float SYNC_STEP_EPSILON = 0.02F;

        private volatile boolean active = false;
        private final int[] radiusHistory = new int[SODIUM_SETTLE_BUFFER_TICKS];
        private int historyIndex = 0;
        private int elapsedTicks = 0;
        private int lastProbedRadius = 0;
        private int bestObservedRadius = 0;
        private int lastObservedSections = -1;
        private int ticksSinceProgress = 0;
        private volatile int settledRadiusChunks = 0;
        private volatile float targetOverdraw = 0.0F;
        private float lastSyncedOverdraw = 0.0F;

        synchronized void start() {
            active = true;
            for (int i = 0; i < radiusHistory.length; i++) {
                radiusHistory[i] = 0;
            }
            historyIndex = 0;
            elapsedTicks = 0;
            lastProbedRadius = 0;
            bestObservedRadius = 0;
            lastObservedSections = -1;
            ticksSinceProgress = 0;
            settledRadiusChunks = 0;
            targetOverdraw = 0.0F;
            lastSyncedOverdraw = 0.0F;
        }

        synchronized void cancel() {
            active = false;
            elapsedTicks = 0;
            lastProbedRadius = 0;
            bestObservedRadius = 0;
            lastObservedSections = -1;
            ticksSinceProgress = 0;
            settledRadiusChunks = 0;
            targetOverdraw = 0.0F;
            lastSyncedOverdraw = 0.0F;
        }

        /**
         * Probes concentric rings {@code r = 1..maxRadius} using 4 cardinal and 4 diagonal points
         * scaled by {@code 1/sqrt(2)} (strictly inside Minecraft's circular tracking disk) and
         * returns the largest contiguous radius {@code r - 1} where all 8 probes are loaded.
         */
        static int probeLoadedChunkRadius(
                int centerChunkX,
                int centerChunkZ,
                int maxRadius,
                ChunkPresenceProbe probe
        ) {
            if (maxRadius <= 0 || probe == null) {
                return 0;
            }
            for (int r = 1; r <= maxRadius; r++) {
                int d = Math.max(1, (int) Math.floor(r * INV_SQRT_2));
                if (!probe.isLoaded(centerChunkX + r, centerChunkZ)
                        || !probe.isLoaded(centerChunkX - r, centerChunkZ)
                        || !probe.isLoaded(centerChunkX, centerChunkZ + r)
                        || !probe.isLoaded(centerChunkX, centerChunkZ - r)
                        || !probe.isLoaded(centerChunkX + d, centerChunkZ + d)
                        || !probe.isLoaded(centerChunkX + d, centerChunkZ - d)
                        || !probe.isLoaded(centerChunkX - d, centerChunkZ + d)
                        || !probe.isLoaded(centerChunkX - d, centerChunkZ - d)) {
                    return r - 1;
                }
            }
            return maxRadius;
        }

        /**
         * Probes the circular chunk radius where RAM chunk packets exist in all 8 directions AND
         * surface meshes are compiled in the camera's forward ~210-degree arc
         * ({@code dot(dir, lookXZ) >= FORWARD_ARC_DOT_THRESHOLD}).
         */
        static int probeCompiledSurfaceRadius(
                int centerChunkX,
                int centerChunkZ,
                int maxRadius,
                float cameraYawDegrees,
                ChunkMeshProbe probe
        ) {
            if (maxRadius <= 0 || probe == null) {
                return 0;
            }
            float yawRad = cameraYawDegrees * Mth.DEG_TO_RAD;
            float lookX = -Mth.sin(yawRad);
            float lookZ = Mth.cos(yawRad);

            boolean reqPosX = lookX >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegX = -lookX >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosZ = lookZ >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegZ = -lookZ >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosXPosZ = ((lookX + lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosXNegZ = ((lookX - lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegXPosZ = ((-lookX + lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegXNegZ = ((-lookX - lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;

            for (int r = 1; r <= maxRadius; r++) {
                int d = Math.max(1, (int) Math.floor(r * INV_SQRT_2));
                if (!probe.isReady(centerChunkX + r, centerChunkZ, reqPosX)
                        || !probe.isReady(centerChunkX - r, centerChunkZ, reqNegX)
                        || !probe.isReady(centerChunkX, centerChunkZ + r, reqPosZ)
                        || !probe.isReady(centerChunkX, centerChunkZ - r, reqNegZ)
                        || !probe.isReady(centerChunkX + d, centerChunkZ + d, reqPosXPosZ)
                        || !probe.isReady(centerChunkX + d, centerChunkZ - d, reqPosXNegZ)
                        || !probe.isReady(centerChunkX - d, centerChunkZ + d, reqNegXPosZ)
                        || !probe.isReady(centerChunkX - d, centerChunkZ - d, reqNegXNegZ)) {
                    return r - 1;
                }
            }
            return maxRadius;
        }

        /**
         * Allocation-free live client probe checking chunk packet presence in all 8 directions and
         * {@link LevelRenderer#isSectionCompiled(BlockPos)} at {@link Heightmap.Types#WORLD_SURFACE}
         * in the forward ~210-degree view arc. Must run on the main client thread.
         */
        static int probeLiveSurfaceRadius(
                ClientLevel level,
                ClientChunkCache chunkSource,
                LevelRenderer levelRenderer,
                int centerChunkX,
                int centerChunkZ,
                int maxRadius,
                float cameraYawDegrees
        ) {
            if (maxRadius <= 0 || chunkSource == null) {
                return 0;
            }
            float yawRad = cameraYawDegrees * Mth.DEG_TO_RAD;
            float lookX = -Mth.sin(yawRad);
            float lookZ = Mth.cos(yawRad);

            boolean reqPosX = lookX >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegX = -lookX >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosZ = lookZ >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegZ = -lookZ >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosXPosZ = ((lookX + lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqPosXNegZ = ((lookX - lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegXPosZ = ((-lookX + lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;
            boolean reqNegXNegZ = ((-lookX - lookZ) * INV_SQRT_2_F) >= FORWARD_ARC_DOT_THRESHOLD;

            for (int r = 1; r <= maxRadius; r++) {
                int d = Math.max(1, (int) Math.floor(r * INV_SQRT_2));
                if (!isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX + r, centerChunkZ, reqPosX)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX - r, centerChunkZ, reqNegX)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX, centerChunkZ + r, reqPosZ)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX, centerChunkZ - r, reqNegZ)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX + d, centerChunkZ + d, reqPosXPosZ)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX + d, centerChunkZ - d, reqPosXNegZ)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX - d, centerChunkZ + d, reqNegXPosZ)
                        || !isChunkAndSurfaceCompiled(level, chunkSource, levelRenderer, centerChunkX - d, centerChunkZ - d, reqNegXNegZ)) {
                    return r - 1;
                }
            }
            return maxRadius;
        }

        private static boolean isChunkAndSurfaceCompiled(
                ClientLevel level,
                ClientChunkCache chunkSource,
                LevelRenderer levelRenderer,
                int chunkX,
                int chunkZ,
                boolean requireCompiledMesh
        ) {
            LevelChunk chunk = chunkSource.getChunkNow(chunkX, chunkZ);
            if (chunk == null) {
                return false;
            }
            if (!requireCompiledMesh || level == null || levelRenderer == null) {
                return true;
            }
            int minY = level.getMinBuildHeight();
            int maxY = level.getMaxBuildHeight() - 1;
            int surfaceY = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, 8, 8);
            if (surfaceY <= minY) {
                // Void column at the sample point has no solid surface geometry to wait for.
                return true;
            }
            int sampleY = Math.clamp(surfaceY - 1, minY, maxY);
            SCRATCH_PROBE_POS.set((chunkX << 4) + 8, sampleY, (chunkZ << 4) + 8);
            return levelRenderer.isSectionCompiled(SCRATCH_PROBE_POS);
        }

        static float computeTargetOverdraw(int settledRadius, int effectiveRenderDistance) {
            if (effectiveRenderDistance <= 0) {
                return 0.0F;
            }
            int safeChunks = Math.max(0, settledRadius - EXIT_PUSHBACK_SAFETY_LAG_CHUNKS);
            float ratio = (float) safeChunks / (float) effectiveRenderDistance;
            return Math.clamp(ratio, 0.0F, EXIT_PUSHBACK_MAX_OVERDRAW);
        }

        synchronized boolean shouldProbeThisTick() {
            return active && (elapsedTicks % EXIT_PUSHBACK_PROBE_INTERVAL_TICKS) == 0;
        }

        synchronized int getLastProbedRadius() {
            return lastProbedRadius;
        }

        synchronized void setLastProbedRadius(int radius) {
            lastProbedRadius = Math.max(0, radius);
        }

        synchronized boolean tick(int rawLoadedRadius, int effectiveRenderDistance) {
            return tick(rawLoadedRadius, effectiveRenderDistance, -1);
        }

        /**
         * Advances the 8-tick Sodium settle buffer and stall detector by one game tick.
         *
         * @return {@code true} if the target overdraw meaningfully stepped (&gt;= 0.02), pulled back
         * after a camera turn, or exit pushback just completed and DH overrides should now sync.
         */
        synchronized boolean tick(int rawCompiledRadius, int effectiveRenderDistance, int renderedSectionsCount) {
            if (!active) {
                return false;
            }
            elapsedTicks++;
            int clampedRaw = Math.max(0, rawCompiledRadius);

            boolean progressMade = false;
            if (clampedRaw > bestObservedRadius) {
                bestObservedRadius = clampedRaw;
                progressMade = true;
            }
            if (renderedSectionsCount >= 0) {
                if (lastObservedSections < 0) {
                    lastObservedSections = renderedSectionsCount;
                } else if (renderedSectionsCount > lastObservedSections) {
                    lastObservedSections = renderedSectionsCount;
                    progressMade = true;
                }
            }
            if (progressMade) {
                ticksSinceProgress = 0;
            } else {
                ticksSinceProgress++;
            }

            int delayedRadius = radiusHistory[historyIndex];
            radiusHistory[historyIndex] = clampedRaw;
            historyIndex = (historyIndex + 1) % radiusHistory.length;

            if (clampedRaw < settledRadiusChunks) {
                // Player turned toward uncompiled chunks; pull DH pushback inward immediately.
                settledRadiusChunks = clampedRaw;
                bestObservedRadius = clampedRaw;
                for (int i = 0; i < radiusHistory.length; i++) {
                    if (radiusHistory[i] > clampedRaw) {
                        radiusHistory[i] = clampedRaw;
                    }
                }
            } else if (delayedRadius > settledRadiusChunks) {
                settledRadiusChunks = delayedRadius;
            }
            targetOverdraw = computeTargetOverdraw(settledRadiusChunks, effectiveRenderDistance);

            int completionRadius = Math.max(1, effectiveRenderDistance - 1);
            if (settledRadiusChunks >= completionRadius
                    || ticksSinceProgress >= EXIT_PUSHBACK_STALL_TICKS
                    || elapsedTicks >= EXIT_PUSHBACK_MAX_TICKS) {
                cancel();
                return true;
            }
            if (Math.abs(targetOverdraw - lastSyncedOverdraw) >= SYNC_STEP_EPSILON
                    || (targetOverdraw == 0.0F && lastSyncedOverdraw != 0.0F)) {
                lastSyncedOverdraw = targetOverdraw;
                return true;
            }
            return false;
        }

        boolean isActive() {
            return active;
        }

        int getSettledRadiusChunks() {
            return settledRadiusChunks;
        }

        float getTargetOverdraw() {
            return targetOverdraw;
        }

        synchronized int getElapsedTicks() {
            return elapsedTicks;
        }

        synchronized int getTicksSinceProgress() {
            return ticksSinceProgress;
        }
    }
}
