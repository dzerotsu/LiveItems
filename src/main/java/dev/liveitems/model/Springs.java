package dev.liveitems.model;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Hair and cloth, live in the game and, through tools/BakePhysics.java, recorded into the animations for the "economy" preset.
 * Everything is simulated in world axes, so hair falls towards the Minecraft ground however the item is tilted.
 */
public final class Springs {
    public static final float STEP = 1 / 60f, WEIGHT = 3;

    /** Parents come before children; bind is the modelled pose in model space. */
    public record Skeleton(String[] names, int[] parents, Matrix4f[] bind) {
        public static Skeleton of(GlbModel model) {
            return new Skeleton(java.util.Arrays.stream(model.nodes).map(GlbModel.Node::name).toArray(String[]::new),
                    java.util.Arrays.stream(model.nodes).mapToInt(GlbModel.Node::parent).toArray(), new Pose(model).globals());
        }
    }

    /** The part that depends only on the model. */
    public static final class Spec {
        int[] parents;
        int count;
        int[] node, above;
        Vector3f[] tail, sag;
        float[] length, stiffness, drag, limit;
        /** Hair only: how much of a correction goes back to the joint above; 1 makes long stiff chains such as tails whip. */
        float[] recoil;
        int[][] hits, neighbours;
        float[][] hitRadius, gaps;
        int[] colliderNode;
        Vector3f[] colliderA, colliderB;
        /** Spring index of a node, -1 when it only follows a simulated parent, -2 when physics never moves it. */
        int[] spring;
        /** Nodes that something simulated hangs from. */
        boolean[] roots;
        /** Nodes whose animation is replaced by the simulation. */
        public boolean[] simulated;

        // Contacts of cloth with cloth, and of the middle of cloth with the body.
        // A corner of a triangle is the tail of a spring, or ~i for the point where spring i hangs from the body.
        int[] group, cornerA, cornerB, cornerC, triangleGroup;
        /** Outward direction of a one-sided triangle relative to its winding, 0 = both sides are equal. */
        float[] outward, reach;
        int[] points;
        float[] thick;
        float[][] triangleGap, pointGap;
        int[] sampleA, sampleB;
        float[] sampleWeight;
        int[][] sampleHits;
        float[][] sampleRadius;

        public static Spec parse(JsonObject json, GlbModel model) {
            return parse(json, Skeleton.of(model));
        }

        /** Models described by {@link AutoPhysics} are simulated as if they were as big as a person. */
        private float unit = 1;

        /** Hair is simulated on its own and more simply, see {@link Hair}. */
        private Spec hair;

        public static Spec parse(JsonObject json, Skeleton model) {
            float unit = json.has("unit") ? json.get("unit").getAsFloat() : 1;
            if (unit != 1) {
                model = new Skeleton(model.names, model.parents, java.util.Arrays.stream(model.bind)
                        .map(m -> new Matrix4f().scaling(json.get("unit").getAsFloat()).mul(m)).toArray(Matrix4f[]::new));
            }
            Spec cloth = parse(part(json, false), model, false);
            cloth.unit = unit;
            JsonObject strands = part(json, true);
            if (!strands.getAsJsonArray("bones").isEmpty()) {
                cloth.hair = parse(strands, model, true);
                for (int i = 0; i < cloth.simulated.length; i++) cloth.simulated[i] |= cloth.hair.simulated[i];
            }
            return cloth;
        }

        /** Only the bones marked as hair, or only the others; links are renumbered. */
        private static JsonObject part(JsonObject json, boolean hair) {
            JsonArray bones = new JsonArray(), links = new JsonArray();
            Map<Integer, Integer> index = new HashMap<>();
            JsonArray all = json.getAsJsonArray("bones");
            for (int i = 0; i < all.size(); i++) {
                JsonObject o = all.get(i).getAsJsonObject();
                if ((o.has("hair") && o.get("hair").getAsBoolean()) != hair) continue;
                index.put(i, bones.size());
                bones.add(o);
            }
            for (var e : json.getAsJsonArray("links")) {
                Integer a = index.get(e.getAsJsonArray().get(0).getAsInt()), b = index.get(e.getAsJsonArray().get(1).getAsInt());
                if (a == null || b == null) continue;
                JsonArray link = new JsonArray();
                link.add(a);
                link.add(b);
                links.add(link);
            }
            JsonObject out = new JsonObject();
            out.add("bones", bones);
            out.add("colliders", json.get("colliders"));
            out.add("links", links);
            return out;
        }

