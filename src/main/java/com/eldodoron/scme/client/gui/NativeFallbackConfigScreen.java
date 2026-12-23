package com.eldodoron.scme.client.gui;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.config.ConfigPersistenceManager;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaActivationMode;
import com.eldodoron.scme.core.ArenaDetector;
import com.eldodoron.scme.core.ArenaZone;
import com.eldodoron.scme.core.DismissedArenaEntry;
import com.eldodoron.scme.network.C2SDismissedArenaActionPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/**
 * Native fallback configuration screen shown when Cloth Config API is not installed.
 * Provides basic configuration toggles and activation mode controls.
 */
public final class NativeFallbackConfigScreen extends Screen {

    public static final String CLOTH_CONFIG_BANNER_TEXT =
            "Install Cloth Config to unlock the full tabbed graphical menu with live sliders, instant search, and visual boss structure tuning!";

    private final Screen parent;
    private boolean enabled;
    private ArenaActivationMode.Mode globalMode;
    private boolean clearFog;
    private boolean showHudBadge;
    private boolean expandEntityTracking;
    private boolean sendChatNotifications;
    private boolean showTelemetryOverlay;
    private boolean showOutlineOverlay;
    private boolean enableCommands;
    private boolean considerAllStructures;
    private int minHorizontalSpanSum;
    private boolean smoothChunkTransitions;
    private boolean hideDhLods;
    private com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode atmosphericsFogMode;
    private com.eldodoron.scme.core.ArenaBorderStyle borderStyle;
    private double borderAlpha;
    private final ArenaZone activeNonManualZone;
    private final List<DismissedArenaEntry> dismissedEntries;
    private boolean dismissCurrentArena = false;
    private boolean restoreAllDismissed = false;

    public NativeFallbackConfigScreen(Screen parent) {
        super(Component.translatable("config.scme.title"));
        this.parent = parent;
        this.enabled = ArenaDetector.isModEnabled();
        this.globalMode = ArenaActivationMode.getGlobalMode();
        this.clearFog = !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
        this.showHudBadge = ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.SHOW_HUD_INDICATOR.get();
        this.expandEntityTracking = !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.get();
        this.sendChatNotifications = ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.SEND_CHAT_NOTIFICATIONS.get();
        this.showTelemetryOverlay = ClientArenaState.isDebugOverlayVisible();
        this.showOutlineOverlay = ClientArenaState.isOutlineVisible();
        this.enableCommands = ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.ENABLE_COMMANDS.get();
        this.considerAllStructures = ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.CONSIDER_ALL_STRUCTURES.get();
        this.minHorizontalSpanSum = ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.get() : 0;
        this.smoothChunkTransitions = !ScmeConfig.COMMON_SPEC.isLoaded() || ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.get();
        this.hideDhLods = ScmeConfig.COMMON_SPEC.isLoaded() && ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.get();
        this.atmosphericsFogMode = com.eldodoron.scme.client.compat.AtmosphericsCompat.getConfiguredFogMode();
        this.borderStyle = com.eldodoron.scme.core.ArenaBorderStyle.fromString(
                ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.GLOBAL_BORDER_STYLE.get() : "off",
                com.eldodoron.scme.core.ArenaBorderStyle.OFF
        );
        if (this.borderStyle == com.eldodoron.scme.core.ArenaBorderStyle.DEFAULT) {
            this.borderStyle = com.eldodoron.scme.core.ArenaBorderStyle.OFF;
        }
        this.borderAlpha = ScmeConfig.COMMON_SPEC.isLoaded() ? ScmeConfig.GLOBAL_BORDER_ALPHA.get() : 0.8;

        Minecraft mc = Minecraft.getInstance();
        boolean inScmeWorld = mc != null && mc.level != null && mc.player != null
                && mc.getConnection() != null
                && mc.getConnection().hasChannel(C2SDismissedArenaActionPayload.TYPE);
        if (inScmeWorld) {
            ArenaZone active = ClientArenaState.getActiveZone();
            if (active != null
                    && !active.manualLock()
                    && !ClientArenaState.isDismissedLocally(active.dimensionId().toString(), active.id())) {
                this.activeNonManualZone = active;
            } else {
                this.activeNonManualZone = null;
            }
            this.dismissedEntries = ClientArenaState.getDismissedArenas();
        } else {
            this.activeNonManualZone = null;
            this.dismissedEntries = List.of();
        }
    }

