package dev.liveitems.model;

import java.util.List;
import java.util.Map;

import org.joml.Matrix4f;

/** Immutable model data read from a GLB file. Contains nothing Minecraft-specific. */
public final class GlbModel {
    public static final int T = 0, R = 1, S = 2, WEIGHTS = 3;

    /** Parents always come before children in {@link #nodes}. */
    public record Node(String name, int parent, float[] t, float[] r, float[] s, int mesh, int skin, float[] weights) {}

    public record Skin(int[] joints, Matrix4f[] inverseBind) {}

    /** Only the vertices a morph target really moves are stored. */
    public record Morph(int[] vertices, float[] pos, float[] nrm) {}

    public record Primitive(int vertexCount, float[] pos, float[] nrm, float[] uv, int[] joints, float[] weights,
                            int[] indices, Morph[] morphs, int material) {}

    public record Mesh(Primitive[] primitives, float[] weights) {}

    public record Material(String name, int image, float[] color, boolean blend) {}

    public record Channel(int node, int path, float[] times, float[] values, int width, boolean step) {}

    public record Clip(String name, float duration, Channel[] channels) {}

    public final Node[] nodes;
    public final Mesh[] meshes;
    public final Skin[] skins;
    public final Material[] materials;
    /** Encoded PNG/JPEG bytes. */
    public final List<byte[]> images;
    public final Map<String, Clip> clips;

    GlbModel(Node[] nodes, Mesh[] meshes, Skin[] skins, Material[] materials, List<byte[]> images, Map<String, Clip> clips) {
        this.nodes = nodes;
        this.meshes = meshes;
        this.skins = skins;
        this.materials = materials;
        this.images = images;
        this.clips = clips;
    }

    /** Adds the animations of another file made for the same skeleton; nodes are matched by name. */
    public void addClips(GlbModel other) {
        Map<String, Integer> names = new java.util.HashMap<>();
        for (int i = 0; i < nodes.length; i++) names.putIfAbsent(nodes[i].name, i);
        for (Clip clip : other.clips.values()) {
            List<Channel> channels = new java.util.ArrayList<>();
            for (Channel c : clip.channels) {
                Integer node = names.get(other.nodes[c.node].name);
                if (node == null) continue;
                if (c.path == WEIGHTS) {
                    int mesh = nodes[node].mesh;
                    if (mesh < 0 || meshes[mesh].primitives.length == 0 || meshes[mesh].primitives[0].morphs.length != c.width) continue;
                }
                channels.add(new Channel(node, c.path, c.times, c.values, c.width, c.step));
            }
            if (channels.isEmpty()) continue;
            String name = clip.name;
            for (int i = 2; clips.containsKey(name); i++) name = clip.name + " " + i;
            clips.put(name, new Clip(name, clip.duration, channels.toArray(Channel[]::new)));
        }
    }

    public int triangleCount() {
        int n = 0;
        for (Node node : nodes) {
            if (node.mesh < 0) continue;
            for (Primitive p : meshes[node.mesh].primitives) n += p.indices.length / 3;
        }
        return n;
    }
}
