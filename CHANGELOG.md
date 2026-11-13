## [Unreleased]
__**Added**__
• Core __**energy_barrier**__ GLSL shader (`energy_barrier.vsh`/`.fsh`/`.json`) with animated UV wave distortion, procedural hex lattice shimmer, and Fresnel rim glow.
• __**Iris / Oculus uniform exports**__ (`scme_isInArena`, `scme_arenaCenter`, `scme_arenaRadius`) with automatic vanilla shader fallback when shaderpacks are active.
• __**4x4 Bayer matrix chunk dissolve**__ (`enable_chunk_dissolve`, `chunk_dissolve_duration_ticks`) to smoothly fade in newly streamed arena chunks without alpha sorting.

__**Changed**__
• Set __**structure size filter**__ (`boss_structure_min_horizontal_span_sum`) to `0` (disabled) by default so users opt in if they want footprint size filtering.

__**Fixed**__
• Hardened `reconcileAllOnLoad()` and `parseCustomArenaEntry()` against missing/null JSON fields and invalid dimension IDs using `ResourceLocation.tryParse()`.
• Eliminated false-positive __**Cloth Config dirty-check**__ saves and sub-chunk buffer rounding (`10`/`24` blocks -> `16`/`32`) when unrelated settings or Main End / Chaos Island entries are untouched.

## [2.0.0-beta.1]
__**Added**__
• In-world 3D arena __**borders**__ with 7 styles (World Border, Hex Shield, Plain Colored Barrier, Pillars, Hybrid, Barrier Icons, Off).
• __**Horizontal ceiling and floor caps**__ with independent per-surface proximity fading.
• Global and per-structure __**customization for border style**__, RGB color, opacity (10%-100%), and warning distance.
• Configurable __**vertical scale sliders**__ (Ceiling/Sky Height 0-128, Vertical Leave Distance 4-64) across all structures.
• Live in-world __**vertical bounds updating**__ on config save without requiring arena re-entry.
• Automatic __**migration of legacy vertical values**__ in configuration files.
• Structure profiles for __**Bosses' Rise**__ (sandworm_nest, dragon_tower, underworld_arena, yeti_hideout, kraken_ship in BOSS_ONLY mode).
• Structure profiles for __**Twilight Forest hollow trees**__ and Vanilla desert pyramid.
• Expanded __**debug telemetry**__ with raw structure heights and exit bounds in F8 snapshots and /scme debug overlay.

__**Changed**__
• __**Skor Yeti Hideout**__: expanded default horizontal leave distance to 8 chunks (128 blocks) and vertical bounds to vEnter=8, vExit=28, sky=32.
• __**Frostmaw Lair**__: set default footprint to 5 chunks radius circle with vEnter=8, vExit=28, sky=32, expanding bounds to match loaded radius.
• __**Hydra Lair**__: calibrated default footprint to Auto-Fit with 3 chunks (48 blocks) leave distance and HYBRID border style.
• Increased default __**sky headroom and vertical exit buffers**__ for surface, mountain, and aerial structures.

__**Fixed**__
• Fixed __**singleplayer chunk streaming freeze**__ by filtering ready chunks before distance sorting in PlayerChunkSenderMixin.
• Preserved __**loaded client chunks**__ when transitioning into or out of arena locks to prevent visual reload stutter.
• Bounded __**boss detection to 3D vertical bounds**__ and added structure-to-boss matching to prevent underground false positives.
• Excluded __**non-boss summons, projectiles, and multi-part entities**__ from Bosses' Rise detection, and added isDying() checks.
• Fixed __**rectangular border corner seams**__ and moved border rendering to AFTER_WEATHER in front of clouds.
