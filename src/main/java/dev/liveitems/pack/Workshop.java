package dev.liveitems.pack;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import dev.liveitems.LiveItems;
import dev.liveitems.model.AutoPhysics;
import dev.liveitems.model.GlbModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.language.I18n;

/** Help for people who make packs: the guide, an example to take apart, and the names of bones and animations in a model. */
public final class Workshop {
    private Workshop() {}

    private static String language() {
        return Minecraft.getInstance().getLanguageManager().getSelected().startsWith("ru") ? "ru" : "en";
    }

    /** @return the guide as a web page in the folder of the mod, or null */
    public static Path guide() {
        Path target = Packs.ROOT.resolve("guide_" + language() + ".html");
        try {
            copy("guide/" + language() + ".html", target);
            return target;
        } catch (IOException e) {
            LiveItems.LOG.error("Could not write {}", target, e);
            return null;
        }
    }

    /** Writes a small pack that may be changed freely. @return its folder, or null */
    public static Path example() {
        Path folder = Packs.FOLDER.resolve("example");
        for (int i = 2; Files.exists(folder); i++) folder = Packs.FOLDER.resolve("example_" + i);
        try {
            copy("liveitems/wisp.glb", folder.resolve("wisp.glb"));
            copy("example/" + language() + ".json", folder.resolve("wisp.json"));
            copy("example/pack.png", folder.resolve("pack.png"));
            JsonObject about = new JsonObject();
            about.addProperty("title", I18n.get("liveitems.example.title"));
            about.addProperty("description", I18n.get("liveitems.example.text"));
            about.addProperty("author", "LiveItems");
            Profiles.write(folder.resolve("pack.json"), new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(about));
            return folder;
        } catch (IOException e) {
            LiveItems.LOG.error("Could not write {}", folder, e);
            return null;
        }
    }

    /** Lists animations and bones and the rules that "auto" makes of them. @return the text file, or null */
    public static Path report(LiveDef def) {
        GlbModel glb = def.model.glb;
        StringBuilder out = new StringBuilder();
        out.append(I18n.get("liveitems.report.model", def.modelRef, glb.triangleCount())).append("\n\n");
        out.append(I18n.get("liveitems.report.clips")).append('\n');
        if (glb.clips.isEmpty()) out.append("  -\n");
        glb.clips.values().forEach(c -> out.append("  ").append(c.name()).append(String.format(Locale.ROOT, "   %.1f s%n", c.duration())));
        out.append('\n').append(I18n.get("liveitems.report.rules")).append('\n');
        JsonObject rules = new JsonObject();
        rules.add("physics", AutoPhysics.suggest(glb));
        out.append(new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(rules)).append("\n\n");
        out.append(I18n.get("liveitems.report.bones")).append('\n');
        out.append(AutoPhysics.tree(glb, type -> "     <- " + type));
        String name = def.modelRef.substring(Math.max(def.modelRef.lastIndexOf('/'), def.modelRef.indexOf(':')) + 1).replaceFirst("\\.glb$", "");
        Path target = Packs.ROOT.resolve("info").resolve(name + ".txt");
        return Profiles.write(target, out.toString().replace("\r", "")) ? target : null;
    }

    private static void copy(String resource, Path target) throws IOException {
        Files.createDirectories(target.getParent());
        try (InputStream in = Workshop.class.getResourceAsStream("/assets/liveitems/" + resource)) {
            if (in == null) throw new FileNotFoundException(resource);
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}