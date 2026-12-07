package com.eldodoron.Scme.client.compat;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.client.ClientArenaState;
import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfig;
import com.seibel.distanthorizons.api.interfaces.config.IDhApiConfigValue;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiFogConfig;
import com.seibel.distanthorizons.api.interfaces.config.client.IDhApiGraphicsConfig;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiAfterDhInitEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiAfterRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeDeferredRenderEvent;
import com.seibel.distanthorizons.api.methods.events.abstractEvents.DhApiBeforeRenderEvent;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiCancelableEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiEventParam;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * Isolated Distant Horizons API bridge.
 * <p>
 * References only DH API 1.0–4.0 symbols directly so it loads safely across DH API 2.x–7.x+.
 * API 7.0+ hooks live separately in {@link DistantHorizonsApi7Hooks}, and newer/internal quality
 * config entries are resolved lazily via cached reflection.
 */
final class DistantHorizonsBridge {

    static final VanillaFogOverrideController VANILLA_FOG_CONTROLLER = new VanillaFogOverrideController();
    static final RenderingEnabledOverrideController RENDERING_ENABLED_CONTROLLER = new RenderingEnabledOverrideController();
    static final ArenaVisibleLodOverrideController VISIBLE_LOD_CONTROLLER = new ArenaVisibleLodOverrideController();

    private DistantHorizonsBridge() {
    }

    static void register() {
        int major = DhApi.getApiMajorVersion();
        int minor = DhApi.getApiMinorVersion();
        int patch = DhApi.getApiPatchVersion();
        DistantHorizonsCompat.setApiVersion(major + "." + minor + "." + patch);

        DhApi.events.bind(DhApiBeforeRenderEvent.class, createBeforeRenderHandler());

        try {
            DhApi.events.bind(DhApiBeforeDeferredRenderEvent.class, createBeforeDeferredRenderHandler());
        } catch (Throwable t) {
            Scme.LOGGER.debug("[SCME] Deferred render hook not bound for DH API", t);
        }

        try {
            DhApi.events.bind(DhApiAfterRenderEvent.class, createAfterRenderHandler());
        } catch (Throwable t) {
            Scme.LOGGER.debug("[SCME] After render hook not bound for DH API", t);
        }

        DhApi.events.bind(DhApiAfterDhInitEvent.class, new DhApiAfterDhInitEvent() {
            @Override
            public void afterDistantHorizonsInit(DhApiEventParam<Void> input) {
                DistantHorizonsCompat.markApiReady(true);
                syncAllOverrides(
                        DistantHorizonsCompat.shouldSuppressDhLods(),
                        DistantHorizonsCompat.shouldAdjustVisibleDhLods(),
                        ClientArenaState.isActive() ? 0.0F : DistantHorizonsCompat.getExitPushbackTargetOverdraw()
                );
            }
        });

        if (DhApi.Delayed.configs != null) {
            DistantHorizonsCompat.markApiReady(true);
            syncAllOverrides(
                    DistantHorizonsCompat.shouldSuppressDhLods(),
                    DistantHorizonsCompat.shouldAdjustVisibleDhLods(),
                    ClientArenaState.isActive() ? 0.0F : DistantHorizonsCompat.getExitPushbackTargetOverdraw()
            );
        }

        if (major >= 7) {
            try {
                DistantHorizonsApi7Hooks.registerFogObserver();
            } catch (Throwable t) {
                Scme.LOGGER.debug("[SCME] Skipping DH API 7+ fog observer", t);
            }
        }

        Scme.LOGGER.info("[SCME] Enabled Distant Horizons compatibility (API v{}.{}.{}).", major, minor, patch);
    }

