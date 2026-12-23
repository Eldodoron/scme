package com.eldodoron.scme.config;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.StructureArenaProfiles;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Manages configuration persistence for Spatial Chunk Management Engine (SCME).
 * Handles atomic file operations and synchronization between the configuration file
 * and internal JSON backup storage for custom structures, arenas, and activation rules.
 */
public final class ConfigPersistenceManager {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type STRUCTURE_MAP_TYPE = new TypeToken<Map<String, SavedStructure>>() {}.getType();
    private static final Type ARENA_MAP_TYPE = new TypeToken<Map<String, SavedArena>>() {}.getType();
    private static final Object IO_LOCK = new Object();
    private static final java.util.concurrent.atomic.AtomicBoolean IS_SYNCING_CONFIG = new java.util.concurrent.atomic.AtomicBoolean(false);
    private static final ThreadLocal<Integer> BATCH_DEPTH = ThreadLocal.withInitial(() -> 0);
    private static final ThreadLocal<Boolean> BATCH_TOML_DIRTY = ThreadLocal.withInitial(() -> false);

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

    /**
     * Executes a group of persistence operations while deferring TOML disk flushes until the outermost
     * batch completes, ensuring Cloth Config Save & Quit writes {@code scme-common.toml} at most once.
     */
    public static void runBatched(Runnable action) {
        int depth = BATCH_DEPTH.get();
        BATCH_DEPTH.set(depth + 1);
        try {
            action.run();
        } finally {
            int remaining = BATCH_DEPTH.get() - 1;
            if (remaining <= 0) {
                BATCH_DEPTH.remove();
                boolean dirty = Boolean.TRUE.equals(BATCH_TOML_DIRTY.get());
                BATCH_TOML_DIRTY.remove();
                if (dirty) {
                    flushTomlNow();
                }
            } else {
                BATCH_DEPTH.set(remaining);
            }
        }
    }

    public static void markTomlDirty() {
        if (BATCH_DEPTH.get() > 0) {
            BATCH_TOML_DIRTY.set(true);
        } else {
            flushTomlNow();
        }
    }

    private static void flushTomlNow() {
        if (!ScmeConfig.COMMON_SPEC.isLoaded()) return;
        if (!IS_SYNCING_CONFIG.compareAndSet(false, true)) {
            return; // Prevent recursive re-entry when ModConfigSpec.save() triggers reload events
        }
        try {
            ScmeConfig.COMMON_SPEC.save();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to save TOML config spec", e);
        } finally {
            IS_SYNCING_CONFIG.set(false);
        }
    }

