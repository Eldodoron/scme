package com.eldodoron.scme.api.event;

import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.Event;
import org.jetbrains.annotations.Nullable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Fired on {@code NeoForge.EVENT_BUS} on the main server thread at the end of datapack reload.
 * <p>
 * Allows mods and KubeJS {@code server_scripts} to add, override, or remove reload-scoped
 * structure profiles, default activation modes, and static arenas before SCME atomically
 * commits them and bumps the live config version.
 */
public final class ScmeReloadEvent extends Event {

    private final Map<ResourceLocation, StructureProfileSpec> structureProfiles;
    private final Map<String, ArenaZone> arenas;
    private final Map<String, ArenaActivationMode.Mode> defaultAreaModes;
    private final Map<String, ArenaActivationMode.Mode> defaultModModes;

    public ScmeReloadEvent(
            @Nullable Map<ResourceLocation, StructureProfileSpec> initialProfiles,
            @Nullable Map<String, ArenaZone> initialArenas,
            @Nullable Map<String, ArenaActivationMode.Mode> initialAreaModes,
            @Nullable Map<String, ArenaActivationMode.Mode> initialModModes
    ) {
        this.structureProfiles = new LinkedHashMap<>();
        this.defaultAreaModes = new LinkedHashMap<>();
        if (initialProfiles != null) {
            this.structureProfiles.putAll(initialProfiles);
            for (StructureProfileSpec spec : initialProfiles.values()) {
                if (spec != null && spec.structureId() != null) {
                    spec.defaultMode().ifPresent(mode ->
                            this.defaultAreaModes.put(spec.structureId().toString().toLowerCase(Locale.ROOT), mode)
                    );
                }
            }
        }
        this.arenas = new LinkedHashMap<>();
        if (initialArenas != null) {
            this.arenas.putAll(initialArenas);
        }
        if (initialAreaModes != null) {
            initialAreaModes.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null) {
                    this.defaultAreaModes.put(k.trim().toLowerCase(Locale.ROOT), v);
                }
            });
        }
        this.defaultModModes = new LinkedHashMap<>();
        if (initialModModes != null) {
            initialModModes.forEach((k, v) -> {
                if (k != null && !k.isBlank() && v != null) {
                    this.defaultModModes.put(k.trim().toLowerCase(Locale.ROOT), v);
                }
            });
        }
    }

    public void registerStructureProfile(StructureProfileSpec spec) {
        if (spec == null || spec.structureId() == null) {
            return;
        }
        structureProfiles.put(spec.structureId(), spec);
        spec.defaultMode().ifPresent(mode ->
                defaultAreaModes.put(spec.structureId().toString().toLowerCase(Locale.ROOT), mode)
        );
    }

    public boolean removeStructureProfile(ResourceLocation structureId) {
        if (structureId == null) {
            return false;
        }
        boolean removedProfile = structureProfiles.remove(structureId) != null;
        boolean removedMode = defaultAreaModes.remove(structureId.toString().toLowerCase(Locale.ROOT)) != null;
        return removedProfile || removedMode;
    }

    public void registerArena(ArenaZone zone) {
        if (zone == null || zone.id().isBlank()) {
            return;
        }
        arenas.put(zone.id(), zone);
    }

    public boolean removeArena(String arenaId) {
        if (arenaId == null || arenaId.isBlank()) {
            return false;
        }
        return arenas.remove(arenaId) != null;
    }

    /**
     * Registers or clears a reload-scoped default activation mode.
     * Supports {@code mod:<namespace>}, {@code area:<id>}, or bare structure/area IDs.
     * Pass {@code null} for {@code mode} to remove a reload default.
     */
    public void setDefaultMode(String targetId, @Nullable ArenaActivationMode.Mode mode) {
        if (targetId == null || targetId.isBlank()) {
            return;
        }
        String clean = targetId.trim().toLowerCase(Locale.ROOT);
        if (clean.startsWith("mod:")) {
            String modNs = clean.substring("mod:".length()).trim();
            if (!modNs.isEmpty()) {
                if (mode == null) {
                    defaultModModes.remove(modNs);
                } else {
                    defaultModModes.put(modNs, mode);
                }
            }
            return;
        }
        String areaKey = clean.startsWith("area:") ? clean.substring("area:".length()).trim() : clean;
        if (!areaKey.isEmpty()) {
            ResourceLocation matchedRl = ResourceLocation.tryParse(areaKey);
            if (mode == null) {
                defaultAreaModes.remove(areaKey);
                if (matchedRl != null) {
                    StructureProfileSpec existing = structureProfiles.get(matchedRl);
                    if (existing != null && existing.defaultMode().isPresent()) {
                        structureProfiles.put(matchedRl, existing.withDefaultMode(java.util.Optional.empty()));
                    }
                }
            } else {
                defaultAreaModes.put(areaKey, mode);
                if (matchedRl != null) {
                    StructureProfileSpec existing = structureProfiles.get(matchedRl);
                    if (existing != null) {
                        structureProfiles.put(matchedRl, existing.withDefaultMode(java.util.Optional.of(mode)));
                    }
                }
            }
        }
    }

    public void setDefaultModMode(String modNamespace, @Nullable ArenaActivationMode.Mode mode) {
        if (modNamespace == null || modNamespace.isBlank()) {
            return;
        }
        String key = modNamespace.trim().toLowerCase(Locale.ROOT);
        if (mode == null) {
            defaultModModes.remove(key);
        } else {
            defaultModModes.put(key, mode);
        }
    }

    public Map<ResourceLocation, StructureProfileSpec> getStructureProfiles() {
        return Collections.unmodifiableMap(structureProfiles);
    }

    public Map<String, ArenaZone> getArenas() {
        return Collections.unmodifiableMap(arenas);
    }

    public Map<String, ArenaActivationMode.Mode> getDefaultAreaModes() {
        return Collections.unmodifiableMap(defaultAreaModes);
    }

    public Map<String, ArenaActivationMode.Mode> getDefaultModModes() {
        return Collections.unmodifiableMap(defaultModModes);
    }
}
