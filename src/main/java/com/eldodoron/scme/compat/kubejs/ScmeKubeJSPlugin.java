package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.api.AnchorMode;
import com.eldodoron.scme.api.BossState;
import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.ShrinkPolicy;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.api.event.ScmeArenaEvent;
import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import dev.latvian.mods.kubejs.event.EventGroupRegistry;
import dev.latvian.mods.kubejs.event.EventResult;
import dev.latvian.mods.kubejs.plugin.KubeJSPlugin;
import dev.latvian.mods.kubejs.script.BindingRegistry;
import dev.latvian.mods.kubejs.script.ScriptType;
import dev.latvian.mods.kubejs.script.TypeWrapperRegistry;
import dev.latvian.mods.rhino.Context;
import net.neoforged.neoforge.common.NeoForge;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optional KubeJS 7.2 plugin for SCME, loaded via {@code kubejs.plugins.txt}.
 * Not referenced by core SCME classes so KubeJS is not required at runtime.
 */
public final class ScmeKubeJSPlugin implements KubeJSPlugin {

    private static final AtomicBoolean BUS_WIRED = new AtomicBoolean(false);

    @Override
    public void init() {
        if (!BUS_WIRED.compareAndSet(false, true)) {
            return;
        }
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSPlugin::onScmeReload);
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSPlugin::onPreEnter);
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSPlugin::onEnter);
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSPlugin::onExit);
        NeoForge.EVENT_BUS.addListener(ScmeKubeJSPlugin::onUpdate);
    }

    @Override
    public void registerEvents(EventGroupRegistry registry) {
        registry.register(ScmeKubeEvents.GROUP);
    }

    @Override
    public void registerBindings(BindingRegistry bindings) {
        if (bindings.type().isServer()) {
            bindings.add("SCME", ScmeKubeBindings.INSTANCE);
        }
    }

    @Override
    public void registerTypeWrappers(TypeWrapperRegistry typeWrappers) {
        typeWrappers.register(ArenaZone.class, (Context cx, Object from) -> {
            if (from instanceof ArenaZone z) return z;
            if (from instanceof KubeArenaView view) {
                ArenaZone z = view.unwrapZone();
                return z != null ? z : view.toBuilder().build();
            }
            return null;
        });
        typeWrappers.register(StructureProfileSpec.class, (Context cx, Object from) -> {
            if (from instanceof StructureProfileSpec s) return s;
            if (from instanceof KubeStructureProfileView view) return view.unwrap();
            return null;
        });
        typeWrappers.register(ArenaShape.class, (Context cx, Object from) -> {
            if (from instanceof ArenaShape s) return s;
            if (from == null) return ArenaShape.SQUARE;
            String raw = from.toString();
            ArenaShape parsed = ArenaShape.fromString(raw, null);
            if (parsed == null) {
                if (!raw.isBlank()) {
                    Scme.LOGGER.warn("[SCME KubeJS] Unknown ArenaShape '{}'; falling back to SQUARE", raw);
                }
                return ArenaShape.SQUARE;
            }
            return parsed;
        });
        typeWrappers.register(ArenaBorderStyle.class, (Context cx, Object from) -> {
            if (from instanceof ArenaBorderStyle s) return s;
            if (from == null) return ArenaBorderStyle.DEFAULT;
            String raw = from.toString();
            ArenaBorderStyle parsed = ArenaBorderStyle.fromString(raw, null);
            if (parsed == null) {
                if (!raw.isBlank()) {
                    Scme.LOGGER.warn("[SCME KubeJS] Unknown ArenaBorderStyle '{}'; falling back to DEFAULT", raw);
                }
                return ArenaBorderStyle.DEFAULT;
            }
            return parsed;
        });
        typeWrappers.register(ArenaActivationMode.Mode.class, (Context cx, Object from) -> {
            if (from instanceof ArenaActivationMode.Mode m) return m;
            if (from == null) return null;
            String raw = from.toString();
            if (raw.isBlank()) return null;
            ArenaActivationMode.Mode parsed = ArenaActivationMode.Mode.fromString(raw, null);
            if (parsed == null) {
                Scme.LOGGER.warn("[SCME KubeJS] Unknown ArenaActivationMode.Mode '{}'; treating as null", raw);
            }
            return parsed;
        });
        typeWrappers.register(ShrinkPolicy.class, (Context cx, Object from) -> parseEnum(ShrinkPolicy.class, from, ShrinkPolicy.GRACE_BOUNDARY));
        typeWrappers.register(AnchorMode.class, (Context cx, Object from) -> parseEnum(AnchorMode.class, from, AnchorMode.FIXED_AT_BIND));
        typeWrappers.register(BossState.class, (Context cx, Object from) -> parseEnum(BossState.class, from, BossState.NOT_MATCHED));
        typeWrappers.register(ReleaseReason.class, (Context cx, Object from) -> parseEnum(ReleaseReason.class, from, ReleaseReason.UNKNOWN));
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> enumType, Object from, E fallback) {
        if (enumType.isInstance(from)) {
            return enumType.cast(from);
        }
        if (from == null) {
            return fallback;
        }
        String raw = from.toString();
        String clean = raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replaceAll("\\s+", "_");
        for (E constant : enumType.getEnumConstants()) {
            if (constant.name().equals(clean)) {
                return constant;
            }
        }
        if (!raw.isBlank()) {
            Scme.LOGGER.warn("[SCME KubeJS] Unknown {} value '{}'; falling back to {}", enumType.getSimpleName(), raw, fallback);
        }
        return fallback;
    }

    private static void onScmeReload(ScmeReloadEvent event) {
        if (ScmeKubeEvents.REGISTER_PROFILES.hasListeners()) {
            ScmeKubeEvents.REGISTER_PROFILES.post(ScriptType.SERVER, new ScmeKubeEvents.RegisterProfilesKubeEvent(event));
        }
        if (ScmeKubeEvents.REGISTER_ARENAS.hasListeners()) {
            ScmeKubeEvents.REGISTER_ARENAS.post(ScriptType.SERVER, new ScmeKubeEvents.RegisterArenasKubeEvent(event));
        }
    }

    private static void onPreEnter(ScmeArenaEvent.PreEnter event) {
        if (!ScmeKubeEvents.PRE_ENTER.hasListeners()) {
            return;
        }
        ScmeKubeEvents.PreEnterArenaKubeEvent kubeEvent = new ScmeKubeEvents.PreEnterArenaKubeEvent(event);
        EventResult result = ScmeKubeEvents.PRE_ENTER.post(ScriptType.SERVER, kubeEvent);
        if (result.interruptFalse() && !event.isCanceled()) {
            event.cancel();
        }
    }

    private static void onEnter(ScmeArenaEvent.Enter event) {
        if (ScmeKubeEvents.ENTER.hasListeners()) {
            ScmeKubeEvents.ENTER.post(ScriptType.SERVER, new ScmeKubeEvents.EnterArenaKubeEvent(event));
        }
    }

    private static void onExit(ScmeArenaEvent.Exit event) {
        if (ScmeKubeEvents.EXIT.hasListeners()) {
            ScmeKubeEvents.EXIT.post(ScriptType.SERVER, new ScmeKubeEvents.ExitArenaKubeEvent(event));
        }
    }

    private static void onUpdate(ScmeArenaEvent.Update event) {
        if (ScmeKubeEvents.UPDATE.hasListeners()) {
            ScmeKubeEvents.UPDATE.post(ScriptType.SERVER, new ScmeKubeEvents.UpdateArenaKubeEvent(event));
        }
    }
}
