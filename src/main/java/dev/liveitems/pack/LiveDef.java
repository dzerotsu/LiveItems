package dev.liveitems.pack;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;

import dev.liveitems.LiveConfig;
import dev.liveitems.anim.Trigger;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

/** A profile: which item becomes which model, where it stands and what it does. Read from a pack or written by the player. */
public final class LiveDef {
    public enum Source { USER, FOLDER, PACK, BUILT_IN }

    /** Instead of a clip name: any animation of the model except the idle one. */
    public static final String RANDOM = "*";

    public record Action(String clip, float speed, float fade) {}

    /** Rotation in degrees, translation in blocks, applied as translate * rotate * scale. */
    public record Display(Vector3f rotation, Vector3f translation, float scale) {}

    /** Colours while a shader pack is on: brightness, saturation of light warm tones such as skin, and of everything else. 1 changes nothing. */
    public record Tone(float brightness, float skin, float color) {
        /** Found by comparing figures with and without shaders. */
        static final Tone FIGURE = new Tone(0.9f, 2.5f, 1.15f), NONE = new Tone(1, 1, 1);
    }

    public static final List<String> PLACES = List.of("firstperson", "thirdperson", "gui", "ground", "fixed", "head");

    public final String id;
    public final Source source;
    public ResourceLocation item;
    public String title;
    /** "pack:folder/name.glb" in a model pack, "file:name.glb" in liveitems/models or "namespace:path" in a resource pack. */
    public String modelRef, midModelRef, lowModelRef;
    /** More GLB files whose animations are added to the model. */
    public final List<String> animationRefs = new ArrayList<>();
    /** Text the custom (anvil) name must equal, or null. */
    public String name;
    public boolean flatLight, guiModel;
    /** The figure stands upright in the fist and the arm is raised for it; false keeps the vanilla item pose. */
    public boolean inFist;
    /** "auto", "off" or rules, see {@link dev.liveitems.model.AutoPhysics}; null uses the .physics.json next to the model. */
    public JsonElement physics;
    /** Null uses the default, see {@link #tone()}. */
    public Tone ownTone;
    public final Map<Trigger, Action> actions = new EnumMap<>(Trigger.class);
    private final Map<String, Display> displays = new TreeMap<>();

    /** Filled in by the loader on the render thread. Null until the item is seen, see {@link PackLoader#seen}. */
    public LiveModel model, midModel, lowModel;
    /** The model is in use but could not be read; the log says why. */
    public boolean broken;
    /** The loader has read the model or tried to. */
    boolean tried;

    public LiveDef(String id, Source source, String namespace, JsonObject o) {
        this.id = id;
        this.source = source;
        item = ResourceLocation.parse(need(o, "item"));
        title = text(o, "title", id.substring(id.lastIndexOf('/') + 1));
        modelRef = ref(namespace, need(o, "model"));
        midModelRef = o.has("model_mid") ? ref(namespace, need(o, "model_mid")) : null;
        lowModelRef = o.has("model_low") ? ref(namespace, need(o, "model_low")) : null;
        if (o.has("animation_files")) for (JsonElement e : o.getAsJsonArray("animation_files")) animationRefs.add(ref(namespace, e.getAsString()));
        name = text(o, "name", null);
        flatLight = "flat".equals(text(o, "lighting", ""));
        guiModel = "model".equals(text(o, "gui", ""));
        inFist = !"item".equals(text(o, "hold", "fist"));
        if (o.has("physics")) physics = o.get("physics");
        if (o.has("shader_color")) {
            JsonObject t = o.getAsJsonObject("shader_color");
            ownTone = new Tone(number(t, "brightness", 1), number(t, "skin", number(t, "color", 1)), number(t, "color", 1));
        }
        if (o.has("animations")) {
            JsonObject a = o.getAsJsonObject("animations");
            for (String key : a.keySet()) {
                Trigger trigger = Trigger.byName(key);
                if (trigger == null) throw new JsonParseException("unknown animation trigger '" + key + "', use one of " + Trigger.names());
                if (a.get(key).isJsonPrimitive()) {
                    actions.put(trigger, new Action(a.get(key).getAsString(), 1, 0.25f));
                } else {
                    JsonObject v = a.getAsJsonObject(key);
                    actions.put(trigger, new Action(need(v, "clip"), number(v, "speed", 1), number(v, "fade", 0.25f)));
                }
            }
        }
        if (o.has("display")) {
            JsonObject d = o.getAsJsonObject("display");
            for (String key : d.keySet()) {
                JsonObject v = d.getAsJsonObject(key);
                displays.put(key, new Display(vector(v, "rotation"), vector(v, "translation"), number(v, "scale", 1)));
            }
        }
    }

    /** Only evenly lit models are bleached by shader packs, so others keep their colours unless the profile says otherwise. */
    public Tone tone() {
        return ownTone != null ? ownTone : flatLight ? Tone.FIGURE : Tone.NONE;
    }

    public boolean hasTone() {
        return !tone().equals(Tone.NONE);
    }

    /** The model pack this profile needs, or null. */
    public String pack() {
        return Packs.owner(modelRef);
    }

