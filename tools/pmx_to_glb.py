"""Convert an MMD model (PMX) plus motions (VMD) into animated GLB files for the LiveItems mod.

blender --background --python tools/pmx_to_glb.py -- <config.json>

config.json:
{
  "pmx": "C:/.../model.pmx",
  "out": "C:/.../raiden.glb",          high detail; raiden_low.glb is written next to it
  "blend": "C:/.../raiden.blend",      optional: scene to look at in the Blender window
  "texture_size": 1024,
  "mid_triangles": 13000,           optional: raiden_mid.glb, the face keeps its full detail and expressions
  "low_triangles": 6000,
  "clips": {"shy": {"vmd": "C:/.../shy.vmd", "face": {"困る": 0.7}}},
  "physics": {"尾": [0.05, 0.1, 25, 12, 1]},   optional: name prefix -> the values of springs.DEFAULTS
  "recoil": 0,                         optional: hair comes to a complete rest; without it 1, livelier but may tremble
  "physics_drop": ["錘"],               optional: simulated bones with this text in the name are left out
  "reshape": {"尾_{}_1": [-11, 0, 10]},  optional: bends a chain that is modelled straight, degrees per bone around the x axis
  "idle_from": "shy"                   the idle stance is the first frame of this clip
}
"""
import json
import math

import bmesh
import os
import sys

import addon_utils
import bpy
from mathutils import Euler, Matrix, Vector

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import springs

FPS = 30
IDLE_FRAMES = 120
BLINK = "まばたき"
# frames before every clip in which hair and cloth fall into place
SETTLE = 60

cfg = json.load(open(sys.argv[sys.argv.index("--") + 1], encoding="utf-8"))
addon_utils.enable("bl_ext.blender_org.mmd_tools", default_set=True)
bpy.ops.wm.read_homefile(use_empty=True)
bpy.ops.mmd_tools.import_model(filepath=cfg["pmx"], scale=0.08, types={"MESH", "ARMATURE", "MORPHS", "PHYSICS"})
scene = bpy.context.scene
scene.render.fps = FPS
root = next(o for o in bpy.data.objects if o.mmd_type == "ROOT")
arm = next(o for o in bpy.data.objects if o.type == "ARMATURE")
mesh = next(o for o in bpy.data.objects if o.type == "MESH" and o.parent == arm and o.mmd_type == "NONE")
keys = mesh.data.shape_keys
for pb in arm.pose.bones:
    pb.rotation_mode = "QUATERNION"


# ---- materials: plain texture, no MMD node groups ----

def simplify_materials():
    hidden = set()
    for index, slot in enumerate(mesh.material_slots):
        mat = slot.material
        mmd = mat.mmd_material
        image = next((n.image for n in mat.node_tree.nodes if n.type == "TEX_IMAGE" and n.name == "mmd_base_tex" and n.image), None)
        alpha = mmd.alpha
        print("MATERIAL", index, mat.name, image.name if image else None, "alpha", round(alpha, 2), "diffuse", [round(c, 2) for c in mmd.diffuse_color])
        if alpha < 0.02:
            hidden.add(index)
            continue
        tree = mat.node_tree
        tree.nodes.clear()
        out = tree.nodes.new("ShaderNodeOutputMaterial")
        bsdf = tree.nodes.new("ShaderNodeBsdfPrincipled")
        bsdf.inputs["Roughness"].default_value = 1
        bsdf.inputs["Specular IOR Level"].default_value = 0
        tree.links.new(bsdf.outputs[0], out.inputs[0])
        if image:
            tex = tree.nodes.new("ShaderNodeTexImage")
            tex.image = image
            tree.links.new(tex.outputs["Color"], bsdf.inputs["Base Color"])
        else:
            bsdf.inputs["Base Color"].default_value = (*mmd.diffuse_color, 1)
        if alpha < 0.98:
            bsdf.inputs["Alpha"].default_value = alpha
    if hidden:
        bpy.ops.object.select_all(action="DESELECT")
        bpy.context.view_layer.objects.active = mesh
        mesh.select_set(True)
        bpy.ops.object.mode_set(mode="EDIT")
        bpy.ops.mesh.select_all(action="DESELECT")
        bpy.ops.object.mode_set(mode="OBJECT")
        for poly in mesh.data.polygons:
            poly.select = poly.material_index in hidden
        bpy.ops.object.mode_set(mode="EDIT")
        bpy.ops.mesh.delete(type="FACE")
        bpy.ops.object.mode_set(mode="OBJECT")


