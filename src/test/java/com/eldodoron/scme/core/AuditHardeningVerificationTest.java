package com.eldodoron.Scme.core;

import com.eldodoron.Scme.api.ScmeApi;
import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.client.border.ArenaBorderColorHelper;
import com.eldodoron.Scme.client.border.ArenaBorderRenderer;
import com.eldodoron.Scme.command.ArenaLockCommand;
import com.eldodoron.Scme.config.ConfigPersistenceManager;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.network.C2SToggleQuickLockPayload;
import com.eldodoron.Scme.network.ModNetwork;
import com.eldodoron.Scme.network.S2CArenaLockSyncPayload;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive verification suite for all SCME audit & hardening fixes across Phases 1–5:
 * - Phase 1: Guardian boss detection, Quick-Lock radius clamping, invalid S2C dimension safety
 * - Phase 2: Zero-allocation chunk containment parity, withShape buffer preservation, config version
 * - Phase 3: API vs config arena isolation, bounded LRU structure box cache, dimension-safe boss grace,
 *            pending manual release cleanup, Bayer idle fast-path & wave step idempotency
 * - Phase 5: Lowercase profile normalization, parseProfile shorthand+border tokens, lowered vertical slider
 *            persistence across reconcileAllOnLoad, custom arena string memory sync, common color util
 */
public class AuditHardeningVerificationTest {

