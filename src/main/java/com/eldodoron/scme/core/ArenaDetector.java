package com.eldodoron.Scme.core;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.api.ScmeApi;
import com.eldodoron.Scme.config.ScmeConfig;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.StructurePiece;
import net.minecraft.world.level.levelgen.structure.StructureStart;
import net.minecraft.world.phys.AABB;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Evaluates whether a {@link ServerPlayer} is inside an Arena Zone and manages
 * 3D hysteresis transitions, piece-accurate anti-spoiler structure detection,
 * adaptive {@link ArenaShape} footprints ({@code CIRCLE}, {@code SQUARE}, {@code DIAMOND}, {@code RECTANGLE}),
 * activation modes ({@link ArenaActivationMode}), built-in detectors, and custom zones.
 */
public final class ArenaDetector {

    private static final Map<String, ArenaZone> CUSTOM_ARENAS = new ConcurrentHashMap<>();
    private static final Map<String, BoundingBox> ACTIVE_STRUCTURE_BOXES = new ConcurrentHashMap<>();
    private static final Map<ResourceLocation, ScmeApi.DynamicArenaProvider> DYNAMIC_PROVIDERS = new ConcurrentHashMap<>();
    private static volatile boolean configArenasLoaded = false;

    private ArenaDetector() {
    }

    /** Evicts cached structure bounding boxes (called on server shutdown to avoid leaking across worlds). */
    public static void clearStructureBoxCache() {
        ACTIVE_STRUCTURE_BOXES.clear();
    }

    public static void cacheStructureBox(String zoneId, BoundingBox box) {
        if (zoneId != null && box != null) {
            ACTIVE_STRUCTURE_BOXES.put(zoneId, box);
        }
    }

    public static BoundingBox getCachedStructureBox(String zoneId) {
        return zoneId != null ? ACTIVE_STRUCTURE_BOXES.get(zoneId) : null;
    }

    public static void registerCustomArena(ArenaZone zone) {
        CUSTOM_ARENAS.put(zone.id(), zone);
    }

    public static boolean unregisterCustomArena(String id) {
        return CUSTOM_ARENAS.remove(id) != null;
    }

    public static Collection<ArenaZone> getCustomArenas() {
        ensureConfigArenasLoaded();
        return Collections.unmodifiableCollection(CUSTOM_ARENAS.values());
    }

    public static void registerProvider(ResourceLocation id, ScmeApi.DynamicArenaProvider provider) {
        DYNAMIC_PROVIDERS.put(id, provider);
    }

    private static final java.util.concurrent.atomic.AtomicBoolean IS_RELOADING_CONFIG = new java.util.concurrent.atomic.AtomicBoolean(false);

    public static void reloadConfigArenas() {
        if (!IS_RELOADING_CONFIG.compareAndSet(false, true)) {
            return;
        }
        try {
            configArenasLoaded = false;
            ensureConfigArenasLoaded();
            ArenaActivationMode.reloadFromConfig();
        } finally {
            IS_RELOADING_CONFIG.set(false);
        }
    }

    private static void ensureConfigArenasLoaded() {
        if (configArenasLoaded) {
            return;
        }
        try {
            if (!ScmeConfig.COMMON_SPEC.isLoaded()) {
                return;
            }
            configArenasLoaded = true;
            CUSTOM_ARENAS.clear();

            List<? extends String> entries = ScmeConfig.CUSTOM_ARENAS.get();
            for (String raw : entries) {
                ArenaZone parsed = parseCustomArenaEntry(raw);
                if (parsed != null) {
                    CUSTOM_ARENAS.put(parsed.id(), parsed);
                }
            }

            // Synchronize configuration with JSON storage
            com.eldodoron.Scme.config.ConfigPersistenceManager.reconcileAllOnLoad();
        } catch (Exception e) {
            Scme.LOGGER.warn("Failed to parse custom_arenas or custom_structures from config", e);
        }
    }

    public static ArenaZone parseCustomArenaEntry(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String clean = raw.trim();
        if (clean.startsWith("#")) return null;
        String delimiter = clean.contains(";") ? ";" : "\\|";
        String[] parts = clean.split(delimiter);
        if (parts.length >= 8) {
            try {
                String id = parts[0].trim();
                String name = parts[1].trim();
                String rawDim = parts[2].trim();
                ResourceLocation dim = !rawDim.isEmpty() ? ResourceLocation.tryParse(rawDim) : null;
                if (dim == null) {
                    Scme.LOGGER.warn("Invalid dimension '{}' in custom arena entry '{}'; skipping", rawDim, clean);
                    return null;
                }
                int cx = Integer.parseInt(parts[3].trim());
                int cz = Integer.parseInt(parts[4].trim());
                int radius = Integer.parseInt(parts[5].trim());
                int enter = Integer.parseInt(parts[6].trim());
                int exit = Integer.parseInt(parts[7].trim());
                ArenaShape shape = parts.length >= 9
                        ? ArenaShape.fromString(parts[8].trim(), ArenaShape.CIRCLE)
                        : ArenaShape.CIRCLE;
                int radiusZ = parts.length >= 10 ? Integer.parseInt(parts[9].trim()) : radius;
                return new ArenaZone(
                        id, name, dim, cx, cz, radius, radiusZ, shape,
                        enter, enter, exit, exit, -1024, 1024, 10, false
                );
            } catch (Exception err) {
                Scme.LOGGER.warn("Failed to parse custom arena entry '{}': {}", clean, err.getMessage());
            }
        }
        return null;
    }

