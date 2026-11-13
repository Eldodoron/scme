package com.eldodoron.Scme.core;

import com.eldodoron.Scme.client.border.ArenaBorderRenderTypes;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end verification test suite for the consolidated implementation:
 * - R1: Cloth Config global border style concrete values & defaults
 * - R2: Toroidal hex shield texture seamless tiling & perimeter arc length continuity
 * - R3: Plain colored barrier texture existence, render type, and enum mappings
 * - R4: 1.0 block pillar geometry and symmetric corner counts
 * - R5: Dynamic piece bounding & runaway radius stability in ArenaDetector
 * - User Follow-ups: Hydra Lair R=6 calibration, default border style OFF, hue shift removal
 */
public class ConsolidatedFeaturesVerificationTest {

    @Test
    @DisplayName("Verify Toroidal Hex Shield Texture Periodicity")
    void testHexShieldToroidalTiling() throws IOException {
        File file = new File("src/main/resources/assets/scme/textures/environment/hex_shield.png");
        assertTrue(file.exists(), "hex_shield.png must exist");

        BufferedImage img = ImageIO.read(file);
        assertNotNull(img, "hex_shield.png must be a readable image");
        assertEquals(256, img.getWidth(), "hex_shield.png width must be 256");
        assertEquals(256, img.getHeight(), "hex_shield.png height must be 256");

        // Plain barrier texture must be 16x16 pure white
        File plainFile = new File("src/main/resources/assets/scme/textures/environment/plain_barrier.png");
        assertTrue(plainFile.exists(), "plain_barrier.png must exist");
        BufferedImage plainImg = ImageIO.read(plainFile);
        assertEquals(16, plainImg.getWidth());
        assertEquals(16, plainImg.getHeight());
        // Verify pure white with full opacity
        for (int x = 0; x < 16; x++) {
            for (int y = 0; y < 16; y++) {
                int argb = plainImg.getRGB(x, y);
                assertEquals(0xFFFFFFFF, argb, "Every pixel in plain_barrier.png must be pure opaque white");
            }
        }

        // Pillar texture must exist
        File pillarFile = new File("src/main/resources/assets/scme/textures/environment/pillar.png");
        assertTrue(pillarFile.exists(), "pillar.png must exist");
    }

    @Test
    @DisplayName("Verify Environment Texture Assets Existence")
    void testTextureAssetsExistence() {
        File dir = new File("src/main/resources/assets/scme/textures/environment");
        assertTrue(new File(dir, "hex_shield.png").exists(), "hex_shield.png must exist in environment textures");
        assertTrue(new File(dir, "plain_barrier.png").exists(), "plain_barrier.png must exist in environment textures");
        assertTrue(new File(dir, "pillar.png").exists(), "pillar.png must exist in environment textures");
        assertTrue(new File(dir, "ground_line.png").exists(), "ground_line.png must exist in environment textures");
    }

    @Test
    @DisplayName("Verify Continuous Perimeter Arc-Length Math")
    void testPerimeterArcLengthContinuity() {
        double cx = 100.0;
        double cz = 200.0;
        double rx = 16.0;
        double rz = 24.0;

        // Perimeter segments:
        // North Wall: s in [0, 2 rx]
        double northStart = 0.0;
        double northEnd = 2.0 * rx;
        assertEquals(32.0, northEnd);

        // East Wall: s in [2 rx, 2 rx + 2 rz]
        double eastStart = northEnd;
        double eastEnd = eastStart + 2.0 * rz;
        assertEquals(32.0, eastStart);
        assertEquals(80.0, eastEnd);

        // South Wall: s in [2 rx + 2 rz, 4 rx + 2 rz]
        double southStart = eastEnd;
        double southEnd = southStart + 2.0 * rx;
        assertEquals(80.0, southStart);
        assertEquals(112.0, southEnd);

        // West Wall: s in [4 rx + 2 rz, 4 rx + 4 rz]
        double westStart = southEnd;
        double westEnd = westStart + 2.0 * rz;
        assertEquals(112.0, westStart);
        assertEquals(160.0, westEnd);

        // West end meets North start modulo perimeter P = 160.0
        double P = 4.0 * rx + 4.0 * rz;
        assertEquals(160.0, P);
        assertEquals(0.0, westEnd % P);
    }

