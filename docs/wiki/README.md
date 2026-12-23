# Spatial Chunk Management Engine (SCME) — Wiki

Documentation for **Spatial Chunk Management Engine (SCME)** (`scme`) on **Minecraft 1.21.1 (NeoForge)**.

SCME prevents mid-combat chunk load/unload churn and client VBO mesh rebuilds by pinning server chunk tickets, simulation distance, entity tracking, and client render grids to 3D **Arena Zones**. Mod developers and modpack authors can configure arena detection, lifecycles, borders, and mid-fight updates through datapack JSON files, registry tags, KubeJS 7.2 scripts, or the Java API.

---

## Navigation

| Guide | Audience | Contents |
| :--- | :--- | :--- |
| **[Home & Architecture](./README.md)** | Everyone | Engine overview, the 3 coordinate centers, lifecycle layers, and priority/precedence rules. |
| **[Datapack Guide](./datapacks.md)** | Modpack & Map Makers | JSON schemas for `scme_structure_profiles` and `scme_arenas`, `#scme:boss_structures` and `#scme:boss_entities` tags, `/reload` sync, and user config precedence. |
| **[KubeJS 7.2 Guide](./kubejs.md)** | Modpack Scripters | `SCME` and `SCMEClient` bindings, `ScmeEvents` and `ScmeClientEvents`, progression gating, entity-bound bosses, and mid-fight arena resizing. |
| **[Java API Guide](./java-api.md)** | Mod Developers | Gradle `compileOnly` setup, `ScmeApi`, `ArenaView`, registration lifecycles, entity-bound `AttachmentType` persistence, `BossStateProvider`, NeoForge events, and `ScmeClientApi`. |

---

## Choosing an Integration Path

