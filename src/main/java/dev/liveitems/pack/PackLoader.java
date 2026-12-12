package dev.liveitems.pack;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

import javax.imageio.ImageIO;

import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.NativeImage;

import dev.liveitems.LiveConfig;
import dev.liveitems.LiveItems;
import dev.liveitems.anim.Animator;
import dev.liveitems.model.AutoPhysics;
import dev.liveitems.model.GlbLoader;
import dev.liveitems.model.GlbModel;
import dev.liveitems.model.Springs;
import dev.liveitems.render.ShaderTone;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.InactiveProfiler;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.Item;

/**
 * Finds the profiles of the player, of the loaded model packs ({@link Packs}) and of resource packs, and reads only those models
 * that are chosen, belong to an item seen lately and fit the level of detail. Models whose files have not changed are kept.
 * A broken file is skipped, never fatal.
 */
public final class PackLoader extends SimplePreparableReloadListener<PackLoader.Prepared> {
    record Decoded(GlbModel glb, NativeImage[] images, NativeImage[] rich, Springs.Spec physics, List<AutoPhysics.Problem> problems, String stamp, long bytes) {
        void close() {
            for (NativeImage image : images) image.close();
            for (NativeImage image : rich) image.close();
        }
    }

    /** @param kept keys of models that are already in use and stay */
    record Prepared(int number, Map<Item, List<LiveDef>> items, Map<String, Decoded> models, Set<String> kept, List<String> available) {}

    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    private static final AtomicInteger NUMBERS = new AtomicInteger(), RESOURCES = new AtomicInteger();

    private static volatile Map<String, LiveModel> current = Map.of();
    private static int applied, textureNumber, pending, ticks;
    /** When an item with a model was last drawn, by {@link #place}. Models nobody has seen for a while leave the memory. */
    private static final Map<String, Long> SEEN = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long KEEP_MS = Integer.getInteger("liveitems.keepSeconds", 180) * 1000L;
    private static boolean requested;
    private static volatile LiveConfig.Detail detail = LiveConfig.Detail.FULL;

    private final boolean full;

    /** @param full the resource packs may have changed too */
    public PackLoader(boolean full) {
        this.full = full;
    }

    /** Reloads in the background without the full resource pack reload. Render thread only. */
    public static CompletableFuture<Void> reload() {
        Minecraft mc = Minecraft.getInstance();
        PackLoader loader = new PackLoader(false);
        pending++;
        return CompletableFuture.supplyAsync(() -> loader.prepare(mc.getResourceManager(), InactiveProfiler.INSTANCE), Util.backgroundExecutor())
                .thenAcceptAsync(p -> loader.apply(p, mc.getResourceManager(), InactiveProfiler.INSTANCE), mc)
                .handleAsync((ok, e) -> {
                    pending--;
                    if (e != null) LiveItems.LOG.error("Could not reload the models", e);
                    return null;
                }, mc);
    }

    /** By item and not by profile, so another profile for an item in view is read at once. */
    private static String place(LiveDef def) {
        return def.name == null ? def.item.toString() : def.item + "|" + def.name;
    }

    /** Called whenever an item with this profile is drawn; the first time its model is read in the background. */
    public static void seen(LiveDef def) {
        SEEN.put(place(def), Util.getMillis());
        if (def.model == null && !def.tried) requested = true;
    }

    private static boolean recent(LiveDef def) {
        Long last = SEEN.get(place(def));
        return last != null && Util.getMillis() - last < KEEP_MS;
    }

    /** Reads what has come into view, frees what is gone. @param before runs first if anything has to be read again */
    public static void tick(Runnable before) {
        if (pending > 0 || !LiveConfig.SPEC.isLoaded()) return;
        boolean old = detail != LiveConfig.get().detail() && !current.isEmpty();
        if (!old && !requested && ++ticks % 100 == 0) {
            for (LiveDef def : Profiles.all()) old |= def.model != null && !recent(def);
        }
        if (!old && !requested) return;
        requested = false;
        before.run();
        reload();
    }

