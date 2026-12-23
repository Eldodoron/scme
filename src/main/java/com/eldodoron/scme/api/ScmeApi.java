package com.eldodoron.scme.api;

import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.EntityBoundArenaManager;
import com.eldodoron.scme.core.StructureArenaProfiles;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.neoforge.common.NeoForge;
import org.jetbrains.annotations.Nullable;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiFunction;

/**
 * Public API for Spatial Chunk Management Engine (SCME) v1.
 * <p>
 * Separates registrations into three lifecycles so world-specific or reloadable entries
 * do not persist across saves or {@code /reload}:
 * <ol>
 *     <li><b>JVM / Mod-Lifetime</b> (thread-safe for parallel {@code FMLCommonSetupEvent}):
 *     {@link #registerModStructureProfile}, {@link #registerModDefaultMode},
 *     {@link #registerBossStateProvider}, {@link #registerDynamicProvider}, {@link #registerModArena}.</li>
 *     <li><b>Reload-Scoped</b> (atomically replaced on {@code /reload} via datapack reload & {@link ScmeReloadEvent}):
 *     {@link #applyReloadData}, {@link #fireReloadEventAndApply}, {@link #clearReloadData}.</li>
 *     <li><b>World / Runtime-Scoped & Entity-Bound</b> (cleared automatically on {@code ServerStoppedEvent}):
 *     {@link #registerArena}, {@link #unregisterArena}, {@link #bindArenaToEntity}, {@link #unbindArenaFromEntity}.</li>
 * </ol>
 */
public final class ScmeApi {

    /** Semantic version of the SCME Public Java API, Datapack schema, and KubeJS contract. */
    public static final String API_VERSION = "1.0.0";

    private ScmeApi() {
    }

    /**
     * Functional provider allowing third-party mods to dynamically detect an arena
     * for a given player.
     */
    @FunctionalInterface
    public interface DynamicArenaProvider extends BiFunction<ServerPlayer, ArenaZone, Optional<ArenaZone>> {
        @Override
        Optional<ArenaZone> apply(ServerPlayer player, ArenaZone currentLock);
    }

    // =========================================================================
    // Builders
    // =========================================================================

    /**
     * Creates an {@link ArenaZoneBuilder}.
     */
    public static ArenaZoneBuilder arenaBuilder(
            String id,
            ResourceLocation dimensionId,
            int centerChunkX,
            int centerChunkZ
    ) {
        return ArenaZoneBuilder.create(id, dimensionId, centerChunkX, centerChunkZ);
    }

    /**
     * Starts a fluent {@link StructureProfileSpec.Builder}.
     */
    public static StructureProfileSpec.Builder structureProfileBuilder(ResourceLocation structureId) {
        return StructureProfileSpec.builder(structureId);
    }

    /**
     * Starts a fluent {@link BoundArenaSpec.Builder} for entity-bound arenas.
     */
    public static BoundArenaSpec.Builder boundArenaBuilder() {
        return BoundArenaSpec.builder();
    }

    // =========================================================================
    // Lifecycle 1: JVM / Mod-Lifetime Registrations (Thread-safe for FMLCommonSetupEvent)
    // =========================================================================

    /**
     * Registers a mod-provided structure profile (and optional default activation mode) for the
     * lifetime of the JVM. Overridable by Datapacks, KubeJS, and sparse user config.
     */
    public static void registerModStructureProfile(StructureProfileSpec spec) {
        if (spec == null || spec.structureId() == null) {
            return;
        }
        StructureArenaProfiles.registerModProfile(spec.toProfile());
        spec.defaultMode().ifPresent(mode ->
                ArenaActivationMode.registerModDefaultAreaMode(spec.structureId().toString(), mode)
        );
    }

    /**
     * Registers a mod-provided default activation mode for a target
     * ({@code mod:<namespace>}, {@code area:<id>}, or bare structure/area ID).
     */
    public static void registerModDefaultMode(String targetId, ArenaActivationMode.Mode mode) {
        ArenaActivationMode.registerModDefaultMode(targetId, mode);
    }

