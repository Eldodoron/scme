package com.eldodoron.scme.datapack;

import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.eldodoron.scme.network.S2CSyncDatapackArenasPayload;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import io.netty.buffer.Unpooled;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ScmeDatapackTest {

    @AfterEach
    void cleanup() {
        ScmeApi.clearReloadData();
        StructureArenaProfiles.clearModProfiles();
        StructureArenaProfiles.resetToBuiltInDefaults();
        ArenaActivationMode.clearModDefaultModes();
        ArenaDetector.clearRuntimeArenas();
    }

    @Test
    void parsesStructureProfileJsonWithAndWithoutExplicitStructureId() {
        ResourceLocation inferredFileId = ResourceLocation.fromNamespaceAndPath("mymod", "crimson_citadel");
        JsonElement inferredJson = JsonParser.parseString("""
                {
                  "shape": "circle",
                  "horizontal_enter_padding": 4,
                  "horizontal_exit_buffer": 32,
                  "vertical_enter_padding": 2,
                  "vertical_exit_buffer": 16,
                  "extra_sky_headroom": 28,
                  "custom_chunk_radius_x": 7,
                  "default_mode": "boss_only",
                  "visuals": {
                    "border_style": "hex_shield",
                    "border_color": "#FF3366",
                    "border_alpha": 0.9
                  }
                }
                """);

        Optional<StructureProfileSpec> parsedInferred = ScmeDatapackReloadListener.parseStructureProfile(inferredFileId, inferredJson);
        assertTrue(parsedInferred.isPresent());
        StructureProfileSpec spec = parsedInferred.get();
        assertEquals(inferredFileId, spec.structureId());
        assertEquals("Crimson Citadel", spec.displayName());
        assertEquals(ArenaShape.CIRCLE, spec.shape());
        assertEquals(4, spec.horizontalEnterPaddingBlocks());
        assertEquals(32, spec.horizontalExitBufferBlocks());
        assertEquals(2, spec.verticalEnterPaddingBlocks());
        assertEquals(16, spec.verticalExitBufferBlocks());
        assertEquals(28, spec.extraSkyHeadroomBlocks());
        assertEquals(7, spec.customChunkRadiusX());
        assertEquals(Optional.of(ArenaActivationMode.Mode.BOSS_ONLY), spec.defaultMode());
        assertEquals(Optional.of(ArenaBorderStyle.HEX_SHIELD), spec.visuals().borderStyle());
        assertEquals(Optional.of("#FF3366"), spec.visuals().borderColor());
        assertEquals(0.9f, spec.visuals().borderAlpha().orElse(0f), 0.001f);

        ResourceLocation explicitFileId = ResourceLocation.fromNamespaceAndPath("pack", "override_file");
        JsonElement explicitJson = JsonParser.parseString("""
                {
                  "structure_id": "cataclysm:burning_arena",
                  "display_name": "Pack Burning Arena",
                  "shape": "diamond",
                  "custom_chunk_radius_x": 9
                }
                """);
        Optional<StructureProfileSpec> parsedExplicit = ScmeDatapackReloadListener.parseStructureProfile(explicitFileId, explicitJson);
        assertTrue(parsedExplicit.isPresent());
        assertEquals(ResourceLocation.fromNamespaceAndPath("cataclysm", "burning_arena"), parsedExplicit.get().structureId());
        assertEquals("Pack Burning Arena", parsedExplicit.get().displayName());
        assertEquals(ArenaShape.DIAMOND, parsedExplicit.get().shape());
        assertEquals(9, parsedExplicit.get().customChunkRadiusX());
    }

    @Test
    void parsesStaticArenaJsonWithOptionalIdInferenceAndManualLockFalse() {
        ResourceLocation fileId = ResourceLocation.fromNamespaceAndPath("modpack", "spawn_colosseum");
        JsonElement json = JsonParser.parseString("""
                {
                  "display_name": "Spawn Colosseum",
                  "dimension": "minecraft:overworld",
                  "center_chunk_x": 12,
                  "center_chunk_z": -8,
                  "chunk_radius": 6,
                  "shape": "circle",
                  "min_block_y": 50,
                  "max_block_y": 140,
                  "visuals": {
                    "border_style": "world_border",
                    "border_color": "#00CCFF",
                    "border_alpha": 0.75
                  },
                  "metadata": {
                    "music": "modpack:colosseum_theme",
                    "phase": "1"
                  }
                }
                """);

        Optional<ArenaZone> parsed = ScmeDatapackReloadListener.parseStaticArena(fileId, json);
        assertTrue(parsed.isPresent());
        ArenaZone zone = parsed.get();
        assertEquals("modpack:spawn_colosseum", zone.id());
        assertEquals("Spawn Colosseum", zone.displayName());
        assertEquals(fileId, zone.profileId());
        assertEquals(ResourceLocation.withDefaultNamespace("overworld"), zone.dimensionId());
        assertEquals(12, zone.centerChunkX());
        assertEquals(-8, zone.centerChunkZ());
        assertEquals(6, zone.chunkRadius());
        assertEquals(ArenaShape.CIRCLE, zone.shape());
        assertFalse(zone.manualLock());
        assertEquals(Optional.of(ArenaBorderStyle.WORLD_BORDER), zone.visuals().borderStyle());
        assertEquals("modpack:colosseum_theme", zone.getMetadataValue("music"));
        assertEquals("1", zone.getMetadataValue("phase"));
    }

    @Test
    void datapackSyncPayloadRoundTripsAndAppliesToClientReloadLayer() {
        ResourceLocation structId = ResourceLocation.fromNamespaceAndPath("bossmod", "obsidian_sanctum");
        StructureProfileSpec spec = StructureProfileSpec.builder(structId)
                .displayName("Obsidian Sanctum")
                .shape(ArenaShape.RECTANGLE)
                .horizontalPadding(3, 24)
                .verticalPadding(1, 14)
                .extraSkyHeadroom(30)
                .customRadiusXZ(8, 5)
                .defaultMode(ArenaActivationMode.Mode.BOSS_ONLY)
                .visuals(ArenaVisuals.builder()
                        .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                        .borderColor("#AA22EE")
                        .borderAlpha(0.85f)
                        .build())
                .build();

        S2CSyncDatapackArenasPayload original = new S2CSyncDatapackArenasPayload(
                List.of(spec),
                Map.of("bossmod:obsidian_sanctum", ArenaActivationMode.Mode.BOSS_ONLY),
                Map.of("bossmod", ArenaActivationMode.Mode.ALWAYS_ON_ENTER)
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        try {
            S2CSyncDatapackArenasPayload.STREAM_CODEC.encode(buf, original);
            S2CSyncDatapackArenasPayload decoded = S2CSyncDatapackArenasPayload.STREAM_CODEC.decode(buf);

            assertEquals(1, decoded.profiles().size());
            StructureProfileSpec decodedSpec = decoded.profiles().getFirst();
            assertEquals(structId, decodedSpec.structureId());
            assertEquals("Obsidian Sanctum", decodedSpec.displayName());
            assertEquals(ArenaShape.RECTANGLE, decodedSpec.shape());
            assertEquals(8, decodedSpec.customChunkRadiusX());
            assertEquals(5, decodedSpec.customChunkRadiusZ());
            assertEquals(Optional.of(ArenaActivationMode.Mode.BOSS_ONLY), decodedSpec.defaultMode());
            assertEquals(Optional.of(ArenaBorderStyle.HEX_SHIELD), decodedSpec.visuals().borderStyle());
            assertEquals(Optional.of("#AA22EE"), decodedSpec.visuals().borderColor());
            assertEquals(0.85f, decodedSpec.visuals().borderAlpha().orElse(0f), 0.001f);
            assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, decoded.areaModes().get("bossmod:obsidian_sanctum"));
            assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER, decoded.modModes().get("bossmod"));

            // Apply to client reload layer and verify resolution
            S2CSyncDatapackArenasPayload.applyToClient(decoded);
            StructureArenaProfiles.Profile resolved = StructureArenaProfiles.getProfile(structId);
            assertNotNull(resolved);
            assertEquals("Obsidian Sanctum", resolved.friendlyName());
            assertEquals(ArenaShape.RECTANGLE, resolved.preferredShape());
            assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getDefaultAreaMode(structId.toString()));
        } finally {
            buf.release();
        }
    }

    @Test
    void reloadEventCanOverrideAndRemoveDatapackEntriesAtomically() {
        ResourceLocation keepId = ResourceLocation.fromNamespaceAndPath("pack", "keep_shrine");
        ResourceLocation removeId = ResourceLocation.fromNamespaceAndPath("pack", "remove_shrine");
        ResourceLocation arenaFileId = ResourceLocation.fromNamespaceAndPath("pack", "dp_arena");

        Map<ResourceLocation, JsonElement> rawProfiles = new LinkedHashMap<>();
        rawProfiles.put(keepId, JsonParser.parseString("{\"shape\": \"square\", \"custom_chunk_radius_x\": 4}"));
        rawProfiles.put(removeId, JsonParser.parseString("{\"shape\": \"circle\", \"custom_chunk_radius_x\": 5}"));

        Map<ResourceLocation, JsonElement> rawArenas = new LinkedHashMap<>();
        rawArenas.put(arenaFileId, JsonParser.parseString("""
                {
                  "dimension": "minecraft:overworld",
                  "center_chunk_x": 2,
                  "center_chunk_z": 3,
                  "chunk_radius": 5
                }
                """));

        Consumer<ScmeReloadEvent> listener = event -> {
            assertTrue(event.getStructureProfiles().containsKey(keepId));
            assertTrue(event.getStructureProfiles().containsKey(removeId));
            assertTrue(event.getArenas().containsKey("pack:dp_arena"));

            // Override keepId with a larger radius & remove removeId
            event.registerStructureProfile(StructureProfileSpec.builder(keepId)
                    .displayName("Script-Overridden Shrine")
                    .shape(ArenaShape.DIAMOND)
                    .customRadius(8)
                    .defaultMode(ArenaActivationMode.Mode.ALWAYS_ON_ENTER)
                    .build());
            event.removeStructureProfile(removeId);

            // Add a script arena
            event.registerArena(ScmeApi.arenaBuilder(
                    "script:bonus_arena",
                    ResourceLocation.withDefaultNamespace("the_nether"),
                    10,
                    -4
            ).radius(6).shape(ArenaShape.CIRCLE).build());
        };

        long versionBefore = ArenaDetector.getConfigVersion();
        NeoForge.EVENT_BUS.addListener(listener);
        try {
            ScmeDatapackReloadListener.applyDatapackMaps(rawProfiles, rawArenas);
        } finally {
            NeoForge.EVENT_BUS.unregister(listener);
        }

        assertTrue(ArenaDetector.getConfigVersion() > versionBefore);
        StructureArenaProfiles.Profile keepProfile = StructureArenaProfiles.getProfile(keepId);
        assertNotNull(keepProfile);
        assertEquals("Script-Overridden Shrine", keepProfile.friendlyName());
        assertEquals(ArenaShape.DIAMOND, keepProfile.preferredShape());
        assertEquals(8, keepProfile.customChunkRadiusX());
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER, ArenaActivationMode.getDefaultAreaMode(keepId.toString()));

        assertNull(StructureArenaProfiles.getProfile(removeId));
        assertNotNull(ArenaDetector.findCustomArena("pack:dp_arena"));
        assertNotNull(ArenaDetector.findCustomArena("script:bonus_arena"));

        // Verify payload snapshot reflects committed reload state
        S2CSyncDatapackArenasPayload syncSnapshot = S2CSyncDatapackArenasPayload.fromCurrentServerState();
        assertEquals(1, syncSnapshot.profiles().size());
        assertEquals(keepId, syncSnapshot.profiles().getFirst().structureId());
    }

    @Test
    void registryTagConstantsMatchExpectedNamespacesAndRegistries() {
        assertEquals(Registries.STRUCTURE, ScmeTags.SCME_BOSS_STRUCTURES.registry());
        assertEquals(ResourceLocation.fromNamespaceAndPath("scme", "boss_structures"), ScmeTags.SCME_BOSS_STRUCTURES.location());

        assertEquals(Registries.STRUCTURE, ScmeTags.COMMON_BOSS_STRUCTURES.registry());
        assertEquals(ResourceLocation.fromNamespaceAndPath("c", "boss_structures"), ScmeTags.COMMON_BOSS_STRUCTURES.location());

        assertEquals(Registries.STRUCTURE, ScmeTags.MINECRAFT_BOSS_STRUCTURES.registry());
        assertEquals(ResourceLocation.withDefaultNamespace("boss_structures"), ScmeTags.MINECRAFT_BOSS_STRUCTURES.location());

        assertEquals(Registries.ENTITY_TYPE, ScmeTags.SCME_BOSS_ENTITIES.registry());
        assertEquals(ResourceLocation.fromNamespaceAndPath("scme", "boss_entities"), ScmeTags.SCME_BOSS_ENTITIES.location());
    }

    @Test
    void regressionLiveAuditFixesPreserveDisplayNameBlackColorLowAlphaAndModeClearing() {
        // 1. Omitting structure_id in datapack JSON must preserve explicit custom display_name
        ResourceLocation acropolisId = ResourceLocation.fromNamespaceAndPath("cataclysm", "acropolis");
        JsonElement acropolisJson = JsonParser.parseString("""
                {
                  "display_name": "Acropolis (World Pack Override)",
                  "shape": "free-square",
                  "custom_chunk_radius_x": 1,
                  "default_mode": "always on enter",
                  "visuals": {
                    "border_style": "hex-shield",
                    "border_color": "#000000",
                    "border_alpha": 0.03
                  }
                }
                """);
        Optional<StructureProfileSpec> parsedOpt = ScmeDatapackReloadListener.parseStructureProfile(acropolisId, acropolisJson);
        assertTrue(parsedOpt.isPresent());
        StructureProfileSpec spec = parsedOpt.get();
        assertEquals(acropolisId, spec.structureId());
        assertEquals("Acropolis (World Pack Override)", spec.displayName());
        assertEquals(ArenaShape.RECTANGLE, spec.shape(), "Hyphenated 'free-square' must normalize to RECTANGLE");
        assertEquals(2, spec.customChunkRadiusX(), "Fixed radius 1 must clamp to 2 matching runtime");
        assertEquals(Optional.of(ArenaActivationMode.Mode.ALWAYS_ON_ENTER), spec.defaultMode());
        assertEquals(Optional.of(ArenaBorderStyle.HEX_SHIELD), spec.visuals().borderStyle());
        assertEquals(Optional.of("#000000"), spec.visuals().borderColor());
        assertEquals(0.03f, spec.visuals().borderAlpha().orElse(-1f), 0.0001f);

        // 2. Pure black (#000000) and low alpha (0.03f) must survive Profile round-trip & ArenaBorderRenderer
        StructureArenaProfiles.Profile profile = spec.toProfile();
        assertEquals(0, profile.borderColor(), "Pure black #000000 must be stored as 0, not UNSET_COLOR (-1)");
        assertEquals(0.03f, profile.borderAlpha(), 0.0001f, "Low alpha 0.03f must not be rewritten to 0.80f");
        StructureProfileSpec roundTripped = StructureProfileSpec.fromProfile(profile, spec.defaultMode());
        assertEquals(Optional.of("#000000"), roundTripped.visuals().borderColor());
        assertEquals(0.03f, roundTripped.visuals().borderAlpha().orElse(-1f), 0.0001f);
        assertEquals(0, com.eldodoron.scme.client.border.ArenaBorderRenderer.resolveBorderColor(null, profile, 0x3399FF, false));
        assertEquals(0.03f, com.eldodoron.scme.client.border.ArenaBorderRenderer.resolveBorderAlpha(null, profile, 0.80f, false), 0.0001f);

        // 3. Clearing a reload defaultMode via ScmeReloadEvent.setDefaultMode(id, null) must NOT be resurrected
        ResourceLocation probeId = ResourceLocation.fromNamespaceAndPath("scme_test", "mode_clear_probe");
        Map<ResourceLocation, JsonElement> rawProfiles = Map.of(
                probeId,
                JsonParser.parseString("{\"default_mode\": \"boss-only\", \"display_name\": \"Mode Clear Probe\"}")
        );
        Consumer<ScmeReloadEvent> clearListener = event -> event.setDefaultMode(probeId.toString(), null);
        NeoForge.EVENT_BUS.addListener(clearListener);
        try {
            ScmeDatapackReloadListener.applyDatapackMaps(rawProfiles, Map.of());
        } finally {
            NeoForge.EVENT_BUS.unregister(clearListener);
        }
        assertNull(ArenaActivationMode.getDefaultAreaMode(probeId.toString()),
                "Cleared reload mode must not be resurrected by applyReloadData");
        S2CSyncDatapackArenasPayload snapshot = S2CSyncDatapackArenasPayload.fromCurrentServerState();
        S2CSyncDatapackArenasPayload.applyToClient(snapshot);
        assertNull(ArenaActivationMode.getDefaultAreaMode(probeId.toString()),
                "Cleared reload mode must not be resurrected by S2CSyncDatapackArenasPayload.applyToClient");
    }
}
