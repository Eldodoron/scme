package com.eldodoron.scme.api;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;

import java.util.Locale;

/**
 * Policy governing how players currently locked to an arena are handled when the arena
 * shrinks or recenters such that they fall outside the new boundary.
 */
public enum ShrinkPolicy {
    /**
     * Teleports / pulls players inward to the nearest safe point inside the updated boundary
     * and keeps them locked to the arena.
     */
    PULL_INWARD("pull_inward"),

    /**
     * Grants a temporary grace boundary covering the player's current position so mid-fight
     * shrinking or boss-teleport recentering never falsely triggers {@link ReleaseReason#EXITED_BOUNDS}.
     */
    GRACE_BOUNDARY("grace_boundary"),

    /**
     * Immediately releases players who fall outside the new exit boundary with
     * {@link ReleaseReason#EXITED_BOUNDS}.
     */
    RELEASE_OUTSIDE("release_outside");

    public static final Codec<ShrinkPolicy> CODEC = Codec.STRING.comapFlatMap(
            raw -> {
                ShrinkPolicy parsed = fromString(raw, null);
                return parsed != null
                        ? DataResult.success(parsed)
                        : DataResult.error(() -> "Unknown ShrinkPolicy: " + raw);
            },
            ShrinkPolicy::id
    );

    private final String id;

    ShrinkPolicy(String id) {
        this.id = id;
    }

    public String id() {
        return id;
    }

    public static ShrinkPolicy fromString(String raw, ShrinkPolicy fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case "pull_inward", "pull", "inward" -> PULL_INWARD;
            case "grace_boundary", "grace" -> GRACE_BOUNDARY;
            case "release_outside", "release" -> RELEASE_OUTSIDE;
            default -> fallback;
        };
    }
}
