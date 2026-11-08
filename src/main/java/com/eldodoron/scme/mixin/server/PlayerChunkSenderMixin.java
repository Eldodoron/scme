package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.core.ArenaLockManager;
import com.eldodoron.Scme.core.ArenaZone;
import com.eldodoron.Scme.core.WaveLoadingController;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import it.unimi.dsi.fastutil.longs.LongIterator;
import it.unimi.dsi.fastutil.longs.LongSet;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;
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
        int maxPerTick = WaveLoadingController.MAX_SINGLEPLAYER_CHUNKS_PER_TICK;
        if (this.memoryConnection && this.pendingChunks.size() > maxPerTick) {
            long[] bestPacked = new long[maxPerTick];
            int[] bestDist = new int[maxPerTick];
            int count = 0;

            LongIterator it = this.pendingChunks.iterator();
            while (it.hasNext()) {
                long packed = it.nextLong();
                int dist = chunkPos.distanceSquared(packed);

                if (count < maxPerTick) {
                    int idx = count;
                    bestDist[idx] = dist;
                    bestPacked[idx] = packed;
                    count++;
                    while (idx > 0) {
                        int parent = (idx - 1) >>> 1;
                        if (bestDist[idx] > bestDist[parent]) {
                            int td = bestDist[idx]; bestDist[idx] = bestDist[parent]; bestDist[parent] = td;
                            long tp = bestPacked[idx]; bestPacked[idx] = bestPacked[parent]; bestPacked[parent] = tp;
                            idx = parent;
                        } else {
                            break;
                        }
                    }
                } else if (dist < bestDist[0]) {
                    bestDist[0] = dist;
                    bestPacked[0] = packed;
                    int idx = 0;
                    while (true) {
                        int left = (idx << 1) + 1;
                        if (left >= maxPerTick) break;
                        int right = left + 1;
                        int largest = (right < maxPerTick && bestDist[right] > bestDist[left]) ? right : left;
                        if (bestDist[largest] > bestDist[idx]) {
                            int td = bestDist[idx]; bestDist[idx] = bestDist[largest]; bestDist[largest] = td;
                            long tp = bestPacked[idx]; bestPacked[idx] = bestPacked[largest]; bestPacked[largest] = tp;
                            idx = largest;
                        } else {
                            break;
                        }
                    }
                }
            }

            List<LevelChunk> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                LevelChunk chunk = chunkMap.getChunkToSend(bestPacked[i]);
                if (chunk != null) {
                    list.add(chunk);
                }
            }
            list.sort(Comparator.comparingInt(c -> chunkPos.distanceSquared(c.getPos())));

            for (LevelChunk levelchunk : list) {
                this.pendingChunks.remove(levelchunk.getPos().toLong());
            }

            cir.setReturnValue(list);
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

