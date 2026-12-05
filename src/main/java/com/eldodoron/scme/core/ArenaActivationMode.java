package com.eldodoron.Scme.core;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.config.ScmeConfig;
import net.minecraft.world.entity.LivingEntity;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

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
    private static final Map<String, Mode> DEFAULT_AREA_MODES = Map.of(
            "twilightforest:hollow_tree", Mode.DISABLED,
            "block_factorys_bosses:sandworm_nest", Mode.BOSS_ONLY,
            "block_factorys_bosses:dragon_tower", Mode.BOSS_ONLY,
            "block_factorys_bosses:underworld_arena", Mode.BOSS_ONLY,
            "block_factorys_bosses:yeti_hideout", Mode.BOSS_ONLY,
            "block_factorys_bosses:kraken_ship", Mode.BOSS_ONLY
    );
    private record RulesSnapshot(
            Map<String, Mode> areaModes,
            Map<String, Mode> modModes,
            Set<String> disabledEntities
    ) {
        static final RulesSnapshot DEFAULTS = new RulesSnapshot(
                DEFAULT_AREA_MODES,
                Map.of(),
                Set.of()
        );
    }

    private static volatile RulesSnapshot rulesSnapshot = RulesSnapshot.DEFAULTS;
    private static final Object RULES_LOAD_LOCK = new Object();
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
        if (clean.equals("hollow_tree") || clean.equals("swamp_hollow_tree") || clean.equals("twilightforest:swamp_hollow_tree")) {
            return "twilightforest:hollow_tree";
        }
        if (clean.equals("dragon_tower") || clean.equals("block_factorys_bosses:dragon_tower")) {
            return "block_factorys_bosses:dragon_tower";
        }
        if (clean.equals("sandworm_nest") || clean.equals("block_factorys_bosses:sandworm_nest")) {
            return "block_factorys_bosses:sandworm_nest";
        }
        if (clean.equals("underworld_arena") || clean.equals("block_factorys_bosses:underworld_arena")) {
            return "block_factorys_bosses:underworld_arena";
        }
        if (clean.equals("yeti_hideout") || clean.equals("block_factorys_bosses:yeti_hideout")) {
            return "block_factorys_bosses:yeti_hideout";
        }
        if (clean.equals("kraken_ship") || clean.equals("block_factorys_bosses:kraken_ship")) {
            return "block_factorys_bosses:kraken_ship";
        }
        return null;
    }

    public static Mode getDefaultAreaMode(String areaOrStructureId) {
        if (areaOrStructureId == null || areaOrStructureId.isBlank()) {
            return null;
        }
        String clean = areaOrStructureId.trim().toLowerCase(Locale.ROOT);
        Mode m = DEFAULT_AREA_MODES.get(clean);
        if (m != null) {
            return m;
        }
        String alias = getModOrStructureAlias(clean);
        return alias != null ? DEFAULT_AREA_MODES.get(alias) : null;
    }

    public static void reloadFromConfig() {
        synchronized (RULES_LOAD_LOCK) {
            loadRulesIntoSnapshot();
        }
        ArenaDetector.bumpConfigVersion();
    }

    private static void ensureRulesLoaded() {
        if (rulesLoaded) {
            return;
        }
        synchronized (RULES_LOAD_LOCK) {
            if (rulesLoaded) {
                return;
            }
            loadRulesIntoSnapshot();
        }
    }

    private static void loadRulesIntoSnapshot() {
        try {
            if (!ScmeConfig.COMMON_SPEC.isLoaded()) {
                return;
            }
            Map<String, Mode> stagedAreaModes = new HashMap<>(DEFAULT_AREA_MODES);
            Map<String, Mode> stagedModModes = new HashMap<>();
            Set<String> stagedDisabledEntities = new HashSet<>();

            java.util.List<? extends String> rawRules = ScmeConfig.PER_TARGET_MODE_RULES.get();
            if (rawRules == null) {
                rawRules = java.util.Collections.emptyList();
            }
            for (String raw : rawRules) {
                if (raw == null || raw.isBlank()) continue;
                String[] parts = raw.split("=");
                if (parts.length != 2) continue;
                String key = parts[0].trim().toLowerCase(Locale.ROOT);
                String val = parts[1].trim().toLowerCase(Locale.ROOT);
                if (key.isEmpty() || val.isEmpty()) continue;

                if (key.startsWith("entity:")) {
                    String entityKey = key.substring("entity:".length()).trim();
                    if (entityKey.isEmpty()) continue;
                    Mode mode = Mode.fromString(val, Mode.BOSS_ONLY);
                    if (mode == Mode.DISABLED) {
                        stagedDisabledEntities.add(entityKey);
                        String alias = getModOrStructureAlias(entityKey);
                        if (alias != null) stagedDisabledEntities.add(alias);
                    } else {
                        stagedDisabledEntities.remove(entityKey);
                        String alias = getModOrStructureAlias(entityKey);
                        if (alias != null) stagedDisabledEntities.remove(alias);
                    }
                } else if (key.startsWith("mod:")) {
                    String modId = key.substring("mod:".length()).trim();
                    if (modId.isEmpty()) continue;
                    if (val.equals("follow_global") || val.equals("default")) {
                        stagedModModes.remove(modId);
                        String alias = getModOrStructureAlias(modId);
                        if (alias != null) stagedModModes.remove(alias);
                    } else {
                        Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                        stagedModModes.put(modId, mode);
                        String alias = getModOrStructureAlias(modId);
                        if (alias != null) stagedModModes.put(alias, mode);
                    }
                } else if (key.startsWith("area:")) {
                    String areaId = key.substring("area:".length()).trim();
                    if (areaId.isEmpty()) continue;
                    if (val.equals("follow_global") || val.equals("default")) {
                        stagedAreaModes.remove(areaId);
                        String alias = getModOrStructureAlias(areaId);
                        if (alias != null) stagedAreaModes.remove(alias);
                    } else {
                        Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                        stagedAreaModes.put(areaId, mode);
                        String alias = getModOrStructureAlias(areaId);
                        if (alias != null) stagedAreaModes.put(alias, mode);
                    }
                } else {
                    if (val.equals("follow_global") || val.equals("default")) {
                        stagedAreaModes.remove(key);
                        String alias = getModOrStructureAlias(key);
                        if (alias != null) stagedAreaModes.remove(alias);
                    } else {
                        Mode mode = Mode.fromString(val, Mode.ALWAYS_ON_ENTER);
                        stagedAreaModes.put(key, mode);
                        String alias = getModOrStructureAlias(key);
                        if (alias != null) stagedAreaModes.put(alias, mode);
                    }
                }
            }

            rulesSnapshot = new RulesSnapshot(
                    Map.copyOf(stagedAreaModes),
                    Map.copyOf(stagedModModes),
                    Set.copyOf(stagedDisabledEntities)
            );
            rulesLoaded = true;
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
        ArenaDetector.bumpConfigVersion();
    }

    public static void resetRuntimeOverrides() {
        synchronized (RULES_LOAD_LOCK) {
            runtimeGlobalModeOverride = null;
            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                loadRulesIntoSnapshot();
            } else {
                rulesSnapshot = RulesSnapshot.DEFAULTS;
                rulesLoaded = false;
            }
        }
        ArenaDetector.bumpConfigVersion();
    }

    public static void setAreaMode(String areaOrStructureId, Mode mode) {
        if (areaOrStructureId == null || areaOrStructureId.isBlank()) {
            return;
        }
        synchronized (RULES_LOAD_LOCK) {
            ensureRulesLoaded();
            String key = areaOrStructureId.trim().toLowerCase(Locale.ROOT);
            String alias = getModOrStructureAlias(key);
            RulesSnapshot current = rulesSnapshot;
            Map<String, Mode> updated = new HashMap<>(current.areaModes());
            if (mode == null) {
                updated.remove(key);
                if (alias != null) updated.remove(alias);
            } else {
                updated.put(key, mode);
                if (alias != null) updated.put(alias, mode);
            }
            rulesSnapshot = new RulesSnapshot(Map.copyOf(updated), current.modModes(), current.disabledEntities());
        }
        ArenaDetector.bumpConfigVersion();
    }

    public static void setModMode(String modId, Mode mode) {
        if (modId == null || modId.isBlank()) {
            return;
        }
        synchronized (RULES_LOAD_LOCK) {
            ensureRulesLoaded();
            String key = modId.trim().toLowerCase(Locale.ROOT);
            String alias = getModOrStructureAlias(key);
            RulesSnapshot current = rulesSnapshot;
            Map<String, Mode> updated = new HashMap<>(current.modModes());
            if (mode == null) {
                updated.remove(key);
                if (alias != null) updated.remove(alias);
            } else {
                updated.put(key, mode);
                if (alias != null) updated.put(alias, mode);
            }
            rulesSnapshot = new RulesSnapshot(current.areaModes(), Map.copyOf(updated), current.disabledEntities());
        }
        ArenaDetector.bumpConfigVersion();
    }

    public static void setEntityEnabled(String entityId, boolean enabled) {
        if (entityId == null || entityId.isBlank()) {
            return;
        }
        synchronized (RULES_LOAD_LOCK) {
            ensureRulesLoaded();
            String key = entityId.trim().toLowerCase(Locale.ROOT);
            String alias = getModOrStructureAlias(key);
            RulesSnapshot current = rulesSnapshot;
            Set<String> updated = new HashSet<>(current.disabledEntities());
            if (enabled) {
                updated.remove(key);
                if (alias != null) {
                    updated.remove(alias);
                }
            } else {
                updated.add(key);
                if (alias != null) {
                    updated.add(alias);
                }
            }
            rulesSnapshot = new RulesSnapshot(current.areaModes(), current.modModes(), Set.copyOf(updated));
        }
        ArenaDetector.bumpConfigVersion();
    }

    public static boolean isEntityEnabled(String entityRegistryId, String entityClassName) {
        ensureRulesLoaded();
        Set<String> disabledEntities = rulesSnapshot.disabledEntities();
        String lowerId = entityRegistryId != null ? entityRegistryId.toLowerCase(Locale.ROOT) : "";
        String lowerClass = entityClassName != null ? entityClassName.toLowerCase(Locale.ROOT) : "";

        if (!lowerId.isEmpty()) {
            if (disabledEntities.contains(lowerId)) {
                return false;
            }
            String alias = getModOrStructureAlias(lowerId);
            if (alias != null && disabledEntities.contains(alias)) {
                return false;
            }
        }

        for (String disabled : disabledEntities) {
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

        // Strip package qualifiers if a fully-qualified class name was passed
        String simpleClass = lowerClass;
        int lastDot = simpleClass.lastIndexOf('.');
        if (lastDot >= 0) {
            simpleClass = simpleClass.substring(lastDot + 1);
        }

        // Extract ID path (without namespace) to avoid matching namespace names like "block_factorys_bosses"
        String idPath = lowerId;
        int colon = idPath.indexOf(':');
        if (colon >= 0) {
            idPath = idPath.substring(colon + 1);
        }

        // Explicitly exclude non-boss summons, minions, decorative props, projectiles, and appendages
        // IMPORTANT: Exclude non-boss guards (e.g. FlamingSkeletonGuardFireballEntity) WITHOUT rejecting guardians
        // (ChaosGuardian, DraconicGuardian, EnderGuardianEntity, ElderGuardian).
        boolean isNonBossGuard = (simpleClass.contains("guard") && !simpleClass.contains("guardian"))
                || idPath.equals("guard") || idPath.startsWith("guard_")
                || idPath.endsWith("_guard") || idPath.contains("_guard_");
        if (idPath.contains("tentacle") || idPath.contains("cannon") || idPath.contains("pirate")
                || isNonBossGuard || idPath.contains("minion") || simpleClass.contains("minion")
                || idPath.contains("projectile") || idPath.contains("fireball") || idPath.contains("spit")
                || idPath.contains("part") || idPath.contains("column")
                || idPath.contains("anchor") || idPath.contains("crate") || idPath.contains("cage")
                || simpleClass.contains("tentacle") || simpleClass.contains("cannon") || simpleClass.contains("pirate")
                || simpleClass.contains("projectile") || simpleClass.contains("fireball")
                || simpleClass.contains("part") || simpleClass.contains("column")) {
            return false;
        }

        String normalizedClass = simpleClass.replace("_", "");
        String normalizedIdPath = idPath.replace("_", "");

        if (lowerId.equals("minecraft:elder_guardian") || lowerId.equals("minecraft:warden")
                || normalizedClass.contains("elderguardian") || normalizedIdPath.contains("elderguardian")
                || simpleClass.contains("warden")) {
            return true;
        }

        if (normalizedClass.contains("chaosguardian") || normalizedClass.contains("draconicguardian")
                || normalizedIdPath.contains("chaosguardian") || normalizedIdPath.contains("draconicguardian")
                || (lowerId.contains("draconicevolution") && (idPath.contains("guardian") || simpleClass.contains("guardian")))
                || simpleClass.contains("boss") || simpleClass.contains("dragon") || idPath.contains("dragon")
                || simpleClass.contains("ignis") || idPath.contains("ignis")
                || simpleClass.contains("harbinger") || idPath.contains("harbinger")
                || simpleClass.contains("leviathan") || idPath.contains("leviathan")
                || normalizedClass.contains("netheritemonstrosity") || normalizedIdPath.contains("netheritemonstrosity")
                || simpleClass.contains("maledictus") || idPath.contains("maledictus")
                || simpleClass.contains("scyll") || idPath.contains("scyll")
                || normalizedClass.contains("ancientremnant") || normalizedIdPath.contains("ancientremnant")
                || normalizedClass.contains("enderguardian") || normalizedIdPath.contains("enderguardian")
                || normalizedClass.contains("endergolem") || normalizedIdPath.contains("endergolem")
                || normalizedClass.contains("ignitedrevenant") || normalizedIdPath.contains("ignitedrevenant")
                || normalizedClass.contains("amethystcrab") || normalizedIdPath.contains("amethystcrab")
                || simpleClass.contains("kobolediator") || idPath.contains("kobolediator")
                || simpleClass.contains("lich") || idPath.contains("lich")
                || simpleClass.contains("obsidilith") || idPath.contains("obsidilith")
                || simpleClass.contains("gauntlet") || idPath.contains("gauntlet")
                || normalizedClass.contains("voidblossom") || normalizedIdPath.contains("voidblossom")
                || simpleClass.contains("hydra") || idPath.contains("hydra")
                || simpleClass.contains("naga") || idPath.contains("naga")
                || normalizedClass.contains("urghast") || normalizedIdPath.contains("urghast")
                || normalizedClass.contains("snowqueen") || normalizedIdPath.contains("snowqueen")
                || simpleClass.contains("wroughtnaut") || idPath.contains("wroughtnaut")
                || simpleClass.contains("frostmaw") || idPath.contains("frostmaw")
                || simpleClass.contains("umvuthi") || idPath.contains("umvuthi")
                || (lowerId.startsWith("bosses_of_mass_destruction:") && !idPath.contains("projectile"))
                || simpleClass.contains("titan") || idPath.contains("titan")
                || simpleClass.contains("overlord") || idPath.contains("overlord")
                || simpleClass.contains("champion") || idPath.contains("champion")
                || simpleClass.contains("colossus") || idPath.contains("colossus")
                || simpleClass.contains("tyrant") || idPath.contains("tyrant")
                || simpleClass.contains("behemoth") || idPath.contains("behemoth")
                || simpleClass.contains("sandworm") || idPath.contains("sandworm")
                || simpleClass.contains("kraken") || idPath.contains("kraken")
                || simpleClass.contains("yeti") || idPath.contains("yeti")
                || normalizedClass.contains("underworldknight") || normalizedIdPath.contains("underworldknight")) {
            return true;
        }

        for (String kw : DEFAULT_BOSS_KEYWORDS) {
            String normalizedKw = kw.replace("_", "");
            if (simpleClass.contains(kw) || idPath.contains(kw)
                    || normalizedClass.contains(normalizedKw) || normalizedIdPath.contains(normalizedKw)) {
                return true;
            }
        }

        return false;
    }

    /**
     * Checks if a boss entity matches the specific theme and/or mod of a structure,
     * preventing underground or neighboring bosses from unrelated mods (e.g. Ferrous Wroughtnaut)
     * from erroneously holding or activating an unrelated structure (e.g. Sirok Sandworm Nest).
     */
    public static boolean isBossMatchingStructure(LivingEntity entity, String structId) {
        if (entity == null || structId == null || structId.isBlank()) {
            return true;
        }
        net.minecraft.resources.ResourceLocation entityKey = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String entityPath = entityKey != null ? entityKey.getPath().toLowerCase(Locale.ROOT) : "";
        String entityNs = entityKey != null ? entityKey.getNamespace().toLowerCase(Locale.ROOT) : "";
        String simpleClass = entity.getClass().getSimpleName().toLowerCase(Locale.ROOT);
        String normalizedClass = simpleClass.replace("_", "");
        String normalizedEntityPath = entityPath.replace("_", "");

        String lowerStruct = structId.toLowerCase(Locale.ROOT);
        int colon = lowerStruct.indexOf(':');
        String structNs = colon >= 0 ? lowerStruct.substring(0, colon) : "minecraft";
        String structPath = colon >= 0 ? lowerStruct.substring(colon + 1) : lowerStruct;

        // Themed keyword pairings
        if (structPath.contains("sandworm")) {
            return entityPath.contains("sandworm") || simpleClass.contains("sandworm");
        }
        if (structPath.contains("dragon")) {
            return entityPath.contains("dragon") || simpleClass.contains("dragon");
        }
        if (structPath.contains("underworld") || structPath.contains("knight_stronghold")) {
            return entityPath.contains("knight") || simpleClass.contains("knight") || entityPath.contains("underworld");
        }
        if (structPath.contains("yeti")) {
            return entityPath.contains("yeti") || simpleClass.contains("yeti");
        }
        if (structPath.contains("kraken")) {
            return entityPath.contains("kraken") || simpleClass.contains("kraken");
        }
        if (structPath.contains("hydra")) {
            return entityPath.contains("hydra") || simpleClass.contains("hydra");
        }
        if (structPath.contains("naga")) {
            return entityPath.contains("naga") || simpleClass.contains("naga");
        }
        if (structPath.contains("lich")) {
            return entityPath.contains("lich") || simpleClass.contains("lich");
        }
        if (structPath.contains("minoshroom")) {
            return entityPath.contains("minoshroom") || simpleClass.contains("minoshroom");
        }
        if (structPath.contains("dark_tower")) {
            return entityPath.contains("ghast") || simpleClass.contains("ghast");
        }
        if (structPath.contains("aurora_palace")) {
            return normalizedEntityPath.contains("snowqueen") || normalizedClass.contains("snowqueen");
        }
        if (structPath.contains("wrought")) {
            return entityPath.contains("wroughtnaut") || simpleClass.contains("wroughtnaut");
        }
        if (structPath.contains("frostmaw")) {
            return entityPath.contains("frostmaw") || simpleClass.contains("frostmaw");
        }
        if (structPath.contains("umvuthana")) {
            return entityPath.contains("umvuthi") || simpleClass.contains("umvuthi");
        }
        if (structPath.contains("burning_arena")) {
            return entityPath.contains("ignis") || simpleClass.contains("ignis");
        }
        if (structPath.contains("ancient_factory")) {
            return entityPath.contains("harbinger") || simpleClass.contains("harbinger");
        }
        if (structPath.contains("sunken_city")) {
            return entityPath.contains("leviathan") || simpleClass.contains("leviathan");
        }
        if (structPath.contains("soul_black_smith")) {
            return entityPath.contains("monstrosity") || simpleClass.contains("monstrosity");
        }
        if (structPath.contains("frosted_prison")) {
            return entityPath.contains("maledictus") || simpleClass.contains("maledictus");
        }
        if (structPath.contains("cursed_pyramid")) {
            return normalizedEntityPath.contains("ancientremnant") || normalizedClass.contains("ancientremnant");
        }
        if (structPath.contains("acropolis")) {
            return entityPath.contains("scyll") || simpleClass.contains("scyll");
        }
        if (structPath.contains("ruined_citadel")) {
            return normalizedEntityPath.contains("enderguardian") || normalizedEntityPath.contains("endergolem")
                    || normalizedClass.contains("enderguardian") || normalizedClass.contains("endergolem");
        }
        if (structPath.contains("kobolediator")) {
            return entityPath.contains("kobolediator") || simpleClass.contains("kobolediator");
        }
        if (structPath.contains("obsidilith")) {
            return entityPath.contains("obsidilith") || simpleClass.contains("obsidilith");
        }
        if (structPath.contains("gauntlet")) {
            return entityPath.contains("gauntlet") || simpleClass.contains("gauntlet");
        }
        if (structPath.contains("void_blossom")) {
            return normalizedEntityPath.contains("voidblossom") || normalizedClass.contains("voidblossom");
        }
        if (structPath.contains("monument")) {
            return normalizedEntityPath.contains("elderguardian") || normalizedClass.contains("elderguardian");
        }
        if (structPath.contains("ancient_city")) {
            return entityPath.contains("warden") || simpleClass.contains("warden");
        }
        if (structPath.contains("end_main_island") || structPath.equals("main_end_island")) {
            return normalizedEntityPath.contains("enderdragon") || normalizedClass.contains("enderdragon");
        }
        if (structPath.contains("chaos_island")) {
            return entityPath.contains("guardian") || simpleClass.contains("guardian");
        }

        // Mod isolation: Bosses from completely different mod namespaces cannot claim each other's structures
        if (!structNs.equals("minecraft") && !entityNs.equals("minecraft")) {
            if (!structNs.equals(entityNs)) {
                return false;
            }
        }

        return true;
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
        RulesSnapshot snapshot = rulesSnapshot;
        Map<String, Mode> areaModes = snapshot.areaModes();
        Map<String, Mode> modModes = snapshot.modModes();
        if (areaId != null) {
            Mode m = areaModes.get(areaId.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasArea = getModOrStructureAlias(areaId);
            if (aliasArea != null) {
                m = areaModes.get(aliasArea.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        if (structureId != null) {
            Mode m = areaModes.get(structureId.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasStructure = getModOrStructureAlias(structureId);
            if (aliasStructure != null) {
                m = areaModes.get(aliasStructure.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        if (modNamespace != null) {
            Mode m = modModes.get(modNamespace.toLowerCase(Locale.ROOT));
            if (m != null) return m;
            String aliasMod = getModOrStructureAlias(modNamespace);
            if (aliasMod != null) {
                m = modModes.get(aliasMod.toLowerCase(Locale.ROOT));
                if (m != null) return m;
            }
        }
        return getGlobalMode();
    }

    public static Map<String, Mode> getAreaModes() {
        ensureRulesLoaded();
        return rulesSnapshot.areaModes();
    }

    public static Map<String, Mode> getModModes() {
        ensureRulesLoaded();
        return rulesSnapshot.modModes();
    }

    public static Set<String> getDisabledEntities() {
        ensureRulesLoaded();
        return rulesSnapshot.disabledEntities();
    }
}
