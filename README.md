# Spatial Chunk Management Engine (SCME)

**Spatial Chunk Management Engine (SCME)** is a server and client chunk management mod for Minecraft **1.21.1 (NeoForge)**.

During boss fights, structure raids, and island encounters, SCME pins server chunk loading, simulation distance, entity tracking, and client terrain mesh grids to the arena bounds so chunks do not load, unload, or rebuild meshes as you move across chunk borders.

---

## How It Works: Decoupling the 3 Coordinate Centers

In vanilla Minecraft, every time you cross a 16x16 chunk boundary during a mobile boss fight (such as the **Ender Dragon**, **Draconic Evolution Chaos Guardian**, or **Cataclysm** bosses):
1. `ChunkMap#move` shifts your server `PLAYER` tickets (+R leading edge, -R trailing edge).
2. WorldGen worker threads load/generate outer chunks while unloading trailing chunks.
3. The server streams `ClientboundSetChunkCacheCenterPacket` and chunk light packets.
4. The client shifts `ClientChunkCache.Storage` and `ViewArea#repositionCamera`, dropping VBO meshes on the far side of the island and rebuilding new ones.
5. To see across a 28-chunk-wide island from one edge to the other, players normally have to set Render Distance to **24-32 chunks** (mostly empty void).

When you enter an Arena Zone, **SCME** anchors three engine layers:
1. **Server Chunk Loading & Simulation (`ChunkMapMixin`, `PlayerChunkSenderMixin`, `TrackedEntityMixin`):**
   - Pins the player's `SectionPos` ticket origin and `ChunkTrackingView.Positioned` to the **Arena Center** with radius `R_arena`.
   - Evaluates **Simulation Distance** from the Arena Center so healing crystals, pillars, and projectiles on the opposite edge of the island continue ticking.
   - Keeps entities inside the Arena tracked edge-to-edge (`TrackedEntityMixin`).
2. **Client Storage & Modulo Mesh Grid (`ClientArenaState`, `ViewAreaMixin`):**
   - Locks `ClientChunkCache` and `ViewArea#repositionCamera` to the Arena Center so VBO meshes on the far side of the island are not wrapped or dropped.
3. **Camera BFS Occlusion vs. Arena Boundary (`SectionOcclusionGraphMixin`, `GameRendererMixin`, `SodiumOcclusionCullerMixin`, `SodiumRenderSectionManagerMixin`):**
   - Keeps the `Camera` and `Frustum` on the player's eyes for perspective and occlusion culling.
   - Evaluates the render distance boundary against the **Arena Center** instead of the camera, and expands the fog/depth envelope to the arena diameter (`2 * R_arena`) so you can stand on one edge looking across and see the full arena at lower Render Distances.

---

## Built-In Detectors & Commands

- **Main End Island (`minecraft:the_end` @ `[0, 0]`):** Radius 10 chunks (21x21 = 441 chunks), Enter <= 160m, Exit > 184m.
- **Draconic Evolution Chaos Islands (`minecraft:the_end` @ `10,000x` grid):** Radius 14 chunks (29x29 = 841 chunks), Enter <= 256m, Exit > 288m.
- **Dynamic Boss Structure Arenas:** Anchors to structures when fighting boss entities inside structure bounding boxes.
- **Commands (`/scme`):**
  - `/scme status` - Inspect active spatial chunk lock, footprint, and hysteresis bounds.
  - `/scme here [radius] [shape]` - Pin chunk loading and rendering to your current chunk.
  - `/scme unlock` - Release manual lock override.
  - `/scme list` - List built-in detectors and custom registered arenas.
  - `/scme register <id> <radius>` - Register a custom arena at your current chunk.
  - `/scme remove <id>` - Remove a custom arena.
  - `/scme mode <boss_only|always_on_enter|disabled>` - Switch global activation mode.
  - `/scme shape <circle|square|diamond|rectangle>` - Change footprint geometry.
  - `/scme outline` - Toggle in-world 3D arena outline and structure center indicator.
  - `/scme debug` - Toggle live telemetry overlay on screen.
  - `/scme dump` - Capture a JSON state and PNG screenshot debug snapshot.

---

## 3D Dev View & Structure Center Indicator

When toggling 3D outlines via `/scme outline` or config:
- **Green — Enter Box:** Activation volume triggering the spatial chunk lock.
- **Orange — Exit Box:** Hysteresis release boundary preventing perimeter flickering.
- **Yellow — Locked Chunk Grid:** All chunk columns currently loaded and simulated.
- **Purple — Structure & Arena Center Indicator:**
  - Vertical axis pillar from structure floor to ceiling.
  - Corner struts (0.25m offset) visible from any angle.
  - Ground and ceiling crosshair reticles (radius 4m).
  - 3D mid-height crosshair and 2x2x2 wireframe cube marking the structure/chunk center.
- **White — Structure Piece Bounding Boxes:** Constituent jigsaw pieces.

*Note: All dev/debug settings (in-game commands, telemetry overlay, 3D outlines) default to OFF.*

---

## Developer API, Datapacks & KubeJS 7.2 Wiki

SCME includes a Java API (`com.eldodoron.scme.api.*`), reloadable Datapack JSON formats and registry tags, and an optional KubeJS 7.2 plugin (`kubejs.plugins.txt`):

- **Online Wiki (GitHub Pages):** https://eldodoron.github.io/scme/
- **Local Wiki Home:** [Wiki & Architecture](docs/wiki/README.md)
- **Datapack Guide:** [Datapack JSON & Tags](docs/wiki/datapacks.md) (`scme_structure_profiles`, `scme_arenas`, `#scme:boss_structures`, `#scme:boss_entities`)
- **KubeJS 7.2 Guide:** [KubeJS 7.2 Scripting](docs/wiki/kubejs.md) (`SCME`, `ScmeEvents`, `SCMEClient`, `ScmeClientEvents`)
- **Java API Reference:** [Java API](docs/wiki/java-api.md) (`ScmeApi`, `ArenaView`, entity-bound arenas, `BossStateProvider`, NeoForge events, `ScmeClientApi`)
- **Storefront Descriptions:** [Modrinth](docs/storefront/MODRINTH.md) and [CurseForge](docs/storefront/CURSEFORGE.md)
