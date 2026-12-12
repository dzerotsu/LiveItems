package dev.liveitems.model;

import java.util.Arrays;

import org.joml.Matrix4f;
import org.joml.Quaternionf;

/** Local node transforms and morph weights at one moment; can be sampled from a clip, blended and skinned. */
public final class Pose {
    /** Deformed vertices: one array per (node with mesh, primitive) pair, in node order. */
    public record Skinned(float[][] pos, float[][] nrm) {}

    private final GlbModel model;
    private final float[] t, r, s;
    private final float[][] weights;

    public Pose(GlbModel model) {
        this.model = model;
        int n = model.nodes.length;
        t = new float[n * 3];
        r = new float[n * 4];
        s = new float[n * 3];
        weights = new float[n][];
        for (int i = 0; i < n; i++) {
            GlbModel.Node node = model.nodes[i];
            System.arraycopy(node.t(), 0, t, i * 3, 3);
            System.arraycopy(node.r(), 0, r, i * 4, 4);
            System.arraycopy(node.s(), 0, s, i * 3, 3);
            if (node.mesh() >= 0) {
                GlbModel.Mesh mesh = model.meshes[node.mesh()];
                int count = mesh.primitives().length == 0 ? 0 : mesh.primitives()[0].morphs().length;
                float[] base = node.weights() != null ? node.weights() : mesh.weights();
                weights[i] = base == null ? new float[count] : Arrays.copyOf(base, count);
            }
        }
    }

    /** @param skip nodes that keep their resting transform (physics moves them instead), or null */
    public static Pose sample(GlbModel model, GlbModel.Clip clip, float time, boolean[] skip) {
        Pose pose = new Pose(model);
        if (clip == null) return pose;
        for (GlbModel.Channel c : clip.channels()) {
            if (skip != null && skip[c.node()]) continue;
            float[] out = switch (c.path()) {
                case GlbModel.T -> pose.t;
                case GlbModel.R -> pose.r;
                case GlbModel.S -> pose.s;
                default -> pose.weights[c.node()];
            };
            int at = c.path() == GlbModel.WEIGHTS ? 0 : c.node() * c.width();
            float[] times = c.times(), values = c.values();
            int w = c.width();
            int found = Arrays.binarySearch(times, time);
            int k0 = found >= 0 ? found : Math.max(0, -found - 2);
            int k1 = Math.min(times.length - 1, k0 + 1);
            float span = times[k1] - times[k0];
            float f = c.step() || span <= 0 ? 0 : Math.clamp((time - times[k0]) / span, 0f, 1f);
            if (c.path() == GlbModel.R) nlerp(values, k0 * w, values, k1 * w, f, out, at);
            else for (int i = 0; i < w; i++) out[at + i] = values[k0 * w + i] + (values[k1 * w + i] - values[k0 * w + i]) * f;
        }
        return pose;
    }

    /** Moves this pose towards {@code other}; f = 0 keeps this, f = 1 gives other. */
    public Pose blend(Pose other, float f) {
        for (int i = 0; i < t.length; i++) {
            t[i] += (other.t[i] - t[i]) * f;
            s[i] += (other.s[i] - s[i]) * f;
        }
        for (int i = 0; i < r.length; i += 4) nlerp(r, i, other.r, i, f, r, i);
        for (int i = 0; i < weights.length; i++) {
            if (weights[i] == null) continue;
            for (int j = 0; j < weights[i].length; j++) weights[i][j] += (other.weights[i][j] - weights[i][j]) * f;
        }
        return this;
    }

    private static void nlerp(float[] a, int ai, float[] b, int bi, float f, float[] out, int oi) {
        float dot = a[ai] * b[bi] + a[ai + 1] * b[bi + 1] + a[ai + 2] * b[bi + 2] + a[ai + 3] * b[bi + 3];
        float g = dot < 0 ? -f : f;
        float x = a[ai] * (1 - f) + b[bi] * g, y = a[ai + 1] * (1 - f) + b[bi + 1] * g;
        float z = a[ai + 2] * (1 - f) + b[bi + 2] * g, w = a[ai + 3] * (1 - f) + b[bi + 3] * g;
        float l = (float) Math.sqrt(x * x + y * y + z * z + w * w);
        if (l < 1e-8f) l = 1;
        out[oi] = x / l;
        out[oi + 1] = y / l;
        out[oi + 2] = z / l;
        out[oi + 3] = w / l;
    }

