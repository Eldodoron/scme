package com.eldodoron.Scme.config;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaActivationMode;
import com.eldodoron.Scme.core.ArenaBorderStyle;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaShape;
import com.eldodoron.Scme.core.ArenaZone;
import com.eldodoron.Scme.core.StructureArenaProfiles;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Manages configuration persistence for Spatial Chunk Management Engine (SCME).
 * Handles atomic file operations and synchronization between the configuration file
 * and internal JSON backup storage for custom structures, arenas, and activation rules.
 */
public final class ConfigPersistenceManager {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STRUCTURE_MAP_TYPE = new TypeToken<Map<String, SavedStructure>>() {}.getType();
    private static final Type ARENA_MAP_TYPE = new TypeToken<Map<String, SavedArena>>() {}.getType();
    private static final Type MODE_MAP_TYPE = new TypeToken<Map<String, Object>>() {}.getType();

    public record SavedStructure(
            String id,
            String name,
            String shape,
            int radiusX,
            int radiusZ,
            int horizontalEnterPadding,
            int horizontalExitBuffer,
            int verticalEnterPadding,
            int verticalExitBuffer,
            int skyHeadroom,
            String borderStyle,
            int borderColor,
            float borderAlpha
    ) {
        public SavedStructure(
                String id,
                String name,
                String shape,
                int radiusX,
                int radiusZ,
                int horizontalEnterPadding,
                int horizontalExitBuffer,
                int verticalEnterPadding,
                int verticalExitBuffer,
                int skyHeadroom
        ) {
            this(id, name, shape, radiusX, radiusZ, horizontalEnterPadding, horizontalExitBuffer, verticalEnterPadding, verticalExitBuffer, skyHeadroom, "DEFAULT", 0, 0.80f);
        }

        public String getSafeBorderStyle() {
            return borderStyle != null ? borderStyle : "DEFAULT";
        }

        public float getSafeBorderAlpha() {
            return borderAlpha > 0.05f ? borderAlpha : 0.80f;
        }
    }

    public record SavedArena(
            String id,
            String name,
            String dimension,
            int centerChunkX,
            int centerChunkZ,
            int radiusX,
            int radiusZ,
            String shape,
            int enterRadiusBlocks,
            int exitRadiusBlocks
    ) {}

    private ConfigPersistenceManager() {
    }

    public static Path getStorageDirectory() {
        Path base = null;
        try {
            if (net.neoforged.fml.loading.FMLPaths.CONFIGDIR != null) {
                base = net.neoforged.fml.loading.FMLPaths.CONFIGDIR.get();
            }
        } catch (Throwable ignored) {
        }
        if (base == null) {
            base = Path.of("config");
        }
        return base.resolve("scme");
    }

