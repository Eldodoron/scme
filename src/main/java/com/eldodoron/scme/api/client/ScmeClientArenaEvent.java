package com.eldodoron.scme.api.client;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.api.ReleaseReason;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Client-side lifecycle events fired on {@code NeoForge.EVENT_BUS} when the client's synchronized
 * SCME arena lock changes or updates.
 * <p>
 * Safe to reference on dedicated servers (no client-only class imports).
 */
public abstract class ScmeClientArenaEvent extends Event {

    protected ScmeClientArenaEvent() {
    }

    /**
     * Fired when the client transitions between unlocked and locked, or switches from one
     * arena instance ID to another.
     */
    public static final class LockChanged extends ScmeClientArenaEvent {
        @Nullable
        private final ArenaView previousArena;
        @Nullable
        private final ArenaView newArena;
        private final ReleaseReason releaseReason;

        public LockChanged(
                @Nullable ArenaView previousArena,
                @Nullable ArenaView newArena,
                @Nullable ReleaseReason releaseReason
        ) {
            this.previousArena = previousArena;
            this.newArena = newArena;
            this.releaseReason = releaseReason != null ? releaseReason : ReleaseReason.UNKNOWN;
        }

        @Nullable
        public ArenaView getPreviousArena() {
            return previousArena;
        }

        @Nullable
        public ArenaView getNewArena() {
            return newArena;
        }

        public ReleaseReason getReleaseReason() {
            return releaseReason;
        }

        public boolean isLocked() {
            return newArena != null;
        }
    }

    /**
     * Fired when the currently locked arena's geometry, visuals, or metadata are updated in-place
     * while its instance ID remains the same.
     */
    public static final class Updated extends ScmeClientArenaEvent {
        private final ArenaView previousArena;
        private final ArenaView newArena;

        public Updated(ArenaView previousArena, ArenaView newArena) {
            this.previousArena = Objects.requireNonNull(previousArena, "previousArena");
            this.newArena = Objects.requireNonNull(newArena, "newArena");
        }

        public ArenaView getPreviousArena() {
            return previousArena;
        }

        public ArenaView getNewArena() {
            return newArena;
        }
    }
}
