# Project: SCME Arena Border & Structure Enhancements

## Architecture
- **Configuration & Enum Subsystem**: `com.eldodoron.scme.core.ArenaBorderStyle`, `StructureArenaProfiles`, `ScmeConfig`, `ClothConfigIntegration`, `NativeFallbackConfigScreen`.
- **Render & Geometry Subsystem**: `com.eldodoron.scme.client.border.ArenaBorderRenderer`, `ArenaBorderRenderTypes`, `HexTextureGeneratorTest`.
- **Chunk Tracking & Detection Subsystem**: `com.eldodoron.scme.core.ArenaDetector`, `ArenaZone`, `ChunkMapMixin`, `ViewAreaMixin`, `ClientChunkCacheMixin`, `ClientArenaState`.

## Feature Inventory
| # | Feature | Description | Milestone | Source |
|---|---------|-------------|-----------|--------|
| 1 | R1: Global Border Style Filter | Exclude "Follow Global Setting" (DEFAULT) from Cloth Config global border style dropdown using `startSelector` with `concreteValues()`; keep available in per-structure dropdowns. | M1 | Survey 1 |
| 2 | R3: Plain Colored Barrier Enum & Config | Cleanly replace `GROUND_LINE` with `PLAIN_COLORED_BARRIER` across enums, config, 11 built-in profiles, screens, lang, and parse legacy `"ground_line"` for backward compatibility. | M1 | Survey 1 |
| 3 | R5: Desert Temple Registration & Config | Register `minecraft:desert_pyramid` as built-in profile with default R=3; expose in Cloth Config Vanilla tab and Advanced tab. | M1 | Survey 1, Survey 3 |
| 4 | R2: Continuous Hex Shield UV Tiling | Continuous perimeter arc-length parameterization $s \in [0, P]$ in `ArenaBorderRenderer` and toroidal texture regeneration in `HexTextureGeneratorTest` to eliminate seams and cuts. | M2 | Survey 2 |
| 5 | R3: Plain Colored Barrier Rendering | Render `PLAIN_COLORED_BARRIER` as full-height translucent forcefield wall ($minY \to maxY$) with horizontal caps using solid white 16x16 PNG; decouple `PILLARS` texture. | M2 | Survey 2 |
| 6 | R4: One-Block-Wide Arena Pillars | Set `halfWidth = 0.5` (1.0 block total width) across Circle, Diamond, and Rect; subdivide wall spans to guarantee symmetric 1.0-block cruciform corner pillars. | M2 | Survey 2 |
| 7 | R5: Dynamic Piece Bounding & Runaway Fix | Fix runaway +1 margin loop in `refreshZoneIfConfigChanged`; aggregate compound bounding box from `StructureStart.getPieces()` to compute accurate chunk radius. | M3 | Survey 3 |
| 8 | R6: Zero Redundant Chunk Reloading (Server) | Invert ticket swap order (`addPlayer` before `removePlayer`) in `ChunkMapMixin` and send player render distance on exit to prevent chunk drops. | M3 | Survey 3 |
| 9 | R6: Zero Redundant Chunk Re-meshing (Client) | Remove camera snapping in `ViewAreaMixin` to eliminate VBO mesh resets (`RenderSection.setOrigin` / `reset()`); preserve client chunk storage in `ClientChunkCacheMixin`. | M3 | Survey 3 |
| 10 | Final Build, Verification & Artifact Export | Clean `./gradlew compileJava`, `./gradlew build`, execute test suite, and copy compiled JAR artifact to `C:\Users\chris\Desktop\`. | M4 | Original Request |
| 11 | Default Arena Border Setting: OFF | Set default global border style to `ArenaBorderStyle.OFF` in `ScmeConfig` and Cloth Config screen. | M1 | User Follow-up |
| 12 | Remove Hue Slider | Remove `GLOBAL_BORDER_HUE_SHIFT` and hue slider from `ScmeConfig` and config GUI screens. | M1 | User Follow-up |
| 13 | Hydra Lair Default Configuration | Increase Twilight Forest Hydra Lair (`twilightforest:hydra_lair`) default chunk radius to R=6 and calibrate enter/exit bounds for Hydra arena geometry. | M1 | User Follow-up |

## Milestones
| # | Name | Scope | Dependencies | Status |
|---|------|-------|-------------|--------|
| M1 | Configuration, Enums & Profiles | R1 (Global dropdown filter), R3 (Enum & profile replacement), R5 (Desert Temple registration & GUI entries), Default OFF, Remove Hue Slider, Hydra Lair calibration | none | DONE |
| M2 | Border Rendering & Pillar Geometry | R2 (Hex UV tiling & texture), R3 (Plain barrier rendering), R4 (1.0-block pillar geometry) | M1 | DONE |
| M3 | Dynamic Bounding & Zero Redundant Chunk Reloading | R5 (Piece bounding & runaway fix), R6 (Chunk retention & mesh preservation on transition) | M1 | DONE |
| M4 | Final Build, Verification & Deliverable Export | Full compile, tests, build, and export mod JAR to `C:\Users\chris\Desktop\` | M1, M2, M3 | DONE |

## Interface Contracts
### ArenaBorderStyle ↔ Client GUI & Renderer
- `ArenaBorderStyle.concreteValues()`: Returns `ArenaBorderStyle[]` containing all styles except `DEFAULT`.
- `ArenaBorderStyle.fromString(String, ArenaBorderStyle)`: Returns `PLAIN_COLORED_BARRIER` when input is `"plain_colored_barrier"`, `"plain"`, `"solid"`, or legacy `"ground_line"`.
- `ArenaBorderRenderTypes.PLAIN_BARRIER_TEXTURE`: `scme:textures/environment/plain_barrier.png` (16x16 pure white ARGB).
- `ArenaBorderRenderTypes.PILLAR_TEXTURE`: Dedicated `textures/environment/pillar.png` gradient ribbon texture for pillars.

### StructureArenaProfiles ↔ ArenaDetector & Cloth Config
- `StructureArenaProfiles.hasExplicitProfile("minecraft:desert_pyramid") == true` with default `customChunkRadiusX = 3, customChunkRadiusZ = 3`.
- `StructureArenaProfiles.getProfile("twilightforest:hydra_lair")` has default chunk radius R=6 and calibrated horizontal/vertical enter/exit paddings.
- `ArenaDetector.detectActiveBossStructureArena`: Aggregates `start.getPieces()` into an encapsulating `BoundingBox` before computing distance and bounds.

### Chunk System ↔ Client Level Renderer
- `ViewAreaMixin`: Does NOT alter `repositionCamera(double, double)` origin coordinates. Uses expanded view distance to retain all existing chunk meshes.
- `ClientChunkCacheMixin`: Clamps `updateViewRadius` to `Math.max(viewRadius, mc.options.getEffectiveRenderDistance())`.

## Code Layout
- `src/main/java/com/eldodoron/scme/core/`: Enums, Profiles, Zone models, Zone detectors.
- `src/main/java/com/eldodoron/scme/client/border/`: Border renderers and render types.
- `src/main/java/com/eldodoron/scme/client/gui/`: Cloth Config integration and Native fallback GUI.
- `src/main/java/com/eldodoron/scme/config/`: NeoForge common configuration specifications.
- `src/main/java/com/eldodoron/scme/mixin/server/`: Server chunk map and tracking mixins.
- `src/main/java/com/eldodoron/scme/mixin/client/`: Client level renderer, view area, and client chunk cache mixins.
- `src/main/resources/assets/scme/`: Textures and localization JSON.
- `src/test/java/com/eldodoron/scme/`: Unit tests and texture generation tests.
