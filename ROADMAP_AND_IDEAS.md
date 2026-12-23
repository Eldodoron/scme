# Spatial Chunk Management Engine (SCME) - Roadmap, Ideas & Future Tasks

This document serves as the master planning board for upcoming features, user experience improvements, architectural refinements, and mod compatibility targets for **Spatial Chunk Management Engine (SCME)**.

---

## Priority 1: In-Game GUI Configuration Menu (Cloth Config & Native)

### Philosophy & Usability
- **Direct Manual Tuning (Zero Presets):** Presets are explicitly omitted to preserve total user autonomy. Every player configures the engine according to their specific hardware, render distance, and modpack needs.
- **Dedicated General Page:** Primary settings screen with plain-language descriptions, sliders, and toggles without presets.

### 5 Functional Category Tabs
1. **General:**
   - Master Engine Toggle.
   - Render Distance Override slider (2 to 32 chunks).
   - Chunk Wave-Loading Step Speed (+1 to +6 chunks/tick).
   - 3D Boundary Visibility toggle and outline color picker.
   - Generic Structure Threshold slider (0 to 200 blocks horizontal footprint; 0 = consider all structures).
   - Clear Interior Fog toggle.
2. **Visuals & Outlines:**
   - 3D Arena Boundary mode (Wireframe vs. In-World Proximity Border).
   - Proximity warning distance (default 14 blocks).
   - Outer rim fog horizon expansion toggle.
   - Thematic skybox & fog color tinting per boss structure.
3. **Vanilla & Modded Dimensions:**
   - Main End Island (Ender Dragon & Chaos Islands).
   - Ocean Monument, Ancient City, Nether Bastion Remnant, Nether Fortress, Trial Chambers.
4. **Custom Structures & Bosses:**
   - Quick-Add Structure Profile with registry autocomplete suggestion dropdown.
   - Per-structure activation mode selector (*Follow Global*, *Always On Enter*, *Boss Only*, *Disabled*).
   - Shape picker (`CIRCLE`, `SQUARE`, `DIAMOND`, `RECTANGLE`) and custom chunk radii.
   - Interactive custom profiles list with per-entry delete and override buttons.
5. **Advanced Engine Internals:**
   - Singleplayer memory connection chunk packet throttle cap (default 24 chunks/tick).
   - Wave-loading expansion step rate.
   - Live telemetry overlay (`/scme telemetry` / F3 debug screen).

### Persistence & Robustness Hardening
- **Preserve Built-in Overrides on Custom Save:** Fix `saveCustomStructureStrings()` in `ConfigPersistenceManager` to merge with existing entries in `user_structures.json` rather than instantiating an empty map and wiping defaults.
- **Crash-Proof Dimension Parsing:** Guard `ResourceLocation.tryParse` in `reconcileAllOnLoad()` to safely log warnings on invalid dimension syntax in `user_arenas.json` instead of throwing `ResourceLocationException` during world load.
- **Buffer Rounding Cleanliness:** Prevent false-positive dirty checks in `ClothConfigIntegration` caused by block-to-chunk integer rounding.

---

## Priority 2: Multi-Shape Chunk Localization & 3D Bounds

### 1. Adaptive Chunking Shapes (`CIRCLE`, `SQUARE`, `DIAMOND`, `RECTANGLE`)
- **Circle (`CIRCLE`):** Default radial footprint for round islands and colosseums (*Main End Island*, *Chaos Islands*, *Burning Arena*).
- **Square (`SQUARE`):** `(2R+1) x (2R+1)` square footprint for square structures (*Cursed Pyramid*, *Soul Black Smith*, *Frosted Prison*, *Ruined Citadel*).
- **Diamond (`DIAMOND`):** 45-degree Manhattan-distance footprint (`|dx| + |dz| <= R`), reducing loaded chunks while maintaining cardinal reach (*Amethyst Nest*).
- **Rectangle (`RECTANGLE`):** Independent `Radius X` and `Radius Z` (`(2Rx+1) x (2Rz+1)`) fitting elongated structures (*Acropolis*, *Sunken City*, *Ancient Factory*).

### 2. 3D (`X`, `Y`, `Z`) Detection & Vertical Exit
- **Vertical Filtering:** Avoid premature activation when players are well above or below underground or elevated structures.
- **Strict 3D Entry:** Activation requires player coordinates to enter the structure's 3D bounding box.
- **Vertical Exit Buffer:** Exiting past the vertical buffer above or below releases the lock cleanly.

