package com.eldodoron.Scme.mixin.client.iris;

import com.eldodoron.Scme.client.compat.DistantHorizonsCompat;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL20C;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Iris / Distant Horizons compatibility mixin for {@code IrisLodRenderProgram}.
 * <p>
 * Overrides the {@code far} uniform strictly on DH's {@code dh_terrain} / {@code dh_water}
 * shader programs while an arena lock (or exit pushback) keeps LODs visible, preventing
 * shaderpacks from dithering away near LODs inside smaller arenas without altering {@code far}
 * for vanilla, shadow, or composite passes.
 */
@Pseudo
@Mixin(targets = "net.irisshaders.iris.compat.dh.IrisLodRenderProgram", remap = false)
public class IrisLodRenderProgramMixin {

    @Shadow
    private int id;

    @Unique
    private int Scme$farUniformLoc = Integer.MIN_VALUE;

    @Unique
    private boolean Scme$overrodeFar = false;

    @Inject(method = "fillUniformData(Lorg/joml/Matrix4fc;Lorg/joml/Matrix4fc;IF)V", at = @At("RETURN"), require = 0)
    private void Scme$adjustDhShaderFarUniform(CallbackInfo ci) {
        if (this.Scme$farUniformLoc == Integer.MIN_VALUE) {
            this.Scme$farUniformLoc = GL20C.glGetUniformLocation(this.id, "far");
        }
        if (this.Scme$farUniformLoc < 0) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null) {
            return;
        }
        float vanillaFarBlocks = mc.options.getEffectiveRenderDistance() * 16.0F;
        float overrideFar = DistantHorizonsCompat.computeShaderDhFarOverride(vanillaFarBlocks);
        if (overrideFar > 0.0F) {
            GL20C.glUniform1f(this.Scme$farUniformLoc, overrideFar);
            this.Scme$overrodeFar = true;
        } else if (this.Scme$overrodeFar) {
            // Explicitly restore because Iris's FloatUniform caches vanillaFarBlocks in Java.
            GL20C.glUniform1f(this.Scme$farUniformLoc, vanillaFarBlocks);
            this.Scme$overrodeFar = false;
        }
    }
}
