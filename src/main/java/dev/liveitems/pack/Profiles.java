package dev.liveitems.pack;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.concurrent.ConcurrentHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.liveitems.LiveItems;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Which profile every item uses, and the player's own profiles on disk. Render thread only, except what the loader uses. */
public final class Profiles {
    public static final Path ROOT = Packs.ROOT;
    public static final Path PROFILES = ROOT.resolve("profiles"), MODELS = ROOT.resolve("models");
    private static final Path CHOICES = ROOT.resolve("active.json");
    private static final String OFF = "off";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static Map<Item, List<LiveDef>> byItem = Map.of();
    private static List<String> available = List.of();
    /** Item id to profile id or "off". Items without an entry use their first profile. */
    private static volatile Map<String, String> choices;

    private Profiles() {}

    static void update(Map<Item, List<LiveDef>> items, List<String> models) {
        byItem = items;
        available = models;
    }

    public static LiveDef find(ItemStack stack) {
        if (byItem.isEmpty() || stack.isEmpty()) return null;
        List<LiveDef> defs = byItem.get(stack.getItem());
        if (defs == null) return null;
        String custom = null;
        for (LiveDef def : defs) {
            if (def.name == null) continue;
            if (custom == null) custom = stack.getHoverName().getString();
            if (def.name.equalsIgnoreCase(custom) && !def.broken && !isOff(def)) return def;
        }
        return active(stack.getItem());
    }

    public static LiveDef active(Item item) {
        return active(item, of(item));
    }

    /** Also used while loading, for lists that are not in use yet. */
    static LiveDef active(Item item, List<LiveDef> defs) {
        String choice = choices().get(id(item));
        if (OFF.equals(choice)) return null;
        LiveDef first = null;
        for (LiveDef def : defs) {
            if (def.id.equals(choice)) return def;
            // models of a pack are switched on one by one
            if (first == null && def.name == null && def.source != LiveDef.Source.FOLDER) first = def;
        }
        // the chosen pack is only not loaded at the moment: show the plain item, not some other model
        return choice != null && choice.startsWith(Packs.PREFIX) ? null : first;
    }

    public static List<LiveDef> of(Item item) {
        return byItem.getOrDefault(item, List.of());
    }

    /** Every model a profile can use: files of the player first, then resource packs. */
    public static List<String> models() {
        return available;
    }

    /** Id of the profile the player chose, even if it is not loaded; "off" or null. */
    public static String chosen(Item item) {
        return choices().get(id(item));
    }

    /** Nothing chosen yet, or only the example that comes with the mod: a newly loaded pack may take this item. */
    public static boolean isFree(Item item) {
        LiveDef now = active(item);
        String choice = chosen(item), pack = choice == null ? null : Packs.owner(choice);
        if (pack != null && Packs.get(pack) != null) return false; // chosen earlier, the pack was only unloaded
        return !OFF.equals(choices().get(id(item))) && (now == null || now.source == LiveDef.Source.BUILT_IN);
    }

    /** Is this profile shown? Those for renamed items stand next to the ordinary choice. */
    public static boolean isOn(LiveDef def) {
        return def.name != null ? !isOff(def) : active(BuiltInRegistries.ITEM.getValue(def.item)) == def;
    }

    static boolean isOff(LiveDef def) {
        return OFF.equals(choices().get(def.id));
    }

    /** Call {@link PackLoader#reload()} afterwards. */
    public static void switchOn(LiveDef def, boolean on) {
        if (def.name == null) {
            choose(BuiltInRegistries.ITEM.getValue(def.item), on ? def : null);
            return;
        }
        if (on) choices().remove(def.id);
        else choices().put(def.id, OFF);
        write(CHOICES, GSON.toJson(choices()));
    }

    /** Call {@link PackLoader#reload()} afterwards. @param def null switches the model off for this item */
    public static void choose(Item item, LiveDef def) {
        choices().put(id(item), def == null ? OFF : def.id);
        write(CHOICES, GSON.toJson(choices()));
    }

