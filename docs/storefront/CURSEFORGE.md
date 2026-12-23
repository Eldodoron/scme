# Spatial Chunk Management Engine (SCME)

SCME is a NeoForge 1.21.1 engine mod that decouples chunk loading, simulation distance, entity tracking, and client render grids from the player's position and anchors them to a structure or fixed location in the world.

> **Modpack developers and mod authors:** Check the **Modpack & Developer Integration** section below for direct links to the documentation wiki, reloadable datapack schemas, KubeJS 7.2 bindings/events, Java API 1.0.0 reference, and GitHub source code.

---

## Technical Overview

In vanilla Minecraft, every chunk-related system follows the player as they move:

* `ChunkMap` shifts the player's chunk ticket origin whenever they cross a 16x16 chunk border, queuing loads on the leading edge and unloads on the trailing edge.
* Simulation distance and entity tracking follow the player, which means entities on the opposite side of a large structure or island can stop ticking or disappear from the client.
* `ClientChunkCache` and `ViewArea` shift their storage grids to match, dropping and rebuilding terrain meshes as you move back and forth inside the same area.
* To see from one edge of a large island or structure to the other, you have to raise global Render Distance well past the actual area size.

When a player enters a configured zone (a worldgen structure, dimension island, static coordinate area, or entity-bound arena), SCME moves those reference centers from the player onto that location until they leave:

1. **Server chunk tickets, simulation, and entity tracking:** Pins the player's `SectionPos` ticket center, `ChunkTrackingView`, and entity tracking distance checks to the zone center and footprint. Chunks inside the zone stay loaded and ticking while the player moves around inside it.
2. **Client chunk cache and mesh grid:** Anchors `ClientChunkCache`, `ViewArea`, and Sodium's render section manager to the zone center so far-side terrain meshes are not evicted or rebuilt when crossing chunk boundaries.
3. **Camera vs. render/fog bounds:** Leaves the camera and frustum on the player while measuring render distance cutoffs and fog/depth envelopes against the zone center and diameter (`2 * R`). The player can stand at one edge and see across the opposite side without increasing global Render Distance.

Outside an active zone, vanilla chunk loading, fog, and compatible rendering mods run normally.

---

## Features

* **4 footprint shapes with 3D bounds:** `CIRCLE`, `SQUARE`, `DIAMOND`, and `RECTANGLE` footprints with separate `(X, Y, Z)` entry and exit hysteresis buffers so underground structures do not trigger from the surface and players do not flicker the lock at the border.
* **Activation modes:** `BOSS_ONLY` (default), `ALWAYS_ON_ENTER`, or `DISABLED`, configurable globally, per mod namespace, or per structure in Cloth Config or the built-in fallback config screen.
* **Per-world instance dismissal:** Individual players can dismiss or restore a specific structure instance at its exact `(dimension, coordinates)` in that world save without affecting other worlds or other instances of the same structure.
* **Smooth entry/exit transitions:** Optional ring-by-ring wave unloading on entry and wave reloading on exit (`smooth_chunk_transitions`).
* **Optional perimeter borders:** `WORLD_BORDER`, `HEX_SHIELD`, `PLAIN_COLORED_BARRIER`, `PILLARS`, `BARRIER_ICONS`, `HYBRID`, or `OFF` (default). Borders fade in only near the exit boundary.
* **World-space border fog:** Optional arena-shaped fog matching the zone footprint, with compatibility handling for Iris/Oculus shaderpacks, Distant Horizons, and Atmospherics.
* **Compatibility:** Optional client support for Sodium, Iris, Cloth Config, Distant Horizons, and Atmospherics.

### Included Structure Profiles

SCME ships with default profiles covering structures and islands where mobile encounters commonly cross chunk borders:

