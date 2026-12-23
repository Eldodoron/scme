package com.eldodoron.scme.core;

import com.eldodoron.scme.config.ScmeConfig;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages smooth wave-loading and wave-unloading chunk transitions when a player
 * enters or exits a spatial arena lock.
 * <p>
 * On exit, ramps up the chunk tracking radius by +3 chunks per game tick until the full view
 * distance is reached, while retaining already-loaded chunks in
 * {@code oldArenaView ∩ Positioned(playerChunk, targetRadius)} via {@link WaveChunkTrackingView}.
 * <p>
 * On entry (reverse wave), shrinks the pre-entry tracking disk by -1 chunk per game tick from
 * the player's horizon inward to the arena's footprint via {@link EntryWaveChunkTrackingView},
 * so outside chunks unload smoothly ring-by-ring instead of popping away all at once.
 */
public final class WaveLoadingController {

    public static final int MAX_SINGLEPLAYER_CHUNKS_PER_TICK = 24;
    public static final int ENTRY_SHRINK_STEP_PER_TICK = 1;

    private static final Map<UUID, WaveTransition> waveTransitions = new ConcurrentHashMap<>();
    private static final Map<UUID, EntryWaveTransition> entryWaveTransitions = new ConcurrentHashMap<>();

    private WaveLoadingController() {}