    /**
     * Registers a quad-state {@link BossStateProvider} for accurate dormant/active/defeated tracking.
     */
    public static void registerBossStateProvider(ResourceLocation providerId, BossStateProvider provider) {
        ArenaDetector.registerBossStateProvider(providerId, provider);
    }

    public static boolean unregisterBossStateProvider(ResourceLocation providerId) {
        return ArenaDetector.unregisterBossStateProvider(providerId);
    }

    /**
     * Registers a custom dynamic arena provider with default priority {@code 0}.
     */
    public static void registerDynamicProvider(ResourceLocation providerId, DynamicArenaProvider provider) {
        ArenaDetector.registerProvider(providerId, 0, provider);
    }

    /**
     * Registers a custom dynamic arena provider with explicit integer priority
     * (higher priority runs first; ties break deterministically by {@link ResourceLocation}).
     */
    public static void registerDynamicProvider(
            ResourceLocation providerId,
            int priority,
            DynamicArenaProvider provider
    ) {
        ArenaDetector.registerProvider(providerId, priority, provider);
    }

    public static boolean unregisterDynamicProvider(ResourceLocation providerId) {
        return ArenaDetector.unregisterProvider(providerId);
    }

    /**
     * Registers a mod-lifetime static {@link ArenaZone} preserved across {@code /reload}
     * and {@code ServerStoppedEvent}.
     */
    public static void registerModArena(ArenaZone zone) {
        ArenaDetector.registerModArena(zone);
    }

    public static boolean unregisterModArena(String id) {
        return ArenaDetector.unregisterModArena(id);
    }

    // =========================================================================
    // Lifecycle 2: Reload-Scoped Registrations (Datapack JSON + ScmeReloadEvent / KubeJS)
    // =========================================================================

    /**
     * Fires {@link ScmeReloadEvent} on {@code NeoForge.EVENT_BUS} starting from the supplied
     * datapack reload maps, atomically commits the resulting reload-scoped structure profiles,
     * default modes, and static arenas, and bumps {@link ArenaDetector#bumpConfigVersion()}.
     *
     * @return the posted {@link ScmeReloadEvent} containing the final committed reload views.
     */
    public static ScmeReloadEvent fireReloadEventAndApply(
            @Nullable Map<ResourceLocation, StructureProfileSpec> datapackProfiles,
            @Nullable Map<String, ArenaZone> datapackArenas,
            @Nullable Map<String, ArenaActivationMode.Mode> datapackAreaModes,
            @Nullable Map<String, ArenaActivationMode.Mode> datapackModModes
    ) {
        ScmeReloadEvent event = new ScmeReloadEvent(
                datapackProfiles,
                datapackArenas,
                datapackAreaModes,
                datapackModModes
        );
        NeoForge.EVENT_BUS.post(event);
        applyReloadData(
                event.getStructureProfiles(),
                event.getArenas(),
                event.getDefaultAreaModes(),
                event.getDefaultModModes()
        );
        return event;
    }

    /**
     * Atomically replaces all reload-scoped structure profiles, default activation modes, and
     * static arenas without touching Mod API registrations or sparse user overrides, then bumps
     * the live config version so active locks refresh immediately.
     */
    public static void applyReloadData(
            @Nullable Map<ResourceLocation, StructureProfileSpec> reloadProfiles,
            @Nullable Map<String, ArenaZone> reloadArenas,
            @Nullable Map<String, ArenaActivationMode.Mode> reloadAreaModes,
            @Nullable Map<String, ArenaActivationMode.Mode> reloadModModes
    ) {
        Map<String, StructureArenaProfiles.Profile> convertedProfiles = new LinkedHashMap<>();
        Map<String, ArenaActivationMode.Mode> mergedAreaModes = new LinkedHashMap<>();
        if (reloadProfiles != null) {
            for (StructureProfileSpec spec : reloadProfiles.values()) {
                if (spec == null || spec.structureId() == null) continue;
                convertedProfiles.put(spec.structureId().toString(), spec.toProfile());
                if (reloadAreaModes == null) {
                    spec.defaultMode().ifPresent(mode -> mergedAreaModes.put(spec.structureId().toString(), mode));
                }
            }
        }
        if (reloadAreaModes != null) {
            mergedAreaModes.putAll(reloadAreaModes);
        }

        StructureArenaProfiles.replaceReloadProfiles(convertedProfiles);
        ArenaActivationMode.replaceReloadModes(mergedAreaModes, reloadModModes != null ? reloadModModes : Map.of());
        ArenaDetector.replaceReloadArenas(reloadArenas != null ? reloadArenas.values() : List.of());
        ArenaDetector.bumpConfigVersion();
    }

