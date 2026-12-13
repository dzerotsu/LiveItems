# LiveItems: saves the selected model as .glb with the right settings. Every track of the NLA editor becomes an animation.
# Blender: save the .blend file, select the model and its armature, open the "Scripting" tab, Open this file, press Run (the triangle).
import os

import bpy

if not bpy.data.filepath:
    raise Exception("Save the .blend file first, the .glb is written next to it")
if not bpy.context.selected_objects:
    raise Exception("Select the model and its armature first")

for rig in (o for o in bpy.context.selected_objects if o.type == "ARMATURE"):
    data = rig.animation_data
    if data is None:
        continue
    if data.action is not None:  # the movement you are working on is not a track yet
        action, slot = data.action, getattr(data, "action_slot", None)
        data.action = None
        track = data.nla_tracks.new()
        track.name = action.name
        strip = track.strips.new(action.name, 0, action)
        if slot is not None:
            strip.action_slot = slot
        track.mute = True
    print("Animations:", ", ".join(t.name for t in data.nla_tracks))

out = os.path.splitext(bpy.data.filepath)[0] + ".glb"
bpy.ops.export_scene.gltf(
    filepath=out,
    export_format="GLB",                        # pictures inside the file
    use_selection=True,
    export_animation_mode="NLA_TRACKS",
    export_force_sampling=True,                 # constraints and IK are baked in
    export_draco_mesh_compression_enable=False, # the mod does not read compressed files
)
print("Saved:", out)