| Source | Profiles |
| :--- | :--- |
| **Vanilla Minecraft** | Main End Island, Ocean Monument, Ancient City, Trial Chambers, Nether Fortress, Bastion Remnant, Stronghold, Woodland Mansion, Pillager Outpost, Jungle/Desert Pyramids |
| **Draconic Evolution** | Chaos Islands |
| **L_Ender's Cataclysm** | Burning Arena, Cursed Pyramid, Ancient Factory, Acropolis, Sunken City, Soul Black Smith, Frosted Prison, Ruined Citadel, Amethyst Nest, Kobolediator Shrine |
| **The Twilight Forest** | Naga Courtyard, Lich Tower, Minoshroom Labyrinth, Hydra Lair, Knight Stronghold, Dark Tower, Yeti Cave, Aurora Palace |
| **Bosses' Rise (`block_factorys_bosses`)** | Sandworm Nest, Dragon Tower, Underworld Arena, Yeti Hideout, Kraken Ship |
| **BOMD, IDAS, Mowzie's Mobs, Alex's Caves & Blue Skies** | Lich Tower, Obsidilith Arena, Gauntlet Arena, Void Blossom, Wroughtnaut Chamber, Frostmaw Lair, Luxtructosaurus Volcano, Blinding Dungeons, IDAS structures, and more |

---

## Modpack & Developer Integration

SCME exposes its spatial locking system so other mods and modpacks can register their own zones, override structure profiles, attach runtime logic, or read active lock state without hardcoding support inside SCME.

### Direct Links & Sources

* **Wiki Home & Architecture:** [https://eldodoron.github.io/scme/](https://eldodoron.github.io/scme/)
* **Datapack Guide (JSON schemas & tags):** [https://eldodoron.github.io/scme/datapacks](https://eldodoron.github.io/scme/datapacks)
* **KubeJS 7.2 Guide (`SCME`, `ScmeEvents`, `SCMEClient`, `ScmeClientEvents`):** [https://eldodoron.github.io/scme/kubejs](https://eldodoron.github.io/scme/kubejs)
* **Java API 1.0.0 Reference (`com.eldodoron.scme.api.*`):** [https://eldodoron.github.io/scme/java-api](https://eldodoron.github.io/scme/java-api)
* **GitHub Source Code:** [https://github.com/Eldodoron/scme](https://github.com/Eldodoron/scme)
* **Issue Tracker:** [https://github.com/Eldodoron/scme/issues](https://github.com/Eldodoron/scme/issues)

### What You Can Hook Into

* **Reloadable datapacks (`/reload`):** Define or override structure profiles (`data/<ns>/scme_structure_profiles/<id>.json`), static coordinate zones (`data/<ns>/scme_arenas/<id>.json`), and registry tags (`#scme:boss_structures`, `#c:boss_structures`, `#minecraft:boss_structures`, `#scme:boss_entities`). Merged reload data syncs to clients on login and `/reload`.
* **KubeJS 7.2 (optional):** Loaded automatically via `kubejs.plugins.txt` when KubeJS 7.2 is installed. Provides server and client bindings/events for custom zones, entity-bound zones, `preEnter` gating, live resizing/visuals/metadata updates, and client HUD or audio hooks.
* **Java API 1.0.0 (`compileOnly`):** Thread-safe mod-lifetime, reload-scoped, and runtime/entity-bound registrations (`ScmeAttachments`), quad-state `BossStateProvider` (`NOT_MATCHED`, `DORMANT`, `ACTIVE`, `DEFEATED`), NeoForge lifecycle events (`ScmeArenaEvent`, `ScmeReloadEvent`), spatial queries, live mutations with `ShrinkPolicy`, and `ScmeClientApi` (safe to reference on dedicated servers).

---

## Controls & Commands

* **`F9`:** Toggle a personal Quick-Lock zone centered on your current chunk.
* **`F7`:** Toggle 3D debug wireframe outlines (requires `enable_developer_tools = true`).
* **`F8`:** Save a JSON + PNG debug snapshot (requires `enable_developer_tools = true`).
* **`/scme`** *(disabled by default; set `enable_commands = true` in `config/scme-common.toml`)*: `status`, `here`, `unlock`, `mode`, `shape`, `profile`, `debug`, `dump`.