    private static void atomicWrite(Path targetFile, String content) throws IOException {
        Path parent = targetFile.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Path tempFile = targetFile.resolveSibling(targetFile.getFileName().toString() + ".tmp");
        Files.writeString(tempFile, content, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        try {
            Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static void saveStructureProfile(StructureArenaProfiles.Profile profile) {
        if (profile == null || profile.structureId().isBlank()) return;

        // Register in-memory immediately
        StructureArenaProfiles.register(profile);

        // Persist to JSON backup layer
        Map<String, SavedStructure> saved = loadSavedStructuresFromJson();
        saved.put(profile.structureId(), new SavedStructure(
                profile.structureId(),
                profile.friendlyName(),
                profile.preferredShape().name(),
                profile.customChunkRadiusX(),
                profile.customChunkRadiusZ(),
                profile.horizontalEnterPaddingBlocks(),
                profile.horizontalExitBufferBlocks(),
                profile.verticalEnterPaddingBlocks(),
                profile.verticalExitBufferBlocks(),
                profile.extraSkyHeadroomBlocks(),
                profile.borderStyle() != null ? profile.borderStyle().name() : "DEFAULT",
                profile.borderColor(),
                profile.borderAlpha()
        ));
        writeSavedStructuresToJson(saved);

        // Mirror into NeoForge TOML config and save
        syncStructuresToTomlConfig(saved);
    }

    public static boolean removeStructureProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return false;

        boolean removed = StructureArenaProfiles.unregister(structureId);

        Map<String, SavedStructure> saved = loadSavedStructuresFromJson();
        boolean removedJson = saved.remove(structureId) != null;
        String alias = ArenaActivationMode.getModOrStructureAlias(structureId);
        if (alias != null && saved.remove(alias) != null) {
            removedJson = true;
        }
        if (removedJson) {
            writeSavedStructuresToJson(saved);
            syncStructuresToTomlConfig(saved);
            return true;
        }

        return removed;
    }

    public static Map<String, SavedStructure> loadSavedStructuresFromJson() {
        Path file = getStorageDirectory().resolve("user_structures.json");
        if (!Files.exists(file)) {
            return new LinkedHashMap<>();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, SavedStructure> map = GSON.fromJson(json, STRUCTURE_MAP_TYPE);
            return map != null ? new LinkedHashMap<>(map) : new LinkedHashMap<>();
        } catch (Exception e) {
            Scme.LOGGER.error("[Persistence] Failed to read user_structures.json fallback; keeping in-memory entries", e);
            return new LinkedHashMap<>();
        }
    }

    private static void writeSavedStructuresToJson(Map<String, SavedStructure> structures) {
        Path file = getStorageDirectory().resolve("user_structures.json");
        try {
            String json = GSON.toJson(structures);
            atomicWrite(file, json);
        } catch (Exception e) {
            Scme.LOGGER.error("[Persistence] Failed to write user_structures.json", e);
        }
    }

    private static final java.util.concurrent.atomic.AtomicBoolean IS_SYNCING_CONFIG = new java.util.concurrent.atomic.AtomicBoolean(false);

    private static void syncStructuresToTomlConfig(Map<String, SavedStructure> structures) {
        if (!ScmeConfig.COMMON_SPEC.isLoaded()) return;
        if (!IS_SYNCING_CONFIG.compareAndSet(false, true)) {
            return; // Prevent recursive re-entry when ModConfigSpec.save() triggers reload events
        }
        try {
            List<String> formatted = new ArrayList<>();
            for (SavedStructure s : structures.values()) {
                if (s == null || s.id() == null || s.id().isBlank()) continue;
                String safeName = (s.name() != null && !s.name().isBlank()) ? s.name() : s.id();
                String safeShape = (s.shape() != null && !s.shape().isBlank()) ? s.shape().toLowerCase(Locale.ROOT) : "square";
                formatted.add(String.format(
                        Locale.ROOT,
                        "%s;%s;%s;%d;%d;%d;%d;%d;%d;%d;%s;#%06X;%.2f",
                        s.id(),
                        safeName,
                        safeShape,
                        s.horizontalEnterPadding(),
                        s.horizontalExitBuffer(),
                        s.verticalEnterPadding(),
                        s.verticalExitBuffer(),
                        s.skyHeadroom(),
                        s.radiusX(),
                        s.radiusZ(),
                        s.getSafeBorderStyle().toLowerCase(Locale.ROOT),
                        s.borderColor() & 0xFFFFFF,
                        s.getSafeBorderAlpha()
                ));
            }

            List<? extends String> current = ScmeConfig.CUSTOM_STRUCTURES.get();
            if (current != null && current.equals(formatted)) {
                return;
            }

            ScmeConfig.CUSTOM_STRUCTURES.set(formatted);
            ScmeConfig.COMMON_SPEC.save();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to flush CUSTOM_STRUCTURES to TOML spec", e);
        } finally {
            IS_SYNCING_CONFIG.set(false);
        }
    }

    public static void saveCustomArena(ArenaZone zone) {
        if (zone == null || zone.id().isBlank()) return;

        ArenaDetector.registerCustomArena(zone);

        Map<String, SavedArena> saved = loadSavedArenasFromJson();
        saved.put(zone.id(), new SavedArena(
                zone.id(),
                zone.displayName(),
                zone.dimensionId().toString(),
                zone.centerChunkX(),
                zone.centerChunkZ(),
                zone.chunkRadius(),
                zone.chunkRadiusZ(),
                zone.shape().name(),
                zone.enterRadiusBlocks(),
                zone.exitRadiusBlocks()
        ));
        writeSavedArenasToJson(saved);

        syncArenasToTomlConfig(saved);
    }

    public static boolean removeCustomArena(String arenaId) {
        if (arenaId == null || arenaId.isBlank()) return false;

        boolean removed = ArenaDetector.unregisterCustomArena(arenaId);

        Map<String, SavedArena> saved = loadSavedArenasFromJson();
        if (saved.remove(arenaId) != null) {
            writeSavedArenasToJson(saved);
            syncArenasToTomlConfig(saved);
            return true;
        }

        return removed;
    }

    public static Map<String, SavedArena> loadSavedArenasFromJson() {
        Path file = getStorageDirectory().resolve("user_arenas.json");
        if (!Files.exists(file)) {
            return new LinkedHashMap<>();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, SavedArena> map = GSON.fromJson(json, ARENA_MAP_TYPE);
            return map != null ? new LinkedHashMap<>(map) : new LinkedHashMap<>();
        } catch (Exception e) {
            Scme.LOGGER.error("[Persistence] Failed to read user_arenas.json fallback", e);
            return new LinkedHashMap<>();
        }
    }

    private static void writeSavedArenasToJson(Map<String, SavedArena> arenas) {
        Path file = getStorageDirectory().resolve("user_arenas.json");
        try {
            String json = GSON.toJson(arenas);
            atomicWrite(file, json);
        } catch (Exception e) {
            Scme.LOGGER.error("[Persistence] Failed to write user_arenas.json", e);
        }
    }

    private static void syncArenasToTomlConfig(Map<String, SavedArena> arenas) {
        if (!ScmeConfig.COMMON_SPEC.isLoaded()) return;
        if (!IS_SYNCING_CONFIG.compareAndSet(false, true)) {
            return;
        }
        try {
            List<String> formatted = new ArrayList<>();
            for (SavedArena a : arenas.values()) {
                formatted.add(String.format(
                        Locale.ROOT,
                        "%s;%s;%s;%d;%d;%d;%d;%d;%s;%d",
                        a.id(),
                        a.name(),
                        a.dimension(),
                        a.centerChunkX(),
                        a.centerChunkZ(),
                        a.radiusX(),
                        a.enterRadiusBlocks(),
                        a.exitRadiusBlocks(),
                        a.shape().toLowerCase(Locale.ROOT),
                        a.radiusZ()
                ));
            }

            List<? extends String> current = ScmeConfig.CUSTOM_ARENAS.get();
            if (current != null && current.equals(formatted)) {
                return;
            }

            ScmeConfig.CUSTOM_ARENAS.set(formatted);
            ScmeConfig.COMMON_SPEC.save();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to flush CUSTOM_ARENAS to TOML spec", e);
        } finally {
            IS_SYNCING_CONFIG.set(false);
        }
    }

    public static void saveGlobalMode(ArenaActivationMode.Mode mode) {
        ArenaActivationMode.setGlobalMode(mode);

        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                ScmeConfig.GLOBAL_ACTIVATION_MODE.set(mode.id());
                ScmeConfig.COMMON_SPEC.save();
            } catch (Exception e) {
                Scme.LOGGER.warn("[Persistence] Failed to save GLOBAL_ACTIVATION_MODE to TOML", e);
            }
        }
    }

