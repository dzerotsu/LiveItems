package dev.liveitems.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import com.mojang.renderpearl.api.pipeline.RenderPipeline;

import dev.liveitems.LiveItems;
import net.neoforged.fml.ModList;

/** Iris is optional, so it is asked without a compile-time dependency. */
final class Iris {
    private static final MethodHandle SHADOW = find("isRenderingShadowPass"), SHADERS = find("isShaderPackInUse");

    private Iris() {}

    static boolean present() {
        return SHADERS != null;
    }

    /** Is the world being drawn a second time as the sun sees it? */
    static boolean shadowPass() {
        return ask(SHADOW);
    }

    static boolean shaders() {
        return ask(SHADERS);
    }

    private static boolean ask(MethodHandle question) {
        if (question == null) return false;
        try {
            return (boolean) question.invokeExact();
        } catch (Throwable e) {
            return false;
        }
    }

    /** Tells Iris to draw a pipeline of this mod with the shaders of a vanilla one, in the world, in the hand and in shadows. */
    static void likeVanilla(RenderPipeline vanilla, RenderPipeline own, String program) {
        if (!present()) return;
        try {
            Class.forName("net.irisshaders.iris.pipeline.IrisPipelines").getMethod("copyPipeline", RenderPipeline.class, RenderPipeline.class)
                    .invoke(null, vanilla, own);
        } catch (ReflectiveOperationException | LinkageError inner) {
            try { // not part of the API, so it may go away; this one knows no difference between hand and world
                Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi"), programs = Class.forName("net.irisshaders.iris.api.v0.IrisProgram");
                api.getMethod("assignPipeline", RenderPipeline.class, programs)
                        .invoke(api.getMethod("getInstance").invoke(null), own, programs.getField(program).get(null));
            } catch (ReflectiveOperationException | LinkageError e) {
                LiveItems.LOG.warn("Shader packs will not light the models: {}", e.toString());
            }
        }
    }

    private static MethodHandle find(String name) {
        if (!ModList.get().isLoaded("iris")) return null;
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object instance = api.getMethod("getInstance").invoke(null);
            return MethodHandles.publicLookup().findVirtual(api, name, MethodType.methodType(boolean.class)).bindTo(instance);
        } catch (ReflectiveOperationException | LinkageError e) {
            LiveItems.LOG.warn("Cannot ask Iris {}: {}", name, e.toString());
            return null;
        }
    }
}