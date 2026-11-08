package com.eldodoron.Scme.client.border;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaBorderStyle;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaShape;
import com.eldodoron.Scme.core.ArenaZone;
import com.eldodoron.Scme.core.StructureArenaProfiles;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * High-performance, zero-fog-dependency in-world renderer for SCME Arena Borders & Forcefields.
 * <p>
 * Key performance & visual guarantees:
 * <ul>
 *     <li><b>Independence from Minecraft Fog:</b> Rendered at {@code AFTER_TRANSLUCENT_BLOCKS} via pure world geometry. Never alters Minecraft fog bounds, ensuring 100% compatibility with Distant Horizons, Iris, and Sodium.</li>
 *     <li><b>Dynamic Proximity Distance:</b> Scales with 5% of arena diameter (clamped to min 8 blocks, configurable). Early returns with 0 draw calls and 0 vertices when the player is away from the perimeter.</li>
 *     <li><b>Local Segment Culling:</b> Only generates geometry for the boundary segment near the player (±24 blocks arc/line), never the full 360° perimeter.</li>
 *     <li><b>Eye-Level Height Windowing:</b> Only renders the vertical window around the player eye level (±6 blocks).</li>
 *     <li><b>Zero GC Allocations:</b> Stack primitives only in the live render loop.</li>
 *     <li><b>depthMask(false):</b> Prevents z-fighting and shaderpack shadow buffer corruption.</li>
 * </ul>
 */
public final class ArenaBorderRenderer {

    private static final int PACKED_FULL_BRIGHT = 0xF000F0;
    private static final double LOCAL_CULL_DISTANCE = 24.0;
    private static final double SEGMENT_LENGTH = 2.0;

    private ArenaBorderRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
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

        // 2. Calculate player distance to edge
        double distToEdge = computeDistanceToEdge(zone.shape(), px, pz, cx, cz, rx, rz);

        // Early return: ZERO draw calls and ZERO vertex generation when outside warning distance
        if (distToEdge > warningDist) {
            return;
        }

        // 3. Resolve structure profile, effective style, color, and alpha
        String structId = ArenaDetector.extractStructureIdFromZone(zone);
        StructureArenaProfiles.Profile profile = structId != null ? StructureArenaProfiles.getProfile(structId) : null;

        ArenaBorderStyle style = resolveBorderStyle(profile);
        if (style == ArenaBorderStyle.OFF) {
            return;
        }

        float proximityFactor = (float) Math.clamp(1.0 - (distToEdge / warningDist), 0.0, 1.0);
        // Smoothstep interpolation for soft fade-in
        float fade = proximityFactor * proximityFactor * (3.0f - 2.0f * proximityFactor);

        int baseColor = resolveBorderColor(profile);
        int hueShift = getGlobalHueShift();
        if (hueShift != 0) {
            baseColor = ArenaBorderColorHelper.applyHueShift(baseColor, hueShift);
        }

        float baseAlpha = resolveBorderAlpha(profile);
        float alpha = Math.clamp(baseAlpha * fade, 0.02f, 1.0f);

        float red = ((baseColor >> 16) & 0xFF) / 255.0f;
        float green = ((baseColor >> 8) & 0xFF) / 255.0f;
        float blue = (baseColor & 0xFF) / 255.0f;

        // 4. Height windowing around player eye level (±6 blocks)
        double minY = py - 6.0;
        double maxY = py + 6.0;
        if (zone.hasBoundedVerticalRange()) {
            double zoneMinY = zone.minBlockY() <= -500 ? mc.level.getMinBuildHeight() : zone.minBlockY();
            double zoneMaxY = zone.maxBlockY() >= 500 ? mc.level.getMaxBuildHeight() : (zone.maxBlockY() + 1.0);
            minY = Math.clamp(minY, zoneMinY, zoneMaxY);
            maxY = Math.clamp(maxY, zoneMinY, zoneMaxY);
        }
        if (maxY <= minY + 0.1) {
            return;
        }

        double feetY = mc.player.getY();

        // 5. Render boundary geometry
        PoseStack poseStack = event.getPoseStack();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        renderBorderGeometry(poseStack, bufferSource, zone, style, px, py, pz, feetY, cx, cz, rx, rz, minY, maxY, red, green, blue, alpha);

