package com.eldodoron.scme.api.event;

import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Server-side lifecycle events fired on {@code NeoForge.EVENT_BUS} for SCME player arena locks.
 */
public abstract class ScmeArenaEvent extends Event {

    private final ServerPlayer player;
    protected ArenaZone zone;

    protected ScmeArenaEvent(ServerPlayer player, ArenaZone zone) {
        this.player = Objects.requireNonNull(player, "player");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    public ServerPlayer getPlayer() {
        return player;
    }

    public ArenaZone getZone() {
        return zone;
    }

    /**
     * Fired right before a player is locked into a new arena.
     * <p>
     * Listeners may mutate the candidate zone via {@link #setZone(ArenaZone)} (SCME will re-verify
     * bounds/dimension and sync the mutated zone), apply a short default 50-tick cooldown via
     * {@link #cancel()} / {@link #setCanceled(boolean)}, or veto until the player leaves the arena
     * bounds via {@link #cancelUntilExit()}.
     */
    public static final class PreEnter extends ScmeArenaEvent implements ICancellableEvent {

        public static final int DEFAULT_CANCEL_COOLDOWN_TICKS = 50;

        private boolean zoneModified = false;
        private boolean cancelUntilExit = false;
        private int cancelCooldownTicks = DEFAULT_CANCEL_COOLDOWN_TICKS;

        public PreEnter(ServerPlayer player, ArenaZone candidateZone) {
            super(player, candidateZone);
        }

        public void setZone(ArenaZone newZone) {
            Objects.requireNonNull(newZone, "newZone");
            if (!newZone.equals(this.zone)) {
                this.zone = newZone;
                this.zoneModified = true;
            }
        }

        public boolean isZoneModified() {
            return zoneModified;
        }

        /**
         * Cancels this lock attempt with a short per-(player, instance) cooldown
         * (default {@value #DEFAULT_CANCEL_COOLDOWN_TICKS} ticks) to avoid tick-spam while still
         * allowing in-bounds unlocks later (e.g. GameStage / altar activation).
         */
        public void cancel() {
            setCanceled(true);
        }

        /**
         * Cancels this lock attempt and suppresses re-entry checks until the player physically
         * leaves the candidate arena's exit boundary or changes dimension.
         */
        public void cancelUntilExit() {
            this.cancelUntilExit = true;
            setCanceled(true);
        }

        public boolean isCancelUntilExit() {
            return cancelUntilExit;
        }

        public int getCancelCooldownTicks() {
            return cancelCooldownTicks;
        }

        public void setCancelCooldownTicks(int ticks) {
            this.cancelCooldownTicks = Math.max(1, ticks);
        }
    }

    /**
     * Fired immediately after a player enters and locks onto a new arena.
     */
    public static final class Enter extends ScmeArenaEvent {

        @Nullable
        private final ArenaZone previousZone;

        public Enter(ServerPlayer player, ArenaZone zone, @Nullable ArenaZone previousZone) {
            super(player, zone);
            this.previousZone = previousZone;
        }

        @Nullable
        public ArenaZone getPreviousZone() {
            return previousZone;
        }
    }

    /**
     * Fired immediately after a player's active arena lock is released.
     */
    public static final class Exit extends ScmeArenaEvent {

        private final ReleaseReason reason;

        public Exit(ServerPlayer player, ArenaZone exitedZone, ReleaseReason reason) {
            super(player, exitedZone);
            this.reason = reason != null ? reason : ReleaseReason.UNKNOWN;
        }

        public ReleaseReason getReason() {
            return reason;
        }
    }

    /**
     * Fired whenever an active arena lock is updated in-place (bounds, shape, recentering,
     * visuals, or metadata) while the player remains locked to the same arena instance.
     */
    public static final class Update extends ScmeArenaEvent {

        private final ArenaZone previousZone;

        public Update(ServerPlayer player, ArenaZone previousZone, ArenaZone updatedZone) {
            super(player, updatedZone);
            this.previousZone = Objects.requireNonNull(previousZone, "previousZone");
        }

        public ArenaZone getPreviousZone() {
            return previousZone;
        }

        public ArenaZone getNewZone() {
            return getZone();
        }
    }
}
