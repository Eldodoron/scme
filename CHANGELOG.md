# Changelog for SCME Mod (Multiplayer Performance Enhancements)

## 2026-12-07 – Boss-Only Default, Per-World Arena Dismissal, Iris/DH Shader Fixes & Clean Modpack Defaults

- **Boss-Only Default Activation Mode**
  - Changed the default `global_activation_mode` from `always_on_enter` to `boss_only` (`Mode.BOSS_ONLY`) across `ScmeConfig`, `ArenaActivationMode`, `ClothConfigIntegration`, `NativeFallbackConfigScreen`, `assets/scme/lang/en_us.json`, and `ArenaZoneTest` so SCME stays unobtrusive during regular exploration and cleared structures, activating only during live boss fights by default.
- **Per-Player, Per-World Specific Arena Dismissal & Restoration**
  - Added `DismissedArenaEntry`, `DismissedArenasSavedData` (`saves/<world>/data/scme_dismissed_arenas.dat`, capped at 256 entries per player), and `PlayerDismissedArenas` to allow dismissing a single specific structure instance at its exact `(dimension, zoneId)` location for one player in one world save without affecting other players, other structures of the same type, or other worlds.
  - Integrated dismissal filtering across `ArenaDetector` (retention, custom arenas, Main End Island, Chaos Islands, boss structure scanning, and dynamic providers) and `determineReleaseReason(...)` (`"DISMISSED"`, bypassing boss entity scans), plus `PlayerLoggedInEvent` sync and `ServerStoppedEvent` cleanup in `Scme`.
  - Added `S2CDismissedArenasSyncPayload` and `C2SDismissedArenaActionPayload` (`ModNetwork`, `ClientPacketHandlers`, `ClientArenaState`, `ClientEvents`) so non-OP Survival players can dismiss/restore their own per-world instances with immediate unlock/re-evaluation and dimension-change persistence.
  - Added in-world **"This World — Specific Arena Instances"** dismiss/restore controls to `ClothConfigIntegration` (General tab, keeping per-world actions separate from TOML writes) and compact dismiss/restore controls to `NativeFallbackConfigScreen` with localization keys in `en_us.json`.
- **Iris / Distant Horizons Shader & Arena Border Rendering Fixes**
  - Added `@Pseudo` mixin `IrisLodRenderProgramMixin` (`net.irisshaders.iris.compat.dh.IrisLodRenderProgram`, registered in `scme.mixins.json`) and `DistantHorizonsCompat.computeShaderDhFarOverride(...)` to override the `far` uniform strictly on DH's `dh_terrain`/`dh_water` shader programs when LODs remain visible inside an arena or during exit pushback, preventing shaderpacks from dithering near LODs while smoothly scaling back and restoring `vanillaFarBlocks` on exit.
  - Updated `ArenaBorderRenderer` (`resolveTargetStage` / `shouldUsePostShaderStage`) to render in `AFTER_LEVEL` (with restored projection and model-view matrices) when an Iris/Oculus shaderpack is active and `AFTER_WEATHER` in vanilla, preventing shaderpack clouds and post-processing from drawing over arena borders.
  - Added `LEQUAL_DEPTH_TEST` to `ArenaBorderRenderTypes` for proper terrain depth occlusion of translucent barriers.
- **Clean Modpack Defaults & Developer Tools Gate**
  - Added `enable_developer_tools` config option (default `false`) in `ScmeConfig` and `ClientArenaState.isDeveloperToolsEnabled()`, gating F3 debug telemetry lines, F8 snapshot keybind, live telemetry overlay, `ArenaDebugRecorder` hooks, and 3D arena outlines (`ArenaOutlineRenderer`).
  - Changed `show_hud_indicator` and `send_chat_notifications` defaults to `false` (`ScmeConfig`, `ClientEvents`, `ArenaLockManager`, `ClothConfigIntegration`, `NativeFallbackConfigScreen`) and moved gameplay `expand_entity_tracking_in_arena` (still `true` by default) from the Debug tab to the General tab in `ClothConfigIntegration`.
- **Unit Tests**
  - Added `PlayerDismissedArenasTest` (`7` tests) and expanded `DistantHorizonsCompatTest` and `ArenaZoneTest` (`139` tests across `10` suites passing via `.\gradlew.bat test --console=plain`).

## 2026-12-07 – Smooth Chunk Transitions, Arena-Shaped Fog, Distant Horizons & Atmospherics Compatibility

- **Smooth Chunk Entry & Exit Transitions**
  - Added reverse entry wave unloading (`EntryWaveChunkTrackingView`, `WaveLoadingController`, `WaveChunkTrackingView`, `ChunkMapMixin`) that shrinks pre-entry outside chunks ring-by-ring (`ENTRY_SHRINK_STEP_PER_TICK = 1`) instead of popping them away all at once.
  - Coordinated client-side lock/unlock interpolation (`ClientArenaState`, `ClientChunkCacheMixin`, `GameRendererMixin`, `SectionOcclusionGraphMixin`, `SodiumOcclusionCullerMixin`) and singleplayer chunk throttling (`PlayerChunkSenderMixin`).
  - Added `smooth_chunk_transitions` config option (`ScmeConfig`) so instant snapping can be toggled if preferred.
- **World-Space Arena-Shaped Border Fog (`scme:arena_fog`)**
  - Added depth-buffer post-process arena-anchored fog (`ArenaFogRenderer`, `assets/scme/shaders/core/arena_fog.{vsh,fsh,json}`) matching exact arena shapes (Square, Rectangle, Circle, Diamond) in the active biome/Atmospherics fog color.
  - Updated `FogRendererMixin` to coordinate rim fog and arena-shaped fog; automatically falls back to standard rim fog when an Iris/Oculus shaderpack is active or Distant Horizons LODs are visible.
  - Cached Iris shaderpack detection on a 10-tick client poll in `ScmeShaderIntegration` to eliminate per-frame reflection overhead.
  - Added `arena_shaped_border_fog` config option (`[fog]` section in `ScmeConfig`).
