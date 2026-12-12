package dev.liveitems.pack;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.liveitems.LiveItems;
import net.neoforged.fml.loading.FMLPaths;

/**
 * Folders with models in {@code <game>/liveitems/packs}, independent of resource packs. Their descriptions are always known,
 * their models are only read once the player loads the pack in the menu.
 */
public final class Packs {
    /** {@code -Dliveitems.folder} lets the automatic test use a folder of its own. */
    public static final Path ROOT = Path.of(System.getProperty("liveitems.folder", FMLPaths.GAMEDIR.get().resolve("liveitems").toString()))
            .toAbsolutePath().normalize();
    public static final Path FOLDER = ROOT.resolve("packs");
    private static final Path LOADED = ROOT.resolve("loaded.json");
    /** Starts every reference to a file of a pack: "pack:folder/file.glb". */
    static final String PREFIX = "pack:";

    /** @param content where the models are: the folder itself, or assets/x/liveitems if it is laid out as a resource pack */
    public record Info(String id, Path folder, Path content, String title, String description, String author, Path icon, long size, List<LiveDef> defs) {}

    private static volatile List<Info> all = List.of();
    private static volatile Set<String> loaded;

    /** What could not be read the last time, for the menu. */
    private static final List<String> ERRORS = new java.util.concurrent.CopyOnWriteArrayList<>();

    private Packs() {}

    static void problem(String file, Throwable e) {
        LiveItems.LOG.error("Could not use {}: {}", file, e.toString());
        String reason = e.getMessage() == null ? e.toString() : e.getMessage();
        if (e.getCause() != null && e instanceof com.google.gson.JsonParseException && e.getCause().getMessage() != null) reason = e.getCause().getMessage();
        String line = file + ": " + reason.lines().findFirst().orElse("").replaceFirst("^.*(Exception|Error): ", "");
        if (!ERRORS.contains(line)) ERRORS.add(line);
    }

    public static List<String> errors() {
        return ERRORS;
    }

