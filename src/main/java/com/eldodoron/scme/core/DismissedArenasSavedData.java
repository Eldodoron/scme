package com.eldodoron.Scme.core;

import com.eldodoron.Scme.Scme;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Per-world {@link SavedData} storing individual arena instances dismissed per player
 * inside {@code saves/<world>/data/scme_dismissed_arenas.dat}.
 */
public final class DismissedArenasSavedData extends SavedData {

    public static final String DATA_NAME = "scme_dismissed_arenas";
    public static final int MAX_DISMISSED_PER_PLAYER = 256;

    public static final SavedData.Factory<DismissedArenasSavedData> FACTORY =
            new SavedData.Factory<>(DismissedArenasSavedData::new, DismissedArenasSavedData::load, null);

    private final Map<UUID, LinkedHashMap<String, DismissedArenaEntry>> perPlayer = new HashMap<>();

    public DismissedArenasSavedData() {
    }

    public static DismissedArenasSavedData get(MinecraftServer server) {
        if (server == null) {
            return null;
        }
        ServerLevel overworld = server.overworld();
        if (overworld == null) {
            return null;
        }
        return overworld.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    public static DismissedArenasSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        DismissedArenasSavedData data = new DismissedArenasSavedData();
        if (tag == null || !tag.contains("Players", Tag.TAG_LIST)) {
            return data;
        }
        ListTag playersList = tag.getList("Players", Tag.TAG_COMPOUND);
        for (int i = 0; i < playersList.size(); i++) {
            try {
                CompoundTag playerTag = playersList.getCompound(i);
                if (!playerTag.hasUUID("UUID")) {
                    continue;
                }
                UUID uuid = playerTag.getUUID("UUID");
                ListTag entriesList = playerTag.getList("Entries", Tag.TAG_COMPOUND);
                LinkedHashMap<String, DismissedArenaEntry> entries = new LinkedHashMap<>();
                for (int j = 0; j < entriesList.size() && entries.size() < MAX_DISMISSED_PER_PLAYER; j++) {
                    CompoundTag entryTag = entriesList.getCompound(j);
                    String dim = entryTag.getString("Dim");
                    String zoneId = entryTag.getString("ZoneId");
                    String key = DismissedArenaEntry.instanceKey(dim, zoneId);
                    if (key.isEmpty()) {
                        continue;
                    }
                    String name = entryTag.getString("Name");
                    int chunkX = entryTag.getInt("ChunkX");
                    int chunkZ = entryTag.getInt("ChunkZ");
                    entries.put(key, new DismissedArenaEntry(dim, zoneId, name, chunkX, chunkZ));
                }
                if (!entries.isEmpty()) {
                    data.perPlayer.put(uuid, entries);
                }
            } catch (Exception e) {
                Scme.LOGGER.warn("[SCME] Skipping malformed dismissed-arena entry in SavedData", e);
            }
        }
        return data;
    }

    @Override
    public synchronized CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag playersList = new ListTag();
        for (Map.Entry<UUID, LinkedHashMap<String, DismissedArenaEntry>> playerEntry : perPlayer.entrySet()) {
            LinkedHashMap<String, DismissedArenaEntry> entries = playerEntry.getValue();
            if (entries == null || entries.isEmpty()) {
                continue;
            }
            CompoundTag playerTag = new CompoundTag();
            playerTag.putUUID("UUID", playerEntry.getKey());
            ListTag entriesList = new ListTag();
            for (DismissedArenaEntry entry : entries.values()) {
                CompoundTag entryTag = new CompoundTag();
                entryTag.putString("Dim", entry.dimensionId());
                entryTag.putString("ZoneId", entry.zoneId());
                entryTag.putString("Name", entry.displayName());
                entryTag.putInt("ChunkX", entry.centerChunkX());
                entryTag.putInt("ChunkZ", entry.centerChunkZ());
                entriesList.add(entryTag);
            }
            playerTag.put("Entries", entriesList);
            playersList.add(playerTag);
        }
        tag.put("Players", playersList);
        return tag;
    }

    public synchronized boolean dismiss(UUID playerUuid, DismissedArenaEntry entry) {
        if (playerUuid == null || entry == null) {
            return false;
        }
        String key = entry.key();
        if (key.isEmpty()) {
            return false;
        }
        LinkedHashMap<String, DismissedArenaEntry> entries = perPlayer.computeIfAbsent(playerUuid, k -> new LinkedHashMap<>());
        if (!entries.containsKey(key) && entries.size() >= MAX_DISMISSED_PER_PLAYER) {
            return false;
        }
        DismissedArenaEntry prev = entries.put(key, entry);
        if (!entry.equals(prev)) {
            setDirty();
        }
        return prev == null;
    }

    public synchronized boolean restore(UUID playerUuid, String dimensionId, String zoneId) {
        if (playerUuid == null) {
            return false;
        }
        String key = DismissedArenaEntry.instanceKey(dimensionId, zoneId);
        if (key.isEmpty()) {
            return false;
        }
        LinkedHashMap<String, DismissedArenaEntry> entries = perPlayer.get(playerUuid);
        if (entries == null) {
            return false;
        }
        boolean removed = entries.remove(key) != null;
        if (entries.isEmpty()) {
            perPlayer.remove(playerUuid);
        }
        if (removed) {
            setDirty();
        }
        return removed;
    }

    public synchronized List<DismissedArenaEntry> getEntriesForPlayer(UUID playerUuid) {
        if (playerUuid == null) {
            return List.of();
        }
        LinkedHashMap<String, DismissedArenaEntry> entries = perPlayer.get(playerUuid);
        if (entries == null || entries.isEmpty()) {
            return List.of();
        }
        return List.copyOf(new ArrayList<>(entries.values()));
    }

    public synchronized Map<UUID, List<DismissedArenaEntry>> snapshotAll() {
        if (perPlayer.isEmpty()) {
            return Map.of();
        }
        Map<UUID, List<DismissedArenaEntry>> copy = new HashMap<>(perPlayer.size());
        for (Map.Entry<UUID, LinkedHashMap<String, DismissedArenaEntry>> entry : perPlayer.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                copy.put(entry.getKey(), List.copyOf(entry.getValue().values()));
            }
        }
        return copy;
    }
}
