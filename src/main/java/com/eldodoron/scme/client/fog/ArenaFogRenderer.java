package com.eldodoron.scme.client.fog;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.client.compat.AtmosphericsCompat;
import com.eldodoron.scme.client.compat.DistantHorizonsCompat;
import com.eldodoron.scme.client.shader.ScmeShaderIntegration;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.mojang.blaze3d.shaders.AbstractUniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;

import java.io.IOException;

/**
 * Renders world-space, arena-anchored shaped fog ({@code scme:arena_fog}) as a lightweight
 * depth-buffer post-process pass in {@code AFTER_TRANSLUCENT_BLOCKS}.
 * <p>
 * Unlike vanilla's camera-centered {@code FogShape.CYLINDER}, this pass reconstructs each
 * world pixel's horizontal offset from the arena center so straight edges, circular arcs,
 * diamonds, and corners stay uniformly fogged in the active biome / Atmospherics color
 * regardless of where the player stands.
 */
public final class ArenaFogRenderer {

    public static final ResourceLocation ARENA_FOG_SHADER_ID =
            ResourceLocation.fromNamespaceAndPath("scme", "arena_fog");

    private static final Matrix4f SCRATCH_VIEW_PROJ = new Matrix4f();

    private static volatile ShaderInstance arenaFogShader;
    private static volatile AbstractUniform uInvViewProjMat;
    private static volatile AbstractUniform uArenaCenterOffset;
    private static volatile AbstractUniform uArenaOuterRadius;
    private static volatile AbstractUniform uArenaShape;
    private static volatile AbstractUniform uFogBandWidth;
    private static volatile AbstractUniform uFogColor;
    private static volatile AbstractUniform uTransitionAlpha;

    private static int lastDepthTexId = -1;
    private static Integer cachedDepthTexIdBoxed = null;

    private static volatile boolean lastFrameRendered = false;
    private static volatile float lastBandWidth = 0.0F;
    private static volatile float lastOuterRadiusX = 0.0F;
    private static volatile float lastOuterRadiusZ = 0.0F;

    private ArenaFogRenderer() {
    }

    static void clearShaderReferences() {
        arenaFogShader = null;
        uInvViewProjMat = null;
        uArenaCenterOffset = null;
        uArenaOuterRadius = null;
        uArenaShape = null;
        uFogBandWidth = null;
        uFogColor = null;
        uTransitionAlpha = null;
        lastDepthTexId = -1;
        cachedDepthTexIdBoxed = null;
    }

