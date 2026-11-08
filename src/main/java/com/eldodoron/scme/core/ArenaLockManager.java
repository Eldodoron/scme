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
        return ACTIVE_LOCKS.get(playerUuid);
    }

    public static ArenaZone getManualOverride(UUID playerUuid) {
        return MANUAL_OVERRIDES.get(playerUuid);
    }

    public static void putActiveLock(UUID playerUuid, ArenaZone zone) {
        ACTIVE_LOCKS.put(playerUuid, zone);
    }

    public static ArenaZone removeActiveLock(UUID playerUuid) {
        return ACTIVE_LOCKS.remove(playerUuid);
    }

    private static final java.util.Set<UUID> PENDING_MANUAL_RELEASES = ConcurrentHashMap.newKeySet();

    public static void putManualOverride(UUID playerUuid, ArenaZone zone) {
        MANUAL_OVERRIDES.put(playerUuid, zone);
    }

    public static void setManualOverride(ServerPlayer player, ArenaZone zone) {
        MANUAL_OVERRIDES.put(player.getUUID(), zone);
        player.serverLevel().getChunkSource().chunkMap.move(player);
    }

    public static void markManualRelease(UUID playerUuid) {
        PENDING_MANUAL_RELEASES.add(playerUuid);
    }

    public static boolean hasPendingManualRelease(UUID playerUuid) {
        return PENDING_MANUAL_RELEASES.remove(playerUuid);
    }

    public static void clearManualOverride(ServerPlayer player) {
        markManualRelease(player.getUUID());
        MANUAL_OVERRIDES.remove(player.getUUID());
        player.serverLevel().getChunkSource().chunkMap.move(player);
    }

    public static void clearManualOverrideSilent(UUID playerUuid) {
        MANUAL_OVERRIDES.remove(playerUuid);
    }

    public static void clearPlayerState(UUID playerUuid) {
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

    /**
     * Toggles a manual lock centered at the player's current chunk position.
     */
    public static boolean toggleQuickLockAtPlayer(ServerPlayer player, int chunkRadius) {
        UUID uuid = player.getUUID();
        if (MANUAL_OVERRIDES.containsKey(uuid) || ACTIVE_LOCKS.containsKey(uuid)) {
            markManualRelease(uuid);
            MANUAL_OVERRIDES.remove(uuid);
            player.serverLevel().getChunkSource().chunkMap.move(player);
            return false;
        } else {
            int cx = player.chunkPosition().x;
            int cz = player.chunkPosition().z;
            int r = Math.clamp(chunkRadius, 4, 24);
            int enterBlocks = r * 16;
            int exitBlocks = enterBlocks + 48;
            ArenaZone manualZone = new ArenaZone(
                    "manual_" + cx + "_" + cz,
                    "Manual Arena (" + cx + ", " + cz + ")",
                    player.serverLevel().dimension().location(),
                    cx,
                    cz,
                    r,
                    enterBlocks,
                    exitBlocks,
                    true
            );
            setManualOverride(player, manualZone);
            return true;
        }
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
