package com.eldodoron.scme.core;

import com.eldodoron.scme.Scme;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Registry of structure profiles for L_Ender's Cataclysm, Bosses of Mass Destruction,
 * Integrated Dungeons and Structures (IDAS), The Twilight Forest, Mowzie's Mobs,
 * Alex's Caves, Blue Skies, and modded boss structures.
 * <p>
 * Enforces strict 4-layer data precedence (lowest to highest):
 * <ol>
 *     <li>Built-in defaults</li>
 *     <li>Mod API registrations (JVM-lifetime, thread-safe)</li>
 *     <li>Reload-scoped registrations (Datapack JSON + {@code ScmeReloadEvent} / KubeJS)</li>
 *     <li>Sparse user overrides (TOML / {@code user_structures.json} / GUI / commands)</li>
 * </ol>
 */
public final class StructureArenaProfiles {

    /** Sentinel value indicating that no explicit border color is set (so pure black {@code 0x000000} remains valid). */
    public static final int UNSET_COLOR = -1;
    /** Sentinel value indicating that no explicit border alpha is set (so low explicit alphas like {@code 0.03f} or {@code 0.0f} remain valid). */
    public static final float UNSET_ALPHA = -1.0f;

    public record Profile(
            String structureId,
            String friendlyName,
            ArenaShape preferredShape,
            int horizontalEnterPaddingBlocks,
            int horizontalExitBufferBlocks,
            int verticalEnterPaddingBlocks,
            int verticalExitBufferBlocks,
            int extraSkyHeadroomBlocks,
            int customChunkRadiusX,
            int customChunkRadiusZ,
            ArenaBorderStyle borderStyle,
            int borderColor,
            float borderAlpha
    ) {
        public Profile {
            if (borderStyle == null) {
                borderStyle = ArenaBorderStyle.DEFAULT;
            }
            if (Float.isNaN(borderAlpha) || borderAlpha < 0.0f) {
                borderAlpha = UNSET_ALPHA;
            } else {
                borderAlpha = Math.clamp(borderAlpha, 0.0f, 1.0f);
            }
        }

        public Profile(
                String structureId,
                String friendlyName,
                ArenaShape preferredShape,
                int horizontalEnterPaddingBlocks,
                int horizontalExitBufferBlocks,
                int verticalEnterPaddingBlocks,
                int verticalExitBufferBlocks,
                int extraSkyHeadroomBlocks,
                int customChunkRadiusX,
                int customChunkRadiusZ
        ) {
            this(structureId, friendlyName, preferredShape, horizontalEnterPaddingBlocks,
                    horizontalExitBufferBlocks, verticalEnterPaddingBlocks, verticalExitBufferBlocks,
                    extraSkyHeadroomBlocks, customChunkRadiusX, customChunkRadiusZ,
                    ArenaBorderStyle.DEFAULT, UNSET_COLOR, UNSET_ALPHA);
        }

        public Profile(
                String structureId,
                String friendlyName,
                ArenaShape preferredShape,
                int horizontalEnterPaddingBlocks,
                int horizontalExitBufferBlocks,
                int verticalEnterPaddingBlocks,
                int verticalExitBufferBlocks,
                int extraSkyHeadroomBlocks
        ) {
            this(structureId, friendlyName, preferredShape, horizontalEnterPaddingBlocks,
                    horizontalExitBufferBlocks, verticalEnterPaddingBlocks, verticalExitBufferBlocks,
                    extraSkyHeadroomBlocks, 0, 0,
                    ArenaBorderStyle.DEFAULT, UNSET_COLOR, UNSET_ALPHA);
        }
    }

    /** Layer 1: Built-in default structure profiles. */
    private static final Map<String, Profile> BUILT_IN_DEFAULTS = new ConcurrentHashMap<>();
    /** Layer 2: JVM / Mod-lifetime structure profiles registered via Mod API. */
    private static final Map<String, Profile> MOD_PROFILES = new ConcurrentHashMap<>();
    /** Layer 3: Reload-scoped structure profiles (Datapack JSON + ScmeReloadEvent / KubeJS). */
    private static volatile Map<String, Profile> reloadProfiles = Map.of();
    /** Layer 4: Sparse user overrides (TOML / user_structures.json / GUI / commands). */
    private static final Map<String, Profile> USER_PROFILES = new ConcurrentHashMap<>();