    /** Changes whenever profiles and models were replaced. */
    public static int version() {
        return applied;
    }

    public static boolean isLoading() {
        return pending > 0;
    }

    /** Memory taken by all loaded models. */
    public static long bytes() {
        long sum = 0;
        for (LiveModel m : current.values()) sum += m.bytes;
        return sum;
    }

    @Override
    protected Prepared prepare(ResourceManager resources, ProfilerFiller profiler) {
        int number = NUMBERS.incrementAndGet();
        LiveConfig.Detail level = LiveConfig.SPEC.isLoaded() ? LiveConfig.get().detail() : LiveConfig.Detail.FULL;
        detail = level;
        if (full) RESOURCES.incrementAndGet();
        Packs.scan();
        Map<Item, List<LiveDef>> items = new LinkedHashMap<>();
        for (Path file : Profiles.files(Profiles.PROFILES, ".json")) {
            String id = "user/" + file.getFileName().toString().replaceFirst("\\.json$", "");
            try (Reader reader = Files.newBufferedReader(file)) {
                LiveDef def = new LiveDef(id, LiveDef.Source.USER, "file", JsonParser.parseReader(reader).getAsJsonObject());
                def.rename(Packs::moved);
                add(def, items);
            } catch (IOException | RuntimeException ex) {
                Packs.problem(file.getFileName().toString(), ex);
            }
        }
        if (!Packs.decided()) { // first start: only what the player already uses
            Set<String> needed = new HashSet<>();
            items.forEach((item, defs) -> {
                LiveDef def = Profiles.active(item, defs);
                if (def != null && def.pack() != null) needed.add(def.pack());
            });
            Packs.remember(needed);
        }
        for (Packs.Info pack : Packs.all()) if (Packs.isLoaded(pack.id())) pack.defs().forEach(def -> add(def, items));
        List<LiveDef> builtIn = new ArrayList<>();
        for (Map.Entry<ResourceLocation, Resource> e : new TreeMap<>(resources.listResources("liveitems",
                p -> p.getPath().endsWith(".json") && !p.getPath().endsWith(".physics.json"))).entrySet()) {
            ResourceLocation at = e.getKey();
            boolean own = at.getNamespace().equals(LiveItems.ID);
            try (Reader reader = e.getValue().openAsReader()) {
                LiveDef def = new LiveDef(at.toString().replaceFirst("\\.json$", ""), own ? LiveDef.Source.BUILT_IN : LiveDef.Source.PACK,
                        at.getNamespace(), JsonParser.parseReader(reader).getAsJsonObject());
                if (own) builtIn.add(def);
                else add(def, items);
            } catch (IOException | RuntimeException ex) {
                LiveItems.LOG.error("Skipping {} from pack '{}': {}", at, e.getValue().sourcePackId(), ex.toString());
            }
        }
        builtIn.forEach(def -> add(def, items));

        Map<String, Decoded> models = new HashMap<>();
        Set<String> kept = new HashSet<>();
        items.forEach((item, defs) -> {
            LiveDef active = Profiles.active(item, defs);
            for (LiveDef def : defs) if ((def == active || def.name != null && !Profiles.isOff(def)) && recent(def)) read(resources, def, level, models, kept);
        });

        List<String> available = new ArrayList<>();
        for (Path file : Profiles.files(Profiles.MODELS, ".glb")) available.add("file:" + file.getFileName());
        for (Packs.Info pack : Packs.all()) {
            if (!Packs.isLoaded(pack.id())) continue;
            for (Path file : Profiles.files(pack.content(), ".glb")) available.add(Packs.PREFIX + pack.id() + "/" + file.getFileName());
        }
        resources.listResources("liveitems", p -> p.getPath().endsWith(".glb")).keySet().stream().sorted()
                .map(ResourceLocation::toString).forEach(available::add);
        available.removeIf(ref -> ref.endsWith("_low.glb") || ref.endsWith("_mid.glb"));
        return new Prepared(number, items, models, kept, available);
    }

