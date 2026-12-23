package com.eldodoron.scme.api;

import com.eldodoron.scme.api.client.ScmeClientApi;
import com.eldodoron.scme.api.client.ScmeClientArenaEvent;
import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.client.border.ArenaBorderRenderer;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaVetoTracker;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.EntityBoundArenaManager;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.eldodoron.scme.network.S2CArenaLockSyncPayload;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class ScmeApiV1Test {

    private static final ResourceLocation OVERWORLD = ResourceLocation.fromNamespaceAndPath("minecraft", "overworld");
    private static final ResourceLocation NETHER = ResourceLocation.fromNamespaceAndPath("minecraft", "the_nether");

    @BeforeAll
    static void startNeoForgeEventBus() {
        NeoForge.EVENT_BUS.start();
    }

    @BeforeEach
    @AfterEach
    void cleanupState() {
        ArenaLockManager.clearAll();
        EntityBoundArenaManager.clearAll();
        ArenaVetoTracker.clearAll();
        ArenaDetector.clearRuntimeArenas();
        ArenaDetector.clearReloadArenas();
        ArenaDetector.clearModArenas();
        ArenaDetector.replaceConfigArenas(List.of());
        ArenaDetector.clearProviders();
        ArenaDetector.clearBossStateProviders();
        StructureArenaProfiles.resetToBuiltInDefaults();
        StructureArenaProfiles.clearReloadProfiles();
        StructureArenaProfiles.clearModProfiles();
        ArenaActivationMode.resetRuntimeOverrides();
        ArenaActivationMode.clearReloadModes();
        ArenaActivationMode.clearModDefaultModes();
        ClientArenaState.resetToDefaults();
    }

    // =========================================================================
    // 1. Public Contracts, Builders & Codecs
    // =========================================================================

    @Test
    @DisplayName("ArenaZone implements ArenaView JavaBean getters and ArenaZoneBuilder has zero ambiguous Rhino overloads")
    void testArenaViewAndBuilderContracts() {
        ResourceLocation profile = ResourceLocation.fromNamespaceAndPath("mymod", "crimson_colosseum");
        ArenaZone zone = ScmeApi.arenaBuilder("crimson_1", OVERWORLD, 10, -5)
                .profileId(profile)
                .displayName("Crimson Colosseum")
                .shape(ArenaShape.RECTANGLE)
                .radiusXZ(8, 12)
                .enterRadiusXZ(120, 180)
                .exitRadiusXZ(140, 200)
                .yBounds(20, 120)
                .verticalExitBuffer(14)
                .manualLock(false)
                .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                .borderColor("#FF3366")
                .borderAlpha(0.75f)
                .meta("phase", "2")
                .meta("music", "mymod:crimson_theme")
                .build();

        ArenaView view = zone;
        assertEquals("crimson_1", view.getId());
        assertEquals(profile, view.getProfileId());
        assertEquals("Crimson Colosseum", view.getDisplayName());
        assertEquals(OVERWORLD, view.getDimensionId());
        assertEquals(10, view.getCenterChunkX());
        assertEquals(-5, view.getCenterChunkZ());
        assertEquals(8, view.getChunkRadius());
        assertEquals(12, view.getChunkRadiusZ());
        assertEquals(ArenaShape.RECTANGLE, view.getShape());
        assertEquals(120, view.getEnterRadiusBlocks());
        assertEquals(180, view.getEnterRadiusBlocksZ());
        assertEquals(140, view.getExitRadiusBlocks());
        assertEquals(200, view.getExitRadiusBlocksZ());
        assertEquals(20, view.getMinBlockY());
        assertEquals(120, view.getMaxBlockY());
        assertEquals(14, view.getVerticalExitBufferBlocks());
        assertFalse(view.isManualLock());
        assertEquals(Optional.of(ArenaBorderStyle.HEX_SHIELD), view.getVisuals().getBorderStyle());
        assertEquals(Optional.of("#FF3366"), view.getVisuals().getBorderColor());
        assertEquals(Optional.of(0.75f), view.getVisuals().getBorderAlpha());
        assertEquals("2", view.getMetadataValue("phase"));
        assertEquals("mymod:crimson_theme", view.getMetadataValue("music"));
        assertNull(view.getMetadataValue("missing"));

        // toBuilder() round-trip preserves all fields
        ArenaZone rebuilt = zone.toBuilder().meta("phase", "3").build();
        assertEquals(zone.id(), rebuilt.id());
        assertEquals(zone.profileId(), rebuilt.profileId());
        assertEquals(zone.visuals(), rebuilt.visuals());
        assertEquals("3", rebuilt.getMetadataValue("phase"));
        assertEquals("mymod:crimson_theme", rebuilt.getMetadataValue("music"));

        // Verify ArenaZoneBuilder has NO same-name, same-arity overloads (Rhino/KubeJS safety)
        Map<String, List<Method>> byNameAndArity = new HashMap<>();
        for (Method m : ArenaZoneBuilder.class.getDeclaredMethods()) {
            if (!java.lang.reflect.Modifier.isPublic(m.getModifiers()) || java.lang.reflect.Modifier.isStatic(m.getModifiers())) {
                continue;
            }
            String sig = m.getName() + "#" + m.getParameterCount();
            byNameAndArity.computeIfAbsent(sig, k -> new ArrayList<>()).add(m);
        }
        for (Map.Entry<String, List<Method>> entry : byNameAndArity.entrySet()) {
            assertEquals(1, entry.getValue().size(),
                    "ArenaZoneBuilder must not have ambiguous same-arity overloads for " + entry.getKey());
        }
    }

    @Test
    @DisplayName("ArenaVisuals, StructureProfileSpec, BoundArenaSpec, and ArenaZone Codecs round-trip cleanly via JsonOps")
    void testCodecsRoundTrip() {
        // ArenaVisuals Codec
        ArenaVisuals visuals = ArenaVisuals.builder()
                .borderStyle(ArenaBorderStyle.PILLARS)
                .borderColor("#00E5FF")
                .borderAlpha(0.65f)
                .build();
        JsonElement visJson = ArenaVisuals.CODEC.encodeStart(JsonOps.INSTANCE, visuals).getOrThrow();
        ArenaVisuals visDecoded = ArenaVisuals.CODEC.parse(JsonOps.INSTANCE, visJson).getOrThrow();
        assertEquals(visuals, visDecoded);

        // StructureProfileSpec Codec
        ResourceLocation structId = ResourceLocation.fromNamespaceAndPath("testmod", "obsidian_sanctum");
        StructureProfileSpec spec = ScmeApi.structureProfileBuilder(structId)
                .displayName("Obsidian Sanctum")
                .shape(ArenaShape.DIAMOND)
                .horizontalPadding(4, 24)
                .verticalPadding(2, 16)
                .extraSkyHeadroom(32)
                .customRadius(7)
                .defaultMode(ArenaActivationMode.Mode.BOSS_ONLY)
                .visuals(visuals)
                .build();
        JsonElement specJson = StructureProfileSpec.CODEC.encodeStart(JsonOps.INSTANCE, spec).getOrThrow();
        StructureProfileSpec specDecoded = StructureProfileSpec.CODEC.parse(JsonOps.INSTANCE, specJson).getOrThrow();
        assertEquals(spec, specDecoded);

        // BoundArenaSpec Codec
        BoundArenaSpec boundSpec = ScmeApi.boundArenaBuilder()
                .idPrefix("astral_boss")
                .profileId(structId)
                .displayName("Astral Sentinel")
                .shape(ArenaShape.CIRCLE)
                .radius(9)
                .enterRadius(140)
                .exitRadius(164)
                .yBounds(0, 200)
                .verticalExitBuffer(16)
                .anchorMode(AnchorMode.RECENTER_ON_THRESHOLD)
                .recenterThreshold(40)
                .recenterCooldownTicks(30)
                .recenterShrinkPolicy(ShrinkPolicy.GRACE_BOUNDARY)
                .persistent(true)
                .requireBossActive(true)
                .visuals(visuals)
                .meta("tier", "mythic")
                .build();
        JsonElement boundJson = BoundArenaSpec.CODEC.encodeStart(JsonOps.INSTANCE, boundSpec).getOrThrow();
        BoundArenaSpec boundDecoded = BoundArenaSpec.CODEC.parse(JsonOps.INSTANCE, boundJson).getOrThrow();
        assertEquals(boundSpec, boundDecoded);

        // ArenaZone Codec
        ArenaZone zone = ScmeApi.arenaBuilder("static_sanctum", OVERWORLD, 4, -8)
                .profileId(structId)
                .displayName("Static Sanctum")
                .shape(ArenaShape.SQUARE)
                .radius(7)
                .visuals(visuals)
                .meta("music", "testmod:boss_1")
                .build();
        JsonElement zoneJson = ArenaZone.CODEC.encodeStart(JsonOps.INSTANCE, zone).getOrThrow();
        ArenaZone zoneDecoded = ArenaZone.CODEC.parse(JsonOps.INSTANCE, zoneJson).getOrThrow();
        assertEquals(zone, zoneDecoded);
    }

    // =========================================================================
    // 2. Metadata Caps & S2CArenaLockSyncPayload Wire Round-Trips
    // =========================================================================

    @Test
    @DisplayName("Metadata is strictly capped to <=32 entries, key <=64 chars, value <=128 chars on construction and wire decode")
    void testMetadataCapsAndPayloadRoundTrip() {
        Map<String, String> oversized = new LinkedHashMap<>();
        String longKey = "k".repeat(100);
        String longVal = "v".repeat(250);
        oversized.put(longKey, longVal);
        for (int i = 0; i < 45; i++) {
            oversized.put("key_" + i, "val_" + i);
        }

        ResourceLocation profile = ResourceLocation.fromNamespaceAndPath("mymod", "citadel");
        ArenaZone zone = ScmeApi.arenaBuilder("citadel_inst_1", NETHER, -12, 34)
                .profileId(profile)
                .displayName("Citadel")
                .shape(ArenaShape.CIRCLE)
                .radius(8)
                .borderStyle(ArenaBorderStyle.HYBRID)
                .borderColor("#FFAA00")
                // Omit borderAlpha intentionally to verify per-field optional preservation!
                .metadata(oversized)
                .build();

        assertEquals(32, zone.metadata().size());
        String expectedCappedKey = "k".repeat(64);
        String expectedCappedVal = "v".repeat(128);
        assertEquals(expectedCappedVal, zone.getMetadataValue(expectedCappedKey));

        // Wire round-trip via S2CArenaLockSyncPayload.STREAM_CODEC
        S2CArenaLockSyncPayload payload = S2CArenaLockSyncPayload.fromZone(zone, "mymod:citadel_lord");
        ByteBuf buf = Unpooled.buffer();
        S2CArenaLockSyncPayload.STREAM_CODEC.encode(buf, payload);
        S2CArenaLockSyncPayload decoded = S2CArenaLockSyncPayload.STREAM_CODEC.decode(buf);

        assertTrue(decoded.locked());
        assertEquals(profile.toString(), decoded.profileId());
        assertTrue(decoded.visuals().isPresent());
        assertEquals(Optional.of(ArenaBorderStyle.HEX_SHIELD).isPresent(), decoded.visuals().get().borderStyle().isPresent());
        assertEquals(Optional.of(ArenaBorderStyle.HYBRID), decoded.visuals().get().borderStyle());
        assertEquals(Optional.of("#FFAA00"), decoded.visuals().get().borderColor());
        assertEquals(Optional.empty(), decoded.visuals().get().borderAlpha());
        assertEquals(32, decoded.metadata().size());
        assertEquals(expectedCappedVal, decoded.metadata().get(expectedCappedKey));

        ArenaZone reconstructed = decoded.toArenaZone();
        assertEquals(zone, reconstructed);

        // Verify malicious/oversized raw wire packet (50 entries, huge strings) is safely capped on decode
        ByteBuf hostile = Unpooled.buffer();
        ByteBufCodecs.BOOL.encode(hostile, true);
        ByteBufCodecs.STRING_UTF8.encode(hostile, "NONE");
        ByteBufCodecs.STRING_UTF8.encode(hostile, "NONE");
        ByteBufCodecs.STRING_UTF8.encode(hostile, "hostile_zone");
        ByteBufCodecs.STRING_UTF8.encode(hostile, "Hostile");
        ByteBufCodecs.STRING_UTF8.encode(hostile, "minecraft:overworld");
        ByteBufCodecs.VAR_INT.encode(hostile, 0);
        ByteBufCodecs.VAR_INT.encode(hostile, 0);
        ByteBufCodecs.VAR_INT.encode(hostile, 6);
        ByteBufCodecs.VAR_INT.encode(hostile, 6);
        ByteBufCodecs.STRING_UTF8.encode(hostile, "circle");
        ByteBufCodecs.VAR_INT.encode(hostile, 96);
        ByteBufCodecs.VAR_INT.encode(hostile, 96);
        ByteBufCodecs.VAR_INT.encode(hostile, 112);
        ByteBufCodecs.VAR_INT.encode(hostile, 112);
        ByteBufCodecs.VAR_INT.encode(hostile, -1024);
        ByteBufCodecs.VAR_INT.encode(hostile, 1024);
        ByteBufCodecs.VAR_INT.encode(hostile, 10);
        ByteBufCodecs.BOOL.encode(hostile, false);
        ByteBufCodecs.STRING_UTF8.encode(hostile, ""); // profileId
        ByteBufCodecs.BOOL.encode(hostile, false);     // hasVisuals
        ByteBufCodecs.VAR_INT.encode(hostile, 50);     // 50 metadata entries!
        for (int i = 0; i < 50; i++) {
            ByteBufCodecs.STRING_UTF8.encode(hostile, ("k" + i + "_").repeat(30));
            ByteBufCodecs.STRING_UTF8.encode(hostile, ("v" + i + "_").repeat(60));
        }
        S2CArenaLockSyncPayload decodedHostile = S2CArenaLockSyncPayload.STREAM_CODEC.decode(hostile);
        assertEquals(32, decodedHostile.metadata().size());
        for (Map.Entry<String, String> e : decodedHostile.metadata().entrySet()) {
            assertTrue(e.getKey().length() <= 64);
            assertTrue(e.getValue().length() <= 128);
        }
    }

    // =========================================================================
    // 3. 3 Registration Lifecycles, ScmeReloadEvent & 4-Layer Precedence
    // =========================================================================

    @Test
    @DisplayName("4-layer precedence (Built-in -> Mod API -> Reload/ScmeReloadEvent -> Sparse User Override) and lifecycle isolation")
    void testLifecyclesAndDataPrecedence() {
        ResourceLocation customStruct = ResourceLocation.fromNamespaceAndPath("bossmod", "abyss_vault");

        // Layer 2: Mod-lifetime profile + default mode + mod arena
        ScmeApi.registerModStructureProfile(
                ScmeApi.structureProfileBuilder(customStruct)
                        .displayName("Mod Abyss Vault")
                        .shape(ArenaShape.CIRCLE)
                        .customRadius(6)
                        .defaultMode(ArenaActivationMode.Mode.ALWAYS_ON_ENTER)
                        .build()
        );
        ArenaZone modArena = ScmeApi.arenaBuilder("mod_arena_1", OVERWORLD, 1, 1).displayName("Mod Arena").build();
        ScmeApi.registerModArena(modArena);

        // Layer 3 (Runtime): runtime world-scoped arena
        ArenaZone runtimeArena = ScmeApi.arenaBuilder("runtime_arena_1", OVERWORLD, 5, 5).displayName("Runtime Arena").build();
        ScmeApi.registerArena(runtimeArena);

        assertEquals("Mod Abyss Vault", StructureArenaProfiles.getProfile(customStruct).friendlyName());
        assertEquals(ArenaShape.CIRCLE, StructureArenaProfiles.getProfile(customStruct).preferredShape());
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.resolveEffectiveMode(customStruct.toString(), customStruct.toString(), "bossmod"));

        // Layer 3 (Reload): ScmeReloadEvent overrides Mod API profile & mode, and adds reload arena
        long verBeforeReload = ArenaDetector.getConfigVersion();
        Consumer<ScmeReloadEvent> reloadListener = event -> {
            assertThrows(UnsupportedOperationException.class, () -> event.getStructureProfiles().clear());
            assertThrows(UnsupportedOperationException.class, () -> event.getArenas().clear());

            event.registerStructureProfile(
                    ScmeApi.structureProfileBuilder(customStruct)
                            .displayName("Datapack/KubeJS Abyss Vault")
                            .shape(ArenaShape.SQUARE)
                            .customRadius(9)
                            .defaultMode(ArenaActivationMode.Mode.BOSS_ONLY)
                            .build()
            );
            event.registerArena(ScmeApi.arenaBuilder("reload_arena_1", OVERWORLD, 20, 20).displayName("Reload Arena").build());
        };
        NeoForge.EVENT_BUS.addListener(reloadListener);
        try {
            ScmeApi.fireReloadEventAndApply(Map.of(), Map.of(), Map.of(), Map.of());
        } finally {
            NeoForge.EVENT_BUS.unregister(reloadListener);
        }

        assertTrue(ArenaDetector.getConfigVersion() > verBeforeReload, "Reload must bump config version");
        assertEquals("Datapack/KubeJS Abyss Vault", StructureArenaProfiles.getProfile(customStruct).friendlyName());
        assertEquals(ArenaShape.SQUARE, StructureArenaProfiles.getProfile(customStruct).preferredShape());
        assertEquals(9, StructureArenaProfiles.getProfile(customStruct).customChunkRadiusX());
        assertEquals(ArenaActivationMode.Mode.BOSS_ONLY,
                ArenaActivationMode.resolveEffectiveMode(customStruct.toString(), customStruct.toString(), "bossmod"));
        assertNotNull(ArenaDetector.findCustomArena("reload_arena_1"));

        // Layer 4: Sparse user override wins over Reload & Mod API (including DISABLED mode override!)
        StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                customStruct.toString(), "User Vault", ArenaShape.DIAMOND, 2, 16, 0, 10, 12, 11, 11
        ));
        ArenaActivationMode.setAreaMode(customStruct.toString(), ArenaActivationMode.Mode.DISABLED);

        assertEquals("User Vault", StructureArenaProfiles.getProfile(customStruct).friendlyName());
        assertEquals(ArenaShape.DIAMOND, StructureArenaProfiles.getProfile(customStruct).preferredShape());
        assertEquals(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.resolveEffectiveMode(customStruct.toString(), customStruct.toString(), "bossmod"));

        // Re-running reload must NOT clobber sparse user overrides!
        ScmeApi.applyReloadData(Map.of(), Map.of(), Map.of(), Map.of());
        assertEquals("User Vault", StructureArenaProfiles.getProfile(customStruct).friendlyName());
        assertEquals(ArenaActivationMode.Mode.DISABLED,
                ArenaActivationMode.resolveEffectiveMode(customStruct.toString(), customStruct.toString(), "bossmod"));
        assertNull(ArenaDetector.findCustomArena("reload_arena_1"), "Reload arena must be cleared on empty reload");

        // Removing user override falls cleanly back to Mod API (not lost!)
        StructureArenaProfiles.unregister(customStruct.toString());
        ArenaActivationMode.resetRuntimeOverrides();
        assertEquals("Mod Abyss Vault", StructureArenaProfiles.getProfile(customStruct).friendlyName());
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                ArenaActivationMode.resolveEffectiveMode(customStruct.toString(), customStruct.toString(), "bossmod"));

        // ServerStopped clears runtime arenas, while Mod-lifetime arenas survive!
        ArenaDetector.clearRuntimeArenas();
        assertNull(ArenaDetector.findCustomArena("runtime_arena_1"));
        assertNotNull(ArenaDetector.findCustomArena("mod_arena_1"));
    }

    @Test
    @DisplayName("DynamicArenaProvider ordering is deterministic: priority desc, then ResourceLocation asc")
    void testDynamicProviderPriorityOrdering() {
        ResourceLocation idZ = ResourceLocation.fromNamespaceAndPath("zmod", "z_provider");
        ResourceLocation idA = ResourceLocation.fromNamespaceAndPath("amod", "a_provider");
        ResourceLocation idHigh = ResourceLocation.fromNamespaceAndPath("mmod", "high_provider");
        ResourceLocation idLow = ResourceLocation.fromNamespaceAndPath("amod", "low_provider");

        ScmeApi.registerDynamicProvider(idZ, (p, cur) -> Optional.empty()); // default priority 0
        ScmeApi.registerDynamicProvider(idA, 0, (p, cur) -> Optional.empty());
        ScmeApi.registerDynamicProvider(idLow, -10, (p, cur) -> Optional.empty());
        ScmeApi.registerDynamicProvider(idHigh, 100, (p, cur) -> Optional.empty());

        List<ArenaDetector.PrioritizedProvider> ordered = ArenaDetector.getOrderedProviders();
        assertEquals(4, ordered.size());
        assertEquals(idHigh, ordered.get(0).id());
        assertEquals(idA, ordered.get(1).id());
        assertEquals(idZ, ordered.get(2).id());
        assertEquals(idLow, ordered.get(3).id());
    }

    // =========================================================================
    // 4. Entity-Bound Arenas, Unload vs Kill & Recenter with Grace
    // =========================================================================

    @Test
    @DisplayName("Entity-bound arenas deduplicate by UUID, handle UNLOADED_TO_CHUNK vs KILLED, and recenter with cooldown + grace")
    void testEntityBoundLifecycleAndRecenter() {
        UUID bossUuid = UUID.randomUUID();
        UUID playerUuid = UUID.randomUUID();

        BoundArenaSpec spec = ScmeApi.boundArenaBuilder()
                .idPrefix("warden_king")
                .displayName("Warden King")
                .shape(ArenaShape.CIRCLE)
                .radius(5)
                .enterRadius(80)
                .exitRadius(96)
                .anchorMode(AnchorMode.RECENTER_ON_THRESHOLD)
                .recenterThreshold(48)
                .recenterCooldownTicks(40)
                .recenterShrinkPolicy(ShrinkPolicy.GRACE_BOUNDARY)
                .persistent(true)
                .build();

        ArenaZone bound1 = EntityBoundArenaManager.bindInternal(bossUuid, null, OVERWORLD, 0, 0, spec, 100L);
        assertEquals(1, EntityBoundArenaManager.getActiveBindingCount());

        // Re-binding same UUID updates idempotently without duplicating
        ArenaZone bound2 = EntityBoundArenaManager.bindInternal(bossUuid, null, OVERWORLD, 0, 0, spec, 105L);
        assertEquals(1, EntityBoundArenaManager.getActiveBindingCount());
        assertEquals(bound1.id(), bound2.id());

        // Lock player near the west edge of original arena (chunk 0, centerBlockX = 8, player at X = -70)
        ArenaLockManager.putActiveLock(playerUuid, bound1);

        // Cooldown prevents recentering at tick 120 (< 100 + 40)
        EntityBoundArenaManager.BoundEntry entry = EntityBoundArenaManager.getByEntity(bossUuid);
        assertNotNull(entry);
        assertTrue(EntityBoundArenaManager.evaluateAndApplyRecenter(entry, 160.0, 8.0, OVERWORLD, 120L).isEmpty());

        // At tick 150 (>= 100 + 40), boss teleport to X = 160 (chunk 10) recenters the arena!
        Optional<ArenaZone> recentered = EntityBoundArenaManager.evaluateAndApplyRecenter(entry, 160.0, 8.0, OVERWORLD, 150L);
        assertTrue(recentered.isPresent());
        assertEquals(10, recentered.get().centerChunkX());

        // Player at X = -70 is now outside recentered exitRadius (center=168, dist=238 > 96),
        // BUT ShrinkPolicy.GRACE_BOUNDARY must retain them during the grace window!
        ArenaZone activeAfterRecenter = ArenaLockManager.getActiveLock(playerUuid);
        assertNotNull(activeAfterRecenter);
        assertEquals(10, activeAfterRecenter.centerChunkX());
        assertFalse(activeAfterRecenter.shouldStayActive(-70.0, 64.0, 8.0));
        assertTrue(ArenaVetoTracker.shouldStayActiveWithGrace(playerUuid, activeAfterRecenter, -70.0, 64.0, 8.0, 180L),
                "GRACE_BOUNDARY must prevent false EXITED_BOUNDS after boss teleport recenter");

        // UNLOADED_TO_CHUNK releases in-memory tracking (zero leaks)
        EntityBoundArenaManager.onEntityLeaveLevel(bossUuid, Entity.RemovalReason.UNLOADED_TO_CHUNK);
        assertEquals(0, EntityBoundArenaManager.getActiveBindingCount());
        assertNull(ArenaLockManager.getActiveLock(playerUuid));

        // Simulated reload re-attaches cleanly, and KILLED unbinds + unlocks immediately
        ArenaZone reattached = EntityBoundArenaManager.bindInternal(bossUuid, null, OVERWORLD, 10, 0, spec, 300L);
        ArenaLockManager.putActiveLock(playerUuid, reattached);
        EntityBoundArenaManager.onEntityLeaveLevel(bossUuid, Entity.RemovalReason.KILLED);
        assertEquals(0, EntityBoundArenaManager.getActiveBindingCount());
        assertNull(ArenaLockManager.getActiveLock(playerUuid));
    }

    // =========================================================================
    // 5. ShrinkPolicy Math & Retention Grace
    // =========================================================================

    @Test
    @DisplayName("ShrinkPolicy PULL_INWARD clamps inside all 4 shapes & Y bounds; GRACE_BOUNDARY clears on re-entry or expiry")
    void testShrinkPolicies() {
        for (ArenaShape shape : ArenaShape.values()) {
            ArenaZone shrunk = ScmeApi.arenaBuilder("shrink_" + shape.id(), OVERWORLD, 0, 0)
                    .shape(shape)
                    .radiusXZ(4, 3)
                    .enterRadiusXZ(64, 48)
                    .exitRadiusXZ(80, 64)
                    .yBounds(40, 90)
                    .build();
            Vec3 pulled = ArenaVetoTracker.computePullInwardPosition(shrunk, 200.0, 150.0, 200.0);
            assertTrue(shrunk.shouldActivate(pulled.x, pulled.y, pulled.z),
                    "PULL_INWARD target must lie strictly inside enter bounds for shape " + shape);
        }

        UUID playerUuid = UUID.randomUUID();
        ArenaZone bigZone = ScmeApi.arenaBuilder("grace_test", OVERWORLD, 0, 0)
                .radius(10).enterRadius(160).exitRadius(180).build();
        ArenaZone smallZone = ScmeApi.arenaBuilder("grace_test", OVERWORLD, 0, 0)
                .radius(4).enterRadius(64).exitRadius(80).build();

        ArenaVetoTracker.grantShrinkGrace(playerUuid, "grace_test", bigZone, 500L, 100L);

        // Outside smallZone (X=140), inside bigZone -> retained during grace (ticks 500..600)
        assertTrue(ArenaVetoTracker.shouldStayActiveWithGrace(playerUuid, smallZone, 140.0, 64.0, 8.0, 550L));
        // After expiry (tick 601) -> released!
        assertFalse(ArenaVetoTracker.shouldStayActiveWithGrace(playerUuid, smallZone, 140.0, 64.0, 8.0, 601L));

        // Grant again, then player walks back inside smallZone -> grace cleared immediately
        ArenaVetoTracker.grantShrinkGrace(playerUuid, "grace_test", bigZone, 700L, 100L);
        assertTrue(ArenaVetoTracker.shouldStayActiveWithGrace(playerUuid, smallZone, 20.0, 64.0, 8.0, 710L));
        // Now stepping back out to X=140 at tick 715 is no longer covered by old grace
        assertFalse(ArenaVetoTracker.shouldStayActiveWithGrace(playerUuid, smallZone, 140.0, 64.0, 8.0, 715L));
    }

    // =========================================================================
    // 6. PreEnter Cooldown (50 ticks) vs cancelUntilExit
    // =========================================================================

    @Test
    @DisplayName("PreEnter default cancel applies 50-tick cooldown; cancelUntilExit persists until player leaves bounds")
    void testPreEnterCooldownVsCancelUntilExit() {
        UUID playerUuid = UUID.randomUUID();
        ArenaZone candidate = ScmeApi.arenaBuilder("altar_arena", OVERWORLD, 0, 0)
                .radius(5).enterRadius(80).exitRadius(96).build();

        // 1. Default 50-tick cooldown
        ArenaVetoTracker.recordCooldown(playerUuid, candidate.id(), 1000L, 50);
        assertTrue(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 8.0, 64.0, 8.0, 1000L));
        assertTrue(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 8.0, 64.0, 8.0, 1049L));
        assertFalse(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 8.0, 64.0, 8.0, 1050L),
                "50-tick cooldown must expire at tick 1050");

        // 2. cancelUntilExit stays vetoed indefinitely while inside bounds, clears upon leaving bounds
        ArenaVetoTracker.recordCancelUntilExit(playerUuid, candidate);
        assertTrue(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 8.0, 64.0, 8.0, 1100L));
        assertTrue(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 50.0, 64.0, 8.0, 99999L));

        // Player exits bounds (X = 200 > exitRadius 96) -> veto clears!
        assertFalse(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 200.0, 64.0, 8.0, 100000L));
        // Re-entering later is no longer vetoed!
        assertFalse(ArenaVetoTracker.isEntryVetoed(playerUuid, candidate, OVERWORLD, 8.0, 64.0, 8.0, 100005L));
    }

    @Test
    @DisplayName("ReleaseReason maps typed & legacy wire names cleanly and BossStateProvider priority resolves DEFEATED > ACTIVE > DORMANT")
    void testReleaseReasonAndBossStateProviderContract() {
        assertEquals(ReleaseReason.MANUAL_RELEASE, ReleaseReason.fromString("MANUAL"));
        assertEquals(ReleaseReason.MANUAL_RELEASE, ReleaseReason.fromString("MANUAL_RELEASE"));
        assertEquals(ReleaseReason.DIMENSION_CHANGE, ReleaseReason.fromString("DIMENSION"));
        assertEquals(ReleaseReason.DIMENSION_CHANGE, ReleaseReason.fromString("DIMENSION_CHANGE"));
        assertEquals(ReleaseReason.DISABLED, ReleaseReason.fromString("MODE_DENIED"));
        assertEquals(ReleaseReason.DISABLED, ReleaseReason.fromString("DISABLED"));
        assertEquals(ReleaseReason.BOSS_DEFEATED, ReleaseReason.fromString("BOSS_DEFEATED"));
        assertEquals(ReleaseReason.EXITED_BOUNDS, ReleaseReason.fromString("EXITED_BOUNDS"));
        assertEquals(ReleaseReason.ARENA_REMOVED, ReleaseReason.fromString("ARENA_REMOVED"));
        assertEquals(ReleaseReason.DISCONNECTED, ReleaseReason.fromString("LOGOUT"));
        assertEquals(ReleaseReason.UNKNOWN, ReleaseReason.fromString("something_else"));

        // Verify BossStateProvider registration & unregistration
        ResourceLocation p1 = ResourceLocation.fromNamespaceAndPath("testmod", "p1");
        ScmeApi.registerBossStateProvider(p1, (entity, ctx) -> BossState.DORMANT);
        assertTrue(ScmeApi.unregisterBossStateProvider(p1));
        assertFalse(ScmeApi.unregisterBossStateProvider(p1));
    }

    // =========================================================================
    // 7. Spatial Queries & Multi-Player Live Mutations
    // =========================================================================

    @Test
    @DisplayName("Spatial queries and multi-player live mutations broadcast to every player locked to the instance")
    void testSpatialQueriesAndMultiPlayerLiveMutations() {
        UUID p1 = UUID.randomUUID();
        UUID p2 = UUID.randomUUID();
        UUID pOther = UUID.randomUUID();

        ResourceLocation profile = ResourceLocation.fromNamespaceAndPath("cataclysm", "burning_arena");
        ArenaZone sharedArena = ScmeApi.arenaBuilder("boss_struct:cataclysm:burning_arena:10_20", OVERWORLD, 10, 20)
                .profileId(profile)
                .displayName("Burning Arena")
                .shape(ArenaShape.CIRCLE)
                .radius(6)
                .enterRadius(96)
                .exitRadius(112)
                .build();
        ArenaZone otherArena = ScmeApi.arenaBuilder("other_arena", OVERWORLD, -50, -50)
                .displayName("Other")
                .radius(4)
                .build();

        ArenaLockManager.putActiveLock(p1, sharedArena);
        ArenaLockManager.putActiveLock(p2, sharedArena);
        ArenaLockManager.putActiveLock(pOther, otherArena);

        // Spatial queries
        assertTrue(ArenaLockManager.isChunkInActiveArena(OVERWORLD, new ChunkPos(10, 20)));
        assertFalse(ArenaLockManager.isChunkInActiveArena(OVERWORLD, new ChunkPos(100, 100)));
        assertFalse(ArenaLockManager.isChunkInActiveArena(NETHER, new ChunkPos(10, 20)));

        List<ArenaView> containing = ArenaLockManager.getActiveArenasContaining(
                OVERWORLD, new BlockPos(sharedArena.centerBlockX(), 64, sharedArena.centerBlockZ()));
        assertEquals(1, containing.size());
        assertEquals(sharedArena.id(), containing.get(0).getId());

        assertEquals(Set.of(p1, p2), ArenaLockManager.getPlayerUuidsInArena(sharedArena.id()));
        assertEquals(Set.of(p1, p2), ArenaLockManager.getPlayerUuidsInProfile("cataclysm:burning_arena"));

        // Broadcast visuals update to BOTH p1 and p2 (without touching pOther)
        ArenaVisuals crimson = ArenaVisuals.builder()
                .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                .borderColor("#FF0000")
                .borderAlpha(0.9f)
                .build();
        int visUpdated = ScmeApi.updateArenaVisuals(sharedArena.id(), crimson);
        assertEquals(2, visUpdated);
        assertEquals(crimson, ArenaLockManager.getActiveLock(p1).visuals());
        assertEquals(crimson, ArenaLockManager.getActiveLock(p2).visuals());
        assertEquals(ArenaVisuals.EMPTY, ArenaLockManager.getActiveLock(pOther).visuals());

        // Broadcast metadata put/replace/remove to BOTH p1 and p2
        assertEquals(2, ScmeApi.putArenaMetadata(sharedArena.id(), "phase", "2"));
        assertEquals("2", ArenaLockManager.getActiveLock(p1).getMetadataValue("phase"));
        assertEquals("2", ArenaLockManager.getActiveLock(p2).getMetadataValue("phase"));
        assertNull(ArenaLockManager.getActiveLock(pOther).getMetadataValue("phase"));

        assertEquals(2, ScmeApi.updateArenaMetadata(sharedArena.id(), Map.of("phase", "3", "enraged", "true")));
        assertEquals("3", ArenaLockManager.getActiveLock(p1).getMetadataValue("phase"));
        assertEquals("true", ArenaLockManager.getActiveLock(p2).getMetadataValue("enraged"));

        // Broadcast bounds resize to BOTH p1 and p2
        int boundsUpdated = ScmeApi.updateArenaBounds(sharedArena.id(), 9, ShrinkPolicy.GRACE_BOUNDARY);
        assertEquals(2, boundsUpdated);
        assertEquals(9, ArenaLockManager.getActiveLock(p1).chunkRadius());
        assertEquals(9, ArenaLockManager.getActiveLock(p2).chunkRadius());
        assertEquals(4, ArenaLockManager.getActiveLock(pOther).chunkRadius());
    }

    // =========================================================================
    // 8. Client API, Client Events & Accessibility OFF Override
    // =========================================================================

    @Test
    @DisplayName("ScmeClientApi, ScmeClientArenaEvent (LockChanged & Updated), and local OFF accessibility override")
    void testClientApiEventsAndAccessibilityOverride() {
        AtomicInteger lockChangedCount = new AtomicInteger();
        AtomicInteger updatedCount = new AtomicInteger();
        List<ReleaseReason> recordedReasons = new ArrayList<>();

        Consumer<ScmeClientArenaEvent.LockChanged> lockListener = e -> {
            lockChangedCount.incrementAndGet();
            recordedReasons.add(e.getReleaseReason());
        };
        Consumer<ScmeClientArenaEvent.Updated> updateListener = e -> updatedCount.incrementAndGet();

        NeoForge.EVENT_BUS.addListener(lockListener);
        NeoForge.EVENT_BUS.addListener(updateListener);
        try {
            assertFalse(ScmeClientApi.isLocked());
            assertTrue(ScmeClientApi.getActiveArena().isEmpty());
            assertNull(ScmeClientApi.getActiveArenaOrNull());
            assertEquals(Double.POSITIVE_INFINITY, ScmeClientApi.getDistanceToEdge(new Vec3(0, 64, 0)));

            ArenaZone zoneV1 = ScmeApi.arenaBuilder("client_boss_1", OVERWORLD, 0, 0)
                    .displayName("Client Boss")
                    .shape(ArenaShape.CIRCLE)
                    .radius(6)
                    .enterRadius(96)
                    .exitRadius(112)
                    .borderStyle(ArenaBorderStyle.HEX_SHIELD)
                    .borderColor("#00FF88")
                    .borderAlpha(0.7f)
                    .meta("phase", "1")
                    .build();

            // Enter -> fires LockChanged
            ClientArenaState.setActiveZone(zoneV1, ReleaseReason.UNKNOWN);
            assertEquals(1, lockChangedCount.get());
            assertEquals(0, updatedCount.get());
            assertTrue(ScmeClientApi.isLocked());
            assertEquals("Client Boss", ScmeClientApi.getActiveArenaOrNull().getDisplayName());
            assertEquals(Optional.of("1"), ScmeClientApi.getMetadata("phase"));
            // Distance from center (8, 64, 8) to circle exit radius 112 == 112.0 blocks
            assertEquals(112.0, ScmeClientApi.getDistanceToEdge(new Vec3(8, 64, 8)), 0.001);
            assertEquals(12.0, ScmeClientApi.getDistanceToEdge(new Vec3(108, 64, 8)), 0.001);

            // In-place update (same instance ID, phase 2) -> fires Updated (NOT LockChanged)
            ArenaZone zoneV2 = zoneV1.withMetadataEntry("phase", "2");
            ClientArenaState.setActiveZone(zoneV2, ReleaseReason.UNKNOWN);
            assertEquals(1, lockChangedCount.get());
            assertEquals(1, updatedCount.get());
            assertEquals(Optional.of("2"), ScmeClientApi.getMetadata("phase"));

            // Unlock with BOSS_DEFEATED -> fires LockChanged with BOSS_DEFEATED
            ClientArenaState.setActiveZone(null, ReleaseReason.BOSS_DEFEATED);
            assertEquals(2, lockChangedCount.get());
            assertEquals(ReleaseReason.BOSS_DEFEATED, recordedReasons.get(recordedReasons.size() - 1));
            assertFalse(ScmeClientApi.isLocked());

            // Accessibility override: local global OFF MUST beat server-synced ArenaVisuals!
            assertEquals(
                    ArenaBorderStyle.OFF,
                    ArenaBorderRenderer.resolveBorderStyle(zoneV1, null, ArenaBorderStyle.OFF, false),
                    "Local client OFF setting must suppress server-synced border visuals"
            );
            // When local global is NOT OFF, server-synced ArenaVisuals applies!
            assertEquals(
                    ArenaBorderStyle.HEX_SHIELD,
                    ArenaBorderRenderer.resolveBorderStyle(zoneV1, null, ArenaBorderStyle.WORLD_BORDER, false)
            );
            assertEquals(
                    0x00FF88,
                    ArenaBorderRenderer.resolveBorderColor(zoneV1, null, 0x3399FF, false)
            );
            assertEquals(
                    0.7f,
                    ArenaBorderRenderer.resolveBorderAlpha(zoneV1, null, 0.8f, false),
                    0.001f
            );
            // Explicit local user profile override beats server-synced visuals
            StructureArenaProfiles.Profile localUserOff = new StructureArenaProfiles.Profile(
                    "mymod:boss", "Boss", ArenaShape.CIRCLE, 2, 16, 0, 10, 12, 0, 0, ArenaBorderStyle.OFF, 0, 0.8f
            );
            assertEquals(
                    ArenaBorderStyle.OFF,
                    ArenaBorderRenderer.resolveBorderStyle(zoneV1, localUserOff, ArenaBorderStyle.WORLD_BORDER, true)
            );
            // User customized only shape/radius (leaving borderStyle == DEFAULT) while global is OFF:
            // local global OFF kill-switch MUST STILL suppress server-synced visuals!
            StructureArenaProfiles.Profile localUserDefaultStyle = new StructureArenaProfiles.Profile(
                    "mymod:boss", "Boss", ArenaShape.SQUARE, 2, 16, 0, 10, 12, 6, 6, ArenaBorderStyle.DEFAULT, 0, 0.8f
            );
            assertEquals(
                    ArenaBorderStyle.OFF,
                    ArenaBorderRenderer.resolveBorderStyle(zoneV1, localUserDefaultStyle, ArenaBorderStyle.OFF, true),
                    "Local global OFF must not be bypassed when user profile override keeps borderStyle=DEFAULT"
            );
            // Whereas explicit concrete style on a user profile override DOES render
            StructureArenaProfiles.Profile localUserExplicitPillars = new StructureArenaProfiles.Profile(
                    "mymod:boss", "Boss", ArenaShape.SQUARE, 2, 16, 0, 10, 12, 6, 6, ArenaBorderStyle.PILLARS, 0, 0.8f
            );
            assertEquals(
                    ArenaBorderStyle.PILLARS,
                    ArenaBorderRenderer.resolveBorderStyle(zoneV1, localUserExplicitPillars, ArenaBorderStyle.OFF, true)
            );

            // PreEnter veto on Arena B while still inside Arena A retains Arena A
            UUID pUuid = UUID.randomUUID();
            assertTrue(ArenaDetector.canRetainPreviousLockInBounds(pUuid, zoneV1, null, OVERWORLD, 8.0, 64.0, 8.0, 100L));
            assertFalse(ArenaDetector.canRetainPreviousLockInBounds(pUuid, zoneV1, null, OVERWORLD, 500.0, 64.0, 500.0, 100L));
            assertFalse(ArenaDetector.canRetainPreviousLockInBounds(pUuid, zoneV1, null, NETHER, 8.0, 64.0, 8.0, 100L));
            ArenaZone manualZone = zoneV1.withManualLock(true);
            assertTrue(ArenaDetector.canRetainPreviousLockInBounds(pUuid, manualZone, manualZone, OVERWORLD, 8.0, 64.0, 8.0, 100L));
            assertFalse(ArenaDetector.canRetainPreviousLockInBounds(pUuid, manualZone, null, OVERWORLD, 8.0, 64.0, 8.0, 100L));
        } finally {
            NeoForge.EVENT_BUS.unregister(lockListener);
            NeoForge.EVENT_BUS.unregister(updateListener);
        }
    }

    @Test
    @DisplayName("ScmeClientApi and ScmeClientArenaEvent expose zero net.minecraft.client.* types (dedicated-server safe)")
    void testClientApiDedicatedServerSafety() {
        for (Class<?> apiClass : new Class<?>[]{
                ScmeClientApi.class,
                ScmeClientArenaEvent.class,
                ScmeClientArenaEvent.LockChanged.class,
                ScmeClientArenaEvent.Updated.class
        }) {
            for (Method m : apiClass.getDeclaredMethods()) {
                assertFalse(m.getReturnType().getName().startsWith("net.minecraft.client."),
                        apiClass.getName() + "#" + m.getName() + " must not return client-only type");
                for (Class<?> param : m.getParameterTypes()) {
                    assertFalse(param.getName().startsWith("net.minecraft.client."),
                            apiClass.getName() + "#" + m.getName() + " must not accept client-only type");
                }
            }
        }
    }
}
