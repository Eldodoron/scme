package com.eldodoron.scme.core;

import java.util.Arrays;
import java.util.Locale;

/**
 * Visual presentation style for in-world SCME Arena Borders and Forcefields.
 */
public enum ArenaBorderStyle {
    DEFAULT("default", "Follow Global Setting"),
    WORLD_BORDER("world_border", "World Border (Blue Forcefield)"),
    BARRIER_ICONS("barrier_icons", "Barrier Icons (Red Barrier)"),
    HEX_SHIELD("hex_shield", "Hex Shield (Forcefield Grid)"),
    PLAIN_COLORED_BARRIER("plain_colored_barrier", "Plain Colored Barrier"),
    PILLARS("pillars", "Pillars (Light Ribbons)"),
    HYBRID("hybrid", "Hybrid (Plain Colored Barrier + World Border)"),
    OFF("off", "Disabled");

    private final String id;
    private final String displayName;

    private static final ArenaBorderStyle[] CONCRETE_VALUES = Arrays.stream(values())
            .filter(style -> style != DEFAULT)
            .toArray(ArenaBorderStyle[]::new);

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

    /**
     * Returns all concrete visual styles, excluding {@link #DEFAULT} ("Follow Global Setting").
     * Used for global border style configuration where a concrete style must be selected.
     */
    public static ArenaBorderStyle[] concreteValues() {
        return CONCRETE_VALUES.clone();
    }

    public static ArenaBorderStyle fromString(String name, ArenaBorderStyle fallback) {
        if (name == null || name.isBlank()) return fallback;
        String clean = name.trim().toLowerCase(Locale.ROOT).replace('-', '_').replaceAll("\\s+", "_");
        if (clean.equals("barrier") || clean.equals("world_border") || clean.equals("forcefield") || clean.equals("border")) {
            return WORLD_BORDER;
        }
        if (clean.equals("barrier_icons") || clean.equals("barrier_blocks") || clean.equals("icons")) {
            return BARRIER_ICONS;
        }
        if (clean.equals("plain_colored_barrier") || clean.equals("plain") || clean.equals("solid")
                || clean.equals("ground_line") || clean.equals("groundline")) {
            return PLAIN_COLORED_BARRIER;
        }
        if (clean.equals("off") || clean.equals("disabled") || clean.equals("none")) {
            return OFF;
        }
        for (ArenaBorderStyle style : values()) {
            if (style.id.equalsIgnoreCase(clean) || style.name().equalsIgnoreCase(clean)) {
                return style;
            }
        }
        return fallback;
    }
}
