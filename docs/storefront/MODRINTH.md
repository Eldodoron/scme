# Spatial Chunk Management Engine (SCME)

Pins server chunk loading, simulation distance, entity tracking, and client terrain mesh grids to boss arenas and structure bounds in **Minecraft 1.21.1 (NeoForge)**. Prevents mid-fight chunk load/unload churn and client VBO rebuilds while keeping the full arena visible even at lower Render Distances.

---

### Links
- **Wiki & API Documentation:** https://eldodoron.github.io/scme/
  - [Datapack Guide](https://eldodoron.github.io/scme/datapacks)
  - [KubeJS 7.2 Guide](https://eldodoron.github.io/scme/kubejs)
  - [Java API Reference](https://eldodoron.github.io/scme/java-api)
- **Source Code:** https://github.com/Eldodoron/scme
- **Issue Tracker:** https://github.com/Eldodoron/scme/issues

---

## How It Works

In vanilla Minecraft, crossing a 16x16 chunk boundary during mobile boss fights (such as the **Ender Dragon**, **Draconic Evolution Chaos Guardian**, or **Cataclysm** bosses) shifts player chunk tickets on the server, queues chunk loads/unloads, and repositions the client chunk grid, dropping and rebuilding terrain meshes on the opposite side of the arena.

When you enter an arena, **SCME** anchors three parts of the game around the **Arena Center**:

1. **Server Tickets, Simulation & Entity Tracking:** Locks chunk loading, simulation distance, and entity tracking to the arena footprint so crystals, pillars, minions, and projectiles keep ticking across the whole room.
2. **Client Chunk Cache & Mesh Grid:** Keeps `ClientChunkCache`, `ViewArea`, and **Sodium**'s render section manager centered on the arena so far-side meshes are not evicted as you move.
3. **Player Camera vs. Arena Render Horizon:** Leaves the camera and frustum at your player position while checking distance cutoffs and fog/depth bounds against the arena diameter (`2 * R`), keeping the far wall visible without raising global Render Distance.

---

## Features

- **4 Footprint Shapes & 3D Hysteresis:** Supports `CIRCLE`, `SQUARE`, `DIAMOND`, and `RECTANGLE` chunk footprints with 3D `(X, Y, Z)` entry and exit buffers so underground dungeons do not activate while walking on the surface above them.
- **3D Proximity Borders:** Optional perimeter borders (`WORLD_BORDER`, `HEX_SHIELD`, `PLAIN_COLORED_BARRIER`, `PILLARS`, `BARRIER_ICONS`, `HYBRID`, or `OFF`) that fade in only when you approach the exit boundary.
- **Activation Modes (`BOSS_ONLY` / `ALWAYS_ON_ENTER` / `DISABLED`):** Configurable globally, per mod namespace, or per structure through **Cloth Config** (or the built-in fallback config screen).
- **Built-In Structure Profiles:**
  - **Vanilla:** Main End Island, Ocean Monument, Ancient City, Trial Chambers, Nether Fortress, Bastion Remnant, Stronghold, Woodland Mansion, Pillager Outpost, Jungle/Desert Pyramids.
  - **L_Ender's Cataclysm:** Burning Arena, Cursed Pyramid, Ancient Factory, Acropolis, Sunken City, Soul Black Smith, Frosted Prison, Ruined Citadel, Amethyst Nest, Kobolediator Shrine.
  - **Draconic Evolution:** Chaos Islands.
  - **The Twilight Forest:** Naga Courtyard, Lich Tower, Minoshroom Labyrinth, Hydra Lair, Knight Stronghold, Dark Tower, Yeti Cave, Aurora Palace.
  - **Bosses' Rise (`block_factorys_bosses`):** Sandworm Nest, Dragon Tower, Underworld Arena, Yeti Hideout, Kraken Ship.
  - **Bosses of Mass Destruction (BOMD), Mowzie's Mobs, Alex's Caves, Blue Skies & IDAS.**
- **Client Mod Support:** Compatible with **Sodium**, **Iris**, **Cloth Config**, **Distant Horizons**, and **Atmospherics**.

---

## Modpacks, Datapacks & Java API

- **Datapacks (`/reload`):** Define or override structure profiles (`data/<ns>/scme_structure_profiles/<id>.json`), static coordinate arenas (`data/<ns>/scme_arenas/<id>.json`), and boss tags (`#scme:boss_structures`, `#c:boss_structures`, `#scme:boss_entities`). Changes reload live with `/reload` and sync to connected clients.
- **KubeJS 7.2 Support (Optional):** Loaded automatically through `kubejs.plugins.txt` when KubeJS 7.2 is installed. Exposes `SCME` / `SCMEClient` bindings and `ScmeEvents` / `ScmeClientEvents` for entity-bound boss arenas, progression gating, mid-fight arena resizing, and client HUD or music triggers.
- **Java Public API (`com.eldodoron.scme.api.*`):** Optional `compileOnly` API for registering structure profiles, entity-bound arenas, `BossStateProvider` callbacks (`NOT_MATCHED`, `DORMANT`, `ACTIVE`, `DEFEATED`), NeoForge events, live arena updates, and client state queries (`ScmeClientApi`).

> Documentation, JSON schemas, and KubeJS examples: **[SCME Wiki](https://eldodoron.github.io/scme/)**.

---

## Controls & Commands

- **`F9`:** Toggle a personal Quick-Lock arena at your current chunk.
- **`F7`:** Toggle 3D debug wireframe outlines (enter/exit boxes and chunk grid).
- **`F8`:** Save a JSON + PNG debug snapshot.
- **`/scme`** *(disabled by default; set `enable_commands = true` in `config/scme-common.toml`)*: `status`, `here`, `unlock`, `mode`, `shape`, `profile`, `debug`, `dump`.
