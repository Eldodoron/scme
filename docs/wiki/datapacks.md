# Datapack Guide

**Navigation:** [Wiki Home](./README.md) · [Java API Guide](./java-api.md) · **Datapack Guide** · [KubeJS 7.2 Guide](./kubejs.md)

---

SCME supports reloadable JSON datapacks and registry tags on **Minecraft 1.21.1 (NeoForge)**. Modpack authors, map builders, and server admins can configure structure footprints, add third-party dungeon support, place static coordinate arenas, and tag boss structures or boss entities in JSON. Changes apply on `/reload` and sync to connected clients.

---

## Table of Contents

1. [Datapack Directory Layout](#1-datapack-directory-layout)
2. [Schema 1: Structure Profiles (`scme_structure_profiles`)](#2-schema-1-structure-profiles-scme_structure_profiles)
   - [Field Reference](#structure-profile-field-reference)
   - [Examples](#structure-profile-examples)
3. [Schema 2: Static Coordinate Arenas (`scme_arenas`)](#3-schema-2-static-coordinate-arenas-scme_arenas)
   - [Field Reference](#static-arena-field-reference)
   - [Examples](#static-arena-examples)
4. [Enum & Visual Value Reference](#4-enum--visual-value-reference)
5. [Dynamic Registry Tags (`boss_structures` & `boss_entities`)](#5-dynamic-registry-tags-boss_structures--boss_entities)
6. [Live `/reload` Workflow & Client Sync](#6-live-reload-workflow--client-sync)
7. [User Override Precedence & Cloth Config](#7-user-override-precedence--cloth-config)

---

## 1. Datapack Directory Layout

For Minecraft **1.21.1**, datapacks use **`pack_format: 48`** and singular registry tag folder names (`tags/entity_type/`, `tags/worldgen/structure/`).

```text
my_scme_pack/
├── pack.mcmeta
└── data/
    ├── mydungeonmod/
    │   └── scme_structure_profiles/
    │       └── abyssal_temple.json        # Infers structure_id = "mydungeonmod:abyssal_temple"
    ├── mypack/
    │   └── scme_arenas/
    │       └── spawn_colosseum.json       # Infers id = "mypack:spawn_colosseum"
    ├── scme/
    │   └── tags/
    │       ├── entity_type/
    │       │   └── boss_entities.json     # #scme:boss_entities
    │       └── worldgen/
    │           └── structure/
    │               └── boss_structures.json # #scme:boss_structures
    └── c/
        └── tags/
            └── worldgen/
                └── structure/
                    └── boss_structures.json # #c:boss_structures (cross-mod tag)
```

### Minimal `pack.mcmeta` (Minecraft 1.21.1)

```json
{
  "pack": {
    "pack_format": 48,
    "description": "Custom SCME Arena Profiles, Static Arenas & Boss Tags"
  }
}
```

> [!TIP]
> **Global Datapacks in Modpacks:** Place these files inside `kubejs/data/...`, OpenLoader, or Paxi so they load across all worlds and servers.

---

## 2. Schema 1: Structure Profiles (`scme_structure_profiles`)

**File Path:** `data/<namespace>/scme_structure_profiles/<path>.json`

Structure profiles control how SCME fits generated worldgen structures (`Registries.STRUCTURE`) into 3D arenas. You can define profiles for any modded or datapack structure, or override SCME's built-in structure profiles (such as `cataclysm:burning_arena` or `minecraft:trial_chambers`) by matching their `<namespace>` and `<path>`.

### Structure Profile Field Reference

Backed by `StructureProfileSpec.CODEC`. Every field is optional. If `structure_id` is omitted, SCME infers `<namespace>:<path>` from the JSON file path.

| JSON Key | Type | Required? | Default | Constraints / Description |
| :--- | :--- | :---: | :--- | :--- |
| `structure_id` | `string` (`ResourceLocation`) | Optional | File `<ns>:<path>` | Target structure registry ID (e.g. `"cataclysm:burning_arena"`). Inferred from file location if omitted. |
| `display_name` | `string` | Optional | Auto-formatted from ID | Arena title shown in the HUD and debug telemetry. |
| `shape` | `string` | Optional | `"square"` | Footprint geometry: `"circle"`, `"square"`, `"diamond"`, or `"rectangle"`. |
| `custom_chunk_radius_x` | `integer` | Optional | `0` *(Auto-Fit)* | `0` = Auto-Fit structure `BoundingBox`. `2..32` = Fixed X chunk radius (`1` clamps to `2`). |
| `custom_chunk_radius_z` | `integer` | Optional | `0` *(Auto-Fit)* | Used only when `shape` is `"rectangle"`; otherwise matches `custom_chunk_radius_x`. `0` = Auto-Fit, `2..32` = Fixed Z chunk radius (`1` clamps to `2`). |
| `horizontal_enter_padding` | `integer` | Optional | `2` | Extra horizontal blocks beyond the structure `BoundingBox` where the lock activates (`>= 0`). |
| `horizontal_exit_buffer` | `integer` | Optional | `16` | Horizontal hysteresis margin (in blocks) beyond the enter boundary before unlocking (`>= 8`; e.g. `48` = 3 chunks). |
| `vertical_enter_padding` | `integer` | Optional | `0` | Extra vertical blocks added to the activation box (`>= 0`). |
| `vertical_exit_buffer` | `integer` | Optional | `10` | Vertical hysteresis release buffer in blocks above/below vertical bounds (clamped `4..64`). |
| `extra_sky_headroom` | `integer` | Optional | `12` | Extra ceiling height in blocks added above the structure's top Y for jumping/flying fights (clamped `0..128`). |
| `default_mode` | `string` | Optional | *(Follow Mod or Global)* | Default activation mode for this structure: `"boss_only"`, `"always_on_enter"`, or `"disabled"`. |
| `visuals` | `object` | Optional | `{}` | Optional border visual overrides (see [`visuals` sub-object](#4-enum--visual-value-reference) below). |
| `visuals.border_style` | `string` | Optional | *(Profile/Global fallback)* | `"world_border"`, `"barrier_icons"`, `"hex_shield"`, `"plain_colored_barrier"`, `"pillars"`, `"hybrid"`, `"off"`, or `"default"`. |
| `visuals.border_color` | `string` | Optional | *(Structure/Global fallback)* | Hex RGB string (`"#RRGGBB"` or `"0xRRGGBB"`). |
| `visuals.border_alpha` | `number` (`float`) | Optional | *(0.80 / Global fallback)* | Base border opacity near the edge (clamped `0.0..1.0`). |

> [!IMPORTANT]
> **Using `0` (Auto-Fit) for Jigsaw Structures:** Dungeons assembled from jigsaw pieces vary in size per instance. Leaving `custom_chunk_radius_x` and `custom_chunk_radius_z` at `0` (or omitting them) lets SCME measure each generated structure's `BoundingBox` and compute the chunk footprint automatically.

### Structure Profile Examples

#### Example A: Auto-Fit Jigsaw Dungeon (`data/mydungeonmod/scme_structure_profiles/abyssal_temple.json`)

Placed at `data/mydungeonmod/scme_structure_profiles/abyssal_temple.json`, `structure_id` is inferred as `mydungeonmod:abyssal_temple`:

```json
{
  "display_name": "Abyssal Temple",
  "shape": "rectangle",
  "horizontal_enter_padding": 4,
  "horizontal_exit_buffer": 32,
  "vertical_enter_padding": 0,
  "vertical_exit_buffer": 12,
  "extra_sky_headroom": 20,
  "default_mode": "boss_only",
  "visuals": {
    "border_style": "hex_shield",
    "border_color": "#00E5FF",
    "border_alpha": 0.85
  }
}
```

#### Example B: Fixed-Radius Open-Sky Arena (`data/mypack/scme_structure_profiles/sky_arena.json`)

Setting `structure_id` explicitly lets you keep profile overrides under your modpack's own `data/mypack/scme_structure_profiles/` namespace:

```json
{
  "structure_id": "skybosses:valkyrie_ring",
  "display_name": "Valkyrie Sky Ring",
  "shape": "circle",
  "custom_chunk_radius_x": 9,
  "horizontal_enter_padding": 0,
  "horizontal_exit_buffer": 48,
  "vertical_exit_buffer": 24,
  "extra_sky_headroom": 64,
  "default_mode": "always_on_enter",
  "visuals": {
    "border_style": "pillars",
    "border_color": "#FFD54F",
    "border_alpha": 0.9
  }
}
```

#### Example C: Overriding a Built-In Structure (`data/twilightforest/scme_structure_profiles/hydra_lair.json`)

```json
{
  "display_name": "Hydra Lair (Pack Tuned)",
  "shape": "circle",
  "horizontal_exit_buffer": 64,
  "default_mode": "always_on_enter",
  "visuals": {
    "border_style": "hybrid",
    "border_color": "#FF3D00"
  }
}
```

---

## 3. Schema 2: Static Coordinate Arenas (`scme_arenas`)

**File Path:** `data/<namespace>/scme_arenas/<path>.json`

Static coordinate arenas pin specific world coordinates (such as WorldPainter boss islands, spawn colosseums, or fixed dimension rooms) without requiring a worldgen `StructureStart`.

> [!TIP]
> **Block Coordinates to Chunk Coordinates:** Divide block coordinates by 16 rounding down (`chunkX = Math.floor(blockX / 16.0)` or `blockX >> 4`). For example, block `(168, 70, -248)` is in chunk `(10, -16)`, whose chunk center block is `(168, -248)`.

### Static Arena Field Reference

Backed by `ArenaZone.CODEC` via `ScmeDatapackReloadListener.parseStaticArena`. Only **`dimension`**, **`center_chunk_x`**, and **`center_chunk_z`** are required.

| JSON Key | Type | Required? | Default | Constraints / Description |
| :--- | :--- | :---: | :--- | :--- |
| `dimension` | `string` (`ResourceLocation`) | **Required** | - | Target dimension ID (e.g. `"minecraft:overworld"`, `"minecraft:the_end"`). |
| `center_chunk_x` | `integer` | **Required** | - | Arena center chunk X (`blockX >> 4`). |
| `center_chunk_z` | `integer` | **Required** | - | Arena center chunk Z (`blockZ >> 4`). |
| `id` | `string` | Optional | File `<ns>:<path>` | Unique arena instance ID. Inferred from file path if omitted. |
| `display_name` | `string` | Optional | Resolved `id` | Title shown in the HUD and `/scme status`. |
| `profile_id` | `string` (`ResourceLocation`) | Optional | File `<ns>:<path>` | Links this arena to a profile ID for `ArenaActivationMode` rules and `getPlayersInProfile`. |
| `shape` | `string` | Optional | `"circle"` | `"circle"`, `"square"`, `"diamond"`, or `"rectangle"`. |
| `chunk_radius` | `integer` | Optional | `6` | Horizontal chunk radius (`X`, or symmetric radius). Clamped `2..32`. |
| `chunk_radius_z` | `integer` | Optional | `chunk_radius` | Z chunk radius when `shape` is `"rectangle"`. Clamped `2..32`. |
| `enter_radius_blocks` | `integer` | Optional | `chunk_radius * 16` | Horizontal activation distance in blocks from arena center (`>= 12`). |
| `enter_radius_blocks_z` | `integer` | Optional | `chunk_radius_z * 16` | Z activation distance in blocks when `shape` is `"rectangle"` (`>= 12`). |
| `exit_radius_blocks` | `integer` | Optional | `enter_radius_blocks + 16` | Horizontal hysteresis release distance in blocks (`>= enter_radius_blocks + 8`). |
| `exit_radius_blocks_z` | `integer` | Optional | `enter_radius_blocks_z + 16` | Z hysteresis release distance when `shape` is `"rectangle"`. |
| `min_block_y` | `integer` | Optional | `-1024` | Floor activation Y (`<= -500` treats floor as unbounded down to dimension min build height). |
| `max_block_y` | `integer` | Optional | `1024` | Ceiling activation Y (`>= 500` treats sky as unbounded up to dimension max build height). |
| `vertical_exit_buffer_blocks` | `integer` | Optional | `10` | Vertical hysteresis buffer beyond `min_block_y` / `max_block_y` (clamped `4..64`). |
| `visuals` | `object` | Optional | `{}` | Optional `border_style`, `border_color`, `border_alpha` object. |
| `metadata` | `object` (`Map<String, String>`) | Optional | `{}` | Key-value string pairs synced to locked clients (max `32` entries, keys `<= 64` chars, values `<= 128` chars). |

*(Note: Datapack arenas always enforce `manualLock = false` so normal hysteresis and activation mode rules apply.)*

### Static Arena Examples

#### Example A: Circular Boss Island (`data/mypack/scme_arenas/volcano_caldera.json`)

```json
{
  "display_name": "Volcano Caldera",
  "dimension": "minecraft:overworld",
  "center_chunk_x": 32,
  "center_chunk_z": -64,
  "shape": "circle",
  "chunk_radius": 10,
  "enter_radius_blocks": 144,
  "exit_radius_blocks": 176,
  "min_block_y": 50,
  "max_block_y": 220,
  "vertical_exit_buffer_blocks": 16,
  "visuals": {
    "border_style": "hybrid",
    "border_color": "#FF5722",
    "border_alpha": 0.85
  },
  "metadata": {
    "boss_music": "mypack:music.caldera_lord",
    "recommended_level": "45"
  }
}
```

#### Example B: Rectangular Underground Raid Hall (`data/mypack/scme_arenas/dwarven_throne.json`)

```json
{
  "display_name": "Dwarven Throne Room",
  "dimension": "minecraft:overworld",
  "center_chunk_x": 0,
  "center_chunk_z": 0,
  "shape": "rectangle",
  "chunk_radius": 8,
  "chunk_radius_z": 5,
  "enter_radius_blocks": 120,
  "enter_radius_blocks_z": 72,
  "exit_radius_blocks": 136,
  "exit_radius_blocks_z": 88,
  "min_block_y": -40,
  "max_block_y": 20,
  "vertical_exit_buffer_blocks": 8,
  "visuals": {
    "border_style": "world_border",
    "border_color": "#FFC107",
    "border_alpha": 0.75
  }
}
```

> [!NOTE]
> **Locking a Static Arena Without a Boss:** If your global SCME mode is `boss_only`, register a matching `scme_structure_profiles/<id>.json` with `"default_mode": "always_on_enter"` (since `profile_id` defaults to `<ns>:<id>`), set a reload mode in KubeJS via `ScmeEvents.registerProfiles`, or add `"area:mypack:dwarven_throne=always_on_enter"` in `scme-common.toml`.

---

## 4. Enum & Visual Value Reference

String enums in SCME datapacks are case-insensitive (hyphens and spaces also normalize to underscores):

| Field | Canonical Values | Accepted Aliases |
| :--- | :--- | :--- |
| `shape` | `"circle"`, `"square"`, `"diamond"`, `"rectangle"` | `"round"`, `"cylinder"` -> `circle`<br>`"box"`, `"cube"` -> `square`<br>`"rhombus"`, `"manhattan"` -> `diamond`<br>`"rect"`, `"freesquare"`, `"free_square"` -> `rectangle` |
| `default_mode` | `"boss_only"`, `"always_on_enter"`, `"disabled"` | `"boss"` -> `boss_only`<br>`"always"`, `"enter"`, `"area"` -> `always_on_enter`<br>`"off"`, `"false"`, `"none"` -> `disabled` |
| `visuals.border_style` | `"default"`, `"world_border"`, `"barrier_icons"`, `"hex_shield"`, `"plain_colored_barrier"`, `"pillars"`, `"hybrid"`, `"off"` | `"forcefield"`, `"barrier"`, `"border"` -> `world_border`<br>`"icons"`, `"barrier_blocks"` -> `barrier_icons`<br>`"plain"`, `"solid"`, `"ground_line"` -> `plain_colored_barrier`<br>`"disabled"`, `"none"` -> `off` |

---

## 5. Dynamic Registry Tags (`boss_structures` & `boss_entities`)

If a dungeon does not need custom padding or shape tuning, you can mark structures and entities as bosses using standard Minecraft/NeoForge registry tags (`ScmeTags`).

### Recognized Tag Keys

| Tag ID | Registry | Datapack File Path | Purpose |
| :--- | :--- | :--- | :--- |
| `#scme:boss_structures` | `worldgen/structure` | `data/scme/tags/worldgen/structure/boss_structures.json` | Marks structures as SCME boss structures (uses profile if present, or SCME's fallback structure settings). |
| `#c:boss_structures` | `worldgen/structure` | `data/c/tags/worldgen/structure/boss_structures.json` | Common NeoForge cross-mod boss structure tag recognized by SCME. |
| `#minecraft:boss_structures` | `worldgen/structure` | `data/minecraft/tags/worldgen/structure/boss_structures.json` | Vanilla-namespace boss structure tag recognized by SCME. |
| `#scme:boss_entities` | `entity_type` | `data/scme/tags/entity_type/boss_entities.json` | Marks entity types as bosses for `BOSS_ONLY` detection and retention checks. |

### Optional Mod Entries (`"required": false`)

Use `{ "id": "...", "required": false }` when referencing optional mods in a modpack so removing a mod does not break datapack loading:

#### `data/scme/tags/worldgen/structure/boss_structures.json`

```json
{
  "replace": false,
  "values": [
    { "id": "mydungeonmod:abyssal_temple", "required": false },
    { "id": "skybosses:valkyrie_ring", "required": false }
  ]
}
```

#### `data/scme/tags/entity_type/boss_entities.json`

```json
{
  "replace": false,
  "values": [
    { "id": "mydungeonmod:abyssal_leviathan", "required": false },
    { "id": "skybosses:valkyrie_queen", "required": false }
  ]
}
```

---

## 6. Live `/reload` Workflow & Client Sync

SCME registers `ScmeDatapackReloadListener` via NeoForge's `AddReloadListenerEvent` (rather than world-startup-only `DataPackRegistryEvent.NewRegistry`), so changes take effect without restarting the game:

1. **Edit JSONs:** Update any `scme_structure_profiles/*.json`, `scme_arenas/*.json`, or tag file while the game or server is running.
2. **Run `/reload`:**
   - `StructureProfilesListener` parses `scme_structure_profiles` JSONs.
   - `StaticArenasListener` parses `scme_arenas` JSONs and calls `ScmeApi.fireReloadEventAndApply(...)`.
   - `ScmeReloadEvent` fires once on the main server thread (letting KubeJS `ScmeEvents.registerProfiles` / `registerArenas` and Java mods inspect, add, or remove reload entries).
   - SCME swaps the reload maps and calls `ArenaDetector.bumpConfigVersion()`, refreshing active player arena locks on the next tick.
3. **Client Sync:** NeoForge's `OnDatapackSyncEvent` sends `S2CSyncDatapackArenasPayload` to connected clients on `/reload` (and on login), updating client-side profile visuals, Cloth Config listings, and activation mode displays. On disconnect (`ClientPlayerNetworkEvent.LoggingOut`), client reload state is cleared so server profiles do not carry over into singleplayer worlds.

*(Malformed JSON files do not crash the server; SCME logs a `[SCME] Failed to parse ...` warning with the file `ResourceLocation` and Codec error message, and skips that entry.)*

---

## 7. User Override Precedence & Cloth Config

Datapack JSONs interact with local `scme-common.toml`, `config/scme/user_structures.json`, and Cloth Config in four layers:

1. **Precedence Order:**
   `Built-In Defaults` < `Mod API` < **`Datapack / KubeJS (Reload)`** < `Sparse User Overrides`.
2. **Cloth Config Listing:**
   Structure profiles added by a datapack appear in SCME's Cloth Config menu under **"Datapack, KubeJS & Mod API Profiles"** (synced to clients via `S2CSyncDatapackArenasPayload`).
3. **Sparse Saving:**
   When a player saves Cloth Config, SCME compares each structure's sliders against `StructureArenaProfiles.getDefaultProfile(id)` (`Reload -> Mod API -> Built-In`).
   - If the player did not modify a datapack profile, nothing is written to `user_structures.json` or `scme-common.toml`. Updating that profile in a later modpack version applies automatically.
   - If a player edits or disables a profile locally, only that override is saved, and it takes priority until reset in Cloth Config.