    /**
     * Evaluates the target {@link ArenaZone} for a player given their current lock state.
     */
    public static Optional<ArenaZone> detectArena(ServerPlayer player, ArenaZone currentLock, ArenaZone manualOverride) {
        if (!isModEnabled()) {
            return Optional.empty();
        }

        ensureConfigArenasLoaded();

        ServerLevel level = player.serverLevel();
        ResourceLocation dimId = level.dimension().location();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        // Check manual lock override
        if (manualOverride != null) {
            if (manualOverride.dimensionId().equals(dimId) && manualOverride.shouldStayActive(px, py, pz)) {
                return Optional.of(manualOverride);
            } else {
                ArenaLockManager.clearManualOverrideSilent(player.getUUID());
            }
        }

        // Check active arena lock and hysteresis boundaries (Retention)
        if (currentLock != null && currentLock.dimensionId().equals(dimId)) {
            String structId = extractStructureIdFromZone(currentLock);
            String modNs = extractModNamespaceFromZone(currentLock, structId);
            ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(currentLock.id(), structId, modNs);
            if (mode != ArenaActivationMode.Mode.DISABLED || currentLock.manualLock()) {
                if (currentLock.shouldStayActive(px, py, pz)) {
                    if (!currentLock.manualLock() && mode == ArenaActivationMode.Mode.BOSS_ONLY) {
                        if (!hasActiveBossForZone(player, level, currentLock)) {
                            return Optional.empty();
                        }
                    }
                    return Optional.of(refreshZoneIfConfigChanged(currentLock));
                }
            }
        }

        // Check custom registered arenas
        for (ArenaZone zone : CUSTOM_ARENAS.values()) {
            if (zone.dimensionId().equals(dimId) && zone.shouldActivate(px, py, pz)) {
                ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(zone.id(), zone.id(), "custom");
                if (mode == ArenaActivationMode.Mode.DISABLED) {
                    continue;
                }
                if (mode == ArenaActivationMode.Mode.BOSS_ONLY && !hasActiveBossNearWithGrace(player, level, zone.id(), zone.enterRadiusBlocks())) {
                    continue;
                }
                return Optional.of(zone);
            }
        }

        // Check End dimension built-in detectors
        if (level.dimension().equals(Level.END)) {
            if (isDetectMainEndIsland()) {
                ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode("end_main_island", "minecraft:end_main_island", "minecraft");
                if (mode != ArenaActivationMode.Mode.DISABLED) {
                    int chunkRadius = getMainEndChunkRadius();
                    int enterBlocks = getMainEndEnterRadius();
                    int exitBlocks = getMainEndExitRadius();
                    StructureArenaProfiles.Profile endProf = StructureArenaProfiles.getProfile("end_main_island");
                    int endSky = endProf != null ? endProf.extraSkyHeadroomBlocks() : 20;
                    int endMaxY = 236 + endSky;
                    int endVExit = endProf != null ? endProf.verticalExitBufferBlocks() : 12;
                    ArenaZone mainEndIsland = new ArenaZone(
                            "end_main_island",
                            "Main End Island",
                            dimId,
                            0,
                            0,
                            chunkRadius,
                            chunkRadius,
                            ArenaShape.CIRCLE,
                            enterBlocks,
                            enterBlocks,
                            exitBlocks,
                            exitBlocks,
                            0,
                            endMaxY,
                            endVExit,
                            false
                    );
                    if (mainEndIsland.shouldActivate(px, py, pz)) {
                        if (mode == ArenaActivationMode.Mode.ALWAYS_ON_ENTER
                                || hasActiveBossNearWithGrace(player, level, "end_main_island", enterBlocks + 32)) {
                            return Optional.of(mainEndIsland);
                        }
                    }
                }
            }

            if (isDetectChaosIslands()) {
                int separation = getChaosIslandSeparation();
                int gridX = (int) Math.round(px / (double) separation) * separation;
                int gridZ = (int) Math.round(pz / (double) separation) * separation;
                if (gridX != 0 || gridZ != 0) {
                    String zoneId = "chaos_island_" + gridX + "_" + gridZ;
                    ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(zoneId, "draconicevolution:chaos_island", "draconicevolution");
                    if (mode != ArenaActivationMode.Mode.DISABLED) {
                        int chunkRadius = getChaosIslandChunkRadius();
                        int enterBlocks = getChaosIslandEnterRadius();
                        int exitBlocks = getChaosIslandExitRadius();
                        int centerChunkX = SectionPos.blockToSectionCoord(gridX);
                        int centerChunkZ = SectionPos.blockToSectionCoord(gridZ);
                        StructureArenaProfiles.Profile chaosProf = StructureArenaProfiles.getProfile("draconicevolution:chaos_island");
                        int chaosSky = chaosProf != null ? chaosProf.extraSkyHeadroomBlocks() : 24;
                        int chaosMaxY = 232 + chaosSky;
                        int chaosVExit = chaosProf != null ? chaosProf.verticalExitBufferBlocks() : 16;
                        ArenaZone chaosIsland = new ArenaZone(
                                zoneId,
                                "Chaos Island (" + gridX + ", " + gridZ + ")",
                                dimId,
                                centerChunkX,
                                centerChunkZ,
                                chunkRadius,
                                chunkRadius,
                                ArenaShape.CIRCLE,
                                enterBlocks,
                                enterBlocks,
                                exitBlocks,
                                exitBlocks,
                                0,
                                chaosMaxY,
                                chaosVExit,
                                false
                        );
                        if (chaosIsland.shouldActivate(px, py, pz)) {
                            if (mode == ArenaActivationMode.Mode.ALWAYS_ON_ENTER
                                    || hasActiveBossNearWithGrace(player, level, zoneId, enterBlocks + 32)) {
                                return Optional.of(chaosIsland);
                            }
                        }
                    }
                }
            }
        }

        // Dynamic structure and boss arena detection
        if (isDetectBossStructures()) {
            Optional<ArenaZone> bossStructureZone = detectActiveBossStructureArena(player, level, dimId, px, py, pz);
            if (bossStructureZone.isPresent()) {
                return bossStructureZone;
            }
        }

        // Third-party API providers
        for (ScmeApi.DynamicArenaProvider provider : DYNAMIC_PROVIDERS.values()) {
            try {
                Optional<ArenaZone> result = provider.apply(player, currentLock);
                if (result.isPresent()) {
                    return result;
                }
            } catch (Exception e) {
                Scme.LOGGER.error("Error in custom DynamicArenaProvider", e);
            }
        }

        return Optional.empty();
    }