    /**
     * Atomically clears all reload-scoped structure profiles, default modes, and static arenas.
     */
    public static void clearReloadData() {
        StructureArenaProfiles.clearReloadProfiles();
        ArenaActivationMode.clearReloadModes();
        ArenaDetector.clearReloadArenas();
        ArenaDetector.bumpConfigVersion();
    }

    // =========================================================================
    // Lifecycle 3: World / Runtime-Scoped & Entity-Bound Registrations
    // =========================================================================

    /**
     * Registers a runtime/world-scoped static {@link ArenaZone} that will automatically lock
     * players who enter it. Cleared automatically on {@code ServerStoppedEvent}.
     */
    public static void registerArena(ArenaZone zone) {
        ArenaDetector.registerCustomArena(zone);
    }

    /**
     * Removes a registered ArenaZone by its unique ID and releases any locked players.
     */
    public static boolean unregisterArena(String id) {
        return ArenaDetector.unregisterCustomArena(id);
    }

    /**
     * Returns all currently registered static custom arenas across all precedence layers.
     */
    public static Collection<ArenaZone> getRegisteredArenas() {
        return ArenaDetector.getCustomArenas();
    }

    /**
     * Binds (or idempotently updates) an ephemeral or persistent arena anchored to {@code entity},
     * deduplicated by {@code entity.getUUID()}.
     */
    public static ArenaZone bindArenaToEntity(LivingEntity entity, BoundArenaSpec spec) {
        return EntityBoundArenaManager.bind(entity, spec);
    }

    /**
     * Unbinds the entity-bound arena for {@code entityUuid} and immediately releases locked players.
     */
    public static boolean unbindArenaFromEntity(UUID entityUuid) {
        return EntityBoundArenaManager.unbind(entityUuid);
    }

    // =========================================================================
    // Manual Locks & Player Queries
    // =========================================================================

    public static boolean hasActiveArena(ServerPlayer player) {
        return player != null && ArenaLockManager.getActiveLock(player.getUUID()) != null;
    }

