package com.eldodoron.Scme.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;

/**
 * Handles client-side execution for SCME commands without risking classloading
 * issues on dedicated servers.
 */
public final class ClientCommandHandler {

    private ClientCommandHandler() {
    }

    public static void toggleDebugOverlay() {
        Minecraft.getInstance().execute(() -> {
            boolean enabled = ClientArenaState.toggleDebugOverlayVisible();
            if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(
                        Component.literal("[SCME] Live Telemetry Overlay: " + (enabled ? "ENABLED" : "DISABLED")
                                + " (Also visible in F3 Debug Screen)")
                                .withStyle(enabled ? ChatFormatting.AQUA : ChatFormatting.GRAY),
                        false
                );
            }
        });
    }

    public static void toggleOutline() {
        Minecraft.getInstance().execute(() -> {
            boolean enabled = ClientArenaState.toggleOutlineVisible();
            if (Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(
                        Component.literal("[SCME] 3D Arena Outline: " + (enabled ? "ENABLED" : "DISABLED"))
                                .withStyle(enabled ? ChatFormatting.GREEN : ChatFormatting.GRAY),
                        false
                );
            }
        });
    }

    public static void captureDebugDump() {
        Minecraft.getInstance().execute(() -> {
            Path snapshot = ArenaDebugRecorder.captureSnapshot("COMMAND_DUMP", true);
            if (snapshot != null && Minecraft.getInstance().player != null) {
                Minecraft.getInstance().player.displayClientMessage(
                        Component.literal("[SCME] Captured debug snapshot -> scme_debug/" + snapshot.getFileName())
                                .withStyle(ChatFormatting.GREEN),
                        false
                );
            }
        });
    }
}