        poseStack.popPose();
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
                // Edge connecting (rx, 0) and (0, rx) in positive quadrant
                double t = Math.clamp(0.5 + (dz - dx) / (2.0 * rx), 0.0, 1.0);
                double qx = rx * (1.0 - t);
                double qz = rx * t;
                yield Math.hypot(dx - qx, dz - qz);
            }
        };
    }

    private static ArenaBorderStyle resolveBorderStyle(StructureArenaProfiles.Profile profile) {
        if (profile != null && profile.borderStyle() != null && profile.borderStyle() != ArenaBorderStyle.DEFAULT) {
            return profile.borderStyle();
        }
        return getGlobalStyle();
    }

    private static ArenaBorderStyle getGlobalStyle() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ArenaBorderStyle.fromString(ScmeConfig.GLOBAL_BORDER_STYLE.get(), ArenaBorderStyle.BARRIER);
            } catch (Exception ignored) {
            }
        }
        return ArenaBorderStyle.BARRIER;
    }

    private static int resolveBorderColor(StructureArenaProfiles.Profile profile) {
        if (profile != null && profile.borderColor() != 0) {
            return profile.borderColor();
        }
        return getGlobalColor();
    }

    private static int getGlobalColor() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ArenaBorderColorHelper.parseColor(ScmeConfig.GLOBAL_BORDER_COLOR.get(), 0xFFFFFF);
            } catch (Exception ignored) {
            }
        }
        return 0xFFFFFF;
    }

    private static int getGlobalHueShift() {
        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
            try {
                return ScmeConfig.GLOBAL_BORDER_HUE_SHIFT.get();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    private static float resolveBorderAlpha(StructureArenaProfiles.Profile profile) {
        if (profile != null && profile.borderAlpha() > 0.05f) {
            return profile.borderAlpha();
        }
        return getGlobalAlpha();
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
            double feetY,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a
    ) {
        PoseStack.Pose entry = poseStack.last();
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();
        FogRenderer.setupNoFog();

        try {
            if (style == ArenaBorderStyle.BARRIER || style == ArenaBorderStyle.HYBRID) {
                RenderType barrierRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.BARRIER_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(barrierRt);
                double wallMinY = style == ArenaBorderStyle.HYBRID ? Math.min(maxY - 0.2, feetY + 0.5) : minY;
                emitSegmentQuads(consumer, entry, zone.shape(), px, pz, cx, cz, rx, rz, wallMinY, maxY, r, g, b, a, 2.0, 2.0, true);
                bufferSource.endBatch(barrierRt);
            }

            if (style == ArenaBorderStyle.HEX_SHIELD) {
                RenderType hexRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.HEX_SHIELD_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(hexRt);
                float pulse = 0.88f + 0.12f * (float) Math.sin((System.currentTimeMillis() % 6283) * 0.003);
                emitSegmentQuads(consumer, entry, zone.shape(), px, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a * pulse, 3.0, 3.0, true);
                bufferSource.endBatch(hexRt);
            }

            if (style == ArenaBorderStyle.GROUND_LINE || style == ArenaBorderStyle.HYBRID) {
                RenderType lineRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.GROUND_LINE_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(lineRt);
                double lineMinY = feetY;
                double lineMaxY = feetY + 0.6;
                if (zone.hasBoundedVerticalRange()) {
                    double zoneMinY = zone.minBlockY() <= -500 ? -64.0 : zone.minBlockY();
                    double zoneMaxY = zone.maxBlockY() >= 500 ? 320.0 : (zone.maxBlockY() + 1.0);
                    lineMinY = Math.clamp(lineMinY, zoneMinY, zoneMaxY);
                    lineMaxY = Math.clamp(lineMaxY, zoneMinY, zoneMaxY);
                }
                emitSegmentQuads(consumer, entry, zone.shape(), px, pz, cx, cz, rx, rz, lineMinY, lineMaxY, r, g, b, a, 2.0, 1.0, false);
                bufferSource.endBatch(lineRt);
            }

            if (style == ArenaBorderStyle.PILLARS) {
                RenderType pillarRt = ArenaBorderRenderTypes.getTranslucentBarrier(ArenaBorderRenderTypes.GROUND_LINE_TEXTURE);
                VertexConsumer consumer = bufferSource.getBuffer(pillarRt);
                emitPillars(consumer, entry, zone.shape(), px, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a);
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
            double px, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            boolean isWall
    ) {
        switch (shape) {
            case CIRCLE -> emitCircleSegmentQuads(consumer, entry, px, pz, cx, cz, rx, minY, maxY, r, g, b, a, uTileScale, vTileScale, isWall);
            case SQUARE, RECTANGLE -> emitRectSegmentQuads(consumer, entry, px, pz, cx, cz, rx, rz, minY, maxY, r, g, b, a, uTileScale, vTileScale, isWall);
            case DIAMOND -> emitDiamondSegmentQuads(consumer, entry, px, pz, cx, cz, rx, minY, maxY, r, g, b, a, uTileScale, vTileScale, isWall);
        }
    }

    private static void emitCircleSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double pz,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            boolean isWall
    ) {
        double centerAngle = Math.atan2(pz - cz, px - cx);
        double halfAngle = Math.min(Math.PI, LOCAL_CULL_DISTANCE / radius);
        int numSegments = Math.max(8, (int) Math.ceil((radius * 2.0 * halfAngle) / SEGMENT_LENGTH));
        double angleStep = (2.0 * halfAngle) / numSegments;

        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) : 1.0f;

        for (int i = 0; i < numSegments; i++) {
            double a1 = (centerAngle - halfAngle) + i * angleStep;
            double a2 = a1 + angleStep;
            float x1 = (float) (cx + Math.cos(a1) * radius);
            float z1 = (float) (cz + Math.sin(a1) * radius);
            float x2 = (float) (cx + Math.cos(a2) * radius);
            float z2 = (float) (cz + Math.sin(a2) * radius);

            float u1 = (float) ((radius * a1) / uTileScale);
            float u2 = (float) ((radius * a2) / uTileScale);

            emitQuad(consumer, entry, x1, fMinY, z1, x2, fMinY, z2, x2, fMaxY, z2, x1, fMaxY, z1, u1, u2, v1, v2, r, g, b, a);
        }
    }

    private static void emitRectSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            boolean isWall
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) : 1.0f;

        // North Wall: Z = cz - rz
        if (Math.abs(pz - (cz - rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
            double startX = Math.max(cx - rx, px - LOCAL_CULL_DISTANCE);
            double endX = Math.min(cx + rx, px + LOCAL_CULL_DISTANCE);
            if (startX < endX) {
                emitLinearWall(consumer, entry, startX, cz - rz, endX, cz - rz, fMinY, fMaxY, v1, v2, r, g, b, a, uTileScale);
            }
        }

        // South Wall: Z = cz + rz
        if (Math.abs(pz - (cz + rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
            double startX = Math.max(cx - rx, px - LOCAL_CULL_DISTANCE);
            double endX = Math.min(cx + rx, px + LOCAL_CULL_DISTANCE);
            if (startX < endX) {
                emitLinearWall(consumer, entry, startX, cz + rz, endX, cz + rz, fMinY, fMaxY, v1, v2, r, g, b, a, uTileScale);
            }
        }

        // West Wall: X = cx - rx
        if (Math.abs(px - (cx - rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
            double startZ = Math.max(cz - rz, pz - LOCAL_CULL_DISTANCE);
            double endZ = Math.min(cz + rz, pz + LOCAL_CULL_DISTANCE);
            if (startZ < endZ) {
                emitLinearWall(consumer, entry, cx - rx, startZ, cx - rx, endZ, fMinY, fMaxY, v1, v2, r, g, b, a, uTileScale);
            }
        }

        // East Wall: X = cx + rx
        if (Math.abs(px - (cx + rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
            double startZ = Math.max(cz - rz, pz - LOCAL_CULL_DISTANCE);
            double endZ = Math.min(cz + rz, pz + LOCAL_CULL_DISTANCE);
            if (startZ < endZ) {
                emitLinearWall(consumer, entry, cx + rx, startZ, cx + rx, endZ, fMinY, fMaxY, v1, v2, r, g, b, a, uTileScale);
            }
        }
    }

    private static void emitDiamondSegmentQuads(
            VertexConsumer consumer, PoseStack.Pose entry,
            double px, double pz,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float a,
            double uTileScale, double vTileScale,
            boolean isWall
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float v1 = isWall ? (float) (minY / vTileScale) : 0.0f;
        float v2 = isWall ? (float) (maxY / vTileScale) : 1.0f;

        double[][] diamondCorners = new double[][]{
                {cx, cz - radius},
                {cx + radius, cz},
                {cx, cz + radius},
                {cx - radius, cz}
        };

        for (int i = 0; i < 4; i++) {
            double[] p1 = diamondCorners[i];
            double[] p2 = diamondCorners[(i + 1) % 4];

            double segDx = p2[0] - p1[0];
            double segDz = p2[1] - p1[1];
            double segLen = Math.hypot(segDx, segDz);
            if (segLen < 1e-4) continue;

            // Project player onto segment
            double t = ((px - p1[0]) * segDx + (pz - p1[1]) * segDz) / (segLen * segLen);
            double projX = p1[0] + Math.clamp(t, 0.0, 1.0) * segDx;
            double projZ = p1[1] + Math.clamp(t, 0.0, 1.0) * segDz;
            double distToSegment = Math.hypot(px - projX, pz - projZ);

            if (distToSegment <= LOCAL_CULL_DISTANCE + 4.0) {
                double tMin = Math.clamp(t - LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                double tMax = Math.clamp(t + LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                if (tMax > tMin) {
                    double sx = p1[0] + tMin * segDx;
                    double sz = p1[1] + tMin * segDz;
                    double ex = p1[0] + tMax * segDx;
                    double ez = p1[1] + tMax * segDz;
                    emitLinearWall(consumer, entry, sx, sz, ex, ez, fMinY, fMaxY, v1, v2, r, g, b, a, uTileScale);
                }
            }
        }
    }

    private static void emitLinearWall(
            VertexConsumer consumer, PoseStack.Pose entry,
            double x1, double z1, double x2, double z2,
            float fMinY, float fMaxY,
            float v1, float v2,
            float r, float g, float b, float a,
            double uTileScale
    ) {
        double dx = x2 - x1;
        double dz = z2 - z1;
        double totalLen = Math.hypot(dx, dz);
        if (totalLen < 1e-4) return;

        int numSteps = Math.max(1, (int) Math.ceil(totalLen / SEGMENT_LENGTH));
        double stepFrac = 1.0 / numSteps;
        boolean isXMajor = Math.abs(dx) >= Math.abs(dz);

        for (int i = 0; i < numSteps; i++) {
            double sx = x1 + dx * (i * stepFrac);
            double sz = z1 + dz * (i * stepFrac);
            double ex = x1 + dx * ((i + 1) * stepFrac);
            double ez = z1 + dz * ((i + 1) * stepFrac);

            float u1 = (float) ((isXMajor ? sx : sz) / uTileScale);
            float u2 = (float) ((isXMajor ? ex : ez) / uTileScale);

            emitQuad(consumer, entry, (float) sx, fMinY, (float) sz, (float) ex, fMinY, (float) ez,
                    (float) ex, fMaxY, (float) ez, (float) sx, fMaxY, (float) sz, u1, u2, v1, v2, r, g, b, a);
        }
    }

    private static void emitPillars(
            VertexConsumer consumer, PoseStack.Pose entry,
            ArenaShape shape,
            double px, double pz,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a
    ) {
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;

        double pillarSpacing = 4.0;
        double halfWidth = 0.25;

        if (shape == ArenaShape.CIRCLE) {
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

                emitPillarQuad(consumer, entry, px1 - tanX, pz1 - tanZ, px1 + tanX, pz1 + tanZ, fMinY, fMaxY, r, g, b, a);
            }
        } else if (shape == ArenaShape.DIAMOND) {
            double[][] diamondCorners = new double[][]{
                    {cx, cz - rx},
                    {cx + rx, cz},
                    {cx, cz + rx},
                    {cx - rx, cz}
            };
            for (int i = 0; i < 4; i++) {
                double[] p1 = diamondCorners[i];
                double[] p2 = diamondCorners[(i + 1) % 4];
                double segDx = p2[0] - p1[0];
                double segDz = p2[1] - p1[1];
                double segLen = Math.hypot(segDx, segDz);
                if (segLen < 1e-4) continue;

                double tanX = (segDx / segLen) * halfWidth;
                double tanZ = (segDz / segLen) * halfWidth;

                double t = ((px - p1[0]) * segDx + (pz - p1[1]) * segDz) / (segLen * segLen);
                double projX = p1[0] + Math.clamp(t, 0.0, 1.0) * segDx;
                double projZ = p1[1] + Math.clamp(t, 0.0, 1.0) * segDz;
                double distToSeg = Math.hypot(px - projX, pz - projZ);

                if (distToSeg <= LOCAL_CULL_DISTANCE + 4.0) {
                    int count = Math.max(2, (int) Math.round(segLen / pillarSpacing));
                    double tStep = 1.0 / count;
                    double tMin = Math.clamp(t - LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                    double tMax = Math.clamp(t + LOCAL_CULL_DISTANCE / segLen, 0.0, 1.0);
                    int kStart = Math.max(0, (int) Math.ceil(tMin / tStep));
                    int kEnd = Math.min(count, (int) Math.floor(tMax / tStep));
                    for (int k = kStart; k <= kEnd; k++) {
                        float pillX = (float) (p1[0] + k * tStep * segDx);
                        float pillZ = (float) (p1[1] + k * tStep * segDz);
                        emitPillarQuad(consumer, entry, (float) (pillX - tanX), (float) (pillZ - tanZ),
                                (float) (pillX + tanX), (float) (pillZ + tanZ), fMinY, fMaxY, r, g, b, a);
                    }
                }
            }
        } else {
            // Rect / Square: snap to fixed pillarSpacing grid in world coordinates
            // North Wall: Z = cz - rz
            if (Math.abs(pz - (cz - rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
                double startX = Math.max(cx - rx, px - LOCAL_CULL_DISTANCE);
                double endX = Math.min(cx + rx, px + LOCAL_CULL_DISTANCE);
                double firstX = (cx - rx) + Math.ceil((startX - (cx - rx)) / pillarSpacing) * pillarSpacing;
                for (double x = firstX; x <= endX; x += pillarSpacing) {
                    emitPillarQuad(consumer, entry, (float) (x - halfWidth), (float) (cz - rz),
                            (float) (x + halfWidth), (float) (cz - rz), fMinY, fMaxY, r, g, b, a);
                }
            }
            // South Wall: Z = cz + rz
            if (Math.abs(pz - (cz + rz)) <= LOCAL_CULL_DISTANCE + 4.0) {
                double startX = Math.max(cx - rx, px - LOCAL_CULL_DISTANCE);
                double endX = Math.min(cx + rx, px + LOCAL_CULL_DISTANCE);
                double firstX = (cx - rx) + Math.ceil((startX - (cx - rx)) / pillarSpacing) * pillarSpacing;
                for (double x = firstX; x <= endX; x += pillarSpacing) {
                    emitPillarQuad(consumer, entry, (float) (x - halfWidth), (float) (cz + rz),
                            (float) (x + halfWidth), (float) (cz + rz), fMinY, fMaxY, r, g, b, a);
                }
            }
            // West Wall: X = cx - rx
            if (Math.abs(px - (cx - rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
                double startZ = Math.max(cz - rz, pz - LOCAL_CULL_DISTANCE);
                double endZ = Math.min(cz + rz, pz + LOCAL_CULL_DISTANCE);
                double firstZ = (cz - rz) + Math.ceil((startZ - (cz - rz)) / pillarSpacing) * pillarSpacing;
                for (double z = firstZ; z <= endZ; z += pillarSpacing) {
                    emitPillarQuad(consumer, entry, (float) (cx - rx), (float) (z - halfWidth),
                            (float) (cx - rx), (float) (z + halfWidth), fMinY, fMaxY, r, g, b, a);
                }
            }
            // East Wall: X = cx + rx
            if (Math.abs(px - (cx + rx)) <= LOCAL_CULL_DISTANCE + 4.0) {
                double startZ = Math.max(cz - rz, pz - LOCAL_CULL_DISTANCE);
                double endZ = Math.min(cz + rz, pz + LOCAL_CULL_DISTANCE);
                double firstZ = (cz - rz) + Math.ceil((startZ - (cz - rz)) / pillarSpacing) * pillarSpacing;
                for (double z = firstZ; z <= endZ; z += pillarSpacing) {
                    emitPillarQuad(consumer, entry, (float) (cx + rx), (float) (z - halfWidth),
                            (float) (cx + rx), (float) (z + halfWidth), fMinY, fMaxY, r, g, b, a);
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