def resize_textures(limit):
    for image in bpy.data.images:
        if image.type != "IMAGE" or max(image.size) == 0:
            continue
        w, h = image.size
        f = min(1, limit / max(w, h))
        if f < 1:
            image.scale(max(1, int(w * f)), max(1, int(h * f)))
        image.pack()


def only(obj):
    bpy.ops.object.select_all(action="DESELECT")
    obj.select_set(True)
    bpy.context.view_layer.objects.active = obj


def reshape(pattern, angles):
    """Changes the rest pose of a straight chain together with its vertices, before anything is recorded."""
    names = [pattern.format(i) for i in range(len(angles))]
    old = {n: arm.data.bones[n].matrix_local.copy() for n in names}
    new, turn, at = {}, 0, old[names[0]].translation.copy()
    for i, n in enumerate(names):
        turn += math.radians(angles[i])
        rotation = Matrix.Rotation(turn, 4, "X")
        new[n] = Matrix.Translation(at) @ rotation @ Matrix.Translation(-old[n].translation) @ old[n]
        if i + 1 < len(names):
            at = at + rotation.to_3x3() @ (old[names[i + 1]].translation - old[n].translation)
    to_arm = arm.matrix_world.inverted() @ mesh.matrix_world
    move = {mesh.vertex_groups[n].index: to_arm.inverted() @ new[n] @ old[n].inverted() @ to_arm for n in names if n in mesh.vertex_groups}
    changed = {}
    for v in mesh.data.vertices:
        total = sum(g.weight for g in v.groups)
        own = [(g.weight / total, move[g.group]) for g in v.groups if g.group in move and g.weight > 0]
        if own:
            changed[v.index] = own
    for block in [mesh.data.vertices] + [k.data for k in keys.key_blocks]:
        for i, own in changed.items():
            p = block[i].co.copy()
            block[i].co = p + sum((w * (m @ p - p) for w, m in own), Vector((0, 0, 0)))
    only(arm)
    bpy.ops.object.mode_set(mode="EDIT")
    for n in names:
        arm.data.edit_bones[n].use_connect = False
        for child in arm.data.edit_bones[n].children:
            child.use_connect = False
    for n in names:
        arm.data.edit_bones[n].matrix = new[n]
    bpy.ops.object.mode_set(mode="OBJECT")
    print("RESHAPED", pattern, len(changed), "vertices")


# ---- animation ----
# Every clip is played once with rigid-body physics, the resulting bone matrices are recorded, and at the end
# plain keyframes without any IK, constraints or physics are written from them.

recorded = {}  # clip name -> list of {bone name: pose matrix}


def select_root():
    bpy.ops.object.select_all(action="DESELECT")
    root.select_set(True)
    bpy.context.view_layer.objects.active = root


def reset():
    for pb in arm.pose.bones:
        pb.matrix_basis.identity()
    for k in keys.key_blocks[1:]:
        k.value = 0


def new_action(owner, name):
    data = owner.animation_data or owner.animation_data_create()
    data.action = None
    data.action = bpy.data.actions.new(name)


def take_physics():
    """Keeps only a description of the MMD rigid bodies; Blender's own simulation shakes at this scale."""
    data = springs.extract(list(bpy.data.objects), arm, cfg.get("physics_skip", ["胸", "おっぱい"]), cfg.get("physics"), cfg.get("physics_drop", ["錘"]))
    springs.fit(data, arm, mesh, recoil=cfg.get("recoil"))
    for o in list(bpy.data.objects):
        if o not in (root, arm, mesh):
            bpy.data.objects.remove(o)
    print("PHYSICS", len(data["bones"]), "bones", len(data["colliders"]), "colliders", len(data["links"]), "links")
    return data