    @Override
    protected void init() {
        int centerX = this.width / 2;
        int startY = 52;
        int buttonWidth = 300;
        int halfWidth = 148;
        int buttonHeight = 20;
        int spacing = 21;

        this.addRenderableWidget(CycleButton.onOffBuilder(this.enabled)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.enabled.tooltip")))
                .create(centerX - buttonWidth / 2, startY, buttonWidth, buttonHeight,
                        Component.translatable("config.scme.general.enabled"),
                        (btn, val) -> this.enabled = val));

        this.addRenderableWidget(CycleButton.builder((ArenaActivationMode.Mode m) -> Component.literal(m.displayName()))
                .withValues(List.of(
                        ArenaActivationMode.Mode.BOSS_ONLY,
                        ArenaActivationMode.Mode.ALWAYS_ON_ENTER,
                        ArenaActivationMode.Mode.DISABLED
                ))
                .withInitialValue(this.globalMode)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.activation_mode.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing, buttonWidth, buttonHeight,
                        Component.translatable("config.scme.general.activation_mode"),
                        (btn, val) -> this.globalMode = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.clearFog)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.clear_fog.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 2, halfWidth, buttonHeight,
                        Component.translatable("config.scme.general.clear_fog"),
                        (btn, val) -> this.clearFog = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.showHudBadge)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.show_hud.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 2, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.show_hud"),
                        (btn, val) -> this.showHudBadge = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.expandEntityTracking)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.entity_tracking.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 3, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.entity_tracking"),
                        (btn, val) -> this.expandEntityTracking = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.sendChatNotifications)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.chat_notifications.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 3, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.chat_notifications"),
                        (btn, val) -> this.sendChatNotifications = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.showTelemetryOverlay)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.telemetry_overlay.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 4, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.telemetry_overlay"),
                        (btn, val) -> this.showTelemetryOverlay = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.showOutlineOverlay)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.outline_overlay.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 4, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.outline_overlay"),
                        (btn, val) -> this.showOutlineOverlay = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.enableCommands)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.debug.enable_commands.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 5, halfWidth, buttonHeight,
                        Component.translatable("config.scme.debug.enable_commands"),
                        (btn, val) -> this.enableCommands = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.considerAllStructures)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.consider_all_structures.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 5, halfWidth, buttonHeight,
                        Component.translatable("config.scme.general.consider_all_structures.short"),
                        (btn, val) -> this.considerAllStructures = val));

        java.util.List<Integer> spanValues = new java.util.ArrayList<>(java.util.List.of(0, 32, 50, 75, 100, 125, 150, 200));
        if (!spanValues.contains(this.minHorizontalSpanSum)) {
            spanValues.add(this.minHorizontalSpanSum);
            java.util.Collections.sort(spanValues);
        }
        this.addRenderableWidget(CycleButton.builder((Integer val) -> val == 0
                        ? Component.translatable("config.scme.general.min_horizontal_span_sum.disabled_short")
                        : Component.literal(val + "m (X+Z)"))
                .withValues(spanValues)
                .withInitialValue(this.minHorizontalSpanSum)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.min_horizontal_span_sum.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 6, halfWidth, buttonHeight,
                        Component.translatable("config.scme.general.min_horizontal_span_sum.short"),
                        (btn, val) -> this.minHorizontalSpanSum = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.smoothChunkTransitions)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.general.smooth_chunk_transitions.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 6, halfWidth, buttonHeight,
                        Component.translatable("config.scme.general.smooth_chunk_transitions.short"),
                        (btn, val) -> this.smoothChunkTransitions = val));

        this.addRenderableWidget(CycleButton.builder((com.eldodoron.scme.core.ArenaBorderStyle s) -> Component.literal(s.displayName()))
                .withValues(com.eldodoron.scme.core.ArenaBorderStyle.concreteValues())
                .withInitialValue(this.borderStyle == com.eldodoron.scme.core.ArenaBorderStyle.DEFAULT ? com.eldodoron.scme.core.ArenaBorderStyle.OFF : this.borderStyle)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.borders.global_style.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 7, halfWidth, buttonHeight,
                        Component.translatable("config.scme.borders.global_style.short"),
                        (btn, val) -> this.borderStyle = val));

        this.addRenderableWidget(CycleButton.builder((Double val) -> Component.literal((int) Math.round(val * 100) + "%"))
                .withValues(List.of(0.2, 0.4, 0.6, 0.8, 1.0))
                .withInitialValue(Math.clamp(Math.round(this.borderAlpha * 5.0) / 5.0, 0.2, 1.0))
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.borders.global_alpha.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 7, halfWidth, buttonHeight,
                        Component.translatable("config.scme.borders.global_alpha"),
                        (btn, val) -> this.borderAlpha = val));

        this.addRenderableWidget(CycleButton.onOffBuilder(this.hideDhLods)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.fog.hide_dh_lods.tooltip")))
                .create(centerX - buttonWidth / 2, startY + spacing * 8, halfWidth, buttonHeight,
                        Component.translatable("config.scme.fog.hide_dh_lods.short"),
                        (btn, val) -> this.hideDhLods = val));

        this.addRenderableWidget(CycleButton.builder((com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode m) -> Component.literal(m.displayName()))
                .withValues(com.eldodoron.scme.client.compat.AtmosphericsCompat.FogMode.values())
                .withInitialValue(this.atmosphericsFogMode)
                .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.fog.atmospherics_mode.tooltip")))
                .create(centerX - buttonWidth / 2 + halfWidth + 4, startY + spacing * 8, halfWidth, buttonHeight,
                        Component.translatable("config.scme.fog.atmospherics_mode.short"),
                        (btn, val) -> this.atmosphericsFogMode = val));

        int row9Y = startY + spacing * 9;
        boolean hasDismissCurrent = this.activeNonManualZone != null;
        boolean hasRestoreList = !this.dismissedEntries.isEmpty();
        if ((hasDismissCurrent || hasRestoreList) && row9Y + buttonHeight < this.height - 32) {
            if (hasDismissCurrent && hasRestoreList) {
                this.addRenderableWidget(CycleButton.onOffBuilder(this.dismissCurrentArena)
                        .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.world_arenas.dismiss_current.tooltip")))
                        .create(centerX - buttonWidth / 2, row9Y, halfWidth, buttonHeight,
                                Component.literal("Dismiss Current"),
                                (btn, val) -> this.dismissCurrentArena = val));

                this.addRenderableWidget(CycleButton.onOffBuilder(this.restoreAllDismissed)
                        .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.world_arenas.dismissed_entry.tooltip")))
                        .create(centerX - buttonWidth / 2 + halfWidth + 4, row9Y, halfWidth, buttonHeight,
                                Component.literal("Restore Dismissed (" + this.dismissedEntries.size() + ")"),
                                (btn, val) -> this.restoreAllDismissed = val));
            } else if (hasDismissCurrent) {
                int bx = this.activeNonManualZone.centerChunkX() * 16 + 8;
                int bz = this.activeNonManualZone.centerChunkZ() * 16 + 8;
                this.addRenderableWidget(CycleButton.onOffBuilder(this.dismissCurrentArena)
                        .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.world_arenas.dismiss_current.tooltip")))
                        .create(centerX - buttonWidth / 2, row9Y, buttonWidth, buttonHeight,
                                Component.translatable("config.scme.world_arenas.dismiss_current",
                                        this.activeNonManualZone.displayName(), bx, bz),
                                (btn, val) -> this.dismissCurrentArena = val));
            } else {
                this.addRenderableWidget(CycleButton.onOffBuilder(this.restoreAllDismissed)
                        .withTooltip(val -> Tooltip.create(Component.translatable("config.scme.world_arenas.dismissed_entry.tooltip")))
                        .create(centerX - buttonWidth / 2, row9Y, buttonWidth, buttonHeight,
                                Component.literal("Restore Dismissed Arenas (" + this.dismissedEntries.size() + ")"),
                                (btn, val) -> this.restoreAllDismissed = val));
            }
        }

        int bottomY = this.height - 28;
        this.addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, btn -> this.onClose())
                .bounds(centerX - 142, bottomY, 138, 20)
                .build());

        this.addRenderableWidget(Button.builder(Component.translatable("config.scme.save_and_quit"), btn -> {
                    this.saveChanges();
                    this.onClose();
                })
                .bounds(centerX + 4, bottomY, 138, 20)
                .build());
    }

    private void saveChanges() {
        ConfigPersistenceManager.runBatched(() -> {
            ClientArenaState.setHudVisible(this.showHudBadge);
            ClientArenaState.setDebugOverlayVisible(this.showTelemetryOverlay);
            ClientArenaState.setOutlineVisible(this.showOutlineOverlay);
            ConfigPersistenceManager.saveGlobalMode(this.globalMode);

            if (ScmeConfig.COMMON_SPEC.isLoaded()) {
                ScmeConfig.ENABLED.set(this.enabled);
                ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.set(this.clearFog);
                ScmeConfig.SHOW_HUD_INDICATOR.set(this.showHudBadge);
                ScmeConfig.EXPAND_ENTITY_TRACKING_IN_ARENA.set(this.expandEntityTracking);
                ScmeConfig.SEND_CHAT_NOTIFICATIONS.set(this.sendChatNotifications);
                ScmeConfig.ENABLE_COMMANDS.set(this.enableCommands);
                ScmeConfig.CONSIDER_ALL_STRUCTURES.set(this.considerAllStructures);
                ScmeConfig.BOSS_STRUCTURE_MIN_HORIZONTAL_SPAN_SUM.set(this.minHorizontalSpanSum);
                ScmeConfig.SMOOTH_CHUNK_TRANSITIONS.set(this.smoothChunkTransitions);
                ScmeConfig.HIDE_DISTANT_HORIZONS_LODS_IN_ARENA.set(this.hideDhLods);
                ScmeConfig.ATMOSPHERICS_FOG_MODE.set(this.atmosphericsFogMode.id());
                ScmeConfig.GLOBAL_BORDER_STYLE.set(this.borderStyle.id());
                ScmeConfig.GLOBAL_BORDER_ALPHA.set(this.borderAlpha);
                ConfigPersistenceManager.markTomlDirty();
            }
        });

        com.eldodoron.scme.client.compat.DistantHorizonsCompat.syncState();

        if (this.dismissCurrentArena && this.activeNonManualZone != null) {
            ClientArenaState.addDismissedArenaLocal(DismissedArenaEntry.fromZone(this.activeNonManualZone));
            PacketDistributor.sendToServer(C2SDismissedArenaActionPayload.dismiss(this.activeNonManualZone));
        }
        if (this.restoreAllDismissed && !this.dismissedEntries.isEmpty()) {
            for (DismissedArenaEntry entry : this.dismissedEntries) {
                ClientArenaState.removeDismissedArenaLocal(entry.dimensionId(), entry.zoneId());
                PacketDistributor.sendToServer(
                        C2SDismissedArenaActionPayload.restore(entry.dimensionId(), entry.zoneId()));
            }
        }

        ArenaDetector.reloadConfigArenas();
        refreshLocalServerPlayers();
    }

    private static void refreshLocalServerPlayers() {
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getSingleplayerServer() != null) {
            mc.getSingleplayerServer().execute(() -> {
                for (ServerPlayer player : mc.getSingleplayerServer().getPlayerList().getPlayers()) {
                    player.serverLevel().getChunkSource().chunkMap.move(player);
                }
                com.eldodoron.scme.command.ArenaLockCommand.refreshCommandTreeForAll(mc.getSingleplayerServer());
            });
        }
        if (mc != null && mc.levelRenderer != null) {
            mc.levelRenderer.needsUpdate();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);

        graphics.drawCenteredString(this.font, this.title, this.width / 2, 12, 0xFFFFD700);

        int bannerWidth = Math.min(this.width - 24, 460);
        int bannerX = (this.width - bannerWidth) / 2;
        int bannerY = 26;
        int bannerHeight = 24;
        graphics.fill(bannerX, bannerY, bannerX + bannerWidth, bannerY + bannerHeight, 0xCC1C1808);
        graphics.renderOutline(bannerX, bannerY, bannerWidth, bannerHeight, 0xFFFFAA00);

        Component bannerComp = Component.literal(CLOTH_CONFIG_BANNER_TEXT).withStyle(ChatFormatting.GOLD);
        var wrapped = this.font.split(bannerComp, bannerWidth - 12);
        int textY = bannerY + (bannerHeight - wrapped.size() * this.font.lineHeight) / 2;
        for (var line : wrapped) {
            graphics.drawCenteredString(this.font, line, this.width / 2, textY, 0xFFFFD700);
            textY += this.font.lineHeight;
        }
    }

    @Override
    public void onClose() {
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}
