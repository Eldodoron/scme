package com.eldodoron.scme.api;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;

/**
 * Contextual snapshot passed to {@link BossStateProvider} when SCME evaluates whether
 * a {@link net.minecraft.world.entity.LivingEntity} is dormant, active, or defeated for an arena.
 */
public record ArenaContext(
        @Nullable ServerLevel level,
        @Nullable ResourceLocation dimensionId,
        @Nullable String zoneId,
        @Nullable ResourceLocation profileId,
        @Nullable ArenaView arena,
        @Nullable ServerPlayer triggeringPlayer
) {
    public @Nullable ServerLevel getLevel() {
        return level;
    }

    public @Nullable ResourceLocation getDimensionId() {
        return dimensionId;
    }

    public @Nullable String getZoneId() {
        return zoneId;
    }

    public @Nullable ResourceLocation getProfileId() {
        return profileId;
    }

    public @Nullable ArenaView getArena() {
        return arena;
    }

    public @Nullable ServerPlayer getTriggeringPlayer() {
        return triggeringPlayer;
    }
}
