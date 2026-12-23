package com.eldodoron.scme.core;

import com.eldodoron.scme.api.AnchorMode;
import com.eldodoron.scme.api.ArenaContext;
import com.eldodoron.scme.api.BossState;
import com.eldodoron.scme.api.BoundArenaSpec;
import com.eldodoron.scme.api.ReleaseReason;
import net.minecraft.core.SectionPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages entity-bound ephemeral and persistent SCME arenas.
 * <p>
 * Guarantees:
 * <ul>
 *     <li>Idempotent deduplication by entity UUID (re-binding updates in-place).</li>
 *     <li>Entity unload cleanup: drops in-memory {@link LivingEntity} references on
 *     {@code UNLOADED_TO_CHUNK} / {@code UNLOADED_WITH_PLAYER} while keeping
 *     {@link ScmeAttachments#BOUND_ARENA} for {@code persistent(true)} re-attachment on reload.</li>
 *     <li>Immediate player release with {@link ReleaseReason#BOSS_DEFEATED} upon death,
 *     {@code isDeadOrDying()}, {@code isDying()}, or {@link BossState#DEFEATED} (never waiting for corpse despawn).</li>
 *     <li>Optional {@link AnchorMode#RECENTER_ON_THRESHOLD} with cooldown and {@code ShrinkPolicy}
 *     grace handling so boss teleports never falsely trigger {@link ReleaseReason#EXITED_BOUNDS}.</li>
 * </ul>
 */
public final class EntityBoundArenaManager {

    public static final class BoundEntry {
        private final UUID entityUuid;
        private volatile WeakReference<LivingEntity> entityRef;
        private volatile ResourceLocation dimensionId;
        private volatile BoundArenaSpec spec;
        private volatile ArenaZone currentZone;
        private volatile long lastRecenterTick;

        private BoundEntry(
                UUID entityUuid,
                @Nullable LivingEntity entity,
                ResourceLocation dimensionId,
                BoundArenaSpec spec,
                ArenaZone currentZone,
                long initialTick
        ) {
            this.entityUuid = entityUuid;
            this.entityRef = entity != null ? new WeakReference<>(entity) : new WeakReference<>(null);
            this.dimensionId = dimensionId;
            this.spec = spec;
            this.currentZone = currentZone;
            this.lastRecenterTick = initialTick;
        }

        public UUID entityUuid() {
            return entityUuid;
        }

        @Nullable
        public LivingEntity getEntity() {
            return entityRef.get();
        }

        public ResourceLocation dimensionId() {
            return dimensionId;
        }

        public BoundArenaSpec spec() {
            return spec;
        }

        public ArenaZone currentZone() {
            return currentZone;
        }

        public long lastRecenterTick() {
            return lastRecenterTick;
        }
    }

    private static final Map<UUID, BoundEntry> BY_ENTITY_UUID = new ConcurrentHashMap<>();
    private static final Map<String, UUID> ENTITY_BY_INSTANCE_ID = new ConcurrentHashMap<>();

    private EntityBoundArenaManager() {
    }

    /**
     * Binds (or idempotently updates) an arena attached to {@code entity}.
     */
    public static ArenaZone bind(LivingEntity entity, BoundArenaSpec spec) {
        if (entity == null || spec == null || spec.isSentinel()) {
            throw new IllegalArgumentException("entity and non-sentinel BoundArenaSpec are required");
        }
        UUID uuid = entity.getUUID();
        ResourceLocation dimId = entity.level().dimension().location();
        int cx = SectionPos.blockToSectionCoord(entity.getX());
        int cz = SectionPos.blockToSectionCoord(entity.getZ());
        long tick = entity.level() instanceof ServerLevel sl ? ArenaDetector.getServerTick(sl) : 0L;

        // Manage persistent NeoForge Data Attachment
        if (spec.persistent()) {
            entity.setData(ScmeAttachments.BOUND_ARENA.get(), spec);
        } else if (entity.hasData(ScmeAttachments.BOUND_ARENA.get())) {
            entity.removeData(ScmeAttachments.BOUND_ARENA.get());
        }

        return bindInternal(uuid, entity, dimId, cx, cz, spec, tick);
    }

    /**
     * Pure/testable internal binding entrypoint that deduplicates idempotently by entity UUID.
     */
    public static ArenaZone bindInternal(
            UUID entityUuid,
            @Nullable LivingEntity entity,
            ResourceLocation dimensionId,
            int centerChunkX,
            int centerChunkZ,
            BoundArenaSpec spec,
            long currentTick
    ) {
        BoundEntry existing = BY_ENTITY_UUID.get(entityUuid);
        if (existing != null) {
            String oldInstanceId = existing.currentZone.id();
            int keepCx = (existing.spec.anchorMode() == AnchorMode.FIXED_AT_BIND && existing.dimensionId.equals(dimensionId))
                    ? existing.currentZone.centerChunkX()
                    : centerChunkX;
            int keepCz = (existing.spec.anchorMode() == AnchorMode.FIXED_AT_BIND && existing.dimensionId.equals(dimensionId))
                    ? existing.currentZone.centerChunkZ()
                    : centerChunkZ;
            ArenaZone updatedZone = spec.createZone(entityUuid, dimensionId, keepCx, keepCz);
            existing.entityRef = entity != null ? new WeakReference<>(entity) : existing.entityRef;
            existing.dimensionId = dimensionId;
            existing.spec = spec;
            existing.currentZone = updatedZone;
            if (!oldInstanceId.equals(updatedZone.id())) {
                ENTITY_BY_INSTANCE_ID.remove(oldInstanceId, entityUuid);
            }
            ENTITY_BY_INSTANCE_ID.put(updatedZone.id(), entityUuid);
            ArenaDetector.bumpConfigVersion();
            return updatedZone;
        }

        ArenaZone zone = spec.createZone(entityUuid, dimensionId, centerChunkX, centerChunkZ);
        BoundEntry entry = new BoundEntry(entityUuid, entity, dimensionId, spec, zone, currentTick);
        BY_ENTITY_UUID.put(entityUuid, entry);
        ENTITY_BY_INSTANCE_ID.put(zone.id(), entityUuid);
        ArenaDetector.bumpConfigVersion();
        return zone;
    }

    /**
     * Unbinds the arena for {@code entityUuid}, removes any persistent attachment if the entity
     * is currently loaded, and releases all players locked to this arena.
     */
    public static boolean unbind(UUID entityUuid) {
        return unbind(entityUuid, ReleaseReason.ARENA_REMOVED, true);
    }

    public static boolean unbind(UUID entityUuid, ReleaseReason reason, boolean clearPersistentAttachment) {
        if (entityUuid == null) {
            return false;
        }
        BoundEntry removed = BY_ENTITY_UUID.remove(entityUuid);
        if (removed == null) {
            return false;
        }
        String instanceId = removed.currentZone.id();
        ENTITY_BY_INSTANCE_ID.remove(instanceId, entityUuid);

        LivingEntity living = removed.getEntity();
        if (clearPersistentAttachment && living != null && living.hasData(ScmeAttachments.BOUND_ARENA.get())) {
            living.removeData(ScmeAttachments.BOUND_ARENA.get());
        }
        removed.entityRef = new WeakReference<>(null);

        ArenaVetoTracker.clearInstance(instanceId);
        ArenaLockManager.releasePlayersInArena(instanceId, reason);
        ArenaDetector.bumpConfigVersion();
        return true;
    }

    /**
     * Called on {@code EntityJoinLevelEvent} (server-side) to re-attach persistent bound arenas
     * after chunk reloads without duplicating entries.
     */
    public static void onEntityJoinLevel(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) {
            return;
        }
        if (!entity.hasData(ScmeAttachments.BOUND_ARENA.get())) {
            return;
        }
        BoundArenaSpec spec = entity.getData(ScmeAttachments.BOUND_ARENA.get());
        if (spec == null || spec.isSentinel() || !spec.persistent()) {
            return;
        }
        if (!entity.isAlive() || entity.isDeadOrDying() || entity.getHealth() <= 0.0F || ArenaDetector.isEntityDyingPhase(entity)) {
            return;
        }
        UUID uuid = entity.getUUID();
        ResourceLocation dimId = entity.level().dimension().location();
        int cx = SectionPos.blockToSectionCoord(entity.getX());
        int cz = SectionPos.blockToSectionCoord(entity.getZ());
        long tick = entity.level() instanceof ServerLevel sl ? ArenaDetector.getServerTick(sl) : 0L;
        bindInternal(uuid, entity, dimId, cx, cz, spec, tick);
    }

    /**
     * Called on {@code EntityLeaveLevelEvent} (server-side).
     * <ul>
     *     <li>{@code UNLOADED_TO_CHUNK} / {@code UNLOADED_WITH_PLAYER}: drops in-memory entity
     *     reference without deleting the persistent attachment.</li>
     *     <li>{@code KILLED} / {@code DISCARDED}: unbinds and immediately unlocks players.</li>
     * </ul>
     */
    public static void onEntityLeaveLevel(LivingEntity entity) {
        if (entity == null || entity.level().isClientSide()) {
            return;
        }
        UUID uuid = entity.getUUID();
        BoundEntry entry = BY_ENTITY_UUID.get(uuid);
        if (entry == null) {
            return;
        }
        Entity.RemovalReason removalReason = entity.getRemovalReason();
        onEntityLeaveLevel(uuid, removalReason);
    }

    /**
     * Testable entrypoint for {@code EntityLeaveLevelEvent} handling.
     */
    public static void onEntityLeaveLevel(UUID entityUuid, @Nullable Entity.RemovalReason removalReason) {
        if (entityUuid == null) {
            return;
        }
        BoundEntry entry = BY_ENTITY_UUID.get(entityUuid);
        if (entry == null) {
            return;
        }
        if (removalReason == Entity.RemovalReason.UNLOADED_TO_CHUNK
                || removalReason == Entity.RemovalReason.UNLOADED_WITH_PLAYER) {
            // Drop in-memory entry and entity reference while keeping persistent attachment on entity NBT
            BY_ENTITY_UUID.remove(entityUuid, entry);
            ENTITY_BY_INSTANCE_ID.remove(entry.currentZone.id(), entityUuid);
            entry.entityRef = new WeakReference<>(null);
            ArenaLockManager.releasePlayersInArena(entry.currentZone.id(), ReleaseReason.ARENA_REMOVED);
            return;
        }
        if (removalReason == Entity.RemovalReason.KILLED) {
            unbind(entityUuid, ReleaseReason.BOSS_DEFEATED, true);
            return;
        }
        if (removalReason == Entity.RemovalReason.DISCARDED) {
            unbind(entityUuid, ReleaseReason.ARENA_REMOVED, true);
            return;
        }
        // Other removals (e.g. CHANGED_DIMENSION): detach old dimension binding if not persistent
        if (!entry.spec.persistent()) {
            unbind(entityUuid, ReleaseReason.ARENA_REMOVED, false);
        } else {
            entry.entityRef = new WeakReference<>(null);
        }
    }

    /**
     * Called immediately from {@code LivingDeathEvent} so locked players are released with
     * {@link ReleaseReason#BOSS_DEFEATED} without waiting for corpse despawn.
     */
    public static boolean onEntityDeath(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        return unbind(entity.getUUID(), ReleaseReason.BOSS_DEFEATED, true);
    }

    /**
     * Ticks active entity-bound arenas on {@code ServerTickEvent.Post}:
     * detects {@link BossState#DEFEATED} / dying animations immediately and applies
     * {@link AnchorMode#RECENTER_ON_THRESHOLD} with cooldown & shrink-policy grace handling.
     */
    public static void onServerTick(MinecraftServer server) {
        if (BY_ENTITY_UUID.isEmpty() || server == null) {
            return;
        }
        long serverTick = server.getTickCount();
        for (BoundEntry entry : new ArrayList<>(BY_ENTITY_UUID.values())) {
            LivingEntity entity = entry.getEntity();
            if (entity == null) {
                // Entity reference GC'd or unloaded without leave callback
                unbind(entry.entityUuid, ReleaseReason.ARENA_REMOVED, false);
                continue;
            }
            if (!(entity.level() instanceof ServerLevel serverLevel)) {
                continue;
            }
            ArenaZone current = entry.currentZone;
            ArenaContext ctx = new ArenaContext(
                    serverLevel,
                    serverLevel.dimension().location(),
                    current.id(),
                    current.profileId(),
                    current,
                    null
            );

            BossState state = ArenaDetector.evaluateBossState(entity, ctx);
            boolean defeated = state == BossState.DEFEATED
                    || !entity.isAlive()
                    || entity.isDeadOrDying()
                    || entity.getHealth() <= 0.0F
                    || ArenaDetector.isEntityDyingPhase(entity);
            if (defeated) {
                unbind(entry.entityUuid, ReleaseReason.BOSS_DEFEATED, true);
                continue;
            }

            if (entry.spec.anchorMode() == AnchorMode.RECENTER_ON_THRESHOLD) {
                evaluateAndApplyRecenter(entry, entity.getX(), entity.getZ(), serverLevel.dimension().location(), serverTick);
            }
        }
    }

    /**
     * Evaluates whether a bound arena should recenter to {@code (entityX, entityZ)} and applies
     * the recenter + {@link com.eldodoron.scme.api.ShrinkPolicy} broadcast if threshold & cooldown pass.
     *
     * @return the updated {@link ArenaZone} if recentered, or {@code Optional.empty()} if unchanged.
     */
    public static Optional<ArenaZone> evaluateAndApplyRecenter(
            BoundEntry entry,
            double entityX,
            double entityZ,
            ResourceLocation entityDim,
            long currentTick
    ) {
        if (entry == null || entry.spec.anchorMode() != AnchorMode.RECENTER_ON_THRESHOLD) {
            return Optional.empty();
        }
        ArenaZone current = entry.currentZone;
        if (!current.dimensionId().equals(entityDim)) {
            return Optional.empty();
        }
        if ((currentTick - entry.lastRecenterTick) < entry.spec.recenterCooldownTicks()) {
            return Optional.empty();
        }
        double dist = current.distanceToCenterBlocks(entityX, entityZ);
        if (dist < entry.spec.recenterThresholdBlocks()) {
            return Optional.empty();
        }
        int newCx = SectionPos.blockToSectionCoord(entityX);
        int newCz = SectionPos.blockToSectionCoord(entityZ);
        if (newCx == current.centerChunkX() && newCz == current.centerChunkZ()) {
            return Optional.empty();
        }
        ArenaZone recentered = current.withCenterChunk(newCx, newCz);
        entry.currentZone = recentered;
        entry.lastRecenterTick = currentTick;

        ArenaLockManager.applyLiveZoneMutation(
                current.id(),
                recentered,
                entry.spec.recenterShrinkPolicy(),
                currentTick
        );
        return Optional.of(recentered);
    }

    /**
     * Checks if an active entity-bound arena should activate for the player at {@code (dimId, px, py, pz)}.
     */
    public static Optional<ArenaZone> findActivatingArena(
            @Nullable ServerPlayer player,
            @Nullable ServerLevel level,
            ResourceLocation dimId,
            double px,
            double py,
            double pz
    ) {
        if (BY_ENTITY_UUID.isEmpty() || dimId == null) {
            return Optional.empty();
        }
        for (BoundEntry entry : BY_ENTITY_UUID.values()) {
            ArenaZone zone = entry.currentZone;
            if (!zone.dimensionId().equals(dimId)) {
                continue;
            }
            if (!zone.shouldActivate(px, py, pz)) {
                continue;
            }
            if (!isBoundEntryActiveForLock(entry, level, player)) {
                continue;
            }
            return Optional.of(zone);
        }
        return Optional.empty();
    }

    /**
     * Verifies whether a retained entity-bound lock's entity is still bound, alive, and not defeated.
     */
    public static boolean isEntityBoundZoneAlive(String instanceId, @Nullable ServerLevel level, @Nullable ServerPlayer player) {
        UUID uuid = ENTITY_BY_INSTANCE_ID.get(instanceId);
        if (uuid == null) {
            return false;
        }
        BoundEntry entry = BY_ENTITY_UUID.get(uuid);
        if (entry == null) {
            return false;
        }
        return isBoundEntryActiveForLock(entry, level, player);
    }

    public static boolean isEntityBoundInstanceId(@Nullable String instanceId) {
        return instanceId != null && (ENTITY_BY_INSTANCE_ID.containsKey(instanceId) || instanceId.startsWith("entity_bound:"));
    }

    private static boolean isBoundEntryActiveForLock(
            BoundEntry entry,
            @Nullable ServerLevel level,
            @Nullable ServerPlayer player
    ) {
        LivingEntity entity = entry.getEntity();
        if (entity == null) {
            // Pure unit-test entry without live LivingEntity instance: treat as active while registered
            return level == null;
        }
        if (!entity.isAlive() || entity.isDeadOrDying() || entity.getHealth() <= 0.0F || ArenaDetector.isEntityDyingPhase(entity)) {
            return false;
        }
        ArenaContext ctx = new ArenaContext(
                level,
                entry.dimensionId,
                entry.currentZone.id(),
                entry.currentZone.profileId(),
                entry.currentZone,
                player
        );
        BossState state = ArenaDetector.evaluateBossState(entity, ctx);
        if (state == BossState.DEFEATED) {
            return false;
        }
        if (entry.spec.requireBossActive() && state == BossState.DORMANT) {
            return false;
        }
        return true;
    }

    @Nullable
    public static BoundEntry getByEntity(UUID entityUuid) {
        return entityUuid != null ? BY_ENTITY_UUID.get(entityUuid) : null;
    }

    @Nullable
    public static BoundEntry getByInstanceId(String instanceId) {
        UUID uuid = instanceId != null ? ENTITY_BY_INSTANCE_ID.get(instanceId) : null;
        return uuid != null ? BY_ENTITY_UUID.get(uuid) : null;
    }

    /**
     * Updates the stored zone for a bound arena instance (called by live mutation APIs)
     * and persists mutated bounds, visuals, and metadata back to {@link ScmeAttachments#BOUND_ARENA}
     * when the bound arena is persistent and its entity is currently loaded.
     */
    public static boolean updateZoneInPlace(String instanceId, ArenaZone updatedZone) {
        BoundEntry entry = getByInstanceId(instanceId);
        if (entry == null || updatedZone == null) {
            return false;
        }
        entry.currentZone = updatedZone;
        BoundArenaSpec prev = entry.spec;
        BoundArenaSpec nextSpec = new BoundArenaSpec(
                prev.idPrefix(),
                updatedZone.profileId() != null ? updatedZone.profileId() : prev.profileId(),
                updatedZone.displayName(),
                updatedZone.shape(),
                updatedZone.chunkRadius(),
                updatedZone.chunkRadiusZ(),
                updatedZone.enterRadiusBlocks(),
                updatedZone.enterRadiusBlocksZ(),
                updatedZone.exitRadiusBlocks(),
                updatedZone.exitRadiusBlocksZ(),
                updatedZone.minBlockY(),
                updatedZone.maxBlockY(),
                updatedZone.verticalExitBufferBlocks(),
                prev.anchorMode(),
                prev.recenterThresholdBlocks(),
                prev.recenterCooldownTicks(),
                prev.recenterShrinkPolicy(),
                prev.persistent(),
                prev.requireBossActive(),
                updatedZone.visuals(),
                updatedZone.metadata()
        );
        entry.spec = nextSpec;
        if (nextSpec.persistent()) {
            LivingEntity living = entry.getEntity();
            if (living != null) {
                living.setData(ScmeAttachments.BOUND_ARENA.get(), nextSpec);
            }
        }
        return true;
    }

    public static Collection<ArenaZone> getAllBoundZones() {
        if (BY_ENTITY_UUID.isEmpty()) {
            return Collections.emptyList();
        }
        List<ArenaZone> zones = new ArrayList<>(BY_ENTITY_UUID.size());
        for (BoundEntry entry : BY_ENTITY_UUID.values()) {
            zones.add(entry.currentZone);
        }
        return Collections.unmodifiableList(zones);
    }

    public static int getActiveBindingCount() {
        return BY_ENTITY_UUID.size();
    }

    public static void clearAll() {
        for (BoundEntry entry : BY_ENTITY_UUID.values()) {
            entry.entityRef = new WeakReference<>(null);
        }
        BY_ENTITY_UUID.clear();
        ENTITY_BY_INSTANCE_ID.clear();
    }
}