    public static void saveTargetModeRule(String key, ArenaActivationMode.Mode mode) {
        if (key == null || key.isBlank()) return;

        String cleanKey = key.trim().toLowerCase(Locale.ROOT);
        String prefix;
        String aliasTarget = null;
        if (cleanKey.startsWith("entity:")) {
            String entityId = cleanKey.substring("entity:".length()).trim();
            ArenaActivationMode.setEntityEnabled(entityId, mode != ArenaActivationMode.Mode.DISABLED);
            prefix = "entity:" + entityId;
            String alias = ArenaActivationMode.getModOrStructureAlias(entityId);
            if (alias != null) {
                aliasTarget = "entity:" + alias;
            }
        } else if (cleanKey.startsWith("mod:")) {
            String modId = cleanKey.substring("mod:".length()).trim();
            ArenaActivationMode.setModMode(modId, mode);
            prefix = "mod:" + modId;
            String alias = ArenaActivationMode.getModOrStructureAlias(modId);
            if (alias != null) {
                aliasTarget = "mod:" + alias;
            }
        } else if (cleanKey.startsWith("area:")) {
            String areaId = cleanKey.substring("area:".length()).trim();
            ArenaActivationMode.setAreaMode(areaId, mode);
            prefix = "area:" + areaId;
            String alias = ArenaActivationMode.getModOrStructureAlias(areaId);
            if (alias != null) {
                aliasTarget = "area:" + alias;
            }
        } else {
            ArenaActivationMode.setAreaMode(cleanKey, mode);
            prefix = "area:" + cleanKey;
            String alias = ArenaActivationMode.getModOrStructureAlias(cleanKey);
            if (alias != null) {
                aliasTarget = "area:" + alias;
            }
        }

        if (!ScmeConfig.COMMON_SPEC.isLoaded()) return;

        List<String> currentRules = new ArrayList<>(ScmeConfig.PER_TARGET_MODE_RULES.get());

        final String finalAliasTarget = aliasTarget;
        // Remove existing rule for this target or its alias if present
        currentRules.removeIf(r -> {
            int eq = r.indexOf('=');
            if (eq > 0) {
                String k = r.substring(0, eq).trim().toLowerCase(Locale.ROOT);
                if (k.equals(cleanKey) || k.equals(prefix)) return true;
                if (finalAliasTarget != null && k.equals(finalAliasTarget)) return true;
                if (!cleanKey.startsWith("entity:") && !cleanKey.startsWith("mod:")) {
                    if (k.equals("area:" + cleanKey) || ("area:" + k).equals(cleanKey)) return true;
                    if (finalAliasTarget != null && (k.equals(finalAliasTarget) || ("area:" + k).equals(finalAliasTarget))) return true;
                }
            }
            return false;
        });

        if (mode != null) {
            currentRules.add(prefix + "=" + mode.id());
        } else if (prefix.startsWith("area:")) {
            String areaId = prefix.substring("area:".length()).trim();
            if (ArenaActivationMode.getDefaultAreaMode(areaId) != null) {
                currentRules.add(prefix + "=follow_global");
            }
        }

        try {
            ScmeConfig.PER_TARGET_MODE_RULES.set(currentRules);
            ScmeConfig.COMMON_SPEC.save();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to save PER_TARGET_MODE_RULES to TOML", e);
        }
    }