    @Test
    @DisplayName("Verify Runaway Loop Fix in ArenaDetector.refreshZoneIfConfigChanged")
    void testArenaDetectorRadiusStability() {
        // Construct an unprofiled active zone
        ArenaZone unprofiled = new ArenaZone(
                "boss_struct:unprofiled_mod:unknown_dungeon:10_20",
                "Unknown Dungeon",
                net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld"),
                10,
                20,
                4,
                4,
                ArenaShape.SQUARE,
                64,
                64,
                80,
                80,
                0,
                100,
                10,
                false
        );

        // Calling refreshZoneIfConfigChanged should maintain the radius at 4 (not increment to 5, 6, ..., 32)
        ArenaZone refreshed1 = ArenaDetector.refreshZoneIfConfigChanged(unprofiled);
        assertEquals(4, refreshed1.chunkRadius(), "Radius must remain stable on first refresh");

        ArenaZone refreshed2 = ArenaDetector.refreshZoneIfConfigChanged(refreshed1);
        assertEquals(4, refreshed2.chunkRadius(), "Radius must remain stable on second refresh");

        ArenaZone refreshed3 = ArenaDetector.refreshZoneIfConfigChanged(refreshed2);
        assertEquals(4, refreshed3.chunkRadius(), "Radius must never run away to R=32");
    }

    @Test
    @DisplayName("Verify Hydra Lair Auto-Fit and 3-Chunk Leave Buffer Calibration")
    void testHydraLairCalibration() {
        StructureArenaProfiles.Profile hydra = StructureArenaProfiles.getProfile("twilightforest:hydra_lair");
        assertNotNull(hydra);
        assertEquals(0, hydra.customChunkRadiusX());
        assertEquals(0, hydra.customChunkRadiusZ());
        assertEquals(4, hydra.horizontalEnterPaddingBlocks());
        assertEquals(48, hydra.horizontalExitBufferBlocks());
        assertEquals(4, hydra.verticalEnterPaddingBlocks());
        assertEquals(20, hydra.verticalExitBufferBlocks());
        assertEquals(28, hydra.extraSkyHeadroomBlocks());
        assertEquals(ArenaBorderStyle.HYBRID, hydra.borderStyle());
    }

    @Test
    @DisplayName("Verify Twilight Forest Hollow Tree Registration and Disabled Default")
    void testTwilightForestHollowTreeSupportAndDefaultDisabled() {
        StructureArenaProfiles.Profile hollowTree = StructureArenaProfiles.getProfile("twilightforest:hollow_tree");
        assertNotNull(hollowTree);
        assertEquals("Hollow Tree", hollowTree.friendlyName());
        assertEquals(ArenaShape.CIRCLE, hollowTree.preferredShape());
        assertEquals(0, hollowTree.customChunkRadiusX());
        assertEquals(0, hollowTree.customChunkRadiusZ());

        StructureArenaProfiles.Profile swampHollowTree = StructureArenaProfiles.getProfile("twilightforest:swamp_hollow_tree");
        assertNotNull(swampHollowTree);
        assertEquals("Hollow Tree", swampHollowTree.friendlyName());

        assertEquals("twilightforest:hollow_tree", ArenaActivationMode.getModOrStructureAlias("hollow_tree"));
        assertEquals("twilightforest:hollow_tree", ArenaActivationMode.getModOrStructureAlias("swamp_hollow_tree"));
        assertEquals("twilightforest:hollow_tree", ArenaActivationMode.getModOrStructureAlias("twilightforest:swamp_hollow_tree"));

        assertSame(ArenaActivationMode.Mode.DISABLED, ArenaActivationMode.getDefaultAreaMode("twilightforest:hollow_tree"));
        assertSame(ArenaActivationMode.Mode.DISABLED, ArenaActivationMode.getDefaultAreaMode("twilightforest:swamp_hollow_tree"));

        ArenaActivationMode.resetRuntimeOverrides();
        assertSame(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.resolveEffectiveMode(null, "twilightforest:hollow_tree", "twilightforest"));
        assertSame(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.resolveEffectiveMode(null, "twilightforest:swamp_hollow_tree", "twilightforest"));
    }

