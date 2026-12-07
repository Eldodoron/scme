package com.eldodoron.Scme.core;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.network.C2SDismissedArenaActionPayload;
import com.eldodoron.Scme.network.S2CDismissedArenasSyncPayload;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

class PlayerDismissedArenasTest {

    @AfterEach
    void cleanup() {
        PlayerDismissedArenas.clearAll();
        ArenaActivationMode.resetRuntimeOverrides();
        ClientArenaState.resetToDefaults();
    }

    @Test
    void testDefaultGlobalActivationModeIsBossOnly() {
        ArenaActivationMode.resetRuntimeOverrides();
        assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getGlobalMode());

        ArenaActivationMode.setGlobalMode(ArenaActivationMode.Mode.ALWAYS_ON_ENTER);
        assertEquals(ArenaActivationMode.Mode.ALWAYS_ON_ENTER, ArenaActivationMode.getGlobalMode());

        ArenaActivationMode.resetRuntimeOverrides();
        assertEquals(ArenaActivationMode.Mode.BOSS_ONLY, ArenaActivationMode.getGlobalMode());
    }

    @Test
    void testDismissedArenaEntryKeyScopingAndFormatting() {
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");

        String owKey = DismissedArenaEntry.instanceKey(overworld, "boss_struct:minecraft:monument:14_-22");
        String owKeyUpper = DismissedArenaEntry.instanceKey("MINECRAFT:OVERWORLD", "BOSS_STRUCT:MINECRAFT:MONUMENT:14_-22");
        String netherKey = DismissedArenaEntry.instanceKey(nether, "boss_struct:minecraft:monument:14_-22");
        String otherMonumentKey = DismissedArenaEntry.instanceKey(overworld, "boss_struct:minecraft:monument:50_10");

        assertEquals(owKey, owKeyUpper);
        assertNotEquals(owKey, netherKey);
        assertNotEquals(owKey, otherMonumentKey);
        assertEquals("", DismissedArenaEntry.instanceKey((String) null, "zone"));
        assertEquals("", DismissedArenaEntry.instanceKey("minecraft:overworld", "  "));

        DismissedArenaEntry entry = new DismissedArenaEntry(
                "minecraft:overworld",
                "boss_struct:minecraft:monument:10_-5",
                "Ocean Monument",
                10,
                -5
        );
        assertEquals(168, entry.centerBlockX());
        assertEquals(-72, entry.centerBlockZ());
        assertEquals("Overworld", entry.formattedDimensionName());
        assertEquals("The Nether", new DismissedArenaEntry("minecraft:the_nether", "z", "Z", 0, 0).formattedDimensionName());
        assertEquals("The End", new DismissedArenaEntry("minecraft:the_end", "z", "Z", 0, 0).formattedDimensionName());
        assertEquals("Twilight Forest", new DismissedArenaEntry("twilightforest:twilight_forest", "z", "Z", 0, 0).formattedDimensionName());
    }

    @Test
    void testPerPlayerAndPerInstanceIsolation() {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");
        ResourceLocation nether = ResourceLocation.withDefaultNamespace("the_nether");

        String monumentA = "boss_struct:minecraft:monument:14_-22";
        String monumentB = "boss_struct:minecraft:monument:50_10";

        assertTrue(PlayerDismissedArenas.dismissInMemory(
                playerA, new DismissedArenaEntry("minecraft:overworld", monumentA, "Ocean Monument", 14, -22)
        ));
        assertFalse(PlayerDismissedArenas.dismissInMemory(
                playerA, new DismissedArenaEntry("minecraft:overworld", monumentA, "Ocean Monument", 14, -22)
        ), "Duplicate dismiss should return false");

        assertTrue(PlayerDismissedArenas.isDismissed(playerA, overworld, monumentA));
        assertFalse(PlayerDismissedArenas.isDismissed(playerB, overworld, monumentA), "Must not affect other players");
        assertFalse(PlayerDismissedArenas.isDismissed(playerA, overworld, monumentB), "Must not affect other structures of same type");
        assertFalse(PlayerDismissedArenas.isDismissed(playerA, nether, monumentA), "Must not affect other dimensions");

        assertTrue(PlayerDismissedArenas.restoreInMemory(playerA, "minecraft:overworld", monumentA));
        assertFalse(PlayerDismissedArenas.isDismissed(playerA, overworld, monumentA));
        assertTrue(PlayerDismissedArenas.getEntriesForPlayer(playerA).isEmpty());
    }

    @Test
    void testSavedDataNbtRoundTripAndPerPlayerCap() {
        UUID player1 = UUID.randomUUID();
        UUID player2 = UUID.randomUUID();

        DismissedArenasSavedData data = new DismissedArenasSavedData();
        DismissedArenaEntry e1 = new DismissedArenaEntry("minecraft:overworld", "boss_struct:minecraft:mansion:4_8", "Woodland Mansion", 4, 8);
        DismissedArenaEntry e2 = new DismissedArenaEntry("minecraft:the_end", "end_main_island", "Main End Island", 0, 0);
        DismissedArenaEntry e3 = new DismissedArenaEntry("minecraft:overworld", "boss_struct:cataclysm:burning_arena:10_10", "Burning Arena", 10, 10);

        assertTrue(data.dismiss(player1, e1));
        assertTrue(data.dismiss(player1, e2));
        assertTrue(data.dismiss(player2, e3));

        CompoundTag savedTag = data.save(new CompoundTag(), null);
        DismissedArenasSavedData loaded = DismissedArenasSavedData.load(savedTag, null);

        assertEquals(List.of(e1, e2), loaded.getEntriesForPlayer(player1));
        assertEquals(List.of(e3), loaded.getEntriesForPlayer(player2));

        assertTrue(loaded.restore(player1, "minecraft:overworld", "boss_struct:minecraft:mansion:4_8"));
        assertEquals(List.of(e2), loaded.getEntriesForPlayer(player1));

        // Verify per-player cap enforcement
        UUID cappedPlayer = UUID.randomUUID();
        DismissedArenasSavedData capData = new DismissedArenasSavedData();
        for (int i = 0; i < DismissedArenasSavedData.MAX_DISMISSED_PER_PLAYER; i++) {
            assertTrue(capData.dismiss(cappedPlayer, new DismissedArenaEntry("minecraft:overworld", "zone_" + i, "Zone " + i, i, 0)));
        }
        assertFalse(capData.dismiss(cappedPlayer, new DismissedArenaEntry("minecraft:overworld", "zone_overflow", "Overflow", 999, 0)));
    }

    @Test
    void testDetermineReleaseReasonReturnsDismissedWithoutBossScan() {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();
        ResourceLocation overworld = ResourceLocation.withDefaultNamespace("overworld");

        ArenaZone structureZone = new ArenaZone(
                "boss_struct:cataclysm:burning_arena:0_0",
                "Burning Arena",
                overworld,
                0, 0,
                6, 96, 128, false
        );
        ArenaZone manualZone = ArenaLockManager.createQuickLockZone(overworld, 0, 0, 6);

        PlayerDismissedArenas.dismissInMemory(playerA, DismissedArenaEntry.fromZone(structureZone));
        // Even if a manual zone happens to share an ID check, manual locks are exempt
        PlayerDismissedArenas.dismissInMemory(playerA, new DismissedArenaEntry(
                manualZone.dimensionId().toString(), manualZone.id(), manualZone.displayName(), 0, 0
        ));

        AtomicBoolean bossSupplierCalled = new AtomicBoolean(false);
        assertEquals("DISMISSED", ArenaDetector.determineReleaseReason(
                playerA, overworld, 8.0, 64.0, 8.0, structureZone, () -> {
                    bossSupplierCalled.set(true);
                    return true;
                }
        ));
        assertFalse(bossSupplierCalled.get(), "Dismissed zone release must skip boss entity scan");

        // Player B is not dismissed -> normal MODE_DENIED when boss is present
        assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                playerB, overworld, 8.0, 64.0, 8.0, structureZone, () -> true
        ));

        // Manual lock is never dismissed
        assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                playerA, overworld, 8.0, 64.0, 8.0, manualZone, () -> false
        ));

        // Restoring returns normal evaluation
        PlayerDismissedArenas.restoreInMemory(playerA, overworld.toString(), structureZone.id());
        assertEquals("MODE_DENIED", ArenaDetector.determineReleaseReason(
                playerA, overworld, 8.0, 64.0, 8.0, structureZone, () -> true
        ));
    }

    @Test
    void testClientArenaStatePreservesDismissedListAcrossDimensionClear() {
        DismissedArenaEntry entry = new DismissedArenaEntry(
                "minecraft:overworld", "boss_struct:minecraft:monument:2_3", "Ocean Monument", 2, 3
        );
        ClientArenaState.setDismissedArenas(List.of(entry));
        assertTrue(ClientArenaState.isDismissedLocally("minecraft:overworld", "boss_struct:minecraft:monument:2_3"));

        // Dimension clear must NOT wipe per-world dismissed list
        ClientArenaState.clear();
        assertEquals(1, ClientArenaState.getDismissedArenas().size());

        // Optimistic add/remove deduplication
        ClientArenaState.addDismissedArenaLocal(entry);
        assertEquals(1, ClientArenaState.getDismissedArenas().size());

        ClientArenaState.removeDismissedArenaLocal("minecraft:overworld", "boss_struct:minecraft:monument:2_3");
        assertTrue(ClientArenaState.getDismissedArenas().isEmpty());

        ClientArenaState.addDismissedArenaLocal(entry);
        ClientArenaState.clearDismissedArenas();
        assertTrue(ClientArenaState.getDismissedArenas().isEmpty());
    }

    @Test
    void testNetworkPayloadStreamCodecRoundTrip() {
        DismissedArenaEntry entry1 = new DismissedArenaEntry(
                "minecraft:overworld", "boss_struct:minecraft:mansion:12_-4", "Woodland Mansion", 12, -4
        );
        DismissedArenaEntry entry2 = new DismissedArenaEntry(
                "minecraft:the_end", "end_main_island", "Main End Island", 0, 0
        );

        S2CDismissedArenasSyncPayload syncOut = new S2CDismissedArenasSyncPayload(List.of(entry1, entry2));
        ByteBuf buf = Unpooled.buffer();
        try {
            S2CDismissedArenasSyncPayload.STREAM_CODEC.encode(buf, syncOut);
            S2CDismissedArenasSyncPayload syncIn = S2CDismissedArenasSyncPayload.STREAM_CODEC.decode(buf);
            assertEquals(syncOut.entries(), syncIn.entries());
            assertEquals(0, buf.readableBytes());
        } finally {
            buf.release();
        }

        C2SDismissedArenaActionPayload actionOut = C2SDismissedArenaActionPayload.restore(
                "minecraft:overworld", "boss_struct:minecraft:mansion:12_-4"
        );
        ByteBuf actionBuf = Unpooled.buffer();
        try {
            C2SDismissedArenaActionPayload.STREAM_CODEC.encode(actionBuf, actionOut);
            C2SDismissedArenaActionPayload actionIn = C2SDismissedArenaActionPayload.STREAM_CODEC.decode(actionBuf);
            assertEquals(actionOut, actionIn);
            assertEquals(0, actionBuf.readableBytes());
        } finally {
            actionBuf.release();
        }
    }
}
