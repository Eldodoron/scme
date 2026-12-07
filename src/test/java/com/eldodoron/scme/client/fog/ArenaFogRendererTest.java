package com.eldodoron.Scme.client.fog;

import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaShape;
import com.eldodoron.Scme.core.ArenaZone;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification tests for world-space Arena-Anchored Shaped Border Fog ({@code scme:arena_fog}),
 * covering Frosted Prison edge/corner consistency, all 4 arena shapes, transition fades,
 * shader/mod compatibility gating, shader asset validation, and localization keys.
 */
public class ArenaFogRendererTest {

    @AfterEach
    void tearDown() {
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        ArenaFogRenderer.clearState();
    }

    private static IConfigSpec.ILoadedConfig createInMemoryLoadedConfig() throws Exception {
        CommentedConfig backing = CommentedConfig.inMemory();
        ScmeConfig.COMMON_SPEC.correct(backing);
        Class<?> loadedConfigClass = Class.forName("net.neoforged.fml.config.LoadedConfig");
        java.lang.reflect.Constructor<?> ctor = loadedConfigClass.getDeclaredConstructor(
                CommentedConfig.class,
                Path.class,
                net.neoforged.fml.config.ModConfig.class
        );
        ctor.setAccessible(true);
        return (IConfigSpec.ILoadedConfig) ctor.newInstance(backing, null, null);
    }

    @Test
    @DisplayName("Config [fog].arena_shaped_border_fog defaults to true")
    void testConfigDefault() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        assertTrue(ArenaFogRenderer.isArenaShapedBorderFogEnabled());

        IConfigSpec.ILoadedConfig loaded = createInMemoryLoadedConfig();
        ScmeConfig.COMMON_SPEC.acceptConfig(loaded);

        assertTrue(ScmeConfig.ARENA_SHAPED_BORDER_FOG.get());
        assertEquals(Boolean.TRUE, loaded.config().<Boolean>get("fog.arena_shaped_border_fog"));
        assertTrue(ArenaFogRenderer.isArenaShapedBorderFogEnabled());

