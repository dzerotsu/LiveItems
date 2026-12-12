package dev.liveitems.model;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import org.joml.Matrix4f;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Turns a few words in a profile, {@code "physics": {"Tail*": "tail"}}, into the full description that {@link Springs.Spec} reads.
 * Lengths of bones, the shape of the body and the links between strips of cloth are measured on the model.
 */
public final class AutoPhysics {
    /** @param strand solved by {@link Hair}, otherwise by {@link Cloth}. @param shape 1 keeps the modelled shape, 0 hangs down */
    private record Type(float stiffness, float drag, float first, float rest, float shape, boolean strand, boolean collide) {}

    /** A rule for one bone and everything below it; type null switches physics off there. */
    private record Rule(String type, float softness, Boolean hang, Boolean collide) {}

    /** @param key what is wrong, see the language files; value is the name it is about */
    public record Problem(String key, String value) {}

    private static final Map<String, Type> TYPES = new LinkedHashMap<>();
    static {
        TYPES.put("tail", new Type(0.02f, 0.3f, 35, 35, 1, true, false));
        TYPES.put("hair", new Type(0.05f, 0.2f, 50, 30, 1, true, true));
        TYPES.put("braid", new Type(0.004f, 0.12f, 80, 35, 0, false, true));
        TYPES.put("cloth", new Type(0.012f, 0.12f, 60, 25, 1, false, true));
        TYPES.put("ribbon", new Type(0.006f, 0.12f, 80, 45, 0, false, true));
        TYPES.put("ears", new Type(0.2f, 0.35f, 15, 15, 1, true, false));
    }

    /** Words in the names of bones for "auto". Languages without spaces are searched as parts of the name. */
    private static final Map<String, List<String>> WORDS = new LinkedHashMap<>();
    static {
        WORDS.put("braid", List.of("braid", "ponytail", "pigtail", "twintail", "辫", "коса"));
        WORDS.put("ribbon", List.of("ribbon", "tassel", "strap", "lace", "earring", "pendant", "sleeve", "袖", "リボン", "лента"));
        WORDS.put("cloth", List.of("skirt", "dress", "cape", "cloak", "coat", "robe", "scarf", "cloth", "裙", "スカート", "юбка", "плащ"));
        WORDS.put("hair", List.of("hair", "bang", "bangs", "fringe", "髪", "髮", "волосы"));
        WORDS.put("tail", List.of("tail", "尾", "хвост"));
        WORDS.put("ears", List.of("ear", "ears", "уши", "ухо"));
    }

    private static final Pattern ARMS = Pattern.compile("hand|finger|thumb|index|middle|pinky|wrist|forearm|lowerarm|elbow|eye|手|ひじ|指|目", Pattern.CASE_INSENSITIVE);
    /** The size all limits of the solvers are made for. */
    private static final float SIZE = 1.6f;

    public final List<Problem> problems = new ArrayList<>();
    /** The same format as a .physics.json file, or null when nothing in the model moves. */
    public final JsonObject json;
    /** Type of every moving bone by name, parents first. */
    public final Map<String, String> bones = new LinkedHashMap<>();

    private final GlbModel model;
    private final int count;
    private final Matrix4f[] bind;
    private final List<List<Integer>> children = new ArrayList<>();
    private final List<List<Vector3f>> vertices = new ArrayList<>();
    /** Vertices of a node and everything below it. */
    private final int[] below;

    /** @param rules "auto", or an object {bone pattern: type or {type, softness, hang, collide}, "auto": true} */
    public AutoPhysics(GlbModel model, JsonElement rules) {
        this.model = model;
        count = model.nodes.length;
        float unit = measure();
        bind = new Pose(model).globals();
        for (int i = 0; i < count; i++) bind[i] = new Matrix4f().scaling(unit).mul(bind[i]);
        for (List<Vector3f> list : vertices) for (Vector3f v : list) v.mul(unit);
        below = new int[count];
        for (int i = count - 1; i >= 0; i--) {
            below[i] += vertices.get(i).size();
            int parent = model.nodes[i].parent();
            if (parent >= 0) {
                children.get(parent).add(0, i);
                below[parent] += below[i];
            }
        }
        Rule[] rule = assign(rules);
        json = build(rule, unit);
    }

