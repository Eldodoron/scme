package com.eldodoron.Scme.network;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaLockManager;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Client-to-Server packet sent when the player presses the Quick-Lock keybind.
 */
public record C2SToggleQuickLockPayload(
        int requestedChunkRadius
) implements CustomPacketPayload {

    public static final Type<C2SToggleQuickLockPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "toggle_quick_lock"));

    public static final StreamCodec<ByteBuf, C2SToggleQuickLockPayload> STREAM_CODEC = StreamCodec.of(
            (buf, p) -> ByteBufCodecs.VAR_INT.encode(buf, p.requestedChunkRadius()),
            buf -> new C2SToggleQuickLockPayload(ByteBufCodecs.VAR_INT.decode(buf))
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(C2SToggleQuickLockPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ArenaLockManager.toggleQuickLockAtPlayer(serverPlayer, payload.requestedChunkRadius());
            }
        });
    }
}
