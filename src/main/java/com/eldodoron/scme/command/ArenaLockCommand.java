package com.eldodoron.scme.command;

import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.StructureArenaProfiles;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.loading.FMLEnvironment;

import java.util.Collection;
import java.util.Map;

/**
 * Registers the {@code /scme} command suite,
 * including global and per-area / per-mod / per-entity activation modes.
 */
public final class ArenaLockCommand {

    private ArenaLockCommand() {
    }

    public static boolean isCommandsEnabled(CommandSourceStack source) {
        if (!com.eldodoron.scme.config.ScmeConfig.COMMON_SPEC.isLoaded()) {
            return false;
        }
        return com.eldodoron.scme.config.ScmeConfig.ENABLE_COMMANDS.get();
    }

    public static boolean hasOperatorOrOwnerPermission(CommandSourceStack src) {
        if (src == null) {
            return false;
        }
        if (src.hasPermission(2)) {
            return true;
        }
        ServerPlayer player = src.getPlayer();
        return player != null
                && src.getServer() != null
                && src.getServer().isSingleplayerOwner(player.getGameProfile());
    }

    public static void refreshCommandTreeForAll(net.minecraft.server.MinecraftServer server) {
        if (server != null && server.getPlayerList() != null && server.getCommands() != null) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                server.getCommands().sendCommands(player);
            }
        }
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        var root = Commands.literal("scme")
                .requires(ArenaLockCommand::isCommandsEnabled)
                .executes(ArenaLockCommand::showStatus)
                .then(Commands.literal("status")
                        .executes(ArenaLockCommand::showStatus))
                .then(Commands.literal("mode")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .executes(ArenaLockCommand::showModes)
                        .then(Commands.literal("boss_only")
                                .executes(ctx -> setGlobalMode(ctx, ArenaActivationMode.Mode.BOSS_ONLY)))
                        .then(Commands.literal("always_on_enter")
                                .executes(ctx -> setGlobalMode(ctx, ArenaActivationMode.Mode.ALWAYS_ON_ENTER)))
                        .then(Commands.literal("disabled")
                                .executes(ctx -> setGlobalMode(ctx, ArenaActivationMode.Mode.DISABLED)))
                        .then(Commands.literal("area")
                                .then(Commands.argument("target", StringArgumentType.greedyString())
                                        .executes(ArenaLockCommand::setAreaModeFromGreedy)))
                        .then(Commands.literal("mod")
                                .then(Commands.argument("modid", StringArgumentType.word())
                                        .then(Commands.argument("mode", StringArgumentType.word())
                                                .executes(ctx -> setModMode(
                                                        ctx,
                                                        StringArgumentType.getString(ctx, "modid"),
                                                        StringArgumentType.getString(ctx, "mode")
                                                )))))
                        .then(Commands.literal("entity")
                                .then(Commands.argument("target", StringArgumentType.greedyString())
                                        .executes(ArenaLockCommand::setEntityModeFromGreedy))))
                .then(Commands.literal("debug")
                        .executes(ArenaLockCommand::toggleDebugOverlay)
                        .then(Commands.literal("outline")
                                .executes(ArenaLockCommand::toggleOutline)))
                .then(Commands.literal("outline")
                        .executes(ArenaLockCommand::toggleOutline))
                .then(Commands.literal("dump")
                        .executes(ArenaLockCommand::captureDebugDump))
                .then(Commands.literal("here")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .executes(ctx -> lockHere(ctx, 10, 10, com.eldodoron.scme.core.ArenaShape.CIRCLE))
                        .then(Commands.argument("radius", IntegerArgumentType.integer(2, 28))
                                .executes(ctx -> {
                                    int r = IntegerArgumentType.getInteger(ctx, "radius");
                                    return lockHere(ctx, r, r, com.eldodoron.scme.core.ArenaShape.CIRCLE);
                                })
                                .then(Commands.argument("shape", StringArgumentType.word())
                                        .executes(ctx -> {
                                            int r = IntegerArgumentType.getInteger(ctx, "radius");
                                            var shape = com.eldodoron.scme.core.ArenaShape.fromString(
                                                    StringArgumentType.getString(ctx, "shape"),
                                                    com.eldodoron.scme.core.ArenaShape.SQUARE
                                            );
                                            return lockHere(ctx, r, r, shape);
                                        }))))
                .then(Commands.literal("shape")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .then(Commands.argument("shape", StringArgumentType.word())
                                .executes(ctx -> changeCurrentShape(
                                        ctx,
                                        StringArgumentType.getString(ctx, "shape"),
                                        -1,
                                        -1
                                ))
                                .then(Commands.argument("radiusX", IntegerArgumentType.integer(2, 28))
                                        .executes(ctx -> changeCurrentShape(
                                                ctx,
                                                StringArgumentType.getString(ctx, "shape"),
                                                IntegerArgumentType.getInteger(ctx, "radiusX"),
                                                IntegerArgumentType.getInteger(ctx, "radiusX")
                                        ))
                                        .then(Commands.argument("radiusZ", IntegerArgumentType.integer(2, 28))
                                                .executes(ctx -> changeCurrentShape(
                                                        ctx,
                                                        StringArgumentType.getString(ctx, "shape"),
                                                        IntegerArgumentType.getInteger(ctx, "radiusX"),
                                                        IntegerArgumentType.getInteger(ctx, "radiusZ")
                                                ))))))
                .then(Commands.literal("unlock")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .executes(ArenaLockCommand::unlockHere))
                .then(Commands.literal("list")
                        .executes(ArenaLockCommand::listArenas))
                .then(Commands.literal("register")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("radius", IntegerArgumentType.integer(3, 28))
                                        .executes(ctx -> registerCustomArenaHere(
                                                ctx,
                                                StringArgumentType.getString(ctx, "id"),
                                                IntegerArgumentType.getInteger(ctx, "radius")
                                        )))))
                .then(Commands.literal("remove")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(ctx -> removeCustomArena(ctx, StringArgumentType.getString(ctx, "id")))))
                .then(Commands.literal("reload")
                        .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                        .executes(ArenaLockCommand::reloadConfig))
                .then(Commands.literal("structure")
                        .executes(ArenaLockCommand::listStructures)
                        .then(Commands.literal("list")
                                .executes(ArenaLockCommand::listStructures))
                        .then(Commands.literal("add")
                                .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                                .then(Commands.argument("structure_id", StringArgumentType.string())
                                        .executes(ctx -> addCustomStructure(ctx, StringArgumentType.getString(ctx, "structure_id"), "square", 0, 0))
                                        .then(Commands.argument("shape", StringArgumentType.word())
                                                .executes(ctx -> addCustomStructure(
                                                        ctx,
                                                        StringArgumentType.getString(ctx, "structure_id"),
                                                        StringArgumentType.getString(ctx, "shape"),
                                                        0,
                                                        0
                                                ))
                                                .then(Commands.argument("radius", IntegerArgumentType.integer(2, 28))
                                                        .executes(ctx -> addCustomStructure(
                                                                ctx,
                                                                StringArgumentType.getString(ctx, "structure_id"),
                                                                StringArgumentType.getString(ctx, "shape"),
                                                                IntegerArgumentType.getInteger(ctx, "radius"),
                                                                IntegerArgumentType.getInteger(ctx, "radius")
                                                        ))
                                                        .then(Commands.argument("radiusZ", IntegerArgumentType.integer(2, 28))
                                                                .executes(ctx -> addCustomStructure(
                                                                        ctx,
                                                                        StringArgumentType.getString(ctx, "structure_id"),
                                                                        StringArgumentType.getString(ctx, "shape"),
                                                                        IntegerArgumentType.getInteger(ctx, "radius"),
                                                                        IntegerArgumentType.getInteger(ctx, "radiusZ")
                                                                )))))))
                        .then(Commands.literal("remove")
                                .requires(ArenaLockCommand::hasOperatorOrOwnerPermission)
                                .then(Commands.argument("structure_id", StringArgumentType.string())
                                        .executes(ctx -> removeCustomStructure(ctx, StringArgumentType.getString(ctx, "structure_id"))))));

        dispatcher.register(root);
    }

    private static int showModes(CommandContext<CommandSourceStack> ctx) {
        StringBuilder sb = new StringBuilder("[SCME] Activation Mode Configuration:\n");
        sb.append("  - Global Mode: ").append(ArenaActivationMode.getGlobalMode().displayName())
                .append(" (").append(ArenaActivationMode.getGlobalMode().id()).append(")\n");

        Map<String, ArenaActivationMode.Mode> areaModes = ArenaActivationMode.getAreaModes();
        if (!areaModes.isEmpty()) {
            sb.append("  - Per-Area Overrides:\n");
            areaModes.forEach((k, v) -> sb.append("      - ").append(k).append(" = ").append(v.id()).append("\n"));
        }

        Map<String, ArenaActivationMode.Mode> modModes = ArenaActivationMode.getModModes();
        if (!modModes.isEmpty()) {
            sb.append("  - Per-Mod Overrides:\n");
            modModes.forEach((k, v) -> sb.append("      - ").append(k).append(" = ").append(v.id()).append("\n"));
        }

        if (!ArenaActivationMode.getDisabledEntities().isEmpty()) {
            sb.append("  - Disabled Boss Entities: ").append(String.join(", ", ArenaActivationMode.getDisabledEntities())).append("\n");
        }

        sb.append("  - Usage:\n")
                .append("      /scme mode <boss_only | always_on_enter | disabled>\n")
                .append("      /scme mode area <structure_or_area_id> <boss_only | always_on_enter | disabled>\n")
                .append("      /scme mode mod <modid> <boss_only | always_on_enter | disabled>\n")
                .append("      /scme mode entity <entity_id> <enabled | disabled>");

        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int setGlobalMode(CommandContext<CommandSourceStack> ctx, ArenaActivationMode.Mode mode) {
        com.eldodoron.scme.config.ConfigPersistenceManager.saveGlobalMode(mode);
        refreshAllPlayers(ctx.getSource());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Global Activation Mode set to: " + mode.displayName() + " (" + mode.id() + ")"
        ).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int setAreaModeFromGreedy(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "target").trim();
        int lastSpace = raw.lastIndexOf(' ');
        if (lastSpace <= 0) {
            ctx.getSource().sendFailure(Component.literal(
                    "Usage: /scme mode area <structure_or_area_id> <boss_only|always_on_enter|disabled|reset>"
            ));
            return 0;
        }
        String areaId = raw.substring(0, lastSpace).trim();
        String modeStr = raw.substring(lastSpace + 1).trim();
        if ("reset".equalsIgnoreCase(modeStr) || "default".equalsIgnoreCase(modeStr)) {
            com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule("area:" + areaId, null);
            refreshAllPlayers(ctx.getSource());
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Cleared per-area mode override for '" + areaId + "'."
            ).withStyle(ChatFormatting.YELLOW), false);
            return 1;
        }
        ArenaActivationMode.Mode mode = ArenaActivationMode.Mode.fromString(modeStr, null);
        if (mode == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Invalid mode '" + modeStr + "'. Expected: boss_only, always_on_enter, disabled, or reset."
            ));
            return 0;
        }
        com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule("area:" + areaId, mode);
        refreshAllPlayers(ctx.getSource());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Set area/structure '" + areaId + "' mode to: " + mode.displayName()
        ).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int setModMode(CommandContext<CommandSourceStack> ctx, String modId, String modeStr) {
        if ("reset".equalsIgnoreCase(modeStr) || "default".equalsIgnoreCase(modeStr)) {
            com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule("mod:" + modId, null);
            refreshAllPlayers(ctx.getSource());
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Cleared per-mod mode override for '" + modId + "'."
            ).withStyle(ChatFormatting.YELLOW), false);
            return 1;
        }
        ArenaActivationMode.Mode mode = ArenaActivationMode.Mode.fromString(modeStr, null);
        if (mode == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Invalid mode '" + modeStr + "'. Expected: boss_only, always_on_enter, disabled, or reset."
            ));
            return 0;
        }
        com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule("mod:" + modId, mode);
        refreshAllPlayers(ctx.getSource());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Set mod '" + modId + "' mode to: " + mode.displayName()
        ).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int setEntityModeFromGreedy(CommandContext<CommandSourceStack> ctx) {
        String raw = StringArgumentType.getString(ctx, "target").trim();
        int lastSpace = raw.lastIndexOf(' ');
        if (lastSpace <= 0) {
            ctx.getSource().sendFailure(Component.literal(
                    "Usage: /scme mode entity <entity_id> <enabled|disabled>"
            ));
            return 0;
        }
        String entityId = raw.substring(0, lastSpace).trim();
        String stateStr = raw.substring(lastSpace + 1).trim().toLowerCase();
        boolean enabled = !("disabled".equals(stateStr) || "off".equals(stateStr) || "false".equals(stateStr));
        com.eldodoron.scme.config.ConfigPersistenceManager.saveTargetModeRule("entity:" + entityId, enabled ? ArenaActivationMode.Mode.ALWAYS_ON_ENTER : ArenaActivationMode.Mode.DISABLED);
        refreshAllPlayers(ctx.getSource());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Boss entity trigger for '" + entityId + "': " + (enabled ? "ENABLED" : "DISABLED")
        ).withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.YELLOW), false);
        return 1;
    }

    private static void refreshAllPlayers(CommandSourceStack source) {
        if (source.getServer() != null && source.getServer().getPlayerList() != null) {
            for (ServerPlayer p : source.getServer().getPlayerList().getPlayers()) {
                p.serverLevel().getChunkSource().chunkMap.move(p);
            }
        }
    }

    private static int showStatus(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) {
            ctx.getSource().sendSuccess(() -> Component.literal("[SCME] Command must be run by a player."), false);
            return 1;
        }

        ArenaZone active = ArenaLockManager.getActiveLock(player.getUUID());
        if (active != null) {
            double dist = active.distanceToCenterBlocks(player.getX(), player.getZ());
            float farEdge = active.farEdgeDistanceBlocks(player.getX(), player.getZ());
            float farCorner = active.farCornerDistanceBlocks(player.getX(), player.getZ());
            String yInfo = active.hasBoundedVerticalRange()
                    ? String.format(" | Vertical Y: [%d..%d] (Exit +/-%dm)", active.minBlockY(), active.maxBlockY(), active.verticalExitBufferBlocks())
                    : " | Vertical Y: Full Height";
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "[SCME] Active Lock: %s (%s)\n" +
                    "  - Center Chunk: [%d, %d] (Block %d, %d) | Dist: %.1fm\n" +
                    "  - Shape & Footprint: %s | Radius %dx%d chunks (Tracking R=%d | %d chunks)\n" +
                    "  - 3D Bounds: Enter <= %dx%dm | Exit > %dx%dm%s\n" +
                    "  - Outer Rim Fog Envelope: Start=%.1fm -> End=%.1fm (Cylinder)\n" +
                    "  - Mode: %s (Global: %s)",
                    active.displayName(),
                    active.id(),
                    active.centerChunkX(),
                    active.centerChunkZ(),
                    active.centerBlockX(),
                    active.centerBlockZ(),
                    dist,
                    active.shape().displayName(),
                    active.chunkRadius(),
                    active.chunkRadiusZ(),
                    active.chunkTrackingRadius(),
                    active.totalSquareChunks(),
                    active.enterRadiusBlocks(),
                    active.enterRadiusBlocksZ(),
                    active.exitRadiusBlocks(),
                    active.exitRadiusBlocksZ(),
                    yInfo,
                    farEdge,
                    farCorner,
                    active.manualLock() ? "Manual Override" : "Auto-Detected",
                    ArenaActivationMode.getGlobalMode().id()
            )).withStyle(ChatFormatting.GOLD), false);
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Status: Standby (Standard Player-Centric Chunk Loading).\n" +
                    "  - Global Mode: " + ArenaActivationMode.getGlobalMode().displayName() + "\n" +
                    "  - Enter a Boss Arena / Chaos Island, run '/scme mode ...', or '/scme here [radius]'.\n" +
                    "  - Use '/scme debug' or F3 for live telemetry, '/scme outline' for 3D outline, or '/scme dump' to capture a snapshot."
            ).withStyle(ChatFormatting.GRAY), false);
        }
        return 1;
    }

    private static int toggleDebugOverlay(CommandContext<CommandSourceStack> ctx) {
        if (FMLEnvironment.dist.isClient()) {
            com.eldodoron.scme.client.ClientCommandHandler.toggleDebugOverlay();
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] '/scme debug' toggles the client telemetry overlay (press F3 on client)."
            ).withStyle(ChatFormatting.AQUA), false);
        }
        return 1;
    }

    private static int toggleOutline(CommandContext<CommandSourceStack> ctx) {
        if (FMLEnvironment.dist.isClient()) {
            com.eldodoron.scme.client.ClientCommandHandler.toggleOutline();
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] '/scme outline' toggles the client 3D in-world outline overlay."
            ).withStyle(ChatFormatting.AQUA), false);
        }
        return 1;
    }

    private static int captureDebugDump(CommandContext<CommandSourceStack> ctx) {
        if (FMLEnvironment.dist.isClient()) {
            com.eldodoron.scme.client.ClientCommandHandler.captureDebugDump();
        } else {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Server-side status logged; run '/scme dump' on client for full client JSON+PNG capture."
            ).withStyle(ChatFormatting.GREEN), false);
        }
        return 1;
    }

    private static int lockHere(
            CommandContext<CommandSourceStack> ctx,
            int radiusX,
            int radiusZ,
            com.eldodoron.scme.core.ArenaShape shape
    ) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;

        int cx = player.chunkPosition().x;
        int cz = player.chunkPosition().z;
        int enterX = radiusX * 16;
        int enterZ = radiusZ * 16;
        int exitX = enterX + 16;
        int exitZ = enterZ + 16;

        ArenaZone manualZone = new ArenaZone(
                "manual_" + cx + "_" + cz,
                "Manual Arena (" + cx + ", " + cz + ")",
                player.serverLevel().dimension().location(),
                cx,
                cz,
                radiusX,
                radiusZ,
                shape,
                enterX,
                enterZ,
                exitX,
                exitZ,
                -1024,
                1024,
                12,
                true
        );

        ArenaLockManager.setManualOverride(player, manualZone);
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "[SCME] Anchored to chunk [%d, %d] | Shape: %s | Radius: %dx%d (%d chunks).",
                cx, cz, shape.displayName(), radiusX, radiusZ, manualZone.totalSquareChunks()
        )).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int changeCurrentShape(
            CommandContext<CommandSourceStack> ctx,
            String shapeStr,
            int radiusX,
            int radiusZ
    ) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;

        var shape = com.eldodoron.scme.core.ArenaShape.fromString(shapeStr, null);
        if (shape == null) {
            ctx.getSource().sendFailure(Component.literal(
                    "Invalid shape '" + shapeStr + "'. Choose: circle, square, diamond, or rectangle."
            ));
            return 0;
        }

        ArenaZone current = ArenaLockManager.getActiveLock(player.getUUID());
        int defaultRadius = current != null ? current.chunkRadius() : 6;
        int rx = radiusX > 0 ? Math.max(2, radiusX) : defaultRadius;
        int rz;

        if (shape == com.eldodoron.scme.core.ArenaShape.RECTANGLE) {
            rz = radiusZ > 0 ? Math.max(2, radiusZ) : (current != null ? current.chunkRadiusZ() : rx);
        } else {
            if (radiusZ > 0 && radiusZ != radiusX) {
                ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                        "[SCME] Note: %s is symmetric; forcing equal radii (R=%d). Use RECTANGLE for independent X/Z radii.",
                        shape.displayName(), rx
                )).withStyle(ChatFormatting.YELLOW), false);
            }
            rz = rx;
        }

        if (current != null) {
            ArenaZone updated = current.withShape(shape, rx, rz).withManualLock(true);
            ArenaLockManager.setManualOverride(player, updated);
            ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                    "[SCME] Updated active arena '%s' to Shape: %s (Radius: %dx%d | %d chunks).",
                    updated.displayName(), shape.displayName(), updated.chunkRadius(), updated.chunkRadiusZ(), updated.totalSquareChunks()
            )).withStyle(ChatFormatting.GREEN), false);
            return 1;
        } else {
            return lockHere(ctx, rx, rz, shape);
        }
    }

    private static int unlockHere(CommandContext<CommandSourceStack> ctx) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;

        ArenaLockManager.clearManualOverride(player);
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Manual arena lock cleared."
        ).withStyle(ChatFormatting.YELLOW), false);
        return 1;
    }

    private static int listArenas(CommandContext<CommandSourceStack> ctx) {
        Collection<ArenaZone> custom = ArenaDetector.getCustomArenas();
        StringBuilder sb = new StringBuilder("[SCME] Built-in & Custom Arena Detectors:\n");
        sb.append("  - Global Mode: ").append(ArenaActivationMode.getGlobalMode().displayName()).append("\n");
        sb.append("  - [Built-in] Main End Island (minecraft:the_end @ [0, 0], R=10, Enter=160m, Exit=184m)\n");
        sb.append("  - [Built-in] Draconic Evolution Chaos Islands (minecraft:the_end @ 10,000x grid, R=14)\n");
        sb.append("  - [Built-in] Dynamic Boss Structure Arenas (Exact Structure BoundingBox sizing; e.g. Burning Arena R=5, Acropolis R=7)\n");
        for (ArenaZone zone : custom) {
            sb.append(String.format("  - [Custom] %s (%s @ [%d, %d], R=%d)\n",
                    zone.displayName(), zone.dimensionId(), zone.centerChunkX(), zone.centerChunkZ(), zone.chunkRadius()));
        }
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString().trim()).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int registerCustomArenaHere(CommandContext<CommandSourceStack> ctx, String id, int radius) {
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player == null) return 0;

        int cx = player.chunkPosition().x;
        int cz = player.chunkPosition().z;
        int enterBlocks = radius * 16;
        int exitBlocks = enterBlocks + 32;

        ArenaZone zone = new ArenaZone(
                id,
                "Arena " + id,
                player.serverLevel().dimension().location(),
                cx,
                cz,
                radius,
                enterBlocks,
                exitBlocks,
                false
        );
        com.eldodoron.scme.config.ConfigPersistenceManager.saveCustomArena(zone);
        player.serverLevel().getChunkSource().chunkMap.move(player);

        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                "[SCME] Registered persistent arena '%s' at chunk [%d, %d] (Radius: %d) (Saved to config + JSON backup).",
                id, cx, cz, radius
        )).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int removeCustomArena(CommandContext<CommandSourceStack> ctx, String id) {
        boolean removed = com.eldodoron.scme.config.ConfigPersistenceManager.removeCustomArena(id);
        ServerPlayer player = ctx.getSource().getPlayer();
        if (player != null) {
            player.serverLevel().getChunkSource().chunkMap.move(player);
        }
        if (removed) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Removed custom arena '" + id + "' (Updated config + JSON backup)."
            ).withStyle(ChatFormatting.YELLOW), false);
        } else {
            ctx.getSource().sendFailure(Component.literal(
                    "[SCME] Custom arena '" + id + "' not found."
            ));
        }
        return removed ? 1 : 0;
    }

    private static int listStructures(CommandContext<CommandSourceStack> ctx) {
        Map<String, StructureArenaProfiles.Profile> profiles = StructureArenaProfiles.getAllProfiles();
        StringBuilder sb = new StringBuilder("[SCME] Registered Structure Profiles (" + profiles.size() + "):\n");
        profiles.values().stream()
                .sorted((a, b) -> a.structureId().compareToIgnoreCase(b.structureId()))
                .forEach(p -> {
                    String radiusStr = p.customChunkRadiusX() > 0
                            ? " | Radius: " + p.customChunkRadiusX() + (p.preferredShape() == com.eldodoron.scme.core.ArenaShape.RECTANGLE ? "x" + p.customChunkRadiusZ() : "")
                            : " | Auto-Fit";
                    sb.append("  - ").append(p.structureId())
                            .append(" -> ").append(p.friendlyName())
                            .append(" (").append(p.preferredShape().displayName())
                            .append(radiusStr).append(")\n");
                });
        ctx.getSource().sendSuccess(() -> Component.literal(sb.toString().trim()).withStyle(ChatFormatting.AQUA), false);
        return 1;
    }

    private static int reloadConfig(CommandContext<CommandSourceStack> ctx) {
        ArenaDetector.reloadConfigArenas();
        refreshAllPlayers(ctx.getSource());
        ctx.getSource().sendSuccess(() -> Component.literal(
                "[SCME] Reloaded configuration (custom arenas, custom structures & activation mode rules)."
        ).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int addCustomStructure(
            CommandContext<CommandSourceStack> ctx,
            String structureId,
            String shapeStr,
            int radiusX,
            int radiusZ
    ) {
        var shape = com.eldodoron.scme.core.ArenaShape.fromString(shapeStr, com.eldodoron.scme.core.ArenaShape.SQUARE);
        int rx = radiusX > 0 ? Math.max(2, radiusX) : 0;
        int rz;
        if (shape == com.eldodoron.scme.core.ArenaShape.RECTANGLE) {
            rz = radiusZ > 0 ? Math.max(2, radiusZ) : rx;
        } else {
            if (radiusZ > 0 && radiusZ != radiusX) {
                ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                        java.util.Locale.ROOT,
                        "[SCME] Note: %s is symmetric; forcing equal radii (R=%d). Use RECTANGLE for independent X/Z radii.",
                        shape.displayName(), rx
                )).withStyle(ChatFormatting.YELLOW), false);
            }
            rz = rx;
        }

        String friendlyName = StructureArenaProfiles.formatFriendlyName(structureId);
        StructureArenaProfiles.Profile profile = new StructureArenaProfiles.Profile(
                structureId,
                friendlyName,
                shape,
                2,
                10,
                0,
                8,
                10,
                rx,
                rz
        );
        com.eldodoron.scme.config.ConfigPersistenceManager.saveStructureProfile(profile);
        refreshAllPlayers(ctx.getSource());

        String rMsg = rx > 0
                ? (shape == com.eldodoron.scme.core.ArenaShape.RECTANGLE ? " (Radius: " + rx + "x" + rz + ")" : " (Radius: " + rx + ")")
                : " (Auto-Fit BoundingBox)";
        ctx.getSource().sendSuccess(() -> Component.literal(String.format(
                java.util.Locale.ROOT,
                "[SCME] Registered structure '%s' (%s) | Shape: %s%s (Saved to config + JSON backup).",
                structureId, friendlyName, shape.displayName(), rMsg
        )).withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    private static int removeCustomStructure(CommandContext<CommandSourceStack> ctx, String structureId) {
        boolean removed = com.eldodoron.scme.config.ConfigPersistenceManager.removeStructureProfile(structureId);
        refreshAllPlayers(ctx.getSource());
        if (removed) {
            ctx.getSource().sendSuccess(() -> Component.literal(
                    "[SCME] Removed structure profile for '" + structureId + "' (Updated config + JSON backup)."
            ).withStyle(ChatFormatting.YELLOW), false);
        } else {
            ctx.getSource().sendFailure(Component.literal(
                    "[SCME] Structure profile '" + structureId + "' not found."
            ));
        }
        return removed ? 1 : 0;
    }
}
