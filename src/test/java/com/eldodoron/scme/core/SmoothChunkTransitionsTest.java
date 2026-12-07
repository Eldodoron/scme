package com.eldodoron.Scme.core;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.config.ScmeConfig;
import com.electronwill.nightconfig.core.CommentedConfig;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ChunkTrackingView;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.fml.config.IConfigSpec;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Verification suite for Smooth Chunk Transitions (reverse entry wave-unloading + config toggle).
 */
public class SmoothChunkTransitionsTest {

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
    @DisplayName("Config default is true and toggling smooth_chunk_transitions gates both server and client helpers")
    void testConfigDefaultAndToggleGating() throws Exception {
        try {
            // Unloaded spec defaults to enabled
            ScmeConfig.COMMON_SPEC.acceptConfig(null);
            assertTrue(WaveLoadingController.isSmoothTransitionsEnabled());
            assertTrue(ClientArenaState.isSmoothChunkTransitionsEnabled());

            // Loaded config defaults to true
            ScmeConfig.COMMON_SPEC.acceptConfig(createInMemoryLoadedConfig());
            assertTrue(ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.get(), "smooth_chunk_transitions must default to true");
            assertTrue(WaveLoadingController.isSmoothTransitionsEnabled());
            assertTrue(ClientArenaState.isSmoothChunkTransitionsEnabled());

            // Turning off disables both server wave loading/unloading and client lock/unlock transitions
            ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.set(false);
            assertFalse(WaveLoadingController.isSmoothTransitionsEnabled());
            assertFalse(ClientArenaState.isSmoothChunkTransitionsEnabled());

            ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
            ArenaZone zone = new ArenaZone("cfg_gate", "Cfg Gate", overworld, 0, 0, 5, 80, 112, false);
            ClientArenaState.setActiveZone(zone);
            ClientArenaState.beginLockTransition(zone, 6, 0, 12);
            assertFalse(ClientArenaState.isLockTransitionActive(),
                    "Lock transition must bypass immediately when smooth_chunk_transitions=false");
            assertEquals(0, ClientArenaState.getLockEntryCacheRadius());

            ClientArenaState.setActiveZone(null);
            assertFalse(ClientArenaState.isUnlockTransitionActive(),
                    "Unlock transition must bypass immediately when smooth_chunk_transitions=false");
        } finally {
            ClientArenaState.resetToDefaults();
            ScmeConfig.COMMON_SPEC.acceptConfig(null);
        }
    }

    @Test
    @DisplayName("Entry shrink wave unloads outside chunks ring-by-ring with zero tick-0 pop and zero snap drops across all shapes")
    void testEntryShrinkWaveAcrossAllShapesCenterAndRim() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        record EntryScenario(String label, ArenaZone zone, ChunkPos entryChunk, int playerRd) {}