    private static void add(LiveDef def, Map<Item, List<LiveDef>> items) {
        if (!BuiltInRegistries.ITEM.containsKey(def.item)) {
            LiveItems.LOG.error("Skipping {}: unknown item {}", def.id, def.item);
            return;
        }
        items.computeIfAbsent(BuiltInRegistries.ITEM.get(def.item), k -> new ArrayList<>()).add(def);
    }

    private static void read(ResourceManager resources, LiveDef def, LiveConfig.Detail level, Map<String, Decoded> models, Set<String> kept) {
        def.tried = true;
        if (def.pack() != null && !Packs.isLoaded(def.pack())) return;
        try {
            for (String ref : def.files(level)) {
                String key = key(def, ref);
                if (models.containsKey(key) || kept.contains(key)) continue;
                String stamp = stamp(ref, def.animationRefs);
                LiveModel old = current.get(key);
                if (old != null && old.stamp.equals(stamp)) kept.add(key);
                else models.put(key, decode(resources, ref, def, stamp));
            }
        } catch (IOException | RuntimeException ex) {
            def.broken = true;
            Packs.problem(def.modelRef.substring(def.modelRef.lastIndexOf('/') + 1), ex);
        }
    }

    private static String stamp(String ref, List<String> animations) throws IOException {
        StringBuilder out = new StringBuilder();
        List<String> refs = new ArrayList<>(animations);
        refs.add(ref);
        refs.add(physics(ref));
        for (String r : refs) {
            Path file = file(r);
            if (file == null) out.append("resources ").append(RESOURCES.get());
            else if (Files.isRegularFile(file)) out.append(Files.size(file)).append('@').append(Files.getLastModifiedTime(file).toMillis());
            out.append(';');
        }
        return out.toString();
    }

    private static String physics(String ref) {
        return ref.replaceFirst("(_low|_mid)?\\.glb$", ".physics.json");
    }

