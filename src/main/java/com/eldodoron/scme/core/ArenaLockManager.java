package com.eldodoron.Scme.core;

import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.network.ModNetwork;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-player active {@link ArenaZone} locks and manual overrides on the logical server.
 * In-memory tracking of active locks and manual overrides across server runtime.
 */
public final class ArenaLockManager {

    private static final Map<UUID, ArenaZone> ACTIVE_LOCKS = new ConcurrentHashMap<>();
    private static final Map<UUID, ArenaZone> MANUAL_OVERRIDES = new ConcurrentHashMap<>();

    private ArenaLockManager() {
    }

    public static ArenaZone getActiveLock(UUID playerUuid) {
        return playerUuid != null ? ACTIVE_LOCKS.get(playerUuid) : null;
    }

    public static ArenaZone getManualOverride(UUID playerUuid) {
        return playerUuid != null ? MANUAL_OVERRIDES.get(playerUuid) : null;
    }

    public static void putActiveLock(UUID playerUuid, ArenaZone zone) {
        if (playerUuid == null) {
            return;
        }
        PENDING_MANUAL_RELEASES.remove(playerUuid);
        if (zone == null) {
            ACTIVE_LOCKS.remove(playerUuid);
        } else {
            ACTIVE_LOCKS.put(playerUuid, zone);
        }
    }

    public static ArenaZone removeActiveLock(UUID playerUuid) {
        return playerUuid != null ? ACTIVE_LOCKS.remove(playerUuid) : null;
    }

    private static final java.util.Set<UUID> PENDING_MANUAL_RELEASES = ConcurrentHashMap.newKeySet();

    public static void putManualOverride(UUID playerUuid, ArenaZone zone) {
        if (playerUuid == null) {
            return;
        }
        PENDING_MANUAL_RELEASES.remove(playerUuid);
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
        ArenaDetector.clearPlayerBossState(playerUuid);
    }

    public static void clearAll() {
        ACTIVE_LOCKS.clear();
        MANUAL_OVERRIDES.clear();
        PENDING_MANUAL_RELEASES.clear();
    }

    /**
     * Preserves active locks during re-evaluation so that {@code ChunkMap.move(player)}
     * can cleanly compare {@code previousLock} vs the freshly evaluated {@code targetLock}.
     * If a player is no longer eligible (e.g. mode changed to DISABLED, boss defeated, or
     * exited bounds), the exit branch cleanly executes and transmits {@link ModNetwork#sendUnlockSyncToClient}.
     * If the structure radius or shape expanded in config, {@link ArenaDetector#refreshZoneIfConfigChanged}
     * updates the zone in-place and syncs the new boundaries to the client.
     */
    public static void clearActiveLocksForReevaluation() {
        // No-op: preserving ACTIVE_LOCKS prevents dropped unlock packets and client-server desynchronization.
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
            net.minecraft.resources.ResourceLocation currentDim,
            double px,
            double py,
            double pz
    ) {
        return zone != null
                && currentDim != null
                && zone.dimensionId().equals(currentDim)
                && zone.shouldStayActive(px, py, pz);
    }

    /**
     * Evaluates the Quick-Lock action while ignoring any stale {@code manualOverride} or
     * {@code activeLock} that does not cover the player's current dimension and position.
     */
    public static QuickLockAction evaluateQuickLockAction(
            ArenaZone manualOverride,
            ArenaZone activeLock,
            net.minecraft.resources.ResourceLocation currentDim,
            double px,
            double py,
            double pz
    ) {
        ArenaZone liveManual = isZoneLiveAt(manualOverride, currentDim, px, py, pz) ? manualOverride : null;
        ArenaZone liveActive = isZoneLiveAt(activeLock, currentDim, px, py, pz) ? activeLock : null;
        return evaluateQuickLockAction(liveManual, liveActive);
    }

    /**
     * Creates a personal self-made manual {@link ArenaZone} centered at {@code (centerChunkX, centerChunkZ)}.
     */
    public static ArenaZone createQuickLockZone(
            net.minecraft.resources.ResourceLocation dimensionId,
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

    /**
     * Toggles a personal self-made manual lock centered at the player's current chunk position.
     * <ul>
     *     <li>If the player is currently inside a self-made manual arena, clicking again removes it immediately.</li>
     *     <li>If the player is inside an auto-detected structure/boss arena (not self-made), leaves it intact.</li>
     *     <li>Otherwise creates a personal manual arena for this player only (automatically disappearing on exit).</li>
     * </ul>
     */
    public static boolean toggleQuickLockAtPlayer(ServerPlayer player, int chunkRadius) {
        if (player == null) {
            return false;
        }
        UUID uuid = player.getUUID();
        ArenaZone manual = MANUAL_OVERRIDES.get(uuid);
        ArenaZone active = ACTIVE_LOCKS.get(uuid);
        net.minecraft.resources.ResourceLocation dim = player.serverLevel().dimension().location();
        // Evict any stale manual override if the player is no longer inside its bounds/dimension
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
        return !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.SEND_CHAT_NOTIFICATIONS.get();
    }
}