### 3. Auto-Merge Overlapping Structures
- **Scenario:** In dense modpacks, two structures may physically intersect or share borders.
- **Proposed Solution:** Provide an option to dynamically merge overlapping bounding boxes into a unified rectangle.

### 4. Shape Command Ergonomics & Persistence (`/scme shape`)
- **Symmetric Radii Enforcement:** Shapes like `CIRCLE`, `SQUARE`, and `DIAMOND` enforce equal radii, while `RECTANGLE` supports distinct X/Z dimensions.
- **Minimum Radius Clamping:** Ensure minimum radius clamping (>= 2 chunks) to prevent invalid configurations.
- **Persistent Storage:** Ensure `/scme shape` overrides persist across server restarts.

---

## Priority 3: Visual & Boundary FX (Proximity Forcefield & Shaders)

### 1. Proximity-Based Translucent Energy Barrier
- **In-World Border:** Instead of debug wireframes, render a translucent perimeter border that fades in near the edge.
- **Proximity Alpha Ramping:** Invisible deep inside the arena ($\alpha = 0$), smoothly fading in when within $D_{\text{warn}} = 14\text{m}$ of the edge:
  $$\alpha(d) = \text{clamp}\left(\frac{D_{\text{warn}} - d_{\text{edge}}}{D_{\text{warn}}}, 0.0, 1.0\right)^{1.8} \times (0.85 + 0.15 \sin(3.5 \cdot t + \phi))$$
- **Distance-to-Edge Formulas:**
  - `CIRCLE`: $d_{\text{edge}} = R_{\text{exit}} - \sqrt{\Delta x^2 + \Delta z^2}$
  - `SQUARE`: $d_{\text{edge}} = R_{\text{exit}} - \max(\Delta x, \Delta z)$
  - `DIAMOND`: $d_{\text{edge}} = \frac{R_{\text{exit}} - (\Delta x + \Delta z)}{\sqrt{2}}$
  - `RECTANGLE`: $d_{\text{edge}} = \min(R_{x,\text{exit}} - \Delta x, R_{z,\text{exit}} - \Delta z)$

### 2. Modern OpenGL & NeoForge 1.21.1 RenderType Pipeline
- **Render Stage:** Registered inside `RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS`.
- **RenderState:** `DefaultVertexFormat.POSITION_COLOR_TEX`, `TRANSLUCENT_TRANSPARENCY` (`GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA`), `LEQUAL_DEPTH_TEST` (depth tested behind terrain and pillars), `NO_CULL` (double-sided), `COLOR_WRITE` (depth write disabled to eliminate z-fighting).
- **Core Shaders (`energy_barrier.vsh` / `energy_barrier.fsh`):** Procedural GPU hexagonal grid lines, dual-layer animated UV distortion, Fresnel rim lighting, and soft-depth scene depth sampling.

### 3. Sodium 0.6+ & Iris / Oculus Compatibility
- **Shaderpack Coexistence:** Submitting through `MultiBufferSource.BufferSource` with depth write masked prevents shaderpack shadow buffer corruption and black stencil artifacts.
- **Shaderpack Uniform Exports:** Expose `scme_isInArena`, `scme_arenaCenter`, and `scme_arenaRadius` uniforms for volumetric godrays and perimeter horizon lighting in Complementary, BSL, and Kappa shaders.
- **Anti-Popping Chunk Dissolve:** Optional 4x4 Bayer matrix alpha dither stipple fading newly loaded chunk meshes over 10-15 ticks without costly alpha sorting.

---

## Priority 4: Gameplay Containment & Anti-Cheese Mechanics

### 1. Kinetic Forcefield Repulsion Engine
- **Boss Containment:** Prevents bosses (Ignis, Netherite Monstrosity, Harbinger, etc.) from being blasted into the void or outside the active arena perimeter by wind charges or modded knockback weapons.
- **Elastic Momentum Reflection:**
  $$\vec{v}_{\text{new}} = (\vec{v} - 2(\vec{v} \cdot \vec{n})\vec{n}) \times e_{\text{bounce}} + \vec{n} \times v_{\text{repel}}$$
  where restitution $e_{\text{bounce}} = 0.60$ and inward bias $v_{\text{repel}} = 0.35\text{ m/s}$.
- **Sniping Protection:** Optional vaporization or deflection of external arrows, fireballs, and magic projectiles crossing into the arena from unloaded chunks.

