package com.eldodoron.Scme.core;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages smooth wave-loading chunk transitions when a player exits a spatial arena lock.
 * <p>
 * Instead of instantly updating ChunkTrackingView to the full player view distance (which causes
 * a massive server tick spike when loading tens of chunks at once), the controller ramps up
 * the chunk tracking radius by +3 chunks per game tick until the full view distance is reached.
 */
public final class WaveLoadingController {

    public static final int MAX_SINGLEPLAYER_CHUNKS_PER_TICK = 24;

    private static final Map<UUID, WaveTransition> waveTransitions = new ConcurrentHashMap<>();

    private WaveLoadingController() {}

    public static final class WaveTransition {
        private int currentRadius;
        private final int targetRadius;
        private long lastSteppedTick = -1;

        public WaveTransition(int startRadius, int targetRadius) {
            this.currentRadius = startRadius;
            this.targetRadius = targetRadius;
        }

        public int getCurrentRadius() {
            return currentRadius;
        }

        public int getTargetRadius() {
            return targetRadius;
        }

        public int step(long gameTick) {
            if (gameTick != this.lastSteppedTick) {
                this.lastSteppedTick = gameTick;
                this.currentRadius = Math.min(this.targetRadius, this.currentRadius + 3);
            }
            return this.currentRadius;
        }

        public boolean isComplete() {
            return this.currentRadius >= this.targetRadius;
        }
    }

    public static void startTransition(UUID uuid, int startRadius, int targetRadius) {
        if (targetRadius > startRadius) {
            waveTransitions.put(uuid, new WaveTransition(startRadius, targetRadius));
        } else {
            waveTransitions.remove(uuid);
        }
    }

    public static WaveTransition getTransition(UUID uuid) {
        if (waveTransitions.isEmpty()) {
            return null;
        }
        return waveTransitions.get(uuid);
    }

    public static void removeTransition(UUID uuid) {
        waveTransitions.remove(uuid);
    }

    public static void clear() {
        waveTransitions.clear();
    }
}
