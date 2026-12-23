package com.eldodoron.scme.network;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Server-to-Client packet synchronizing the active {@link ArenaZone} lock state,
 * including {@link ArenaShape}, 3D {@code (X, Y, Z)} bounds, {@code profileId},
 * per-field optional {@link ArenaVisuals}, and capped cross-mod metadata.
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
        String bossMatchedEntity,
        String profileId,
        Optional<ArenaVisuals> visuals,
        Map<String, String> metadata
) implements CustomPacketPayload {

    public static final int MAX_METADATA_ENTRIES = ArenaZone.MAX_METADATA_ENTRIES;
    public static final int MAX_METADATA_KEY_LENGTH = ArenaZone.MAX_METADATA_KEY_LENGTH;
    public static final int MAX_METADATA_VALUE_LENGTH = ArenaZone.MAX_METADATA_VALUE_LENGTH;

    public static final Type<S2CArenaLockSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "arena_lock_sync"));

    public S2CArenaLockSyncPayload {
        profileId = profileId != null ? profileId : "";
        visuals = (visuals != null && visuals.isPresent() && !visuals.get().isEmpty())
                ? visuals
                : Optional.empty();
        metadata = ArenaZone.sanitizeMetadata(metadata);
    }

    /**
     * Backwards-compatible 19-argument constructor without extended Phase 1 fields.
     */
    public S2CArenaLockSyncPayload(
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
    ) {
        this(
                locked, id, displayName, dimensionId,
                centerChunkX, centerChunkZ, chunkRadius, chunkRadiusZ, shapeId,
                enterRadiusBlocks, enterRadiusBlocksZ, exitRadiusBlocks, exitRadiusBlocksZ,
                minBlockY, maxBlockY, verticalExitBufferBlocks, manualLock,
                releaseReason, bossMatchedEntity,
                "", Optional.empty(), Map.of()
        );
    }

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

                    // Extended Phase 1 payload fields: profileId, Optional<ArenaVisuals>, capped metadata
                    ByteBufCodecs.STRING_UTF8.encode(buf, p.profileId() != null ? p.profileId() : "");

                    boolean hasVisuals = p.visuals().isPresent() && !p.visuals().get().isEmpty();
                    ByteBufCodecs.BOOL.encode(buf, hasVisuals);
                    if (hasVisuals) {
                        ArenaVisuals v = p.visuals().get();
                        ByteBufCodecs.BOOL.encode(buf, v.borderStyle().isPresent());
                        if (v.borderStyle().isPresent()) {
                            ByteBufCodecs.STRING_UTF8.encode(buf, v.borderStyle().get().id());
                        }
                        ByteBufCodecs.BOOL.encode(buf, v.borderColor().isPresent());
                        if (v.borderColor().isPresent()) {
                            ByteBufCodecs.STRING_UTF8.encode(buf, v.borderColor().get());
                        }
                        ByteBufCodecs.BOOL.encode(buf, v.borderAlpha().isPresent());
                        if (v.borderAlpha().isPresent()) {
                            ByteBufCodecs.FLOAT.encode(buf, v.borderAlpha().get());
                        }
                    }

                    Map<String, String> meta = ArenaZone.sanitizeMetadata(p.metadata());
                    int count = Math.min(meta.size(), MAX_METADATA_ENTRIES);
                    ByteBufCodecs.VAR_INT.encode(buf, count);
                    int written = 0;
                    for (Map.Entry<String, String> entry : meta.entrySet()) {
                        if (written >= count) break;
                        ByteBufCodecs.STRING_UTF8.encode(buf, entry.getKey());
                        ByteBufCodecs.STRING_UTF8.encode(buf, entry.getValue());
                        written++;
                    }
                }
            },
            buf -> {
                boolean locked = ByteBufCodecs.BOOL.decode(buf);
                String releaseReason = ByteBufCodecs.STRING_UTF8.decode(buf);
                String bossMatchedEntity = ByteBufCodecs.STRING_UTF8.decode(buf);
                if (!locked) {
                    return unlocked(releaseReason, bossMatchedEntity);
                }
                String id = ByteBufCodecs.STRING_UTF8.decode(buf);
                String displayName = ByteBufCodecs.STRING_UTF8.decode(buf);
                String dimensionId = ByteBufCodecs.STRING_UTF8.decode(buf);
                int centerChunkX = ByteBufCodecs.VAR_INT.decode(buf);
                int centerChunkZ = ByteBufCodecs.VAR_INT.decode(buf);
                int chunkRadius = ByteBufCodecs.VAR_INT.decode(buf);
                int chunkRadiusZ = ByteBufCodecs.VAR_INT.decode(buf);
                String shapeId = ByteBufCodecs.STRING_UTF8.decode(buf);
                int enterRadiusBlocks = ByteBufCodecs.VAR_INT.decode(buf);
                int enterRadiusBlocksZ = ByteBufCodecs.VAR_INT.decode(buf);
                int exitRadiusBlocks = ByteBufCodecs.VAR_INT.decode(buf);
                int exitRadiusBlocksZ = ByteBufCodecs.VAR_INT.decode(buf);
                int minBlockY = ByteBufCodecs.VAR_INT.decode(buf);
                int maxBlockY = ByteBufCodecs.VAR_INT.decode(buf);
                int verticalExitBufferBlocks = ByteBufCodecs.VAR_INT.decode(buf);
                boolean manualLock = ByteBufCodecs.BOOL.decode(buf);

                String profileId = ByteBufCodecs.STRING_UTF8.decode(buf);

                Optional<ArenaVisuals> visuals = Optional.empty();
                boolean hasVisuals = ByteBufCodecs.BOOL.decode(buf);
                if (hasVisuals) {
                    Optional<ArenaBorderStyle> style = Optional.empty();
                    if (ByteBufCodecs.BOOL.decode(buf)) {
                        ArenaBorderStyle parsed = ArenaBorderStyle.fromString(ByteBufCodecs.STRING_UTF8.decode(buf), null);
                        if (parsed != null) {
                            style = Optional.of(parsed);
                        }
                    }
                    Optional<String> color = Optional.empty();
                    if (ByteBufCodecs.BOOL.decode(buf)) {
                        color = Optional.of(ByteBufCodecs.STRING_UTF8.decode(buf));
                    }
                    Optional<Float> alpha = Optional.empty();
                    if (ByteBufCodecs.BOOL.decode(buf)) {
                        alpha = Optional.of(ByteBufCodecs.FLOAT.decode(buf));
                    }
                    ArenaVisuals decodedVisuals = new ArenaVisuals(style, color, alpha);
                    if (!decodedVisuals.isEmpty()) {
                        visuals = Optional.of(decodedVisuals);
                    }
                }

                int rawCount = Math.max(0, ByteBufCodecs.VAR_INT.decode(buf));
                int safeReadCount = Math.min(rawCount, MAX_METADATA_ENTRIES);
                Map<String, String> decodedMeta = new LinkedHashMap<>();
                for (int i = 0; i < rawCount; i++) {
                    String k = ByteBufCodecs.STRING_UTF8.decode(buf);
                    String v = ByteBufCodecs.STRING_UTF8.decode(buf);
                    if (i < safeReadCount && k != null && !k.isEmpty() && v != null) {
                        String ck = k.length() > MAX_METADATA_KEY_LENGTH ? k.substring(0, MAX_METADATA_KEY_LENGTH) : k;
                        String cv = v.length() > MAX_METADATA_VALUE_LENGTH ? v.substring(0, MAX_METADATA_VALUE_LENGTH) : v;
                        decodedMeta.put(ck, cv);
                    }
                }

                return new S2CArenaLockSyncPayload(
                        true,
                        id,
                        displayName,
                        dimensionId,
                        centerChunkX,
                        centerChunkZ,
                        chunkRadius,
                        chunkRadiusZ,
                        shapeId,
                        enterRadiusBlocks,
                        enterRadiusBlocksZ,
                        exitRadiusBlocks,
                        exitRadiusBlocksZ,
                        minBlockY,
                        maxBlockY,
                        verticalExitBufferBlocks,
                        manualLock,
                        releaseReason,
                        bossMatchedEntity,
                        profileId,
                        visuals,
                        decodedMeta.isEmpty() ? Map.of() : Collections.unmodifiableMap(decodedMeta)
                );
            }
    );

    public static S2CArenaLockSyncPayload fromZone(ArenaZone zone) {
        return fromZone(zone, "NONE");
    }

    public static S2CArenaLockSyncPayload fromZone(ArenaZone zone, String bossMatchedEntity) {
        Optional<ArenaVisuals> optVisuals = (zone.visuals() != null && !zone.visuals().isEmpty())
                ? Optional.of(zone.visuals())
                : Optional.empty();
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
                bossMatchedEntity != null ? bossMatchedEntity : "NONE",
                zone.profileId() != null ? zone.profileId().toString() : "",
                optVisuals,
                zone.metadata()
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
                bossMatchedEntity != null ? bossMatchedEntity : "NONE",
                "",
                Optional.empty(),
                Map.of()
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
        ResourceLocation parsedProfile = (profileId != null && !profileId.isBlank())
                ? ResourceLocation.tryParse(profileId)
                : ArenaZone.inferProfileId(id);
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
                manualLock,
                parsedProfile,
                visuals.orElse(ArenaVisuals.EMPTY),
                metadata
        );
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(S2CArenaLockSyncPayload payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.eldodoron.scme.client.ClientPacketHandlers.handleArenaLockSync(payload, context);
        }
    }
}
