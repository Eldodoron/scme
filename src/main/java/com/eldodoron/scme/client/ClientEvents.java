package com.eldodoron.scme.client;

import com.eldodoron.scme.Scme;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaLockManager;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.network.C2SToggleQuickLockPayload;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import java.nio.file.Path;
import java.util.List;

/**
 * Handles Client Keybindings, F3 Debug Screen telemetry, Debug Snapshot hotkeys,
 * and the bottom-left SCME HUD Overlay.
 */
public final class ClientEvents {

    public static final KeyMapping TOGGLE_HUD_KEY = new KeyMapping(
            "key.scme.toggle_hud",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.scme"
    );

    public static final KeyMapping QUICK_LOCK_KEY = new KeyMapping(
            "key.scme.quick_lock",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.scme"
    );

    public static final KeyMapping CAPTURE_SNAPSHOT_KEY = new KeyMapping(
            "key.scme.capture_snapshot",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.scme"
    );

    public static final KeyMapping OPEN_CONFIG_KEY = new KeyMapping(
            "key.scme.open_config",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.scme"
    );

    public static final KeyMapping TOGGLE_OUTLINE_KEY = new KeyMapping(
            "key.scme.toggle_outline",
            KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_UNKNOWN,
            "key.categories.scme"
    );

    private ClientEvents() {
    }

