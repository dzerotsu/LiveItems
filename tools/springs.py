"""Describes hair and cloth of an MMD model for dev.liveitems.model.Springs, the solver of the mod, and runs it to record animations."""
import json
import os
import subprocess
import tempfile

import numpy as np
from mathutils import Matrix, Vector
from mathutils.kdtree import KDTree

# name prefix -> (stiffness, drag, bend limit of the first bone, of the others, shape), overridable in the config
# an optional sixth value: "hair" = solved like hair (thin ribbons), "free" = also never pushed by the body (tails, ears)
# long chains need drag > 1.4 * sqrt(stiffness), or every bone makes the trembling of the one above it bigger
# shape: 1 = the modelled shape already accounts for gravity (skirts, styled strands), 0 = hangs freely (braids, sleeves)
DEFAULTS = {
    "辫": (0.002, 0.05, 80, 22, 0), "髮": (0.05, 0.10, 50, 25, 1), "髪": (0.03, 0.10, 60, 30, 1), "裙": (0.012, 0.12, 60, 22, 1),
    "后摆": (0.006, 0.10, 45, 25, 1), "袖": (0.002, 0.10, 130, 35, 0), "蝴蝶结": (0.15, 0.15, 20, 20, 1), "流苏": (0.004, 0.06, 70, 35, 0),
}
FALLBACK = (0.02, 0.10, 70, 30, 1)

def extract(objects, arm, skip=(), overrides=None, drop=()):
    """Reads MMD rigid bodies and joints into the description that is saved next to the GLB."""
    table = {**DEFAULTS, **(overrides or {})}
    rigids = [o for o in objects if o.mmd_type == "RIGID_BODY" and o.mmd_rigid.bone in arm.data.bones]
    to_arm = arm.matrix_world.inverted()
    colliders, groups = [], []
    for o in rigids:
        if o.mmd_rigid.type != "0":
            continue
        low = [min(c[i] for c in o.bound_box) for i in range(3)]
        high = [max(c[i] for c in o.bound_box) for i in range(3)]
        half = [(h - l) / 2 for l, h in zip(low, high)]
        axis = max(range(3), key=lambda i: half[i])
        radius = sum(half[i] for i in range(3) if i != axis) / 2
        offset = Vector((0, 0, 0))
        offset[axis] = max(0, half[axis] - radius)
        local = arm.data.bones[o.mmd_rigid.bone].matrix_local.inverted() @ to_arm @ o.matrix_world
        colliders.append({"bone": o.mmd_rigid.bone, "a": list(local @ -offset), "b": list(local @ offset), "radius": radius})
        groups.append(o)
    bones, index = [], {}
    moving = {o.mmd_rigid.bone: o for o in rigids if o.mmd_rigid.type != "0" and not o.mmd_rigid.bone.startswith(tuple(skip))
              and not any(d in o.mmd_rigid.bone for d in drop)}
    for bone in arm.data.bones:  # parents first
        o = moving.get(bone.name)
        if o is None:
            continue
        child = next((c for c in bone.children if c.name in moving), None)
        tail = bone.matrix_local.inverted() @ (child.head_local if child else bone.tail_local)
        if tail.length < 1e-4:
            continue
        key = next((k for k in sorted(table, key=len, reverse=True) if bone.name.startswith(k)), None)
        values = table[key] if key else FALLBACK
        stiffness, drag, first, rest, shape = values[:5]
        strand, free = len(values) > 5, "free" in values[5:]
        mask = o.mmd_rigid.collision_group_mask  # True = does not collide
        # hands would fling hair around; a free-hanging braid must not slip through any part of the body
        hits = [i for i, c in enumerate(groups) if not c.mmd_rigid.bone.startswith(("手首", "ひじ"))
                and (not mask[c.mmd_rigid.collision_group_number] or (shape == 0 and bone.name.startswith("辫")))]
        index[bone.name] = len(bones)
        bones.append({"bone": bone.name, "tail": list(tail), "stiffness": stiffness, "drag": drag, "shape": shape,
                      "limit": rest if bone.parent and bone.parent.name in index else first,
                      "radius": min(0.02, min(o.dimensions) / 2), "colliders": [] if free else hits, "strand": strand})
    links = set()
    for j in objects:
        c = j.rigid_body_constraint if j.mmd_type == "JOINT" else None
        if not c or not c.object1 or not c.object2:
            continue
        a, b = c.object1.mmd_rigid.bone, c.object2.mmd_rigid.bone
        if a in index and b in index and arm.data.bones[a].parent != arm.data.bones[b] and arm.data.bones[b].parent != arm.data.bones[a]:
            links.add(tuple(sorted((index[a], index[b]))))
    return {"bones": bones, "colliders": colliders, "links": sorted(links)}


