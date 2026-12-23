package com.eldodoron.scme.core;

import java.util.Locale;

/**
 * Pure, side-effect-free color utilities (hex parsing/formatting and HSB-to-RGB conversion)
 * safe to call from both common/server and client code with zero heap allocations on hot paths.
 */
public final class ArenaColorUtil {

    private ArenaColorUtil() {
    }

    public static int parseColor(String s, int fallback) {
        if (s == null || s.isBlank()) {
            return fallback;
        }
        String clean = s.trim();
        boolean isExplicitHex = clean.startsWith("#") || clean.startsWith("0x") || clean.startsWith("0X");
        if (clean.startsWith("#")) {
            clean = clean.substring(1);
        } else if (clean.startsWith("0x") || clean.startsWith("0X")) {
            clean = clean.substring(2);
        }

        if (isExplicitHex) {
            try {
                return (int) (Long.parseLong(clean, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }

        try {
            return (int) (Long.parseLong(clean) & 0xFFFFFF);
        } catch (NumberFormatException e) {
            try {
                return (int) (Long.parseLong(clean, 16) & 0xFFFFFF);
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
    }

    public static String formatHex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    public static int applyHueShift(int rgb, int hueDegrees) {
        int normalizedDegrees = ((hueDegrees % 360) + 360) % 360;
        if (normalizedDegrees == 0) {
            return rgb;
        }
        int r = (rgb >> 16) & 0xFF;
        int g = (rgb >> 8) & 0xFF;
        int b = rgb & 0xFF;

        float rf = r / 255.0f;
        float gf = g / 255.0f;
        float bf = b / 255.0f;

        float max = Math.max(rf, Math.max(gf, bf));
        float min = Math.min(rf, Math.min(gf, bf));
        float delta = max - min;

        float h = 0.0f;
        float s = max == 0.0f ? 0.0f : delta / max;
        float v = max;

        if (delta > 1e-5f) {
            if (rf >= max) {
                h = (gf - bf) / delta;
            } else if (gf >= max) {
                h = 2.0f + (bf - rf) / delta;
            } else {
                h = 4.0f + (rf - gf) / delta;
            }
            h *= 60.0f;
            if (h < 0.0f) h += 360.0f;
        } else {
            // For achromatic colors (e.g. #FFFFFF), rotating hue shifts starting from red (0°)
            s = 1.0f;
        }

        h = (h + normalizedDegrees) % 360.0f;
        if (h < 0.0f) h += 360.0f;

        return hsbToRgb(h / 360.0f, s, v);
    }

    public static int hsbToRgb(float hue, float saturation, float brightness) {
        int r = 0, g = 0, b = 0;
        if (saturation == 0.0f) {
            r = g = b = (int) (brightness * 255.0f + 0.5f);
        } else {
            float h = (hue - (float) Math.floor(hue)) * 6.0f;
            float f = h - (float) Math.floor(h);
            float p = brightness * (1.0f - saturation);
            float q = brightness * (1.0f - saturation * f);
            float t = brightness * (1.0f - (saturation * (1.0f - f)));
            switch ((int) h) {
                case 0 -> {
                    r = (int) (brightness * 255.0f + 0.5f);
                    g = (int) (t * 255.0f + 0.5f);
                    b = (int) (p * 255.0f + 0.5f);
                }
                case 1 -> {
                    r = (int) (q * 255.0f + 0.5f);
                    g = (int) (brightness * 255.0f + 0.5f);
                    b = (int) (p * 255.0f + 0.5f);
                }
                case 2 -> {
                    r = (int) (p * 255.0f + 0.5f);
                    g = (int) (brightness * 255.0f + 0.5f);
                    b = (int) (t * 255.0f + 0.5f);
                }
                case 3 -> {
                    r = (int) (p * 255.0f + 0.5f);
                    g = (int) (q * 255.0f + 0.5f);
                    b = (int) (brightness * 255.0f + 0.5f);
                }
                case 4 -> {
                    r = (int) (t * 255.0f + 0.5f);
                    g = (int) (p * 255.0f + 0.5f);
                    b = (int) (brightness * 255.0f + 0.5f);
                }
                case 5 -> {
                    r = (int) (brightness * 255.0f + 0.5f);
                    g = (int) (p * 255.0f + 0.5f);
                    b = (int) (q * 255.0f + 0.5f);
                }
            }
        }
        return (r << 16) | (g << 8) | b;
    }
}
