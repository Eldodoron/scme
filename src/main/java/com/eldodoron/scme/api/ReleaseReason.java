package com.eldodoron.scme.api;

import java.util.Locale;

/**
 * Typed reason explaining why a player's active SCME arena lock was released.
 */
public enum ReleaseReason {
    EXITED_BOUNDS("EXITED_BOUNDS"),
    BOSS_DEFEATED("BOSS_DEFEATED"),
    MANUAL_RELEASE("MANUAL_RELEASE"),
    DIMENSION_CHANGE("DIMENSION_CHANGE"),
    ARENA_REMOVED("ARENA_REMOVED"),
    DISABLED("DISABLED"),
    DISCONNECTED("DISCONNECTED"),
    UNKNOWN("UNKNOWN");

    private final String wireName;

    ReleaseReason(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }

    public static ReleaseReason fromString(String raw) {
        if (raw == null || raw.isBlank()) {
            return UNKNOWN;
        }
        String normalized = raw.trim().toUpperCase(Locale.ROOT);
        return switch (normalized) {
            case "EXITED_BOUNDS", "OUT_OF_BOUNDS_TIMEOUT" -> EXITED_BOUNDS;
            case "BOSS_DEFEATED" -> BOSS_DEFEATED;
            case "MANUAL_RELEASE", "MANUAL", "DISMISSED" -> MANUAL_RELEASE;
            case "DIMENSION_CHANGE", "DIMENSION", "DIMENSION_DESYNC" -> DIMENSION_CHANGE;
            case "ARENA_REMOVED" -> ARENA_REMOVED;
            case "DISABLED", "MODE_DENIED" -> DISABLED;
            case "DISCONNECTED", "LOGOUT" -> DISCONNECTED;
            default -> UNKNOWN;
        };
    }
}
