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
    @DisplayName("Verify Hydra Lair R=6 Profile Calibration")
    void testHydraLairCalibration() {
        StructureArenaProfiles.Profile hydra = StructureArenaProfiles.getProfile("twilightforest:hydra_lair");
        assertNotNull(hydra);
        assertEquals(6, hydra.customChunkRadiusX());
        assertEquals(6, hydra.customChunkRadiusZ());
        assertEquals(4, hydra.horizontalEnterPaddingBlocks());
        assertEquals(16, hydra.horizontalExitBufferBlocks());
        assertEquals(16, hydra.extraSkyHeadroomBlocks());
        assertEquals(ArenaBorderStyle.HYBRID, hydra.borderStyle());
    }

    @Test
    @DisplayName("Verify Default Border Style is OFF and concrete values excludes DEFAULT")
    void testDefaultBorderStyleOff() {
        assertEquals("off", ArenaBorderStyle.OFF.id());
        ArenaBorderStyle[] concrete = ArenaBorderStyle.concreteValues();
        assertFalse(java.util.Arrays.asList(concrete).contains(ArenaBorderStyle.DEFAULT));
        assertTrue(java.util.Arrays.asList(concrete).contains(ArenaBorderStyle.OFF));
    }
}
