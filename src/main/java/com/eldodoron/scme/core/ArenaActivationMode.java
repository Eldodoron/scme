package com.eldodoron.Scme.core;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.config.ScmeConfig;

import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Defines global and per-target (per-area / per-mod / per-entity) activation modes
 * for Spatial Chunk Management Engine (SCME).
 */
public final class ArenaActivationMode {

    public enum Mode {
        /**
         * Lock only when a live Boss Entity is present inside or near the arena.
         */
        BOSS_ONLY("boss_only", "Boss Only (Active Boss Required)"),

        /**
         * Always lock immediately upon entering the arena's footprint, even before awakening a boss.
         */
        ALWAYS_ON_ENTER("always_on_enter", "Always On Enter (Immediate Area Lock)"),

        /**
         * Disable automatic locking for this specific target/global setting.
         */
        DISABLED("disabled", "Disabled");

        private final String id;
        private final String displayName;

        Mode(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }

        public String id() {
            return id;
        }

        public String displayName() {
            return displayName;
        }

        public static Mode fromString(String raw, Mode fallback) {
            if (raw == null || raw.isBlank()) {
                return fallback;
            }
            String clean = raw.trim().toLowerCase(Locale.ROOT);
            return switch (clean) {
                case "boss_only", "boss", "bossonly" -> BOSS_ONLY;
                case "always_on_enter", "always", "enter", "area" -> ALWAYS_ON_ENTER;
                case "disabled", "off", "false", "none" -> DISABLED;
                default -> fallback;
            };
        }
    }

    public static final Set<String> DEFAULT_BOSS_KEYWORDS = Set.of(
            "dragon", "titan", "overlord", "champion", "colossus", "tyrant", "behemoth", "harbinger", "ignis",
            "sandworm", "kraken", "yeti", "underworld_knight"
    );

    public static final Set<String> DEFAULT_BOSS_ENTITY_IDS = Set.of(
            "minecraft:elder_guardian",
            "minecraft:warden",
            "minecraft:ender_dragon",
            "minecraft:wither",
            "block_factorys_bosses:sandworm",
            "block_factorys_bosses:infernal_dragon",
            "block_factorys_bosses:underworld_knight",
            "block_factorys_bosses:yeti",
            "block_factorys_bosses:kraken"
    );

    private static volatile Mode runtimeGlobalModeOverride = null;
    private static final Map<String, Mode> AREA_MODES = new ConcurrentHashMap<>();
    private static final Map<String, Mode> MOD_MODES = new ConcurrentHashMap<>();
    private static final Set<String> DISABLED_ENTITIES = ConcurrentHashMap.newKeySet();
    private static volatile boolean rulesLoaded = false;

    private ArenaActivationMode() {
    }

