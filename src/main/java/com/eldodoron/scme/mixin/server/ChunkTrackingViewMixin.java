package com.eldodoron.Scme.mixin.server;

import com.eldodoron.Scme.core.WaveChunkTrackingView;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.Consumer;

/**
 * Ensures {@link ChunkTrackingView#difference} computes an exact set delta when transitioning
 * between Vanilla's {@link ChunkTrackingView.Positioned}, our shape-aware
 * {@link com.eldodoron.Scme.core.ArenaChunkTrackingView} ({@code CIRCLE}, {@code SQUARE}, {@code DIAMOND}, {@code RECTANGLE}),
 * and our exit-transition {@link WaveChunkTrackingView}.
 */
@Mixin(ChunkTrackingView.class)
public interface ChunkTrackingViewMixin {

    @Inject(method = "difference", at = @At("HEAD"), cancellable = true)
    private static void Scme$onDifferenceWithArenaShape(
            ChunkTrackingView oldView,
            ChunkTrackingView newView,
            Consumer<ChunkPos> addConsumer,
            Consumer<ChunkPos> removeConsumer,
            CallbackInfo ci
    ) {
        if (WaveChunkTrackingView.tryComputeCustomDifference(oldView, newView, addConsumer, removeConsumer)) {
            ci.cancel();
        }
    }
}
