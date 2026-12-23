package com.eldodoron.scme.core;

import com.eldodoron.scme.network.ModNetwork;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates fast O(1) runtime checks and per-world {@link DismissedArenasSavedData} persistence
 * for individual structure/arena instances dismissed per player.
 */
public final class PlayerDismissedArenas {

    private static final ConcurrentHashMap<UUID, ConcurrentHashMap<String, DismissedArenaEntry>> RUNTIME_CACHE =
            new ConcurrentHashMap<>();
    private static volatile MinecraftServer loadedServer = null;
    private static final Object LOAD_LOCK = new Object();

    private PlayerDismissedArenas() {
    }

    public static void ensureLoaded(MinecraftServer server) {
        if (server == null || loadedServer == server) {
            return;
        }
        synchronized (LOAD_LOCK) {
            if (loadedServer == server) {
                return;
            }
            RUNTIME_CACHE.clear();
            DismissedArenasSavedData savedData = DismissedArenasSavedData.get(server);
            if (savedData != null) {
                for (Map.Entry<UUID, List<DismissedArenaEntry>> entry : savedData.snapshotAll().entrySet()) {
                    ConcurrentHashMap<String, DismissedArenaEntry> map = new ConcurrentHashMap<>();
                    for (DismissedArenaEntry item : entry.getValue()) {
                        String key = item.key();
                        if (!key.isEmpty()) {
                            map.put(key, item);
                        }
                    }
                    if (!map.isEmpty()) {
                        RUNTIME_CACHE.put(entry.getKey(), map);
                    }
                }
            }
            loadedServer = server;
        }
    }

    public static boolean isDismissed(UUID playerUuid, ResourceLocation dimensionId, String zoneId) {
        return dimensionId != null && isDismissed(playerUuid, dimensionId.toString(), zoneId);
    }

    public static boolean isDismissed(UUID playerUuid, String dimensionId, String zoneId) {
        if (playerUuid == null) {
            return false;
        }
        String key = DismissedArenaEntry.instanceKey(dimensionId, zoneId);
        if (key.isEmpty()) {
            return false;
        }
        ConcurrentHashMap<String, DismissedArenaEntry> map = RUNTIME_CACHE.get(playerUuid);
        return map != null && map.containsKey(key);
    }

    public static List<DismissedArenaEntry> getEntriesForPlayer(UUID playerUuid) {
        if (playerUuid == null) {
            return List.of();
        }
        ConcurrentHashMap<String, DismissedArenaEntry> map = RUNTIME_CACHE.get(playerUuid);
        if (map == null || map.isEmpty()) {
            return List.of();
        }
        return List.copyOf(map.values());
    }

    public static boolean dismissForPlayer(ServerPlayer player, ArenaZone zone) {
        if (player == null || zone == null || zone.manualLock()) {
            return false;
        }
        MinecraftServer server = player.getServer();
        ensureLoaded(server);

        DismissedArenaEntry entry = DismissedArenaEntry.fromZone(zone);
        if (entry.key().isEmpty()) {
            return false;
        }
        UUID uuid = player.getUUID();
        boolean added = dismissInMemory(uuid, entry);
        if (server != null) {
            DismissedArenasSavedData savedData = DismissedArenasSavedData.get(server);
            if (savedData != null) {
                savedData.dismiss(uuid, entry);
            }
        }
        syncToPlayer(player);
        player.serverLevel().getChunkSource().chunkMap.move(player);
        return added;
    }

    public static boolean restoreForPlayer(ServerPlayer player, String dimensionId, String zoneId) {
        if (player == null) {
            return false;
        }
        MinecraftServer server = player.getServer();
        ensureLoaded(server);

        UUID uuid = player.getUUID();
        boolean removed = restoreInMemory(uuid, dimensionId, zoneId);
        if (server != null) {
            DismissedArenasSavedData savedData = DismissedArenasSavedData.get(server);
            if (savedData != null) {
                removed |= savedData.restore(uuid, dimensionId, zoneId);
            }
        }
        syncToPlayer(player);
        player.serverLevel().getChunkSource().chunkMap.move(player);
        return removed;
    }

    public static void syncToPlayer(ServerPlayer player) {
        if (player == null) {
            return;
        }
        ensureLoaded(player.getServer());
        ModNetwork.sendDismissedArenasSync(player, getEntriesForPlayer(player.getUUID()));
    }

    public static void clearAll() {
        synchronized (LOAD_LOCK) {
            RUNTIME_CACHE.clear();
            loadedServer = null;
        }
    }

    public static boolean dismissInMemory(UUID playerUuid, DismissedArenaEntry entry) {
        if (playerUuid == null || entry == null) {
            return false;
        }
        String key = entry.key();
        if (key.isEmpty()) {
            return false;
        }
        ConcurrentHashMap<String, DismissedArenaEntry> map =
                RUNTIME_CACHE.computeIfAbsent(playerUuid, k -> new ConcurrentHashMap<>());
        if (!map.containsKey(key) && map.size() >= DismissedArenasSavedData.MAX_DISMISSED_PER_PLAYER) {
            return false;
        }
        return map.put(key, entry) == null;
    }

    public static boolean restoreInMemory(UUID playerUuid, String dimensionId, String zoneId) {
        if (playerUuid == null) {
            return false;
        }
        String key = DismissedArenaEntry.instanceKey(dimensionId, zoneId);
        if (key.isEmpty()) {
            return false;
        }
        ConcurrentHashMap<String, DismissedArenaEntry> map = RUNTIME_CACHE.get(playerUuid);
        if (map == null) {
            return false;
        }
        boolean removed = map.remove(key) != null;
        if (map.isEmpty()) {
            RUNTIME_CACHE.remove(playerUuid, map);
        }
        return removed;
    }
}