    /** Is there a ready description of the physics next to the model? */
    public static boolean hasPhysics(String ref) {
        try {
            Path file = file(physics(ref));
            return file == null ? Minecraft.getInstance().getResourceManager().getResource(ResourceLocation.parse(physics(ref))).isPresent()
                    : Files.isRegularFile(file);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** Profiles may add different animations, rules for physics or colours to the same model. */
    private static String key(LiveDef def, String ref) {
        return ref + (def.animationRefs.isEmpty() ? "" : def.animationRefs) + (def.physics == null ? "" : def.physics)
                + (def.hasTone() && ShaderTone.possible() ? def.tone() : "");
    }

    /** @return null for a file in a resource pack */
    private static Path file(String ref) throws IOException {
        if (ref.startsWith(Packs.PREFIX)) return Packs.file(ref);
        if (!ref.startsWith("file:")) return null;
        Path file = Profiles.MODELS.resolve(ref.substring(5)).normalize();
        if (!Profiles.MODELS.equals(file.getParent())) throw new IOException("models must be directly in " + Profiles.MODELS);
        return file;
    }
    private static InputStream open(ResourceManager resources, String ref) throws IOException {
        Path file = file(ref);
        if (file == null) return resources.open(ResourceLocation.parse(ref));
        if (!Files.isRegularFile(file)) throw new FileNotFoundException(file.toString());
        return Files.newInputStream(file);
    }
    private static Decoded decode(ResourceManager resources, String ref, LiveDef def, String stamp) throws IOException {
        GlbModel glb = glb(resources, ref);
        for (String extra : def.animationRefs) glb.addClips(glb(resources, extra));
        Springs.Spec physics = null;
        List<AutoPhysics.Problem> problems = new ArrayList<>();
        boolean off = def.physics != null && def.physics.isJsonPrimitive() && def.physics.getAsString().equals("off");
        if (def.physics != null && !off) {
            try {
                AutoPhysics auto = new AutoPhysics(glb, def.physics);
                problems.addAll(auto.problems);
                if (auto.json != null) physics = Springs.Spec.parse(auto.json, glb);
            } catch (RuntimeException ex) {
                problems.add(new AutoPhysics.Problem("failed", ex.toString()));
            }
            for (AutoPhysics.Problem p : problems) LiveItems.LOG.warn("Physics of {}: {} {}", ref, p.key(), p.value());
        } else if (!off) {
            try (Reader reader = new java.io.InputStreamReader(open(resources, physics(ref)), java.nio.charset.StandardCharsets.UTF_8)) {
                physics = Springs.Spec.parse(JsonParser.parseReader(reader).getAsJsonObject(), glb);
            } catch (FileNotFoundException | java.nio.file.NoSuchFileException ignored) {
                // optional: without it the recorded movement is used
            } catch (IOException | RuntimeException ex) {
                LiveItems.LOG.warn("No live physics for {}: {}", ref, ex.toString());
                problems.add(new AutoPhysics.Problem("failed", ex.toString()));
            }
        }
        NativeImage[] images = new NativeImage[glb.images.size()];
        try {
            for (int i = 0; i < images.length; i++) images[i] = image(glb.images.get(i));
        } catch (IOException | RuntimeException ex) {
            for (NativeImage image : images) if (image != null) image.close();
            throw ex;
        }
        LiveItems.LOG.info("Loaded {}: {} triangles, {} nodes, physics {}, animations {}", ref, glb.triangleCount(), glb.nodes.length,
                physics != null, glb.clips.keySet());
        glb.images.clear(); // the packed pictures are not needed any more
        long bytes = size(glb);
        for (NativeImage image : images) bytes += 4L * image.getWidth() * image.getHeight();
        NativeImage[] rich = {};
        if (def.hasTone() && ShaderTone.possible()) {
            rich = new NativeImage[images.length];
            for (int i = 0; i < images.length; i++) rich[i] = ShaderTone.apply(images[i], def.tone());
            for (NativeImage image : rich) bytes += 4L * image.getWidth() * image.getHeight();
        }
        return new Decoded(glb, images, rich, physics, List.copyOf(problems), stamp, bytes);
    }

    private static long size(GlbModel glb) {
        long n = 0;
        for (GlbModel.Mesh mesh : glb.meshes) {
            for (GlbModel.Primitive p : mesh.primitives()) {
                n += p.pos().length + p.nrm().length + p.uv().length + p.indices().length;
                if (p.joints() != null) n += p.joints().length + p.weights().length;
                for (GlbModel.Morph m : p.morphs()) n += m.vertices().length + m.pos().length + (m.nrm() == null ? 0 : m.nrm().length);
            }
        }
        for (GlbModel.Clip clip : glb.clips.values()) for (GlbModel.Channel c : clip.channels()) n += c.times().length + c.values().length;
        return n * 4;
    }

    private static GlbModel glb(ResourceManager resources, String ref) throws IOException {
        try (InputStream in = open(resources, ref)) {
            return GlbLoader.load(in.readAllBytes());
        }
    }

    private static NativeImage image(byte[] data) throws IOException {
        boolean png = data.length > 4 && (data[0] & 0xFF) == 0x89 && data[1] == 'P';
        if (png) return NativeImage.read(new ByteArrayInputStream(data));
        BufferedImage src = ImageIO.read(new ByteArrayInputStream(data));
        if (src == null) throw new IOException("unsupported texture format, use PNG or JPEG");
        NativeImage out = new NativeImage(src.getWidth(), src.getHeight(), false);
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int c = src.getRGB(x, y);
                out.setPixelRGBA(x, y, c & 0xFF00FF00 | (c & 0xFF) << 16 | c >> 16 & 0xFF);
            }
        }
        return out;
    }

