package com.eldodoron.scme.mixin.client;

import com.eldodoron.scme.client.ClientArenaState;
import com.eldodoron.scme.config.ScmeConfig;
import com.eldodoron.scme.core.ArenaZone;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.BossHealthOverlay;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import javax.annotation.Nullable;

/**
 * Ensures entity view scale covers the full arena diameter while locked, prevents
 * boss-fight {@code shouldCreateWorldFog()} from disabling {@code renderEndSky} or
 * collapsing fog around the camera, prevents the player character and entities from
 * turning invisible when outside compiled chunks, and clears client arena state on unload.
 */
@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {

    @Shadow
    @Final
    private Minecraft minecraft;

    @Unique
    private boolean Scme$expandedViewScale = false;

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void Scme$onSetLevel(@Nullable ClientLevel level, CallbackInfo ci) {
        ClientArenaState.clearIfDimensionMismatch(level != null ? level.dimension().location() : null);
    }

    @Inject(method = "setupRender", at = @At("RETURN"))
    private void Scme$expandEntityViewScaleInArena(CallbackInfo ci) {
        ArenaZone zone = ClientArenaState.getActiveZone();
        if (this.minecraft.options != null) {
            if (zone != null) {
                int diameterChunks = zone.chunkTrackingRadius() * 2 + 2;
                int effectiveChunks = Math.max(this.minecraft.options.getEffectiveRenderDistance(), diameterChunks);
                Entity.setViewScale(
                        Mth.clamp((double) effectiveChunks / 8.0, 1.0, 2.5) * this.minecraft.options.entityDistanceScaling().get()
                );
                this.Scme$expandedViewScale = true;
            } else if (this.Scme$expandedViewScale) {
                // Restore vanilla view scale once on unlock; never overwrite third-party entity-distance mods outside arenas
                Entity.setViewScale(
                        Mth.clamp((double) this.minecraft.options.getEffectiveRenderDistance() / 8.0, 1.0, 2.5) * this.minecraft.options.entityDistanceScaling().get()
                );
                this.Scme$expandedViewScale = false;
            }
        }
    }

    /**
     * Prevents Vanilla's entity loop in {@code renderLevel} from skipping entity rendering
     * (including the player's own 3rd-person F5 character and flying bosses) when standing
     * or flying in an uncompiled/void chunk at the edge of the arena.
     */
    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"
            ),
            require = 0
    )
    private boolean Scme$keepEntitiesVisibleOutsideCompiledChunks(LevelRenderer instance, BlockPos pos, Operation<Boolean> original) {
        if (ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) {
            return true;
        }
        return original.call(instance, pos);
    }

    /**
     * Prevents {@link BossHealthOverlay#shouldCreateWorldFog()} (triggered by the Ender Dragon,
     * Wither, or Cataclysm Ignis boss bar) from setting {@code isFoggy = true} inside
     * {@code renderLevel}, and also suppresses Nether dimension {@code isFoggy} while locked
     * to an arena so terrain fog uses our outer-rim envelope instead of collapsing to 96 blocks.
     */
    @WrapOperation(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;shouldCreateWorldFog()Z"
            ),
            require = 0
    )
    private boolean Scme$suppressBossCameraFogInArena(BossHealthOverlay bossOverlay, Operation<Boolean> original) {
        if ((ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) && isFogEnvelopeEnabled()) {
            return false;
        }
        return original.call(bossOverlay);
    }

    /**
     * Ensures {@code isFoggy} is false inside an active arena so that {@code renderEndSky} is not skipped.
     */
    @ModifyVariable(
            method = "renderSky",
            at = @At("HEAD"),
            argsOnly = true,
            ordinal = 0,
            require = 0
    )
    private boolean Scme$keepSkyVisibleInArena(boolean isFoggy) {
        if ((ClientArenaState.getActiveZone() != null || ClientArenaState.isUnlockTransitionActive()) && isFogEnvelopeEnabled()) {
            return false;
        }
        return isFoggy;
    }

    @Unique
    private static boolean isFogEnvelopeEnabled() {
        return !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
    }
}