    static DhApiBeforeRenderEvent createBeforeRenderHandler() {
        return new DhApiBeforeRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
                boolean suppress = DistantHorizonsCompat.shouldSuppressDhLods();
                DistantHorizonsCompat.recordLodFrameCanceled(suppress);
                if (suppress) {
                    event.cancelEvent();
                }
            }
        };
    }

    static DhApiBeforeDeferredRenderEvent createBeforeDeferredRenderHandler() {
        return new DhApiBeforeDeferredRenderEvent() {
            @Override
            public void beforeRender(DhApiCancelableEventParam<DhApiRenderParam> event) {
                if (DistantHorizonsCompat.shouldSuppressDhLods()) {
                    DistantHorizonsCompat.recordLodFrameCanceled(true);
                    event.cancelEvent();
                }
            }
        };
    }

    static DhApiAfterRenderEvent createAfterRenderHandler() {
        return new DhApiAfterRenderEvent() {
            @Override
            public void afterRender(DhApiEventParam<Void> input) {
                if (DistantHorizonsCompat.shouldAdjustVisibleDhLods()) {
                    VISIBLE_LOD_CONTROLLER.reassertVanillaFadeAfterRender(
                            ReflectiveDhQualityConfig.getVanillaFadeHandle(),
                            ReflectiveDhQualityConfig.getVanillaFadeNoneValue()
                    );
                }
            }
        };
    }

    static void syncVanillaFogOverride(boolean shouldRestoreVanillaFog) {
        syncAllOverrides(shouldRestoreVanillaFog, false, 0.0F);
    }

    static void syncAllOverrides(boolean shouldSuppressLods, boolean shouldAdjustVisibleLods) {
        syncAllOverrides(shouldSuppressLods, shouldAdjustVisibleLods, 0.0F);
    }

    @SuppressWarnings("deprecation")
    static void syncAllOverrides(
            boolean shouldSuppressLods,
            boolean shouldAdjustVisibleLods,
            float desiredOverdraw
    ) {
        IDhApiConfig configs = DhApi.Delayed.configs;
        if (configs == null) {
            return;
        }
        DistantHorizonsCompat.markApiReady(true);

        IDhApiGraphicsConfig graphicsCfg = configs.graphics();
        IDhApiFogConfig fogCfg = graphicsCfg.fog();
        IDhApiConfigValue<Boolean> vanillaFogCfg;
        boolean inverted;
        int major = DhApi.getApiMajorVersion();
        int minor = DhApi.getApiMinorVersion();

        if (major >= 4) {
            try {
                vanillaFogCfg = fogCfg.enableVanillaFog();
                inverted = false;
            } catch (NoSuchMethodError e) {
                vanillaFogCfg = fogCfg.disableVanillaFog();
                inverted = true;
            }
        } else {
            vanillaFogCfg = fogCfg.disableVanillaFog();
            inverted = true;
        }

        IDhApiConfigValue<Boolean> renderingEnabledCfg = null;
        try {
            renderingEnabledCfg = graphicsCfg.renderingEnabled();
        } catch (Throwable ignored) {
        }

        IDhApiConfigValue<Float> overdrawCfg = null;
        try {
            overdrawCfg = graphicsCfg.overdrawPreventionRadius();
        } catch (Throwable ignored) {
        }

        DhInternalConfigHandle<Object> vanillaFadeHandle = ReflectiveDhQualityConfig.getVanillaFadeHandle();
        Object vanillaFadeNoneValue = ReflectiveDhQualityConfig.getVanillaFadeNoneValue();
        DhInternalConfigHandle<Boolean> ditherFadeHandle = ReflectiveDhQualityConfig.getDitherFadeHandle();

        if (shouldSuppressLods) {
            // Clear visible-LOD overrides before turning off rendering
            VISIBLE_LOD_CONTROLLER.sync(
                    overdrawCfg, vanillaFadeHandle, vanillaFadeNoneValue, ditherFadeHandle,
                    false, 0.0F, major, minor
            );
            RENDERING_ENABLED_CONTROLLER.sync(renderingEnabledCfg, true, major, minor);
            VANILLA_FOG_CONTROLLER.sync(vanillaFogCfg, inverted, true, major, minor);
        } else {
            // Restore rendering and vanilla fog overrides before applying visible-LOD adjustments
            RENDERING_ENABLED_CONTROLLER.sync(renderingEnabledCfg, false, major, minor);
            VANILLA_FOG_CONTROLLER.sync(vanillaFogCfg, inverted, false, major, minor);
            VISIBLE_LOD_CONTROLLER.sync(
                    overdrawCfg, vanillaFadeHandle, vanillaFadeNoneValue, ditherFadeHandle,
                    shouldAdjustVisibleLods, desiredOverdraw, major, minor
            );
        }

        DistantHorizonsCompat.recordVanillaFogState(
                VANILLA_FOG_CONTROLLER.isLastDhDisablingVanillaFog(),
                VANILLA_FOG_CONTROLLER.isAppliedByScme()
        );
        DistantHorizonsCompat.recordOverrideStates(
                RENDERING_ENABLED_CONTROLLER.isAppliedByScme(),
                VISIBLE_LOD_CONTROLLER.isOverdrawAppliedByScme(),
                VISIBLE_LOD_CONTROLLER.isVanillaFadeAppliedByScme(),
                VISIBLE_LOD_CONTROLLER.isDitherFadeAppliedByScme()
        );
    }

    @SuppressWarnings("deprecation")
    static <T> boolean setApiValueVersionSafe(
            IDhApiConfigValue<T> cfg,
            T desired,
            int apiMajor,
            int apiMinor
    ) {
        if (apiMajor > 7 || (apiMajor == 7 && apiMinor >= 2)) {
            try {
                return cfg.setValue(desired, "SCME");
            } catch (NoSuchMethodError ignored) {
                return cfg.setValue(desired);
            }
        }
        return cfg.setValue(desired);
    }

    interface DhInternalConfigHandle<T> {
        boolean canOverrideByApi();

        T getValue();

        T getTrueValue();

        T getApiValue();

        boolean setApiValue(T value, String apiUser);

        default boolean setApiValueSilent(T value, String apiUser) {
            return setApiValue(value, apiUser);
        }

        boolean clearApiValue();
    }

    /**
     * Lazy, one-time cached reflection bridge for DH quality config entries not exposed in public API.
     */
    private static final class ReflectiveDhQualityConfig {

        private static volatile boolean resolved = false;
        private static Object cachedVanillaFadeNoneValue;
        private static DhInternalConfigHandle<Object> cachedVanillaFadeHandle;
        private static DhInternalConfigHandle<Boolean> cachedDitherFadeHandle;

        private static Method mGetAllowApiOverride;
        private static Method mGet;
        private static Method mGetTrueValue;
        private static Method mGetApiValue;
        private static Method mSetApiValueTwoArg;
        private static Method mSetApiValueOneArg;
        private static Method mSetApiValueSilentTwoArg;

        private static void ensureResolved() {
            if (resolved) {
                return;
            }
            synchronized (ReflectiveDhQualityConfig.class) {
                if (resolved) {
                    return;
                }
                try {
                    Class<?> qualityClass = Class.forName(
                            "com.seibel.distanthorizons.core.config.Config$Client$Advanced$Graphics$Quality"
                    );
                    Class<?> configEntryClass = Class.forName(
                            "com.seibel.distanthorizons.core.config.types.ConfigEntry"
                    );
                    mGetAllowApiOverride = configEntryClass.getMethod("getAllowApiOverride");
                    mGet = configEntryClass.getMethod("get");
                    mGetTrueValue = configEntryClass.getMethod("getTrueValue");
                    mGetApiValue = configEntryClass.getMethod("getApiValue");

                    try {
                        mSetApiValueTwoArg = configEntryClass.getMethod("setApiValue", Object.class, String.class);
                    } catch (NoSuchMethodException ignored) {
                        mSetApiValueOneArg = configEntryClass.getMethod("setApiValue", Object.class);
                    }

                    try {
                        mSetApiValueSilentTwoArg = configEntryClass.getMethod(
                                "setApiValueWithoutFiringEvents", Object.class, String.class
                        );
                    } catch (NoSuchMethodException ignored) {
                    }

                    @SuppressWarnings({"unchecked", "rawtypes"})
                    Class<? extends Enum> fadeEnumClass = (Class<? extends Enum>) Class.forName(
                            "com.seibel.distanthorizons.api.enums.config.EDhApiMcRenderingFadeMode"
                    );
                    @SuppressWarnings("unchecked")
                    Object noneConst = Enum.valueOf(fadeEnumClass, "NONE");

                    Field fVanillaFade = qualityClass.getField("vanillaFadeMode");
                    Object vanillaFadeEntry = fVanillaFade.get(null);
                    if (vanillaFadeEntry != null && noneConst != null) {
                        cachedVanillaFadeNoneValue = noneConst;
                        cachedVanillaFadeHandle = new ReflectiveConfigEntryHandle<>(vanillaFadeEntry);
                    }

                    try {
                        Field fDitherFade = qualityClass.getField("ditherDhFade");
                        Object ditherFadeEntry = fDitherFade.get(null);
                        if (ditherFadeEntry != null) {
                            cachedDitherFadeHandle = new ReflectiveConfigEntryHandle<>(ditherFadeEntry);
                        }
                    } catch (Throwable ignored) {
                    }
                } catch (Throwable t) {
                    Scme.LOGGER.debug("[SCME] DH internal quality config entries unavailable on this DH version", t);
                } finally {
                    resolved = true;
                }
            }
        }

        static DhInternalConfigHandle<Object> getVanillaFadeHandle() {
            ensureResolved();
            return cachedVanillaFadeHandle;
        }

        static Object getVanillaFadeNoneValue() {
            ensureResolved();
            return cachedVanillaFadeNoneValue;
        }

        static DhInternalConfigHandle<Boolean> getDitherFadeHandle() {
            ensureResolved();
            return cachedDitherFadeHandle;
        }

        private static final class ReflectiveConfigEntryHandle<T> implements DhInternalConfigHandle<T> {
            private final Object entry;

            private ReflectiveConfigEntryHandle(Object entry) {
                this.entry = entry;
            }

            @Override
            public boolean canOverrideByApi() {
                try {
                    return Boolean.TRUE.equals(mGetAllowApiOverride.invoke(entry));
                } catch (Throwable t) {
                    return false;
                }
            }

            @Override
            @SuppressWarnings("unchecked")
            public T getValue() {
                try {
                    return (T) mGet.invoke(entry);
                } catch (Throwable t) {
                    return null;
                }
            }

            @Override
            @SuppressWarnings("unchecked")
            public T getTrueValue() {
                try {
                    return (T) mGetTrueValue.invoke(entry);
                } catch (Throwable t) {
                    return null;
                }
            }

            @Override
            @SuppressWarnings("unchecked")
            public T getApiValue() {
                try {
                    return (T) mGetApiValue.invoke(entry);
                } catch (Throwable t) {
                    return null;
                }
            }

            @Override
            public boolean setApiValue(T value, String apiUser) {
                try {
                    if (mSetApiValueTwoArg != null) {
                        mSetApiValueTwoArg.invoke(entry, value, apiUser);
                        return true;
                    }
                    if (mSetApiValueOneArg != null) {
                        mSetApiValueOneArg.invoke(entry, value);
                        return true;
                    }
                } catch (Throwable ignored) {
                }
                return false;
            }

            @Override
            public boolean setApiValueSilent(T value, String apiUser) {
                try {
                    if (mSetApiValueSilentTwoArg != null) {
                        mSetApiValueSilentTwoArg.invoke(entry, value, apiUser);
                        return true;
                    }
                } catch (Throwable ignored) {
                }
                return setApiValue(value, apiUser);
            }

            @Override
            public boolean clearApiValue() {
                return setApiValue(null, null);
            }
        }
    }

    /**
     * Tracks SCME's temporary override on DH's vanilla-fog config without clobbering user settings
     * or third-party API overrides.
     */
    static final class VanillaFogOverrideController {

        private boolean appliedByScme = false;
        private boolean lastDhDisablingVanillaFog = false;

        synchronized void sync(
                IDhApiConfigValue<Boolean> cfg,
                boolean invertedLegacyFlag,
                boolean shouldRestoreVanillaFog,
                int apiMajor,
                int apiMinor
        ) {
            if (cfg == null) {
                lastDhDisablingVanillaFog = false;
                return;
            }

            Boolean baseline = appliedByScme ? cfg.getTrueValue() : cfg.getValue();
            boolean dhDisables = baseline != null && (invertedLegacyFlag ? baseline : !baseline);
            lastDhDisablingVanillaFog = dhDisables;

            if (shouldRestoreVanillaFog) {
                if (!appliedByScme && dhDisables && cfg.getCanBeOverrodeByApi() && cfg.getApiValue() == null) {
                    Boolean desired = invertedLegacyFlag ? Boolean.FALSE : Boolean.TRUE;
                    if (setApiValueVersionSafe(cfg, desired, apiMajor, apiMinor)) {
                        appliedByScme = true;
                    }
                }
            } else if (appliedByScme) {
                cfg.clearValue();
                appliedByScme = false;
            }
        }

        boolean isAppliedByScme() {
            return appliedByScme;
        }

        boolean isLastDhDisablingVanillaFog() {
            return lastDhDisablingVanillaFog;
        }

        synchronized void reset() {
            appliedByScme = false;
            lastDhDisablingVanillaFog = false;
        }
    }

    /**
     * Tracks SCME's temporary override on DH's {@code renderingEnabled()} config while
     * {@code hide_distant_horizons_lods_in_arena} is active, suppressing both LOD draws and
     * DH's vanilla fade post-processing pass so stale LOD textures cannot bleed onto arena fog.
     */
    static final class RenderingEnabledOverrideController {

        private boolean appliedByScme = false;

        synchronized void sync(
                IDhApiConfigValue<Boolean> cfg,
                boolean shouldDisableRendering,
                int apiMajor,
                int apiMinor
        ) {
            if (cfg == null) {
                return;
            }

            Boolean baseline = appliedByScme ? cfg.getTrueValue() : cfg.getValue();

            if (shouldDisableRendering) {
                if (!appliedByScme
                        && Boolean.TRUE.equals(baseline)
                        && cfg.getCanBeOverrodeByApi()
                        && cfg.getApiValue() == null) {
                    if (setApiValueVersionSafe(cfg, Boolean.FALSE, apiMajor, apiMinor)) {
                        appliedByScme = true;
                    }
                }
            } else if (appliedByScme) {
                cfg.clearValue();
                appliedByScme = false;
            }
        }

        boolean isAppliedByScme() {
            return appliedByScme;
        }

        synchronized void reset() {
            appliedByScme = false;
        }
    }

    /**
     * Tracks SCME's temporary overrides when DH LODs remain visible inside an arena, preventing
     * DH's near-LOD dither and vanilla-chunk fade from carving transparent borders around arena rims.
     */
    static final class ArenaVisibleLodOverrideController {

        private static final float ZERO_OVERDRAW_EPSILON = 1e-4F;
        private static final float OVERDRAW_STEP_EPSILON = 0.02F;

        private volatile boolean vanillaFadeAppliedByScme = false;
        private boolean overdrawAppliedByScme = false;
        private boolean ditherFadeAppliedByScme = false;
        private float lastAppliedOverdraw = Float.NaN;

        synchronized void sync(
                IDhApiConfigValue<Float> overdrawCfg,
                DhInternalConfigHandle<Object> vanillaFadeHandle,
                Object vanillaFadeNoneValue,
                DhInternalConfigHandle<Boolean> ditherFadeHandle,
                boolean shouldAdjustVisibleLods,
                int apiMajor,
                int apiMinor
        ) {
            sync(overdrawCfg, vanillaFadeHandle, vanillaFadeNoneValue, ditherFadeHandle,
                    shouldAdjustVisibleLods, 0.0F, apiMajor, apiMinor);
        }

        synchronized void sync(
                IDhApiConfigValue<Float> overdrawCfg,
                DhInternalConfigHandle<Object> vanillaFadeHandle,
                Object vanillaFadeNoneValue,
                DhInternalConfigHandle<Boolean> ditherFadeHandle,
                boolean shouldAdjustVisibleLods,
                float desiredOverdraw,
                int apiMajor,
                int apiMinor
        ) {
            if (shouldAdjustVisibleLods) {
                // 1. Vanilla Fade -> NONE (re-assert if DH's IgnoredDimensionCsvHandler cleared apiValue between ticks)
                if (vanillaFadeHandle != null && vanillaFadeNoneValue != null) {
                    Object baselineFade = vanillaFadeAppliedByScme
                            ? vanillaFadeHandle.getTrueValue()
                            : vanillaFadeHandle.getValue();
                    if (vanillaFadeAppliedByScme && vanillaFadeHandle.getApiValue() == null) {
                        if (vanillaFadeHandle.canOverrideByApi()) {
                            vanillaFadeHandle.setApiValueSilent(vanillaFadeNoneValue, "SCME");
                        }
                    } else if (!vanillaFadeAppliedByScme
                            && !vanillaFadeNoneValue.equals(baselineFade)
                            && vanillaFadeHandle.canOverrideByApi()
                            && vanillaFadeHandle.getApiValue() == null) {
                        if (vanillaFadeHandle.setApiValueSilent(vanillaFadeNoneValue, "SCME")) {
                            vanillaFadeAppliedByScme = true;
                        }
                    }
                }

                // 2. Safety invariant: ONLY lower overdrawPreventionRadius if vanillaFadeMode is confirmed NONE
                boolean vanillaFadeConfirmedNone = vanillaFadeHandle != null
                        && vanillaFadeNoneValue != null
                        && vanillaFadeNoneValue.equals(vanillaFadeHandle.getValue());

                if (overdrawCfg != null && vanillaFadeConfirmedNone) {
                    float clampedDesired = Math.clamp(desiredOverdraw, 0.0F, 1.0F);
                    Float baselineOverdraw = overdrawAppliedByScme
                            ? overdrawCfg.getTrueValue()
                            : overdrawCfg.getValue();
                    float effectiveTarget = (baselineOverdraw != null && baselineOverdraw >= 0.0F)
                            ? Math.min(clampedDesired, baselineOverdraw)
                            : clampedDesired;

                    if (baselineOverdraw != null
                            && baselineOverdraw >= 0.0F
                            && Math.abs(effectiveTarget - baselineOverdraw) <= ZERO_OVERDRAW_EPSILON) {
                        if (overdrawAppliedByScme) {
                            overdrawCfg.clearValue();
                            overdrawAppliedByScme = false;
                            lastAppliedOverdraw = Float.NaN;
                        }
                    } else if (!overdrawAppliedByScme) {
                        if (overdrawCfg.getCanBeOverrodeByApi() && overdrawCfg.getApiValue() == null) {
                            if (setApiValueVersionSafe(overdrawCfg, effectiveTarget, apiMajor, apiMinor)) {
                                overdrawAppliedByScme = true;
                                lastAppliedOverdraw = effectiveTarget;
                            }
                        }
                    } else if (Float.isNaN(lastAppliedOverdraw)
                            || Math.abs(effectiveTarget - lastAppliedOverdraw) >= OVERDRAW_STEP_EPSILON
                            || (effectiveTarget == 0.0F && lastAppliedOverdraw != 0.0F)) {
                        if (setApiValueVersionSafe(overdrawCfg, effectiveTarget, apiMajor, apiMinor)) {
                            lastAppliedOverdraw = effectiveTarget;
                        }
                    }
                } else if (overdrawAppliedByScme && overdrawCfg != null) {
                    overdrawCfg.clearValue();
                    overdrawAppliedByScme = false;
                    lastAppliedOverdraw = Float.NaN;
                }

                // 3. Dither Near-LOD Fade -> FALSE
                if (ditherFadeHandle != null) {
                    Boolean baselineDither = ditherFadeAppliedByScme
                            ? ditherFadeHandle.getTrueValue()
                            : ditherFadeHandle.getValue();
                    if (!ditherFadeAppliedByScme
                            && Boolean.TRUE.equals(baselineDither)
                            && ditherFadeHandle.canOverrideByApi()
                            && ditherFadeHandle.getApiValue() == null) {
                        if (ditherFadeHandle.setApiValue(Boolean.FALSE, "SCME")) {
                            ditherFadeAppliedByScme = true;
                        }
                    }
                }
            } else {
                if (overdrawAppliedByScme && overdrawCfg != null) {
                    overdrawCfg.clearValue();
                    overdrawAppliedByScme = false;
                }
                lastAppliedOverdraw = Float.NaN;
                if (vanillaFadeAppliedByScme && vanillaFadeHandle != null) {
                    vanillaFadeHandle.clearApiValue();
                    vanillaFadeAppliedByScme = false;
                }
                if (ditherFadeAppliedByScme && ditherFadeHandle != null) {
                    ditherFadeHandle.clearApiValue();
                    ditherFadeAppliedByScme = false;
                }
            }
        }

        /**
         * Fast, allocation-free render-thread re-assertion fired in {@link DhApiAfterRenderEvent}
         * (strictly after DH's {@code IgnoredDimensionCsvHandler} and strictly before DH's
         * {@code renderFadeOpaque}/{@code renderFadeTransparent} passes).
         */
        void reassertVanillaFadeAfterRender(
                DhInternalConfigHandle<Object> vanillaFadeHandle,
                Object vanillaFadeNoneValue
        ) {
            if (!vanillaFadeAppliedByScme || vanillaFadeHandle == null || vanillaFadeNoneValue == null) {
                return;
            }
            if (vanillaFadeHandle.getApiValue() == null && vanillaFadeHandle.canOverrideByApi()) {
                vanillaFadeHandle.setApiValueSilent(vanillaFadeNoneValue, "SCME");
            }
        }

        boolean isOverdrawAppliedByScme() {
            return overdrawAppliedByScme;
        }

        boolean isVanillaFadeAppliedByScme() {
            return vanillaFadeAppliedByScme;
        }

        boolean isDitherFadeAppliedByScme() {
            return ditherFadeAppliedByScme;
        }

        synchronized void reset() {
            vanillaFadeAppliedByScme = false;
            overdrawAppliedByScme = false;
            ditherFadeAppliedByScme = false;
            lastAppliedOverdraw = Float.NaN;
        }
    }
}
