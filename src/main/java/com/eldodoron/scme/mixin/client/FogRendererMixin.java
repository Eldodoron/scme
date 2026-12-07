package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ArenaDebugRecorder;
import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.client.compat.AtmosphericsCompat;
import com.eldodoron.Scme.client.compat.DistantHorizonsCompat;
import com.eldodoron.Scme.client.fog.ArenaFogRenderer;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaZone;
import com.mojang.blaze3d.shaders.FogShape;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anchors terrain & sky fog to the active {@link ArenaZone}'s outer perimeter and corners,
 * while suppressing boss-bar / Nether spherical camera fog ({@code isFoggy} / {@code shouldCreateWorldFog()})
 * so that render distance is not reduced to 96m within arenas.
 */
@Mixin(value = FogRenderer.class, priority = 1500)
public class FogRendererMixin {

    @Unique
    private static final float[] SCRATCH_FOG_BOUNDS = new float[2];

    /**
     * In Vanilla, {@code isFoggy} is set to {@code true} in the Nether and whenever a Boss Bar
     * sets {@code shouldCreateWorldFog() = true}. When {@code isFoggy} is {@code true}, Vanilla
     * clamps {@code fogStart} to {@code min(renderDistance, 192) * 0.5 * 0.1 = 9.6m} and
     * {@code fogEnd} to {@code 96.0m} with {@link FogShape#SPHERE}.
     * <p>
     * Strictly while locked inside an active {@link ArenaZone} and when {@code expand_fog_and_depth_envelope}
     * is active, we suppress {@code isFoggy} so our {@code RETURN} injection below can anchor
     * fog cleanly to the arena's outer rim. Outside of an active arena, Vanilla and third-party
     * fog remains unaffected.
     */
    @ModifyVariable(
            method = "setupFog",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0,
            require = 0
    )
    private static boolean Scme$suppressClampedSphericalFog(boolean isFoggy) {
        boolean expandFogEnabled = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
        if ((ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) && expandFogEnabled) {
            return false;
        }
        return isFoggy;
    }

    @Inject(method = "setupFog", at = @At("RETURN"))
    private static void Scme$anchorFogToArenaCorners(
            Camera camera,
            FogRenderer.FogMode fogMode,
            float farPlaneDistance,
            boolean isFoggy,
            float partialTick,
            CallbackInfo ci
    ) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        ArenaZone transitionZone = (zone != null) ? zone : (ClientArenaState.isUnlockTransitionActive() ? ClientArenaState.getLastUnlockedZone() : null);
        FogType fluidInCamera = camera.getFluidInCamera();
        Entity entity = camera.getEntity();
        boolean hasBlindnessOrDarkness = entity instanceof LivingEntity living
                && (living.hasEffect(MobEffects.BLINDNESS) || living.hasEffect(MobEffects.DARKNESS));

        boolean expandFogEnabled = !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();

        if (transitionZone != null && expandFogEnabled && fluidInCamera == FogType.NONE && !hasBlindnessOrDarkness) {
            float preStart = RenderSystem.getShaderFogStart();
            float preEnd = RenderSystem.getShaderFogEnd();
            boolean isSky = (fogMode == FogRenderer.FogMode.FOG_SKY);

            Vec3 camPos = camera.getPosition();
            float farEdgeDist = transitionZone.farEdgeDistanceBlocks(camPos.x, camPos.z);
            float farCornerDist = Math.max(farEdgeDist + 32.0F, transitionZone.farCornerDistanceBlocks(camPos.x, camPos.z));

            if (!isSky && AtmosphericsCompat.shouldYieldTerrainFogToAtmospherics()) {
                AtmosphericsCompat.recordFrameState(preStart, preEnd, true);
                ArenaDebugRecorder.recordFogState(
                        false,
                        preStart,
                        preEnd,
                        RenderSystem.getShaderFogShape(),
                        isFoggy,
                        true,
                        farEdgeDist,
                        farCornerDist
                );
                return;
            }

            float fogStart;
            float fogEnd;
            if (isSky) {
                fogStart = 0.0F;
                fogEnd = farCornerDist;
            } else {
                AtmosphericsCompat.recordFrameState(preStart, preEnd, false);
                if (ArenaFogRenderer.shouldSuppressVanillaTerrainFog()) {
                    fogStart = farCornerDist + 32.0F;
                    fogEnd = farCornerDist + 96.0F;
                } else {
                    boolean atmosphericsActive = AtmosphericsCompat.isAtmosphericsActive();
                    AtmosphericsCompat.adaptTerrainFogBounds(
                            preStart,
                            preEnd,
                            farEdgeDist,
                            farCornerDist,
                            atmosphericsActive,
                            SCRATCH_FOG_BOUNDS
                    );
                    fogStart = SCRATCH_FOG_BOUNDS[0];
                    fogEnd = SCRATCH_FOG_BOUNDS[1];
                }
            }

            if (zone == null && ClientArenaState.isUnlockTransitionActive()) {
                float progress = ClientArenaState.getUnlockTransitionProgress(partialTick);
                AtmosphericsCompat.resolveTransitionBaseline(preStart, preEnd, farPlaneDistance, isSky, SCRATCH_FOG_BOUNDS);
                fogStart = Mth.lerp(progress, fogStart, SCRATCH_FOG_BOUNDS[0]);
                fogEnd = Mth.lerp(progress, fogEnd, SCRATCH_FOG_BOUNDS[1]);
            } else if (zone != null && ClientArenaState.isLockTransitionActive()) {
                float progress = ClientArenaState.getLockTransitionProgress(partialTick);
                AtmosphericsCompat.resolveTransitionBaseline(preStart, preEnd, farPlaneDistance, isSky, SCRATCH_FOG_BOUNDS);
                fogStart = Mth.lerp(progress, SCRATCH_FOG_BOUNDS[0], fogStart);
                fogEnd = Mth.lerp(progress, SCRATCH_FOG_BOUNDS[1], fogEnd);
            }

            if (!isSky && DistantHorizonsCompat.shouldPreserveDhDisabledVanillaFog()) {
                DistantHorizonsCompat.resolveArenaTerrainFogBounds(
                        preStart,
                        preEnd,
                        fogStart,
                        fogEnd,
                        true,
                        SCRATCH_FOG_BOUNDS
                );
                fogStart = SCRATCH_FOG_BOUNDS[0];
                fogEnd = SCRATCH_FOG_BOUNDS[1];
            }

            RenderSystem.setShaderFogStart(fogStart);
            RenderSystem.setShaderFogEnd(fogEnd);
            RenderSystem.setShaderFogShape(FogShape.CYLINDER);

            ArenaDebugRecorder.recordFogState(
                    isSky,
                    fogStart,
                    fogEnd,
                    FogShape.CYLINDER,
                    isFoggy,
                    true,
                    farEdgeDist,
                    farCornerDist
            );
        } else {
            float currentStart = RenderSystem.getShaderFogStart();
            float currentEnd = RenderSystem.getShaderFogEnd();
            AtmosphericsCompat.recordFrameState(currentStart, currentEnd, false);
            ArenaDebugRecorder.recordFogState(
                    fogMode == FogRenderer.FogMode.FOG_SKY,
                    currentStart,
                    currentEnd,
                    RenderSystem.getShaderFogShape(),
                    isFoggy,
                    false,
                    -1.0F,
                    -1.0F
            );
        }
    }
}
