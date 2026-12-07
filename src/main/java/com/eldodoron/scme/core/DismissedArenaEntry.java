package com.eldodoron.Scme.core;

import net.minecraft.resources.ResourceLocation;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable identifier and display metadata for a specific arena instance dismissed by a player
 * in a single world save (keyed by dimension + instance {@code zoneId}).
 */
public record DismissedArenaEntry(
        String dimensionId,
        String zoneId,
        String displayName,
        int centerChunkX,
        int centerChunkZ
) {

    public DismissedArenaEntry {
        dimensionId = dimensionId != null ? dimensionId.trim() : "";
        zoneId = zoneId != null ? zoneId.trim() : "";
        displayName = (displayName != null && !displayName.isBlank()) ? displayName.trim() : zoneId;
    }

    public static String instanceKey(ResourceLocation dimensionId, String zoneId) {
        return dimensionId != null ? instanceKey(dimensionId.toString(), zoneId) : "";
    }

    public static String instanceKey(String dimensionId, String zoneId) {
        if (dimensionId == null || dimensionId.isBlank() || zoneId == null || zoneId.isBlank()) {
            return "";
        }
        return dimensionId.trim().toLowerCase(Locale.ROOT) + "|" + zoneId.trim().toLowerCase(Locale.ROOT);
    }

    public String key() {
        return instanceKey(dimensionId, zoneId);
    }

    public int centerBlockX() {
        return centerChunkX * 16 + 8;
    }

    public int centerBlockZ() {
        return centerChunkZ * 16 + 8;
    }

    public String formattedDimensionName() {
        String lower = dimensionId.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "minecraft:overworld" -> "Overworld";
            case "minecraft:the_nether" -> "The Nether";
            case "minecraft:the_end" -> "The End";
            default -> {
                int colon = dimensionId.indexOf(':');
                String path = colon >= 0 && colon + 1 < dimensionId.length()
                        ? dimensionId.substring(colon + 1)
                        : dimensionId;
                if (path.isBlank()) {
                    yield dimensionId;
                }
                String[] parts = path.replace('/', '_').split("_");
                StringBuilder sb = new StringBuilder();
                for (String part : parts) {
                    if (part.isEmpty()) continue;
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(Character.toUpperCase(part.charAt(0)));
                    if (part.length() > 1) {
                        sb.append(part.substring(1).toLowerCase(Locale.ROOT));
                    }
                }
                yield sb.length() > 0 ? sb.toString() : dimensionId;
            }
        };
    }

    public static DismissedArenaEntry fromZone(ArenaZone zone) {
        Objects.requireNonNull(zone, "zone");
        return new DismissedArenaEntry(
                zone.dimensionId().toString(),
                zone.id(),
                zone.displayName(),
                zone.centerChunkX(),
                zone.centerChunkZ()
        );
    }
}
