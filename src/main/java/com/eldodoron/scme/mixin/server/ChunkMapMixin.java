package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.ArenaZone;
import com.eldodoron.Scme.core.WaveLoadingController;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.PlayerMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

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
    private int Scme$lastAppliedTicketRadius = -1;

    @Unique
    private void Scme$syncDistanceManagerTickets() {
        int requiredTicketRadius = this.serverViewDistance;
        for (ServerPlayer p : this.level.players()) {
            ArenaZone lock = ArenaLockManager.getActiveLock(p.getUUID());
            if (lock != null && lock.dimensionId().equals(this.level.dimension().location())) {
                requiredTicketRadius = Math.max(requiredTicketRadius, lock.chunkTrackingRadius());
            }
        }
        if (this.Scme$lastAppliedTicketRadius != requiredTicketRadius) {
            this.Scme$lastAppliedTicketRadius = requiredTicketRadius;
            ((DistanceManagerAccessor) this.getDistanceManager()).Scme$updatePlayerTickets(requiredTicketRadius);
        }
    }

    @Inject(method = "setServerViewDistance", at = @At("RETURN"))
    private void Scme$onSetServerViewDistance(int viewDistance, CallbackInfo ci) {
        this.Scme$lastAppliedTicketRadius = -1;
        Scme$syncDistanceManagerTickets();
        for (ServerPlayer player : this.playerMap.getAllPlayers()) {
            ArenaZone activeLock = ArenaLockManager.getActiveLock(player.getUUID());
            if (activeLock != null && player.level() == this.level && activeLock.dimensionId().equals(this.level.dimension().location())) {
                int effectiveRadius = activeLock.chunkTrackingRadius();
                player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                        Math.max(this.serverViewDistance, effectiveRadius)
                ));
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

        if (targetLock != null) {
            WaveLoadingController.removeTransition(uuid);
            SectionPos oldSectionPos = player.getLastSectionPos();
            SectionPos arenaCenterPos = targetLock.centerSectionPos();
            boolean wasIgnored = this.playerMap.ignored(player);
            boolean shouldSkip = this.skipPlayer(player);
            boolean sectionChanged = oldSectionPos.asLong() != arenaCenterPos.asLong();

            // If transitioning into the arena (or changing spectator status), move tickets once to Arena Center
            if (!targetLock.equals(previousLock) || sectionChanged || wasIgnored != shouldSkip) {
                ArenaLockManager.putActiveLock(uuid, targetLock);
                player.setLastSectionPos(arenaCenterPos);

                int effectiveRadius = targetLock.chunkTrackingRadius();
                Scme$syncDistanceManagerTickets();

                if (sectionChanged) {
                    if (!shouldSkip) {
                        this.getDistanceManager().addPlayer(arenaCenterPos, player);
                    }
                    if (!wasIgnored) {
                        this.getDistanceManager().removePlayer(oldSectionPos, player);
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

                // Ensure client chunk cache radius & center can hold the full Arena even if client RD is 2
                player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                        Math.max(this.serverViewDistance, effectiveRadius)
                ));
                player.connection.send(new ClientboundSetChunkCacheCenterPacket(
                        targetLock.centerChunkX(),
                        targetLock.centerChunkZ()
                ));

                // Apply the Arena's exact shape-aware ChunkTrackingView (CIRCLE, SQUARE, DIAMOND, or RECTANGLE)
                this.applyChunkTrackingView(player, targetLock.createTrackingView());

                if (!targetLock.equals(previousLock)) {
                    ArenaLockManager.notifyLockActivated(player, targetLock, ArenaDetector.getBossMatchedEntity(player));
                }
            }

            ci.cancel();
        } else if (previousLock != null) {
            // Transitioning OUT OF the Arena Lock back to standard player-centric loading
            String releaseReason = ArenaDetector.determineReleaseReason(player, previousLock, manualOverride);
            ArenaLockManager.removeActiveLock(uuid);
            Scme$syncDistanceManagerTickets();
            player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                    Math.max(this.serverViewDistance, this.getPlayerViewDistance(player))
            ));
            ArenaLockManager.notifyLockReleased(player, previousLock, releaseReason, ArenaDetector.getBossMatchedEntity(player));
            ArenaDetector.clearPlayerBossState(uuid);

            int targetRadius = this.getPlayerViewDistance(player);
            int startRadius = previousLock.chunkTrackingRadius();
            WaveLoadingController.startTransition(uuid, startRadius, targetRadius);
            // Fall through to vanilla ChunkMap#move(ServerPlayer), which reads player.getLastSectionPos()
            // (currently arenaCenterPos) and transitions tickets and ChunkTrackingView to SectionPos.of(player)
        } else {
            ArenaDetector.clearPlayerBossState(uuid);
            // Unlocked state: check if an unlock wave-loading expansion is currently ongoing
            WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(uuid);
            if (wave != null && player.level() == this.level) {
                int nextRadius = wave.step(this.level.getGameTime());
                this.applyChunkTrackingView(player, ChunkTrackingView.of(player.chunkPosition(), nextRadius));
                if (wave.isComplete()) {
                    WaveLoadingController.removeTransition(uuid);
                }
            }
        }
    }

    /**
     * ChunkMap#tick() calls updateChunkTracking(ServerPlayer) every server tick for all players,
     * and ServerPlayer#updateOptions calls it whenever the client changes Video Settings.
     * Keep the player's ChunkTrackingView and client cache radius locked to the Arena's footprint,
     * or smoothly advance the wave-loading expansion if recovering from an arena lock.
     */
    @Inject(method = "updateChunkTracking", at = @At("HEAD"), cancellable = true)
    private void Scme$onUpdateChunkTracking(ServerPlayer player, CallbackInfo ci) {
        UUID uuid = player.getUUID();
        ArenaZone activeLock = ArenaLockManager.getActiveLock(uuid);
        if (activeLock != null && player.level() == this.level && activeLock.dimensionId().equals(this.level.dimension().location())) {
            ChunkTrackingView expectedView = activeLock.createTrackingView();
            if (expectedView.equals(player.getChunkTrackingView())) {
                ci.cancel();
                return;
            }
            int effectiveRadius = activeLock.chunkTrackingRadius();
            Scme$syncDistanceManagerTickets();
            player.connection.send(new ClientboundSetChunkCacheRadiusPacket(
                    Math.max(this.serverViewDistance, effectiveRadius)
            ));
            this.applyChunkTrackingView(player, expectedView);
            ci.cancel();
            return;
        }

        WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(uuid);
        if (wave != null && player.level() == this.level) {
            int nextRadius = wave.step(this.level.getGameTime());
            this.applyChunkTrackingView(player, ChunkTrackingView.of(player.chunkPosition(), nextRadius));
            if (wave.isComplete()) {
                WaveLoadingController.removeTransition(uuid);
            }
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
            WaveLoadingController.removeTransition(uuid);
            String bossMatched = ArenaDetector.getBossMatchedEntity(uuid);
            ArenaZone removed = ArenaLockManager.getActiveLock(uuid);
            ArenaLockManager.clearPlayerState(uuid);
            ArenaDetector.clearPlayerBossState(uuid);
            if (removed != null) {
                Scme$syncDistanceManagerTickets();
                ArenaLockManager.notifyLockReleased(player, removed, "DIMENSION", bossMatched);
            }
        }
    }
}