    static {
        // L_Ender's Cataclysm
        registerBuiltIn(new Profile("cataclysm:kobolediator_shrine", "Kobolediator Shrine", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xBF360C, 0.75f));
        registerBuiltIn(new Profile("cataclysm:cursed_pyramid", "Cursed Pyramid (Ancient Remnant)", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xFFB300, 0.75f));
        registerBuiltIn(new Profile("cataclysm:ancient_factory", "Ancient Factory (The Harbinger)", ArenaShape.RECTANGLE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xFF1744, 0.80f));
        registerBuiltIn(new Profile("cataclysm:acropolis", "Acropolis (Scylla)", ArenaShape.RECTANGLE, 0, 10, 6, 20, 32, 0, 0, ArenaBorderStyle.PILLARS, 0x00E5FF, 0.80f));
        registerBuiltIn(new Profile("cataclysm:burning_arena", "Burning Arena (Ignis)", ArenaShape.CIRCLE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.HYBRID, 0xFF3D00, 0.85f));
        registerBuiltIn(new Profile("cataclysm:sunken_city", "Sunken City (The Leviathan)", ArenaShape.RECTANGLE, 0, 10, 0, 8, 8, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x2979FF, 0.80f));
        registerBuiltIn(new Profile("cataclysm:soul_black_smith", "Soul Blacksmith (Netherite Monstrosity)", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.HYBRID, 0x00B0FF, 0.85f));
        registerBuiltIn(new Profile("cataclysm:frosted_prison", "Frosted Prison (Maledictus)", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x80D8FF, 0.80f));
        registerBuiltIn(new Profile("cataclysm:ruined_citadel", "Ruined Citadel (Ender Guardian)", ArenaShape.SQUARE, 0, 10, 0, 8, 10, 0, 0, ArenaBorderStyle.PILLARS, 0x7C4DFF, 0.80f));
        registerBuiltIn(new Profile("cataclysm:amethyst_nest", "Amethyst Nest (Amethyst Crab)", ArenaShape.DIAMOND, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xB388FF, 0.75f));

        // The Twilight Forest
        registerBuiltIn(new Profile("twilightforest:naga_courtyard", "Naga Courtyard", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x00E676, 0.75f));
        registerBuiltIn(new Profile("twilightforest:lich_tower", "Lich Tower", ArenaShape.SQUARE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.PILLARS, 0x18FFFF, 0.80f));
        registerBuiltIn(new Profile("twilightforest:minoshroom_labyrinth", "Minoshroom Labyrinth", ArenaShape.SQUARE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x8D6E63, 0.75f));
        registerBuiltIn(new Profile("twilightforest:hydra_lair", "Hydra Lair", ArenaShape.CIRCLE, 4, 48, 4, 20, 28, 0, 0, ArenaBorderStyle.HYBRID, 0xFF6D00, 0.85f));
        registerBuiltIn(new Profile("twilightforest:knight_stronghold", "Knight Stronghold", ArenaShape.RECTANGLE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xFFEA00, 0.75f));
        registerBuiltIn(new Profile("twilightforest:dark_tower", "Ur-Ghast Dark Tower", ArenaShape.SQUARE, 2, 12, 0, 12, 20, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xD50000, 0.85f));
        registerBuiltIn(new Profile("twilightforest:yeti_cave", "Alpha Yeti Cave", ArenaShape.SQUARE, 0, 8, 4, 16, 16, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x84FFFF, 0.75f));
        registerBuiltIn(new Profile("twilightforest:aurora_palace", "Snow Queen Aurora Palace", ArenaShape.RECTANGLE, 2, 10, 4, 20, 28, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xA7FFEB, 0.80f));
        registerBuiltIn(new Profile("twilightforest:hollow_tree", "Hollow Tree", ArenaShape.CIRCLE, 2, 16, 0, 10, 12, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x4CAF50, 0.75f));
        registerBuiltIn(new Profile("twilightforest:swamp_hollow_tree", "Hollow Tree", ArenaShape.CIRCLE, 2, 16, 0, 10, 12, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x4CAF50, 0.75f));

        // Mowzie's Mobs, Alex's Caves & Blue Skies
        registerBuiltIn(new Profile("mowziesmobs:wrought_chamber", "Ferrous Wroughtnaut Chamber", ArenaShape.SQUARE, 0, 8, 0, 6, 0, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xB0BEC5, 0.75f));
        registerBuiltIn(new Profile("mowziesmobs:frostmaw_spawn", "Frostmaw Lair", ArenaShape.CIRCLE, 2, 16, 8, 28, 32, 5, 5, ArenaBorderStyle.PILLARS, 0x00E5FF, 0.80f));
        registerBuiltIn(new Profile("mowziesmobs:umvuthana_grove", "Umvuthi Sunbird Grove", ArenaShape.SQUARE, 2, 10, 6, 20, 24, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xFFD600, 0.75f));
        registerBuiltIn(new Profile("mowziesmobs:monastery", "Tongbi Sculptor Monastery", ArenaShape.RECTANGLE, 2, 10, 8, 24, 36, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xFF9800, 0.75f));
        registerBuiltIn(new Profile("alexscaves:volcano", "Luxtructosaurus Volcano", ArenaShape.CIRCLE, 2, 12, 0, 10, 16, 0, 0, ArenaBorderStyle.HYBRID, 0xFF3D00, 0.85f));
        registerBuiltIn(new Profile("alexscaves:forsaken_cabin", "Forsaken Cabin", ArenaShape.SQUARE, 0, 8, 0, 8, 4, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x76FF03, 0.75f));
        registerBuiltIn(new Profile("blue_skies:everbright_blinding_dungeon", "Summoner Tower", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PILLARS, 0x40C4FF, 0.80f));
        registerBuiltIn(new Profile("blue_skies:everdawn_blinding_dungeon", "Alchemist Tower", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PILLARS, 0xFF6E40, 0.80f));
        registerBuiltIn(new Profile("blue_skies:nature_dungeon", "Starlit Crusher Dungeon", ArenaShape.RECTANGLE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0x00C853, 0.75f));
        registerBuiltIn(new Profile("blue_skies:poison_dungeon", "Arachnarch Dungeon", ArenaShape.RECTANGLE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xAA00FF, 0.80f));

        // Bosses of Mass Destruction (BOMD)
        registerBuiltIn(new Profile("bosses_of_mass_destruction:lich_tower", "Night Lich Tower", ArenaShape.SQUARE, 2, 10, 4, 20, 36, 0, 0, ArenaBorderStyle.PILLARS, 0x00E5FF, 0.80f));
        registerBuiltIn(new Profile("bosses_of_mass_destruction:obsidilith_arena", "Obsidilith Arena", ArenaShape.CIRCLE, 4, 12, 4, 20, 28, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x6200EA, 0.85f));
        registerBuiltIn(new Profile("bosses_of_mass_destruction:gauntlet_arena", "Nether Gauntlet Arena", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.HYBRID, 0xFF1744, 0.85f));
        registerBuiltIn(new Profile("bosses_of_mass_destruction:void_blossom", "Void Blossom Cavern", ArenaShape.CIRCLE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xFF4081, 0.80f));

        // Integrated Dungeons and Structures (IDAS)
        registerBuiltIn(new Profile("idas:labyrinth", "Labyrinth", ArenaShape.SQUARE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xD7CCC8, 0.75f));
        registerBuiltIn(new Profile("idas:castle", "Castle", ArenaShape.RECTANGLE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0x2979FF, 0.75f));
        registerBuiltIn(new Profile("idas:pillager_fortress", "Pillager Fortress", ArenaShape.RECTANGLE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0x78909C, 0.75f));
        registerBuiltIn(new Profile("idas:tinkers_citadel", "Tinker's Citadel", ArenaShape.RECTANGLE, 2, 10, 0, 10, 14, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0xFF6F00, 0.80f));
        registerBuiltIn(new Profile("idas:tinkers_workshop", "Tinker's Workshop", ArenaShape.SQUARE, 2, 10, 0, 8, 8, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xFFA000, 0.75f));
        registerBuiltIn(new Profile("idas:dread_citadel", "Dread Citadel", ArenaShape.SQUARE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.PILLARS, 0x00B0FF, 0.80f));
        registerBuiltIn(new Profile("idas:iceandfire/dread_citadel", "Dread Citadel", ArenaShape.SQUARE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.PILLARS, 0x00B0FF, 0.80f));
        registerBuiltIn(new Profile("idas:ancient_mines", "Ancient Mines", ArenaShape.RECTANGLE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xFFB300, 0.75f));
        registerBuiltIn(new Profile("idas:frozen_crypt", "Frozen Crypt", ArenaShape.SQUARE, 0, 8, 0, 8, 0, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x80D8FF, 0.80f));
        registerBuiltIn(new Profile("idas:haunted_manor", "Haunted Manor", ArenaShape.RECTANGLE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xB388FF, 0.75f));
        registerBuiltIn(new Profile("idas:nexus", "Nexus", ArenaShape.SQUARE, 2, 10, 0, 10, 14, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x00E5FF, 0.85f));
        registerBuiltIn(new Profile("idas:necromancers_spire", "Necromancer's Spire", ArenaShape.SQUARE, 2, 10, 0, 10, 16, 0, 0, ArenaBorderStyle.PILLARS, 0x7C4DFF, 0.80f));
        registerBuiltIn(new Profile("idas:enchantingtower", "Enchanting Tower", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.PILLARS, 0x3D5AFE, 0.80f));
        registerBuiltIn(new Profile("idas:wizard_tower", "Wizard Tower", ArenaShape.SQUARE, 2, 10, 0, 10, 14, 0, 0, ArenaBorderStyle.PILLARS, 0xFFD600, 0.80f));
        registerBuiltIn(new Profile("idas:desert_pyramid", "Desert Pyramid", ArenaShape.SQUARE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0xFFC107, 0.75f));
        registerBuiltIn(new Profile("idas:ruins_of_the_deep", "Ruins of the Deep", ArenaShape.RECTANGLE, 2, 10, 0, 10, 12, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x00BFA5, 0.80f));

        // Bosses' Rise (block_factorys_bosses)
        registerBuiltIn(new Profile("block_factorys_bosses:sandworm_nest", "Sirok Sandworm Nest", ArenaShape.SQUARE, 2, 10, 8, 24, 28, 0, 0, ArenaBorderStyle.PLAIN_COLORED_BARRIER, 0xFFB74D, 0.75f));
        registerBuiltIn(new Profile("block_factorys_bosses:dragon_tower", "Ashlord Dragon Tower", ArenaShape.CIRCLE, 0, 10, 4, 24, 48, 0, 0, ArenaBorderStyle.PILLARS, 0xFF3D00, 0.85f));
        registerBuiltIn(new Profile("block_factorys_bosses:underworld_arena", "Helvar Underworld Arena", ArenaShape.RECTANGLE, 2, 10, 0, 16, 16, 0, 0, ArenaBorderStyle.HYBRID, 0x00E5FF, 0.80f));
        registerBuiltIn(new Profile("block_factorys_bosses:yeti_hideout", "Skor Yeti Hideout", ArenaShape.SQUARE, 2, 128, 8, 28, 32, 0, 0, ArenaBorderStyle.HEX_SHIELD, 0x84FFFF, 0.80f));
        registerBuiltIn(new Profile("block_factorys_bosses:kraken_ship", "Nerakyss Kraken Ship", ArenaShape.RECTANGLE, 2, 10, 12, 24, 28, 0, 0, ArenaBorderStyle.WORLD_BORDER, 0x0091EA, 0.80f));

        // Vanilla Structures
        registerBuiltIn(new Profile(
                "minecraft:monument",
                "Ocean Monument (Elder Guardian)",
                ArenaShape.SQUARE,
                2,
                16,
                0,
                12,
                8,
                0,
                0,
                ArenaBorderStyle.PILLARS,
                0x00E5D0,
                0.75f
        ));
        registerBuiltIn(new Profile(
                "minecraft:ancient_city",
                "Ancient City (The Warden)",
                ArenaShape.RECTANGLE,
                0,
                16,
                0,
                8,
                0,
                0,
                0,
                ArenaBorderStyle.HEX_SHIELD,
                0x00D9C0,
                0.80f
        ));
        registerBuiltIn(new Profile(
                "minecraft:bastion_remnant",
                "Nether Bastion Remnant (Piglin Brute)",
                ArenaShape.SQUARE,
                0,
                16,
                0,
                8,
                4,
                0,
                0,
                ArenaBorderStyle.HYBRID,
                0xE65100,
                0.75f
        ));
        registerBuiltIn(new Profile(
                "minecraft:fortress",
                "Nether Fortress (Blaze & Wither Skeleton)",
                ArenaShape.RECTANGLE,
                2,
                16,
                0,
                12,
                12,
                0,
                0,
                ArenaBorderStyle.WORLD_BORDER,
                0xC62828,
                0.75f
        ));
        registerBuiltIn(new Profile(
                "minecraft:trial_chambers",
                "Trial Chambers (Breeze)",
                ArenaShape.RECTANGLE,
                0,
                16,
                0,
                8,
                0,
                0,
                0,
                ArenaBorderStyle.HEX_SHIELD,
                0xEB6B34,
                0.80f
        ));
        registerBuiltIn(new Profile(
                "minecraft:desert_pyramid",
                "Desert Temple",
                ArenaShape.SQUARE,
                2,
                10,
                0,
                10,
                12,
                3,
                3,
                ArenaBorderStyle.DEFAULT,
                0xFFC107,
                0.80f
        ));

        // Special island & dimensions
        registerBuiltIn(new Profile("end_main_island", "Main End Island", ArenaShape.CIRCLE, 0, 24, 0, 12, 20, 10, 10, ArenaBorderStyle.WORLD_BORDER, 0xAA00FF, 0.80f));
        registerBuiltIn(new Profile("minecraft:end_main_island", "Main End Island", ArenaShape.CIRCLE, 0, 24, 0, 12, 20, 10, 10, ArenaBorderStyle.WORLD_BORDER, 0xAA00FF, 0.80f));
        registerBuiltIn(new Profile("draconicevolution:chaos_island", "Chaos Island", ArenaShape.CIRCLE, 0, 32, 0, 16, 24, 14, 14, ArenaBorderStyle.HEX_SHIELD, 0xD500F9, 0.85f));
    }