        List<EntryScenario> scenarios = List.of(
                new EntryScenario("CIRCLE rim entry",
                        new ArenaZone("c_rim", "Circle Rim", overworld, 0, 0, 5, 5, ArenaShape.CIRCLE, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(6, 0), 14),
                new EntryScenario("CIRCLE center entry",
                        new ArenaZone("c_center", "Circle Center", overworld, 0, 0, 5, 5, ArenaShape.CIRCLE, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(0, 0), 14),
                new EntryScenario("SQUARE rim entry",
                        new ArenaZone("s_rim", "Square Rim", overworld, 0, 0, 5, 5, ArenaShape.SQUARE, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(6, 6), 14),
                new EntryScenario("SQUARE center entry",
                        new ArenaZone("s_center", "Square Center", overworld, 0, 0, 5, 5, ArenaShape.SQUARE, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(0, 0), 14),
                new EntryScenario("DIAMOND rim entry",
                        new ArenaZone("d_rim", "Diamond Rim", overworld, 0, 0, 5, 5, ArenaShape.DIAMOND, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(6, 0), 14),
                new EntryScenario("DIAMOND center entry",
                        new ArenaZone("d_center", "Diamond Center", overworld, 0, 0, 5, 5, ArenaShape.DIAMOND, 80, 80, 112, 112, 0, 128, 16, false),
                        new ChunkPos(0, 0), 14),
                new EntryScenario("RECTANGLE short-side rim entry",
                        new ArenaZone("r_short", "Rect Short", overworld, 0, 0, 10, 4, ArenaShape.RECTANGLE, 160, 64, 192, 96, 0, 128, 16, false),
                        new ChunkPos(0, 5), 14),
                new EntryScenario("RECTANGLE center entry",
                        new ArenaZone("r_center", "Rect Center", overworld, 0, 0, 10, 4, ArenaShape.RECTANGLE, 160, 64, 192, 96, 0, 128, 16, false),
                        new ChunkPos(0, 0), 14)
        );

        UUID playerUuid = UUID.randomUUID();
        try {
            for (EntryScenario sc : scenarios) {
                ChunkTrackingView oldView = ChunkTrackingView.of(sc.entryChunk(), sc.playerRd());
                ArenaChunkTrackingView targetArenaView = sc.zone().createTrackingView();

                Set<ChunkPos> oldChunks = new HashSet<>();
                oldView.forEach(oldChunks::add);
                Set<ChunkPos> arenaChunks = new HashSet<>();
                targetArenaView.forEach(arenaChunks::add);

                int startRadius = WaveLoadingController.computeBoundingRadiusFromPoint(oldView, sc.entryChunk());
                int stopRadius = WaveLoadingController.computeEntryStopRadius(sc.zone(), sc.entryChunk().x, sc.entryChunk().z);
                assertTrue(startRadius > stopRadius, sc.label() + ": expected shrink wave startRadius > stopRadius");

                WaveLoadingController.startEntryTransition(
                        playerUuid, sc.zone(), sc.entryChunk(), startRadius, stopRadius, 100L, oldView
                );
                WaveLoadingController.EntryWaveTransition entryWave = WaveLoadingController.getEntryTransition(playerUuid);
                assertNotNull(entryWave, sc.label() + ": entry transition must be created");

                Set<ChunkPos> loaded = new HashSet<>(oldChunks);
                List<Integer> removedPerTick = new ArrayList<>();
                ChunkTrackingView currentView = oldView;
                long tick = 100L;
                int guard = 0;

                while (true) {
                    int prevRadius = entryWave.getCurrentRadius();
                    int steppedRadius = entryWave.step(tick);
                    if (tick == 100L) {
                        assertEquals(startRadius, steppedRadius, sc.label() + ": tick 0 must stay at startRadius");
                    } else {
                        assertEquals(Math.max(stopRadius, prevRadius - 1), steppedRadius,
                                sc.label() + ": radius must shrink by -1/tick");
                    }

                    ChunkTrackingView nextView = entryWave.createTrackingView();
                    List<ChunkPos> added = new ArrayList<>();
                    List<ChunkPos> removed = new ArrayList<>();
                    WaveChunkTrackingView.difference(currentView, nextView, added::add, removed::add);

                    for (ChunkPos r : removed) {
                        assertTrue(loaded.remove(r), sc.label() + ": removed chunk that was not loaded: " + r);
                        assertFalse(arenaChunks.contains(r), sc.label() + ": must never drop a destination arena chunk: " + r);
                    }
                    for (ChunkPos a : added) {
                        assertTrue(loaded.add(a), sc.label() + ": added chunk that was already loaded: " + a);
                    }

                    if (tick == 100L) {
                        assertTrue(removed.isEmpty(), sc.label() + ": tick 0 must drop 0 chunks (no pop-away)");
                        Set<ChunkPos> expectedAdded = new HashSet<>(arenaChunks);
                        expectedAdded.removeAll(oldChunks);
                        assertEquals(expectedAdded, new HashSet<>(added),
                                sc.label() + ": tick 0 must add exact newArenaView \\ oldView");
                    } else {
                        assertTrue(added.isEmpty(), sc.label() + ": shrink tick " + tick + " must add 0 chunks");
                        removedPerTick.add(removed.size());
                    }

                    // When stopRadius >= 0, check EntryWaveChunkTrackingView at stopRadius has 0 diff vs targetArenaView
                    if (entryWave.isComplete() && stopRadius >= 0) {
                        EntryWaveChunkTrackingView stopView = new EntryWaveChunkTrackingView(
                                targetArenaView, sc.entryChunk(), stopRadius, oldView);
                        List<ChunkPos> snapAdded = new ArrayList<>();
                        List<ChunkPos> snapRemoved = new ArrayList<>();
                        WaveChunkTrackingView.difference(stopView, targetArenaView, snapAdded::add, snapRemoved::add);
                        assertTrue(snapAdded.isEmpty(), sc.label() + ": final handoff must add 0 chunks");
                        assertTrue(snapRemoved.isEmpty(), sc.label() + ": final handoff at stopRadius=" + stopRadius + " must drop 0 snap chunks");
                    }

                    Set<ChunkPos> expectedNext = new HashSet<>();
                    nextView.forEach(expectedNext::add);
                    assertEquals(expectedNext, loaded, sc.label() + ": loaded set diverged on tick " + tick);

                    currentView = nextView;
                    if (entryWave.isComplete()) {
                        WaveLoadingController.removeEntryTransition(playerUuid);
                        break;
                    }
                    tick++;
                    assertTrue(++guard < 64, sc.label() + ": entry shrink wave failed to converge");
                }

                long ticksWithDrops = removedPerTick.stream().filter(c -> c > 0).count();
                assertTrue(ticksWithDrops >= 2,
                        sc.label() + ": unloading must span multiple ticks, got " + removedPerTick);
                assertEquals(arenaChunks, loaded, sc.label() + ": final loaded chunks must equal exact ArenaChunkTrackingView");
            }
        } finally {
            WaveLoadingController.clear();
        }
    }

    @Test
    @DisplayName("Entry shrink wave edge cases: mid-entry exit, mid-exit re-entry, arena-to-arena, low RD, teleport/EMPTY, /tick freeze, nesting")
    void testEntryWaveEdgeCases() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ArenaZone arena = new ArenaZone("edge_arena", "Edge Arena", overworld, 0, 0, 5, 5, ArenaShape.SQUARE, 80, 80, 112, 112, 0, 128, 16, false);
        ArenaChunkTrackingView arenaView = arena.createTrackingView();
        ChunkPos entryChunk = new ChunkPos(7, 0);
        ChunkTrackingView oldView = ChunkTrackingView.of(entryChunk, 14);
        UUID uuid = UUID.randomUUID();

        try {
            // 1. /tick freeze idempotency & mutual exclusion with exit wave
            WaveLoadingController.startTransition(uuid, 4, 14, 10L, arenaView);
            assertNotNull(WaveLoadingController.getTransition(uuid));

            int startR = WaveLoadingController.computeBoundingRadiusFromPoint(oldView, entryChunk);
            int stopR = WaveLoadingController.computeEntryStopRadius(arena, entryChunk.x, entryChunk.z);
            WaveLoadingController.startEntryTransition(uuid, arena, entryChunk, startR, stopR, 200L, oldView);
            assertNull(WaveLoadingController.getTransition(uuid), "Starting entry wave must clear any exit wave");
            WaveLoadingController.EntryWaveTransition entryWave = WaveLoadingController.getEntryTransition(uuid);
            assertNotNull(entryWave);

            // Repeated step on same tick (frozen tick) must not advance
            assertEquals(14, entryWave.step(200L));
            assertEquals(14, entryWave.step(200L));
            assertEquals(13, entryWave.step(201L));
            assertEquals(13, entryWave.step(201L));

            // 2. Mid-entry turn-around: computeGuaranteedOverlapRadius preserves still-loaded outer disk
            int guaranteed = entryWave.computeGuaranteedOverlapRadius(8, 0); // moved 1 chunk from (7,0)
            assertEquals(12, guaranteed);

            // 3. Mid-exit re-entry from WaveChunkTrackingView shrinks cleanly without spurious adds
            WaveChunkTrackingView partialExitView = new WaveChunkTrackingView(new ChunkPos(8, 0), 7, 14, arenaView);
            int exitBoundingR = WaveLoadingController.computeBoundingRadiusFromPoint(partialExitView, new ChunkPos(8, 0));
            assertTrue(exitBoundingR >= 7);
            WaveLoadingController.startEntryTransition(uuid, arena, new ChunkPos(8, 0), exitBoundingR, -1, 300L, partialExitView);
            WaveLoadingController.EntryWaveTransition reentryWave = WaveLoadingController.getEntryTransition(uuid);
            assertNotNull(reentryWave);
            assertNull(WaveLoadingController.getTransition(uuid));

            Set<ChunkPos> partialLoaded = new HashSet<>();
            partialExitView.forEach(partialLoaded::add);
            ChunkTrackingView prev = partialExitView;
            long t = 300L;
            while (true) {
                reentryWave.step(t++);
                ChunkTrackingView next = reentryWave.createTrackingView();
                List<ChunkPos> added = new ArrayList<>();
                List<ChunkPos> removed = new ArrayList<>();
                WaveChunkTrackingView.difference(prev, next, added::add, removed::add);
                if (t > 301L) {
                    assertTrue(added.isEmpty(), "Mid-exit re-entry shrink ticks must never add chunks");
                }
                partialLoaded.removeAll(removed);
                partialLoaded.addAll(added);
                prev = next;
                if (reentryWave.isComplete()) {
                    break;
                }
            }
            Set<ChunkPos> expectedArena = new HashSet<>();
            arenaView.forEach(expectedArena::add);
            assertEquals(expectedArena, partialLoaded);

            // 4. Low RD entering large arena skips shrink wave
            ArenaZone large = new ArenaZone("large", "Large", overworld, 0, 0, 12, 12, ArenaShape.SQUARE, 192, 192, 224, 224, 0, 128, 16, false);
            int lowRdStop = WaveLoadingController.computeEntryStopRadius(large, 0, 0);
            assertTrue(lowRdStop >= 12);
            WaveLoadingController.startEntryTransition(uuid, large, new ChunkPos(0, 0), 4, lowRdStop, 400L, ChunkTrackingView.of(new ChunkPos(0, 0), 4));
            assertNull(WaveLoadingController.getEntryTransition(uuid), "Low RD inside large arena must not start shrink wave");

            // 5. Arena-to-Arena transition
            ArenaZone otherArena = new ArenaZone("other", "Other", overworld, 20, 0, 5, 5, ArenaShape.CIRCLE, 80, 80, 112, 112, 0, 128, 16, false);
            ArenaChunkTrackingView otherView = otherArena.createTrackingView();
            ChunkPos tpOrigin = new ChunkPos(14, 0);
            int a2aStart = WaveLoadingController.computeBoundingRadiusFromPoint(arenaView, tpOrigin);
            int a2aStop = WaveLoadingController.computeEntryStopRadius(otherArena, tpOrigin.x, tpOrigin.z);
            assertTrue(a2aStart > a2aStop);

            // 6. Disjoint teleport & EMPTY view cleanup
            EntryWaveChunkTrackingView ew = new EntryWaveChunkTrackingView(arenaView, entryChunk, 12, oldView);
            Set<ChunkPos> ewSet = new HashSet<>();
            ew.forEach(ewSet::add);
            Set<ChunkPos> emptyAdded = new HashSet<>();
            Set<ChunkPos> emptyRemoved = new HashSet<>();
            WaveChunkTrackingView.difference(ew, ChunkTrackingView.EMPTY, emptyAdded::add, emptyRemoved::add);
            assertTrue(emptyAdded.isEmpty());
            assertEquals(ewSet, emptyRemoved);

            // 7. Recursive nesting guard
            EntryWaveChunkTrackingView nested = new EntryWaveChunkTrackingView(otherView, new ChunkPos(14, 0), 10, ew);
            assertEquals(arenaView, nested.retainedOldView(), "Nested EntryWaveChunkTrackingView must unwrap to inner ArenaChunkTrackingView");
        } finally {
            WaveLoadingController.clear();
        }
    }

    @Test
    @DisplayName("Client lock transition retains 100% of pre-entry outer chunks in ClientChunkCache, interpolates progress, and cleans up")
    void testClientLockTransitionRetentionAndLifecycle() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");
        ArenaZone zone = new ArenaZone("client_entry", "Client Entry", overworld, 0, 0, 5, 5, ArenaShape.CIRCLE, 80, 80, 112, 112, 0, 128, 16, false);
        int playerChunkX = 6;
        int playerChunkZ = 0;
        int effectiveRd = 14;

        ClientArenaState.resetToDefaults();
        try {
            int duration = ClientArenaState.computeLockTransitionDuration(zone, playerChunkX, playerChunkZ, effectiveRd);
            assertTrue(duration >= 10, "Duration must cover server shrink steps plus jitter buffer");
            int cacheRadius = ClientArenaState.computeLockTransitionCacheRadius(zone, playerChunkX, playerChunkZ, effectiveRd);
            assertTrue(cacheRadius >= effectiveRd + 6);

            // Verify MC ClientChunkCache storageRange(r) = max(2, r) + 3 around arenaCenter keeps 100% of oldView U arenaView inRange
            int storageRange = Math.max(2, cacheRadius) + 3;
            ChunkTrackingView oldView = ChunkTrackingView.of(new ChunkPos(playerChunkX, playerChunkZ), effectiveRd);
            oldView.forEach(pos -> assertTrue(
                    Math.abs(pos.x - zone.centerChunkX()) <= storageRange && Math.abs(pos.z - zone.centerChunkZ()) <= storageRange,
                    "Outer chunk " + pos + " must remain inRange of ClientChunkCache during entry transition"
            ));
            zone.createTrackingView().forEach(pos -> assertTrue(
                    Math.abs(pos.x - zone.centerChunkX()) <= storageRange && Math.abs(pos.z - zone.centerChunkZ()) <= storageRange,
                    "Arena chunk " + pos + " must remain inRange of ClientChunkCache"
            ));

            // Simulate active lock + lock transition countdown & progress interpolation
            ClientArenaState.setActiveZone(zone);
            ClientArenaState.beginLockTransition(zone, playerChunkX, playerChunkZ, effectiveRd);
            assertTrue(ClientArenaState.isLockTransitionActive());
            assertEquals(duration, ClientArenaState.getLockTransitionTicks());
            assertEquals(cacheRadius, ClientArenaState.getLockEntryCacheRadius());
            assertEquals(0.0F, ClientArenaState.getLockTransitionProgress(0.0F), 0.0001F);
            assertEquals(cacheRadius, ClientArenaState.computeClientChunkCacheRadius(
                    zone.chunkTrackingRadius(), effectiveRd, effectiveRd, zone, false, ClientArenaState.getLockEntryCacheRadius()));

            for (int t = 0; t < duration - 1; t++) {
                ClientArenaState.onClientTick();
                assertTrue(ClientArenaState.isLockTransitionActive());
                float p = ClientArenaState.getLockTransitionProgress(0.0F);
                assertTrue(p > 0.0F && p < 1.0F);
            }
            // Final tick completes lock transition
            ClientArenaState.onClientTick();
            assertFalse(ClientArenaState.isLockTransitionActive());
            assertEquals(0, ClientArenaState.getLockEntryCacheRadius());
            assertEquals(1.0F, ClientArenaState.getLockTransitionProgress(0.0F), 0.0001F);

            // Cross-dimension mismatch clears lock transition state cleanly
            ClientArenaState.beginLockTransition(zone, playerChunkX, playerChunkZ, effectiveRd);
            assertTrue(ClientArenaState.isLockTransitionActive());
            ClientArenaState.clearIfDimensionMismatch(nether);
            assertFalse(ClientArenaState.isLockTransitionActive());
            assertNull(ClientArenaState.getActiveZone());
            assertEquals(0, ClientArenaState.getLockEntryCacheRadius());

            // Low RD inside large arena produces duration 0
            ArenaZone huge = new ArenaZone("huge", "Huge", overworld, 0, 0, 14, 14, ArenaShape.SQUARE, 224, 224, 256, 256, 0, 128, 16, false);
            assertEquals(0, ClientArenaState.computeLockTransitionDuration(huge, 0, 0, 4));
        } finally {
            ClientArenaState.resetToDefaults();
        }
    }
}
