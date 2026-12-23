package com.eldodoron.scme.core;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tracks per-(player, instanceId) {@code PreEnter} vetoes (short cooldowns and
 * {@code cancelUntilExit} flags), plus temporary {@link com.eldodoron.scme.api.ShrinkPolicy#GRACE_BOUNDARY}
 * retention grace windows and {@link com.eldodoron.scme.api.ShrinkPolicy#PULL_INWARD} safe-point math.
 */
public final class ArenaVetoTracker {

    /** Default grace window duration (5 seconds = 100 ticks) when an arena shrinks or recenters. */
    public static final long DEFAULT_SHRINK_GRACE_TICKS = 100L;

    public record VetoKey(UUID playerUuid, String instanceId) {}

    private record UntilExitVeto(ArenaZone zoneSnapshot) {}

    private record GraceBoundary(ArenaZone previousZone, long expiryTick) {}

    private static final Map<VetoKey, Long> COOLDOWN_UNTIL_TICK = new ConcurrentHashMap<>();
    private static final Map<VetoKey, UntilExitVeto> UNTIL_EXIT_VETOES = new ConcurrentHashMap<>();
    private static final Map<VetoKey, GraceBoundary> SHRINK_GRACE_BOUNDARIES = new ConcurrentHashMap<>();

    private ArenaVetoTracker() {
    }

    // ---- PreEnter Cooldown & CancelUntilExit ----

    public static void recordCooldown(UUID playerUuid, String instanceId, long currentTick, int cooldownTicks) {
        if (playerUuid == null || instanceId == null) {
            return;
        }
        int safeTicks = Math.max(1, cooldownTicks);
        VetoKey key = new VetoKey(playerUuid, instanceId);
        UNTIL_EXIT_VETOES.remove(key);
        COOLDOWN_UNTIL_TICK.put(key, currentTick + safeTicks);
    }

    public static void recordCancelUntilExit(UUID playerUuid, ArenaZone candidateZone) {
        if (playerUuid == null || candidateZone == null) {
            return;
        }
        VetoKey key = new VetoKey(playerUuid, candidateZone.id());
        COOLDOWN_UNTIL_TICK.remove(key);
        UNTIL_EXIT_VETOES.put(key, new UntilExitVeto(candidateZone));
    }

    /**
     * Checks whether a {@code PreEnter} veto currently suppresses locking {@code playerUuid}
     * into {@code candidateZone} at {@code (currentDim, px, py, pz)} on {@code currentTick}.
     * Automatically clears expired cooldowns and clears {@code cancelUntilExit} once the player
     * exits the vetoed arena's exit boundary or switches dimension.
     */
    public static boolean isEntryVetoed(
            UUID playerUuid,
            ArenaZone candidateZone,
            ResourceLocation currentDim,
            double px,
            double py,
            double pz,
            long currentTick
    ) {
        if (playerUuid == null || candidateZone == null) {
            return false;
        }
        VetoKey key = new VetoKey(playerUuid, candidateZone.id());

        Long cooldownExpiry = COOLDOWN_UNTIL_TICK.get(key);
        if (cooldownExpiry != null) {
            if (currentTick < cooldownExpiry) {
                return true;
            }
            COOLDOWN_UNTIL_TICK.remove(key, cooldownExpiry);
        }

        UntilExitVeto untilExit = UNTIL_EXIT_VETOES.get(key);
        if (untilExit != null) {
            ArenaZone vetoZone = untilExit.zoneSnapshot();
            if (currentDim != null
                    && vetoZone.dimensionId().equals(currentDim)
                    && vetoZone.shouldStayActive(px, py, pz)) {
                return true;
            }
            UNTIL_EXIT_VETOES.remove(key, untilExit);
        }

        return false;
    }

    /**
     * Updates any active {@code cancelUntilExit} vetoes for {@code playerUuid}: removes those
     * whose bounds or dimension the player has now left, allowing future re-entry.
     */
    public static void pruneExitedVetoes(
            UUID playerUuid,
            @Nullable ResourceLocation currentDim,
            double px,
            double py,
            double pz
    ) {
        if (playerUuid == null || UNTIL_EXIT_VETOES.isEmpty()) {
            return;
        }
        UNTIL_EXIT_VETOES.entrySet().removeIf(entry -> {
            if (!entry.getKey().playerUuid().equals(playerUuid)) {
                return false;
            }
            ArenaZone z = entry.getValue().zoneSnapshot();
            return currentDim == null || !z.dimensionId().equals(currentDim) || !z.shouldStayActive(px, py, pz);
        });
    }

    // ---- ShrinkPolicy.GRACE_BOUNDARY ----

    public static void grantShrinkGrace(
            UUID playerUuid,
            String instanceId,
            ArenaZone previousZone,
            long currentTick,
            long durationTicks
    ) {
        if (playerUuid == null || instanceId == null || previousZone == null) {
            return;
        }
        long dur = Math.max(1L, durationTicks);
        SHRINK_GRACE_BOUNDARIES.put(
                new VetoKey(playerUuid, instanceId),
                new GraceBoundary(previousZone, currentTick + dur)
        );
    }

    public static void clearShrinkGrace(UUID playerUuid, String instanceId) {
        if (playerUuid == null || instanceId == null) {
            return;
        }
        SHRINK_GRACE_BOUNDARIES.remove(new VetoKey(playerUuid, instanceId));
    }

    /**
     * Checks whether {@code (px, py, pz)} should be retained inside {@code currentZone} taking into
     * account any active {@code GRACE_BOUNDARY} window from a recent shrink or recenter.
     * Clears the grace window automatically once the player enters {@code currentZone}'s own bounds
     * or once the window expires.
     */
    public static boolean shouldStayActiveWithGrace(
            UUID playerUuid,
            ArenaZone currentZone,
            double px,
            double py,
            double pz,
            long currentTick
    ) {
        if (currentZone == null) {
            return false;
        }
        if (currentZone.shouldStayActive(px, py, pz)) {
            if (playerUuid != null) {
                SHRINK_GRACE_BOUNDARIES.remove(new VetoKey(playerUuid, currentZone.id()));
            }
            return true;
        }
        if (playerUuid == null) {
            return false;
        }
        VetoKey key = new VetoKey(playerUuid, currentZone.id());
        GraceBoundary grace = SHRINK_GRACE_BOUNDARIES.get(key);
        if (grace == null) {
            return false;
        }
        if (currentTick > grace.expiryTick()) {
            SHRINK_GRACE_BOUNDARIES.remove(key, grace);
            return false;
        }
        return grace.previousZone().shouldStayActive(px, py, pz);
    }

    // ---- ShrinkPolicy.PULL_INWARD ----

    /**
     * Computes the nearest safe position strictly inside {@code targetZone}'s enter boundary
     * (inset by 2 blocks from the edge) so a player pulled inward stays comfortably locked.
     */
    public static Vec3 computePullInwardPosition(ArenaZone targetZone, double px, double py, double pz) {
        double cx = targetZone.centerBlockX();
        double cz = targetZone.centerBlockZ();
        double safeRx = Math.max(4.0, targetZone.enterRadiusBlocks() - 2.0);
        double safeRz = Math.max(4.0, targetZone.enterRadiusBlocksZ() - 2.0);

        double dx = px - cx;
        double dz = pz - cz;
        double newX = px;
        double newZ = pz;

        switch (targetZone.shape()) {
            case CIRCLE -> {
                double dist = Math.hypot(dx, dz);
                if (dist > safeRx && dist > 1e-6) {
                    double scale = safeRx / dist;
                    newX = cx + dx * scale;
                    newZ = cz + dz * scale;
                }
            }
            case SQUARE -> {
                newX = Math.clamp(px, cx - safeRx, cx + safeRx);
                newZ = Math.clamp(pz, cz - safeRx, cz + safeRx);
            }
            case RECTANGLE -> {
                newX = Math.clamp(px, cx - safeRx, cx + safeRx);
                newZ = Math.clamp(pz, cz - safeRz, cz + safeRz);
            }
            case DIAMOND -> {
                double l1 = Math.abs(dx) + Math.abs(dz);
                if (l1 > safeRx && l1 > 1e-6) {
                    double scale = safeRx / l1;
                    newX = cx + dx * scale;
                    newZ = cz + dz * scale;
                }
            }
        }

        double newY = py;
        if (targetZone.hasBoundedVerticalRange()) {
            double minSafeY = targetZone.minBlockY() + 1.0;
            double maxSafeY = Math.max(minSafeY, targetZone.maxBlockY() - 2.0);
            newY = Math.clamp(py, minSafeY, maxSafeY);
        }

        return new Vec3(newX, newY, newZ);
    }

    public static void clearPlayer(UUID playerUuid) {
        if (playerUuid == null) {
            return;
        }
        COOLDOWN_UNTIL_TICK.keySet().removeIf(k -> k.playerUuid().equals(playerUuid));
        UNTIL_EXIT_VETOES.keySet().removeIf(k -> k.playerUuid().equals(playerUuid));
        SHRINK_GRACE_BOUNDARIES.keySet().removeIf(k -> k.playerUuid().equals(playerUuid));
    }

    public static void clearInstance(String instanceId) {
        if (instanceId == null) {
            return;
        }
        COOLDOWN_UNTIL_TICK.keySet().removeIf(k -> k.instanceId().equals(instanceId));
        UNTIL_EXIT_VETOES.keySet().removeIf(k -> k.instanceId().equals(instanceId));
        SHRINK_GRACE_BOUNDARIES.keySet().removeIf(k -> k.instanceId().equals(instanceId));
    }

    public static void clearAll() {
        COOLDOWN_UNTIL_TICK.clear();
        UNTIL_EXIT_VETOES.clear();
        SHRINK_GRACE_BOUNDARIES.clear();
    }
}