### 2. Dynamic Arena Scaling (Multi-Phase Boss Fights)
- **Boss Health Monitoring:** Tracks boss HP fraction ($hpRatio$):
  - Phase 1 (100% - 50% HP): Normal radius $R_0$ (Golden barrier).
  - Phase 2 (50% - 25% HP): $0.80 \times R_0$ (Amber barrier).
  - Enraged (< 25% HP): $0.60 \times R_0$ (Crimson barrier).
- **Smooth Radius Interpolation:** Contracted over 40-60 server ticks to prevent physics snapping.
- **Network Sync:** `S2CArenaPhaseUpdatePayload` synchronizes client forcefield and fog in tandem.

---

## Priority 5: Memory Lifecycle & Concurrency Hardening

### 1. Static Map Eviction
- **Player State Cleanup:** Ensure `ArenaLockManager.clearPlayerState(UUID)` removes from `ACTIVE_LOCKS`, `MANUAL_OVERRIDES`, and `PENDING_MANUAL_RELEASES`.
- **Disconnect & Death Hooks:** Call `clearPlayerState` in `ChunkMapMixin#onUpdatePlayerStatus` when `track = false`.
- **Server Shutdown Lifecycle:** In `Scme.CommonEvents.onServerStopped`, clean all static maps:
  - `ArenaLockManager.clearAll()`
  - `WaveLoadingController.clear()`
  - `ArenaDetector.clearRecentBossPresence()`
  - `ArenaActivationMode.resetRuntimeOverrides()`

### 2. Multiplayer Concurrency
- **Per-Player Boss Tracking:** Replace static `lastBossMatchedEntity` with `ConcurrentHashMap<UUID, String> playerBossMatches` to prevent player combat status overwrites on dedicated servers.
- **Boss Defeat Auto-Unlock:** In `BOSS_ONLY` mode, trigger an immediate unlock with release reason `"BOSS_DEFEATED"` when the boss dies inside the arena, rather than forcing the player to physically walk outside the boundary.

---

## Priority 6: Public Java API, KubeJS 7.2 & Datapack Integration

Java API, reloadable datapack formats, and an optional KubeJS 7.2 plugin so boss mods, minimaps, HUD/music mods, and modpacks can register and query SCME arenas without hardcoded mod support inside SCME.

### Prep Step: Package ABI Normalization
- **Lowercase Package Alignment:** Normalize `com.eldodoron.Scme.*` -> `com.eldodoron.scme.*` across the repository (`scme.mixins.json`, `neoforge.mods.toml`, tests, and plugin files) before locking the public API v1 ABI so directories match Java packages on case-sensitive filesystems.

### Phase 1: Core Java & NeoForge 1.21.1 API (`com.eldodoron.scme.api.*`)
- **Public Contracts (`api/` & `api/client/`):**
  - `ArenaView`: Read-only interface exposing JavaBean getters (`getId()`, `getProfileId()`, `getDisplayName()`, shape, chunk/block bounds, visuals, metadata) implemented by `ArenaZone`. Separates **profile/template ID** (`ResourceLocation`) from **live instance ID** (dimension + origin or entity UUID) and preserves binary compatibility as internal fields change.
  - `ArenaZoneBuilder`: Builder with distinct method names per parameter count (avoiding same-arity `String` / `ResourceLocation` / enum overloads that trigger Rhino ambiguity errors).
  - `ArenaVisuals` & Synced Metadata: Carry `Optional<ArenaVisuals>` (per-field overrides for border style, color, alpha) and a size-capped `Map<String, String>` metadata map (`<= 32` entries, `<= 64/128` chars in `StreamCodec`) inside `S2CArenaLockSyncPayload` alongside `profileId` for sharing state across mods (e.g., `"phase": "2"`, `"music": "mymod:crimson_theme"`). Local client `global_border_style = OFF` overrides take priority.
- **3 Registration Lifecycles:**
  1. **JVM / Mod-Lifetime** (thread-safe `ConcurrentHashMap` / `CopyOnWriteArrayList` for parallel `FMLCommonSetupEvent`): structure profiles, `BossStateProvider`, `DynamicArenaProvider` (integer `priority` with `ResourceLocation` tie-breaking).
  2. **Reload-Scoped:** Datapack JSON and `ScmeReloadEvent` / KubeJS `server_scripts` registrations, cleared and rebuilt on `/reload`.
  3. **World / Runtime-Scoped & Entity-Bound:** Cleared on `ServerStoppedEvent`.
