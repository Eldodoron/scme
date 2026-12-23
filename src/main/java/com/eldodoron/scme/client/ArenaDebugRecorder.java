package com.eldodoron.scme.client;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.client.compat.AtmosphericsCompat;
import com.eldodoron.scme.client.compat.DistantHorizonsCompat;
import com.eldodoron.scme.client.fog.ArenaFogRenderer;
import com.eldodoron.scme.core.ArenaZone;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.Util;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Live Telemetry & Game State Snapshot Recorder for Spatial Chunk Management Engine (SCME) development and debugging.
 * <p>
 * Captures real-time client/server chunk state, Sodium/Vanilla section counts, camera vs. arena
 * coordinates, and shader fog parameters into:
 * <ul>
 *     <li>{@code scme_debug/latest_snapshot.json} (updated automatically)</li>
 *     <li>{@code scme_debug/snapshots/snapshot_<timestamp>_<reason>.json}</li>
 *     <li>{@code latest.log} diagnostic lines on arena entry/exit/manual dump</li>
 *     <li>Vanilla {@code F3} debug screen and {@code /scme debug} live overlay</li>
 * </ul>
 */
public final class ArenaDebugRecorder {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final DateTimeFormatter TS_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS");
    private static final Object SNAPSHOT_IO_LOCK = new Object();

    public static Path getDebugDirectory(Minecraft mc) {
        return mc.gameDirectory.toPath().resolve("scme_debug");
    }

    // Live frame-captured fog & rendering telemetry
    private static volatile float lastTerrainFogStart = -1.0F;
    private static volatile float lastTerrainFogEnd = -1.0F;
    private static volatile float lastSkyFogStart = -1.0F;
    private static volatile float lastSkyFogEnd = -1.0F;
    private static volatile String lastFogShape = "UNKNOWN";
    private static volatile boolean lastBossWorldFogRaw = false;
    private static volatile boolean lastBossWorldFogSuppressed = false;
    private static volatile float lastFarEdgeDist = -1.0F;
    private static volatile float lastFarCornerDist = -1.0F;
    private static volatile float lastSodiumSearchDistance = -1.0F;

    // Telemetry release reason & boss entity diagnostics
    private static volatile String lastReleaseReason = "NONE";
    private static volatile String lastBossMatchedEntity = "NONE";

    // Tick counters for automatic post-activation settling capture & periodic latest_snapshot refresh
    private static int ticksSinceActivation = -1;
    private static int periodicRefreshTicks = 0;

    private ArenaDebugRecorder() {
    }

    public static void recordReleaseReason(String reason) {
        lastReleaseReason = (reason != null && !reason.isBlank()) ? reason : "NONE";
    }

    public static String getLastReleaseReason() {
        return lastReleaseReason;
    }

    public static void recordBossMatchedEntity(String entity) {
        lastBossMatchedEntity = (entity != null && !entity.isBlank()) ? entity : "NONE";
    }

    public static String getLastBossMatchedEntity() {
        return lastBossMatchedEntity;
    }

    public static void recordFogState(
            boolean isSkyMode,
            float fogStart,
            float fogEnd,
            FogShape shape,
            boolean bossFogRaw,
            boolean bossFogSuppressed,
            float farEdgeDist,
            float farCornerDist
    ) {
        if (!ClientArenaState.isDeveloperToolsEnabled()) {
            return;
        }
        if (isSkyMode) {
            lastSkyFogStart = fogStart;
            lastSkyFogEnd = fogEnd;
        } else {
            lastTerrainFogStart = fogStart;
            lastTerrainFogEnd = fogEnd;
        }
        lastFogShape = shape != null ? shape.name() : "NULL";
        lastBossWorldFogRaw = bossFogRaw;
        lastBossWorldFogSuppressed = bossFogSuppressed;
        lastFarEdgeDist = farEdgeDist;
        lastFarCornerDist = farCornerDist;
    }

    public static void recordSodiumSearchDistance(float searchDistance) {
        if (!ClientArenaState.isDeveloperToolsEnabled()) {
            return;
        }
        lastSodiumSearchDistance = searchDistance;
    }