def simulate(first, last):
    """Steps through the timeline from frame 1 with the physics of the mod; returns the pose of every frame in [first, last]."""
    frames = []
    for frame in range(1, last + 1):
        scene.frame_set(frame)
        evaluated = arm.evaluated_get(bpy.context.evaluated_depsgraph_get()).pose
        frames.append({pb.name: pb.matrix.copy() for pb in evaluated.bones})
    tools = os.path.dirname(os.path.abspath(__file__))
    java = cfg.get("java", os.path.join(tools, "jdk25", "bin", "java"))
    classpath = os.pathsep.join((os.path.join(tools, "..", "build", "classes", "java", "main"), os.path.join(tools, "lib", "*")))
    return springs.bake(physics, arm, {"": frames}, java, classpath, round(60 / FPS))[""][first - 1:]


def shake(frames):
    """Mean acceleration per group of simulated bones in mm per frame squared: trembling shows up as a large number."""
    groups = {}
    for b in physics["bones"]:
        p = [f[b["bone"]].translation for f in frames]
        values = groups.setdefault(b["bone"].split("_")[0], [])
        values += [1000 * (a - 2 * c + d).length for a, c, d in zip(p, p[1:], p[2:])]
    return {k: round(sum(v) / len(v), 2) for k, v in groups.items()}

def record_motion(name, spec):
    reset()
    if arm.animation_data:
        arm.animation_data.action = None
    select_root()
    bpy.ops.mmd_tools.import_vmd(filepath=spec["vmd"], scale=0.08, margin=SETTLE, use_pose_mode=False)
    first, last = SETTLE + 1, int(arm.animation_data.action.frame_range[1])
    recorded[name] = simulate(first, last)
    scene.frame_set(first)
    stance = {pb.name: pb.matrix_basis.copy() for pb in arm.pose.bones}
    print("CLIP", name, len(recorded[name]), "frames, shake", shake(recorded[name]))
    return stance


