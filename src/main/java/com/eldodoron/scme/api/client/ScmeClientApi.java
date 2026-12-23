package com.eldodoron.scme.api.client;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.core.ArenaBorderStyle;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;

/**
 * Client query API for minimaps, HUDs, audio mods, and KubeJS client scripts.
 * <p>
 * Does not import {@code net.minecraft.client.*} classes. On dedicated servers,
 * methods return unlocked or default values without loading client classes.
 */
public final class ScmeClientApi {

    private ScmeClientApi() {
    }

    private static boolean canAccessClientBridge() {
        return FMLEnvironment.dist != Dist.DEDICATED_SERVER;
    }

    public static boolean isLocked() {
        if (!canAccessClientBridge()) {
            return false;
        }
        return com.eldodoron.scme.client.ClientApiBridge.isLocked();
    }

    public static Optional<ArenaView> getActiveArena() {
        if (!canAccessClientBridge()) {
            return Optional.empty();
        }
        return Optional.ofNullable(com.eldodoron.scme.client.ClientApiBridge.getActiveArenaOrNull());
    }

    @Nullable
    public static ArenaView getActiveArenaOrNull() {
        if (!canAccessClientBridge()) {
            return null;
        }
        return com.eldodoron.scme.client.ClientApiBridge.getActiveArenaOrNull();
    }

    /**
     * Computes the 3D distance in blocks from {@code pos} to the nearest exit boundary of the
     * active arena, or {@link Double#POSITIVE_INFINITY} if not currently locked.
     */
    public static double getDistanceToEdge(Vec3 pos) {
        if (pos == null || !canAccessClientBridge()) {
            return Double.POSITIVE_INFINITY;
        }
        return com.eldodoron.scme.client.ClientApiBridge.getDistanceToEdge(pos);
    }

    /**
     * Resolves the effective border style for the active arena, honoring local client {@code OFF}
     * accessibility overrides.
     */
    public static ArenaBorderStyle getActiveBorderStyle() {
        if (!canAccessClientBridge()) {
            return ArenaBorderStyle.OFF;
        }
        return com.eldodoron.scme.client.ClientApiBridge.getActiveBorderStyle();
    }

    /**
     * Resolves the effective RGB border color ({@code 0xRRGGBB}) for the active arena.
     */
    public static int getActiveBorderColor() {
        if (!canAccessClientBridge()) {
            return 0x3399FF;
        }
        return com.eldodoron.scme.client.ClientApiBridge.getActiveBorderColor();
    }

    /**
     * Resolves the effective base border opacity ({@code 0.0f..1.0f}) for the active arena.
     */
    public static float getActiveBorderAlpha() {
        if (!canAccessClientBridge()) {
            return 0.80f;
        }
        return com.eldodoron.scme.client.ClientApiBridge.getActiveBorderAlpha();
    }

    /**
     * Reads a synced metadata value from the active arena, if locked and present.
     */
    public static Optional<String> getMetadata(String key) {
        if (key == null || !canAccessClientBridge()) {
            return Optional.empty();
        }
        return com.eldodoron.scme.client.ClientApiBridge.getMetadata(key);
    }

    /**
     * Returns an unmodifiable view of all synced metadata on the active arena (empty map if unlocked).
     */
    public static Map<String, String> getAllMetadata() {
        if (!canAccessClientBridge()) {
            return Map.of();
        }
        return com.eldodoron.scme.client.ClientApiBridge.getAllMetadata();
    }
}
