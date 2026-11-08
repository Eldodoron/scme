package com.eldodoron.Scme.core;

import java.util.Locale;

/**
 * Visual presentation style for in-world SCME Arena Borders and Forcefields.
 */
public enum ArenaBorderStyle {
    DEFAULT("default", "Follow Global Setting"),
    BARRIER("barrier", "Barrier (Minecraft Texture)"),
    HEX_SHIELD("hex_shield", "Hex Shield (Forcefield Grid)"),
    GROUND_LINE("ground_line", "Ground Line (Perimeter Glow)"),
    PILLARS("pillars", "Pillars (Light Ribbons)"),
    HYBRID("hybrid", "Hybrid (Ground Line + Wall)"),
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
        for (ArenaBorderStyle style : values()) {
            if (style.id.equalsIgnoreCase(clean) || style.name().equalsIgnoreCase(clean)) {
                return style;
            }
        }
        return fallback;
    }
}
