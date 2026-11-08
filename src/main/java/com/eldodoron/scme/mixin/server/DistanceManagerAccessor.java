package com.eldodoron.Scme.mixin.server;

import net.minecraft.server.level.DistanceManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Invoker for {@link DistanceManager#updatePlayerTickets(int)} so {@link ChunkMapMixin}
 * can keep server player ticket radii expanded to the active Arena's radius even when
 * the user's Render Distance setting is lowered to 2 chunks.
 */
@Mixin(DistanceManager.class)
public interface DistanceManagerAccessor {

    @Invoker("updatePlayerTickets")
    void Scme$updatePlayerTickets(int viewDistance);
}
