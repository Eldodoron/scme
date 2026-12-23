# Spatial Chunk Management Engine (SCME)

**Spatial Chunk Management Engine (SCME)** is a server and client chunk management mod for **Minecraft 1.21.1 (NeoForge)**. It pins chunk tickets, simulation distance, entity tracking, and client terrain mesh grids to boss arenas and structure bounds, preventing mid-fight chunk load/unload churn and VBO mesh rebuilds while keeping the entire arena visible at lower Render Distances.

---

### Links & Documentation

* **Wiki & API Documentation:** [https://eldodoron.github.io/scme/](https://eldodoron.github.io/scme/)
* **Datapack Guide:** [https://eldodoron.github.io/scme/datapacks](https://eldodoron.github.io/scme/datapacks)
* **KubeJS 7.2 Guide:** [https://eldodoron.github.io/scme/kubejs](https://eldodoron.github.io/scme/kubejs)
* **Java API Reference:** [https://eldodoron.github.io/scme/java-api](https://eldodoron.github.io/scme/java-api)
* **GitHub Source Code:** [https://github.com/Eldodoron/scme](https://github.com/Eldodoron/scme)
* **Issue Tracker:** [https://github.com/Eldodoron/scme/issues](https://github.com/Eldodoron/scme/issues)

---

## How SCME Works

In vanilla Minecraft, crossing a 16x16 chunk border during mobile boss fights shifts player chunk tickets on the server, triggers chunk loads and unloads, and moves the client chunk storage grid, which drops and rebuilds terrain meshes on the far side of the arena.

When a player enters an **Arena Zone**, SCME pins three layers around the **Arena Center**:

1. **Server Chunk Loading, Simulation & Entity Tracking:** Locks chunk tickets, simulation distance, and entity tracking to the arena footprint so bosses, crystals, and projectiles stay loaded and ticking across the whole arena.
2. **Client Chunk Cache & Mesh Grid:** Keeps `ClientChunkCache`, `ViewArea`, and **Sodium**'s section manager centered on the arena so far-side meshes are not dropped when moving across chunk lines.
3. **Player Camera vs. Arena Render Horizon:** Keeps the camera and frustum on the player while evaluating render distance and fog/depth bounds against the full arena diameter (`2 x R`), so the opposite side of the arena stays visible without raising global Render Distance.

---

## Features

* **4 Arena Footprint Shapes & 3D Bounds:** `CIRCLE`, `SQUARE`, `DIAMOND`, and `RECTANGLE` footprints with 3D `(X, Y, Z)` entry and exit hysteresis so underground dungeons do not activate from the surface.
* **3D Proximity Borders:** Optional perimeter borders (`WORLD_BORDER`, `HEX_SHIELD`, `PLAIN_COLORED_BARRIER`, `PILLARS`, `BARRIER_ICONS`, `HYBRID`, or `OFF`) that fade in near the exit boundary.
* **Activation Modes:** Set `BOSS_ONLY`, `ALWAYS_ON_ENTER`, or `DISABLED` globally, per mod namespace, or per structure in **Cloth Config** (or the built-in fallback config screen).
* **Client Mod Compatibility:** Works with **Sodium**, **Iris**, **Cloth Config**, **Distant Horizons**, and **Atmospherics**.

### Built-In Structure & Boss Profiles

| Mod / Dimension | Pre-Configured Arenas & Structures |
| :--- | :--- |
| **Vanilla Minecraft** | Main End Island, Ocean Monument, Ancient City, Trial Chambers, Nether Fortress, Bastion Remnant, Stronghold, Woodland Mansion, Pillager Outpost, Jungle/Desert Pyramids |
| **Draconic Evolution** | Chaos Islands |
| **L_Ender's Cataclysm** | Burning Arena, Cursed Pyramid, Ancient Factory, Acropolis, Sunken City, Soul Black Smith, Frosted Prison, Ruined Citadel, Amethyst Nest, Kobolediator Shrine |
| **The Twilight Forest** | Naga Courtyard, Lich Tower, Minoshroom Labyrinth, Hydra Lair, Knight Stronghold, Dark Tower, Yeti Cave, Aurora Palace |
| **Bosses' Rise (`block_factorys_bosses`)** | Sandworm Nest, Dragon Tower, Underworld Arena, Yeti Hideout, Kraken Ship |
| **BOMD, IDAS, Mowzie's Mobs, Alex's Caves & Blue Skies** | Lich Tower, Obsidilith Arena, Gauntlet Arena, Void Blossom, Wroughtnaut Chamber, Frostmaw Lair, Luxtructosaurus Volcano, Blinding Dungeons, IDAS Citadels & Castles, and more |

---

## Modpack, Datapack & Developer Support

* **Datapacks (`/reload`):** Add or override structure profiles (`data/<ns>/scme_structure_profiles/<id>.json`), static coordinate arenas (`data/<ns>/scme_arenas/<id>.json`), and registry tags (`#scme:boss_structures`, `#c:boss_structures`, `#scme:boss_entities`). Reloads live via `/reload` and syncs to clients.
* **KubeJS 7.2 Integration (Optional):** Loaded automatically when KubeJS 7.2 is present (`SCME` & `SCMEClient` bindings, `ScmeEvents` & `ScmeClientEvents`) for entity-bound boss arenas, progression gating, mid-fight arena resizing, and client HUD or music hooks.
* **Java Public API (`com.eldodoron.scme.api.*`):** Builders, persistent entity-bound arenas, `BossStateProvider`, NeoForge events, live arena updates, and `ScmeClientApi` for client mods.

Full documentation, JSON schemas, and script examples are available on the **[SCME Wiki](https://eldodoron.github.io/scme/)**.

---

## Controls & Commands

* **`F9`:** Toggle a personal Quick-Lock arena around your current chunk.
* **`F7`:** Toggle 3D debug wireframe outlines.
* **`F8`:** Save a JSON + PNG debug snapshot.
* **`/scme`** *(off by default; set `enable_commands = true` in `config/scme-common.toml`)*: `status`, `here`, `unlock`, `mode`, `shape`, `profile`, `debug`, `dump`.