    /** Collects the vertices of every bone. @return what the model has to be multiplied by to be as big as a person */
    private float measure() {
        for (int i = 0; i < count; i++) {
            children.add(new ArrayList<>());
            vertices.add(new ArrayList<>());
        }
        float[][] all = new Pose(model).skin().pos();
        Vector3f low = new Vector3f(Float.MAX_VALUE), high = new Vector3f(-Float.MAX_VALUE);
        int part = 0;
        for (int i = 0; i < count; i++) {
            GlbModel.Node node = model.nodes[i];
            if (node.mesh() < 0) continue;
            for (GlbModel.Primitive p : model.meshes[node.mesh()].primitives()) {
                float[] pos = all[part++];
                for (int v = 0; v < p.vertexCount(); v++) {
                    int owner = i;
                    if (node.skin() >= 0 && p.joints() != null) {
                        int best = 0;
                        for (int k = 1; k < 4; k++) if (p.weights()[v * 4 + k] > p.weights()[v * 4 + best]) best = k;
                        owner = model.skins[node.skin()].joints()[p.joints()[v * 4 + best]];
                    }
                    Vector3f at = new Vector3f(pos[v * 3], pos[v * 3 + 1], pos[v * 3 + 2]);
                    vertices.get(owner).add(at);
                    low.min(at);
                    high.max(at);
                }
            }
        }
        Vector3f size = high.sub(low);
        float most = Math.max(size.x, Math.max(size.y, size.z));
        return most > 1e-6f && most < 1e30f ? SIZE / most : 1;
    }

    // ---- which bones ----

    /** What "auto" makes of a name, or null. */
    public static String guess(String name) {
        String spaced = name.replaceAll("(\\p{Ll})(\\p{Lu})", "$1 $2").toLowerCase(Locale.ROOT);
        Set<String> words = new HashSet<>(Arrays.asList(spaced.split("[^\\p{L}]+")));
        for (Map.Entry<String, List<String>> e : WORDS.entrySet()) {
            for (String word : e.getValue()) {
                boolean latin = word.charAt(0) < 0x500;
                if (latin ? words.contains(word) : name.contains(word)) return e.getKey();
            }
        }
        return null;
    }

