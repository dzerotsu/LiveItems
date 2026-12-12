package dev.liveitems.render;

import java.util.function.BiFunction;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import dev.liveitems.LiveItems;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.oit.OitPipelineSet;
import net.minecraft.client.renderer.rendertype.RenderSetup;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import net.neoforged.neoforge.client.event.RegisterRenderPipelinesEvent;

/**
 * The vanilla entity pipelines with triangles instead of quads. Keeping the vanilla shaders and vertex format is what
 * lets shader packs light these models like any other entity. Both sides of a triangle get the same light, as before 1.21.9.
 */
public final class LiveRenderTypes {
    private static final RenderPipeline CUTOUT = pipeline("cutout").withColorTargetState(ColorTargetState.DEFAULT).build();
    private static final RenderPipeline TRANSLUCENT = pipeline("translucent").withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT)).build();
    /** For the "improved transparency" of the game, which draws everything transparent in three steps. */
    private static final OitPipelineSet LAYERED = OitPipelineSet.builder(Identifier.fromNamespaceAndPath(LiveItems.ID, "entity"),
            RenderPipeline.builder(RenderPipelines.OIT_ENTITY_SNIPPET).withPrimitiveTopology(PrimitiveTopology.TRIANGLES).withCull(false))
            .withAccumulateModifier(b -> b.withBindGroupLayout(BindGroupLayouts.SAMPLER1).withBindGroupLayout(BindGroupLayouts.SAMPLER2)).build();

    private static final BiFunction<Identifier, Boolean, RenderType> TYPES = Util.memoize((texture, blend) -> {
        RenderSetup.RenderSetupBuilder setup = RenderSetup.builder(blend ? TRANSLUCENT : CUTOUT)
                .withTexture("Sampler0", texture).useLightmap().useOverlay();
        if (blend) setup.setOitPipelines(LAYERED);
        return RenderType.create(blend ? "liveitems_translucent" : "liveitems_cutout", setup.createRenderSetup());
    });

    private LiveRenderTypes() {}

    private static RenderPipeline.Builder pipeline(String name) {
        return RenderPipeline.builder(RenderPipelines.ENTITY_SNIPPET)
                .withLocation(Identifier.fromNamespaceAndPath(LiveItems.ID, "pipeline/" + name))
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withShaderDefine("ALPHA_CUTOUT", 0.1f)
                .withBindGroupLayout(BindGroupLayouts.SAMPLER1)
                .withCull(false);
    }

    public static void register(RegisterRenderPipelinesEvent event) {
        event.registerPipeline(CUTOUT);
        event.registerPipeline(TRANSLUCENT);
        event.registerOitPipelineSet(LAYERED);
        Iris.likeVanilla(RenderPipelines.ENTITY_CUTOUT, CUTOUT, "ENTITIES");
        Iris.likeVanilla(RenderPipelines.ENTITY_TRANSLUCENT, TRANSLUCENT, "ENTITIES_TRANSLUCENT");
    }

    static RenderType get(Identifier texture, boolean blend) {
        return TYPES.apply(texture, blend);
    }
}