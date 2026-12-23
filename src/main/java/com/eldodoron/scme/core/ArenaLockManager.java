package com.eldodoron.scme.core;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.ShrinkPolicy;
import com.eldodoron.scme.api.event.ScmeArenaEvent;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.network.ModNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.UnaryOperator;

/**
 * Tracks per-player active {@link ArenaZone} locks and manual overrides on the logical server,
 * dispatches {@link ScmeArenaEvent} lifecycle events, and broadcasts multi-player live mutations.
 */
public final class ArenaLockManager {

    private static final Map<UUID, ArenaZone> ACTIVE_LOCKS = new ConcurrentHashMap<>();
    private static final Map<UUID, ArenaZone> MANUAL_OVERRIDES = new ConcurrentHashMap<>();
    private static final Set<UUID> PENDING_MANUAL_RELEASES = ConcurrentHashMap.newKeySet();
    private static final Map<UUID, ReleaseReason> PENDING_RELEASE_REASONS = new ConcurrentHashMap<>();

    private ArenaLockManager() {
    }

    public static ArenaZone getActiveLock(UUID playerUuid) {
        return playerUuid != null ? ACTIVE_LOCKS.get(playerUuid) : null;
    }

    public static ArenaZone getManualOverride(UUID playerUuid) {
        return playerUuid != null ? MANUAL_OVERRIDES.get(playerUuid) : null;
    }