def record_idle(stance):
    """Breathing and a slow weight shift. Two loops are simulated and the second one kept, so the cloth has settled."""
    reset()
    new_action(arm, "idle_source")
    for pb in arm.pose.bones:
        for path in ("location", "rotation_quaternion"):
            pb.keyframe_insert(path, frame=1)
        pb.matrix_basis = stance[pb.name]
        for path in ("location", "rotation_quaternion"):
            pb.keyframe_insert(path, frame=SETTLE // 2)
    # bone: (x, y, z) amplitude in degrees, phase, cycles per loop
    sway = {
        "上半身": ((0.8, 0, 0.6), 0.0, 1), "上半身2": ((1.2, 0, 0), 0.3, 2), "頭": ((-1.2, 2.2, 1.0), 0.9, 1),
        "腕.L": ((0, 0, 1.0), 0.4, 2), "腕.R": ((0, 0, -1.0), 0.4, 2),
    }
    for bone, (amp, phase, cycles) in sway.items():
        pb = arm.pose.bones.get(bone)
        if pb is None:
            continue
        base = stance[bone].to_quaternion()
        for frame in range(0, 2 * IDLE_FRAMES + 1, 5):
            s = math.sin(2 * math.pi * cycles * frame / IDLE_FRAMES + phase)
            pb.rotation_quaternion = base @ Euler([math.radians(v * s) for v in amp]).to_quaternion()
            pb.keyframe_insert("rotation_quaternion", frame=SETTLE + frame)
    first = SETTLE + IDLE_FRAMES
    frames = simulate(first, first + IDLE_FRAMES)
    blend = 30
    for i in range(blend + 1):  # ease the tail into the first frame: a seamless loop
        f = i / blend
        f = f * f * (3 - 2 * f)
        pose = frames[IDLE_FRAMES - blend + i]
        for bone in pose:
            pose[bone] = pose[bone].lerp(frames[0][bone], f)
    recorded["idle"] = frames
    print("CLIP idle", len(frames), "frames, shake", shake(frames))


def remove_rig():
    for pb in arm.pose.bones:
        for c in list(pb.constraints):
            pb.constraints.remove(c)
    arm.animation_data_clear()
    if keys.animation_data:
        keys.animation_data_clear()


def to_track(owner, name):
    """Equal track names on the armature and the shape keys become one glTF animation."""
    data = owner.animation_data
    action, slot = data.action, data.action_slot
    data.action = None
    track = data.nla_tracks.new()
    track.name = name
    strip = track.strips.new(name, 0, action)
    strip.action_slot = slot
    track.mute = True


def write_bones(name, frames):
    new_action(arm, name)
    action = arm.animation_data.action
    # one ordinary key creates the layer, strip and slot that the bulk curves below go into
    arm.pose.bones[0].keyframe_insert("location", frame=0)
    bag = action.layers[0].strips[0].channelbag(arm.animation_data.action_slot)
    for curve in list(bag.fcurves):
        bag.fcurves.remove(curve)
    count = len(frames)
    for pb in arm.pose.bones:
        rest = pb.bone.matrix_local
        if pb.parent:
            offset = (pb.parent.bone.matrix_local.inverted() @ rest).inverted()
            local = [offset @ f[pb.parent.name].inverted() @ f[pb.name] for f in frames]
        else:
            local = [rest.inverted() @ f[pb.name] for f in frames]
        locations, rotations = [], []
        for m in local:
            q = m.to_quaternion()
            if rotations and q.dot(rotations[-1]) < 0:
                q.negate()
            locations.append(m.to_translation())
            rotations.append(q)
        for path, values, width in (("location", locations, 3), ("rotation_quaternion", rotations, 4)):
            for axis in range(width):
                curve = bag.fcurves.new(pb.path_from_id(path), index=axis)
                curve.keyframe_points.add(count)
                curve.keyframe_points.foreach_set("co", [x for i in range(count) for x in (i, values[i][axis])])
                curve.update()
    to_track(arm, name)


def key_value(name, frame, value):
    if name in keys.key_blocks:
        keys.key_blocks[name].value = value
        keys.key_blocks[name].keyframe_insert("value", frame=frame)


def write_face(name, last, face):
    for k in keys.key_blocks[1:]:
        k.value = 0
    new_action(keys, name + "_face")
    ramp = min(15, last // 4)
    for morph, value in face.items():
        if morph not in keys.key_blocks:
            print("NO MORPH", morph)
        for frame, v in ((0, 0), (ramp, value), (last - ramp, value), (last, 0)):
            key_value(morph, frame, v)
    for frame in (0, last):
        key_value(BLINK, frame, 0)
    if name == "idle":
        for at in (45, 100):
            for offset, value in ((-3, 0), (0, 1), (1, 1), (5, 0)):
                key_value(BLINK, at + offset, value)
    to_track(keys, name)


def preview(path):
    """One picture per clip, taken at its middle, to check the result without opening Blender."""
    scene.render.engine = "BLENDER_WORKBENCH"
    scene.display.shading.light = "FLAT"
    scene.display.shading.color_type = "TEXTURE"
    scene.view_settings.view_transform = "Standard"
    scene.render.resolution_x, scene.render.resolution_y = 420, 640
    cam = bpy.data.objects.new("Cam", bpy.data.cameras.new("Cam"))
    scene.collection.objects.link(cam)
    scene.camera = cam
    cam.data.type = "ORTHO"
    cam.data.ortho_scale = 2

    os.makedirs(path, exist_ok=True)
    for name, frames in recorded.items():
        for owner in (arm, keys):
            for track in owner.animation_data.nla_tracks:
                track.mute = track.name != name
        scene.frame_set(len(frames) // 2)
        for side, angle in (("", 25), ("_back", 150)):
            yaw = math.radians(angle)
            cam.location = (10 * math.sin(yaw), -10 * math.cos(yaw), 0.9)
            cam.rotation_euler = (math.pi / 2, 0, yaw)
            scene.render.filepath = os.path.join(path, name + side + ".png")
            bpy.ops.render.render(write_still=True)
    for owner in (arm, keys):
        for track in owner.animation_data.nla_tracks:
            track.mute = track.name != cfg["idle_from"]
    scene.frame_start, scene.frame_end = 0, len(recorded[cfg["idle_from"]]) - 1

def drop_unused_morphs():
    used = {BLINK}
    for spec in cfg["clips"].values():
        used.update(spec.get("face", {}))
    mesh.show_only_shape_key = False
    for k in list(keys.key_blocks)[1:]:
        if k.name not in used:
            mesh.shape_key_remove(k)


def triangles():
    mesh.data.calc_loop_triangles()
    return len(mesh.data.loop_triangles)


def export(path):
    bpy.ops.object.select_all(action="DESELECT")
    arm.hide_set(False)
    mesh.hide_set(False)
    arm.select_set(True)
    mesh.select_set(True)
    bpy.context.view_layer.objects.active = arm
    bpy.ops.export_scene.gltf(
        filepath=path, export_format="GLB", use_selection=True, export_yup=True, export_skins=True, export_def_bones=True,
        export_morph=True, export_morph_normal=True, export_animations=True, export_animation_mode="NLA_TRACKS",
        export_force_sampling=True, export_frame_step=1, export_optimize_animation_size=True, export_tangents=False,
        export_image_format="AUTO", export_extras=False, export_cameras=False, export_lights=False)
    print("EXPORTED", path, round(os.path.getsize(path) / 1e6, 2), "MB", triangles(), "triangles")


simplify_materials()
resize_textures(cfg.get("texture_size", 1024))
drop_unused_morphs()
for pattern, angles in cfg.get("reshape", {}).items():
    reshape(pattern, angles)
physics = take_physics()
stances = {name: record_motion(name, spec) for name, spec in cfg["clips"].items()}
record_idle(stances[cfg["idle_from"]])
remove_rig()
for name, frames in recorded.items():
    write_bones(name, frames)
    write_face(name, len(frames) - 1, cfg["clips"].get(name, {}).get("face", {}))
reset()
if cfg.get("preview"):
    preview(cfg["preview"])
scene.frame_set(0)

os.makedirs(os.path.dirname(cfg["out"]), exist_ok=True)
if cfg.get("blend"):
    os.makedirs(os.path.dirname(cfg["blend"]), exist_ok=True)
    bpy.ops.wm.save_as_mainfile(filepath=cfg["blend"], copy=True)
with open(os.path.splitext(cfg["out"])[0] + ".physics.json", "w", encoding="utf-8") as f:
    json.dump(physics, f, ensure_ascii=False)
export(cfg["out"])


def decimate(obj, ratio):
    only(obj)
    if obj.data.users > 1:
        obj.data = obj.data.copy()
    if obj.data.shape_keys:
        obj.shape_key_clear()
    # skin and stockings are one surface: cut it where materials meet, or the simplification moves that border around
    bm = bmesh.new()
    bm.from_mesh(obj.data)
    bmesh.ops.split_edges(bm, edges=[e for e in bm.edges if len({f.material_index for f in e.link_faces}) > 1])
    bm.to_mesh(obj.data)
    bm.free()
    mod = obj.modifiers.new("Decimate", "DECIMATE")
    mod.ratio = min(1, ratio)
    bpy.ops.object.modifier_move_to_index(modifier="Decimate", index=0)
    bpy.ops.object.modifier_apply(modifier="Decimate")


def split_face():
    """Moves everything except the connected pieces that facial expressions deform into a separate object."""
    basis = keys.key_blocks[0].data
    moved = {i for k in list(keys.key_blocks)[1:] for i, p in enumerate(k.data) if (p.co - basis[i].co).length > 1e-6}
    only(mesh)
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_mode(type="VERT")
    bpy.ops.mesh.reveal()
    bpy.ops.mesh.select_all(action="DESELECT")
    bpy.ops.object.mode_set(mode="OBJECT")
    for i in moved:
        mesh.data.vertices[i].select = True
    bpy.ops.object.mode_set(mode="EDIT")
    bpy.ops.mesh.select_linked()
    bpy.ops.mesh.select_all(action="INVERT")
    before = set(bpy.data.objects)
    bpy.ops.mesh.separate(type="SELECTED")
    bpy.ops.object.mode_set(mode="OBJECT")
    return next(iter(set(bpy.data.objects) - before))


# medium detail: the decimator cannot work on a mesh with expressions, so only the rest is simplified
if cfg.get("mid_triangles"):
    body = split_face()
    face = triangles()
    body.data.calc_loop_triangles()
    print("FACE", face, "BODY", len(body.data.loop_triangles))
    decimate(body, max(0.1, (cfg["mid_triangles"] - face) / len(body.data.loop_triangles)))
    only(mesh)
    body.select_set(True)
    bpy.ops.object.join()
    resize_textures(cfg.get("texture_size", 1024) // 2)
    export(os.path.splitext(cfg["out"])[0] + "_mid.glb")

# low detail: no face morphs, fewer triangles, small textures
if cfg.get("low_triangles"):
    decimate(mesh, cfg["low_triangles"] / triangles())
    resize_textures(cfg.get("texture_size", 1024) // 4)
    export(os.path.splitext(cfg["out"])[0] + "_low.glb")
print("DONE")