    /**
     * Refreshes an active {@link ArenaZone}'s chunk radii, shape, and exit buffers if the user
     * saved changes to the configuration, ensuring live re-evaluation without dropped unlock packets.
     */
    public static ArenaZone refreshZoneIfConfigChanged(ArenaZone currentLock) {
        if (currentLock == null || currentLock.manualLock()) {
            return currentLock;
        }

        // 1. End Main Island
        if (currentLock.id().equals("end_main_island")) {
            int chunkRadius = getMainEndChunkRadius();
            int enterBlocks = getMainEndEnterRadius();
            int exitBlocks = getMainEndExitRadius();
            StructureArenaProfiles.Profile endProf = StructureArenaProfiles.getProfile("end_main_island");
            int endSky = endProf != null ? endProf.extraSkyHeadroomBlocks() : 20;
            int endMaxY = 236 + endSky;
            int endVExit = endProf != null ? endProf.verticalExitBufferBlocks() : 12;
            if (currentLock.chunkRadius() != chunkRadius
                    || currentLock.enterRadiusBlocks() != enterBlocks
                    || currentLock.exitRadiusBlocks() != exitBlocks
                    || currentLock.maxBlockY() != endMaxY
                    || currentLock.verticalExitBufferBlocks() != endVExit) {
                return new ArenaZone(
                        "end_main_island",
                        "Main End Island",
                        currentLock.dimensionId(),
                        0,
                        0,
                        chunkRadius,
                        chunkRadius,
                        ArenaShape.CIRCLE,
                        enterBlocks,
                        enterBlocks,
                        exitBlocks,
                        exitBlocks,
                        0,
                        endMaxY,
                        endVExit,
                        false
                );
            }
            return currentLock;
        }

        // 2. Draconic Chaos Island
        if (currentLock.id().startsWith("chaos_island_")) {
            int chunkRadius = getChaosIslandChunkRadius();
            int enterBlocks = getChaosIslandEnterRadius();
            int exitBlocks = getChaosIslandExitRadius();
            StructureArenaProfiles.Profile chaosProf = StructureArenaProfiles.getProfile("draconicevolution:chaos_island");
            int chaosSky = chaosProf != null ? chaosProf.extraSkyHeadroomBlocks() : 24;
            int chaosMaxY = 232 + chaosSky;
            int chaosVExit = chaosProf != null ? chaosProf.verticalExitBufferBlocks() : 16;
            if (currentLock.chunkRadius() != chunkRadius
                    || currentLock.enterRadiusBlocks() != enterBlocks
                    || currentLock.exitRadiusBlocks() != exitBlocks
                    || currentLock.maxBlockY() != chaosMaxY
                    || currentLock.verticalExitBufferBlocks() != chaosVExit) {
                return new ArenaZone(
                        currentLock.id(),
                        currentLock.displayName(),
                        currentLock.dimensionId(),
                        currentLock.centerChunkX(),
                        currentLock.centerChunkZ(),
                        chunkRadius,
                        chunkRadius,
                        ArenaShape.CIRCLE,
                        enterBlocks,
                        enterBlocks,
                        exitBlocks,
                        exitBlocks,
                        0,
                        chaosMaxY,
                        chaosVExit,
                        false
                );
            }
            return currentLock;
        }

        // 3. Custom Registered Arenas
        ArenaZone custom = CUSTOM_ARENAS.get(currentLock.id());
        if (custom != null && !custom.equals(currentLock)) {
            return custom;
        }

        // 4. Boss / Dungeon Structures
        if (currentLock.id().startsWith("boss_struct:")) {
            String structId = extractStructureIdFromZone(currentLock);
            if (structId != null) {
                StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile(structId);
                boolean hasExplicit = StructureArenaProfiles.hasExplicitProfile(ResourceLocation.tryParse(structId));
                ArenaShape targetShape = profile != null ? profile.preferredShape() : StructureArenaProfiles.getDefaultFallbackShape();
                int minRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                        ? ScmeConfig.BOSS_STRUCTURE_MIN_CHUNK_RADIUS.get()
                        : 3;
                int finalRadius;
                int targetRadiusZ;
                if (profile != null && profile.customChunkRadiusX() > 0) {
                    finalRadius = Math.clamp(profile.customChunkRadiusX(), 2, 32);
                    targetRadiusZ = (targetShape == ArenaShape.RECTANGLE && profile.customChunkRadiusZ() > 0)
                            ? Math.clamp(profile.customChunkRadiusZ(), 2, 32)
                            : finalRadius;
                } else if (profile != null) {
                    int maxDistX = Math.max(16, currentLock.enterRadiusBlocks() - profile.horizontalEnterPaddingBlocks());
                    int maxDistZ = Math.max(16, currentLock.enterRadiusBlocksZ() - profile.horizontalEnterPaddingBlocks());
                    if (targetShape == ArenaShape.RECTANGLE) {
                        finalRadius = Math.clamp((int) Math.ceil(maxDistX / 16.0), minRadius, 24);
                        targetRadiusZ = Math.clamp((int) Math.ceil(maxDistZ / 16.0), minRadius, 24);
                    } else if (targetShape == ArenaShape.DIAMOND) {
                        int r = Math.clamp((int) Math.ceil(Math.max(maxDistX, maxDistZ) / 16.0) + 1, minRadius, 24);
                        finalRadius = r;
                        targetRadiusZ = r;
                    } else {
                        int r = Math.clamp((int) Math.ceil(Math.max(maxDistX, maxDistZ) / 16.0), minRadius, 24);
                        finalRadius = r;
                        targetRadiusZ = r;
                    }
                } else {
                    finalRadius = Math.max(minRadius, currentLock.chunkRadius());
                    targetRadiusZ = Math.max(minRadius, currentLock.chunkRadiusZ());
                }

                int hExit = profile != null ? profile.horizontalExitBufferBlocks() : 16;
                if (!hasExplicit && ScmeConfig.COMMON_SPEC.isLoaded()) {
                    try {
                        hExit = Math.max(8, ScmeConfig.BOSS_STRUCTURE_HYSTERESIS_BUFFER.get());
                    } catch (Exception ignored) {}
                }
                int vExit = profile != null ? profile.verticalExitBufferBlocks() : 16;
                if (!hasExplicit && ScmeConfig.COMMON_SPEC.isLoaded()) {
                    try {
                        vExit = Math.clamp(ScmeConfig.BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER.get(), 4, 64);
                    } catch (Exception ignored) {}
                }
                int targetEnterX = currentLock.enterRadiusBlocks();
                int targetEnterZ = currentLock.enterRadiusBlocksZ();
                BoundingBox cachedBox = ACTIVE_STRUCTURE_BOXES.get(currentLock.id());
                if (cachedBox != null && profile != null) {
                    int centerBlockX = SectionPos.sectionToBlockCoord(currentLock.centerChunkX(), 8);
                    int centerBlockZ = SectionPos.sectionToBlockCoord(currentLock.centerChunkZ(), 8);
                    int maxDistX = Math.max(Math.abs(cachedBox.minX() - centerBlockX), Math.abs(cachedBox.maxX() - centerBlockX));
                    int maxDistZ = Math.max(Math.abs(cachedBox.minZ() - centerBlockZ), Math.abs(cachedBox.maxZ() - centerBlockZ));
                    int maxDist = Math.max(maxDistX, maxDistZ);
                    if (targetShape == ArenaShape.RECTANGLE) {
                        targetEnterX = Math.max(16, maxDistX + profile.horizontalEnterPaddingBlocks());
                        targetEnterZ = Math.max(16, maxDistZ + profile.horizontalEnterPaddingBlocks());
                    } else if (targetShape == ArenaShape.DIAMOND) {
                        targetEnterX = Math.max(20, maxDistX + maxDistZ / 2 + profile.horizontalEnterPaddingBlocks());
                        targetEnterZ = targetEnterX;
                    } else {
                        targetEnterX = Math.max(16, maxDist + profile.horizontalEnterPaddingBlocks());
                        targetEnterZ = targetEnterX;
                    }
                    if (profile.customChunkRadiusX() > 0) {
                        targetEnterX = Math.max(targetEnterX, finalRadius * 16 - 8);
                        targetEnterZ = targetShape == ArenaShape.RECTANGLE
                                ? Math.max(targetEnterZ, targetRadiusZ * 16 - 8)
                                : targetEnterX;
                    }
                } else if (profile != null && profile.customChunkRadiusX() > 0) {
                    targetEnterX = Math.max(targetEnterX, finalRadius * 16 - 8);
                    targetEnterZ = targetShape == ArenaShape.RECTANGLE
                            ? Math.max(targetEnterZ, targetRadiusZ * 16 - 8)
                            : targetEnterX;
                }
                int targetExitX = targetEnterX + hExit;
                int targetExitZ = targetEnterZ + hExit;

                int targetMinY = currentLock.minBlockY();
                int targetMaxY = currentLock.maxBlockY();
                if (cachedBox != null) {
                    if (profile != null) {
                        targetMinY = cachedBox.minY() - profile.verticalEnterPaddingBlocks();
                        targetMaxY = cachedBox.maxY() + profile.verticalEnterPaddingBlocks() + profile.extraSkyHeadroomBlocks();
                    } else {
                        boolean isUnderground = cachedBox.maxY() < 48;
                        int fallbackSky = 20;
                        if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                            try {
                                fallbackSky = Math.clamp(ScmeConfig.BOSS_STRUCTURE_EXTRA_SKY_HEADROOM.get(), 0, 128);
                            } catch (Exception ignored) {}
                        }
                        targetMinY = cachedBox.minY();
                        targetMaxY = cachedBox.maxY() + (isUnderground ? 0 : fallbackSky);
                    }
                }

                if (currentLock.chunkRadius() != finalRadius
                        || currentLock.chunkRadiusZ() != targetRadiusZ
                        || currentLock.shape() != targetShape
                        || currentLock.enterRadiusBlocks() != targetEnterX
                        || currentLock.enterRadiusBlocksZ() != targetEnterZ
                        || currentLock.exitRadiusBlocks() != targetExitX
                        || currentLock.exitRadiusBlocksZ() != targetExitZ
                        || currentLock.minBlockY() != targetMinY
                        || currentLock.maxBlockY() != targetMaxY
                        || currentLock.verticalExitBufferBlocks() != vExit) {
                    return new ArenaZone(
                            currentLock.id(),
                            currentLock.displayName(),
                            currentLock.dimensionId(),
                            currentLock.centerChunkX(),
                            currentLock.centerChunkZ(),
                            finalRadius,
                            targetRadiusZ,
                            targetShape,
                            targetEnterX,
                            targetEnterZ,
                            targetExitX,
                            targetExitZ,
                            targetMinY,
                            targetMaxY,
                            vExit,
                            false
                    );
                }
            }
        }

