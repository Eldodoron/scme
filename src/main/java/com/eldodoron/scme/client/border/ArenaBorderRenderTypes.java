package com.eldodoron.Scme.client.border;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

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

    public static RenderType getTranslucentBarrier(ResourceLocation texture) {
        return CACHED_TYPES.computeIfAbsent(texture, ArenaBorderRenderTypes::createBarrierRenderType);
    }

    private static RenderType createBarrierRenderType(ResourceLocation texture) {
        return create(
                "scme_barrier_" + texture.getPath(),
                DefaultVertexFormat.POSITION_COLOR_TEX_LIGHTMAP,
                VertexFormat.Mode.QUADS,
                1536,
                false,
                true,
                RenderType.CompositeState.builder()
                        .setShaderState(POSITION_COLOR_TEX_LIGHTMAP_SHADER)
                        .setTextureState(new RenderStateShard.TextureStateShard(texture, false, false))
                        .setTransparencyState(TRANSLUCENT_TRANSPARENCY)
                        .setCullState(NO_CULL)
                        .setLightmapState(LIGHTMAP)
                        .setWriteMaskState(COLOR_WRITE)
                        .createCompositeState(false)
        );
    }
}