    public static Map<UUID, ArenaZone> getActiveLocksSnapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(ACTIVE_LOCKS));
    }

    public static void putActiveLock(UUID playerUuid, ArenaZone zone) {
        if (playerUuid == null) {
            return;
        }
        PENDING_MANUAL_RELEASES.remove(playerUuid);
        PENDING_RELEASE_REASONS.remove(playerUuid);
        if (zone == null) {
            ACTIVE_LOCKS.remove(playerUuid);
        } else {
            ACTIVE_LOCKS.put(playerUuid, zone);
        }
    }

    public static ArenaZone removeActiveLock(UUID playerUuid) {
        return playerUuid != null ? ACTIVE_LOCKS.remove(playerUuid) : null;
    }

    public static void putManualOverride(UUID playerUuid, ArenaZone zone) {
        if (playerUuid == null) {
            return;
        }
        PENDING_MANUAL_RELEASES.remove(playerUuid);
        PENDING_RELEASE_REASONS.remove(playerUuid);
        if (zone == null) {
            MANUAL_OVERRIDES.remove(playerUuid);
        } else {
            MANUAL_OVERRIDES.put(playerUuid, zone);
        }
    }

    public static void setManualOverride(ServerPlayer player, ArenaZone zone) {
        if (player == null) {
            return;
        }
        if (zone == null) {
            clearManualOverride(player);
            return;
        }
        UUID uuid = player.getUUID();
        PENDING_MANUAL_RELEASES.remove(uuid);
        PENDING_RELEASE_REASONS.remove(uuid);
        ArenaZone effective = !zone.manualLock() ? zone.withManualLock(true) : zone;
        MANUAL_OVERRIDES.put(uuid, effective);
        player.serverLevel().getChunkSource().chunkMap.move(player);
    }

    public static void markManualRelease(UUID playerUuid) {
        if (playerUuid != null) {
            PENDING_MANUAL_RELEASES.add(playerUuid);
        }
    }

    public static boolean hasPendingManualRelease(UUID playerUuid) {
        return playerUuid != null && PENDING_MANUAL_RELEASES.remove(playerUuid);
    }

    public static void setPendingReleaseReason(UUID playerUuid, ReleaseReason reason) {
        if (playerUuid != null && reason != null) {
            PENDING_RELEASE_REASONS.put(playerUuid, reason);
        }
    }

    @Nullable
    public static ReleaseReason consumePendingReleaseReason(UUID playerUuid) {
        return playerUuid != null ? PENDING_RELEASE_REASONS.remove(playerUuid) : null;
    }

    public static void clearManualOverride(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID uuid = player.getUUID();
        boolean hadManual = MANUAL_OVERRIDES.remove(uuid) != null;
        ArenaZone active = ACTIVE_LOCKS.get(uuid);
        if (hadManual || (active != null && active.manualLock())) {
            markManualRelease(uuid);
        }
        player.serverLevel().getChunkSource().chunkMap.move(player);
    }

    public static void clearManualOverrideSilent(UUID playerUuid) {
        if (playerUuid != null) {
            MANUAL_OVERRIDES.remove(playerUuid);
        }
    }

    public static void clearPlayerState(UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        ACTIVE_LOCKS.remove(playerUuid);
        MANUAL_OVERRIDES.remove(playerUuid);
        PENDING_MANUAL_RELEASES.remove(playerUuid);
        PENDING_RELEASE_REASONS.remove(playerUuid);
        ArenaVetoTracker.clearPlayer(playerUuid);
        ArenaDetector.clearPlayerBossState(playerUuid);
    }

    public static void clearAll() {
        ACTIVE_LOCKS.clear();
        MANUAL_OVERRIDES.clear();
        PENDING_MANUAL_RELEASES.clear();
        PENDING_RELEASE_REASONS.clear();
        ArenaVetoTracker.clearAll();
    }

    /**
     * Preserves active locks during re-evaluation so that {@code ChunkMap.move(player)}
     * can cleanly compare {@code previousLock} vs the freshly evaluated {@code targetLock}.
     */
    public static void clearActiveLocksForReevaluation() {
        // No-op: preserving ACTIVE_LOCKS prevents dropped unlock packets and client-server desynchronization.
    }

    // ---- Spatial Queries ----

    public static boolean isChunkInActiveArena(ServerLevel level, ChunkPos chunkPos) {
        if (level == null || chunkPos == null) {
            return false;
        }
        return isChunkInActiveArena(level.dimension().location(), chunkPos);
    }

    public static boolean isChunkInActiveArena(ResourceLocation dimensionId, ChunkPos chunkPos) {
        if (dimensionId == null || chunkPos == null || ACTIVE_LOCKS.isEmpty()) {
            return false;
        }
        for (ArenaZone zone : ACTIVE_LOCKS.values()) {
            if (zone.dimensionId().equals(dimensionId) && zone.containsRenderableChunk(chunkPos.x, chunkPos.z)) {
                return true;
            }
        }
        return false;
    }

    public static List<ArenaView> getActiveArenasContaining(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) {
            return List.of();
        }
        return getActiveArenasContaining(level.dimension().location(), pos);
    }

    public static List<ArenaView> getActiveArenasContaining(ResourceLocation dimensionId, BlockPos pos) {
        if (dimensionId == null || pos == null || ACTIVE_LOCKS.isEmpty()) {
            return List.of();
        }
        double px = pos.getX() + 0.5;
        double py = pos.getY() + 0.5;
        double pz = pos.getZ() + 0.5;
        Map<String, ArenaView> distinct = new LinkedHashMap<>();
        for (ArenaZone zone : ACTIVE_LOCKS.values()) {
            if (zone.dimensionId().equals(dimensionId)
                    && !distinct.containsKey(zone.id())
                    && zone.shouldStayActive(px, py, pz)) {
                distinct.put(zone.id(), zone);
            }
        }
        return distinct.isEmpty() ? List.of() : List.copyOf(distinct.values());
    }

    public static Set<UUID> getPlayerUuidsInArena(String instanceId) {
        if (instanceId == null || instanceId.isBlank() || ACTIVE_LOCKS.isEmpty()) {
            return Set.of();
        }
        Set<UUID> result = new LinkedHashSet<>();
        for (Map.Entry<UUID, ArenaZone> entry : ACTIVE_LOCKS.entrySet()) {
            if (instanceId.equals(entry.getValue().id())) {
                result.add(entry.getKey());
            }
        }
        return result.isEmpty() ? Set.of() : Collections.unmodifiableSet(result);
    }

    public static Set<UUID> getPlayerUuidsInProfile(String profileId) {
        if (profileId == null || profileId.isBlank() || ACTIVE_LOCKS.isEmpty()) {
            return Set.of();
        }
        String target = profileId.trim().toLowerCase(Locale.ROOT);
        String alias = ArenaActivationMode.getModOrStructureAlias(target);
        Set<UUID> result = new LinkedHashSet<>();
        for (Map.Entry<UUID, ArenaZone> entry : ACTIVE_LOCKS.entrySet()) {
            ArenaZone zone = entry.getValue();
            if (matchesProfile(zone, target, alias)) {
                result.add(entry.getKey());
            }
        }
        return result.isEmpty() ? Set.of() : Collections.unmodifiableSet(result);
    }

    private static boolean matchesProfile(ArenaZone zone, String targetLower, @Nullable String aliasLower) {
        ResourceLocation pid = zone.profileId();
        if (pid != null) {
            String pidStr = pid.toString().toLowerCase(Locale.ROOT);
            if (pidStr.equals(targetLower) || (aliasLower != null && pidStr.equals(aliasLower))) {
                return true;
            }
            String pidAlias = ArenaActivationMode.getModOrStructureAlias(pidStr);
            if (pidAlias != null && (pidAlias.equals(targetLower) || (aliasLower != null && pidAlias.equals(aliasLower)))) {
                return true;
            }
        }
        String extracted = ArenaDetector.extractStructureIdFromZone(zone);
        if (extracted != null) {
            String extLower = extracted.toLowerCase(Locale.ROOT);
            if (extLower.equals(targetLower) || (aliasLower != null && extLower.equals(aliasLower))) {
                return true;
            }
        }
        return zone.id().toLowerCase(Locale.ROOT).equals(targetLower);
    }

    public static List<ServerPlayer> getPlayersInArena(String instanceId) {
        return getPlayersInArena(ServerLifecycleHooks.getCurrentServer(), instanceId);
    }

    public static List<ServerPlayer> getPlayersInArena(@Nullable MinecraftServer server, String instanceId) {
        if (server == null || instanceId == null || instanceId.isBlank()) {
            return List.of();
        }
        Set<UUID> uuids = getPlayerUuidsInArena(instanceId);
        if (uuids.isEmpty()) {
            return List.of();
        }
        List<ServerPlayer> players = new ArrayList<>(uuids.size());
        for (UUID uuid : uuids) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null) {
                players.add(p);
            }
        }
        return Collections.unmodifiableList(players);
    }

    public static List<ServerPlayer> getPlayersInProfile(String profileId) {
        return getPlayersInProfile(ServerLifecycleHooks.getCurrentServer(), profileId);
    }

    public static List<ServerPlayer> getPlayersInProfile(@Nullable MinecraftServer server, String profileId) {
        if (server == null || profileId == null || profileId.isBlank()) {
            return List.of();
        }
        Set<UUID> uuids = getPlayerUuidsInProfile(profileId);
        if (uuids.isEmpty()) {
            return List.of();
        }
        List<ServerPlayer> players = new ArrayList<>(uuids.size());
        for (UUID uuid : uuids) {
            ServerPlayer p = server.getPlayerList().getPlayer(uuid);
            if (p != null) {
                players.add(p);
            }
        }
        return Collections.unmodifiableList(players);
    }

    // ---- Multi-Player Release & Live Mutations ----

    /**
     * Immediately releases every player currently locked to {@code instanceId} with {@code reason}.
     */
    public static int releasePlayersInArena(String instanceId, ReleaseReason reason) {
        if (instanceId == null || instanceId.isBlank()) {
            return 0;
        }
        ReleaseReason effectiveReason = reason != null ? reason : ReleaseReason.ARENA_REMOVED;
        Set<UUID> affected = getPlayerUuidsInArena(instanceId);
        if (affected.isEmpty()) {
            return 0;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        int released = 0;
        for (UUID uuid : affected) {
            ArenaZone prev = ACTIVE_LOCKS.get(uuid);
            if (prev == null || !instanceId.equals(prev.id())) {
                continue;
            }
            if (prev.manualLock()) {
                MANUAL_OVERRIDES.remove(uuid);
            }
            ServerPlayer player = server != null ? server.getPlayerList().getPlayer(uuid) : null;
            if (player != null) {
                setPendingReleaseReason(uuid, effectiveReason);
                // Re-evaluate through ChunkMap#move so tickets, tracking view, Exit event, and client sync fire atomically
                player.serverLevel().getChunkSource().chunkMap.move(player);
                // Fallback in case the arena was still somehow detected (e.g. dynamic provider): force release
                ArenaZone after = ACTIVE_LOCKS.get(uuid);
                if (after != null && instanceId.equals(after.id())) {
                    ACTIVE_LOCKS.remove(uuid);
                    notifyLockReleased(player, prev, effectiveReason.wireName(), ArenaDetector.getBossMatchedEntity(player));
                    fireExitEvent(player, prev, effectiveReason);
                }
            } else {
                ACTIVE_LOCKS.remove(uuid);
            }
            ArenaVetoTracker.clearShrinkGrace(uuid, instanceId);
            released++;
        }
        return released;
    }

    /**
     * Broadcasts a bounds/geometry mutation for {@code instanceId} to all backing stores and every
     * player currently locked to that arena, honoring {@link ShrinkPolicy}.
     */
    public static int applyLiveZoneMutation(
            String instanceId,
            ArenaZone updatedZone,
            ShrinkPolicy shrinkPolicy,
            long currentTick
    ) {
        if (instanceId == null || instanceId.isBlank() || updatedZone == null) {
            return 0;
        }
        ShrinkPolicy policy = shrinkPolicy != null ? shrinkPolicy : ShrinkPolicy.GRACE_BOUNDARY;
        ArenaZone targetZone = instanceId.equals(updatedZone.id()) ? updatedZone : updatedZone.withId(instanceId);

        // Keep backing stores in sync
        EntityBoundArenaManager.updateZoneInPlace(instanceId, targetZone);
        ArenaDetector.updateStaticArenaInPlace(instanceId, targetZone);

        Set<UUID> affected = getPlayerUuidsInArena(instanceId);
        if (affected.isEmpty()) {
            return 0;
        }

        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        int updatedCount = 0;
        for (UUID uuid : affected) {
            ArenaZone previous = ACTIVE_LOCKS.get(uuid);
            if (previous == null || !instanceId.equals(previous.id())) {
                continue;
            }
            ArenaZone effective = previous.manualLock() && !targetZone.manualLock()
                    ? targetZone.withManualLock(true)
                    : targetZone;
            ServerPlayer player = server != null ? server.getPlayerList().getPlayer(uuid) : null;
            if (player != null) {
                long tick = currentTick > 0L ? currentTick : ArenaDetector.getServerTick(player.serverLevel());
                boolean insideNew = effective.dimensionId().equals(player.serverLevel().dimension().location())
                        && effective.shouldStayActive(player.getX(), player.getY(), player.getZ());
                if (!insideNew) {
                    if (policy == ShrinkPolicy.RELEASE_OUTSIDE) {
                        ACTIVE_LOCKS.remove(uuid);
                        if (previous.manualLock()) {
                            MANUAL_OVERRIDES.remove(uuid);
                        }
                        ArenaVetoTracker.clearShrinkGrace(uuid, instanceId);
                        notifyLockReleased(player, previous, ReleaseReason.EXITED_BOUNDS.wireName(), ArenaDetector.getBossMatchedEntity(player));
                        fireExitEvent(player, previous, ReleaseReason.EXITED_BOUNDS);
                        player.serverLevel().getChunkSource().chunkMap.move(player);
                        updatedCount++;
                        continue;
                    } else if (policy == ShrinkPolicy.PULL_INWARD) {
                        Vec3 safePos = ArenaVetoTracker.computePullInwardPosition(
                                effective, player.getX(), player.getY(), player.getZ()
                        );
                        player.teleportTo(safePos.x, safePos.y, safePos.z);
                        ArenaVetoTracker.clearShrinkGrace(uuid, instanceId);
                    } else {
                        // GRACE_BOUNDARY
                        ArenaVetoTracker.grantShrinkGrace(
                                uuid, instanceId, previous, tick, ArenaVetoTracker.DEFAULT_SHRINK_GRACE_TICKS
                        );
                    }
                }
                ACTIVE_LOCKS.put(uuid, effective);
                if (effective.manualLock()) {
                    MANUAL_OVERRIDES.put(uuid, effective);
                }
                ModNetwork.sendLockSyncToClient(player, effective, ArenaDetector.getBossMatchedEntity(player));
                fireUpdateEvent(player, previous, effective);
                player.serverLevel().getChunkSource().chunkMap.move(player);
            } else {
                // Headless / test state update without live ServerPlayer instance
                if (policy == ShrinkPolicy.GRACE_BOUNDARY) {
                    ArenaVetoTracker.grantShrinkGrace(
                            uuid, instanceId, previous, currentTick, ArenaVetoTracker.DEFAULT_SHRINK_GRACE_TICKS
                    );
                }
                ACTIVE_LOCKS.put(uuid, effective);
                if (effective.manualLock()) {
                    MANUAL_OVERRIDES.put(uuid, effective);
                }
            }
            updatedCount++;
        }
        return updatedCount;
    }

    /**
     * Applies a non-geometric in-place transform (visuals or metadata) to {@code instanceId}
     * across backing stores and EVERY player currently locked to {@code instanceId}, firing
     * {@link ScmeArenaEvent.Update} and syncing {@code S2CArenaLockSyncPayload}.
     */
    public static int mutateArenaInPlace(String instanceId, UnaryOperator<ArenaZone> mutator) {
        if (instanceId == null || instanceId.isBlank() || mutator == null) {
            return 0;
        }
        // Update backing definitions if present
        EntityBoundArenaManager.BoundEntry bound = EntityBoundArenaManager.getByInstanceId(instanceId);
        if (bound != null) {
            ArenaZone next = mutator.apply(bound.currentZone());
            if (next != null) {
                EntityBoundArenaManager.updateZoneInPlace(instanceId, next);
            }
        }
        ArenaZone staticExisting = ArenaDetector.findCustomArena(instanceId);
        if (staticExisting != null) {
            ArenaZone next = mutator.apply(staticExisting);
            if (next != null) {
                ArenaDetector.updateStaticArenaInPlace(instanceId, next);
            }
        }

        Set<UUID> affected = getPlayerUuidsInArena(instanceId);
        if (affected.isEmpty()) {
            return 0;
        }
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        int count = 0;
        for (UUID uuid : affected) {
            ArenaZone previous = ACTIVE_LOCKS.get(uuid);
            if (previous == null || !instanceId.equals(previous.id())) {
                continue;
            }
            ArenaZone updated = mutator.apply(previous);
            if (updated == null || updated.equals(previous)) {
                continue;
            }
            ACTIVE_LOCKS.put(uuid, updated);
            if (updated.manualLock()) {
                MANUAL_OVERRIDES.put(uuid, updated);
            }
            ServerPlayer player = server != null ? server.getPlayerList().getPlayer(uuid) : null;
            if (player != null) {
                ModNetwork.sendLockSyncToClient(player, updated, ArenaDetector.getBossMatchedEntity(player));
                fireUpdateEvent(player, previous, updated);
            }
            count++;
        }
        return count;
    }

    public static int updateArenaVisuals(String instanceId, @Nullable ArenaVisuals visuals) {
        return mutateArenaInPlace(instanceId, z -> z.withVisuals(visuals));
    }

    public static int updateArenaMetadata(String instanceId, @Nullable Map<String, String> metadata) {
        return mutateArenaInPlace(instanceId, z -> z.withMetadata(metadata));
    }

    public static int putArenaMetadata(String instanceId, String key, @Nullable String value) {
        return mutateArenaInPlace(instanceId, z -> z.withMetadataEntry(key, value));
    }

    public static int removeArenaMetadata(String instanceId, String key) {
        return mutateArenaInPlace(instanceId, z -> z.withMetadataEntry(key, null));
    }

    // ---- NeoForge Event Dispatch Helpers ----

    /**
     * Evaluates {@link ScmeArenaEvent.PreEnter} for a candidate lock entry, respecting active
     * per-(player, instanceId) cooldowns and {@code cancelUntilExit} vetoes.
     *
     * @return the (possibly mutated) {@link ArenaZone} to lock into, or {@code null} if vetoed/canceled.
     */
    @Nullable
    public static ArenaZone evaluatePreEnter(
            ServerPlayer player,
            ArenaZone candidateZone,
            ResourceLocation currentDim,
            long currentTick
    ) {
        if (player == null || candidateZone == null) {
            return null;
        }
        UUID uuid = player.getUUID();
        double px = player.getX();
        double py = player.getY();
        double pz = player.getZ();

        if (ArenaVetoTracker.isEntryVetoed(uuid, candidateZone, currentDim, px, py, pz, currentTick)) {
            return null;
        }

        ScmeArenaEvent.PreEnter event = new ScmeArenaEvent.PreEnter(player, candidateZone);
        NeoForge.EVENT_BUS.post(event);

        if (event.isCanceled()) {
            if (event.isCancelUntilExit()) {
                ArenaVetoTracker.recordCancelUntilExit(uuid, candidateZone);
            } else {
                ArenaVetoTracker.recordCooldown(uuid, candidateZone.id(), currentTick, event.getCancelCooldownTicks());
            }
            return null;
        }

        ArenaZone finalZone = event.getZone();
        if (finalZone == null || !finalZone.dimensionId().equals(currentDim)) {
            return null;
        }
        if (event.isZoneModified() && !finalZone.manualLock() && !finalZone.shouldStayActive(px, py, pz)) {
            return null;
        }
        return finalZone;
    }

    public static void fireEnterEvent(ServerPlayer player, ArenaZone zone, @Nullable ArenaZone previousZone) {
        if (player != null && zone != null) {
            NeoForge.EVENT_BUS.post(new ScmeArenaEvent.Enter(player, zone, previousZone));
        }
    }

    public static void fireExitEvent(ServerPlayer player, ArenaZone exitedZone, ReleaseReason reason) {
        if (player != null && exitedZone != null) {
            NeoForge.EVENT_BUS.post(new ScmeArenaEvent.Exit(player, exitedZone, reason));
        }
    }

    public static void fireUpdateEvent(ServerPlayer player, ArenaZone previousZone, ArenaZone updatedZone) {
        if (player != null && previousZone != null && updatedZone != null && !previousZone.equals(updatedZone)) {
            NeoForge.EVENT_BUS.post(new ScmeArenaEvent.Update(player, previousZone, updatedZone));
        }
    }

    /** Horizontal hysteresis exit buffer (in blocks) for personal Quick-Lock arenas (+1 chunk, matching /scme here). */
    public static final int QUICK_LOCK_EXIT_BUFFER_BLOCKS = 16;
    /** Total extra tracking chunks added by ArenaZone.chunkTrackingRadius() on top of a Quick-Lock chunkRadius (1 exit + 2 margin). */
    public static final int QUICK_LOCK_TRACKING_MARGIN_CHUNKS = 3;

    public enum QuickLockAction {
        /** Player is inside a self-made manual lock; pressing Quick-Lock removes it. */
        RELEASE_SELF_MADE,
        /** Player is inside an auto-detected structure/boss arena; Quick-Lock leaves it intact. */
        BLOCKED_BY_AUTO_ARENA,
        /** Player has no active lock; pressing Quick-Lock creates a personal self-made manual arena. */
        CREATE_SELF_MADE
    }

    public static QuickLockAction evaluateQuickLockAction(ArenaZone manualOverride, ArenaZone activeLock) {
        if (manualOverride != null || (activeLock != null && activeLock.manualLock())) {
            return QuickLockAction.RELEASE_SELF_MADE;
        }
        if (activeLock != null) {
            return QuickLockAction.BLOCKED_BY_AUTO_ARENA;
        }
        return QuickLockAction.CREATE_SELF_MADE;
    }

    private static boolean isZoneLiveAt(
            ArenaZone zone,
            ResourceLocation currentDim,
            double px,
            double py,
            double pz
    ) {
        return zone != null
                && currentDim != null
                && zone.dimensionId().equals(currentDim)
                && zone.shouldStayActive(px, py, pz);
    }

    public static QuickLockAction evaluateQuickLockAction(
            ArenaZone manualOverride,
            ArenaZone activeLock,
            ResourceLocation currentDim,
            double px,
            double py,
            double pz
    ) {
        ArenaZone liveManual = isZoneLiveAt(manualOverride, currentDim, px, py, pz) ? manualOverride : null;
        ArenaZone liveActive = isZoneLiveAt(activeLock, currentDim, px, py, pz) ? activeLock : null;
        return evaluateQuickLockAction(liveManual, liveActive);
    }

    public static ArenaZone createQuickLockZone(
            ResourceLocation dimensionId,
            int centerChunkX,
            int centerChunkZ,
            int chunkRadius
    ) {
        int r = Math.clamp(chunkRadius, 2, 24);
        int enterBlocks = r * 16;
        int exitBlocks = enterBlocks + QUICK_LOCK_EXIT_BUFFER_BLOCKS;
        return new ArenaZone(
                "manual_" + centerChunkX + "_" + centerChunkZ,
                "Manual Arena (" + centerChunkX + ", " + centerChunkZ + ")",
                dimensionId,
                centerChunkX,
                centerChunkZ,
                r,
                enterBlocks,
                exitBlocks,
                true
        );
    }

    public static boolean toggleQuickLockAtPlayer(ServerPlayer player, int chunkRadius) {
        if (player == null) {
            return false;
        }
        UUID uuid = player.getUUID();
        ArenaZone manual = MANUAL_OVERRIDES.get(uuid);
        ArenaZone active = ACTIVE_LOCKS.get(uuid);
        ResourceLocation dim = player.serverLevel().dimension().location();
        if (manual != null && (!manual.dimensionId().equals(dim) || !manual.shouldStayActive(player.getX(), player.getY(), player.getZ()))) {
            MANUAL_OVERRIDES.remove(uuid, manual);
            manual = null;
        }
        QuickLockAction action = evaluateQuickLockAction(manual, active, dim, player.getX(), player.getY(), player.getZ());
        if (action == QuickLockAction.RELEASE_SELF_MADE) {
            markManualRelease(uuid);
            MANUAL_OVERRIDES.remove(uuid);
            player.serverLevel().getChunkSource().chunkMap.move(player);
            return false;
        }
        if (action == QuickLockAction.BLOCKED_BY_AUTO_ARENA) {
            player.displayClientMessage(
                    Component.literal("[SCME] Already inside automatic arena '" + active.displayName()
                                    + "'. Quick-Lock only toggles self-made arenas.")
                            .withStyle(ChatFormatting.YELLOW),
                    true
            );
            return false;
        }
        int cx = player.chunkPosition().x;
        int cz = player.chunkPosition().z;
        ArenaZone manualZone = createQuickLockZone(dim, cx, cz, chunkRadius);
        setManualOverride(player, manualZone);
        return true;
    }

    public static void notifyLockActivated(ServerPlayer player, ArenaZone zone) {
        notifyLockActivated(player, zone, ArenaDetector.getBossMatchedEntity(player));
    }

    public static void notifyLockActivated(ServerPlayer player, ArenaZone zone, String bossMatchedEntity) {
        ModNetwork.sendLockSyncToClient(player, zone, bossMatchedEntity);
        if (shouldNotifyChat()) {
            Component msg = Component.translatable(
                    "scme.msg.locked",
                    zone.displayName(),
                    zone.centerChunkX(),
                    zone.centerChunkZ(),
                    zone.chunkRadius(),
                    zone.totalSquareChunks()
            ).withStyle(ChatFormatting.GOLD);
            player.displayClientMessage(msg, true);
        }
    }

    public static void notifyLockReleased(ServerPlayer player, ArenaZone previousZone) {
        notifyLockReleased(player, previousZone, "EXITED_BOUNDS", ArenaDetector.getBossMatchedEntity(player));
    }

    public static void notifyLockReleased(ServerPlayer player, ArenaZone previousZone, String releaseReason) {
        notifyLockReleased(player, previousZone, releaseReason, ArenaDetector.getBossMatchedEntity(player));
    }

    public static void notifyLockReleased(ServerPlayer player, ArenaZone previousZone, String releaseReason, String bossMatchedEntity) {
        ModNetwork.sendUnlockSyncToClient(player, releaseReason, bossMatchedEntity);
        if (shouldNotifyChat() && previousZone != null) {
            Component msg = Component.translatable(
                    "scme.msg.unlocked",
                    previousZone.displayName()
            ).withStyle(ChatFormatting.YELLOW);
            player.displayClientMessage(msg, true);
        }
    }

    private static boolean shouldNotifyChat() {
        return ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.SEND_CHAT_NOTIFICATIONS.get();
    }
}
