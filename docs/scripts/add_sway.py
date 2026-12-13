# LiveItems: adds a simple looping animation, the bone sways gently.
# Blender: select the armature, open the "Scripting" tab, Open this file, change the lines below, press Run (the triangle).
import math

import bpy

BONE = "body"     # which bone moves
NAME = "sway"     # name of the animation, the mod will see it under this name
SECONDS = 4       # length of one loop
DEGREES = 5       # how far it leans
AXIS = "Z"        # X, Y or Z: try another one if it leans the wrong way

rig = next((o for o in bpy.context.selected_objects if o.type == "ARMATURE"), None)
if rig is None:
    raise Exception("Select the armature first")
if BONE not in rig.pose.bones:
    raise Exception(f"No bone '{BONE}'. There are: " + ", ".join(b.name for b in rig.pose.bones))

data = rig.animation_data or rig.animation_data_create()
data.action = bpy.data.actions.new(NAME)
bone = rig.pose.bones[BONE]
bone.rotation_mode = "XYZ"
start = bone.rotation_euler.copy()
last = round(SECONDS * bpy.context.scene.render.fps)
for step in range(9):  # the ninth key equals the first, so the loop has no jerk
    bone.rotation_euler["XYZ".index(AXIS)] = start["XYZ".index(AXIS)] + math.radians(DEGREES) * math.sin(math.pi * step / 4)
    bone.keyframe_insert("rotation_euler", frame=round(last * step / 8))
bone.rotation_euler = start

# the same as the Push Down button: the movement becomes a track
action = data.action
slot = getattr(data, "action_slot", None)
data.action = None
track = data.nla_tracks.new()
track.name = NAME
strip = track.strips.new(NAME, 0, action)
if slot is not None:
    strip.action_slot = slot
track.mute = True  # still exported, but does not mix with the next one you make
print("Done: animation", NAME)
