package com.eldodoron.Scme.network;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaShape;
import com.eldodoron.Scme.core.ArenaZone;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-to-Client packet synchronizing the active {@link ArenaZone} lock state,
 * including {@link ArenaShape} and 3D {@code (X, Y, Z)} bounds.
 */
public record S2CArenaLockSyncPayload(
        boolean locked,
        String id,
        String displayName,
        String dimensionId,
        int centerChunkX,
        int centerChunkZ,
        int chunkRadius,
        int chunkRadiusZ,
        String shapeId,
        int enterRadiusBlocks,
        int enterRadiusBlocksZ,
        int exitRadiusBlocks,
        int exitRadiusBlocksZ,
        int minBlockY,
        int maxBlockY,
        int verticalExitBufferBlocks,
        boolean manualLock,
        String releaseReason,
        String bossMatchedEntity
) implements CustomPacketPayload {

    public static final Type<S2CArenaLockSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "arena_lock_sync"));

    public static final StreamCodec<ByteBuf, S2CArenaLockSyncPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                ByteBufCodecs.BOOL.encode(buf, p.locked());
                ByteBufCodecs.STRING_UTF8.encode(buf, p.releaseReason() != null ? p.releaseReason() : "NONE");
                ByteBufCodecs.STRING_UTF8.encode(buf, p.bossMatchedEntity() != null ? p.bossMatchedEntity() : "NONE");
                if (p.locked()) {
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.id());
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.displayName());
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.dimensionId());
                    ByteBufCodecs.VAR_INT.encode(buf, p.centerChunkX());
                    ByteBufCodecs.VAR_INT.encode(buf, p.centerChunkZ());
                    ByteBufCodecs.VAR_INT.encode(buf, p.chunkRadius());
                    ByteBufCodecs.VAR_INT.encode(buf, p.chunkRadiusZ());
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.shapeId());
                    ByteBufCodecs.VAR_INT.encode(buf, p.enterRadiusBlocks());
                    ByteBufCodecs.VAR_INT.encode(buf, p.enterRadiusBlocksZ());
                    ByteBufCodecs.VAR_INT.encode(buf, p.exitRadiusBlocks());
                    ByteBufCodecs.VAR_INT.encode(buf, p.exitRadiusBlocksZ());
                    ByteBufCodecs.VAR_INT.encode(buf, p.minBlockY());
                    ByteBufCodecs.VAR_INT.encode(buf, p.maxBlockY());
                    ByteBufCodecs.VAR_INT.encode(buf, p.verticalExitBufferBlocks());
                    ByteBufCodecs.BOOL.encode(buf, p.manualLock());
                }
            },
            buf -> {
                boolean locked = ByteBufCodecs.BOOL.decode(buf);
                String releaseReason = ByteBufCodecs.STRING_UTF8.decode(buf);
                String bossMatchedEntity = ByteBufCodecs.STRING_UTF8.decode(buf);
                if (!locked) {
                    return unlocked(releaseReason, bossMatchedEntity);
                }
                return new S2CArenaLockSyncPayload(
                        true,
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.STRING_UTF8.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.VAR_INT.decode(buf),
                        ByteBufCodecs.BOOL.decode(buf),
                        releaseReason,
                        bossMatchedEntity
                );
            }
    );

    public static S2CArenaLockSyncPayload fromZone(ArenaZone zone) {
        return fromZone(zone, "NONE");
    }

    public static S2CArenaLockSyncPayload fromZone(ArenaZone zone, String bossMatchedEntity) {
        return new S2CArenaLockSyncPayload(
                true,
                zone.id(),
                zone.displayName(),
                zone.dimensionId().toString(),
                zone.centerChunkX(),
                zone.centerChunkZ(),
                zone.chunkRadius(),
                zone.chunkRadiusZ(),
                zone.shape().id(),
                zone.enterRadiusBlocks(),
                zone.enterRadiusBlocksZ(),
                zone.exitRadiusBlocks(),
                zone.exitRadiusBlocksZ(),
                zone.minBlockY(),
                zone.maxBlockY(),
                zone.verticalExitBufferBlocks(),
                zone.manualLock(),
                "NONE",
                bossMatchedEntity != null ? bossMatchedEntity : "NONE"
        );
    }

    public static S2CArenaLockSyncPayload unlocked() {
        return unlocked("UNKNOWN", "NONE");
    }

    public static S2CArenaLockSyncPayload unlocked(String releaseReason, String bossMatchedEntity) {
        return new S2CArenaLockSyncPayload(
                false, "", "", "minecraft:overworld",
                0, 0, 10, 10, "circle",
                160, 160, 184, 184, -1024, 1024, 10, false,
                releaseReason != null ? releaseReason : "UNKNOWN",
                bossMatchedEntity != null ? bossMatchedEntity : "NONE"
        );
    }

    public ArenaZone toArenaZone() {
        if (!locked) {
            return null;
        }
        ResourceLocation dimLoc = dimensionId != null ? ResourceLocation.tryParse(dimensionId) : null;
        if (dimLoc == null) {
            Scme.LOGGER.warn("[SCME] Invalid dimension ID '{}' in S2CArenaLockSyncPayload; defaulting to minecraft:overworld", dimensionId);
            dimLoc = net.minecraft.world.level.Level.OVERWORLD.location();
        }
        return new ArenaZone(
                id,
                displayName,
                dimLoc,
                centerChunkX,
                centerChunkZ,
                chunkRadius,
                chunkRadiusZ,
                ArenaShape.fromString(shapeId, ArenaShape.CIRCLE),
                enterRadiusBlocks,
                enterRadiusBlocksZ,
                exitRadiusBlocks,
                exitRadiusBlocksZ,
                minBlockY,
                maxBlockY,
                verticalExitBufferBlocks,
                manualLock
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(S2CArenaLockSyncPayload payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.eldodoron.Scme.client.ClientPacketHandlers.handleArenaLockSync(payload, context);
        }
    }
}
