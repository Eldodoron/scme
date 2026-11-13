package com.eldodoron.Scme.client.shader;

import com.eldodoron.Scme.config.ScmeConfig;
import net.minecraft.world.level.ChunkPos;

import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 4x4 Bayer Matrix alpha-dither chunk dissolve controller.
 * <p>
 * Tracks newly streamed chunks while inside an active arena and computes an ordered
 * 4x4 Bayer stipple fade over 10-15 ticks (default 12 ticks) without requiring
 * translucent alpha sorting.
 */
public final class BayerChunkDissolveController {

    public static final int DEFAULT_DISSOLVE_DURATION_TICKS = 12;

    /**
     * Standard 4x4 ordered Bayer dithering matrix values in [0, 15].
     */
    private static final int[] BAYER_4X4 = {
             0,  8,  2, 10,
            12,  4, 14,  6,
             3, 11,  1,  9,
            15,  7, 13,  5
    };

    private static final Map<Long, Integer> FADING_CHUNKS_BIRTH_TICK = new ConcurrentHashMap<>();
    private static final Set<Long> SETTLED_ARENA_CHUNKS = ConcurrentHashMap.newKeySet();
    private static volatile int clientTickCounter = 0;

    private BayerChunkDissolveController() {
    }

    /**
     * Returns the raw 4x4 Bayer index in {@code [0, 15]} for screen coordinates {@code (x, y)}.
     */
    public static int getBayerIndex(int screenX, int screenY) {
        int col = screenX & 3;
        int row = screenY & 3;
        return BAYER_4X4[(row << 2) | col];
    }

    /**
     * Returns the normalized 4x4 Bayer threshold in {@code [0.03125, 0.96875]} for {@code (screenX, screenY)}.
     */
    public static float getBayerThreshold(int screenX, int screenY) {
        return (getBayerIndex(screenX, screenY) + 0.5f) / 16.0f;
    }

    /**
     * Records a chunk arriving on the client while anchored to an arena.
     * Chunks that have already settled during the current arena session do not re-trigger dissolve
     * on subsequent block/light updates.
     */
    public static void onChunkLoaded(int chunkX, int chunkZ) {
        if (!isDissolveEnabled()) {
            return;
        }
        long key = ChunkPos.asLong(chunkX, chunkZ);
        if (SETTLED_ARENA_CHUNKS.contains(key)) {
            return;
        }
        FADING_CHUNKS_BIRTH_TICK.putIfAbsent(key, clientTickCounter);
    }

    /**
     * Marks a chunk as already settled (e.g. chunks already loaded when the arena lock first engages)
     * so only newly streamed wave chunks dissolve in.
     */
    public static void markChunkSettled(int chunkX, int chunkZ) {
        long key = ChunkPos.asLong(chunkX, chunkZ);
        SETTLED_ARENA_CHUNKS.add(key);
        FADING_CHUNKS_BIRTH_TICK.remove(key);
    }

    /**
     * Advances the dissolve timer by 1 client tick and promotes completed chunks to settled.
     */
    public static void onClientTick() {
        clientTickCounter++;
        int duration = getDissolveDurationTicks();
        Iterator<Map.Entry<Long, Integer>> it = FADING_CHUNKS_BIRTH_TICK.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Long, Integer> entry = it.next();
            int age = clientTickCounter - entry.getValue();
            if (age >= duration) {
                SETTLED_ARENA_CHUNKS.add(entry.getKey());
                it.remove();
            }
        }
    }

    /**
     * Returns the dissolve progress in {@code [0.0, 1.0]} for the given chunk.
     * Settled chunks (or when dissolve is disabled) return {@code 1.0f}.
     */
    public static float getChunkDissolveProgress(int chunkX, int chunkZ, float partialTick) {
        if (!isDissolveEnabled()) {
            return 1.0f;
        }
        long key = ChunkPos.asLong(chunkX, chunkZ);
        Integer birthTick = FADING_CHUNKS_BIRTH_TICK.get(key);
        if (birthTick == null) {
            return 1.0f;
        }
        int duration = Math.max(1, getDissolveDurationTicks());
        float age = (clientTickCounter - birthTick) + Math.clamp(partialTick, 0.0f, 1.0f);
        if (age >= duration) {
            return 1.0f;
        }
        return Math.clamp(age / (float) duration, 0.0f, 1.0f);
    }

    /**
     * Evaluates whether pixel {@code (screenX, screenY)} in chunk {@code (chunkX, chunkZ)} passes
     * the 4x4 Bayer stipple test at {@code partialTick}.
     */
    public static boolean shouldKeepPixel(int chunkX, int chunkZ, int screenX, int screenY, float partialTick) {
        float progress = getChunkDissolveProgress(chunkX, chunkZ, partialTick);
        if (progress >= 1.0f) {
            return true;
        }
        if (progress <= 0.0f) {
            return false;
        }
        return progress >= getBayerThreshold(screenX, screenY);
    }

    public static int getActiveFadingChunkCount() {
        return FADING_CHUNKS_BIRTH_TICK.size();
    }

    public static void clear() {
        FADING_CHUNKS_BIRTH_TICK.clear();
        SETTLED_ARENA_CHUNKS.clear();
        clientTickCounter = 0;
    }

    public static boolean isDissolveEnabled() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ScmeConfig.ENABLE_CHUNK_DISSOLVE.get();
            } catch (Exception ignored) {
            }
        }
        return true;
    }

    public static int getDissolveDurationTicks() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ScmeConfig.CHUNK_DISSOLVE_DURATION_TICKS.get();
            } catch (Exception ignored) {
            }
        }
        return DEFAULT_DISSOLVE_DURATION_TICKS;
    }
}
