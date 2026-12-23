package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.client.ScmeClientArenaEvent;
import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;
import net.neoforged.neoforge.common.NeoForge;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Client-only KubeJS 7.2 plugin for SCME (registered with the {@code client} token in
 * {@code kubejs.plugins.txt} so KubeJS automatically skips it on dedicated servers).
 */
public final class ScmeKubeJSClientPlugin implements KubeJSPlugin {

    private static final AtomicBoolean CLIENT_BUS_WIRED = new AtomicBoolean(false);

    @Override
    public void init() {
        if (!CLIENT_BUS_WIRED.compareAndSet(false, true)) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSClientPlugin::onLockChanged);
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSClientPlugin::onUpdated);
    }

    @Override
    public void registerEvents(EventGroupRegistry registry) {
        registry.register(ScmeKubeClientEvents.GROUP);
    }

    @Override
    public void registerBindings(BindingRegistry bindings) {
        if (bindings.type().isClient()) {
            bindings.add("SCMEClient", ScmeKubeClientBindings.INSTANCE);
        }
    }

    private static void onLockChanged(ScmeClientArenaEvent.LockChanged event) {
        if (ScmeKubeClientEvents.LOCK_CHANGED.hasListeners()) {
            ScmeKubeClientEvents.LOCK_CHANGED.post(ScriptType.CLIENT, new ScmeKubeClientEvents.ClientLockChangedKubeEvent(event));
        }
    }

    private static void onUpdated(ScmeClientArenaEvent.Updated event) {
        if (ScmeKubeClientEvents.UPDATED.hasListeners()) {
            ScmeKubeClientEvents.UPDATED.post(ScriptType.CLIENT, new ScmeKubeClientEvents.ClientUpdatedKubeEvent(event));
        }
    }
}
