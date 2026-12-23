package com.eldodoron.scme.client;

import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

/**
 * Renders in-world 3D debug outlines for active SCME Arena Zones:
 * <ul>
 *     <li>Green: Enter Box (Activation Volume)</li>
 *     <li>Orange: Exit Box (Hysteresis Release Boundary)</li>
 *     <li>Yellow: Locked Chunk Grid (Columns in active Tracking View)</li>
 *     <li>Purple: Structure &amp; Arena Center Indicator (Vertical Axis Pillar, Crosshairs &amp; 3D Center Marker)</li>
 *     <li>White: Optional Structure Piece Boxes &amp; Full Bounding Box (spot gaps and courtyard dead zones)</li>
 * </ul>
 * Zero CPU/GPU overhead when outline is toggled off (default).
 */
public final class ArenaOutlineRenderer {

    private static final int CIRCLE_SEGMENTS = 32;

    private ArenaOutlineRenderer() {
    }

    public static void onRenderLevelStage(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) {
            return;
        }

        if (!ClientArenaState.isDeveloperToolsEnabled() || !ClientArenaState.isOutlineVisible()) {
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

        PoseStack poseStack = event.getPoseStack();
        Vec3 camPos = event.getCamera().getPosition();
        MultiBufferSource.BufferSource bufferSource = mc.renderBuffers().bufferSource();
        VertexConsumer consumer = bufferSource.getBuffer(RenderType.lines());

        poseStack.pushPose();
        poseStack.translate(-camPos.x, -camPos.y, -camPos.z);

        renderActiveZoneOutlines(poseStack, consumer, zone, mc);

        poseStack.popPose();
        float prevFogStart = RenderSystem.getShaderFogStart();
        float prevFogEnd = RenderSystem.getShaderFogEnd();
        FogRenderer.setupNoFog();
        bufferSource.endBatch(RenderType.lines());
        RenderSystem.setShaderFogStart(prevFogStart);
        RenderSystem.setShaderFogEnd(prevFogEnd);
    }

    private static void renderActiveZoneOutlines(PoseStack poseStack, VertexConsumer consumer, ArenaZone zone, Minecraft mc) {
        double cx = zone.centerBlockX();
        double cz = zone.centerBlockZ();
        double enterYMin = zone.minBlockY() <= -500 ? mc.level.getMinBuildHeight() : zone.minBlockY();
        double enterYMax = zone.maxBlockY() >= 500 ? mc.level.getMaxBuildHeight() : (zone.maxBlockY() + 1.0);
        double exitYMin = zone.minBlockY() <= -500 ? mc.level.getMinBuildHeight() : (zone.minBlockY() - zone.verticalExitBufferBlocks());
        double exitYMax = zone.maxBlockY() >= 500 ? mc.level.getMaxBuildHeight() : (zone.maxBlockY() + zone.verticalExitBufferBlocks() + 1.0);

        ArenaShape shape = zone.shape();

        // 1. Enter Box (Green: 0.1, 1.0, 0.2, 0.95)
        renderShapeOutline(
                poseStack, consumer, shape,
                cx, cz,
                zone.enterRadiusBlocks(), zone.enterRadiusBlocksZ(),
                enterYMin, enterYMax,
                0.1F, 1.0F, 0.2F, 0.95F
        );

        // 2. Exit Box (Orange: 1.0, 0.55, 0.0, 0.95)
        renderShapeOutline(
                poseStack, consumer, shape,
                cx, cz,
                zone.exitRadiusBlocks(), zone.exitRadiusBlocksZ(),
                exitYMin, exitYMax,
                1.0F, 0.55F, 0.0F, 0.95F
        );

        // 3. Locked Chunk Grid (Yellow: 1.0, 0.85, 0.1, 0.25)
        renderChunkGrid(poseStack, consumer, zone, exitYMin, exitYMax);

        // 4. Structure & Arena Center Marker (Magenta: 1.0, 0.15, 0.9, 1.0)
        double midY = zone.hasBoundedVerticalRange()
                ? (exitYMin + exitYMax) / 2.0
                : Math.clamp(mc.player.getY(), exitYMin + 2.0, exitYMax - 2.0);
        renderCenterIndicator(poseStack, consumer, cx, cz, exitYMin, exitYMax, midY, 1.0F, 0.15F, 0.9F, 1.0F);
    }