        ScmeConfig.ARENA_SHAPED_BORDER_FOG.set(false);
        assertFalse(ArenaFogRenderer.isArenaShapedBorderFogEnabled());
    }

    @Test
    @DisplayName("Frosted Prison snapshot scenario: square rim stays fogged on all 4 straight edges and 4 corners regardless of camera position")
    void testFrostedPrisonSquareEdgesCornersAndCameraInvariance() {
        ArenaZone frostedPrison = new ArenaZone(
                "boss_struct:cataclysm:frosted_prison:-313_-301",
                "Frosted Prison (Maledictus)",
                ResourceLocation.withDefaultNamespace("overworld"),
                -313, -301,
                6, 6,
                ArenaShape.SQUARE,
                90, 90, 100, 100,
                49, 200, 10,
                false
        );

        assertEquals(9, frostedPrison.chunkTrackingRadiusX());
        float outerRadius = ArenaFogRenderer.computeOuterFogRadiusBlocks(frostedPrison.chunkTrackingRadiusX());
        assertEquals(142.0F, outerRadius, 0.001F);

        // Atmospherics pre-fog: 63.11425 -> 90.42756 (modBand = 27.31331 -> * 1.25 = 34.1416375, or exact 63..90 -> 33.75)
        float bandWidth = ArenaFogRenderer.computeFogBandWidthBlocks(frostedPrison, 63.0F, 90.0F, true);
        assertEquals(33.75F, bandWidth, 0.01F);
        assertTrue(outerRadius - bandWidth > frostedPrison.exitRadiusBlocks(),
                "Fog must remain completely outside the 100m exit boundary so arena interior stays clear");

        // Interior (0..100m, including inner exit corner (100, 100)) -> 0% fog
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 0.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 85.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 100.0F, 100.0F, outerRadius, outerRadius, bandWidth, 1.0F));

        // All 4 straight sides at 125m -> identical smooth partial fog
        float eastSide = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 125.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F);
        float westSide = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, -125.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F);
        float southSide = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 0.0F, 125.0F, outerRadius, outerRadius, bandWidth, 1.0F);
        float northSide = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 0.0F, -125.0F, outerRadius, outerRadius, bandWidth, 1.0F);
        assertTrue(eastSide > 0.0F && eastSide < 1.0F, "Expected smooth partial fog at 125m straight edge");
        assertEquals(eastSide, westSide, 0.0001F);
        assertEquals(eastSide, southSide, 0.0001F);
        assertEquals(eastSide, northSide, 0.0001F);

        // All 4 outer straight edges at 142m and all 4 outer corners (+-142, +-142) -> 100% fog
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 142.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, -142.0F, 0.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 0.0F, 142.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 0.0F, -142.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 142.0F, 142.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, -142.0F, 142.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 142.0F, -142.0F, outerRadius, outerRadius, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, -142.0F, -142.0F, outerRadius, outerRadius, bandWidth, 1.0F));

        // Camera-position invariance: world point (-4875, -4808) evaluated from center vs corner camera
        double targetWorldX = -4875.0;
        double targetWorldZ = -4808.0;
        double centerCamX = -5000.0;
        double centerCamZ = -4808.0;
        double cornerCamX = -4900.0;
        double cornerCamZ = -4708.0;

        float arenaOffsetFromCenterCamX = (float) (frostedPrison.centerBlockX() - centerCamX);
        float arenaOffsetFromCenterCamZ = (float) (frostedPrison.centerBlockZ() - centerCamZ);
        float relFromCenterCamX = (float) (targetWorldX - centerCamX);
        float relFromCenterCamZ = (float) (targetWorldZ - centerCamZ);

        float arenaOffsetFromCornerCamX = (float) (frostedPrison.centerBlockX() - cornerCamX);
        float arenaOffsetFromCornerCamZ = (float) (frostedPrison.centerBlockZ() - cornerCamZ);
        float relFromCornerCamX = (float) (targetWorldX - cornerCamX);
        float relFromCornerCamZ = (float) (targetWorldZ - cornerCamZ);

        float dxFromCenterCam = relFromCenterCamX - arenaOffsetFromCenterCamX;
        float dzFromCenterCam = relFromCenterCamZ - arenaOffsetFromCenterCamZ;
        float dxFromCornerCam = relFromCornerCamX - arenaOffsetFromCornerCamX;
        float dzFromCornerCam = relFromCornerCamZ - arenaOffsetFromCornerCamZ;

        assertEquals(125.0F, dxFromCenterCam, 0.001F);
        assertEquals(0.0F, dzFromCenterCam, 0.001F);
        assertEquals(dxFromCenterCam, dxFromCornerCam, 0.001F);
        assertEquals(dzFromCenterCam, dzFromCornerCam, 0.001F);
        assertEquals(
                ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, dxFromCenterCam, dzFromCenterCam, outerRadius, outerRadius, bandWidth, 1.0F),
                ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, dxFromCornerCam, dzFromCornerCam, outerRadius, outerRadius, bandWidth, 1.0F),
                0.0001F
        );
    }

    @Test
    @DisplayName("RECTANGLE, CIRCLE, and DIAMOND shapes maintain clear interiors, smooth rim bands, and full outer border opacity")
    void testAllOtherArenaShapes() {
        float bandWidth = 36.0F;

        // RECTANGLE (elongated 10x4: outerX = 206, outerZ = 110)
        float outerRectX = 206.0F;
        float outerRectZ = 110.0F;
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.RECTANGLE, 160.0F, 64.0F, outerRectX, outerRectZ, bandWidth, 1.0F));
        float rectRimX = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.RECTANGLE, 188.0F, 0.0F, outerRectX, outerRectZ, bandWidth, 1.0F);
        float rectRimZ = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.RECTANGLE, 0.0F, 92.0F, outerRectX, outerRectZ, bandWidth, 1.0F);
        assertTrue(rectRimX > 0.0F && rectRimX < 1.0F);
        assertTrue(rectRimZ > 0.0F && rectRimZ < 1.0F);
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.RECTANGLE, 206.0F, 0.0F, outerRectX, outerRectZ, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.RECTANGLE, 0.0F, 110.0F, outerRectX, outerRectZ, bandWidth, 1.0F));

        // CIRCLE (outerR = 142)
        float outerCircle = 142.0F;
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.CIRCLE, 70.0F, 70.0F, outerCircle, outerCircle, bandWidth, 1.0F));
        float circleRim = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.CIRCLE, 88.0F, 88.0F, outerCircle, outerCircle, bandWidth, 1.0F);
        assertTrue(circleRim > 0.0F && circleRim < 1.0F);
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.CIRCLE, 142.0F, 0.0F, outerCircle, outerCircle, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.CIRCLE, 101.0F, 101.0F, outerCircle, outerCircle, bandWidth, 1.0F));

        // DIAMOND (outerR = 142, |x|+|z| <= 142)
        float outerDiamond = 142.0F;
        assertEquals(0.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.DIAMOND, 40.0F, 40.0F, outerDiamond, outerDiamond, bandWidth, 1.0F));
        float diamondRim = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.DIAMOND, 60.0F, 60.0F, outerDiamond, outerDiamond, bandWidth, 1.0F);
        assertTrue(diamondRim > 0.0F && diamondRim < 1.0F);
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.DIAMOND, 142.0F, 0.0F, outerDiamond, outerDiamond, bandWidth, 1.0F));
        assertEquals(1.0F, ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.DIAMOND, 71.0F, 71.0F, outerDiamond, outerDiamond, bandWidth, 1.0F));
    }

    @Test
    @DisplayName("Transition alpha scales border fog smoothly from 0 to full opacity")
    void testTransitionAlphaScaling() {
        float full = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 130.0F, 0.0F, 142.0F, 142.0F, 36.0F, 1.0F);
        float half = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 130.0F, 0.0F, 142.0F, 142.0F, 36.0F, 0.5F);
        float zero = ArenaFogRenderer.evaluateFogFactorCpu(ArenaShape.SQUARE, 130.0F, 0.0F, 142.0F, 142.0F, 36.0F, 0.0F);

        assertTrue(full > 0.0F);
        assertEquals(full * 0.5F, half, 0.0001F);
        assertEquals(0.0F, zero);
    }

    @Test
    @DisplayName("shouldRenderArenaBorderFog gating disables post-process pass for Iris shaders, visible DH LODs, yield mode, and disabled flags")
    void testCompatibilityGating() {
        assertTrue(ArenaFogRenderer.shouldRenderArenaBorderFog(true, true, true, false, false, false));

        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(false, true, true, false, false, false));
        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(true, false, true, false, false, false));
        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(true, true, false, false, false, false));
        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(true, true, true, true, false, false));
        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(true, true, true, false, true, false));
        assertFalse(ArenaFogRenderer.shouldRenderArenaBorderFog(true, true, true, false, false, true));
    }

    @Test
    @DisplayName("arena_fog shader files exist and arena_fog.json declares DepthSampler and all 7 expected uniforms")
    void testShaderAssetsValid() throws Exception {
        Path shaderDir = Path.of("src/main/resources/assets/scme/shaders/core");
        Path jsonPath = shaderDir.resolve("arena_fog.json");
        Path vshPath = shaderDir.resolve("arena_fog.vsh");
        Path fshPath = shaderDir.resolve("arena_fog.fsh");

        assertTrue(Files.exists(jsonPath), "Missing arena_fog.json");
        assertTrue(Files.exists(vshPath), "Missing arena_fog.vsh");
        assertTrue(Files.exists(fshPath), "Missing arena_fog.fsh");

        JsonObject json = JsonParser.parseString(Files.readString(jsonPath, StandardCharsets.UTF_8)).getAsJsonObject();
        JsonArray samplers = json.getAsJsonArray("samplers");
        assertEquals(1, samplers.size());
        assertEquals("DepthSampler", samplers.get(0).getAsJsonObject().get("name").getAsString());

        Set<String> uniformNames = new HashSet<>();
        for (var elem : json.getAsJsonArray("uniforms")) {
            uniformNames.add(elem.getAsJsonObject().get("name").getAsString());
        }
        assertEquals(Set.of(
                "InvViewProjMat",
                "ArenaCenterOffset",
                "ArenaOuterRadius",
                "ArenaShape",
                "FogBandWidth",
                "FogColor",
                "TransitionAlpha"
        ), uniformNames);
    }

    @Test
    @DisplayName("en_us.json defines all Arena-Anchored Shaped Border Fog localization keys")
    void testLocalizationKeysPresent() throws Exception {
        Path langPath = Path.of("src/main/resources/assets/scme/lang/en_us.json");
        JsonObject root = JsonParser.parseString(Files.readString(langPath, StandardCharsets.UTF_8)).getAsJsonObject();

        String[] requiredKeys = {
                "config.scme.fog.arena_shaped_border_fog",
                "config.scme.fog.arena_shaped_border_fog.tooltip.1",
                "config.scme.fog.arena_shaped_border_fog.tooltip.2",
                "config.scme.fog.arena_shaped_border_fog.tooltip.3"
        };
        for (String key : requiredKeys) {
            assertTrue(root.has(key), "Missing translation key: " + key);
            assertFalse(root.get(key).getAsString().isBlank(), "Blank translation key: " + key);
        }
    }

    @Test
    @DisplayName("clearShaderReferences resets cached shader/uniform state cleanly so failed reloads fall back safely")
    void testClearShaderReferencesResetsStateSafely() {
        ArenaFogRenderer.clearShaderReferences();
        assertFalse(ArenaFogRenderer.shouldSuppressVanillaTerrainFog(),
                "When arenaFogShader is cleared after a failed reload, vanilla terrain fog must not be suppressed");
    }
}
