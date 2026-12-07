package com.eldodoron.Scme.config;

import net.neoforged.neoforge.common.ModConfigSpec;

import java.util.List;

/**
 * Common and Client configuration for Spatial Chunk Management Engine (SCME).
 * Active by default for all built-in arena and structure detectors.
 */
public class ScmeConfig {
    public static final ModConfigSpec COMMON_SPEC;

    public static final ModConfigSpec.BooleanValue ENABLED;
    public static final ModConfigSpec.ConfigValue<String> GLOBAL_ACTIVATION_MODE;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> PER_TARGET_MODE_RULES;
    public static final ModConfigSpec.BooleanValue SEND_CHAT_NOTIFICATIONS;
    public static final ModConfigSpec.BooleanValue SHOW_HUD_INDICATOR;
    public static final ModConfigSpec.BooleanValue ENABLE_DEVELOPER_TOOLS;
    public static final ModConfigSpec.BooleanValue ENABLE_COMMANDS;
    public static final ModConfigSpec.BooleanValue EXPAND_ENTITY_TRACKING_IN_ARENA;
    public static final ModConfigSpec.BooleanValue EXPAND_FOG_AND_DEPTH_ENVELOPE;
    public static final ModConfigSpec.BooleanValue SMOOTH_CHUNK_TRANSITIONS;

    // Arena Fog & Mod Compatibility
    public static final ModConfigSpec.BooleanValue ARENA_SHAPED_BORDER_FOG;
    public static final ModConfigSpec.BooleanValue HIDE_DISTANT_HORIZONS_LODS_IN_ARENA;
    public static final ModConfigSpec.ConfigValue<String> ATMOSPHERICS_FOG_MODE;

    // Arena Borders & Forcefields
    public static final ModConfigSpec.ConfigValue<String> GLOBAL_BORDER_STYLE;
    public static final ModConfigSpec.DoubleValue GLOBAL_BORDER_ALPHA;
    public static final ModConfigSpec.ConfigValue<String> GLOBAL_BORDER_COLOR;
    public static final ModConfigSpec.DoubleValue BORDER_WARNING_DISTANCE_SCALE;
    public static final ModConfigSpec.IntValue BORDER_MIN_WARNING_DISTANCE;

    // Built-in detectors
    public static final ModConfigSpec.BooleanValue DETECT_MAIN_END_ISLAND;
    public static final ModConfigSpec.IntValue MAIN_END_ISLAND_CHUNK_RADIUS;
    public static final ModConfigSpec.IntValue MAIN_END_ISLAND_ENTER_RADIUS;
    public static final ModConfigSpec.IntValue MAIN_END_ISLAND_EXIT_RADIUS;

    public static final ModConfigSpec.BooleanValue DETECT_DRACONIC_CHAOS_ISLANDS;
    public static final ModConfigSpec.IntValue CHAOS_ISLAND_SEPARATION;
    public static final ModConfigSpec.IntValue CHAOS_ISLAND_CHUNK_RADIUS;
    public static final ModConfigSpec.IntValue CHAOS_ISLAND_ENTER_RADIUS;
    public static final ModConfigSpec.IntValue CHAOS_ISLAND_EXIT_RADIUS;

    public static final ModConfigSpec.BooleanValue DETECT_BOSS_STRUCTURES;
    public static final ModConfigSpec.BooleanValue CONSIDER_ALL_STRUCTURES;
    public static final ModConfigSpec.ConfigValue<String> BOSS_STRUCTURE_FALLBACK_SHAPE;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_MIN_CHUNK_RADIUS;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_DEFAULT_CHUNK_RADIUS;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_ENTER_PADDING_CHUNKS;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_HYSTERESIS_BUFFER;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_EXTRA_SKY_HEADROOM;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER;
    public static final ModConfigSpec.IntValue BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM;

    public static final ModConfigSpec.ConfigValue<List<? extends String>> CUSTOM_ARENAS;
    public static final ModConfigSpec.ConfigValue<List<? extends String>> CUSTOM_STRUCTURES;

