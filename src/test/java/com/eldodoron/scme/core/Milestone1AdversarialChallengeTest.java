package com.eldodoron.scme.core;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Adversarial Stress & Edge-Case Verification Suite for Milestone 1:
 * - ArenaBorderStyle.fromString edge cases, boundary values, casing, legacy mappings
 * - ArenaBorderStyle.concreteValues() immutability, exact count, absence of DEFAULT
 * - StructureArenaProfiles & ArenaActivationMode alias mapping, case-insensitivity, null safety
 * - 11 built-in profile replacements of GROUND_LINE -> PLAIN_COLORED_BARRIER
 */
public class Milestone1AdversarialChallengeTest {

    @Test
    @DisplayName("Boundary and Edge Cases of ArenaBorderStyle.fromString")
    void testArenaBorderStyleFromStringEdgeCases() {
        // 1. Null, Empty, and Whitespace inputs with varied fallbacks
        assertSame(ArenaBorderStyle.DEFAULT, ArenaBorderStyle.fromString(null, ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.OFF, ArenaBorderStyle.fromString(null, ArenaBorderStyle.OFF));
        assertNull(ArenaBorderStyle.fromString(null, null));

        assertSame(ArenaBorderStyle.WORLD_BORDER, ArenaBorderStyle.fromString("", ArenaBorderStyle.WORLD_BORDER));
        assertSame(ArenaBorderStyle.HEX_SHIELD, ArenaBorderStyle.fromString("   ", ArenaBorderStyle.HEX_SHIELD));
        assertSame(ArenaBorderStyle.PILLARS, ArenaBorderStyle.fromString("\t\r\n  ", ArenaBorderStyle.PILLARS));
        assertNull(ArenaBorderStyle.fromString("   ", null));

        // 2. Mixed Case & Whitespace Padding for PLAIN_COLORED_BARRIER and its aliases
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("pLaIn_CoLoReD_bArRiEr", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("PLAIN_COLORED_BARRIER", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("plain_colored_barrier", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("  pLaIn_CoLoReD_bArRiEr  ", ArenaBorderStyle.DEFAULT));

        // Legacy ground_line / groundline aliases
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("gRoUnD_lInE", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("GROUND_LINE", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("ground_line", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("  gRoUnD_lInE  ", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("gRoUnDlInE", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("groundline", ArenaBorderStyle.DEFAULT));

        // Plain / solid aliases
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("pLaIn", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("PLAIN", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("sOlId", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("SOLID", ArenaBorderStyle.DEFAULT));

        // 3. Mixed Case for all other styles
        assertSame(ArenaBorderStyle.WORLD_BORDER,
                ArenaBorderStyle.fromString("wOrLd_bOrDeR", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.WORLD_BORDER,
                ArenaBorderStyle.fromString("bArRiEr", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.WORLD_BORDER,
                ArenaBorderStyle.fromString("fOrCeFiElD", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.WORLD_BORDER,
                ArenaBorderStyle.fromString("bOrDeR", ArenaBorderStyle.DEFAULT));

        assertSame(ArenaBorderStyle.BARRIER_ICONS,
                ArenaBorderStyle.fromString("bArRiEr_iCoNs", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.BARRIER_ICONS,
                ArenaBorderStyle.fromString("bArRiEr_bLoCkS", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.BARRIER_ICONS,
                ArenaBorderStyle.fromString("iCoNs", ArenaBorderStyle.DEFAULT));

        assertSame(ArenaBorderStyle.HEX_SHIELD,
                ArenaBorderStyle.fromString("hEx_ShIeLd", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.PILLARS,
                ArenaBorderStyle.fromString("pIlLaRs", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.HYBRID,
                ArenaBorderStyle.fromString("hYbRiD", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.OFF,
                ArenaBorderStyle.fromString("oFf", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.DEFAULT,
                ArenaBorderStyle.fromString("dEfAuLt", ArenaBorderStyle.OFF));

        // 4. Unknown / Malformed inputs with fallback
        assertSame(ArenaBorderStyle.OFF,
                ArenaBorderStyle.fromString("unknown_style_xyz", ArenaBorderStyle.OFF));
        assertSame(ArenaBorderStyle.DEFAULT,
                ArenaBorderStyle.fromString("non_existent_barrier", ArenaBorderStyle.DEFAULT));
        assertSame(ArenaBorderStyle.WORLD_BORDER,
                ArenaBorderStyle.fromString("!@#$%^&*()", ArenaBorderStyle.WORLD_BORDER));
        assertNull(ArenaBorderStyle.fromString("completely_invalid", null));

        // 5. Exhaustive Round-trip for every enum constant via id() and name()
        for (ArenaBorderStyle style : ArenaBorderStyle.values()) {
            assertSame(style, ArenaBorderStyle.fromString(style.id(), null),
                    "Style id() failed to resolve for: " + style);
            assertSame(style, ArenaBorderStyle.fromString(style.name(), null),
                    "Style name() failed to resolve for: " + style);
            assertSame(style, ArenaBorderStyle.fromString(style.id().toUpperCase(Locale.ROOT), null),
                    "Uppercase style id() failed to resolve for: " + style);
            assertSame(style, ArenaBorderStyle.fromString("  " + style.id() + "  ", null),
                    "Padded style id() failed to resolve for: " + style);
        }
    }

    @Test
    @DisplayName("Contract and Array Immutability of ArenaBorderStyle.concreteValues()")
    void testArenaBorderStyleConcreteValuesContractAndImmutability() {
        // 1. Initial retrieval check
        ArenaBorderStyle[] initial = ArenaBorderStyle.concreteValues();
        assertNotNull(initial, "concreteValues() must return non-null array");
        assertEquals(7, initial.length, "concreteValues() must contain exactly 7 concrete styles");

        List<ArenaBorderStyle> initialList = Arrays.asList(initial);
        assertFalse(initialList.contains(ArenaBorderStyle.DEFAULT), "DEFAULT must never be in concreteValues()");

        // Verify all 7 concrete styles are present
        assertTrue(initialList.contains(ArenaBorderStyle.WORLD_BORDER));
        assertTrue(initialList.contains(ArenaBorderStyle.BARRIER_ICONS));
        assertTrue(initialList.contains(ArenaBorderStyle.HEX_SHIELD));
        assertTrue(initialList.contains(ArenaBorderStyle.PLAIN_COLORED_BARRIER));
        assertTrue(initialList.contains(ArenaBorderStyle.PILLARS));
        assertTrue(initialList.contains(ArenaBorderStyle.HYBRID));
        assertTrue(initialList.contains(ArenaBorderStyle.OFF));

        // Verify all elements are distinct
        long distinctCount = Arrays.stream(initial).distinct().count();
        assertEquals(7, distinctCount, "All 7 elements in concreteValues() must be distinct");

        // 2. Adversarial Array Mutation Stress Test
        // Deliberately mutate elements in the returned array to corrupt it
        initial[0] = ArenaBorderStyle.DEFAULT; // Attempt to inject DEFAULT into internal array
        initial[1] = null;                     // Attempt to inject null
        initial[2] = ArenaBorderStyle.OFF;     // Attempt to create duplicate OFF
        initial[3] = null;
        initial[4] = ArenaBorderStyle.DEFAULT;
        initial[5] = null;
        initial[6] = null;

        // 3. Second retrieval check - internal array must remain completely untouched
        ArenaBorderStyle[] fresh = ArenaBorderStyle.concreteValues();
        assertNotNull(fresh);
        assertNotSame(initial, fresh, "concreteValues() must return a cloned/fresh array instance");
        assertEquals(7, fresh.length, "fresh array length must still be exactly 7");

        List<ArenaBorderStyle> freshList = Arrays.asList(fresh);
        assertFalse(freshList.contains(ArenaBorderStyle.DEFAULT),
                "Internal array was corrupted! concreteValues() contains DEFAULT after mutation");
        assertFalse(freshList.contains(null),
                "Internal array was corrupted! concreteValues() contains null after mutation");
        assertEquals(7, Arrays.stream(fresh).distinct().count(),
                "Internal array was corrupted! concreteValues() distinct count changed after mutation");

        // Canonical order preserved
        assertSame(ArenaBorderStyle.WORLD_BORDER, fresh[0]);
        assertSame(ArenaBorderStyle.BARRIER_ICONS, fresh[1]);
        assertSame(ArenaBorderStyle.HEX_SHIELD, fresh[2]);
        assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER, fresh[3]);
        assertSame(ArenaBorderStyle.PILLARS, fresh[4]);
        assertSame(ArenaBorderStyle.HYBRID, fresh[5]);
        assertSame(ArenaBorderStyle.OFF, fresh[6]);
    }

    @Test
    @DisplayName("Desert Temple Registration, Alias Resolution & Null Safety in StructureArenaProfiles")
    void testDesertTempleRegistrationAndAliasResolution() {
        // 1. Null, Empty, and Blank safety
        assertNull(StructureArenaProfiles.getProfile((String) null));
        assertNull(StructureArenaProfiles.getProfile((ResourceLocation) null));
        assertNull(StructureArenaProfiles.getProfile(""));
        assertNull(StructureArenaProfiles.getProfile("   "));
        assertNull(StructureArenaProfiles.getProfile("\t\n"));
        assertNull(StructureArenaProfiles.getProfile("unknown:structure_id"));

        assertFalse(StructureArenaProfiles.hasExplicitProfile((String) null));
        assertFalse(StructureArenaProfiles.hasExplicitProfile((ResourceLocation) null));
        assertFalse(StructureArenaProfiles.hasExplicitProfile(""));
        assertFalse(StructureArenaProfiles.hasExplicitProfile("   "));
        assertFalse(StructureArenaProfiles.hasExplicitProfile("unknown:structure_id"));

        // 2. Canonical and Alias queries for Desert Temple
        String[] queryVariants = {
                "minecraft:desert_pyramid",
                "desert_pyramid",
                "desert_temple",
                "minecraft:desert_temple",
                "MiNeCrAfT:dEsErT_pYrAmId",
                "DeSeRt_PyRaMiD",
                "DeSeRt_TeMpLe",
                "mInEcRaFt:DeSeRt_TeMpLe",
                "  minecraft:desert_pyramid  ",
                "  desert_temple  "
        };

        for (String query : queryVariants) {
            StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile(query);
            assertNotNull(profile, "StructureArenaProfiles.getProfile failed to resolve for query: '" + query + "'");
            assertEquals("minecraft:desert_pyramid", profile.structureId(),
                    "Resolved profile structureId must be 'minecraft:desert_pyramid' for query: " + query);
            assertEquals(3, profile.customChunkRadiusX(),
                    "customChunkRadiusX must be 3 for query: " + query);
            assertEquals(3, profile.customChunkRadiusZ(),
                    "customChunkRadiusZ must be 3 for query: " + query);
            assertSame(ArenaShape.SQUARE, profile.preferredShape(),
                    "preferredShape must be SQUARE for query: " + query);
            assertSame(ArenaBorderStyle.DEFAULT, profile.borderStyle(),
                    "borderStyle must default to DEFAULT for query: " + query);
            assertEquals(2, profile.horizontalEnterPaddingBlocks());
            assertEquals(10, profile.horizontalExitBufferBlocks());

            assertTrue(StructureArenaProfiles.hasExplicitProfile(query),
                    "hasExplicitProfile must return true for query: '" + query + "'");
        }

        // 3. ResourceLocation query
        ResourceLocation rlPyramid = ResourceLocation.fromNamespaceAndPath("minecraft", "desert_pyramid");
        StructureArenaProfiles.Profile rlProfile = StructureArenaProfiles.getProfile(rlPyramid);
        assertNotNull(rlProfile, "ResourceLocation query failed for minecraft:desert_pyramid");
        assertEquals(3, rlProfile.customChunkRadiusX());
        assertTrue(StructureArenaProfiles.hasExplicitProfile(rlPyramid));

        // 4. Built-in profile check
        StructureArenaProfiles.Profile builtIn = StructureArenaProfiles.getBuiltInProfile("desert_temple");
        assertNotNull(builtIn, "Built-in profile must resolve alias 'desert_temple'");
        assertEquals(3, builtIn.customChunkRadiusX());
        assertTrue(StructureArenaProfiles.isBuiltIn("desert_temple"));
        assertTrue(StructureArenaProfiles.isBuiltIn("minecraft:desert_pyramid"));
    }

    @Test
    @DisplayName("ArenaActivationMode Alias Mapping and Effective Mode Resolution")
    void testArenaActivationModeAliasAndEffectiveResolution() {
        // 1. getModOrStructureAlias edge cases
        assertNull(ArenaActivationMode.getModOrStructureAlias(null));
        assertNull(ArenaActivationMode.getModOrStructureAlias(""));
        assertNull(ArenaActivationMode.getModOrStructureAlias("   "));
        assertNull(ArenaActivationMode.getModOrStructureAlias("unknown_structure"));

        assertEquals("minecraft:desert_pyramid", ArenaActivationMode.getModOrStructureAlias("desert_temple"));
        assertEquals("minecraft:desert_pyramid", ArenaActivationMode.getModOrStructureAlias("desert_pyramid"));
        assertEquals("minecraft:desert_pyramid", ArenaActivationMode.getModOrStructureAlias("minecraft:desert_temple"));
        assertEquals("minecraft:desert_pyramid", ArenaActivationMode.getModOrStructureAlias("  DeSeRt_TeMpLe  "));
        assertEquals("minecraft:desert_pyramid", ArenaActivationMode.getModOrStructureAlias("MiNeCrAfT:dEsErT_tEmPlE"));

        // 2. Mode.fromString edge cases
        assertSame(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.Mode.fromString(null, ArenaActivationMode.Mode.ALWAYS_ON_ENTER));
        assertSame(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.Mode.fromString("", ArenaActivationMode.Mode.DISABLED));
        assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                ArenaActivationMode.Mode.fromString("   ", ArenaActivationMode.Mode.BOSS_ONLY));
        assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                ArenaActivationMode.Mode.fromString("bOsS_oNlY", null));
        assertSame(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.Mode.fromString("AlWaYs_On_EnTeR", null));
        assertSame(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.Mode.fromString("DiSaBlEd", null));
        assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                ArenaActivationMode.Mode.fromString("unknown_mode_string", ArenaActivationMode.Mode.BOSS_ONLY));

        // 3. Area mode alias cross-resolution
        try {
            // Set area mode using canonical ID
            ArenaActivationMode.setAreaMode("minecraft:desert_pyramid", ArenaActivationMode.Mode.BOSS_ONLY);

            // Verify resolution via canonical ID, unprefixed, and alias
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode(null, "minecraft:desert_pyramid", "minecraft"));
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode(null, "desert_temple", "minecraft"));
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode(null, "desert_pyramid", "minecraft"));
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode(null, "minecraft:desert_temple", "minecraft"));
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode("desert_temple", null, "minecraft"));

            // Clear area mode using alias
            ArenaActivationMode.setAreaMode("desert_temple", null);

            // Re-test setting via alias
            ArenaActivationMode.setAreaMode("desert_temple", ArenaActivationMode.Mode.DISABLED);
            assertSame(ArenaActivationMode.Mode.DISABLED,
                    ArenaActivationMode.resolveEffectiveMode(null, "minecraft:desert_pyramid", "minecraft"));
            assertSame(ArenaActivationMode.Mode.DISABLED,
                    ArenaActivationMode.resolveEffectiveMode(null, "desert_temple", "minecraft"));
        } finally {
            ArenaActivationMode.setAreaMode("minecraft:desert_pyramid", null);
            ArenaActivationMode.setAreaMode("desert_temple", null);
            ArenaActivationMode.resetRuntimeOverrides();
        }
    }

    @Test
    @DisplayName("Verify All 11 Built-In Structure Profiles Replaced GROUND_LINE with PLAIN_COLORED_BARRIER")
    void testAllElevenBuiltInProfilesReplacedGroundLine() {
        String[] targetProfiles = {
                "cataclysm:kobolediator_shrine",
                "twilightforest:naga_courtyard",
                "twilightforest:minoshroom_labyrinth",
                "twilightforest:yeti_cave",
                "mowziesmobs:umvuthana_grove",
                "alexscaves:forsaken_cabin",
                "blue_skies:nature_dungeon",
                "idas:labyrinth",
                "idas:tinkers_workshop",
                "idas:ancient_mines",
                "block_factorys_bosses:sandworm_nest"
        };

        assertEquals(11, targetProfiles.length);

        for (String id : targetProfiles) {
            StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile(id);
            assertNotNull(profile, "Profile missing for: " + id);
            assertSame(ArenaBorderStyle.PLAIN_COLORED_BARRIER, profile.borderStyle(),
                    "Profile for '" + id + "' must have borderStyle PLAIN_COLORED_BARRIER but was: " + profile.borderStyle());
        }

        // Exhaustive check over ALL registered profiles: no profile may have a null border style
        Map<String, StructureArenaProfiles.Profile> allProfiles = StructureArenaProfiles.getAllProfiles();
        assertFalse(allProfiles.isEmpty());
        for (Map.Entry<String, StructureArenaProfiles.Profile> entry : allProfiles.entrySet()) {
            assertNotNull(entry.getValue().borderStyle(),
                    "Profile '" + entry.getKey() + "' has null borderStyle!");
        }
    }
}
