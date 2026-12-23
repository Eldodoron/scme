package com.eldodoron.scme.mixin.server;

import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.WaveLoadingController;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Ensures that when an Arena Lock is active, {@link PlayerChunkSender} prioritizes
 * streaming chunks outward from the Arena Center (or player's position within the arena).
 * Also throttles singleplayer integrated server memory connections to <= 24 chunks/tick
 * so releasing a spatial lock doesn't flood 4,000+ chunk packets into the client main thread.
 */
@Mixin(PlayerChunkSender.class)
public class PlayerChunkSenderMixin {

    @Shadow
    @Final
    private boolean memoryConnection;

    @Shadow
    @Final
    private LongSet pendingChunks;

    @Inject(method = "collectChunksToSend", at = @At("HEAD"), cancellable = true)
    private void Scme$throttleSingleplayerMemoryConnection(
            ChunkMap chunkMap,
            ChunkPos chunkPos,
            CallbackInfoReturnable<List<LevelChunk>> cir
    ) {
        if (!WaveLoadingController.isSmoothTransitionsEnabled()) {
            return;
        }
        int maxPerTick = WaveLoadingController.MAX_SINGLEPLAYER_CHUNKS_PER_TICK;
        if (this.memoryConnection && this.pendingChunks.size() > maxPerTick) {
            List<LevelChunk> ready = new ArrayList<>(Math.min(this.pendingChunks.size(), 64));
            LongIterator it = this.pendingChunks.iterator();
            while (it.hasNext()) {
                LevelChunk chunk = chunkMap.getChunkToSend(it.nextLong());
                if (chunk != null) {
                    ready.add(chunk);
                }
            }
            if (ready.isEmpty()) {
                cir.setReturnValue(Collections.emptyList());
                return;
            }
            ready.sort(Comparator.comparingInt(c -> chunkPos.distanceSquared(c.getPos())));
            int sendCount = Math.min(ready.size(), maxPerTick);
            List<LevelChunk> toSend = ready.size() > sendCount ? new ArrayList<>(ready.subList(0, sendCount)) : ready;
            for (int i = 0; i < sendCount; i++) {
                this.pendingChunks.remove(toSend.get(i).getPos().toLong());
            }
            cir.setReturnValue(toSend);
        }
    }

    @WrapOperation(
            method = "sendNextChunks",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/server/network/PlayerChunkSender;collectChunksToSend(Lnet/minecraft/server/level/ChunkMap;Lnet/minecraft/world/level/ChunkPos;)Ljava/util/List;"
            )
    )
    private List<LevelChunk> Scme$prioritizeArenaCenterOnInitialLoad(
            PlayerChunkSender instance,
            ChunkMap chunkMap,
            ChunkPos originalPos,
            Operation<List<LevelChunk>> original,
            ServerPlayer player
    ) {
        ArenaZone lock = (player != null) ? ArenaLockManager.getActiveLock(player.getUUID()) : null;
        if (lock == null && player != null) {
            lock = ArenaLockManager.getManualOverride(player.getUUID());
        }
        if (lock != null && player != null && player.level() != null && !lock.dimensionId().equals(player.level().dimension().location())) {
            lock = null;
        }
        ChunkPos targetPos = (lock != null) ? lock.centerChunk() : originalPos;
        return original.call(instance, chunkMap, targetPos);
    }
}

