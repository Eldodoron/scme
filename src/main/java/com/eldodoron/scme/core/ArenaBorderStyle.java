package com.eldodoron.Scme.core;

import java.util.Locale;

/**
 * Visual presentation style for in-world SCME Arena Borders and Forcefields.
 */
public enum ArenaBorderStyle {
    DEFAULT("default", "Follow Global Setting"),
    WORLD_BORDER("world_border", "World Border (Blue Forcefield)"),
    BARRIER_ICONS("barrier_icons", "Barrier Icons (Red 🚫)"),
    HEX_SHIELD("hex_shield", "Hex Shield (Forcefield Grid)"),
    GROUND_LINE("ground_line", "Ground Line (Perimeter Glow)"),
    PILLARS("pillars", "Pillars (Light Ribbons)"),
    HYBRID("hybrid", "Hybrid (Ground Line + World Border)"),
    OFF("off", "Disabled");

    private final String id;
    private final String displayName;

    ArenaBorderStyle(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static ArenaBorderStyle fromString(String name, ArenaBorderStyle fallback) {
        if (name == null || name.isBlank()) return fallback;
        String clean = name.trim().toLowerCase(Locale.ROOT);
        if (clean.equals("barrier") || clean.equals("world_border") || clean.equals("forcefield") || clean.equals("border")) {
            return WORLD_BORDER;
        }
        if (clean.equals("barrier_icons") || clean.equals("barrier_blocks") || clean.equals("icons")) {
            return BARRIER_ICONS;
        }
        for (ArenaBorderStyle style : values()) {
            if (style.id.equalsIgnoreCase(clean) || style.name().equalsIgnoreCase(clean)) {
                return style;
            }
        }
        return fallback;
    }
}