    public static void onArenaActivated(ArenaZone zone) {
        if (!ClientArenaState.isDeveloperToolsEnabled() || !ClientArenaState.isDebugOverlayVisible()) {
            return;
        }
        ticksSinceActivation = 0;
        periodicRefreshTicks = 0;
        captureSnapshot("LOCK_ACTIVATED", false);
    }

    public static void onArenaReleased(ArenaZone previousZone) {
        ticksSinceActivation = -1;
        if (!ClientArenaState.isDeveloperToolsEnabled() || !ClientArenaState.isDebugOverlayVisible()) {
            return;
        }
        String reasonTag = "NONE".equalsIgnoreCase(lastReleaseReason) ? "" : "_" + lastReleaseReason;
        captureSnapshot("LOCK_RELEASED" + reasonTag, false);
    }

    public static void onClientTick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return;
        }

        if (!ClientArenaState.isDeveloperToolsEnabled() || !ClientArenaState.isDebugOverlayVisible()) {
            ticksSinceActivation = -1;
            return;
        }

        if (ticksSinceActivation >= 0) {
            ticksSinceActivation++;
            // Automatically capture a settled snapshot 1 second (20 ticks) after entering the arena
            if (ticksSinceActivation == 20) {
                captureSnapshot("LOCK_SETTLED_20T", false);
            } else if (ticksSinceActivation == 60) {
                captureSnapshot("LOCK_SETTLED_60T", false);
            }
        }

        if (ClientArenaState.isActive()) {
            periodicRefreshTicks++;
            if (periodicRefreshTicks >= 60) {
                periodicRefreshTicks = 0;
                writeLatestSnapshotSilently("PERIODIC_ACTIVE");
            }
        }
    }

    /**
     * Captures a complete JSON telemetry snapshot (and optional screenshot) to disk.
     */
    public static Path captureSnapshot(String reason, boolean takeScreenshot) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return null;
        }

        Map<String, Object> data = collectTelemetryMap(reason);
        String json = GSON.toJson(data);

        Path debugDir = getDebugDirectory(mc);
        Path snapshotsDir = debugDir.resolve("snapshots");
        String timestamp = LocalDateTime.now().format(TS_FORMAT);
        String safeReason = reason.replaceAll("[^a-zA-Z0-9_-]", "_");

        try {
            Path historyFile = snapshotsDir.resolve("snapshot_" + timestamp + "_" + safeReason + ".json");
            synchronized (SNAPSHOT_IO_LOCK) {
                Files.createDirectories(snapshotsDir);
                Path latestFile = debugDir.resolve("latest_snapshot.json");
                Files.writeString(latestFile, json, StandardCharsets.UTF_8);
                Files.writeString(historyFile, json, StandardCharsets.UTF_8);
            }

            Scme.LOGGER.info(
                    "[SCME Debug] [{}] Snapshot saved -> {} | {}",
                    reason,
                    historyFile.getFileName(),
                    buildOneLineSummary()
            );

            if (takeScreenshot && mc.getMainRenderTarget() != null) {
                String screenshotName = "screenshot_" + timestamp + "_" + safeReason + ".png";
                Screenshot.grab(
                        mc.gameDirectory,
                        screenshotName,
                        mc.getMainRenderTarget(),
                        msg -> Scme.LOGGER.info("[SCME Debug] Screenshot captured: {}", msg.getString())
                );
            }

            return historyFile;
        } catch (IOException e) {
            Scme.LOGGER.error("[SCME Debug] Failed to write debug snapshot", e);
            return null;
        }
    }

    private static void writeLatestSnapshotSilently(String reason) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null) {
            return;
        }
        Map<String, Object> data = collectTelemetryMap(reason);
        String json = GSON.toJson(data);
        Path debugDir = getDebugDirectory(mc);
        Util.ioPool().execute(() -> {
            synchronized (SNAPSHOT_IO_LOCK) {
                try {
                    Files.createDirectories(debugDir);
                    Files.writeString(debugDir.resolve("latest_snapshot.json"), json, StandardCharsets.UTF_8);
                } catch (IOException ignored) {
                }
            }
        });
    }

    public static String buildOneLineSummary() {
        Minecraft mc = Minecraft.getInstance();
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (mc == null || mc.player == null || mc.level == null) {
            return "No active level";
        }
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 camPos = cam.getPosition();
        String zoneStr = zone != null
                ? String.format(Locale.ROOT, "%s [%d,%d] (R=%d, TrackR=%d)", zone.id(), zone.centerChunkX(), zone.centerChunkZ(), zone.chunkRadius(), zone.chunkTrackingRadius())
                : "STANDBY";
        return String.format(
                Locale.ROOT,
                "Arena=%s | Pos=(%.1f, %.1f, %.1f) | Cam=(%.1f, %.1f, %.1f) | Dist=%.1fm | Fog=[%.1f..%.1f %s, BossSuppressed=%s] | Chunks=%d | Sections=%d (%s)",
                zoneStr,
                mc.player.getX(), mc.player.getY(), mc.player.getZ(),
                camPos.x, camPos.y, camPos.z,
                zone != null ? zone.distanceToCenterBlocks(camPos.x, camPos.z) : 0.0,
                lastTerrainFogStart, lastTerrainFogEnd, lastFogShape, lastBossWorldFogSuppressed,
                mc.level.getChunkSource().getLoadedChunksCount(),
                mc.levelRenderer.countRenderedSections(),
                mc.levelRenderer.getSectionStatistics()
        );
    }

    public static List<String> buildOverlayLines() {
        List<String> lines = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null) {
            return lines;
        }

        ArenaZone zone = ClientArenaState.getActiveZone();
        Camera cam = mc.gameRenderer.getMainCamera();
        Vec3 camPos = cam.getPosition();
        BlockPos camBlock = cam.getBlockPosition();
        int camChunkX = SectionPos.blockToSectionCoord(camBlock.getX());
        int camChunkZ = SectionPos.blockToSectionCoord(camBlock.getZ());
        boolean camChunkLoaded = mc.level.getChunkSource().getChunkNow(camChunkX, camChunkZ) != null;
        boolean camSectionReady = mc.levelRenderer.isSectionCompiled(camBlock);

        lines.add("=== [SCME Telemetry] ===");
        lines.add("Global Mode: " + com.eldodoron.scme.core.ArenaActivationMode.getGlobalMode().id());
        if (zone != null) {
            double dist = zone.distanceToCenterBlocks(mc.player.getX(), mc.player.getZ());
            String radiusStr = zone.shape() == com.eldodoron.scme.core.ArenaShape.RECTANGLE
                    ? zone.chunkRadius() + "x" + zone.chunkRadiusZ()
                    : String.valueOf(zone.chunkRadius());
            lines.add(String.format(Locale.ROOT, "Arena: %s [%d, %d] (%s R=%s | TrackR=%d)",
                    zone.displayName(), zone.centerChunkX(), zone.centerChunkZ(),
                    zone.shape().displayName(), radiusStr, zone.chunkTrackingRadius()));
            if (zone.hasBoundedVerticalRange()) {
                int exitBelow = zone.minBlockY() - zone.verticalExitBufferBlocks();
                int exitAbove = zone.maxBlockY() + zone.verticalExitBufferBlocks();
                String structId = com.eldodoron.scme.core.ArenaDetector.extractStructureIdFromZone(zone);
                com.eldodoron.scme.core.StructureArenaProfiles.Profile prof = structId != null
                        ? com.eldodoron.scme.core.StructureArenaProfiles.getProfile(structId)
                        : null;
                net.minecraft.world.level.levelgen.structure.BoundingBox rawBox =
                        com.eldodoron.scme.core.ArenaDetector.getCachedStructureBox(zone.dimensionId(), zone.id());
                String rawStr = rawBox != null ? String.format(Locale.ROOT, "Raw:[%d..%d] ", rawBox.minY(), rawBox.maxY()) : "";
                String tuneStr = prof != null
                        ? String.format(Locale.ROOT, "Sky:+%d VLeave:+%d", prof.extraSkyHeadroomBlocks(), zone.verticalExitBufferBlocks())
                        : String.format(Locale.ROOT, "VLeave:+%d", zone.verticalExitBufferBlocks());
                lines.add(String.format(Locale.ROOT, "Player Y: %.1f | %sEnterY:[%d..%d] | ExitY:[%d..%d] (%s)",
                        mc.player.getY(), rawStr, zone.minBlockY(), zone.maxBlockY(), exitBelow, exitAbove, tuneStr));
            } else {
                lines.add(String.format(Locale.ROOT, "Player Y: %.1f | Structure Y: [Unbounded / World Height]",
                        mc.player.getY()));
            }
            lines.add(String.format(Locale.ROOT, "Dist to Center: %.1fm (Enter: %dm | Exit: %dm)",
                    dist, zone.enterRadiusBlocks(), zone.exitRadiusBlocks()));
            lines.add(String.format(Locale.ROOT, "Arena Edge/Corner: Edge=%.1fm | Corner=%.1fm",
                    lastFarEdgeDist, lastFarCornerDist));
        } else {
            lines.add("Arena: STANDBY (Player-Centric Mode)");
        }

        if (!"NONE".equalsIgnoreCase(lastReleaseReason)) {
            lines.add("Last Release Reason: " + lastReleaseReason);
        }
        if (!"NONE".equalsIgnoreCase(lastBossMatchedEntity)) {
            lines.add("Boss Entity: " + lastBossMatchedEntity);
        }

        lines.add(String.format(Locale.ROOT, "Cam: (%.1f, %.1f, %.1f) Chunk[%d, %d] 3rdPerson=%s",
                camPos.x, camPos.y, camPos.z, camChunkX, camChunkZ, cam.isDetached()));
        lines.add(String.format(Locale.ROOT, "Fog Terrain: [%.1f -> %.1f] Shape=%s | Sky: [%.1f -> %.1f]",
                lastTerrainFogStart, lastTerrainFogEnd, lastFogShape, lastSkyFogStart, lastSkyFogEnd));
        lines.add(String.format(Locale.ROOT, "Boss World Fog: Raw=%s | Suppressed=%s | SodiumSearch=%.0fm",
                lastBossWorldFogRaw, lastBossWorldFogSuppressed, lastSodiumSearchDistance));
        lines.add(String.format(Locale.ROOT, "Client Chunks: %d | VisSections: %d | CamChunkLoaded=%s | CamSecReady=%s",
                mc.level.getChunkSource().getLoadedChunksCount(),
                mc.levelRenderer.countRenderedSections(),
                camChunkLoaded,
                camSectionReady));
        if (DistantHorizonsCompat.isLoaded()) {
            boolean borderFixActive = DistantHorizonsCompat.isVanillaFadeOverrideActive()
                    || DistantHorizonsCompat.isOverdrawOverrideActive()
                    || DistantHorizonsCompat.isDitherFadeOverrideActive();
            String pushbackSuffix = DistantHorizonsCompat.isExitPushbackActive()
                    ? String.format(Locale.ROOT, " | Pushback=R%d(%.2f)",
                            DistantHorizonsCompat.getExitPushbackSettledChunks(),
                            DistantHorizonsCompat.getExitPushbackTargetOverdraw())
                    : "";
            lines.add(String.format(Locale.ROOT,
                    "Distant Horizons: API v%s | LODs=%s | VanillaFogOverride=%s | RenderOverride=%s | BorderFix=%s%s",
                    DistantHorizonsCompat.getApiVersion(),
                    DistantHorizonsCompat.shouldSuppressDhLods() ? "HIDDEN" : "VISIBLE",
                    DistantHorizonsCompat.isVanillaFogOverrideActive(),
                    DistantHorizonsCompat.isRenderingOverrideActive(),
                    borderFixActive,
                    pushbackSuffix));
        }
        if (AtmosphericsCompat.isLoaded()) {
            lines.add(String.format(Locale.ROOT, "Atmospherics: Active=%s | Mode=%s | PreFog=[%.1f -> %.1f]",
                    AtmosphericsCompat.isAtmosphericsActive(),
                    AtmosphericsCompat.getConfiguredFogMode().id(),
                    AtmosphericsCompat.getLastPreFogStart(),
                    AtmosphericsCompat.getLastPreFogEnd()));
        }
        return lines;
    }

    public static Map<String, Object> collectTelemetryMap(String reason) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("timestamp", LocalDateTime.now().toString());
        root.put("reason", reason);
        root.put("releaseReason", lastReleaseReason);
        root.put("bossMatchedEntity", lastBossMatchedEntity);

        Minecraft mc = Minecraft.getInstance();
        ArenaZone zone = ClientArenaState.getActiveZone();

        Map<String, Object> arenaMap = new LinkedHashMap<>();
        arenaMap.put("active", zone != null);
        arenaMap.put("releaseReason", lastReleaseReason);
        arenaMap.put("bossMatchedEntity", lastBossMatchedEntity);
        if (zone != null) {
            arenaMap.put("id", zone.id());
            arenaMap.put("displayName", zone.displayName());
            arenaMap.put("dimension", zone.dimensionId().toString());
            arenaMap.put("centerChunkX", zone.centerChunkX());
            arenaMap.put("centerChunkZ", zone.centerChunkZ());
            arenaMap.put("centerBlockX", zone.centerBlockX());
            arenaMap.put("centerBlockZ", zone.centerBlockZ());
            arenaMap.put("chunkRadius", zone.chunkRadius());
            arenaMap.put("chunkRadiusZ", zone.chunkRadiusZ());
            arenaMap.put("shape", zone.shape().id());
            arenaMap.put("chunkTrackingRadius", zone.chunkTrackingRadius());
            arenaMap.put("enterRadiusBlocks", zone.enterRadiusBlocks());
            arenaMap.put("enterRadiusBlocksZ", zone.enterRadiusBlocksZ());
            arenaMap.put("exitRadiusBlocks", zone.exitRadiusBlocks());
            arenaMap.put("exitRadiusBlocksZ", zone.exitRadiusBlocksZ());
            arenaMap.put("minBlockY", zone.minBlockY());
            arenaMap.put("maxBlockY", zone.maxBlockY());
            arenaMap.put("verticalExitBufferBlocks", zone.verticalExitBufferBlocks());
            arenaMap.put("exitMinBlockY", zone.minBlockY() - zone.verticalExitBufferBlocks());
            arenaMap.put("exitMaxBlockY", zone.maxBlockY() + zone.verticalExitBufferBlocks());
            net.minecraft.world.level.levelgen.structure.BoundingBox rawBox =
                    com.eldodoron.scme.core.ArenaDetector.getCachedStructureBox(zone.dimensionId(), zone.id());
            if (rawBox != null) {
                arenaMap.put("rawStructureMinY", rawBox.minY());
                arenaMap.put("rawStructureMaxY", rawBox.maxY());
                arenaMap.put("rawStructureHeightBlocks", rawBox.getYSpan());
            }
            String structId = com.eldodoron.scme.core.ArenaDetector.extractStructureIdFromZone(zone);
            if (structId != null) {
                arenaMap.put("structureId", structId);
                com.eldodoron.scme.core.StructureArenaProfiles.Profile prof =
                        com.eldodoron.scme.core.StructureArenaProfiles.getProfile(structId);
                if (prof != null) {
                    arenaMap.put("profileSkyHeadroomBlocks", prof.extraSkyHeadroomBlocks());
                    arenaMap.put("profileVerticalEnterPaddingBlocks", prof.verticalEnterPaddingBlocks());
                    arenaMap.put("profileVerticalExitBufferBlocks", prof.verticalExitBufferBlocks());
                }
            }
            arenaMap.put("manualLock", zone.manualLock());
            arenaMap.put("totalSquareChunks", zone.totalSquareChunks());
        }
        root.put("arena", arenaMap);

        if (mc != null && mc.player != null && mc.level != null) {
            Camera cam = mc.gameRenderer.getMainCamera();
            Vec3 camPos = cam.getPosition();
            BlockPos camBlock = cam.getBlockPosition();
            int camChunkX = SectionPos.blockToSectionCoord(camBlock.getX());
            int camChunkZ = SectionPos.blockToSectionCoord(camBlock.getZ());

            Map<String, Object> posMap = new LinkedHashMap<>();
            posMap.put("dimension", mc.level.dimension().location().toString());
            posMap.put("playerX", mc.player.getX());
            posMap.put("playerY", mc.player.getY());
            posMap.put("playerZ", mc.player.getZ());
            posMap.put("playerChunkX", mc.player.chunkPosition().x);
            posMap.put("playerChunkZ", mc.player.chunkPosition().z);
            posMap.put("cameraX", camPos.x);
            posMap.put("cameraY", camPos.y);
            posMap.put("cameraZ", camPos.z);
            posMap.put("cameraChunkX", camChunkX);
            posMap.put("cameraSectionY", SectionPos.blockToSectionCoord(camBlock.getY()));
            posMap.put("cameraChunkZ", camChunkZ);
            posMap.put("cameraYaw", cam.getYRot());
            posMap.put("cameraPitch", cam.getXRot());
            posMap.put("thirdPersonDetached", cam.isDetached());
            if (zone != null) {
                posMap.put("playerDistanceToArenaCenter", zone.distanceToCenterBlocks(mc.player.getX(), mc.player.getZ()));
                posMap.put("cameraDistanceToArenaCenter", zone.distanceToCenterBlocks(camPos.x, camPos.z));
                posMap.put("cameraFarEdgeDistBlocks", zone.farEdgeDistanceBlocks(camPos.x, camPos.z));
                posMap.put("cameraFarCornerDistBlocks", zone.farCornerDistanceBlocks(camPos.x, camPos.z));
            }
            root.put("positions", posMap);

            Map<String, Object> fogMap = new LinkedHashMap<>();
            fogMap.put("terrainFogStart", lastTerrainFogStart);
            fogMap.put("terrainFogEnd", lastTerrainFogEnd);
            fogMap.put("skyFogStart", lastSkyFogStart);
            fogMap.put("skyFogEnd", lastSkyFogEnd);
            fogMap.put("fogShape", lastFogShape);
            fogMap.put("shaderFogStartCurrent", RenderSystem.getShaderFogStart());
            fogMap.put("shaderFogEndCurrent", RenderSystem.getShaderFogEnd());
            float[] fogColor = RenderSystem.getShaderFogColor();
            if (fogColor != null && fogColor.length >= 4) {
                fogMap.put("shaderFogColorRGBA", List.of(fogColor[0], fogColor[1], fogColor[2], fogColor[3]));
            }
            fogMap.put("bossOverlayShouldCreateWorldFogRaw", lastBossWorldFogRaw);
            fogMap.put("bossOverlayWorldFogSuppressed", lastBossWorldFogSuppressed);
            fogMap.put("optionsRenderDistanceChunks", mc.options.renderDistance().get());
            fogMap.put("effectiveRenderDistanceChunks", mc.options.getEffectiveRenderDistance());
            fogMap.put("gameRendererRenderDistanceBlocks", mc.gameRenderer.getRenderDistance());
            fogMap.put("gameRendererDepthFarBlocks", mc.gameRenderer.getDepthFar());
            fogMap.put("arenaBorderFogEnabled", ArenaFogRenderer.isArenaShapedBorderFogEnabled());
            fogMap.put("arenaBorderFogRendered", ArenaFogRenderer.wasLastFrameRendered());
            fogMap.put("arenaBorderFogOuterRadiusX", ArenaFogRenderer.getLastOuterRadiusX());
            fogMap.put("arenaBorderFogOuterRadiusZ", ArenaFogRenderer.getLastOuterRadiusZ());
            fogMap.put("arenaBorderFogBandWidth", ArenaFogRenderer.getLastBandWidth());
            root.put("fogAndView", fogMap);

            Map<String, Object> dhMap = new LinkedHashMap<>();
            dhMap.put("installed", DistantHorizonsCompat.isLoaded());
            dhMap.put("apiReady", DistantHorizonsCompat.isApiReady());
            dhMap.put("apiVersion", DistantHorizonsCompat.getApiVersion());
            dhMap.put("hideLodsConfig", DistantHorizonsCompat.isHideLodsInArenaEnabled());
            dhMap.put("suppressingLods", DistantHorizonsCompat.shouldSuppressDhLods());
            dhMap.put("renderingOverrideActive", DistantHorizonsCompat.isRenderingOverrideActive());
            dhMap.put("adjustingVisibleLods", DistantHorizonsCompat.shouldAdjustVisibleDhLods());
            dhMap.put("overdrawOverrideActive", DistantHorizonsCompat.isOverdrawOverrideActive());
            dhMap.put("vanillaFadeOverrideActive", DistantHorizonsCompat.isVanillaFadeOverrideActive());
            dhMap.put("ditherFadeOverrideActive", DistantHorizonsCompat.isDitherFadeOverrideActive());
            dhMap.put("exitPushbackActive", DistantHorizonsCompat.isExitPushbackActive());
            dhMap.put("exitPushbackRawCompiledChunks", DistantHorizonsCompat.getExitPushbackRawCompiledChunks());
            dhMap.put("exitPushbackSettledChunks", DistantHorizonsCompat.getExitPushbackSettledChunks());
            dhMap.put("exitPushbackTargetOverdraw", DistantHorizonsCompat.getExitPushbackTargetOverdraw());
            dhMap.put("dhDisablingVanillaFog", DistantHorizonsCompat.isDhDisablingVanillaFog());
            dhMap.put("vanillaFogOverrideActive", DistantHorizonsCompat.isVanillaFogOverrideActive());
            dhMap.put("lastLodFrameCanceled", DistantHorizonsCompat.wasLastLodFrameCanceled());
            dhMap.put("lastCapturedDhFogColorRgb", DistantHorizonsCompat.getLastCapturedDhFogColorRgb());
            root.put("distantHorizons", dhMap);

            Map<String, Object> atmosphericsMap = new LinkedHashMap<>();
            atmosphericsMap.put("installed", AtmosphericsCompat.isLoaded());
            atmosphericsMap.put("active", AtmosphericsCompat.isAtmosphericsActive());
            atmosphericsMap.put("fogMode", AtmosphericsCompat.getConfiguredFogMode().id());
            atmosphericsMap.put("yieldingTerrainFog", AtmosphericsCompat.wasLastTerrainFogYielded());
            atmosphericsMap.put("lastPreFogStart", AtmosphericsCompat.getLastPreFogStart());
            atmosphericsMap.put("lastPreFogEnd", AtmosphericsCompat.getLastPreFogEnd());
            root.put("atmospherics", atmosphericsMap);

            Map<String, Object> renderMap = new LinkedHashMap<>();
            ClientChunkCache chunkSource = mc.level.getChunkSource();
            renderMap.put("clientLoadedChunksCount", chunkSource.getLoadedChunksCount());
            renderMap.put("clientChunkSourceStats", chunkSource.gatherStats());
            renderMap.put("cameraChunkLoadedOnClient", chunkSource.getChunkNow(camChunkX, camChunkZ) != null);
            renderMap.put("playerChunkLoadedOnClient", chunkSource.getChunkNow(mc.player.chunkPosition().x, mc.player.chunkPosition().z) != null);
            renderMap.put("cameraSectionCompiled", mc.levelRenderer.isSectionCompiled(camBlock));
            renderMap.put("renderedSectionsCount", mc.levelRenderer.countRenderedSections());
            renderMap.put("sectionStatistics", mc.levelRenderer.getSectionStatistics());
            renderMap.put("entityStatistics", mc.levelRenderer.getEntityStatistics());
            renderMap.put("sodiumSearchDistanceBlocks", lastSodiumSearchDistance);
            root.put("clientRenderer", renderMap);

            IntegratedServer server = mc.getSingleplayerServer();
            if (server != null && server.isRunning()) {
                try {
                    Map<String, Object> serverMap = new LinkedHashMap<>();
                    ServerLevel sLevel = server.getLevel(mc.level.dimension());
                    ServerPlayer sPlayer = server.getPlayerList().getPlayer(mc.player.getUUID());
                    if (sLevel != null) {
                        serverMap.put("serverLoadedChunksCount", sLevel.getChunkSource().getLoadedChunksCount());
                    }
                    if (sPlayer != null) {
                        SectionPos lastSec = sPlayer.getLastSectionPos();
                        serverMap.put("serverPlayerLastSectionPos", List.of(lastSec.x(), lastSec.y(), lastSec.z()));
                        ChunkTrackingView view = sPlayer.getChunkTrackingView();
                        serverMap.put("serverChunkTrackingView", view.toString());
                        serverMap.put("serverTracksPlayerChunk", view.contains(mc.player.chunkPosition().x, mc.player.chunkPosition().z));
                        serverMap.put("serverTracksCameraChunk", view.contains(camChunkX, camChunkZ));
                    }
                    root.put("integratedServer", serverMap);
                } catch (Exception ignored) {
                    // Best-effort singleplayer snapshot; never fail telemetry during shutdown or player churn
                }
            }
        }

        return root;
    }
}