    public static void saveCustomStructureStrings(List<String> rawEntries) {
        if (rawEntries == null) return;
        Map<String, SavedStructure> saved = loadSavedStructuresFromJson();
        // Retain customized built-in structure profile overrides, only replace custom profiles
        saved.entrySet().removeIf(e -> e.getKey() == null || e.getValue() == null || !StructureArenaProfiles.isBuiltIn(e.getKey()));

        StructureArenaProfiles.resetToBuiltInDefaults();
        // Re-register retained built-in overrides in memory
        for (SavedStructure s : saved.values()) {
            if (s.id() == null || s.id().isBlank()) continue;
            String safeName = (s.name() != null && !s.name().isBlank()) ? s.name() : s.id();
            String safeShape = (s.shape() != null && !s.shape().isBlank()) ? s.shape() : "SQUARE";
            StructureArenaProfiles.Profile p = new StructureArenaProfiles.Profile(
                    s.id(),
                    safeName,
                    ArenaShape.fromString(safeShape, ArenaShape.SQUARE),
                    s.horizontalEnterPadding(),
                    s.horizontalExitBuffer(),
                    s.verticalEnterPadding(),
                    s.verticalExitBuffer(),
                    s.skyHeadroom(),
                    s.radiusX(),
                    s.radiusZ(),
                    ArenaBorderStyle.fromString(s.getSafeBorderStyle(), ArenaBorderStyle.DEFAULT),
                    s.borderColor(),
                    s.getSafeBorderAlpha()
            );
            StructureArenaProfiles.register(p);
        }

        // Register and store new custom entries
        for (String raw : rawEntries) {
            StructureArenaProfiles.Profile p = StructureArenaProfiles.parseProfile(raw);
            if (p != null) {
                StructureArenaProfiles.register(p);
                saved.put(p.structureId(), new SavedStructure(
                        p.structureId(),
                        p.friendlyName(),
                        p.preferredShape().name(),
                        p.customChunkRadiusX(),
                        p.customChunkRadiusZ(),
                        p.horizontalEnterPaddingBlocks(),
                        p.horizontalExitBufferBlocks(),
                        p.verticalEnterPaddingBlocks(),
                        p.verticalExitBufferBlocks(),
                        p.extraSkyHeadroomBlocks(),
                        p.borderStyle() != null ? p.borderStyle().name() : "DEFAULT",
                        p.borderColor(),
                        p.borderAlpha()
                ));
            }
        }
        writeSavedStructuresToJson(saved);
        syncStructuresToTomlConfig(saved);
    }

