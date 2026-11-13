package com.eldodoron.Scme.client.border;

import com.eldodoron.Scme.Scme;
import com.eldodoron.Scme.client.shader.ScmeShaderIntegration;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Custom {@link RenderType} definitions for SCME in-world arena borders and forcefields.
 * Configured with {@code COLOR_WRITE} (depthMask = false) to prevent z-fighting and
 * shaderpack shadow buffer corruption, and {@code NO_CULL} so borders remain visible
 * from both inside and outside the arena.
 */
public abstract class ArenaBorderRenderTypes extends RenderType {

    private static final Map<ResourceLocation, RenderType> CACHED_TYPES = new ConcurrentHashMap<>();
    private static volatile ShaderInstance energyBarrierShader;

    private static final RenderStateShard.ShaderStateShard ENERGY_BARRIER_SHADER_SHARD =
            new RenderStateShard.ShaderStateShard(ArenaBorderRenderTypes::getEnergyBarrierShader);

    public static final ResourceLocation ENERGY_BARRIER_SHADER_ID =
            ResourceLocation.fromNamespaceAndPath("scme", "energy_barrier");

    public static final ResourceLocation WORLD_BORDER_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/misc/forcefield.png");
    public static final ResourceLocation BARRIER_ICONS_TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/item/barrier.png");
    public static final ResourceLocation HEX_SHIELD_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("scme", "textures/environment/hex_shield.png");
    public static final ResourceLocation PLAIN_BARRIER_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("scme", "textures/environment/plain_barrier.png");
    public static final ResourceLocation PILLAR_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("scme", "textures/environment/pillar.png");
    public static final ResourceLocation GROUND_LINE_TEXTURE =
            ResourceLocation.fromNamespaceAndPath("scme", "textures/environment/ground_line.png");

    public ArenaBorderRenderTypes(String name, VertexFormat format, VertexFormat.Mode mode, int bufferSize, boolean affectsCrumbling, boolean sortOnUpload, Runnable setupState, Runnable clearState) {
        super(name, format, mode, bufferSize, affectsCrumbling, sortOnUpload, setupState, clearState);
    }

    public static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            event.registerShader(
                    new ShaderInstance(event.getResourceProvider(), ENERGY_BARRIER_SHADER_ID, DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP),
                    shader -> {
                        energyBarrierShader = shader;
                        ScmeShaderIntegration.applyToShader(shader);
                    }
            );
        } catch (IOException e) {
            Scme.LOGGER.warn("[SCME] Failed to load custom energy_barrier core shader; falling back to vanilla shader", e);
        }
    }

    public static ShaderInstance getRawEnergyBarrierShader() {
        return energyBarrierShader;
    }

    /**
     * Returns the custom {@code scme:energy_barrier} core shader when available and no external
     * Iris/Oculus shaderpack is overriding pipeline programs; otherwise falls back to vanilla's
     * {@code position_color_tex_lightmap} shader for seamless shaderpack compatibility.
     */
    public static ShaderInstance getEnergyBarrierShader() {
        ShaderInstance custom = energyBarrierShader;
        if (custom != null && !ScmeShaderIntegration.isShaderPackInUse()) {
            ScmeShaderIntegration.applyToShader(custom);
            return custom;
        }
        ShaderInstance fallback = GameRenderer.getPositionColorTexLightmapShader();
        ScmeShaderIntegration.applyToShader(fallback);
        return fallback;
    }

    public static RenderType getTranslucentBarrier(ResourceLocation texture) {
        return CACHED_TYPES.computeIfAbsent(texture, ArenaBorderRenderTypes::createBarrierRenderType);
    }

    private static RenderType createBarrierRenderType(ResourceLocation texture) {
        boolean isIcon = BARRIER_ICONS_TEXTURE.equals(texture);
        RenderStateShard.ShaderStateShard shaderShard = isIcon
                ? POSITION_COLOR_TEX_LIGHTMAP_SHADER
                : ENERGY_BARRIER_SHADER_SHARD;
        return create(
                "scme_barrier_" + texture.getPath(),
                DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(shaderShard)
                        .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)
        );
    }
}
