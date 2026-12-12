"""Builds the mod's own sample figure, a little wisp in a wizard hat: blender --background --python tools/make_wisp.py"""
import json
import math
import os

import bmesh
import bpy
from mathutils import Euler, Matrix, Vector

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "src", "main", "resources", "assets", "liveitems", "liveitems", "wisp.glb")
PICTURE = os.path.join(ROOT, "scenes", "preview_wisp.png")

bpy.ops.wm.read_homefile(use_empty=True)
scene = bpy.context.scene
scene.render.fps = 30


def material(name, color):
    m = bpy.data.materials.new(name)
    if m.node_tree is None:
        m.use_nodes = True
    bsdf = next((n for n in m.node_tree.nodes if n.type == "BSDF_PRINCIPLED"), None)
    if bsdf is None:
        bsdf = m.node_tree.nodes.new("ShaderNodeBsdfPrincipled")
        out = next((n for n in m.node_tree.nodes if n.type == "OUTPUT_MATERIAL"), None) or m.node_tree.nodes.new("ShaderNodeOutputMaterial")
        m.node_tree.links.new(bsdf.outputs[0], out.inputs[0])
    bsdf.inputs["Base Color"].default_value = (*color, 1)
    m.diffuse_color = (*color, 1)
    return m


BODY, HAT, GOLD, DARK, BLUSH = (material(*m) for m in (
    ("body", (0.42, 0.85, 0.92)), ("hat", (0.13, 0.09, 0.36)), ("gold", (0.95, 0.62, 0.12)), ("dark", (0.02, 0.02, 0.06)), ("blush", (0.95, 0.4, 0.5))))
MATERIALS = [BODY, HAT, GOLD, DARK, BLUSH]
mesh = bpy.data.meshes.new("wisp")
for m in MATERIALS:
    mesh.materials.append(m)
bm = bmesh.new()
layer = bm.verts.layers.deform.verify()
GROUPS = ["body", "arm.L", "arm.R", "tassel0", "tassel1", "tassel2", "tassel3"]


def lathe(profile, mat, weight, segments=20, matrix=Matrix()):
    """profile: (radius, height) pairs; weight: function of the untransformed point giving {group: weight}."""
    rings = []
    for r, z in profile:
        ring = []
        for i in range(segments):
            a = 2 * math.pi * i / segments
            p = Vector((r * math.cos(a), r * math.sin(a), z))
            v = bm.verts.new(matrix @ p)
            for g, w in weight(p).items():
                v[layer][GROUPS.index(g)] = w
            ring.append(v)
        rings.append(ring)
    for a, b in zip(rings, rings[1:]):
        for i in range(segments):
            f = bm.faces.new((a[i], a[(i + 1) % segments], b[(i + 1) % segments], b[i]))
            f.material_index = MATERIALS.index(mat)
            f.smooth = True


def ball(center, radius, mat, group, squash=(1, 1, 1), segments=14):
    profile = [(max(1e-4, math.sin(t)), -math.cos(t)) for t in (math.pi * i / 8 for i in range(9))]
    lathe(profile, mat, lambda p: {group: 1}, segments, Matrix.Translation(center) @ Matrix.Diagonal((*[radius * s for s in squash], 1)))


def whole(p):
    return {"body": 1}


lathe([(0.001, 0), (0.10, 0.03), (0.19, 0.12), (0.25, 0.27), (0.265, 0.42), (0.24, 0.57), (0.16, 0.68), (0.001, 0.72)], BODY, whole)
for side in (-1, 1):
    ball((side * 0.09, -0.235, 0.46), 0.034, DARK, "body", (1, 0.6, 1.5))
    ball((side * 0.098, -0.252, 0.48), 0.011, GOLD, "body")
    ball((side * 0.155, -0.2, 0.395), 0.03, BLUSH, "body", (1.2, 0.5, 0.6))
    group = "arm.L" if side > 0 else "arm.R"
    ball((side * 0.30, -0.03, 0.30), 0.062, BODY, group, (1.5, 1, 1))