    public static void saveCustomArenaStrings(List<String> rawEntries) {
        if (rawEntries == null) return;
        Map<String, SavedArena> saved = new LinkedHashMap<>();
        for (String raw : rawEntries) {
            ArenaZone zone = ArenaDetector.parseCustomArenaEntry(raw);
            if (zone != null) {
                saved.put(zone.id(), new SavedArena(
                        zone.id(),
                        zone.displayName(),
                        zone.dimensionId().toString(),
                        zone.centerChunkX(),
                        zone.centerChunkZ(),
                        zone.chunkRadius(),
                        zone.chunkRadiusZ(),
                        zone.shape().name(),
                        zone.enterRadiusBlocks(),
                        zone.exitRadiusBlocks()
                ));
            }
        }
        writeSavedArenasToJson(saved);
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            ScmeConfig.CUSTOM_ARENAS.set(new ArrayList<>(rawEntries));
        }
    }

    public static void reconcileAllOnLoad() {
        // Reconcile custom structures
        Map<String, SavedStructure> jsonStructures = loadSavedStructuresFromJson();
        boolean tomlNeedsUpdate = false;

        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            List<? extends String> tomlEntries = ScmeConfig.CUSTOM_STRUCTURES.get();
            for (String raw : tomlEntries) {
                StructureArenaProfiles.Profile p = StructureArenaProfiles.parseProfile(raw);
                if (p != null) {
                    StructureArenaProfiles.register(p);
                    if (!jsonStructures.containsKey(p.structureId())) {
                        jsonStructures.put(p.structureId(), new SavedStructure(
                                p.structureId(),
                                p.friendlyName(),
                                p.preferredShape().name(),
                                p.customChunkRadiusX(),
                                p.customChunkRadiusZ(),
                                p.horizontalEnterPaddingBlocks(),
                                p.horizontalExitBufferBlocks(),
                                p.verticalEnterPaddingBlocks(),
                                p.verticalExitBufferBlocks(),
                                p.extraSkyHeadroomBlocks(),
                                p.borderStyle() != null ? p.borderStyle().name() : "DEFAULT",
                                p.borderColor(),
                                p.borderAlpha()
                        ));
                    }
                }
            }

            // Restore structures that were in JSON (and upgrade legacy minimal vertical values to new built-in defaults)
            for (SavedStructure s : new ArrayList<>(jsonStructures.values())) {
                if (s == null || s.id() == null || s.id().isBlank()) continue;
                String safeName = (s.name() != null && !s.name().isBlank()) ? s.name() : s.id();
                String safeShape = (s.shape() != null && !s.shape().isBlank()) ? s.shape() : "SQUARE";
                StructureArenaProfiles.Profile builtIn = StructureArenaProfiles.getBuiltInProfile(s.id());
                int vEnter = builtIn != null ? Math.max(s.verticalEnterPadding(), builtIn.verticalEnterPaddingBlocks()) : s.verticalEnterPadding();
                int vExit = (builtIn != null && s.verticalExitBuffer() <= 12 && builtIn.verticalExitBufferBlocks() > s.verticalExitBuffer())
                        ? builtIn.verticalExitBufferBlocks()
                        : s.verticalExitBuffer();
                int sky = (builtIn != null && s.skyHeadroom() <= 20 && builtIn.extraSkyHeadroomBlocks() > s.skyHeadroom())
                        ? builtIn.extraSkyHeadroomBlocks()
                        : s.skyHeadroom();
                if (vEnter != s.verticalEnterPadding() || vExit != s.verticalExitBuffer() || sky != s.skyHeadroom()
                        || !safeName.equals(s.name()) || !safeShape.equals(s.shape())) {
                    s = new SavedStructure(
                            s.id(),
                            safeName,
                            safeShape,
                            s.radiusX(),
                            s.radiusZ(),
                            s.horizontalEnterPadding(),
                            s.horizontalExitBuffer(),
                            vEnter,
                            vExit,
                            sky,
                            s.getSafeBorderStyle(),
                            s.borderColor(),
                            s.getSafeBorderAlpha()
                    );
                    jsonStructures.put(s.id(), s);
                    tomlNeedsUpdate = true;
                }
                StructureArenaProfiles.Profile restored = new StructureArenaProfiles.Profile(
                        s.id(),
                        safeName,
                        ArenaShape.fromString(safeShape, ArenaShape.SQUARE),
                        s.horizontalEnterPadding(),
                        s.horizontalExitBuffer(),
                        s.verticalEnterPadding(),
                        s.verticalExitBuffer(),
                        s.skyHeadroom(),
                        s.radiusX(),
                        s.radiusZ(),
                        ArenaBorderStyle.fromString(s.getSafeBorderStyle(), ArenaBorderStyle.DEFAULT),
                        s.borderColor(),
                        s.getSafeBorderAlpha()
                );
                StructureArenaProfiles.register(restored);
                String sid = s.id();
                boolean existsInToml = tomlEntries.stream().anyMatch(e -> e != null && (e.startsWith(sid + ";") || e.startsWith(sid + "|") || e.trim().equals(sid)));
                if (!existsInToml) {
                    tomlNeedsUpdate = true;
                }
            }

            writeSavedStructuresToJson(jsonStructures);
            if (tomlNeedsUpdate) {
                syncStructuresToTomlConfig(jsonStructures);
            }
        }

        // Reconcile custom arenas
        Map<String, SavedArena> jsonArenas = loadSavedArenasFromJson();
        for (SavedArena a : jsonArenas.values()) {
            if (a == null || a.id() == null || a.id().isBlank()) continue;
            ArenaShape shape = ArenaShape.fromString(a.shape(), ArenaShape.CIRCLE);
            String rawDim = a.dimension() != null ? a.dimension().trim() : "";
            ResourceLocation dimLoc = !rawDim.isEmpty() ? ResourceLocation.tryParse(rawDim) : null;
            if (dimLoc == null) {
                Scme.LOGGER.warn("[Persistence] Invalid dimension '{}' in user arena '{}'; defaulting to minecraft:overworld", a.dimension(), a.id());
                dimLoc = net.minecraft.world.level.Level.OVERWORLD.location();
            }
            String safeArenaName = (a.name() != null && !a.name().isBlank()) ? a.name() : a.id();
            ArenaZone zone = new ArenaZone(
                    a.id(),
                    safeArenaName,
                    dimLoc,
                    a.centerChunkX(),
                    a.centerChunkZ(),
                    a.radiusX(),
                    a.radiusZ(),
                    shape,
                    a.enterRadiusBlocks(),
                    a.enterRadiusBlocks(),
                    a.exitRadiusBlocks(),
                    a.exitRadiusBlocks(),
                    -1024,
                    1024,
                    10,
                    false
            );
            ArenaDetector.registerCustomArena(zone);
        }
    }
}
