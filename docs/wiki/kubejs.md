# KubeJS 7.2 Guide

**Navigation:** [Wiki Home](./README.md) · [Java API Guide](./java-api.md) · [Datapack Guide](./datapacks.md) · **KubeJS 7.2 Guide**

---

SCME includes an optional **KubeJS 7.2 (`2101.7.2`) plugin** for **Minecraft 1.21.1 (NeoForge)**. No extra bridge mod is required. Modpack authors can register or override structure profiles, create runtime and entity-bound boss arenas, gate arena locks behind progression (GameStages, quests, items), resize borders across boss phases, and trigger client-side HUD overlays or music tracks.

---

## Table of Contents

1. [Setup & Script Folders](#1-setup--script-folders)
2. [String-to-Enum Type Wrappers](#2-string-to-enum-type-wrappers)
3. [Global Server Binding: `SCME`](#3-global-server-binding-scme)
4. [Server Events: `ScmeEvents` (`server_scripts/`)](#4-server-events-scmeevents-server_scripts)
   - [`ScmeEvents.registerProfiles` & `ScmeEvents.registerArenas`](#reload-events-registerprofiles--registerarenas)
   - [`ScmeEvents.preEnter` vs `ScmeEvents.enter`](#entry-events-preenter-vs-enter)
   - [`ScmeEvents.exit` & `ScmeEvents.update`](#lifecycle-events-exit--update)
5. [Client Binding & Events: `SCMEClient` & `ScmeClientEvents` (`client_scripts/`)](#5-client-binding--events-scmeclient--scmeclientevents-client_scripts)
6. [Modpack Examples](#6-modpack-examples)
   - [Example 1: Reload-Safe Profiles & Static Arenas](#example-1-reload-safe-profiles--static-arenas)
   - [Example 2: Entity-Bound Roaming Boss Arena](#example-2-entity-bound-roaming-boss-arena)
   - [Example 3: GameStages / Quest / Item Gating (`preEnter`)](#example-3-gamestages--quest--item-gating-preenter)
   - [Example 4: Multi-Phase Boss Fight (Shrinking Ring, Visuals & Metadata)](#example-4-multi-phase-boss-fight-shrinking-ring-visuals--metadata)
   - [Example 5: Client Boss Music & Proximity Warning HUD](#example-5-client-boss-music--proximity-warning-hud)
7. [Gotchas & Notes](#7-gotchas--notes)

---

## 1. Setup & Script Folders

When **SCME** and **KubeJS 7.2** (`kubejs-neoforge-2101.7.2+`) are both present in `mods/`, KubeJS loads SCME's side-gated plugins from `kubejs.plugins.txt`:

```text
com.eldodoron.scme.compat.kubejs.ScmeKubeJSPlugin
com.eldodoron.scme.compat.kubejs.ScmeKubeJSClientPlugin client
```

* **Dedicated-Server Safe:** KubeJS skips the `client` plugin on dedicated servers, and SCME has no runtime dependency on KubeJS when KubeJS is not installed.
* **No `Java.loadClass(...)` Needed:** SCME bindings (`SCME`, `SCMEClient`), event groups (`ScmeEvents`, `ScmeClientEvents`), and string-to-enum wrappers are registered automatically.

### Script Folders

| KubeJS Folder | Available SCME Globals & Events | Reload Command |
| :--- | :--- | :--- |
| `kubejs/server_scripts/` | `SCME`, `ScmeEvents.registerProfiles`, `ScmeEvents.registerArenas`, `ScmeEvents.preEnter`, `ScmeEvents.enter`, `ScmeEvents.exit`, `ScmeEvents.update` | `/reload` |
| `kubejs/client_scripts/` | `SCMEClient`, `ScmeClientEvents.lockChanged`, `ScmeClientEvents.updated` | `F3 + T` (or `/kubejs reload client_scripts`) |
| `kubejs/data/` | Datapack JSONs (`scme_structure_profiles`, `scme_arenas`) & tags (`#scme:boss_structures`, `#scme:boss_entities`) | `/reload` |

---

## 2. String-to-Enum Type Wrappers

SCME registers Rhino `TypeWrapperRegistry` converters for all **7 SCME enums** (`ArenaShape`, `ArenaBorderStyle`, `ArenaActivationMode.Mode`, `ShrinkPolicy`, `AnchorMode`, `BossState`, and `ReleaseReason`), while KubeJS 7.2 converts `ResourceLocation` strings natively. Hyphens and spaces normalize to underscores (and unrecognized non-blank strings log a `[SCME KubeJS] Unknown ...` warning):

| Java Type | Converter Source | Accepted JS Strings |
| :--- | :--- | :--- |
| `ResourceLocation` | KubeJS 7.2 (native) | `'minecraft:overworld'`, `'cataclysm:burning_arena'` |
| `ArenaShape` | SCME plugin | `'circle'`, `'square'`, `'diamond'`, `'rectangle'` |
| `ArenaBorderStyle` | SCME plugin | `'default'`, `'world_border'`, `'barrier_icons'`, `'hex_shield'`, `'plain_colored_barrier'`, `'pillars'`, `'hybrid'`, `'off'` |
| `ArenaActivationMode.Mode` | SCME plugin | `'boss_only'`, `'always_on_enter'`, `'disabled'` |
| `ShrinkPolicy` | SCME plugin | `'pull_inward'`, `'grace_boundary'`, `'release_outside'` |
| `AnchorMode` | SCME plugin | `'fixed_at_bind'`, `'recenter_on_threshold'` |
| `BossState` | SCME plugin | `'not_matched'`, `'dormant'`, `'active'`, `'defeated'` |
| `ReleaseReason` | SCME plugin | `'exited_bounds'`, `'boss_defeated'`, `'manual_release'`, `'dimension_change'`, `'arena_removed'`, `'disabled'`, `'disconnected'`, `'unknown'` |

---

## 3. Global Server Binding: `SCME`

`SCME` (`ScmeKubeBindings`) uses distinct method names per parameter shape to avoid Rhino overload ambiguity. Returned arena and profile objects are wrapped in non-record views (`KubeArenaView`, `KubeStructureProfileView`) so JS property access (`zone.id`, `zone.displayName`, `spec.displayName`) resolves directly.

### Builders

| Method | Returns | Description |
| :--- | :--- | :--- |
| `SCME.arenaBuilder(id, dimensionId, centerChunkX, centerChunkZ)` | `ArenaZoneBuilder` | Builds a static or runtime `ArenaZone`. |
| `SCME.profileBuilder(structureId)` | `StructureProfileSpec.Builder` | Builds a `StructureProfileSpec`. |
| `SCME.boundArenaBuilder()` | `BoundArenaSpec.Builder` | Builds a `BoundArenaSpec` for `bindArenaToEntity`. |
| `SCME.visualsBuilder()` | `ArenaVisuals.Builder` | Builds an `ArenaVisuals` object (`.borderStyle(...)`, `.borderColor(...)`, `.borderAlpha(...)`, `.build()`). |

### Runtime & Entity-Bound Arenas

| Method | Returns | Description |
| :--- | :--- | :--- |
| `SCME.bindArenaToEntity(livingEntity, boundArenaSpec)` | `KubeArenaView` | Binds (or updates) an arena anchored to `livingEntity` by UUID. |
| `SCME.unbindArenaFromEntity(entityUuid)` | `boolean` | Unbinds an entity-bound arena and releases locked players. |
| `SCME.registerArena(zone)` | `void` | Registers a runtime world-scoped arena (use inside gameplay events, not top-level script scope; cleared on server stop). |
| `SCME.unregisterArena(arenaId)` | `boolean` | Removes a runtime/custom arena and unlocks players with `ARENA_REMOVED`. |
| `SCME.getRegisteredArenas()` | `List<KubeArenaView>` | Lists all registered static custom arenas. |

### Player Locks & Spatial Queries

| Method | Returns | Description |
| :--- | :--- | :--- |
| `SCME.hasActiveArena(serverPlayer)` | `boolean` | `true` if `serverPlayer` is currently locked to an arena. |
| `SCME.getActiveArena(serverPlayer)` | `KubeArenaView \| null` | Active arena view for `serverPlayer`, or `null` if unlocked. |
| `SCME.forceManualLock(serverPlayer, zone)` | `void` | Forces a manual lock override on `serverPlayer`. |
| `SCME.releaseManualLock(serverPlayer)` | `void` | Releases a manual lock override on `serverPlayer`. |
| `SCME.isChunkInActiveArena(serverLevel, chunkX, chunkZ)` | `boolean` | `true` if `(chunkX, chunkZ)` is inside any active player-locked arena. |
| `SCME.getActiveArenasContaining(serverLevel, blockPos)` | `List<KubeArenaView>` | Active arenas whose 3D bounds contain `blockPos`. |
| `SCME.getPlayersInArena(instanceId)` | `List<ServerPlayer>` | All players currently locked to `instanceId`. |
| `SCME.getPlayersInProfile(profileId)` | `List<ServerPlayer>` | All players currently locked to any arena using `profileId` (e.g. `'cataclysm:burning_arena'`). |

### Multi-Player Live Mutations

Live mutations update all players locked to `instanceId`, fire `ScmeEvents.update` and `ScmeClientEvents.updated`, and sync network packets:

| Method | Returns | Description |
| :--- | :--- | :--- |
| `SCME.resizeArena(instanceId, newChunkRadius, shrinkPolicy)` | `int` | Symmetrically resizes `instanceId` to `newChunkRadius` (`2..32`), returning updated player count. |
| `SCME.resizeArenaXZ(instanceId, newChunkRadiusX, newChunkRadiusZ, shrinkPolicy)` | `int` | Resizes `instanceId` asymmetrically (`RECTANGLE` if `X != Z`). |
| `SCME.updateArenaZone(instanceId, updatedZone, shrinkPolicy)` | `int` | Applies a modified `ArenaZone` (`zone.toBuilder()...build()`). |
| `SCME.updateArenaVisuals(instanceId, visuals)` | `int` | Updates border style/color/alpha (`SCME.visualsBuilder()...build()` or `null` to clear). |
| `SCME.putArenaMetadata(instanceId, key, value)` | `int` | Sets or updates a single metadata key (max 32 keys, key <= 64 chars, value <= 128 chars). |
| `SCME.removeArenaMetadata(instanceId, key)` | `int` | Removes a single metadata key. |
| `SCME.updateArenaMetadata(instanceId, metadataMap)` | `int` | Replaces the metadata map on `instanceId`. |

---

## 4. Server Events: `ScmeEvents` (`server_scripts/`)

### Reload Events: `registerProfiles` & `registerArenas`

Fired from `ScmeReloadEvent` at the end of datapack load and `/reload`. Because they run after datapack JSONs are parsed, scripts can inspect, override, or remove JSON-defined profiles and arenas. Removing a registration from your script and running `/reload` drops it from the reload layer automatically.

#### `ScmeEvents.registerProfiles(event => { ... })`
* `event.profileBuilder(structureId)` -> starts a `StructureProfileSpec.Builder`
* `event.registerProfile(spec)` -> registers or overrides a reload-scoped structure profile
* `event.removeProfile(structureId)` -> removes a datapack-loaded reload profile (`boolean`)
* `event.setDefaultMode(targetId, mode)` -> sets a reload default mode (`'mod:cataclysm'`, `'area:minecraft:trial_chambers'`, or `null` to clear)
* `event.setDefaultModMode(modNamespace, mode)` -> sets a mod-wide reload default mode (`'cataclysm'`, `'boss_only'`)
* `event.profiles` (`event.getProfiles()`) -> read-only map of staged `KubeStructureProfileView` entries

#### `ScmeEvents.registerArenas(event => { ... })`
* `event.arenaBuilder(id, dimensionId, centerChunkX, centerChunkZ)` -> starts an `ArenaZoneBuilder`
* `event.registerArena(zone)` -> registers or overrides a reload-scoped static arena
* `event.removeArena(arenaId)` -> removes a datapack-loaded static arena (`boolean`)
* `event.arenas` (`event.getArenas()`) -> read-only map of staged `KubeArenaView` entries

---

### Entry Events: `preEnter` vs `enter`

| Feature | `ScmeEvents.preEnter` | `ScmeEvents.enter` |
| :--- | :--- | :--- |
| **Timing** | **Before** the lock is committed | **After** the lock is committed and synced |
| **Can Cancel / Veto Lock?** | **Yes** (`event.cancel()`, `event.cancelWithCooldown(ticks)`, `event.cancelUntilExit()`) | No |
| **Can Mutate Zone (`setZone`)?** | **Yes** (`event.setZone(zone.toBuilder()...build())`) | No (use `SCME.putArenaMetadata` / `resizeArena` instead) |
| **Properties** | `event.player`, `event.zone` | `event.player`, `event.zone`, `event.previousZone` |
| **Typical Uses** | GameStages / quest gating, scaling arena bounds before lock, setting initial metadata | Sending chat/titles, spawning encounter mobs, starting server timers |

> [!TIP]
> **`event.cancel()` vs `event.cancelUntilExit()` in `preEnter`:**
> - `event.cancel()` sets a **50-tick (`2.5s`) cooldown** per `(player, arenaId)` so the listener does not run every tick while still allowing the lock to engage if the player unlocks a stage or activates an altar while standing inside the room.
> - `event.cancelWithCooldown(100)` sets a custom cooldown in ticks and stops downstream `preEnter` listeners.
> - `event.cancelUntilExit()` suppresses re-entry checks until the player walks outside the arena's exit boundary or changes dimension.

---

### Lifecycle Events: `exit` & `update`

* **`ScmeEvents.exit(event => { ... })`**:
  - `event.player` (`ServerPlayer`), `event.zone` (`KubeArenaView`), `event.reason` (`ReleaseReason`).
  - Compare `event.reason.wireName()` or `String(event.reason)` against `'BOSS_DEFEATED'`, `'EXITED_BOUNDS'`, `'MANUAL_RELEASE'`, `'DIMENSION_CHANGE'`, `'ARENA_REMOVED'`, `'DISABLED'`, `'DISCONNECTED'`.
* **`ScmeEvents.update(event => { ... })`**:
  - `event.player` (`ServerPlayer`), `event.previousZone` (`KubeArenaView`), `event.newZone` / `event.zone` (`KubeArenaView`).

---

## 5. Client Binding & Events: `SCMEClient` & `ScmeClientEvents` (`client_scripts/`)

Place client UI, sound, or action-bar scripts inside `kubejs/client_scripts/`.

### `SCMEClient` Methods

| Method | Returns | Description |
| :--- | :--- | :--- |
| `SCMEClient.isLocked()` | `boolean` | `true` if the local client is currently locked into an SCME arena. |
| `SCMEClient.getActiveArena()` | `KubeArenaView \| null` | Synced `KubeArenaView` (`displayName`, `id`, `profileId`, `chunkRadius`, `shape`, etc.) or `null`. |
| `SCMEClient.getDistanceToEdge(x, y, z)` | `number` | 3D distance in blocks from `(x, y, z)` to the nearest arena exit wall/ceiling/floor (`Infinity` if unlocked). |
| `SCMEClient.getActiveBorderStyle()` | `ArenaBorderStyle` | Resolved border style (respects local client `OFF` override). |
| `SCMEClient.getActiveBorderColor()` | `number` | Resolved `0xRRGGBB` integer color (`0` if `OFF` or unlocked). |
| `SCMEClient.getActiveBorderAlpha()` | `number` | Resolved base border opacity (`0.0..1.0`, `0.0` if `OFF` or unlocked). |
| `SCMEClient.getMetadata(key)` | `string \| null` | Synced metadata value for `key`, or `null` if absent. |
| `SCMEClient.getAllMetadata()` | `Map<String, String>` | Unmodifiable map of all synced metadata on the active arena. |

### `ScmeClientEvents` Handlers

* **`ScmeClientEvents.lockChanged(event => { ... })`**:
  - `event.locked` (`event.isLocked()`), `event.previousArena`, `event.newArena`, `event.releaseReason`.
* **`ScmeClientEvents.updated(event => { ... })`**:
  - `event.previousArena`, `event.newArena` (fires when the server updates bounds, visuals, or metadata in-place).

---

## 6. Modpack Examples

### Example 1: Reload-Safe Profiles & Static Arenas

`kubejs/server_scripts/scme_pack_setup.js`

```javascript
// 1. Register or tune structure profiles and mod-wide activation defaults on /reload
ScmeEvents.registerProfiles(event => {
  // Default all Cataclysm structures to BOSS_ONLY unless overridden
  event.setDefaultModMode('cataclysm', 'boss_only')

  // Add a profile for a modded dungeon (Auto-Fit BoundingBox: customRadius = 0)
  event.registerProfile(
    event.profileBuilder('mydungeonmod:crimson_keep')
      .displayName('Crimson Keep')
      .shape('rectangle')
      .customRadius(0)
      .horizontalPadding(4, 32)
      .verticalPadding(0, 12)
      .extraSkyHeadroom(20)
      .defaultMode('boss_only')
      .borderStyle('hex_shield')
      .borderColor('#DC143C')
      .borderAlpha(0.85)
      .build()
  )
})

// 2. Register a fixed spawn colosseum arena on /reload
ScmeEvents.registerArenas(event => {
  event.registerArena(
    event.arenaBuilder('mypack:spawn_arena', 'minecraft:overworld', 0, 0)
      .displayName('Spawn Colosseum')
      .shape('circle')
      .radius(7)
      .enterRadius(96)
      .exitRadius(120)
      .yBounds(50, 160)
      .borderStyle('pillars')
      .borderColor('#FFD700')
      .borderAlpha(0.8)
      .meta('boss_music', 'minecraft:music_disc.pigstep')
      .build()
  )
})
```

---

### Example 2: Entity-Bound Roaming Boss Arena

Bind a persistent, threshold-recentering arena when a custom boss entity spawns. Setting `.persistent(true)` stores the spec on the entity via NeoForge's `scme:bound_arena` `AttachmentType`, so it survives chunk unloads and unlocks players with `BOSS_DEFEATED` when the boss dies.

`kubejs/server_scripts/scme_roaming_boss.js`

```javascript
EntityEvents.spawned('minecraft:warden', event => {
  const entity = event.entity
  // Only bind an arena to Wardens named "Void Stalker"
  if (!entity.customName || entity.customName.string !== 'Void Stalker') return

  const spec = SCME.boundArenaBuilder()
    .idPrefix('void_stalker')
    .profileId('mypack:void_stalker')
    .displayName('Void Stalker Hunting Grounds')
    .shape('circle')
    .radius(6)
    .enterRadius(80)
    .exitRadius(104)
    .anchorMode('recenter_on_threshold')
    .recenterThreshold(40)
    .recenterCooldownTicks(60)
    .recenterShrinkPolicy('grace_boundary')
    .persistent(true)
    .borderStyle('hybrid')
    .borderColor('#00BCD4')
    .borderAlpha(0.9)
    .meta('phase', '1')
    .meta('danger_title', 'VOID STALKER')
    .build()

  SCME.bindArenaToEntity(entity, spec)
})
```

---

### Example 3: GameStages / Quest / Item Gating (`preEnter`)

Gate an arena lock until the player has a required tag, and attach metadata before locking:

`kubejs/server_scripts/scme_progression_gate.js`

```javascript
ScmeEvents.preEnter(event => {
  const player = event.player
  const zone = event.zone
  const profile = zone.profileId ? String(zone.profileId) : ''

  if (profile === 'cataclysm:burning_arena') {
    if (!player.tags.contains('unlocked_ignis_arena')) {
      player.setStatusMessage(Component.literal('§cThe Burning Seal blocks this arena.§r'))
      // Default 50-tick cooldown: re-checks if the player gains the tag while inside
      event.cancel()
      return
    }

    event.setZone(
      zone.toBuilder()
        .meta('phase', '1')
        .meta('boss_subtitle', 'Ignis')
        .build()
    )
  }
})
```

---

### Example 4: Multi-Phase Boss Fight (Shrinking Ring, Visuals & Metadata)

When a boss drops below 50% health, shrink the active arena to 4 chunks, pull outer players inward (`'pull_inward'`), switch the border to red `hex_shield`, and send `phase = 2` to locked clients:

`kubejs/server_scripts/scme_multiphase_boss.js`

```javascript
EntityEvents.afterHurt(event => {
  const boss = event.entity
  if (!boss.living || boss.level.clientSide) return
  if (boss.type !== 'cataclysm:ignis') return

  const hpRatio = boss.health / boss.maxHealth
  if (hpRatio > 0.5 || boss.persistentData.getBoolean('scme_phase2')) return

  const arenas = SCME.getActiveArenasContaining(boss.level, boss.blockPosition())
  if (arenas.isEmpty()) return

  boss.persistentData.putBoolean('scme_phase2', true)
  const arenaId = arenas.get(0).id

  // 1. Shrink arena radius to 4 chunks and pull outer players inward
  SCME.resizeArena(arenaId, 4, 'pull_inward')

  // 2. Switch border visuals to crimson Hex Shield
  SCME.updateArenaVisuals(
    arenaId,
    SCME.visualsBuilder()
      .borderStyle('hex_shield')
      .borderColor('#FF1744')
      .borderAlpha(0.95)
      .build()
  )

  // 3. Send phase 2 metadata to locked clients
  SCME.putArenaMetadata(arenaId, 'phase', '2')
})

ScmeEvents.exit(event => {
  if (String(event.reason) === 'BOSS_DEFEATED') {
    event.player.tell(Component.literal(`§6Arena Cleared: ${event.zone.displayName}§r`))
  }
})
```

---

### Example 5: Client Boss Music & Proximity Warning HUD

React on the client when the local player enters or leaves an arena or receives a phase update:

`kubejs/client_scripts/scme_client_hud.js`

```javascript
ScmeClientEvents.lockChanged(event => {
  const player = Client.player
  if (!player) return

  if (event.locked && event.newArena) {
    const subtitle = SCMEClient.getMetadata('boss_subtitle')
    if (subtitle) {
      player.setStatusMessage(Component.literal(`§6Entering ${event.newArena.displayName}: ${subtitle}§r`))
    }
  } else if (String(event.releaseReason) === 'BOSS_DEFEATED') {
    player.setStatusMessage(Component.literal('§aBoss Defeated - Spatial Lock Released§r'))
  }
})

ScmeClientEvents.updated(event => {
  const player = Client.player
  if (!player) return

  const prevPhase = event.previousArena.getMetadataValue('phase')
  const nextPhase = event.newArena.getMetadataValue('phase')
  if (prevPhase !== nextPhase && nextPhase === '2') {
    player.setStatusMessage(Component.literal('§4Phase 2 - Arena Shrinking§r'))
  }
})

// Check 3D distance to arena wall on client ticks
ClientEvents.tick(event => {
  if (!SCMEClient.isLocked()) return
  const p = Client.player
  if (!p || p.age % 10 !== 0) return

  const dist = SCMEClient.getDistanceToEdge(p.x, p.y, p.z)
  if (dist < 4.0) {
    // Player is within 4 blocks of the arena exit boundary
  }
})
```

---

## 7. Gotchas & Notes

> [!WARNING]
> **Do Not Call `SCME.registerArena(...)` at Top-Level Scope in `server_scripts`**
> Top-level statements in `server_scripts/*.js` run during script compilation on every `/reload`, whereas `SCME.registerArena(zone)` registers a runtime world-scoped arena (`Lifecycle 3`) meant for gameplay events (such as activating an altar). Calling it at top-level means removed lines stay registered across `/reload` until the server restarts.
>
> Register static reloadable arenas inside **`ScmeEvents.registerArenas(event => { event.registerArena(...) })`** (or in a `data/<ns>/scme_arenas/<id>.json` datapack file).

* **Use `Component.literal('§c...')` Instead of `Text.red(...)` / `Text.gold(...)`:** On NeoForge 1.21.1 (Mojmap), KubeJS 7.2 does not expose static color helpers (`Text.red(...)`, `Text.gold(...)`, `Text.green(...)`, etc.; calling them throws `NoSuchMethodError`). Format chat and status messages with `Component.literal('§c...§r')` or `Component.literal(...)` styling methods.
* **`SCME.getActiveArena(player)` & `SCMEClient.getMetadata(key)` Return Nullable Values:** KubeJS bindings unwrap `Optional` into the value or `null`, so check `if (arena)` directly rather than calling `.isPresent()` or `.get()`.
* **Symmetric Shapes Normalize `chunkRadiusZ` on `.build()`:** Non-`RECTANGLE` `ArenaZone` instances enforce `chunkRadiusZ == chunkRadius` when built. If you convert a circular/square zone to `RECTANGLE` via `zone.toBuilder().shape('rectangle')`, call `.radiusXZ(rx, rz)` explicitly if you want distinct X and Z radii.
* **Metadata Size Caps:** Synced metadata is capped at **`32` entries per arena**, **keys `<= 64` chars**, and **values `<= 128` chars**. Keep keys and values short (`'phase'`, `'music'`, `'tier'`).
* **Local Client `OFF` Override:** If a player sets `global_border_style = "off"` in `scme-common.toml` (without opting in on that structure locally), `SCME.updateArenaVisuals(...)` still syncs bounds and metadata, while `ArenaBorderRenderer` and `SCMEClient.getActiveBorderStyle()` keep borders `OFF` on that client.
