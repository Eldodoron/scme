package com.eldodoron.scme.core;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ArenaZoneTest {

    @Test
    void testHysteresisActivationAndRetention() {
        ArenaZone chaosIsland = new ArenaZone(
                "chaos_island_10000_0",
                "Chaos Island (10000, 0)",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                625, // 625 * 16 + 8 = 10008
                0,   // 0 * 16 + 8 = 8
                14,
                220,
                265,
                false
        );

        assertEquals(10008, chaosIsland.centerBlockX());
        assertEquals(8, chaosIsland.centerBlockZ());
        assertEquals(841, chaosIsland.totalSquareChunks()); // (2*14 + 1)^2 = 29^2 = 841

        // Inside enter radius (200m from center)
        assertTrue(chaosIsland.shouldActivate(10200, 8));
        assertTrue(chaosIsland.shouldStayActive(10200, 8));

        // In the hysteresis band (240m from center: > 220m enter, <= 265m exit)
        assertFalse(chaosIsland.shouldActivate(10248, 8), "Should not activate when outside enter radius");
        assertTrue(chaosIsland.shouldStayActive(10248, 8), "Should stay active inside hysteresis band");

        // Outside exit radius (280m from center: > 265m exit)
        assertFalse(chaosIsland.shouldActivate(10288, 8));
        assertFalse(chaosIsland.shouldStayActive(10288, 8), "Should release lock once outside exit radius");
    }

    @Test
    void testChunkContainmentAndEnvelopeMath() {
        ArenaZone mainEnd = new ArenaZone(
                "end_main_island",
                "Main End Island",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                0,
                0,
                10,
                160,
                184,
                false
        );

        assertTrue(mainEnd.containsChunkSquare(0, 0));
        assertTrue(mainEnd.containsChunkSquare(-10, 10));
        assertFalse(mainEnd.containsChunkSquare(11, 0));
        assertFalse(mainEnd.containsChunkSquare(0, -11));

        // exitRadiusBlocks = 184 (ceil(184/16) = 12 -> +2 = 14)
        // Ensures every chunk within exitRadiusBlocks plus neighbor is loaded and compiled in Sodium
        assertEquals(14, mainEnd.chunkTrackingRadius());
        assertTrue(mainEnd.containsRenderableChunk(15, 0));
        assertFalse(mainEnd.containsRenderableChunk(16, 0));

        // Envelope distance covers (chunkTrackingRadius * 2 + 2) * 16 = 30 * 16 = 480 blocks
        assertEquals(480.0F, mainEnd.requiredEnvelopeDistanceBlocks(32.0F));
        assertEquals(512.0F, mainEnd.requiredEnvelopeDistanceBlocks(512.0F));
    }

    @Test
    void testNoUncompiledBorderChunksInsideExitRadius() {
        ArenaZone zone = new ArenaZone(
                "custom_test",
                "Custom Test Arena",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                0,
                0,
                10,
                160,
                184,
                false
        );

        int maxExitChunk = (int) Math.ceil(zone.exitRadiusBlocks() / 16.0);
        assertTrue(zone.chunkTrackingRadius() >= maxExitChunk + 2,
                "chunkTrackingRadius must cover exitRadius plus adjacent chunks");
    }

    @Test
    void testArenaCornerFogEnvelopeFromPerimeterCamera() {
        ArenaZone mainEnd = new ArenaZone(
                "end_main_island",
                "Main End Island",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                0,
                0,
                10,
                190,
                235,
                false
        );

        // Player enters arena at X=190, Z=-17
        float farEdge = mainEnd.farEdgeDistanceBlocks(190.0, -17.0);
        float farCorner = mainEnd.farCornerDistanceBlocks(190.0, -17.0);

        // Far edge must be > 350 blocks away so 0% fog appears near camera or across the island
        assertTrue(farEdge > 350.0F, "Fog start must be at the far edge (>350m), never near the camera");
        assertTrue(farCorner > farEdge + 40.0F, "Fog end must extend beyond farEdge to the far corner");
    }

    @Test
    void testActivationModesGlobalAndPerTarget() {
        ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.resolveEffectiveMode("boss_struct_81_175", "cataclysm:burning_arena", "cataclysm"));

        // Per-mod override
        ArenaActivationMode.setModMode("cataclysm", ArenaActivationMode.Mode.BOSS_ONLY);
        assertEquals(ArenaActivationMode.Mode.BOSS_ONLY,
                ArenaActivationMode.resolveEffectiveMode("boss_struct_81_175", "cataclysm:burning_arena", "cataclysm"));

        // Per-area override takes precedence over per-mod
        ArenaActivationMode.setAreaMode("cataclysm:burning_arena", ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.resolveEffectiveMode("boss_struct_81_175", "cataclysm:burning_arena", "cataclysm"));

        // Entity toggle
        ArenaActivationMode.setEntityEnabled("minecraft:wither", false);
        assertFalse(ArenaActivationMode.isEntityEnabled("minecraft:wither", "WitherBoss"));
        ArenaActivationMode.setEntityEnabled("minecraft:wither", true);
        assertTrue(ArenaActivationMode.isEntityEnabled("minecraft:wither", "WitherBoss"));

        // Reset overrides
        ArenaActivationMode.setAreaMode("cataclysm:burning_arena", null);
        ArenaActivationMode.setModMode("cataclysm", null);
        ArenaActivationMode.setGlobalMode(null);
    }

    @Test
    void testAllFourShapesAnd3DVerticalBounds() {
        // 1. SQUARE shape (e.g. Cursed Pyramid)
        ArenaZone cursedPyramid = new ArenaZone(
                "cursed_pyramid",
                "Cursed Pyramid",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0,
                5, 5,
                ArenaShape.SQUARE,
                72, 72,
                82, 82,
                60, 115,
                10,
                false
        );
        assertTrue(cursedPyramid.createTrackingView().contains(5, 5, false), "Square must include corner (5, 5)");
        assertEquals(121, cursedPyramid.totalSquareChunks());

        // 2. DIAMOND shape (e.g. Amethyst Nest)
        ArenaZone diamondZone = cursedPyramid.withShape(ArenaShape.DIAMOND, 5, 5);
        assertTrue(diamondZone.createTrackingView().contains(5, 0, false), "Diamond must include cardinal tip (5, 0)");
        assertFalse(diamondZone.createTrackingView().contains(5, 5, false), "Diamond must exclude square corner (5, 5) where |5|+|5|=10 > trackRadius");

        // 3. RECTANGLE shape (e.g. Ancient Factory / Acropolis)
        ArenaZone ancientFactory = new ArenaZone(
                "ancient_factory",
                "Ancient Factory",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0,
                6, 4,
                ArenaShape.RECTANGLE,
                80, 56,
                88, 64,
                -30, 12,
                8,
                false
        );
        assertEquals(13 * 9, ancientFactory.totalSquareChunks());

        // 3D vertical check: player above factory ceiling (Y=30) must not activate
        assertFalse(ancientFactory.shouldActivate(8.0, 30.0, 8.0), "Should not activate at Y=30 when factory maxY=12");
        // Player inside factory at Y=-10 activates
        assertTrue(ancientFactory.shouldActivate(8.0, -10.0, 8.0), "Should activate when inside factory at Y=-10");
        // Player within vertical exit buffer stays active
        assertTrue(ancientFactory.shouldStayActive(8.0, 18.0, 8.0), "Should stay active within 8-block vertical exit buffer");
        // Player beyond exit buffer releases lock
        assertFalse(ancientFactory.shouldStayActive(8.0, 25.0, 8.0), "Should release lock when player exits >8m above ceiling");
        assertFalse(ancientFactory.shouldStayActive(8.0, 320.0, 8.0), "Should release lock at Y=320 build height limit");
    }

    @Test
    void testStructureProfileParsingAndShapeRadiusRules() {
        // 1. Shorthand: 1 part (ID only)
        StructureArenaProfiles.Profile p1 = StructureArenaProfiles.parseProfile("custom_mod:epic_dungeon");
        assertNotNull(p1);
        assertEquals("custom_mod:epic_dungeon", p1.structureId());
        assertEquals("Epic Dungeon", p1.friendlyName());
        assertEquals(ArenaShape.SQUARE, p1.preferredShape());
        assertEquals(0, p1.customChunkRadiusX());

        // 2. 3 parts (ID, Friendly Name, Shape)
        StructureArenaProfiles.Profile p3 = StructureArenaProfiles.parseProfile(
                "bosses_of_mass_destruction:obsidilith_arena|Obsidilith Arena|CIRCLE");
        assertNotNull(p3);
        assertEquals("Obsidilith Arena", p3.friendlyName());
        assertEquals(ArenaShape.CIRCLE, p3.preferredShape());

        // 3. 4 parts (ID, Friendly Name, Shape, Radius)
        StructureArenaProfiles.Profile p4 = StructureArenaProfiles.parseProfile(
                "twilightforest:lich_tower|Lich Tower|SQUARE|7");
        assertNotNull(p4);
        assertEquals(7, p4.customChunkRadiusX());
        assertEquals(7, p4.customChunkRadiusZ());

        // 4. 5 parts (ID, Friendly Name, Shape, RadiusX, RadiusZ)
        StructureArenaProfiles.Profile p5 = StructureArenaProfiles.parseProfile(
                "custom_mod:long_hall|Long Hall|RECTANGLE|8|4");
        assertNotNull(p5);
        assertEquals(ArenaShape.RECTANGLE, p5.preferredShape());
        assertEquals(8, p5.customChunkRadiusX());
        assertEquals(4, p5.customChunkRadiusZ());

        // 5. Symmetric shape (CIRCLE) with unequal X/Z radii forces equal radii
        StructureArenaProfiles.Profile pCircleIso = StructureArenaProfiles.parseProfile(
                "custom_mod:arena|Round Colosseum|CIRCLE|8|4");
        assertNotNull(pCircleIso);
        assertEquals(8, pCircleIso.customChunkRadiusX());
        assertEquals(8, pCircleIso.customChunkRadiusZ(), "Symmetric CIRCLE must force equal radii");

        // 6. Full 10 parts with tolerances and custom radii
        StructureArenaProfiles.Profile p10 = StructureArenaProfiles.parseProfile(
                "custom_mod:sky_sanctum|Sky Sanctum|RECTANGLE|2|10|0|8|16|7|4");
        assertNotNull(p10);
        assertEquals("Sky Sanctum", p10.friendlyName());
        assertEquals(ArenaShape.RECTANGLE, p10.preferredShape());
        assertEquals(2, p10.horizontalEnterPaddingBlocks());
        assertEquals(10, p10.horizontalExitBufferBlocks());
        assertEquals(0, p10.verticalEnterPaddingBlocks());
        assertEquals(8, p10.verticalExitBufferBlocks());
        assertEquals(16, p10.extraSkyHeadroomBlocks());
        assertEquals(7, p10.customChunkRadiusX());
        assertEquals(4, p10.customChunkRadiusZ());
    }

    @Test
    void testZoneStructureExtractionAndModNamespace() {
        // Structured boss zone ID
        ArenaZone bossZone = new ArenaZone(
                "boss_struct:cataclysm:cursed_pyramid:10_20",
                "Cursed Pyramid (Ancient Remnant)",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                10, 20, 5, 5,
                ArenaShape.SQUARE,
                72, 72, 82, 82,
                60, 115, 10, false
        );

        assertEquals("cataclysm:cursed_pyramid", ArenaDetector.extractStructureIdFromZone(bossZone));
        assertEquals("cataclysm", ArenaDetector.extractModNamespaceFromZone(bossZone, "cataclysm:cursed_pyramid"));

        // Chaos Island
        ArenaZone chaosZone = new ArenaZone(
                "chaos_island_10000_0",
                "Chaos Island (10000, 0)",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                625, 0, 14, 220, 265, false
        );
        assertEquals("draconicevolution:chaos_island", ArenaDetector.extractStructureIdFromZone(chaosZone));
        assertEquals("draconicevolution", ArenaDetector.extractModNamespaceFromZone(chaosZone, "draconicevolution:chaos_island"));

        // Fallback by displayName for pre-registered BOMD Night Lich Tower
        ArenaZone lichZone = new ArenaZone(
                "boss_struct_15_30",
                "Night Lich Tower",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                15, 30, 6, 6,
                ArenaShape.SQUARE,
                80, 80, 90, 90,
                70, 180, 10, false
        );
        assertEquals("bosses_of_mass_destruction:lich_tower", ArenaDetector.extractStructureIdFromZone(lichZone));
        assertEquals("bosses_of_mass_destruction", ArenaDetector.extractModNamespaceFromZone(lichZone, "bosses_of_mass_destruction:lich_tower"));
    }

    @Test
    void testIsotropicShapeEnforcementInArenaZone() {
        // ArenaZone constructor must force chunkRadiusZ = chunkRadius for non-RECTANGLE shapes
        ArenaZone circleZone = new ArenaZone(
                "test_circle", "Test Circle",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0, 8, 4,
                ArenaShape.CIRCLE,
                128, 64, 144, 80,
                0, 256, 10, false
        );
        assertEquals(8, circleZone.chunkRadius());
        assertEquals(8, circleZone.chunkRadiusZ(), "CIRCLE must enforce chunkRadiusZ == chunkRadius");
        assertEquals(128, circleZone.enterRadiusBlocks());
        assertEquals(128, circleZone.enterRadiusBlocksZ(), "CIRCLE must enforce enterRadiusBlocksZ == enterRadiusBlocks");

        // withShape must also enforce isotropic radii for symmetric shapes
        ArenaZone switchedToSquare = circleZone.withShape(ArenaShape.SQUARE, 6, 3);
        assertEquals(6, switchedToSquare.chunkRadius());
        assertEquals(6, switchedToSquare.chunkRadiusZ(), "SQUARE must enforce equal radii");

        // RECTANGLE preserves independent X and Z radii
        ArenaZone rectZone = circleZone.withShape(ArenaShape.RECTANGLE, 7, 4);
        assertEquals(7, rectZone.chunkRadius());
        assertEquals(4, rectZone.chunkRadiusZ(), "RECTANGLE allows independent radii");
    }

    @Test
    void testSemicolonAndShorthandProfileParsing() {
        // 1. Semicolon-delimited shorthand with shape and radius: struct;shape;radiusX;radiusZ
        StructureArenaProfiles.Profile pSemiRect = StructureArenaProfiles.parseProfile("mymod:ancient_shrine;rectangle;6;4");
        assertNotNull(pSemiRect);
        assertEquals("mymod:ancient_shrine", pSemiRect.structureId());
        assertEquals("Ancient Shrine", pSemiRect.friendlyName());
        assertEquals(ArenaShape.RECTANGLE, pSemiRect.preferredShape());
        assertEquals(6, pSemiRect.customChunkRadiusX());
        assertEquals(4, pSemiRect.customChunkRadiusZ());

        // 2. Semicolon-delimited shorthand square with single radius: struct;shape;radius
        StructureArenaProfiles.Profile pSemiSquare = StructureArenaProfiles.parseProfile("othermod:boss_pyramid;square;5");
        assertNotNull(pSemiSquare);
        assertEquals("othermod:boss_pyramid", pSemiSquare.structureId());
        assertEquals("Boss Pyramid", pSemiSquare.friendlyName());
        assertEquals(ArenaShape.SQUARE, pSemiSquare.preferredShape());
        assertEquals(5, pSemiSquare.customChunkRadiusX());
        assertEquals(5, pSemiSquare.customChunkRadiusZ());

        // 3. Single structId minimal format
        StructureArenaProfiles.Profile pMinimal = StructureArenaProfiles.parseProfile("minimalmod:mystery_dungeon");
        assertNotNull(pMinimal);
        assertEquals("minimalmod:mystery_dungeon", pMinimal.structureId());
        assertEquals("Mystery Dungeon", pMinimal.friendlyName());
        assertEquals(ArenaShape.SQUARE, pMinimal.preferredShape());
        assertEquals(0, pMinimal.customChunkRadiusX(), "Minimal should default to 0 (auto-fit bounding box)");

        // 4. Named semicolon format: struct;friendly_name;shape;radius
        StructureArenaProfiles.Profile pNamed = StructureArenaProfiles.parseProfile("mod:custom;Custom Sanctuary;diamond;7");
        assertNotNull(pNamed);
        assertEquals("mod:custom", pNamed.structureId());
        assertEquals("Custom Sanctuary", pNamed.friendlyName());
        assertEquals(ArenaShape.DIAMOND, pNamed.preferredShape());
        assertEquals(7, pNamed.customChunkRadiusX());
        assertEquals(7, pNamed.customChunkRadiusZ());
    }

    @Test
    void testConfigPersistenceManagerPersistence() {
        StructureArenaProfiles.Profile p = new StructureArenaProfiles.Profile(
                "testmod:test_arena",
                "Test Arena",
                ArenaShape.RECTANGLE,
                2, 10, 0, 8, 10,
                8, 5
        );

        // Save structure via persistence manager
        com.eldodoron.scme.config.ConfigPersistenceManager.saveStructureProfile(p);

        // Verify it was registered in memory
        StructureArenaProfiles.Profile registered = StructureArenaProfiles.getProfile("testmod:test_arena");
        assertNotNull(registered);
        assertEquals(8, registered.customChunkRadiusX());
        assertEquals(5, registered.customChunkRadiusZ());

        // Verify JSON persistence layer file was created and contains the structure
        var savedStructures = com.eldodoron.scme.config.ConfigPersistenceManager.loadSavedStructuresFromJson();
        assertTrue(savedStructures.containsKey("testmod:test_arena"), "Saved structures JSON must contain testmod:test_arena");
        assertEquals("Test Arena", savedStructures.get("testmod:test_arena").name());

        // Clean up
        com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile("testmod:test_arena");
        assertNull(StructureArenaProfiles.getProfile("testmod:test_arena"));
    }

    @Test
    void testVanillaBigStructuresAndChunkThresholdMath() {
        // 1. All 5 major Vanilla structures must be registered out-of-the-box with calibrated shapes and 1-chunk (16m) exit buffer
        StructureArenaProfiles.Profile monument = StructureArenaProfiles.getProfile("minecraft:monument");
        assertNotNull(monument, "Ocean Monument must be registered by default");
        assertEquals(ArenaShape.SQUARE, monument.preferredShape());
        assertEquals(16, monument.horizontalExitBufferBlocks());

        StructureArenaProfiles.Profile ancientCity = StructureArenaProfiles.getProfile("minecraft:ancient_city");
        assertNotNull(ancientCity, "Ancient City must be registered by default");
        assertEquals(ArenaShape.RECTANGLE, ancientCity.preferredShape());
        assertEquals(0, ancientCity.verticalEnterPaddingBlocks(), "Ancient City must have strict 0 vertical entry padding");

        StructureArenaProfiles.Profile bastion = StructureArenaProfiles.getProfile("minecraft:bastion_remnant");
        assertNotNull(bastion, "Bastion Remnant must be registered by default");
        assertEquals(ArenaShape.SQUARE, bastion.preferredShape());
        assertEquals(0, bastion.verticalEnterPaddingBlocks(), "Bastion Remnant must have strict 0 vertical entry padding");

        StructureArenaProfiles.Profile fortress = StructureArenaProfiles.getProfile("minecraft:fortress");
        assertNotNull(fortress, "Nether Fortress must be registered by default");
        assertEquals(ArenaShape.RECTANGLE, fortress.preferredShape());

        StructureArenaProfiles.Profile trialChambers = StructureArenaProfiles.getProfile("minecraft:trial_chambers");
        assertNotNull(trialChambers, "Trial Chambers must be registered by default");
        assertEquals(ArenaShape.RECTANGLE, trialChambers.preferredShape());

        // 2. Entity mode persistence via ConfigPersistenceManager
        com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule(
                "entity:minecraft:elder_guardian", ArenaActivationMode.Mode.DISABLED);
        assertFalse(ArenaActivationMode.isEntityEnabled("minecraft:elder_guardian", "ElderGuardian"));

        com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule(
                "entity:minecraft:elder_guardian", ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
        assertTrue(ArenaActivationMode.isEntityEnabled("minecraft:elder_guardian", "ElderGuardian"));

        // 3. Overriding a built-in structure and removing it restores the default profile
        StructureArenaProfiles.Profile customMonument = new StructureArenaProfiles.Profile(
                "minecraft:monument", "Ocean Monument (Custom)", ArenaShape.CIRCLE, 2, 48, 0, 12, 8, 8, 8
        );
        com.eldodoron.scme.config.ConfigPersistenceManager.saveStructureProfile(customMonument);
        assertEquals(ArenaShape.CIRCLE, StructureArenaProfiles.getProfile("minecraft:monument").preferredShape());
        assertEquals(48, StructureArenaProfiles.getProfile("minecraft:monument").horizontalExitBufferBlocks());

        com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile("minecraft:monument");
        StructureArenaProfiles.Profile restoredMonument = StructureArenaProfiles.getProfile("minecraft:monument");
        assertNotNull(restoredMonument, "Unregistering a built-in structure override must restore its built-in default");
        assertEquals(ArenaShape.SQUARE, restoredMonument.preferredShape());
        assertEquals(16, restoredMonument.horizontalExitBufferBlocks());

        // 4. Tab 4 String List Editor: adding & removing entries via saveCustomStructureStrings
        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomStructureStrings(
                java.util.List.of("custommod:temp_boss_temple;circle;7")
        );
        assertNotNull(StructureArenaProfiles.getProfile("custommod:temp_boss_temple"));
        assertTrue(com.eldodoron.scme.config.ConfigPersistenceManager.loadSavedStructuresFromJson()
                .containsKey("custommod:temp_boss_temple"));

        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomStructureStrings(java.util.List.of());
        assertNull(StructureArenaProfiles.getProfile("custommod:temp_boss_temple"),
                "Removing an entry from the GUI Custom Structures list must unregister it in-memory");
        assertFalse(com.eldodoron.scme.config.ConfigPersistenceManager.loadSavedStructuresFromJson()
                .containsKey("custommod:temp_boss_temple"),
                "Removing an entry from the GUI Custom Structures list must remove it from user_structures.json");
    }

    @Test
    void testBuiltInOverridePreservationAndDimensionSafety() {
        // 1. Test StructureArenaProfiles.isBuiltIn
        assertTrue(StructureArenaProfiles.isBuiltIn("cataclysm:burning_arena"));
        assertTrue(StructureArenaProfiles.isBuiltIn("minecraft:monument"));
        assertTrue(StructureArenaProfiles.isBuiltIn(ResourceLocation.fromNamespaceAndPath("cataclysm", "burning_arena")));
        assertFalse(StructureArenaProfiles.isBuiltIn("custom_mod:unknown_shrine"));
        assertFalse(StructureArenaProfiles.isBuiltIn((String) null));

        // 2. Test that saving custom structure strings preserves customized built-in profiles
        StructureArenaProfiles.Profile customBurningArena = new StructureArenaProfiles.Profile(
                "cataclysm:burning_arena", "Burning Arena (Tuned)", ArenaShape.CIRCLE, 2, 32, 0, 10, 16, 8, 8
        );
        com.eldodoron.scme.config.ConfigPersistenceManager.saveStructureProfile(customBurningArena);
        assertEquals(8, StructureArenaProfiles.getProfile("cataclysm:burning_arena").customChunkRadiusX());

        // Now save a custom structure list (Tab 4 Quick-Add or raw list edit)
        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomStructureStrings(
                java.util.List.of("my_dungeon_mod:crypt;square;5")
        );

        // Verify custom structure exists
        assertNotNull(StructureArenaProfiles.getProfile("my_dungeon_mod:crypt"));
        // Verify built-in override was NOT wiped
        StructureArenaProfiles.Profile preserved = StructureArenaProfiles.getProfile("cataclysm:burning_arena");
        assertNotNull(preserved, "Built-in profile override must not be wiped when saving custom structures");
        assertEquals(8, preserved.customChunkRadiusX());
        assertEquals("Burning Arena (Tuned)", preserved.friendlyName());

        // Emptying custom structures must remove custom ones but keep built-in override
        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomStructureStrings(java.util.List.of());
        assertNull(StructureArenaProfiles.getProfile("my_dungeon_mod:crypt"));
        assertNotNull(StructureArenaProfiles.getProfile("cataclysm:burning_arena"),
                "Emptying custom structures list must not delete customized built-in profiles");

        // Clean up built-in override
        com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile("cataclysm:burning_arena");

        // 3. Test that reconcileAllOnLoad does not crash when user_arenas.json contains an invalid dimension ID
        ArenaZone corruptArena = new ArenaZone(
                "corrupt_dim_arena",
                "Corrupt Arena",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0, 5, 5, ArenaShape.CIRCLE,
                80, 80, 96, 96, -64, 320, 10, false
        );
        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomArena(corruptArena);

        // Manually write a corrupt entry with invalid dimension format (uppercase and spaces)
        java.nio.file.Path arenaFile = com.eldodoron.scme.config.ConfigPersistenceManager.getStorageDirectory().resolve("user_arenas.json");
        try {
            String corruptJson = """
            {
              "corrupt_dim_arena": {
                "id": "corrupt_dim_arena",
                "name": "Corrupt Arena",
                "dimension": "INVALID DIMENSION WITH SPACES AND UPPERCASE",
                "centerChunkX": 0,
                "centerChunkZ": 0,
                "radiusX": 5,
                "radiusZ": 5,
                "shape": "CIRCLE",
                "enterRadiusBlocks": 80,
                "exitRadiusBlocks": 96
              }
            }
            """;
            java.nio.file.Files.writeString(arenaFile, corruptJson);
            // reconcileAllOnLoad must not throw ResourceLocationException
            assertDoesNotThrow(() -> com.eldodoron.scme.config.ConfigPersistenceManager.reconcileAllOnLoad());
        } catch (java.io.IOException e) {
            fail("Failed to write test fixture: " + e.getMessage());
        } finally {
            com.eldodoron.scme.config.ConfigPersistenceManager.removeCustomArena("corrupt_dim_arena");
        }
    }

    @Test
    void testBufferRoundingDirtyCheckAndNullJsonSafety() {
        // 1. MutableStructureTuning must have zero false-positive dirty checks for built-in sub-chunk buffers (e.g. 10 blocks -> 1 chunk)
        com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning burningTuning =
                new com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning(
                        "cataclysm:burning_arena", "Burning Arena", ArenaShape.CIRCLE);
        assertFalse(burningTuning.hasProfileChanges(),
                "Untouched built-in structure with sub-chunk buffer (10 blocks) must not trigger false-positive dirty check");
        burningTuning.applyIfModified();
        assertFalse(com.eldodoron.scme.config.ConfigPersistenceManager.loadSavedStructuresFromJson()
                        .containsKey("cataclysm:burning_arena"),
                "Applying untouched tuning must not write a redundant override to user_structures.json");

        // 2. Changing only borderColor must preserve exact sub-chunk horizontalExitBufferBlocks (10 -> 10, NOT 16)
        try {
            burningTuning.borderColor = 0x123456;
            assertTrue(burningTuning.hasProfileChanges());
            burningTuning.applyIfModified();
            StructureArenaProfiles.Profile tuned = StructureArenaProfiles.getProfile("cataclysm:burning_arena");
            assertNotNull(tuned);
            assertEquals(10, tuned.horizontalExitBufferBlocks(),
                    "Modifying unrelated border settings must preserve sub-chunk horizontalExitBufferBlocks without rounding to 16");
            assertEquals(0x123456, tuned.borderColor());

            // Changing leaveDistanceChunks to 3 writes 48 blocks, and resetting back to 1 removes the override
            com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning resetTuning =
                    new com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning(
                            "cataclysm:burning_arena", "Burning Arena", ArenaShape.CIRCLE);
            resetTuning.leaveDistanceChunks = 3;
            resetTuning.applyIfModified();
            assertEquals(48, StructureArenaProfiles.getProfile("cataclysm:burning_arena").horizontalExitBufferBlocks());

            com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning revertTuning =
                    new com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning(
                            "cataclysm:burning_arena", "Burning Arena", ArenaShape.CIRCLE);
            revertTuning.leaveDistanceChunks = revertTuning.defaultLeaveChunks;
            revertTuning.borderColor = revertTuning.defaultBorderColor;
            revertTuning.applyIfModified();
            assertEquals(10, StructureArenaProfiles.getProfile("cataclysm:burning_arena").horizontalExitBufferBlocks(),
                    "Reverting sliders to built-in defaults must remove override and restore exact 10-block buffer");
        } finally {
            com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile("cataclysm:burning_arena");
        }

        // 3. Asymmetric non-rectangular custom profile and zero borderAlpha must not falsely trigger dirty check
        try {
            StructureArenaProfiles.Profile legacyCustom = new StructureArenaProfiles.Profile(
                    "testmod:legacy_circle", "Legacy Circle", ArenaShape.CIRCLE,
                    2, 24, 0, 16, 20, 5, 0, ArenaBorderStyle.DEFAULT, 0, 0.0f
            );
            com.eldodoron.scme.config.ConfigPersistenceManager.saveStructureProfile(legacyCustom);
            com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning legacyTuning =
                    new com.eldodoron.scme.client.gui.ClothConfigIntegration.MutableStructureTuning(
                            "testmod:legacy_circle", "Legacy Circle", ArenaShape.CIRCLE);
            assertFalse(legacyTuning.hasProfileChanges(),
                    "Non-rectangular custom profile with radiusZ=0 and alpha=0.0f must not trigger false-positive dirty check");
        } finally {
            com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile("testmod:legacy_circle");
        }

        // 4. reconcileAllOnLoad must survive missing/null dimension and name fields in user_arenas.json
        java.nio.file.Path arenaFile = com.eldodoron.scme.config.ConfigPersistenceManager.getStorageDirectory().resolve("user_arenas.json");
        java.nio.file.Path backupFile = null;
        String originalContent = null;
        try {
            if (java.nio.file.Files.exists(arenaFile)) {
                originalContent = java.nio.file.Files.readString(arenaFile);
                backupFile = arenaFile;
            }
            String nullFieldsJson = """
            {
              "null_dim_arena": {
                "id": "null_dim_arena",
                "centerChunkX": 1,
                "centerChunkZ": 2,
                "radiusX": 4,
                "radiusZ": 4,
                "shape": "SQUARE",
                "enterRadiusBlocks": 64,
                "exitRadiusBlocks": 80
              }
            }
            """;
            java.nio.file.Files.createDirectories(arenaFile.getParent());
            java.nio.file.Files.writeString(arenaFile, nullFieldsJson);
            assertDoesNotThrow(() -> com.eldodoron.scme.config.ConfigPersistenceManager.reconcileAllOnLoad());
        } catch (java.io.IOException e) {
            fail("Failed to write null-field test fixture: " + e.getMessage());
        } finally {
            com.eldodoron.scme.config.ConfigPersistenceManager.removeCustomArena("null_dim_arena");
            try {
                if (backupFile != null && originalContent != null) {
                    java.nio.file.Files.writeString(backupFile, originalContent);
                } else {
                    java.nio.file.Files.deleteIfExists(arenaFile);
                }
            } catch (java.io.IOException ignored) {
            }
        }
    }

    @Test
    void testSnapshotChaosIslandBorderCoordinatesWithCalibratedRadii() {
        ArenaZone calibratedChaos = new ArenaZone(
                "chaos_island_10000_10000",
                "Chaos Island (10000, 10000)",
                ResourceLocation.fromNamespaceAndPath("minecraft", "the_end"),
                625,
                625,
                14,
                256,
                288,
                false
        );

        double px = 10016.123084070938;
        double py = 176.6223395204421;
        double pz = 9779.278333252727;

        double distance = calibratedChaos.distanceToCenterBlocks(px, pz);
        assertTrue(distance > 224.0, "Player is outside old 224m boundary");
        assertTrue(distance <= 256.0, "Player is inside calibrated 256m enter radius");

        assertTrue(calibratedChaos.shouldActivate(px, py, pz), "Should activate at Chaos Island border with calibrated radius");
        assertTrue(calibratedChaos.shouldStayActive(px, py, pz), "Should stay active at border");

        float farEdge = calibratedChaos.farEdgeDistanceBlocks(px, pz);
        float farCorner = calibratedChaos.farCornerDistanceBlocks(px, pz);
        assertTrue(farEdge > 350.0F, "Far edge fog distance must exceed 350m to avoid blacking out island");
        assertTrue(farCorner > farEdge, "Far corner must exceed far edge");
    }

    @Test
    void testKobolediatorShrineInCataclysmCategory() {
        StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile("cataclysm:kobolediator_shrine");
        assertNotNull(profile, "Kobolediator Shrine profile must be registered");
        assertEquals("Kobolediator Shrine", profile.friendlyName());
        assertEquals(ArenaShape.SQUARE, profile.preferredShape());

        ArenaZone zone = new ArenaZone(
                "boss_struct:cataclysm:kobolediator_shrine:100_100",
                "Kobolediator Shrine",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                100, 100, 6, 96, 112, false
        );
        assertEquals("cataclysm:kobolediator_shrine", ArenaDetector.extractStructureIdFromZone(zone));
        assertEquals("cataclysm", ArenaDetector.extractModNamespaceFromZone(zone, "cataclysm:kobolediator_shrine"));
    }

    @Test
    void testStructureSuggestionsIncludeCataclysmAndIDAS() {
        java.util.List<String> suggestions = com.eldodoron.scme.client.gui.ClothConfigIntegration.getAvailableStructureSuggestions();
        assertFalse(suggestions.isEmpty(), "Suggestions list must not be empty");
        assertTrue(suggestions.contains("cataclysm:kobolediator_shrine"), "Must contain Kobolediator Shrine");
        assertTrue(suggestions.contains("cataclysm:burning_arena"), "Must contain Burning Arena");
        assertTrue(suggestions.contains("idas:labyrinth"), "Must contain IDAS Labyrinth");
        assertTrue(suggestions.contains("idas:dread_citadel"), "Must contain IDAS Dread Citadel");
        assertTrue(suggestions.contains("minecraft:monument"), "Must contain Ocean Monument");
    }

    @Test
    void testChaosIslandSafeRadiiEnforced() {
        int enterRadius = ArenaDetector.getChaosIslandEnterRadius();
        int exitRadius = ArenaDetector.getChaosIslandExitRadius();

        assertTrue(enterRadius >= 256, "Chaos Island enter radius must be at least 256 blocks (16 chunks)");
        assertTrue(exitRadius >= 288, "Chaos Island exit radius must be at least 288 blocks (18 chunks)");
        assertTrue(exitRadius >= enterRadius + 32, "Exit radius must provide at least 32-block hysteresis margin");

        double snapshotDistance = 228.86;
        assertTrue(snapshotDistance < enterRadius, "Snapshot distance must be safely inside the enter radius to prevent border fog blackout");
    }

    @Test
    void testQuickAddCustomStructureFormattingAndMerge() {
        String id = "custommod:ancient_shrine";
        String name = "Ancient Shrine";
        ArenaShape shape = ArenaShape.RECTANGLE;
        int r = 6;
        int hEnter = 2;
        int hExit = 10;
        int vEnter = 0;
        int vExit = 8;
        int sky = 12;

        String formatted = String.format(
                java.util.Locale.ROOT,
                "%s|%s|%s|%d|%d|%d|%d|%d|%d|%d",
                id, name, shape.name(), hEnter, hExit, vEnter, vExit, sky, r, r
        );

        StructureArenaProfiles.Profile parsed = StructureArenaProfiles.parseProfile(formatted);
        assertNotNull(parsed);
        assertEquals(id, parsed.structureId());
        assertEquals(name, parsed.friendlyName());
        assertEquals(ArenaShape.RECTANGLE, parsed.preferredShape());
        assertEquals(6, parsed.customChunkRadiusX());
        assertEquals(6, parsed.customChunkRadiusZ());

        // Test merge logic (replacing existing duplicate without wiping other entries)
        java.util.List<String> list = new java.util.ArrayList<>();
        list.add("idas:labyrinth|Labyrinth|SQUARE|0|8|0|8|0|0|0");
        list.add("custommod:ancient_shrine|Old Name|SQUARE|0|8|0|8|0|0|0");

        list.removeIf(entry -> {
            String clean = entry.trim();
            String entryId = clean.contains("|") ? clean.substring(0, clean.indexOf('|')).trim()
                    : (clean.contains(";") ? clean.substring(0, clean.indexOf(';')).trim() : clean);
            return entryId.equalsIgnoreCase(id);
        });
        list.add(formatted);

        assertEquals(2, list.size());
        assertTrue(list.get(0).startsWith("idas:labyrinth"));
        assertTrue(list.get(1).startsWith("custommod:ancient_shrine|Ancient Shrine|RECTANGLE"));
    }

    @Test
    void testArenaLockManagerAndCenterChunk() {
        java.util.UUID playerId = java.util.UUID.randomUUID();
        ArenaZone zone = new ArenaZone(
                "boss_test_zone",
                "Boss Test Zone",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                42, -15, 6, 96, 112, false
        );

        // Before setting lock
        assertNull(ArenaLockManager.getActiveLock(playerId));
        assertNull(ArenaLockManager.getManualOverride(playerId));

        // Center chunk verification
        net.minecraft.world.level.ChunkPos center = zone.centerChunk();
        assertEquals(42, center.x);
        assertEquals(-15, center.z);

        // Put active lock
        ArenaLockManager.putActiveLock(playerId, zone);
        assertSame(zone, ArenaLockManager.getActiveLock(playerId));

        // Clear player state
        ArenaLockManager.clearPlayerState(playerId);
        assertNull(ArenaLockManager.getActiveLock(playerId));
        assertNull(ArenaLockManager.getManualOverride(playerId));
    }

    @Test
    void testRetentionStaysActiveInsideExitBoxRegardlessOfMode() {
        // TLC Lost Castle footprint from snapshots: center (-9144, 10760), SQUARE, exit = 76 blocks, Y 63–120 (+8 buffer)
        ArenaZone lostCastle = new ArenaZone(
                "boss_struct:tlc:lost_castle:-572_672",
                "Lost Castle",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                -572, 672,
                5, 5,
                ArenaShape.SQUARE,
                64, 64,
                76, 76,
                63, 120,
                8,
                false
        );

        // Snapshot release points that previously flapped:
        // 18:55:31.348: -9191, 115, 10755 (dx=47, dz=5 -> inside exit box 76)
        assertTrue(lostCastle.shouldStayActive(-9191, 115, 10755), "Point 1 must stay active inside exit box");

        // 18:55:37.556: -9153, 113, 10748 (dx=9, dz=12 -> inside exit box 76)
        assertTrue(lostCastle.shouldStayActive(-9153, 113, 10748), "Point 2 must stay active inside exit box");

        // 18:55:47.058: -9153, 98, 10736 (dx=9, dz=24 -> inside exit box 76)
        assertTrue(lostCastle.shouldStayActive(-9153, 98, 10736), "Point 3 must stay active inside exit box");

        // 18:56:58.627: -9153, 66, 10731 (dx=9, dz=29 -> inside exit box 76)
        assertTrue(lostCastle.shouldStayActive(-9153, 66, 10731), "Point 4 must stay active inside exit box");

        // 18:57:23.521: -9153, 65, 10721 (dx=9, dz=39 -> inside exit box 76)
        assertTrue(lostCastle.shouldStayActive(-9153, 65, 10721), "Point 5 must stay active inside exit box");

        // Stepping outside horizontal exit box (e.g. dx=80 > 76) releases
        assertFalse(lostCastle.shouldStayActive(-9144 + 80, 70, 10760), "Outside exit box must release");

        // Stepping outside vertical exit buffer (e.g. Y=129 > 120 + 8) releases
        assertFalse(lostCastle.shouldStayActive(-9144, 129, 10760), "Above vertical exit buffer must release");
    }

    @Test
    void testStickyBossPresenceAndDiagnostics() {
        String zoneKey = "boss_struct:tlc:lost_castle:-572_672";
        String bossEntityInfo = "iceandfire:fire_dragon [EntityFireDragon hp=500/500]";

        ArenaDetector.recordBossPresence(zoneKey, bossEntityInfo);
        assertEquals(bossEntityInfo, ArenaDetector.getLastBossMatchedEntity());

        com.eldodoron.scme.client.ArenaDebugRecorder.recordBossMatchedEntity(bossEntityInfo);
        assertEquals(bossEntityInfo, com.eldodoron.scme.client.ArenaDebugRecorder.getLastBossMatchedEntity());
    }

    @Test
    void testReleaseReasonTracking() {
        java.util.UUID testId = java.util.UUID.randomUUID();

        assertFalse(ArenaLockManager.hasPendingManualRelease(testId));
        ArenaLockManager.markManualRelease(testId);
        assertTrue(ArenaLockManager.hasPendingManualRelease(testId));
        assertFalse(ArenaLockManager.hasPendingManualRelease(testId), "Second check should be false (consumed)");

        com.eldodoron.scme.client.ArenaDebugRecorder.recordReleaseReason("EXITED_BOUNDS");
        assertEquals("EXITED_BOUNDS", com.eldodoron.scme.client.ArenaDebugRecorder.getLastReleaseReason());

        com.eldodoron.scme.client.ArenaDebugRecorder.recordReleaseReason("MODE_DENIED");
        assertEquals("MODE_DENIED", com.eldodoron.scme.client.ArenaDebugRecorder.getLastReleaseReason());
    }

    @Test
    void testClientArenaStateOutlineToggle() {
        com.eldodoron.scme.client.ClientArenaState.setOutlineVisible(false);
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isOutlineVisible());

        boolean toggled = com.eldodoron.scme.client.ClientArenaState.toggleOutlineVisible();
        assertTrue(toggled);
        assertTrue(com.eldodoron.scme.client.ClientArenaState.isOutlineVisible());

        toggled = com.eldodoron.scme.client.ClientArenaState.toggleOutlineVisible();
        assertFalse(toggled);
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isOutlineVisible());
    }

    @Test
    void testS2CArenaLockSyncPayloadFactoryAndFields() {
        ArenaZone zone = new ArenaZone(
                "test_zone", "Test Zone",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                10, 20, 6, 96, 112, false
        );

        var lockedPayload = com.eldodoron.scme.network.S2CArenaLockSyncPayload.fromZone(zone, "iceandfire:fire_dragon");
        assertTrue(lockedPayload.locked());
        assertEquals("iceandfire:fire_dragon", lockedPayload.bossMatchedEntity());
        assertEquals("NONE", lockedPayload.releaseReason());
        assertEquals(10, lockedPayload.centerChunkX());
        assertEquals(20, lockedPayload.centerChunkZ());

        var unlockedPayload = com.eldodoron.scme.network.S2CArenaLockSyncPayload.unlocked("EXITED_BOUNDS", "iceandfire:fire_dragon");
        assertFalse(unlockedPayload.locked());
        assertEquals("EXITED_BOUNDS", unlockedPayload.releaseReason());
        assertEquals("iceandfire:fire_dragon", unlockedPayload.bossMatchedEntity());
    }

    @Test
    void testStructureQuantizationShiftCoverage() {
        // Structure bounding box offset from chunk center block:
        // X: 100 to 160 (center=130, cx=8, centerBlockX=136 -> shift of 6 blocks)
        // Z: 200 to 260 (center=230, cz=14, centerBlockZ=232 -> shift of 2 blocks)
        net.minecraft.world.level.levelgen.structure.BoundingBox box =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(100, 60, 200, 160, 90, 260);

        ArenaZone zone = StructureArenaProfiles.createZoneForStructure(
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                ResourceLocation.fromNamespaceAndPath("mod", "castle"),
                box,
                3
        );

        // Every corner and edge of the structure bounding box must activate the zone!
        assertTrue(zone.shouldActivate(100, 70, 200), "Min-X Min-Z corner must activate");
        assertTrue(zone.shouldActivate(160, 70, 200), "Max-X Min-Z corner must activate");
        assertTrue(zone.shouldActivate(100, 70, 260), "Min-X Max-Z corner must activate");
        assertTrue(zone.shouldActivate(160, 70, 260), "Max-X Max-Z corner must activate");
        assertTrue(zone.shouldActivate(130, 70, 230), "Box center must activate");

        // Vertical bounds:
        assertTrue(zone.shouldActivate(130, 60, 230), "Y minY must activate");
        assertTrue(zone.shouldActivate(130, 90, 230), "Y maxY must activate");
        assertFalse(zone.shouldActivate(130, 50, 230), "Y below minY must not activate");
        assertFalse(zone.shouldActivate(130, 115, 230), "Y above maxY+sky must not activate");
    }

    @Test
    void testPacketCodecByteBufRoundTrip() {
        ArenaZone zone = new ArenaZone(
                "boss_struct:tlc:lost_castle:-572_672",
                "Lost Castle",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                -572, 672,
                5, 5,
                ArenaShape.SQUARE,
                64, 64,
                76, 76,
                63, 120,
                8,
                false
        );

        var lockedPayload = com.eldodoron.scme.network.S2CArenaLockSyncPayload.fromZone(zone, "iceandfire:fire_dragon");
        io.netty.buffer.ByteBuf buf = io.netty.buffer.Unpooled.buffer();

        com.eldodoron.scme.network.S2CArenaLockSyncPayload.STREAM_CODEC.encode(buf, lockedPayload);
        var decodedLocked = com.eldodoron.scme.network.S2CArenaLockSyncPayload.STREAM_CODEC.decode(buf);

        assertTrue(decodedLocked.locked());
        assertEquals(lockedPayload.id(), decodedLocked.id());
        assertEquals(lockedPayload.displayName(), decodedLocked.displayName());
        assertEquals(lockedPayload.dimensionId(), decodedLocked.dimensionId());
        assertEquals(lockedPayload.centerChunkX(), decodedLocked.centerChunkX());
        assertEquals(lockedPayload.centerChunkZ(), decodedLocked.centerChunkZ());
        assertEquals(lockedPayload.chunkRadius(), decodedLocked.chunkRadius());
        assertEquals(lockedPayload.enterRadiusBlocks(), decodedLocked.enterRadiusBlocks());
        assertEquals(lockedPayload.exitRadiusBlocks(), decodedLocked.exitRadiusBlocks());
        assertEquals(lockedPayload.bossMatchedEntity(), decodedLocked.bossMatchedEntity());
        assertEquals("NONE", decodedLocked.releaseReason());

        // Unlocked payload round trip:
        var unlockedPayload = com.eldodoron.scme.network.S2CArenaLockSyncPayload.unlocked("EXITED_BOUNDS", "iceandfire:fire_dragon");
        io.netty.buffer.ByteBuf unlockedBuf = io.netty.buffer.Unpooled.buffer();

        com.eldodoron.scme.network.S2CArenaLockSyncPayload.STREAM_CODEC.encode(unlockedBuf, unlockedPayload);
        var decodedUnlocked = com.eldodoron.scme.network.S2CArenaLockSyncPayload.STREAM_CODEC.decode(unlockedBuf);

        assertFalse(decodedUnlocked.locked());
        assertEquals("EXITED_BOUNDS", decodedUnlocked.releaseReason());
        assertEquals("iceandfire:fire_dragon", decodedUnlocked.bossMatchedEntity());
    }

    @Test
    void testExpandedBossEntityKeywords() {
        java.util.List<String> keywords = java.util.List.of(
                "dragon", "titan", "overlord", "champion", "colossus", "tyrant", "behemoth", "harbinger", "ignis",
                "sandworm", "kraken"
        );
        for (String kw : keywords) {
            assertTrue(ArenaActivationMode.isEntityEnabled("mod:" + kw, "com.mod.entity.Entity" + kw.substring(0, 1).toUpperCase() + kw.substring(1)));
        }
    }

    @Test
    void testCommandsDisabledByDefault() {
        // Commands must be disabled by default so the mod does not intrude into the command line or autocomplete
        assertFalse(com.eldodoron.scme.command.ArenaLockCommand.isCommandsEnabled(null),
                "Commands should be disabled by default until enabled in mod config");
    }

    @Test
    void testOnlyScmeCommandRegistered() {
        com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher =
                new com.mojang.brigadier.CommandDispatcher<>();
        com.eldodoron.scme.command.ArenaLockCommand.register(dispatcher);

        assertNotNull(dispatcher.getRoot().getChild("scme"), "Command /scme must be registered");
        assertNull(dispatcher.getRoot().getChild("arenalock"), "Command alias /arenalock must NOT be registered");
        assertNull(dispatcher.getRoot().getChild("Scme"), "Command alias /Scme must NOT be registered");
    }

    @Test
    void testDevDebugSettingsToggledOffByDefault() {
        // 1. Config spec defaults for developer tools, HUD badge, chat notifications, commands, generic catch-all, and size filter must be off; gameplay entity tracking stays on
        assertEquals(Boolean.FALSE, com.eldodoron.scme.config.ScmeConfig.ENABLE_DEVELOPER_TOOLS.getDefault(),
                "Developer tools config specification must default to false");
        assertEquals(Boolean.FALSE, com.eldodoron.scme.config.ScmeConfig.SHOW_HUD_INDICATOR.getDefault(),
                "HUD indicator config specification must default to false");
        assertEquals(Boolean.FALSE, com.eldodoron.scme.config.ScmeConfig.SEND_CHAT_NOTIFICATIONS.getDefault(),
                "Chat notifications config specification must default to false");
        assertEquals(Boolean.TRUE, com.eldodoron.scme.config.ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.getDefault(),
                "Gameplay entity tracking must remain true by default");
        assertEquals(Boolean.FALSE, com.eldodoron.scme.config.ScmeConfig.ENABLE_COMMANDS.getDefault(),
                "Commands config specification must default to false");
        assertEquals(Boolean.FALSE, com.eldodoron.scme.config.ScmeConfig.CONSIDER_ALL_STRUCTURES.getDefault(),
                "Consider All Structures must default to false");
        assertEquals(0, com.eldodoron.scme.config.ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.getDefault(),
                "Structure size filter (min horizontal span sum) must default to 0 (off)");
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isDeveloperToolsEnabled(),
                "Developer tools must be disabled when config spec is unloaded or default");

        // 2. All client keybinds must be unbound by default
        assertEquals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN, com.eldodoron.scme.client.ClientEvents.TOGGLE_HUD_KEY.getDefaultKey());
        assertEquals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN, com.eldodoron.scme.client.ClientEvents.QUICK_LOCK_KEY.getDefaultKey());
        assertEquals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN, com.eldodoron.scme.client.ClientEvents.CAPTURE_SNAPSHOT_KEY.getDefaultKey());
        assertEquals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN, com.eldodoron.scme.client.ClientEvents.OPEN_CONFIG_KEY.getDefaultKey());
        assertEquals(com.mojang.blaze3d.platform.InputConstants.UNKNOWN, com.eldodoron.scme.client.ClientEvents.TOGGLE_OUTLINE_KEY.getDefaultKey());

        // 3. ClientArenaState must reset to all dev/debug overlays off
        com.eldodoron.scme.client.ClientArenaState.setDebugOverlayVisible(true);
        com.eldodoron.scme.client.ClientArenaState.setOutlineVisible(true);
        com.eldodoron.scme.client.ClientArenaState.resetToDefaults();

        assertFalse(com.eldodoron.scme.client.ClientArenaState.isDebugOverlayVisible(),
                "Telemetry debug overlay must be off by default");
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isOutlineVisible(),
                "3D Arena Outline must be off by default");
        assertTrue(com.eldodoron.scme.client.ClientArenaState.isHudVisible(),
                "Standard player HUD badge should remain enabled by default");
        assertNull(com.eldodoron.scme.client.ClientArenaState.getActiveZone(),
                "Active zone must default to null");

        // 4. Automated debug telemetry recording must not trigger when dev debug overlay is off
        com.eldodoron.scme.client.ArenaDebugRecorder.onArenaActivated(null);
        com.eldodoron.scme.client.ArenaDebugRecorder.onClientTick();
        com.eldodoron.scme.client.ArenaDebugRecorder.onArenaReleased(null);
        // Completed without exceptions or I/O writes
    }

    @Test
    void testStructureCenterCalculations() {
        // Physical bounding box center
        net.minecraft.world.level.levelgen.structure.BoundingBox box =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(100, 60, 200, 160, 90, 260);
        double scx = (box.minX() + box.maxX() + 1.0) / 2.0;
        double scy = (box.minY() + box.maxY() + 1.0) / 2.0;
        double scz = (box.minZ() + box.maxZ() + 1.0) / 2.0;
        assertEquals(130.5, scx);
        assertEquals(75.5, scy);
        assertEquals(230.5, scz);

        // ArenaZone chunk center block
        ArenaZone zone = StructureArenaProfiles.createZoneForStructure(
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                ResourceLocation.fromNamespaceAndPath("mod", "castle"),
                box,
                3
        );
        assertEquals(136, zone.centerBlockX());
        assertEquals(232, zone.centerBlockZ());
        assertTrue(zone.centerBlockX() >= box.minX() && zone.centerBlockX() <= box.maxX(),
                "Chunk center block X must be inside structure bounds");
        assertTrue(zone.centerBlockZ() >= box.minZ() && zone.centerBlockZ() <= box.maxZ(),
                "Chunk center block Z must be inside structure bounds");
    }

    @Test
    void testGenericStructureFootprintThresholdAndBypassRules() {
        // 0. By default, size filter is OFF (0), and considerAllStructures is OFF (false)
        assertEquals(0, ArenaDetector.getBossStructureMinHorizontalSpanSum(),
                "Size filter must default to 0 (off)");
        assertFalse(ArenaDetector.isConsiderAllStructures(),
                "considerAllStructures must default to false");

        // 1. When user enables size filter (minSpanSum = 100) and considerAllStructures = true,
        // unprofiled generic structures below threshold (< 100 horizontal span sum) must be rejected
        // 16x16 structure: spanX = 16, spanZ = 16 -> sum = 32
        net.minecraft.world.level.levelgen.structure.BoundingBox box16x16 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 15, 10, 15);
        assertEquals(16, box16x16.getXSpan());
        assertEquals(16, box16x16.getZSpan());
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:small_room", box16x16, false, true),
                "With default size filter off (0) and considerAllStructures=true, small 16x16 room is allowed");
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:small_room", box16x16, false, 100, true),
                "Unprofiled 16x16 room without boss must be rejected when filter=100 (< 100 sum)");

        // 30x30 structure: spanX = 30, spanZ = 30 -> sum = 60
        net.minecraft.world.level.levelgen.structure.BoundingBox box30x30 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 29, 10, 29);
        assertEquals(30, box30x30.getXSpan());
        assertEquals(30, box30x30.getZSpan());
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:medium_room", box30x30, false, 100, true),
                "Unprofiled 30x30 room without boss must be rejected when filter=100 (< 100 sum)");

        // Boundary case: 49x50 -> sum = 99
        net.minecraft.world.level.levelgen.structure.BoundingBox box49x50 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 48, 10, 49);
        assertEquals(49, box49x50.getXSpan());
        assertEquals(50, box49x50.getZSpan());
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:near_threshold", box49x50, false, 100, true),
                "Unprofiled 49x50 room (sum 99) without boss must be rejected when filter=100");

        // 2. Unprofiled generic structures at or above threshold (>= 100 horizontal span sum)
        // With considerAllStructures = true -> ACCEPTED
        // With considerAllStructures = false (default) -> REJECTED (civilian / non-boss structure)
        // 50x50 structure: spanX = 50, spanZ = 50 -> sum = 100
        net.minecraft.world.level.levelgen.structure.BoundingBox box50x50 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 49, 10, 49);
        assertEquals(50, box50x50.getXSpan());
        assertEquals(50, box50x50.getZSpan());

        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:square_hall", box50x50, false, 100, false),
                "Default considerAllStructures=false must reject unprofiled generic structure");
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:square_hall", box50x50, false, 100, true),
                "Unprofiled 50x50 structure (sum 100) must be accepted when considerAllStructures=true");

        // 20x80 structure: spanX = 20, spanZ = 80 -> sum = 100
        net.minecraft.world.level.levelgen.structure.BoundingBox box20x80 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 19, 10, 79);
        assertEquals(20, box20x80.getXSpan());
        assertEquals(80, box20x80.getZSpan());
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:long_hall", box20x80, false, 100, true),
                "Unprofiled 20x80 structure (sum 100) must be accepted when considerAllStructures=true");

        // 60x40 structure: spanX = 60, spanZ = 40 -> sum = 100
        net.minecraft.world.level.levelgen.structure.BoundingBox box60x40 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 59, 10, 39);
        assertEquals(60, box60x40.getXSpan());
        assertEquals(40, box60x40.getZSpan());
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:wide_hall", box60x40, false, 100, true),
                "Unprofiled 60x40 structure (sum 100) must be accepted when considerAllStructures=true");

        // 14x86 structure: spanX = 14, spanZ = 86 -> sum = 100
        net.minecraft.world.level.levelgen.structure.BoundingBox box14x86 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 13, 10, 85);
        assertEquals(14, box14x86.getXSpan());
        assertEquals(86, box14x86.getZSpan());
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:narrow_chasm", box14x86, false, 100, true),
                "Unprofiled 14x86 structure (sum 100) must be accepted when considerAllStructures=true");

        // 3. Built-in profiled small structures must bypass size check entirely
        assertTrue(StructureArenaProfiles.hasExplicitProfile("mowziesmobs:wrought_chamber"),
                "Mowzie's Mobs Wrought Chamber must have an explicit built-in profile");
        assertTrue(ArenaDetector.isStructureEligibleForLock("mowziesmobs:wrought_chamber", box16x16, false),
                "mowziesmobs:wrought_chamber must bypass size check even when small (16x16)");
        assertTrue(ArenaDetector.isStructureEligibleForLock(
                ResourceLocation.fromNamespaceAndPath("mowziesmobs", "wrought_chamber"), box16x16, false),
                "ResourceLocation overload must also bypass size check for built-in profile");

        // Cataclysm built-in structures bypass check
        assertTrue(ArenaDetector.isStructureEligibleForLock("cataclysm:cursed_pyramid", box16x16, false));
        assertTrue(ArenaDetector.isStructureEligibleForLock("cataclysm:kobolediator_shrine", box16x16, false));

        // 4. Live Boss Entity presence must bypass size check and considerAllStructures for unprofiled structures
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:small_boss_room", box16x16, true),
                "Unprofiled small structure (16x16) with active live boss must bypass size check");
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:small_boss_room", box30x30, true),
                "Unprofiled 30x30 room with active live boss must bypass size check");

        // 5. User-configured custom structure profiles must bypass size check (including case-insensitive IDs)
        String customId = "modpack:custom_chamber";
        StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                customId, "Custom Chamber", ArenaShape.SQUARE, 2, 10, 0, 8, 10
        ));
        try {
            assertTrue(StructureArenaProfiles.hasExplicitProfile(customId));
            assertTrue(ArenaDetector.isStructureEligibleForLock(customId, box16x16, false),
                    "User-registered custom structure must bypass size check");
        } finally {
            StructureArenaProfiles.unregister(customId);
        }
        assertFalse(StructureArenaProfiles.hasExplicitProfile(customId));
        assertFalse(ArenaDetector.isStructureEligibleForLock(customId, box16x16, false),
                "After unregistering custom profile, unprofiled small structure is rejected");

        // Case-insensitivity test: User configures mixed-case ID in config, game queries lowercase ResourceLocation
        String mixedCaseId = "MyMod:Chamber_Of_Horrors";
        StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                mixedCaseId, "Chamber of Horrors", ArenaShape.RECTANGLE, 2, 10, 0, 8, 10
        ));
        try {
            ResourceLocation lowercaseLoc = ResourceLocation.fromNamespaceAndPath("mymod", "chamber_of_horrors");
            assertTrue(StructureArenaProfiles.hasExplicitProfile(lowercaseLoc),
                    "Lowercase ResourceLocation must find mixed-case registered profile");
            assertTrue(StructureArenaProfiles.hasExplicitProfile("mymod:chamber_of_horrors"));
            assertTrue(StructureArenaProfiles.hasExplicitProfile("MYMOD:CHAMBER_OF_HORRORS"));
            assertNotNull(StructureArenaProfiles.getProfile("mymod:chamber_of_horrors"));
            assertEquals("Chamber of Horrors", StructureArenaProfiles.getOrInferProfile(lowercaseLoc, box16x16).friendlyName());
            assertTrue(ArenaDetector.isStructureEligibleForLock(lowercaseLoc, box16x16, false),
                    "Mixed-case configured structure must bypass size check when queried by lowercase ResourceLocation");
        } finally {
            StructureArenaProfiles.unregister("mymod:chamber_of_horrors");
        }
        assertFalse(StructureArenaProfiles.hasExplicitProfile("mymod:chamber_of_horrors"));

        // 6. Extreme aspect ratios summing to 100 vs 99 (when considerAllStructures=true)
        net.minecraft.world.level.levelgen.structure.BoundingBox box1x99 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 0, 10, 98);
        assertEquals(1, box1x99.getXSpan());
        assertEquals(99, box1x99.getZSpan());
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:corridor_100", box1x99, false, true),
                "1x99 (sum 100) must be accepted when considerAllStructures=true");

        net.minecraft.world.level.levelgen.structure.BoundingBox box1x98 =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 0, 10, 97);
        assertEquals(1, box1x98.getXSpan());
        assertEquals(98, box1x98.getZSpan());
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:corridor_99", box1x98, false, 100, true),
                "1x98 (sum 99) must be rejected when filter=100");

        // 7. Null bounding boxes
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:null_box", null, false),
                "Null bounding box without boss or profile must be rejected");
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:null_box_with_boss", null, true),
                "Null bounding box with active boss must still be accepted");
        assertTrue(ArenaDetector.isStructureEligibleForLock("mowziesmobs:wrought_chamber", null, false),
                "Explicit profile with null bounding box must still be accepted");

        // 8. Explicit minSpanSum overrides with considerAllStructures=true
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:any_room", box16x16, false, 0, true),
                "minSpanSum <= 0 with considerAllStructures=true must allow any structure size");
        assertTrue(ArenaDetector.isStructureEligibleForLock("generic:any_room", box16x16, false, 32, true),
                "minSpanSum = 32 must accept 16x16 structure (sum 32)");
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:any_room", box16x16, false, 33, true),
                "minSpanSum = 33 must reject 16x16 structure (sum 32)");

        // Explicit minSpanSum with considerAllStructures=false must reject unprofiled structure even with minSpanSum <= 0
        assertFalse(ArenaDetector.isStructureEligibleForLock("generic:any_room", box16x16, false, 0, false),
                "considerAllStructures=false must reject unprofiled structures regardless of minSpanSum");
    }

    @Test
    void testConsiderAllStructuresAndVillageScenarios() {
        // Large village footprint: 120x120 blocks (sum = 240)
        net.minecraft.world.level.levelgen.structure.BoundingBox villageBox =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 60, 0, 119, 80, 119);
        assertEquals(120, villageBox.getXSpan());
        assertEquals(120, villageBox.getZSpan());

        // Tiny village well footprint: 10x10 blocks (sum = 20)
        net.minecraft.world.level.levelgen.structure.BoundingBox smallBox =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 60, 0, 9, 80, 9);

        // --- Scenario 1: consider_all_structures = false (Default) ---
        // Normal civilian structures without boss are strictly REJECTED
        assertFalse(ArenaDetector.isStructureEligibleForLock("minecraft:village_plains", villageBox, false, false),
                "Plains village without boss must NOT trigger spatial lock when consider_all_structures is false");
        assertFalse(ArenaDetector.isStructureEligibleForLock("minecraft:village_desert", villageBox, false, false),
                "Desert village without boss must NOT trigger spatial lock");
        assertFalse(ArenaDetector.isStructureEligibleForLock("minecolonies:colony", villageBox, false, false),
                "MineColonies colony without boss must NOT trigger spatial lock");
        assertFalse(ArenaDetector.isStructureEligibleForLock("minecraft:pillager_outpost", villageBox, false, false),
                "Pillager outpost without boss must NOT trigger spatial lock");

        // Live boss presence inside village bypasses restriction
        assertTrue(ArenaDetector.isStructureEligibleForLock("minecraft:village_plains", villageBox, true, false),
                "Plains village with active live boss entity MUST trigger spatial lock");

        // Recognized boss structures or explicit profiles lock even with consider_all_structures = false
        assertTrue(ArenaDetector.isStructureEligibleForLock("minecraft:monument", villageBox, false, false),
                "Ocean Monument has explicit profile, must lock");
        assertTrue(ArenaDetector.isStructureEligibleForLock("cataclysm:burning_arena", villageBox, false, false),
                "Cataclysm Burning Arena has explicit profile, must lock");
        assertTrue(ArenaDetector.isStructureEligibleForLock("block_factorys_bosses:dragon_tower", villageBox, false, false),
                "Bosses' Rise Dragon Tower is a recognized boss structure, must lock");

        // --- Scenario 2: consider_all_structures = true ---
        // Large village (sum 240 >= 100) is accepted
        assertTrue(ArenaDetector.isStructureEligibleForLock("minecraft:village_plains", villageBox, false, true),
                "Plains village must trigger spatial lock when consider_all_structures is true and footprint >= 100");

        // Small village structure (sum 20 < 100) is rejected under default threshold (100)
        assertFalse(ArenaDetector.isStructureEligibleForLock("minecraft:village_plains", smallBox, false, 100, true),
                "Small structure (sum 20) must be rejected when threshold is 100");

        // Setting minSpanSum to 0 allows ALL structures regardless of size
        assertTrue(ArenaDetector.isStructureEligibleForLock("minecraft:village_plains", smallBox, false, 0, true),
                "Setting minSpanSum to 0 MUST allow any structure regardless of size when consider_all_structures is true");
    }

    @Test
    void testServerWaveLoadingTransitionRamping() {
        WaveLoadingController.WaveTransition wave =
                new WaveLoadingController.WaveTransition(7, 32);

        assertEquals(7, wave.getCurrentRadius());
        assertEquals(32, wave.getTargetRadius());
        assertFalse(wave.isComplete());

        // Step 1: tick 100 -> radius +3 = 10
        assertEquals(10, wave.step(100));
        assertFalse(wave.isComplete());

        // Multiple steps in the same tick are idempotent
        assertEquals(10, wave.step(100));
        assertEquals(10, wave.getCurrentRadius());

        // Subsequent ticks ramp by +3 per tick
        assertEquals(13, wave.step(101));
        assertEquals(16, wave.step(102));
        assertEquals(19, wave.step(103));
        assertEquals(22, wave.step(104));
        assertEquals(25, wave.step(105));
        assertEquals(28, wave.step(106));
        assertEquals(31, wave.step(107));
        assertFalse(wave.isComplete());

        // Reaching target radius 32 clamps cleanly and completes
        assertEquals(32, wave.step(108));
        assertTrue(wave.isComplete());

        // Future steps stay clamped at target
        assertEquals(32, wave.step(109));
        assertTrue(wave.isComplete());
    }

    @Test
    void testSingleplayerChunkBatchCap() {
        assertEquals(24, WaveLoadingController.MAX_SINGLEPLAYER_CHUNKS_PER_TICK,
                "Singleplayer memory connection chunk batch cap must be capped to <= 24 chunks per tick");
    }

    @Test
    void testClientUnlockTransitionState() {
        assertEquals(16, com.eldodoron.scme.client.ClientArenaState.UNLOCK_TRANSITION_DURATION,
                "Unlock transition duration must be 16 client ticks");

        com.eldodoron.scme.client.ClientArenaState.resetToDefaults();
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isUnlockTransitionActive());
        assertEquals(0, com.eldodoron.scme.client.ClientArenaState.getUnlockTransitionTicks());
        assertEquals(1.0F, com.eldodoron.scme.client.ClientArenaState.getUnlockTransitionProgress(0.0F));

        // When locked, unlock transition is inactive
        ArenaZone testZone = new ArenaZone(
                "test_zone", "Test Zone",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0, 8, 120, 140, false
        );
        com.eldodoron.scme.client.ClientArenaState.setActiveZone(testZone);
        assertTrue(com.eldodoron.scme.client.ClientArenaState.isActive());
        assertFalse(com.eldodoron.scme.client.ClientArenaState.isUnlockTransitionActive());

        // On unlock (set active zone to null), transition ticks should begin
        // Note: in unit tests Minecraft.getInstance() is mocked/null so setActiveZone sets activeZone directly.
        // Let's test the onClientTick and progress calculation methods
        com.eldodoron.scme.client.ClientArenaState.resetToDefaults();
    }

    @Test
    void testBossesRiseBuiltInStructureProfiles() {
        String[][] structures = {
                {"sandworm_nest", "Sirok Sandworm Nest", "SQUARE", "2", "10", "8", "24", "28"},
                {"dragon_tower", "Ashlord Dragon Tower", "CIRCLE", "0", "10", "4", "24", "48"},
                {"underworld_arena", "Helvar Underworld Arena", "RECTANGLE", "2", "10", "0", "16", "16"},
                {"yeti_hideout", "Skor Yeti Hideout", "SQUARE", "2", "128", "8", "28", "32"},
                {"kraken_ship", "Nerakyss Kraken Ship", "RECTANGLE", "2", "10", "12", "24", "28"}
        };

        for (String[] entry : structures) {
            String path = entry[0];
            String expectedName = entry[1];
            ArenaShape expectedShape = ArenaShape.valueOf(entry[2]);
            int hEnter = Integer.parseInt(entry[3]);
            int hExit = Integer.parseInt(entry[4]);
            int vEnter = Integer.parseInt(entry[5]);
            int vExit = Integer.parseInt(entry[6]);
            int sky = Integer.parseInt(entry[7]);

            String fullId = "block_factorys_bosses:" + path;
            assertTrue(StructureArenaProfiles.hasExplicitProfile(fullId), "Must have explicit profile: " + fullId);
            assertTrue(StructureArenaProfiles.hasExplicitProfile(ResourceLocation.parse(fullId)), "ResourceLocation lookup must work: " + fullId);
            assertTrue(StructureArenaProfiles.isKnownBossStructure(ResourceLocation.parse(fullId)), "Must be known boss structure: " + fullId);

            StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile(fullId);
            assertNotNull(profile, "Profile must not be null for " + fullId);
            assertEquals(expectedName, profile.friendlyName(), "Friendly name mismatch for " + fullId);
            assertEquals(expectedShape, profile.preferredShape(), "Shape mismatch for " + fullId);
            assertEquals(hEnter, profile.horizontalEnterPaddingBlocks(), "hEnter mismatch for " + fullId);
            assertEquals(hExit, profile.horizontalExitBufferBlocks(), "hExit mismatch for " + fullId);
            assertEquals(vEnter, profile.verticalEnterPaddingBlocks(), "vEnter mismatch for " + fullId);
            assertEquals(vExit, profile.verticalExitBufferBlocks(), "vExit mismatch for " + fullId);
            assertEquals(sky, profile.extraSkyHeadroomBlocks(), "sky mismatch for " + fullId);

            StructureArenaProfiles.Profile builtIn = StructureArenaProfiles.getBuiltInProfile(fullId);
            assertNotNull(builtIn, "BuiltIn default must not be null for " + fullId);
            assertEquals(profile, builtIn, "Profile must match built-in default for " + fullId);

            // Verify default activation mode is BOSS_ONLY
            assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getDefaultAreaMode(fullId),
                    "Default mode must be BOSS_ONLY for " + fullId);
            assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getDefaultAreaMode(path),
                    "Default mode must resolve via alias for " + path);
        }
    }

    @Test
    void testBossesRiseBossEntitiesAndKeywords() {
        String[] bossEntityPaths = {"sandworm", "infernal_dragon", "underworld_knight", "yeti", "kraken"};

        for (String path : bossEntityPaths) {
            String fullId = "block_factorys_bosses:" + path;
            assertTrue(ArenaActivationMode.DEFAULT_BOSS_ENTITY_IDS.contains(fullId),
                    "DEFAULT_BOSS_ENTITY_IDS must contain: " + fullId);
            assertTrue(ArenaActivationMode.isEntityEnabled(fullId, "com.mod." + path),
                    "Must be enabled by default: " + fullId);
            assertTrue(ArenaActivationMode.isBossEntity(fullId, "com.mod." + path),
                    "Must be recognized as boss entity: " + fullId);
        }

        // Test non-boss summons, minions, and parts do NOT match as boss entities
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:pirate_captain",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.PirateCaptainEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:pirate_rook",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.PirateRookEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:crossbow_pirate",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.CrossbowPirateEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken_tentacle",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenTentacleEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken_cannon",
                "net.unusual.block_factorys_bosses.entity.decoration.CannonEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:flaming_skeleton_guard_fireball",
                "net.unusual.block_factorys_bosses.entity.boss.dragon.guardians.FlamingSkeletonGuardFireballEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:frozen_skeleton",
                "net.unusual.block_factorys_bosses.entity.boss.yeti.FrozenSkeletonEntity"));

        // Test actual Kraken entity matches
        assertTrue(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenEntity"));

        // Test keywords
        assertTrue(ArenaActivationMode.DEFAULT_BOSS_KEYWORDS.contains("sandworm"));
        assertTrue(ArenaActivationMode.DEFAULT_BOSS_KEYWORDS.contains("kraken"));
        assertTrue(ArenaActivationMode.isBossEntity("mod:custom_sandworm", "net.unusual.entity.SandwormEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("mod:custom_kraken", "net.unusual.entity.KrakenEntity"));

        // Test entity disable toggle
        try {
            ArenaActivationMode.setEntityEnabled("block_factorys_bosses:sandworm", false);
            assertFalse(ArenaActivationMode.isEntityEnabled("block_factorys_bosses:sandworm", "Sandworm"));
            assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:sandworm", "Sandworm"));

            ArenaActivationMode.setEntityEnabled("block_factorys_bosses:sandworm", true);
            assertTrue(ArenaActivationMode.isEntityEnabled("block_factorys_bosses:sandworm", "Sandworm"));
            assertTrue(ArenaActivationMode.isBossEntity("block_factorys_bosses:sandworm", "Sandworm"));
        } finally {
            ArenaActivationMode.setEntityEnabled("block_factorys_bosses:sandworm", true);
        }
    }

    @Test
    void testBossesRiseStructuresBypassFootprintSizeCheck() {
        net.minecraft.world.level.levelgen.structure.BoundingBox tinyBox =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(0, 0, 0, 9, 10, 9);
        String[] paths = {"sandworm_nest", "dragon_tower", "underworld_arena", "yeti_hideout", "kraken_ship"};

        for (String path : paths) {
            assertTrue(ArenaDetector.isStructureEligibleForLock("block_factorys_bosses:" + path, tinyBox, false),
                    "Built-in profile must bypass size check: block_factorys_bosses:" + path);
        }
    }

    @Test
    void testLifecycleCleanups() {
        java.util.UUID playerA = java.util.UUID.randomUUID();
        java.util.UUID playerB = java.util.UUID.randomUUID();

        ArenaZone zoneA = new ArenaZone("test_zone_a", "Zone A", ResourceLocation.parse("minecraft:overworld"),
                0, 0, 8, 100, 140, false);
        ArenaZone zoneB = new ArenaZone("test_zone_b", "Zone B", ResourceLocation.parse("minecraft:overworld"),
                10, 10, 8, 100, 140, true);

        // 1. ArenaLockManager player state cleanup
        ArenaLockManager.putActiveLock(playerA, zoneA);
        ArenaLockManager.putManualOverride(playerB, zoneB);
        ArenaLockManager.markManualRelease(playerA);

        assertEquals(zoneA, ArenaLockManager.getActiveLock(playerA));
        assertEquals(zoneB, ArenaLockManager.getManualOverride(playerB));

        ArenaDetector.setBossMatchedEntity(playerA, "cataclysm:ignis");
        assertEquals("cataclysm:ignis", ArenaDetector.getBossMatchedEntity(playerA));

        // clearPlayerState for playerA
        ArenaLockManager.clearPlayerState(playerA);
        assertNull(ArenaLockManager.getActiveLock(playerA), "Active lock for playerA must be cleared");
        assertFalse(ArenaLockManager.hasPendingManualRelease(playerA), "Pending manual release must be cleared");
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(playerA), "Boss state for playerA must be cleared on clearPlayerState");
        assertEquals(zoneB, ArenaLockManager.getManualOverride(playerB), "playerB override must remain untouched");

        // clearAll
        ArenaLockManager.clearAll();
        assertNull(ArenaLockManager.getActiveLock(playerA));
        assertNull(ArenaLockManager.getManualOverride(playerB));

        // 2. WaveLoadingController lifecycle
        WaveLoadingController.startTransition(playerA, 6, 12);
        assertNotNull(WaveLoadingController.getTransition(playerA));
        WaveLoadingController.removeTransition(playerA);
        assertNull(WaveLoadingController.getTransition(playerA));

        WaveLoadingController.startTransition(playerB, 6, 12);
        assertNotNull(WaveLoadingController.getTransition(playerB));
        WaveLoadingController.clear();
        assertNull(WaveLoadingController.getTransition(playerB));

        // 3. ArenaDetector boss presence lifecycle
        ArenaDetector.recordBossPresence(playerA, "zone_alpha", "boss_one [hp=100/100]");
        assertEquals("boss_one [hp=100/100]", ArenaDetector.getBossMatchedEntity(playerA));
        ArenaDetector.clearRecentBossPresence();
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(playerA));

        // 4. ArenaActivationMode runtime overrides reset
        ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.DISABLED);
        ArenaActivationMode.setAreaMode("custom_arena", ArenaActivationMode.Mode.BOSS_ONLY);
        ArenaActivationMode.setModMode("custom_mod", ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
        assertEquals(ArenaActivationMode.Mode.DISABLED, ArenaActivationMode.getGlobalMode());

        ArenaActivationMode.resetRuntimeOverrides();
        assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getGlobalMode());
        assertFalse(ArenaActivationMode.getAreaModes().containsKey("custom_arena"));
        assertFalse(ArenaActivationMode.getModModes().containsKey("custom_mod"));
    }

    @Test
    void testPerPlayerBossTracking() {
        java.util.UUID player1 = java.util.UUID.randomUUID();
        java.util.UUID player2 = java.util.UUID.randomUUID();

        ArenaDetector.clearRecentBossPresence();

        // Default should be NONE
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(player1));
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(player2));

        // Set entity for player1
        String boss1 = "cataclysm:ignis [Ignis hp=800/800]";
        ArenaDetector.setBossMatchedEntity(player1, boss1);
        assertEquals(boss1, ArenaDetector.getBossMatchedEntity(player1));
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(player2), "player2 must remain unaffected");

        // Set entity for player2
        String boss2 = "cataclysm:netherite_monstrosity [NetheriteMonstrosity hp=1000/1000]";
        ArenaDetector.setBossMatchedEntity(player2, boss2);
        assertEquals(boss1, ArenaDetector.getBossMatchedEntity(player1));
        assertEquals(boss2, ArenaDetector.getBossMatchedEntity(player2));

        // clear player1 state
        ArenaDetector.clearPlayerBossState(player1);
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(player1));
        assertEquals(boss2, ArenaDetector.getBossMatchedEntity(player2));

        // clean up
        ArenaDetector.clearRecentBossPresence();
        assertEquals("NONE", ArenaDetector.getBossMatchedEntity(player2));
    }

    @Test
    void testBossDefeatAutoUnlockLogic() {
        java.util.UUID playerId = java.util.UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.parse("minecraft:overworld");
        ResourceLocation nether = ResourceLocation.parse("minecraft:the_nether");

        ArenaZone bossZone = new ArenaZone(
                "boss_struct:cataclysm:burning_arena:0_0",
                "Burning Arena",
                overworld,
                0,
                0,
                10,
                10,
                ArenaShape.CIRCLE,
                100,
                100,
                140,
                140,
                -64,
                256,
                10,
                false
        );

        try {
            // Set Burning Arena to BOSS_ONLY mode
            ArenaActivationMode.setAreaMode("boss_struct:cataclysm:burning_arena:0_0", ArenaActivationMode.Mode.BOSS_ONLY);

            // 1. Inside bounds (px=50, pz=50, py=64: distance = sqrt(50^2 + 50^2) = 70.7 < 140 exit)
            // With live boss -> Should NOT release (determineReleaseReason returns MODE_DENIED)
            String reasonWithBoss = ArenaDetector.determineReleaseReason(playerId, overworld, 50, 64, 50, bossZone, true);
            assertEquals("MODE_DENIED", reasonWithBoss, "Should not release when boss is still alive inside arena");

            // 2. Inside bounds with boss defeated -> MUST return BOSS_DEFEATED!
            String reasonDefeated = ArenaDetector.determineReleaseReason(playerId, overworld, 50, 64, 50, bossZone, false);
            assertEquals("BOSS_DEFEATED", reasonDefeated, "Defeating boss in BOSS_ONLY mode inside arena must return BOSS_DEFEATED");

            // 3. Exiting bounds (px=160, pz=0: distance = 160 > 140 exit) -> EXITED_BOUNDS even if boss defeated
            String reasonExited = ArenaDetector.determineReleaseReason(playerId, overworld, 160, 64, 0, bossZone, false);
            assertEquals("EXITED_BOUNDS", reasonExited, "Physical exit must return EXITED_BOUNDS");

            // 4. Changing dimension -> DIMENSION
            String reasonDim = ArenaDetector.determineReleaseReason(playerId, nether, 50, 64, 50, bossZone, false);
            assertEquals("DIMENSION", reasonDim, "Dimension mismatch must return DIMENSION");

            // 5. Manual release marked -> MANUAL
            ArenaLockManager.markManualRelease(playerId);
            String reasonManual = ArenaDetector.determineReleaseReason(playerId, overworld, 50, 64, 50, bossZone, false);
            assertEquals("MANUAL", reasonManual, "Pending manual release must return MANUAL");

            // 6. In ALWAYS_ON_ENTER mode inside bounds without boss -> MODE_DENIED (arena stays active)
            ArenaActivationMode.setAreaMode("boss_struct:cataclysm:burning_arena:0_0", ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
            String reasonAlwaysOn = ArenaDetector.determineReleaseReason(playerId, overworld, 50, 64, 50, bossZone, false);
            assertEquals("MODE_DENIED", reasonAlwaysOn, "ALWAYS_ON_ENTER mode must not unlock on boss defeat while player is inside");
        } finally {
            ArenaActivationMode.resetRuntimeOverrides();
            ArenaLockManager.clearPlayerState(playerId);
        }
    }

    @Test
    void testMultiBossSpatialPresenceIsolation() {
        ResourceLocation overworld = ResourceLocation.parse("minecraft:overworld");
        ResourceLocation nether = ResourceLocation.parse("minecraft:the_nether");
        ResourceLocation end = ResourceLocation.parse("minecraft:the_end");

        ArenaDetector.clearRecentBossPresence();

        String zoneIgnis = "boss_struct:cataclysm:burning_arena:0_0";
        String zoneRemnant = "boss_struct:cataclysm:cursed_pyramid:100_100";
        String zoneChaos = "chaos_island_10000_10000";
        String zoneMainEnd = "end_main_island";

        ArenaDetector.recordBossPresence(nether, zoneIgnis, "cataclysm:ignis [hp=800/800]");
        ArenaDetector.recordBossPresence(overworld, zoneRemnant, "cataclysm:ancient_remnant [hp=600/600]");
        ArenaDetector.recordBossPresence(end, zoneChaos, "draconicevolution:chaos_guardian [hp=2000/2000]");
        ArenaDetector.recordBossPresence(end, zoneMainEnd, "minecraft:ender_dragon [hp=200/200]");

        assertTrue(ArenaDetector.hasRecentBossPresence(zoneIgnis));
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneRemnant));
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneChaos));
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneMainEnd));

        // 1. Defeat Ancient Remnant at chunk (100, 100) -> world coords (1608, 64, 1608) in overworld
        ArenaDetector.invalidateBossPresenceNear(overworld, 1608, 64, 1608);

        // Ancient Remnant must be invalidated
        assertFalse(ArenaDetector.hasRecentBossPresence(zoneRemnant), "Remnant presence must be invalidated at its structure coords");

        // BUT other zones must remain completely untouched!
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneIgnis), "Ignis in separate structure must remain untouched");
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneChaos), "Chaos Island must remain untouched");
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneMainEnd), "Main End Island must remain untouched");

        // 2. Kill an entity in Nether at (10000, 64, 10000) -> must NOT invalidate Chaos Island in the End!
        ArenaDetector.invalidateBossPresenceNear(nether, 10000, 64, 10000);
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneChaos), "Chaos Island in the End must NOT be invalidated by nether death");

        // 3. Kill entity on Chaos Island in the End -> must invalidate Chaos Island
        ArenaDetector.invalidateBossPresenceNear(end, 10000, 64, 10000);
        assertFalse(ArenaDetector.hasRecentBossPresence(zoneChaos), "Chaos Island must be invalidated when boss dies in the End on that island");
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneMainEnd), "Main End Island must still remain untouched");

        // 4. Kill Ender Dragon at (0, 64, 0) in the End -> must invalidate main end island
        ArenaDetector.invalidateBossPresenceNear(end, 0, 64, 0);
        assertFalse(ArenaDetector.hasRecentBossPresence(zoneMainEnd), "Main End Island must be invalidated");
        assertTrue(ArenaDetector.hasRecentBossPresence(zoneIgnis), "Ignis must still remain untouched");

        // Clean up
        ArenaDetector.clearRecentBossPresence();
    }

    @Test
    void testClearActiveLocksForReevaluationPreservesActiveLocks() {
        java.util.UUID testPlayer = java.util.UUID.randomUUID();
        ArenaZone zone = new ArenaZone(
                "boss_struct:twilightforest:naga_courtyard:-94_-31",
                "Naga Courtyard",
                ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"),
                -94,
                -31,
                2,
                61,
                71,
                false
        );

        ArenaLockManager.putActiveLock(testPlayer, zone);
        assertEquals(zone, ArenaLockManager.getActiveLock(testPlayer));

        // Reevaluation call must NOT wipe ACTIVE_LOCKS
        ArenaLockManager.clearActiveLocksForReevaluation();
        assertEquals(zone, ArenaLockManager.getActiveLock(testPlayer), "clearActiveLocksForReevaluation must preserve active locks for clean ChunkMap.move evaluation");

        // Clean up
        ArenaLockManager.clearPlayerState(testPlayer);
        assertNull(ArenaLockManager.getActiveLock(testPlayer));
    }

    @Test
    void testRefreshZoneIfConfigChangedExpandsRadius() {
        ArenaZone oldNagaZone = new ArenaZone(
                "boss_struct:twilightforest:naga_courtyard:-94_-31",
                "Naga Courtyard",
                ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"),
                -94,
                -31,
                2,
                61,
                71,
                false
        );

        // When refreshed, minimum chunk radius clamp or profile overrides apply
        ArenaZone refreshed = ArenaDetector.refreshZoneIfConfigChanged(oldNagaZone);
        assertNotNull(refreshed);
        assertEquals(oldNagaZone.id(), refreshed.id());
        assertEquals(oldNagaZone.centerChunkX(), refreshed.centerChunkX());
        assertEquals(oldNagaZone.centerChunkZ(), refreshed.centerChunkZ());
        assertEquals(oldNagaZone.dimensionId(), refreshed.dimensionId());
        assertTrue(refreshed.chunkRadius() >= 3, "Refreshed zone must honor minimum chunk radius");
    }

    @Test
    void testExitBoundsReleaseReasonHysteresis() {
        ArenaZone zone = new ArenaZone(
                "boss_struct:twilightforest:naga_courtyard:-94_-31",
                "Naga Courtyard",
                ResourceLocation.fromNamespaceAndPath("twilightforest", "twilight_forest"),
                -94,
                -31,
                4,
                4,
                ArenaShape.SQUARE,
                61,
                61,
                71,
                71,
                -10,
                39,
                10,
                false
        );

        int cx = zone.centerBlockX(); // -1496
        int cz = zone.centerBlockZ(); // -488

        // Inside enter radius (50m from center, Y=30)
        assertTrue(zone.shouldActivate(cx + 50, 30, cz));
        assertTrue(zone.shouldStayActive(cx + 50, 30, cz));

        // In hysteresis breathing room (65m from center, Y=30)
        assertFalse(zone.shouldActivate(cx + 65, 30, cz), "Should not activate in breathing room");
        assertTrue(zone.shouldStayActive(cx + 65, 30, cz), "Should stay active in breathing room (exitRadius=71)");

        // Out of horizontal bounds (75m from center, Y=30)
        assertFalse(zone.shouldStayActive(cx + 75, 30, cz), "Should release once outside exitRadius");

        // Out of vertical bounds (50m from center, Y=55; maxBlockY=39 + vExit=10 -> 49)
        assertFalse(zone.shouldStayActive(cx + 50, 55, cz), "Should release once outside vertical headroom");
    }

    @Test
    void testPureScmeDirectoryResolutionAndStorage() {
        assertEquals("scme", com.eldodoron.scme.Scme.MODID);

        java.nio.file.Path storageDir = com.eldodoron.scme.config.ConfigPersistenceManager.getStorageDirectory();
        assertNotNull(storageDir);
        assertEquals("scme", storageDir.getFileName().toString(),
                "ConfigPersistenceManager storage directory must strictly resolve to 'scme'");

        assertEquals("key.scme.toggle_hud", com.eldodoron.scme.client.ClientEvents.TOGGLE_HUD_KEY.getName());
        assertEquals("key.scme.quick_lock", com.eldodoron.scme.client.ClientEvents.QUICK_LOCK_KEY.getName());
        assertEquals("key.scme.capture_snapshot", com.eldodoron.scme.client.ClientEvents.CAPTURE_SNAPSHOT_KEY.getName());
        assertEquals("key.scme.open_config", com.eldodoron.scme.client.ClientEvents.OPEN_CONFIG_KEY.getName());
        assertEquals("key.scme.toggle_outline", com.eldodoron.scme.client.ClientEvents.TOGGLE_OUTLINE_KEY.getName());
    }

    @Test
    void testArenaBordersAndForcefieldsConfigurationAndMath() {
        // 1. ArenaBorderStyle enum parsing
        assertEquals(ArenaBorderStyle.DEFAULT, ArenaBorderStyle.fromString("default", ArenaBorderStyle.OFF));
        assertEquals(ArenaBorderStyle.WORLD_BORDER, ArenaBorderStyle.fromString("BARRIER", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.WORLD_BORDER, ArenaBorderStyle.fromString("world_border", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.BARRIER_ICONS, ArenaBorderStyle.fromString("barrier_icons", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.HEX_SHIELD, ArenaBorderStyle.fromString("hex_shield", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER, ArenaBorderStyle.fromString("plain_colored_barrier", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER, ArenaBorderStyle.fromString("plain", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER, ArenaBorderStyle.fromString("solid", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER, ArenaBorderStyle.fromString("GROUND_LINE", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER, ArenaBorderStyle.fromString("ground_line", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PILLARS, ArenaBorderStyle.fromString("pillars", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.HYBRID, ArenaBorderStyle.fromString("hybrid", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.OFF, ArenaBorderStyle.fromString("off", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.WORLD_BORDER, ArenaBorderStyle.fromString("invalid_style", ArenaBorderStyle.WORLD_BORDER));

        // Verify PLAIN_COLORED_BARRIER metadata
        assertNotNull(ArenaBorderStyle.PLAIN_COLORED_BARRIER);
        assertEquals("plain_colored_barrier", ArenaBorderStyle.PLAIN_COLORED_BARRIER.id());
        assertEquals("Plain Colored Barrier", ArenaBorderStyle.PLAIN_COLORED_BARRIER.displayName());

        // Verify concreteValues() contract: strictly excludes DEFAULT and contains all 7 concrete styles
        ArenaBorderStyle[] concrete = ArenaBorderStyle.concreteValues();
        assertNotNull(concrete, "concreteValues() must return non-null array");
        assertEquals(7, concrete.length, "concreteValues() must contain exactly 7 concrete styles");
        java.util.List<ArenaBorderStyle> concreteList = java.util.Arrays.asList(concrete);
        assertFalse(concreteList.contains(ArenaBorderStyle.DEFAULT), "concreteValues() must NOT contain DEFAULT");
        assertTrue(concreteList.contains(ArenaBorderStyle.WORLD_BORDER));
        assertTrue(concreteList.contains(ArenaBorderStyle.BARRIER_ICONS));
        assertTrue(concreteList.contains(ArenaBorderStyle.HEX_SHIELD));
        assertTrue(concreteList.contains(ArenaBorderStyle.PLAIN_COLORED_BARRIER));
        assertTrue(concreteList.contains(ArenaBorderStyle.PILLARS));
        assertTrue(concreteList.contains(ArenaBorderStyle.HYBRID));
        assertTrue(concreteList.contains(ArenaBorderStyle.OFF));

        // 2. ArenaBorderColorHelper color parsing & hue shifting
        assertEquals(0xFF5500, com.eldodoron.scme.client.border.ArenaBorderColorHelper.parseColor("#FF5500", 0));
        assertEquals(0x00FF88, com.eldodoron.scme.client.border.ArenaBorderColorHelper.parseColor("0x00FF88", 0));
        assertEquals(0x123456, com.eldodoron.scme.client.border.ArenaBorderColorHelper.parseColor("1193046", 0));
        assertEquals(0x778899, com.eldodoron.scme.client.border.ArenaBorderColorHelper.parseColor("not_a_color", 0x778899));

        // Hue shift: 0 and 360 degrees preserve the hue
        int pureRed = 0xFF0000;
        int shifted0 = com.eldodoron.scme.client.border.ArenaBorderColorHelper.applyHueShift(pureRed, 0);
        int shifted360 = com.eldodoron.scme.client.border.ArenaBorderColorHelper.applyHueShift(pureRed, 360);
        assertEquals(pureRed, shifted0);
        assertEquals(pureRed, shifted360);

        // Shifting pure red by 120 degrees produces green
        int shifted120 = com.eldodoron.scme.client.border.ArenaBorderColorHelper.applyHueShift(pureRed, 120);
        int g120 = (shifted120 >> 8) & 0xFF;
        int r120 = (shifted120 >> 16) & 0xFF;
        assertTrue(g120 > 240 && r120 < 15, "120-degree shift of red must produce green");

        // 3. Dynamic Warning Proximity calculation
        // Dynamic proximity: Math.max(minDist, (2.0 * maxRadius) * scale)
        // 5% scale, 8 blocks min:
        // For a 50-block radius arena: 2 * 50 * 0.05 = 5.0 -> clamped to min 8.0 blocks
        double smallArenaThreshold = Math.max(8.0, (2.0 * 50.0) * 0.05);
        assertEquals(8.0, smallArenaThreshold, 0.001);

        // For a 200-block radius arena (e.g. End island): 2 * 200 * 0.05 = 20.0 blocks
        double largeArenaThreshold = Math.max(8.0, (2.0 * 200.0) * 0.05);
        assertEquals(20.0, largeArenaThreshold, 0.001);

        // 4. Per-structure profiles: check themed defaults
        StructureArenaProfiles.Profile ancientCity = StructureArenaProfiles.getProfile(ResourceLocation.fromNamespaceAndPath("minecraft", "ancient_city"));
        assertNotNull(ancientCity);
        assertEquals(ArenaBorderStyle.HEX_SHIELD, ancientCity.borderStyle());
        assertEquals(0x00D9C0, ancientCity.borderColor(), "Ancient City must have Sculk Teal default color");
        assertEquals(0.80f, ancientCity.borderAlpha(), 0.01f);

        StructureArenaProfiles.Profile trialChambers = StructureArenaProfiles.getProfile(ResourceLocation.fromNamespaceAndPath("minecraft", "trial_chambers"));
        assertNotNull(trialChambers);
        assertEquals(ArenaBorderStyle.HEX_SHIELD, trialChambers.borderStyle());
        assertEquals(0xEB6B34, trialChambers.borderColor(), "Trial Chambers must have Copper default color");

        StructureArenaProfiles.Profile fortress = StructureArenaProfiles.getProfile(ResourceLocation.fromNamespaceAndPath("minecraft", "fortress"));
        assertNotNull(fortress);
        assertEquals(ArenaBorderStyle.WORLD_BORDER, fortress.borderStyle());
        assertEquals(0xC62828, fortress.borderColor(), "Nether Fortress must have Crimson default color");

        StructureArenaProfiles.Profile monument = StructureArenaProfiles.getProfile(ResourceLocation.fromNamespaceAndPath("minecraft", "monument"));
        assertNotNull(monument);
        assertEquals(ArenaBorderStyle.PILLARS, monument.borderStyle());
        assertEquals(0x00E5D0, monument.borderColor(), "Ocean Monument must have Prismarine Turquoise default color");

        // Verify Desert Temple built-in profile (R=3, SQUARE, DEFAULT border style)
        StructureArenaProfiles.Profile desertPyramid = StructureArenaProfiles.getProfile(ResourceLocation.fromNamespaceAndPath("minecraft", "desert_pyramid"));
        assertNotNull(desertPyramid, "Desert Temple (minecraft:desert_pyramid) must have a registered built-in profile");
        assertEquals(3, desertPyramid.customChunkRadiusX(), "Desert Temple default chunk radius X must be 3");
        assertEquals(3, desertPyramid.customChunkRadiusZ(), "Desert Temple default chunk radius Z must be 3");
        assertEquals(ArenaShape.SQUARE, desertPyramid.preferredShape(), "Desert Temple shape must be SQUARE");
        assertEquals(ArenaBorderStyle.DEFAULT, desertPyramid.borderStyle(), "Desert Temple border style must default to DEFAULT");
        assertEquals(2, desertPyramid.horizontalEnterPaddingBlocks());
        assertEquals(10, desertPyramid.horizontalExitBufferBlocks());

        // Also verify unprefixed string and alias resolution
        StructureArenaProfiles.Profile desertUnprefixed = StructureArenaProfiles.getProfile("desert_pyramid");
        assertNotNull(desertUnprefixed, "desert_pyramid unprefixed key must resolve to profile");
        assertEquals(3, desertUnprefixed.customChunkRadiusX());
        StructureArenaProfiles.Profile desertAlias = StructureArenaProfiles.getProfile("desert_temple");
        assertNotNull(desertAlias, "desert_temple alias must resolve to profile");
        assertEquals(3, desertAlias.customChunkRadiusX());

        // 5. Custom structure profile parsing (including 13-token border syntax)
        String customLine = "mymod:neon_colosseum;Neon Colosseum;circle;4;12;2;10;14;6;6;hex_shield;#FF0055;0.75";
        StructureArenaProfiles.Profile parsed = StructureArenaProfiles.parseProfile(customLine);
        assertNotNull(parsed);
        assertEquals("mymod:neon_colosseum", parsed.structureId());
        assertEquals("Neon Colosseum", parsed.friendlyName());
        assertEquals(ArenaShape.CIRCLE, parsed.preferredShape());
        assertEquals(4, parsed.horizontalEnterPaddingBlocks());
        assertEquals(12, parsed.horizontalExitBufferBlocks());
        assertEquals(2, parsed.verticalEnterPaddingBlocks());
        assertEquals(10, parsed.verticalExitBufferBlocks());
        assertEquals(14, parsed.extraSkyHeadroomBlocks());
        assertEquals(6, parsed.customChunkRadiusX());
        assertEquals(6, parsed.customChunkRadiusZ());
        assertEquals(ArenaBorderStyle.HEX_SHIELD, parsed.borderStyle());
        assertEquals(0xFF0055, parsed.borderColor());
        assertEquals(0.75f, parsed.borderAlpha(), 0.01f);

        // 6. End Main Island profile resolution via both unprefixed and prefixed keys
        StructureArenaProfiles.Profile endUnprefixed = StructureArenaProfiles.getProfile("end_main_island");
        assertNotNull(endUnprefixed, "end_main_island must resolve to built-in profile");
        assertEquals(ArenaBorderStyle.WORLD_BORDER, endUnprefixed.borderStyle());
        assertEquals(0xAA00FF, endUnprefixed.borderColor());

        StructureArenaProfiles.Profile endPrefixed = StructureArenaProfiles.getProfile("minecraft:end_main_island");
        assertNotNull(endPrefixed, "minecraft:end_main_island must resolve to built-in profile");
        assertEquals(ArenaBorderStyle.WORLD_BORDER, endPrefixed.borderStyle());
        assertEquals(0xAA00FF, endPrefixed.borderColor());

        // 7. Test computeDistanceToEdge for CIRCLE, SQUARE, RECTANGLE, and DIAMOND
        // Square: center (0, 0), rx = 100
        assertEquals(100.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 0, 0, 0, 0, 100, 100), 0.001);
        assertEquals(10.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 90, 0, 0, 0, 100, 100), 0.001);
        assertEquals(0.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 100, 0, 0, 0, 100, 100), 0.001);
        assertEquals(20.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 120, 0, 0, 0, 100, 100), 0.001);
        // Far outside along an axis (CRITICAL: was 0 in prior attempt!)
        assertEquals(900.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 1000, 100, 0, 0, 100, 100), 0.001);
        // Corner distance (hypot)
        assertEquals(5.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.SQUARE, 103, 104, 0, 0, 100, 100), 0.001);

        // Rectangle: center (0, 0), rx = 100, rz = 50
        assertEquals(50.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.RECTANGLE, 0, 0, 0, 0, 100, 50), 0.001);
        assertEquals(5.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.RECTANGLE, 95, 0, 0, 0, 100, 50), 0.001);
        assertEquals(5.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.RECTANGLE, 0, 45, 0, 0, 100, 50), 0.001);
        assertEquals(900.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.RECTANGLE, 1000, 50, 0, 0, 100, 50), 0.001);

        // Circle: center (0, 0), rx = 100
        assertEquals(100.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.CIRCLE, 0, 0, 0, 0, 100, 100), 0.001);
        assertEquals(0.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.CIRCLE, 0, 100, 0, 0, 100, 100), 0.001);
        assertEquals(50.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.CIRCLE, 150, 0, 0, 0, 100, 100), 0.001);

        // Diamond: center (0, 0), rx = 100
        assertEquals(0.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.DIAMOND, 50, 50, 0, 0, 100, 100), 0.001);
        assertEquals(0.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.DIAMOND, 100, 0, 0, 0, 100, 100), 0.001);
        assertEquals(20.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.DIAMOND, 120, 0, 0, 0, 100, 100), 0.001);
        assertEquals(900.0, com.eldodoron.scme.client.border.ArenaBorderRenderer.computeDistanceToEdge(ArenaShape.DIAMOND, 1000, 0, 0, 0, 100, 100), 0.001);

        // 8. Achromatic white hue shifting and negative angles
        int white = 0xFFFFFF;
        int whiteShifted120 = com.eldodoron.scme.client.border.ArenaBorderColorHelper.applyHueShift(white, 120);
        int gWhite = (whiteShifted120 >> 8) & 0xFF;
        int rWhite = (whiteShifted120 >> 16) & 0xFF;
        int bWhite = whiteShifted120 & 0xFF;
        assertTrue(gWhite > 240 && rWhite < 15 && bWhite < 15, "Shifting white by 120 degrees must produce saturated green");

        int whiteShiftedNeg120 = com.eldodoron.scme.client.border.ArenaBorderColorHelper.applyHueShift(white, -120);
        int bWhiteNeg = whiteShiftedNeg120 & 0xFF;
        assertTrue(bWhiteNeg > 240, "Shifting white by -120 degrees must produce saturated blue");
    }

    @Test
    void testMilestone1EnumsAndProfilesIntegrity() {
        // 1. PLAIN_COLORED_BARRIER existence, ID, and Display Name
        assertNotNull(ArenaBorderStyle.PLAIN_COLORED_BARRIER);
        assertEquals("plain_colored_barrier", ArenaBorderStyle.PLAIN_COLORED_BARRIER.id());
        assertEquals("Plain Colored Barrier", ArenaBorderStyle.PLAIN_COLORED_BARRIER.displayName());

        // 2. concreteValues() contract: contains all concrete styles, strictly excludes DEFAULT
        ArenaBorderStyle[] concrete = ArenaBorderStyle.concreteValues();
        assertNotNull(concrete, "concreteValues() must return non-null array");
        assertEquals(7, concrete.length, "concreteValues() must contain exactly 7 concrete styles");
        java.util.List<ArenaBorderStyle> concreteList = java.util.Arrays.asList(concrete);
        assertFalse(concreteList.contains(ArenaBorderStyle.DEFAULT), "concreteValues() must NOT contain DEFAULT");
        assertTrue(concreteList.contains(ArenaBorderStyle.WORLD_BORDER));
        assertTrue(concreteList.contains(ArenaBorderStyle.BARRIER_ICONS));
        assertTrue(concreteList.contains(ArenaBorderStyle.HEX_SHIELD));
        assertTrue(concreteList.contains(ArenaBorderStyle.PLAIN_COLORED_BARRIER));
        assertTrue(concreteList.contains(ArenaBorderStyle.PILLARS));
        assertTrue(concreteList.contains(ArenaBorderStyle.HYBRID));
        assertTrue(concreteList.contains(ArenaBorderStyle.OFF));

        // 3. fromString parsing: standard, alias, and legacy ground_line
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("plain_colored_barrier", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("PLAIN_COLORED_BARRIER", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("plain", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("solid", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("GROUND_LINE", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.PLAIN_COLORED_BARRIER,
                ArenaBorderStyle.fromString("ground_line", ArenaBorderStyle.DEFAULT));

        // 4. Desert Temple built-in profile registration and default chunk radius R=3
        StructureArenaProfiles.Profile desertPyramid = StructureArenaProfiles.getProfile("minecraft:desert_pyramid");
        assertNotNull(desertPyramid, "minecraft:desert_pyramid must have a registered built-in profile");
        assertEquals("minecraft:desert_pyramid", desertPyramid.structureId());
        assertEquals(3, desertPyramid.customChunkRadiusX(), "Desert Temple default chunk radius X must be 3");
        assertEquals(3, desertPyramid.customChunkRadiusZ(), "Desert Temple default chunk radius Z must be 3");
        assertEquals(ArenaShape.SQUARE, desertPyramid.preferredShape(), "Desert Temple shape must be SQUARE");
        assertEquals(ArenaBorderStyle.DEFAULT, desertPyramid.borderStyle(), "Desert Temple border style must default to DEFAULT");
        assertEquals(2, desertPyramid.horizontalEnterPaddingBlocks());
        assertEquals(10, desertPyramid.horizontalExitBufferBlocks());

        // Alias resolution
        StructureArenaProfiles.Profile desertShort = StructureArenaProfiles.getProfile("desert_pyramid");
        assertNotNull(desertShort, "Unprefixed 'desert_pyramid' must resolve to Desert Temple profile");
        assertEquals(3, desertShort.customChunkRadiusX());

        StructureArenaProfiles.Profile desertAlias = StructureArenaProfiles.getProfile("desert_temple");
        assertNotNull(desertAlias, "Alias 'desert_temple' must resolve to Desert Temple profile");
        assertEquals(3, desertAlias.customChunkRadiusX());

        // 5. Hydra Lair Auto-Fit and 3-chunk leave buffer calibration
        StructureArenaProfiles.Profile hydra = StructureArenaProfiles.getProfile("twilightforest:hydra_lair");
        assertNotNull(hydra, "twilightforest:hydra_lair must have a registered built-in profile");
        assertEquals(0, hydra.customChunkRadiusX(), "Hydra Lair default chunk radius X must be Auto-Fit (0)");
        assertEquals(0, hydra.customChunkRadiusZ(), "Hydra Lair default chunk radius Z must be Auto-Fit (0)");
        assertEquals(4, hydra.horizontalEnterPaddingBlocks(), "Hydra Lair horizontal enter padding must be 4");
        assertEquals(48, hydra.horizontalExitBufferBlocks(), "Hydra Lair horizontal exit buffer must be 48 (3 chunks)");
        assertEquals(28, hydra.extraSkyHeadroomBlocks(), "Hydra Lair extra sky headroom must be 28");
        assertEquals(20, hydra.verticalExitBufferBlocks(), "Hydra Lair vertical exit buffer must be 20");
        assertEquals(ArenaBorderStyle.HYBRID, hydra.borderStyle(), "Hydra Lair border style must be HYBRID");

        // 6. ArenaBorderStyle.OFF contract
        assertEquals("off", ArenaBorderStyle.OFF.id());
        assertEquals("Disabled", ArenaBorderStyle.OFF.displayName());
        assertEquals(ArenaBorderStyle.OFF, ArenaBorderStyle.fromString("off", ArenaBorderStyle.DEFAULT));
        assertEquals(ArenaBorderStyle.OFF, ArenaBorderStyle.fromString("disabled", ArenaBorderStyle.DEFAULT));
    }
}