    public static String getModOrStructureAlias(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        String clean = s.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("desert_temple") || clean.equals("desert_pyramid") || clean.equals("minecraft:desert_temple")) {
            return "minecraft:desert_pyramid";
        }
        return null;
    }

    public static void reloadFromConfig() {
        rulesLoaded = false;
        ensureRulesLoaded();
    }

    private static void ensureRulesLoaded() {
        if (rulesLoaded) {
            return;
        }
        try {
            if (!ScmeConfig.COMMON_SPEC.isLoaded()) {
                return;
            }
            rulesLoaded = true;
            AREA_MODES.clear();
            MOD_MODES.clear();
            DISABLED_ENTITIES.clear();

            for (String raw : ScmeConfig.PER_TARGET_MODE_RULES.get()) {
                if (raw == null || raw.isBlank()) continue;
                String[] parts = raw.split("=");
                if (parts.length != 2) continue;
                String key = parts[0].trim().toLowerCase(Locale.ROOT);
                String val = parts[1].trim().toLowerCase(Locale.ROOT);

                if (key.startsWith("entity:")) {
                    String entityKey = key.substring("entity:".length()).trim();
                    Mode mode = Mode.fromString(val, Mode.BOSS_ONLY);
                    if (mode == Mode.DISABLED) {
                        DISABLED_ENTITIES.add(entityKey);
                        String alias = getModOrStructureAlias(entityKey);
                        if (alias != null) DISABLED_ENTITIES.add(alias);
                    } else {
                        DISABLED_ENTITIES.remove(entityKey);
                        String alias = getModOrStructureAlias(entityKey);
                        if (alias != null) DISABLED_ENTITIES.remove(alias);
                    }
                } else if (key.startsWith("mod:")) {
                    String modId = key.substring("mod:".length()).trim();
                    Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                    MOD_MODES.put(modId, mode);
                    String alias = getModOrStructureAlias(modId);
                    if (alias != null) MOD_MODES.put(alias, mode);
                } else if (key.startsWith("area:")) {
                    String areaId = key.substring("area:".length()).trim();
                    Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                    AREA_MODES.put(areaId, mode);
                    String alias = getModOrStructureAlias(areaId);
                    if (alias != null) AREA_MODES.put(alias, mode);
                } else {
                    Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                    AREA_MODES.put(key, mode);
                    String alias = getModOrStructureAlias(key);
                    if (alias != null) AREA_MODES.put(alias, mode);
                }
            }
        } catch (Exception e) {
            Scme.LOGGER.warn("Failed to parse per_target_mode_rules from config", e);
        }
    }

    public static Mode getGlobalMode() {
        if (runtimeGlobalModeOverride != null) {
            return runtimeGlobalModeOverride;
        }
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            return Mode.fromString(ScmeConfig.GLOBAL_ACTIVATION_MODE.get(), Mode.ALWAYS_ON_ENTER);
        }
        return Mode.ALWAYS_ON_ENTER;
    }

    public static void setGlobalMode(Mode mode) {
        runtimeGlobalModeOverride = mode;
    }

    public static void resetRuntimeOverrides() {
        runtimeGlobalModeOverride = null;
        AREA_MODES.clear();
        MOD_MODES.clear();
        DISABLED_ENTITIES.clear();
        rulesLoaded = false;
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            ensureRulesLoaded();
        }
    }

    public static void setAreaMode(String areaOrStructureId, Mode mode) {
        ensureRulesLoaded();
        String key = areaOrStructureId.trim().toLowerCase(Locale.ROOT);
        String alias = getModOrStructureAlias(key);
        if (mode == null) {
            AREA_MODES.remove(key);
            if (alias != null) AREA_MODES.remove(alias);
        } else {
            AREA_MODES.put(key, mode);
            if (alias != null) AREA_MODES.put(alias, mode);
        }
    }

    public static void setModMode(String modId, Mode mode) {
        ensureRulesLoaded();
        String key = modId.trim().toLowerCase(Locale.ROOT);
        String alias = getModOrStructureAlias(key);
        if (mode == null) {
            MOD_MODES.remove(key);
            if (alias != null) MOD_MODES.remove(alias);
        } else {
            MOD_MODES.put(key, mode);
            if (alias != null) MOD_MODES.put(alias, mode);
        }
    }

    public static void setEntityEnabled(String entityId, boolean enabled) {
        ensureRulesLoaded();
        String key = entityId.trim().toLowerCase(Locale.ROOT);
        String alias = getModOrStructureAlias(key);
        if (enabled) {
            DISABLED_ENTITIES.remove(key);
            if (alias != null) {
                DISABLED_ENTITIES.remove(alias);
            }
        } else {
            DISABLED_ENTITIES.add(key);
            if (alias != null) {
                DISABLED_ENTITIES.add(alias);
            }
        }
    }

    public static boolean isEntityEnabled(String entityRegistryId, String entityClassName) {
        ensureRulesLoaded();
        String lowerId = entityRegistryId != null ? entityRegistryId.toLowerCase(Locale.ROOT) : "";
        String lowerClass = entityClassName != null ? entityClassName.toLowerCase(Locale.ROOT) : "";

        if (!lowerId.isEmpty()) {
            if (DISABLED_ENTITIES.contains(lowerId)) {
                return false;
            }
            String alias = getModOrStructureAlias(lowerId);
            if (alias != null && DISABLED_ENTITIES.contains(alias)) {
                return false;
            }
        }

        for (String disabled : DISABLED_ENTITIES) {
            if (disabled.contains(":")) {
                if (!lowerId.isEmpty()) {
                    if (lowerId.equals(disabled)) {
                        return false;
                    }
                    String alias = getModOrStructureAlias(disabled);
                    if (alias != null && lowerId.equals(alias)) {
                        return false;
                    }
                }
            } else {
                if (!lowerId.isEmpty() && (lowerId.equals(disabled) || lowerId.endsWith(":" + disabled))) {
                    return false;
                }
                if (!lowerClass.isEmpty() && lowerClass.contains(disabled)) {
                    return false;
                }
            }
        }
        return true;
    }

    public static boolean isBossEntity(String entityIdStr, String className) {
        if (entityIdStr == null) entityIdStr = "";
        if (className == null) className = "";
        String lowerId = entityIdStr.toLowerCase(Locale.ROOT);
        String lowerClass = className.toLowerCase(Locale.ROOT);

        if (!isEntityEnabled(lowerId, lowerClass)) {
            return false;
        }

        if (DEFAULT_BOSS_ENTITY_IDS.contains(lowerId)) {
            return true;
        }
        String aliasId = getModOrStructureAlias(lowerId);
        if (aliasId != null && DEFAULT_BOSS_ENTITY_IDS.contains(aliasId)) {
            return true;
        }

        if (lowerId.equals("minecraft:elder_guardian") || lowerId.equals("minecraft:warden")
                || lowerClass.contains("elderguardian") || lowerClass.contains("warden")) {
            return true;
        }

        if (lowerClass.contains("chaosguardian") || lowerClass.contains("draconicguardian") || lowerClass.contains("draconic_guardian")
                || (lowerId.contains("draconicevolution") && (lowerId.contains("guardian") || lowerClass.contains("guardian")))
                || lowerClass.contains("boss") || lowerClass.contains("dragon") || lowerId.contains("dragon")
                || lowerClass.contains("ignis")
                || lowerClass.contains("harbinger") || lowerClass.contains("leviathan")
                || lowerClass.contains("netherite_monstrosity") || lowerClass.contains("maledictus")
                || lowerClass.contains("scyll") || lowerClass.contains("ancient_remnant")
                || lowerClass.contains("ender_guardian") || lowerClass.contains("ender_golem")
                || lowerClass.contains("ignited_revenant") || lowerClass.contains("amethyst_crab")
                || lowerClass.contains("kobolediator")
                || lowerClass.contains("lich") || lowerClass.contains("obsidilith")
                || lowerClass.contains("gauntlet") || lowerClass.contains("void_blossom")
                || lowerClass.contains("hydra") || lowerClass.contains("naga")
                || lowerClass.contains("ur_ghast") || lowerClass.contains("snow_queen")
                || lowerClass.contains("wroughtnaut") || lowerClass.contains("frostmaw")
                || lowerClass.contains("umvuthi") || lowerId.contains("bosses_of_mass_destruction")
                || lowerClass.contains("titan") || lowerClass.contains("overlord")
                || lowerClass.contains("champion") || lowerClass.contains("colossus")
                || lowerClass.contains("tyrant") || lowerClass.contains("behemoth")
                || lowerClass.contains("sandworm") || lowerId.contains("sandworm")
                || lowerClass.contains("kraken") || lowerId.contains("kraken")
                || lowerClass.contains("yeti") || lowerId.contains("yeti")
                || lowerClass.contains("underworld_knight") || lowerId.contains("underworld_knight")) {
            return true;
        }

        for (String kw : DEFAULT_BOSS_KEYWORDS) {
            if (lowerClass.contains(kw) || lowerId.contains(kw)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Resolves the effective {@link Mode} for a specific area/structure and mod namespace.
     * Priority:
     * 1. Explicit Per-Area / Per-Structure rule (e.g. "cataclysm:burning_arena" or "end_main_island")
     * 2. Explicit Per-Mod rule (e.g. "cataclysm", "draconicevolution", "minecraft")
     * 3. Global Activation Mode
     */
    public static Mode resolveEffectiveMode(String areaId, String structureId, String modNamespace) {
        ensureRulesLoaded();
        if (areaId != null) {
            Mode m = AREA_MODES.get(areaId.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasArea = getModOrStructureAlias(areaId);
            if (aliasArea != null) {
                m = AREA_MODES.get(aliasArea.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        if (structureId != null) {
            Mode m = AREA_MODES.get(structureId.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasStructure = getModOrStructureAlias(structureId);
            if (aliasStructure != null) {
                m = AREA_MODES.get(aliasStructure.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        if (modNamespace != null) {
            Mode m = MOD_MODES.get(modNamespace.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasMod = getModOrStructureAlias(modNamespace);
            if (aliasMod != null) {
                m = MOD_MODES.get(aliasMod.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        return getGlobalMode();
    }

    public static Map<String, Mode> getAreaModes() {
        ensureRulesLoaded();
        return Collections.unmodifiableMap(AREA_MODES);
    }

    public static Map<String, Mode> getModModes() {
        ensureRulesLoaded();
        return Collections.unmodifiableMap(MOD_MODES);
    }

    public static Set<String> getDisabledEntities() {
        ensureRulesLoaded();
        return Collections.unmodifiableSet(DISABLED_ENTITIES);
    }
}
