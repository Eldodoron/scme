package com.eldodoron.Scme.network;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.core.ArenaDetector;
import com.eldodoron.Scme.core.ArenaLockManager;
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
 * Client-to-Server packet sent when the player presses the Quick-Lock keybind.
 * <p>
 * Locks are strictly per-player and disappear automatically when the player leaves
 * the self-made area or presses the keybind again. For non-operator players on
 * dedicated servers, the requested radius is capped to the server's configured view
 * distance so clients cannot force-load more chunks than the server already allows.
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

    /**
     * Resolves a safe Quick-Lock chunk radius for the given player privilege level and server view distance.
     * For non-operator players on dedicated servers, subtracts {@link ArenaLockManager#QUICK_LOCK_TRACKING_MARGIN_CHUNKS}
     * so the resulting {@code ArenaZone.chunkTrackingRadius()} never exceeds the server's view distance.
     */
    public static int resolveQuickLockRadius(int requestedRadius, boolean isOperatorOrSingleplayer, int serverViewDistance) {
        if (isOperatorOrSingleplayer) {
            return Math.clamp(requestedRadius, 4, 24);
        }
        int maxAllowed = Math.clamp(serverViewDistance - ArenaLockManager.QUICK_LOCK_TRACKING_MARGIN_CHUNKS, 2, 24);
        return Math.clamp(requestedRadius, 2, maxAllowed);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(C2SToggleQuickLockPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                if (!ArenaDetector.isModEnabled()) {
                    serverPlayer.displayClientMessage(
                            Component.literal("[SCME] Spatial Chunk Management is currently disabled.")
                                    .withStyle(ChatFormatting.YELLOW),
                            true
                    );
                    return;
                }
                boolean privileged = serverPlayer.hasPermissions(2)
                        || (serverPlayer.server != null
                                && serverPlayer.server.isSingleplayerOwner(serverPlayer.getGameProfile()));
                int serverViewDistance = (serverPlayer.server != null && serverPlayer.server.getPlayerList() != null)
                        ? serverPlayer.server.getPlayerList().getViewDistance()
                        : 10;
                int safeRadius = resolveQuickLockRadius(payload.requestedChunkRadius(), privileged, serverViewDistance);
                ArenaLockManager.toggleQuickLockAtPlayer(serverPlayer, safeRadius);
            }
        });
    }
}
