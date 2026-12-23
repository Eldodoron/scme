package com.eldodoron.scme.client.compat;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.config.ScmeConfig;
import net.neoforged.fml.ModList;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Classloading-safe compatibility helper for the Atmospherics mod.
 * <p>
 * Contains zero compile-time references to {@code com.beash.atmospherics.*}, eliminating
 * the {@code FogRenderer#setupFog} mixin priority race and adapting Atmospherics' biome fog
 * onto active arena rims without overwriting its biome/sunset/night fog colors.
 */
public final class AtmosphericsCompat {

    public enum FogMode {
        ADAPT_TO_ARENA("adapt_to_arena", "Adapt to Arena Rim"),
        PRESERVE_ATMOSPHERICS("preserve_atmospherics", "Keep Atmospherics Fog");

        private final String id;
        private final String displayName;

        FogMode(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public static FogMode fromString(String raw, FogMode fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            String normalized = raw.trim().toLowerCase(Locale.ROOT);
            for (FogMode mode : values()) {
                if (mode.id.equals(normalized) || mode.name().toLowerCase(Locale.ROOT).equals(normalized)) {
                    return mode;
                }
            }
            return fallback;
        }
    }

    private static volatile boolean initialized = false;
    private static volatile boolean atmosphericsLoaded = false;
    private static volatile boolean reflectionResolved = false;
    private static volatile Method getConfigMethod = null;
    private static volatile Field masterEnabledField = null;
    private static volatile boolean cachedAtmosphericsActive = false;
    private static volatile String lastRawFogMode = null;
    private static volatile FogMode cachedFogMode = FogMode.ADAPT_TO_ARENA;
    private static int pollTickCounter = 0;
    private static final int ACTIVE_POLL_INTERVAL_TICKS = 10;
    private static volatile float lastPreFogStart = -1.0F;
    private static volatile float lastPreFogEnd = -1.0F;
    private static volatile boolean lastYieldedTerrainFog = false;

    private AtmosphericsCompat() {
    }

    /**
     * Detects Atmospherics at client startup and caches reflection handles for its config toggle.
     */
    public static synchronized void init() {
        if (initialized) {
            return;
        }
        initialized = true;
        boolean modLoaded = false;
        try {
            modLoaded = ModList.get() != null && ModList.get().isLoaded("atmospherics");
        } catch (Throwable ignored) {
        }
        if (!modLoaded) {
            atmosphericsLoaded = false;
            return;
        }
        atmosphericsLoaded = true;
        resolveReflection();
        refreshActiveState();
        Scme.LOGGER.info("[SCME] Enabled Atmospherics fog compatibility.");
    }

    private static void resolveReflection() {
        if (reflectionResolved) {
            return;
        }
        reflectionResolved = true;
        try {
            Class<?> modClass = Class.forName("com.beash.atmospherics.Atmospherics");
            Method getCfg = modClass.getMethod("getConfig");
            Class<?> cfgClass = Class.forName("com.beash.atmospherics.config.FogConfig");
            Field masterField = cfgClass.getField("masterEnabled");
            getConfigMethod = getCfg;
            masterEnabledField = masterField;
        } catch (Throwable t) {
            Scme.LOGGER.debug("[SCME] Could not resolve Atmospherics FogConfig reflection; assuming active when loaded", t);
            getConfigMethod = null;
            masterEnabledField = null;
        }
    }

    public static void refreshActiveState() {
        if (!atmosphericsLoaded) {
            cachedAtmosphericsActive = false;
            return;
        }
        Method getCfg = getConfigMethod;
        Field masterField = masterEnabledField;
        if (getCfg != null && masterField != null) {
            try {
                Object cfg = getCfg.invoke(null);
                if (cfg != null) {
                    cachedAtmosphericsActive = masterField.getBoolean(cfg);
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
        cachedAtmosphericsActive = true;
    }

    public static void onClientTick() {
        if (!atmosphericsLoaded) {
            return;
        }
        pollTickCounter++;
        if (pollTickCounter >= ACTIVE_POLL_INTERVAL_TICKS) {
            pollTickCounter = 0;
            refreshActiveState();
        }
    }

    public static boolean isAtmosphericsActive() {
        return atmosphericsLoaded && cachedAtmosphericsActive;
    }

    public static FogMode getConfiguredFogMode() {
        String raw = ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.ATMOSPHERICS_FOG_MODE.get() : null;
        if (raw == null) {
            return FogMode.ADAPT_TO_ARENA;
        }
        if (raw == lastRawFogMode) {
            return cachedFogMode;
        }
        FogMode parsed = FogMode.fromString(raw, FogMode.ADAPT_TO_ARENA);
        cachedFogMode = parsed;
        lastRawFogMode = raw;
        return parsed;
    }

    public static boolean shouldYieldTerrainFogToAtmospherics() {
        return shouldYieldTerrainFogToAtmospherics(
                atmosphericsLoaded,
                isAtmosphericsActive(),
                getConfiguredFogMode()
        );
    }

    public static boolean shouldYieldTerrainFogToAtmospherics(boolean loaded, boolean active, FogMode mode) {
        return loaded && active && mode == FogMode.PRESERVE_ATMOSPHERICS;
    }

    /**
     * Adapts pre-existing terrain fog softness (e.g. Atmospherics' biome fog band) onto the
     * arena's outer rim while keeping the interior clear starting at {@code farEdgeDist}.
     */
    public static float[] adaptTerrainFogBounds(
            float preStart,
            float preEnd,
            float farEdgeDist,
            float farCornerDist,
            boolean atmosphericsActive
    ) {
        float[] out = new float[2];
        adaptTerrainFogBounds(preStart, preEnd, farEdgeDist, farCornerDist, atmosphericsActive, out);
        return out;
    }

    public static void adaptTerrainFogBounds(
            float preStart,
            float preEnd,
            float farEdgeDist,
            float farCornerDist,
            boolean atmosphericsActive,
            float[] out
    ) {
        float baseEnd = Math.max(farEdgeDist + 32.0F, farCornerDist);
        if (atmosphericsActive
                && Float.isFinite(preStart)
                && Float.isFinite(preEnd)
                && preEnd > preStart
                && preStart >= -64.0F) {
            float modBand = preEnd - preStart;
            float adaptedBand = Math.clamp(modBand, 32.0F, 96.0F);
            float adaptedEnd = Math.max(baseEnd, farEdgeDist + adaptedBand);
            out[0] = farEdgeDist;
            out[1] = adaptedEnd;
            return;
        }
        out[0] = farEdgeDist;
        out[1] = baseEnd;
    }

    /**
     * Chooses the starting/ending baseline for lock/unlock fog lerps, preserving live third-party
     * terrain fog bounds (such as Atmospherics) when sane, and falling back to vanilla bounds
     * for sky fog, invalid floats, or extreme distant-fog values.
     */
    public static float[] resolveTransitionBaseline(
            float preStart,
            float preEnd,
            float farPlaneDistance,
            boolean isSky
    ) {
        float[] out = new float[2];
        resolveTransitionBaseline(preStart, preEnd, farPlaneDistance, isSky, out);
        return out;
    }

    public static void resolveTransitionBaseline(
            float preStart,
            float preEnd,
            float farPlaneDistance,
            boolean isSky,
            float[] out
    ) {
        float vanillaStart = isSky ? 0.0F : farPlaneDistance * 0.75F;
        float vanillaEnd = farPlaneDistance;
        if (!isSky
                && Float.isFinite(preStart)
                && Float.isFinite(preEnd)
                && preEnd > 0.0F
                && preEnd >= preStart
                && preEnd <= Math.max(256.0F, farPlaneDistance * 8.0F)) {
            out[0] = preStart;
            out[1] = preEnd;
            return;
        }
        out[0] = vanillaStart;
        out[1] = vanillaEnd;
    }

    public static boolean isLoaded() {
        return atmosphericsLoaded;
    }

    public static float getLastPreFogStart() {
        return lastPreFogStart;
    }

    public static float getLastPreFogEnd() {
        return lastPreFogEnd;
    }

    public static boolean wasLastTerrainFogYielded() {
        return lastYieldedTerrainFog;
    }

    public static void recordFrameState(float preStart, float preEnd, boolean yielded) {
        lastPreFogStart = preStart;
        lastPreFogEnd = preEnd;
        lastYieldedTerrainFog = yielded;
    }

    public static void clearState() {
        lastPreFogStart = -1.0F;
        lastPreFogEnd = -1.0F;
        lastYieldedTerrainFog = false;
    }

    static void resetForTest() {
        initialized = false;
        atmosphericsLoaded = false;
        reflectionResolved = false;
        getConfigMethod = null;
        masterEnabledField = null;
        cachedAtmosphericsActive = false;
        lastRawFogMode = null;
        cachedFogMode = FogMode.ADAPT_TO_ARENA;
        pollTickCounter = 0;
        clearState();
    }
}