        private static Spec parse(JsonObject json, Skeleton model, boolean isHair) {
            Map<String, Integer> names = new HashMap<>();
            for (int i = 0; i < model.names.length; i++) names.putIfAbsent(model.names[i], i);
            Matrix4f[] bind = model.bind;
            Spec s = new Spec();
            s.parents = model.parents;

            JsonArray jc = json.getAsJsonArray("colliders");
            s.colliderNode = new int[jc.size()];
            s.colliderA = new Vector3f[jc.size()];
            s.colliderB = new Vector3f[jc.size()];
            float[] radius = new float[jc.size()];
            for (int i = 0; i < jc.size(); i++) {
                JsonObject o = jc.get(i).getAsJsonObject();
                s.colliderNode[i] = names.getOrDefault(o.get("bone").getAsString(), -1);
                s.colliderA[i] = vector(o, "a");
                s.colliderB[i] = vector(o, "b");
                radius[i] = o.get("radius").getAsFloat();
            }

            JsonArray jb = json.getAsJsonArray("bones");
            int n = s.count = jb.size();
            s.node = new int[n];
            s.above = new int[n];
            s.tail = new Vector3f[n];
            s.sag = new Vector3f[n];
            s.length = new float[n];
            s.stiffness = new float[n];
            s.recoil = new float[n];
            s.drag = new float[n];
            s.limit = new float[n];
            s.hits = new int[n][];
            s.hitRadius = new float[n][];
            s.spring = new int[model.names.length];
            java.util.Arrays.fill(s.spring, -2);
            s.simulated = new boolean[model.names.length];
            s.thick = new float[n];
            boolean[] outer = new boolean[n];
            Vector3f[] bindTail = new Vector3f[n], anchor = new Vector3f[n];
            float[] span = new float[n];
            Vector3f down = new Vector3f(0, -1, 0);
            for (int i = 0; i < n; i++) {
                JsonObject o = jb.get(i).getAsJsonObject();
                Integer node = names.get(o.get("bone").getAsString());
                if (node == null) throw new IllegalArgumentException("physics bone " + o.get("bone").getAsString() + " is not in the model");
                int parent = model.parents[node];
                if (parent < 0) throw new IllegalArgumentException("a physics bone needs a parent");
                s.node[i] = node;
                s.spring[node] = i;
                s.simulated[node] = true;
                s.tail[i] = vector(o, "tail");
                s.length[i] = s.tail[i].length();
                float real = bind[node].transformDirection(s.tail[i], new Vector3f()).length();
                if (Math.abs(real - s.length[i]) > 1e-3f * s.length[i]) s.length[i] = real; // the skeleton is scaled
                s.stiffness[i] = o.get("stiffness").getAsFloat();
                s.recoil[i] = o.has("recoil") ? o.get("recoil").getAsFloat() : 1;
                s.drag[i] = o.get("drag").getAsFloat();
                s.thick[i] = o.has("thick") ? o.get("thick").getAsFloat() : o.get("radius").getAsFloat();
                outer[i] = o.has("outer") && o.get("outer").getAsBoolean();
                s.limit[i] = (float) Math.toRadians(o.get("limit").getAsFloat());
                bindTail[i] = bind[node].transformPosition(s.tail[i], new Vector3f());
                Vector3f dir = bind[node].transformDirection(s.tail[i], new Vector3f()).normalize();
                Vector3f sag = new Vector3f(down).sub(new Vector3f(dir).mul(down.dot(dir))).mul(o.get("shape").getAsFloat());
                s.sag[i] = new Matrix4f(bind[parent]).invert().transformDirection(sag);

                // a chain cannot touch what is farther from its root than it is long
                int up = s.spring[parent] >= 0 ? s.spring[parent] : -1;
                anchor[i] = up >= 0 ? anchor[up] : bind[node].getTranslation(new Vector3f());
                span[i] = s.length[i] + (up >= 0 ? span[up] : 0);
                List<Integer> hits = new ArrayList<>();
                List<Float> radii = new ArrayList<>();
                for (var e : o.getAsJsonArray("colliders")) {
                    int c = e.getAsInt();
                    if (s.colliderNode[c] < 0) continue;
                    Matrix4f m = bind[s.colliderNode[c]];
                    Vector3f q = closest(bindTail[i], m.transformPosition(s.colliderA[c], new Vector3f()),
                            m.transformPosition(s.colliderB[c], new Vector3f()), new Vector3f());
                    Vector3f near = closest(anchor[i], m.transformPosition(s.colliderA[c], new Vector3f()),
                            m.transformPosition(s.colliderB[c], new Vector3f()), new Vector3f());
                    if (!isHair && near.distance(anchor[i]) - radius[c] - s.thick[i] > span[i] + 0.08f) continue;
                    hits.add(c);
                    radii.add(Math.min(radius[c] + o.get("radius").getAsFloat(), q.distance(bindTail[i]) * 0.98f));
                }
                s.hits[i] = hits.stream().mapToInt(Integer::intValue).toArray();
                s.hitRadius[i] = new float[radii.size()];
                for (int k = 0; k < radii.size(); k++) s.hitRadius[i][k] = radii.get(k);
            }
            for (int i = 0; i < n; i++) s.above[i] = Math.max(-1, s.spring[model.parents[s.node[i]]]);
            for (int i = 0; i < model.names.length; i++) {
                int parent = model.parents[i];
                if (s.spring[i] == -2 && parent >= 0 && s.spring[parent] != -2) s.spring[i] = -1;
            }
            s.roots = new boolean[model.names.length];
            for (int i = 0; i < model.names.length; i++) if (s.spring[i] != -2) s.roots[model.parents[i]] = true;

            List<List<Integer>> near = new ArrayList<>();
            for (int i = 0; i < n; i++) near.add(new ArrayList<>());
            for (var e : json.getAsJsonArray("links")) {
                int a = e.getAsJsonArray().get(0).getAsInt(), b = e.getAsJsonArray().get(1).getAsInt();
                near.get(a).add(b);
                near.get(b).add(a);
            }
            s.neighbours = new int[n][];
            s.gaps = new float[n][];
            for (int i = 0; i < n; i++) {
                s.neighbours[i] = near.get(i).stream().mapToInt(Integer::intValue).toArray();
                s.gaps[i] = new float[s.neighbours[i].length];
                for (int k = 0; k < s.gaps[i].length; k++) s.gaps[i][k] = bindTail[i].distance(bindTail[s.neighbours[i][k]]);
            }
            s.contacts(json, bind, bindTail, outer, radius);
            return s;
        }