def fit(data, arm, mesh, spheres=110, recoil=None):
    """Takes real sizes from the mesh: the thickness of strands, and spheres where clothes and bows stick out of the rigid bodies."""
    rest = {b.name: b.matrix_local for b in arm.data.bones}
    simulated = {b["bone"]: b for b in data["bones"]}
    linked = {i for l in data["links"] for i in l}
    for i, b in enumerate(data["bones"]):
        b["hair"] = any(c in b["bone"] for c in ("辫", "髮", "髪", "Hair"))  # Hair.java, without contacts with cloth
        if b["hair"]:
            b["drag"] = 0.2  # chosen by eye in the lab (lab.ps1)
        b["hair"] |= b.pop("strand")
        if b["hair"] and recoil is not None:
            b["recoil"] = recoil
        b["outer"] = i in linked and b["shape"] == 1  # skirts: everything else stays outside of them

    names = [g.name for g in mesh.vertex_groups]
    count = len(mesh.data.vertices)
    points = np.empty(count * 3)
    mesh.data.vertices.foreach_get("co", points)
    to_arm = np.array(arm.matrix_world.inverted() @ mesh.matrix_world)
    points = points.reshape(-1, 3) @ to_arm[:3, :3].T + to_arm[:3, 3]
    normals = np.array([v.normal for v in mesh.data.vertices]) @ to_arm[:3, :3].T
    owner = [max(((g.weight, names[g.group]) for g in v.groups if names[g.group] in rest), default=(0, ""))[1] for v in mesh.data.vertices]
    used = {v for p in mesh.data.polygons for v in p.vertices}

    by_bone = {}
    for i, n in enumerate(owner):
        if i in used:
            by_bone.setdefault(n, []).append(i)
    for i, b in enumerate(data["bones"]):
        own = by_bone.get(b["bone"])
        if i in linked or not own or b["hair"]:
            b["thick"] = b["radius"]
            continue
        a, t = np.array(rest[b["bone"]].translation), np.array(rest[b["bone"]] @ Vector(b["tail"]))
        d = np.linalg.norm(points[own] - nearest(points[own], a, t), axis=1)
        b["thick"] = float(np.clip(np.percentile(d, 75), b["radius"], 0.05))

    # arms are left out: they would fling hair and sleeves around; below the knee the rigid bodies are good enough
    ignored = ("ひじ", "手", "腕捩", "親指", "人指", "中指", "薬指", "小指", "ひざ", "足首", "つま先", "足先", "目", "両目")
    soft = {n for n, b in simulated.items() if b["stiffness"] < 0.1}
    body = np.array([i for i, n in enumerate(owner) if i in used and n and n not in soft and not n.startswith(ignored)])
    skin, out = points[body], normals[body]
    depth = np.full(len(body), np.inf)
    for c in data["colliders"]:
        m = rest[c["bone"]]
        depth = np.minimum(depth, np.linalg.norm(skin - nearest(skin, np.array(m @ Vector(c["a"])), np.array(m @ Vector(c["b"]))), axis=1) - c["radius"])
    bare = np.nonzero(depth > 0.008)[0]
    tree = KDTree(len(skin))
    for i, p in enumerate(skin):
        tree.insert(p, i)
    tree.balance()
    candidates = []
    for i in bare[::max(1, len(bare) // 900)]:
        for r in (0.09, 0.07, 0.05, 0.035, 0.022):
            center = skin[i] - out[i] * r
            if tree.find(center)[2] >= 0.85 * r:
                candidates.append((center, r, i))
        candidates.append((skin[i], 0.012, i))  # thin things such as ribbons
    covers = [set(bare[np.linalg.norm(skin[bare] - c, axis=1) - r < 0.006]) for c, r, _ in candidates]
    left, added = set(bare), []
    while left and len(added) < spheres:
        best = max(range(len(candidates)), key=lambda k: len(covers[k] & left))
        gain = len(covers[best] & left)
        if gain < 6:
            break
        left -= covers[best]
        center, r, i = candidates[best]
        bone = owner[body[i]]
        local = rest[bone].inverted() @ Vector(center)
        added.append(len(data["colliders"]))
        data["colliders"].append({"bone": bone, "a": list(local), "b": list(local), "radius": float(r)})
    for b in data["bones"]:
        if b["bone"] in soft and not b["hair"]:
            b["colliders"] = b["colliders"] + added
    print("FIT", len(bare), "vertices outside of the rigid bodies,", len(added), "spheres,", len(left), "still outside; thickness",
          {k: round(max(b["thick"] for b in data["bones"] if b["bone"].startswith(k)), 3) for k in ("袖",) if any(b["bone"].startswith(k) for b in data["bones"])})


def nearest(p, a, b):
    ab = b - a
    d = ab @ ab
    t = np.clip((p - a) @ ab / d, 0, 1) if d > 1e-12 else np.zeros(len(p))
    return a + t[:, None] * ab


def bake(data, arm, clips, java, classpath, substeps):
    """clips: {name: [{bone: matrix}]} without physics. Runs the solver of the mod and returns the same with physics."""
    bones = list(arm.data.bones)
    index = {b.name: i for i, b in enumerate(bones)}
    up = np.array([[1, 0, 0, 0], [0, 0, 1, 0], [0, -1, 0, 0], [0, 0, 0, 1]], dtype=float)  # z up -> y up
    with tempfile.TemporaryDirectory() as folder:
        path = lambda n: os.path.join(folder, n)
        for i, frames in enumerate(clips.values()):
            m = np.array([[f[b.name] for b in bones] for f in frames], dtype=float)
            (up @ m).astype("<f4").tofile(path(f"{i}.in"))
        head = {"names": [b.name for b in bones], "parents": [index[b.parent.name] if b.parent else -1 for b in bones],
                "bind": (up @ np.array([b.matrix_local for b in bones])).reshape(-1).tolist(), "clips": len(clips), "substeps": substeps, "physics": data}
        with open(path("bake.json"), "w", encoding="utf-8") as f:
            json.dump(head, f)
        tool = os.path.join(os.path.dirname(os.path.abspath(__file__)), "BakePhysics.java")
        subprocess.run([java, "-cp", classpath, tool, folder], check=True)
        result = {}
        for i, (name, frames) in enumerate(clips.items()):
            m = up.T @ np.fromfile(path(f"{i}.out"), dtype="<f4").astype(float).reshape(len(frames), len(bones), 4, 4)
            result[name] = [{b.name: Matrix(f[k]) for k, b in enumerate(bones)} for f in m]
        return result
