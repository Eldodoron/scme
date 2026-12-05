package com.eldodoron.Scme.core;

import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages smooth wave-loading chunk transitions when a player exits a spatial arena lock.
 * <p>
 * Instead of instantly updating ChunkTrackingView to the full player view distance (which causes
 * a massive server tick spike when loading tens of chunks at once), the controller ramps up
 * the chunk tracking radius by +3 chunks per game tick until the full view distance is reached,
 * while retaining already-loaded chunks in {@code oldArenaView ∩ Positioned(playerChunk, targetRadius)}
 * via {@link WaveChunkTrackingView}.
 */
public final class WaveLoadingController {

    public static final int MAX_SINGLEPLAYER_CHUNKS_PER_TICK = 24;

    private static final Map<UUID, WaveTransition> waveTransitions = new ConcurrentHashMap<>();

    private WaveLoadingController() {}

    public static final class WaveTransition {
        private int currentRadius;
        private int targetRadius;
        private int retainedRadiusCap;
        private long lastSteppedTick;
        private final ArenaChunkTrackingView retainedArenaView;

        public WaveTransition(int startRadius, int targetRadius) {
            this(startRadius, targetRadius, -1L, null);
        }

        public WaveTransition(int startRadius, int targetRadius, long initialGameTick) {
            this(startRadius, targetRadius, initialGameTick, null);
        }

        public WaveTransition(int startRadius, int targetRadius, long initialGameTick, ArenaChunkTrackingView retainedArenaView) {
            this.currentRadius = Math.max(0, startRadius);
            this.targetRadius = Math.max(0, targetRadius);
            this.retainedRadiusCap = this.targetRadius;
            this.lastSteppedTick = initialGameTick;
            this.retainedArenaView = retainedArenaView;
        }

        public int getCurrentRadius() {
            return currentRadius;
        }

        public int getTargetRadius() {
            return targetRadius;
        }

        public ArenaChunkTrackingView getRetainedArenaView() {
            return retainedArenaView;
        }

        public int step(long gameTick) {
            return step(gameTick, this.targetRadius);
        }

        public int step(long gameTick, int liveTargetRadius) {
            this.targetRadius = Math.max(0, liveTargetRadius);
            this.retainedRadiusCap = Math.min(this.retainedRadiusCap, this.targetRadius);
            if (this.currentRadius >= this.targetRadius) {
                this.currentRadius = this.targetRadius;
                this.lastSteppedTick = gameTick;
                return this.currentRadius;
            }
            if (gameTick != this.lastSteppedTick) {
                this.lastSteppedTick = gameTick;
                this.currentRadius = Math.min(this.targetRadius, this.currentRadius + 3);
            }
            return this.currentRadius;
        }

        public boolean isComplete() {
            return this.currentRadius >= this.targetRadius;
        }

        /**
         * Builds the {@link ChunkTrackingView} for the current wave step around {@code playerChunk}.
         * While expanding with a retained arena footprint, returns a {@link WaveChunkTrackingView}
         * so already-loaded arena chunks inside the player's target view distance are never dropped
         * and re-sent. Once complete (or without a retained arena view), returns vanilla
         * {@link ChunkTrackingView#of(ChunkPos, int)}.
         */
        public ChunkTrackingView createTrackingView(ChunkPos playerChunk) {
            if (this.retainedArenaView == null || this.currentRadius >= this.targetRadius) {
                return ChunkTrackingView.of(playerChunk, this.currentRadius);
            }
            int retentionRadius = Math.max(this.currentRadius, this.retainedRadiusCap);
            return new WaveChunkTrackingView(playerChunk, this.currentRadius, retentionRadius, this.retainedArenaView);
        }
    }

    /**
     * Computes the guaranteed already-loaded inscribed chunk radius around the player's exit chunk
     * when transitioning out of {@code previousLock}, respecting the arena's exact {@link ArenaShape}.
     * <p>
     * When a player unlocks inside a symmetric arena center (e.g. boss defeated), the arena already covers
     * the inscribed radius around them. When a player walks out near a perimeter (including a short side
     * of a {@link ArenaShape#RECTANGLE}, a corner of a {@link ArenaShape#CIRCLE}, or any face of a
     * {@link ArenaShape#DIAMOND}), wave-loading ramps smoothly from that guaranteed overlap radius up to
     * the player's full view distance instead of loading hundreds of chunks in 1 tick.
     */
    public static int computeEffectiveExitStartRadius(ArenaZone previousLock, int playerChunkX, int playerChunkZ) {
        if (previousLock == null) {
            return 3;
        }
        int dx = Math.abs(playerChunkX - previousLock.centerChunkX());
        int dz = Math.abs(playerChunkZ - previousLock.centerChunkZ());
        int rx = previousLock.chunkTrackingRadiusX();
        int rz = previousLock.chunkTrackingRadiusZ();
        int overlap = switch (previousLock.shape()) {
            case RECTANGLE -> Math.min(rx - dx, rz - dz);
            case SQUARE -> rx - Math.max(dx, dz);
            case CIRCLE -> rx - (int) Math.ceil(Math.hypot(dx, dz));
            case DIAMOND -> (int) Math.floor((rx - (dx + dz)) / Math.sqrt(2.0));
        };
        return Math.max(3, overlap);
    }

    public static void startTransition(UUID uuid, int startRadius, int targetRadius) {
        startTransition(uuid, startRadius, targetRadius, -1L, null);
    }

    public static void startTransition(UUID uuid, int startRadius, int targetRadius, long currentGameTick) {
        startTransition(uuid, startRadius, targetRadius, currentGameTick, null);
    }

    public static void startTransition(
            UUID uuid,
            int startRadius,
            int targetRadius,
            long currentGameTick,
            ArenaChunkTrackingView retainedArenaView
    ) {
        if (uuid == null) {
            return;
        }
        if (targetRadius > startRadius) {
            waveTransitions.put(uuid, new WaveTransition(startRadius, targetRadius, currentGameTick, retainedArenaView));
        } else {
            waveTransitions.remove(uuid);
        }
    }

    public static WaveTransition getTransition(UUID uuid) {
        if (uuid == null || waveTransitions.isEmpty()) {
            return null;
        }
        return waveTransitions.get(uuid);
    }

    public static void removeTransition(UUID uuid) {
        if (uuid != null) {
            waveTransitions.remove(uuid);
        }
    }

    public static void clear() {
        waveTransitions.clear();
    }
}
