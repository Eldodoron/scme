package com.eldodoron.scme.api;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

import java.util.Locale;

/**
 * Controls how an entity-bound arena anchors its spatial center as the bound entity moves.
 */
public enum AnchorMode {
    /**
     * Fixes the arena center at the chunk where the entity was bound (default).
     * Prevents chunk-loading thrashing as bosses walk around their arena.
     */
    FIXED_AT_BIND("fixed_at_bind"),

    /**
     * Re-anchors the arena center if the bound entity moves farther than the configured
     * recenter threshold, subject to cooldown and shrink-policy grace handling.
     */
    RECENTER_ON_THRESHOLD("recenter_on_threshold");

    public static final Codec<AnchorMode> CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                AnchorMode parsed = fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown AnchorMode: " + raw);
            },
            AnchorMode::id
    );

    private final String id;

    AnchorMode(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static AnchorMode fromString(String raw, AnchorMode fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "fixed_at_bind", "fixed" -> FIXED_AT_BIND;
            case "recenter_on_threshold", "recenter" -> RECENTER_ON_THRESHOLD;
            default -> fallback;
        };
    }
}
