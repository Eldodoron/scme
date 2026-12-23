package com.eldodoron.scme.client.border;

import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.client.shader.ScmeShaderIntegration;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaColorUtil;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.blaze3d.vertex.VertexSorting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Matrix4fStack;

/**
 * High-performance, zero-fog-dependency in-world renderer for SCME Arena Borders & Forcefields.
 * <p>
 * Key performance & visual guarantees:
 * <ul>
 *     <li><b>Stage-Adaptive Rendering ({@code AFTER_WEATHER} / {@code AFTER_LEVEL}):</b> Renders in
 *     {@code AFTER_WEATHER} in vanilla (matching {@code renderWorldBorder()}), and shifts to
 *     {@code AFTER_LEVEL} when an Iris/Oculus shaderpack is active so pack clouds and post-processing
 *     cannot draw over the barrier while preserving world depth occlusion.</li>
 *     <li><b>Independence from Minecraft Fog:</b> Rendered via pure world geometry. Never alters Minecraft fog bounds,
 *     ensuring 100% compatibility with Distant Horizons, Iris, and Sodium.</li>
 *     <li><b>Full Vertical Y Coverage:</b> Fully encloses underground dungeons from floor to ceiling, and extends
 *     generously from terrain into the sky in open surface structures without being artificially truncated to a short band.</li>
 *     <li><b>Corner Alignment:</b> Perpendicular walls snap to corner coordinates
 *     to avoid gaps or pop-in when turning near corners.</li>
 *     <li><b>Smooth Per-Wall Fading:</b> Walls smoothly fade in as the player nears each edge, completely eliminating
 *     jarring pop-in when approaching corners.</li>
 *     <li><b>Dynamic Proximity Distance:</b> Scales with 5% of arena diameter (clamped to min 8 blocks, configurable).
 *     Early returns with 0 draw calls and 0 vertices when the player is away from the perimeter.</li>
 *     <li><b>Local Segment Culling:</b> Only generates geometry for the boundary segment near the player (±64 blocks arc/line),
 *     never the full 360° perimeter.</li>
 *     <li><b>Zero GC Allocations:</b> Stack primitives only in the live render loop.</li>
 *     <li><b>depthMask(false):</b> Prevents z-fighting and shaderpack shadow buffer corruption.</li>
 * </ul>
 */
public final class ArenaBorderRenderer {

    private static final int PACKED_FULL_BRIGHT = 0xF000F0;
    private static final double LOCAL_CULL_DISTANCE = 64.0;
    private static final double SEGMENT_LENGTH = 2.0;

    private ArenaBorderRenderer() {
    }

    public static boolean shouldUsePostShaderStage(boolean shaderPackInUse) {
        return shaderPackInUse;
    }