    void rename(java.util.function.UnaryOperator<String> change) {
        modelRef = change.apply(modelRef);
        if (midModelRef != null) midModelRef = change.apply(midModelRef);
        if (lowModelRef != null) lowModelRef = change.apply(lowModelRef);
        animationRefs.replaceAll(change);
    }

    public JsonObject toJson() {
        JsonObject o = new JsonObject();
        o.addProperty("title", title);
        o.addProperty("item", item.toString());
        o.addProperty("model", modelRef);
        if (midModelRef != null) o.addProperty("model_mid", midModelRef);
        if (lowModelRef != null) o.addProperty("model_low", lowModelRef);
        if (!animationRefs.isEmpty()) {
            JsonArray a = new JsonArray();
            animationRefs.forEach(a::add);
            o.add("animation_files", a);
        }
        if (name != null) o.addProperty("name", name);
        if (flatLight) o.addProperty("lighting", "flat");
        if (guiModel) o.addProperty("gui", "model");
        if (!inFist) o.addProperty("hold", "item");
        if (physics != null) o.add("physics", physics);
        if (ownTone != null) {
            JsonObject t = new JsonObject();
            t.addProperty("brightness", ownTone.brightness);
            t.addProperty("skin", ownTone.skin);
            t.addProperty("color", ownTone.color);
            o.add("shader_color", t);
        }
        JsonObject a = new JsonObject();
        actions.forEach((trigger, action) -> {
            JsonObject v = new JsonObject();
            v.addProperty("clip", action.clip);
            v.addProperty("speed", action.speed);
            v.addProperty("fade", action.fade);
            a.add(trigger.name().toLowerCase(Locale.ROOT), v);
        });
        o.add("animations", a);
        JsonObject d = new JsonObject();
        displays.forEach((key, display) -> {
            JsonObject v = new JsonObject();
            v.add("rotation", array(display.rotation));
            v.add("translation", array(display.translation));
            v.addProperty("scale", display.scale);
            d.add(key, v);
        });
        o.add("display", d);
        return o;
    }

    /** The files needed at this level of detail: the one shown and the simple one for shadows and distant items. */
    List<String> files(LiveConfig.Detail detail) {
        String shown = detail == LiveConfig.Detail.LOW && lowModelRef != null ? lowModelRef
                : detail != LiveConfig.Detail.FULL && midModelRef != null ? midModelRef : modelRef;
        return lowModelRef == null || shown.equals(lowModelRef) ? List.of(shown) : List.of(shown, lowModelRef);
    }

    public LiveModel model(LiveConfig.Detail detail) {
        if (detail == LiveConfig.Detail.LOW && lowModel != null) return lowModel;
        return detail != LiveConfig.Detail.FULL && midModel != null ? midModel : model;
    }

    public static String place(ItemDisplayContext context) {
        return switch (context) {
            case FIRST_PERSON_LEFT_HAND, FIRST_PERSON_RIGHT_HAND -> "firstperson";
            case THIRD_PERSON_LEFT_HAND, THIRD_PERSON_RIGHT_HAND -> "thirdperson";
            case GUI -> "gui";
            case GROUND -> "ground";
            case HEAD -> "head";
            default -> "fixed";
        };
    }

    /** Defaults suit a standing figure; models are scaled to a height of one block with the feet at the origin. */
    public Display display(String place) {
        Display d = displays.get(place);
        if (d != null) return d;
        return switch (place) {
            case "firstperson" -> display(0, -50, 0, -0.08f, 0.02f, 0, 0.5f);
            case "thirdperson" -> inFist ? display(20, 180, 0, 0, -0.12f, 0.06f, 0.8f) : display(90, 180, 0, 0, 0, 0, 0.8f);
            case "gui" -> display(0, 20, 0, 0, -0.47f, 0, 0.94f);
            case "ground" -> display(0, 0, 0, 0, 0, 0, 0.6f);
            case "head" -> display(0, 180, 0, 0, 0.5f, 0, 1);
            default -> display(0, 180, 0, 0, -0.5f, 0, 1);
        };
    }

    /** @param display null returns to the default position */
    public void setDisplay(String place, Display display) {
        if (display == null) displays.remove(place);
        else displays.put(place, display);
    }

    private static Display display(float rx, float ry, float rz, float x, float y, float z, float scale) {
        return new Display(new Vector3f(rx, ry, rz), new Vector3f(x, y, z), scale);
    }

    private static String ref(String namespace, String path) {
        if (path.indexOf(':') >= 0) return path;
        return namespace + (namespace.startsWith(Packs.PREFIX) ? "/" : ":liveitems/") + path;
    }

    private static String need(JsonObject o, String key) {
        if (!o.has(key)) throw new JsonParseException("missing '" + key + "'");
        return o.get(key).getAsString();
    }

    private static String text(JsonObject o, String key, String fallback) {
        return o.has(key) ? o.get(key).getAsString() : fallback;
    }

    private static float number(JsonObject o, String key, float fallback) {
        return o.has(key) ? o.get(key).getAsFloat() : fallback;
    }

    private static Vector3f vector(JsonObject o, String key) {
        if (!o.has(key)) return new Vector3f();
        JsonArray a = o.getAsJsonArray(key);
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static JsonArray array(Vector3f v) {
        JsonArray a = new JsonArray();
        a.add(v.x);
        a.add(v.y);
        a.add(v.z);
        return a;
    }
}
