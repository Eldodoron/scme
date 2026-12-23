## [3.0.0]

__**Added**__
• __**Public Java API 1.0.0**__ (`com.eldodoron.scme.api.*`, `ScmeApi.API_VERSION`): Added `ArenaView` (JavaBean getters implemented by `ArenaZone`), `ArenaVisuals` (`Optional` per-field style, color, and alpha overrides with `Codec`), `ArenaZoneBuilder`, `StructureProfileSpec` (`Codec`), `BoundArenaSpec` (`Codec`), `ArenaContext`, `BossStateProvider` (`NOT_MATCHED`, `DORMANT`, `ACTIVE`, `DEFEATED`), `ShrinkPolicy` (`PULL_INWARD`, `GRACE_BOUNDARY`, `RELEASE_OUTSIDE`), `AnchorMode` (`FIXED_AT_BIND`, `RECENTER_ON_THRESHOLD`), and `ReleaseReason`.
• __**Registration Lifecycles**__: Separated `ScmeApi` registrations into JVM/mod-lifetime (`registerModStructureProfile`, `registerModDefaultMode`, `registerBossStateProvider`, `registerDynamicProvider` with priority ordering, `registerModArena`), reload-scoped (`applyReloadData`, `fireReloadEventAndApply`, `clearReloadData`), and world/runtime-scoped (`registerArena`, `unregisterArena`, cleared on `ServerStoppedEvent`).
• __**Entity-Bound Arenas**__: Added `EntityBoundArenaManager` and `ScmeAttachments` (`scme:bound_arena` `AttachmentType`) supporting UUID-deduplicated binding, `WeakReference` cleanup on `UNLOADED_TO_CHUNK`/`UNLOADED_WITH_PLAYER`, optional NBT persistence across chunk unloads, immediate `BOSS_DEFEATED` unlock on death/`isDying()`/`BossState.DEFEATED`, and `RECENTER_ON_THRESHOLD` with cooldown and `ShrinkPolicy` grace handling.
• __**NeoForge Lifecycle Events**__: Added `ScmeArenaEvent` (`PreEnter` implementing `ICancellableEvent` with `setZone`, 50-tick `cancel()` cooldown, and `cancelUntilExit()`, plus `Enter`, `Exit`, and `Update`) and `ScmeReloadEvent` on `NeoForge.EVENT_BUS`.
• __**Spatial Queries & Live Mutations**__: Added `isChunkInActiveArena`, `getActiveArenasContaining`, `getPlayersInArena`, `getPlayersInProfile`, `hasActiveArena`, `updateArenaBounds`, `updateArenaVisuals`, `updateArenaMetadata`, `putArenaMetadata`, and `removeArenaMetadata`, broadcasting updates to all players locked to the target `instanceId`.
• __**Client Read API**__: Added `ScmeClientApi` and `ScmeClientArenaEvent` (`LockChanged`, `Updated`) under `com.eldodoron.scme.api.client` backed by `ClientApiBridge` with no direct `net.minecraft.client.*` imports on dedicated servers.
• __**Reloadable Datapacks & Registry Tags**__: Added `ScmeDatapackReloadListener` (`AddReloadListenerEvent`) loading `data/<ns>/scme_structure_profiles/<id>.json` and `data/<ns>/scme_arenas/<id>.json`, `S2CSyncDatapackArenasPayload` synced via `OnDatapackSyncEvent`, and `ScmeTags` (`#scme:boss_structures`, `#c:boss_structures`, `#minecraft:boss_structures`, `#scme:boss_entities`) with default empty tag JSONs.
• __**Optional KubeJS 7.2 Plugin**__: Added `compileOnly` KubeJS `2101.7.2` integration discovered via `src/main/resources/kubejs.plugins.txt` (`ScmeKubeJSPlugin` and side-gated `ScmeKubeJSClientPlugin client`), exposing `SCME`, `SCMEClient`, `ScmeEvents`, `ScmeClientEvents`, enum `TypeWrapper`s, and non-record `KubeArenaView` / `KubeStructureProfileView` facades.
• __**Documentation & Mod Icon**__: Added `docs/wiki/` (Wiki home, Datapack guide, KubeJS 7.2 guide, Java API guide), VitePress configuration (`docs/.vitepress/config.mts`, `.github/workflows/deploy-docs.yml`), storefront descriptions (`docs/storefront/MODRINTH.md`, `docs/storefront/CURSEFORGE.md`), and the mod icon (`src/main/resources/icon.png`).
• __**Unit Tests**__: Added `ScmeApiV1Test`, `ScmeDatapackTest`, and `KubeArenaViewTest`.

__**Changed**__
• __**Package Normalization**__: Renamed Java packages across `src/main/java/`, `src/test/java/`, `src/main/resources/scme.mixins.json`, and `gradle.properties` from `com.eldodoron.Scme` to lowercase `com.eldodoron.scme`.
• __**Network Lock Payload**__: Extended `S2CArenaLockSyncPayload` with `profileId`, `Optional<ArenaVisuals>`, and capped metadata (`<= 32` entries, keys `<= 64` chars, values `<= 128` chars) enforced on both encode and decode.
• __**Mod Metadata & Compatibility**__: Lowered the `neoforge` dependency range in `neoforge.mods.toml` to `[21.1.0,)`, enabled `logoFile="icon.png"`, and added `displayURL` and `issueTrackerURL`.
• __**Cloth Config Sparse Overrides**__: Updated `ClothConfigIntegration.MutableStructureTuning` to baseline against `StructureArenaProfiles.getDefaultProfile(...)` and list synced Datapack, KubeJS, and Mod API profiles dynamically without writing untouched defaults into user config files.
• __**Documentation & String Cleanup**__: Removed emojis, marketing wording, and non-technical phrasing across `docs/`, `README.md`, `ROADMAP_AND_IDEAS.md`, `en_us.json`, `ScmeConfig`, `ClothConfigIntegration`, `ArenaBorderStyle`, and Javadoc comments.