    /** Creates the folder; on the first start profiles and models are copied from config/liveitems, where they were before. */
    public static void setUp() {
        try {
            Path before = FMLPaths.CONFIGDIR.get().resolve("liveitems");
            boolean first = !Files.exists(Profiles.PROFILES);
            Files.createDirectories(FOLDER);
            Files.createDirectories(Profiles.MODELS);
            Files.createDirectories(Profiles.PROFILES);
            if (!first || !Files.isDirectory(before) || System.getProperty("liveitems.folder") != null) return;
            try (Stream<Path> files = Files.walk(before)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    Path target = ROOT.resolve(before.relativize(file).toString());
                    Files.createDirectories(target.getParent());
                    Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
            LiveItems.LOG.info("Copied profiles and models from {} to {}", before, ROOT);
        } catch (IOException e) {
            LiveItems.LOG.error("Could not set up {}", ROOT, e);
        }
    }

    public static List<Info> all() {
        return all;
    }

    public static Info get(String id) {
        for (Info info : all) if (info.id.equals(id)) return info;
        return null;
    }

    public static boolean isLoaded(String id) {
        return loaded != null && loaded.contains(id);
    }

    /** Call {@link PackLoader#reload()} afterwards. */
    public static void setLoaded(String id, boolean value) {
        Set<String> now = new TreeSet<>(loaded == null ? Set.of() : loaded);
        if (value) now.add(id);
        else now.remove(id);
        remember(now);
    }

    /** False until the player or {@link #remember} has decided once which packs are loaded. */
    static boolean decided() {
        if (loaded == null && Files.exists(LOADED)) {
            Set<String> now = new TreeSet<>();
            try (Reader reader = Files.newBufferedReader(LOADED)) {
                for (JsonElement e : JsonParser.parseReader(reader).getAsJsonArray()) now.add(e.getAsString());
            } catch (IOException | RuntimeException e) {
                LiveItems.LOG.error("Could not read {}", LOADED, e);
            }
            loaded = now;
        }
        return loaded != null;
    }

    static void remember(Set<String> now) {
        loaded = Set.copyOf(now);
        JsonArray a = new JsonArray();
        new TreeSet<>(now).forEach(a::add);
        Profiles.write(LOADED, a.toString());
    }

    /** The pack a reference belongs to, or null. */
    static String owner(String ref) {
        int slash = ref.indexOf('/');
        return ref.startsWith(PREFIX) && slash > 0 ? ref.substring(PREFIX.length(), slash) : null;
    }

    /** Profiles made when the same files were in a resource pack keep working: "x:liveitems/a.glb" becomes "pack:folder/a.glb". */
    static String moved(String ref) {
        int colon = ref.indexOf(':');
        if (colon < 0 || !ref.startsWith("liveitems/", colon + 1)) return ref;
        Path place = Path.of("assets", ref.substring(0, colon), "liveitems");
        String file = ref.substring(colon + 11);
        for (Info info : all) {
            if (info.content.equals(info.folder.resolve(place)) && Files.isRegularFile(info.content.resolve(file))) return PREFIX + info.id + "/" + file;
        }
        return ref;
    }

    static Path file(String ref) throws IOException {
        Info info = get(owner(ref));
        if (info == null) throw new java.io.FileNotFoundException("no pack for " + ref);
        Path file = info.content.resolve(ref.substring(ref.indexOf('/') + 1)).normalize();
        if (!file.startsWith(info.content)) throw new IOException(ref + " leaves its pack");
        return file;
    }

    /** Reads the descriptions of all packs again. */
    static void scan() {
        ERRORS.clear();
        List<Info> found = new ArrayList<>();
        if (Files.isDirectory(FOLDER)) {
            try (Stream<Path> s = Files.list(FOLDER)) {
                for (Path folder : s.filter(Files::isDirectory).sorted().toList()) {
                    try {
                        found.add(read(folder));
                    } catch (IOException | RuntimeException e) {
                        problem(folder.getFileName().toString(), e);
                    }
                }
            } catch (IOException e) {
                LiveItems.LOG.error("Could not list {}", FOLDER, e);
            }
        }
        all = List.copyOf(found);
    }

    private static Info read(Path folder) throws IOException {
        String id = folder.getFileName().toString();
        Path content = folder;
        if (Files.isDirectory(folder.resolve("assets"))) {
            try (Stream<Path> s = Files.list(folder.resolve("assets"))) {
                content = s.map(p -> p.resolve("liveitems")).filter(Files::isDirectory).findFirst().orElse(folder);
            }
        }
        JsonObject about = object(folder.resolve("pack.json"));
        String description = text(about, "description", "");
        if (description.isEmpty() && object(folder.resolve("pack.mcmeta")).get("pack") instanceof JsonObject p) description = text(p, "description", "");
        Path icon = null;
        for (String name : new String[] {"pack.png", "icon.png"}) if (Files.isRegularFile(folder.resolve(name))) icon = folder.resolve(name);

        List<LiveDef> defs = new ArrayList<>();
        for (Path file : Profiles.files(content, ".json")) {
            String name = file.getFileName().toString();
            if (name.equals("pack.json") || name.endsWith(".physics.json")) continue;
            try (Reader reader = Files.newBufferedReader(file)) {
                defs.add(new LiveDef(PREFIX + id + "/" + name.replaceFirst("\\.json$", ""), LiveDef.Source.FOLDER, PREFIX + id,
                        JsonParser.parseReader(reader).getAsJsonObject()));
            } catch (IOException | RuntimeException e) {
                problem(id + "/" + name, e);
            }
        }
        long size = 0;
        for (Path file : Profiles.files(content, ".glb")) size += Files.size(file);
        return new Info(id, folder, content, text(about, "title", id), description, text(about, "author", ""), icon, size, List.copyOf(defs));
    }

    private static JsonObject object(Path file) {
        if (!Files.isRegularFile(file)) return new JsonObject();
        try (Reader reader = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            problem(file.getParent().getFileName() + "/" + file.getFileName(), e);
            return new JsonObject();
        }
    }

    private static String text(JsonObject o, String key, String fallback) {
        return o.has(key) && o.get(key).isJsonPrimitive() ? o.get(key).getAsString() : fallback;
    }

    /** Copies a folder dropped into the window. @return the name of the new pack, or null */
    public static String add(Path source) {
        if (!Files.isDirectory(source) || source.toAbsolutePath().normalize().startsWith(FOLDER)) return null;
        try {
            if (read(source).defs.isEmpty()) return null;
            String base = source.getFileName().toString(), id = base;
            for (int i = 2; Files.exists(FOLDER.resolve(id)); i++) id = base + "_" + i;
            try (Stream<Path> files = Files.walk(source)) {
                for (Path file : files.toList()) {
                    Path target = FOLDER.resolve(id).resolve(source.relativize(file).toString());
                    if (Files.isDirectory(file)) Files.createDirectories(target);
                    else Files.copy(file, target);
                }
            }
            return id;
        } catch (IOException | RuntimeException e) {
            LiveItems.LOG.error("Could not add {}", source, e);
            return null;
        }
    }
}