package com.eldodoron.Scme.test;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Scme.MODID)
@PrefixGameTestTemplate(false)
public class ArenaLockGameTests {

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void verifyArenaDetectorAndHysteresis(GameTestHelper helper) {
        ArenaZone testZone = new ArenaZone(
                "gametest_arena",
                "GameTest Arena",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                10,
                10,
                8,
                128,
                160,
                false
        );

        ArenaDetector.registerCustomArena(testZone);

        // Verify center block calculation (10 * 16 + 8 = 168)
        helper.assertTrue(testZone.centerBlockX() == 168 && testZone.centerBlockZ() == 168,
                "Center block coordinates should be (168, 168)");

        // Verify activation inside enterRadius (128m)
        helper.assertTrue(testZone.shouldActivate(200.0, 168.0),
                "Should activate at 32m from center");

        // Verify hysteresis retention between enterRadius (128m) and exitRadius (160m)
        helper.assertFalse(testZone.shouldActivate(310.0, 168.0),
                "Should not newly activate at 142m from center");
        helper.assertTrue(testZone.shouldStayActive(310.0, 168.0),
                "Should stay active in hysteresis band at 142m from center");

        // Verify release outside exitRadius (160m)
        helper.assertFalse(testZone.shouldStayActive(340.0, 168.0),
                "Should release lock at 172m from center");

        ArenaDetector.unregisterCustomArena("gametest_arena");
        helper.succeed();
    }

    @GameTest(template = "empty", timeoutTicks = 40)
    public static void verifyCustomStructureProfileAndYBounds(GameTestHelper helper) {
        String customLine = "custom_mod:sky_sanctum|Sky Sanctum|RECTANGLE|2|10|0|8|16|7|4";
        com.eldodoron.Scme.core.StructureArenaProfiles.Profile profile =
                com.eldodoron.Scme.core.StructureArenaProfiles.parseProfile(customLine);
        helper.assertTrue(profile != null, "Profile should parse successfully");
        helper.assertTrue("Sky Sanctum".equals(profile.friendlyName()), "Friendly name parsed");
        helper.assertTrue(profile.preferredShape() == com.eldodoron.Scme.core.ArenaShape.RECTANGLE, "Shape parsed as RECTANGLE");
        helper.assertTrue(profile.customChunkRadiusX() == 7 && profile.customChunkRadiusZ() == 4, "Custom radii parsed");

        // Test vertical Y bounds on an arena zone
        ArenaZone verticalZone = new ArenaZone(
                "sky_zone",
                "Sky Zone",
                ResourceLocation.fromNamespaceAndPath("minecraft", "overworld"),
                0, 0, 7, 4,
                com.eldodoron.Scme.core.ArenaShape.RECTANGLE,
                100, 60, 110, 70,
                50, 150, 8, false
        );

        // Player at center horizontally, but Y=20 (underground) -> should NOT activate
        helper.assertFalse(verticalZone.shouldActivate(8.0, 20.0, 8.0), "Should not activate when Y is below minBlockY");

        // Player at center horizontally, Y=80 (inside) -> should activate
        helper.assertTrue(verticalZone.shouldActivate(8.0, 80.0, 8.0), "Should activate when Y is inside [50..150]");

        // Player leaves vertically to Y=155 (within buffer of 8, max exit = 158) -> should stay active
        helper.assertTrue(verticalZone.shouldStayActive(8.0, 155.0, 8.0), "Should stay active within vertical exit buffer");

        // Player leaves vertically to Y=165 (beyond buffer of 8) -> should release
        helper.assertFalse(verticalZone.shouldStayActive(8.0, 165.0, 8.0), "Should release when Y exits above maxBlockY + buffer");

        helper.succeed();
    }
}
