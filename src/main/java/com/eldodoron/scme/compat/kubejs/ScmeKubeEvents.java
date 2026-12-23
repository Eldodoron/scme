package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ArenaZoneBuilder;
import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.api.event.ScmeArenaEvent;
import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaZone;
import dev.latvian.mods.kubejs.event.EventExit;
import dev.latvian.mods.kubejs.event.EventGroup;
import dev.latvian.mods.kubejs.event.EventHandler;
import dev.latvian.mods.kubejs.event.KubeEvent;
import dev.latvian.mods.rhino.Context;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * KubeJS 7.2 server event group ({@code ScmeEvents}) and event wrappers.
 */
public final class ScmeKubeEvents {

    public static final EventGroup GROUP = EventGroup.of("ScmeEvents");

    public static final EventHandler REGISTER_PROFILES =
            GROUP.server("registerProfiles", () -> RegisterProfilesKubeEvent.class);

    public static final EventHandler REGISTER_ARENAS =
            GROUP.server("registerArenas", () -> RegisterArenasKubeEvent.class);

    public static final EventHandler PRE_ENTER =
            GROUP.server("preEnter", () -> PreEnterArenaKubeEvent.class).hasResult();

    public static final EventHandler ENTER =
            GROUP.server("enter", () -> EnterArenaKubeEvent.class);

    public static final EventHandler EXIT =
            GROUP.server("exit", () -> ExitArenaKubeEvent.class);

    public static final EventHandler UPDATE =
            GROUP.server("update", () -> UpdateArenaKubeEvent.class);

    private ScmeKubeEvents() {
    }

    public static final class RegisterProfilesKubeEvent implements KubeEvent {
        private final ScmeReloadEvent delegate;

        public RegisterProfilesKubeEvent(ScmeReloadEvent delegate) {
            this.delegate = delegate;
        }

        public StructureProfileSpec.Builder profileBuilder(ResourceLocation structureId) {
            return ScmeApi.structureProfileBuilder(structureId);
        }

        public void registerProfile(StructureProfileSpec spec) {
            delegate.registerStructureProfile(spec);
        }

        public boolean removeProfile(ResourceLocation structureId) {
            return delegate.removeStructureProfile(structureId);
        }

        public void setDefaultMode(String targetId, @Nullable ArenaActivationMode.Mode mode) {
            delegate.setDefaultMode(targetId, mode);
        }

        public void setDefaultModMode(String modNamespace, @Nullable ArenaActivationMode.Mode mode) {
            delegate.setDefaultModMode(modNamespace, mode);
        }

        public Map<ResourceLocation, KubeStructureProfileView> getProfiles() {
            return KubeStructureProfileView.wrapMap(delegate.getStructureProfiles());
        }
    }

    public static final class RegisterArenasKubeEvent implements KubeEvent {
        private final ScmeReloadEvent delegate;

        public RegisterArenasKubeEvent(ScmeReloadEvent delegate) {
            this.delegate = delegate;
        }

        public ArenaZoneBuilder arenaBuilder(String id, ResourceLocation dimensionId, int centerChunkX, int centerChunkZ) {
            return ScmeApi.arenaBuilder(id, dimensionId, centerChunkX, centerChunkZ);
        }

        public void registerArena(ArenaZone zone) {
            delegate.registerArena(zone);
        }

        public boolean removeArena(String arenaId) {
            return delegate.removeArena(arenaId);
        }

        public Map<String, KubeArenaView> getArenas() {
            return KubeArenaView.wrapMap(delegate.getArenas());
        }
    }

    public static final class PreEnterArenaKubeEvent implements KubeEvent {
        private final ScmeArenaEvent.PreEnter delegate;

        public PreEnterArenaKubeEvent(ScmeArenaEvent.PreEnter delegate) {
            this.delegate = delegate;
        }

        public ServerPlayer getPlayer() {
            return delegate.getPlayer();
        }

        public KubeArenaView getZone() {
            return KubeArenaView.wrap(delegate.getZone());
        }

        public void setZone(ArenaZone newZone) {
            delegate.setZone(newZone);
        }

        public Object cancelUntilExit(Context cx) throws EventExit {
            delegate.cancelUntilExit();
            return cancel(cx);
        }

        public void setCancelCooldownTicks(int ticks) {
            delegate.setCancelCooldownTicks(ticks);
        }

        public Object cancelWithCooldown(Context cx, int ticks) throws EventExit {
            delegate.setCancelCooldownTicks(ticks);
            delegate.cancel();
            return cancel(cx);
        }
    }

    public static final class EnterArenaKubeEvent implements KubeEvent {
        private final ScmeArenaEvent.Enter delegate;

        public EnterArenaKubeEvent(ScmeArenaEvent.Enter delegate) {
            this.delegate = delegate;
        }

        public ServerPlayer getPlayer() {
            return delegate.getPlayer();
        }

        public KubeArenaView getZone() {
            return KubeArenaView.wrap(delegate.getZone());
        }

        @Nullable
        public KubeArenaView getPreviousZone() {
            return KubeArenaView.wrap(delegate.getPreviousZone());
        }
    }

    public static final class ExitArenaKubeEvent implements KubeEvent {
        private final ScmeArenaEvent.Exit delegate;

        public ExitArenaKubeEvent(ScmeArenaEvent.Exit delegate) {
            this.delegate = delegate;
        }

        public ServerPlayer getPlayer() {
            return delegate.getPlayer();
        }

        public KubeArenaView getZone() {
            return KubeArenaView.wrap(delegate.getZone());
        }

        public ReleaseReason getReason() {
            return delegate.getReason();
        }
    }

    public static final class UpdateArenaKubeEvent implements KubeEvent {
        private final ScmeArenaEvent.Update delegate;

        public UpdateArenaKubeEvent(ScmeArenaEvent.Update delegate) {
            this.delegate = delegate;
        }

        public ServerPlayer getPlayer() {
            return delegate.getPlayer();
        }

        public KubeArenaView getZone() {
            return KubeArenaView.wrap(delegate.getZone());
        }

        public KubeArenaView getPreviousZone() {
            return KubeArenaView.wrap(delegate.getPreviousZone());
        }

        public KubeArenaView getNewZone() {
            return KubeArenaView.wrap(delegate.getNewZone());
        }
    }
}
