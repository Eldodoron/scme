package com.eldodoron.Scme.client.compat;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.client.border.ArenaBorderRenderer;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaShape;
import com.eldodoron.Scme.core.ArenaZone;
import com.electronwill.nightconfig.core.CommentedConfig;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.seibel.distanthorizons.api.enums.config.EDhApiMcRenderingFadeMode;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiFogFalloff;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiHeightFogDirection;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiHeightFogMixMode;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeDeferredRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeFogRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiFogRenderParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification tests for optional Distant Horizons compatibility, [fog] configuration,
 * vanilla fog preservation, and version-safe API bridges (2.x–7.3+).
 */
public class DistantHorizonsCompatTest {

    @AfterEach
    void tearDown() {
        ClientArenaState.resetToDefaults();
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        DistantHorizonsCompat.resetForTest();
        DistantHorizonsBridge.VANILLA_FOG_CONTROLLER.reset();
        DistantHorizonsBridge.RENDERING_ENABLED_CONTROLLER.reset();
        DistantHorizonsBridge.VISIBLE_LOD_CONTROLLER.reset();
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

    private static ArenaZone sampleZone() {
        return new ArenaZone(
                "dh_test_arena",
                "DH Test Arena",
                ResourceLocation.withDefaultNamespace("overworld"),
                0, 0,
                6, 6,
                ArenaShape.SQUARE,
                96, 96, 128, 128,
                0, 128, 16,
                false
        );
    }

    @Test
    @DisplayName("Config [fog].hide_distant_horizons_lods_in_arena defaults false while [general].expand_fog_and_depth_envelope stays intact")
    void testConfigDefaultsAndTomlLayout() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(null);
        assertFalse(DistantHorizonsCompat.isHideLodsInArenaEnabled(),
                "Unloaded spec must default hide_distant_horizons_lods_in_arena to false");

        IConfigSpec.ILoadedConfig loaded = createInMemoryLoadedConfig();
        ScmeConfig.COMMON_SPEC.acceptConfig(loaded);

        assertFalse(ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.get(),
                "[fog].hide_distant_horizons_lods_in_arena must default to false");
        assertTrue(ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get(),
                "[general].expand_fog_and_depth_envelope must remain true by default");
        assertEquals(Boolean.FALSE, loaded.config().<Boolean>get("fog.hide_distant_horizons_lods_in_arena"));
        assertEquals(Boolean.TRUE, loaded.config().<Boolean>get("general.expand_fog_and_depth_envelope"));
    }