    @Override
    protected void apply(Prepared prepared, ResourceManager resources, ProfilerFiller profiler) {
        boolean late = prepared.number < applied;
        if (late || !current.keySet().containsAll(prepared.kept)) { // another reload was faster
            prepared.models.values().forEach(Decoded::close);
            if (!late || full) reload();
            return;
        }
        applied = prepared.number;
        requested = false; // what is still missing asks again with the next picture
        TextureManager manager = Minecraft.getInstance().getTextureManager();
        Map<String, LiveModel> models = new HashMap<>();
        current.forEach((key, model) -> {
            if (prepared.kept.contains(key)) models.put(key, model);
            else for (LiveModel.Part part : model.parts) {
                if (part.texture() != WHITE) manager.release(part.texture());
                if (part.rich() != part.texture()) manager.release(part.rich());
            }
        });
        prepared.models.forEach((key, decoded) -> {
            ResourceLocation[] ids = upload(manager, decoded.images), rich = decoded.rich.length == 0 ? ids : upload(manager, decoded.rich);
            models.put(key, new LiveModel(decoded.glb, parts(decoded.glb, ids, rich), decoded.physics, decoded.problems, decoded.stamp, decoded.bytes));
        });
        current = Map.copyOf(models);
        prepared.items.values().forEach(defs -> defs.forEach(def -> {
            if (!def.tried || def.broken) return;
            def.midModel = def.midModelRef == null ? null : models.get(key(def, def.midModelRef));
            def.lowModel = def.lowModelRef == null ? null : models.get(key(def, def.lowModelRef));
            def.model = models.get(key(def, def.modelRef));
            if (def.model == null) def.model = def.midModel != null ? def.midModel : def.lowModel;
            LiveModel model = def.model;
            if (model == null) return;
            def.actions.values().forEach(a -> {
                if (!a.clip().equals(LiveDef.RANDOM) && !model.glb.clips.containsKey(a.clip())) {
                    LiveItems.LOG.warn("{}: no animation '{}' in the model, it has {}", def.id, a.clip(), model.glb.clips.keySet());
                }
            });
        }));
        Profiles.update(prepared.items, prepared.available);
        Animator.keep(models.values());
        LiveItems.LOG.info("LiveItems: {} packs, {} models in memory ({} new), {} MB", Packs.all().size(), models.size(), prepared.models.size(),
                bytes() >> 20);
    }

    private static ResourceLocation[] upload(TextureManager manager, NativeImage[] images) {
        ResourceLocation[] ids = new ResourceLocation[images.length];
        for (int i = 0; i < ids.length; i++) {
            ids[i] = ResourceLocation.fromNamespaceAndPath(LiveItems.ID, "dynamic/" + textureNumber++);
            DynamicTexture texture = new DynamicTexture(images[i]);
            texture.setFilter(true, false);
            texture.setPixels(null); // it is on the graphics card now, the copy in memory is not needed
            manager.register(ids[i], texture);
        }
        return ids;
    }

    private static LiveModel.Part[] parts(GlbModel glb, ResourceLocation[] images, ResourceLocation[] rich) {
        List<LiveModel.Part> parts = new ArrayList<>();
        for (GlbModel.Node node : glb.nodes) {
            if (node.mesh() < 0) continue;
            for (GlbModel.Primitive p : glb.meshes[node.mesh()].primitives()) {
                GlbModel.Material m = p.material() < 0 ? new GlbModel.Material("", -1, new float[] {1, 1, 1, 1}, false) : glb.materials[p.material()];
                int color = channel(m.color()[3]) << 24 | srgb(m.color()[0]) << 16 | srgb(m.color()[1]) << 8 | srgb(m.color()[2]);
                parts.add(new LiveModel.Part(p, m.image() < 0 ? WHITE : images[m.image()], m.image() < 0 ? WHITE : rich[m.image()], color, m.blend()));
            }
        }
        return parts.toArray(LiveModel.Part[]::new);
    }

    private static int channel(float v) {
        return Math.clamp(Math.round(v * 255), 0, 255);
    }

    /** glTF factors are linear, Minecraft vertex colours are not. */
    private static int srgb(float v) {
        return channel(v <= 0.0031308f ? v * 12.92f : (float) (1.055 * Math.pow(v, 1 / 2.4) - 0.055));
    }
}