    /** Creates and activates a profile of the player; call {@link PackLoader#reload()} afterwards. */
    public static void create(Item item, JsonObject json, String title) {
        json.addProperty("title", title);
        json.addProperty("item", id(item));
        json.remove("name");
        String base = title.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]+", "_").replaceAll("^_+|_+$", "");
        if (base.isEmpty()) base = "profile";
        String file = base;
        for (int i = 2; Files.exists(PROFILES.resolve(file + ".json")); i++) file = base + "_" + i;
        if (!write(PROFILES.resolve(file + ".json"), GSON.toJson(json))) return;
        choices().put(id(item), "user/" + file);
        write(CHOICES, GSON.toJson(choices()));
    }

    /** Pack and built-in profiles cannot be changed, so editing one first makes the player's own copy of it. */
    public static LiveDef editable(LiveDef def) {
        if (def.source == LiveDef.Source.USER) return def;
        Item item = BuiltInRegistries.ITEM.getValue(def.item);
        create(item, def.toJson(), net.minecraft.client.resources.language.I18n.get("liveitems.own_copy", def.title));
        String id = choices().get(id(item));
        LiveDef copy = new LiveDef(id, LiveDef.Source.USER, "file", read(PROFILES.resolve(id.substring(5) + ".json")));
        copy.model = def.model;
        copy.midModel = def.midModel;
        copy.lowModel = def.lowModel;
        of(item).addFirst(copy);
        return copy;
    }

    public static void save(LiveDef def) {
        if (def.source == LiveDef.Source.USER) write(PROFILES.resolve(def.id.substring(5) + ".json"), GSON.toJson(def.toJson()));
    }

    /** Moves the file aside instead of erasing it. */
    public static void delete(LiveDef def) {
        if (def.source != LiveDef.Source.USER) return;
        Path file = PROFILES.resolve(def.id.substring(5) + ".json");
        try {
            Files.move(file, file.resolveSibling(file.getFileName() + ".deleted"), StandardCopyOption.REPLACE_EXISTING);
            choices().remove(def.item.toString());
            write(CHOICES, GSON.toJson(choices()));
        } catch (IOException e) {
            LiveItems.LOG.error("Could not delete {}", file, e);
        }
    }

    /** Copies a file dropped into the window to the models folder. @return its reference, or null */
    public static String importModel(Path source) {
        String name = source.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".glb") || !Files.isRegularFile(source)) return null;
        try {
            Files.createDirectories(MODELS);
            String base = name.substring(0, name.length() - 4);
            Path target = MODELS.resolve(base + ".glb");
            if (!source.toAbsolutePath().normalize().equals(target)) {
                for (int i = 2; Files.exists(target); i++) target = MODELS.resolve(base + "_" + i + ".glb");
                Files.copy(source, target);
                Path physics = source.resolveSibling(base + ".physics.json");
                if (Files.isRegularFile(physics)) {
                    String copied = target.getFileName().toString();
                    Files.copy(physics, MODELS.resolve(copied.substring(0, copied.length() - 4) + ".physics.json"), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            return "file:" + target.getFileName();
        } catch (IOException e) {
            LiveItems.LOG.error("Could not import {}", source, e);
            return null;
        }
    }

    static List<Path> files(Path folder, String suffix) {
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> s = Files.list(folder)) {
            return s.filter(p -> p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(suffix)).sorted().toList();
        } catch (IOException e) {
            LiveItems.LOG.error("Could not list {}", folder, e);
            return List.of();
        }
    }

    private static synchronized Map<String, String> choices() {
        if (choices == null) {
            Map<String, String> read = new ConcurrentHashMap<>();
            if (Files.exists(CHOICES)) read(CHOICES).entrySet().forEach(e -> read.put(e.getKey(), e.getValue().getAsString()));
            choices = read;
        }
        return choices;
    }

    private static String id(Item item) {
        return BuiltInRegistries.ITEM.getKey(item).toString();
    }

    private static JsonObject read(Path file) {
        try (Reader reader = Files.newBufferedReader(file)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        } catch (IOException | RuntimeException e) {
            LiveItems.LOG.error("Could not read {}", file, e);
            return new JsonObject();
        }
    }

    static boolean write(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Path temp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temp, text);
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException e) {
            LiveItems.LOG.error("Could not write {}", file, e);
            return false;
        }
    }

    public static List<LiveDef> all() {
        List<LiveDef> out = new ArrayList<>();
        byItem.values().forEach(out::addAll);
        return out;
    }
}