    @Test
    @DisplayName("Phase 1: Non-boss 'guard' exclusion must never reject 'guardian' bosses or camelCase bosses")
    void testGuardExclusionDoesNotRejectGuardiansAndCamelCaseMatches() {
        // Guardians that previously failed because simpleClass.contains("guard") matched "guardian"
        assertTrue(ArenaActivationMode.isBossEntity("draconicevolution:draconic_guardian",
                "com.brandon3055.draconicevolution.entity.guardian.DraconicGuardianEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("draconicevolution:chaos_guardian",
                "com.brandon3055.draconicevolution.entity.guardian.ChaosGuardian"));
        assertTrue(ArenaActivationMode.isBossEntity("cataclysm:ender_guardian",
                "com.github.L_Ender.cataclysm.entity.AnimationMonster.BossMonsters.Ender_Guardian_Entity"));
        assertTrue(ArenaActivationMode.isBossEntity("cataclysm:ender_guardian",
                "com.github.L_Ender.cataclysm.entity.EnderGuardianEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("minecraft:elder_guardian",
                "net.minecraft.world.entity.monster.ElderGuardian"));

        // CamelCase class names without underscores
        assertTrue(ArenaActivationMode.isBossEntity("twilightforest:snow_queen",
                "twilightforest.entity.boss.SnowQueen"));
        assertTrue(ArenaActivationMode.isBossEntity("twilightforest:ur_ghast",
                "twilightforest.entity.boss.UrGhast"));
        assertTrue(ArenaActivationMode.isBossEntity("cataclysm:ancient_remnant",
                "com.github.L_Ender.cataclysm.entity.AncientRemnantEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("cataclysm:netherite_monstrosity",
                "com.github.L_Ender.cataclysm.entity.NetheriteMonstrosityEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("bosses_of_mass_destruction:void_blossom",
                "com.cerbon.bosses_of_mass_destruction.entity.VoidBlossomEntity"));
        assertTrue(ArenaActivationMode.isBossEntity("block_factorys_bosses:underworld_knight",
                "net.unusual.block_factorys_bosses.entity.UnderworldKnightEntity"));

        // Non-boss guards, fireballs, summons, tentacles, parts, columns MUST STILL be rejected
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:flaming_skeleton_guard_fireball",
                "net.unusual.block_factorys_bosses.entity.projectile.FlamingSkeletonGuardFireballEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("some_mod:skeleton_guard",
                "com.example.entity.SkeletonGuardEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("some_mod:castle_guard_archer",
                "com.example.entity.CastleGuardArcher"));
        assertFalse(ArenaActivationMode.isBossEntity("some_mod:guard",
                "com.example.entity.SomeMob"));
        assertFalse(ArenaActivationMode.isBossEntity("some_mod:boss_helper",
                "com.example.entity.DragonMinionEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:pirate_captain",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.summons.PirateCaptainEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:sandworm_part",
                "net.unusual.block_factorys_bosses.entity.boss.sandworm.SandwormEntityPart"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:sand_column",
                "net.unusual.block_factorys_bosses.entity.SandColumnEntity"));
        assertFalse(ArenaActivationMode.isBossEntity("block_factorys_bosses:kraken_tentacle",
                "net.unusual.block_factorys_bosses.entity.boss.kraken.KrakenTentacleEntity"));
    }

    @Test
    @DisplayName("Phase 1: Quick-Lock enforces server view-distance tracking budget for non-ops and handles self-made/stale/shape overrides")
    void testQuickLockRadiusResolutionAndClamping() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");

        // Non-op on dedicated server: resolved chunkRadius leaves room for exit buffer + tracking margin
        // so the resulting ArenaZone.chunkTrackingRadius() never exceeds serverViewDistance (>= 5).
        assertEquals(5, C2SToggleQuickLockPayload.resolveQuickLockRadius(24, false, 8));
        assertEquals(7, C2SToggleQuickLockPayload.resolveQuickLockRadius(12, false, 10));
        assertEquals(6, C2SToggleQuickLockPayload.resolveQuickLockRadius(6, false, 10));
        assertEquals(2, C2SToggleQuickLockPayload.resolveQuickLockRadius(10, false, 2));
        assertEquals(2, C2SToggleQuickLockPayload.resolveQuickLockRadius(-5, false, 12));
        assertEquals(24, C2SToggleQuickLockPayload.resolveQuickLockRadius(32, false, 32));

        // Verify actual ArenaZone.chunkTrackingRadius() obeys serverViewDistance for all server view distances 5..24
        for (int svd = 5; svd <= 24; svd++) {
            int safeRadius = C2SToggleQuickLockPayload.resolveQuickLockRadius(24, false, svd);
            ArenaZone nonOpZone = ArenaLockManager.createQuickLockZone(overworld, 0, 0, safeRadius);
            assertTrue(nonOpZone.chunkTrackingRadius() <= svd,
                    "Non-OP Quick-Lock tracking radius (" + nonOpZone.chunkTrackingRadius()
                            + ") must never exceed server view-distance (" + svd + ")");
            assertTrue(nonOpZone.manualLock());
        }

        // Operator or singleplayer: allowed up to 24 regardless of server view distance
        assertEquals(24, C2SToggleQuickLockPayload.resolveQuickLockRadius(24, true, 8));
        assertEquals(16, C2SToggleQuickLockPayload.resolveQuickLockRadius(16, true, 8));
        assertEquals(24, C2SToggleQuickLockPayload.resolveQuickLockRadius(100, true, 8));
        assertEquals(4, C2SToggleQuickLockPayload.resolveQuickLockRadius(1, true, 8));

        // Quick-Lock action policy: only toggles self-made locks, never clobbers automatic arenas,
        // and ignores stale manual overrides from another location or dimension
        ArenaZone selfMade = ArenaLockManager.createQuickLockZone(overworld, 0, 0, 8);
        ArenaZone autoArena = new ArenaZone("boss_struct:twilightforest:hydra_lair:0_0", "Hydra Lair", overworld, 0, 0, 6, 96, 144, false);

        assertEquals(ArenaLockManager.QuickLockAction.CREATE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(null, null));
        assertEquals(ArenaLockManager.QuickLockAction.RELEASE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(selfMade, selfMade));
        assertEquals(ArenaLockManager.QuickLockAction.RELEASE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(null, selfMade));
        assertEquals(ArenaLockManager.QuickLockAction.BLOCKED_BY_AUTO_ARENA,
                ArenaLockManager.evaluateQuickLockAction(null, autoArena));

        // Stale manual override (player far away or in another dimension) must NOT block creating a new self-made lock
        assertEquals(ArenaLockManager.QuickLockAction.CREATE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(selfMade, null, overworld, 5000.0, 64.0, 5000.0),
                "Stale manual override outside bounds must allow creating a new Quick-Lock");
        assertEquals(ArenaLockManager.QuickLockAction.CREATE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(selfMade, null, nether, 8.0, 64.0, 8.0),
                "Stale manual override in another dimension must allow creating a new Quick-Lock");
        assertEquals(ArenaLockManager.QuickLockAction.RELEASE_SELF_MADE,
                ArenaLockManager.evaluateQuickLockAction(selfMade, selfMade, overworld, 8.0, 64.0, 8.0),
                "Active self-made lock at player's current position must release on re-click");

        // /scme shape on an auto arena produces a manual lock via withManualLock(true), so clearing it releases immediately
        ArenaZone reshapedOverride = autoArena.withShape(ArenaShape.CIRCLE, 8, 8).withManualLock(true);
        assertTrue(reshapedOverride.manualLock());
        assertFalse(ArenaDetector.shouldRetainManualOrAutoLock(reshapedOverride, null, overworld, 8.0, 64.0, 8.0),
                "Cleared /scme shape override must not be retained as an auto lock");

        // Manual lock retention: stays active inside exit bounds, disappears on exit, and disappears immediately when cleared
        assertTrue(ArenaDetector.shouldRetainManualOrAutoLock(selfMade, selfMade, overworld, 8.0, 64.0, 8.0),
                "Self-made manual lock must stay active while player is inside exit bounds");
        assertFalse(ArenaDetector.shouldRetainManualOrAutoLock(selfMade, selfMade, overworld, 300.0, 64.0, 8.0),
                "Self-made manual lock must disappear once player exits its area");
        assertFalse(ArenaDetector.shouldRetainManualOrAutoLock(selfMade, null, overworld, 8.0, 64.0, 8.0),
                "Cleared self-made manual lock must disappear immediately even while player stands at center");
        assertTrue(ArenaDetector.shouldRetainManualOrAutoLock(autoArena, null, overworld, 8.0, 64.0, 8.0),
                "Automatic arena lock must still be retained when player is inside exit bounds");
    }

    @Test
    @DisplayName("Phase 1: S2CArenaLockSyncPayload safely handles malformed dimension IDs without crashing")
    void testS2CPayloadHandlesInvalidDimensionGracefully() {
        S2CArenaLockSyncPayload malformed = new S2CArenaLockSyncPayload(
                true, "bad_dim_zone", "Bad Dim Zone", "NOT A VALID:::DIMENSION!",
                0, 0, 6, 6, "circle",
                96, 96, 120, 120, 0, 128, 12, false,
                "NONE", "NONE"
        );
        ArenaZone parsed = assertDoesNotThrow(malformed::toArenaZone);
        assertNotNull(parsed);
        assertEquals(ResourceLocation.withDefaultNamespace("overworld"), parsed.dimensionId());
    }

    @Test
    @DisplayName("Phase 2: Zero-allocation ArenaZone containment matches ArenaChunkTrackingView across all shapes & withShape preserves buffer")
    void testZeroAllocationContainmentParityAndWithShapeBuffer() {
        ResourceLocation dim = ResourceLocation.withDefaultNamespace("overworld");
        ArenaZone[] zones = {
                new ArenaZone("c", "Circle", dim, 2, -3, 5, 5, ArenaShape.CIRCLE, 80, 80, 128, 128, 0, 120, 16, false),
                new ArenaZone("s", "Square", dim, 2, -3, 5, 5, ArenaShape.SQUARE, 80, 80, 128, 128, 0, 120, 16, false),
                new ArenaZone("d", "Diamond", dim, 2, -3, 5, 5, ArenaShape.DIAMOND, 80, 80, 128, 128, 0, 120, 16, false),
                new ArenaZone("r", "Rect", dim, 2, -3, 7, 4, ArenaShape.RECTANGLE, 112, 64, 144, 112, 0, 120, 16, false)
        };

        for (ArenaZone zone : zones) {
            ArenaChunkTrackingView view = zone.createTrackingView();
            assertTrue(view.matchesZone(zone), "Tracking view must match its own zone");
            assertFalse(view.matchesZone(null));

            for (int x = -15; x <= 19; x++) {
                for (int z = -20; z <= 14; z++) {
                    assertEquals(view.contains(x, z, true), zone.containsRenderableChunk(x, z),
                            "containsRenderableChunk mismatch for " + zone.shape() + " at (" + x + "," + z + ")");
                    assertEquals(view.contains(x, z, false), zone.containsChunkCylindrical(x, z),
                            "containsChunkCylindrical mismatch for " + zone.shape() + " at (" + x + "," + z + ")");
                }
            }
        }

        // Verify matchesZone returns false on shape/radius/center mismatch
        assertFalse(zones[0].createTrackingView().matchesZone(zones[1]));
        assertFalse(zones[1].createTrackingView().matchesZone(zones[3]));

        // Verify withShape preserves original horizontal exit buffer (48 blocks, not hardcoded 12)
        ArenaZone hydraLike = zones[0]; // enter=80, exit=128 -> buffer=48
        ArenaZone reshapedSquare = hydraLike.withShape(ArenaShape.SQUARE, 8, 8);
        assertEquals(128, reshapedSquare.enterRadiusBlocks());
        assertEquals(128 + 48, reshapedSquare.exitRadiusBlocks(), "withShape must preserve original exit buffer");

        ArenaZone rectSource = zones[3]; // enterX=112, exitX=144 (bufX=32); enterZ=64, exitZ=112 (bufZ=48)
        ArenaZone reshapedRect = rectSource.withShape(ArenaShape.RECTANGLE, 9, 5);
        assertEquals(9 * 16 + 32, reshapedRect.exitRadiusBlocks());
        assertEquals(5 * 16 + 48, reshapedRect.exitRadiusBlocksZ());
    }

    @Test
    @DisplayName("Phase 1 & 3: API arenas survive config reloads, structure box cache is bounded, boss grace isolates dimensions")
    void testApiArenasCacheBoundsAndBossGraceIsolation() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");

        // 1. API arenas survive config reloads and replaceConfigArenas
        ArenaZone apiArena = new ArenaZone("api_test_zone", "API Arena", overworld, 1, 2, 6, 96, 128, false);
        ArenaZone cfgArena = new ArenaZone("cfg_test_zone", "Config Arena", overworld, 10, 20, 6, 96, 128, false);
        try {
            ScmeApi.registerArena(apiArena);
            ArenaDetector.registerConfigArena(cfgArena);
            assertTrue(ScmeApi.getRegisteredArenas().contains(apiArena));
            assertTrue(ScmeApi.getRegisteredArenas().contains(cfgArena));

            ArenaDetector.replaceConfigArenas(List.of());
            ArenaDetector.reloadConfigArenas();
            assertTrue(ScmeApi.getRegisteredArenas().contains(apiArena), "API arena must survive config reload/replace");
            assertFalse(ScmeApi.getRegisteredArenas().contains(cfgArena), "Config arena must be cleared by replaceConfigArenas");
        } finally {
            ScmeApi.unregisterArena("api_test_zone");
            ArenaDetector.unregisterCustomArena("cfg_test_zone");
        }

        // 2. Bounded LRU ACTIVE_STRUCTURE_BOXES
        ArenaDetector.clearStructureBoxCache();
        try {
            int total = ArenaDetector.MAX_CACHED_STRUCTURE_BOXES + 150;
            for (int i = 0; i < total; i++) {
                ArenaDetector.cacheStructureBox("lru_box_" + i, new BoundingBox(i, 0, i, i + 10, 20, i + 10));
            }
            assertEquals(ArenaDetector.MAX_CACHED_STRUCTURE_BOXES, ArenaDetector.getCachedStructureBoxCount(),
                    "Structure box cache must never exceed MAX_CACHED_STRUCTURE_BOXES");
            assertNull(ArenaDetector.getCachedStructureBox("lru_box_0"), "Oldest unaccessed entry should be evicted");
            assertNotNull(ArenaDetector.getCachedStructureBox("lru_box_" + (total - 1)), "Most recent entry must remain cached");

            // Dimension isolation in ACTIVE_STRUCTURE_BOXES: same zoneId in different dimensions must not collide
            BoundingBox owBox = new BoundingBox(0, 60, 0, 32, 90, 32);
            BoundingBox netherBox = new BoundingBox(0, 10, 0, 64, 40, 64);
            ArenaDetector.cacheStructureBox(overworld, "boss_struct:shared:dungeon:0_0", owBox);
            ArenaDetector.cacheStructureBox(nether, "boss_struct:shared:dungeon:0_0", netherBox);
            assertEquals(owBox, ArenaDetector.getCachedStructureBox(overworld, "boss_struct:shared:dungeon:0_0"));
            assertEquals(netherBox, ArenaDetector.getCachedStructureBox(nether, "boss_struct:shared:dungeon:0_0"));
        } finally {
            ArenaDetector.clearStructureBoxCache();
        }

        // 3. Dimension-safe RECENT_BOSS_PRESENCE
        ArenaDetector.clearRecentBossPresence();
        try {
            ArenaDetector.recordBossPresence(overworld, "dim_test_boss_zone", "test:boss");
            assertTrue(ArenaDetector.hasRecentBossPresence(overworld, "dim_test_boss_zone"));
            assertTrue(ArenaDetector.hasRecentBossPresence("dim_test_boss_zone"));
            assertFalse(ArenaDetector.hasRecentBossPresence(nether, "dim_test_boss_zone"),
                    "Boss grace in overworld must not leak into the nether");
        } finally {
            ArenaDetector.clearRecentBossPresence();
        }
    }

    @Test
    @DisplayName("Phase 1: refreshZoneIfConfigChanged computes Auto-Fit directly from cachedBox when shrinking from fixed radius")
    void testRefreshZoneIfConfigChangedAutoFitShrinksFromFixedRadius() {
        String structId = "testmod:autofit_shrink_arena";
        ResourceLocation dim = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation rl = ResourceLocation.parse(structId);
        // Small 40x40 structure centered around block (8, 8) -> chunk (0, 0), maxDist = 20 -> ceil(20/16) = 2 -> clamped to minRadius 3
        BoundingBox smallBox = new BoundingBox(-12, 60, -12, 28, 90, 28);
        String zoneId = "boss_struct:" + structId + ":0_0";

        try {
            // Start with fixed radius 12
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    structId, "Autofit Test", ArenaShape.SQUARE, 2, 16, 0, 12, 20, 12, 12
            ));
            ArenaZone fixedZone = StructureArenaProfiles.createZoneForStructure(dim, rl, smallBox, 3);
            assertEquals(12, fixedZone.chunkRadius());
            assertTrue(fixedZone.enterRadiusBlocks() >= 12 * 16 - 8);

            // User switches slider back to 0 (Auto-Fit)
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    structId, "Autofit Test", ArenaShape.SQUARE, 2, 16, 0, 12, 20, 0, 0
            ));
            ArenaZone autoFitRefreshed = ArenaDetector.refreshZoneIfConfigChanged(fixedZone);
            assertEquals(3, autoFitRefreshed.chunkRadius(),
                    "Switching back to Auto-Fit (0) must shrink radius directly from cachedBox in one step");
            assertEquals(22, autoFitRefreshed.enterRadiusBlocks(),
                    "Enter radius must recalculate from cachedBox (20 + 2 = 22), not remain stuck at fixed 184");
        } finally {
            StructureArenaProfiles.unregister(structId);
            ArenaDetector.clearStructureBoxCache();
        }
    }

    @Test
    @DisplayName("Phase 3: PENDING_MANUAL_RELEASES does not leak stale MANUAL reason onto subsequent locks")
    void testArenaLockManagerPendingManualReleaseDoesNotLeak() {
        UUID playerUuid = UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ArenaZone zone = new ArenaZone("test_zone", "Test", overworld, 0, 0, 5, 80, 112, false);
        try {
            ArenaLockManager.markManualRelease(playerUuid);
            // Applying a fresh lock must clear any stale pending manual release flag
            ArenaLockManager.putActiveLock(playerUuid, zone);
            assertFalse(ArenaLockManager.hasPendingManualRelease(playerUuid),
                    "putActiveLock must clear stale PENDING_MANUAL_RELEASES");

            ArenaLockManager.markManualRelease(playerUuid);
            ArenaLockManager.putManualOverride(playerUuid, zone);
            assertFalse(ArenaLockManager.hasPendingManualRelease(playerUuid),
                    "putManualOverride must clear stale PENDING_MANUAL_RELEASES");
        } finally {
            ArenaLockManager.clearPlayerState(playerUuid);
        }
    }

    @Test
    @DisplayName("Phase 5: Lowercase profile normalization eliminates duplicate keys and parseProfile handles shorthand+border tokens")
    void testStructureProfileNormalizationAndParseProfileEdgeCases() {
        String mixedId = "TestMod:MixedCase_Dungeon";
        try {
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    mixedId, "Mixed Case Dungeon", ArenaShape.CIRCLE, 2, 10, 0, 8, 12, 6, 6
            ));
            long matchingKeys = StructureArenaProfiles.getAllProfiles().keySet().stream()
                    .filter(k -> k.equalsIgnoreCase(mixedId))
                    .count();
            assertEquals(1L, matchingKeys, "PROFILES must not contain duplicate mixed/lowercase keys");
            assertNotNull(StructureArenaProfiles.getProfile("testmod:mixedcase_dungeon"));
            assertNotNull(StructureArenaProfiles.getProfile("TESTMOD:MIXEDCASE_DUNGEON"));
        } finally {
            StructureArenaProfiles.unregister(mixedId);
        }

        // remainingCount == 4: id;shape;radius;style;color;alpha
        StructureArenaProfiles.Profile p4 = StructureArenaProfiles.parseProfile("mymod:arena;circle;8;hybrid;#FF3D00;0.85");
        assertNotNull(p4);
        assertEquals(ArenaShape.CIRCLE, p4.preferredShape());
        assertEquals(8, p4.customChunkRadiusX());
        assertEquals(8, p4.customChunkRadiusZ());
        assertEquals(ArenaBorderStyle.HYBRID, p4.borderStyle());
        assertEquals(0xFF3D00, p4.borderColor());
        assertEquals(0.85f, p4.borderAlpha(), 0.001f);

        // remainingCount == 5 (2 radii + 3 border tokens): id;shape;rx;rz;style;color;alpha
        StructureArenaProfiles.Profile pRectBorder = StructureArenaProfiles.parseProfile("mymod:rect;rectangle;7;4;hex_shield;#00FFAA;0.70");
        assertNotNull(pRectBorder);
        assertEquals(ArenaShape.RECTANGLE, pRectBorder.preferredShape());
        assertEquals(7, pRectBorder.customChunkRadiusX());
        assertEquals(4, pRectBorder.customChunkRadiusZ());
        assertEquals(ArenaBorderStyle.HEX_SHIELD, pRectBorder.borderStyle());
        assertEquals(0x00FFAA, pRectBorder.borderColor());
        assertEquals(0.70f, pRectBorder.borderAlpha(), 0.001f);

        // remainingCount == 6 (5 3D params + single radius): id;name;shape;hEnter;hExit;vEnter;vExit;sky;radius
        StructureArenaProfiles.Profile p6 = StructureArenaProfiles.parseProfile("mymod:six;Six Arena;square;2;16;0;12;20;6");
        assertNotNull(p6);
        assertEquals("Six Arena", p6.friendlyName());
        assertEquals(2, p6.horizontalEnterPaddingBlocks());
        assertEquals(16, p6.horizontalExitBufferBlocks());
        assertEquals(0, p6.verticalEnterPaddingBlocks());
        assertEquals(12, p6.verticalExitBufferBlocks());
        assertEquals(20, p6.extraSkyHeadroomBlocks());
        assertEquals(6, p6.customChunkRadiusX());
        assertEquals(6, p6.customChunkRadiusZ());

        // remainingCount == 3 (0 radii + 3 border tokens): id;shape;style;color;alpha
        StructureArenaProfiles.Profile p3 = StructureArenaProfiles.parseProfile("mymod:auto;circle;pillars;#3399FF;0.65");
        assertNotNull(p3);
        assertEquals(0, p3.customChunkRadiusX());
        assertEquals(ArenaBorderStyle.PILLARS, p3.borderStyle());
        assertEquals(0x3399FF, p3.borderColor());
        assertEquals(0.65f, p3.borderAlpha(), 0.001f);

        // Bare decimal RGB color (> 256) after single radius must NOT corrupt customChunkRadiusZ
        StructureArenaProfiles.Profile pDecimalColor = StructureArenaProfiles.parseProfile("mymod:dec;rectangle;8;16711680");
        assertNotNull(pDecimalColor);
        assertEquals(8, pDecimalColor.customChunkRadiusX());
        assertEquals(8, pDecimalColor.customChunkRadiusZ());
        assertEquals(16711680, pDecimalColor.borderColor());
    }

    @Test
    @DisplayName("Phase 5: Lowered vertical sliders persist across reconcileAllOnLoad and saveCustomArenaStrings updates memory")
    void testConfigPersistencePreservesLoweredVerticalSlidersAndSyncsCustomArenas() throws Exception {
        String yetiId = "block_factorys_bosses:yeti_hideout";
        StructureArenaProfiles.Profile builtInYeti = StructureArenaProfiles.getBuiltInProfile(yetiId);
        assertNotNull(builtInYeti);
        assertTrue(builtInYeti.verticalExitBufferBlocks() > 6 && builtInYeti.extraSkyHeadroomBlocks() > 4);

        Path storageDir = ConfigPersistenceManager.getStorageDirectory();
        Path structFile = storageDir.resolve("user_structures.json");
        Path arenaFile = storageDir.resolve("user_arenas.json");
        String prevStructContent = Files.exists(structFile) ? Files.readString(structFile) : null;
        String prevArenaContent = Files.exists(arenaFile) ? Files.readString(arenaFile) : null;

        try {
            // Save intentionally lowered vertical sliders (vExit=6, sky=4)
            ConfigPersistenceManager.saveStructureProfile(new StructureArenaProfiles.Profile(
                    yetiId, builtInYeti.friendlyName(), builtInYeti.preferredShape(),
                    builtInYeti.horizontalEnterPaddingBlocks(), builtInYeti.horizontalExitBufferBlocks(),
                    0, 6, 4,
                    builtInYeti.customChunkRadiusX(), builtInYeti.customChunkRadiusZ(),
                    builtInYeti.borderStyle(), builtInYeti.borderColor(), builtInYeti.borderAlpha()
            ));

            // Simulate restart: reset to defaults then run reconcileAllOnLoad()
            StructureArenaProfiles.resetToBuiltInDefaults();
            ConfigPersistenceManager.reconcileAllOnLoad();

            StructureArenaProfiles.Profile restored = StructureArenaProfiles.getProfile(yetiId);
            assertNotNull(restored);
            assertEquals(6, restored.verticalExitBufferBlocks(),
                    "Lowered verticalExitBuffer (6) must survive reconcileAllOnLoad without upward clamping");
            assertEquals(4, restored.extraSkyHeadroomBlocks(),
                    "Lowered skyHeadroom (4) must survive reconcileAllOnLoad without upward clamping");

            // Case-insensitive removal works cleanly
            assertTrue(ConfigPersistenceManager.removeStructureProfile("BLOCK_FACTORYS_BOSSES:YETI_HIDEOUT"));
            Map<String, ConfigPersistenceManager.SavedStructure> afterRemove = ConfigPersistenceManager.loadSavedStructuresFromJson();
            assertTrue(afterRemove.keySet().stream().noneMatch(k -> k.equalsIgnoreCase(yetiId)));

            // saveCustomArenaStrings updates ArenaDetector in memory immediately
            ConfigPersistenceManager.saveCustomArenaStrings(List.of(
                    "str_sync_arena;Synced Arena;minecraft:overworld;5;6;7;112;144;square;7"
            ));
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("str_sync_arena")),
                    "saveCustomArenaStrings must immediately sync parsed arenas into ArenaDetector memory");
            ConfigPersistenceManager.saveCustomArenaStrings(List.of());
            assertTrue(ArenaDetector.getCustomArenas().stream().noneMatch(z -> z.id().equals("str_sync_arena")));
        } finally {
            StructureArenaProfiles.resetToBuiltInDefaults();
            ArenaDetector.replaceConfigArenas(List.of());
            if (prevStructContent != null) {
                Files.writeString(structFile, prevStructContent);
            } else {
                Files.deleteIfExists(structFile);
            }
            if (prevArenaContent != null) {
                Files.writeString(arenaFile, prevArenaContent);
            } else {
                Files.deleteIfExists(arenaFile);
            }
        }
    }

    @Test
    @DisplayName("Phase 3 & 5: WaveTransition single-step per tick and common ArenaColorUtil parity")
    void testWaveTransitionAndColorUtil() {
        // WaveTransition steps at most once per game tick
        UUID u = UUID.randomUUID();
        try {
            WaveLoadingController.startTransition(u, 5, 14);
            WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(u);
            assertNotNull(wave);
            assertEquals(8, wave.step(100L));
            assertEquals(8, wave.step(100L), "Calling step twice on the same gameTick must not double-advance");
            assertEquals(11, wave.step(101L));
            assertEquals(14, wave.step(102L));
            assertTrue(wave.isComplete());
        } finally {
            WaveLoadingController.removeTransition(u);
        }

        // Common ArenaColorUtil & ArenaBorderColorHelper parity
        assertEquals(0x3399FF, ArenaColorUtil.parseColor("#3399FF", 0));
        assertEquals(0x3399FF, ArenaBorderColorHelper.parseColor("#3399FF", 0));
        assertEquals("#3399FF", ArenaColorUtil.formatHex(0x3399FF));
        assertEquals("#3399FF", ArenaBorderColorHelper.formatHex(0x3399FF));
    }

    @Test
    @DisplayName("Exit-stutter wave start radius accounts for walk-out offset AND circle cap sagitta error stays tight")
    void testExitWaveWalkOutOverlapAndCircleCapSagittaPrecision() {
        ResourceLocation end = ResourceLocation.withDefaultNamespace("the_end");
        // Large Chaos Island: center (625, 625), R=14, enter=256, exit=288 -> trackR = ceil(288/16)+2 = 20
        ArenaZone chaos = new ArenaZone("chaos_island_10000_10000", "Chaos Island", end, 625, 625, 14, 256, 288, false);
        assertEquals(20, chaos.chunkTrackingRadius());

        // Case 1: Boss defeated at center (625, 625) with player RD=12 -> overlap is 20 >= 12 -> no wave delay needed
        int centerStart = WaveLoadingController.computeEffectiveExitStartRadius(chaos, 625, 625);
        assertEquals(20, centerStart);

        // Case 2: Player walks out horizontally to chunk (643, 625) (18 chunks from center) with player RD=12
        // Only 2 chunks ahead were loaded, so effective start radius clamps to 3 -> smooth wave 3 -> 6 -> 9 -> 12!
        int walkOutStart = WaveLoadingController.computeEffectiveExitStartRadius(chaos, 643, 625);
        assertEquals(3, walkOutStart, "Walking out of a large arena must trigger wave-loading from the outward overlap radius");
        UUID playerUuid = UUID.randomUUID();
        try {
            WaveLoadingController.startTransition(playerUuid, walkOutStart, 12);
            WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(playerUuid);
            assertNotNull(wave, "Walk-out from large arena with RD=12 must start a smooth WaveTransition");
            assertEquals(6, wave.step(10L));
            assertEquals(9, wave.step(11L));
            assertEquals(12, wave.step(12L));
            assertTrue(wave.isComplete());
        } finally {
            WaveLoadingController.removeTransition(playerUuid);
        }

        // Circle cap segment precision across small (32m), medium (160m), large Chaos (288m), and max R=24 (432m) arenas
        double[] radii = { 32.0, 96.0, 160.0, 288.0, 432.0 };
        for (double radius : radii) {
            int segs = ArenaBorderRenderer.computeCircleCapSegments(radius);
            assertEquals(0, segs % 2, "Segment count must be even for paired fan quads");
            assertTrue(segs >= 32 && segs <= 256, "Segment count must stay bounded in [32, 256]");
            double halfAngle = Math.PI / segs;
            double sagitta = radius * (1.0 - Math.cos(halfAngle));
            assertTrue(sagitta <= 0.04,
                    "Circle cap sagitta gap (" + sagitta + ") must stay <= 0.04 blocks for radius " + radius);
        }
    }

    @Test
    @DisplayName("Phase 5: Concurrent saveStructureProfile & reconcileAllOnLoad stress test (zero IO exceptions/corruption)")
    void testConcurrentPersistenceSafety() throws Exception {
        Path storageDir = ConfigPersistenceManager.getStorageDirectory();
        Path structFile = storageDir.resolve("user_structures.json");
        String prevStructContent = Files.exists(structFile) ? Files.readString(structFile) : null;

        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int t = 0; t < 4; t++) {
                final int threadIdx = t;
                tasks.add(() -> {
                    for (int i = 0; i < 10; i++) {
                        String id = "stresstest:arena_" + threadIdx + "_" + (i % 3);
                        ConfigPersistenceManager.saveStructureProfile(new StructureArenaProfiles.Profile(
                                id, "Stress Arena " + threadIdx, ArenaShape.SQUARE, 2, 16, 0, 12, 20, 4 + (i % 3), 4 + (i % 3)
                        ));
                        if (i % 3 == 0) {
                            ConfigPersistenceManager.reconcileAllOnLoad();
                        }
                    }
                    return null;
                });
            }
            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get(); // Must throw zero exceptions
            }
            Map<String, ConfigPersistenceManager.SavedStructure> loaded = ConfigPersistenceManager.loadSavedStructuresFromJson();
            assertNotNull(loaded);
            for (int t = 0; t < 4; t++) {
                for (int k = 0; k < 3; k++) {
                    String id = "stresstest:arena_" + t + "_" + k;
                    assertTrue(loaded.containsKey(id), "Concurrent save lost structure: " + id);
                }
            }
        } finally {
            pool.shutdownNow();
            for (int t = 0; t < 4; t++) {
                for (int k = 0; k < 3; k++) {
                    StructureArenaProfiles.unregister("stresstest:arena_" + t + "_" + k);
                }
            }
            StructureArenaProfiles.resetToBuiltInDefaults();
            if (prevStructContent != null) {
                Files.writeString(structFile, prevStructContent);
            } else {
                Files.deleteIfExists(structFile);
            }
        }
    }

    @Test
    @DisplayName("H1: computeEffectiveExitStartRadius computes exact shape-aware inscribed clearance for all 4 shapes")
    void testShapeAwareExitWaveInscribedClearance() {
        ResourceLocation dim = ResourceLocation.withDefaultNamespace("overworld");

        // Null lock falls back to 3
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(null, 0, 0));

        // 1. RECTANGLE: trackX = ceil(240/16)+2 = 17, trackZ = ceil(80/16)+2 = 7
        ArenaZone rect = new ArenaZone("rect", "Rect", dim, 0, 0, 14, 4, ArenaShape.RECTANGLE, 224, 64, 240, 80, 0, 128, 16, false);
        assertEquals(17, rect.chunkTrackingRadiusX());
        assertEquals(7, rect.chunkTrackingRadiusZ());
        assertEquals(7, WaveLoadingController.computeEffectiveExitStartRadius(rect, 0, 0),
                "Rectangle center unlock must be limited by short Z axis (7), not long X axis (17)");
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(rect, 0, 5),
                "Exiting rectangle short side (dz=5, rz=7 -> 2) must clamp to 3 and trigger wave loading");
        assertEquals(4, WaveLoadingController.computeEffectiveExitStartRadius(rect, 2, 3),
                "Rectangle offset (2,3) -> min(17-2, 7-3) = 4");
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(rect, 15, 0),
                "Exiting rectangle long side (dx=15, rx=17 -> 2) must clamp to 3");

        // 2. SQUARE: trackR = ceil(160/16)+2 = 12
        ArenaZone sq = new ArenaZone("sq", "Square", dim, 10, -5, 9, 9, ArenaShape.SQUARE, 144, 144, 160, 160, 0, 128, 16, false);
        assertEquals(12, sq.chunkTrackingRadiusX());
        assertEquals(12, WaveLoadingController.computeEffectiveExitStartRadius(sq, 10, -5));
        assertEquals(4, WaveLoadingController.computeEffectiveExitStartRadius(sq, 18, -13)); // dx=8, dz=8 -> 12-8=4
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(sq, 20, -5));  // dx=10 -> 2 -> 3

        // 3. CIRCLE: trackR = ceil(288/16)+2 = 20
        ArenaZone circle = new ArenaZone("cir", "Circle", dim, 0, 0, 14, 14, ArenaShape.CIRCLE, 256, 256, 288, 288, 0, 128, 16, false);
        assertEquals(20, circle.chunkTrackingRadiusX());
        assertEquals(20, WaveLoadingController.computeEffectiveExitStartRadius(circle, 0, 0));
        // Diagonal (10, 10): hypot = 14.142 -> ceil = 15 -> 20 - 15 = 5 (NOT 20 - 10 = 10!)
        assertEquals(5, WaveLoadingController.computeEffectiveExitStartRadius(circle, 10, 10));
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(circle, 14, 14));

        // 4. DIAMOND: trackR = ceil(192/16)+2 = 14
        ArenaZone diamond = new ArenaZone("dia", "Diamond", dim, 0, 0, 10, 10, ArenaShape.DIAMOND, 160, 160, 192, 192, 0, 128, 16, false);
        assertEquals(14, diamond.chunkTrackingRadiusX());
        // Center unlock: floor(14 / sqrt(2)) = 9 (NOT 14!)
        assertEquals(9, WaveLoadingController.computeEffectiveExitStartRadius(diamond, 0, 0));
        // Offset (3, 3): floor((14 - 6) / sqrt(2)) = floor(5.656) = 5
        assertEquals(5, WaveLoadingController.computeEffectiveExitStartRadius(diamond, 3, 3));
        // Near perimeter (6, 6): floor((14 - 12) / sqrt(2)) = 1 -> clamped to 3
        assertEquals(3, WaveLoadingController.computeEffectiveExitStartRadius(diamond, 6, 6));

        // Mathematical inclusion invariant against real MC 1.21.1 ChunkTrackingView.of(playerChunk, overlap):
        // whenever overlap > 3, every chunk in ChunkTrackingView.of(playerChunk, r) (outer ring included,
        // matching ChunkTrackingView.difference) MUST already be tracked by the arena (zero chunk load spike on exit).
        ArenaZone diamondOdd13 = new ArenaZone("dia13", "Diamond 13", dim, 0, 0, 9, 9, ArenaShape.DIAMOND, 144, 144, 176, 176, 0, 128, 16, false);
        assertEquals(13, diamondOdd13.chunkTrackingRadiusX());
        ArenaZone diamondEven12 = new ArenaZone("dia12", "Diamond 12", dim, 0, 0, 8, 8, ArenaShape.DIAMOND, 128, 128, 160, 160, 0, 128, 16, false);
        assertEquals(12, diamondEven12.chunkTrackingRadiusX());

        ArenaZone[] allZones = { rect, sq, circle, diamond, diamondOdd13, diamondEven12 };
        int[][] sampleOffsets = { { 0, 0 }, { 1, 1 }, { 2, 3 }, { 3, 3 }, { 5, 4 } };
        for (ArenaZone z : allZones) {
            for (int[] off : sampleOffsets) {
                int px = z.centerChunkX() + off[0];
                int pz = z.centerChunkZ() + off[1];
                int r = WaveLoadingController.computeEffectiveExitStartRadius(z, px, pz);
                if (r > 3) {
                    ChunkTrackingView exitView = ChunkTrackingView.of(new ChunkPos(px, pz), r);
                    for (int x = px - r - 2; x <= px + r + 2; x++) {
                        for (int zCoord = pz - r - 2; zCoord <= pz + r + 2; zCoord++) {
                            int ddx = x - px;
                            int ddz = zCoord - pz;
                            if (ddx * ddx + ddz * ddz <= r * r) {
                                assertTrue(z.containsChunkCylindrical(x, zCoord),
                                        "Chunk (" + x + "," + zCoord + ") within Euclidean r=" + r
                                                + " of " + z.shape() + " must be tracked by arena");
                            }
                            if (exitView.contains(x, zCoord, true)) {
                                assertTrue(z.containsRenderableChunk(x, zCoord),
                                        "Chunk (" + x + "," + zCoord + ") in MC ChunkTrackingView.of(p, r=" + r
                                                + ") for " + z.shape() + "(rx=" + z.chunkTrackingRadiusX()
                                                + ") must already be tracked by arena");
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    @DisplayName("H2: WaveTransition respects exit tick T without jumping +3 and caps/completes on live RD reductions")
    void testWaveTransitionTickTNoJumpAndLiveRdCapping() {
        UUID u = UUID.randomUUID();
        try {
            // Tick-T overload: exit happens on tick 500 -> step(500) must apply startRadius (3), NOT 6
            WaveLoadingController.startTransition(u, 3, 12, 500L);
            WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(u);
            assertNotNull(wave);
            assertEquals(3, wave.step(500L, 12), "Exit tick T must apply startRadius without jumping +3");
            assertEquals(3, wave.step(500L, 12), "Repeated calls on tick T must remain at startRadius");
            assertFalse(wave.isComplete());

            // Tick 501 advances to 6
            assertEquals(6, wave.step(501L, 12));
            assertFalse(wave.isComplete());

            // Mid-wave live RD reduction on SAME tick 501 down to 5 -> immediately caps to 5 and completes
            assertEquals(5, wave.step(501L, 5));
            assertEquals(5, wave.getTargetRadius());
            assertTrue(wave.isComplete(), "Reducing RD at or below current wave radius must complete immediately");

            // Mid-wave live RD reduction while still above current radius (16 -> 8): steps 3 -> 6 -> 8
            WaveLoadingController.startTransition(u, 3, 16, 100L);
            wave = WaveLoadingController.getTransition(u);
            assertNotNull(wave);
            assertEquals(3, wave.step(100L, 16));
            assertEquals(6, wave.step(101L, 8));
            assertFalse(wave.isComplete());
            assertEquals(8, wave.step(102L, 8));
            assertTrue(wave.isComplete());

            // Mid-wave RD dropped to minimum vanilla RD=2 below startRadius=3
            WaveLoadingController.startTransition(u, 3, 12, 200L);
            wave = WaveLoadingController.getTransition(u);
            assertNotNull(wave);
            assertEquals(2, wave.step(200L, 2));
            assertTrue(wave.isComplete());
        } finally {
            WaveLoadingController.removeTransition(u);
        }
    }

    @Test
    @DisplayName("H3: refreshZoneIfConfigChanged preserves unprofiled shapes/underground caps, shrinks fixed radius without cache, and releases cleanly")
    void testRefreshZoneUnprofiledPreservationAndFixedShrinkRelease() {
        ResourceLocation dim = ResourceLocation.withDefaultNamespace("overworld");
        ArenaDetector.clearStructureBoxCache();

        try {
            // 1. Unprofiled elongated underground structure -> inferred RECTANGLE + underground vExit <= 12 + sky = 0
            ResourceLocation deepHallId = ResourceLocation.parse("unprofiled:deep_hall");
            BoundingBox deepHallBox = new BoundingBox(-40, 10, -10, 40, 35, 10); // xSpan=80, zSpan=20 -> diff=60 >= 24 -> RECTANGLE
            ArenaZone deepHall = StructureArenaProfiles.createZoneForStructure(dim, deepHallId, deepHallBox, 3);
            assertEquals(ArenaShape.RECTANGLE, deepHall.shape());
            assertTrue(deepHall.verticalExitBufferBlocks() <= 12, "Underground vExit cap must be <= 12");
            assertEquals(35, deepHall.maxBlockY(), "Underground structure must have 0 sky headroom");

            ArenaDetector.bumpConfigVersion();
            ArenaZone refreshedDeep = ArenaDetector.refreshZoneIfConfigChanged(deepHall);
            assertEquals(ArenaShape.RECTANGLE, refreshedDeep.shape(),
                    "Config refresh must NOT collapse unprofiled RECTANGLE back to SQUARE");
            assertEquals(deepHall.verticalExitBufferBlocks(), refreshedDeep.verticalExitBufferBlocks(),
                    "Config refresh must preserve underground vExit <= 12 cap");
            assertEquals(deepHall.maxBlockY(), refreshedDeep.maxBlockY());

            // Unprofiled CIRCLE and DIAMOND structures also stay intact on refresh
            ResourceLocation colosseumId = ResourceLocation.parse("unprofiled:sky_colosseum");
            ArenaZone colosseum = StructureArenaProfiles.createZoneForStructure(dim, colosseumId, new BoundingBox(-20, 80, -20, 20, 110, 20), 3);
            assertEquals(ArenaShape.CIRCLE, colosseum.shape());
            assertEquals(ArenaShape.CIRCLE, ArenaDetector.refreshZoneIfConfigChanged(colosseum).shape());

            ResourceLocation crystalId = ResourceLocation.parse("unprofiled:crystal_nest");
            ArenaZone crystal = StructureArenaProfiles.createZoneForStructure(dim, crystalId, new BoundingBox(-20, 60, -20, 20, 90, 20), 3);
            assertEquals(ArenaShape.DIAMOND, crystal.shape());
            assertEquals(ArenaShape.DIAMOND, ArenaDetector.refreshZoneIfConfigChanged(crystal).shape());

            // 2. Fixed radius shrinking WITHOUT cachedBox must shrink enter/exit/trackingRadius and normalize Z for non-RECTANGLE
            String fixedId = "testmod:nocache_shrink";
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    fixedId, "NoCache Shrink", ArenaShape.RECTANGLE, 2, 16, 0, 12, 20, 12, 8
            ));
            ArenaZone oldFixed = new ArenaZone(
                    "boss_struct:" + fixedId + ":0_0",
                    "NoCache Shrink",
                    dim,
                    0, 0,
                    12, 8,
                    ArenaShape.RECTANGLE,
                    12 * 16 - 8, 8 * 16 - 8,
                    12 * 16 - 8 + 16, 8 * 16 - 8 + 16,
                    50, 100, 12, false
            );
            ArenaDetector.clearStructureBoxCache(); // Ensure cachedBox == null

            // Shrink to CIRCLE R=5
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    fixedId, "NoCache Shrink", ArenaShape.CIRCLE, 2, 16, 0, 12, 20, 5, 5
            ));
            ArenaZone shrunk = ArenaDetector.refreshZoneIfConfigChanged(oldFixed);
            assertEquals(ArenaShape.CIRCLE, shrunk.shape());
            assertEquals(5, shrunk.chunkRadius());
            assertEquals(5, shrunk.chunkRadiusZ());
            assertEquals(5 * 16 - 8, shrunk.enterRadiusBlocks(),
                    "Shrinking fixed radius without cachedBox must shrink enterRadiusBlocks directly");
            assertEquals(shrunk.enterRadiusBlocks(), shrunk.enterRadiusBlocksZ(),
                    "Non-RECTANGLE shape must normalize enterRadiusBlocksZ to X");
            assertEquals(5 * 16 - 8 + 16, shrunk.exitRadiusBlocks());
            assertEquals(shrunk.exitRadiusBlocks(), shrunk.exitRadiusBlocksZ());
            assertTrue(shrunk.chunkTrackingRadius() < oldFixed.chunkTrackingRadius());

            // 3. refreshRetainedZoneIfConfigChanged releases cleanly if player is outside newly shrunken bounds
            Optional<ArenaZone> outsideResult = ArenaDetector.refreshRetainedZoneIfConfigChanged(oldFixed, 140.0, 64.0, 8.0);
            assertTrue(outsideResult.isEmpty(),
                    "Player outside newly shrunken exit bounds (140 > 88) must release immediately without 1-tick re-lock");
            Optional<ArenaZone> insideResult = ArenaDetector.refreshRetainedZoneIfConfigChanged(oldFixed, 24.0, 64.0, 8.0);
            assertTrue(insideResult.isPresent());
            assertEquals(5, insideResult.get().chunkRadius());
        } finally {
            StructureArenaProfiles.unregister("testmod:nocache_shrink");
            ArenaDetector.clearStructureBoxCache();
        }
    }

    @Test
    @DisplayName("M1 & M3: ArenaLockManager null safety and stale activeLock freshness in Quick-Lock evaluation")
    void testArenaLockManagerNullSafetyAndStaleActiveQuickLock() {
        UUID u = UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");
        ArenaZone autoArena = new ArenaZone("boss_struct:twilightforest:hydra_lair:0_0", "Hydra Lair", overworld, 0, 0, 6, 96, 144, false);

        try {
            // M1: putActiveLock/putManualOverride with null zone removes instead of throwing NPE
            ArenaLockManager.putActiveLock(u, autoArena);
            assertEquals(autoArena, ArenaLockManager.getActiveLock(u));
            assertDoesNotThrow(() -> ArenaLockManager.putActiveLock(u, null));
            assertNull(ArenaLockManager.getActiveLock(u));

            ArenaLockManager.putManualOverride(u, autoArena);
            assertEquals(autoArena, ArenaLockManager.getManualOverride(u));
            assertDoesNotThrow(() -> ArenaLockManager.putManualOverride(u, null));
            assertNull(ArenaLockManager.getManualOverride(u));

            assertDoesNotThrow(() -> ArenaLockManager.setManualOverride(null, null));
            assertDoesNotThrow(() -> ArenaLockManager.clearManualOverride(null));
            assertNull(ArenaLockManager.getActiveLock(null));
            assertNull(ArenaLockManager.getManualOverride(null));
            assertNull(ArenaLockManager.removeActiveLock(null));

            // M3: Stale non-manual activeLock in wrong dimension or outside exit bounds must NOT block Quick-Lock
            assertEquals(ArenaLockManager.QuickLockAction.CREATE_SELF_MADE,
                    ArenaLockManager.evaluateQuickLockAction(null, autoArena, overworld, 5000.0, 64.0, 5000.0),
                    "Stale auto activeLock outside bounds must allow creating a Quick-Lock");
            assertEquals(ArenaLockManager.QuickLockAction.CREATE_SELF_MADE,
                    ArenaLockManager.evaluateQuickLockAction(null, autoArena, nether, 8.0, 64.0, 8.0),
                    "Stale auto activeLock in another dimension must allow creating a Quick-Lock");
            assertEquals(ArenaLockManager.QuickLockAction.BLOCKED_BY_AUTO_ARENA,
                    ArenaLockManager.evaluateQuickLockAction(null, autoArena, overworld, 8.0, 64.0, 8.0),
                    "Live auto activeLock covering player's position must still block Quick-Lock");
        } finally {
            ArenaLockManager.clearPlayerState(u);
        }
    }

    @Test
    @DisplayName("M2: determineReleaseReason evaluates boss presence lazily only for non-manual BOSS_ONLY inside bounds")
    void testDetermineReleaseReasonLazyBossCheck() {
        UUID u = UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");
        ArenaZone bossZone = new ArenaZone("boss_struct:block_factorys_bosses:dragon_tower:0_0", "Dragon Tower", overworld, 0, 0, 6, 96, 128, false);
        ArenaZone manualZone = ArenaLockManager.createQuickLockZone(overworld, 0, 0, 6);
        ArenaZone disabledZone = new ArenaZone("boss_struct:twilightforest:hollow_tree:0_0", "Hollow Tree", overworld, 0, 0, 4, 64, 80, false);

        ArenaActivationMode.Mode prevGlobal = ArenaActivationMode.getGlobalMode();
        try {
            // 1. EXITED_BOUNDS must NOT call boss supplier
            AtomicBoolean called = new AtomicBoolean(false);
            assertEquals("EXITED_BOUNDS", ArenaDetector.determineReleaseReason(
                    u, overworld, 500.0, 64.0, 500.0, bossZone, () -> { called.set(true); return true; }));
            assertFalse(called.get(), "EXITED_BOUNDS must not run boss scan");

            // 2. DIMENSION mismatch must NOT call boss supplier
            assertEquals("DIMENSION", ArenaDetector.determineReleaseReason(
                    u, nether, 8.0, 64.0, 8.0, bossZone, () -> { called.set(true); return true; }));
            assertFalse(called.get(), "DIMENSION release must not run boss scan");

            // 3. MANUAL release must NOT call boss supplier
            ArenaLockManager.markManualRelease(u);
            assertEquals("MANUAL", ArenaDetector.determineReleaseReason(
                    u, overworld, 8.0, 64.0, 8.0, manualZone, () -> { called.set(true); return true; }));
            assertFalse(called.get(), "MANUAL release must not run boss scan");

            // 4. Manual lock inside bounds must NOT call boss supplier even if global mode is BOSS_ONLY
            ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.BOSS_ONLY);
            assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                    u, overworld, 8.0, 64.0, 8.0, manualZone, () -> { called.set(true); return false; }));
            assertFalse(called.get(), "Manual lock release must not run boss scan");

            // 5. DISABLED structure must NOT call boss supplier
            assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                    u, overworld, 8.0, 64.0, 8.0, disabledZone, () -> { called.set(true); return false; }));
            assertFalse(called.get(), "DISABLED structure release must not run boss scan");

            // 6. ALWAYS_ON_ENTER structure must NOT call boss supplier
            ArenaZone alwaysZone = new ArenaZone("boss_struct:cataclysm:burning_arena:0_0", "Burning Arena", overworld, 0, 0, 6, 96, 128, false);
            ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
            assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                    u, overworld, 8.0, 64.0, 8.0, alwaysZone, () -> { called.set(true); return false; }));
            assertFalse(called.get(), "ALWAYS_ON_ENTER release must not run boss scan");

            // 7. Non-manual BOSS_ONLY inside bounds MUST invoke boss supplier -> BOSS_DEFEATED when false
            assertEquals("BOSS_DEFEATED", ArenaDetector.determineReleaseReason(
                    u, overworld, 8.0, 64.0, 8.0, bossZone, () -> { called.set(true); return false; }));
            assertTrue(called.get(), "Non-manual BOSS_ONLY inside bounds must evaluate boss supplier");
        } finally {
            ArenaActivationMode.setGlobalMode(prevGlobal);
            ArenaLockManager.clearPlayerState(u);
        }
    }

    @Test
    @DisplayName("M4, M5 & Low-5: SectionOcclusionGraph view check, parseProfile hExit > 256, corner boss death, and negative-coord floor")
    void testSectionViewRimSafetyParseProfileHighExitAndBossDeathCornerBounds() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");

        // M4: Standing on arena rim with low ViewArea capacity (RD < trackR) must NOT cull chunks under feet
        // and MUST guard against ViewArea modulo wraparound
        ArenaZone largeCircle = new ArenaZone("big", "Big Circle", overworld, 0, 0, 10, 10, ArenaShape.CIRCLE, 144, 144, 160, 160, 0, 128, 16, false);
        assertEquals(12, largeCircle.chunkTrackingRadius());
        // Camera on rim at (9, 0), maxView = 4
        assertTrue(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, 9, 0, 4),
                "Chunk directly under player's feet on arena rim must remain visible when RD < trackR");
        assertTrue(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, 12, 0, 4),
                "Outer arena rim within maxView of camera must remain visible");
        assertTrue(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, 5, 0, 4),
                "Chunk 4 chunks toward center from rim must remain visible");
        assertFalse(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, 0, 0, 4),
                "Arena center 9 chunks from camera must be excluded when maxView=4 to prevent ViewArea modulo wraparound");
        assertFalse(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, 13, 0, 4),
                "Chunk outside arena shape must be excluded even when within maxView of camera");
        // With expanded ViewArea (maxView = 24), opposite rim is visible
        assertTrue(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, -12, 0, 24));
        assertFalse(ClientArenaState.isSectionWithinArenaView(largeCircle, 9, 0, -13, 0, 24));

        // M5: Full 3D profile with hExit > 256 (up to 4096) parses cleanly while decimal RGB > 4096 still parses as borderColor
        StructureArenaProfiles.Profile bigExit = StructureArenaProfiles.parseProfile(
                "mymod:mega_arena;Mega Arena;circle;16;320;8;32;64;10;10;hybrid;#FF3D00;0.85"
        );
        assertNotNull(bigExit);
        assertEquals(16, bigExit.horizontalEnterPaddingBlocks());
        assertEquals(320, bigExit.horizontalExitBufferBlocks());
        assertEquals(8, bigExit.verticalEnterPaddingBlocks());
        assertEquals(32, bigExit.verticalExitBufferBlocks());
        assertEquals(64, bigExit.extraSkyHeadroomBlocks());
        assertEquals(10, bigExit.customChunkRadiusX());
        assertEquals(10, bigExit.customChunkRadiusZ());
        assertEquals(ArenaBorderStyle.HYBRID, bigExit.borderStyle());
        assertEquals(0xFF3D00, bigExit.borderColor());
        assertEquals(0.85f, bigExit.borderAlpha(), 0.001f);

        StructureArenaProfiles.Profile greenDecimal = StructureArenaProfiles.parseProfile("mymod:green;square;6;65280");
        assertNotNull(greenDecimal);
        assertEquals(6, greenDecimal.customChunkRadiusX());
        assertEquals(6, greenDecimal.customChunkRadiusZ());
        assertEquals(65280, greenDecimal.borderColor());

        // Low-5a: Boss death in corner of large SQUARE arena (Euclidean 226.3m > 192m, axis-aligned 160m <= 192m)
        ArenaZone largeSquare = new ArenaZone("sq_boss", "Square Boss", overworld, 0, 0, 10, 10, ArenaShape.SQUARE, 144, 144, 160, 160, 0, 128, 16, false);
        assertTrue(ArenaDetector.isBossDeathWithinLockBounds(largeSquare, 8 + 160, 64, 8 + 160),
                "Corner boss death in large SQUARE arena must match axis-aligned bounds");
        assertFalse(ArenaDetector.isBossDeathWithinLockBounds(largeSquare, 8 + 200, 64, 8 + 160),
                "Boss death beyond exitRadius + 32 on X axis must not match");
        assertFalse(ArenaDetector.isBossDeathWithinLockBounds(largeSquare, 8 + 160, 200, 8 + 160),
                "Boss death beyond vertical exit + 16 must not match");

            // Low-5b: invalidateBossPresenceNear uses floor posToSectionCoord for negative coordinates
            ArenaDetector.clearRecentBossPresence();
            try {
                String negZoneKey = "boss_struct:testmod:crypt:-33_-33";
                ArenaDetector.recordBossPresence(overworld, negZoneKey, "testmod:boss");
                assertTrue(ArenaDetector.hasRecentBossPresence(overworld, negZoneKey));
                // At (-0.5, 64, -0.5), floor section coord is (-1, -1) -> distance to (-33, -33) is 32 <= 32 -> invalidated!
                // (Truncation via (int)-0.5 would give chunk 0, distance 33 > 32, failing to invalidate.)
                ArenaDetector.invalidateBossPresenceNear(overworld, -0.5, 64.0, -0.5);
                assertFalse(ArenaDetector.hasRecentBossPresence(overworld, negZoneKey),
                        "Negative-coordinate boss death at -0.5 must floor to chunk -1 and invalidate chunk -33 grace");

                // Low-5c: invalidateBossPresenceNear matches isBossDeathWithinLockBounds (+32/+16 margin) for custom arenas
                ArenaZone customBossArena = new ArenaZone("custom_boss_margin", "Custom Boss", overworld, 0, 0, 5, 80, 112, false);
                ScmeApi.registerArena(customBossArena);
                try {
                    ArenaDetector.recordBossPresence(overworld, "custom_boss_margin", "testmod:boss");
                    assertTrue(ArenaDetector.hasRecentBossPresence(overworld, "custom_boss_margin"));
                    // Boss dies at x = 8 + 125 (outside exit=112, inside exit+32=144)
                    assertTrue(ArenaDetector.isBossDeathWithinLockBounds(customBossArena, 8 + 125, 64, 8));
                    ArenaDetector.invalidateBossPresenceNear(overworld, 8 + 125, 64, 8);
                    assertFalse(ArenaDetector.hasRecentBossPresence(overworld, "custom_boss_margin"),
                            "Boss death in custom arena's +32 outer margin must invalidate grace presence immediately");
                } finally {
                    ScmeApi.unregisterArena("custom_boss_margin");
                }
            } finally {
                ArenaDetector.clearRecentBossPresence();
            }
    }

    @Test
    @DisplayName("Review hardening: shrink-release EXITED_BOUNDS lazy boss skip, full null-safety, mixed-case profile refresh, and negative maxView")
    void testReviewHardeningRegressions() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        UUID u = UUID.randomUUID();

        // 1. H3.3 + M2: Shrinking a BOSS_ONLY zone past player reports EXITED_BOUNDS WITHOUT invoking boss scan
        String shrinkBossId = "testmod:shrink_boss_arena";
        ArenaZone oldBossLock = new ArenaZone(
                "boss_struct:" + shrinkBossId + ":0_0",
                "Shrink Boss Arena",
                overworld,
                0, 0,
                12, 12,
                ArenaShape.CIRCLE,
                12 * 16 - 8, 12 * 16 - 8,
                12 * 16 - 8 + 16, 12 * 16 - 8 + 16,
                50, 100, 12, false
        );
        ArenaActivationMode.Mode prevGlobal = ArenaActivationMode.getGlobalMode();
        try {
            ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.BOSS_ONLY);
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    shrinkBossId, "Shrink Boss Arena", ArenaShape.CIRCLE, 2, 16, 0, 12, 20, 5, 5
            ));
            AtomicBoolean bossScanned = new AtomicBoolean(false);
            // Player at dist=140 is inside oldBossLock (exit=200) but outside shrunk profile (exit=88)
            String reason = ArenaDetector.determineReleaseReason(
                    u, overworld, 148.0, 64.0, 8.0, oldBossLock, () -> {
                        bossScanned.set(true);
                        return true;
                    }
            );
            assertEquals("EXITED_BOUNDS", reason,
                    "Shrink-release past player must report EXITED_BOUNDS rather than MODE_DENIED/BOSS_DEFEATED");
            assertFalse(bossScanned.get(),
                    "Shrink-release past player must skip eager boss entity scan");
        } finally {
            ArenaActivationMode.setGlobalMode(prevGlobal);
            StructureArenaProfiles.unregister(shrinkBossId);
            ArenaDetector.clearStructureBoxCache();
        }

        // 2. Complete M1 null-safety across ArenaLockManager, WaveLoadingController, and ArenaLockCommand
        assertDoesNotThrow(() -> ArenaLockManager.markManualRelease(null));
        assertFalse(ArenaLockManager.hasPendingManualRelease(null));
        assertDoesNotThrow(() -> ArenaLockManager.clearManualOverrideSilent(null));
        assertDoesNotThrow(() -> ArenaLockManager.clearPlayerState(null));
        assertFalse(ArenaLockManager.toggleQuickLockAtPlayer(null, 8));

        assertDoesNotThrow(() -> WaveLoadingController.startTransition(null, 3, 12));
        assertDoesNotThrow(() -> WaveLoadingController.startTransition(null, 3, 12, 100L));
        assertNull(WaveLoadingController.getTransition(null));
        assertDoesNotThrow(() -> WaveLoadingController.removeTransition(null));

        assertFalse(ArenaLockCommand.hasOperatorOrOwnerPermission(null));

        // 3. Mixed-case explicit profile lookup in refreshZoneIfConfigChanged without cachedBox
        String mixedId = "TestMod:MixedCase_Refresh";
        try {
            StructureArenaProfiles.register(new StructureArenaProfiles.Profile(
                    mixedId, "Mixed Case Refresh", ArenaShape.SQUARE, 2, 48, 0, 20, 12, 6, 6
            ));
            ArenaZone zone = new ArenaZone(
                    "boss_struct:" + mixedId + ":0_0",
                    "Mixed Case Refresh",
                    overworld,
                    0, 0,
                    10, 10,
                    ArenaShape.SQUARE,
                    152, 152,
                    168, 168,
                    50, 100, 12, false
            );
            ArenaZone refreshed = ArenaDetector.refreshZoneIfConfigChanged(zone);
            assertEquals(6, refreshed.chunkRadius());
            assertEquals(6 * 16 - 8 + 48, refreshed.exitRadiusBlocks(),
                    "Mixed-case explicit profile must retain its explicit hExit=48");
            assertEquals(20, refreshed.verticalExitBufferBlocks(),
                    "Mixed-case explicit profile must retain its explicit vExit=20");
        } finally {
            StructureArenaProfiles.unregister(mixedId);
            ArenaDetector.clearStructureBoxCache();
        }

        // 4. ClientArenaState defensive bounds and headless tick safety
        ArenaZone circle = new ArenaZone("c", "C", overworld, 0, 0, 6, 6, ArenaShape.CIRCLE, 96, 96, 112, 112, 0, 128, 16, false);
        assertFalse(ClientArenaState.isSectionWithinArenaView(null, 0, 0, 0, 0, 4));
        assertFalse(ClientArenaState.isSectionWithinArenaView(circle, 0, 0, 0, 0, -1));
        assertDoesNotThrow(ClientArenaState::onClientTick);
    }

    @Test
    @DisplayName("Defect 1: WaveChunkTrackingView retains oldArenaView ∩ targetView with 0 dropped-then-resent chunks across all 4 shapes")
    void testWaveChunkTrackingViewRetainsOverlapZeroDropReaddAllShapes() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation end = ResourceLocation.withDefaultNamespace("the_end");

        record ExitScenario(String label, ArenaZone zone, ChunkPos exitChunk, int targetRadius, int expectedStartRadius) {}
        List<ExitScenario> scenarios = List.of(
                // CIRCLE: Chaos Island horizontal & diagonal walk-out
                new ExitScenario("CIRCLE horizontal walk-out",
                        new ArenaZone("chaos", "Chaos Island", end, 625, 625, 14, 14, ArenaShape.CIRCLE, 256, 256, 288, 288, 0, 256, 16, false),
                        new ChunkPos(643, 625), 12, 3),
                new ExitScenario("CIRCLE diagonal walk-out",
                        new ArenaZone("chaos_diag", "Chaos Diag", end, 0, 0, 14, 14, ArenaShape.CIRCLE, 256, 256, 288, 288, 0, 256, 16, false),
                        new ChunkPos(14, 14), 12, 3),
                // SQUARE: large square horizontal walk-out
                new ExitScenario("SQUARE horizontal walk-out",
                        new ArenaZone("sq_big", "Square Big", overworld, 0, 0, 10, 10, ArenaShape.SQUARE, 160, 160, 192, 192, 0, 128, 16, false),
                        new ChunkPos(12, 0), 12, 3),
                // DIAMOND: both center unlock (tips extend past inscribed circle!) and perimeter walk-out
                new ExitScenario("DIAMOND center unlock",
                        new ArenaZone("dia_center", "Diamond Center", overworld, 0, 0, 10, 10, ArenaShape.DIAMOND, 160, 160, 192, 192, 0, 128, 16, false),
                        new ChunkPos(0, 0), 12, 9),
                new ExitScenario("DIAMOND walk-out",
                        new ArenaZone("dia_walk", "Diamond Walk", overworld, 0, 0, 10, 10, ArenaShape.DIAMOND, 160, 160, 192, 192, 0, 128, 16, false),
                        new ChunkPos(12, 0), 12, 3),
                // RECTANGLE: center unlock (long X-axis extends past short Z-axis!), short-side walk-out, and long-side walk-out
                new ExitScenario("RECTANGLE center unlock",
                        new ArenaZone("rect_center", "Rect Center", overworld, 0, 0, 14, 4, ArenaShape.RECTANGLE, 224, 64, 240, 80, 0, 128, 16, false),
                        new ChunkPos(0, 0), 12, 7),
                new ExitScenario("RECTANGLE short-side walk-out",
                        new ArenaZone("rect_short", "Rect Short", overworld, 0, 0, 14, 4, ArenaShape.RECTANGLE, 224, 64, 240, 80, 0, 128, 16, false),
                        new ChunkPos(0, 5), 12, 3),
                new ExitScenario("RECTANGLE long-side walk-out",
                        new ArenaZone("rect_long", "Rect Long", overworld, 0, 0, 14, 4, ArenaShape.RECTANGLE, 224, 64, 240, 80, 0, 128, 16, false),
                        new ChunkPos(15, 0), 12, 3)
        );

        UUID playerUuid = UUID.randomUUID();
        try {
            for (ExitScenario sc : scenarios) {
                ArenaChunkTrackingView oldArenaView = sc.zone().createTrackingView();
                ChunkTrackingView targetView = ChunkTrackingView.of(sc.exitChunk(), sc.targetRadius());

                Set<ChunkPos> oldArenaChunks = new HashSet<>();
                oldArenaView.forEach(oldArenaChunks::add);
                Set<ChunkPos> targetChunks = new HashSet<>();
                targetView.forEach(targetChunks::add);

                // Compute oldArenaView ∩ targetView (already loaded chunks that must stay loaded!)
                Set<ChunkPos> overlapChunks = new HashSet<>(oldArenaChunks);
                overlapChunks.retainAll(targetChunks);
                assertFalse(overlapChunks.isEmpty(), sc.label() + ": overlap must be non-empty");

                int startRadius = WaveLoadingController.computeEffectiveExitStartRadius(sc.zone(), sc.exitChunk().x, sc.exitChunk().z);
                assertEquals(sc.expectedStartRadius(), startRadius, sc.label() + ": unexpected startRadius");

                WaveLoadingController.startTransition(playerUuid, startRadius, sc.targetRadius(), 100L, oldArenaView);
                WaveLoadingController.WaveTransition wave = WaveLoadingController.getTransition(playerUuid);
                assertNotNull(wave, sc.label() + ": wave transition must be created");
                assertEquals(oldArenaView, wave.getRetainedArenaView());

                Set<ChunkPos> loaded = new HashSet<>(oldArenaChunks);
                Set<ChunkPos> everDropped = new HashSet<>();
                int droppedThenResent = 0;
                List<Integer> newChunksPerTick = new ArrayList<>();

                ChunkTrackingView currentView = oldArenaView;
                long tick = 100L;
                int guard = 0;
                while (true) {
                    int prevRadius = wave.getCurrentRadius();
                    int steppedRadius = wave.step(tick, sc.targetRadius());
                    if (tick > 100L) {
                        assertEquals(Math.min(sc.targetRadius(), prevRadius + 3), steppedRadius,
                                sc.label() + ": radius must ramp by +3/tick");
                    } else {
                        assertEquals(startRadius, steppedRadius, sc.label() + ": tick T must stay at startRadius");
                    }

                    ChunkTrackingView nextView = wave.createTrackingView(sc.exitChunk());
                    if (!wave.isComplete()) {
                        assertInstanceOf(WaveChunkTrackingView.class, nextView,
                                sc.label() + ": intermediate wave step must use WaveChunkTrackingView");
                        WaveChunkTrackingView waveView = (WaveChunkTrackingView) nextView;
                        // Verify exact WaveChunkTrackingView.contains formula for both includeOuterRing values
                        for (int x = sc.exitChunk().x - sc.targetRadius() - 2; x <= sc.exitChunk().x + sc.targetRadius() + 2; x++) {
                            for (int z = sc.exitChunk().z - sc.targetRadius() - 2; z <= sc.exitChunk().z + sc.targetRadius() + 2; z++) {
                                for (boolean outer : new boolean[]{false, true}) {
                                    boolean expected = ChunkTrackingView.isWithinDistance(
                                            sc.exitChunk().x, sc.exitChunk().z, steppedRadius, x, z, outer)
                                            || (oldArenaView.contains(x, z, outer)
                                            && ChunkTrackingView.isWithinDistance(
                                            sc.exitChunk().x, sc.exitChunk().z, sc.targetRadius(), x, z, outer));
                                    assertEquals(expected, waveView.contains(x, z, outer),
                                            sc.label() + ": contains mismatch at (" + x + "," + z + ") outer=" + outer);
                                }
                            }
                        }
                    } else {
                        assertInstanceOf(ChunkTrackingView.Positioned.class, nextView,
                                sc.label() + ": completed wave must emit vanilla Positioned view");
                        assertEquals(targetView, nextView);
                    }

                    List<ChunkPos> added = new ArrayList<>();
                    List<ChunkPos> removed = new ArrayList<>();
                    WaveChunkTrackingView.difference(currentView, nextView, added::add, removed::add);

                    for (ChunkPos r : removed) {
                        assertTrue(loaded.remove(r), sc.label() + ": removed chunk that was not loaded: " + r);
                        assertFalse(overlapChunks.contains(r),
                                sc.label() + ": overlap chunk in oldArenaView ∩ targetView was dropped on tick " + tick + ": " + r);
                        everDropped.add(r);
                    }
                    for (ChunkPos a : added) {
                        assertTrue(loaded.add(a), sc.label() + ": added chunk that was already loaded: " + a);
                        if (everDropped.contains(a)) {
                            droppedThenResent++;
                        }
                    }
                    newChunksPerTick.add(added.size());

                    // Exact set parity between tracked loaded chunks and nextView.forEach
                    Set<ChunkPos> expectedNext = new HashSet<>();
                    nextView.forEach(expectedNext::add);
                    assertEquals(expectedNext, loaded, sc.label() + ": loaded set diverged from view on tick " + tick);

                    currentView = nextView;
                    if (wave.isComplete()) {
                        WaveLoadingController.removeTransition(playerUuid);
                        break;
                    }
                    tick++;
                    assertTrue(++guard < 20, sc.label() + ": wave failed to converge");
                }

                assertEquals(0, droppedThenResent, sc.label() + ": droppedThenResent must be strictly 0");
                assertEquals(targetChunks, loaded, sc.label() + ": final loaded chunks must equal exact targetView");

                // Verify new chunks outside oldArenaView ramped across multiple ticks (not all in 1 tick)
                Set<ChunkPos> allNewOutsideArena = new HashSet<>(targetChunks);
                allNewOutsideArena.removeAll(oldArenaChunks);
                int totalAdded = newChunksPerTick.stream().mapToInt(Integer::intValue).sum();
                assertEquals(allNewOutsideArena.size(), totalAdded,
                        sc.label() + ": total added chunks must equal exact targetView \\ oldArenaView");
                if (sc.targetRadius() - startRadius >= 6) {
                    long ticksWithAdds = newChunksPerTick.stream().filter(c -> c > 0).count();
                    assertTrue(ticksWithAdds >= 2,
                            sc.label() + ": new chunks must ramp gradually across multiple ticks, got " + newChunksPerTick);
                }

                // Explicitly verify WaveChunkTrackingView(center, target, target, retained) == Positioned(center, target) (0 diff)
                WaveChunkTrackingView completedWaveView = new WaveChunkTrackingView(
                        sc.exitChunk(), sc.targetRadius(), sc.targetRadius(), oldArenaView);
                List<ChunkPos> finalDiffAdded = new ArrayList<>();
                List<ChunkPos> finalDiffRemoved = new ArrayList<>();
                WaveChunkTrackingView.difference(completedWaveView, targetView, finalDiffAdded::add, finalDiffRemoved::add);
                assertTrue(finalDiffAdded.isEmpty(), sc.label() + ": completed WaveChunkTrackingView -> Positioned must add 0 chunks");
                assertTrue(finalDiffRemoved.isEmpty(), sc.label() + ": completed WaveChunkTrackingView -> Positioned must remove 0 chunks");
            }

            // Edge cases: disjoint teleport mid-wave, EMPTY transition, mid-wave RD increase/decrease, and null retained view
            ArenaZone sq = new ArenaZone("sq_edge", "Square Edge", overworld, 0, 0, 8, 8, ArenaShape.SQUARE, 128, 128, 144, 144, 0, 128, 16, false);
            ArenaChunkTrackingView sqView = sq.createTrackingView();
            WaveChunkTrackingView waveAtOrigin = new WaveChunkTrackingView(new ChunkPos(10, 0), 3, 12, sqView);
            ChunkTrackingView farTeleport = ChunkTrackingView.of(new ChunkPos(500, 500), 8);

            Set<ChunkPos> waveSet = new HashSet<>();
            waveAtOrigin.forEach(waveSet::add);
            Set<ChunkPos> farSet = new HashSet<>();
            farTeleport.forEach(farSet::add);

            Set<ChunkPos> tpAdded = new HashSet<>();
            Set<ChunkPos> tpRemoved = new HashSet<>();
            WaveChunkTrackingView.difference(waveAtOrigin, farTeleport, tpAdded::add, tpRemoved::add);
            assertEquals(waveSet, tpRemoved, "Disjoint teleport must cleanly remove every chunk in WaveChunkTrackingView");
            assertEquals(farSet, tpAdded, "Disjoint teleport must cleanly add every chunk in destination view");

            // WaveChunkTrackingView -> EMPTY drops every chunk cleanly
            Set<ChunkPos> emptyAdded = new HashSet<>();
            Set<ChunkPos> emptyRemoved = new HashSet<>();
            WaveChunkTrackingView.difference(waveAtOrigin, ChunkTrackingView.EMPTY, emptyAdded::add, emptyRemoved::add);
            assertTrue(emptyAdded.isEmpty());
            assertEquals(waveSet, emptyRemoved);

            // Mid-wave RD increase (12 -> 16) does NOT snap already-dropped arena chunks back all at once
            WaveLoadingController.startTransition(playerUuid, 3, 12, 50L, sqView);
            WaveLoadingController.WaveTransition rdGrowWave = WaveLoadingController.getTransition(playerUuid);
            assertNotNull(rdGrowWave);
            rdGrowWave.step(50L, 12);
            ChunkTrackingView t0View = rdGrowWave.createTrackingView(new ChunkPos(10, 0));
            rdGrowWave.step(51L, 16);
            WaveChunkTrackingView t1View = (WaveChunkTrackingView) rdGrowWave.createTrackingView(new ChunkPos(10, 0));
            assertEquals(12, t1View.targetRadius(), "Retained radius cap must not expand beyond initial tick-T targetRadius");
            assertEquals(6, t1View.currentRadius());
            assertNotEquals(t0View, t1View);

            // Null retainedArenaView degrades safely to vanilla Positioned
            WaveChunkTrackingView nullRetained = new WaveChunkTrackingView(new ChunkPos(0, 0), 4, 12, null);
            List<ChunkPos> nrAdded = new ArrayList<>();
            List<ChunkPos> nrRemoved = new ArrayList<>();
            WaveChunkTrackingView.difference(nullRetained, ChunkTrackingView.of(new ChunkPos(0, 0), 4), nrAdded::add, nrRemoved::add);
            assertTrue(nrAdded.isEmpty() && nrRemoved.isEmpty());

            // Mid-wave player movement: player continues walking +1 chunk outward each tick during exit wave
            ArenaZone chaosMove = new ArenaZone("chaos_move", "Chaos Move", end, 0, 0, 14, 14, ArenaShape.CIRCLE, 256, 256, 288, 288, 0, 256, 16, false);
            ArenaChunkTrackingView chaosView = chaosMove.createTrackingView();
            Set<ChunkPos> moveLoaded = new HashSet<>();
            chaosView.forEach(moveLoaded::add);
            ChunkPos[] walkPath = { new ChunkPos(18, 0), new ChunkPos(19, 0), new ChunkPos(20, 0), new ChunkPos(21, 0) };
            // Chunks inside oldArenaView that remain inside EVERY moving Positioned(walkPath[t], 12) must never drop!
            Set<ChunkPos> alwaysInWindow = new HashSet<>(moveLoaded);
            for (ChunkPos p : walkPath) {
                Set<ChunkPos> stepTarget = new HashSet<>();
                ChunkTrackingView.of(p, 12).forEach(stepTarget::add);
                alwaysInWindow.retainAll(stepTarget);
            }
            assertFalse(alwaysInWindow.isEmpty());

            WaveLoadingController.startTransition(playerUuid, 3, 12, 300L, chaosView);
            WaveLoadingController.WaveTransition moveWave = WaveLoadingController.getTransition(playerUuid);
            assertNotNull(moveWave);
            ChunkTrackingView prevMoveView = chaosView;
            Set<ChunkPos> moveDropped = new HashSet<>();
            int moveDroppedThenResent = 0;
            for (int step = 0; step < walkPath.length; step++) {
                moveWave.step(300L + step, 12);
                ChunkTrackingView nextMoveView = moveWave.createTrackingView(walkPath[step]);
                List<ChunkPos> added = new ArrayList<>();
                List<ChunkPos> removed = new ArrayList<>();
                WaveChunkTrackingView.difference(prevMoveView, nextMoveView, added::add, removed::add);
                for (ChunkPos r : removed) {
                    assertTrue(moveLoaded.remove(r));
                    assertFalse(alwaysInWindow.contains(r), "Moving exit wave must never drop chunk in persistent overlap: " + r);
                    moveDropped.add(r);
                }
                for (ChunkPos a : added) {
                    assertTrue(moveLoaded.add(a));
                    if (moveDropped.contains(a)) {
                        moveDroppedThenResent++;
                    }
                }
                Set<ChunkPos> expectedStep = new HashSet<>();
                nextMoveView.forEach(expectedStep::add);
                assertEquals(expectedStep, moveLoaded);
                prevMoveView = nextMoveView;
            }
            assertTrue(moveWave.isComplete());
            assertEquals(0, moveDroppedThenResent, "Outward walk during exit wave must have 0 dropped-then-resent chunks");
        } finally {
            WaveLoadingController.removeTransition(playerUuid);
        }
    }

    @Test
    @DisplayName("Defect 2: SCME clients skip ClientboundSetChunkCacheRadiusPacket, vanilla clients restore serverViewDistance, and ClientChunkCache never shrinks below server base")
    void testDedicatedServerCacheRadiusPolicyAndClientRingBuffer() {
        ResourceLocation end = ResourceLocation.withDefaultNamespace("the_end");
        ArenaZone chaos = new ArenaZone("chaos", "Chaos Island", end, 625, 625, 14, 256, 288, false); // trackR = 20
        ArenaZone small = new ArenaZone("small", "Small Arena", end, 0, 0, 3, 48, 64, false); // trackR = 6
        assertEquals(20, chaos.chunkTrackingRadius());
        assertEquals(6, small.chunkTrackingRadius());

        // Server packet gating: SCME clients must NEVER receive inflated ClientboundSetChunkCacheRadiusPacket
        assertFalse(ModNetwork.shouldSendCacheRadiusPacket(true),
                "SCME clients must not receive ClientboundSetChunkCacheRadiusPacket (avoids Options.serverRenderDistance reload freeze)");
        assertTrue(ModNetwork.shouldSendCacheRadiusPacket(false),
                "Vanilla (non-SCME) clients must still receive ClientboundSetChunkCacheRadiusPacket");
        assertFalse(ModNetwork.isScmeClient(null));

        // Vanilla client cache-radius computation: expands on enter, restores serverViewDistance on exit/portal/death
        assertEquals(20, ModNetwork.computeVanillaClientCacheRadius(10, chaos));
        assertEquals(10, ModNetwork.computeVanillaClientCacheRadius(10, small));
        assertEquals(10, ModNetwork.computeVanillaClientCacheRadius(10, null),
                "Unlock / portal / death must restore exact serverViewDistance for vanilla clients");
        assertEquals(2, ModNetwork.computeVanillaClientCacheRadius(0, null));

        // ClientChunkCache ring-buffer calculation (SCME clients)
        // 1. Dedicated server (view-distance=10, client RD=16 -> effectiveRd=10) entering Chaos (trackR=20)
        assertEquals(20, ClientArenaState.computeClientChunkCacheRadius(20, 10, 10, chaos, false));
        // 2. Dedicated server (view-distance=10, client RD=6 -> effectiveRd=6) entering small arena (trackR=6):
        //    must NOT shrink below server baseline 10!
        assertEquals(10, ClientArenaState.computeClientChunkCacheRadius(6, 10, 6, small, false),
                "Entering a small arena must never shrink ClientChunkCache below server base radius");
        // 3. Dedicated server (view-distance=10, client RD=6 -> effectiveRd=6) 16 ticks after unlock:
        //    must restore to server baseline 10 so raising client RD later won't drop chunks
        assertEquals(10, ClientArenaState.computeClientChunkCacheRadius(6, 10, 6, null, false),
                "Post-unlock resize must preserve server baseline radius (10) even when client RD is lower (6)");
        // 4. Singleplayer (client RD=12 -> serverBase=12), enters Chaos (20), lowers RD slider to 4 while locked, then exits
        assertEquals(20, ClientArenaState.computeClientChunkCacheRadius(4, 4, 4, chaos, false),
                "Lowering RD slider while locked must keep ClientChunkCache expanded to arena tracking radius");
        assertEquals(4, ClientArenaState.computeClientChunkCacheRadius(4, 4, 4, null, false),
                "Post-unlock in singleplayer with lowered RD=4 must shrink back to 4");
        // 5. Server view-distance < arena trackR <= effectiveRd (e.g. serverBase=8, trackR=10, effectiveRd=12)
        ArenaZone mid = new ArenaZone("mid", "Mid Arena", end, 0, 0, 8, 112, 128, false); // trackR = ceil(128/16)+2 = 10
        assertEquals(10, mid.chunkTrackingRadius());
        assertEquals(12, ClientArenaState.computeClientChunkCacheRadius(10, 8, 12, mid, false));
    }

    @Test
    @DisplayName("Defect 3: Cross-dimension level switch clears in-flight unlock transition (lastUnlockedZone)")
    void testCrossDimensionUnlockTransitionClearedOnLevelChange() {
        ResourceLocation end = ResourceLocation.withDefaultNamespace("the_end");
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ArenaZone endZone = new ArenaZone("end_main_island", "Main End Island", end, 0, 0, 10, 160, 192, false);

        ClientArenaState.resetToDefaults();
        try {
            // Enter and unlock End Island -> starts 16-tick unlock transition
            ClientArenaState.setActiveZone(endZone);
            assertTrue(ClientArenaState.isActive());
            ClientArenaState.setActiveZone(null);
            assertFalse(ClientArenaState.isActive());
            assertTrue(ClientArenaState.isUnlockTransitionActive(),
                    "Unlocking an arena must activate the 16-tick unlock transition");
            assertEquals(endZone, ClientArenaState.getLastUnlockedZone());
            assertEquals(ClientArenaState.UNLOCK_TRANSITION_DURATION, ClientArenaState.getUnlockTransitionTicks());

            // Staying in the same dimension preserves the unlock transition
            ClientArenaState.clearIfDimensionMismatch(end);
            assertTrue(ClientArenaState.isUnlockTransitionActive(),
                    "Same-dimension level refresh must preserve active unlock transition");
            assertEquals(endZone, ClientArenaState.getLastUnlockedZone());

            // Switching to Overworld mid-transition MUST clear lastUnlockedZone & unlockTransitionTicks
            ClientArenaState.clearIfDimensionMismatch(overworld);
            assertFalse(ClientArenaState.isUnlockTransitionActive(),
                    "Switching dimensions mid-unlock transition must clear stale unlock transition");
            assertNull(ClientArenaState.getLastUnlockedZone());
            assertEquals(0, ClientArenaState.getUnlockTransitionTicks());

            // Active lock is also cleared on dimension mismatch and null level unload
            ClientArenaState.setActiveZone(endZone);
            ClientArenaState.clearIfDimensionMismatch(overworld);
            assertNull(ClientArenaState.getActiveZone());

            ClientArenaState.setActiveZone(endZone);
            ClientArenaState.setActiveZone(null);
            assertTrue(ClientArenaState.isUnlockTransitionActive());
            ClientArenaState.clearIfDimensionMismatch(null);
            assertFalse(ClientArenaState.isUnlockTransitionActive());
            assertNull(ClientArenaState.getLastUnlockedZone());
        } finally {
            ClientArenaState.resetToDefaults();
        }
    }

    @Test
    @DisplayName("Defect 4: TOML-only custom arenas are backfilled into user_arenas.json and survive saveCustomArena / removeCustomArena")
    void testTomlOnlyCustomArenasBackfilledAndPreserved() throws Exception {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        Path storageDir = ConfigPersistenceManager.getStorageDirectory();
        Path arenaFile = storageDir.resolve("user_arenas.json");
        String prevArenaContent = Files.exists(arenaFile) ? Files.readString(arenaFile) : null;

        try {
            Files.deleteIfExists(arenaFile);
            ArenaDetector.replaceConfigArenas(List.of());

            // Empty TOML + missing JSON must not create user_arenas.json unnecessarily
            ConfigPersistenceManager.reconcileCustomArenas(List.of(), true);
            assertFalse(Files.exists(arenaFile), "Empty reconciliation must not write user_arenas.json");

            // Reconcile TOML-only arena (plus one malformed entry that must be safely ignored)
            String tomlOnlyRaw = "toml_only_hall;TOML Boss Hall;minecraft:overworld;10;20;8;128;160;circle;8";
            ConfigPersistenceManager.reconcileCustomArenas(List.of(tomlOnlyRaw, "malformed_entry"), true);

            Map<String, ConfigPersistenceManager.SavedArena> afterBackfill = ConfigPersistenceManager.loadSavedArenasFromJson();
            assertTrue(afterBackfill.containsKey("toml_only_hall"),
                    "TOML-only custom arena must be backfilled into user_arenas.json on load");
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("toml_only_hall")),
                    "TOML-only custom arena must be registered in ArenaDetector");

            // Simulate /scme register adding a second arena -> must NOT wipe toml_only_hall!
            ArenaZone cmdArena = new ArenaZone("cmd_registered_arena", "Cmd Arena", overworld, -5, 12, 6, 96, 128, false);
            ConfigPersistenceManager.saveCustomArena(cmdArena);

            Map<String, ConfigPersistenceManager.SavedArena> afterSave = ConfigPersistenceManager.loadSavedArenasFromJson();
            assertTrue(afterSave.containsKey("toml_only_hall"),
                    "/scme register (saveCustomArena) must preserve pre-existing TOML-only custom arena");
            assertTrue(afterSave.containsKey("cmd_registered_arena"));
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("toml_only_hall")));
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("cmd_registered_arena")));

            // Simulate /scme remove deleting cmd_registered_arena -> toml_only_hall MUST STILL survive!
            assertTrue(ConfigPersistenceManager.removeCustomArena("cmd_registered_arena"));
            Map<String, ConfigPersistenceManager.SavedArena> afterRemove = ConfigPersistenceManager.loadSavedArenasFromJson();
            assertTrue(afterRemove.containsKey("toml_only_hall"),
                    "/scme remove (removeCustomArena) must preserve pre-existing TOML-only custom arena");
            assertFalse(afterRemove.containsKey("cmd_registered_arena"));
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("toml_only_hall")));
        } finally {
            ArenaDetector.replaceConfigArenas(List.of());
            if (prevArenaContent != null) {
                Files.writeString(arenaFile, prevArenaContent);
            } else {
                Files.deleteIfExists(arenaFile);
            }
        }
    }

    @Test
    @DisplayName("Defect 5: Atomic volatile reload snapshots in ArenaActivationMode and ArenaDetector never expose transient empty maps")
    void testAtomicReloadSnapshotsConcurrentReadStress() throws Exception {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ArenaZone a1 = new ArenaZone("atomic_a1", "A1", overworld, 0, 0, 5, 80, 112, false);
        ArenaZone a2 = new ArenaZone("atomic_a2", "A2", overworld, 10, 10, 6, 96, 128, false);
        ArenaZone a3 = new ArenaZone("atomic_a3", "A3", overworld, 20, 20, 7, 112, 144, false);
        List<ArenaZone> baselineArenas = List.of(a1, a2, a3);

        ArenaActivationMode.resetRuntimeOverrides();
        ArenaDetector.replaceConfigArenas(baselineArenas);

        ExecutorService pool = Executors.newFixedThreadPool(6);
        AtomicBoolean stop = new AtomicBoolean(false);
        AtomicInteger transientEmptyModes = new AtomicInteger(0);
        AtomicInteger transientEmptyArenas = new AtomicInteger(0);

        try {
            List<Callable<Void>> tasks = new ArrayList<>();

            // 2 reader threads hammering ArenaActivationMode lock-free lookups
            for (int r = 0; r < 2; r++) {
                tasks.add(() -> {
                    while (!stop.get()) {
                        Map<String, ArenaActivationMode.Mode> areas = ArenaActivationMode.getAreaModes();
                        if (areas.isEmpty() || areas.get("twilightforest:hollow_tree") != ArenaActivationMode.Mode.DISABLED) {
                            transientEmptyModes.incrementAndGet();
                        }
                        if (ArenaActivationMode.resolveEffectiveMode(
                                "twilightforest:hollow_tree", "twilightforest:hollow_tree", "twilightforest")
                                != ArenaActivationMode.Mode.DISABLED) {
                            transientEmptyModes.incrementAndGet();
                        }
                        ArenaActivationMode.isEntityEnabled("testmod:some_mob", "SomeMob");
                    }
                    return null;
                });
            }

            // 2 reader threads hammering ArenaDetector.getCustomArenas() lock-free reads
            for (int r = 0; r < 2; r++) {
                tasks.add(() -> {
                    while (!stop.get()) {
                        if (ArenaDetector.getCustomArenas().size() < 3) {
                            transientEmptyArenas.incrementAndGet();
                        }
                    }
                    return null;
                });
            }

            // 1 writer thread mutating & resetting ArenaActivationMode
            tasks.add(() -> {
                for (int i = 0; i < 400; i++) {
                    ArenaActivationMode.setAreaMode("stress:area_" + (i % 5), ArenaActivationMode.Mode.BOSS_ONLY);
                    ArenaActivationMode.setModMode("stressmod", ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
                    ArenaActivationMode.setEntityEnabled("stress:mob_" + (i % 4), (i % 2) == 0);
                    ArenaActivationMode.reloadFromConfig();
                    if (i % 25 == 0) {
                        ArenaActivationMode.resetRuntimeOverrides();
                    }
                }
                stop.set(true);
                return null;
            });

            // 1 writer thread swapping ArenaDetector config snapshots
            tasks.add(() -> {
                ArenaZone extra = new ArenaZone("atomic_extra", "Extra", overworld, 30, 30, 5, 80, 112, false);
                for (int i = 0; i < 400; i++) {
                    ArenaDetector.replaceConfigArenas(baselineArenas);
                    ArenaDetector.registerConfigArena(extra);
                    ArenaDetector.mergeConfigArenas(baselineArenas);
                    ArenaDetector.unregisterCustomArena("atomic_extra");
                }
                return null;
            });

            List<Future<Void>> futures = pool.invokeAll(tasks);
            for (Future<Void> f : futures) {
                f.get(); // Must throw zero exceptions (no ConcurrentModificationException / NPE)
            }

            assertEquals(0, transientEmptyModes.get(),
                    "ArenaActivationMode readers must never observe a transient empty map during concurrent reload/reset");
            assertEquals(0, transientEmptyArenas.get(),
                    "ArenaDetector readers must never observe a transient empty config arena map during concurrent replace/reload");
        } finally {
            stop.set(true);
            pool.shutdownNow();
            ArenaActivationMode.resetRuntimeOverrides();
            ArenaDetector.replaceConfigArenas(List.of());
        }
    }

    private static IConfigSpec.ILoadedConfig createInMemoryLoadedConfig() throws Exception {
        CommentedConfig backing = CommentedConfig.inMemory();
        ScmeConfig.COMMON_SPEC.correct(backing);
        Class<?> loadedConfigClass = Class.forName("net.neoforged.fml.config.LoadedConfig");
        java.lang.reflect.Constructor<?> ctor = loadedConfigClass.getDeclaredConstructor(
                CommentedConfig.class,
                Path.class,
                net.neoforged.fml.config.ModConfig.class
        );
        ctor.setAccessible(true);
        return (IConfigSpec.ILoadedConfig) ctor.newInstance(backing, null, null);
    }

    @Test
    @DisplayName("Review fix: Wave center-packet emission, Center-before-Shrink storage retention, and ThreadLocal internal resize isolation")
    void testWaveCenterPacketEmissionCenterBeforeShrinkAndThreadLocalResize() throws Exception {
        ResourceLocation end = ResourceLocation.withDefaultNamespace("the_end");
        ArenaZone chaos = new ArenaZone("chaos", "Chaos Island", end, 625, 625, 14, 256, 288, false); // trackR = 20
        ArenaChunkTrackingView chaosView = chaos.createTrackingView();
        ChunkPos exitChunk = new ChunkPos(643, 625);
        ChunkPos nextStepChunk = new ChunkPos(644, 625);
        ChunkPos farTeleportChunk = new ChunkPos(1000, 1000);

        WaveChunkTrackingView waveT0 = new WaveChunkTrackingView(exitChunk, 3, 10, chaosView);
        WaveChunkTrackingView waveT1SameCenter = new WaveChunkTrackingView(exitChunk, 6, 10, chaosView);
        WaveChunkTrackingView waveT1Moved = new WaveChunkTrackingView(nextStepChunk, 6, 10, chaosView);
        WaveChunkTrackingView waveT1Teleported = new WaveChunkTrackingView(farTeleportChunk, 6, 10, chaosView);
        ChunkTrackingView positionedFinal = ChunkTrackingView.of(exitChunk, 10);

        // 1. Vanilla ChunkMap.applyChunkTrackingView only sends ClientboundSetChunkCacheCenterPacket for Positioned,
        //    so WaveChunkTrackingView / ArenaChunkTrackingView transitions MUST emit manual center packets on center changes.
        assertEquals(chaos.centerChunk(), WaveChunkTrackingView.extractCenter(chaosView));
        assertEquals(exitChunk, WaveChunkTrackingView.extractCenter(waveT0));
        assertEquals(exitChunk, WaveChunkTrackingView.extractCenter(positionedFinal));
        assertNull(WaveChunkTrackingView.extractCenter(ChunkTrackingView.EMPTY));

        assertTrue(WaveChunkTrackingView.needsManualCenterPacket(chaosView, waveT0),
                "Arena -> Wave at different center MUST send ClientboundSetChunkCacheCenterPacket");
        assertFalse(WaveChunkTrackingView.needsManualCenterPacket(waveT0, waveT1SameCenter),
                "Stationary Wave -> Wave at identical center must not send redundant center packets");
        assertTrue(WaveChunkTrackingView.needsManualCenterPacket(waveT0, waveT1Moved),
                "Moving Wave -> Wave (+1 chunk) MUST send ClientboundSetChunkCacheCenterPacket");
        assertTrue(WaveChunkTrackingView.needsManualCenterPacket(waveT0, waveT1Teleported),
                "Teleporting mid-wave MUST send ClientboundSetChunkCacheCenterPacket");
        assertTrue(WaveChunkTrackingView.needsManualCenterPacket(ChunkTrackingView.EMPTY, waveT0),
                "EMPTY -> Wave MUST send ClientboundSetChunkCacheCenterPacket");
        assertFalse(WaveChunkTrackingView.needsManualCenterPacket(waveT0, positionedFinal),
                "Wave -> Positioned is handled natively by vanilla applyChunkTrackingView");
        assertFalse(WaveChunkTrackingView.needsManualCenterPacket(waveT0, ChunkTrackingView.EMPTY));

        // Center unlock (player stood at arena center): no center change
        WaveChunkTrackingView waveAtArenaCenter = new WaveChunkTrackingView(chaos.centerChunk(), 3, 10, chaosView);
        assertFalse(WaveChunkTrackingView.needsManualCenterPacket(chaosView, waveAtArenaCenter));

        // 2. Recenter-before-shrink invariant (simulating exact MC 1.21.1 ClientChunkCache.updateViewRadius behavior):
        //    calculateStorageRange(r) = max(2, r) + 3; inRange(x, z) = |x - viewCenterX| <= storageR && |z - viewCenterZ| <= storageR
        assertTrue(ModNetwork.shouldRecenterBeforeCacheResize(20, 10), "Shrinking 20 -> 10 must recenter BEFORE resize");
        assertFalse(ModNetwork.shouldRecenterBeforeCacheResize(10, 20), "Expanding 10 -> 20 must resize BEFORE recenter");
        assertFalse(ModNetwork.shouldRecenterBeforeCacheResize(10, 10), "Unchanged radius does not shrink");

        int serverViewDistance = 10;
        int shrunkStorageRadius = Math.max(2, serverViewDistance) + 3; // 13
        Set<ChunkPos> overlapChunks = new HashSet<>();
        chaosView.forEach(pos -> {
            if (ChunkTrackingView.of(exitChunk, serverViewDistance).contains(pos.x, pos.z)) {
                overlapChunks.add(pos);
            }
        });
        assertFalse(overlapChunks.isEmpty());

        // Center FIRST -> Shrink SECOND (fixed order): 100% of overlap chunks remain inRange!
        int retainedWithCenterFirst = 0;
        // Shrink FIRST -> Center SECOND (buggy prior order): shrinks while viewCenter is still (625, 625) -> drops chunks near player!
        int retainedWithShrinkFirst = 0;
        for (ChunkPos pos : overlapChunks) {
            if (Math.abs(pos.x - exitChunk.x) <= shrunkStorageRadius
                    && Math.abs(pos.z - exitChunk.z) <= shrunkStorageRadius) {
                retainedWithCenterFirst++;
            }
            if (Math.abs(pos.x - chaos.centerChunkX()) <= shrunkStorageRadius
                    && Math.abs(pos.z - chaos.centerChunkZ()) <= shrunkStorageRadius) {
                retainedWithShrinkFirst++;
            }
        }
        assertEquals(overlapChunks.size(), retainedWithCenterFirst,
                "Recentering before shrinking ClientChunkCache must retain 100% of overlap chunks");
        assertTrue(retainedWithShrinkFirst < overlapChunks.size(),
                "Shrinking before recentering proves the old bug evicted chunks near the player's exit chunk");
        assertFalse(Math.abs(exitChunk.x - chaos.centerChunkX()) <= shrunkStorageRadius,
                "Player's own exit chunk (643,625) was evicted when shrinking before recentering!");

        // 3. ThreadLocal internalChunkCacheResize isolation & reentrancy
        assertFalse(ClientArenaState.isInternalChunkCacheResize());
        ExecutorService otherThread = Executors.newSingleThreadExecutor();
        try {
            ClientArenaState.runWithInternalChunkCacheResize(() -> {
                assertTrue(ClientArenaState.isInternalChunkCacheResize());
                ClientArenaState.runWithInternalChunkCacheResize(() -> assertTrue(ClientArenaState.isInternalChunkCacheResize()));
                // Still true after nested call exits
                assertTrue(ClientArenaState.isInternalChunkCacheResize());
                try {
                    Boolean offThreadSaw = otherThread.submit(ClientArenaState::isInternalChunkCacheResize).get();
                    assertFalse(offThreadSaw, "Other threads must never observe client thread's internal resize flag");
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            assertFalse(ClientArenaState.isInternalChunkCacheResize());
        } finally {
            otherThread.shutdownNow();
        }
    }

    @Test
    @DisplayName("Review fix: Live ScmeConfig.COMMON_SPEC reconcileAllOnLoad, blank-ID/null-field resilience, lazy backfill, and live reload concurrency")
    void testLiveCommonSpecReconcileAndConcurrentReloadStress() throws Exception {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        Path storageDir = ConfigPersistenceManager.getStorageDirectory();
        Path arenaFile = storageDir.resolve("user_arenas.json");
        Path structFile = storageDir.resolve("user_structures.json");
        String prevArenaContent = Files.exists(arenaFile) ? Files.readString(arenaFile) : null;
        String prevStructContent = Files.exists(structFile) ? Files.readString(structFile) : null;

        // Blank arena ID must be rejected cleanly by parseCustomArenaEntry
        assertNull(ArenaDetector.parseCustomArenaEntry(";No Id Arena;minecraft:overworld;0;0;6;96;128;circle;6"),
                "Custom arena entry with empty ID must be rejected");
        assertNull(ArenaDetector.parseCustomArenaEntry("   ;Blank Id;minecraft:overworld;0;0;6;96;128"),
                "Custom arena entry with whitespace-only ID must be rejected");

        try {
            Files.deleteIfExists(arenaFile);
            Files.deleteIfExists(structFile);
            ArenaDetector.replaceConfigArenas(List.of());

            // Attach a real in-memory LoadedConfig to ScmeConfig.COMMON_SPEC
            ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
            assertTrue(ScmeConfig.COMMON_SPEC.isLoaded());

            // Seed TOML with a TOML-only arena (including whitespace before ';') and a blank-ID bad entry
            String spacedTomlEntry = "toml_live_hall ; TOML Live Hall;minecraft:overworld;12;24;7;112;144;circle;7";
            ScmeConfig.CUSTOM_ARENAS.set(List.of(
                    spacedTomlEntry,
                    ";Blank Id Bad Entry;minecraft:overworld;0;0;5;80;112;circle;5"
            ));
            ScmeConfig.PER_TARGET_MODE_RULES.set(List.of(
                    "area:twilightforest:hollow_tree=disabled",
                    "area: = disabled",
                    "mod: = boss_only",
                    "entity: = disabled",
                    "mod:testmod=boss_only"
            ));

            // 1. Live reconcileAllOnLoad() backfills toml_live_hall into user_arenas.json and ignores blank ID
            ConfigPersistenceManager.reconcileAllOnLoad();
            Map<String, ConfigPersistenceManager.SavedArena> afterReconcile = ConfigPersistenceManager.loadSavedArenasFromJson();
            assertTrue(afterReconcile.containsKey("toml_live_hall"),
                    "Live reconcileAllOnLoad() must backfill TOML-only custom arena into user_arenas.json");
            assertFalse(afterReconcile.containsKey(""),
                    "Blank-ID TOML entry must never be written into user_arenas.json");
            assertEquals(spacedTomlEntry, ScmeConfig.CUSTOM_ARENAS.get().get(0),
                    "Reconciling a TOML entry with whitespace around ';' must recognize it as already in TOML without rewriting TOML");

            // /scme register + /scme remove against live COMMON_SPEC must preserve toml_live_hall in BOTH JSON and TOML!
            ArenaZone cmdZone = new ArenaZone("live_cmd_arena", "Live Cmd Arena", overworld, -4, 8, 6, 96, 128, false);
            ConfigPersistenceManager.saveCustomArena(cmdZone);
            assertTrue(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("toml_live_hall"));
            assertTrue(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("live_cmd_arena"));
            assertTrue(ScmeConfig.CUSTOM_ARENAS.get().stream().anyMatch(s -> s.startsWith("toml_live_hall;")),
                    "TOML CUSTOM_ARENAS must retain toml_live_hall after /scme register");

            assertTrue(ConfigPersistenceManager.removeCustomArena("live_cmd_arena"));
            assertTrue(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("toml_live_hall"));
            assertFalse(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("live_cmd_arena"));
            assertTrue(ScmeConfig.CUSTOM_ARENAS.get().stream().anyMatch(s -> s.startsWith("toml_live_hall;")),
                    "TOML CUSTOM_ARENAS must retain toml_live_hall after /scme remove");

            // 2. Legacy/partial user_arenas.json entry with null name/shape/dimension and radiusZ=0 must not NPE
            Files.writeString(arenaFile, """
                    {
                      "legacy_partial": {
                        "id": "legacy_partial",
                        "centerChunkX": 3,
                        "centerChunkZ": 4,
                        "radiusX": 6,
                        "enterRadiusBlocks": 96,
                        "exitRadiusBlocks": 128
                      }
                    }
                    """);
            assertDoesNotThrow(ConfigPersistenceManager::reconcileAllOnLoad);
            assertTrue(ArenaDetector.getCustomArenas().stream().anyMatch(z -> z.id().equals("legacy_partial") && z.chunkRadiusZ() == 6));
            assertDoesNotThrow(() -> ConfigPersistenceManager.saveCustomArena(cmdZone));

            // 3. Lazy backfill before explicit reconcileAllOnLoad: detach -> reset -> re-attach with TOML-only arena,
            //    then invoke saveCustomArena / removeCustomArena directly without calling reconcileAllOnLoad first!
            ScmeConfig.COMMON_SPEC.acceptConfig(null);
            ArenaDetector.replaceConfigArenas(List.of());
            Files.deleteIfExists(arenaFile);
            ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
            ScmeConfig.CUSTOM_ARENAS.set(List.of(
                    "lazy_toml_only;Lazy TOML Arena;minecraft:overworld;1;2;6;96;128;square;6",
                    "lazy_removable;Lazy Removable;minecraft:overworld;5;6;5;80;112;circle;5"
            ));
            ConfigPersistenceManager.saveCustomArena(cmdZone);
            assertTrue(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("lazy_toml_only"),
                    "saveCustomArena before explicit reconcileAllOnLoad must backfill TOML-only arenas first");
            assertTrue(ConfigPersistenceManager.removeCustomArena("lazy_removable"),
                    "removeCustomArena before explicit reconcileAllOnLoad must find and remove TOML-only arena");
            assertTrue(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("lazy_toml_only"));
            assertFalse(ConfigPersistenceManager.loadSavedArenasFromJson().containsKey("lazy_removable"));

            // 4. REAL live-COMMON_SPEC multi-threaded concurrency stress test for Defect 5:
            //    exercises the ACTUAL loadRulesIntoSnapshot() and loadConfigArenasSnapshot(true) paths!
            Files.deleteIfExists(arenaFile);
            ScmeConfig.CUSTOM_ARENAS.set(List.of(
                    "live_atomic_1;Live 1;minecraft:overworld;0;0;5;80;112;circle;5",
                    "live_atomic_2;Live 2;minecraft:overworld;10;10;6;96;128;square;6",
                    "live_atomic_3;Live 3;minecraft:overworld;20;20;7;112;144;diamond;7"
            ));
            ScmeConfig.PER_TARGET_MODE_RULES.set(List.of(
                    "area:twilightforest:hollow_tree=disabled",
                    "area: = disabled",
                    "mod:testmod=boss_only"
            ));
            ArenaDetector.reloadConfigArenas();
            ArenaActivationMode.reloadFromConfig();
            assertFalse(ArenaActivationMode.getAreaModes().containsKey(""),
                    "Blank prefix rule 'area: = disabled' must not insert empty key");
            assertEquals(3, ArenaDetector.getCustomArenas().size());

            ExecutorService pool = Executors.newFixedThreadPool(6);
            AtomicBoolean stop = new AtomicBoolean(false);
            AtomicInteger emptyModes = new AtomicInteger(0);
            AtomicInteger emptyArenas = new AtomicInteger(0);
            try {
                List<Callable<Void>> tasks = new ArrayList<>();
                for (int r = 0; r < 2; r++) {
                    tasks.add(() -> {
                        while (!stop.get()) {
                            Map<String, ArenaActivationMode.Mode> areas = ArenaActivationMode.getAreaModes();
                            if (areas.isEmpty() || areas.get("twilightforest:hollow_tree") != ArenaActivationMode.Mode.DISABLED) {
                                emptyModes.incrementAndGet();
                            }
                            if (ArenaActivationMode.resolveEffectiveMode("x", "x", "testmod") != ArenaActivationMode.Mode.BOSS_ONLY) {
                                emptyModes.incrementAndGet();
                            }
                        }
                        return null;
                    });
                }
                for (int r = 0; r < 2; r++) {
                    tasks.add(() -> {
                        while (!stop.get()) {
                            if (ArenaDetector.getCustomArenas().size() < 3) {
                                emptyArenas.incrementAndGet();
                            }
                        }
                        return null;
                    });
                }
                tasks.add(() -> {
                    for (int i = 0; i < 200; i++) {
                        ArenaActivationMode.reloadFromConfig();
                        ArenaActivationMode.setAreaMode("live_stress:a_" + (i % 4), ArenaActivationMode.Mode.BOSS_ONLY);
                        if (i % 20 == 0) {
                            ArenaActivationMode.resetRuntimeOverrides();
                        }
                    }
                    stop.set(true);
                    return null;
                });
                tasks.add(() -> {
                    for (int i = 0; i < 60; i++) {
                        ArenaDetector.reloadConfigArenas();
                    }
                    return null;
                });

                List<Future<Void>> futures = pool.invokeAll(tasks);
                for (Future<Void> f : futures) {
                    f.get();
                }
                assertEquals(0, emptyModes.get(), "Live reloadFromConfig() must never expose empty/partial mode snapshots");
                assertEquals(0, emptyArenas.get(), "Live reloadConfigArenas() must never expose empty/partial custom-arena snapshots");
            } finally {
                stop.set(true);
                pool.shutdownNow();
            }
        } finally {
            ScmeConfig.COMMON_SPEC.acceptConfig(null);
            ArenaActivationMode.resetRuntimeOverrides();
            ArenaDetector.replaceConfigArenas(List.of());
            StructureArenaProfiles.resetToBuiltInDefaults();
            if (prevStructContent != null) {
                Files.writeString(structFile, prevStructContent);
            } else {
                Files.deleteIfExists(structFile);
            }
            if (prevArenaContent != null) {
                Files.writeString(arenaFile, prevArenaContent);
            } else {
                Files.deleteIfExists(arenaFile);
            }
        }
    }

    @Test
    @DisplayName("TOML Precedence: Direct manual edits in scme-common.toml override stale JSON backups while preserving JSON-only recovery")
    void testManualTomlEditsOverrideStaleJsonBackups() throws Exception {
        Path dir = ConfigPersistenceManager.getStorageDirectory();
        Path structFile = dir.resolve("user_structures.json");
        Path arenaFile = dir.resolve("user_arenas.json");
        String prevStructContent = Files.exists(structFile) ? Files.readString(structFile) : null;
        String prevArenaContent = Files.exists(arenaFile) ? Files.readString(arenaFile) : null;

        try {
            // 1. Seed stale JSON entries for a structure and a custom arena + a JSON-only backup entry
            Files.createDirectories(dir);
            Files.writeString(structFile, """
                    {
                      "toml_override_mod:boss_hall": {
                        "id": "toml_override_mod:boss_hall",
                        "name": "Stale Json Hall",
                        "shape": "SQUARE",
                        "radiusX": 4,
                        "radiusZ": 4,
                        "horizontalEnterPadding": 2,
                        "horizontalExitBuffer": 10,
                        "verticalEnterPadding": 0,
                        "verticalExitBuffer": 8,
                        "skyHeadroom": 10,
                        "borderStyle": "WORLD_BORDER",
                        "borderColor": 16711680,
                        "borderAlpha": 0.70
                      },
                      "json_only_mod:backup_shrine": {
                        "id": "json_only_mod:backup_shrine",
                        "name": "Backup Shrine",
                        "shape": "CIRCLE",
                        "radiusX": 7,
                        "radiusZ": 7,
                        "horizontalEnterPadding": 2,
                        "horizontalExitBuffer": 16,
                        "verticalEnterPadding": 0,
                        "verticalExitBuffer": 12,
                        "skyHeadroom": 16,
                        "borderStyle": "HEX_SHIELD",
                        "borderColor": 65535,
                        "borderAlpha": 0.85
                      }
                    }
                    """);
            Files.writeString(arenaFile, """
                    {
                      "toml_override_arena": {
                        "id": "toml_override_arena",
                        "name": "Stale Json Arena",
                        "dimension": "minecraft:overworld",
                        "centerChunkX": 1,
                        "centerChunkZ": 2,
                        "radiusX": 4,
                        "radiusZ": 4,
                        "shape": "SQUARE",
                        "enterRadiusBlocks": 64,
                        "exitRadiusBlocks": 80
                      },
                      "json_only_arena": {
                        "id": "json_only_arena",
                        "name": "Backup Arena",
                        "dimension": "minecraft:the_nether",
                        "centerChunkX": 5,
                        "centerChunkZ": 6,
                        "radiusX": 6,
                        "radiusZ": 6,
                        "shape": "CIRCLE",
                        "enterRadiusBlocks": 96,
                        "exitRadiusBlocks": 128
                      }
                    }
                    """);

            // 2. Attach live TOML config with manual edits to toml_override_mod:boss_hall and toml_override_arena
            ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
            ScmeConfig.CUSTOM_STRUCTURES.set(List.of(
                    "toml_override_mod:boss_hall;Edited In Toml Hall;rectangle;4;32;2;20;40;11;6;hybrid;#00FF00;0.90"
            ));
            ScmeConfig.CUSTOM_ARENAS.set(List.of(
                    "toml_override_arena;Edited In Toml Arena;minecraft:the_end;10;20;9;144;192;circle;9"
            ));

            StructureArenaProfiles.resetToBuiltInDefaults();
            ArenaDetector.replaceConfigArenas(List.of());

            // 3. Reconcile on load: direct TOML edits must win over stale JSON, AND JSON-only entries must still recover
            ConfigPersistenceManager.reconcileAllOnLoad();

            StructureArenaProfiles.Profile editedStruct = StructureArenaProfiles.getProfile("toml_override_mod:boss_hall");
            assertNotNull(editedStruct);
            assertEquals("Edited In Toml Hall", editedStruct.friendlyName());
            assertEquals(ArenaShape.RECTANGLE, editedStruct.preferredShape());
            assertEquals(11, editedStruct.customChunkRadiusX());
            assertEquals(6, editedStruct.customChunkRadiusZ());
            assertEquals(32, editedStruct.horizontalExitBufferBlocks());
            assertEquals(20, editedStruct.verticalExitBufferBlocks());
            assertEquals(40, editedStruct.extraSkyHeadroomBlocks());
            assertEquals(ArenaBorderStyle.HYBRID, editedStruct.borderStyle());
            assertEquals(0x00FF00, editedStruct.borderColor());
            assertEquals(0.90f, editedStruct.borderAlpha(), 0.001f);

            // JSON backup must now reflect the manual TOML edit too
            ConfigPersistenceManager.SavedStructure persistedStruct =
                    ConfigPersistenceManager.loadSavedStructuresFromJson().get("toml_override_mod:boss_hall");
            assertNotNull(persistedStruct);
            assertEquals(11, persistedStruct.radiusX());
            assertEquals(6, persistedStruct.radiusZ());
            assertEquals(0x00FF00, persistedStruct.borderColor());

            // JSON-only structure backup must still be recovered
            StructureArenaProfiles.Profile recoveredStruct = StructureArenaProfiles.getProfile("json_only_mod:backup_shrine");
            assertNotNull(recoveredStruct, "JSON-only structure backup must still be recovered when missing from TOML");
            assertEquals(7, recoveredStruct.customChunkRadiusX());

            // Direct TOML arena edit must win over stale JSON
            ArenaZone editedArena = ArenaDetector.getCustomArenas().stream()
                    .filter(z -> "toml_override_arena".equals(z.id()))
                    .findFirst().orElse(null);
            assertNotNull(editedArena);
            assertEquals("Edited In Toml Arena", editedArena.displayName());
            assertEquals(ResourceLocation.withDefaultNamespace("the_end"), editedArena.dimensionId());
            assertEquals(10, editedArena.centerChunkX());
            assertEquals(20, editedArena.centerChunkZ());
            assertEquals(9, editedArena.chunkRadius());
            assertEquals(ArenaShape.CIRCLE, editedArena.shape());

            ConfigPersistenceManager.SavedArena persistedArena =
                    ConfigPersistenceManager.loadSavedArenasFromJson().get("toml_override_arena");
            assertNotNull(persistedArena);
            assertEquals("Edited In Toml Arena", persistedArena.name());
            assertEquals(9, persistedArena.radiusX());

            // JSON-only arena backup must still be recovered
            ArenaZone recoveredArena = ArenaDetector.getCustomArenas().stream()
                    .filter(z -> "json_only_arena".equals(z.id()))
                    .findFirst().orElse(null);
            assertNotNull(recoveredArena, "JSON-only custom arena backup must still be recovered when missing from TOML");
            assertEquals(6, recoveredArena.chunkRadius());
        } finally {
            ScmeConfig.COMMON_SPEC.acceptConfig(null);
            ArenaDetector.replaceConfigArenas(List.of());
            StructureArenaProfiles.resetToBuiltInDefaults();
            if (prevStructContent != null) {
                Files.writeString(structFile, prevStructContent);
            } else {
                Files.deleteIfExists(structFile);
            }
            if (prevArenaContent != null) {
                Files.writeString(arenaFile, prevArenaContent);
            } else {
                Files.deleteIfExists(arenaFile);
            }
        }
    }
}
