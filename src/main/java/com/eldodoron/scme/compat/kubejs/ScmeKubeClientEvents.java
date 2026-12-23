package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.client.ScmeClientArenaEvent;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.KubeEvent;
import org.jetbrains.annotations.Nullable;

/**
 * KubeJS 7.2 client event group ({@code ScmeClientEvents}) for HUDs, music, and visual effects.
 */
public final class ScmeKubeClientEvents {

    public static final EventGroup GROUP = EventGroup.of("ScmeClientEvents");

    public static final EventHandler LOCK_CHANGED =
            GROUP.client("lockChanged", () -> ClientLockChangedKubeEvent.class);

    public static final EventHandler UPDATED =
            GROUP.client("updated", () -> ClientUpdatedKubeEvent.class);

    private ScmeKubeClientEvents() {
    }

    public static final class ClientLockChangedKubeEvent implements KubeEvent {
        private final ScmeClientArenaEvent.LockChanged delegate;

        public ClientLockChangedKubeEvent(ScmeClientArenaEvent.LockChanged delegate) {
            this.delegate = delegate;
        }

        @Nullable
        public KubeArenaView getPreviousArena() {
            return KubeArenaView.wrap(delegate.getPreviousArena());
        }

        @Nullable
        public KubeArenaView getNewArena() {
            return KubeArenaView.wrap(delegate.getNewArena());
        }

        public ReleaseReason getReleaseReason() {
            return delegate.getReleaseReason();
        }

        public boolean isLocked() {
            return delegate.isLocked();
        }
    }

    public static final class ClientUpdatedKubeEvent implements KubeEvent {
        private final ScmeClientArenaEvent.Updated delegate;

        public ClientUpdatedKubeEvent(ScmeClientArenaEvent.Updated delegate) {
            this.delegate = delegate;
        }

        public KubeArenaView getPreviousArena() {
            return KubeArenaView.wrap(delegate.getPreviousArena());
        }

        public KubeArenaView getNewArena() {
            return KubeArenaView.wrap(delegate.getNewArena());
        }
    }
}