    private static void renderShapeOutline(
            PoseStack poseStack, VertexConsumer consumer, ArenaShape shape,
            double cx, double cz,
            double rx, double rz,
            double minY, double maxY,
            float r, float g, float b, float a
    ) {
        switch (shape) {
            case SQUARE, RECTANGLE -> {
                double minX = cx - rx;
                double maxX = cx + rx;
                double minZ = cz - rz;
                double maxZ = cz + rz;
                LevelRenderer.renderLineBox(poseStack, consumer, minX, minY, minZ, maxX, maxY, maxZ, r, g, b, a);
            }
            case CIRCLE -> renderCircleCage(poseStack, consumer, cx, cz, rx, minY, maxY, r, g, b, a);
            case DIAMOND -> renderDiamondCage(poseStack, consumer, cx, cz, rx, minY, maxY, r, g, b, a);
        }
    }

    private static void renderCircleCage(
            PoseStack poseStack, VertexConsumer consumer,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float a
    ) {
        PoseStack.Pose entry = poseStack.last();
        double step = 2.0 * Math.PI / CIRCLE_SEGMENTS;

        for (int i = 0; i < CIRCLE_SEGMENTS; i++) {
            double angle1 = i * step;
            double angle2 = (i + 1) * step;
            float x1 = (float) (cx + Math.cos(angle1) * radius);
            float z1 = (float) (cz + Math.sin(angle1) * radius);
            float x2 = (float) (cx + Math.cos(angle2) * radius);
            float z2 = (float) (cz + Math.sin(angle2) * radius);

            // Bottom ring
            drawLine(consumer, entry, x1, (float) minY, z1, x2, (float) minY, z2, r, g, b, a);
            // Top ring
            drawLine(consumer, entry, x1, (float) maxY, z1, x2, (float) maxY, z2, r, g, b, a);

            // 8 vertical pillars
            if (i % 4 == 0) {
                drawLine(consumer, entry, x1, (float) minY, z1, x1, (float) maxY, z1, r, g, b, a);
            }
        }
    }

    private static void renderDiamondCage(
            PoseStack poseStack, VertexConsumer consumer,
            double cx, double cz, double radius,
            double minY, double maxY,
            float r, float g, float b, float a
    ) {
        PoseStack.Pose entry = poseStack.last();
        float xN = (float) cx;
        float zN = (float) (cz - radius);
        float xE = (float) (cx + radius);
        float zE = (float) cz;
        float xS = (float) cx;
        float zS = (float) (cz + radius);
        float xW = (float) (cx - radius);
        float zW = (float) cz;

        // Bottom ring
        drawLine(consumer, entry, xN, (float) minY, zN, xE, (float) minY, zE, r, g, b, a);
        drawLine(consumer, entry, xE, (float) minY, zE, xS, (float) minY, zS, r, g, b, a);
        drawLine(consumer, entry, xS, (float) minY, zS, xW, (float) minY, zW, r, g, b, a);
        drawLine(consumer, entry, xW, (float) minY, zW, xN, (float) minY, zN, r, g, b, a);

        // Top ring
        drawLine(consumer, entry, xN, (float) maxY, zN, xE, (float) maxY, zE, r, g, b, a);
        drawLine(consumer, entry, xE, (float) maxY, zE, xS, (float) maxY, zS, r, g, b, a);
        drawLine(consumer, entry, xS, (float) maxY, zS, xW, (float) maxY, zW, r, g, b, a);
        drawLine(consumer, entry, xW, (float) maxY, zW, xN, (float) maxY, zN, r, g, b, a);

        // 4 vertical corners
        drawLine(consumer, entry, xN, (float) minY, zN, xN, (float) maxY, zN, r, g, b, a);
        drawLine(consumer, entry, xE, (float) minY, zE, xE, (float) maxY, zE, r, g, b, a);
        drawLine(consumer, entry, xS, (float) minY, zS, xS, (float) maxY, zS, r, g, b, a);
        drawLine(consumer, entry, xW, (float) minY, zW, xW, (float) maxY, zW, r, g, b, a);
    }

    private static void renderChunkGrid(PoseStack poseStack, VertexConsumer consumer, ArenaZone zone, double minY, double maxY) {
        int minChunkX = zone.centerChunkX() - zone.chunkTrackingRadiusX();
        int maxChunkX = zone.centerChunkX() + zone.chunkTrackingRadiusX();
        int minChunkZ = zone.centerChunkZ() - zone.chunkTrackingRadiusZ();
        int maxChunkZ = zone.centerChunkZ() + zone.chunkTrackingRadiusZ();

        for (int chX = minChunkX; chX <= maxChunkX; chX++) {
            for (int chZ = minChunkZ; chZ <= maxChunkZ; chZ++) {
                if (zone.containsRenderableChunk(chX, chZ)) {
                    double bMinX = chX << 4;
                    double bMaxX = bMinX + 16;
                    double bMinZ = chZ << 4;
                    double bMaxZ = bMinZ + 16;
                    LevelRenderer.renderLineBox(poseStack, consumer, bMinX, minY, bMinZ, bMaxX, maxY, bMaxZ, 1.0F, 0.85F, 0.1F, 0.25F);
                }
            }
        }
    }

