# Java API Guide (`com.eldodoron.scme.api.*`)

**Navigation:** [Wiki Home](./README.md) · **Java API Guide** · [Datapack Guide](./datapacks.md) · [KubeJS 7.2 Guide](./kubejs.md)

---

SCME's Java API allows NeoForge 1.21.1 mods to register structure profiles, report boss combat states, bind ephemeral or persistent arenas to entities, listen to or veto player arena locks, update active multi-player arenas, and read arena state on the client without loading client-only classes on dedicated servers.

Public API packages:
- `com.eldodoron.scme.api` — Builders, views, specs, enums, and `ScmeApi`
- `com.eldodoron.scme.api.event` — Server lifecycle and reload events on `NeoForge.EVENT_BUS`
- `com.eldodoron.scme.api.client` — Client query API (`ScmeClientApi`) and client events (`ScmeClientArenaEvent`)

---

## Table of Contents

1. [Gradle & `neoforge.mods.toml` Setup](#1-gradle--neoforgemodstoml-setup)
2. [Core Contracts & Builders](#2-core-contracts--builders)
   - [`ArenaView` & `ArenaZone`](#arenaview--arenazone)
   - [`ArenaVisuals`](#arenavisuals)
   - [`ArenaZoneBuilder`](#arenazonebuilder)
   - [`StructureProfileSpec`](#structureprofilespec)
3. [Registration Lifecycles](#3-registration-lifecycles)
4. [Entity-Bound Arenas (`BoundArenaSpec`, `AnchorMode` & `AttachmentType`)](#4-entity-bound-arenas-boundarenaspec-anchormode--attachmenttype)
5. [Boss Combat State Tracking (`BossStateProvider`)](#5-boss-combat-state-tracking-bossstateprovider)
6. [Dynamic Arena Providers](#6-dynamic-arena-providers)
7. [NeoForge Events (`ScmeArenaEvent` & `ScmeReloadEvent`)](#7-neoforge-events-scmearenaevent--scmereloadevent)
8. [Spatial Queries & Manual Locks](#8-spatial-queries--manual-locks)
9. [Live Arena Mutations & `ShrinkPolicy`](#9-live-arena-mutations--shrinkpolicy)
10. [Client API (`ScmeClientApi` & `ScmeClientArenaEvent`)](#10-client-api-scmeclientapi--scmeclientarenaevent)

---

## 1. Gradle & `neoforge.mods.toml` Setup

Declare SCME as an optional `compileOnly` dependency and guard calls behind `ModList.get().isLoaded("scme")` so your mod runs with or without SCME installed.

### `build.gradle`

```groovy
repositories {
    // Option A: Modrinth Maven
    exclusiveContent {
        forRepository {
            maven { url = "https://api.modrinth.com/maven" }
        }
        filter {
            includeGroup "maven.modrinth"
        }
    }
    // Option B: Local /libs folder during development
    flatDir {
        dirs "libs"
    }
}

dependencies {
    compileOnly "maven.modrinth:scme:2.1.0"
    // Or from local libs/:
    // compileOnly "com.eldodoron.scme:scme:2.1.0"
}
```

### `META-INF/neoforge.mods.toml`

```toml
[[dependencies.your_mod_id]]
    modId="scme"
    type="optional"
    versionRange="[2.1.0,)"
    ordering="AFTER"
    side="BOTH"
```

### Isolated Compatibility Entrypoint

Keep all `com.eldodoron.scme.*` imports inside a separate compatibility class so the JVM does not load SCME classes when SCME is absent:

```java
package com.example.mymod;

import com.example.mymod.compat.MyModScmeCompat;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

@Mod("mymod")
public class MyMod {
    public MyMod(IEventBus modBus) {
        if (ModList.get().isLoaded("scme")) {
            MyModScmeCompat.registerEvents();
        }
        modBus.addListener(this::onCommonSetup);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        if (ModList.get().isLoaded("scme")) {
            // Thread-safe: Lifecycle 1 registrations do not require enqueueWork()
            MyModScmeCompat.initModDefaults();
        }
    }
}
```

---

## 2. Core Contracts & Builders

### `ArenaView` & `ArenaZone`

`com.eldodoron.scme.api.ArenaView` is the read-only public interface for active and registered arenas, implemented by `com.eldodoron.scme.core.ArenaZone`.

| `ArenaView` Getter | Return Type | Description |
| :--- | :--- | :--- |
| `getId()` | `String` | Live instance ID (e.g. `boss_struct:cataclysm:burning_arena:10_20` or `entity_bound:myboss:<uuid>`). |
| `getProfileId()` | `@Nullable ResourceLocation` | Template or structure profile ID (e.g. `cataclysm:burning_arena`), or `null` if unset. |
| `getDisplayName()` | `String` | Display name shown in the HUD and debug telemetry. |
| `getDimensionId()` | `ResourceLocation` | Target dimension ID (e.g. `minecraft:overworld`, `minecraft:the_end`). |
| `getCenterChunkX()` / `getCenterChunkZ()` | `int` | Pinned arena center chunk coordinates. |
| `getCenterBlockX()` / `getCenterBlockZ()` | `int` | Center block coordinates (`(chunk << 4) + 8`). |
| `getChunkRadius()` / `getChunkRadiusZ()` | `int` | Horizontal chunk radii (`2..32`). Equal unless `shape == ArenaShape.RECTANGLE`. |
| `getShape()` | `ArenaShape` | `CIRCLE`, `SQUARE`, `DIAMOND`, or `RECTANGLE`. |
| `getEnterRadiusBlocks()` / `getEnterRadiusBlocksZ()` | `int` | Horizontal activation threshold from arena center (in blocks). |
| `getExitRadiusBlocks()` / `getExitRadiusBlocksZ()` | `int` | Horizontal hysteresis release boundary (`>= enterRadius + 8`). |
| `getMinBlockY()` / `getMaxBlockY()` | `int` | Vertical activation bounds (`-1024..1024` for open-sky/unbounded). |
| `getVerticalExitBufferBlocks()` | `int` | Vertical hysteresis release margin (`4..64` blocks). |
| `isManualLock()` | `boolean` | `true` if forced manually via `/scme here`, F9, or `forceManualLock`. |
| `getVisuals()` | `ArenaVisuals` | Per-field border style, color, and alpha overrides (`ArenaVisuals.EMPTY` if none). |
| `getMetadata()` | `Map<String, String>` | Unmodifiable synced key/value metadata map. |
| `getMetadataValue(String key)` | `@Nullable String` | Value for `key`, or `null` if absent. |

> [!IMPORTANT]
> **Network Metadata Caps:** Synced metadata on `ArenaZone` and `S2CArenaLockSyncPayload` is capped on both server and client to **`32` entries**, **keys `<= 64` characters**, and **values `<= 128` characters** (`ArenaZone.MAX_METADATA_ENTRIES`, `MAX_METADATA_KEY_LENGTH`, `MAX_METADATA_VALUE_LENGTH`).

To copy and modify an existing `ArenaZone`, call `zone.toBuilder()` (or `ArenaZoneBuilder.fromZone(zone)`). Note that non-`RECTANGLE` zones normalize `chunkRadiusZ` to `chunkRadius` when built; call `.radiusXZ(rx, rz)` if switching a built zone to `RECTANGLE` with asymmetric dimensions.

---

### `ArenaVisuals`

`com.eldodoron.scme.api.ArenaVisuals` holds optional per-field overrides for SCME's 3D proximity border. Unset fields fall back to the structure profile or client config, and local client `OFF` settings still take priority.

```java
ArenaVisuals phase2Visuals = ArenaVisuals.builder()
        .borderStyle(ArenaBorderStyle.HEX_SHIELD)
        .borderColor("#FF2A00")
        .borderAlpha(0.90f)
        .build();

// Merge higher-precedence visuals over a fallback:
ArenaVisuals merged = phase2Visuals.mergeOver(baseVisuals);
```

* Factories & Codec: `ArenaVisuals.EMPTY`, `ArenaVisuals.of(style, color, alpha)`, `ArenaVisuals.builder()`, `visuals.toBuilder()`, `ArenaVisuals.CODEC`.
* `ArenaBorderStyle` values (`com.eldodoron.scme.core.ArenaBorderStyle`): `DEFAULT`, `WORLD_BORDER`, `BARRIER_ICONS`, `HEX_SHIELD`, `PLAIN_COLORED_BARRIER`, `PILLARS`, `HYBRID`, `OFF`.

---

### `ArenaZoneBuilder`

Create an `ArenaZoneBuilder` via `ScmeApi.arenaBuilder(id, dimensionId, centerChunkX, centerChunkZ)`:

```java
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.resources.ResourceLocation;

ArenaZone colosseum = ScmeApi.arenaBuilder(
        "mymod:sun_colosseum_main",
        ResourceLocation.withDefaultNamespace("overworld"),
        12, -8 // centerChunkX, centerChunkZ
)
        .profileId(ResourceLocation.fromNamespaceAndPath("mymod", "sun_colosseum"))
        .displayName("Sun Colosseum")
        .shape(ArenaShape.CIRCLE)
        .radius(8)                     // or .radiusXZ(10, 6) for ArenaShape.RECTANGLE
        .enterRadius(112)              // defaults to radius * 16 if omitted (or .enterRadiusXZ(x, z))
        .exitRadius(136)               // defaults to enterRadius + 16 if omitted (or .exitRadiusXZ(x, z))
        .yBounds(55, 140)              // defaults to (-1024, 1024)
        .verticalExitBuffer(12)        // defaults to 10 (clamped 4..64)
        .borderStyle(ArenaBorderStyle.HYBRID)
        .borderColor("#FFB300")
        .borderAlpha(0.85f)
        .meta("boss_tier", "mythic")   // or .metadata(Map.of(...)), .clearMetadata()
        .build();
```

---

### `StructureProfileSpec`

`com.eldodoron.scme.api.StructureProfileSpec` defines a structure profile using a typed record, builder (`ScmeApi.structureProfileBuilder(structureId)`), and Mojang `Codec` (`StructureProfileSpec.CODEC`).

```java
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.StructureProfileSpec;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import net.minecraft.resources.ResourceLocation;

StructureProfileSpec citadelSpec = ScmeApi.structureProfileBuilder(
        ResourceLocation.fromNamespaceAndPath("mymod", "obsidian_citadel")
)
        .displayName("Obsidian Citadel")
        .shape(ArenaShape.RECTANGLE)
        .customRadiusXZ(0, 0)              // 0 = Auto-Fit structure BoundingBox (or 2..32 for fixed radius)
        .horizontalPadding(4, 32)          // enterPadding = 4 blocks, exitBuffer = 32 blocks (min 8)
        .verticalPadding(0, 12)            // vEnter = 0, vExit = 12 blocks (clamped 4..64)
        .extraSkyHeadroom(24)              // extra ceiling above structure top (clamped 0..128)
        .defaultMode(ArenaActivationMode.Mode.BOSS_ONLY)
        .borderStyle(ArenaBorderStyle.HEX_SHIELD)
        .borderColor("#9C27B0")
        .borderAlpha(0.80f)
        .build();
```

> [!TIP]
> **Auto-Fit vs. Fixed Radius:** Setting `.customRadius(0)` / `.customRadiusXZ(0, 0)` (the default) computes the chunk-quantized arena size from each generated structure instance's `BoundingBox`. Set `2..32` when you want a fixed chunk radius regardless of jigsaw piece layout (`1` clamps to `2`).

---

## 3. Registration Lifecycles

`ScmeApi` separates registrations into three lifecycles so world-specific or reloadable entries do not persist into other saves:

| Lifecycle | When to Call | Cleared / Replaced When | `ScmeApi` Methods |
| :--- | :--- | :--- | :--- |
| **1. JVM / Mod-Lifetime** | `FMLCommonSetupEvent` (thread-safe across parallel mod setup) | Lives for JVM lifetime (overridable by Datapacks, KubeJS, and User Config) | `registerModStructureProfile(StructureProfileSpec)`<br>`registerModDefaultMode(String, Mode)`<br>`registerBossStateProvider(ResourceLocation, BossStateProvider)`<br>`registerDynamicProvider(ResourceLocation, [int,] DynamicArenaProvider)`<br>`registerModArena(ArenaZone)` |
| **2. Reload-Scoped** | `ScmeReloadEvent` on `NeoForge.EVENT_BUS` | Replaced on datapack `/reload` and cleared on server stop | `ScmeReloadEvent#registerStructureProfile`<br>`ScmeReloadEvent#registerArena`<br>`ScmeReloadEvent#setDefaultMode` / `setDefaultModMode` |
| **3. World / Runtime & Entity-Bound** | During gameplay (entity spawn, block/altar activation, dungeon generator) | Cleared on `ServerStoppedEvent` (or persisted via NeoForge `AttachmentType` if `.persistent(true)`) | `registerArena(ArenaZone)` / `unregisterArena(String)`<br>`bindArenaToEntity(LivingEntity, BoundArenaSpec)`<br>`unbindArenaFromEntity(UUID)` |

### Registering Mod Defaults (`FMLCommonSetupEvent`)

```java
// Register a structure profile and its default BOSS_ONLY mode:
ScmeApi.registerModStructureProfile(citadelSpec);

// Or set a default mode for a mod namespace ("mod:<namespace>" or "area:<id>"):
ScmeApi.registerModDefaultMode("mod:mymod", ArenaActivationMode.Mode.BOSS_ONLY);
```

---

## 4. Entity-Bound Arenas (`BoundArenaSpec`, `AnchorMode` & `AttachmentType`)

For roaming bosses, altar-summoned bosses, or encounters not tied to a worldgen `StructureStart`, bind an arena to a `LivingEntity` via `ScmeApi.bindArenaToEntity(entity, spec)`.

### Behavior
1. **UUID Deduplication:** Calling `bindArenaToEntity` again on the same entity updates its active arena in-place (`entity_bound:<idPrefix>:<uuid>` or `entity_bound:<uuid>`).
2. **Chunk Unload Handling:** Holds a `WeakReference<LivingEntity>` and listens to `EntityLeaveLevelEvent`. On `UNLOADED_TO_CHUNK` or `UNLOADED_WITH_PLAYER`, SCME drops the in-memory reference without deleting persistent attachment data.
3. **Persistent `AttachmentType` (`scme:bound_arena`):** When `.persistent(true)` is set on `BoundArenaSpec`, SCME stores the spec on the entity via `ScmeAttachments.BOUND_ARENA` (`BoundArenaSpec.CODEC`) and re-binds the arena on `EntityJoinLevelEvent` when the chunk reloads. Live mutations (`updateArenaBounds`, `updateArenaVisuals`, `updateArenaMetadata`) also update the stored attachment. On `KILLED` or `DISCARDED`, the attachment and binding are removed.
4. **Death-Phase Unlock:** Players unlock with `ReleaseReason.BOSS_DEFEATED` as soon as the boss dies, enters `isDeadOrDying()` / `isDying()`, or returns `BossState.DEFEATED`, without waiting for corpse removal.
5. **Anchor Modes (`AnchorMode`):**
   - `AnchorMode.FIXED_AT_BIND` *(default)*: Pins the arena center to the chunk where the boss was bound so movement inside the room does not shift chunks.
   - `AnchorMode.RECENTER_ON_THRESHOLD`: Re-anchors the arena only if the boss moves farther than `recenterThresholdBlocks` (min `16`, default `48`) after `recenterCooldownTicks` (default `40` ticks), applying `recenterShrinkPolicy` (`ShrinkPolicy.GRACE_BOUNDARY` by default so boss teleports do not drop players with `EXITED_BOUNDS`).

### Example: Persistent Roaming Boss Arena

```java
import com.eldodoron.scme.api.AnchorMode;
import com.eldodoron.scme.api.BoundArenaSpec;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.ShrinkPolicy;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaShape;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;

public static void onSunTitanAwakened(LivingEntity boss) {
    BoundArenaSpec spec = ScmeApi.boundArenaBuilder()
            .idPrefix("sun_titan")
            .profileId(ResourceLocation.fromNamespaceAndPath("mymod", "sun_titan_arena"))
            .displayName("Sun Titan Encounter")
            .shape(ArenaShape.CIRCLE)
            .radius(9)
            .enterRadius(136)
            .exitRadius(160)
            .yBounds((int) boss.getY() - 24, (int) boss.getY() + 64)
            .verticalExitBuffer(16)
            .anchorMode(AnchorMode.RECENTER_ON_THRESHOLD)
            .recenterThreshold(48)
            .recenterCooldownTicks(60)
            .recenterShrinkPolicy(ShrinkPolicy.GRACE_BOUNDARY)
            .persistent(true)
            .requireBossActive(true)
            .borderStyle(ArenaBorderStyle.HYBRID)
            .borderColor("#FF6D00")
            .borderAlpha(0.85f)
            .meta("phase", "1")
            .build();

    ScmeApi.bindArenaToEntity(boss, spec);
}
```

To remove an entity-bound arena manually before death, call `ScmeApi.unbindArenaFromEntity(boss.getUUID())`.

---

## 5. Boss Combat State Tracking (`BossStateProvider`)

Some modded bosses sit in structures as inactive statues or pedestals with `health > 0` before awakening, or play multi-second death animations before despawning. Register a `BossStateProvider` during `FMLCommonSetupEvent` to report those states directly:

| `BossState` | Meaning in SCME |
| :--- | :--- |
| `NOT_MATCHED` | Provider does not handle this entity; SCME checks remaining providers or falls back to `#scme:boss_entities` and built-in checks. |
| `DORMANT` | Entity is a boss, but currently inactive/unawakened. Prevents premature `BOSS_ONLY` locks. |
| `ACTIVE` | Boss is awake and in combat. Triggers and holds `BOSS_ONLY` locks. |
| `DEFEATED` | Boss is defeated (including death animations). Unlocks players with `ReleaseReason.BOSS_DEFEATED`. |

```java
import com.eldodoron.scme.api.BossState;
import com.eldodoron.scme.api.ScmeApi;
import net.minecraft.resources.ResourceLocation;

ScmeApi.registerBossStateProvider(
        ResourceLocation.fromNamespaceAndPath("mymod", "boss_lifecycle"),
        (entity, context) -> {
            if (!(entity instanceof MyCustomBossEntity boss)) {
                return BossState.NOT_MATCHED;
            }
            if (boss.isPlayingVictoryDeathCutscene() || boss.isDeadOrDying()) {
                return BossState.DEFEATED;
            }
            if (boss.isSleepingStatue()) {
                return BossState.DORMANT;
            }
            return BossState.ACTIVE;
        }
);
```

`ArenaContext` provides `@Nullable` getters for `level()`, `dimensionId()`, `zoneId()`, `profileId()`, `arena()` (`ArenaView`), and `triggeringPlayer()`.

---

## 6. Dynamic Arena Providers

For procedural pocket dimensions, instanced raid rooms, or dynamic bounds not backed by static coordinates or worldgen structures, register a `ScmeApi.DynamicArenaProvider`:

```java
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.core.ArenaShape;
import net.minecraft.resources.ResourceLocation;

ScmeApi.registerDynamicProvider(
        ResourceLocation.fromNamespaceAndPath("mymod", "raid_instance_detector"),
        100, // Higher priority runs first; ties break by ResourceLocation
        (player, currentLock) -> MyRaidManager.getActiveRaidAt(player.serverLevel(), player.blockPosition())
                .map(raid -> ScmeApi.arenaBuilder(
                                "mymod_raid:" + raid.id(),
                                player.serverLevel().dimension().location(),
                                raid.centerChunkX(),
                                raid.centerChunkZ()
                        )
                        .displayName("Instanced Raid: " + raid.title())
                        .shape(ArenaShape.SQUARE)
                        .radius(raid.chunkRadius())
                        .build()
                )
);
```

---

## 7. NeoForge Events (`ScmeArenaEvent` & `ScmeReloadEvent`)

SCME posts lifecycle events on **`NeoForge.EVENT_BUS`** (`net.neoforged.neoforge.common.NeoForge.EVENT_BUS`).

### Server Player Arena Events (`ScmeArenaEvent`)

| Event Class | Cancellable? | Key Methods | When It Fires |
| :--- | :---: | :--- | :--- |
| `ScmeArenaEvent.PreEnter` | **Yes** (`ICancellableEvent`) | `getPlayer()`, `getZone()`, `setZone(ArenaZone)`, `cancel()`, `setCancelCooldownTicks(int)`, `cancelUntilExit()` | Before locking a player into an arena. |
| `ScmeArenaEvent.Enter` | No | `getPlayer()`, `getZone()`, `getPreviousZone()` (`@Nullable`) | After the arena lock engages and syncs. |
| `ScmeArenaEvent.Exit` | No | `getPlayer()`, `getZone()`, `getReason()` (`ReleaseReason`) | After an active lock releases. |
| `ScmeArenaEvent.Update` | No | `getPlayer()`, `getPreviousZone()`, `getNewZone()` / `getZone()` | When an active lock changes in-place (resize, recenter, visuals, metadata). |

#### `PreEnter` Cancellation Modes & Zone Mutation
* **`event.cancel()` (Default 50-Tick Cooldown):** Vetoes the lock attempt and suppresses re-checks for `(player, zone.id())` for `50` ticks (`2.5s`, configurable via `event.setCancelCooldownTicks(ticks)`). Useful when a player may satisfy a stage, quest, or altar requirement while already standing inside the room.
* **`event.cancelUntilExit()`:** Vetoes and suppresses re-checks for that arena until the player walks outside its exit boundary or changes dimensions.
* **`event.setZone(ArenaZone)`:** Replaces the candidate `ArenaZone` (for example, adjusting radius or attaching metadata). SCME re-checks that the player is inside the updated zone before locking and syncing.

#### `ReleaseReason` Values
`EXITED_BOUNDS`, `BOSS_DEFEATED`, `MANUAL_RELEASE`, `DIMENSION_CHANGE`, `ARENA_REMOVED`, `DISABLED`, `DISCONNECTED`, `UNKNOWN`.

```java
import com.eldodoron.scme.api.ReleaseReason;
import com.eldodoron.scme.api.event.ScmeArenaEvent;
import net.neoforged.neoforge.common.NeoForge;

public static void registerEvents() {
    NeoForge.EVENT_BUS.addListener((ScmeArenaEvent.PreEnter event) -> {
        var player = event.getPlayer();
        var zone = event.getZone();

        if ("mymod:sun_colosseum".equals(String.valueOf(zone.getProfileId()))) {
            if (!MyProgression.hasUnlockedColosseum(player)) {
                event.cancel();
                return;
            }
            event.setZone(zone.toBuilder()
                    .meta("music_track", "mymod:music.sun_colosseum")
                    .build());
        }
    });

    NeoForge.EVENT_BUS.addListener((ScmeArenaEvent.Exit event) -> {
        if (event.getReason() == ReleaseReason.BOSS_DEFEATED) {
            // Grant encounter reward
        }
    });
}
```

### Reload Event (`ScmeReloadEvent`)

Fired on the main server thread at the end of datapack load and `/reload` after `scme_structure_profiles` and `scme_arenas` JSONs are parsed, before SCME commits the reload layer and syncs to clients:

```java
import com.eldodoron.scme.api.event.ScmeReloadEvent;
import com.eldodoron.scme.core.ArenaActivationMode;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;

NeoForge.EVENT_BUS.addListener((ScmeReloadEvent event) -> {
    ResourceLocation oldId = ResourceLocation.fromNamespaceAndPath("othermod", "old_dungeon");
    if (event.getStructureProfiles().containsKey(oldId)) {
        event.removeStructureProfile(oldId);
    }

    event.setDefaultModMode("mymod", ArenaActivationMode.Mode.BOSS_ONLY);
});
```

---

## 8. Spatial Queries & Manual Locks

Query active locks or check whether chunks and block positions fall inside an active arena on the server:

```java
// Player queries & manual lock overrides:
boolean locked = ScmeApi.hasActiveArena(serverPlayer);
Optional<ArenaZone> active = ScmeApi.getActiveArena(serverPlayer);
ScmeApi.forceManualLock(serverPlayer, customZone.toBuilder().manualLock(true).build());
ScmeApi.releaseManualLock(serverPlayer);

// World & instance queries:
boolean chunkPinned = ScmeApi.isChunkInActiveArena(serverLevel, new ChunkPos(chunkX, chunkZ));
List<ArenaView> arenasHere = ScmeApi.getActiveArenasContaining(serverLevel, blockPos);
List<ServerPlayer> fighters = ScmeApi.getPlayersInArena(instanceId);
List<ServerPlayer> inCataclysm = ScmeApi.getPlayersInProfile("cataclysm:burning_arena");
```

---

## 9. Live Arena Mutations & `ShrinkPolicy`

During multi-phase fights, you can resize an active arena, change border visuals, or update metadata. Each mutation method updates all players currently locked to `instanceId`, fires `ScmeArenaEvent.Update` (server) and `ScmeClientArenaEvent.Updated` (client), and sends `S2CArenaLockSyncPayload`.

### `ShrinkPolicy` Options

| `ShrinkPolicy` | Behavior |
| :--- | :--- |
| `PULL_INWARD` | Moves locked players who fall outside the new boundary inward into the updated arena and keeps their lock active. |
| `GRACE_BOUNDARY` | Holds a temporary grace boundary covering the player's current position so shrinking or boss recentering does not trigger `EXITED_BOUNDS`. |
| `RELEASE_OUTSIDE` | Unlocks any player standing outside the new exit boundary with `ReleaseReason.EXITED_BOUNDS`. |

### Live Mutation Example (Phase 2)

```java
import com.eldodoron.scme.api.ArenaVisuals;
import com.eldodoron.scme.api.ScmeApi;
import com.eldodoron.scme.api.ShrinkPolicy;
import com.eldodoron.scme.core.ArenaBorderStyle;

public static void triggerPhaseTwo(String arenaInstanceId) {
    // 1. Shrink arena radius to 5 chunks and pull outer players inward:
    ScmeApi.updateArenaBounds(arenaInstanceId, 5, ShrinkPolicy.PULL_INWARD);
    // Also supports rectangular: updateArenaBounds(id, rx, rz, policy) or ArenaZone: updateArenaBounds(id, newZone, policy)

    // 2. Switch border to crimson HEX_SHIELD:
    ScmeApi.updateArenaVisuals(
            arenaInstanceId,
            ArenaVisuals.of(ArenaBorderStyle.HEX_SHIELD, "#FF1744", 0.92f)
    );

    // 3. Broadcast phase metadata to locked clients:
    ScmeApi.putArenaMetadata(arenaInstanceId, "phase", "2");
    ScmeApi.putArenaMetadata(arenaInstanceId, "boss_music", "mymod:music.sun_titan_phase2");
}
```

*(Use `ScmeApi.removeArenaMetadata(instanceId, key)` or `ScmeApi.updateArenaMetadata(instanceId, fullMap)` to remove or replace metadata keys.)*

---

## 10. Client API (`ScmeClientApi` & `ScmeClientArenaEvent`)

HUD mods, minimaps, and client audio mods can read the local player's synced arena state and listen for lock changes via `com.eldodoron.scme.api.client.*`.

> [!NOTE]
> **Dedicated-Server Classloading:** `ScmeClientApi` and `ScmeClientArenaEvent` do not import `net.minecraft.client.*` classes. Calling `ScmeClientApi` on `Dist.DEDICATED_SERVER` returns unlocked/empty defaults without `ClassNotFoundException`.

### `ScmeClientApi` Methods

| Method | Return Type | Description |
| :--- | :--- | :--- |
| `ScmeClientApi.isLocked()` | `boolean` | `true` if the local client is currently locked into an SCME arena. |
| `ScmeClientApi.getActiveArena()` | `Optional<ArenaView>` | Active `ArenaView` on the client, or `Optional.empty()`. |
| `ScmeClientApi.getActiveArenaOrNull()` | `@Nullable ArenaView` | Nullable accessor for render loops. |
| `ScmeClientApi.getDistanceToEdge(Vec3 pos)` | `double` | 3D distance in blocks from `pos` to the nearest exit wall/ceiling/floor (`Double.POSITIVE_INFINITY` if unlocked). |
| `ScmeClientApi.getActiveBorderStyle()` | `ArenaBorderStyle` | Resolved border style (respecting local client `OFF` settings). |
| `ScmeClientApi.getActiveBorderColor()` | `int` | Resolved `0xRRGGBB` border color (`0` if `OFF` or unlocked). |
| `ScmeClientApi.getActiveBorderAlpha()` | `float` | Resolved base border opacity (`0.0f..1.0f`, `0.0f` if `OFF` or unlocked). |
| `ScmeClientApi.getMetadata(String key)` | `Optional<String>` | Synced metadata value for `key`. |
| `ScmeClientApi.getAllMetadata()` | `Map<String, String>` | Unmodifiable map of synced metadata on the active arena. |

### `ScmeClientArenaEvent` Listeners

Listen on `NeoForge.EVENT_BUS` from client setup:

* **`ScmeClientArenaEvent.LockChanged`**: Fired when transitioning between unlocked and locked or switching arena instance IDs.
  - `isLocked()`, `getPreviousArena()` (`@Nullable`), `getNewArena()` (`@Nullable`), `getReleaseReason()` (`ReleaseReason`).
* **`ScmeClientArenaEvent.Updated`**: Fired when the active arena's bounds, visuals, or metadata change in-place (`getPreviousArena()`, `getNewArena()`).

```java
import com.eldodoron.scme.api.client.ScmeClientApi;
import com.eldodoron.scme.api.client.ScmeClientArenaEvent;
import net.neoforged.neoforge.common.NeoForge;

public static void initClientHooks() {
    NeoForge.EVENT_BUS.addListener((ScmeClientArenaEvent.LockChanged event) -> {
        if (event.isLocked() && event.getNewArena() != null) {
            String track = event.getNewArena().getMetadataValue("boss_music");
            if (track != null) {
                MyMusicPlayer.crossfadeTo(track);
            }
        } else {
            MyMusicPlayer.fadeOutArenaMusic(event.getReleaseReason());
        }
    });

    NeoForge.EVENT_BUS.addListener((ScmeClientArenaEvent.Updated event) -> {
        String phase = event.getNewArena().getMetadataValue("phase");
        if ("2".equals(phase)) {
            MyHudOverlay.flashPhaseTransition(ScmeClientApi.getActiveBorderColor());
        }
    });
}
```
