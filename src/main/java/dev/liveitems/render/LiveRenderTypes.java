package dev.liveitems.render;

import java.util.function.BiFunction;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.Util;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;

/**
 * The vanilla entity render types with triangles instead of quads. Keeping the vanilla shaders and vertex format is what
 * lets shader packs light these models like any other entity.
 */
final class LiveRenderTypes extends RenderStateShard {
    private static final BiFunction<ResourceLocation, Boolean, RenderType> TYPES = Util.memoize((texture, blend) -> {
        RenderType.CompositeState state = RenderType.CompositeState.builder()
                .setShaderState(blend ? RENDERTYPE_ENTITY_TRANSLUCENT_SHADER : RENDERTYPE_ENTITY_CUTOUT_NO_CULL_SHADER)
                .setTextureState(new TextureStateShard(texture, false, false))
                .setTransparencyState(blend ? TRANSLUCENT_TRANSPARENCY : NO_TRANSPARENCY)
                .setCullState(NO_CULL)
                .setLightmapState(LIGHTMAP)
                .setOverlayState(OVERLAY)
                .createCompositeState(true);
        return RenderType.create(blend ? "liveitems_translucent" : "liveitems_cutout", DefaultVertexFormat.NEW_ENTITY,
                VertexFormat.Mode.TRIANGLES, 262144, true, blend, state);
    });

    private LiveRenderTypes() {
        super("", () -> {}, () -> {});
    }

    static RenderType get(ResourceLocation texture, boolean blend) {
        return TYPES.apply(texture, blend);
    }
}