    private StructureArenaProfiles() {
    }

    private static void registerBuiltIn(Profile profile) {
        if (profile == null || profile.structureId() == null) return;
        String lower = profile.structureId().trim().toLowerCase(Locale.ROOT);
        if (lower.isEmpty()) return;
        BUILT_IN_DEFAULTS.put(lower, profile);
    }

    private static void putWithAlias(Map<String, Profile> target, Profile profile) {
        String id = profile.structureId().trim();
        if (id.isEmpty()) return;
        String lower = id.toLowerCase(Locale.ROOT);
        target.put(lower, profile);
        String alias = getModOrStructureAlias(lower);
        if (alias != null) {
            String aliasLower = alias.toLowerCase(Locale.ROOT);
            if (!aliasLower.equals(lower)) {
                Profile aliasProfile = new Profile(
                        alias,
                        profile.friendlyName(),
                        profile.preferredShape(),
                        profile.horizontalEnterPaddingBlocks(),
                        profile.horizontalExitBufferBlocks(),
                        profile.verticalEnterPaddingBlocks(),
                        profile.verticalExitBufferBlocks(),
                        profile.extraSkyHeadroomBlocks(),
                        profile.customChunkRadiusX(),
                        profile.customChunkRadiusZ(),
                        profile.borderStyle(),
                        profile.borderColor(),
                        profile.borderAlpha()
                );
                target.put(aliasLower, aliasProfile);
            }
        }
    }

