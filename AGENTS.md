# SCME (Spatial Chunk Management Engine) — Complete Codebase & Architecture Map

Use this file to jump directly to the exact file, class, and line range instead of reading or scanning the whole mod.

> **Roadmap & Remaining Work:** When asked what is left to do, what's next, or about planned features, always read [`ROADMAP_AND_IDEAS.md`](./ROADMAP_AND_IDEAS.md) first before summarizing remaining tasks.

> **Important Naming Note:** Java package declarations use `com.eldodoron.scme.*` (matching the lowercase `src/main/java/com/eldodoron/scme/...` filesystem paths). Resource namespace / Mod ID is `scme`.

---

## 1. Runtime, Config & Debug Paths
- **Client Working Directory:** `run/client/` (NOT `run/`)
- **F8 Debug Snapshots & Screenshots:** `run/client/scme_debug/snapshots/snapshot_<timestamp>_KEYBIND_F8.json`
- **Active TOML Config:** `run/client/config/scme-common.toml`
- **JSON Persistence Backups:**
  - `run/client/config/scme/user_structures.json` (custom & overridden structure profiles)
  - `run/client/config/scme/user_arenas.json` (custom static coordinate arenas)
- **Bundled Mods for Testing:** `run/client/mods/` (includes Twilight Forest, Cataclysm, Mowzie's Mobs, BOMD, IDAS, Sodium, Cloth Config, etc.)

---

## 2. Complete Package & File Reference

### Root & Public API
- **`Scme.java`** (`src/main/java/com/eldodoron/scme/Scme.java`):
  - `@Mod("scme")` entrypoint, registers config (`ScmeConfig.COMMON_SPEC`), network payloads (`ModNetwork`), server tick hook (`ArenaDetector.onServerTick`), and `/scme` commands (`ArenaLockCommand`).
- **`api/ScmeApi.java` & `api/*` (`ArenaView`, `ArenaZoneBuilder`, `ArenaVisuals`, `StructureProfileSpec`, `BoundArenaSpec`, `BossStateProvider`, `api/event/*`, `api/client/*`)**:
  - Public Java API v1 for mod registrations, entity-bound arenas, events, live mutations, and client state queries.
- **`datapack/ScmeDatapackReloadListener.java` & `datapack/ScmeTags.java`**:
  - Reloadable JSON loaders (`scme_structure_profiles/`, `scme_arenas/`) and `#scme:boss_structures` / `#scme:boss_entities` tag definitions.
- **`compat/kubejs/*` & `src/main/resources/kubejs.plugins.txt`**:
  - Optional `compileOnly` KubeJS 7.2 integration (`SCME`, `SCMEClient`, `ScmeEvents`, `ScmeClientEvents`, `KubeArenaView`, `KubeStructureProfileView`).

### Core Engine (`src/main/java/com/eldodoron/scme/core/`)
- **`StructureArenaProfiles.java`** — Built-in & custom structure profiles (`Profile` record):
  - `Profile(structureId, friendlyName, preferredShape, horizontalEnterPaddingBlocks, horizontalExitBufferBlocks, verticalEnterPaddingBlocks, verticalExitBufferBlocks, extraSkyHeadroomBlocks, customChunkRadiusX, customChunkRadiusZ, borderStyle, borderColor, borderAlpha)`
  - `customChunkRadiusX = 0, customChunkRadiusZ = 0` → **Auto-Fit BoundingBox**.
  - `horizontalExitBufferBlocks` → Leave Distance / Breathing Room in blocks (`chunks * 16`, e.g., `48` = 3 chunks).
  - **Built-in registrations (`static {}`, lines `85–207`)**:
    - *Cataclysm*: `kobolediator_shrine`, `cursed_pyramid`, `ancient_factory`, `acropolis`, `burning_arena`, `sunken_city`, `soul_black_smith`, `frosted_prison`, `ruined_citadel`, `amethyst_nest`
    - *The Twilight Forest*: `naga_courtyard`, `lich_tower`, `minoshroom_labyrinth`, `hydra_lair` (Auto-Fit `0, 0`, leave `48` = 3 chunks, `HYBRID`), `knight_stronghold`, `dark_tower`, `yeti_cave`, `aurora_palace`, `hollow_tree` & `swamp_hollow_tree` (`CIRCLE`, Auto-Fit `0, 0`, disabled by default)
    - *Mowzie's Mobs / Alex's Caves / Blue Skies*: `wrought_chamber`, `frostmaw_spawn`, `umvuthana_grove`, `monastery`, `volcano`, `forsaken_cabin`, `everbright_blinding_dungeon`, `everdawn_blinding_dungeon`, `nature_dungeon`, `poison_dungeon`
    - *BOMD*: `lich_tower`, `obsidilith_arena`, `gauntlet_arena`, `void_blossom`
    - *IDAS*: `labyrinth`, `castle`, `pillager_fortress`, `tinkers_citadel`, `tinkers_workshop`, `dread_citadel` (+ `iceandfire/dread_citadel`), `ancient_mines`, `frozen_crypt`, `haunted_manor`, `nexus`, `necromancers_spire`, `enchantingtower`, `wizard_tower`, `desert_pyramid`, `ruins_of_the_deep`
    - *Bosses' Rise (`block_factorys_bosses`)*: `sandworm_nest`, `dragon_tower` (`CIRCLE`), `underworld_arena`, `yeti_hideout`, `kraken_ship` (all 5 default to `BOSS_ONLY`)
    - *Vanilla (`minecraft`)*: `monument`, `woodland_mansion`, `ancient_city`, `trial_chambers`, `fortress`, `bastion_remnant`, `stronghold`, `pillager_outpost`, `jungle_pyramid`, `igloo`, `desert_pyramid` (`R=3`)
  - **Alias lookup (`getProfile` / `getBuiltInProfile`, lines `220–275`)**: Resolves unprefixed names and aliases via `ArenaActivationMode.getModOrStructureAlias`.
  - **String parser (`parseProfile`, lines `510–625`)**: Parses `id;name;shape;...` or `id|name|shape|...` config strings.
  - **Zone construction (`createZoneForStructure`, lines `727–824`)**: Computes chunk-center-quantized `maxDistX/Z`, `enterX/Z`, `exitX/Z`, `minBlockY/maxBlockY`, and `chunkRadiusX/Z` from a structure's `BoundingBox`.
- **`ArenaActivationMode.java`** — Global & per-target (`area:`, `mod:`, `entity:`) activation rules:
  - `Mode` enum: `BOSS_ONLY`, `ALWAYS_ON_ENTER`, `DISABLED`.
  - `DEFAULT_AREA_MODES` & `AREA_MODES` (lines `82–97`): Seeds default per-structure modes (`twilightforest:hollow_tree` -> `Mode.DISABLED`, all 5 `block_factorys_bosses` structures -> `Mode.BOSS_ONLY`).
  - `getModOrStructureAlias(String)` & `getDefaultAreaMode(String)` (lines `100–145`): Maps aliases for `desert_temple`, `hollow_tree`, `dragon_tower`, `sandworm_nest`, `underworld_arena`, `yeti_hideout`, `kraken_ship`.
  - `ensureRulesLoaded()`: Loads `ScmeConfig.PER_TARGET_MODE_RULES` on top of `DEFAULT_AREA_MODES`; supports `=follow_global` / `=default` to remove a default area override.
  - `isBossEntity(String, String)`: Strips class packages and entity namespaces; excludes non-boss summons, minions, parts, columns, projectiles (`SandwormEntityPart`, `SandColumnEntity`, `KrakenTentaclePart`, pirate summons); matches actual bosses (`Nerakyss/Kraken`, `Sandworm`, `Infernal Dragon`, `Helvar`, `Yeti`).
  - `isBossMatchingStructure(LivingEntity, String)`: Thematic & mod isolation filter that verifies whether a detected boss entity belongs to the target structure (e.g. only Sandworm for Sandworm Nest; prevents underground or neighboring mobs like Ferrous Wroughtnaut from locking unrelated structures).
  - `resolveEffectiveMode(areaId, structureId, modNamespace)`: Priority: `1. Area/Structure` → `2. Mod` → `3. Global`.
- **`ArenaDetector.java`** — Server-side detection, hysteresis, and live config refresh:
  - `onServerTick` / `updatePlayerArenaLock` (lines `110–340`): Evaluates manual locks, custom arenas, Main End Island, Draconic Chaos Islands, and Boss/Dungeon structures.
  - `refreshZoneIfConfigChanged(ArenaZone)` (lines `345–440`): Live-updates active `ArenaZone` when shape, chunk radius (including switching between fixed and `0` Auto-Fit), or exit buffer changes in GUI/config.
  - `hasActiveBossInStructureWithGrace` & `hasActiveBossInBoxWithGrace`: Strictly bounds search volume to structure/zone vertical bounds (preventing subterranean cave leaks) and filters via `isBossMatchingStructure`.
  - `isBossEntity(LivingEntity)`: Verifies `isAlive()`, `!isDeadOrDying()`, `getHealth() > 0`, and checks for `isDying()` phase.
  - `detectBossStructure` (lines `790–915`): Iterates `StructureManager` starts/pieces at player position, checks `ArenaActivationMode.resolveEffectiveMode`, checks `hasActiveBossInStructureWithGrace`, and constructs `ArenaZone`.
- **`ArenaLockManager.java`** — Tracks active per-player `ArenaZone` locks on the server, manages chunk tickets, and sends `S2CArenaLockSyncPayload` to clients.
- **`ArenaChunkTrackingView.java`** — Custom `ChunkTrackingView` implementation that pins chunk loading/sending to the active `ArenaZone` footprint (`SQUARE`, `CIRCLE`, `DIAMOND`, `RECTANGLE`).
- **`WaveLoadingController.java`** — Controls radially ordered chunk sending waves from the arena center.
- **`ArenaZone.java`** — Immutable 3D arena zone record (`id`, `displayName`, `dimensionId`, `centerChunkX`, `centerChunkZ`, `chunkRadius`, `chunkRadiusZ`, `shape`, `enterRadiusBlocks`, `enterRadiusBlocksZ`, `exitRadiusBlocks`, `exitRadiusBlocksZ`, `minBlockY`, `maxBlockY`, `verticalExitBufferBlocks`, `manual`). Contains `containsChunk`, `shouldActivate`, `shouldMaintainLock`, and `getEffectiveMaxRenderRadiusChunks`.
- **`ArenaShape.java`** — `SQUARE`, `CIRCLE`, `DIAMOND`, `RECTANGLE`.
- **`ArenaBorderStyle.java`** — `DEFAULT`, `WORLD_BORDER`, `BARRIER_ICONS`, `HEX_SHIELD`, `PLAIN_COLORED_BARRIER` (legacy alias: `ground_line`), `PILLARS`, `HYBRID` (`PLAIN_COLORED_BARRIER` + `WORLD_BORDER`), `OFF`. `concreteValues()` returns a defensive clone of the 7 concrete styles (excluding `DEFAULT`).

### Client Rendering, State & GUI (`src/main/java/com/eldodoron/scme/client/`)
- **`border/ArenaBorderRenderer.java`** — 3D in-world forcefield, ceiling/floor cap, pillar, and barrier icon renderer:
  - `onRenderLevelStage` (lines `105–230`): Resolves active style/color/alpha from `StructureArenaProfiles` or `ScmeConfig`, computes `hDist`, `vDist`, `distToEdge`, `warningDist`, and invokes `renderBorderGeometry`.
  - `renderBorderGeometry` (lines `380–495`): Renders walls (`minY` to `maxY`, including full-height `HYBRID`) and horizontal roof/floor caps (`emitHorizontalCaps`).
  - **Per-Surface Proximity Highlighting Invariant**:
    - Every individual surface (ceiling cap, floor cap, circular wall, each of the 4 diamond walls, each of the 4 rectangular walls, and their pillars) MUST compute its own 3D distance to the player (`<= warningDist`) and smoothstep alpha fade independently (`emitCircleSegmentQuads` lines `525–600`, `emitDiamondSegmentQuads` lines `602–646`, `renderRectWall` lines `648–715`, `emitHorizontalCaps`/`emitCircleCap`/`emitDiamondCap` lines `717–904`, `emitPillars` lines `906–1084`).
- **`border/ArenaBorderRenderTypes.java`** — Custom translucent `RenderType`s and texture locations (`textures/environment/hex_shield.png`, `plain_barrier.png`, `pillar.png`, vanilla `forcefield.png`).
- **`border/ArenaBorderColorHelper.java`** — Parses `#RRGGBB` / `0xRRGGBB` colors and provides structure-specific default colors.
- **`ArenaOutlineRenderer.java`** — Renders debug chunk grid / wireframe outlines (F7 toggle) and HUD status badge.
- **`ArenaDebugRecorder.java`** — Captures F8 debug JSON snapshots (`run/client/scme_debug/snapshots/`) and screenshots.
- **`ClientArenaState.java`** — Client-side holder for the synced `ArenaZone`, active chunk center/radius, and debug wireframe toggle.
- **`ClientEvents.java` / `ClientCommandHandler.java` / `ClientPacketHandlers.java`** — Keybind handlers (F7 outline, F8 snapshot, F9 quick lock), client commands, and S2C packet handling.
- **`gui/ClothConfigIntegration.java`** — Full Cloth Config screen builder:
  - `StructureModeChoice` & `MutableStructureTuning` (lines `77–235`): Per-structure GUI state, `defaultModeChoice` (reads `ArenaActivationMode.getDefaultAreaMode`), and save logic.
  - Mod structure subcategories (lines `690–885`): `L_Ender's Cataclysm`, `Draconic Evolution`, `Integrated Dungeons and Structures (IDAS)`, `The Twilight Forest`, `Mowzie's Mobs, Alex's Caves & Blue Skies`, `Bosses' Rise`.
  - `buildStructureSubCategory` (lines `1350–1550`): Builds the sliders/selectors for Activation Mode, Arena Shape, Size X/Z, Leave Distance, Ceiling / Sky Height, Vertical Leave Distance, Border Style, Border Color, and Border Opacity.
- **`gui/NativeFallbackConfigScreen.java` & `gui/ScmeConfigScreen.java`** — Fallback GUI screen when Cloth Config is absent and mod-list config screen registration.

### Config, Commands, Network & Mixins
- **`config/ScmeConfig.java`** — NeoForge `ModConfigSpec` (`scme-common.toml`):
  - `[general]`: `enabled`, `global_activation_mode`, `per_target_mode_rules` (default `["area:twilightforest:hollow_tree=disabled", ...bosses_rise=boss_only]`), `send_chat_notifications`, `show_hud_indicator`, `enable_commands`, `expand_entity_tracking_in_arena`, `expand_fog_and_depth_envelope`.
  - `[detectors]`: End Island, Chaos Island, and generic Boss Structure fallback settings (`consider_all_structures`, `boss_structure_fallback_shape`, `boss_structure_extra_chunk_margin`, `boss_structure_min_chunk_radius`, `boss_structure_enter_padding_chunks`, `boss_structure_hysteresis_buffer`, `boss_structure_extra_sky_headroom`, `boss_structure_vertical_exit_buffer`, `boss_structure_min_horizontal_span_sum`, `custom_arenas`, `custom_structures`).
  - `[borders]`: `global_border_style` (default `"off"`), `global_border_alpha`, `global_border_color`, `border_warning_distance_scale`, `border_min_warning_distance`.
- **`config/ConfigPersistenceManager.java`** — Atomic two-way sync between `scme-common.toml` and `config/scme/user_structures.json` & `user_arenas.json`:
  - `saveStructureProfile` / `removeStructureProfile` (lines `150–260`).
  - `saveTargetModeRule` (lines `355–430`): Persists `area:`, `mod:`, and `entity:` rules; writes `=follow_global` when clearing a structure that has a built-in default area mode in `ArenaActivationMode.DEFAULT_AREA_MODES`.
- **`command/ArenaLockCommand.java`** — `/scme` subcommands (`status`, `lock`, `unlock`, `mode`, `profile`, `debug`).
- **`network/ModNetwork.java`, `S2CArenaLockSyncPayload.java`, `C2SToggleQuickLockPayload.java`** — NeoForge 1.21.1 custom payload networking.
- **Mixins (`src/main/java/com/eldodoron/scme/mixin/` & `src/main/resources/scme.mixins.json`)**:
  - *Server*: `ChunkMapMixin`, `ChunkTrackingViewMixin`, `DistanceManagerAccessor`, `PlayerChunkSenderMixin` (throttles singleplayer memory connections to <= 24 ready chunks/tick to prevent packet flood while filtering ready chunks to prevent queue deadlocks), `TrackedEntityMixin` (pins server chunk map & entity tracking to arena center/radius).
  - *Client (Vanilla)*: `ClientChunkCacheMixin`, `FogRendererMixin`, `GameRendererMixin`, `LevelRendererMixin`, `SectionOcclusionGraphMixin`, `ViewAreaAccessor`, `ViewAreaMixin` (anchors client chunk cache, frustum/occlusion graph, and fog/depth far plane to the arena).
  - *Client (Sodium)*: `SodiumOcclusionCullerMixin`, `SodiumRenderSectionManagerMixin` (anchors Sodium's render section manager & occlusion culler to the arena center so chunks behind the player or across large arenas are never culled).

---

## 3. Fast Recipes for Common Tasks
1. **Add or Update a Built-In Structure Profile**:
   - Edit `StructureArenaProfiles.java` (`static {}` block, lines `85–207`).
   - If it needs a custom alias, add it in `ArenaActivationMode.getModOrStructureAlias` (line `93`).
   - If it should be `DISABLED` (or `BOSS_ONLY`) by default, add it to `DEFAULT_AREA_MODES` in `ArenaActivationMode.java` (line `82`) and default `PER_TARGET_MODE_RULES` in `ScmeConfig.java` (line `78`).
   - Add `addStructureToGroup(...)` in `ClothConfigIntegration.java` (lines `690–885`).
2. **Debug In-Game Issues Quickly**:
   - Check the latest F8 snapshot in `run/client/scme_debug/snapshots/` and active config in `run/client/config/scme-common.toml` + `run/client/config/scme/user_structures.json`.
3. **Run & Update Unit Tests**:
   - Test files:
     - `src/test/java/com/eldodoron/scme/core/ConsolidatedFeaturesVerificationTest.java`
     - `src/test/java/com/eldodoron/scme/core/ArenaZoneTest.java` (profile & enum checks around line `1815`)
     - `src/test/java/com/eldodoron/scme/core/Milestone1AdversarialChallengeTest.java`
     - `src/test/java/com/eldodoron/scme/client/border/HexTextureGeneratorTest.java`
   - Run command: `.\gradlew.bat test --console=plain`

---

## 4. API, Datapack, KubeJS 7.2 & Release Invariants
- **Color & Alpha Sentinels (`StructureArenaProfiles`):** `UNSET_COLOR = -1` and `UNSET_ALPHA = -1.0f` mark unset visual fields (`>= 0` / `>= 0.0f` mean explicitly set) so pure black `#000000` (`0`) and low alphas (`<= 0.05f`) are preserved.
- **Live `/reload` Datapacks (1.21.1):** Use `AddReloadListenerEvent` (`SimpleJsonResourceReloadListener` + `Codec`) with `OnDatapackSyncEvent` (`S2CSyncDatapackArenasPayload`). Do not use `DataPackRegistryEvent.NewRegistry` for reloadable SCME data (it loads only at world startup).
- **KubeJS 7.2 (`2101.7.2`):**
  - Plugin discovery uses `src/main/resources/kubejs.plugins.txt` (with `client` side gating), not `META-INF/services`. Keep KubeJS `compileOnly` and referenced only from `compat/kubejs/`.
  - Rhino hides bean properties when a record accessor of the same name exists. Return non-record `getX()`/`isX()` views (`KubeArenaView`, `KubeStructureProfileView`) to JS and avoid same-arity overloads.
  - Custom `KubeEvent` cancel helpers (`cancelUntilExit(Context)`, `cancelWithCooldown(Context, int)`) take a leading Rhino `Context` and return `cancel(cx)` so `EventExit` short-circuits later JS code.
  - Static `Text.red(...)` / `Text.gold(...)` throw `NoSuchMethodError` on NeoForge 1.21.1 Mojmap; use `Component.literal('§c...§r')` in docs and scripts.
- **Release Metadata (`neoforge.mods.toml`):** Keep the NeoForge dependency `versionRange="[21.1.0,)"` (not `${neo_version}`), and use the existing pixel-art icon from `Desktop/SCME_Logo/` as `src/main/resources/icon.png`.
- **Versioning & Release Titles:** Keep the mod version (`gradle.properties` `mod_version`) separate from the public API version (`ScmeApi.API_VERSION`). Do not include `API v#` in CurseForge/Modrinth release titles (use `SCME <mod_version> (NeoForge 1.21.1)`). Report API version changes in `CHANGELOG.md`, code constants, and the wiki header/footer.
- **Wiki Last-Updated Dates:** Keep `lastUpdated: true` in `docs/.vitepress/config.mts` with `fetch-depth: 0` in `.github/workflows/deploy-docs.yml` so GitHub Pages renders each page's git commit date automatically.
