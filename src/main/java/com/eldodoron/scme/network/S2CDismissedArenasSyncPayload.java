package com.eldodoron.scme.network;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.core.DismissedArenaEntry;
import com.eldodoron.scme.core.DismissedArenasSavedData;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Server-to-Client packet synchronizing the player's dismissed arena instances
 * for the currently connected world save.
 */
public record S2CDismissedArenasSyncPayload(
        List<DismissedArenaEntry> entries
) implements CustomPacketPayload {

    public S2CDismissedArenasSyncPayload {
        entries = entries != null ? List.copyOf(entries) : List.of();
    }

    public static final Type<S2CDismissedArenasSyncPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "dismissed_arenas_sync"));

    public static final StreamCodec<ByteBuf, S2CDismissedArenasSyncPayload> STREAM_CODEC = StreamCodec.of(
            (buf, payload) -> {
                List<DismissedArenaEntry> list = payload.entries();
                int count = Math.min(list.size(), DismissedArenasSavedData.MAX_DISMISSED_PER_PLAYER);
                ByteBufCodecs.VAR_INT.encode(buf, count);
                for (int i = 0; i < count; i++) {
                    DismissedArenaEntry entry = list.get(i);
                    ByteBufCodecs.STRING_UTF8.encode(buf, entry.dimensionId());
                    ByteBufCodecs.STRING_UTF8.encode(buf, entry.zoneId());
                    ByteBufCodecs.STRING_UTF8.encode(buf, entry.displayName());
                    ByteBufCodecs.VAR_INT.encode(buf, entry.centerChunkX());
                    ByteBufCodecs.VAR_INT.encode(buf, entry.centerChunkZ());
                }
            },
            buf -> {
                int count = Math.clamp(ByteBufCodecs.VAR_INT.decode(buf), 0, DismissedArenasSavedData.MAX_DISMISSED_PER_PLAYER);
                List<DismissedArenaEntry> list = new ArrayList<>(count);
                for (int i = 0; i < count; i++) {
                    String dim = ByteBufCodecs.STRING_UTF8.decode(buf);
                    String zoneId = ByteBufCodecs.STRING_UTF8.decode(buf);
                    String name = ByteBufCodecs.STRING_UTF8.decode(buf);
                    int cx = ByteBufCodecs.VAR_INT.decode(buf);
                    int cz = ByteBufCodecs.VAR_INT.decode(buf);
                    list.add(new DismissedArenaEntry(dim, zoneId, name, cx, cz));
                }
                return new S2CDismissedArenasSyncPayload(list);
            }
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void handle(S2CDismissedArenasSyncPayload payload, IPayloadContext context) {
        if (net.neoforged.fml.loading.FMLEnvironment.dist.isClient()) {
            com.eldodoron.scme.client.ClientPacketHandlers.handleDismissedArenasSync(payload, context);
        }
    }
}