- **Entity-Bound Arenas:**
  - `bindArenaToEntity(LivingEntity, BoundArenaSpec)` deduplicated by `entity.getUUID()`.
  - `AnchorMode`: `FIXED_AT_BIND` (default, avoids chunk shifts as bosses walk) and `RECENTER_ON_THRESHOLD` (re-anchors with cooldown and shrink/grace handling if a boss teleports far away).
  - **Chunk Unload vs. Defeat:** Drops in-memory `LivingEntity` references on `RemovalReason.UNLOADED_TO_CHUNK`, supports `.persistent(true)` via NeoForge `AttachmentType<BoundArenaSpec>` (`Codec`) to rebind when the entity reloads from disk, and unlocks players on `BossState.DEFEATED` / `!isAlive()` / `isDying()` without waiting for corpse despawn.
- **Quad-State Boss Provider:**
  - `BossStateProvider` evaluating `(LivingEntity, ArenaContext)` -> `NOT_MATCHED | DORMANT | ACTIVE | DEFEATED` to distinguish inactive bosses, active combat, and death animations.
- **NeoForge Lifecycle Events (`NeoForge.EVENT_BUS`):**
  - `ScmeArenaEvent.PreEnter` (`ICancellableEvent`): Mutable `setZone(ArenaZone)` setter to adjust bounds, shape, visuals, or metadata before locking. Default `cancel()` applies a 50-tick per-`(player, instance)` cooldown to prevent per-tick spam while allowing in-bounds unlocks; `cancelUntilExit()` suppresses re-checks until the player exits bounds.
  - `ScmeArenaEvent.Enter`, `ScmeArenaEvent.Exit` (typed `ReleaseReason`: `EXITED_BOUNDS`, `BOSS_DEFEATED`, `MANUAL_RELEASE`, `DIMENSION_CHANGE`, `ARENA_REMOVED`, `DISABLED`, `DISCONNECTED`, `UNKNOWN`), and `ScmeArenaEvent.Update` (bounds/visuals/metadata changes).
  - `ScmeReloadEvent`: Fired on the main server thread after datapack JSON reload completes.
- **Spatial Queries & Live Mutations:**
  - Queries: `isChunkInActiveArena(level, chunkPos)`, `getActiveArenasContaining(level, blockPos)`, `getPlayersInArena(instanceId)`, `getPlayersInProfile(profileId)`.
  - Mutations: `updateArenaBounds(instanceId, ..., ShrinkPolicy)`, `updateArenaVisuals(instanceId, ...)`, `updateArenaMetadata(instanceId, ...)` — applied to all players currently locked to that `instanceId`.
  - `ShrinkPolicy`: `PULL_INWARD`, `GRACE_BOUNDARY`, `RELEASE_OUTSIDE`.
- **Priority & Precedence Rules:**
  - *Spatial Overlap Priority:* Manual Locks -> Entity-Bound Active Arenas -> Dynamic Providers (by `priority`, then `ResourceLocation`) -> Static Arenas (runtime -> KubeJS/datapack -> user config -> mod API) -> Built-in Structure & Dimension Detectors.
  - *Data / Profile Precedence:* Built-in Defaults -> Mod API Registrations -> Datapack JSON / KubeJS `server_scripts` -> Sparse User Overrides (TOML / `user_structures.json`).
- **Client API (`com.eldodoron.scme.api.client.*`):**
  - `ScmeClientApi`: Exposes `ArenaView` geometry, `isLocked()`, `getDistanceToEdge(Vec3)`, resolved visuals, and synced metadata without importing client-only classes.
  - `ScmeClientArenaEvent.LockChanged` & `ScmeClientArenaEvent.Updated` client events.

### Phase 2: Datapack JSON, Tags & Optional KubeJS 7.2 Plugin
- **Reloadable Datapack JSON & Tags:**
  - **Codec-Backed `SimpleJsonResourceReloadListener`** (registered via `AddReloadListenerEvent`, not startup-only `DataPackRegistryEvent.NewRegistry`):
    - `data/<namespace>/scme_structure_profiles/<id>.json` (structure profiles, shapes, padding, activation mode, visuals)
    - `data/<namespace>/scme_arenas/<id>.json` (static coordinate arenas)
  - **Client Sync:** Syncs merged reload-scoped profiles and modes to clients via `OnDatapackSyncEvent` (`S2CSyncDatapackArenasPayload`), covering player login and `/reload`, and calls `ArenaDetector.bumpConfigVersion()`.
  - **Dynamic Tag Discovery:** Parses `#minecraft:boss_structures`, `#c:boss_structures`, `#scme:boss_structures` (`Registries.STRUCTURE`) and `#scme:boss_entities` (`Registries.ENTITY_TYPE`).
