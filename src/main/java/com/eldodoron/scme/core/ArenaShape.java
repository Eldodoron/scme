package com.eldodoron.scme.core;

import java.util.Locale;

/**
 * Defines the geometric chunk-loading footprint of an {@link ArenaZone}.
 */
public enum ArenaShape {
    /**
     * Standard Euclidean circular chunk radius around the arena center.
     * Ideal for circular islands and round colosseums (e.g. Main End Island, Chaos Islands, Burning Arena).
     */
    CIRCLE("circle", "Circle"),

    /**
     * Square Chebyshev footprint: (2R + 1) x (2R + 1) chunks.
     * Ideal for square structures (e.g. Cursed Pyramid, Soul Black Smith, Frosted Prison, Ruined Citadel).
     */
    SQUARE("square", "Square"),

    /**
     * 45-degree rotated square (Manhattan / L1 distance: |dx| + |dz| <= R).
     * Reaches full cardinal N/S/E/W distance while loading ~50% fewer corner chunks.
     */
    DIAMOND("diamond", "Diamond"),

    /**
     * Free resizable rectangular footprint with independent X and Z chunk radii: (2Rx + 1) x (2Rz + 1).
     * Ideal for elongated rectangular structures (e.g. Acropolis, Sunken City, Ancient Factory).
     */
    RECTANGLE("rectangle", "Rectangle");

    private final String id;
    private final String displayName;

    ArenaShape(String id, String displayName) {
        this.id = id;
        this.displayName = displayName;
    }

    public String id() {
        return id;
    }

    public String displayName() {
        return displayName;
    }

    public static ArenaShape fromString(String raw, ArenaShape fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String clean = raw.trim().toLowerCase(Locale.ROOT).replace('-', '_').replaceAll("\\s+", "_");
        return switch (clean) {
            case "circle", "round", "cylinder" -> CIRCLE;
            case "square", "box", "cube" -> SQUARE;
            case "diamond", "rhombus", "manhattan" -> DIAMOND;
            case "rectangle", "rect", "freesquare", "free_square" -> RECTANGLE;
            default -> fallback;
        };
    }
}
