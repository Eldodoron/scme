package com.eldodoron.scme.client;

import com.eldodoron.scme.api.ArenaView;
import com.eldodoron.scme.client.border.ArenaBorderRenderer;
import com.eldodoron.scme.core.ArenaBorderStyle;
import com.eldodoron.scme.core.ArenaZone;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Optional;

/**
 * Internal client-side bridge backing {@link com.eldodoron.scme.api.client.ScmeClientApi}.
 * Isolated in {@code com.eldodoron.scme.client} so dedicated servers never classload client classes.
 */
public final class ClientApiBridge {

    private ClientApiBridge() {
    }

    public static boolean isLocked() {
        return ClientArenaState.isActive();
    }

    @Nullable
    public static ArenaView getActiveArenaOrNull() {
        return ClientArenaState.getActiveZone();
    }

    public static double getDistanceToEdge(Vec3 pos) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null || pos == null) {
            return Double.POSITIVE_INFINITY;
        }
        return zone.distanceToExitEdgeBlocks(pos.x, pos.y, pos.z);
    }

    public static ArenaBorderStyle getActiveBorderStyle() {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null) {
            return ArenaBorderStyle.OFF;
        }
        return ArenaBorderRenderer.resolveEffectiveBorderStyle(zone);
    }

    public static int getActiveBorderColor() {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null || ArenaBorderRenderer.resolveEffectiveBorderStyle(zone) == ArenaBorderStyle.OFF) {
            return 0;
        }
        return ArenaBorderRenderer.resolveEffectiveBorderColor(zone);
    }

    public static float getActiveBorderAlpha() {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null || ArenaBorderRenderer.resolveEffectiveBorderStyle(zone) == ArenaBorderStyle.OFF) {
            return 0.0f;
        }
        return ArenaBorderRenderer.resolveEffectiveBorderAlpha(zone);
    }

    public static Optional<String> getMetadata(String key) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null || key == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(zone.getMetadataValue(key));
    }

    public static Map<String, String> getAllMetadata() {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (zone == null) {
            return Map.of();
        }
        return zone.getMetadata();
    }
}
