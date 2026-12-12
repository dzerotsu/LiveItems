import java.nio.*;
import java.nio.file.*;

import org.joml.*;
import com.google.gson.*;
import dev.liveitems.model.Springs;

/** Called by springs.py: plays clips without physics through the solver of the mod. Matrices are row by row, y up. */
public class BakePhysics {
    public static void main(String[] a) throws Exception {
        Path folder = Path.of(a[0]);
        JsonObject o = JsonParser.parseString(Files.readString(folder.resolve("bake.json"))).getAsJsonObject();
        Gson gson = new Gson();
        String[] names = gson.fromJson(o.get("names"), String[].class);
        int n = names.length, substeps = o.get("substeps").getAsInt();
        float[] bind = gson.fromJson(o.get("bind"), float[].class);
        Springs.Spec spec = Springs.Spec.parse(o.getAsJsonObject("physics"),
                new Springs.Skeleton(names, gson.fromJson(o.get("parents"), int[].class), matrices(FloatBuffer.wrap(bind), n)));
        for (int c = 0; c < o.get("clips").getAsInt(); c++) {
            FloatBuffer in = ByteBuffer.wrap(Files.readAllBytes(folder.resolve(c + ".in"))).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer();
            ByteBuffer out = ByteBuffer.allocate(in.capacity() * 4).order(ByteOrder.LITTLE_ENDIAN);
            Springs springs = new Springs(spec);
            while (in.hasRemaining()) {
                Matrix4f[] pose = matrices(in, n), moved = null;
                for (int s = 0; s < substeps; s++) {
                    moved = new Matrix4f[n];
                    for (int i = 0; i < n; i++) moved[i] = new Matrix4f(pose[i]);
                    springs.apply(moved, new Quaternionf(), new Vector3f(), Springs.STEP, Springs.WEIGHT, Springs.WEIGHT, 1, true);
                }
                for (Matrix4f m : moved) for (int row = 0; row < 4; row++) for (int col = 0; col < 4; col++) out.putFloat(m.get(col, row));
            }
            Files.write(folder.resolve(c + ".out"), out.array());
        }
    }

    static Matrix4f[] matrices(FloatBuffer in, int n) {
        Matrix4f[] out = new Matrix4f[n];
        for (int i = 0; i < n; i++) {
            out[i] = new Matrix4f();
            for (int row = 0; row < 4; row++) for (int col = 0; col < 4; col++) out[i].set(col, row, in.get());
            out[i].determineProperties();
        }
        return out;
    }
}