- **Distant Horizons Compatibility & Progressive Exit Pushback**
  - Added classloading-safe `DistantHorizonsCompat`, `DistantHorizonsBridge`, and isolated API 7.0+ `DistantHorizonsApi7Hooks` (zero direct DH imports in `DistantHorizonsCompat`; optional `CLIENT` dependency in `neoforge.mods.toml` and `compileOnly`/`testImplementation` DH API dependency in `build.gradle`).
  - Added `hide_distant_horizons_lods_in_arena` config option (`[fog]`):
    - **Arena-Only mode (ON):** Suppresses DH LOD rendering cleanly via `DhApiRenderProxy.setRenderingEnabled` without ghost-frame artifacts and restores vanilla fog cleanly.
    - **Visible LODs mode (OFF, default):** Applies overdraw, vanilla-fade (`NONE`), and dither-fade overrides with `DhApiAfterRenderEvent` re-assertion so nearby LODs render solidly up to the arena edge without transparency gaps.
  - Added zero-allocation `ExitPushbackController` on arena exit: probes RAM chunks in all 8 directions plus `LevelRenderer.isSectionCompiled` at `WORLD_SURFACE` across the camera's forward ~210° arc, delays retraction through an 8-tick Sodium settle buffer (`SODIUM_SETTLE_BUFFER_TICKS`), pulls overdraw back immediately on camera turns toward uncompiled terrain, and finishes cleanly via a 3-second (`60`-tick) stall detector (tracking both radius and `countRenderedSections()`) or a 15-second (`300`-tick) hard ceiling.
- **Atmospherics Mod Compatibility**
  - Added classloading-safe `AtmosphericsCompat` and optional `CLIENT` dependency in `neoforge.mods.toml`.
  - Added `atmospherics_fog_mode` config option (`adapt_to_arena` / `preserve_atmospherics`) to resolve the `FogRenderer#setupFog` mixin priority race while preserving Atmospherics' biome, sunset, and night fog colors.
- **Config GUI, Localization & Debug Telemetry**
  - Exposed all new `[general]` and `[fog]` options in `ClothConfigIntegration`, `NativeFallbackConfigScreen`, and `assets/scme/lang/en_us.json`.
  - Extended `ArenaDebugRecorder` (F8 snapshots & F3 debug line) and `ClientEvents` lifecycle hooks with arena fog, Distant Horizons (including `exitPushbackActive`, `exitPushbackRawCompiledChunks`, `exitPushbackSettledChunks`, `exitPushbackTargetOverdraw`), and Atmospherics telemetry.
- **Unit Tests**
  - Added `SmoothChunkTransitionsTest`, `ArenaFogRendererTest`, `DistantHorizonsCompatTest`, and `AtmosphericsCompatTest` (`130` tests across `9` suites passing via `.\gradlew.bat test --console=plain`).

## 2.1.0-beta.2 (2026-11-16) – ChunkMap / DistanceManager Desync Hardening

- **Unknown-player tracking guard (`ChunkMapMixin`)**
  - Switched `Scme$onMovePlayerAfterEntityLoop` (`ChunkMap#move`) from `this.playerMap.ignored(player)` to `this.playerMap.ignoredOrUnknown(player)` and gated `DistanceManager` / `PlayerMap` updates on `playerMap.getAllPlayers().contains(player)` so untracked or already-removed players are not added to or removed from `DistanceManager.playersPerChunk`.
- **`DistanceManager.removePlayer` NPE guard (`DistanceManagerMixin`)**
  - Added a `@Inject(method = "removePlayer", at = @At("HEAD"), cancellable = true)` guard in `DistanceManagerMixin` that checks `playersPerChunk.get(chunkKey) == null` and logs a warning instead of dereferencing `null`, preventing `NullPointerException` movement locks in `ChunkMap#move` and server crashes in `ChunkMap#updatePlayerStatus` on `/kill`, dimension change, or disconnect even when external mods (e.g. C2ME) desynchronize `playersPerChunk`.

## 2026-11-14 – Multiplayer / Server‑Friendly Fixes

- **Per‑player arena tickets**
  - Replaced the global ticket radius inflation in `ChunkMapMixin` with a per‑player `SCME_ARENA_TICKET` region ticket.
  - Only players with an active arena lock now receive the expanded view distance, preventing other players from loading huge areas.
- **Structure scan throttling**
  - Added a per‑player cache `LAST_STRUCTURE_SCAN` with a 4‑tick cooldown in `ArenaDetector`.
  - Scans now run only when a player changes chunk or after the cooldown, dramatically reducing CPU load on busy servers.
- **NPE fix on arena exit**
  - Fixed the null‑pointer exception caused by ordering of `removePlayer`/`addPlayer` in `ChunkMapMixin`.
  - Added null‑guards and ensured removal only occurs when the 2‑D chunk changes.
- **Server shutdown / player logout cleanup**
  - Implemented `clearStructureBoxCache()` and invoked it from common server shutdown events.
  - Added `BayerChunkDissolveController.clear()` on client logout to avoid visual artifacts.
- **Shader uniform warning silencing**
  - Added a dummy reference to uniforms in `energy_barrier.fsh` to suppress startup warnings.
- **Tests**
  - All unit tests pass (`gradlew test`) after the changes.

These changes make SCME safe for multiplayer environments without sacrificing existing functionality such as quick‑lock, visual borders, or debug tools.

---

*Generated automatically by Antigravity on 2026‑11‑14.*