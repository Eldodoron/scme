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

import java.lang.reflect.Method;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Evaluates whether a {@link ServerPlayer} is inside an Arena Zone and manages
 * 3D hysteresis transitions, piece-accurate anti-spoiler structure detection,
 * adaptive {@link ArenaShape} footprints ({@code CIRCLE}, {@code SQUARE}, {@code DIAMOND}, {@code RECTANGLE}),
 * activation modes ({@link ArenaActivationMode}), built-in detectors, and custom zones.
 */
public final class ArenaDetector {

    public static final int MAX_CACHED_STRUCTURE_BOXES = 512;
    private static final long BOSS_RETENTION_POLL_INTERVAL_TICKS = 10L;

    /** Arenas registered programmatically via {@link ScmeApi#registerArena} or runtime calls; preserved across config reloads. */
    private static final Map<String, ArenaZone> API_CUSTOM_ARENAS = new ConcurrentHashMap<>();
    /** Immutable snapshot of arenas loaded from TOML/JSON configuration; atomically swapped on reload without touching API registrations. */
    private static volatile Map<String, ArenaZone> configCustomArenas = Map.of();
    private static final Object CONFIG_ARENAS_LOCK = new Object();

    /** Bounded LRU cache of structure bounding boxes to prevent unbounded memory growth on long-running servers. */
    private static final Map<String, BoundingBox> ACTIVE_STRUCTURE_BOXES = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, BoundingBox> eldest) {
                    return size() > MAX_CACHED_STRUCTURE_BOXES;
                }
            }
    );
    private static final Map<ResourceLocation, ScmeApi.DynamicArenaProvider> DYNAMIC_PROVIDERS = new ConcurrentHashMap<>();
    private static final AtomicLong CONFIG_VERSION = new AtomicLong(1L);
    private static final Map<UUID, Long> LAST_REFRESHED_CONFIG_VERSION = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> LAST_BOSS_RETENTION_CHECK_TICK = new ConcurrentHashMap<>();
    private static volatile boolean configArenasLoaded = false;

    private static final ClassValue<Optional<Method>> IS_DYING_METHOD_CACHE = new ClassValue<>() {
        @Override
        protected Optional<Method> computeValue(Class<?> type) {
            try {
                Method m = type.getMethod("isDying");
                if (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class) {
                    return Optional.of(m);
                }
            } catch (NoSuchMethodException ignored) {
            }
            return Optional.empty();
        }
    };

    private ArenaDetector() {
    }

    /** Increments the configuration version so active locks re-evaluate config changes on their next tick. */
    public static void bumpConfigVersion() {
        CONFIG_VERSION.incrementAndGet();
    }

    public static long getConfigVersion() {
        return CONFIG_VERSION.get();
    }

    /**
     * Returns a monotonically advancing server tick counter that continues incrementing even
     * when {@code /tick freeze} pauses {@link ServerLevel#getGameTime()}.
     */
    public static long getServerTick(ServerLevel level) {
        if (level == null) {
            return 0L;
        }
        net.minecraft.server.MinecraftServer server = level.getServer();
        return server != null ? (long) server.getTickCount() : level.getGameTime();
    }

    /** Evicts cached structure bounding boxes (called on server shutdown to avoid leaking across worlds). */
    public static void clearStructureBoxCache() {
        ACTIVE_STRUCTURE_BOXES.clear();
    }

    private static String structureBoxKey(ResourceLocation dimensionId, String zoneId) {
        return dimensionId != null ? (dimensionId + "|" + zoneId) : zoneId;
    }

    public static void cacheStructureBox(String zoneId, BoundingBox box) {
        cacheStructureBox(null, zoneId, box);
    }

    public static void cacheStructureBox(ResourceLocation dimensionId, String zoneId, BoundingBox box) {
        if (zoneId != null && box != null) {
            ACTIVE_STRUCTURE_BOXES.put(structureBoxKey(dimensionId, zoneId), box);
        }
    }

    public static BoundingBox getCachedStructureBox(String zoneId) {
        return getCachedStructureBox(null, zoneId);
    }

    public static BoundingBox getCachedStructureBox(ResourceLocation dimensionId, String zoneId) {
        if (zoneId == null) {
            return null;
        }
        if (dimensionId != null) {
            BoundingBox scoped = ACTIVE_STRUCTURE_BOXES.get(structureBoxKey(dimensionId, zoneId));
            if (scoped != null) {
                return scoped;
            }
        }
        return ACTIVE_STRUCTURE_BOXES.get(zoneId);
    }

    public static int getCachedStructureBoxCount() {
        return ACTIVE_STRUCTURE_BOXES.size();
    }

    public static void registerCustomArena(ArenaZone zone) {
        if (zone != null) {
            API_CUSTOM_ARENAS.put(zone.id(), zone);
            bumpConfigVersion();
        }
    }

    public static void registerConfigArena(ArenaZone zone) {
        if (zone != null) {
            ensureConfigArenasLoaded();
            synchronized (CONFIG_ARENAS_LOCK) {
                Map<String, ArenaZone> updated = new LinkedHashMap<>(configCustomArenas);
                updated.put(zone.id(), zone);
                configCustomArenas = Collections.unmodifiableMap(updated);
            }
            bumpConfigVersion();
        }
    }

    /**
     * Atomically merges a batch of configuration arenas into the active config-arena snapshot
     * without clearing existing entries mid-operation.
     */
    public static void mergeConfigArenas(Collection<ArenaZone> zones) {
        if (zones == null || zones.isEmpty()) {
            return;
        }
        boolean modified = false;
        synchronized (CONFIG_ARENAS_LOCK) {
            Map<String, ArenaZone> updated = new LinkedHashMap<>(configCustomArenas);
            for (ArenaZone zone : zones) {
                if (zone != null) {
                    updated.put(zone.id(), zone);
                    modified = true;
                }
            }
            if (modified) {
                configCustomArenas = Collections.unmodifiableMap(updated);
            }
        }
        if (modified) {
            bumpConfigVersion();
        }
    }

    public static void replaceConfigArenas(Collection<ArenaZone> zones) {
        synchronized (CONFIG_ARENAS_LOCK) {
            if (zones == null || zones.isEmpty()) {
                configCustomArenas = Map.of();
                if (!ScmeConfig.COMMON_SPEC.isLoaded()) {
                    configArenasLoaded = false;
                }
            } else {
                Map<String, ArenaZone> staged = new LinkedHashMap<>();
                for (ArenaZone zone : zones) {
                    if (zone != null) {
                        staged.put(zone.id(), zone);
                    }
                }
                configCustomArenas = staged.isEmpty() ? Map.of() : Collections.unmodifiableMap(staged);
            }
        }
        bumpConfigVersion();
    }

    public static boolean unregisterCustomArena(String id) {
        if (id == null) return false;
        ensureConfigArenasLoaded();
        boolean removedApi = API_CUSTOM_ARENAS.remove(id) != null;
        boolean removedCfg = false;
        synchronized (CONFIG_ARENAS_LOCK) {
            if (configCustomArenas.containsKey(id)) {
                Map<String, ArenaZone> updated = new LinkedHashMap<>(configCustomArenas);
                removedCfg = updated.remove(id) != null;
                configCustomArenas = updated.isEmpty() ? Map.of() : Collections.unmodifiableMap(updated);
            }
        }
        if (removedApi || removedCfg) {
            bumpConfigVersion();
            return true;
        }
        return false;
    }

    private static ArenaZone findCustomArena(String id) {
        if (id == null) return null;
        ArenaZone cfg = configCustomArenas.get(id);
        return cfg != null ? cfg : API_CUSTOM_ARENAS.get(id);
    }

    public static Collection<ArenaZone> getCustomArenas() {
        ensureConfigArenasLoaded();
        Map<String, ArenaZone> cfgSnapshot = configCustomArenas;
        boolean apiEmpty = API_CUSTOM_ARENAS.isEmpty();
        boolean cfgEmpty = cfgSnapshot.isEmpty();
        if (apiEmpty && cfgEmpty) {
            return Collections.emptyList();
        }
        if (apiEmpty) {
            return cfgSnapshot.values();
        }
        if (cfgEmpty) {
            return Collections.unmodifiableCollection(API_CUSTOM_ARENAS.values());
        }
        Map<String, ArenaZone> combined = new LinkedHashMap<>(API_CUSTOM_ARENAS);
        combined.putAll(cfgSnapshot);
        return Collections.unmodifiableCollection(combined.values());
    }

    public static void registerProvider(ResourceLocation id, ScmeApi.DynamicArenaProvider provider) {
        DYNAMIC_PROVIDERS.put(id, provider);
    }

    private static final AtomicBoolean IS_RELOADING_CONFIG = new AtomicBoolean(false);

    public static void reloadConfigArenas() {
        if (!IS_RELOADING_CONFIG.compareAndSet(false, true)) {
            return;
        }
        try {
            loadConfigArenasSnapshot(true);
            ArenaActivationMode.reloadFromConfig();
            bumpConfigVersion();
        } finally {
            IS_RELOADING_CONFIG.set(false);
        }
    }

    private static void ensureConfigArenasLoaded() {
        if (configArenasLoaded) {
            return;
        }
        loadConfigArenasSnapshot(false);
    }

    private static void loadConfigArenasSnapshot(boolean forceReload) {
        synchronized (CONFIG_ARENAS_LOCK) {
            if (!forceReload && configArenasLoaded) {
                return;
            }
            try {
                if (!ScmeConfig.COMMON_SPEC.isLoaded()) {
                    return;
                }
                Map<String, ArenaZone> staged = new LinkedHashMap<>();
                List<? extends String> entries = ScmeConfig.CUSTOM_ARENAS.get();
                for (String raw : entries) {
                    ArenaZone parsed = parseCustomArenaEntry(raw);
                    if (parsed != null) {
                        staged.put(parsed.id(), parsed);
                    }
                }

                // Reconcile structures & JSON arenas into staged before atomic publish
                List<ArenaZone> reconciledArenas = com.eldodoron.Scme.config.ConfigPersistenceManager.reconcileAllOnLoadReturningArenas();
                for (ArenaZone reconciled : reconciledArenas) {
                    if (reconciled != null) {
                        staged.put(reconciled.id(), reconciled);
                    }
                }

                configCustomArenas = staged.isEmpty() ? Map.of() : Collections.unmodifiableMap(staged);
                configArenasLoaded = true;
            } catch (Exception e) {
                Scme.LOGGER.warn("Failed to parse custom_arenas or custom_structures from config", e);
            }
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
                if (id.isEmpty()) {
                    Scme.LOGGER.warn("Empty arena ID in custom arena entry '{}'; skipping", clean);
                    return null;
                }
                String name = parts[1].trim();
                if (name.isEmpty()) {
                    name = id;
                }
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
     * Pure helper verifying whether a manual lock or non-manual active lock should be retained.
     * Manual locks are exclusively governed by {@code manualOverride}; once cleared (via Quick-Lock
     * toggle or {@code /scme unlock}), a manual {@code currentLock} is never retained even inside bounds.
     */
    public static boolean shouldRetainManualOrAutoLock(
            ArenaZone currentLock,
            ArenaZone manualOverride,
            ResourceLocation dimId,
            double px,
            double py,
            double pz
    ) {
        if (manualOverride != null) {
            return manualOverride.dimensionId().equals(dimId) && manualOverride.shouldStayActive(px, py, pz);
        }
        if (currentLock == null || currentLock.manualLock() || !currentLock.dimensionId().equals(dimId)) {
            return false;
        }
        return currentLock.shouldStayActive(px, py, pz);
    }

    /**
     * Evaluates the target {@link ArenaZone} for a player given their current lock state.
     */
    public static Optional<ArenaZone> detectArena(ServerPlayer player, ArenaZone currentLock, ArenaZone manualOverride) {
        if (!isModEnabled()) {
            if (manualOverride != null) {
                ArenaLockManager.clearManualOverrideSilent(player.getUUID());
            }
            return Optional.empty();
        }

        ensureConfigArenasLoaded();

        ServerLevel level = player.serverLevel();
        PlayerDismissedArenas.ensureLoaded(level.getServer());
        ResourceLocation dimId = level.dimension().location();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        // Check manual lock override
        if (manualOverride != null) {
            if (shouldRetainManualOrAutoLock(null, manualOverride, dimId, px, py, pz)) {
                return Optional.of(manualOverride);
            } else {
                ArenaLockManager.clearManualOverrideSilent(player.getUUID());
            }
        }

        // Check active arena lock and hysteresis boundaries (Retention).
        // Manual locks are managed exclusively by manualOverride above so clearing/toggling them releases immediately.
        if (shouldRetainManualOrAutoLock(currentLock, null, dimId, px, py, pz)
                && !PlayerDismissedArenas.isDismissed(player.getUUID(), dimId, currentLock.id())) {
            String structId = extractStructureIdFromZone(currentLock);
            String modNs = extractModNamespaceFromZone(currentLock, structId);
            ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(currentLock.id(), structId, modNs);
            if (mode != ArenaActivationMode.Mode.DISABLED) {
                UUID playerUuid = player.getUUID();
                if (mode == ArenaActivationMode.Mode.BOSS_ONLY) {
                    long serverTick = getServerTick(level);
                    Long lastCheck = LAST_BOSS_RETENTION_CHECK_TICK.get(playerUuid);
                    if (lastCheck == null || (serverTick - lastCheck) >= BOSS_RETENTION_POLL_INTERVAL_TICKS || serverTick < lastCheck) {
                        LAST_BOSS_RETENTION_CHECK_TICK.put(playerUuid, serverTick);
                        if (!hasActiveBossForZone(player, level, currentLock)) {
                            LAST_BOSS_RETENTION_CHECK_TICK.remove(playerUuid);
                            return Optional.empty();
                        }
                    }
                }
                long curCfgVer = CONFIG_VERSION.get();
                Long lastVer = LAST_REFRESHED_CONFIG_VERSION.get(playerUuid);
                if (lastVer == null || lastVer != curCfgVer) {
                    LAST_REFRESHED_CONFIG_VERSION.put(playerUuid, curCfgVer);
                    return refreshRetainedZoneIfConfigChanged(currentLock, px, py, pz);
                }
                return Optional.of(currentLock);
            }
        }

        // Check custom registered arenas (both config-loaded and programmatic API arenas)
        for (ArenaZone zone : getCustomArenas()) {
            if (zone.dimensionId().equals(dimId) && zone.shouldActivate(px, py, pz)) {
                if (PlayerDismissedArenas.isDismissed(player.getUUID(), dimId, zone.id())) {
                    continue;
                }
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
            if (isDetectMainEndIsland()
                    && !PlayerDismissedArenas.isDismissed(player.getUUID(), dimId, "end_main_island")) {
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
                    if (!PlayerDismissedArenas.isDismissed(player.getUUID(), dimId, zoneId)) {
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
                    ArenaZone provided = result.get();
                    if (provided.manualLock()
                            || !PlayerDismissedArenas.isDismissed(player.getUUID(), provided.dimensionId(), provided.id())) {
                        return result;
                    }
                }
            } catch (Exception e) {
                Scme.LOGGER.error("Error in custom DynamicArenaProvider", e);
            }
        }

        return Optional.empty();
    }

    /**
     * Refreshes a retained {@link ArenaZone} after a config change and verifies that the player
     * still lies within the refreshed zone's hysteresis bounds, releasing cleanly without a 1-tick
     * re-lock flash if the zone shrank past the player's position.
     */
    public static Optional<ArenaZone> refreshRetainedZoneIfConfigChanged(
            ArenaZone currentLock,
            double px,
            double py,
            double pz
    ) {
        ArenaZone refreshed = refreshZoneIfConfigChanged(currentLock);
        if (refreshed == null || !refreshed.shouldStayActive(px, py, pz)) {
            return Optional.empty();
        }
        return Optional.of(refreshed);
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
        ArenaZone custom = findCustomArena(currentLock.id());
        if (custom != null && !custom.equals(currentLock)) {
            return custom;
        }

        // 4. Boss / Dungeon Structures
        if (currentLock.id().startsWith("boss_struct:")) {
            String structId = extractStructureIdFromZone(currentLock);
            if (structId != null) {
                int minRadius = ScmeConfig.COMMON_SPEC.isLoaded()
                        ? ScmeConfig.BOSS_STRUCTURE_MIN_CHUNK_RADIUS.get()
                        : 3;
                BoundingBox cachedBox = getCachedStructureBox(currentLock.dimensionId(), currentLock.id());
                ResourceLocation structRl = ResourceLocation.tryParse(structId.toLowerCase(java.util.Locale.ROOT));

                // Single-source structure geometry/shape/underground logic when the bounding box is cached
                if (cachedBox != null && structRl != null) {
                    ArenaZone rebuilt = StructureArenaProfiles.createZoneForStructure(
                            currentLock.dimensionId(),
                            structRl,
                            cachedBox,
                            minRadius
                    );
                    if (!rebuilt.id().equals(currentLock.id())
                            || rebuilt.centerChunkX() != currentLock.centerChunkX()
                            || rebuilt.centerChunkZ() != currentLock.centerChunkZ()) {
                        rebuilt = new ArenaZone(
                                currentLock.id(),
                                rebuilt.displayName(),
                                currentLock.dimensionId(),
                                currentLock.centerChunkX(),
                                currentLock.centerChunkZ(),
                                rebuilt.chunkRadius(),
                                rebuilt.chunkRadiusZ(),
                                rebuilt.shape(),
                                rebuilt.enterRadiusBlocks(),
                                rebuilt.enterRadiusBlocksZ(),
                                rebuilt.exitRadiusBlocks(),
                                rebuilt.exitRadiusBlocksZ(),
                                rebuilt.minBlockY(),
                                rebuilt.maxBlockY(),
                                rebuilt.verticalExitBufferBlocks(),
                                false
                        );
                    }
                    return rebuilt.equals(currentLock) ? currentLock : rebuilt;
                }

                // Fallback when cachedBox is unavailable (e.g. LRU-evicted or synthetic zone)
                StructureArenaProfiles.Profile profile = StructureArenaProfiles.getProfile(structId);
                boolean hasExplicit = StructureArenaProfiles.hasExplicitProfile(structId);
                ArenaShape targetShape = profile != null ? profile.preferredShape() : currentLock.shape();
                int extraChunkMargin = 0;
                if (!hasExplicit && ScmeConfig.COMMON_SPEC.isLoaded()) {
                    try {
                        extraChunkMargin = Math.clamp(ScmeConfig.BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN.get(), 0, 6);
                    } catch (Exception ignored) {
                    }
                }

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
                        finalRadius = Math.clamp((int) Math.ceil(maxDistX / 16.0) + extraChunkMargin, minRadius, 24);
                        targetRadiusZ = Math.clamp((int) Math.ceil(maxDistZ / 16.0) + extraChunkMargin, minRadius, 24);
                    } else if (targetShape == ArenaShape.DIAMOND) {
                        int r = Math.clamp((int) Math.ceil(Math.max(maxDistX, maxDistZ) / 16.0) + 1 + extraChunkMargin, minRadius, 24);
                        finalRadius = r;
                        targetRadiusZ = r;
                    } else {
                        int r = Math.clamp((int) Math.ceil(Math.max(maxDistX, maxDistZ) / 16.0) + extraChunkMargin, minRadius, 24);
                        finalRadius = r;
                        targetRadiusZ = r;
                    }
                } else {
                    finalRadius = Math.max(minRadius, currentLock.chunkRadius());
                    targetRadiusZ = targetShape == ArenaShape.RECTANGLE
                            ? Math.max(minRadius, currentLock.chunkRadiusZ())
                            : finalRadius;
                }

                int hExit = profile != null ? profile.horizontalExitBufferBlocks() : 16;
                if (!hasExplicit && ScmeConfig.COMMON_SPEC.isLoaded()) {
                    try {
                        hExit = Math.max(8, ScmeConfig.BOSS_STRUCTURE_HYSTERESIS_BUFFER.get());
                    } catch (Exception ignored) {}
                }
                int vExit = profile != null ? profile.verticalExitBufferBlocks() : currentLock.verticalExitBufferBlocks();
                if (!hasExplicit && ScmeConfig.COMMON_SPEC.isLoaded()) {
                    try {
                        int cfgVExit = Math.clamp(ScmeConfig.BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER.get(), 4, 64);
                        vExit = currentLock.maxBlockY() < 48 ? Math.min(cfgVExit, 12) : cfgVExit;
                    } catch (Exception ignored) {}
                }

                int targetEnterX = (currentLock.shape() == ArenaShape.RECTANGLE && targetShape != ArenaShape.RECTANGLE)
                        ? Math.max(currentLock.enterRadiusBlocks(), currentLock.enterRadiusBlocksZ())
                        : currentLock.enterRadiusBlocks();
                int targetEnterZ = targetShape == ArenaShape.RECTANGLE
                        ? currentLock.enterRadiusBlocksZ()
                        : targetEnterX;
                if (profile != null && profile.customChunkRadiusX() > 0) {
                    targetEnterX = Math.max(16, finalRadius * 16 - 8);
                    targetEnterZ = targetShape == ArenaShape.RECTANGLE
                            ? Math.max(16, targetRadiusZ * 16 - 8)
                            : targetEnterX;
                }
                int targetExitX = targetEnterX + hExit;
                int targetExitZ = targetShape == ArenaShape.RECTANGLE
                        ? targetEnterZ + hExit
                        : targetExitX;

                int targetMinY = currentLock.minBlockY();
                int targetMaxY = currentLock.maxBlockY();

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
        return determineReleaseReason(uuid, dim, px, py, pz, lock, () -> hasActiveBossForZone(player, player.serverLevel(), lock));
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
        return determineReleaseReason(playerUuid, currentDim, px, py, pz, lock, () -> hasActiveBoss);
    }

    public static String determineReleaseReason(
            UUID playerUuid,
            ResourceLocation currentDim,
            double px,
            double py,
            double pz,
            ArenaZone lock,
            java.util.function.BooleanSupplier hasActiveBossSupplier
    ) {
        if (lock == null) {
            return "MODE_DENIED";
        }
        if (playerUuid != null && ArenaLockManager.hasPendingManualRelease(playerUuid)) {
            return "MANUAL";
        }
        if (currentDim != null && !currentDim.equals(lock.dimensionId())) {
            return "DIMENSION";
        }
        if (!lock.manualLock() && playerUuid != null
                && PlayerDismissedArenas.isDismissed(playerUuid, lock.dimensionId(), lock.id())) {
            return "DISMISSED";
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
        if (!lock.manualLock()) {
            ArenaZone refreshed = refreshZoneIfConfigChanged(lock);
            if (refreshed == null || !refreshed.shouldStayActive(px, py, pz)) {
                return "EXITED_BOUNDS";
            }
        }
        if (mode == ArenaActivationMode.Mode.BOSS_ONLY && !lock.manualLock()) {
            if (hasActiveBossSupplier == null || !hasActiveBossSupplier.getAsBoolean()) {
                return "BOSS_DEFEATED";
            }
        }
        return "MODE_DENIED";
    }

    private static final long BOSS_GRACE_PERIOD_MS = 10_000L;
    private record BossPresenceRecord(long timestamp, String entityInfo, ResourceLocation dimensionId) {}
    private record StructureScanStamp(ResourceLocation dimensionId, long gameTime, int chunkX, int chunkZ) {}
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
            LAST_REFRESHED_CONFIG_VERSION.remove(playerUuid);
            LAST_BOSS_RETENTION_CHECK_TICK.remove(playerUuid);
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
        return hasRecentBossPresence(null, zoneKey);
    }

    public static boolean hasRecentBossPresence(ResourceLocation dimensionId, String zoneKey) {
        if (zoneKey == null) return false;
        BossPresenceRecord record = RECENT_BOSS_PRESENCE.get(zoneKey);
        if (record == null) return false;
        if (System.currentTimeMillis() - record.timestamp() > BOSS_GRACE_PERIOD_MS) {
            RECENT_BOSS_PRESENCE.remove(zoneKey, record);
            return false;
        }
        if (dimensionId != null && record.dimensionId() != null && !record.dimensionId().equals(dimensionId)) {
            return false;
        }
        return true;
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
            ArenaZone custom = findCustomArena(zoneKey);
            if (custom != null && custom.dimensionId().equals(entityDim) && isBossDeathWithinLockBounds(custom, ex, ey, ez)) {
                RECENT_BOSS_PRESENCE.remove(zoneKey);
            } else if (zoneKey.equals("end_main_island") && entityDim.equals(Level.END.location())) {
                double endRadius = Math.max(250, getMainEndExitRadius() + 32);
                if ((ex * ex + ez * ez) <= endRadius * endRadius) {
                    RECENT_BOSS_PRESENCE.remove(zoneKey);
                }
            } else if (zoneKey.startsWith("chaos_island_") && entityDim.equals(Level.END.location())) {
                String[] parts = zoneKey.split("_");
                if (parts.length >= 4) {
                    try {
                        int gx = Integer.parseInt(parts[2]);
                        int gz = Integer.parseInt(parts[3]);
                        double chaosRadius = Math.max(320, getChaosIslandExitRadius() + 32);
                        if (Math.abs(ex - gx) <= chaosRadius && Math.abs(ez - gz) <= chaosRadius) {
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
                            int ecx = SectionPos.posToSectionCoord(ex);
                            int ecz = SectionPos.posToSectionCoord(ez);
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
        LAST_REFRESHED_CONFIG_VERSION.clear();
        LAST_BOSS_RETENTION_CHECK_TICK.clear();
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

        // Check 10s grace period for this zone (enforcing dimension isolation)
        if (zoneKey != null) {
            BossPresenceRecord record = RECENT_BOSS_PRESENCE.get(zoneKey);
            if (record != null) {
                if (now - record.timestamp() > BOSS_GRACE_PERIOD_MS) {
                    RECENT_BOSS_PRESENCE.remove(zoneKey, record);
                } else if (record.dimensionId() == null || record.dimensionId().equals(level.dimension().location())) {
                    if (player != null) {
                        setBossMatchedEntity(player.getUUID(), record.entityInfo());
                    } else {
                        setLastBossMatchedEntity(record.entityInfo());
                    }
                    return true;
                }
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
            long serverTick = getServerTick(level);
            StructureScanStamp prevScan = LAST_STRUCTURE_SCAN.get(playerUuid);
            if (prevScan != null
                    && dimId.equals(prevScan.dimensionId())
                    && prevScan.chunkX() == centerChunkX
                    && prevScan.chunkZ() == centerChunkZ
                    && (serverTick - prevScan.gameTime()) >= 0L
                    && (serverTick - prevScan.gameTime()) < 4L) {
                return Optional.empty();
            }
            LAST_STRUCTURE_SCAN.put(playerUuid, new StructureScanStamp(dimId, serverTick, centerChunkX, centerChunkZ));

            Registry<Structure> structureRegistry = level.registryAccess().registryOrThrow(Registries.STRUCTURE);
            Map<Structure, LongSet> evaluatedStartsByStructure = new IdentityHashMap<>();

            // Scan loaded chunks up to 8 chunks out (perimeter-only per ring = 289 cells instead of 969 iterations)
            // so structures with customChunkRadiusX > 2 (e.g. Frostmaw Lair R=5) are discovered immediately on entry.
            for (int r = 0; r <= 8; r++) {
                if (r == 0) {
                    Optional<ArenaZone> hit = scanChunkForBossStructure(
                            player, level, dimId, px, py, pz, centerChunkX, centerChunkZ,
                            structureRegistry, evaluatedStartsByStructure
                    );
                    if (hit.isPresent()) return hit;
                    continue;
                }
                // Top and bottom rows of ring r
                for (int dx = -r; dx <= r; dx++) {
                    Optional<ArenaZone> hitTop = scanChunkForBossStructure(
                            player, level, dimId, px, py, pz, centerChunkX + dx, centerChunkZ - r,
                            structureRegistry, evaluatedStartsByStructure
                    );
                    if (hitTop.isPresent()) return hitTop;
                    Optional<ArenaZone> hitBottom = scanChunkForBossStructure(
                            player, level, dimId, px, py, pz, centerChunkX + dx, centerChunkZ + r,
                            structureRegistry, evaluatedStartsByStructure
                    );
                    if (hitBottom.isPresent()) return hitBottom;
                }
                // Left and right columns of ring r (excluding corners already scanned)
                for (int dz = -r + 1; dz <= r - 1; dz++) {
                    Optional<ArenaZone> hitLeft = scanChunkForBossStructure(
                            player, level, dimId, px, py, pz, centerChunkX - r, centerChunkZ + dz,
                            structureRegistry, evaluatedStartsByStructure
                    );
                    if (hitLeft.isPresent()) return hitLeft;
                    Optional<ArenaZone> hitRight = scanChunkForBossStructure(
                            player, level, dimId, px, py, pz, centerChunkX + r, centerChunkZ + dz,
                            structureRegistry, evaluatedStartsByStructure
                    );
                    if (hitRight.isPresent()) return hitRight;
                }
            }
        } catch (Exception ignored) {
            // Ignore lookup errors for ungenerated chunk references
        }
        return Optional.empty();
    }

    private static Optional<ArenaZone> scanChunkForBossStructure(
            ServerPlayer player,
            ServerLevel level,
            ResourceLocation dimId,
            double px,
            double py,
            double pz,
            int curCx,
            int curCz,
            Registry<Structure> structureRegistry,
            Map<Structure, LongSet> evaluatedStartsByStructure
    ) {
        net.minecraft.world.level.chunk.LevelChunk chunk = level.getChunkSource().getChunkNow(curCx, curCz);
        if (chunk == null) {
            return Optional.empty();
        }
        Map<Structure, LongSet> references = chunk.getAllReferences();
        if (references.isEmpty()) {
            return Optional.empty();
        }

        for (Map.Entry<Structure, LongSet> entry : references.entrySet()) {
            Structure structure = entry.getKey();
            ResourceLocation structId = structureRegistry.getKey(structure);
            String structIdStr = structId != null ? structId.toString() : "unknown:structure";
            String modNs = structId != null ? structId.getNamespace() : "minecraft";

            LongSet seenStarts = evaluatedStartsByStructure.computeIfAbsent(
                    structure, k -> new it.unimi.dsi.fastutil.longs.LongOpenHashSet()
            );
            for (long startChunkLong : entry.getValue()) {
                if (!seenStarts.add(startChunkLong)) {
                    continue;
                }
                ChunkPos startChunk = new ChunkPos(startChunkLong);
                net.minecraft.world.level.chunk.ChunkAccess startChunkAccess =
                        level.getChunkSource().getChunkNow(startChunk.x, startChunk.z);
                if (startChunkAccess == null) {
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
                if (PlayerDismissedArenas.isDismissed(player.getUUID(), dimId, zoneId)) {
                    continue;
                }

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
        return Optional.empty();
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
        if (!isBossEntityType(entity)) {
            return false;
        }
        Optional<Method> isDyingMethod = IS_DYING_METHOD_CACHE.get(entity.getClass());
        if (isDyingMethod.isPresent()) {
            try {
                Object res = isDyingMethod.get().invoke(entity);
                if (res instanceof Boolean dying && dying) {
                    return false;
                }
            } catch (Exception ignored) {
            }
        }
        return true;
    }

    public static boolean isBossDeathWithinLockBounds(ArenaZone lock, double ex, double ey, double ez) {
        if (lock == null) {
            return false;
        }
        double dx = Math.abs(ex - lock.centerBlockX());
        double dz = Math.abs(ez - lock.centerBlockZ());
        boolean xzInRange = dx <= (lock.exitRadiusBlocks() + 32.0)
                && dz <= (lock.exitRadiusBlocksZ() + 32.0);
        boolean yInRange = ey >= (lock.minBlockY() - lock.verticalExitBufferBlocks() - 16)
                && ey <= (lock.maxBlockY() + lock.verticalExitBufferBlocks() + 16);
        return xzInRange && yInRange;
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
            UUID playerUuid = player.getUUID();
            ArenaZone lock = ArenaLockManager.getActiveLock(playerUuid);
            if (lock != null && !lock.manualLock()) {
                String structId = extractStructureIdFromZone(lock);
                String modNs = extractModNamespaceFromZone(lock, structId);
                ArenaActivationMode.Mode mode = ArenaActivationMode.resolveEffectiveMode(lock.id(), structId, modNs);
                if (mode == ArenaActivationMode.Mode.BOSS_ONLY && lock.dimensionId().equals(entityDim)) {
                    if (isBossDeathWithinLockBounds(lock, ex, ey, ez)) {
                        LAST_BOSS_RETENTION_CHECK_TICK.remove(playerUuid);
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