    /**
     * Returns whether smooth chunk transitions (entry wave-unload and exit wave-load) are enabled.
     */
    public static boolean isSmoothTransitionsEnabled() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.get();
    }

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
     * Tracks an active entry shrink wave that peels away outside chunks ring-by-ring
     * around {@code originCenter} down to {@code stopRadius} while keeping {@code arenaView} intact.
     */
    public static final class EntryWaveTransition {
        private final ArenaZone arenaZone;
        private final ArenaChunkTrackingView arenaView;
        private final ChunkPos originCenter;
        private int currentRadius;
        private final int stopRadius;
        private long lastSteppedTick;
        private final ChunkTrackingView retainedOldView;

        public EntryWaveTransition(
                ArenaZone arenaZone,
                ChunkPos originCenter,
                int startRadius,
                int stopRadius,
                long initialGameTick,
                ChunkTrackingView retainedOldView
        ) {
            this.arenaZone = Objects.requireNonNull(arenaZone, "arenaZone");
            this.arenaView = arenaZone.createTrackingView();
            this.originCenter = Objects.requireNonNull(originCenter, "originCenter");
            this.stopRadius = Math.max(-1, stopRadius);
            this.currentRadius = Math.max(this.stopRadius, startRadius);
            this.lastSteppedTick = initialGameTick;
            this.retainedOldView = retainedOldView;
        }

        public ArenaZone getArenaZone() {
            return arenaZone;
        }

        public ArenaChunkTrackingView getArenaView() {
            return arenaView;
        }

        public ChunkPos getOriginCenter() {
            return originCenter;
        }

        public int getCurrentRadius() {
            return currentRadius;
        }

        public int getStopRadius() {
            return stopRadius;
        }

        public ChunkTrackingView getRetainedOldView() {
            return retainedOldView;
        }

        public int step(long gameTick) {
            if (this.currentRadius <= this.stopRadius) {
                this.currentRadius = this.stopRadius;
                this.lastSteppedTick = gameTick;
                return this.currentRadius;
            }
            if (gameTick != this.lastSteppedTick) {
                this.lastSteppedTick = gameTick;
                this.currentRadius = Math.max(this.stopRadius, this.currentRadius - ENTRY_SHRINK_STEP_PER_TICK);
            }
            return this.currentRadius;
        }

        public boolean isComplete() {
            return this.currentRadius <= this.stopRadius;
        }

        public boolean matchesZone(ArenaZone zone) {
            return this.arenaZone.equals(zone);
        }

        /**
         * Computes the guaranteed still-loaded disk radius around {@code (px, pz)} if the player
         * turns around and exits mid-entry-shrink.
         */
        public int computeGuaranteedOverlapRadius(int px, int pz) {
            if (this.retainedOldView instanceof ChunkTrackingView.Positioned pos
                    && pos.center().equals(this.originCenter)
                    && this.currentRadius >= 0) {
                int dist = (int) Math.ceil(Math.hypot(px - this.originCenter.x, pz - this.originCenter.z));
                int capped = Math.min(this.currentRadius, pos.viewDistance());
                return Math.max(0, capped - dist);
            }
            return 0;
        }

        public ChunkTrackingView createTrackingView() {
            if (isComplete() || this.retainedOldView == null || this.currentRadius < 0) {
                return this.arenaView;
            }
            return new EntryWaveChunkTrackingView(this.arenaView, this.originCenter, this.currentRadius, this.retainedOldView);
        }
    }

    /**
     * Computes the guaranteed inscribed chunk radius around {@code (playerChunkX, playerChunkZ)}
     * contained within {@code zone}'s tracked footprint, respecting its exact {@link ArenaShape}.
     */
    public static int computeInscribedRadius(ArenaZone zone, int playerChunkX, int playerChunkZ) {
        if (zone == null) {
            return 0;
        }
        int dx = Math.abs(playerChunkX - zone.centerChunkX());
        int dz = Math.abs(playerChunkZ - zone.centerChunkZ());
        int rx = zone.chunkTrackingRadiusX();
        int rz = zone.chunkTrackingRadiusZ();
        return switch (zone.shape()) {
            case RECTANGLE -> Math.min(rx - dx, rz - dz);
            case SQUARE -> rx - Math.max(dx, dz);
            case CIRCLE -> rx - (int) Math.ceil(Math.hypot(dx, dz));
            case DIAMOND -> (int) Math.floor((rx - (dx + dz)) / Math.sqrt(2.0));
        };
    }

    /**
     * Computes the stop radius for an entry shrink wave around {@code (playerChunkX, playerChunkZ)}
     * so that at {@code currentRadius == stopRadius} every chunk inside {@code Positioned(origin, stopRadius)}
     * is already covered by {@code zone.createTrackingView()}, ensuring the final handoff drops zero snap chunks.
     */
    public static int computeEntryStopRadius(ArenaZone zone, int playerChunkX, int playerChunkZ) {
        if (zone == null) {
            return -1;
        }
        return Math.max(-1, computeInscribedRadius(zone, playerChunkX, playerChunkZ) - 1);
    }

    /**
     * Computes the minimum disk radius centered at {@code origin} that encloses {@code view}.
     */
    public static int computeBoundingRadiusFromPoint(ChunkTrackingView view, ChunkPos origin) {
        if (view == null || view == ChunkTrackingView.EMPTY || origin == null) {
            return -1;
        }
        if (view instanceof ChunkTrackingView.Positioned pos && pos.center().equals(origin)) {
            return pos.viewDistance();
        }
        int[] bounds = WaveChunkTrackingView.extractBounds(view);
        if (bounds == null) {
            return -1;
        }
        int maxDx = Math.max(Math.abs(bounds[0] - origin.x), Math.abs(bounds[1] - origin.x));
        int maxDz = Math.max(Math.abs(bounds[2] - origin.z), Math.abs(bounds[3] - origin.z));
        return (int) Math.ceil(Math.hypot(maxDx, maxDz));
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
        return Math.max(3, computeInscribedRadius(previousLock, playerChunkX, playerChunkZ));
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
        entryWaveTransitions.remove(uuid);
        if (targetRadius > startRadius) {
            waveTransitions.put(uuid, new WaveTransition(startRadius, targetRadius, currentGameTick, retainedArenaView));
        } else {
            waveTransitions.remove(uuid);
        }
    }

    public static void startEntryTransition(
            UUID uuid,
            ArenaZone arenaZone,
            ChunkPos originCenter,
            int startRadius,
            int stopRadius,
            long currentGameTick,
            ChunkTrackingView retainedOldView
    ) {
        if (uuid == null) {
            return;
        }
        waveTransitions.remove(uuid);
        if (arenaZone != null
                && originCenter != null
                && startRadius > stopRadius
                && retainedOldView != null
                && retainedOldView != ChunkTrackingView.EMPTY) {
            entryWaveTransitions.put(uuid, new EntryWaveTransition(
                    arenaZone, originCenter, startRadius, stopRadius, currentGameTick, retainedOldView
            ));
        } else {
            entryWaveTransitions.remove(uuid);
        }
    }

    public static WaveTransition getTransition(UUID uuid) {
        if (uuid == null || waveTransitions.isEmpty()) {
            return null;
        }
        return waveTransitions.get(uuid);
    }

    public static EntryWaveTransition getEntryTransition(UUID uuid) {
        if (uuid == null || entryWaveTransitions.isEmpty()) {
            return null;
        }
        return entryWaveTransitions.get(uuid);
    }

    public static void removeEntryTransition(UUID uuid) {
        if (uuid != null) {
            entryWaveTransitions.remove(uuid);
        }
    }

    public static void removeTransition(UUID uuid) {
        if (uuid != null) {
            waveTransitions.remove(uuid);
            entryWaveTransitions.remove(uuid);
        }
    }

    public static void clear() {
        waveTransitions.clear();
        entryWaveTransitions.clear();
    }
}
