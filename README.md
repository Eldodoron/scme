# Spatial Chunk Management Engine (SCME)

**Spatial Chunk Management Engine (SCME)** is a high-impact server and client chunk management optimization mod for Minecraft **1.21.1 (NeoForge)** (with **1.20.1** compatibility architecture).

Unlike traditional performance mods that try to make chunk loading or meshing faster while you move, **SCME eliminates the need to load, unload, generate, or re-mesh chunks altogether during boss fights, structure raids, and island encounters.**

---

## How It Works: Decoupling the 3 Coordinate Centers

In standard Minecraft, every time you cross a 16x16 chunk boundary during a high-mobility boss fight (like the **Ender Dragon**, **Draconic Evolution Chaos Guardian**, or **Cataclysm** bosses):
1. `ChunkMap#move` shifts your server `PLAYER` tickets (+R leading edge, -R trailing edge).
2. WorldGen worker threads spin up to load/generate outer chunks while unloading trailing chunks.
3. The server streams `ClientboundSetChunkCacheCenterPacket` and chunk light packets.
4. The client shifts `ClientChunkCache.Storage` and `ViewArea#repositionCamera`, dropping VBO meshes on the far side of the island and rebuilding new ones.
5. Even worse, to see across a 28-chunk-wide island from one edge to the other, players normally have to set Render Distance to **24-32 chunks** (80% empty void).

When you enter a Spatial Arena Zone, **SCME** synchronizes all three engine layers:
1. **Server Chunk Loading & Simulation (`ChunkMapMixin`, `PlayerChunkSenderMixin`, `TrackedEntityMixin`):**
   - Pins the player's `SectionPos` ticket origin and `ChunkTrackingView.Positioned` to the **Arena Center** with radius R_arena.
   - Evaluates **Simulation Distance** from the Arena Center so healing crystals, pillars, and projectiles on the opposite edge of the island continue ticking.
   - Keeps all entities inside the Arena tracked edge-to-edge (`TrackedEntityMixin`).
2. **Client Storage & Modulo Mesh Grid (`ClientArenaState`, `ViewAreaMixin`):**
   - Locks `ClientChunkCache` and `ViewArea#repositionCamera` to the Arena Center so VBO meshes on the far side of the island are never wrapped or dropped.
3. **Camera BFS Occlusion vs. Arena Boundary (`SectionOcclusionGraphMixin`, `GameRendererMixin`, `SodiumOcclusionCullerMixin`, `SodiumRenderSectionManagerMixin`):**
   - Keeps the `Camera` and `Frustum` on the player's real eyes for accurate perspective and occlusion culling.
   - Evaluates the render distance boundary against the **Arena Center** instead of the camera, and expands the fog/depth envelope to the full arena diameter (2 * R_arena) so you can stand on the West edge looking East and see the entire island clearly at half the Render Distance.

---

## Built-In Detectors & Commands

- **Main End Island (`minecraft:the_end` @ `[0, 0]`):** Radius 10 chunks (21x21 = 441 chunks), Enter <= 160m, Exit > 184m.
- **Draconic Evolution Chaos Islands (`minecraft:the_end` @ `10,000x` grid):** Radius 14 chunks (29x29 = 841 chunks), Enter <= 256m, Exit > 288m.
- **Dynamic Boss Structure Arenas:** Automatically anchors to structures when fighting boss entities inside structure bounding boxes.
- **Commands (`/scme`):**
  - `/scme status` - Inspect active spatial chunk lock, footprint, and hysteresis bounds.
  - `/scme here [radius] [shape]` - Spatially pin chunk loading & rendering to your current chunk.
  - `/scme unlock` - Release manual spatial lock override.
  - `/scme list` - List built-in detectors and custom registered arenas.
  - `/scme register <id> <radius>` - Register a custom arena at your current chunk.
  - `/scme remove <id>` - Remove a custom arena.
  - `/scme mode <boss_only|always_on_enter|disabled>` - Switch global activation mode.
  - `/scme shape <circle|square|diamond|rectangle>` - Dynamically change footprint geometry.
  - `/scme outline` - Toggle in-world 3D arena outline and structure center indicator.
  - `/scme debug` - Toggle live telemetry overlay on screen.
  - `/scme dump` - Capture a full JSON state and PNG screenshot debug snapshot.

---

## 3D Dev View & Structure Center Indicator

When toggling 3D outlines via `/scme outline` or config:
- 🟩 **Enter Box:** Activation volume triggering the spatial chunk lock.
- 🟧 **Exit Box:** Hysteresis release boundary preventing perimeter thrashing.
- 🟨 **Locked Chunk Grid:** Visual representation of all columns loaded and simulated.
- 🟪 **Structure & Arena Center Indicator:**
  - Full vertical axis pillar from structure floor to ceiling.
  - Corner struts (0.25m offset) ensuring high visibility from any distance or camera angle.
  - Ground and ceiling crosshair reticles (radius 4m).
  - 3D mid-height crosshair and 2x2x2 wireframe cube marking the exact structure/chunk center.
- ⬜ **Structure Piece Bounding Boxes:** Visualizes constituent jigsaw pieces to spot gaps.

*Note: All dev/debug settings (in-game commands, telemetry overlay, 3D outlines) are toggled OFF by default for clean, zero-intrusion gameplay.*

