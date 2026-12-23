package com.eldodoron.scme.compat.kubejs;

import com.eldodoron.scme.api.client.ScmeClientApi;
import com.eldodoron.scme.core.ArenaBorderStyle;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.Nullable;

import java.util.Map;

/**
 * Client-side KubeJS global facade exposed as {@code SCMEClient} in {@code client_scripts}.
 */
public final class ScmeKubeClientBindings {

    public static final ScmeKubeClientBindings INSTANCE = new ScmeKubeClientBindings();

    private ScmeKubeClientBindings() {
    }

    public boolean isLocked() {
        return ScmeClientApi.isLocked();
    }

    @Nullable
    public KubeArenaView getActiveArena() {
        return KubeArenaView.wrap(ScmeClientApi.getActiveArenaOrNull());
    }

    public double getDistanceToEdge(double x, double y, double z) {
        return ScmeClientApi.getDistanceToEdge(new Vec3(x, y, z));
    }

    public ArenaBorderStyle getActiveBorderStyle() {
        return ScmeClientApi.getActiveBorderStyle();
    }

    public int getActiveBorderColor() {
        return ScmeClientApi.getActiveBorderColor();
    }

    public float getActiveBorderAlpha() {
        return ScmeClientApi.getActiveBorderAlpha();
    }

    @Nullable
    public String getMetadata(String key) {
        return ScmeClientApi.getMetadata(key).orElse(null);
    }

    public Map<String, String> getAllMetadata() {
        return ScmeClientApi.getAllMetadata();
    }
}