    private static void atomicWrite(Path targetFile, String content) throws IOException {
        synchronized (IO_LOCK) {
            Path parent = targetFile.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Path tempFile = Files.createTempFile(parent, targetFile.getFileName().toString() + ".", ".tmp");
            try {
                Files.writeString(tempFile, content, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
                try {
                    Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                try {
                    Files.deleteIfExists(tempFile);
                } catch (IOException ignored) {
                }
                throw e;
            }
        }
    }

    public static void saveStructureProfile(StructureArenaProfiles.Profile profile) {
        if (profile == null || profile.structureId().isBlank()) return;

        // Register in-memory immediately
        StructureArenaProfiles.register(profile);

        // Persist to JSON backup layer
        Map<String, SavedStructure> saved;
        synchronized (IO_LOCK) {
            saved = loadSavedStructuresFromJson();
            saved.entrySet().removeIf(e -> e.getKey() != null && e.getKey().equalsIgnoreCase(profile.structureId()));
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
        }

        // Mirror into NeoForge TOML config and save (or defer if batched)
        syncStructuresToTomlConfig(saved);
    }

    public static boolean removeStructureProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return false;

        boolean removed = StructureArenaProfiles.unregister(structureId);

        String cleanId = structureId.trim();
        String alias = ArenaActivationMode.getModOrStructureAlias(cleanId);
        Map<String, SavedStructure> saved;
        boolean removedJson;
        synchronized (IO_LOCK) {
            saved = loadSavedStructuresFromJson();
            removedJson = saved.entrySet().removeIf(e -> {
                String k = e.getKey();
                if (k == null) return false;
                return k.equalsIgnoreCase(cleanId) || (alias != null && k.equalsIgnoreCase(alias));
            });
            if (removedJson) {
                writeSavedStructuresToJson(saved);
            }
        }
        if (removed || removedJson) {
            syncStructuresToTomlConfig(saved);
            return true;
        }
        return false;
    }

    public static Map<String, SavedStructure> loadSavedStructuresFromJson() {
        synchronized (IO_LOCK) {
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

    private static void syncStructuresToTomlConfig(Map<String, SavedStructure> structures) {
        if (!ScmeConfig.COMMON_SPEC.isLoaded() || IS_SYNCING_CONFIG.get()) return;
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
            markTomlDirty();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to flush CUSTOM_STRUCTURES to TOML spec", e);
        }
    }

    public static void saveCustomArena(ArenaZone zone) {
        if (zone == null || zone.id().isBlank()) return;

        ArenaDetector.registerConfigArena(zone);

        Map<String, SavedArena> saved;
        synchronized (IO_LOCK) {
            saved = loadSavedArenasFromJson();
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
        }

        syncArenasToTomlConfig(saved);
    }

    public static boolean removeCustomArena(String arenaId) {
        if (arenaId == null || arenaId.isBlank()) return false;

        boolean removed = ArenaDetector.unregisterCustomArena(arenaId);

        Map<String, SavedArena> saved;
        boolean removedJson;
        synchronized (IO_LOCK) {
            saved = loadSavedArenasFromJson();
            removedJson = saved.remove(arenaId) != null;
            if (removedJson) {
                writeSavedArenasToJson(saved);
            }
        }
        if (removed || removedJson) {
            syncArenasToTomlConfig(saved);
            return true;
        }
        return false;
    }

    public static Map<String, SavedArena> loadSavedArenasFromJson() {
        synchronized (IO_LOCK) {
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
        if (!ScmeConfig.COMMON_SPEC.isLoaded() || IS_SYNCING_CONFIG.get()) return;
        try {
            List<String> formatted = new ArrayList<>();
            for (SavedArena a : arenas.values()) {
                if (a == null || a.id() == null || a.id().isBlank()) continue;
                String safeName = (a.name() != null && !a.name().isBlank()) ? a.name() : a.id();
                String safeDim = (a.dimension() != null && !a.dimension().isBlank())
                        ? a.dimension().trim()
                        : net.minecraft.world.level.Level.OVERWORLD.location().toString();
                String safeShape = (a.shape() != null && !a.shape().isBlank())
                        ? a.shape().trim().toLowerCase(Locale.ROOT)
                        : "circle";
                int safeRadiusZ = a.radiusZ() > 0 ? a.radiusZ() : a.radiusX();
                formatted.add(String.format(
                        Locale.ROOT,
                        "%s;%s;%s;%d;%d;%d;%d;%d;%s;%d",
                        a.id(),
                        safeName,
                        safeDim,
                        a.centerChunkX(),
                        a.centerChunkZ(),
                        a.radiusX(),
                        a.enterRadiusBlocks(),
                        a.exitRadiusBlocks(),
                        safeShape,
                        safeRadiusZ
                ));
            }

            List<? extends String> current = ScmeConfig.CUSTOM_ARENAS.get();
            if (current != null && current.equals(formatted)) {
                return;
            }

            ScmeConfig.CUSTOM_ARENAS.set(formatted);
            markTomlDirty();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to flush CUSTOM_ARENAS to TOML spec", e);
        }
    }

    public static void saveGlobalMode(ArenaActivationMode.Mode mode) {
        ArenaActivationMode.setGlobalMode(mode);

        if (ScmeConfig.COMMON_SPEC.isLoaded() && !IS_SYNCING_CONFIG.get()) {
            try {
                ScmeConfig.GLOBAL_ACTIVATION_MODE.set(mode.id());
                markTomlDirty();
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

        if (!ScmeConfig.COMMON_SPEC.isLoaded() || IS_SYNCING_CONFIG.get()) return;

        List<String> currentRules = new ArrayList<>(ScmeConfig.PER_TARGET_MODE_RULES.get());

        final String finalAliasTarget = aliasTarget;
        // Remove existing rule for this target or its alias if present
        currentRules.removeIf(r -> {
            if (r == null) {
                return true;
            }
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
            markTomlDirty();
        } catch (Exception e) {
            Scme.LOGGER.warn("[Persistence] Failed to save PER_TARGET_MODE_RULES to TOML", e);
        }
    }

    public static void saveCustomStructureStrings(List<String> rawEntries) {
        if (rawEntries == null) return;
        Map<String, SavedStructure> saved;
        synchronized (IO_LOCK) {
            saved = loadSavedStructuresFromJson();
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
                    saved.entrySet().removeIf(e -> e.getKey() != null && e.getKey().equalsIgnoreCase(p.structureId()));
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
        }
        syncStructuresToTomlConfig(saved);
    }

    public static void saveCustomArenaStrings(List<String> rawEntries) {
        if (rawEntries == null) return;
        Map<String, SavedArena> saved = new LinkedHashMap<>();
        List<ArenaZone> parsedZones = new ArrayList<>();
        for (String raw : rawEntries) {
            ArenaZone zone = ArenaDetector.parseCustomArenaEntry(raw);
            if (zone != null) {
                parsedZones.add(zone);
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
        ArenaDetector.replaceConfigArenas(parsedZones);
        synchronized (IO_LOCK) {
            writeSavedArenasToJson(saved);
        }
        if (ScmeConfig.COMMON_SPEC.isLoaded() && !IS_SYNCING_CONFIG.get()) {
            try {
                ScmeConfig.CUSTOM_ARENAS.set(new ArrayList<>(rawEntries));
                markTomlDirty();
            } catch (Exception e) {
                Scme.LOGGER.warn("[Persistence] Failed to flush CUSTOM_ARENAS to TOML spec", e);
            }
        }
    }

    public static void reconcileAllOnLoad() {
        List<ArenaZone> reconciledArenas = reconcileAllOnLoadReturningArenas();
        ArenaDetector.mergeConfigArenas(reconciledArenas);
    }

    /**
     * Reconciles custom structures (registering directly into {@link StructureArenaProfiles}) and
     * custom arenas (backfilling TOML-only arenas into {@code user_arenas.json} without acquiring
     * {@link ArenaDetector}'s arena map lock), returning the full reconciled custom-arena list so
     * {@link ArenaDetector} can publish it atomically.
     */
    public static List<ArenaZone> reconcileAllOnLoadReturningArenas() {
        // Reconcile custom structures (faithfully preserving user-saved vertical tuning without upward clamps)
        Map<String, SavedStructure> jsonStructures;
        boolean tomlNeedsUpdate = false;
        boolean jsonModified = false;
        boolean tomlLoaded = ScmeConfig.COMMON_SPEC.isLoaded();
        List<? extends String> tomlEntries = tomlLoaded ? ScmeConfig.CUSTOM_STRUCTURES.get() : Collections.emptyList();

        synchronized (IO_LOCK) {
            jsonStructures = loadSavedStructuresFromJson();

            Set<String> tomlStructureIdsLower = new HashSet<>();
            if (tomlLoaded) {
                for (String raw : tomlEntries) {
                    StructureArenaProfiles.Profile p = StructureArenaProfiles.parseProfile(raw);
                    if (p != null) {
                        tomlStructureIdsLower.add(p.structureId().toLowerCase(Locale.ROOT));
                        StructureArenaProfiles.register(p);
                        SavedStructure fromToml = new SavedStructure(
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
                        );
                        String existingKey = null;
                        for (String k : jsonStructures.keySet()) {
                            if (k != null && k.equalsIgnoreCase(p.structureId())) {
                                existingKey = k;
                                break;
                            }
                        }
                        if (existingKey == null) {
                            jsonStructures.put(p.structureId(), fromToml);
                            jsonModified = true;
                        } else {
                            SavedStructure existing = jsonStructures.get(existingKey);
                            // Direct manual edits in scme-common.toml take precedence over stale JSON backups
                            if (!fromToml.equals(existing)) {
                                if (!existingKey.equals(p.structureId())) {
                                    jsonStructures.remove(existingKey);
                                }
                                jsonStructures.put(p.structureId(), fromToml);
                                jsonModified = true;
                            }
                        }
                    }
                }
            }

            // Restore structures from JSON without overriding user-lowered vertical sliders
            for (SavedStructure s : new ArrayList<>(jsonStructures.values())) {
                if (s == null || s.id() == null || s.id().isBlank()) continue;
                String safeName = (s.name() != null && !s.name().isBlank()) ? s.name() : s.id();
                String safeShape = (s.shape() != null && !s.shape().isBlank()) ? s.shape() : "SQUARE";
                int vEnter = Math.max(0, s.verticalEnterPadding());
                int vExit = Math.clamp(s.verticalExitBuffer(), 4, 64);
                int sky = Math.clamp(s.skyHeadroom(), 0, 128);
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
                    jsonModified = true;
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
                if (tomlLoaded) {
                    if (!tomlStructureIdsLower.contains(s.id().toLowerCase(Locale.ROOT))) {
                        tomlNeedsUpdate = true;
                    }
                }
            }

            if (jsonModified) {
                writeSavedStructuresToJson(jsonStructures);
            }
        }

        if (tomlLoaded && tomlNeedsUpdate) {
            syncStructuresToTomlConfig(jsonStructures);
        }

        List<? extends String> tomlArenaEntries = tomlLoaded ? ScmeConfig.CUSTOM_ARENAS.get() : Collections.emptyList();
        return reconcileCustomArenasReturningZones(tomlArenaEntries, tomlLoaded);
    }

    /**
     * Reconciles TOML custom-arena entries with {@code user_arenas.json}, letting direct manual
     * TOML edits override stale JSON entries while backfilling any TOML-only entries into JSON
     * so subsequent {@code /scme register} or {@code /scme remove} calls never wipe them.
     */
    public static void reconcileCustomArenas(List<? extends String> tomlArenaEntries, boolean tomlLoaded) {
        List<ArenaZone> reconciled = reconcileCustomArenasReturningZones(tomlArenaEntries, tomlLoaded);
        ArenaDetector.mergeConfigArenas(reconciled);
    }

    private static List<ArenaZone> reconcileCustomArenasReturningZones(
            List<? extends String> tomlArenaEntries,
            boolean tomlLoaded
    ) {
        List<? extends String> safeTomlEntries = tomlArenaEntries != null ? tomlArenaEntries : Collections.emptyList();
        Map<String, SavedArena> jsonArenas;
        boolean arenasJsonModified = false;
        boolean arenasTomlNeedsUpdate = false;
        List<ArenaZone> reconciledZones = new ArrayList<>();

        synchronized (IO_LOCK) {
            jsonArenas = loadSavedArenasFromJson();
            Set<String> tomlArenaIds = new HashSet<>();

            if (tomlLoaded) {
                for (String raw : safeTomlEntries) {
                    ArenaZone parsed = ArenaDetector.parseCustomArenaEntry(raw);
                    if (parsed != null) {
                        tomlArenaIds.add(parsed.id());
                        SavedArena fromToml = new SavedArena(
                                parsed.id(),
                                parsed.displayName(),
                                parsed.dimensionId().toString(),
                                parsed.centerChunkX(),
                                parsed.centerChunkZ(),
                                parsed.chunkRadius(),
                                parsed.chunkRadiusZ(),
                                parsed.shape().name(),
                                parsed.enterRadiusBlocks(),
                                parsed.exitRadiusBlocks()
                        );
                        SavedArena existing = jsonArenas.get(parsed.id());
                        if (!fromToml.equals(existing)) {
                            jsonArenas.put(parsed.id(), fromToml);
                            arenasJsonModified = true;
                        }
                    }
                }
            }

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
                int safeRadiusZ = a.radiusZ() > 0 ? a.radiusZ() : a.radiusX();
                reconciledZones.add(new ArenaZone(
                        a.id(),
                        safeArenaName,
                        dimLoc,
                        a.centerChunkX(),
                        a.centerChunkZ(),
                        a.radiusX(),
                        safeRadiusZ,
                        shape,
                        a.enterRadiusBlocks(),
                        a.enterRadiusBlocks(),
                        a.exitRadiusBlocks(),
                        a.exitRadiusBlocks(),
                        -1024,
                        1024,
                        10,
                        false
                ));
                if (tomlLoaded && !tomlArenaIds.contains(a.id())) {
                    arenasTomlNeedsUpdate = true;
                }
            }

            if (arenasJsonModified) {
                writeSavedArenasToJson(jsonArenas);
            }
        }

        if (tomlLoaded && arenasTomlNeedsUpdate) {
            syncArenasToTomlConfig(jsonArenas);
        }

        return reconciledZones;
    }
}
