package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.ArenaZone;
import net.minecraft.server.level.ServerEntity;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;

import java.util.Set;

/**
 * Ensures that while a player is anchored to an Arena, all entities inside that Arena
 * (such as End Crystals, Chaos Crystals, Boss Parts, and Projectiles on the far side of the island)
 * remain tracked edge-to-edge even if the player is >128 blocks away on the opposite rim.
 */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class TrackedEntityMixin {

    @Shadow
    @Final
    ServerEntity serverEntity;

    @Shadow
    @Final
    Entity entity;

    @Shadow
    @Final
    private Set<ServerPlayerConnection> seenBy;

    @Inject(method = "updatePlayer", at = @At("HEAD"), cancellable = true)
    private void Scme$keepArenaEntitiesTracked(ServerPlayer player, CallbackInfo ci) {
        if (player == this.entity) {
            return;
        }
        if (ScmeConfig.COMMON_SPEC.isLoaded() && !ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.get()) {
            return;
        }
        ArenaZone lock = ArenaLockManager.getActiveLock(player.getUUID());
        if (lock != null && lock.dimensionId().equals(player.serverLevel().dimension().location())
                && lock.containsPosition(this.entity.getX(), this.entity.getZ())) {
            int cx = SectionPos.posToSectionCoord(this.entity.getX());
            int cz = SectionPos.posToSectionCoord(this.entity.getZ());
            long chunkPacked = ChunkPos.asLong(cx, cz);
            boolean chunkTracked = player.getChunkTrackingView().contains(cx, cz)
                    && !player.connection.chunkSender.isPending(chunkPacked);
            if (chunkTracked && this.entity.broadcastToPlayer(player)) {
                if (this.seenBy.add(player.connection)) {
                    this.serverEntity.addPairing(player);
                }
                ci.cancel();
            }
        }
    }
}