        return currentLock;
    }

    public static String determineReleaseReason(ServerPlayer player, ArenaZone lock, ArenaZone manualOverride) {
        if (player == null || lock == null) {
            return "MODE_DENIED";
        }
        UUID uuid = player.getUUID();
        ResourceLocation dim = player.serverLevel().dimension().location();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();
        boolean hasBoss = hasActiveBossForZone(player, player.serverLevel(), lock);
        return determineReleaseReason(uuid, dim, px, py, pz, lock, hasBoss);
    }

    public static String determineReleaseReason(
            UUID playerUuid,
            ResourceLocation currentDim,
            double px,
            double py,
            double pz,
            ArenaZone lock,
            boolean hasActiveBoss
    ) {
        if (playerUuid != null && ArenaLockManager.hasPendingManualRelease(playerUuid)) {
            return "MANUAL";
        }
        if (currentDim != null && !currentDim.equals(lock.dimensionId())) {
            return "DIMENSION";
        }
        String structId = extractStructureIdFromZone(lock);
        String modNs = extractModNamespaceFromZone(lock, structId);
        ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(lock.id(), structId, modNs);
        if (mode == ArenaActivationMode.Mode.DISABLED && !lock.manualLock()) {
            return "MODE_DENIED";
        }
        if (!isModEnabled()) {
            return "MODE_DENIED";
        }
        if (!lock.shouldStayActive(px, py, pz)) {
            return "EXITED_BOUNDS";
        }
        if (mode == ArenaActivationMode.Mode.BOSS_ONLY && !lock.manualLock()) {
            if (!hasActiveBoss) {
                return "BOSS_DEFEATED";
            }
        }
        return "MODE_DENIED";
    }

    private static final long BOSS_GRACE_PERIOD_MS = 10_000L;
    private record BossPresenceRecord(long timestamp, String entityInfo, ResourceLocation dimensionId) {}
    private record StructureScanStamp(long gameTime, int chunkX, int chunkZ) {}
    private static final Map<String, BossPresenceRecord> RECENT_BOSS_PRESENCE = new ConcurrentHashMap<>();
    private static final Map<UUID, String> PLAYER_BOSS_MATCHES = new ConcurrentHashMap<>();
    private static final Map<UUID, StructureScanStamp> LAST_STRUCTURE_SCAN = new ConcurrentHashMap<>();
    private static volatile String lastGlobalBossMatchedEntity = "NONE";

    public static String getBossMatchedEntity(UUID playerUuid) {
        if (playerUuid == null) return "NONE";
        return PLAYER_BOSS_MATCHES.getOrDefault(playerUuid, "NONE");
    }

    public static String getBossMatchedEntity(ServerPlayer player) {
        return player != null ? getBossMatchedEntity(player.getUUID()) : "NONE";
    }

    public static void setBossMatchedEntity(UUID playerUuid, String info) {
        if (playerUuid == null) return;
        String clean = (info != null && !info.isBlank()) ? info : "NONE";
        if ("NONE".equalsIgnoreCase(clean)) {
            PLAYER_BOSS_MATCHES.remove(playerUuid);
        } else {
            PLAYER_BOSS_MATCHES.put(playerUuid, clean);
            lastGlobalBossMatchedEntity = clean;
        }
    }

    public static void setBossMatchedEntity(ServerPlayer player, String info) {
        if (player != null) {
            setBossMatchedEntity(player.getUUID(), info);
        }
    }

    public static void clearPlayerBossState(UUID playerUuid) {
        if (playerUuid != null) {
            PLAYER_BOSS_MATCHES.remove(playerUuid);
            LAST_STRUCTURE_SCAN.remove(playerUuid);
        }
    }

    public static String getLastBossMatchedEntity() {
        return lastGlobalBossMatchedEntity;
    }

    public static String getLastBossMatchedEntity(UUID playerUuid) {
        return getBossMatchedEntity(playerUuid);
    }

    public static String getLastBossMatchedEntity(ServerPlayer player) {
        return getBossMatchedEntity(player);
    }

    public static void setLastBossMatchedEntity(String info) {
        lastGlobalBossMatchedEntity = (info != null && !info.isBlank()) ? info : "NONE";
    }

    public static void setLastBossMatchedEntity(UUID playerUuid, String info) {
        setBossMatchedEntity(playerUuid, info);
    }

    public static void setLastBossMatchedEntity(ServerPlayer player, String info) {
        setBossMatchedEntity(player, info);
    }

    public static void recordBossPresence(String zoneKey, String entityInfo) {
        recordBossPresence((ResourceLocation) null, zoneKey, entityInfo);
    }

    public static void recordBossPresence(ResourceLocation dimensionId, String zoneKey, String entityInfo) {
        if (zoneKey != null) {
            evictExpiredBossPresences();
            RECENT_BOSS_PRESENCE.put(zoneKey, new BossPresenceRecord(System.currentTimeMillis(), entityInfo, dimensionId));
        }
        setLastBossMatchedEntity(entityInfo);
    }

    public static void recordBossPresence(ServerPlayer player, String zoneKey, String entityInfo) {
        ResourceLocation dim = (player != null && player.level() != null) ? player.level().dimension().location() : null;
        recordBossPresence(dim, zoneKey, entityInfo);
        if (player != null) {
            setBossMatchedEntity(player.getUUID(), entityInfo);
        }
    }

    public static void recordBossPresence(UUID playerUuid, String zoneKey, String entityInfo) {
        recordBossPresence((ResourceLocation) null, zoneKey, entityInfo);
        if (playerUuid != null) {
            setBossMatchedEntity(playerUuid, entityInfo);
        }
    }

    public static boolean hasRecentBossPresence(String zoneKey) {
        if (zoneKey == null) return false;
        BossPresenceRecord record = RECENT_BOSS_PRESENCE.get(zoneKey);
        if (record == null) return false;
        return (System.currentTimeMillis() - record.timestamp() <= BOSS_GRACE_PERIOD_MS);
    }

    public static void invalidateBossPresence(String zoneKey) {
        if (zoneKey != null) {
            RECENT_BOSS_PRESENCE.remove(zoneKey);
        }
    }

    public static void invalidateBossPresenceNear(ResourceLocation entityDim, double ex, double ey, double ez) {
        if (entityDim == null) return;
        for (Map.Entry<String, BossPresenceRecord> entry : RECENT_BOSS_PRESENCE.entrySet()) {
            String zoneKey = entry.getKey();
            BossPresenceRecord record = entry.getValue();
            if (record.dimensionId() != null && !record.dimensionId().equals(entityDim)) {
                continue;
            }
            ArenaZone custom = CUSTOM_ARENAS.get(zoneKey);
            if (custom != null && custom.dimensionId().equals(entityDim) && custom.shouldStayActive(ex, ey, ez)) {
                RECENT_BOSS_PRESENCE.remove(zoneKey);
            } else if (zoneKey.equals("end_main_island") && entityDim.equals(Level.END.location()) && (ex * ex + ez * ez) <= 250 * 250) {
                RECENT_BOSS_PRESENCE.remove(zoneKey);
            } else if (zoneKey.startsWith("chaos_island_") && entityDim.equals(Level.END.location())) {
                String[] parts = zoneKey.split("_");
                if (parts.length >= 4) {
                    try {
                        int gx = Integer.parseInt(parts[2]);
                        int gz = Integer.parseInt(parts[3]);
                        if (Math.abs(ex - gx) <= 320 && Math.abs(ez - gz) <= 320) {
                            RECENT_BOSS_PRESENCE.remove(zoneKey);
                        }
                    } catch (NumberFormatException ignored) {}
                }
            } else if (zoneKey.startsWith("boss_struct:")) {
                int lastColon = zoneKey.lastIndexOf(':');
                if (lastColon > 0) {
                    String coords = zoneKey.substring(lastColon + 1);
                    String[] parts = coords.split("_");
                    if (parts.length == 2) {
                        try {
                            int cx = Integer.parseInt(parts[0]);
                            int cz = Integer.parseInt(parts[1]);
                            int ecx = SectionPos.blockToSectionCoord((int) ex);
                            int ecz = SectionPos.blockToSectionCoord((int) ez);
                            if (Math.abs(ecx - cx) <= 32 && Math.abs(ecz - cz) <= 32) {
                                RECENT_BOSS_PRESENCE.remove(zoneKey);
                            }
                        } catch (NumberFormatException ignored) {}
                    }
                }
            }
        }
    }

    public static void clearRecentBossPresence() {
        RECENT_BOSS_PRESENCE.clear();
        PLAYER_BOSS_MATCHES.clear();
        LAST_STRUCTURE_SCAN.clear();
        lastGlobalBossMatchedEntity = "NONE";
    }

    private static void evictExpiredBossPresences() {
        long now = System.currentTimeMillis();
        RECENT_BOSS_PRESENCE.entrySet().removeIf(entry -> (now - entry.getValue().timestamp() > BOSS_GRACE_PERIOD_MS));
    }

    public static boolean hasActiveBossForZone(ServerPlayer player, ServerLevel level, ArenaZone zone) {
        if (zone == null || level == null || player == null) {
            return false;
        }
        double rx = Math.max(zone.exitRadiusBlocks(), 64) + 32.0;
        double rz = Math.max(zone.exitRadiusBlocksZ(), 64) + 32.0;
        AABB zoneBox = new AABB(
                zone.centerBlockX() - rx,
                zone.minBlockY() - zone.verticalExitBufferBlocks() - 16,
                zone.centerBlockZ() - rz,
                zone.centerBlockX() + rx,
                zone.maxBlockY() + zone.verticalExitBufferBlocks() + 16,
                zone.centerBlockZ() + rz
        );
        double searchRadius = Math.max(rx, rz);
        return hasActiveBossInStructureWithGrace(player, level, zone.id(), zoneBox, searchRadius);
    }

    public static boolean hasActiveBossInBoxWithGrace(ServerPlayer player, ServerLevel level, String zoneKey, AABB searchBox) {
        String structId = extractStructureIdFromZoneKey(zoneKey);
        List<LivingEntity> nearbyBosses = level.getEntitiesOfClass(
                LivingEntity.class,
                searchBox,
                boss -> isBossEntity(boss) && ArenaActivationMode.isBossMatchingStructure(boss, structId)
        );
        long now = System.currentTimeMillis();
        if (!nearbyBosses.isEmpty()) {
            LivingEntity boss = nearbyBosses.get(0);
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(boss.getType());
            String idStr = id != null ? id.toString() : boss.getClass().getSimpleName();
            String desc = idStr + " [" + boss.getClass().getSimpleName() + " hp=" + (int) boss.getHealth() + "/" + (int) boss.getMaxHealth() + "]";
            recordBossPresence(level.dimension().location(), zoneKey, desc);
            if (player != null) {
                setBossMatchedEntity(player.getUUID(), desc);
            }
            return true;
        }

        // Check 10s grace period for this zone
        if (zoneKey != null) {
            BossPresenceRecord record = RECENT_BOSS_PRESENCE.get(zoneKey);
            if (record != null && (now - record.timestamp() <= BOSS_GRACE_PERIOD_MS)) {
                if (player != null) {
                    setBossMatchedEntity(player.getUUID(), record.entityInfo());
                } else {
                    setLastBossMatchedEntity(record.entityInfo());
                }
                return true;
            } else if (record != null) {
                RECENT_BOSS_PRESENCE.remove(zoneKey);
            }
        }
        return false;
    }

    public static boolean hasActiveBossInStructureWithGrace(
            ServerPlayer player, ServerLevel level, String zoneKey, AABB structureBox, double playerSearchRadius
    ) {
        AABB searchBox;
        if (structureBox != null) {
            searchBox = structureBox;
        } else {
            searchBox = player != null ? player.getBoundingBox().inflate(playerSearchRadius) : null;
        }
        if (searchBox == null) {
            return false;
        }
        return hasActiveBossInBoxWithGrace(player, level, zoneKey, searchBox);
    }

    public static boolean hasActiveBossNearWithGrace(ServerPlayer player, ServerLevel level, String zoneKey, double radiusBlocks) {
        return hasActiveBossInBoxWithGrace(player, level, zoneKey, player.getBoundingBox().inflate(radiusBlocks));
    }

    public static boolean hasActiveBossNear(ServerPlayer player, ServerLevel level, double radiusBlocks) {
        return hasActiveBossNearWithGrace(player, level, null, radiusBlocks);
    }

    public static String extractStructureIdFromZoneKey(String zoneKey) {
        if (zoneKey == null) return null;
        if (zoneKey.startsWith("boss_struct:")) {
            int firstColon = zoneKey.indexOf(':');
            int lastColon = zoneKey.lastIndexOf(':');
            if (lastColon > firstColon) {
                return zoneKey.substring(firstColon + 1, lastColon);
            }
        }
        if (zoneKey.startsWith("chaos_island")) {
            return "draconicevolution:chaos_island";
        }
        if (zoneKey.equals("end_main_island")) {
            return "minecraft:end_main_island";
        }
        return zoneKey;
    }

    public static String extractStructureIdFromZone(ArenaZone zone) {
        if (zone == null) return null;
        String id = zone.id();
        String parsed = extractStructureIdFromZoneKey(id);
        if (parsed != null && !parsed.equals(id)) {
            return parsed;
        }
        if (id.startsWith("chaos_island")) {
            return "draconicevolution:chaos_island";
        }
        if (id.equals("end_main_island")) {
            return "minecraft:end_main_island";
        }
        // Match by displayName in registered profiles
        for (StructureArenaProfiles.Profile p : StructureArenaProfiles.getAllProfiles().values()) {
            if (p.friendlyName().equalsIgnoreCase(zone.displayName())) {
                return p.structureId();
            }
        }
        return null;
    }

    public static String extractModNamespaceFromZone(ArenaZone zone, String structureId) {
        if (structureId != null && structureId.contains(":")) {
            return structureId.substring(0, structureId.indexOf(':'));
        }
        if (zone != null) {
            String id = zone.id();
            if (id.startsWith("chaos_island")) {
                return "draconicevolution";
            }
            if (id.equals("end_main_island")) {
                return "minecraft";
            }
        }
        return "minecraft";
    }

    private static Optional<ArenaZone> detectActiveBossStructureArena(
            ServerPlayer player, ServerLevel level, ResourceLocation dimId, double px, double py, double pz
    ) {
        try {
            BlockPos playerPos = player.blockPosition();
            int centerChunkX = playerPos.getX() >> 4;
            int centerChunkZ = playerPos.getZ() >> 4;
            if (!level.hasChunk(centerChunkX, centerChunkZ)) {
                return Optional.empty();
            }

            UUID playerUuid = player.getUUID();
            long gameTime = level.getGameTime();
            StructureScanStamp prevScan = LAST_STRUCTURE_SCAN.get(playerUuid);
            if (prevScan != null
                    && prevScan.chunkX() == centerChunkX
                    && prevScan.chunkZ() == centerChunkZ
                    && (gameTime - prevScan.gameTime()) >= 0L
                    && (gameTime - prevScan.gameTime()) < 4L) {
                return Optional.empty();
            }
            LAST_STRUCTURE_SCAN.put(playerUuid, new StructureScanStamp(gameTime, centerChunkX, centerChunkZ));

            Registry<Structure> structureRegistry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            it.unimi.dsi.fastutil.longs.LongSet evaluatedStarts = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();

            // Scan loaded chunks up to 8 chunks out so structures with customChunkRadiusX > 2
            // (e.g. Frostmaw Lair R=5) are discovered as soon as the player crosses the green Enter Box.
            for (int r = 0; r <= 8; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                        int curCx = centerChunkX + dx;
                        int curCz = centerChunkZ + dz;
                        if (!level.hasChunk(curCx, curCz)) continue;

                        Map<Structure, LongSet> references = level.getChunk(curCx, curCz).getAllReferences();
                        if (references.isEmpty()) continue;

                        for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
                            Structure structure = entry.getKey();
                            ResourceLocation structId = structureRegistry.getKey(structure);
                            String structIdStr = structId != null ? structId.toString() : "unknown:structure";
                            String modNs = structId != null ? structId.getNamespace() : "minecraft";

                            for (long startChunkLong : entry.getValue()) {
                                if (!evaluatedStarts.add(startChunkLong)) {
                                    continue;
                                }
                                ChunkPos startChunk = new ChunkPos(startChunkLong);
                                net.minecraft.world.level.chunk.ChunkAccess startChunkAccess = null;
                                if (level.hasChunk(startChunk.x, startChunk.z)) {
                                    startChunkAccess = level.getChunk(startChunk.x, startChunk.z);
                                } else {
                                    try {
                                        startChunkAccess = level.getChunk(
                                                startChunk.x,
                                                startChunk.z,
                                                net.minecraft.world.level.chunk.status.ChunkStatus.STRUCTURE_STARTS,
                                                false
                                        );
                                    } catch (Exception ignored) {}
                                }
                                if (startChunkAccess == null) {
                                    continue;
                                }
                                StructureStart start = level.structureManager().getStartForStructure(
                                        SectionPos.of(startChunk, level.getMinSection()),
                                        structure,
                                        startChunkAccess
                                );
                                if (start == null || !start.isValid()) {
                                    continue;
                                }

                                List<StructurePiece> pieces = start.getPieces();
                                BoundingBox box = null;
                                if (pieces != null && !pieces.isEmpty()) {
                                    int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
                                    int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
                                    boolean hasPiece = false;
                                    for (StructurePiece piece : pieces) {
                                        BoundingBox pb = piece.getBoundingBox();
                                        if (pb != null) {
                                            minX = Math.min(minX, pb.minX());
                                            minY = Math.min(minY, pb.minY());
                                            minZ = Math.min(minZ, pb.minZ());
                                            maxX = Math.max(maxX, pb.maxX());
                                            maxY = Math.max(maxY, pb.maxY());
                                            maxZ = Math.max(maxZ, pb.maxZ());
                                            hasPiece = true;
                                        }
                                    }
                                    if (hasPiece) {
                                        box = new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
                                    }
                                }
                                if (box == null) {
                                    box = start.getBoundingBox();
                                }
                                if (box == null) {
                                    continue;
                                }
                                StructureArenaProfiles.Profile profile = StructureArenaProfiles.getOrInferProfile(structId, box);

                                BlockPos center = box.getCenter();
                                int cx = SectionPos.blockToSectionCoord(center.getX());
                                int cz = SectionPos.blockToSectionCoord(center.getZ());
                                String zoneId = "boss_struct:" + structIdStr + ":" + cx + "_" + cz;

                                ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(zoneId, structIdStr, modNs);
                                if (mode == ArenaActivationMode.Mode.DISABLED) {
                                    continue;
                                }

                                int minRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                                        ? ScmeConfig.BOSS_STRUCTURE_MIN_CHUNK_RADIUS.get()
                                        : 3;

                                ArenaZone zone = StructureArenaProfiles.createZoneForStructure(
                                        dimId,
                                        structId,
                                        box,
                                        minRadius
                                );
                                // Gate entry on the exact green Enter Box boundary (zone.shouldActivate)
                                // so visual enter borders always match the true activation boundary.
                                if (!zone.shouldActivate(px, py, pz)) {
                                    continue;
                                }

                                int hPad = profile.horizontalEnterPaddingBlocks();
                                int vPad = profile.verticalEnterPaddingBlocks();
                                int skyPad = profile.verticalEnterPaddingBlocks() + profile.extraSkyHeadroomBlocks();

                                AABB structureAabb = new AABB(
                                        box.minX() - Math.max(hPad, 32.0),
                                        box.minY() - vPad - profile.verticalExitBufferBlocks() - 16.0,
                                        box.minZ() - Math.max(hPad, 32.0),
                                        box.maxX() + Math.max(hPad, 32.0) + 1.0,
                                        box.maxY() + skyPad + profile.verticalExitBufferBlocks() + 16.0,
                                        box.maxZ() + Math.max(hPad, 32.0) + 1.0
                                );
                                double searchRadius = Math.max(128.0, Math.max(box.getXSpan(), box.getZSpan()) / 2.0 + 32.0);
                                boolean hasBoss = false;
                                if (mode == ArenaActivationMode.Mode.BOSS_ONLY) {
                                    if (!hasActiveBossInStructureWithGrace(player, level, zoneId, structureAabb, searchRadius)) {
                                        continue;
                                    }
                                    hasBoss = true;
                                } else {
                                    if (hasActiveBossInStructureWithGrace(player, level, zoneId, structureAabb, searchRadius)) {
                                        hasBoss = true;
                                    } else {
                                        setBossMatchedEntity(player, "NONE");
                                    }
                                }

                                if (!isStructureEligibleForLock(structId, box, hasBoss)) {
                                    continue;
                                }

                                return Optional.of(zone);
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Ignore lookup errors for ungenerated chunk references
        }
        return Optional.empty();
    }

    /**
     * Verifies that the player is physically inside the structure's 3D bounds and at least one
     * constituent {@link StructurePiece} (matching Vanilla's advancement trigger precision),
     * preventing early underground or sky spoilers.
     */
    private static boolean isPlayerEnteringStructurePieces(
            StructureStart start,
            BoundingBox fullBox,
            BlockPos playerPos,
            StructureArenaProfiles.Profile profile,
            boolean hasActiveBossNearby
    ) {
        int hPad = profile.horizontalEnterPaddingBlocks();
        int vPad = profile.verticalEnterPaddingBlocks();
        int skyPad = profile.verticalEnterPaddingBlocks() + profile.extraSkyHeadroomBlocks();

        if (!isInsideBox3D(fullBox, playerPos, hPad, vPad, skyPad)) {
            return false;
        }

        List<StructurePiece> pieces = start.getPieces();
        if (pieces == null || pieces.isEmpty()) {
            return true;
        }

        for (StructurePiece piece : pieces) {
            BoundingBox pieceBox = piece.getBoundingBox();
            if (pieceBox != null && isInsideBox3D(pieceBox, playerPos, Math.max(hPad + 2, 4), vPad, skyPad)) {
                return true;
            }
        }
        // Fallback when a live boss is present within bounds
        return profile.customChunkRadiusX() > 0 || hasActiveBossNearby;
    }

    private static boolean isInsideBox3D(BoundingBox box, BlockPos pos, int hPad, int vPadDown, int vPadUp) {
        return pos.getX() >= (box.minX() - hPad)
                && pos.getX() <= (box.maxX() + hPad)
                && pos.getZ() >= (box.minZ() - hPad)
                && pos.getZ() <= (box.maxZ() + hPad)
                && pos.getY() >= (box.minY() - vPadDown)
                && pos.getY() <= (box.maxY() + vPadUp);
    }

    public static boolean isBossEntityType(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        ResourceLocation entityId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        String entityIdStr = entityId != null ? entityId.toString() : "";
        String className = entity.getClass().getName().toLowerCase();

        if (!ArenaActivationMode.isEntityEnabled(entityIdStr, className)) {
            return false;
        }

        if (entity instanceof EnderDragon || entity instanceof WitherBoss) {
            return true;
        }
        if (entity.getType().is(net.neoforged.neoforge.common.Tags.EntityTypes.BOSSES)) {
            return true;
        }
        if (ArenaActivationMode.isBossEntity(entityIdStr, className)) {
            return true;
        }
        return !entity.canChangeDimensions(entity.level(), entity.level()) && entity.getMaxHealth() >= 100.0F;
    }

    public static boolean isBossEntity(LivingEntity entity) {
        if (entity == null || !entity.isAlive() || entity.isDeadOrDying() || entity.getHealth() <= 0.0F) {
            return false;
        }
        try {
            java.lang.reflect.Method m = entity.getClass().getMethod("isDying");
            if ((Boolean) m.invoke(entity)) {
                return false;
            }
        } catch (NoSuchMethodException ignored) {
        } catch (Exception ignored) {}
        return isBossEntityType(entity);
    }

    public static void onEntityDeath(LivingEntity entity) {
        if (entity == null || !isBossEntityType(entity)) {
            return;
        }
        if (!(entity.level() instanceof ServerLevel serverLevel)) {
            return;
        }

        double ex = entity.getX();
        double ey = entity.getY();
        double ez = entity.getZ();
        ResourceLocation entityDim = serverLevel.dimension().location();
        invalidateBossPresenceNear(entityDim, ex, ey, ez);

        for (ServerPlayer player : serverLevel.players()) {
            ArenaZone lock = ArenaLockManager.getActiveLock(player.getUUID());
            if (lock != null && !lock.manualLock()) {
                String structId = extractStructureIdFromZone(lock);
                String modNs = extractModNamespaceFromZone(lock, structId);
                ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(lock.id(), structId, modNs);
                if (mode == ArenaActivationMode.Mode.BOSS_ONLY && lock.dimensionId().equals(entityDim)) {
                    double maxDist = Math.max(lock.exitRadiusBlocks(), lock.exitRadiusBlocksZ()) + 32.0;
                    double dist = lock.distanceToCenterBlocks(ex, ez);
                    boolean yInRange = ey >= (lock.minBlockY() - lock.verticalExitBufferBlocks() - 16)
                            && ey <= (lock.maxBlockY() + lock.verticalExitBufferBlocks() + 16);
                    if (dist <= maxDist && yInRange) {
                        serverLevel.getChunkSource().chunkMap.move(player);
                    }
                }
            }
        }
    }

    public static boolean isModEnabled() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.ENABLED.get();
    }

    private static boolean isDetectMainEndIsland() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.DETECT_MAIN_END_ISLAND.get();
    }

    private static int getMainEndChunkRadius() {
        return ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.MAIN_END_ISLAND_CHUNK_RADIUS.get() : 10;
    }

    private static int getMainEndEnterRadius() {
        return ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.MAIN_END_ISLAND_ENTER_RADIUS.get() : 160;
    }

    private static int getMainEndExitRadius() {
        return ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.MAIN_END_ISLAND_EXIT_RADIUS.get() : 184;
    }

    private static boolean isDetectChaosIslands() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.DETECT_DRACONIC_CHAOS_ISLANDS.get();
    }

    private static int getChaosIslandSeparation() {
        return ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.CHAOS_ISLAND_SEPARATION.get() : 10000;
    }

    private static int getChaosIslandChunkRadius() {
        return ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.CHAOS_ISLAND_CHUNK_RADIUS.get() : 14;
    }

    public static int getChaosIslandEnterRadius() {
        int configured = ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.CHAOS_ISLAND_ENTER_RADIUS.get() : 256;
        int minSafeEnter = (getChaosIslandChunkRadius() + 2) * 16;
        return Math.max(configured, minSafeEnter);
    }

    public static int getChaosIslandExitRadius() {
        int configured = ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.CHAOS_ISLAND_EXIT_RADIUS.get() : 288;
        int minSafeExit = getChaosIslandEnterRadius() + 32;
        return Math.max(configured, minSafeExit);
    }

    private static boolean isDetectBossStructures() {
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.DETECT_BOSS_STRUCTURES.get();
    }

    public static int getBossStructureMinHorizontalSpanSum() {
        return ScmeConfig.COMMON_SPEC.isLoaded()
                ? ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.get()
                : 0;
    }

    public static boolean isConsiderAllStructures() {
        return ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.CONSIDER_ALL_STRUCTURES.get();
    }

    public static boolean isStructureEligibleForLock(
            String structId,
            BoundingBox box,
            boolean hasActiveBoss,
            int minSpanSum,
            boolean considerAllStructures
    ) {
        if (StructureArenaProfiles.hasExplicitProfile(structId)) {
            return true;
        }
        if (hasActiveBoss) {
            return true;
        }
        if (box == null || box.getXSpan() <= 0 || box.getZSpan() <= 0) {
            return false;
        }
        ResourceLocation rl = structId != null ? ResourceLocation.tryParse(structId) : null;
        if (rl != null && StructureArenaProfiles.isKnownBossStructure(rl)) {
            return true;
        }
        if (!considerAllStructures) {
            return false;
        }
        if (minSpanSum <= 0) {
            return true;
        }
        return (box.getXSpan() + box.getZSpan()) >= minSpanSum;
    }

    public static boolean isStructureEligibleForLock(String structId, BoundingBox box, boolean hasActiveBoss, int minSpanSum) {
        return isStructureEligibleForLock(structId, box, hasActiveBoss, minSpanSum, isConsiderAllStructures());
    }

    public static boolean isStructureEligibleForLock(String structId, BoundingBox box, boolean hasActiveBoss) {
        return isStructureEligibleForLock(structId, box, hasActiveBoss, getBossStructureMinHorizontalSpanSum(), isConsiderAllStructures());
    }

    public static boolean isStructureEligibleForLock(ResourceLocation structId, BoundingBox box, boolean hasActiveBoss) {
        return isStructureEligibleForLock(structId != null ? structId.toString() : null, box, hasActiveBoss, getBossStructureMinHorizontalSpanSum(), isConsiderAllStructures());
    }

    public static boolean isStructureEligibleForLock(ResourceLocation structId, BoundingBox box, boolean hasActiveBoss, int minSpanSum) {
        return isStructureEligibleForLock(structId != null ? structId.toString() : null, box, hasActiveBoss, minSpanSum, isConsiderAllStructures());
    }

    public static boolean isStructureEligibleForLock(String structId, BoundingBox box, boolean hasActiveBoss, boolean considerAllStructures) {
        return isStructureEligibleForLock(structId, box, hasActiveBoss, getBossStructureMinHorizontalSpanSum(), considerAllStructures);
    }

    public static boolean isStructureEligibleForLock(ResourceLocation structId, BoundingBox box, boolean hasActiveBoss, boolean considerAllStructures) {
        return isStructureEligibleForLock(structId != null ? structId.toString() : null, box, hasActiveBoss, getBossStructureMinHorizontalSpanSum(), considerAllStructures);
    }

    public static boolean isStructureEligibleForLock(ResourceLocation structId, BoundingBox box, boolean hasActiveBoss, int minSpanSum, boolean considerAllStructures) {
        return isStructureEligibleForLock(structId != null ? structId.toString() : null, box, hasActiveBoss, minSpanSum, considerAllStructures);
    }
}
