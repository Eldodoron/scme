package com.eldodoron.Scme.client.border;

import com.eldodoron.Scme.core.ArenaColorUtil;

/**
 * Pure mathematical color utilities for hue shifting, hex conversion, and HSB-to-RGB transformations.
 * Delegates to common {@link ArenaColorUtil} while preserving full backward compatibility.
 */
public final class ArenaBorderColorHelper {

    private ArenaBorderColorHelper() {
    }

    public static int parseColor(String s, int fallback) {
        return ArenaColorUtil.parseColor(s, fallback);
    }

    public static String formatHex(int rgb) {
        return ArenaColorUtil.formatHex(rgb);
    }

    public static int applyHueShift(int rgb, int hueDegrees) {
        return ArenaColorUtil.applyHueShift(rgb, hueDegrees);
    }

    public static int hsbToRgb(float hue, float saturation, float brightness) {
        return ArenaColorUtil.hsbToRgb(hue, saturation, brightness);
    }
}
