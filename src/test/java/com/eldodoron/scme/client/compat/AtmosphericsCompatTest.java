package com.eldodoron.scme.client.compat;

import com.eldodoron.scme.config.ScmeConfig;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification tests for zero-dependency Atmospherics fog compatibility, mixin priority ordering,
 * rim adaptation math, smooth entry/exit baseline resolution, and config/localization entries.
 */
public class AtmosphericsCompatTest {

    @AfterEach
    void tearDown() {
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        AtmosphericsCompat.resetForTest();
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
    @DisplayName("Config [fog].atmospherics_fog_mode defaults to adapt_to_arena and FogMode.fromString parses cleanly")
    void testConfigDefaultAndFogModeParsing() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA, AtmosphericsCompat.getConfiguredFogMode());

        IConfigSpec.ILoadedConfig loaded = createInMemoryLoadedConfig();
        ScmeConfig.COMMON_SPEC.acceptConfig(loaded);

        assertEquals("adapt_to_arena", ScmeConfig.ATMOSPHERICS_FOG_MODE.get());
        assertEquals("adapt_to_arena", loaded.config().<String>get("fog.atmospherics_fog_mode"));
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA, AtmosphericsCompat.getConfiguredFogMode());

        ScmeConfig.ATMOSPHERICS_FOG_MODE.set("preserve_atmospherics");
        assertEquals(AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS, AtmosphericsCompat.getConfiguredFogMode());

        assertEquals(AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS,
                AtmosphericsCompat.FogMode.fromString("  PRESERVE_ATMOSPHERICS ", AtmosphericsCompat.FogMode.ADAPT_TO_ARENA));
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA,
                AtmosphericsCompat.FogMode.fromString("adapt_to_arena", AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS));
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA,
                AtmosphericsCompat.FogMode.fromString(null, AtmosphericsCompat.FogMode.ADAPT_TO_ARENA));
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA,
                AtmosphericsCompat.FogMode.fromString("unknown_mode", AtmosphericsCompat.FogMode.ADAPT_TO_ARENA));
    }

    @Test
    @DisplayName("shouldYieldTerrainFogToAtmospherics returns true only when loaded, active, and PRESERVE_ATMOSPHERICS")
    void testYieldTerrainFogGate() {
        assertTrue(AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics(
                true, true, AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS));
        assertFalse(AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics(
                true, true, AtmosphericsCompat.FogMode.ADAPT_TO_ARENA));
        assertFalse(AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics(
                true, false, AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS));
        assertFalse(AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics(
                false, true, AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS));
    }

    @Test
    @DisplayName("adaptTerrainFogBounds adapts Atmospherics biome fog softness onto the arena rim while keeping interior clear")
    void testAdaptTerrainFogBounds() {
        float farEdge = 160.0F;
        float farCorner = 226.0F; // max(160+32, 226) = 226

        // Dense biome fog (10..42m, band=32m): base corner is already wider than 160+32=192
        float[] dense = AtmosphericsCompat.adaptTerrainFogBounds(10.0F, 42.0F, farEdge, farCorner, true);
        assertEquals(160.0F, dense[0]);
        assertEquals(226.0F, dense[1]);

        // Soft wide biome fog (30..180m, band=150m clamped to 96m): softens outer rim to 160+96=256
        float[] soft = AtmosphericsCompat.adaptTerrainFogBounds(30.0F, 180.0F, farEdge, farCorner, true);
        assertEquals(160.0F, soft[0]);
        assertEquals(256.0F, soft[1]);

        // Inactive Atmospherics or invalid/NaN bounds fall back to exact arena bounds
        float[] inactive = AtmosphericsCompat.adaptTerrainFogBounds(30.0F, 180.0F, farEdge, farCorner, false);
        assertEquals(160.0F, inactive[0]);
        assertEquals(226.0F, inactive[1]);

        float[] nanBounds = AtmosphericsCompat.adaptTerrainFogBounds(Float.NaN, 120.0F, farEdge, farCorner, true);
        assertEquals(160.0F, nanBounds[0]);
        assertEquals(226.0F, nanBounds[1]);

        float[] invertedBounds = AtmosphericsCompat.adaptTerrainFogBounds(120.0F, 80.0F, farEdge, farCorner, true);
        assertEquals(160.0F, invertedBounds[0]);
        assertEquals(226.0F, invertedBounds[1]);

        // Small arena where farCorner < farEdge + 32 still enforces minimum 32m band
        float[] smallArena = AtmosphericsCompat.adaptTerrainFogBounds(10.0F, 40.0F, 48.0F, 60.0F, true);
        assertEquals(48.0F, smallArena[0]);
        assertEquals(80.0F, smallArena[1]);
    }

    @Test
    @DisplayName("resolveTransitionBaseline preserves live Atmospherics terrain bounds and falls back cleanly on sky/invalid/DH")
    void testResolveTransitionBaseline() {
        float farPlane = 192.0F;

        // Live Atmospherics terrain fog (20..90m) is preserved as lerp baseline
        float[] live = AtmosphericsCompat.resolveTransitionBaseline(20.0F, 90.0F, farPlane, false);
        assertEquals(20.0F, live[0]);
        assertEquals(90.0F, live[1]);

        // Sky fog always uses vanilla sky baseline (0..farPlane)
        float[] sky = AtmosphericsCompat.resolveTransitionBaseline(20.0F, 90.0F, farPlane, true);
        assertEquals(0.0F, sky[0]);
        assertEquals(farPlane, sky[1]);

        // NaN or inverted bounds fall back to vanilla terrain baseline
        float[] nan = AtmosphericsCompat.resolveTransitionBaseline(Float.NaN, 90.0F, farPlane, false);
        assertEquals(farPlane * 0.75F, nan[0]);
        assertEquals(farPlane, nan[1]);

        float[] inverted = AtmosphericsCompat.resolveTransitionBaseline(100.0F, 50.0F, farPlane, false);
        assertEquals(farPlane * 0.75F, inverted[0]);
        assertEquals(farPlane, inverted[1]);

        // Distant Horizons huge disabled vanilla fog (1,000,000m) falls back to vanilla baseline
        float[] dhHuge = AtmosphericsCompat.resolveTransitionBaseline(1_000_000.0F, 1_000_000.0F, farPlane, false);
        assertEquals(farPlane * 0.75F, dhHuge[0]);
        assertEquals(farPlane, dhHuge[1]);
    }

    @Test
    @DisplayName("FogRendererMixin uses explicit priority 1500 to run strictly after Atmospherics' default priority TAIL mixin")
    void testFogRendererMixinPriorityGuard() throws Exception {
        Path mixinPath = Path.of("src/main/java/com/eldodoron/scme/mixin/client/FogRendererMixin.java");
        String source = Files.readString(mixinPath, StandardCharsets.UTF_8);
        assertTrue(source.contains("@Mixin(value = FogRenderer.class, priority = 1500)"),
                "FogRendererMixin must declare priority = 1500 so it runs strictly after Atmospherics' BackgroundRendererMixin");
    }

    @Test
    @DisplayName("en_us.json parses cleanly and defines all Atmospherics fog handling localization keys")
    void testLocalizationKeysPresent() throws Exception {
        Path langPath = Path.of("src/main/resources/assets/scme/lang/en_us.json");
        String jsonText = Files.readString(langPath, StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();

        String[] requiredKeys = {
                "config.scme.fog.atmospherics_mode",
                "config.scme.fog.atmospherics_mode.short",
                "config.scme.fog.atmospherics_mode.tooltip",
                "config.scme.fog.atmospherics_mode.tooltip.1",
                "config.scme.fog.atmospherics_mode.tooltip.2",
                "config.scme.fog.atmospherics_mode.tooltip.3"
        };
        for (String key : requiredKeys) {
            assertTrue(root.has(key), "Missing translation key: " + key);
            assertFalse(root.get(key).getAsString().isBlank(), "Blank translation key: " + key);
        }
    }

    @Test
    @DisplayName("Zero-allocation out-array helpers match returning overloads and cached FogMode updates on config change")
    void testZeroAllocOverloadsAndFogModeCaching() throws Exception {
        float[] out = new float[2];

        float[] expectedAdapt = AtmosphericsCompat.adaptTerrainFogBounds(30.0F, 180.0F, 160.0F, 226.0F, true);
        AtmosphericsCompat.adaptTerrainFogBounds(30.0F, 180.0F, 160.0F, 226.0F, true, out);
        assertEquals(expectedAdapt[0], out[0], 0.0001F);
        assertEquals(expectedAdapt[1], out[1], 0.0001F);

        float[] expectedBaseline = AtmosphericsCompat.resolveTransitionBaseline(20.0F, 90.0F, 192.0F, false);
        AtmosphericsCompat.resolveTransitionBaseline(20.0F, 90.0F, 192.0F, false, out);
        assertEquals(expectedBaseline[0], out[0], 0.0001F);
        assertEquals(expectedBaseline[1], out[1], 0.0001F);

        ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA, AtmosphericsCompat.getConfiguredFogMode());
        // Second call hits raw string reference cache
        assertEquals(AtmosphericsCompat.FogMode.ADAPT_TO_ARENA, AtmosphericsCompat.getConfiguredFogMode());

        // Changing config invalidates cache immediately
        ScmeConfig.ATMOSPHERICS_FOG_MODE.set("preserve_atmospherics");
        assertEquals(AtmosphericsCompat.FogMode.PRESERVE_ATMOSPHERICS, AtmosphericsCompat.getConfiguredFogMode());
    }
}