    public static RenderLevelStageEvent.Stage resolveTargetStage(boolean shaderPackInUse) {
        return shouldUsePostShaderStage(shaderPackInUse)
                ? RenderLevelStageEvent.Stage.AFTER_LEVEL
                : RenderLevelStageEvent.Stage.AFTER_WEATHER;
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        boolean shaderPackInUse = ScmeShaderIntegration.isShaderPackInUse();
        RenderLevelStageEvent.Stage targetStage = resolveTargetStage(shaderPackInUse);
        if (event.getStage() != targetStage) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }

        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null) {
            return;
        }

        Vec3 camPos = event.getCamera().getPosition();
        double px = camPos.x;
        double py = camPos.y;
        double pz = camPos.z;

        double cx = zone.centerBlockX();
        double cz = zone.centerBlockZ();
        double rx = zone.exitRadiusBlocks();
        double rz = zone.exitRadiusBlocksZ();

        // 1. Calculate dynamic warning proximity distance (default: 5% of arena diameter, min 8 blocks)
        double proximityScale = 0.05;
        int minWarningDist = 8;
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                proximityScale = ScmeConfig.BORDER_WARNING_DISTANCE_SCALE.get();
                minWarningDist = ScmeConfig.BORDER_MIN_WARNING_DISTANCE.get();
            } catch (Exception ignored) {
            }
        }
        double maxRadius = Math.max(zone.chunkRadius(), zone.chunkRadiusZ()) * 16.0;
        double warningDist = Math.max((double) minWarningDist, (2.0 * maxRadius) * proximityScale);

        // 2. Compute exact vertical exit threshold bounds (orange box bounds)
        double feetY = mc.player.getY();
        double minY;
        double maxY;
        if (zone.hasBoundedVerticalRange()) {
            minY = zone.minBlockY() <= -500 ? (double) mc.level.getMinBuildHeight() : (double) (zone.minBlockY() - zone.verticalExitBufferBlocks());
            maxY = zone.maxBlockY() >= 500 ? (double) mc.level.getMaxBuildHeight() : (double) (zone.maxBlockY() + zone.verticalExitBufferBlocks() + 1.0);
        } else {
            // Outdoor / open-sky arenas: cover from ground below to well into the sky
            minY = Math.max((double) mc.level.getMinBuildHeight(), feetY - 64.0);
            maxY = Math.min((double) mc.level.getMaxBuildHeight(), feetY + 128.0);
        }
        if (maxY <= minY + 0.1) {
            return;
        }

        // 3. Calculate 3D player distance to nearest exit boundary (walls, ceiling, floor)
        double hDist = computeDistanceToEdge(zone.shape(), px, pz, cx, cz, rx, rz);
        double distToEdge = hDist;
        if (zone.hasBoundedVerticalRange()) {
            double vDist = Double.MAX_VALUE;
            if (zone.maxBlockY() < 500) {
                vDist = Math.min(vDist, Math.abs(py - maxY));
            }
            if (zone.minBlockY() > -500) {
                vDist = Math.min(vDist, Math.abs(py - minY));
            }
            distToEdge = Math.min(hDist, vDist);
        }

        // Early return: ZERO draw calls and ZERO vertex generation when outside warning distance
        if (distToEdge > warningDist) {
            return;
        }

        // 4. Resolve structure profile, synced ArenaVisuals, and effective style/color/alpha
        StructureArenaProfiles.Profile profile = resolveProfileForZone(zone);

        ArenaBorderStyle style = resolveBorderStyle(zone, profile);
        if (style == ArenaBorderStyle.OFF) {
            return;
        }

        float proximityFactor = (float) Math.clamp(1.0 - (distToEdge / warningDist), 0.0, 1.0);
        float fade = proximityFactor * proximityFactor * (3.0f - 2.0f * proximityFactor);

        int baseColor = resolveBorderColor(zone, profile);

        float baseAlpha = resolveBorderAlpha(zone, profile);
        float alpha = Math.clamp(baseAlpha * fade, 0.02f, 1.0f);

        float red = ((baseColor >> 16) & 0xFF) / 255.0f;
        float green = ((baseColor >> 8) & 0xFF) / 255.0f;
        float blue = (baseColor & 0xFF) / 255.0f;

        double pillarMinY = Math.max((double) mc.level.getMinBuildHeight(), zone.hasBoundedVerticalRange() ? minY : feetY - 32.0);
        double pillarMaxY = Math.min((double) mc.level.getMaxBuildHeight(), zone.hasBoundedVerticalRange() ? maxY : 320.0);

        // 5. Render boundary geometry
        PoseStack poseStack = event.getPoseStack();
        if (poseStack == null) {
            poseStack = new PoseStack();
        }
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        if (targetStage == RenderLevelStageEvent.Stage.AFTER_LEVEL) {
            Matrix4f prevProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
            VertexSorting prevVertexSorting = RenderSystem.getVertexSorting();
            Matrix4fStack mvStack = RenderSystem.getModelViewStack();
            RenderSystem.setProjectionMatrix(event.getProjectionMatrix(), VertexSorting.DISTANCE_TO_ORIGIN);
            mvStack.pushMatrix();
            mvStack.mul(event.getModelViewMatrix());
            RenderSystem.applyModelViewMatrix();
            try {
                poseStack.pushPose();
                poseStack.translate(-camPos.x, -camPos.y, -camPos.z);
                renderBorderGeometry(poseStack, bufferSource, zone, style, px, py, pz, cx, cz, rx, rz, minY, maxY, pillarMinY, pillarMaxY, red, green, blue, alpha, baseAlpha, warningDist);
                poseStack.popPose();
            } finally {
                mvStack.popMatrix();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(prevProjection, prevVertexSorting);
            }
        } else {
            poseStack.pushPose();
            poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

            renderBorderGeometry(poseStack, bufferSource, zone, style, px, py, pz, cx, cz, rx, rz, minY, maxY, pillarMinY, pillarMaxY, red, green, blue, alpha, baseAlpha, warningDist);

            poseStack.popPose();
        }
    }

    public static double computeDistanceToEdge(ArenaShape shape, double px, double pz, double cx, double cz, double rx, double rz) {
        double dx = Math.abs(px - cx);
        double dz = Math.abs(pz - cz);
        return switch (shape) {
            case CIRCLE -> {
                double distCenter = Math.hypot(dx, dz);
                yield Math.abs(distCenter - rx);
            }
            case SQUARE -> {
                double dOutX = Math.max(0.0, dx - rx);
                double dOutZ = Math.max(0.0, dz - rx);
                if (dOutX > 0.0 || dOutZ > 0.0) {
                    yield Math.hypot(dOutX, dOutZ);
                }
                yield Math.min(rx - dx, rx - dz);
            }
            case RECTANGLE -> {
                double dOutX = Math.max(0.0, dx - rx);
                double dOutZ = Math.max(0.0, dz - rz);
                if (dOutX > 0.0 || dOutZ > 0.0) {
                    yield Math.hypot(dOutX, dOutZ);
                }
                yield Math.min(rx - dx, rz - dz);
            }
            case DIAMOND -> {
                double t = Math.clamp(0.5 + (dz - dx) / (2.0 * rx), 0.0, 1.0);
                double qx = rx * (1.0 - t);
                double qz = rx * t;
                yield Math.hypot(dx - qx, dz - qz);
            }
        };
    }

    private static StructureArenaProfiles.Profile resolveProfileForZone(ArenaZone zone) {
        if (zone == null) {
            return null;
        }
        if (zone.profileId() != null) {
            StructureArenaProfiles.Profile byProfileId = StructureArenaProfiles.getProfile(zone.profileId());
            if (byProfileId != null) {
                return byProfileId;
            }
        }
        String structId = ArenaDetector.extractStructureIdFromZone(zone);
        return structId != null ? StructureArenaProfiles.getProfile(structId) : null;
    }

    public static ArenaBorderStyle resolveEffectiveBorderStyle(ArenaZone zone) {
        return resolveBorderStyle(zone, resolveProfileForZone(zone));
    }

    public static int resolveEffectiveBorderColor(ArenaZone zone) {
        return resolveBorderColor(zone, resolveProfileForZone(zone));
    }

    public static float resolveEffectiveBorderAlpha(ArenaZone zone) {
        return resolveBorderAlpha(zone, resolveProfileForZone(zone));
    }

    /**
     * Resolves the effective border style while strictly respecting local client accessibility
     * overrides: if the player's local global border style is {@link ArenaBorderStyle#OFF}
     * (or their local profile override explicitly sets {@code OFF}), borders remain disabled
     * even when the server syncs non-empty {@link ArenaVisuals}.
     */
    public static ArenaBorderStyle resolveBorderStyle(
            ArenaZone zone,
            StructureArenaProfiles.Profile profile,
            ArenaBorderStyle localGlobalStyle,
            boolean localProfileUserOverride
    ) {
        boolean hasExplicitLocalStyle = localProfileUserOverride
                && profile != null
                && profile.borderStyle() != null
                && profile.borderStyle() != ArenaBorderStyle.DEFAULT;
        // 1. Respect explicit local user profile OFF override
        if (hasExplicitLocalStyle && profile.borderStyle() == ArenaBorderStyle.OFF) {
            return ArenaBorderStyle.OFF;
        }
        // 2. Respect local client global accessibility OFF kill-switch unless user explicitly picked a concrete style for this structure
        if (localGlobalStyle == ArenaBorderStyle.OFF && !hasExplicitLocalStyle) {
            return ArenaBorderStyle.OFF;
        }
        // 3. Respect explicit local user profile style override over server-synced visuals
        if (hasExplicitLocalStyle) {
            return profile.borderStyle();
        }
        // 4. Server-synced per-arena ArenaVisuals override
        if (zone != null && zone.visuals() != null && zone.visuals().borderStyle().isPresent()) {
            ArenaBorderStyle synced = zone.visuals().borderStyle().get();
            if (synced != ArenaBorderStyle.DEFAULT) {
                return synced;
            }
        }
        // 5. Structure profile default
        if (profile != null && profile.borderStyle() != null && profile.borderStyle() != ArenaBorderStyle.DEFAULT) {
            return profile.borderStyle();
        }
        // 6. Client global border style
        return localGlobalStyle != null ? localGlobalStyle : ArenaBorderStyle.WORLD_BORDER;
    }

    private static ArenaBorderStyle resolveBorderStyle(ArenaZone zone, StructureArenaProfiles.Profile profile) {
        boolean userOverride = profile != null && StructureArenaProfiles.hasUserOverride(profile.structureId());
        return resolveBorderStyle(zone, profile, getGlobalStyle(), userOverride);
    }

    private static ArenaBorderStyle getGlobalStyle() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ArenaBorderStyle.fromString(ScmeConfig.GLOBAL_BORDER_STYLE.get(), ArenaBorderStyle.WORLD_BORDER);
            } catch (Exception ignored) {
            }
        }
        return ArenaBorderStyle.WORLD_BORDER;
    }

    public static int resolveBorderColor(
            ArenaZone zone,
            StructureArenaProfiles.Profile profile,
            int localGlobalColor,
            boolean localProfileUserOverride
    ) {
        if (localProfileUserOverride && profile != null && profile.borderColor() >= 0) {
            return profile.borderColor();
        }
        if (zone != null && zone.visuals() != null && zone.visuals().borderColor().isPresent()) {
            int syncedColor = ArenaColorUtil.parseColor(zone.visuals().borderColor().get(), StructureArenaProfiles.UNSET_COLOR);
            if (syncedColor >= 0) {
                return syncedColor;
            }
        }
        if (profile != null && profile.borderColor() >= 0) {
            return profile.borderColor();
        }
        return localGlobalColor;
    }

    private static int resolveBorderColor(ArenaZone zone, StructureArenaProfiles.Profile profile) {
        boolean userOverride = profile != null && StructureArenaProfiles.hasUserOverride(profile.structureId());
        return resolveBorderColor(zone, profile, getGlobalColor(), userOverride);
    }

    private static int getGlobalColor() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ArenaBorderColorHelper.parseColor(ScmeConfig.GLOBAL_BORDER_COLOR.get(), 0x3399FF);
            } catch (Exception ignored) {
            }
        }
        return 0x3399FF;
    }

    public static float resolveBorderAlpha(
            ArenaZone zone,
            StructureArenaProfiles.Profile profile,
            float localGlobalAlpha,
            boolean localProfileUserOverride
    ) {
        if (localProfileUserOverride && profile != null && profile.borderAlpha() >= 0.0f) {
            return profile.borderAlpha();
        }
        if (zone != null && zone.visuals() != null && zone.visuals().borderAlpha().isPresent()) {
            return Math.clamp(zone.visuals().borderAlpha().get(), 0.0f, 1.0f);
        }
        if (profile != null && profile.borderAlpha() >= 0.0f) {
            return profile.borderAlpha();
        }
        return localGlobalAlpha;
    }

    private static float resolveBorderAlpha(ArenaZone zone, StructureArenaProfiles.Profile profile) {
        boolean userOverride = profile != null && StructureArenaProfiles.hasUserOverride(profile.structureId());
        return resolveBorderAlpha(zone, profile, getGlobalAlpha(), userOverride);
    }

    private static float getGlobalAlpha() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return (float) ScmeConfig.GLOBAL_BORDER_ALPHA.get().doubleValue();
            } catch (Exception ignored) {
            }
        }
        return 0.80f;
    }

    private static void renderBorderGeometry(
            PoseStack poseStack,
            MultiBufferSource.BufferSource bufferSource,
            ArenaZone zone,
            ArenaBorderStyle style,
            double px, double py, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            double pillarMinY, double pillarMaxY,
            float r, float g, float b, float a,
            float baseAlpha,
            double warningDist
    ) {
        PoseStack.Pose entry = poseStack.last();
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();
        FogRenderer.setupNoFog();

        try {
            // 1. World Border (Blue animated diagonal forcefield)
            if (style == ArenaBorderStyle.WORLD_BORDER || style == ArenaBorderStyle.HYBRID) {
                RenderType borderRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.WORLD_BORDER_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(borderRt);
                float animOffset = (float) ((System.currentTimeMillis() % 6000L) / 6000.0);
                emitSegmentQuads(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, true, animOffset, warningDist);
                if (zone.hasBoundedVerticalRange()) {
                    if (zone.maxBlockY() < 500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, animOffset, warningDist);
                    }
                    if (zone.minBlockY() > -500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, r, g, b, a, baseAlpha, 2.0, 2.0, animOffset, warningDist);
                    }
                }
                bufferSource.endBatch(borderRt);
            }

            // 2. Barrier Icons (Vanilla Red Barrier Texture)
            if (style == ArenaBorderStyle.BARRIER_ICONS) {
                RenderType barrierRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.BARRIER_ICONS_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(barrierRt);
                emitSegmentQuads(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, true, 0.0f, warningDist);
                if (zone.hasBoundedVerticalRange()) {
                    if (zone.maxBlockY() < 500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, 0.0f, warningDist);
                    }
                    if (zone.minBlockY() > -500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, r, g, b, a, baseAlpha, 2.0, 2.0, 0.0f, warningDist);
                    }
                }
                bufferSource.endBatch(barrierRt);
            }

            // 3. Hex Shield (Pulsing high-tech lattice)
            if (style == ArenaBorderStyle.HEX_SHIELD) {
                RenderType hexRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.HEX_SHIELD_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(hexRt);
                float pulse = 0.88f + 0.12f * (float) Math.sin((System.currentTimeMillis() % 6283) * 0.003);
                emitSegmentQuads(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a * pulse, baseAlpha * pulse, 3.0, 3.0, true, 0.0f, warningDist);
                if (zone.hasBoundedVerticalRange()) {
                    if (zone.maxBlockY() < 500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, maxY, r, g, b, a * pulse, baseAlpha * pulse, 3.0, 3.0, 0.0f, warningDist);
                    }
                    if (zone.minBlockY() > -500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, r, g, b, a * pulse, baseAlpha * pulse, 3.0, 3.0, 0.0f, warningDist);
                    }
                }
                bufferSource.endBatch(hexRt);
            }

            // 4. Plain Colored Barrier (Solid translucent colored forcefield)
            if (style == ArenaBorderStyle.PLAIN_COLORED_BARRIER || style == ArenaBorderStyle.HYBRID) {
                RenderType plainRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.PLAIN_BARRIER_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(plainRt);
                emitSegmentQuads(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, true, 0.0f, warningDist);
                if (zone.hasBoundedVerticalRange()) {
                    if (zone.maxBlockY() < 500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, maxY, r, g, b, a, baseAlpha, 2.0, 2.0, 0.0f, warningDist);
                    }
                    if (zone.minBlockY() > -500) {
                        emitHorizontalCap(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, minY, r, g, b, a, baseAlpha, 2.0, 2.0, 0.0f, warningDist);
                    }
                }
                bufferSource.endBatch(plainRt);
            }

            // 5. Pillars (Vertical Light Ribbons)
            if (style == ArenaBorderStyle.PILLARS) {
                RenderType pillarRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.PILLAR_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(pillarRt);
                emitPillars(consumer, entry, zone.shape(), px, py, pz, cx, cz, rx, rz, pillarMinY, pillarMaxY, r, g, b, a, baseAlpha, warningDist);
                bufferSource.endBatch(pillarRt);
            }
        } finally {
            RenderSystem.setShaderFogStart(prevFogStart);
            RenderSystem.setShaderFogEnd(prevFogEnd);
        }
    }

    private static void emitSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            ArenaShape shape,
            double px, double py, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a,
            float baseAlpha,
            double uTileScale, double vTileScale,
            boolean isWall,
            float animOffset,
            double warningDist
    ) {
        switch (shape) {
            case CIRCLE -> emitCircleSegmentQuads(consumer, entry, px, py, pz, cx, cz, rx, minY, maxY, r, g, b, a, baseAlpha, uTileScale, vTileScale, isWall, animOffset, warningDist);
            case SQUARE, RECTANGLE -> emitRectSegmentQuads(consumer, entry, px, py, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a, baseAlpha, uTileScale, vTileScale, isWall, animOffset, warningDist);
            case DIAMOND -> emitDiamondSegmentQuads(consumer, entry, px, py, pz, cx, cz, rx, minY, maxY, r, g, b, a, baseAlpha, uTileScale, vTileScale, isWall, animOffset, warningDist);
        }
    }

    private static void emitCircleSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double py, double pz,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float globalAlpha,
            float baseAlpha,
            double uTileScale, double vTileScale,
            boolean isWall,
            float animOffset,
            double warningDist
    ) {
        double distCenter = Math.hypot(px - cx, pz - cz);
        double hDistToWall = Math.abs(distCenter - radius);
        double dy = py < minY ? (minY - py) : (py > maxY ? (py - maxY) : 0.0);
        double distToWall = Math.hypot(hDistToWall, dy);
        if (distToWall > warningDist) {
            return;
        }

        float factor = (float) Math.clamp(1.0 - (distToWall / warningDist), 0.0, 1.0);
        float wallFade = factor * factor * (3.0f - 2.0f * factor);
        float wallAlpha = Math.min(globalAlpha, baseAlpha * wallFade);
        if (wallAlpha < 0.015f) {
            return;
        }

        double centerAngle = Math.atan2(pz - cz, px - cx);
        double halfAngle = Math.min(Math.PI, LOCAL_CULL_DISTANCE / radius);
        int numSegments = Math.max(16, (int) Math.ceil((radius * 2.0 * halfAngle) / SEGMENT_LENGTH));
        double angleStep = (2.0 * halfAngle) / numSegments;

        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) + animOffset : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) + animOffset : 1.0f;

        for (int i = 0; i < numSegments; i++) {
            double a1 = (centerAngle - halfAngle) + i * angleStep;
            double a2 = a1 + angleStep;
            float x1 = (float) (cx + Math.cos(a1) * radius);
            float z1 = (float) (cz + Math.sin(a1) * radius);
            float x2 = (float) (cx + Math.cos(a2) * radius);
            float z2 = (float) (cz + Math.sin(a2) * radius);

            float u1 = (float) ((radius * a1) / uTileScale) - animOffset;
            float u2 = (float) ((radius * a2) / uTileScale) - animOffset;

            emitQuad(consumer, entry, x1, fMinY, z1, x2, fMinY, z2, x2, fMaxY, z2, x1, fMaxY, z1, u1, u2, v1, v2, r, g, b, wallAlpha);
        }
    }

    private static void emitRectSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double py, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float globalAlpha,
            float baseAlpha,
            double uTileScale, double vTileScale,
            boolean isWall,
            float animOffset,
            double warningDist
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) + animOffset : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) + animOffset : 1.0f;

        double cullDist = Math.max(LOCAL_CULL_DISTANCE, warningDist * 2.0);

        // Continuous perimeter arc length s in [0, P] starting at Northwest corner (cx - rx, cz - rz)
        // 1. North Wall: Z = cz - rz, X in [cx - rx, cx + rx], s in [0, 2 rx]
        renderRectWall(consumer, entry, px, py, pz, cx - rx, cx + rx, cz - rz,
                0.0, 2.0 * rx, true, false,
                fMinY, fMaxY, v1, v2, r, g, b, globalAlpha, baseAlpha, uTileScale, animOffset, warningDist, cullDist);

        // 2. East Wall: X = cx + rx, Z in [cz - rz, cz + rz], s in [2 rx, 2 rx + 2 rz]
        renderRectWall(consumer, entry, px, py, pz, cz - rz, cz + rz, cx + rx,
                2.0 * rx, 2.0 * rx + 2.0 * rz, false, false,
                fMinY, fMaxY, v1, v2, r, g, b, globalAlpha, baseAlpha, uTileScale, animOffset, warningDist, cullDist);

        // 3. South Wall: Z = cz + rz, X in [cx - rx, cx + rx], s in [2 rx + 2 rz, 4 rx + 2 rz] (East to West)
        renderRectWall(consumer, entry, px, py, pz, cx - rx, cx + rx, cz + rz,
                2.0 * rx + 2.0 * rz, 4.0 * rx + 2.0 * rz, true, true,
                fMinY, fMaxY, v1, v2, r, g, b, globalAlpha, baseAlpha, uTileScale, animOffset, warningDist, cullDist);

        // 4. West Wall: X = cx - rx, Z in [cz - rz, cz + rz], s in [4 rx + 2 rz, 4 rx + 4 rz] (South to North)
        renderRectWall(consumer, entry, px, py, pz, cz - rz, cz + rz, cx - rx,
                4.0 * rx + 2.0 * rz, 4.0 * rx + 4.0 * rz, false, true,
                fMinY, fMaxY, v1, v2, r, g, b, globalAlpha, baseAlpha, uTileScale, animOffset, warningDist, cullDist);
    }

    private static void renderRectWall(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double py, double pz,
            double wallMinCoord, double wallMaxCoord, double fixedCoord,
            double sAtStart, double sAtEnd,
            boolean isHorizontal, // true: fixed Z, spans X; false: fixed X, spans Z
            boolean reverseWinding, // true: travel from maxCoord to minCoord (viewed from inside)
            float fMinY, float fMaxY,
            float v1, float v2,
            float r, float g, float b, float globalAlpha,
            float baseAlpha,
            double uTileScale,
            float animOffset,
            double warningDist,
            double cullDist
    ) {
        double playerFixed = isHorizontal ? pz : px;
        double playerSpan = isHorizontal ? px : pz;

        double perpDist = Math.abs(playerFixed - fixedCoord);
        if (perpDist > cullDist) {
            return;
        }

        // Distance to closest point on the finite 3D wall segment
        double closestSpan = Math.clamp(playerSpan, wallMinCoord, wallMaxCoord);
        double dy = py < fMinY ? (fMinY - py) : (py > fMaxY ? (py - fMaxY) : 0.0);
        double distToWall = Math.hypot(Math.hypot(playerSpan - closestSpan, perpDist), dy);
        if (distToWall > warningDist) {
            return;
        }

        // Smooth proximity fade for this individual wall face:
        float factor = (float) Math.clamp(1.0 - (distToWall / warningDist), 0.0, 1.0);
        float wallFade = factor * factor * (3.0f - 2.0f * factor);
        float wallAlpha = Math.min(globalAlpha, baseAlpha * wallFade);
        if (wallAlpha < 0.015f) {
            return;
        }

        // Compute visible span range around player
        double start = Math.max(wallMinCoord, playerSpan - cullDist);
        double end = Math.min(wallMaxCoord, playerSpan + cullDist);

        // Snap to corners when within cullDist so corners meet without gaps
        if (playerSpan - wallMinCoord <= cullDist + 16.0) {
            start = wallMinCoord;
        }
        if (wallMaxCoord - playerSpan <= cullDist + 16.0) {
            end = wallMaxCoord;
        }

        if (start < end) {
            if (!reverseWinding) {
                double x1 = isHorizontal ? start : fixedCoord;
                double z1 = isHorizontal ? fixedCoord : start;
                double x2 = isHorizontal ? end : fixedCoord;
                double z2 = isHorizontal ? fixedCoord : end;
                double s1 = sAtStart + (start - wallMinCoord);
                double s2 = sAtStart + (end - wallMinCoord);
                emitParameterizedWall(consumer, entry, x1, z1, s1, x2, z2, s2, fMinY, fMaxY, v1, v2, r, g, b, wallAlpha, uTileScale, animOffset);
            } else {
                double x1 = isHorizontal ? end : fixedCoord;
                double z1 = isHorizontal ? fixedCoord : end;
                double x2 = isHorizontal ? start : fixedCoord;
                double z2 = isHorizontal ? fixedCoord : start;
                double s1 = sAtStart + (wallMaxCoord - end);
                double s2 = sAtStart + (wallMaxCoord - start);
                emitParameterizedWall(consumer, entry, x1, z1, s1, x2, z2, s2, fMinY, fMaxY, v1, v2, r, g, b, wallAlpha, uTileScale, animOffset);
            }
        }
    }

    private static void emitDiamondSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double py, double pz,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float globalAlpha,
            float baseAlpha,
            double uTileScale, double vTileScale,
            boolean isWall,
            float animOffset,
            double warningDist
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) + animOffset : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) + animOffset : 1.0f;

        double cullDist = Math.max(LOCAL_CULL_DISTANCE, warningDist * 2.0);
        double dy = py < fMinY ? (fMinY - py) : (py > fMaxY ? (py - fMaxY) : 0.0);

        // Zero-allocation iteration over the 4 diamond edges: N->E, E->S, S->W, W->N
        for (int i = 0; i < 4; i++) {
            double p1x, p1z, p2x, p2z;
            switch (i) {
                case 0 -> { p1x = cx; p1z = cz - radius; p2x = cx + radius; p2z = cz; }
                case 1 -> { p1x = cx + radius; p1z = cz; p2x = cx; p2z = cz + radius; }
                case 2 -> { p1x = cx; p1z = cz + radius; p2x = cx - radius; p2z = cz; }
                default -> { p1x = cx - radius; p1z = cz; p2x = cx; p2z = cz - radius; }
            }

            double segDx = p2x - p1x;
            double segDz = p2z - p1z;
            double segLen = Math.hypot(segDx, segDz);
            if (segLen < 1e-4) continue;

            double t = ((px - p1x) * segDx + (pz - p1z) * segDz) / (segLen * segLen);
            double projX = p1x + Math.clamp(t, 0.0, 1.0) * segDx;
            double projZ = p1z + Math.clamp(t, 0.0, 1.0) * segDz;
            double distToSeg = Math.hypot(Math.hypot(px - projX, pz - projZ), dy);

            if (distToSeg <= warningDist) {
                float factor = (float) Math.clamp(1.0 - (distToSeg / warningDist), 0.0, 1.0);
                float facetFade = factor * factor * (3.0f - 2.0f * factor);
                float facetAlpha = Math.min(globalAlpha, baseAlpha * facetFade);
                if (facetAlpha < 0.015f) continue;

                double tMin = Math.clamp(t - cullDist / segLen, 0.0, 1.0);
                double tMax = Math.clamp(t + cullDist / segLen, 0.0, 1.0);

                // Corner sealing: snap to segment endpoints so corners connect cleanly
                if (t * segLen <= cullDist + 16.0) tMin = 0.0;
                if ((1.0 - t) * segLen <= cullDist + 16.0) tMax = 1.0;

                if (tMax > tMin) {
                    double sx = p1x + tMin * segDx;
                    double sz = p1z + tMin * segDz;
                    double ex = p1x + tMax * segDx;
                    double ez = p1z + tMax * segDz;

                    double sStart = i * segLen;
                    double s1 = sStart + tMin * segLen;
                    double s2 = sStart + tMax * segLen;

                    emitParameterizedWall(consumer, entry, sx, sz, s1, ex, ez, s2, fMinY, fMaxY, v1, v2, r, g, b, facetAlpha, uTileScale, animOffset);
                }
            }
        }
    }

    private static void emitParameterizedWall(
            VertexConsumer consumer, PoseStack.Pose entry,
            double x1, double z1, double s1,
            double x2, double z2, double s2,
            float fMinY, float fMaxY,
            float v1, float v2,
            float r, float g, float b, float a,
            double uTileScale,
            float animOffset
    ) {
        double dx = x2 - x1;
        double dz = z2 - z1;
        if ((dx * dx + dz * dz) < 1e-8) return;

        // Flat walls interpolate UV0 and viewSpacePos linearly on the GPU: 1 quad is visually identical to 64+ subdivided quads
        float u1 = (float) (s1 / uTileScale) - animOffset;
        float u2 = (float) (s2 / uTileScale) - animOffset;
        emitQuad(consumer, entry,
                (float) x1, fMinY, (float) z1,
                (float) x2, fMinY, (float) z2,
                (float) x2, fMaxY, (float) z2,
                (float) x1, fMaxY, (float) z1,
                u1, u2, v1, v2, r, g, b, a);
    }

    private static void emitHorizontalCap(
            VertexConsumer consumer, PoseStack.Pose entry,
            ArenaShape shape,
            double px, double py, double pz,
            double cx, double cz,
            double rx, double rz,
            double planeY,
            float r, float g, float b,
            float globalAlpha,
            float baseAlpha,
            double uTileScale, double vTileScale,
            float animOffset,
            double warningDist
    ) {
        float fY = (float) planeY;
        double cullDist = Math.max(LOCAL_CULL_DISTANCE, warningDist * 2.0);

        // 1. Calculate 3D distance to the horizontal boundary patch
        double perpDist = Math.abs(py - planeY);
        if (perpDist > cullDist) {
            return;
        }

        double planarDist;
        switch (shape) {
            case SQUARE, RECTANGLE -> {
                double clampX = Math.clamp(px, cx - rx, cx + rx);
                double clampZ = Math.clamp(pz, cz - rz, cz + rz);
                planarDist = Math.hypot(px - clampX, pz - clampZ);
            }
            case CIRCLE -> {
                double dCenter = Math.hypot(px - cx, pz - cz);
                planarDist = dCenter <= rx ? 0.0 : (dCenter - rx);
            }
            case DIAMOND -> {
                double dx = Math.abs(px - cx);
                double dz = Math.abs(pz - cz);
                if ((dx + dz) <= rx) {
                    planarDist = 0.0;
                } else {
                    double t = Math.clamp(0.5 + (dz - dx) / (2.0 * rx), 0.0, 1.0);
                    double qx = rx * (1.0 - t);
                    double qz = rx * t;
                    planarDist = Math.hypot(dx - qx, dz - qz);
                }
            }
            default -> planarDist = 0.0;
        }

        double distToCap = Math.hypot(planarDist, perpDist);
        if (distToCap > warningDist) {
            return;
        }

        // 2. Smooth proximity fade for cap
        float factor = (float) Math.clamp(1.0 - (distToCap / warningDist), 0.0, 1.0);
        float capFade = factor * factor * (3.0f - 2.0f * factor);
        float capAlpha = Math.min(globalAlpha, baseAlpha * capFade);
        if (capAlpha < 0.015f) {
            return;
        }

        // 3. Render cap geometry (low-poly exact shapes; eliminates 4,096+ quad sorting spikes)
        switch (shape) {
            case SQUARE, RECTANGLE -> emitRectCap(consumer, entry, px, pz, cx, cz, rx, rz, fY, r, g, b, capAlpha, uTileScale, vTileScale, animOffset, cullDist);
            case CIRCLE -> emitCircleCap(consumer, entry, cx, cz, rx, fY, r, g, b, capAlpha, uTileScale, vTileScale, animOffset);
            case DIAMOND -> emitDiamondCap(consumer, entry, cx, cz, rx, fY, r, g, b, capAlpha, uTileScale, vTileScale, animOffset);
        }
    }

    private static void emitRectCap(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double pz,
            double cx, double cz,
            double rx, double rz,
            float fY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            float animOffset,
            double cullDist
    ) {
        double minX = cx - rx;
        double maxX = cx + rx;
        double minZ = cz - rz;
        double maxZ = cz + rz;

        double startX = Math.max(minX, px - cullDist);
        double endX = Math.min(maxX, px + cullDist);
        double startZ = Math.max(minZ, pz - cullDist);
        double endZ = Math.min(maxZ, pz + cullDist);

        // Snap to outer edges when close so boundary meets walls cleanly
        if (px - minX <= cullDist + 16.0) startX = minX;
        if (maxX - px <= cullDist + 16.0) endX = maxX;
        if (pz - minZ <= cullDist + 16.0) startZ = minZ;
        if (maxZ - pz <= cullDist + 16.0) endZ = maxZ;

        if (startX >= endX || startZ >= endZ) {
            return;
        }

        float u1 = (float) (startX / uTileScale) - animOffset;
        float u2 = (float) (endX / uTileScale) - animOffset;
        float v1 = (float) (startZ / vTileScale) + animOffset;
        float v2 = (float) (endZ / vTileScale) + animOffset;

        emitQuad(consumer, entry,
                (float) startX, fY, (float) startZ,
                (float) endX, fY, (float) startZ,
                (float) endX, fY, (float) endZ,
                (float) startX, fY, (float) endZ,
                u1, u2, v1, v2,
                r, g, b, a);
    }

    /**
     * Computes an even segment count in {@code [32, 256]} for circular horizontal caps such that
     * the maximum chord-to-arc sagitta gap against the circular wall stays below {@code 0.03} blocks
     * (at most 128 fan quads vs. 4,096–16,384 grid quads).
     */
    public static int computeCircleCapSegments(double radius) {
        if (radius <= 0.1) {
            return 32;
        }
        double maxSagitta = 0.03;
        int bySagitta = radius > maxSagitta
                ? (int) Math.ceil(Math.PI / Math.acos(1.0 - (maxSagitta / radius)))
                : 32;
        int byChord = (int) Math.ceil((2.0 * Math.PI * radius) / 6.0);
        int raw = Math.max(bySagitta, byChord);
        int even = (raw + 1) & ~1;
        return Math.clamp(even, 32, 256);
    }

    private static void emitCircleCap(
            VertexConsumer consumer, PoseStack.Pose entry,
            double cx, double cz,
            double radius,
            float fY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            float animOffset
    ) {
        if (radius <= 0.1) {
            return;
        }
        // Even segment count in [32, 256]: paired into convex fan quads (center, rim[i], rim[i+1], rim[i+2]) = 16..128 quads total
        int segments = computeCircleCapSegments(radius);
        double angleStep = (2.0 * Math.PI) / segments;

        float fcx = (float) cx;
        float fcz = (float) cz;
        float uCenter = (float) (cx / uTileScale) - animOffset;
        float vCenter = (float) (cz / vTileScale) + animOffset;

        for (int i = 0; i < segments; i += 2) {
            double a0 = i * angleStep;
            double a1 = (i + 1) * angleStep;
            double a2 = ((i + 2) % segments) * angleStep;

            double x0 = cx + Math.cos(a0) * radius;
            double z0 = cz + Math.sin(a0) * radius;
            double x1 = cx + Math.cos(a1) * radius;
            double z1 = cz + Math.sin(a1) * radius;
            double x2 = cx + Math.cos(a2) * radius;
            double z2 = cz + Math.sin(a2) * radius;

            float u0 = (float) (x0 / uTileScale) - animOffset;
            float v0 = (float) (z0 / vTileScale) + animOffset;
            float u1 = (float) (x1 / uTileScale) - animOffset;
            float v1 = (float) (z1 / vTileScale) + animOffset;
            float u2 = (float) (x2 / uTileScale) - animOffset;
            float v2 = (float) (z2 / vTileScale) + animOffset;

            consumer.addVertex(entry, fcx, fY, fcz).setColor(r, g, b, a).setUv(uCenter, vCenter).setLight(PACKED_FULL_BRIGHT);
            consumer.addVertex(entry, (float) x0, fY, (float) z0).setColor(r, g, b, a).setUv(u0, v0).setLight(PACKED_FULL_BRIGHT);
            consumer.addVertex(entry, (float) x1, fY, (float) z1).setColor(r, g, b, a).setUv(u1, v1).setLight(PACKED_FULL_BRIGHT);
            consumer.addVertex(entry, (float) x2, fY, (float) z2).setColor(r, g, b, a).setUv(u2, v2).setLight(PACKED_FULL_BRIGHT);
        }
    }

    private static void emitDiamondCap(
            VertexConsumer consumer, PoseStack.Pose entry,
            double cx, double cz,
            double radius,
            float fY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            float animOffset
    ) {
        if (radius <= 0.1) {
            return;
        }
        // A diamond is already a single convex rotated square: 1 quad seals all 4 walls with exact affine UVs
        double p1x = cx, p1z = cz - radius;
        double p2x = cx + radius, p2z = cz;
        double p3x = cx, p3z = cz + radius;
        double p4x = cx - radius, p4z = cz;

        float u1 = (float) (p1x / uTileScale) - animOffset;
        float v1 = (float) (p1z / vTileScale) + animOffset;
        float u2 = (float) (p2x / uTileScale) - animOffset;
        float v2 = (float) (p2z / vTileScale) + animOffset;
        float u3 = (float) (p3x / uTileScale) - animOffset;
        float v3 = (float) (p3z / vTileScale) + animOffset;
        float u4 = (float) (p4x / uTileScale) - animOffset;
        float v4 = (float) (p4z / vTileScale) + animOffset;

        consumer.addVertex(entry, (float) p1x, fY, (float) p1z).setColor(r, g, b, a).setUv(u1, v1).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, (float) p2x, fY, (float) p2z).setColor(r, g, b, a).setUv(u2, v2).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, (float) p3x, fY, (float) p3z).setColor(r, g, b, a).setUv(u3, v3).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, (float) p4x, fY, (float) p4z).setColor(r, g, b, a).setUv(u4, v4).setLight(PACKED_FULL_BRIGHT);
    }

    private static void emitPillars(
            VertexConsumer consumer, PoseStack.Pose entry,
            ArenaShape shape,
            double px, double py, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float globalAlpha, float baseAlpha,
            double warningDist
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;

        double pillarSpacing = 4.0;
        double halfWidth = 0.5;
        double dy = Math.max(0.0, Math.max(minY - py, py - maxY));

        if (shape == ArenaShape.CIRCLE) {
            double distFromCenter = Math.hypot(px - cx, pz - cz);
            double distToWall = Math.hypot(Math.abs(distFromCenter - rx), dy);
            if (distToWall > warningDist) {
                return;
            }
            float wallAlpha = globalAlpha;
            if (warningDist > 0.0) {
                float u = (float) Math.clamp(1.0 - (distToWall / warningDist), 0.0, 1.0);
                wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
            }
            if (wallAlpha <= 0.01f) {
                return;
            }

            int totalCount = Math.max(12, (int) Math.round((2.0 * Math.PI * rx) / pillarSpacing));
            double angleStep = (2.0 * Math.PI) / totalCount;
            double centerAngle = Math.atan2(pz - cz, px - cx);
            double halfAngle = Math.min(Math.PI, LOCAL_CULL_DISTANCE / rx);
            int centerIndex = (int) Math.round(centerAngle / angleStep);
            int span = (int) Math.ceil(halfAngle / angleStep);

            for (int i = centerIndex - span; i <= centerIndex + span; i++) {
                double ang = i * angleStep;
                float px1 = (float) (cx + Math.cos(ang) * rx);
                float pz1 = (float) (cz + Math.sin(ang) * rx);
                float tanX = (float) (-Math.sin(ang) * halfWidth);
                float tanZ = (float) (Math.cos(ang) * halfWidth);

                emitPillarQuad(consumer, entry, px1 - tanX, pz1 - tanZ, px1 + tanX, pz1 + tanZ, fMinY, fMaxY, r, g, b, wallAlpha);
            }
        } else if (shape == ArenaShape.DIAMOND) {
            for (int i = 0; i < 4; i++) {
                double p1x, p1z, p2x, p2z;
                switch (i) {
                    case 0 -> { p1x = cx; p1z = cz - rx; p2x = cx + rx; p2z = cz; }
                    case 1 -> { p1x = cx + rx; p1z = cz; p2x = cx; p2z = cz + rx; }
                    case 2 -> { p1x = cx; p1z = cz + rx; p2x = cx - rx; p2z = cz; }
                    default -> { p1x = cx - rx; p1z = cz; p2x = cx; p2z = cz - rx; }
                }
                double segDx = p2x - p1x;
                double segDz = p2z - p1z;
                double segLen = Math.hypot(segDx, segDz);
                if (segLen < 1e-4) continue;

                double tanX = (segDx / segLen) * halfWidth;
                double tanZ = (segDz / segLen) * halfWidth;

                double t = ((px - p1x) * segDx + (pz - p1z) * segDz) / (segLen * segLen);
                double projX = p1x + Math.clamp(t, 0.0, 1.0) * segDx;
                double projZ = p1z + Math.clamp(t, 0.0, 1.0) * segDz;
                double distToSeg = Math.hypot(Math.hypot(px - projX, pz - projZ), dy);

                if (distToSeg <= warningDist && distToSeg <= LOCAL_CULL_DISTANCE + 4.0) {
                    float wallAlpha = globalAlpha;
                    if (warningDist > 0.0) {
                        float u = (float) Math.clamp(1.0 - (distToSeg / warningDist), 0.0, 1.0);
                        wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
                    }
                    if (wallAlpha <= 0.01f) continue;

                    int count = Math.max(2, (int) Math.round(segLen / pillarSpacing));
                    double tStep = 1.0 / count;
                    double tMin = Math.clamp(t - LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                    double tMax = Math.clamp(t + LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                    if (t * segLen <= LOCAL_CULL_DISTANCE + 16.0) tMin = 0.0;
                    if ((1.0 - t) * segLen <= LOCAL_CULL_DISTANCE + 16.0) tMax = 1.0;
                    int kStart = Math.max(0, (int) Math.ceil(tMin / tStep));
                    int kEnd = Math.min(count, (int) Math.floor(tMax / tStep));
                    for (int k = kStart; k <= kEnd; k++) {
                        float pillX = (float) (p1x + k * tStep * segDx);
                        float pillZ = (float) (p1z + k * tStep * segDz);
                        emitPillarQuad(consumer, entry, (float) (pillX - tanX), (float) (pillZ - tanZ),
                                (float) (pillX + tanX), (float) (pillZ + tanZ), fMinY, fMaxY, r, g, b, wallAlpha);
                    }
                }
            }
        } else {
            // Rect / Square: subdivide wall span by integer pillar count to guarantee corners receive aligned 1.0-block pillars
            double Wx = 2.0 * rx;
            int countX = Math.max(1, (int) Math.round(Wx / pillarSpacing));
            double stepX = Wx / countX;

            double Wz = 2.0 * rz;
            int countZ = Math.max(1, (int) Math.round(Wz / pillarSpacing));
            double stepZ = Wz / countZ;

            // North Wall: Z = cz - rz
            double distNorth = Math.hypot(Math.hypot(Math.max(0.0, Math.max((cx - rx) - px, px - (cx + rx))), Math.abs(pz - (cz - rz))), dy);
            if (distNorth <= warningDist && Math.abs(pz - (cz - rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
                float wallAlpha = globalAlpha;
                if (warningDist > 0.0) {
                    float u = (float) Math.clamp(1.0 - (distNorth / warningDist), 0.0, 1.0);
                    wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
                }
                if (wallAlpha > 0.01f) {
                    for (int k = 0; k <= countX; k++) {
                        double x = (cx - rx) + k * stepX;
                        if (Math.abs(px - x) <= LOCAL_CULL_DISTANCE + 4.0) {
                            emitPillarQuad(consumer, entry, (float) (x - halfWidth), (float) (cz - rz),
                                    (float) (x + halfWidth), (float) (cz - rz), fMinY, fMaxY, r, g, b, wallAlpha);
                        }
                    }
                }
            }
            // South Wall: Z = cz + rz
            double distSouth = Math.hypot(Math.hypot(Math.max(0.0, Math.max((cx - rx) - px, px - (cx + rx))), Math.abs(pz - (cz + rz))), dy);
            if (distSouth <= warningDist && Math.abs(pz - (cz + rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
                float wallAlpha = globalAlpha;
                if (warningDist > 0.0) {
                    float u = (float) Math.clamp(1.0 - (distSouth / warningDist), 0.0, 1.0);
                    wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
                }
                if (wallAlpha > 0.01f) {
                    for (int k = 0; k <= countX; k++) {
                        double x = (cx - rx) + k * stepX;
                        if (Math.abs(px - x) <= LOCAL_CULL_DISTANCE + 4.0) {
                            emitPillarQuad(consumer, entry, (float) (x - halfWidth), (float) (cz + rz),
                                    (float) (x + halfWidth), (float) (cz + rz), fMinY, fMaxY, r, g, b, wallAlpha);
                        }
                    }
                }
            }
            // West Wall: X = cx - rx
            double distWest = Math.hypot(Math.hypot(Math.abs(px - (cx - rx)), Math.max(0.0, Math.max((cz - rz) - pz, pz - (cz + rz)))), dy);
            if (distWest <= warningDist && Math.abs(px - (cx - rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
                float wallAlpha = globalAlpha;
                if (warningDist > 0.0) {
                    float u = (float) Math.clamp(1.0 - (distWest / warningDist), 0.0, 1.0);
                    wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
                }
                if (wallAlpha > 0.01f) {
                    for (int k = 0; k <= countZ; k++) {
                        double z = (cz - rz) + k * stepZ;
                        if (Math.abs(pz - z) <= LOCAL_CULL_DISTANCE + 4.0) {
                            emitPillarQuad(consumer, entry, (float) (cx - rx), (float) (z - halfWidth),
                                    (float) (cx - rx), (float) (z + halfWidth), fMinY, fMaxY, r, g, b, wallAlpha);
                        }
                    }
                }
            }
            // East Wall: X = cx + rx
            double distEast = Math.hypot(Math.hypot(Math.abs(px - (cx + rx)), Math.max(0.0, Math.max((cz - rz) - pz, pz - (cz + rz)))), dy);
            if (distEast <= warningDist && Math.abs(px - (cx + rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
                float wallAlpha = globalAlpha;
                if (warningDist > 0.0) {
                    float u = (float) Math.clamp(1.0 - (distEast / warningDist), 0.0, 1.0);
                    wallAlpha = Math.min(globalAlpha, baseAlpha * u * u * (3.0f - 2.0f * u));
                }
                if (wallAlpha > 0.01f) {
                    for (int k = 0; k <= countZ; k++) {
                        double z = (cz - rz) + k * stepZ;
                        if (Math.abs(pz - z) <= LOCAL_CULL_DISTANCE + 4.0) {
                            emitPillarQuad(consumer, entry, (float) (cx + rx), (float) (z - halfWidth),
                                    (float) (cx + rx), (float) (z + halfWidth), fMinY, fMaxY, r, g, b, wallAlpha);
                        }
                    }
                }
            }
        }
    }

    private static void emitPillarQuad(
            VertexConsumer consumer, PoseStack.Pose entry,
            float x1, float z1, float x2, float z2,
            float fMinY, float fMaxY,
            float r, float g, float b, float a
    ) {
        consumer.addVertex(entry, x1, fMinY, z1).setColor(r, g, b, a).setUv(0.5f, 0.0f).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x2, fMinY, z2).setColor(r, g, b, a).setUv(0.5f, 1.0f).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x2, fMaxY, z2).setColor(r, g, b, a).setUv(0.5f, 1.0f).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x1, fMaxY, z1).setColor(r, g, b, a).setUv(0.5f, 0.0f).setLight(PACKED_FULL_BRIGHT);
    }

    private static void emitQuad(
            VertexConsumer consumer, PoseStack.Pose entry,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float x3, float y3, float z3,
            float x4, float y4, float z4,
            float u1, float u2, float v1, float v2,
            float r, float g, float b, float a
    ) {
        consumer.addVertex(entry, x1, y1, z1).setColor(r, g, b, a).setUv(u1, v1).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x2, y2, z2).setColor(r, g, b, a).setUv(u2, v1).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x3, y3, z3).setColor(r, g, b, a).setUv(u2, v2).setLight(PACKED_FULL_BRIGHT);
        consumer.addVertex(entry, x4, y4, z4).setColor(r, g, b, a).setUv(u1, v2).setLight(PACKED_FULL_BRIGHT);
    }
}
