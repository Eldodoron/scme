package com.eldodoron.scme.network;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.DismissedArenaEntry;
import com.eldodoron.scme.core.PlayerDismissedArenas;
import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-Server packet requesting dismissal or restoration of a single specific arena instance
 * for the sending player in the current world save.
 */
public record C2SDismissedArenaActionPayload(
        boolean dismiss,
        String dimensionId,
        String zoneId
) implements CustomPacketPayload {

    public C2SDismissedArenaActionPayload {
        dimensionId = dimensionId != null ? dimensionId.trim() : "";
        zoneId = zoneId != null ? zoneId.trim() : "";
    }

    public static final Type<C2SDismissedArenaActionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "dismissed_arena_action"));

    public static final StreamCodec<ByteBuf, C2SDismissedArenaActionPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> {
                ByteBufCodecs.BOOL.encode(buf, p.dismiss());
                ByteBufCodecs.STRING_UTF8.encode(buf, p.dimensionId());
                ByteBufCodecs.STRING_UTF8.encode(buf, p.zoneId());
            },
            buf -> new C2SDismissedArenaActionPayload(
                    ByteBufCodecs.BOOL.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf),
                    ByteBufCodecs.STRING_UTF8.decode(buf)
            )
    );

    public static C2SDismissedArenaActionPayload dismiss(ArenaZone zone) {
        return new C2SDismissedArenaActionPayload(true, zone.dimensionId().toString(), zone.id());
    }

    public static C2SDismissedArenaActionPayload restore(String dimensionId, String zoneId) {
        return new C2SDismissedArenaActionPayload(false, dimensionId, zoneId);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(C2SDismissedArenaActionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (!(context.player() instanceof ServerPlayer serverPlayer)) {
                return;
            }
            if (payload.dismiss()) {
                ArenaZone active = ArenaLockManager.getActiveLock(serverPlayer.getUUID());
                if (active != null
                        && !active.manualLock()
                        && active.dimensionId().toString().equalsIgnoreCase(payload.dimensionId())
                        && active.id().equalsIgnoreCase(payload.zoneId())) {
                    if (PlayerDismissedArenas.dismissForPlayer(serverPlayer, active)) {
                        serverPlayer.displayClientMessage(
                                Component.translatable(
                                        "scme.msg.arena_dismissed",
                                        active.displayName(),
                                        active.centerChunkX() * 16 + 8,
                                        active.centerChunkZ() * 16 + 8
                                ).withStyle(ChatFormatting.YELLOW),
                                true
                        );
                    }
                }
            } else {
                String targetKey = DismissedArenaEntry.instanceKey(payload.dimensionId(), payload.zoneId());
                String displayName = payload.zoneId();
                for (DismissedArenaEntry entry : PlayerDismissedArenas.getEntriesForPlayer(serverPlayer.getUUID())) {
                    if (entry.key().equals(targetKey)) {
                        displayName = entry.displayName();
                        break;
                    }
                }
                if (PlayerDismissedArenas.restoreForPlayer(serverPlayer, payload.dimensionId(), payload.zoneId())) {
                    String resolvedName = displayName;
                    serverPlayer.displayClientMessage(
                            Component.translatable("scme.msg.arena_restored", resolvedName)
                                    .withStyle(ChatFormatting.GREEN),
                            true
                    );
                }
            }
        });
    }
}