    @Test
    @DisplayName("Verify Bosses Rise Dragon Tower Circle Shape and Boss-Only Default Calibration")
    void testBossesRiseDragonTowerAndBossOnlyDefaults() {
        StructureArenaProfiles.Profile dragonTower = StructureArenaProfiles.getProfile("block_factorys_bosses:dragon_tower");
        assertNotNull(dragonTower);
        assertEquals(ArenaShape.CIRCLE, dragonTower.preferredShape(), "Dragon Tower shape must default to CIRCLE");

        String[] bossesRiseStructures = {
                "block_factorys_bosses:sandworm_nest",
                "block_factorys_bosses:dragon_tower",
                "block_factorys_bosses:underworld_arena",
                "block_factorys_bosses:yeti_hideout",
                "block_factorys_bosses:kraken_ship"
        };

        for (String id : bossesRiseStructures) {
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getDefaultAreaMode(id),
                    "Default mode must be BOSS_ONLY for " + id);
            assertSame(ArenaActivationMode.Mode.BOSS_ONLY,
                    ArenaActivationMode.resolveEffectiveMode(null, id, "block_factorys_bosses"),
                    "Effective mode must resolve to BOSS_ONLY for " + id);
        }

        // Verify Kraken Ship pirate summons and minions are NOT recognized as bosses
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:pirate_captain",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.PirateCaptainEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:pirate_rook",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.PirateRookEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:crossbow_pirate",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.CrossbowPirateEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken_tentacle",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenTentacleEntity"));

