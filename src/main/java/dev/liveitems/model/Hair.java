package dev.liveitems.model;

import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Strands of hair. From "Fast Simulation of Inextensible Hair and Fur" (Müller, Kim, Chentanez 2012): they never stretch after
 * a single pass from root to tip, and each correction goes back into the speed of the joint above. As in KawaiiPhysics,
 * touching something takes away only the speed into it.
 */
final class Hair extends Strands {
    /** The fastest a point moves per step. */
    private static final float MAX_SPEED = 0.04f;

    Hair(Springs.Spec spec) {
        super(spec);
    }

    @Override
    void step(float gravity) {
        Vector3f head = new Vector3f(), rest = new Vector3f(), target = new Vector3f(), v = new Vector3f(), free = new Vector3f();
        Quaternionf turn = new Quaternionf();
        for (int n = 0; n < work.length; n++) {
            int i = spec.spring[n];
            if (i == -2) continue;
            Matrix4f parent = work[spec.parents[n]], m = work[n];
            parent.mul(local[n], m);
            if (i == -1) continue;
            m.getTranslation(head);
            m.transformDirection(spec.tail[i], rest).normalize();
            float length = spec.length[i];
            if (!started) {
                now[i].set(rest).mul(length).add(head);
                before[i].set(now[i]);
                way[i].set(rest);
            }
            // momentum
            target.set(now[i]).sub(before[i]).mul(1 - spec.drag[i]);
            float speed = target.length();
            if (speed > MAX_SPEED) target.mul(MAX_SPEED / speed);
            target.add(now[i]);
            // the modelled shape
            v.set(rest).mul(length).add(head).sub(now[i]);
            target.add(v.mul(spec.stiffness[i]));
            // gravity, without what the modelled shape already contains
            parent.transformDirection(spec.sag[i], v).negate().add(0, -1, 0);
            target.add(v.mul(GRAVITY * gravity));
            for (int k = 0; k < spec.hits[i].length; k++) {
                int c = spec.hits[i][k];
                Springs.closest(target, capA[c], capB[c], v);
                float d = v.distance(target), r = spec.hitRadius[i][k];
                if (d < r && d > 1e-6f) target.sub(v).mul(r / d).add(v);
            }
            free.set(target);
            target.sub(head);
            if (target.lengthSquared() < 1e-12f) target.set(rest);
            target.normalize();
            if (spec.above[i] >= 0) before[spec.above[i]].add(v.set(target).mul(length).add(head).sub(free).mul(spec.recoil[i]));
            if (target.dot(rest) < Math.cos(spec.limit[i])) {
                rest.cross(target, v);
                if (v.length() > 1e-6f) turn.rotationAxis(spec.limit[i], v.normalize()).transform(rest, target);
                else target.set(rest);
            }
            before[i].set(now[i]);
            now[i].set(target).mul(length).add(head);
            wayBefore[i].set(way[i]);
            way[i].set(target);
            aim(m, rest, target, turn);
        }
    }
}