__**Fixed**__
• __**`StructureProfileSpec.withStructureId`**__: Preserved explicit custom `display_name` values when `structure_id` is omitted in datapack JSON.
• __**Color & Alpha Sentinels**__: Added `UNSET_COLOR = -1` and `UNSET_ALPHA = -1.0f` in `StructureArenaProfiles` so pure black (`#000000`) and low alphas (`<= 0.05f`, e.g. `0.03f`) survive round-trips in `StructureProfileSpec`, `ArenaBorderRenderer`, and `ClothConfigIntegration`.
• __**Enum Normalization & Warnings**__: Normalized hyphens and spaces to underscores in `ArenaShape.fromString`, `ArenaBorderStyle.fromString`, and `ArenaActivationMode.Mode.fromString`; added warning logs in `ScmeKubeJSPlugin` for unrecognized non-blank enum strings.
• __**Radius Clamping**__: Clamped non-zero `customChunkRadiusX`/`Z` in `StructureProfileSpec` to `2..32` to match runtime `createZoneForStructure`.
• __**Reload Mode Clearing**__: Fixed `ScmeReloadEvent`, `ScmeApi.applyReloadData`, and `S2CSyncDatapackArenasPayload.applyToClient` so clearing a reload `defaultMode` with `null` is not overwritten by the profile spec.
• __**Live Config Refresh & Island Overrides**__: Updated `ArenaDetector.refreshZoneIfConfigChanged` to retain live `visuals` and `metadata`, and updated `end_main_island` and `chaos_island_*` builders to honor datapack `shape`, `customChunkRadiusX`/`Z`, and horizontal padding.
• __**Entity-Bound Mutation Persistence**__: Updated `EntityBoundArenaManager.updateZoneInPlace` to write mutated bounds, visuals, and metadata back to `ScmeAttachments.BOUND_ARENA`.
• __**Client Accessibility & `OFF` Defaults**__: Fixed `ArenaBorderRenderer.resolveBorderStyle` so local `global_border_style = OFF` overrides server-synced `ArenaVisuals` when a user profile override leaves `borderStyle == DEFAULT`, and updated `ClientApiBridge` to return `0` / `0.0f` when style is `OFF`.
• __**PreEnter Veto Retention & Enter Mutations**__: Updated `ChunkMapMixin` to retain `previousLock` when a new overlapping candidate is vetoed by `PreEnter`, and to re-read `ArenaLockManager.getActiveLock` after `fireEnterEvent`/`fireUpdateEvent`.
• __**KubeJS 7.2 Interop**__: Wrapped returned `ArenaView` and `StructureProfileSpec` objects in non-record `KubeArenaView` and `KubeStructureProfileView` so Rhino exposes JavaBean properties; updated `PreEnterArenaKubeEvent.cancelUntilExit` and `cancelWithCooldown` to short-circuit listeners via `EventExit`; guarded the `SCME` binding to `bindings.type().isServer()`.
• __**KubeJS Documentation**__: Replaced static `Text.<color>(...)` calls in `docs/wiki/kubejs.md` with `Component.literal(...)` to avoid `NoSuchMethodError` on NeoForge 1.21.1 Mojmap.

## [2.1.0-beta.2-prev]

__**Added**__
• __**Per-World Arena Dismissal**__: Added `DismissedArenaEntry`, `DismissedArenasSavedData` (`saves/<world>/data/scme_dismissed_arenas.dat`, capped at 256 entries per player), `PlayerDismissedArenas`, `S2CDismissedArenasSyncPayload`, and `C2SDismissedArenaActionPayload` with in-world dismiss/restore controls in `ClothConfigIntegration` and `NativeFallbackConfigScreen`.
• __**Iris / Distant Horizons Shader Override**__: Added `@Pseudo` mixin `IrisLodRenderProgramMixin` and `DistantHorizonsCompat.computeShaderDhFarOverride(...)` to override the `far` uniform on DH shader programs when LODs remain visible inside an arena or during exit pushback.
• __**Smooth Chunk Transitions & Arena-Shaped Fog**__: Added `EntryWaveChunkTrackingView`, `ArenaFogRenderer` (`scme:arena_fog`), `DistantHorizonsCompat` (`ExitPushbackController`), and `AtmosphericsCompat`.

__**Changed**__
• __**Boss-Only Default Mode**__: Changed default `global_activation_mode` from `always_on_enter` to `boss_only`.
• __**Modpack Defaults**__: Added `enable_developer_tools` (default `false`) and changed `show_hud_indicator` and `send_chat_notifications` defaults to `false`.
• __**Border Render Stage**__: Updated `ArenaBorderRenderer` to render in `AFTER_LEVEL` when an Iris/Oculus shaderpack is active and `AFTER_WEATHER` in vanilla, with `LEQUAL_DEPTH_TEST` in `ArenaBorderRenderTypes`.

__**Fixed**__
• __**ChunkMap / DistanceManager Desync**__: Switched `ChunkMapMixin` to `ignoredOrUnknown(player)` gated on `playerMap.getAllPlayers().contains(player)` and added a null guard in `DistanceManagerMixin.removePlayer`.
• __**Per-Player Arena Tickets & Scan Throttling**__: Replaced global ticket radius inflation with per-player `SCME_ARENA_TICKET` region tickets and added a 4-tick structure scan cooldown cache.