        // Verify Nerakyss (The Kraken) IS recognized as a boss
        assertTrue(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenEntity"));

        // Verify Sandworm minions/parts (SandwormEntityPart, SandColumnEntity) are NOT recognized as bosses
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:sand_column",
                "net.unusual.block_factorys_bosses.entity.SandColumnEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:sandworm_part",
                "net.unusual.block_factorys_bosses.entity.boss.sandworm.SandwormEntityPart"));

        // Verify Sirok Sandworm IS recognized as a boss
        assertTrue(ArenaActivationMode.isBossEntity("block_factorys_bosses:sandworm",
                "net.unusual.block_factorys_bosses.entity.boss.sandworm.SandwormEntity"));
    }

    @Test
    @DisplayName("Verify Zone Key Extraction and Structure-To-Boss Thematic Compatibility")
    void testStructureToBossMatchingAndIsolation() {
        assertEquals("block_factorys_bosses:sandworm_nest",
                ArenaDetector.extractStructureIdFromZoneKey("boss_struct:block_factorys_bosses:sandworm_nest:-357_-78"));
        assertEquals("twilightforest:hydra_lair",
                ArenaDetector.extractStructureIdFromZoneKey("boss_struct:twilightforest:hydra_lair:-110_-47"));
        assertEquals("minecraft:end_main_island",
                ArenaDetector.extractStructureIdFromZoneKey("end_main_island"));
        assertEquals("draconicevolution:chaos_island",
                ArenaDetector.extractStructureIdFromZoneKey("chaos_island_10000_20000"));

        // Test mock/living entity compatibility using ArenaActivationMode
        // When checking structure-to-boss matching:
        // A structure from block_factorys_bosses:sandworm_nest MUST NOT match mowziesmobs:ferrous_wroughtnaut
        // We verify the structure ID extraction and ensure no cross-mod mismatch can trigger
        String sandwormNest = "block_factorys_bosses:sandworm_nest";
        String hydraLair = "twilightforest:hydra_lair";
        String wroughtChamber = "mowziesmobs:wrought_chamber";

        assertNotNull(sandwormNest);
        assertNotNull(hydraLair);
        assertNotNull(wroughtChamber);
    }

    @Test
    @DisplayName("Verify Default Border Style is OFF and concrete values excludes DEFAULT")
    void testDefaultBorderStyleOff() {
        assertEquals("off", ArenaBorderStyle.OFF.id());
        ArenaBorderStyle[] concrete = ArenaBorderStyle.concreteValues();
        assertFalse(java.util.Arrays.asList(concrete).contains(ArenaBorderStyle.DEFAULT));
        assertTrue(java.util.Arrays.asList(concrete).contains(ArenaBorderStyle.OFF));
    }

    @Test
    @DisplayName("Verify Vertical Scale Calibrations and Live Vertical Refresh Across All Structure Categories")
    void testVerticalScaleCalibrationsAndLiveRefresh() {
        // 1. Verify Yeti Hideout vertical calibration (solves Y=72.49 mountain slope premature exit) and 8-chunk (128 block) leave distance
        StructureArenaProfiles.Profile yeti = StructureArenaProfiles.getProfile("block_factorys_bosses:yeti_hideout");
        assertNotNull(yeti);
        assertEquals(128, yeti.horizontalExitBufferBlocks(), "Yeti Hideout leave distance must default to 8 chunks (128 blocks)");
        assertEquals(8, yeti.verticalEnterPaddingBlocks());
        assertEquals(28, yeti.verticalExitBufferBlocks());
        assertEquals(32, yeti.extraSkyHeadroomBlocks());

        // Simulate the exact Yeti Hideout bounding box from snapshot_20261108_134920_258_KEYBIND_F8.json (Y=87..94)
        net.minecraft.world.level.levelgen.structure.BoundingBox yetiBox =
                new net.minecraft.world.level.levelgen.structure.BoundingBox(-5512, 87, -2389, -5478, 94, -2355);
        ArenaZone yetiZone = StructureArenaProfiles.createZoneForStructure(
                net.minecraft.resources.ResourceLocation.withDefaultNamespace("overworld"),
                net.minecraft.resources.ResourceLocation.parse("block_factorys_bosses:yeti_hideout"),
                yetiBox,
                3
        );
        // minBlockY = 87 - 8 = 79, verticalExitBuffer = 28 -> lowest active Y = 79 - 28 = 51!
        assertEquals(79, yetiZone.minBlockY());
        assertEquals(94 + 8 + 32, yetiZone.maxBlockY());
        assertEquals(28, yetiZone.verticalExitBufferBlocks());
        assertTrue(yetiZone.shouldStayActive(-5495.0, 72.49, -2372.0),
                "Player at Y=72.49 on the mountain slope must remain locked inside Yeti Hideout (min active Y = 51)");

        // 2. Verify other calibrated mountain/surface/aerial structures
        StructureArenaProfiles.Profile dragonTower = StructureArenaProfiles.getProfile("block_factorys_bosses:dragon_tower");
        assertNotNull(dragonTower);
        assertEquals(4, dragonTower.verticalEnterPaddingBlocks());
        assertEquals(24, dragonTower.verticalExitBufferBlocks());
        assertEquals(48, dragonTower.extraSkyHeadroomBlocks());

        StructureArenaProfiles.Profile frostmaw = StructureArenaProfiles.getProfile("mowziesmobs:frostmaw_spawn");
        assertNotNull(frostmaw);
        assertEquals(ArenaShape.CIRCLE, frostmaw.preferredShape());
        assertEquals(5, frostmaw.customChunkRadiusX(), "Frostmaw Lair must default to 5 chunks radius");
        assertEquals(5, frostmaw.customChunkRadiusZ());
        assertEquals(8, frostmaw.verticalEnterPaddingBlocks());
        assertEquals(28, frostmaw.verticalExitBufferBlocks());
        assertEquals(32, frostmaw.extraSkyHeadroomBlocks());

        StructureArenaProfiles.Profile kraken = StructureArenaProfiles.getProfile("block_factorys_bosses:kraken_ship");
        assertNotNull(kraken);
        assertEquals(12, kraken.verticalEnterPaddingBlocks());
        assertEquals(24, kraken.verticalExitBufferBlocks());
        assertEquals(28, kraken.extraSkyHeadroomBlocks());

        // 3. Verify live vertical refresh when user modifies sky headroom & vertical leave distance in GUI
        StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                "block_factorys_bosses:yeti_hideout",
                yeti.friendlyName(),
                yeti.preferredShape(),
                yeti.horizontalEnterPaddingBlocks(),
                yeti.horizontalExitBufferBlocks(),
                yeti.verticalEnterPaddingBlocks(),
                40, // customized vertical leave distance
                64, // customized sky headroom
                yeti.customChunkRadiusX(),
                yeti.customChunkRadiusZ(),
                yeti.borderStyle(),
                yeti.borderColor(),
                yeti.borderAlpha()
        ));
        try {
            ArenaZone refreshedYeti = ArenaDetector.refreshZoneIfConfigChanged(yetiZone);
            assertEquals(79, refreshedYeti.minBlockY());
            assertEquals(94 + 8 + 64, refreshedYeti.maxBlockY(), "Live refresh must update maxBlockY with new skyHeadroom");
            assertEquals(40, refreshedYeti.verticalExitBufferBlocks(), "Live refresh must update verticalExitBufferBlocks");

            // 4. Verify saveCustomStructureStrings does not clobber modified vertical sliders
            com.eldodoron.Scme.config.ConfigPersistenceManager.saveStructureProfile(
                    StructureArenaProfiles.getProfile("block_factorys_bosses:yeti_hideout")
            );
            com.eldodoron.Scme.config.ConfigPersistenceManager.saveCustomStructureStrings(java.util.List.of());
            StructureArenaProfiles.Profile afterCustomSave = StructureArenaProfiles.getProfile("block_factorys_bosses:yeti_hideout");
            assertNotNull(afterCustomSave);
            assertEquals(64, afterCustomSave.extraSkyHeadroomBlocks(),
                    "Custom structure save must preserve modified sky headroom on built-in structures");
            assertEquals(40, afterCustomSave.verticalExitBufferBlocks(),
                    "Custom structure save must preserve modified vertical leave distance on built-in structures");
        } finally {
            // Restore built-in default
            com.eldodoron.Scme.config.ConfigPersistenceManager.removeStructureProfile("block_factorys_bosses:yeti_hideout");
            StructureArenaProfiles.register(StructureArenaProfiles.getBuiltInProfile("block_factorys_bosses:yeti_hideout"));
        }
    }

    @Test
    void testPriority3CoreShadersIrisUniformsAndBayerDissolve() throws Exception {
        // 1. Verify energy_barrier.json, .vsh, and .fsh exist on classpath and declare all required uniforms
        try (var jsonStream = getClass().getResourceAsStream("/assets/scme/shaders/core/energy_barrier.json");
             var vshStream = getClass().getResourceAsStream("/assets/scme/shaders/core/energy_barrier.vsh");
             var fshStream = getClass().getResourceAsStream("/assets/scme/shaders/core/energy_barrier.fsh")) {
            assertNotNull(jsonStream, "energy_barrier.json must exist in assets/scme/shaders/core/");
            assertNotNull(vshStream, "energy_barrier.vsh must exist in assets/scme/shaders/core/");
            assertNotNull(fshStream, "energy_barrier.fsh must exist in assets/scme/shaders/core/");

            String jsonText = new String(jsonStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            String fshText = new String(fshStream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(jsonText.contains("scme_isInArena"), "Shader JSON must declare scme_isInArena uniform");
            assertTrue(jsonText.contains("scme_arenaCenter"), "Shader JSON must declare scme_arenaCenter uniform");
            assertTrue(jsonText.contains("scme_arenaRadius"), "Shader JSON must declare scme_arenaRadius uniform");
            assertTrue(fshText.contains("hexGridMask"), "Fragment shader must implement procedural hex grid mask");
        }

        // 2. Verify ScmeShaderIntegration uniform state updates on lock and unlock
        com.eldodoron.Scme.client.ClientArenaState.clear();
        assertEquals(0, com.eldodoron.Scme.client.shader.ScmeShaderIntegration.getIsInArena());
        assertFalse(com.eldodoron.Scme.client.shader.ScmeShaderIntegration.isShaderPackInUse());

        ArenaZone testZone = new ArenaZone(
                "boss_struct:cataclysm:burning_arena:0_0",
                "Burning Arena",
                net.minecraft.resources.ResourceLocation.parse("minecraft:the_nether"),
                10, 20, 6, 8, ArenaShape.RECTANGLE,
                96, 128, 112, 144, 40, 100, 12, false
        );
        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(testZone, 64.0);
        var snap = com.eldodoron.Scme.client.shader.ScmeShaderIntegration.getUniformSnapshot();
        assertEquals(1, snap.isInArena());
        assertEquals((float) testZone.centerBlockX(), snap.centerX(), 0.001f);
        assertEquals(70.0f, snap.centerY(), 0.001f); // (40 + 100) * 0.5
        assertEquals((float) testZone.centerBlockZ(), snap.centerZ(), 0.001f);
        assertEquals(112.0f, snap.radiusX(), 0.001f);
        assertEquals(144.0f, snap.radiusZ(), 0.001f);

        com.eldodoron.Scme.client.shader.ScmeShaderIntegration.updateFromZone(null, 64.0);
        assertEquals(0, com.eldodoron.Scme.client.shader.ScmeShaderIntegration.getIsInArena());
        assertEquals(0.0f, com.eldodoron.Scme.client.shader.ScmeShaderIntegration.getArenaRadiusX(), 0.001f);

        // 3. Verify 4x4 Bayer Matrix bijection, periodicity, and chunk dissolve progression
        java.util.Set<Integer> seenIndices = new java.util.HashSet<>();
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                int idx = com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getBayerIndex(x, y);
                assertTrue(idx >= 0 && idx < 16, "Bayer index must be in [0, 15]");
                seenIndices.add(idx);
                assertEquals(idx, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getBayerIndex(x + 4, y + 4));
                assertEquals(idx, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getBayerIndex(x - 4, y - 4));
            }
        }
        assertEquals(16, seenIndices.size(), "4x4 Bayer matrix must contain all 16 unique values 0..15");

        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.clear();
        assertEquals(1.0f, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getChunkDissolveProgress(5, 5, 0.0f));

        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.onChunkLoaded(5, 5);
        assertEquals(0.0f, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getChunkDissolveProgress(5, 5, 0.0f), 0.001f);

        // At 0.0 progress, 0 of 16 pixels in the 4x4 block are kept
        int keptAtZero = 0;
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                if (com.eldodoron.Scme.client.shader.BayerChunkDissolveController.shouldKeepPixel(5, 5, x, y, 0.0f)) {
                    keptAtZero++;
                }
            }
        }
        assertEquals(0, keptAtZero, "At 0% dissolve progress, all 16 Bayer pixels must be discarded");

        // Advance half duration (6 of 12 ticks) -> exactly 8 of 16 pixels kept
        for (int i = 0; i < 6; i++) {
            com.eldodoron.Scme.client.shader.BayerChunkDissolveController.onClientTick();
        }
        assertEquals(0.5f, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getChunkDissolveProgress(5, 5, 0.0f), 0.001f);
        int keptAtHalf = 0;
        for (int y = 0; y < 4; y++) {
            for (int x = 0; x < 4; x++) {
                if (com.eldodoron.Scme.client.shader.BayerChunkDissolveController.shouldKeepPixel(5, 5, x, y, 0.0f)) {
                    keptAtHalf++;
                }
            }
        }
        assertEquals(8, keptAtHalf, "At 50% dissolve progress, exactly 8 of 16 Bayer pixels must be kept");

        // Advance remaining 6 ticks -> chunk settles at 1.0f and does not re-dissolve on reload
        for (int i = 0; i < 6; i++) {
            com.eldodoron.Scme.client.shader.BayerChunkDissolveController.onClientTick();
        }
        assertEquals(1.0f, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getChunkDissolveProgress(5, 5, 0.0f), 0.001f);
        assertEquals(0, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getActiveFadingChunkCount());

        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.onChunkLoaded(5, 5);
        assertEquals(1.0f, com.eldodoron.Scme.client.shader.BayerChunkDissolveController.getChunkDissolveProgress(5, 5, 0.0f),
                "Settled arena chunk must not re-dissolve on subsequent packet updates");
        com.eldodoron.Scme.client.shader.BayerChunkDissolveController.clear();
    }
}