| Goal | Tool | Notes |
| :--- | :--- | :--- |
| Tune footprints, shapes, padding, or borders for worldgen structures | **[Datapack JSON](./datapacks.md#2-schema-1-structure-profiles-scme_structure_profiles)** | JSON files in `scme_structure_profiles`, reloaded via `/reload`, synced to clients, and visible in Cloth Config. |
| Define fixed-coordinate arenas (spawn hubs, colosseums, custom map rooms) | **[Datapack JSON](./datapacks.md#3-schema-2-static-coordinate-arenas-scme_arenas)** | JSON files in `data/<ns>/scme_arenas/<id>.json`, reloaded via `/reload`. |
| Mark custom structures or modded mobs as bosses | **[Registry Tags](./datapacks.md#5-dynamic-registry-tags-boss_structures--boss_entities)** | Add entries to `#scme:boss_structures` (or `#c:boss_structures`) and `#scme:boss_entities`. |
| Gate arena locks behind quests/stages, resize arenas mid-fight, or drive client HUD/music in a modpack | **[KubeJS 7.2](./kubejs.md)** | Loaded via `kubejs.plugins.txt` with `ScmeEvents`, `SCME`, `SCMEClient`, and `ScmeClientEvents`. |
| Integrate boss state logic (`DORMANT`, `ACTIVE`, `DEFEATED`), entity-bound bosses, or procedural arenas in a Java mod | **[Java API](./java-api.md)** | Optional `compileOnly` dependency with thread-safe `FMLCommonSetupEvent` hooks and NeoForge `AttachmentType` persistence. |

---

## Architecture Overview: Decoupling the 3 Coordinate Centers

In vanilla Minecraft, crossing a 16x16 chunk boundary during a mobile boss fight shifts `ChunkMap` player tickets, triggers server chunk loads and unloads, sends `ClientboundSetChunkCacheCenterPacket`, and repositions `ClientChunkCache.Storage` and `ViewArea`, dropping VBO meshes on the far side of the arena.

When a player locks onto an SCME **Arena Zone**, SCME pins three layers simultaneously:

```mermaid
flowchart LR
    subgraph Server["Server Engine (NeoForge)"]
        Det["ArenaDetector & Lifecycles"] --> Lock["ArenaLockManager"]
        Lock --> CM["ChunkMap & Simulation Pin"]
        Lock --> Ent["TrackedEntity Edge-to-Edge Pin"]
        Lock -- "S2CArenaLockSyncPayload" --> ClientState
    end

    subgraph Client["Client Engine (Vanilla & Sodium)"]
        ClientState["ClientArenaState"] --> Cache["ClientChunkCache & ViewArea Grid"]
        ClientState --> Cull["Arena-Anchored Occlusion & Fog Envelope"]
        ClientState --> Border["ArenaBorderRenderer & ScmeClientApi"]
    end
```

1. **Server Chunk Tickets, Simulation & Entity Tracking:**
   - Pins the player's `ChunkTrackingView` and ticket origin to `(centerChunkX, centerChunkZ)` with footprint `(chunkRadius, chunkRadiusZ)` and `ArenaShape` (`CIRCLE`, `SQUARE`, `DIAMOND`, `RECTANGLE`).
   - Evaluates simulation distance and entity tracking from the **Arena Center** so crystals, pillars, minions, and projectiles across the arena keep ticking and rendering.
2. **Client Storage & Modulo Mesh Grid:**
   - Anchors `ClientChunkCache` and `ViewArea` (or Sodium's `RenderSectionManager`) to the **Arena Center** so meshes do not wrap or drop while moving across chunk lines.
3. **Player Camera vs. Arena Render Envelope:**
   - Keeps the camera and frustum on the player's eyes while checking distance cutoffs and fog/depth far planes against the arena diameter (`2 * R_arena`), keeping the opposite side of the arena visible at lower client Render Distances.

---

## Priority & Precedence Rules

When multiple mods, datapacks, scripts, and player configs define rules for the same target, SCME resolves conflicts in a fixed order.

### 1. Data Precedence Stack (Profiles, Default Modes & Static Arena IDs)

When resolving a structure profile (`StructureArenaProfiles`), a target's activation mode (`ArenaActivationMode`), or a static arena definition by ID, higher layers override lower layers:

| Layer | Priority | Source | Scope & Persistence |
| :---: | :---: | :--- | :--- |
| **4 (Highest)** | Top | **Sparse User Overrides** | `config/scme-common.toml`, `config/scme/user_structures.json`, `config/scme/user_arenas.json`, Cloth Config GUI. |
| **3** | ↑ | **Reload-Scoped (Datapack & KubeJS)** | `data/<ns>/scme_structure_profiles/*.json`, `data/<ns>/scme_arenas/*.json`, `ScmeReloadEvent`, `ScmeEvents.registerProfiles` / `registerArenas`. Replaced on `/reload`. |
| **2** | ↑ | **Mod API Defaults** | `ScmeApi.registerModStructureProfile`, `registerModDefaultMode`, `registerModArena`. JVM lifetime. |
| **1 (Lowest)** | Base | **SCME Built-In Defaults** | Built-in profiles for Vanilla, Cataclysm, Twilight Forest, IDAS, BOMD, Mowzie's Mobs, Bosses' Rise, Draconic Evolution, etc. |

> [!TIP]
> **Sparse User Overrides:** Saving SCME's Cloth Config screen compares each structure against its effective non-user default (`Reload -> Mod API -> Built-in`). Untouched datapack, KubeJS, and Mod-API profiles are not written into `scme-common.toml` or `user_structures.json`, so future datapack or mod updates apply unless the player edited that specific profile.

---

### 2. Spatial Overlap Priority Stack (Which Arena Locks the Player?)

If a player stands where multiple candidate arenas overlap in 3D space, `ArenaDetector` checks candidates from top to bottom:

| Tier | Candidate Source | Notes & Tie-Breaking |
| :---: | :--- | :--- |
| **1 (Highest)** | **Manual Player Lock** | Forced via `/scme here`, F9 quick-lock, or `ScmeApi.forceManualLock(player, zone)`. Held until hysteresis exit or manual unlock. |
| **2** | **Entity-Bound Active Arenas** | Bound via `ScmeApi.bindArenaToEntity` / `SCME.bindArenaToEntity`. Preempts ambient structure or static locks so dynamic boss fights take priority. |
| **3** | **Dynamic Arena Providers** | Registered via `ScmeApi.registerDynamicProvider(id, priority, provider)`. Sorted by **`priority` descending**, ties broken alphabetically by `ResourceLocation`. |
| **4** | **Static Coordinate Arenas** | Checked in layer order: **Runtime API** (`registerArena`) -> **Reload** (Datapack `scme_arenas` / KubeJS `registerArenas`) -> **User Config** (`user_arenas.json` / TOML) -> **Mod API** (`registerModArena`). *(If User Config overrides an existing ID, its tuned bounds apply at that ID's tier).* |
| **5 (Lowest)** | **Built-In Dimension & Structure Detectors** | Main End Island (`end_main_island`), Draconic Evolution Chaos Islands (`chaos_island_<x>_<z>`), and Worldgen Boss/Dungeon Structures (`StructureManager` bounding boxes). |

> [!NOTE]
> **Hysteresis Retention:** Once a player is locked into an arena (Tiers 2–5), SCME retains that lock using the arena's **Exit Boundary** (`exitRadiusBlocks` + `verticalExitBufferBlocks`) to prevent boundary flickering, except when a newly activated **Tier 1 (Manual)** or **Tier 2 (Entity-Bound)** arena preempts a lower-tier lock.

---

### 3. Activation Mode Target Resolution

When determining whether an arena activates in `BOSS_ONLY`, `ALWAYS_ON_ENTER`, or `DISABLED` mode, `ArenaActivationMode.resolveEffectiveMode(areaId, structureId, modNamespace)` checks from most specific to least specific:

1. **Specific Area / Structure Rule** (`area:<id>` or `<namespace>:<structure_id>`) — checked across `User Override -> Reload -> Mod API -> Built-In`.
2. **Mod Namespace Rule** (`mod:<namespace>`) — checked across `User Override -> Reload -> Mod API`.
3. **Global Activation Mode** (`general.global_activation_mode` in `scme-common.toml` or `/scme mode`).

*(In user config `per_target_mode_rules`, setting `area:<id>=follow_global` clears any built-in/datapack/mod per-area override and falls back to the mod or global rule.)*

---

### 4. Quad-State `BossStateProvider` Aggregation

When multiple `BossStateProvider` hooks evaluate the same `LivingEntity` (ordered by `ResourceLocation`), SCME picks the highest-precedence state:

```text
DEFEATED  >  ACTIVE  >  DORMANT  >  NOT_MATCHED  (falls back to tags & built-in boss checks)
```

* **`DEFEATED`** releases locked players immediately with `ReleaseReason.BOSS_DEFEATED`, including during multi-second boss death animations before the entity despawns.
* **`DORMANT`** prevents `BOSS_ONLY` locks while an unawakened boss is inactive on its altar or pedestal.

---

### 5. Client Visual Border Precedence

Servers, datapacks, and scripts can set per-arena border styles, hex colors, and opacity via `ArenaVisuals`, while local client accessibility preferences in `ArenaBorderRenderer` take precedence:

1. **Local User Per-Structure `OFF` Override:** If the player set a structure's border style to `OFF` locally, no border renders.
2. **Local Global `OFF` Switch:** If the player's local `borders.global_border_style` is `OFF` (and they did not locally set a concrete style on that structure), borders stay `OFF` regardless of server-synced `ArenaVisuals`.
3. **Local User Per-Structure Style/Color/Alpha Override:** Local user customization overrides server suggestions.
4. **Server-Synced `ArenaVisuals`:** Per-arena visual overrides (`border_style`, `border_color`, `border_alpha`) synced via `S2CArenaLockSyncPayload`.
5. **Structure Profile Default:** Visuals defined on the active `StructureProfileSpec` (Datapack / KubeJS / Mod API / Built-in).
6. **Client Global Border Settings:** `global_border_style`, `global_border_color`, and `global_border_alpha` in `scme-common.toml`.

---

## Guides

- **[Datapack Guide](./datapacks.md)**
- **[KubeJS 7.2 Guide](./kubejs.md)**
- **[Java API Guide](./java-api.md)**