    /**
     * Renders a prominent visual indicator at the physical/chunk center of the structure or arena:
     * <ul>
     *     <li>A full vertical axis pillar from floor to ceiling.</li>
     *     <li>Offset column struts (0.25m) so the pillar remains visible from great distances without rasterizer clipping.</li>
     *     <li>Horizontal crosshair reticles on floor and ceiling (radius: 4 blocks).</li>
     *     <li>Center 3D crosshair at mid-height (arm radius: 3 blocks).</li>
     *     <li>A distinct 3D wireframe center cube marker (2x2x2 blocks) centered at (cx, midY, cz).</li>
     * </ul>
     */
    private static void renderCenterIndicator(
            PoseStack poseStack, VertexConsumer consumer,
            double cx, double cz,
            double minY, double maxY, double midY,
            float r, float g, float b, float a
    ) {
        PoseStack.Pose entry = poseStack.last();
        float fcx = (float) cx;
        float fcz = (float) cz;
        float fMinY = (float) minY;
        float fMaxY = (float) maxY;
        float fMidY = (float) midY;

        // 1. Central vertical axis pillar from bottom to top
        drawLine(consumer, entry, fcx, fMinY, fcz, fcx, fMaxY, fcz, r, g, b, a);

        // 2. Thickened column corner struts (offset 0.25 blocks) so the pillar doesn't vanish at a distance
        float o = 0.25F;
        drawLine(consumer, entry, fcx - o, fMinY, fcz - o, fcx - o, fMaxY, fcz - o, r, g, b, a * 0.7F);
        drawLine(consumer, entry, fcx + o, fMinY, fcz - o, fcx + o, fMaxY, fcz - o, r, g, b, a * 0.7F);
        drawLine(consumer, entry, fcx + o, fMinY, fcz + o, fcx + o, fMaxY, fcz + o, r, g, b, a * 0.7F);
        drawLine(consumer, entry, fcx - o, fMinY, fcz + o, fcx - o, fMaxY, fcz + o, r, g, b, a * 0.7F);

        // 3. Horizontal crosshair reticles at floor (minY) and ceiling (maxY) with radius 4 blocks
        float arm = 4.0F;
        drawLine(consumer, entry, fcx - arm, fMinY, fcz, fcx + arm, fMinY, fcz, r, g, b, a);
        drawLine(consumer, entry, fcx, fMinY, fcz - arm, fcx, fMinY, fcz + arm, r, g, b, a);
        drawLine(consumer, entry, fcx - arm, fMaxY, fcz, fcx + arm, fMaxY, fcz, r, g, b, a);
        drawLine(consumer, entry, fcx, fMaxY, fcz - arm, fcx, fMaxY, fcz + arm, r, g, b, a);

        // 4. Center 3D crosshair at mid-height (arm radius: 3 blocks)
        float cArm = 3.0F;
        drawLine(consumer, entry, fcx - cArm, fMidY, fcz, fcx + cArm, fMidY, fcz, r, g, b, a);
        drawLine(consumer, entry, fcx, fMidY - cArm, fcz, fcx, fMidY + cArm, fcz, r, g, b, a);
        drawLine(consumer, entry, fcx, fMidY, fcz - cArm, fcx, fMidY, fcz + cArm, r, g, b, a);

        // 5. Distinct 3D center cube marker (2x2x2 cube) centered at (cx, midY, cz)
        LevelRenderer.renderLineBox(
                poseStack, consumer,
                cx - 1.0, midY - 1.0, cz - 1.0,
                cx + 1.0, midY + 1.0, cz + 1.0,
                r, g, b, a
        );
    }

    private static void drawLine(
            VertexConsumer consumer, PoseStack.Pose entry,
            float x1, float y1, float z1,
            float x2, float y2, float z2,
            float r, float g, float b, float a
    ) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        float nx = len > 1.0E-5F ? dx / len : 0.0F;
        float ny = len > 1.0E-5F ? dy / len : 1.0F;
        float nz = len > 1.0E-5F ? dz / len : 0.0F;

        consumer.addVertex(entry, x1, y1, z1).setColor(r, g, b, a).setNormal(entry, nx, ny, nz);
        consumer.addVertex(entry, x2, y2, z2).setColor(r, g, b, a).setNormal(entry, nx, ny, nz);
    }
}