        private void contacts(JsonObject json, Matrix4f[] bind, Vector3f[] tails, boolean[] outer, float[] colliderRadius) {
            Vector3f[] heads = new Vector3f[count];
            for (int i = 0; i < count; i++) heads[i] = bind[node[i]].getTranslation(new Vector3f());
            // everything that is sewn together is one group and does not collide with itself
            group = new int[count];
            for (int i = 0; i < count; i++) group[i] = above[i] < 0 ? i : group[above[i]];
            for (int i = 0; i < count; i++) for (int j : neighbours[i]) {
                int from = group[i], to = group[j];
                if (from != to) for (int k = 0; k < count; k++) if (group[k] == from) group[k] = to;
            }
            Vector3f middle = new Vector3f();
            int outside = 0;
            for (int i = 0; i < count; i++) if (outer[i]) {
                middle.add(tails[i]);
                outside++;
            }
            middle.div(Math.max(1, outside));

            List<int[]> corners = new ArrayList<>();
            List<Float> out = new ArrayList<>(), size = new ArrayList<>();
            List<int[]> samples = new ArrayList<>();
            List<Float> weights = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                samples.add(new int[] {i, ~i});
                weights.add(0.5f);
                for (int j : neighbours[i]) {
                    if (j < i) continue;
                    int n = (int) Math.ceil(tails[i].distance(tails[j]) / 0.05f);
                    for (int k = 1; k < n; k++) {
                        samples.add(new int[] {i, j});
                        weights.add(1 - (float) k / n);
                    }
                    for (int[] c : new int[][] {{corner(i), i, j}, {corner(i), j, corner(j)}}) {
                        Vector3f a = at(c[0], tails, heads), b = at(c[1], tails, heads), d = at(c[2], tails, heads);
                        Vector3f normal = new Vector3f(b).sub(a).cross(new Vector3f(d).sub(a));
                        Vector3f away = new Vector3f(a).add(b).add(d).div(3).sub(middle);
                        away.y = 0;
                        corners.add(c);
                        out.add(outer[i] && outer[j] ? Math.signum(normal.dot(away)) : 0f);
                        size.add(Math.max(a.distance(b), a.distance(d)));
                    }
                }
            }
            int n = corners.size();
            cornerA = new int[n];
            cornerB = new int[n];
            cornerC = new int[n];
            triangleGroup = new int[n];
            outward = new float[n];
            reach = new float[n];
            for (int t = 0; t < n; t++) {
                cornerA[t] = corners.get(t)[0];
                cornerB[t] = corners.get(t)[1];
                cornerC[t] = corners.get(t)[2];
                triangleGroup[t] = group[corners.get(t)[1]];
                outward[t] = out.get(t);
                reach[t] = size.get(t) * 1.3f;
            }
            points = java.util.stream.IntStream.range(0, count).filter(i -> !outer[i]).toArray();
            triangleGap = new float[points.length][n];
            pointGap = new float[points.length][points.length];
            Vector3f weight = new Vector3f(), q = new Vector3f();
            for (int k = 0; k < points.length; k++) {
                int p = points[k];
                for (int t = 0; t < n; t++) {
                    if (triangleGroup[t] == group[p]) continue;
                    Vector3f a = at(cornerA[t], tails, heads), b = at(cornerB[t], tails, heads), c = at(cornerC[t], tails, heads);
                    closest(tails[p], a, b, c, weight, q);
                    // things that touch in the modelled pose may keep doing so
                    triangleGap[k][t] = Math.min(thick[p] + 0.006f, q.distance(tails[p]) * 0.98f);
                }
                for (int o = 0; o < k; o++) {
                    int r = points[o];
                    if (group[p] != group[r]) pointGap[k][o] = Math.min(thick[p] + thick[r], tails[p].distance(tails[r]) * 0.98f);
                }
            }