    /** Node matrices in model space. */
    public Matrix4f[] globals() {
        int n = model.nodes.length;
        Matrix4f[] global = new Matrix4f[n];
        Quaternionf q = new Quaternionf();
        for (int i = 0; i < n; i++) {
            q.set(r[i * 4], r[i * 4 + 1], r[i * 4 + 2], r[i * 4 + 3]);
            Matrix4f m = new Matrix4f().translationRotateScale(t[i * 3], t[i * 3 + 1], t[i * 3 + 2], q.x, q.y, q.z, q.w,
                    s[i * 3], s[i * 3 + 1], s[i * 3 + 2]);
            int parent = model.nodes[i].parent();
            global[i] = parent < 0 ? m : new Matrix4f(global[parent]).mul(m);
        }
        return global;
    }

    public Skinned skin() {
        return skin(globals());
    }

    public Skinned skin(Matrix4f[] global) {
        int n = model.nodes.length;
        int parts = 0;
        for (GlbModel.Node node : model.nodes) if (node.mesh() >= 0) parts += model.meshes[node.mesh()].primitives().length;
        float[][] pos = new float[parts][], nrm = new float[parts][];
        int part = 0;
        for (int i = 0; i < n; i++) {
            GlbModel.Node node = model.nodes[i];
            if (node.mesh() < 0) continue;
            float[] joints = null;
            if (node.skin() >= 0) {
                GlbModel.Skin skin = model.skins[node.skin()];
                joints = new float[skin.joints().length * 12];
                Matrix4f m = new Matrix4f();
                for (int j = 0; j < skin.joints().length; j++) put(m.set(global[skin.joints()[j]]).mul(skin.inverseBind()[j]), joints, j * 12);
            }
            float[] own = new float[12];
            put(global[i], own, 0);
            for (GlbModel.Primitive p : model.meshes[node.mesh()].primitives()) {
                pos[part] = new float[p.vertexCount() * 3];
                nrm[part] = new float[p.vertexCount() * 3];
                deform(p, weights[i], p.joints() == null ? null : joints, own, pos[part], nrm[part]);
                part++;
            }
        }
        return new Skinned(pos, nrm);
    }

    /** Stores the upper 3x4 part, row by row. */
    private static void put(Matrix4f m, float[] o, int at) {
        o[at] = m.m00(); o[at + 1] = m.m10(); o[at + 2] = m.m20(); o[at + 3] = m.m30();
        o[at + 4] = m.m01(); o[at + 5] = m.m11(); o[at + 6] = m.m21(); o[at + 7] = m.m31();
        o[at + 8] = m.m02(); o[at + 9] = m.m12(); o[at + 10] = m.m22(); o[at + 11] = m.m32();
    }

    private static void deform(GlbModel.Primitive p, float[] morphWeights, float[] joints, float[] own, float[] pos, float[] nrm) {
        float[] basePos = p.pos(), baseNrm = p.nrm();
        boolean copied = false;
        for (int m = 0; m < p.morphs().length && m < morphWeights.length; m++) {
            float w = morphWeights[m];
            GlbModel.Morph morph = p.morphs()[m];
            if (Math.abs(w) < 1e-4f || morph.vertices().length == 0) continue;
            if (!copied) {
                basePos = basePos.clone();
                baseNrm = baseNrm.clone();
                copied = true;
            }
            for (int i = 0; i < morph.vertices().length; i++) {
                int v = morph.vertices()[i] * 3;
                for (int c = 0; c < 3; c++) {
                    basePos[v + c] += morph.pos()[i * 3 + c] * w;
                    baseNrm[v + c] += morph.nrm()[i * 3 + c] * w;
                }
            }
        }
        float[] m = new float[12];
        for (int v = 0; v < p.vertexCount(); v++) {
            float[] use = own;
            if (joints != null) {
                Arrays.fill(m, 0);
                for (int k = 0; k < 4; k++) {
                    float w = p.weights()[v * 4 + k];
                    if (w == 0) continue;
                    int at = p.joints()[v * 4 + k] * 12;
                    for (int c = 0; c < 12; c++) m[c] += joints[at + c] * w;
                }
                use = m;
            }
            int i = v * 3;
            float x = basePos[i], y = basePos[i + 1], z = basePos[i + 2];
            pos[i] = use[0] * x + use[1] * y + use[2] * z + use[3];
            pos[i + 1] = use[4] * x + use[5] * y + use[6] * z + use[7];
            pos[i + 2] = use[8] * x + use[9] * y + use[10] * z + use[11];
            x = baseNrm[i];
            y = baseNrm[i + 1];
            z = baseNrm[i + 2];
            float nx = use[0] * x + use[1] * y + use[2] * z;
            float ny = use[4] * x + use[5] * y + use[6] * z;
            float nz = use[8] * x + use[9] * y + use[10] * z;
            float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
            if (l < 1e-8f) l = 1;
            nrm[i] = nx / l;
            nrm[i + 1] = ny / l;
            nrm[i + 2] = nz / l;
        }
    }
}
