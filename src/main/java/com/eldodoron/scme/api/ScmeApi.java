package com.eldodoron.Scme.api;

import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.Collection;
import java.util.Optional;
import java.util.function.BiFunction;

/**
 * Public Developer & Modpack API for Spatial Chunk Management Engine (SCME).
 * <p>
 * Allows third-party boss mods, structure mods, KubeJS scripts, and modpack makers
 * to register custom Arena Zones or dynamic detection predicates without any external dependencies.
 */
public final class ScmeApi {

    private ScmeApi() {
    }

    /**
     * Functional provider allowing third-party mods to dynamically detect an arena
     * for a given player.
     */
    @FunctionalInterface
    public interface DynamicArenaProvider extends BiFunction<ServerPlayer, ArenaZone, Optional<ArenaZone>> {
        @Override
        Optional<ArenaZone> apply(ServerPlayer player, ArenaZone currentLock);
    }

    /**
     * Registers a static or runtime ArenaZone that will automatically lock players who enter it.
     */
    public static void registerArena(ArenaZone zone) {
        ArenaDetector.registerCustomArena(zone);
    }

    /**
     * Removes a registered ArenaZone by its unique ID.
     */
    public static boolean unregisterArena(String id) {
        return ArenaDetector.unregisterCustomArena(id);
    }

    /**
     * Returns all currently registered custom arenas.
     */
    public static Collection<ArenaZone> getRegisteredArenas() {
        return ArenaDetector.getCustomArenas();
    }

    /**
     * Registers a custom dynamic detector (e.g., for custom modded boss fights or dungeons).
     */
    public static void registerDynamicProvider(ResourceLocation providerId, DynamicArenaProvider provider) {
        ArenaDetector.registerProvider(providerId, provider);
    }

    /**
     * Queries the active ArenaZone for a given ServerPlayer, if currently locked.
     */
    public static Optional<ArenaZone> getActiveArena(ServerPlayer player) {
        return Optional.ofNullable(ArenaLockManager.getActiveLock(player.getUUID()));
    }

    /**
     * Forces a manual arena lock on a specific player until they exit the hysteresis boundary
     * or {@link #releaseManualLock(ServerPlayer)} is called.
     */
    public static void forceManualLock(ServerPlayer player, ArenaZone zone) {
        ArenaLockManager.setManualOverride(player, zone);
    }

    /**
     * Releases any manual lock override on the player and re-evaluates normal chunk loading.
     */
    public static void releaseManualLock(ServerPlayer player) {
        ArenaLockManager.clearManualOverride(player);
    }
}