    /**
     * Registers all client-only listeners, keybindings, shaders, and config screens.
     * Kept in ClientEvents so {@link Scme} contains zero direct client-class references on dedicated servers.
     */
    public static void registerClientMod(IEventBus modEventBus, ModContainer modContainer) {
        registerConfigScreen(modContainer);
        modEventBus.addListener(ClientEvents::registerKeyMappings);
        modEventBus.addListener(ClientEvents::registerGuiLayers);
        modEventBus.addListener(com.eldodoron.scme.client.border.ArenaBorderRenderTypes::onRegisterShaders);
        modEventBus.addListener(com.eldodoron.scme.client.fog.ArenaFogRenderer::onRegisterShaders);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientTick);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onDebugText);
        NeoForge.EVENT_BUS.addListener(ClientEvents::onClientLogout);
        NeoForge.EVENT_BUS.addListener(com.eldodoron.scme.client.fog.ArenaFogRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ArenaOutlineRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(com.eldodoron.scme.client.border.ArenaBorderRenderer::onRenderLevelStage);
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.init();
        com.eldodoron.scme.client.compat.AtmosphericsCompat.init();
    }

    public static void registerConfigScreen(ModContainer modContainer) {
        modContainer.registerExtensionPoint(
                net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (container, parent) -> com.eldodoron.scme.client.gui.ScmeConfigScreen.create(parent)
        );
    }

    public static void registerKeyMappings(RegisterKeyMappingsEvent event) {
        event.register(TOGGLE_HUD_KEY);
        event.register(QUICK_LOCK_KEY);
        event.register(CAPTURE_SNAPSHOT_KEY);
        event.register(OPEN_CONFIG_KEY);
        event.register(TOGGLE_OUTLINE_KEY);
    }

    public static void registerGuiLayers(RegisterGuiLayersEvent event) {
        event.registerAbove(
                VanillaGuiLayers.HOTBAR,
                ResourceLocation.fromNamespaceAndPath(Scme.MODID, "arena_hud"),
                ClientEvents::renderArenaHud
        );
    }

    public static void onDebugText(CustomizeGuiOverlayEvent.DebugText event) {
        if (!ClientArenaState.isDeveloperToolsEnabled()) {
            return;
        }
        List<String> left = event.getLeft();
        left.add("");
        left.addAll(ArenaDebugRecorder.buildOverlayLines());
    }

    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientArenaState.clear();
        ClientArenaState.clearDismissedArenas();
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.clearState();
        com.eldodoron.scme.client.compat.AtmosphericsCompat.clearState();
        com.eldodoron.scme.client.fog.ArenaFogRenderer.clearState();
        com.eldodoron.scme.core.StructureArenaProfiles.clearReloadProfiles();
        com.eldodoron.scme.core.ArenaActivationMode.clearReloadModes();
        com.eldodoron.scme.client.gui.ClothConfigIntegration.clearCachedStructureSuggestions();
        cachedHudZone = null;
        cachedHudText = null;
        ArenaDebugRecorder.recordReleaseReason("LOGOUT");
    }

    private static int clientDesyncCheckTicks = 0;

    public static void onClientTick(ClientTickEvent.Post event) {
        ArenaDebugRecorder.onClientTick();
        ClientArenaState.onClientTick();
        com.eldodoron.scme.client.compat.DistantHorizonsCompat.onClientTick();
        com.eldodoron.scme.client.compat.AtmosphericsCompat.onClientTick();
        com.eldodoron.scme.client.shader.ScmeShaderIntegration.onClientTick();

        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        com.eldodoron.scme.client.shader.ScmeShaderIntegration.syncFromClientState(mc.player.getY());

        // Automatic Client-Side Desync Reconciliation Guard
        if (ClientArenaState.isActive()) {
            ArenaZone zone = ClientArenaState.getActiveZone();
            if (zone != null) {
                if (mc.level != null && !mc.level.dimension().location().equals(zone.dimensionId())) {
                    ClientArenaState.clear();
                    ArenaDebugRecorder.recordReleaseReason("DIMENSION_DESYNC");
                } else if (mc.getSingleplayerServer() != null) {
                    clientDesyncCheckTicks++;
                    if (clientDesyncCheckTicks >= 20) {
                        clientDesyncCheckTicks = 0;
                        // Thread-safe check against ConcurrentHashMap (avoid reading non-concurrent PlayerList from client thread)
                        if (mc.getSingleplayerServer().isRunning()
                                && ArenaLockManager.getActiveLock(mc.player.getUUID()) == null) {
                            ClientArenaState.setActiveZone(null);
                            ArenaDebugRecorder.recordReleaseReason("DESYNC_RECONCILED");
                        }
                    }
                } else {
                    if (!zone.shouldStayActive(mc.player.getX(), mc.player.getY(), mc.player.getZ())) {
                        double dist = zone.distanceToCenterBlocks(mc.player.getX(), mc.player.getZ());
                        double maxExit = Math.max(zone.exitRadiusBlocks(), zone.exitRadiusBlocksZ()) + 32.0;
                        if (dist > maxExit) {
                            clientDesyncCheckTicks++;
                            if (clientDesyncCheckTicks >= 40) {
                                clientDesyncCheckTicks = 0;
                                ClientArenaState.setActiveZone(null);
                                ArenaDebugRecorder.recordReleaseReason("OUT_OF_BOUNDS_TIMEOUT");
                            }
                        } else {
                            clientDesyncCheckTicks = 0;
                        }
                    } else {
                        clientDesyncCheckTicks = 0;
                    }
                }
            }
        } else {
            clientDesyncCheckTicks = 0;
            if (mc.level != null && ClientArenaState.isUnlockTransitionActive()) {
                ClientArenaState.clearIfDimensionMismatch(mc.level.dimension().location());
            }
        }

        while (TOGGLE_HUD_KEY.consumeClick()) {
            boolean visible = ClientArenaState.toggleHudVisible();
            mc.player.displayClientMessage(
                    Component.literal("[SCME] HUD Indicator: " + (visible ? "ON" : "OFF"))
                            .withStyle(visible ? ChatFormatting.GREEN : ChatFormatting.GRAY),
                    true
            );
        }

        while (QUICK_LOCK_KEY.consumeClick()) {
            if (mc.getConnection() != null && mc.getConnection().hasChannel(C2SToggleQuickLockPayload.TYPE)) {
                int defaultRadius = mc.options != null ? Math.clamp(mc.options.getEffectiveRenderDistance(), 6, 16) : 12;
                PacketDistributor.sendToServer(new C2SToggleQuickLockPayload(defaultRadius));
            } else {
                mc.player.displayClientMessage(
                        Component.literal("[SCME] Quick-Lock requires SCME installed on the server.")
                                .withStyle(ChatFormatting.YELLOW),
                        true
                );
            }
        }

        while (CAPTURE_SNAPSHOT_KEY.consumeClick()) {
            if (!ClientArenaState.isDeveloperToolsEnabled()) {
                continue;
            }
            Path snapshot = ArenaDebugRecorder.captureSnapshot("KEYBIND_F8", true);
            if (snapshot != null) {
                mc.player.displayClientMessage(
                        Component.literal("[SCME] Captured debug snapshot and screenshot -> scme_debug/" + snapshot.getFileName())
                                .withStyle(ChatFormatting.GREEN),
                        false
                );
            }
        }

        while (TOGGLE_OUTLINE_KEY.consumeClick()) {
            if (!ClientArenaState.isDeveloperToolsEnabled()) {
                continue;
            }
            boolean visible = ClientArenaState.toggleOutlineVisible();
            mc.player.displayClientMessage(
                    Component.literal("[SCME] 3D Arena Outline: " + (visible ? "ON" : "OFF"))
                            .withStyle(visible ? ChatFormatting.GREEN : ChatFormatting.GRAY),
                    true
            );
        }

        while (OPEN_CONFIG_KEY.consumeClick()) {
            mc.setScreen(com.eldodoron.scme.client.gui.ScmeConfigScreen.create(mc.screen));
        }
    }

    private static ArenaZone cachedHudZone = null;
    private static String cachedHudText = null;

    private static String getFormattedHudBadgeText(ArenaZone zone) {
        if (zone == cachedHudZone && cachedHudText != null) {
            return cachedHudText;
        }
        String rText = zone.shape() == com.eldodoron.scme.core.ArenaShape.RECTANGLE
                ? zone.chunkRadius() + "x" + zone.chunkRadiusZ()
                : String.valueOf(zone.chunkRadius());
        String yText = zone.hasBoundedVerticalRange()
                ? String.format(java.util.Locale.ROOT, " | Y:[%d..%d] (Exit < %d or > %d)",
                        zone.minBlockY(), zone.maxBlockY(),
                        zone.minBlockY() - zone.verticalExitBufferBlocks(),
                        zone.maxBlockY() + zone.verticalExitBufferBlocks())
                : "";
        String formatted = String.format(
                java.util.Locale.ROOT,
                "%s [%d, %d] (%s R=%s%s | %d chunks)",
                zone.displayName(),
                zone.centerChunkX(),
                zone.centerChunkZ(),
                zone.shape().displayName(),
                rText,
                yText,
                zone.totalSquareChunks()
        );
        cachedHudZone = zone;
        cachedHudText = formatted;
        return formatted;
    }

    private static void renderArenaHud(GuiGraphics graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.options.hideGui || mc.getDebugOverlay().showDebugScreen()) {
            return;
        }

        Font font = mc.font;
        int guiHeight = graphics.guiHeight();
        int padding = 4;
        int x = 6;
        int bottomY = guiHeight - 6;

        ArenaZone zone = ClientArenaState.getActiveZone();
        boolean showBadge = zone != null
                && ClientArenaState.isHudVisible()
                && ScmeConfig.COMMON_SPEC.isLoaded()
                && ScmeConfig.SHOW_HUD_INDICATOR.get();

        if (showBadge) {
            String text = getFormattedHudBadgeText(zone);

            int textWidth = font.width(text);
            int boxWidth = textWidth + padding * 2;
            int boxHeight = font.lineHeight + padding * 2;
            int y = bottomY - boxHeight;

            graphics.fill(x, y, x + boxWidth, y + boxHeight, 0x9010141F);
            graphics.renderOutline(x, y, boxWidth, boxHeight, 0xFFD4AF37);
            graphics.drawString(font, text, x + padding, y + padding, 0xFFFFD700, true);
            bottomY = y - 4;
        }

        if (ClientArenaState.isDeveloperToolsEnabled() && ClientArenaState.isDebugOverlayVisible()) {
            List<String> lines = ArenaDebugRecorder.buildOverlayLines();
            int maxLineWidth = 0;
            for (String line : lines) {
                maxLineWidth = Math.max(maxLineWidth, font.width(line));
            }
            int lineSpacing = font.lineHeight + 2;
            int panelWidth = maxLineWidth + padding * 2;
            int panelHeight = lines.size() * lineSpacing + padding * 2 - 2;
            int panelY = Math.max(6, bottomY - panelHeight);

            graphics.fill(x, panelY, x + panelWidth, panelY + panelHeight, 0xB80B101B);
            graphics.renderOutline(x, panelY, panelWidth, panelHeight, 0xFF4FC3F7);
            int lineY = panelY + padding;
            for (int i = 0; i < lines.size(); i++) {
                int color = (i == 0) ? 0xFF4FC3F7 : 0xFFE0E6ED;
                graphics.drawString(font, lines.get(i), x + padding, lineY, color, true);
                lineY += lineSpacing;
            }
        }
    }
}