    /**
     * Layer 2 (JVM / Mod-lifetime): Thread-safe registration for third-party mods during
     * {@code FMLCommonSetupEvent}. Preserved across {@code /reload} and {@code ServerStoppedEvent}.
     */
    public static void registerModProfile(Profile profile) {
        if (profile == null || profile.structureId() == null || profile.structureId().isBlank()) return;
        putWithAlias(MOD_PROFILES, profile);
        ArenaDetector.bumpConfigVersion();
    }

    public static boolean unregisterModProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return false;
        String lower = structureId.trim().toLowerCase(Locale.ROOT);
        boolean removed = MOD_PROFILES.remove(lower) != null;
        String alias = getModOrStructureAlias(lower);
        if (alias != null) {
            removed |= MOD_PROFILES.remove(alias.toLowerCase(Locale.ROOT)) != null;
        }
        if (removed) {
            ArenaDetector.bumpConfigVersion();
        }
        return removed;
    }

    public static void clearModProfiles() {
        if (!MOD_PROFILES.isEmpty()) {
            MOD_PROFILES.clear();
            ArenaDetector.bumpConfigVersion();
        }
    }

    /**
     * Layer 3 (Reload-scoped): Atomically replaces all reload-scoped structure profiles
     * (datapack JSON + {@code ScmeReloadEvent} / KubeJS) without touching Mod API or user overrides.
     */
    public static void replaceReloadProfiles(Map<String, Profile> profiles) {
        if (profiles == null || profiles.isEmpty()) {
            reloadProfiles = Map.of();
        } else {
            Map<String, Profile> staged = new LinkedHashMap<>();
            for (Profile p : profiles.values()) {
                if (p != null && p.structureId() != null && !p.structureId().isBlank()) {
                    putWithAlias(staged, p);
                }
            }
            reloadProfiles = staged.isEmpty() ? Map.of() : Collections.unmodifiableMap(staged);
        }
        ArenaDetector.bumpConfigVersion();
    }

    public static void clearReloadProfiles() {
        if (!reloadProfiles.isEmpty()) {
            reloadProfiles = Map.of();
            ArenaDetector.bumpConfigVersion();
        }
    }

    /**
     * Returns an unmodifiable snapshot of the current reload-scoped structure profiles
     * (datapack JSON + {@code ScmeReloadEvent} / KubeJS).
     */
    public static Map<String, Profile> getReloadProfilesSnapshot() {
        return reloadProfiles;
    }

    /**
     * Returns an unmodifiable snapshot of mod-lifetime structure profiles registered via {@code ScmeApi}.
     */
    public static Map<String, Profile> getModProfilesSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(MOD_PROFILES));
    }

    /**
     * Resolves the layered default profile (Reload -> Mod API -> Built-in), excluding sparse user overrides.
     */
    public static Profile getDefaultProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return null;
        String lower = structureId.trim().toLowerCase(Locale.ROOT);
        Profile p = lookupInLayer(reloadProfiles, lower);
        if (p != null) return p;
        p = lookupInLayer(MOD_PROFILES, lower);
        if (p != null) return p;
        return lookupInLayer(BUILT_IN_DEFAULTS, lower);
    }

    /**
     * Layer 4 (Sparse User Override): Registers a user-configured structure profile
     * (from TOML, {@code user_structures.json}, GUI, or commands), taking precedence over
     * built-in, mod API, and reload-scoped registrations.
     */
    public static void register(Profile profile) {
        if (profile == null || profile.structureId() == null) return;
        String id = profile.structureId().trim();
        if (id.isEmpty()) return;
        putWithAlias(USER_PROFILES, profile);
        ArenaDetector.bumpConfigVersion();
    }

    public static String getModOrStructureAlias(String s) {
        return ArenaActivationMode.getModOrStructureAlias(s);
    }

    private static Profile lookupInLayer(Map<String, Profile> layer, String lower) {
        if (layer == null || layer.isEmpty()) {
            return null;
        }
        Profile p = layer.get(lower);
        if (p == null && lower.startsWith("minecraft:")) {
            p = layer.get(lower.substring("minecraft:".length()));
        }
        if (p == null && !lower.contains(":")) {
            p = layer.get("minecraft:" + lower);
        }
        if (p == null) {
            String alias = getModOrStructureAlias(lower);
            if (alias != null) {
                p = layer.get(alias.toLowerCase(Locale.ROOT));
            }
        }
        return p;
    }

    public static Profile getProfile(ResourceLocation structId) {
        return structId != null ? getProfile(structId.toString()) : null;
    }

    public static Profile getProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return null;
        String lower = structureId.trim().toLowerCase(Locale.ROOT);
        Profile p = lookupInLayer(USER_PROFILES, lower);
        if (p != null) return p;
        p = lookupInLayer(reloadProfiles, lower);
        if (p != null) return p;
        p = lookupInLayer(MOD_PROFILES, lower);
        if (p != null) return p;
        return lookupInLayer(BUILT_IN_DEFAULTS, lower);
    }

    public static boolean hasUserOverride(String structureId) {
        if (structureId == null || structureId.isBlank()) return false;
        return lookupInLayer(USER_PROFILES, structureId.trim().toLowerCase(Locale.ROOT)) != null;
    }

    public static boolean hasExplicitProfile(ResourceLocation structId) {
        return structId != null && hasExplicitProfile(structId.toString());
    }

    public static boolean hasExplicitProfile(String structureId) {
        return getProfile(structureId) != null;
    }

    public static Profile getBuiltInProfile(ResourceLocation structId) {
        return structId != null ? getBuiltInProfile(structId.toString()) : null;
    }

    public static Profile getBuiltInProfile(String structureId) {
        if (structureId == null || structureId.isBlank()) return null;
        return lookupInLayer(BUILT_IN_DEFAULTS, structureId.trim().toLowerCase(Locale.ROOT));
    }

    public static boolean isBuiltIn(ResourceLocation structId) {
        return structId != null && isBuiltIn(structId.toString());
    }

    public static boolean isBuiltIn(String structureId) {
        return getBuiltInProfile(structureId) != null;
    }

    public static boolean unregister(String structureId) {
        if (structureId == null || structureId.isBlank()) return false;
        String lower = structureId.trim().toLowerCase(Locale.ROOT);
        String alias = getModOrStructureAlias(lower);
        String aliasLower = alias != null ? alias.toLowerCase(Locale.ROOT) : null;

        boolean anyRemoved = USER_PROFILES.remove(lower) != null;
        if (aliasLower != null && !aliasLower.equals(lower)) {
            anyRemoved |= USER_PROFILES.remove(aliasLower) != null;
        }

        if (anyRemoved) {
            ArenaDetector.bumpConfigVersion();
        }
        return anyRemoved;
    }

    /**
     * Clears sparse user profile overrides, restoring effective profiles to
     * Reload -> Mod API -> Built-in defaults.
     */
    public static void resetToBuiltInDefaults() {
        USER_PROFILES.clear();
        ArenaDetector.bumpConfigVersion();
    }

    public static Map<String, Profile> getAllProfiles() {
        Map<String, Profile> merged = new LinkedHashMap<>(BUILT_IN_DEFAULTS);
        merged.putAll(MOD_PROFILES);
        merged.putAll(reloadProfiles);
        merged.putAll(USER_PROFILES);
        return Collections.unmodifiableMap(merged);
    }

    public static void loadFromConfig(List<? extends String> entries) {
        if (entries == null) return;
        for (String raw : entries) {
            Profile p = parseProfile(raw);
            if (p != null) {
                register(p);
            }
        }
    }

    /**
     * Parses a custom structure profile entry string.
     * Supports both semicolon ({@code ;}) and pipe ({@code |}) delimiters, as well as:
     * <ul>
     *     <li>Shorthand: {@code structure_id;shape;radius} or {@code structure_id;shape;radiusX;radiusZ}</li>
     *     <li>Named: {@code structure_id;friendly_name;shape;radius}</li>
     *     <li>Full 3D: {@code structure_id;name;shape;hEnter;hExit;vEnter;vExit;sky;radiusX;radiusZ}</li>
     *     <li>Minimal: {@code structure_id} (defaults to Square, auto-fit bounding box)</li>
     * </ul>
     */
    public static Profile parseProfile(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String cleanRaw = raw.trim();
        if (cleanRaw.startsWith("#")) return null; // Ignore comment lines

        String delimiter = cleanRaw.contains(";") ? ";" : "\\|";
        String[] parts = cleanRaw.split(delimiter);
        String structId = parts[0].trim();
        if (structId.isEmpty()) return null;

        String friendlyName;
        ArenaShape shape;
        int nextIndex = 1;

        if (parts.length > 1) {
            String token1 = parts[1].trim();
            ArenaShape detectedShape = ArenaShape.fromString(token1, null);
            if (detectedShape != null) {
                friendlyName = formatFriendlyName(structId);
                shape = detectedShape;
                nextIndex = 2;
            } else {
                friendlyName = !token1.isEmpty() ? token1 : formatFriendlyName(structId);
                if (parts.length > 2) {
                    shape = ArenaShape.fromString(parts[2].trim(), ArenaShape.SQUARE);
                    nextIndex = 3;
                } else {
                    shape = ArenaShape.SQUARE;
                    nextIndex = 2;
                }
            }
        } else {
            friendlyName = formatFriendlyName(structId);
            shape = ArenaShape.SQUARE;
        }

        int hEnter = 2;
        int hExit = 10;
        int vEnter = 0;
        int vExit = 8;
        int sky = 10;
        int customRx = 0;
        int customRz = 0;

        int geomCount = 0;
        while (nextIndex + geomCount < parts.length && geomCount < 7) {
            String token = parts[nextIndex + geomCount].trim();
            if (token.isEmpty()
                    || token.startsWith("#")
                    || token.startsWith("0x")
                    || token.startsWith("0X")
                    || ArenaBorderStyle.fromString(token, null) != null) {
                break;
            }
            try {
                int parsed = Integer.parseInt(token);
                if (parsed < 0 || parsed > 4096) {
                    break;
                }
                geomCount++;
            } catch (NumberFormatException ignored) {
                break;
            }
        }

        try {
            if (geomCount >= 5) {
                hEnter = Integer.parseInt(parts[nextIndex].trim());
                hExit = Integer.parseInt(parts[nextIndex + 1].trim());
                vEnter = Integer.parseInt(parts[nextIndex + 2].trim());
                vExit = Integer.parseInt(parts[nextIndex + 3].trim());
                sky = Integer.parseInt(parts[nextIndex + 4].trim());
                if (geomCount >= 6) {
                    customRx = Integer.parseInt(parts[nextIndex + 5].trim());
                    customRz = geomCount >= 7 ? Integer.parseInt(parts[nextIndex + 6].trim()) : customRx;
                }
            } else if (geomCount == 2) {
                customRx = Integer.parseInt(parts[nextIndex].trim());
                customRz = Integer.parseInt(parts[nextIndex + 1].trim());
            } else if (geomCount == 1) {
                customRx = Integer.parseInt(parts[nextIndex].trim());
                customRz = customRx;
            } else if (geomCount > 2) {
                customRx = Integer.parseInt(parts[nextIndex].trim());
                customRz = Integer.parseInt(parts[nextIndex + 1].trim());
                Scme.LOGGER.warn("Custom structure '{}' has unexpected {} integer geometry tokens; interpreting first two as radii ({}x{})",
                        structId, geomCount, customRx, customRz);
            }
        } catch (Exception e) {
            Scme.LOGGER.warn("Failed to parse numeric parameters for custom structure '{}': {}", structId, e.getMessage());
        }

        ArenaBorderStyle borderStyle = ArenaBorderStyle.DEFAULT;
        int borderColor = 0;
        float borderAlpha = 0.80f;

        for (int i = nextIndex + geomCount; i < parts.length; i++) {
            String token = parts[i].trim();
            if (token.isEmpty()) continue;
            ArenaBorderStyle detectedStyle = ArenaBorderStyle.fromString(token, null);
            if (detectedStyle != null) {
                borderStyle = detectedStyle;
            } else if (token.startsWith("#") || token.startsWith("0x") || token.startsWith("0X")) {
                borderColor = ArenaColorUtil.parseColor(token, 0);
            } else {
                try {
                    if (!token.contains(".") && !token.contains("e") && !token.contains("E")) {
                        int intVal = Integer.parseInt(token);
                        if (intVal == 1) {
                            borderAlpha = 1.0f;
                        } else if (intVal > 1 && intVal <= 100) {
                            borderAlpha = intVal / 100.0f;
                        } else if (intVal > 100) {
                            borderColor = intVal & 0xFFFFFF;
                        }
                    } else {
                        float val = Float.parseFloat(token);
                        if (val > 0.0f && val <= 1.0f) {
                            borderAlpha = val;
                        } else if (val > 1.0f && val <= 100.0f) {
                            borderAlpha = val / 100.0f;
                        } else if (val > 100.0f) {
                            borderColor = ((int) val) & 0xFFFFFF;
                        }
                    }
                } catch (NumberFormatException ignored) {
                }
            }
        }

        if (shape != ArenaShape.RECTANGLE) {
            customRz = customRx;
        }

        return new Profile(structId, friendlyName, shape, hEnter, hExit, vEnter, vExit, sky, customRx, customRz, borderStyle, borderColor, borderAlpha);
    }

    public static String formatFriendlyName(String structId) {
        String path = structId.contains(":") ? structId.substring(structId.indexOf(':') + 1) : structId;
        String[] words = path.replace('_', ' ').replace('/', ' ').split("\\s+");
        StringBuilder sb = new StringBuilder();
        for (String w : words) {
            if (!w.isEmpty()) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            }
        }
        return sb.toString();
    }

    public static boolean isKnownBossStructure(ResourceLocation structId) {
        if (structId == null) {
            return false;
        }
        if (hasExplicitProfile(structId)) {
            return true;
        }
        String namespace = structId.getNamespace().toLowerCase(Locale.ROOT);
        String path = structId.getPath().toLowerCase(Locale.ROOT);
        if (namespace.contains("boss") || namespace.contains("cataclysm")) {
            return true;
        }
        return path.contains("boss") || path.contains("arena") || path.contains("sanctum")
                || path.contains("lair") || path.contains("citadel") || path.contains("colosseum")
                || path.contains("dungeon") || path.contains("labyrinth") || path.contains("fortress")
                || path.contains("pyramid") || path.contains("tower") || path.contains("shrine")
                || path.contains("sandworm") || path.contains("kraken") || path.contains("hideout");
    }

    public static ArenaShape getDefaultFallbackShape() {
        try {
            if (com.eldodoron.scme.config.ScmeConfig.COMMON_SPEC.isLoaded()) {
                return ArenaShape.fromString(
                        com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_FALLBACK_SHAPE.get(),
                        ArenaShape.SQUARE
                );
            }
        } catch (Exception ignored) {
        }
        return ArenaShape.SQUARE;
    }

    public static Profile getOrInferProfile(ResourceLocation structId, BoundingBox box) {
        String key = structId != null ? structId.toString() : "unknown:structure";
        Profile explicit = getProfile(key);
        if (explicit != null) {
            return explicit;
        }

        int xSpan = box.getXSpan();
        int zSpan = box.getZSpan();
        String path = structId != null ? structId.getPath().toLowerCase() : "";

        ArenaShape defaultFallbackShape = ArenaShape.SQUARE;
        int enterPaddingBlocks = 2;
        int exitBufferBlocks = 16;
        int verticalExitBuffer = 16;
        int extraSkyHeadroom = 20;
        try {
            if (com.eldodoron.scme.config.ScmeConfig.COMMON_SPEC.isLoaded()) {
                defaultFallbackShape = ArenaShape.fromString(
                        com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_FALLBACK_SHAPE.get(),
                        ArenaShape.SQUARE
                );
                int enterChunks = com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_ENTER_PADDING_CHUNKS.get();
                enterPaddingBlocks = enterChunks > 0 ? enterChunks * 16 : 2;
                exitBufferBlocks = Math.max(8, com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_HYSTERESIS_BUFFER.get());
                verticalExitBuffer = Math.clamp(com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER.get(), 4, 64);
                extraSkyHeadroom = Math.clamp(com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_EXTRA_SKY_HEADROOM.get(), 0, 128);
            }
        } catch (Exception ignored) {
        }

        ArenaShape inferredShape;
        if (Math.abs(xSpan - zSpan) >= 24) {
            inferredShape = ArenaShape.RECTANGLE;
        } else if (path.contains("circle") || path.contains("colosseum") || path.contains("volcano") || path.contains("island") || path.contains("crater")) {
            inferredShape = ArenaShape.CIRCLE;
        } else if (path.contains("diamond") || path.contains("nest") || path.contains("crystal")) {
            inferredShape = ArenaShape.DIAMOND;
        } else {
            inferredShape = defaultFallbackShape;
        }

        boolean isUnderground = box.maxY() < 48;
        return new Profile(
                key,
                formatFriendlyName(key),
                inferredShape,
                isUnderground && enterPaddingBlocks <= 2 ? 0 : enterPaddingBlocks,
                exitBufferBlocks,
                0,
                isUnderground ? Math.min(verticalExitBuffer, 12) : verticalExitBuffer,
                isUnderground ? 0 : extraSkyHeadroom
        );
    }

    /**
     * Builds a tightly fitted 3D {@link ArenaZone} from a structure's generated {@link BoundingBox}
     * and its {@link Profile}.
     */
    public static ArenaZone createZoneForStructure(
            ResourceLocation dimensionId,
            ResourceLocation structId,
            BoundingBox box,
            int minChunkRadius
    ) {
        boolean hasExplicitProfile = hasExplicitProfile(structId);
        Profile profile = getOrInferProfile(structId, box);
        BlockPos center = box.getCenter();
        int cx = SectionPos.blockToSectionCoord(center.getX());
        int cz = SectionPos.blockToSectionCoord(center.getZ());
        int centerBlockX = SectionPos.sectionToBlockCoord(cx, 8);
        int centerBlockZ = SectionPos.sectionToBlockCoord(cz, 8);

        int maxDistX = Math.max(Math.abs(box.minX() - centerBlockX), Math.abs(box.maxX() - centerBlockX));
        int maxDistZ = Math.max(Math.abs(box.minZ() - centerBlockZ), Math.abs(box.maxZ() - centerBlockZ));
        int maxDist = Math.max(maxDistX, maxDistZ);

        int extraChunkMargin = 0;
        if (!hasExplicitProfile) {
            try {
                if (com.eldodoron.scme.config.ScmeConfig.COMMON_SPEC.isLoaded()) {
                    extraChunkMargin = Math.clamp(
                            com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN.get(),
                            0, 6
                    );
                }
            } catch (Exception ignored) {
            }
        }

        ArenaShape shape = profile.preferredShape();
        int chunkRadiusX;
        int chunkRadiusZ;
        int enterX;
        int enterZ;

        if (shape == ArenaShape.RECTANGLE) {
            chunkRadiusX = Math.clamp((int) Math.ceil(maxDistX / 16.0) + extraChunkMargin, minChunkRadius, 24);
            chunkRadiusZ = Math.clamp((int) Math.ceil(maxDistZ / 16.0) + extraChunkMargin, minChunkRadius, 24);
            enterX = Math.max(16, maxDistX + profile.horizontalEnterPaddingBlocks());
            enterZ = Math.max(16, maxDistZ + profile.horizontalEnterPaddingBlocks());
        } else if (shape == ArenaShape.DIAMOND) {
            int r = Math.clamp((int) Math.ceil(maxDist / 16.0) + 1 + extraChunkMargin, minChunkRadius, 24);
            chunkRadiusX = r;
            chunkRadiusZ = r;
            enterX = Math.max(20, maxDistX + maxDistZ / 2 + profile.horizontalEnterPaddingBlocks());
            enterZ = enterX;
        } else {
            int r = Math.clamp((int) Math.ceil(maxDist / 16.0) + extraChunkMargin, minChunkRadius, 24);
            chunkRadiusX = r;
            chunkRadiusZ = r;
            enterX = Math.max(16, maxDist + profile.horizontalEnterPaddingBlocks());
            enterZ = enterX;
        }

        if (profile.customChunkRadiusX() > 0) {
            chunkRadiusX = Math.clamp(profile.customChunkRadiusX(), 2, 32);
            chunkRadiusZ = shape == ArenaShape.RECTANGLE && profile.customChunkRadiusZ() > 0
                    ? Math.clamp(profile.customChunkRadiusZ(), 2, 32)
                    : chunkRadiusX;
            enterX = Math.max(enterX, chunkRadiusX * 16 - 8);
            enterZ = shape == ArenaShape.RECTANGLE
                    ? Math.max(enterZ, chunkRadiusZ * 16 - 8)
                    : enterX;
        }

        int exitX = enterX + profile.horizontalExitBufferBlocks();
        int exitZ = shape == ArenaShape.RECTANGLE
                ? enterZ + profile.horizontalExitBufferBlocks()
                : exitX;

        int minBlockY = box.minY() - profile.verticalEnterPaddingBlocks();
        int maxBlockY = box.maxY() + profile.verticalEnterPaddingBlocks() + profile.extraSkyHeadroomBlocks();

        String structIdStr = structId != null ? structId.toString() : "unknown:structure";
        String zoneId = "boss_struct:" + structIdStr + ":" + cx + "_" + cz;
        ArenaDetector.cacheStructureBox(dimensionId, zoneId, box);
        return new ArenaZone(
                zoneId,
                profile.friendlyName(),
                dimensionId,
                cx,
                cz,
                chunkRadiusX,
                chunkRadiusZ,
                shape,
                enterX,
                enterZ,
                exitX,
                exitZ,
                minBlockY,
                maxBlockY,
                profile.verticalExitBufferBlocks(),
                false,
                structId,
                com.eldodoron.scme.api.ArenaVisuals.EMPTY,
                Map.of()
        );
    }
}
