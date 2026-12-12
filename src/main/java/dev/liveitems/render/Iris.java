package dev.liveitems.render;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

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