    /**
     * Queries the active ArenaZone for a given ServerPlayer, if currently locked.
     */
    public static Optional<ArenaZone> getActiveArena(ServerPlayer player) {
        if (player == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(ArenaLockManager.getActiveLock(player.getUUID()));
    }

    /**
     * Forces a manual arena lock on a specific player until they exit the hysteresis boundary
     * or {@link #releaseManualLock(ServerPlayer)} is called.
     */
    public static void forceManualLock(ServerPlayer player, ArenaZone zone) {
        ArenaLockManager.setManualOverride(player, zone);
    }

    /**
     * Releases any manual lock override on the player and re-evaluates normal chunk loading.
     */
    public static void releaseManualLock(ServerPlayer player) {
        ArenaLockManager.clearManualOverride(player);
    }

    // =========================================================================
    // Spatial Queries
    // =========================================================================

    public static boolean isChunkInActiveArena(ServerLevel level, ChunkPos chunkPos) {
        return ArenaLockManager.isChunkInActiveArena(level, chunkPos);
    }

    public static List<ArenaView> getActiveArenasContaining(ServerLevel level, BlockPos pos) {
        return ArenaLockManager.getActiveArenasContaining(level, pos);
    }

    public static List<ServerPlayer> getPlayersInArena(String instanceId) {
        return ArenaLockManager.getPlayersInArena(instanceId);
    }

    public static List<ServerPlayer> getPlayersInProfile(String profileId) {
        return ArenaLockManager.getPlayersInProfile(profileId);
    }

    // =========================================================================
    // Multi-Player Live Mutations (Broadcast to ALL locked players)
    // =========================================================================

    /**
     * Updates an active arena's bounds/geometry from a full {@link ArenaZone} snapshot,
     * applying {@link ShrinkPolicy} to every player currently locked to {@code instanceId},
     * firing {@code ScmeArenaEvent.Update}, and syncing {@code S2CArenaLockSyncPayload}.
     *
     * @return number of locked players updated or released.
     */
    public static int updateArenaBounds(String instanceId, ArenaZone updatedZone, ShrinkPolicy shrinkPolicy) {
        return ArenaLockManager.applyLiveZoneMutation(instanceId, updatedZone, shrinkPolicy, 0L);
    }

    /**
     * Resizes an active arena symmetrically to {@code newChunkRadius} across every player
     * currently locked to {@code instanceId}.
     */
    public static int updateArenaBounds(String instanceId, int newChunkRadius, ShrinkPolicy shrinkPolicy) {
        return updateArenaBounds(instanceId, newChunkRadius, newChunkRadius, shrinkPolicy);
    }

    /**
     * Resizes an active arena to {@code (newChunkRadiusX, newChunkRadiusZ)} across every player
     * currently locked to {@code instanceId}.
     */
    public static int updateArenaBounds(
            String instanceId,
            int newChunkRadiusX,
            int newChunkRadiusZ,
            ShrinkPolicy shrinkPolicy
    ) {
        ArenaZone base = resolveCurrentZoneForMutation(instanceId);
        if (base == null) {
            return 0;
        }
        ArenaShape targetShape = (newChunkRadiusX != newChunkRadiusZ && base.shape() != ArenaShape.RECTANGLE)
                ? ArenaShape.RECTANGLE
                : base.shape();
        ArenaZone resized = base.withShape(targetShape, newChunkRadiusX, newChunkRadiusZ);
        return ArenaLockManager.applyLiveZoneMutation(instanceId, resized, shrinkPolicy, 0L);
    }

    /**
     * Updates an active arena's {@link ArenaVisuals} for every player currently locked to {@code instanceId}.
     */
    public static int updateArenaVisuals(String instanceId, @Nullable ArenaVisuals visuals) {
        return ArenaLockManager.updateArenaVisuals(instanceId, visuals);
    }

    /**
     * Replaces an active arena's synced metadata map for every player currently locked to {@code instanceId}.
     */
    public static int updateArenaMetadata(String instanceId, @Nullable Map<String, String> metadata) {
        return ArenaLockManager.updateArenaMetadata(instanceId, metadata);
    }

    /**
     * Sets or replaces a single metadata key/value on {@code instanceId} and broadcasts to all locked players.
     */
    public static int putArenaMetadata(String instanceId, String key, @Nullable String value) {
        return ArenaLockManager.putArenaMetadata(instanceId, key, value);
    }

    /**
     * Removes a metadata key from {@code instanceId} and broadcasts to all locked players.
     */
    public static int removeArenaMetadata(String instanceId, String key) {
        return ArenaLockManager.removeArenaMetadata(instanceId, key);
    }

    @Nullable
    private static ArenaZone resolveCurrentZoneForMutation(String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            return null;
        }
        EntityBoundArenaManager.BoundEntry bound = EntityBoundArenaManager.getByInstanceId(instanceId);
        if (bound != null) {
            return bound.currentZone();
        }
        for (ArenaZone z : ArenaLockManager.getActiveLocksSnapshot().values()) {
            if (instanceId.equals(z.id())) {
                return z;
            }
        }
        return ArenaDetector.findCustomArena(instanceId);
    }
}
