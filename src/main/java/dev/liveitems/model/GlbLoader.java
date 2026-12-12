package dev.liveitems.model;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Reads self-contained glTF 2.0 binaries (.glb). Packs are user-supplied, so every failure becomes an IOException. */
public final class GlbLoader {
    private static final int MAGIC = 0x46546C67, CHUNK_JSON = 0x4E4F534A, CHUNK_BIN = 0x004E4942;
    private static final int MAX_ELEMENTS = 20_000_000;
    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("KHR_materials_unlit", "KHR_texture_transform", "KHR_mesh_quantization");

    private final JsonObject json;
    private final ByteBuffer bin;

    private GlbLoader(JsonObject json, ByteBuffer bin) {
        this.json = json;
        this.bin = bin;
    }

    public static GlbModel load(byte[] data) throws IOException {
        try {
            ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
            if (b.remaining() < 12 || b.getInt() != MAGIC) throw new IOException("not a GLB file");
            if (b.getInt() != 2) throw new IOException("only glTF 2.0 is supported");
            b.getInt();
            JsonObject json = null;
            ByteBuffer bin = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN);
            while (b.remaining() >= 8) {
                int length = b.getInt(), type = b.getInt();
                if (length < 0 || length > b.remaining()) throw new IOException("truncated GLB chunk");
                ByteBuffer chunk = b.slice(b.position(), length).order(ByteOrder.LITTLE_ENDIAN);
                b.position(b.position() + length);
                if (type == CHUNK_JSON) json = JsonParser.parseString(StandardCharsets.UTF_8.decode(chunk).toString()).getAsJsonObject();
                else if (type == CHUNK_BIN) bin = chunk;
            }
            if (json == null) throw new IOException("GLB has no JSON chunk");
            return new GlbLoader(json, bin).read();
        } catch (RuntimeException e) {
            throw new IOException("broken GLB: " + e, e);
        }
    }

    private GlbModel read() throws IOException {
        for (JsonElement e : array(json, "extensionsRequired")) {
            if (!SUPPORTED_EXTENSIONS.contains(e.getAsString())) {
                throw new IOException("unsupported glTF extension " + e.getAsString() + " (export without compression)");
            }
        }

        JsonArray jNodes = array(json, "nodes");
        int n = jNodes.size();
        int[] parent = new int[n];
        Arrays.fill(parent, -1);
        for (int i = 0; i < n; i++) {
            for (JsonElement c : array(jNodes.get(i).getAsJsonObject(), "children")) parent[c.getAsInt()] = i;
        }
        // glTF node order is arbitrary; sort so that parents are evaluated first
        int[] newIndex = new int[n];
        Arrays.fill(newIndex, -1);
        List<Integer> order = new ArrayList<>(n);
        for (boolean progress = true; progress && order.size() < n; ) {
            progress = false;
            for (int i = 0; i < n; i++) {
                if (newIndex[i] < 0 && (parent[i] < 0 || newIndex[parent[i]] >= 0)) {
                    newIndex[i] = order.size();
                    order.add(i);
                    progress = true;
                }
            }
        }
        if (order.size() < n) throw new IOException("node hierarchy has a cycle");

        GlbModel.Node[] nodes = new GlbModel.Node[n];
        for (int k = 0; k < n; k++) {
            int i = order.get(k);
            JsonObject o = jNodes.get(i).getAsJsonObject();
            float[] t = floats(o, "translation", 0, 0, 0);
            float[] r = floats(o, "rotation", 0, 0, 0, 1);
            float[] s = floats(o, "scale", 1, 1, 1);
            if (o.has("matrix")) {
                Matrix4f m = new Matrix4f().set(floats(o, "matrix"));
                Vector3f v = m.getTranslation(new Vector3f());
                Quaternionf q = m.getUnnormalizedRotation(new Quaternionf());
                Vector3f sc = m.getScale(new Vector3f());
                t = new float[] {v.x, v.y, v.z};
                r = new float[] {q.x, q.y, q.z, q.w};
                s = new float[] {sc.x, sc.y, sc.z};
            }
            nodes[k] = new GlbModel.Node(string(o, "name", "node" + i), parent[i] < 0 ? -1 : newIndex[parent[i]], t, r, s,
                    integer(o, "mesh", -1), integer(o, "skin", -1), o.has("weights") ? floats(o, "weights") : null);
        }

        JsonArray jSkins = array(json, "skins");
        GlbModel.Skin[] skins = new GlbModel.Skin[jSkins.size()];
        for (int i = 0; i < skins.length; i++) {
            JsonObject o = jSkins.get(i).getAsJsonObject();
            JsonArray jj = o.getAsJsonArray("joints");
            int[] joints = new int[jj.size()];
            for (int j = 0; j < joints.length; j++) joints[j] = newIndex[jj.get(j).getAsInt()];
            float[] ibm = o.has("inverseBindMatrices") ? accessor(o.get("inverseBindMatrices").getAsInt(), 16) : null;
            Matrix4f[] inverse = new Matrix4f[joints.length];
            for (int j = 0; j < joints.length; j++) inverse[j] = ibm == null ? new Matrix4f() : new Matrix4f().set(ibm, j * 16);
            skins[i] = new GlbModel.Skin(joints, inverse);
        }

        JsonArray jMeshes = array(json, "meshes");
        GlbModel.Mesh[] meshes = new GlbModel.Mesh[jMeshes.size()];
        for (int i = 0; i < meshes.length; i++) {
            JsonObject o = jMeshes.get(i).getAsJsonObject();
            List<GlbModel.Primitive> prims = new ArrayList<>();
            for (JsonElement e : o.getAsJsonArray("primitives")) {
                JsonObject p = e.getAsJsonObject();
                if (integer(p, "mode", 4) == 4) prims.add(primitive(p));
            }
            meshes[i] = new GlbModel.Mesh(prims.toArray(GlbModel.Primitive[]::new), o.has("weights") ? floats(o, "weights") : null);
        }
        for (GlbModel.Node node : nodes) {
            if (node.mesh() < 0) continue;
            int jointCount = node.skin() < 0 ? Integer.MAX_VALUE : skins[node.skin()].joints().length;
            for (GlbModel.Primitive p : meshes[node.mesh()].primitives()) {
                if (p.joints() == null) continue;
                for (int j : p.joints()) if (j >= jointCount) throw new IOException("joint index out of range");
            }
        }

        JsonArray jTextures = array(json, "textures");
        JsonArray jMaterials = array(json, "materials");
        GlbModel.Material[] materials = new GlbModel.Material[jMaterials.size()];
        for (int i = 0; i < materials.length; i++) {
            JsonObject o = jMaterials.get(i).getAsJsonObject();
            JsonObject pbr = o.has("pbrMetallicRoughness") ? o.getAsJsonObject("pbrMetallicRoughness") : new JsonObject();
            int image = -1;
            if (pbr.has("baseColorTexture")) {
                image = integer(jTextures.get(pbr.getAsJsonObject("baseColorTexture").get("index").getAsInt()).getAsJsonObject(), "source", -1);
            }
            materials[i] = new GlbModel.Material(string(o, "name", "material" + i), image, floats(pbr, "baseColorFactor", 1, 1, 1, 1),
                    "BLEND".equals(string(o, "alphaMode", "OPAQUE")));
        }

        List<byte[]> images = new ArrayList<>();
        for (JsonElement e : array(json, "images")) {
            JsonObject o = e.getAsJsonObject();
            if (!o.has("bufferView")) throw new IOException("textures must be embedded in the GLB");
            JsonObject view = array(json, "bufferViews").get(o.get("bufferView").getAsInt()).getAsJsonObject();
            byte[] bytes = new byte[view.get("byteLength").getAsInt()];
            bin.get(integer(view, "byteOffset", 0), bytes);
            images.add(bytes);
        }

        Map<String, GlbModel.Clip> clips = new LinkedHashMap<>();
        for (JsonElement e : array(json, "animations")) {
            GlbModel.Clip clip = clip(e.getAsJsonObject(), newIndex, nodes, meshes, clips.size());
            clips.put(clip.name(), clip);
        }
        return new GlbModel(nodes, meshes, skins, materials, images, clips);
    }

    private GlbModel.Primitive primitive(JsonObject p) throws IOException {
        JsonObject attr = p.getAsJsonObject("attributes");
        float[] pos = accessor(attr.get("POSITION").getAsInt(), 3);
        int count = pos.length / 3;
        float[] uv = attr.has("TEXCOORD_0") ? accessor(attr.get("TEXCOORD_0").getAsInt(), 2) : new float[count * 2];
        int[] joints = null;
        float[] weights = null;
        if (attr.has("JOINTS_0") && attr.has("WEIGHTS_0")) {
            joints = toInts(accessor(attr.get("JOINTS_0").getAsInt(), 4));
            weights = accessor(attr.get("WEIGHTS_0").getAsInt(), 4);
        }
        int[] indices;
        if (p.has("indices")) {
            indices = toInts(accessor(p.get("indices").getAsInt(), 1));
        } else {
            indices = new int[count];
            for (int i = 0; i < count; i++) indices[i] = i;
        }
        for (int i : indices) if (i < 0 || i >= count) throw new IOException("vertex index out of range");
        float[] nrm = attr.has("NORMAL") ? accessor(attr.get("NORMAL").getAsInt(), 3) : computeNormals(pos, indices);

        JsonArray targets = array(p, "targets");
        GlbModel.Morph[] morphs = new GlbModel.Morph[targets.size()];
        for (int m = 0; m < morphs.length; m++) {
            JsonObject target = targets.get(m).getAsJsonObject();
            float[] dp = target.has("POSITION") ? accessor(target.get("POSITION").getAsInt(), 3) : new float[count * 3];
            float[] dn = target.has("NORMAL") ? accessor(target.get("NORMAL").getAsInt(), 3) : new float[count * 3];
            int moved = 0;
            int[] vertices = new int[count];
            for (int v = 0; v < count; v++) {
                if (Math.abs(dp[v * 3]) + Math.abs(dp[v * 3 + 1]) + Math.abs(dp[v * 3 + 2]) > 1e-6f) vertices[moved++] = v;
            }
            vertices = Arrays.copyOf(vertices, moved);
            float[] sp = new float[moved * 3], sn = new float[moved * 3];
            for (int i = 0; i < moved; i++) {
                System.arraycopy(dp, vertices[i] * 3, sp, i * 3, 3);
                System.arraycopy(dn, vertices[i] * 3, sn, i * 3, 3);
            }
            morphs[m] = new GlbModel.Morph(vertices, sp, sn);
        }
        return new GlbModel.Primitive(count, pos, nrm, uv, joints, weights, indices, morphs, integer(p, "material", -1));
    }

    private GlbModel.Clip clip(JsonObject o, int[] newIndex, GlbModel.Node[] nodes, GlbModel.Mesh[] meshes, int index) throws IOException {
        JsonArray samplers = o.getAsJsonArray("samplers");
        List<GlbModel.Channel> channels = new ArrayList<>();
        float duration = 0;
        for (JsonElement e : o.getAsJsonArray("channels")) {
            JsonObject c = e.getAsJsonObject();
            JsonObject target = c.getAsJsonObject("target");
            if (!target.has("node")) continue;
            int node = newIndex[target.get("node").getAsInt()];
            int path, width;
            switch (target.get("path").getAsString()) {
                case "translation" -> { path = GlbModel.T; width = 3; }
                case "rotation" -> { path = GlbModel.R; width = 4; }
                case "scale" -> { path = GlbModel.S; width = 3; }
                case "weights" -> {
                    path = GlbModel.WEIGHTS;
                    int mesh = nodes[node].mesh();
                    width = mesh < 0 || meshes[mesh].primitives().length == 0 ? 0 : meshes[mesh].primitives()[0].morphs().length;
                }
                default -> { continue; }
            }
            if (width == 0) continue;
            JsonObject s = samplers.get(c.get("sampler").getAsInt()).getAsJsonObject();
            float[] times = accessor(s.get("input").getAsInt(), 1);
            if (times.length == 0) continue;
            float[] values = accessor(s.get("output").getAsInt(), path == GlbModel.WEIGHTS ? 1 : width);
            String interpolation = string(s, "interpolation", "LINEAR");
            if ("CUBICSPLINE".equals(interpolation)) { // keep the key values, drop the tangents
                float[] keys = new float[times.length * width];
                for (int k = 0; k < times.length; k++) System.arraycopy(values, (k * 3 + 1) * width, keys, k * width, width);
                values = keys;
            }
            if (values.length < times.length * width) throw new IOException("animation sampler is too short");
            duration = Math.max(duration, times[times.length - 1]);
            channels.add(new GlbModel.Channel(node, path, times, values, width, "STEP".equals(interpolation)));
        }
        return new GlbModel.Clip(string(o, "name", "clip" + index), duration, channels.toArray(GlbModel.Channel[]::new));
    }

    // ---- accessors ----

    private float[] accessor(int index, int width) throws IOException {
        JsonObject a = array(json, "accessors").get(index).getAsJsonObject();
        int actual = switch (a.get("type").getAsString()) {
            case "SCALAR" -> 1;
            case "VEC2" -> 2;
            case "VEC3" -> 3;
            case "VEC4", "MAT2" -> 4;
            case "MAT3" -> 9;
            default -> 16;
        };
        if (actual != width) throw new IOException("unexpected accessor type " + a.get("type").getAsString());
        int count = a.get("count").getAsInt();
        if (count < 0 || (long) count * width > MAX_ELEMENTS) throw new IOException("accessor is too large");
        int type = a.get("componentType").getAsInt();
        boolean normalized = a.has("normalized") && a.get("normalized").getAsBoolean();
        float[] out = new float[count * width];
        if (a.has("bufferView")) {
            JsonObject view = view(a);
            int stride = integer(view, "byteStride", size(type) * width);
            int base = integer(view, "byteOffset", 0) + integer(a, "byteOffset", 0);
            for (int i = 0; i < count; i++) {
                for (int c = 0; c < width; c++) out[i * width + c] = component(base + i * stride + c * size(type), type, normalized);
            }
        }
        if (a.has("sparse")) {
            JsonObject sparse = a.getAsJsonObject("sparse");
            JsonObject si = sparse.getAsJsonObject("indices"), sv = sparse.getAsJsonObject("values");
            int it = si.get("componentType").getAsInt();
            int ib = integer(view(si), "byteOffset", 0) + integer(si, "byteOffset", 0);
            int vb = integer(view(sv), "byteOffset", 0) + integer(sv, "byteOffset", 0);
            for (int i = 0, m = sparse.get("count").getAsInt(); i < m; i++) {
                int at = (int) component(ib + i * size(it), it, false);
                for (int c = 0; c < width; c++) out[at * width + c] = component(vb + (i * width + c) * size(type), type, normalized);
            }
        }
        return out;
    }

    private JsonObject view(JsonObject owner) {
        return array(json, "bufferViews").get(owner.get("bufferView").getAsInt()).getAsJsonObject();
    }

    private static int size(int type) {
        return switch (type) {
            case 5120, 5121 -> 1;
            case 5122, 5123 -> 2;
            default -> 4;
        };
    }

    /** Integers up to 2^24 survive the trip through float, far above any vertex count accepted here. */
    private float component(int at, int type, boolean normalized) throws IOException {
        return switch (type) {
            case 5120 -> normalized ? Math.max(bin.get(at) / 127f, -1) : bin.get(at);
            case 5121 -> (bin.get(at) & 0xFF) / (normalized ? 255f : 1f);
            case 5122 -> normalized ? Math.max(bin.getShort(at) / 32767f, -1) : bin.getShort(at);
            case 5123 -> (bin.getShort(at) & 0xFFFF) / (normalized ? 65535f : 1f);
            case 5125 -> Integer.toUnsignedLong(bin.getInt(at));
            case 5126 -> bin.getFloat(at);
            default -> throw new IOException("unknown component type " + type);
        };
    }

    private static float[] computeNormals(float[] pos, int[] idx) {
        float[] out = new float[pos.length];
        Vector3f a = new Vector3f(), b = new Vector3f();
        for (int i = 0; i + 2 < idx.length; i += 3) {
            int p = idx[i] * 3, q = idx[i + 1] * 3, r = idx[i + 2] * 3;
            a.set(pos[q] - pos[p], pos[q + 1] - pos[p + 1], pos[q + 2] - pos[p + 2]);
            b.set(pos[r] - pos[p], pos[r + 1] - pos[p + 1], pos[r + 2] - pos[p + 2]);
            a.cross(b);
            for (int v : new int[] {p, q, r}) {
                out[v] += a.x;
                out[v + 1] += a.y;
                out[v + 2] += a.z;
            }
        }
        for (int i = 0; i < out.length; i += 3) {
            float l = (float) Math.sqrt(out[i] * out[i] + out[i + 1] * out[i + 1] + out[i + 2] * out[i + 2]);
            if (l > 0) {
                out[i] /= l;
                out[i + 1] /= l;
                out[i + 2] /= l;
            }
        }
        return out;
    }

    // ---- JSON helpers ----

    private static int[] toInts(float[] f) {
        int[] out = new int[f.length];
        for (int i = 0; i < f.length; i++) out[i] = (int) f[i];
        return out;
    }

    private static JsonArray array(JsonObject o, String key) {
        return o.has(key) ? o.getAsJsonArray(key) : new JsonArray();
    }

    private static int integer(JsonObject o, String key, int fallback) {
        return o.has(key) ? o.get(key).getAsInt() : fallback;
    }

    private static String string(JsonObject o, String key, String fallback) {
        return o.has(key) ? o.get(key).getAsString() : fallback;
    }

    private static float[] floats(JsonObject o, String key, float... fallback) {
        if (!o.has(key)) return fallback;
        JsonArray a = o.getAsJsonArray(key);
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) out[i] = a.get(i).getAsFloat();
        return out;
    }
}