            sampleA = samples.stream().mapToInt(x -> x[0]).toArray();
            sampleB = samples.stream().mapToInt(x -> x[1]).toArray();
            sampleWeight = new float[sampleA.length];
            sampleHits = new int[sampleA.length][];
            sampleRadius = new float[sampleA.length][];
            for (int k = 0; k < sampleA.length; k++) {
                float w = sampleWeight[k] = weights.get(k);
                int i = sampleA[k];
                Vector3f p = new Vector3f(at(sampleB[k], tails, heads)).lerp(tails[i], w);
                sampleHits[k] = hits[i];
                sampleRadius[k] = new float[hits[i].length];
                for (int h = 0; h < hits[i].length; h++) {
                    int c = hits[i][h];
                    Matrix4f m = bind[colliderNode[c]];
                    closest(p, m.transformPosition(colliderA[c], new Vector3f()), m.transformPosition(colliderB[c], new Vector3f()), q);
                    sampleRadius[k][h] = Math.min(colliderRadius[c] + thick[i], q.distance(p) * 0.98f);
                }
            }
        }

        /** Where spring i begins: the tail of the spring above, or a fixed point on the body. */
        int corner(int i) {
            return above[i] >= 0 ? above[i] : ~i;
        }

        private static Vector3f at(int corner, Vector3f[] tails, Vector3f[] heads) {
            return corner >= 0 ? tails[corner] : heads[~corner];
        }

