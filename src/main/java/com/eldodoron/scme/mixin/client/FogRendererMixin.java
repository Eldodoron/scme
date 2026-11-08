package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ArenaDebugRecorder;
import com.eldodoron.Scme.client.ClientArenaState;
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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Anchors terrain & sky fog to the active {@link ArenaZone}'s outer perimeter and corners,
 * while suppressing boss-bar / Nether spherical camera fog ({@code isFoggy} / {@code shouldCreateWorldFog()})
 * so that render distance is not reduced to 96m within arenas.
 */
@Mixin(FogRenderer.class)
public class FogRendererMixin {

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
            Vec3 camPos = camera.getPosition();
            float farEdgeDist = transitionZone.farEdgeDistanceBlocks(camPos.x, camPos.z);
            float farCornerDist = Math.max(farEdgeDist + 32.0F, transitionZone.farCornerDistanceBlocks(camPos.x, camPos.z));

            boolean isSky = (fogMode == FogRenderer.FogMode.FOG_SKY);
            float fogStart = isSky ? 0.0F : farEdgeDist;
            float fogEnd = farCornerDist;

            if (zone == null && ClientArenaState.isUnlockTransitionActive()) {
                float progress = ClientArenaState.getUnlockTransitionProgress(partialTick);
                float vanillaEnd = farPlaneDistance;
                float vanillaStart = isSky ? 0.0F : farPlaneDistance * 0.75F;
                fogStart = Mth.lerp(progress, fogStart, vanillaStart);
                fogEnd = Mth.lerp(progress, fogEnd, vanillaEnd);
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
            ArenaDebugRecorder.recordFogState(
                    fogMode == FogRenderer.FogMode.FOG_SKY,
                    RenderSystem.getShaderFogStart(),
                    RenderSystem.getShaderFogEnd(),
                    RenderSystem.getShaderFogShape(),
                    isFoggy,
                    false,
                    -1.0F,
                    -1.0F
            );
        }
    }
}