    static {
        ModConfigSpec.Builder builder = new ModConfigSpec.Builder();

        builder.comment("Spatial Chunk Management Engine (SCME) Configuration").push("general");

        ENABLED = builder
                .comment("Master switch for Spatial Chunk Management Engine (SCME). Active by default.")
                .define("enabled", true);

        GLOBAL_ACTIVATION_MODE = builder
                .comment("Global activation mode for Spatial Chunk Management Engine (SCME):",
                        "  - 'boss_only'      : Lock ONLY when a live Boss Entity is present inside or near the arena (default).",
                        "  - 'always_on_enter': Lock immediately upon entering any detected arena structure/island.",
                        "  - 'disabled'       : Disable automatic locking globally unless overridden per area/mod.")
                .define("global_activation_mode", "boss_only");

        PER_TARGET_MODE_RULES = builder
                .comment("Fine-grained per-area, per-mod, or per-entity mode overrides.",
                        "Format examples:",
                        "  - 'area:cataclysm:burning_arena=always_on_enter'",
                        "  - 'area:end_main_island=boss_only'",
                        "  - 'mod:cataclysm=always_on_enter'",
                        "  - 'entity:minecraft:wither=disabled'")
                .defineListAllowEmpty("per_target_mode_rules", List.of(
                        "area:twilightforest:hollow_tree=disabled",
                        "area:block_factorys_bosses:sandworm_nest=boss_only",
                        "area:block_factorys_bosses:dragon_tower=boss_only",
                        "area:block_factorys_bosses:underworld_arena=boss_only",
                        "area:block_factorys_bosses:yeti_hideout=boss_only",
                        "area:block_factorys_bosses:kraken_ship=boss_only"
                ), () -> "", o -> o instanceof String);

        SEND_CHAT_NOTIFICATIONS = builder
                .comment("Send a concise status message in chat/overlay when locking or unlocking an arena.")
                .define("send_chat_notifications", false);

        SHOW_HUD_INDICATOR = builder
                .comment("Render a compact non-intrusive HUD badge when anchored to an arena.")
                .define("show_hud_indicator", false);

        ENABLE_DEVELOPER_TOOLS = builder
                .comment("Enable SCME developer/debugging tools (snapshot capture keybind, F3 debug telemetry lines, live telemetry overlay, and 3D arena outlines).",
                        "Disabled by default so modpack players never accidentally trigger snapshots or diagnostic rendering.")
                .define("enable_developer_tools", false);

        ENABLE_COMMANDS = builder
                .comment("Enable debug and management commands (/scme).",
                        "Disabled by default so the mod is not intrusive in the command line or tab completion.",
                        "Must be turned on in config to see or use the commands.")
                .define("enable_commands", false);

        EXPAND_ENTITY_TRACKING_IN_ARENA = builder
                .comment("Ensure all entities (crystals, boss projectiles, lasers, pillars) inside the active arena remain tracked edge-to-edge regardless of distance.")
                .define("expand_entity_tracking_in_arena", true);

        EXPAND_FOG_AND_DEPTH_ENVELOPE = builder
                .comment("Automatically expand terrain fog and far-plane depth cutoff to cover the full arena diameter (2 * R) so opposite edges never fade into fog.")
                .define("expand_fog_and_depth_envelope", true);

        SMOOTH_CHUNK_TRANSITIONS = builder
                .comment("Smoothly wave-unload outside chunks ring-by-ring when entering an arena and wave-load them back when leaving.",
                        "Prevents chunks from popping away abruptly on arena entry and eliminates exit chunk-loading stutter spikes.",
                        "When disabled, arena entry and exit snap immediately to the target chunk view.")
                .define("smooth_chunk_transitions", true);

        builder.pop();

        builder.comment("Arena Fog & External Mod Compatibility").push("fog");

        ARENA_SHAPED_BORDER_FOG = builder
                .comment("Render world-space arena-anchored fog matching the arena's exact shape (Square, Rectangle, Circle, Diamond) around the outer border.",
                        "Stays locked to the arena perimeter regardless of where you stand so straight edges and corners stay smoothly fogged in the active biome/Atmospherics color.",
                        "Automatically falls back to standard rim fog when an Iris shaderpack is active or Distant Horizons LODs are visible.")
                .define("arena_shaped_border_fog", true);

        HIDE_DISTANT_HORIZONS_LODS_IN_ARENA = builder
                .comment("When Distant Horizons is installed, hide distant LOD terrain while locked inside an active arena so only the arena itself is visible.",
                        "When OFF (default), Distant Horizons LODs stay visible beyond the arena and SCME preserves DH's disabled vanilla fog to avoid fog seams.",
                        "When ON, SCME suppresses DH LOD rendering per-frame while locked (zero rebuild cost on exit) and temporarily restores vanilla/arena fog so the arena edge stays cleanly framed.")
                .define("hide_distant_horizons_lods_in_arena", false);

        ATMOSPHERICS_FOG_MODE = builder
                .comment("Controls how SCME interacts with the Atmospherics mod's custom biome fog while locked inside an arena:",
                        "  - 'adapt_to_arena'        : Keeps Atmospherics' biome/sunset/night fog colors and adapts its fog falloff onto the arena rim with smooth entry/exit transitions (default).",
                        "  - 'preserve_atmospherics' : Leaves Atmospherics' interior biome fog distances untouched inside arenas.")
                .define("atmospherics_fog_mode", "adapt_to_arena");

        builder.pop();

        builder.comment("In-World Arena Borders & Forcefield Configuration").push("borders");

        GLOBAL_BORDER_STYLE = builder
                .comment("Global visual style for arena borders and forcefields:",
                        "  - 'world_border': Authentic Minecraft blue animated World Border forcefield.",
                        "  - 'hex_shield'  : Honeycomb translucent forcefield grid.",
                        "  - 'plain_colored_barrier': Clean solid translucent colored forcefield wall.",
                        "  - 'pillars'     : Vertical light ribbons / pillars.",
                        "  - 'hybrid'      : Plain Colored Barrier + World Border forcefield.",
                        "  - 'barrier_icons': Red Minecraft barrier block item icons.",
                        "  - 'off'         : Disabled globally (default).")
                .define("global_border_style", "off");

        GLOBAL_BORDER_ALPHA = builder
                .comment("Global border transparency / alpha multiplier (0.1 to 1.0, default 0.80).")
                .defineInRange("global_border_alpha", 0.80, 0.10, 1.00);

        GLOBAL_BORDER_COLOR = builder
                .comment("Global fallback border color in hex RGB (e.g. '#3399FF' for authentic blue world border, or '#FFFFFF').")
                .define("global_border_color", "#3399FF");

        BORDER_WARNING_DISTANCE_SCALE = builder
                .comment("Proximity warning threshold scale as a fraction of arena diameter (default 0.05 = 5%).",
                        "The border only renders when the player gets within this distance of the edge.")
                .defineInRange("border_warning_distance_scale", 0.05, 0.01, 0.50);

        BORDER_MIN_WARNING_DISTANCE = builder
                .comment("Minimum warning distance in blocks before the edge (default: 8 blocks).",
                        "Guarantees that even small arenas have a safe warning distance.")
                .defineInRange("border_min_warning_distance", 8, 4, 64);

        builder.pop();

        builder.comment("Built-in Arena Auto-Detectors").push("detectors");

        DETECT_MAIN_END_ISLAND = builder
                .comment("Automatically anchor chunk loading & rendering to the Main End Island (0, 0) during Ender Dragon fights or End island visits.")
                .define("detect_main_end_island", true);

        MAIN_END_ISLAND_CHUNK_RADIUS = builder
                .comment("Chunk radius loaded around (0, 0) for the Main End Island (10 chunks = 21x21 chunks = 336x336 blocks, Track R=14).")
                .defineInRange("main_end_island_chunk_radius", 10, 3, 24);

        MAIN_END_ISLAND_ENTER_RADIUS = builder
                .comment("Distance in blocks from (0, 0) to activate the Main End Island lock.")
                .defineInRange("main_end_island_enter_radius", 160, 16, 512);

        MAIN_END_ISLAND_EXIT_RADIUS = builder
                .comment("Distance in blocks from (0, 0) to release the Main End Island lock (Hysteresis outer boundary).")
                .defineInRange("main_end_island_exit_radius", 184, 32, 600);

        DETECT_DRACONIC_CHAOS_ISLANDS = builder
                .comment("Automatically detect Draconic Evolution Chaos Islands in The End at coordinate multiples of chaos_island_separation.")
                .define("detect_draconic_chaos_islands", true);

        CHAOS_ISLAND_SEPARATION = builder
                .comment("Grid separation in blocks between Chaos Islands in The End (Draconic Evolution default is 10000).")
                .defineInRange("chaos_island_separation", 10000, 1000, 1000000);

        CHAOS_ISLAND_CHUNK_RADIUS = builder
                .comment("Chunk radius loaded around each Chaos Island center (14 chunks = 29x29 chunks = 464x464 blocks).")
                .defineInRange("chaos_island_chunk_radius", 14, 4, 28);

        CHAOS_ISLAND_ENTER_RADIUS = builder
                .comment("Distance in blocks from a Chaos Island center to activate the arena lock.")
                .defineInRange("chaos_island_enter_radius", 256, 64, 512);

        CHAOS_ISLAND_EXIT_RADIUS = builder
                .comment("Distance in blocks from a Chaos Island center to release the arena lock (Hysteresis outer boundary).")
                .defineInRange("chaos_island_exit_radius", 288, 80, 600);

        DETECT_BOSS_STRUCTURES = builder
                .comment("Automatically anchor to boss structures using their exact generated BoundingBox footprint.")
                .define("detect_boss_structures", true);

        CONSIDER_ALL_STRUCTURES = builder
                .comment("If true, consider all structures in the world (villages, outposts, etc.) for spatial locking subject to the minimum size threshold.",
                        "If false (default), only structures with explicit profiles, active boss entities, or recognized boss names are considered.")
                .define("consider_all_structures", false);

        BOSS_STRUCTURE_FALLBACK_SHAPE = builder
                .comment("Fallback shape applied to structures that do not have a custom profile (square, circle, diamond, rectangle).")
                .define("boss_structure_fallback_shape", "square");

        BOSS_STRUCTURE_EXTRA_CHUNK_MARGIN = builder
                .comment("Extra size in chunks loaded beyond the furthest block of a generic structure's bounding box (0..6 chunks, default 1).")
                .defineInRange("boss_structure_extra_chunk_margin", 1, 0, 6);

        BOSS_STRUCTURE_MIN_CHUNK_RADIUS = builder
                .comment("Minimum chunk radius when fitting a structure's actual bounding box (3 chunks = 48m radius; e.g. Burning Arena uses 5 chunks = 80m).")
                .defineInRange("boss_structure_min_chunk_radius", 3, 2, 16);

        BOSS_STRUCTURE_DEFAULT_CHUNK_RADIUS = builder
                .comment("Fallback chunk radius only when a boss structure has no valid bounding box.")
                .defineInRange("boss_structure_default_chunk_radius", 6, 3, 24);

        BOSS_STRUCTURE_ENTER_PADDING_CHUNKS = builder
                .comment("Enter threshold distance in chunks around generic fallback structures (0 = right at structure boundary, 1..6 = extra chunks outside).")
                .defineInRange("boss_structure_enter_padding_chunks", 0, 0, 6);

        BOSS_STRUCTURE_HYSTERESIS_BUFFER = builder
                .comment("Extra blocks beyond the structure's enter radius to release the arena lock cleanly upon leaving (measured in chunks * 16 in GUI).")
                .defineInRange("boss_structure_hysteresis_buffer", 16, 8, 128);

        BOSS_STRUCTURE_EXTRA_SKY_HEADROOM = builder
                .comment("Default ceiling / sky height in blocks above the roof of generic unprofiled surface structures (0..128 blocks, default 20).")
                .defineInRange("boss_structure_extra_sky_headroom", 20, 0, 128);

        BOSS_STRUCTURE_VERTICAL_EXIT_BUFFER = builder
                .comment("Default vertical leave distance in blocks below the floor and above the ceiling of generic unprofiled structures (4..64 blocks, default 16).")
                .defineInRange("boss_structure_vertical_exit_buffer", 16, 4, 64);

        BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM = builder
                .comment("Minimum sum of horizontal dimensions (spanX + spanZ) required for unprofiled / generic structures to automatically trigger an arena lock when consider_all_structures is enabled.",
                        "Default: 0 (Disabled - allows all eligible structures regardless of size). Set > 0 (e.g. 100 for 50x50, 20x80) to filter out small structures. Structures with explicit profiles or active bosses always bypass this check.")
                .defineInRange("boss_structure_min_horizontal_span_sum", 0, 0, 2000);

        CUSTOM_ARENAS = builder
                .comment("List of custom static arena definitions in format: 'id|displayName|dimension|centerChunkX|centerChunkZ|chunkRadius|enterBlocks|exitBlocks'",
                        "Example: 'custom_chaos|Custom Chaos Arena|minecraft:the_end|625|625|14|220|265'")
                .defineListAllowEmpty("custom_arenas", List.of(), () -> "", o -> o instanceof String);

        CUSTOM_STRUCTURES = builder
                .comment("List of user-defined / modpack custom structure profiles for boss and dungeon structures.",
                        "Format: 'structure_id|friendly_name|shape|hEnter|hExit|vEnter|vExit|skyHeadroom|customRadiusX|customRadiusZ'",
                        "  - structure_id: Namespaced structure ID (e.g. 'twilightforest:lich_tower' or 'custommod:dungeon')",
                        "  - friendly_name: Display name in HUD and chat (optional, defaults to structure_id)",
                        "  - shape: CIRCLE, SQUARE, DIAMOND, RECTANGLE (optional, defaults to SQUARE or auto-inferred)",
                        "  - hEnter, hExit: Horizontal entry and exit buffers in blocks (optional, defaults: 2, 10)",
                        "  - vEnter, vExit: Vertical entry padding and exit buffer in blocks (optional, defaults: 0, 8)",
                        "  - skyHeadroom: Extra headroom in blocks above structure ceiling (optional, default: 10)",
                        "  - customRadiusX, customRadiusZ: Fixed chunk radius override (optional, 0 = auto-fit from bounding box)",
                        "Examples:",
                        "  - 'twilightforest:lich_tower|Lich Tower|SQUARE|2|10|0|10|16'",
                        "  - 'bosses_of_mass_destruction:obsidilith_arena|Obsidilith Arena|CIRCLE'",
                        "  - 'idas:labyrinth|Labyrinth|SQUARE|0|8|0|8|0'",
                        "  - 'custom_mod:sky_colosseum|Sky Colosseum|CIRCLE|2|10|0|8|16|8|8'")
                .defineListAllowEmpty("custom_structures", List.of(), () -> "", o -> o instanceof String);

        builder.pop();

        COMMON_SPEC = builder.build();
    }
}
