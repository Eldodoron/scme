package com.eldodoron.Scme.mixin.client;

import com.eldodoron.Scme.client.ClientArenaState;
import com.eldodoron.Scme.config.ScmeConfig;
import com.eldodoron.Scme.core.ArenaZone;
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
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Redirect;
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

    @Shadow
    public abstract boolean isSectionCompiled(BlockPos pos);

    @Inject(method = "setLevel", at = @At("HEAD"))
    private void Scme$onSetLevel(@Nullable ClientLevel level, CallbackInfo ci) {
        if (level == null) {
            ClientArenaState.clear();
        }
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
            } else {
                Entity.setViewScale(
                        Mth.clamp((double) this.minecraft.options.getEffectiveRenderDistance() / 8.0, 1.0, 2.5) * this.minecraft.options.entityDistanceScaling().get()
                );
            }
        }
    }

    /**
     * Prevents Vanilla's entity loop in {@code renderLevel} from skipping entity rendering
     * (including the player's own 3rd-person F5 character and flying bosses) when standing
     * or flying in an uncompiled/void chunk at the edge of the arena.
     */
    @Redirect(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"
            ),
            require = 0
    )
    private boolean Scme$keepEntitiesVisibleOutsideCompiledChunks(LevelRenderer instance, BlockPos pos) {
        if (ClientArenaState.getActiveZone() != null) {
            return true;
        }
        return this.isSectionCompiled(pos);
    }

    /**
     * Prevents {@link BossHealthOverlay#shouldCreateWorldFog()} (triggered by the Ender Dragon,
     * Wither, or Cataclysm Ignis boss bar) from setting {@code isFoggy = true} inside
     * {@code renderLevel}, and also suppresses Nether dimension {@code isFoggy} while locked
     * to an arena so terrain fog uses our outer-rim envelope instead of collapsing to 96 blocks.
     */
    @Redirect(
            method = "renderLevel",
            at = @At(
                    value = "INVOKE",
                    target = "Lnet/minecraft/client/gui/components/BossHealthOverlay;shouldCreateWorldFog()Z"
            ),
            require = 0
    )
    private boolean Scme$suppressBossCameraFogInArena(BossHealthOverlay bossOverlay) {
        if (ClientArenaState.getActiveZone() != null && isFogEnvelopeEnabled()) {
            return false;
        }
        return bossOverlay.shouldCreateWorldFog();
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
        if (ClientArenaState.getActiveZone() != null && isFogEnvelopeEnabled()) {
            return false;
        }
        return isFoggy;
    }

    private static boolean isFogEnvelopeEnabled() {
        return !ScmeConfig.COMMON_SPEC.isLoaded()
                || ScmeConfig.EXPAND_FOG_AND_DEPTH_ENVELOPE.get();
    }
}