# hat: brim, band, bent cone
tilt = Matrix.Translation((0, 0.01, 0.60)) @ Matrix.Rotation(math.radians(8), 4, "X")
lathe([(0.17, -0.01), (0.34, 0.0), (0.345, 0.015), (0.2, 0.035)], HAT, whole, 24, tilt)
lathe([(0.205, 0.03), (0.207, 0.075), (0.19, 0.08)], GOLD, whole, 24, tilt)
lathe([(0.2, 0.06), (0.155, 0.17), (0.09, 0.29), (0.035, 0.37), (0.001, 0.40)], HAT, whole, 20, tilt)
# cord with a tassel hanging from the tip, four bones of 0.07
TIP = tilt @ Vector((0, 0, 0.385))
START = TIP + Vector((0.05, 0, 0))
cord = Matrix.Translation(START)


def cord_weight(p):
    t = min(3.999, max(0, -p.z / 0.07))
    i = int(t)
    f = t - i
    if f > 0.5 and i < 3:
        return {f"tassel{i}": 1.5 - f, f"tassel{i + 1}": f - 0.5}
    if f < 0.5 and i > 0:
        return {f"tassel{i}": 0.5 + f, f"tassel{i - 1}": 0.5 - f}
    return {f"tassel{i}": 1}


lathe([(0.009, -0.024 * i) for i in range(10)], GOLD, cord_weight, 8, cord)
lathe([(0.001, -0.205), (0.025, -0.215), (0.02, -0.235), (0.035, -0.29), (0.001, -0.292)], GOLD, cord_weight, 10, cord)
bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
bm.to_mesh(mesh)
bm.free()
obj = bpy.data.objects.new("wisp", mesh)
scene.collection.objects.link(obj)
for g in GROUPS:
    obj.vertex_groups.new(name=g)

rig = bpy.data.objects.new("rig", bpy.data.armatures.new("rig"))
scene.collection.objects.link(rig)
bpy.context.view_layer.objects.active = rig
bpy.ops.object.mode_set(mode="EDIT")


def bone(name, head, tail, parent=None):
    b = rig.data.edit_bones.new(name)
    b.head, b.tail = head, tail
    b.parent = rig.data.edit_bones.get(parent) if parent else None


bone("root", (0, 0, 0), (0, 0, 0.1))
bone("body", (0, 0, 0.05), (0, 0, 0.5), "root")
bone("arm.L", (0.22, -0.02, 0.33), (0.38, -0.04, 0.28), "body")
bone("arm.R", (-0.22, -0.02, 0.33), (-0.38, -0.04, 0.28), "body")
for i in range(4):
    bone(f"tassel{i}", START - Vector((0, 0, 0.07 * i)), START - Vector((0, 0, 0.07 * (i + 1))), f"tassel{i - 1}" if i else "body")
bpy.ops.object.mode_set(mode="OBJECT")
obj.parent = rig
obj.modifiers.new("Armature", "ARMATURE").object = rig
for pb in rig.pose.bones:
    pb.rotation_mode = "XYZ"


def clip(name, length, motion):
    """motion(t in 0..1) -> {bone: ((rotation in degrees), (location))}; the tassel lags behind the body."""
    data = rig.animation_data or rig.animation_data_create()
    data.action = bpy.data.actions.new(name)
    lean = [motion(f % length / length)["body"][0] for f in range(length + 1)]
    for f in range(0, length + 1, 2):
        pose = dict(motion(f / length))
        for i in range(4):
            late = lean[max(0, f - 3 * (i + 1))] if f > 3 * (i + 1) else lean[0]
            before = lean[max(0, f - 3 * (i + 2))] if f > 3 * (i + 2) else lean[0]
            pose[f"tassel{i}"] = (tuple(-(a if i == 0 else 0) + (a - b) * 0.8 for a, b in zip(late, before)), (0, 0, 0))
        for b, (r, l) in pose.items():
            pb = rig.pose.bones[b]
            pb.rotation_euler = Euler([math.radians(v) for v in r])
            pb.location = l
            pb.keyframe_insert("rotation_euler", frame=f)
            pb.keyframe_insert("location", frame=f)
    action, slot = data.action, data.action_slot
    data.action = None
    track = data.nla_tracks.new()
    track.name = name
    strip = track.strips.new(name, 0, action)
    strip.action_slot = slot
    track.mute = True


def wave(x):
    return math.sin(2 * math.pi * x)


def bump(t):
    return math.sin(math.pi * t) ** 0.5 if 0 < t < 1 else 0


