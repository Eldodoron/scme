package com.eldodoron.scme.client.gui;

import com.eldodoron.scme.Scme;
import net.minecraft.client.gui.screens.Screen;
import net.neoforged.fml.ModList;

/**
 * Dispatcher for the Spatial Chunk Management Engine (SCME) in-game Configuration Screen.
 * <p>
 * Automatically delegates to {@link ClothConfigIntegration} when Cloth Config API is installed,
 * or falls back cleanly to {@link NativeFallbackConfigScreen} if Cloth Config is missing.
 */
public final class ScmeConfigScreen {

    private ScmeConfigScreen() {
    }

    public static Screen create(Screen parent) {
        if (isClothConfigLoaded()) {
            try {
                return ClothConfigIntegration.createScreen(parent);
            } catch (Throwable t) {
                Scme.LOGGER.warn("[SCME] Failed to open Cloth Config screen; using native fallback screen", t);
            }
        }
        return new NativeFallbackConfigScreen(parent);
    }

    public static boolean isClothConfigLoaded() {
        try {
            if (ModList.get() != null && (ModList.get().isLoaded("cloth_config") || ModList.get().isLoaded("cloth-config"))) {
                return true;
            }
            Class.forName("me.shedaniel.clothconfig2.api.ConfigBuilder");
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }
}
