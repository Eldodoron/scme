package com.eldodoron.scme.network;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.StructureArenaProfiles;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Server-to-Client payload synchronizing merged reload-scoped structure profiles and default
 * activation modes (Datapack JSON + {@code ScmeReloadEvent} / KubeJS {@code server_scripts})
 * on player join and live {@code /reload}.
 */
public record S2CSyncDatapackArenasPayload(
        List<StructureProfileSpec> profiles,
        Map<String, ArenaActivationMode.Mode> areaModes,
        Map<String, ArenaActivationMode.Mode> modModes
) implements CustomPacketPayload {

    public static final CustomPacketPayload.Type<S2CSyncDatapackArenasPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(Scme.MODID, "sync_datapack_arenas"));

    private static final int MAX_ENTRIES = 1024;
    private static final int MAX_STRING_LEN = 256;

    public static final StreamCodec<FriendlyByteBuf, S2CSyncDatapackArenasPayload> STREAM_CODEC =
            new StreamCodec<>() {
                @Override
                public S2CSyncDatapackArenasPayload decode(FriendlyByteBuf buf) {
                    int profileCount = Math.clamp(buf.readVarInt(), 0, MAX_ENTRIES);
                    List<StructureProfileSpec> profiles = new ArrayList<>(profileCount);
                    for (int i = 0; i < profileCount; i++) {
                        ResourceLocation structId = buf.readResourceLocation();
                        String displayName = buf.readUtf(MAX_STRING_LEN);
                        ArenaShape shape = ArenaShape.fromString(buf.readUtf(32), ArenaShape.SQUARE);
                        int hEnter = buf.readVarInt();
                        int hExit = buf.readVarInt();
                        int vEnter = buf.readVarInt();
                        int vExit = buf.readVarInt();
                        int skyHeadroom = buf.readVarInt();
                        int rx = buf.readVarInt();
                        int rz = buf.readVarInt();
                        Optional<ArenaActivationMode.Mode> defaultMode = buf.readBoolean()
                                ? Optional.ofNullable(ArenaActivationMode.Mode.fromString(buf.readUtf(32), null))
                                : Optional.empty();
                        Optional<ArenaBorderStyle> style = buf.readBoolean()
                                ? Optional.ofNullable(ArenaBorderStyle.fromString(buf.readUtf(32), null))
                                : Optional.empty();
                        Optional<String> color = buf.readBoolean()
                                ? Optional.of(buf.readUtf(32))
                                : Optional.empty();
                        Optional<Float> alpha = buf.readBoolean()
                                ? Optional.of(buf.readFloat())
                                : Optional.empty();
                        ArenaVisuals visuals = new ArenaVisuals(style, color, alpha);
                        profiles.add(new StructureProfileSpec(
                                structId, displayName, shape,
                                hEnter, hExit, vEnter, vExit, skyHeadroom,
                                rx, rz, defaultMode, visuals
                        ));
                    }

                    int areaModeCount = Math.clamp(buf.readVarInt(), 0, MAX_ENTRIES);
                    Map<String, ArenaActivationMode.Mode> areaModes = new LinkedHashMap<>(areaModeCount);
                    for (int i = 0; i < areaModeCount; i++) {
                        String key = buf.readUtf(MAX_STRING_LEN);
                        ArenaActivationMode.Mode mode = ArenaActivationMode.Mode.fromString(buf.readUtf(32), null);
                        if (!key.isBlank() && mode != null) {
                            areaModes.put(key, mode);
                        }
                    }

                    int modModeCount = Math.clamp(buf.readVarInt(), 0, MAX_ENTRIES);
                    Map<String, ArenaActivationMode.Mode> modModes = new LinkedHashMap<>(modModeCount);
                    for (int i = 0; i < modModeCount; i++) {
                        String key = buf.readUtf(MAX_STRING_LEN);
                        ArenaActivationMode.Mode mode = ArenaActivationMode.Mode.fromString(buf.readUtf(32), null);
                        if (!key.isBlank() && mode != null) {
                            modModes.put(key, mode);
                        }
                    }

                    return new S2CSyncDatapackArenasPayload(profiles, areaModes, modModes);
                }

                @Override
                public void encode(FriendlyByteBuf buf, S2CSyncDatapackArenasPayload payload) {
                    List<StructureProfileSpec> profiles = payload.profiles() != null ? payload.profiles() : List.of();
                    int profileCount = Math.min(profiles.size(), MAX_ENTRIES);
                    buf.writeVarInt(profileCount);
                    for (int i = 0; i < profileCount; i++) {
                        StructureProfileSpec spec = profiles.get(i);
                        buf.writeResourceLocation(spec.structureId());
                        buf.writeUtf(spec.displayName(), MAX_STRING_LEN);
                        buf.writeUtf(spec.shape().id(), 32);
                        buf.writeVarInt(spec.horizontalEnterPaddingBlocks());
                        buf.writeVarInt(spec.horizontalExitBufferBlocks());
                        buf.writeVarInt(spec.verticalEnterPaddingBlocks());
                        buf.writeVarInt(spec.verticalExitBufferBlocks());
                        buf.writeVarInt(spec.extraSkyHeadroomBlocks());
                        buf.writeVarInt(spec.customChunkRadiusX());
                        buf.writeVarInt(spec.customChunkRadiusZ());

                        if (spec.defaultMode().isPresent()) {
                            buf.writeBoolean(true);
                            buf.writeUtf(spec.defaultMode().get().id(), 32);
                        } else {
                            buf.writeBoolean(false);
                        }

                        ArenaVisuals v = spec.visuals() != null ? spec.visuals() : ArenaVisuals.EMPTY;
                        if (v.borderStyle().isPresent()) {
                            buf.writeBoolean(true);
                            buf.writeUtf(v.borderStyle().get().id(), 32);
                        } else {
                            buf.writeBoolean(false);
                        }
                        if (v.borderColor().isPresent()) {
                            buf.writeBoolean(true);
                            buf.writeUtf(v.borderColor().get(), 32);
                        } else {
                            buf.writeBoolean(false);
                        }
                        if (v.borderAlpha().isPresent()) {
                            buf.writeBoolean(true);
                            buf.writeFloat(v.borderAlpha().get());
                        } else {
                            buf.writeBoolean(false);
                        }
                    }

                    Map<String, ArenaActivationMode.Mode> areaModes = payload.areaModes() != null ? payload.areaModes() : Map.of();
                    int areaCount = Math.min(areaModes.size(), MAX_ENTRIES);
                    buf.writeVarInt(areaCount);
                    int written = 0;
                    for (Map.Entry<String, ArenaActivationMode.Mode> e : areaModes.entrySet()) {
                        if (written >= areaCount) break;
                        buf.writeUtf(e.getKey(), MAX_STRING_LEN);
                        buf.writeUtf(e.getValue().id(), 32);
                        written++;
                    }

                    Map<String, ArenaActivationMode.Mode> modModes = payload.modModes() != null ? payload.modModes() : Map.of();
                    int modCount = Math.min(modModes.size(), MAX_ENTRIES);
                    buf.writeVarInt(modCount);
                    written = 0;
                    for (Map.Entry<String, ArenaActivationMode.Mode> e : modModes.entrySet()) {
                        if (written >= modCount) break;
                        buf.writeUtf(e.getKey(), MAX_STRING_LEN);
                        buf.writeUtf(e.getValue().id(), 32);
                        written++;
                    }
                }
            };

    public S2CSyncDatapackArenasPayload {
        profiles = profiles != null ? List.copyOf(profiles) : List.of();
        areaModes = areaModes != null ? Map.copyOf(areaModes) : Map.of();
        modModes = modModes != null ? Map.copyOf(modModes) : Map.of();
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /**
     * Snapshots the server's current merged reload-scoped profiles and default activation modes.
     */
    public static S2CSyncDatapackArenasPayload fromCurrentServerState() {
        Map<String, StructureArenaProfiles.Profile> reloadProfiles = StructureArenaProfiles.getReloadProfilesSnapshot();
        Map<String, ArenaActivationMode.Mode> reloadAreaModes = ArenaActivationMode.getReloadAreaModesSnapshot();
        Map<String, ArenaActivationMode.Mode> reloadModModes = ArenaActivationMode.getReloadModModesSnapshot();

        List<StructureProfileSpec> specs = new ArrayList<>(reloadProfiles.size());
        for (StructureArenaProfiles.Profile profile : reloadProfiles.values()) {
            ArenaActivationMode.Mode areaMode = reloadAreaModes.get(profile.structureId().toLowerCase(java.util.Locale.ROOT));
            specs.add(StructureProfileSpec.fromProfile(profile, Optional.ofNullable(areaMode)));
        }
        return new S2CSyncDatapackArenasPayload(specs, reloadAreaModes, reloadModModes);
    }

    public static void handle(S2CSyncDatapackArenasPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> applyToClient(payload));
    }

    /**
     * Applies synced reload-scoped profiles and activation modes to the client reload layer.
     */
    public static void applyToClient(S2CSyncDatapackArenasPayload payload) {
        if (payload == null) {
            return;
        }
        Map<String, StructureArenaProfiles.Profile> converted = new LinkedHashMap<>();
        for (StructureProfileSpec spec : payload.profiles()) {
            if (spec == null || spec.structureId() == null) continue;
            converted.put(spec.structureId().toString(), spec.toProfile());
        }
        StructureArenaProfiles.replaceReloadProfiles(converted);
        ArenaActivationMode.replaceReloadModes(payload.areaModes(), payload.modModes());
    }
}