clip("idle", 120, lambda t: {"root": ((0, 0, 0), (0, 0.03 + 0.03 * wave(t), 0)), "body": ((3 * wave(t + 0.2), 0, 4 * wave(t)), (0, 0, 0)),
                             "arm.L": ((0, 0, 10 * wave(t)), (0, 0, 0)), "arm.R": ((0, 0, -10 * wave(t)), (0, 0, 0))})
clip("wave", 70, lambda t: {"root": ((0, 0, 0), (0, 0.03 + 0.05 * bump(t), 0)), "body": ((0, 0, -9 * bump(t)), (0, 0, 0)),
                            "arm.L": ((0, 0, 70 * bump(t) + 25 * wave(4 * t) * bump(t)), (0, 0, 0)), "arm.R": ((0, 0, 0), (0, 0, 0))})
clip("spin", 50, lambda t: {"root": ((0, 360 * (t * t * (3 - 2 * t)), 0), (0, 0.03 + 0.16 * math.sin(math.pi * t), 0)), "body": ((0, 0, 8 * wave(t)), (0, 0, 0)),
                            "arm.L": ((0, 0, 50 * bump(t)), (0, 0, 0)), "arm.R": ((0, 0, -50 * bump(t)), (0, 0, 0))})
clip("shock", 36, lambda t: {"root": ((0, 0, 0), (0, 0.03 + 0.12 * abs(wave(t)) * (1 - t), 0)), "body": ((-14 * bump(t), 3 * wave(6 * t) * (1 - t), 0), (0, 0, 0)),
                             "arm.L": ((0, 0, 80 * bump(t)), (0, 0, 0)), "arm.R": ((0, 0, -80 * bump(t)), (0, 0, 0))})
for pb in rig.pose.bones:
    pb.rotation_euler = (0, 0, 0)
    pb.location = (0, 0, 0)

os.makedirs(os.path.dirname(OUT), exist_ok=True)
for o in (rig, obj):
    o.select_set(True)
bpy.ops.export_scene.gltf(filepath=OUT, export_format="GLB", use_selection=True, export_animation_mode="NLA_TRACKS", export_force_sampling=True,
                          export_optimize_animation_size=True, export_extras=False)

# local space of a bone: Y runs along it
inverse = rig.data.bones["body"].matrix_local.inverted()
physics = {
    "bones": [{"bone": f"tassel{i}", "tail": [0, 0.07, 0], "stiffness": 0.004, "drag": 0.05, "shape": 0, "limit": 85 if i == 0 else 45,
               "radius": 0.012, "colliders": [0, 1]} for i in range(4)],
    "colliders": [{"bone": "body", "a": list(inverse @ Vector((0, 0, 0.2))), "b": list(inverse @ Vector((0, 0, 0.5))), "radius": 0.25},
                  {"bone": "body", "a": list(inverse @ (tilt @ Vector((0, 0, 0.03)))), "b": list(inverse @ (tilt @ Vector((0, 0, 0.3)))), "radius": 0.07}],
    "links": [],
}
with open(OUT.replace(".glb", ".physics.json"), "w", encoding="utf-8") as f:
    json.dump(physics, f)
with open(OUT.replace(".glb", ".json"), "w", encoding="utf-8") as f:
    json.dump({"title": "Огонёк", "item": "minecraft:totem_of_undying", "model": "wisp.glb", "gui": "model",
               "animations": {"idle": "idle", "equip": "wave", "use": "wave", "swing": {"clip": "spin", "speed": 1.4}, "hurt": "shock",
                              "totem_pop": {"clip": "spin", "speed": 1}}}, f, ensure_ascii=False, indent=2)

scene.render.engine = "BLENDER_WORKBENCH"
scene.display.shading.color_type = "MATERIAL"
scene.render.resolution_x = scene.render.resolution_y = 500
cam = bpy.data.objects.new("Cam", bpy.data.cameras.new("Cam"))
scene.collection.objects.link(cam)
scene.camera = cam
cam.data.type = "ORTHO"
cam.data.ortho_scale = 1.3
yaw = math.radians(25)
cam.location = (5 * math.sin(yaw), -5 * math.cos(yaw), 0.5)
cam.rotation_euler = (math.pi / 2, 0, yaw)
scene.render.filepath = PICTURE
bpy.ops.render.render(write_still=True)
print("DONE", os.path.getsize(OUT))