    private Rule[] assign(JsonElement rules) {
        Map<String, Rule> named = new LinkedHashMap<>();
        boolean auto = rules.isJsonPrimitive() && rules.getAsString().equals("auto");
        if (rules.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : rules.getAsJsonObject().entrySet()) {
                if (e.getKey().equals("auto")) auto = e.getValue().getAsBoolean();
                else named.put(e.getKey(), rule(e.getValue()));
            }
        } else if (!auto) {
            problems.add(new Problem("type", rules.getAsString()));
        }
        Set<String> unused = new TreeSet<>(named.keySet());
        Rule[] out = new Rule[count];
        for (int i = 0; i < count; i++) {
            GlbModel.Node node = model.nodes[i];
            if (node.mesh() >= 0 && node.skin() >= 0) continue; // the skin itself, not a bone
            String best = null;
            for (String pattern : named.keySet()) {
                if (matches(pattern, node.name())) {
                    unused.remove(pattern);
                    if (best == null || pattern.replace("*", "").length() > best.replace("*", "").length()) best = pattern;
                }
            }
            if (best != null) out[i] = named.get(best);
            else if (auto && sure(i)) out[i] = new Rule(guess(node.name()), 0.5f, null, null);
            if (out[i] == null && best == null && node.parent() >= 0) out[i] = out[node.parent()];
            if (best != null && node.parent() < 0 && out[i] != null && out[i].type != null) {
                problems.add(new Problem("root", node.name()));
                out[i] = null;
            }
        }
        for (String pattern : unused) problems.add(new Problem("no_bone", pattern));
        return out;
    }

    /** A single bone is usually the whole hairdo or dress, which would wobble like a loose wig. */
    private boolean sure(int i) {
        GlbModel.Node node = model.nodes[i];
        String type = node.parent() < 0 || node.mesh() >= 0 ? null : guess(node.name());
        if (type == null) return false;
        return type.equals("tail") || type.equals("ears") || branches(i) > 0 || type.equals(guess(model.nodes[node.parent()].name()));
    }

    private int branches(int i) {
        int n = 0;
        for (int c : children.get(i)) if (below[c] > 0) n++;
        return n;
    }

    private static boolean matches(String pattern, String name) {
        String regex = Arrays.stream(pattern.split("\\*", -1)).map(Pattern::quote).reduce((a, b) -> a + ".*" + b).orElse("");
        return Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(name).matches();
    }

    private Rule rule(JsonElement value) {
        JsonObject o = value.isJsonObject() ? value.getAsJsonObject() : new JsonObject();
        String type = value.isJsonObject() ? o.has("type") ? o.get("type").getAsString() : "" : value.getAsString();
        if (!type.equals("off") && !TYPES.containsKey(type)) {
            problems.add(new Problem("type", type));
            type = "off";
        }
        return new Rule(type.equals("off") ? null : type, o.has("softness") ? Math.clamp(o.get("softness").getAsFloat(), 0f, 1f) : 0.5f,
                o.has("hang") ? o.get("hang").getAsBoolean() : null, o.has("collide") ? o.get("collide").getAsBoolean() : null);
    }

    // ---- measuring ----

    private JsonObject build(Rule[] rule, float unit) {
        boolean[] moves = new boolean[count];
        boolean any = false;
        // helper bones without any part of the model would only shake
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < count; i++) {
            boolean first = seen.add(model.nodes[i].name());
            if (rule[i] == null || rule[i].type == null || model.nodes[i].parent() < 0 || below[i] == 0) continue;
            if (!first) {
                problems.add(new Problem("same_name", model.nodes[i].name()));
                continue;
            }
            // a bone that only holds many strands together belongs to the body
            if (!moves[model.nodes[i].parent()] && branches(i) >= 3 && !rule[i].type.equals("tail")) continue;
            any |= moves[i] = true;
        }
        if (!any) return null;

        JsonArray colliders = new JsonArray();
        for (int i = 0; i < count; i++) if (!moves[i] && !ARMS.matcher(model.nodes[i].name()).find()) collider(i, colliders);

        Vector3f[] tail = new Vector3f[count];
        int[] index = new int[count];
        JsonArray list = new JsonArray();
        for (int i = 0; i < count; i++) {
            if (!moves[i]) continue;
            int parent = model.nodes[i].parent();
            Rule r = rule[i];
            Type t = TYPES.get(r.type);
            tail[i] = tail(i, moves[parent] ? tail[parent] : null);
            float stiffness = t.stiffness * (float) Math.pow(4, 1 - 2 * r.softness);
            boolean collide = r.collide != null ? r.collide : t.collide;
            JsonObject o = new JsonObject();
            o.addProperty("bone", model.nodes[i].name());
            o.add("tail", array(new Matrix4f(bind[i]).invert().transformDirection(new Vector3f(tail[i]))));
            o.addProperty("stiffness", stiffness);
            // less would let a long chain make every small movement bigger from bone to bone
            o.addProperty("drag", Math.min(0.9f, Math.max(t.drag, 1.45f * (float) Math.sqrt(stiffness))));
            o.addProperty("shape", r.hang != null ? r.hang ? 0 : 1 : t.shape);
            o.addProperty("limit", (moves[parent] ? t.rest : t.first) * (0.5f + r.softness));
            o.addProperty("radius", 0.012f);
            o.addProperty("recoil", 0);
            o.addProperty("hair", t.strand);
            JsonArray hits = new JsonArray();
            if (collide) for (int c = 0; c < colliders.size(); c++) hits.add(c);
            o.add("colliders", hits);
            index[i] = list.size();
            list.add(o);
            bones.put(model.nodes[i].name(), r.type);
        }
        JsonArray links = links(rule, moves, index, list);
        JsonObject out = new JsonObject();
        out.addProperty("unit", unit);
        out.add("bones", list);
        out.add("colliders", colliders);
        out.add("links", links);
        return out;
    }

    private Vector3f head(int i) {
        return bind[i].getTranslation(new Vector3f());
    }

    private Vector3f tail(int i, Vector3f above) {
        Vector3f head = head(i), best = null;
        int most = -1;
        for (int c : children.get(i)) { // the thickest branch, or the empty bone that marks the end
            Vector3f to = head(c).sub(head);
            if (to.length() > 0.004f && below[c] > most) {
                most = below[c];
                best = to;
            }
        }
        // helper bones may be far away
        if (best != null && most == 0 && above != null && best.length() > above.length() * 1.5f) best.normalize(above.length() * 1.5f);
        if (best != null) return best;
        Vector3f middle = new Vector3f();
        for (Vector3f v : vertices.get(i)) middle.add(v);
        middle.div(Math.max(1, vertices.get(i).size())).sub(head).mul(1.7f);
        if (above != null && middle.length() < above.length() * 0.4f) return new Vector3f(above);
        // a bushy end on a long lever would whip the whole chain
        if (above != null && middle.length() > above.length() * 1.5f) middle.normalize(above.length() * 1.5f);
        return middle.length() > 0.01f ? middle : above != null ? new Vector3f(above) : new Vector3f(0, -0.02f, 0);
    }

    /** A capsule around the vertices of a bone, along the longest side of their box. */
    private void collider(int i, JsonArray out) {
        List<Vector3f> own = vertices.get(i);
        if (own.size() < 8) return;
        float scale = bind[i].getScale(new Vector3f()).x;
        if (scale < 1e-9f) return;
        Matrix4f inverse = new Matrix4f(bind[i]).invert();
        float[][] axis = new float[3][own.size()];
        for (int k = 0; k < own.size(); k++) {
            Vector3f v = inverse.transformPosition(own.get(k), new Vector3f());
            for (int a = 0; a < 3; a++) axis[a][k] = v.get(a);
        }
        Vector3f middle = new Vector3f(), half = new Vector3f();
        for (int a = 0; a < 3; a++) {
            Arrays.sort(axis[a]);
            float low = axis[a][own.size() / 20], high = axis[a][own.size() - 1 - own.size() / 20];
            middle.setComponent(a, (low + high) / 2);
            half.setComponent(a, (high - low) / 2);
        }
        int along = half.maxComponent();
        float radius = (half.x + half.y + half.z - half.get(along)) / 2;
        if (radius * scale < 0.012f) return;
        Vector3f offset = new Vector3f().setComponent(along, Math.max(0, half.get(along) - radius));
        JsonObject o = new JsonObject();
        o.addProperty("bone", model.nodes[i].name());
        o.add("a", array(new Vector3f(middle).sub(offset)));
        o.add("b", array(new Vector3f(middle).add(offset)));
        o.addProperty("radius", radius * scale);
        out.add(o);
    }

    /** Sews strips of cloth that hang next to each other together, bone by bone. */
    private JsonArray links(Rule[] rule, boolean[] moves, int[] index, JsonArray list) {
        List<List<Integer>> strips = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (!moves[i] || moves[model.nodes[i].parent()] || !rule[i].type.equals("cloth")) continue;
            List<Integer> strip = new ArrayList<>();
            for (int at = i; at >= 0; ) {
                strip.add(at);
                int next = -1;
                for (int c : children.get(at)) if (moves[c] && (next < 0 || below[c] > below[next])) next = c;
                at = next;
            }
            strips.add(strip);
        }
        Set<List<Integer>> pairs = new java.util.LinkedHashSet<>();
        for (int a = 0; a < strips.size(); a++) {
            int from = a;
            Vector3f head = head(strips.get(a).getFirst());
            List<Integer> near = new ArrayList<>();
            for (int b = 0; b < strips.size(); b++) if (b != a && rule[strips.get(b).getFirst()] == rule[strips.get(from).getFirst()]
                    || b != a && rule[strips.get(b).getFirst()].equals(rule[strips.get(from).getFirst()])) near.add(b);
            near.sort(java.util.Comparator.comparingDouble(b -> head(strips.get(b).getFirst()).distance(head)));
            float first = near.isEmpty() ? 0 : head(strips.get(near.getFirst()).getFirst()).distance(head);
            for (int k = 0; k < Math.min(2, near.size()); k++) {
                int b = near.get(k);
                float d = head(strips.get(b).getFirst()).distance(head);
                if (d < 0.35f && d <= Math.max(0.02f, first * 1.7f)) pairs.add(List.of(Math.min(a, b), Math.max(a, b)));
            }
        }
        JsonArray out = new JsonArray();
        for (List<Integer> pair : pairs) {
            List<Integer> a = strips.get(pair.get(0)), b = strips.get(pair.get(1));
            for (int k = 0; k < Math.min(a.size(), b.size()); k++) {
                JsonArray link = new JsonArray();
                for (int node : new int[] {a.get(k), b.get(k)}) {
                    link.add(index[node]);
                    JsonObject o = list.get(index[node]).getAsJsonObject();
                    o.addProperty("outer", o.get("shape").getAsFloat() == 1);
                }
                out.add(link);
            }
        }
        return out;
    }

    private static JsonArray array(Vector3f v) {
        JsonArray a = new JsonArray();
        a.add(v.x);
        a.add(v.y);
        a.add(v.z);
        return a;
    }

    // ---- for people who write packs ----

    /** The bones as an indented tree. @param mark text behind a bone, by the type "auto" would give it */
    public static String tree(GlbModel model, java.util.function.UnaryOperator<String> mark) {
        StringBuilder out = new StringBuilder();
        AutoPhysics auto = new AutoPhysics(model, new com.google.gson.JsonPrimitive("auto"));
        for (int i = 0; i < model.nodes.length; i++) if (model.nodes[i].parent() < 0) auto.tree(i, 0, mark, out);
        return out.toString();
    }

    private void tree(int i, int depth, java.util.function.UnaryOperator<String> mark, StringBuilder out) {
        GlbModel.Node node = model.nodes[i];
        if (node.mesh() >= 0 && node.skin() >= 0) return;
        out.append("  ".repeat(depth)).append(node.name());
        String type = bones.get(node.name());
        if (type != null) out.append(mark.apply(type));
        out.append('\n');
        for (int c : children.get(i)) tree(c, depth + 1, mark, out);
    }

    /** The rules "auto" uses, one per chain, ready to be copied and changed. */
    public static JsonObject suggest(GlbModel model) {
        AutoPhysics auto = new AutoPhysics(model, new com.google.gson.JsonPrimitive("auto"));
        JsonObject out = new JsonObject();
        for (GlbModel.Node node : model.nodes) {
            String type = auto.bones.get(node.name());
            if (type != null && !type.equals(auto.bones.get(model.nodes[node.parent()].name()))) out.addProperty(node.name(), type);
        }
        return out;
    }
}