        private static Vector3f vector(JsonObject o, String key) {
            JsonArray a = o.getAsJsonArray(key);
            return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
        }
    }

    private final float unit;
    private final Cloth cloth;
    /** Null when the model has no hair. */
    private final Hair hair;

    public Springs(Spec spec) {
        unit = spec.unit;
        cloth = new Cloth(spec);
        hair = spec.hair == null ? null : new Hair(spec.hair);
    }
    /**
     * @param globals     node matrices without physics in model space, changed in place
     * @param orientation model space to world axes
     * @param shift       how far the model moved since the last call, in model units along world axes
     * @param seconds     time since the last call
     * @param weight      how much faster than a life-sized person's cloth falls; a small figure needs about {@link #WEIGHT}.
     *                    Only time runs faster, so where things come to rest and how well they avoid each other stays the same
     * @param hairWeight  the same for hair
     * @param contacts    also keep cloth out of other cloth
     */
    public void apply(Matrix4f[] globals, Quaternionf orientation, Vector3f shift, float seconds, float weight, float hairWeight, float gravity, boolean contacts) {
        cloth.contacts = contacts;
        if (unit != 1) {
            resize(globals, unit);
            shift = new Vector3f(shift).mul(unit);
        }
        cloth.apply(globals, orientation, shift, seconds, weight, gravity);
        if (hair != null) hair.apply(globals, orientation, shift, seconds, hairWeight, gravity);
        if (unit != 1) resize(globals, 1 / unit);
    }

    private static void resize(Matrix4f[] globals, float by) {
        Matrix4f scale = new Matrix4f().scaling(by);
        for (Matrix4f m : globals) scale.mul(m, m);
    }

    /** The nearest point of a triangle and its barycentric weights. */
    static void closest(Vector3f p, Vector3f a, Vector3f b, Vector3f c, Vector3f weight, Vector3f out) {
        float abx = b.x - a.x, aby = b.y - a.y, abz = b.z - a.z, acx = c.x - a.x, acy = c.y - a.y, acz = c.z - a.z;
        float px = p.x - a.x, py = p.y - a.y, pz = p.z - a.z;
        float d1 = abx * px + aby * py + abz * pz, d2 = acx * px + acy * py + acz * pz;
        float bb = abx * abx + aby * aby + abz * abz, cc = acx * acx + acy * acy + acz * acz, bc = abx * acx + aby * acy + abz * acz;
        float det = bb * cc - bc * bc;
        float v = det < 1e-14f ? -1 : (cc * d1 - bc * d2) / det, w = det < 1e-14f ? -1 : (bb * d2 - bc * d1) / det;
        if (v < 0 || w < 0 || v + w > 1) { // outside: the nearest of the three edges
            float best = Float.MAX_VALUE, bv = 0, bw = 0;
            for (int e = 0; e < 3; e++) {
                float f, tv, tw;
                if (e == 0) {
                    f = bb < 1e-12f ? 0 : Math.clamp(d1 / bb, 0f, 1f);
                    tv = f;
                    tw = 0;
                } else if (e == 1) {
                    f = cc < 1e-12f ? 0 : Math.clamp(d2 / cc, 0f, 1f);
                    tv = 0;
                    tw = f;
                } else {
                    float l = bb + cc - 2 * bc;
                    f = l < 1e-12f ? 0 : Math.clamp((d2 - d1 + bb - bc) / l, 0f, 1f);
                    tv = 1 - f;
                    tw = f;
                }
                float x = abx * tv + acx * tw - px, y = aby * tv + acy * tw - py, z = abz * tv + acz * tw - pz, d = x * x + y * y + z * z;
                if (d < best) {
                    best = d;
                    bv = tv;
                    bw = tw;
                }
            }
            v = bv;
            w = bw;
        }
        weight.set(1 - v - w, v, w);
        out.set(a.x + abx * v + acx * w, a.y + aby * v + acy * w, a.z + abz * v + acz * w);
    }

    static Vector3f closest(Vector3f p, Vector3f a, Vector3f b, Vector3f out) {
        float x = b.x - a.x, y = b.y - a.y, z = b.z - a.z;
        float d = x * x + y * y + z * z;
        float f = d < 1e-12f ? 0 : Math.clamp(((p.x - a.x) * x + (p.y - a.y) * y + (p.z - a.z) * z) / d, 0f, 1f);
        return out.set(a.x + x * f, a.y + y * f, a.z + z * f);
    }
}
