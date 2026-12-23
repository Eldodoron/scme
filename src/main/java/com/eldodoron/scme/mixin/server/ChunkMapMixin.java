package com.eldodoron.scme.mixin.server;

import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.core.ArenaChunkTrackingView;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.EntryWaveChunkTrackingView;
import com.eldodoron.scme.core.WaveChunkTrackingView;
import com.eldodoron.scme.core.WaveLoadingController;
import com.eldodoron.scme.network.ModNetwork;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Core Server-Side SCME Spatial Chunk Anchor Mixin.
 * <p>
 * Intercepts {@link ChunkMap#move(ServerPlayer)} right after vanilla's entity tracking loop,
 * as well as {@link ChunkMap#updateChunkTracking(ServerPlayer)}, {@link ChunkMap#setServerViewDistance(int)},
 * and {@link ChunkMap#updatePlayerStatus(ServerPlayer, boolean)}, so that when a player is inside
 * an active {@link ArenaZone}, their server chunk tickets, simulation distance origin, and
 * {@link ChunkTrackingView} remain strictly locked to the Arena's exact center and radius -
 * regardless of whether the player's Render Distance slider is set to 2 chunks or 32 chunks.
 */
@Mixin(ChunkMap.class)
public abstract class ChunkMapMixin {

    @Shadow
    @Final
    ServerLevel level;

    @Shadow
    @Final
    private PlayerMap playerMap;

    @Shadow
    private int serverViewDistance;

    @Shadow
    public abstract DistanceManager getDistanceManager();

    @Shadow
    protected abstract boolean skipPlayer(ServerPlayer player);

    @Shadow
    protected abstract int getPlayerViewDistance(ServerPlayer player);

    @Shadow
    protected abstract void applyChunkTrackingView(ServerPlayer player, ChunkTrackingView view);

    @Shadow
    protected abstract void updateChunkTracking(ServerPlayer player);

    @Unique
    private static final TicketType<UUID> SCME_ARENA_TICKET =
            TicketType.create("scme_arena", UUID::compareTo);

    /** Per-player active region ticket: [centerChunkX, centerChunkZ, ticketRadius]. */
    @Unique
    private final Map<UUID, long[]> Scme$activeTickets = new ConcurrentHashMap<>();

    @Unique
    private void Scme$updateArenaTicket(UUID uuid, ArenaZone zone) {
        if (zone == null) {
            long[] old = this.Scme$activeTickets.remove(uuid);
            if (old != null) {
                this.level.getChunkSource().removeRegionTicket(
                        SCME_ARENA_TICKET,
                        new ChunkPos((int) old[0], (int) old[1]),
                        (int) old[2],
                        uuid
                );
            }
            return;
        }
        int desiredRadius = Math.clamp(zone.chunkTrackingRadius() + 1, 1, 32);
        long[] prev = this.Scme$activeTickets.get(uuid);
        if (prev != null && prev[0] == zone.centerChunkX() && prev[1] == zone.centerChunkZ() && prev[2] == desiredRadius) {
            return;
        }
        if (prev != null) {
            this.level.getChunkSource().removeRegionTicket(
                    SCME_ARENA_TICKET,
                    new ChunkPos((int) prev[0], (int) prev[1]),
                    (int) prev[2],
                    uuid
            );
        }
        ChunkPos center = zone.centerChunk();
        this.level.getChunkSource().addRegionTicket(SCME_ARENA_TICKET, center, desiredRadius, uuid);
        this.Scme$activeTickets.put(uuid, new long[]{ center.x, center.z, desiredRadius });
    }

    @Unique
    private static boolean Scme$shouldSendVanillaCacheRadius(ServerPlayer player) {
        return player != null
                && player.connection != null
                && ModNetwork.shouldSendCacheRadiusPacket(ModNetwork.isScmeClient(player));
    }

    @Inject(method = "setServerViewDistance", at = @At("RETURN"))
    private void Scme$onSetServerViewDistance(int viewDistance, CallbackInfo ci) {
        for (ServerPlayer player : this.playerMap.getAllPlayers()) {
            ArenaZone activeLock = ArenaLockManager.getActiveLock(player.getUUID());
            if (activeLock != null && player.level() == this.level && activeLock.dimensionId().equals(this.level.dimension().location())) {
                Scme$updateArenaTicket(player.getUUID(), activeLock);
                if (Scme$shouldSendVanillaCacheRadius(player)) {
                    player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                            ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, activeLock)
                    ));
                }
                this.applyChunkTrackingView(player, activeLock.createTrackingView());
            }
        }
    }

    @Inject(
            method = "move",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/level/ServerPlayer;getLastSectionPos()Lnet/minecraft/core/SectionPos;"
            ),
            cancellable = true
    )
    private void Scme$onMovePlayerAfterEntityLoop(ServerPlayer player, CallbackInfo ci) {
        UUID uuid = player.getUUID();
        ArenaZone previousLock = ArenaLockManager.getActiveLock(uuid);
        ArenaZone manualOverride = ArenaLockManager.getManualOverride(uuid);
        ArenaZone targetLock = ArenaDetector.detectArena(player, previousLock, manualOverride).orElse(null);

        if (targetLock != null && targetLock.dimensionId().equals(this.level.dimension().location())) {
            boolean isNewEntry = previousLock == null || !previousLock.id().equals(targetLock.id());
            if (isNewEntry) {
                ArenaZone approved = ArenaLockManager.evaluatePreEnter(
                        player,
                        targetLock,
                        this.level.dimension().location(),
                        ArenaDetector.getServerTick(this.level)
                );
                if (approved != null) {
                    targetLock = approved;
                } else if (previousLock != null
                        && ArenaDetector.canRetainPreviousLockAfterPreEnterVeto(player, previousLock, manualOverride)) {
                    targetLock = previousLock;
                } else {
                    targetLock = null;
                }
            }
        }

        if (targetLock != null && targetLock.dimensionId().equals(this.level.dimension().location())) {
            SectionPos oldSectionPos = player.getLastSectionPos();
            SectionPos arenaCenterPos = targetLock.centerSectionPos();
            boolean inPlayerMap = this.playerMap.getAllPlayers().contains(player);
            boolean wasIgnored = this.playerMap.ignoredOrUnknown(player);
            boolean shouldSkip = this.skipPlayer(player);
            boolean chunkChanged = oldSectionPos.x() != arenaCenterPos.x() || oldSectionPos.z() != arenaCenterPos.z();
            boolean sectionChanged = oldSectionPos.asLong() != arenaCenterPos.asLong();

            // If transitioning into the arena (or changing spectator status), move tickets once to Arena Center
            if (!targetLock.equals(previousLock) || sectionChanged || (inPlayerMap && wasIgnored != shouldSkip)) {
                ChunkTrackingView oldView = player.getChunkTrackingView();
                ArenaLockManager.putActiveLock(uuid, targetLock);
                player.setLastSectionPos(arenaCenterPos);

                Scme$updateArenaTicket(uuid, targetLock);

                if (inPlayerMap) {
                    if (chunkChanged) {
                        // Remove old 2D chunk entry BEFORE adding new one so same-XZ section Y changes never wipe the entry
                        if (!wasIgnored) {
                            this.getDistanceManager().removePlayer(oldSectionPos, player);
                        }
                        if (!shouldSkip) {
                            this.getDistanceManager().addPlayer(arenaCenterPos, player);
                        }
                    } else if (wasIgnored != shouldSkip) {
                        if (!wasIgnored && shouldSkip) {
                            this.getDistanceManager().removePlayer(arenaCenterPos, player);
                        } else if (wasIgnored && !shouldSkip) {
                            this.getDistanceManager().addPlayer(arenaCenterPos, player);
                        }
                    }
                    if (!wasIgnored && shouldSkip) {
                        this.playerMap.ignorePlayer(player);
                    }
                    if (wasIgnored && !shouldSkip) {
                        this.playerMap.unIgnorePlayer(player);
                    }
                }

                // Notify SCME clients before center/chunk view updates so ClientChunkCache expands via S2C payload
                // without sending ClientboundSetChunkCacheRadiusPacket (which mutates Options.serverRenderDistance).
                boolean zoneChanged = !targetLock.equals(previousLock);
                boolean isNewArena = previousLock == null || !previousLock.id().equals(targetLock.id());
                if (zoneChanged) {
                    ArenaLockManager.notifyLockActivated(player, targetLock, ArenaDetector.getBossMatchedEntity(player));
                    if (isNewArena) {
                        ArenaLockManager.fireEnterEvent(player, targetLock, previousLock);
                    } else {
                        ArenaLockManager.fireUpdateEvent(player, previousLock, targetLock);
                    }
                    // Re-read active lock in case an Enter/Update listener mutated bounds or released the player
                    ArenaZone postEventLock = ArenaLockManager.getActiveLock(uuid);
                    if (postEventLock == null) {
                        ci.cancel();
                        return;
                    }
                    if (!postEventLock.equals(targetLock)) {
                        targetLock = postEventLock;
                        arenaCenterPos = targetLock.centerSectionPos();
                        player.setLastSectionPos(arenaCenterPos);
                        Scme$updateArenaTicket(uuid, targetLock);
                    }
                }
                boolean sendVanillaRadius = Scme$shouldSendVanillaCacheRadius(player);
                int targetVanillaRadius = ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, targetLock);
                int prevVanillaRadius = ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, previousLock);
                boolean recenterBeforeResize = sendVanillaRadius
                        && ModNetwork.shouldRecenterBeforeCacheResize(prevVanillaRadius, targetVanillaRadius);
                if (sendVanillaRadius && !recenterBeforeResize) {
                    player.connection.send(new ClientboundSetChunkCacheRadiusPacket(targetVanillaRadius));
                }
                if (player.connection != null) {
                    player.connection.send(new ClientboundSetChunkCacheCenterPacket(
                            targetLock.centerChunkX(),
                            targetLock.centerChunkZ()
                    ));
                }
                if (recenterBeforeResize) {
                    player.connection.send(new ClientboundSetChunkCacheRadiusPacket(targetVanillaRadius));
                }

                WaveLoadingController.EntryWaveTransition existingEntry = WaveLoadingController.getEntryTransition(uuid);
                if (isNewArena
                        && WaveLoadingController.isSmoothTransitionsEnabled()
                        && oldView != null
                        && oldView != ChunkTrackingView.EMPTY
                        && !(oldView instanceof EntryWaveChunkTrackingView)) {
                    ChunkPos originCenter = Scme$resolveEntryOriginCenter(oldView, player.chunkPosition());
                    int startRadius = WaveLoadingController.computeBoundingRadiusFromPoint(oldView, originCenter);
                    int stopRadius = WaveLoadingController.computeEntryStopRadius(targetLock, originCenter.x, originCenter.z);
                    if (startRadius > stopRadius) {
                        WaveLoadingController.startEntryTransition(
                                uuid,
                                targetLock,
                                originCenter,
                                startRadius,
                                stopRadius,
                                ArenaDetector.getServerTick(this.level),
                                oldView
                        );
                        WaveLoadingController.EntryWaveTransition started = WaveLoadingController.getEntryTransition(uuid);
                        this.applyChunkTrackingView(
                                player,
                                started != null ? started.createTrackingView() : targetLock.createTrackingView()
                        );
                    } else {
                        WaveLoadingController.removeTransition(uuid);
                        this.applyChunkTrackingView(player, targetLock.createTrackingView());
                    }
                } else if (!isNewArena && existingEntry != null) {
                    if (existingEntry.matchesZone(targetLock) && WaveLoadingController.isSmoothTransitionsEnabled()) {
                        Scme$advanceEntryWaveTransition(player, existingEntry, targetLock, uuid);
                    } else {
                        WaveLoadingController.removeTransition(uuid);
                        this.applyChunkTrackingView(player, targetLock.createTrackingView());
                    }
                } else {
                    WaveLoadingController.removeTransition(uuid);
                    this.applyChunkTrackingView(player, targetLock.createTrackingView());
                }
            } else {
                WaveLoadingController.EntryWaveTransition entryWave = WaveLoadingController.getEntryTransition(uuid);
                if (entryWave != null) {
                    Scme$advanceEntryWaveTransition(player, entryWave, targetLock, uuid);
                } else if (WaveLoadingController.getTransition(uuid) != null) {
                    WaveLoadingController.removeTransition(uuid);
                }
            }

            ci.cancel();
        } else if (previousLock != null) {
            // Transitioning OUT OF the Arena Lock back to standard player-centric loading
            WaveLoadingController.EntryWaveTransition interruptedEntry = WaveLoadingController.getEntryTransition(uuid);
            ChunkTrackingView currentExitView = player.getChunkTrackingView();

            String releaseReason = ArenaDetector.determineReleaseReason(player, previousLock, manualOverride);
            ArenaLockManager.removeActiveLock(uuid);
            Scme$updateArenaTicket(uuid, null);
            ArenaLockManager.notifyLockReleased(player, previousLock, releaseReason, ArenaDetector.getBossMatchedEntity(player));
            ArenaLockManager.fireExitEvent(player, previousLock, ReleaseReason.fromString(releaseReason));
            ArenaDetector.clearPlayerBossState(uuid);

            // Always recenter ClientChunkCache on the player's exit chunk AFTER S2C unlock (so SCME's
            // ClientChunkCacheMixin stops overriding updateViewCenter) and BEFORE shrinking vanilla clients'
            // cache radius (so ClientChunkCache.updateViewRadius never evicts retained overlap chunks).
            ChunkPos exitChunk = player.chunkPosition();
            if (player.connection != null) {
                player.connection.send(new ClientboundSetChunkCacheCenterPacket(exitChunk.x, exitChunk.z));
            }
            if (Scme$shouldSendVanillaCacheRadius(player)) {
                player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                        ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, null)
                ));
            }

            if (WaveLoadingController.isSmoothTransitionsEnabled()) {
                int targetRadius = this.getPlayerViewDistance(player);
                int startRadius = WaveLoadingController.computeEffectiveExitStartRadius(
                        previousLock,
                        exitChunk.x,
                        exitChunk.z
                );
                if (interruptedEntry != null) {
                    startRadius = Math.max(startRadius, interruptedEntry.computeGuaranteedOverlapRadius(exitChunk.x, exitChunk.z));
                }
                ArenaChunkTrackingView retainedArenaView;
                if (currentExitView instanceof ArenaChunkTrackingView existingArenaView) {
                    retainedArenaView = existingArenaView;
                } else if (currentExitView instanceof EntryWaveChunkTrackingView entryView) {
                    retainedArenaView = entryView.arenaView();
                } else {
                    retainedArenaView = previousLock.createTrackingView();
                }
                WaveLoadingController.startTransition(
                        uuid,
                        startRadius,
                        targetRadius,
                        ArenaDetector.getServerTick(this.level),
                        retainedArenaView
                );
            } else {
                WaveLoadingController.removeTransition(uuid);
            }

            SectionPos playerSec = SectionPos.of(player);
            SectionPos lastSec = player.getLastSectionPos();
            if (lastSec.asLong() == playerSec.asLong() && this.playerMap.ignored(player) == this.skipPlayer(player)) {
                // Player exited at exact arena center section (x, y=0, z) with unchanged skip status:
                // vanilla ChunkMap#move won't enter if (flag2 || flag != flag1) to call updateChunkTracking
                this.updateChunkTracking(player);
            }
            // Fall through to vanilla ChunkMap#move(ServerPlayer), which reads player.getLastSectionPos()
            // (currently arenaCenterPos) and transitions tickets and ChunkTrackingView to SectionPos.of(player)
        } else {
            ArenaDetector.clearPlayerBossState(uuid);
            // Unlocked state: check if an unlock wave-loading expansion is currently ongoing
            WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(uuid);
            if (wave != null && player.level() == this.level) {
                Scme$advanceWaveTransition(player, wave, uuid);
            }
        }
    }

    @Unique
    private static ChunkPos Scme$resolveEntryOriginCenter(ChunkTrackingView oldView, ChunkPos fallback) {
        if (oldView instanceof ChunkTrackingView.Positioned pos) {
            return pos.center();
        }
        if (oldView instanceof WaveChunkTrackingView waveView) {
            return waveView.center();
        }
        return fallback;
    }

    @Unique
    private void Scme$advanceEntryWaveTransition(
            ServerPlayer player,
            WaveLoadingController.EntryWaveTransition entryWave,
            ArenaZone activeLock,
            UUID uuid
    ) {
        if (!WaveLoadingController.isSmoothTransitionsEnabled() || !entryWave.matchesZone(activeLock)) {
            WaveLoadingController.removeEntryTransition(uuid);
            ChunkTrackingView expectedView = activeLock.createTrackingView();
            ChunkTrackingView oldView = player.getChunkTrackingView();
            if (!expectedView.equals(oldView)) {
                if (player.connection != null && WaveChunkTrackingView.needsManualCenterPacket(oldView, expectedView)) {
                    player.connection.send(new ClientboundSetChunkCacheCenterPacket(
                            activeLock.centerChunkX(),
                            activeLock.centerChunkZ()
                    ));
                }
                this.applyChunkTrackingView(player, expectedView);
            }
            return;
        }
        entryWave.step(ArenaDetector.getServerTick(this.level));
        ChunkTrackingView oldView = player.getChunkTrackingView();
        ChunkTrackingView nextView = entryWave.createTrackingView();
        if (!nextView.equals(oldView)) {
            if (player.connection != null && WaveChunkTrackingView.needsManualCenterPacket(oldView, nextView)) {
                ChunkPos nextCenter = WaveChunkTrackingView.extractCenter(nextView);
                if (nextCenter != null) {
                    player.connection.send(new ClientboundSetChunkCacheCenterPacket(nextCenter.x, nextCenter.z));
                }
            }
            this.applyChunkTrackingView(player, nextView);
        }
        if (entryWave.isComplete()) {
            WaveLoadingController.removeEntryTransition(uuid);
        }
    }

    @Unique
    private void Scme$advanceWaveTransition(ServerPlayer player, WaveLoadingController.WaveTransition wave, UUID uuid) {
        int liveTarget = this.getPlayerViewDistance(player);
        if (!WaveLoadingController.isSmoothTransitionsEnabled()) {
            WaveLoadingController.removeTransition(uuid);
            ChunkTrackingView oldView = player.getChunkTrackingView();
            ChunkTrackingView targetView = ChunkTrackingView.of(player.chunkPosition(), liveTarget);
            if (!targetView.equals(oldView)) {
                this.applyChunkTrackingView(player, targetView);
            }
            return;
        }
        wave.step(ArenaDetector.getServerTick(this.level), liveTarget);
        ChunkTrackingView oldView = player.getChunkTrackingView();
        ChunkTrackingView nextView = wave.createTrackingView(player.chunkPosition());
        if (!nextView.equals(oldView)) {
            if (player.connection != null && WaveChunkTrackingView.needsManualCenterPacket(oldView, nextView)) {
                ChunkPos nextCenter = WaveChunkTrackingView.extractCenter(nextView);
                if (nextCenter != null) {
                    player.connection.send(new ClientboundSetChunkCacheCenterPacket(nextCenter.x, nextCenter.z));
                }
            }
            this.applyChunkTrackingView(player, nextView);
        }
        if (wave.isComplete()) {
            WaveLoadingController.removeTransition(uuid);
        }
    }

    /**
     * ChunkMap#tick() calls updateChunkTracking(ServerPlayer) every server tick for all players,
     * and ServerPlayer#updateOptions calls it whenever the client changes Video Settings.
     * Keep the player's ChunkTrackingView and client cache radius locked to the Arena's footprint,
     * or smoothly advance the wave-loading / wave-unloading transition if one is active.
     */
    @Inject(method = "updateChunkTracking", at = @At("HEAD"), cancellable = true)
    private void Scme$onUpdateChunkTracking(ServerPlayer player, CallbackInfo ci) {
        UUID uuid = player.getUUID();
        ArenaZone activeLock = ArenaLockManager.getActiveLock(uuid);
        if (activeLock != null && player.level() == this.level && activeLock.dimensionId().equals(this.level.dimension().location())) {
            WaveLoadingController.EntryWaveTransition entryWave = WaveLoadingController.getEntryTransition(uuid);
            if (entryWave != null) {
                Scme$advanceEntryWaveTransition(player, entryWave, activeLock, uuid);
                ci.cancel();
                return;
            }
            ChunkTrackingView currentTracking = player.getChunkTrackingView();
            if (currentTracking instanceof ArenaChunkTrackingView currentView
                    && currentView.matchesZone(activeLock)) {
                ci.cancel();
                return;
            }
            ChunkTrackingView expectedView = activeLock.createTrackingView();
            Scme$updateArenaTicket(uuid, activeLock);
            if (Scme$shouldSendVanillaCacheRadius(player)) {
                player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                        ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, activeLock)
                ));
            }
            if (player.connection != null && WaveChunkTrackingView.needsManualCenterPacket(currentTracking, expectedView)) {
                player.connection.send(new ClientboundSetChunkCacheCenterPacket(
                        activeLock.centerChunkX(),
                        activeLock.centerChunkZ()
                ));
            }
            this.applyChunkTrackingView(player, expectedView);
            ci.cancel();
            return;
        }

        WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(uuid);
        if (wave != null && player.level() == this.level) {
            Scme$advanceWaveTransition(player, wave, uuid);
            ci.cancel();
        }
    }

    /**
     * When a player logs out, dies, or changes dimensions, clean up their active lock state.
     */
    @Inject(method = "updatePlayerStatus", at = @At("HEAD"))
    private void Scme$onUpdatePlayerStatus(ServerPlayer player, boolean track, CallbackInfo ci) {
        if (!track) {
            UUID uuid = player.getUUID();
            Scme$updateArenaTicket(uuid, null);
            ArenaZone active = ArenaLockManager.getActiveLock(uuid);
            ArenaZone manual = ArenaLockManager.getManualOverride(uuid);
            boolean belongsToThisLevel = (active == null || active.dimensionId().equals(this.level.dimension().location()))
                    && (manual == null || manual.dimensionId().equals(this.level.dimension().location()));
            if (player.level() == this.level || player.hasDisconnected()) {
                WaveLoadingController.removeTransition(uuid);
            }
            if (!belongsToThisLevel && !player.hasDisconnected()) {
                return;
            }
            String bossMatched = ArenaDetector.getBossMatchedEntity(uuid);
            ArenaLockManager.clearPlayerState(uuid);
            ArenaDetector.clearPlayerBossState(uuid);
            if (active != null) {
                ReleaseReason exitReason = player.hasDisconnected()
                        ? ReleaseReason.DISCONNECTED
                        : ReleaseReason.DIMENSION_CHANGE;
                if (!player.hasDisconnected() && player.connection != null) {
                    if (Scme$shouldSendVanillaCacheRadius(player)) {
                        player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                                ModNetwork.computeVanillaClientCacheRadius(this.serverViewDistance, null)
                        ));
                    }
                    ArenaLockManager.notifyLockReleased(player, active, "DIMENSION", bossMatched);
                }
                ArenaLockManager.fireExitEvent(player, active, exitReason);
            }
        }
    }
}