    public static void onRegisterShaders(RegisterShadersEvent event) {
        clearShaderReferences();
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), ARENA_FOG_SHADER_ID, DefaultVertexFormat.POSITION),
                    shader -> {
                        arenaFogShader = shader;
                        uInvViewProjMat = shader.safeGetUniform("InvViewProjMat");
                        uArenaCenterOffset = shader.safeGetUniform("ArenaCenterOffset");
                        uArenaOuterRadius = shader.safeGetUniform("ArenaOuterRadius");
                        uArenaShape = shader.safeGetUniform("ArenaShape");
                        uFogBandWidth = shader.safeGetUniform("FogBandWidth");
                        uFogColor = shader.safeGetUniform("FogColor");
                        uTransitionAlpha = shader.safeGetUniform("TransitionAlpha");
                    }
            );
        } catch (IOException e) {
            clearShaderReferences();
            Scme.LOGGER.warn("[SCME] Failed to load arena_fog core shader; falling back to vanilla rim fog", e);
        }
    }

    public static int shapeToShaderCode(ArenaShape shape) {
        if (shape == null) {
            return 0;
        }
        return switch (shape) {
            case SQUARE -> 0;
            case CIRCLE -> 1;
            case DIAMOND -> 2;
            case RECTANGLE -> 3;
        };
    }

    public static float computeOuterFogRadiusBlocks(int trackRadiusChunks) {
        return Math.max(16.0F, trackRadiusChunks * 16.0F - 2.0F);
    }

    public static float computeFogBandWidthBlocks(
            ArenaZone zone,
            float preStart,
            float preEnd,
            boolean atmosphericsActive
    ) {
        float outerX = computeOuterFogRadiusBlocks(zone.chunkTrackingRadiusX());
        float outerZ = computeOuterFogRadiusBlocks(zone.chunkTrackingRadiusZ());
        float availableRim = Math.min(outerX - zone.exitRadiusBlocks(), outerZ - zone.exitRadiusBlocksZ());
        float maxBand = Math.max(24.0F, availableRim);
        if (atmosphericsActive
                && Float.isFinite(preStart)
                && Float.isFinite(preEnd)
                && preEnd > preStart
                && preStart >= -64.0F) {
            float modBand = preEnd - preStart;
            return Math.clamp(modBand * 1.25F, Math.min(24.0F, maxBand), maxBand);
        }
        return maxBand;
    }

    /**
     * Exact CPU mirror of {@code arena_fog.fsh} for deterministic unit verification.
     */
    public static float evaluateFogFactorCpu(
            ArenaShape shape,
            float dx,
            float dz,
            float outerX,
            float outerZ,
            float bandWidth,
            float transitionAlpha
    ) {
        if (transitionAlpha <= 0.001F) {
            return 0.0F;
        }
        float px = Math.abs(dx);
        float pz = Math.abs(dz);
        int code = shapeToShaderCode(shape);
        float distInward = switch (code) {
            case 1 -> outerX - (float) Math.hypot(px, pz);
            case 2 -> (outerX - (px + pz)) * 0.70710678F;
            case 3 -> Math.min(outerX - px, outerZ - pz);
            default -> outerX - Math.max(px, pz);
        };
        float t = Math.clamp(1.0F - (distInward / Math.max(bandWidth, 1.0F)), 0.0F, 1.0F);
        float factor = t * t * (3.0F - 2.0F * t) * transitionAlpha;
        return factor <= 0.002F ? 0.0F : factor;
    }

    public static boolean isArenaShapedBorderFogEnabled() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.ARENA_SHAPED_BORDER_FOG.get();
    }

    public static boolean shouldRenderArenaBorderFog(
            boolean expandFogEnabled,
            boolean shapedFogEnabled,
            boolean shaderAvailable,
            boolean shaderPackInUse,
            boolean yieldToAtmospherics,
            boolean dhKeepingLodsVisible
    ) {
        return expandFogEnabled
                && shapedFogEnabled
                && shaderAvailable
                && !shaderPackInUse
                && !yieldToAtmospherics
                && !dhKeepingLodsVisible;
    }

    public static boolean shouldSuppressVanillaTerrainFog() {
        boolean expandFog = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
        boolean dhKeepingLods = DistantHorizonsCompat.isLoaded()
                && !DistantHorizonsCompat.shouldSuppressDhLods();
        return shouldRenderArenaBorderFog(
                expandFog,
                isArenaShapedBorderFogEnabled(),
                arenaFogShader != null,
                ScmeShaderIntegration.isShaderPackInUse(),
                AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics(),
                dhKeepingLods
        );
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }
        lastFrameRendered = false;

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }

        ArenaZone zone = ClientArenaState.getActiveZone();
        ArenaZone transitionZone = (zone != null)
                ? zone
                : (ClientArenaState.isUnlockTransitionActive() ? ClientArenaState.getLastUnlockedZone() : null);
        if (transitionZone == null || !shouldSuppressVanillaTerrainFog()) {
            return;
        }

        Camera camera = event.getCamera();
        if (camera.getFluidInCamera() != FogType.NONE) {
            return;
        }
        Entity entity = camera.getEntity();
        if (entity instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS))) {
            return;
        }

        float partialTick = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float transitionAlpha;
        if (zone == null && ClientArenaState.isUnlockTransitionActive()) {
            transitionAlpha = 1.0F - ClientArenaState.getUnlockTransitionProgress(partialTick);
        } else if (zone != null && ClientArenaState.isLockTransitionActive()) {
            transitionAlpha = ClientArenaState.getLockTransitionProgress(partialTick);
        } else {
            transitionAlpha = 1.0F;
        }
        if (transitionAlpha <= 0.001F) {
            return;
        }

        int depthTexId = mc.getMainRenderTarget().getDepthTextureId();
        if (depthTexId <= 0) {
            return;
        }
        if (depthTexId != lastDepthTexId || cachedDepthTexIdBoxed == null) {
            lastDepthTexId = depthTexId;
            cachedDepthTexIdBoxed = Integer.valueOf(depthTexId);
        }

        SCRATCH_VIEW_PROJ.set(event.getProjectionMatrix()).mul(event.getModelViewMatrix());
        if (Math.abs(SCRATCH_VIEW_PROJ.determinant()) < 1e-8F) {
            return;
        }
        SCRATCH_VIEW_PROJ.invert();

        Vec3 camPos = camera.getPosition();
        float offsetX = (float) (transitionZone.centerBlockX() - camPos.x);
        float offsetZ = (float) (transitionZone.centerBlockZ() - camPos.z);
        float outerX = computeOuterFogRadiusBlocks(transitionZone.chunkTrackingRadiusX());
        float outerZ = computeOuterFogRadiusBlocks(transitionZone.chunkTrackingRadiusZ());
        float bandWidth = computeFogBandWidthBlocks(
                transitionZone,
                AtmosphericsCompat.getLastPreFogStart(),
                AtmosphericsCompat.getLastPreFogEnd(),
                AtmosphericsCompat.isAtmosphericsActive()
        );

        float[] fogColor = RenderSystem.getShaderFogColor();
        float r = (fogColor != null && fogColor.length >= 3) ? fogColor[0] : 0.7F;
        float g = (fogColor != null && fogColor.length >= 3) ? fogColor[1] : 0.8F;
        float b = (fogColor != null && fogColor.length >= 3) ? fogColor[2] : 1.0F;

        ShaderInstance shader = arenaFogShader;
        AbstractUniform invMat = uInvViewProjMat;
        AbstractUniform centerUniform = uArenaCenterOffset;
        AbstractUniform outerUniform = uArenaOuterRadius;
        AbstractUniform shapeUniform = uArenaShape;
        AbstractUniform bandUniform = uFogBandWidth;
        AbstractUniform colorUniform = uFogColor;
        AbstractUniform alphaUniform = uTransitionAlpha;
        if (shader == null || invMat == null || centerUniform == null || outerUniform == null
                || shapeUniform == null || bandUniform == null || colorUniform == null || alphaUniform == null) {
            return;
        }

        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        try {
            shader.setSampler("DepthSampler", cachedDepthTexIdBoxed);
            invMat.set(SCRATCH_VIEW_PROJ);
            centerUniform.set(offsetX, offsetZ);
            outerUniform.set(outerX, outerZ);
            shapeUniform.set(shapeToShaderCode(transitionZone.shape()));
            bandUniform.set(bandWidth);
            colorUniform.set(r, g, b, 1.0F);
            alphaUniform.set(transitionAlpha);

            RenderSystem.setShader(() -> shader);
            BufferBuilder buffer = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            buffer.addVertex(-1.0F, -1.0F, 0.0F);
            buffer.addVertex( 1.0F, -1.0F, 0.0F);
            buffer.addVertex( 1.0F,  1.0F, 0.0F);
            buffer.addVertex(-1.0F,  1.0F, 0.0F);
            BufferUploader.drawWithShader(buffer.buildOrThrow());

            lastFrameRendered = true;
            lastBandWidth = bandWidth;
            lastOuterRadiusX = outerX;
            lastOuterRadiusZ = outerZ;
        } finally {
            RenderSystem.enableCull();
            RenderSystem.depthMask(true);
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        }
    }

    public static boolean wasLastFrameRendered() {
        return lastFrameRendered;
    }

    public static float getLastBandWidth() {
        return lastBandWidth;
    }

    public static float getLastOuterRadiusX() {
        return lastOuterRadiusX;
    }

    public static float getLastOuterRadiusZ() {
        return lastOuterRadiusZ;
    }

    public static void clearState() {
        lastFrameRendered = false;
        lastBandWidth = 0.0F;
        lastOuterRadiusX = 0.0F;
        lastOuterRadiusZ = 0.0F;
    }
}
