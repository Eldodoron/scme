package com.eldodoron.scme.client.shader;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.core.ArenaZone;
import com.mojang.blaze3d.shaders.AbstractUniform;
import net.minecraft.client.renderer.ShaderInstance;

import java.lang.reflect.Method;

/**
 * Manages SCME core shader uniforms and Iris / Oculus shaderpack uniform exports:
 * <ul>
 *     <li>{@code scme_isInArena} ({@code int}: 1 when anchored to an active arena, 0 otherwise)</li>
 *     <li>{@code scme_arenaCenter} ({@code vec3}: world-space X, Y, Z center of the active arena)</li>
 *     <li>{@code scme_arenaRadius} ({@code vec2}: horizontal X and Z exit radii in blocks)</li>
 * </ul>
 */
public final class ScmeShaderIntegration {

    public static final String UNIFORM_IS_IN_ARENA = "scme_isInArena";
    public static final String UNIFORM_ARENA_CENTER = "scme_arenaCenter";
    public static final String UNIFORM_ARENA_RADIUS = "scme_arenaRadius";

    public record UniformSnapshot(
            int isInArena,
            float centerX,
            float centerY,
            float centerZ,
            float radiusX,
            float radiusZ
    ) {}

    private static volatile int isInArena = 0;
    private static volatile float arenaCenterX = 0.0f;
    private static volatile float arenaCenterY = 64.0f;
    private static volatile float arenaCenterZ = 0.0f;
    private static volatile float arenaRadiusX = 160.0f;
    private static volatile float arenaRadiusZ = 160.0f;

    private static volatile boolean irisChecked = false;
    private static volatile Object irisApiInstance = null;
    private static volatile Method isShaderPackInUseMethod = null;
    private static volatile boolean cachedShaderPackInUse = false;
    private static int irisPollTickCounter = 0;
    private static final int IRIS_POLL_INTERVAL_TICKS = 10;

    private ScmeShaderIntegration() {
    }

    /**
     * Updates the exported uniform state from the given {@link ArenaZone}.
     */
    public static void updateFromZone(ArenaZone zone, double fallbackY) {
        if (zone == null) {
            isInArena = 0;
            arenaCenterX = 0.0f;
            arenaCenterY = (float) fallbackY;
            arenaCenterZ = 0.0f;
            arenaRadiusX = 0.0f;
            arenaRadiusZ = 0.0f;
            return;
        }
        isInArena = 1;
        arenaCenterX = (float) zone.centerBlockX();
        if (zone.hasBoundedVerticalRange()) {
            arenaCenterY = (zone.minBlockY() + zone.maxBlockY()) * 0.5f;
        } else {
            arenaCenterY = (float) fallbackY;
        }
        arenaCenterZ = (float) zone.centerBlockZ();
        arenaRadiusX = (float) zone.exitRadiusBlocks();
        arenaRadiusZ = (float) zone.exitRadiusBlocksZ();
    }

    /**
     * Synchronizes uniforms from the current {@link ClientArenaState}.
     */
    public static void syncFromClientState(double fallbackY) {
        updateFromZone(ClientArenaState.getActiveZone(), fallbackY);
    }

    /**
     * Uploads {@code scme_isInArena}, {@code scme_arenaCenter}, and {@code scme_arenaRadius}
     * to any {@link ShaderInstance} that declares them.
     */
    public static void applyToShader(ShaderInstance shader) {
        if (shader == null) {
            return;
        }
        AbstractUniform inArenaUniform = shader.safeGetUniform(UNIFORM_IS_IN_ARENA);
        inArenaUniform.set(isInArena);

        AbstractUniform centerUniform = shader.safeGetUniform(UNIFORM_ARENA_CENTER);
        centerUniform.set(arenaCenterX, arenaCenterY, arenaCenterZ);

        AbstractUniform radiusUniform = shader.safeGetUniform(UNIFORM_ARENA_RADIUS);
        radiusUniform.set(arenaRadiusX, arenaRadiusZ);
    }

    public static int getIsInArena() {
        return isInArena;
    }

    public static float getArenaCenterX() {
        return arenaCenterX;
    }

    public static float getArenaCenterY() {
        return arenaCenterY;
    }

    public static float getArenaCenterZ() {
        return arenaCenterZ;
    }

    public static float getArenaRadiusX() {
        return arenaRadiusX;
    }

    public static float getArenaRadiusZ() {
        return arenaRadiusZ;
    }

    public static UniformSnapshot getUniformSnapshot() {
        return new UniformSnapshot(
                isInArena,
                arenaCenterX,
                arenaCenterY,
                arenaCenterZ,
                arenaRadiusX,
                arenaRadiusZ
        );
    }

    /**
     * Returns {@code true} if Iris or Oculus is installed and currently has an active shaderpack enabled.
     * Uses a cached boolean refreshed periodically on client ticks so per-frame render hooks perform
     * zero reflection overhead.
     */
    public static boolean isShaderPackInUse() {
        if (!irisChecked) {
            synchronized (ScmeShaderIntegration.class) {
                if (!irisChecked) {
                    resolveIrisApi();
                    cachedShaderPackInUse = queryIrisShaderPackInUse();
                    irisChecked = true;
                }
            }
        }
        return cachedShaderPackInUse;
    }

    public static void onClientTick() {
        if (!irisChecked || irisApiInstance == null || isShaderPackInUseMethod == null) {
            return;
        }
        irisPollTickCounter++;
        if (irisPollTickCounter >= IRIS_POLL_INTERVAL_TICKS) {
            irisPollTickCounter = 0;
            cachedShaderPackInUse = queryIrisShaderPackInUse();
        }
    }

    private static boolean queryIrisShaderPackInUse() {
        Object api = irisApiInstance;
        Method method = isShaderPackInUseMethod;
        if (api != null && method != null) {
            try {
                Object res = method.invoke(api);
                return res instanceof Boolean b && b;
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    private static void resolveIrisApi() {
        String[] apiClasses = {
                "net.irisshaders.iris.api.v0.IrisApi",
                "net.coderbot.iris.api.v0.IrisApi"
        };
        for (String className : apiClasses) {
            try {
                Class<?> cls = Class.forName(className);
                Method getInstance = cls.getMethod("getInstance");
                Object instance = getInstance.invoke(null);
                Method inUse = cls.getMethod("isShaderPackInUse");
                if (instance != null && inUse != null) {
                    irisApiInstance = instance;
                    isShaderPackInUseMethod = inUse;
                    return;
                }
            } catch (Throwable ignored) {
            }
        }
    }
}
