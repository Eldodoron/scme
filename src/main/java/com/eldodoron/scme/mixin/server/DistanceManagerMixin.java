package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.Scme;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.objects.ObjectSet;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.DistanceManager;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Guards {@link DistanceManager#removePlayer(SectionPos, ServerPlayer)} against
 * {@link NullPointerException}s when {@code playersPerChunk} lacks an entry for the target chunk
 * (e.g. due to external chunk-system mods such as C2ME desyncing player chunk tracking),
 * preventing permanent horizontal movement locks and server crashes on {@code /kill} or disconnect.
 */
@Mixin(DistanceManager.class)
public abstract class DistanceManagerMixin {

    @Shadow
    @Final
    Long2ObjectMap<ObjectSet<ServerPlayer>> playersPerChunk;

    @Inject(method = "removePlayer", at = @At("HEAD"), cancellable = true)
    private void Scme$guardRemovePlayerNullSet(SectionPos sectionPos, ServerPlayer player, CallbackInfo ci) {
        if (sectionPos == null) {
            ci.cancel();
            return;
        }
        long chunkKey = sectionPos.chunk().toLong();
        if (this.playersPerChunk.get(chunkKey) == null) {
            Scme.LOGGER.warn("[SCME] Prevented DistanceManager.removePlayer NPE (null ObjectSet) for {} at chunk {}",
                    player != null ? player.getGameProfile().getName() : "unknown", sectionPos.chunk());
            ci.cancel();
        }
    }
}