- **Optional KubeJS 7.2 Plugin (`compileOnly`):**
  - Loaded via `src/main/resources/kubejs.plugins.txt` (`ScmeKubeJSPlugin` and `ScmeKubeJSClientPlugin client`) with no references from core mod classes.
  - **KubeJS 7.2 Reload Order:** `ServerScriptManager.createPackResources` runs `server_scripts` -> `SimpleJsonResourceReloadListener.apply(...)` loads datapack JSONs -> SCME fires `ScmeReloadEvent` bridged to `ScmeEvents.registerProfiles` / `ScmeEvents.registerArenas` -> `OnDatapackSyncEvent` syncs the merged state to clients.
  - **Server Bindings & Events:** `SCME` binding (wrapped in non-record `KubeArenaView` and `KubeStructureProfileView` for Rhino bean properties), enum `TypeWrapper`s, and `ScmeEvents` (`registerProfiles`, `registerArenas`, `preEnter`, `enter`, `exit`, `update`).
  - **Client Bindings & Events:** `SCMEClient` binding (`bindings.type().isClient()`) and `ScmeClientEvents` (`ScriptType.CLIENT`: `lockChanged`, `updated`).

### In-Game Combat HUD & Minimap Integration
- **Perimeter Proximity Radar:** Minimalist HUD blip indicating distance $d_{\text{edge}}$ in meters to the nearest barrier wall.
- **Boss Azimuth Blip:** Tracks relative angle $\theta = \text{atan2}(\Delta z, \Delta x) - \text{yaw}_{\text{player}}$ to show the boss position on the radar ring.
- **Minimap Integration:** Powered by `ScmeClientApi` geometry snapshots and `ScmeClientArenaEvent` (plus optional `SCMERenderMinimapRingEvent`), enabling **Xaero's Minimap**, **JourneyMap**, and **FTB Chunks** to draw high-contrast boundary rings.

---

## Priority 7: Pre-Configured Modded Structure Profiles

Pre-configured profiles with shapes and 3D bounds:
- **L_Ender's Cataclysm:**
  - `cataclysm:cursed_pyramid` -> Square
  - `cataclysm:ancient_factory` -> Rectangle
  - `cataclysm:acropolis` -> Rectangle
  - `cataclysm:sunken_city` -> Rectangle
  - `cataclysm:burning_arena` -> Circle
  - `cataclysm:soul_black_smith` -> Square
  - `cataclysm:frosted_prison` -> Square
  - `cataclysm:ruined_citadel` -> Square
  - `cataclysm:amethyst_nest` -> Diamond
  - `cataclysm:kobolediator_shrine` -> Square
- **Bosses' Rise (`block_factorys_bosses`):**
  - `block_factorys_bosses:sandworm_nest` -> Square
  - `block_factorys_bosses:dragon_tower` -> Square
  - `block_factorys_bosses:underworld_arena` -> Rectangle
  - `block_factorys_bosses:yeti_hideout` -> Square
  - `block_factorys_bosses:kraken_ship` -> Rectangle
  - Strict native binding directly to the real `block_factorys_bosses` namespace (zero artificial aliases).
- **Draconic Evolution:** Chaos Islands -> Circle
- **Vanilla Minecraft:** Main End Island -> Circle, Monument -> Square, Ancient City -> Rectangle, Bastion -> Square, Fortress -> Rectangle, Trial Chambers -> Rectangle
- **Bosses of Mass Destruction (BOMD):** Lich Tower -> Square, Obsidilith -> Circle, Gauntlet -> Square, Void Blossom -> Circle
- **Integrated Dungeons and Structures (IDAS):** Labyrinth, Castle, Pillager Fortress, Tinker's Citadel, Dread Citadel, etc.
- **The Twilight Forest:** Naga Courtyard, Lich Tower, Hydra Lair, Dark Tower, etc.
- **Mowzie's Mobs, Alex's Caves & Blue Skies:** Wroughtnaut Chamber, Frostmaw Lair, Luxtructosaurus Volcano, Summoner Tower, etc.
