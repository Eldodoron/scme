package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ArenaZoneBuilder;
import com.eldodoron.scme.api.BoundArenaSpec;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.ShrinkPolicy;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.ChunkPos;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Rhino/KubeJS server binding exposed as {@code SCME}.
 * Uses distinct method names per parameter count to avoid Rhino overload ambiguity.
 */
public final class ScmeKubeBindings {

    public static final ScmeKubeBindings INSTANCE = new ScmeKubeBindings();

    private ScmeKubeBindings() {
    }

    public String getApiVersion() {
        return ScmeApi.API_VERSION;
    }

    // Builders
    public ArenaZoneBuilder arenaBuilder(String id, ResourceLocation dimensionId, int centerChunkX, int centerChunkZ) {
        return ScmeApi.arenaBuilder(id, dimensionId, centerChunkX, centerChunkZ);
    }

    public StructureProfileSpec.Builder profileBuilder(ResourceLocation structureId) {
        return ScmeApi.structureProfileBuilder(structureId);
    }

    public BoundArenaSpec.Builder boundArenaBuilder() {
        return ScmeApi.boundArenaBuilder();
    }

    public ArenaVisuals.Builder visualsBuilder() {
        return ArenaVisuals.builder();
    }

    // World / Runtime-Scoped & Entity-Bound Arenas
    public void registerArena(ArenaZone zone) {
        ScmeApi.registerArena(zone);
    }

    public boolean unregisterArena(String arenaId) {
        return ScmeApi.unregisterArena(arenaId);
    }

    public List<KubeArenaView> getRegisteredArenas() {
        return KubeArenaView.wrapList(ScmeApi.getRegisteredArenas());
    }

    public KubeArenaView bindArenaToEntity(LivingEntity entity, BoundArenaSpec spec) {
        return KubeArenaView.wrap(ScmeApi.bindArenaToEntity(entity, spec));
    }

    public boolean unbindArenaFromEntity(UUID entityUuid) {
        return ScmeApi.unbindArenaFromEntity(entityUuid);
    }

    // Manual Locks & Player Queries
    public boolean hasActiveArena(ServerPlayer player) {
        return ScmeApi.hasActiveArena(player);
    }

    @Nullable
    public KubeArenaView getActiveArena(ServerPlayer player) {
        return KubeArenaView.wrap(ScmeApi.getActiveArena(player).orElse(null));
    }

    public void forceManualLock(ServerPlayer player, ArenaZone zone) {
        ScmeApi.forceManualLock(player, zone);
    }

    public void releaseManualLock(ServerPlayer player) {
        ScmeApi.releaseManualLock(player);
    }

    // Spatial Queries
    public boolean isChunkInActiveArena(ServerLevel level, int chunkX, int chunkZ) {
        return ScmeApi.isChunkInActiveArena(level, new ChunkPos(chunkX, chunkZ));
    }

    public List<KubeArenaView> getActiveArenasContaining(ServerLevel level, BlockPos pos) {
        return KubeArenaView.wrapList(ScmeApi.getActiveArenasContaining(level, pos));
    }

    public List<ServerPlayer> getPlayersInArena(String instanceId) {
        return ScmeApi.getPlayersInArena(instanceId);
    }

    public List<ServerPlayer> getPlayersInProfile(String profileId) {
        return ScmeApi.getPlayersInProfile(profileId);
    }

    // Multi-Player Live Mutations (distinct names to avoid Rhino overload ambiguity)
    public int updateArenaZone(String instanceId, ArenaZone updatedZone, ShrinkPolicy shrinkPolicy) {
        return ScmeApi.updateArenaBounds(instanceId, updatedZone, shrinkPolicy);
    }

    public int resizeArena(String instanceId, int newChunkRadius, ShrinkPolicy shrinkPolicy) {
        return ScmeApi.updateArenaBounds(instanceId, newChunkRadius, shrinkPolicy);
    }

    public int resizeArenaXZ(String instanceId, int newChunkRadiusX, int newChunkRadiusZ, ShrinkPolicy shrinkPolicy) {
        return ScmeApi.updateArenaBounds(instanceId, newChunkRadiusX, newChunkRadiusZ, shrinkPolicy);
    }

    public int updateArenaVisuals(String instanceId, @Nullable ArenaVisuals visuals) {
        return ScmeApi.updateArenaVisuals(instanceId, visuals);
    }

    public int updateArenaMetadata(String instanceId, @Nullable Map<String, String> metadata) {
        return ScmeApi.updateArenaMetadata(instanceId, metadata);
    }

    public int putArenaMetadata(String instanceId, String key, @Nullable String value) {
        return ScmeApi.putArenaMetadata(instanceId, key, value);
    }

    public int removeArenaMetadata(String instanceId, String key) {
        return ScmeApi.removeArenaMetadata(instanceId, key);
    }
}