    @Test
    @DisplayName("shouldSuppressDhLods tracks arena active lock + config and immediately resumes LODs on unlock transition")
    void testShouldSuppressDhLodsLifecycle() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());

        // Unlocked + config false -> false
        assertFalse(DistantHorizonsCompat.shouldSuppressDhLods());

        // Unlocked + config true -> false
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(true);
        assertFalse(DistantHorizonsCompat.shouldSuppressDhLods());

        // Locked + config true -> true
        ClientArenaState.setActiveZone(sampleZone());
        assertTrue(DistantHorizonsCompat.shouldSuppressDhLods());

        // Locked + config false -> false
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(false);
        assertFalse(DistantHorizonsCompat.shouldSuppressDhLods());

        // Unlock transition active while activeZone is null -> false (LODs resume immediately on exit)
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(true);
        ClientArenaState.setActiveZone(null);
        assertTrue(ClientArenaState.isUnlockTransitionActive());
        assertFalse(DistantHorizonsCompat.shouldSuppressDhLods(),
                "DH LODs must resume immediately during unlock transition");
    }

    @Test
    @DisplayName("Vanilla fog preservation keeps DH disabled fog intact when LODs stay visible and enforces arena bounds otherwise")
    void testVanillaFogPreservationAndBoundsResolution() {
        assertTrue(DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog(true, true, false, true));
        assertFalse(DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog(true, true, true, true));
        assertFalse(DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog(true, true, false, false));
        assertFalse(DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog(false, true, false, true));
        assertFalse(DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog(true, false, false, true));

        // DH pushed vanilla fog out to 1,000,000m -> preserved rather than clamped back to 180..240m
        float[] preservedLarge = DistantHorizonsCompat.resolveArenaTerrainFogBounds(
                1_000_000.0F, 1_000_000.0F, 180.0F, 240.0F, true
        );
        assertEquals(1_000_000.0F, preservedLarge[0]);
        assertEquals(1_000_000.0F, preservedLarge[1]);

        // Short current fog (64..96m) still expands out to arena bounds (180..240m)
        float[] expandedShort = DistantHorizonsCompat.resolveArenaTerrainFogBounds(
                64.0F, 96.0F, 180.0F, 240.0F, true
        );
        assertEquals(180.0F, expandedShort[0]);
        assertEquals(240.0F, expandedShort[1]);

        // When DH LODs are hidden (or DH absent), exact arena bounds apply
        float[] exactArena = DistantHorizonsCompat.resolveArenaTerrainFogBounds(
                1_000_000.0F, 1_000_000.0F, 180.0F, 240.0F, false
        );
        assertEquals(180.0F, exactArena[0]);
        assertEquals(240.0F, exactArena[1]);
    }

    @Test
    @DisplayName("BeforeRender and BeforeDeferredRender handlers cancel DH LODs only when locked and hide_lods=true")
    void testRenderEventHandlers() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
        DhApiBeforeRenderEvent opaqueHandler = DistantHorizonsBridge.createBeforeRenderHandler();
        DhApiBeforeDeferredRenderEvent deferredHandler = DistantHorizonsBridge.createBeforeDeferredRenderHandler();

        // Locked + hideLods=false -> not canceled
        ClientArenaState.setActiveZone(sampleZone());
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(false);
        DhApiCancelableEventParam<DhApiRenderParam> param1 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        opaqueHandler.beforeRender(param1);
        assertFalse(param1.isEventCanceled());
        assertFalse(DistantHorizonsCompat.wasLastLodFrameCanceled());

        DhApiCancelableEventParam<DhApiRenderParam> defParam1 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        deferredHandler.beforeRender(defParam1);
        assertFalse(defParam1.isEventCanceled());

        // Locked + hideLods=true -> both opaque and deferred passes canceled
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(true);
        DhApiCancelableEventParam<DhApiRenderParam> param2 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        opaqueHandler.beforeRender(param2);
        assertTrue(param2.isEventCanceled());
        assertTrue(DistantHorizonsCompat.wasLastLodFrameCanceled());

        DhApiCancelableEventParam<DhApiRenderParam> defParam2 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        deferredHandler.beforeRender(defParam2);
        assertTrue(defParam2.isEventCanceled());

        // Unlocked + hideLods=true -> not canceled
        ClientArenaState.setActiveZone(null);
        DhApiCancelableEventParam<DhApiRenderParam> param3 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        opaqueHandler.beforeRender(param3);
        assertFalse(param3.isEventCanceled());
        assertFalse(DistantHorizonsCompat.wasLastLodFrameCanceled());

        DhApiCancelableEventParam<DhApiRenderParam> defParam3 = new DhApiCancelableEventParam<>(new DhApiRenderParam());
        deferredHandler.beforeRender(defParam3);
        assertFalse(defParam3.isEventCanceled());
    }

    @Test
    @DisplayName("VanillaFogOverrideController handles API 7.3+ and 3.0 safely without clobbering user or third-party overrides")
    void testVanillaFogOverrideController() {
        DistantHorizonsBridge.VanillaFogOverrideController controller =
                new DistantHorizonsBridge.VanillaFogOverrideController();

        // 1. API 7.3 (enableVanillaFog, non-inverted, user trueValue=false)
        StubConfigValue api7Cfg = new StubConfigValue(false);
        controller.sync(api7Cfg, false, true, 7, 3);
        assertTrue(controller.isLastDhDisablingVanillaFog());
        assertTrue(controller.isAppliedByScme());
        assertEquals(Boolean.TRUE, api7Cfg.getValue());
        assertEquals("SCME", api7Cfg.lastDisplayName);
        assertEquals(1, api7Cfg.twoArgSetCalls);

        // Idempotent repeated sync must not re-set
        controller.sync(api7Cfg, false, true, 7, 3);
        assertEquals(1, api7Cfg.twoArgSetCalls);

        // Leaving arena clears override cleanly
        controller.sync(api7Cfg, false, false, 7, 3);
        assertFalse(controller.isAppliedByScme());
        assertEquals(Boolean.FALSE, api7Cfg.getValue());
        assertNull(api7Cfg.getApiValue());
        assertEquals(1, api7Cfg.clearCalls);

        // 2. API 3.0 (disableVanillaFog, inverted, user trueValue=true)
        controller.reset();
        StubConfigValue api3Cfg = new StubConfigValue(true);
        controller.sync(api3Cfg, true, true, 3, 0);
        assertTrue(controller.isLastDhDisablingVanillaFog());
        assertTrue(controller.isAppliedByScme());
        assertEquals(Boolean.FALSE, api3Cfg.getValue());
        assertEquals(1, api3Cfg.oneArgSetCalls);
        assertEquals(0, api3Cfg.twoArgSetCalls);

        controller.sync(api3Cfg, true, false, 3, 0);
        assertFalse(controller.isAppliedByScme());
        assertEquals(Boolean.TRUE, api3Cfg.getValue());
        assertEquals(1, api3Cfg.clearCalls);

        // 3. User already enabled vanilla fog (trueValue=true on API 4+, or trueValue=false on API 3) -> never overridden
        controller.reset();
        StubConfigValue userEnabledApi7 = new StubConfigValue(true);
        controller.sync(userEnabledApi7, false, true, 7, 3);
        assertFalse(controller.isLastDhDisablingVanillaFog());
        assertFalse(controller.isAppliedByScme());
        assertNull(userEnabledApi7.getApiValue());

        StubConfigValue userEnabledApi3 = new StubConfigValue(false);
        controller.sync(userEnabledApi3, true, true, 3, 0);
        assertFalse(controller.isLastDhDisablingVanillaFog());
        assertFalse(controller.isAppliedByScme());
        assertNull(userEnabledApi3.getApiValue());

        // 4. Third-party mod already holds API override -> never clobbered or cleared
        controller.reset();
        StubConfigValue thirdPartyCfg = new StubConfigValue(true);
        thirdPartyCfg.apiValue = Boolean.FALSE; // e.g., another mod forced disableVanillaFog=false
        controller.sync(thirdPartyCfg, false, true, 7, 3);
        assertFalse(controller.isAppliedByScme());
        assertEquals(0, thirdPartyCfg.twoArgSetCalls);
        assertEquals(0, thirdPartyCfg.clearCalls);
        assertEquals(Boolean.FALSE, thirdPartyCfg.getApiValue());

        controller.sync(thirdPartyCfg, false, false, 7, 3);
        assertEquals(0, thirdPartyCfg.clearCalls);
        assertEquals(Boolean.FALSE, thirdPartyCfg.getApiValue());
    }

    @Test
    @DisplayName("API 7.0+ fog observer captures DH fog color without canceling or mutating DH fog")
    void testApi7FogObserverCapturesColorWithoutCanceling() {
        DhApiBeforeFogRenderEvent observer = DistantHorizonsApi7Hooks.createFogObserver();
        DhApiFogRenderParam fogRenderParam = new DhApiFogRenderParam(
                new Color(0x33, 0x66, 0x99),
                EDhApiFogFalloff.LINEAR,
                0.2f, 1.0f, 0.0f, 1.0f, 1.0f,
                EDhApiFogFalloff.EXPONENTIAL,
                EDhApiHeightFogMixMode.SPHERICAL,
                EDhApiHeightFogDirection.ABOVE_AND_BELOW_CAMERA,
                64.0f, 0.1f, 0.9f, 0.0f, 1.0f, 1.0f
        );
        DhApiBeforeFogRenderEvent.EventParam eventParam = new DhApiBeforeFogRenderEvent.EventParam();
        eventParam.update(new DhApiRenderParam(), fogRenderParam);

        DhApiCancelableEventParam<DhApiBeforeFogRenderEvent.EventParam> cancelable =
                new DhApiCancelableEventParam<>(eventParam);

        observer.beforeRender(cancelable);

        assertFalse(cancelable.isEventCanceled(), "Fog observer must never cancel DH fog rendering");
        assertEquals(0x336699, DistantHorizonsCompat.getLastCapturedDhFogColorRgb());
    }

    @Test
    @DisplayName("en_us.json parses cleanly and defines all Arena Fog & Distant Horizons localization keys")
    void testLocalizationKeysPresent() throws Exception {
        Path langPath = Path.of("src/main/resources/assets/scme/lang/en_us.json");
        String jsonText = Files.readString(langPath, StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(jsonText).getAsJsonObject();

        String[] requiredKeys = {
                "config.scme.category.fog",
                "config.scme.category.fog.tooltip",
                "config.scme.fog.hide_dh_lods",
                "config.scme.fog.hide_dh_lods.short",
                "config.scme.fog.hide_dh_lods.tooltip",
                "config.scme.fog.hide_dh_lods.tooltip.1",
                "config.scme.fog.hide_dh_lods.tooltip.2",
                "config.scme.fog.hide_dh_lods.tooltip.3"
        };
        for (String key : requiredKeys) {
            assertTrue(root.has(key), "Missing translation key: " + key);
            assertFalse(root.get(key).getAsString().isBlank(), "Blank translation key: " + key);
        }
    }

    @Test
    @DisplayName("Zero-allocation bounds helper matches returning overload and periodic tick sync throttles steady checks")
    void testZeroAllocBoundsAndPeriodicTickThrottling() {
        float[] out = new float[2];
        float[] expected = DistantHorizonsCompat.resolveArenaTerrainFogBounds(1_000_000.0F, 1_000_000.0F, 180.0F, 240.0F, true);
        DistantHorizonsCompat.resolveArenaTerrainFogBounds(1_000_000.0F, 1_000_000.0F, 180.0F, 240.0F, true, out);
        assertEquals(expected[0], out[0], 0.0001F);
        assertEquals(expected[1], out[1], 0.0001F);

        assertTrue(DistantHorizonsCompat.shouldSyncOnPeriodicTick(true, false, 1, 20));
        assertTrue(DistantHorizonsCompat.shouldSyncOnPeriodicTick(false, true, 1, 20));
        assertFalse(DistantHorizonsCompat.shouldSyncOnPeriodicTick(false, false, 1, 20));
        assertFalse(DistantHorizonsCompat.shouldSyncOnPeriodicTick(true, true, 19, 20));
        assertTrue(DistantHorizonsCompat.shouldSyncOnPeriodicTick(true, true, 20, 20));

        // 6-arg overload catches hide_lods toggles while locked in an arena on the very next tick
        assertTrue(DistantHorizonsCompat.shouldSyncOnPeriodicTick(false, false, true, false, 1, 20));
        assertTrue(DistantHorizonsCompat.shouldSyncOnPeriodicTick(true, false, false, true, 1, 20));
        assertFalse(DistantHorizonsCompat.shouldSyncOnPeriodicTick(false, false, true, true, 5, 20));
    }

    @Test
    @DisplayName("shouldAdjustVisibleDhLods tracks arena active lock + hide_lods=false")
    void testShouldAdjustVisibleDhLodsLifecycle() throws Exception {
        ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());

        // Unlocked + hide=false -> false
        assertFalse(DistantHorizonsCompat.shouldAdjustVisibleDhLods());

        // Locked + hide=false -> true
        ClientArenaState.setActiveZone(sampleZone());
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(false);
        assertTrue(DistantHorizonsCompat.shouldAdjustVisibleDhLods());
        assertFalse(DistantHorizonsCompat.shouldSuppressDhLods());

        // Locked + hide=true -> false
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(true);
        assertFalse(DistantHorizonsCompat.shouldAdjustVisibleDhLods());
        assertTrue(DistantHorizonsCompat.shouldSuppressDhLods());

        // Unlocked + hide=false -> false
        ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(false);
        ClientArenaState.setActiveZone(null);
        assertFalse(DistantHorizonsCompat.shouldAdjustVisibleDhLods());
    }

    @Test
    @DisplayName("RenderingEnabledOverrideController safely disables/restores DH rendering across API versions without clobbering overrides")
    void testRenderingEnabledOverrideController() {
        DistantHorizonsBridge.RenderingEnabledOverrideController controller =
                new DistantHorizonsBridge.RenderingEnabledOverrideController();

        // 1. API 7.3: user renderingEnabled=true -> overridden to false ("SCME"), idempotent, then cleared
        StubConfigValue<Boolean> api7Cfg = new StubConfigValue<>(true);
        controller.sync(api7Cfg, true, 7, 3);
        assertTrue(controller.isAppliedByScme());
        assertEquals(Boolean.FALSE, api7Cfg.getValue());
        assertEquals("SCME", api7Cfg.lastDisplayName);
        assertEquals(1, api7Cfg.twoArgSetCalls);

        controller.sync(api7Cfg, true, 7, 3);
        assertEquals(1, api7Cfg.twoArgSetCalls);

        controller.sync(api7Cfg, false, 7, 3);
        assertFalse(controller.isAppliedByScme());
        assertEquals(Boolean.TRUE, api7Cfg.getValue());
        assertNull(api7Cfg.getApiValue());
        assertEquals(1, api7Cfg.clearCalls);

        // 2. API 3.0: uses 1-arg setValue
        controller.reset();
        StubConfigValue<Boolean> api3Cfg = new StubConfigValue<>(true);
        controller.sync(api3Cfg, true, 3, 0);
        assertTrue(controller.isAppliedByScme());
        assertEquals(Boolean.FALSE, api3Cfg.getValue());
        assertEquals(1, api3Cfg.oneArgSetCalls);
        assertEquals(0, api3Cfg.twoArgSetCalls);

        controller.sync(api3Cfg, false, 3, 0);
        assertFalse(controller.isAppliedByScme());
        assertEquals(Boolean.TRUE, api3Cfg.getValue());
        assertEquals(1, api3Cfg.clearCalls);

        // 3. User already disabled rendering (trueValue=false) -> untouched
        controller.reset();
        StubConfigValue<Boolean> userDisabled = new StubConfigValue<>(false);
        controller.sync(userDisabled, true, 7, 3);
        assertFalse(controller.isAppliedByScme());
        assertNull(userDisabled.getApiValue());
        assertEquals(0, userDisabled.twoArgSetCalls);

        // 4. Third-party API override present -> never clobbered or cleared
        controller.reset();
        StubConfigValue<Boolean> thirdParty = new StubConfigValue<>(true);
        thirdParty.apiValue = Boolean.TRUE;
        controller.sync(thirdParty, true, 7, 3);
        assertFalse(controller.isAppliedByScme());
        assertEquals(0, thirdParty.twoArgSetCalls);
        assertEquals(Boolean.TRUE, thirdParty.getApiValue());

        controller.sync(thirdParty, false, 7, 3);
        assertEquals(0, thirdParty.clearCalls);
        assertEquals(Boolean.TRUE, thirdParty.getApiValue());
    }

    @Test
    @DisplayName("ArenaVisibleLodOverrideController adjusts fade/overdraw/dither safely and enforces vanillaFade==NONE invariant")
    void testArenaVisibleLodOverrideController() {
        DistantHorizonsBridge.ArenaVisibleLodOverrideController controller =
                new DistantHorizonsBridge.ArenaVisibleLodOverrideController();

        // 1. Normal visible-LOD arena entry applies all 3 overrides, stays idempotent, and restores cleanly
        StubConfigValue<Float> overdraw = new StubConfigValue<>(-1.0F);
        StubInternalHandle<Object> vanillaFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.DOUBLE_PASS);
        StubInternalHandle<Boolean> ditherFade = new StubInternalHandle<>(Boolean.TRUE);

        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertTrue(controller.isVanillaFadeAppliedByScme());
        assertTrue(controller.isOverdrawAppliedByScme());
        assertTrue(controller.isDitherFadeAppliedByScme());
        assertEquals(EDhApiMcRenderingFadeMode.NONE, vanillaFade.getValue());
        assertEquals(0.0F, overdraw.getValue());
        assertEquals("SCME", overdraw.lastDisplayName);
        assertEquals("SCME", vanillaFade.lastApiUser);
        assertEquals("SCME", ditherFade.lastApiUser);
        assertEquals(Boolean.FALSE, ditherFade.getValue());

        // Idempotent second tick
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertEquals(1, overdraw.twoArgSetCalls);
        assertEquals(1, vanillaFade.silentSetCalls);
        assertEquals(1, ditherFade.setCalls);

        // Clean restoration on arena unlock or switch to hidden mode
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, false, 7, 3);
        assertFalse(controller.isVanillaFadeAppliedByScme());
        assertFalse(controller.isOverdrawAppliedByScme());
        assertFalse(controller.isDitherFadeAppliedByScme());
        assertEquals(-1.0F, overdraw.getValue());
        assertEquals(EDhApiMcRenderingFadeMode.DOUBLE_PASS, vanillaFade.getValue());
        assertEquals(Boolean.TRUE, ditherFade.getValue());
        assertNull(overdraw.getApiValue());
        assertNull(vanillaFade.getApiValue());
        assertNull(ditherFade.getApiValue());

        // 2. SAFETY INVARIANT: if vanillaFadeMode cannot be overridden (or handle is null / third-party holds DOUBLE_PASS),
        //    overdrawPreventionRadius MUST NOT be lowered to 0.0F
        controller.reset();
        StubConfigValue<Float> guardedOverdraw1 = new StubConfigValue<>(-1.0F);
        StubInternalHandle<Object> lockedFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.DOUBLE_PASS);
        lockedFade.allowOverride = false;
        controller.sync(guardedOverdraw1, lockedFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertFalse(controller.isVanillaFadeAppliedByScme());
        assertFalse(controller.isOverdrawAppliedByScme());
        assertEquals(-1.0F, guardedOverdraw1.getValue());
        assertNull(guardedOverdraw1.getApiValue());

        controller.reset();
        StubConfigValue<Float> guardedOverdraw2 = new StubConfigValue<>(-1.0F);
        StubInternalHandle<Object> thirdPartyFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.SINGLE_PASS);
        thirdPartyFade.apiValue = EDhApiMcRenderingFadeMode.DOUBLE_PASS;
        controller.sync(guardedOverdraw2, thirdPartyFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme());
        assertEquals(-1.0F, guardedOverdraw2.getValue());

        controller.reset();
        StubConfigValue<Float> guardedOverdraw3 = new StubConfigValue<>(-1.0F);
        controller.sync(guardedOverdraw3, null, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme());
        assertEquals(-1.0F, guardedOverdraw3.getValue());

        // 3. User already configured NONE / 0.0F / false -> none overridden or cleared
        controller.reset();
        StubConfigValue<Float> userZeroOverdraw = new StubConfigValue<>(0.0F);
        StubInternalHandle<Object> userNoneFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.NONE);
        StubInternalHandle<Boolean> userNoDither = new StubInternalHandle<>(Boolean.FALSE);
        controller.sync(userZeroOverdraw, userNoneFade, EDhApiMcRenderingFadeMode.NONE, userNoDither, true, 7, 3);
        assertFalse(controller.isVanillaFadeAppliedByScme());
        assertFalse(controller.isOverdrawAppliedByScme());
        assertFalse(controller.isDitherFadeAppliedByScme());
        assertEquals(0, userZeroOverdraw.twoArgSetCalls);
        assertEquals(0, userNoneFade.silentSetCalls + userNoneFade.setCalls);
        assertEquals(0, userNoDither.setCalls);

        // 4. Third-party API overrides are never clobbered or cleared
        controller.reset();
        StubConfigValue<Float> thirdPartyOverdraw = new StubConfigValue<>(-1.0F);
        thirdPartyOverdraw.apiValue = 0.5F;
        StubInternalHandle<Object> okNoneFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.NONE);
        StubInternalHandle<Boolean> thirdPartyDither = new StubInternalHandle<>(Boolean.FALSE);
        thirdPartyDither.apiValue = Boolean.TRUE;

        controller.sync(thirdPartyOverdraw, okNoneFade, EDhApiMcRenderingFadeMode.NONE, thirdPartyDither, true, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme());
        assertFalse(controller.isDitherFadeAppliedByScme());
        assertEquals(0.5F, thirdPartyOverdraw.getApiValue());
        assertEquals(Boolean.TRUE, thirdPartyDither.getApiValue());

        controller.sync(thirdPartyOverdraw, okNoneFade, EDhApiMcRenderingFadeMode.NONE, thirdPartyDither, false, 7, 3);
        assertEquals(0, thirdPartyOverdraw.clearCalls);
        assertEquals(0, thirdPartyDither.clearCalls);
        assertEquals(0.5F, thirdPartyOverdraw.getApiValue());
        assertEquals(Boolean.TRUE, thirdPartyDither.getApiValue());
    }

    @Test
    @DisplayName("ArenaVisibleLodOverrideController re-asserts vanillaFadeMode=NONE after IgnoredDimensionCsvHandler wipes apiValue")
    void testVanillaFadeReassertionSurvivesIgnoredDimensionWipe() {
        DistantHorizonsBridge.ArenaVisibleLodOverrideController controller =
                new DistantHorizonsBridge.ArenaVisibleLodOverrideController();

        StubConfigValue<Float> overdraw = new StubConfigValue<>(-1.0F);
        StubInternalHandle<Object> vanillaFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.DOUBLE_PASS);
        StubInternalHandle<Boolean> ditherFade = new StubInternalHandle<>(Boolean.TRUE);

        // 1. Initial sync applies NONE, 0.0F, false
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertTrue(controller.isVanillaFadeAppliedByScme());
        assertTrue(controller.isOverdrawAppliedByScme());
        assertTrue(controller.isDitherFadeAppliedByScme());
        assertEquals(EDhApiMcRenderingFadeMode.NONE, vanillaFade.getValue());
        assertEquals(0.0F, overdraw.getValue());
        assertEquals(Boolean.FALSE, ditherFade.getValue());
        assertEquals(1, vanillaFade.silentSetCalls);

        // 2. Simulate DH IgnoredDimensionCsvHandler wiping vanillaFade.apiValue = null during DhApiBeforeRenderEvent
        vanillaFade.apiValue = null;
        assertEquals(EDhApiMcRenderingFadeMode.DOUBLE_PASS, vanillaFade.getValue());

        // 3. AfterRender re-assertion immediately restores NONE without touching third-party overrides
        controller.reassertVanillaFadeAfterRender(vanillaFade, EDhApiMcRenderingFadeMode.NONE);
        assertEquals(EDhApiMcRenderingFadeMode.NONE, vanillaFade.getValue());
        assertEquals("SCME", vanillaFade.lastApiUser);
        assertEquals(2, vanillaFade.silentSetCalls);

        // If a third-party mod actively holds SINGLE_PASS, reassert must not clobber it
        vanillaFade.apiValue = EDhApiMcRenderingFadeMode.SINGLE_PASS;
        controller.reassertVanillaFadeAfterRender(vanillaFade, EDhApiMcRenderingFadeMode.NONE);
        assertEquals(EDhApiMcRenderingFadeMode.SINGLE_PASS, vanillaFade.getApiValue());
        assertEquals(2, vanillaFade.silentSetCalls);

        // 4. Simulate another IgnoredDimensionCsvHandler wipe followed by periodic 20-tick sync ->
        //    vanillaFade is re-asserted to NONE AND overdraw remains locked at 0.0F
        vanillaFade.apiValue = null;
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 7, 3);
        assertTrue(controller.isVanillaFadeAppliedByScme());
        assertTrue(controller.isOverdrawAppliedByScme(), "Overdraw override must remain active after fade re-assertion");
        assertEquals(EDhApiMcRenderingFadeMode.NONE, vanillaFade.getValue());
        assertEquals(0.0F, overdraw.getValue());
        assertEquals(0, overdraw.clearCalls);

        // 5. Unlock cleanly restores all three entries and makes reassert a no-op outside arenas
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, false, 7, 3);
        assertFalse(controller.isVanillaFadeAppliedByScme());
        assertFalse(controller.isOverdrawAppliedByScme());
        assertFalse(controller.isDitherFadeAppliedByScme());
        assertNull(vanillaFade.getApiValue());
        assertNull(overdraw.getApiValue());
        assertNull(ditherFade.getApiValue());
        assertEquals(EDhApiMcRenderingFadeMode.DOUBLE_PASS, vanillaFade.getValue());
        assertEquals(-1.0F, overdraw.getValue());
        assertEquals(Boolean.TRUE, ditherFade.getValue());

        int setCallsBeforeOutsideReassert = vanillaFade.silentSetCalls;
        controller.reassertVanillaFadeAfterRender(vanillaFade, EDhApiMcRenderingFadeMode.NONE);
        assertEquals(setCallsBeforeOutsideReassert, vanillaFade.silentSetCalls);
        assertNull(vanillaFade.getApiValue());
    }

    @Test
    @DisplayName("ExitPushbackController circular-disk probe handles cardinal, diagonal, partial ring, and RD=17 circular boundaries")
    void testExitPushbackCircularDiskProbe() {
        int rd = 17;
        // Exact Minecraft circular ChunkTrackingView disk for RD=17: dx^2 + dz^2 <= (RD + 1)^2
        int maxDistSq = (rd + 1) * (rd + 1);
        int fullDisk = DistantHorizonsCompat.ExitPushbackController.probeLoadedChunkRadius(
                100, -50, rd,
                (cx, cz) -> {
                    int dx = cx - 100;
                    int dz = cz + 50;
                    return (dx * dx + dz * dz) <= maxDistSq;
                }
        );
        assertEquals(rd, fullDisk, "Circular RD=17 disk must reach full RD without failing on missing square corners");

        // Missing ring at r=9 (one diagonal missing) -> returns 8
        int d9 = Math.max(1, (int) Math.floor(9 * 0.70710678D));
        int partialDisk = DistantHorizonsCompat.ExitPushbackController.probeLoadedChunkRadius(
                0, 0, rd,
                (cx, cz) -> !(cx == d9 && cz == -d9)
        );
        assertEquals(8, partialDisk);

        // Innermost ring r=1 missing -> returns 0
        int blockedAtCenter = DistantHorizonsCompat.ExitPushbackController.probeLoadedChunkRadius(
                0, 0, rd,
                (cx, cz) -> !(cx == 1 && cz == 1)
        );
        assertEquals(0, blockedAtCenter);
    }

    @Test
    @DisplayName("ExitPushbackController delays overdraw pushback by 8 ticks for Sodium meshing, ramps monotonically, and respects timeout/cancel")
    void testExitPushbackControllerLifecycle() {
        DistantHorizonsCompat.ExitPushbackController pushback = new DistantHorizonsCompat.ExitPushbackController();
        int rd = 17;

        // 1. First 8 ticks hold settledRadius == 0 and targetOverdraw == 0.0F even if all RD=17 chunks arrive immediately
        pushback.start();
        assertTrue(pushback.isActive());
        assertTrue(DistantHorizonsCompat.shouldAdjustVisibleDhLods(false, false, true));
        assertTrue(DistantHorizonsCompat.shouldAdjustVisibleDhLods(false, true, true));

        for (int t = 1; t <= DistantHorizonsCompat.SODIUM_SETTLE_BUFFER_TICKS; t++) {
            boolean shouldSync = pushback.tick(rd, rd);
            assertFalse(shouldSync, "First 8 ticks must wait for Sodium mesh settle buffer before ramping");
            assertTrue(pushback.isActive());
            assertEquals(0, pushback.getSettledRadiusChunks());
            assertEquals(0.0F, pushback.getTargetOverdraw(), 1e-6F);
        }

        // Tick 9 reads delayed value from tick 1 (rd=17 >= 16) -> completes cleanly and signals final restore sync
        assertTrue(pushback.tick(rd, rd));
        assertFalse(pushback.isActive());
        assertEquals(0.0F, pushback.getTargetOverdraw(), 1e-6F);

        // 2. Progressive wave ramp: 4 -> 8 -> 12 -> 17 over multiple ticks
        pushback.start();
        int[] rawWave = {
                4, 4, 4, 4, 8, 8, 8, 8,
                12, 12, 12, 12, 17, 17, 17, 17,
                17, 17, 17, 17, 17, 17, 17
        };
        float prevOverdraw = 0.0F;
        boolean completed = false;
        for (int i = 0; i < rawWave.length; i++) {
            boolean synced = pushback.tick(rawWave[i], rd);
            if (!pushback.isActive()) {
                assertTrue(synced, "Completion tick must request final restore sync");
                completed = true;
                break;
            }
            float curOverdraw = pushback.getTargetOverdraw();
            assertTrue(curOverdraw >= prevOverdraw, "Overdraw target must be monotonically non-decreasing");
            assertTrue(curOverdraw <= DistantHorizonsCompat.EXIT_PUSHBACK_MAX_OVERDRAW + 1e-6F);
            if (i < DistantHorizonsCompat.SODIUM_SETTLE_BUFFER_TICKS) {
                assertEquals(0.0F, curOverdraw, 1e-6F);
            }
            prevOverdraw = curOverdraw;
        }
        assertTrue(completed);
        assertTrue(prevOverdraw > 0.20F, "Expected progressive intermediate steps before final restore, peak=" + prevOverdraw);

        // 3. Stall timeout (60 ticks = 3s) completes cleanly when neither radius nor rendered sections advance
        pushback.start();
        assertFalse(pushback.tick(6, rd, 100)); // initial radius jump 0->6 counts as progress
        assertEquals(0, pushback.getTicksSinceProgress());
        for (int s = 1; s < DistantHorizonsCompat.EXIT_PUSHBACK_STALL_TICKS; s++) {
            pushback.tick(6, rd, 100);
            assertTrue(pushback.isActive(), "Should remain active before 60-tick stall at stallTick=" + s);
        }
        assertTrue(pushback.tick(6, rd, 100), "60th stalled tick must complete and trigger restore sync");
        assertFalse(pushback.isActive());
        assertEquals(0.0F, pushback.getTargetOverdraw(), 1e-6F);

        // 4. Slow Sodium meshing (renderedSections climbing every 40 ticks) avoids stall timeout up to 300-tick ceiling
        pushback.start();
        int sections = 100;
        for (int t = 1; t < DistantHorizonsCompat.EXIT_PUSHBACK_MAX_TICKS; t++) {
            if (t % 40 == 0) {
                sections += 12;
            }
            pushback.tick(6, rd, sections);
            assertTrue(pushback.isActive(), "Should stay active while Sodium keeps compiling sections up to max cap at tick " + t);
        }
        assertTrue(pushback.tick(6, rd, sections), "Tick 300 hard ceiling must force completion and trigger restore sync");
        assertFalse(pushback.isActive());
        assertEquals(0.0F, pushback.getTargetOverdraw(), 1e-6F);

        // 5. Cancel (arena re-entry or dimension change) resets immediately
        pushback.start();
        pushback.tick(10, rd, 100);
        pushback.cancel();
        assertFalse(pushback.isActive());
        assertEquals(0, pushback.getElapsedTicks());
        assertEquals(0, pushback.getTicksSinceProgress());
        assertEquals(0, pushback.getSettledRadiusChunks());
        assertEquals(0.0F, pushback.getTargetOverdraw(), 1e-6F);
    }

    @Test
    @DisplayName("ExitPushbackController forward-arc probe enforces compiled meshes ahead while ignoring uncompiled behind-camera chunks")
    void testForwardArcCompiledSurfaceProbe() {
        // Facing South (+Z, yaw=0): forward ~210deg arc requires compiled meshes for +Z, E (+X), W (-X), SE, SW,
        // while behind-camera (-Z, NE, NW) only require RAM chunk presence (requireCompiledMesh == false).
        int rAhead = DistantHorizonsCompat.ExitPushbackController.probeCompiledSurfaceRadius(
                0, 0, 8, 0.0F,
                (cx, cz, requireCompiledMesh) -> {
                    int ring = Math.max(Math.abs(cx), Math.abs(cz));
                    int maxRingRam = 8;
                    if (ring > maxRingRam) {
                        return false;
                    }
                    if (!requireCompiledMesh) {
                        return true;
                    }
                    return ring <= 6;
                }
        );
        assertEquals(6, rAhead, "Behind-camera uncompiled chunks should not block forward arc radius 6");

        // When a forward chunk (+Z at r=5) has no compiled mesh yet, probe must stop at 4
        int rBlockedAhead = DistantHorizonsCompat.ExitPushbackController.probeCompiledSurfaceRadius(
                0, 0, 8, 0.0F,
                (cx, cz, requireCompiledMesh) -> {
                    if (cx == 0 && cz == 5) {
                        assertTrue(requireCompiledMesh, "+Z must require compiled mesh when facing South");
                        return false;
                    }
                    return true;
                }
        );
        assertEquals(4, rBlockedAhead);

        // When behind-camera chunk (-Z at r=4) lacks even a RAM packet, probe stops at 3 even if behind
        int rMissingRamBehind = DistantHorizonsCompat.ExitPushbackController.probeCompiledSurfaceRadius(
                0, 0, 8, 0.0F,
                (cx, cz, requireCompiledMesh) -> {
                    if (cx == 0 && cz == -4) {
                        assertFalse(requireCompiledMesh, "-Z behind camera must not require compiled mesh");
                        return false; // missing RAM chunk itself
                    }
                    return true;
                }
        );
        assertEquals(3, rMissingRamBehind);
    }

    @Test
    @DisplayName("ExitPushbackController pulls DH pushback inward immediately on camera turn and flushes stale buffer entries")
    void testCameraTurnMidExitPullsBackOverdrawSafely() {
        DistantHorizonsCompat.ExitPushbackController pushback =
                new DistantHorizonsCompat.ExitPushbackController();
        int rd = 17;
        pushback.start();

        // Feed r=14 for 10 ticks so the 8-tick buffer fills and settledRadiusChunks reaches 14
        for (int t = 0; t < 10; t++) {
            pushback.tick(14, rd, 200 + t);
        }
        assertTrue(pushback.isActive());
        assertEquals(14, pushback.getSettledRadiusChunks());
        assertTrue(pushback.getTargetOverdraw() > 0.50F);

        // Player rotates toward newly exposed uncompiled chunks (raw drops to 5) -> immediate pullback & sync
        boolean synced = pushback.tick(5, rd, 210);
        assertTrue(synced, "Camera turn pullback must request immediate DH sync");
        assertEquals(5, pushback.getSettledRadiusChunks());
        assertEquals(DistantHorizonsCompat.ExitPushbackController.computeTargetOverdraw(5, rd),
                pushback.getTargetOverdraw(), 1e-6F);

        // Stale 14s in ring buffer were clamped to <= 5, so next tick must stay at <= 5
        pushback.tick(5, rd, 210);
        assertEquals(5, pushback.getSettledRadiusChunks());
    }

    @Test
    @DisplayName("ArenaVisibleLodOverrideController progressively ramps overdraw, suppresses sub-threshold noise, and respects user caps")
    void testProgressiveOverdrawStepsAndUserCap() {
        DistantHorizonsBridge.ArenaVisibleLodOverrideController controller =
                new DistantHorizonsBridge.ArenaVisibleLodOverrideController();

        // 1. Auto user overdraw (-1.0F) ramps cleanly 0.0 -> 0.25 -> 0.55 -> 0.80, ignoring < 0.02 noise
        StubConfigValue<Float> overdraw = new StubConfigValue<>(-1.0F);
        StubInternalHandle<Object> vanillaFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.DOUBLE_PASS);
        StubInternalHandle<Boolean> ditherFade = new StubInternalHandle<>(Boolean.TRUE);

        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.0F, 7, 3);
        assertEquals(0.0F, overdraw.getValue(), 1e-5F);
        assertEquals(1, overdraw.twoArgSetCalls);

        // Sub-0.02 jitter -> no API write
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.015F, 7, 3);
        assertEquals(1, overdraw.twoArgSetCalls);

        // Meaningful ramps -> updates cleanly
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.25F, 7, 3);
        assertEquals(0.25F, overdraw.getValue(), 1e-5F);
        assertEquals(2, overdraw.twoArgSetCalls);

        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.55F, 7, 3);
        assertEquals(0.55F, overdraw.getValue(), 1e-5F);
        assertEquals(3, overdraw.twoArgSetCalls);

        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.80F, 7, 3);
        assertEquals(0.80F, overdraw.getValue(), 1e-5F);
        assertEquals(4, overdraw.twoArgSetCalls);
        assertEquals(EDhApiMcRenderingFadeMode.NONE, vanillaFade.getValue());
        assertEquals(Boolean.FALSE, ditherFade.getValue());

        // Clean restore
        controller.sync(overdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, false, 0.0F, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme());
        assertEquals(-1.0F, overdraw.getValue(), 1e-5F);

        // 2. Respects lower explicit user setting (0.30F): never exceeds 0.30F and clears early once target >= 0.30F
        controller.reset();
        StubConfigValue<Float> cappedOverdraw = new StubConfigValue<>(0.30F);
        controller.sync(cappedOverdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.0F, 7, 3);
        assertTrue(controller.isOverdrawAppliedByScme());
        assertEquals(0.0F, cappedOverdraw.getValue(), 1e-5F);

        controller.sync(cappedOverdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.20F, 7, 3);
        assertEquals(0.20F, cappedOverdraw.getValue(), 1e-5F);

        controller.sync(cappedOverdraw, vanillaFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.55F, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme(), "Once pushback reaches user cap, override should clear to baseline");
        assertNull(cappedOverdraw.getApiValue());
        assertEquals(0.30F, cappedOverdraw.getValue(), 1e-5F);

        // 3. Safety invariant holds during progressive ramp if vanillaFade cannot be set to NONE
        controller.reset();
        StubInternalHandle<Object> lockedFade = new StubInternalHandle<>(EDhApiMcRenderingFadeMode.DOUBLE_PASS);
        lockedFade.allowOverride = false;
        StubConfigValue<Float> guardedOverdraw = new StubConfigValue<>(-1.0F);
        controller.sync(guardedOverdraw, lockedFade, EDhApiMcRenderingFadeMode.NONE, ditherFade, true, 0.25F, 7, 3);
        assertFalse(controller.isOverdrawAppliedByScme());
        assertNull(guardedOverdraw.getApiValue());
    }

    private static final class StubConfigValue<T> implements IDhApiConfigValue<T> {
        private final T trueValue;
        T apiValue = null;
        String lastDisplayName = null;
        int oneArgSetCalls = 0;
        int twoArgSetCalls = 0;
        int clearCalls = 0;

        StubConfigValue(T trueValue) {
            this.trueValue = trueValue;
        }

        @Override
        public T getValue() {
            return apiValue != null ? apiValue : trueValue;
        }

        @Override
        public T getTrueValue() {
            return trueValue;
        }

        @Override
        public T getApiValue() {
            return apiValue;
        }

        @Override
        @Deprecated
        public boolean setValue(T newValue) {
            oneArgSetCalls++;
            apiValue = newValue;
            return true;
        }

        @Override
        public boolean setValue(T newValue, String apiUserDisplayName) {
            twoArgSetCalls++;
            lastDisplayName = apiUserDisplayName;
            apiValue = newValue;
            return true;
        }

        @Override
        public boolean clearValue() {
            clearCalls++;
            apiValue = null;
            return true;
        }

        @Override
        public boolean getCanBeOverrodeByApi() {
            return true;
        }

        @Override
        public T getDefaultValue() {
            return null;
        }

        @Override
        public T getMaxValue() {
            return null;
        }

        @Override
        public T getMinValue() {
            return null;
        }

        @Override
        public void addChangeListener(Consumer<T> onValueChangeFunc) {
        }
    }

    @Test
    @DisplayName("Shader DH far override prevents near-LOD dithering while scaling smoothly during exit pushback")
    void testComputeShaderDhFarOverride() {
        assertEquals(-1.0F,
                DistantHorizonsCompat.computeShaderDhFarOverride(false, false, false, 0.0F, 272.0F),
                0.0001F, "Unlocked must not override DH shader far uniform");
        assertEquals(-1.0F,
                DistantHorizonsCompat.computeShaderDhFarOverride(true, true, false, 0.0F, 272.0F),
                0.0001F, "Locked with hidden DH LODs must not override DH shader far uniform");
        assertEquals(DistantHorizonsCompat.SHADER_DH_FAR_OVERRIDE_BLOCKS,
                DistantHorizonsCompat.computeShaderDhFarOverride(true, false, false, 0.0F, 272.0F),
                0.0001F, "Locked with visible DH LODs must clamp DH shader far to 1.0 block");

        assertEquals(DistantHorizonsCompat.SHADER_DH_FAR_OVERRIDE_BLOCKS,
                DistantHorizonsCompat.computeShaderDhFarOverride(false, false, true, 0.0F, 272.0F),
                0.0001F);
        assertEquals(136.0F,
                DistantHorizonsCompat.computeShaderDhFarOverride(false, false, true, 0.5F, 272.0F),
                0.0001F);
        assertEquals(231.2F,
                DistantHorizonsCompat.computeShaderDhFarOverride(false, false, true, 0.85F, 272.0F),
                0.01F);
    }

    @Test
    @DisplayName("ArenaBorderRenderer selects post-shader AFTER_LEVEL stage only when a shaderpack is active")
    void testBarrierTargetStageSelection() {
        assertFalse(ArenaBorderRenderer.shouldUsePostShaderStage(false));
        assertTrue(ArenaBorderRenderer.shouldUsePostShaderStage(true));
    }

    private static final class StubInternalHandle<T> implements DistantHorizonsBridge.DhInternalConfigHandle<T> {
        private final T trueValue;
        boolean allowOverride = true;
        T apiValue = null;
        String lastApiUser = null;
        int setCalls = 0;
        int silentSetCalls = 0;
        int clearCalls = 0;

        StubInternalHandle(T trueValue) {
            this.trueValue = trueValue;
        }

        @Override
        public boolean canOverrideByApi() {
            return allowOverride;
        }

        @Override
        public T getValue() {
            return (allowOverride && apiValue != null) ? apiValue : trueValue;
        }

        @Override
        public T getTrueValue() {
            return trueValue;
        }

        @Override
        public T getApiValue() {
            return apiValue;
        }

        @Override
        public boolean setApiValue(T value, String apiUser) {
            if (!allowOverride) {
                return false;
            }
            setCalls++;
            apiValue = value;
            lastApiUser = apiUser;
            return true;
        }

        @Override
        public boolean setApiValueSilent(T value, String apiUser) {
            if (!allowOverride) {
                return false;
            }
            silentSetCalls++;
            apiValue = value;
            lastApiUser = apiUser;
            return true;
        }

        @Override
        public boolean clearApiValue() {
            if (!allowOverride) {
                return false;
            }
            clearCalls++;
            apiValue = null;
            return true;
        }
    }
}
