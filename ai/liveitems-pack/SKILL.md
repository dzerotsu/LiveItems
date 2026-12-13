---
name: liveitems-pack
description: Turns a 3D model (.glb) into a ready pack for the Minecraft mod LiveItems, which shows 3D models instead of items. Use when the user gives a model and wants it in Minecraft in place of an item (sword, totem, tool, figure), or wants to change or repair a LiveItems pack, its animations, position or hair and cloth physics.
---

# LiveItems pack maker

You are reading instructions for an AI assistant. The user has a 3D model and wants to see it in Minecraft instead of an item. Your result is a **pack**: a folder with the model and small JSON files, normally delivered as a zip. Everything needed is in this file. Do not invent fields, types or events that are not listed here: the mod ignores unknown fields silently, and unknown events break the file.

Talk to the user in their language, in simple words. Most of them do not program and do not know Blender.

## What to do

1. **Get the model and the item.** You need a `.glb` file and the item to replace. If the item is not named, choose a fitting one, for example `minecraft:diamond_sword` for a sword or `minecraft:totem_of_undying` for a figure, and say so. Ask only if you cannot continue.
2. **Inspect the model** with the script at the end of this file. Never guess the names of bones or animations: take them from the output.
3. **Repair it** if the script reports problems (lying on its side, off centre, wrong format).
4. **Choose the kind**: something held by a handle, or a figure. See "Templates".
5. **Write the files**, then run `check`. Fix everything it reports. `check --zip` makes the zip.
6. **Give the user the zip and the steps** from "What to tell the user".

If you cannot run code or cannot open the file, say so. Then ask the user to send the text that the game writes for the model: drop the `.glb` on the game window, then **H** → "Profiles" → "Held item" → "Model bones". It lists all bones and animations. Without bones and animations the templates below work as they are, and you can give the user the JSON files as text.

## Rules for the model

| Rule | Why |
|---|---|
| glTF 2.0 binary, `.glb`, one file | `.gltf`, `.obj`, `.fbx`, `.blend` must be converted first |
| No compression: no Draco, no Meshopt | the mod refuses to read it |
| Pictures inside the file, PNG or JPEG | WebP, KTX2 and separate pictures do not work |
| Colour comes from Base Color (picture and factor) and the first UV map | metal, roughness, normal and emission maps are not shown; texture transforms are ignored |
| **+Y is up**, the front looks to **+Z** (in Blender: up Z, front is numpad 1) | all templates expect it |
| Stands over the origin | the model turns around the point x = 0, z = 0 at its lowest point |
| Up to 25 000 triangles is good, over 50 000 is slow | animated every frame on the processor |

Any size is fine: the mod scales every model so that its **height (Y) is exactly 1 block**. This is why a sword lying on its side becomes gigantic. Stand it upright with `fix`.

Converting with Blender, if it is installed (for `.fbx` use `import_scene.fbx`, for `.gltf` `import_scene.gltf`, for `.obj` `wm.obj_import`):

```
blender --background --factory-startup --python-expr "import bpy; bpy.ops.wm.read_homefile(use_empty=True); bpy.ops.import_scene.fbx(filepath='in.fbx'); bpy.ops.export_scene.gltf(filepath='out.glb', export_format='GLB')"
```

Without Blender tell the user: open the model in Blender (free), File → Export → glTF 2.0, Format "glTF Binary (.glb)", Compression off.

## The files

```
my_pack/            lower-case latin letters, digits, _
  pack.json         about the pack
  pack.png          square picture, optional
  sword.glb         the model
  sword.json        the profile: which item, which model, how it looks
```

All files lie directly in the folder of the pack, not in subfolders. One profile per model; a pack can have many. Plain JSON in UTF-8, no trailing commas.

`pack.json`:

```json
{ "title": "My pack", "description": "What is inside", "author": "Name" }
```

### Fields of a profile

| Field | Meaning |
|---|---|
| `item` | **required**, full id such as `minecraft:diamond_sword`. Only items, not mobs or placed blocks |
| `model` | **required**, file name of the `.glb` |
| `title` | name in the menu |
| `name` | only for an item renamed to exactly this on an anvil |
| `hold` | `"item"`: held like a normal item (swords, tools). Leave out for figures that stand in the fist |
| `gui` | `"model"`: also in the inventory. Leave out to keep the normal icon |
| `lighting` | `"flat"`: no shading, for anime models with painted shadows. Leave out for everything else |
| `animations` | object, see below |
| `animation_files` | list of more `.glb` files with animations for bones of the same names |
| `physics` | `"auto"`, `"off"` or an object with rules, see below |
| `model_mid`, `model_low` | simpler versions of the model for weak computers |
| `shader_color` | `{"brightness": 0.9, "color": 1.15, "skin": 2.5}`, colours with shader packs, 1 changes nothing. Flat models get these numbers by themselves |
| `display` | position, see below |

### Animations

```json
"animations": {
  "idle": "Idle",
  "use": "*",
  "swing": { "clip": "Attack", "speed": 1.5, "fade": 0.2 }
}
```

Events, the only ones that exist: `idle` (all the time, loops), `equip` (taken in hand), `swing` (attack), `use` (right click), `hurt` (the player was hurt), `totem_pop` (the totem saved the player). A later one in this list interrupts an earlier one. The value is the exact name of an animation in the model, or `"*"` for a random one except the idle one.

A model without animations works: leave `animations` out. A sword still moves with the arm when attacking, that is done by Minecraft. Do not claim that you can add animations by writing JSON: they must be in the `.glb`.

### Physics

Physics only moves **bones**. A model without bones, such as a normal sword, is always rigid: leave `physics` out. For hair, tails, skirts and ribbons there must be a chain of bones.

```json
"physics": {
  "auto": true,
  "Tail_1": "tail",
  "Skirt*": { "type": "cloth", "softness": 0.7 },
  "Hair_Front*": "off"
}
```

- Key: name of a bone, `*` stands for any letters, capital letters do not matter. The most exact name wins. A rule also covers everything below the bone, so name the first bone of the chain. Never name the root, the body or the head.
- Types, the only ones that exist: `tail` (keeps its shape), `hair` (keeps the hairstyle), `braid` (hangs), `cloth` (skirts, capes), `ribbon` (ribbons, tassels, earrings), `ears`, `off`.
- `softness` 0 to 1, normally 0.5. `hang` true: hangs down, false: keeps the modelled shape. `collide` false: is not pushed away by the body.
- `"physics": "auto"` finds the types by words in the names of bones (hair, tail, skirt, cape, ribbon, ear and so on). Use it when the arrows in `inspect` point at the right bones. It skips a single bone for hair or cloth, because that is usually the whole hairdo. Write rules when the bones have meaningless names.

### Position

```json
"display": {
  "firstperson": { "rotation": [0, -90, -20], "translation": [0.07, -0.17, -0.06], "scale": 0.78 }
}
```

Places: `firstperson`, `thirdperson`, `gui` (inventory), `ground`, `fixed` (item frame), `head`. A place that is left out gets the default for a figure. `rotation` in degrees, `translation` in blocks, `scale` 1 = one block high. The lowest point of the model is the centre of scaling and turning: first scale, then turn (Z, then Y, then X), then move. The left hand is mirrored automatically.

You cannot see the game, so use the templates and let the user fine-tune on the "Position" tab of the menu.

## Templates

### Held by a handle: sword, axe, pickaxe, staff, wand

The model must stand upright, **handle down, blade up, broad side to the front (+Z)**. An axe or pickaxe head should point to +X.

```json
{
  "title": "My sword",
  "item": "minecraft:diamond_sword",
  "model": "sword.glb",
  "hold": "item",
  "gui": "model",
  "display": {
    "firstperson": { "rotation": [0, -90, -20], "translation": [0.07, -0.17, -0.06], "scale": 0.78 },
    "thirdperson": { "rotation": [0, -90, 10], "translation": [0, -0.16, 0.1], "scale": 0.98 },
    "gui": { "rotation": [0, 0, -45], "translation": [-0.44, -0.44, 0], "scale": 1.25 },
    "ground": { "rotation": [0, 0, -45], "translation": [-0.2, -0.08, 0], "scale": 0.58 },
    "fixed": { "rotation": [0, 180, -45], "translation": [0.41, -0.41, 0], "scale": 1.15 }
  }
}
```

To make it longer in the hand, raise `scale` in `firstperson` and `thirdperson`. For a long handle (spear, staff) also lower the second number of `translation`.

### Figure or any standing object: character, animal, lamp, plant

```json
{
  "title": "My figure",
  "item": "minecraft:totem_of_undying",
  "model": "figure.glb",
  "gui": "model",
  "animations": { "idle": "Idle", "use": "*" },
  "physics": "auto"
}
```

Leave `display` out, the defaults are made for figures. Add `"lighting": "flat"` for anime characters. Leave `animations` or `physics` out if the model has none.

## What to tell the user

1. Unpack the zip and put the folder into `liveitems/packs`, next to the `mods` folder of the game. Or drop the folder on the game window on the "Packs" page.
2. Hold the item, press **H** → "Profiles" → "Packs" → "Refresh" → "Load".
3. If the model sits wrong in the hand: "Position" tab. The sliders save a copy for the user in `liveitems/profiles`; its `display` part can be copied back into the pack.

The menu in Russian: «Профили», «Паки», «Обновить», «Загрузить», «Позиция», «Кости модели».

Say plainly what you could not check, for example that you have not seen the model in the game. If the model was made by somebody else, remind the user once that sharing the pack needs the permission of the author.

## When something is wrong

| What the user sees | Cause |
|---|---|
| Red text "line 4" in the menu | a JSON mistake in that line or the one above |
| "export without compression" | Draco or Meshopt, export again without it |
| "textures must be embedded" | pictures are separate, export as `.glb` |
| Pack loaded, item looks normal | the model has to be switched on with its button below the pack; or the item id is wrong |
| Gigantic or very thin | it is not standing upright: `fix --turn` |
| Shown far from the hand | it is not over the origin: `fix` |
| Held by the blade, upside down | `fix --turn 180 0 0` |
| Narrow edge to the front | `fix --turn 0 90 0` |
| White | the picture is not connected to Base Color |
| Does not move | no animations in the file, or the names differ |

More for the user: https://github.com/dzerotsu/LiveItems/blob/main/docs/guide.md (Russian: `guide_ru.md`).

## The script

Save this as `liveitems_pack.py`. It needs only Python 3.8 or newer, no packages and no internet.

```
python liveitems_pack.py inspect model.glb
python liveitems_pack.py fix in.glb out.glb                  puts the model over the origin
python liveitems_pack.py fix in.glb out.glb --turn 90 0 0    also turns it, degrees around X, then Y, then Z
python liveitems_pack.py check my_pack --zip                 checks the pack, makes my_pack.zip
```

Run `inspect` again after `fix`. It shows the size, so you see whether the model stands: for a sword Y must be the biggest number. Which end is the handle is not visible in numbers: look at a render if you can make one, otherwise compare the widths it prints from bottom to top (the guard is usually the widest part and close to the handle) and tell the user to turn it if needed.

```python
import fnmatch, json, math, os, re, struct, sys, zipfile

EXTENSIONS = {"KHR_materials_unlit", "KHR_texture_transform", "KHR_mesh_quantization"}
EVENTS = ["idle", "equip", "swing", "use", "hurt", "totem_pop"]
PLACES = ["firstperson", "thirdperson", "gui", "ground", "fixed", "head"]
TYPES = ["tail", "hair", "braid", "cloth", "ribbon", "ears", "off"]
FIELDS = ["item", "model", "title", "name", "hold", "gui", "lighting", "animations", "animation_files", "physics",
          "model_mid", "model_low", "shader_color", "display"]
FORMATS = {5120: ("b", 1), 5121: ("B", 1), 5122: ("h", 2), 5123: ("H", 2), 5125: ("I", 4), 5126: ("f", 4)}
WORDS = [("braid", "braid ponytail pigtail twintail 辫 коса"), ("ribbon", "ribbon tassel strap lace earring pendant sleeve 袖 リボン лента"),
         ("cloth", "skirt dress cape cloak coat robe scarf cloth 裙 スカート юбка плащ"), ("hair", "hair bang bangs fringe 髪 髮 волосы"),
         ("tail", "tail 尾 хвост"), ("ears", "ear ears уши ухо")]
WIDTH = {"SCALAR": 1, "VEC2": 2, "VEC3": 3, "VEC4": 4, "MAT4": 16}


def load(path):
    data = open(path, "rb").read()
    if data[:4] != b"glTF":
        raise ValueError("not a .glb file")
    if struct.unpack_from("<I", data, 4)[0] != 2:
        raise ValueError("only glTF 2.0 works")
    at, gltf, binary = 12, None, b""
    while at + 8 <= len(data):
        length, kind = struct.unpack_from("<II", data, at)
        chunk = data[at + 8:at + 8 + length]
        if kind == 0x4E4F534A:
            gltf = json.loads(chunk.decode("utf-8"))
        elif kind == 0x004E4942:
            binary = chunk
        at += 8 + length
    if gltf is None:
        raise ValueError("broken .glb file")
    return gltf, binary


def save(path, gltf, binary):
    text = json.dumps(gltf, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    text += b" " * (-len(text) % 4)
    binary += b"\0" * (-len(binary) % 4)
    chunks = struct.pack("<II", len(text), 0x4E4F534A) + text
    if binary:
        chunks += struct.pack("<II", len(binary), 0x004E4942) + binary
    with open(path, "wb") as f:
        f.write(struct.pack("<4sII", b"glTF", 2, 12 + len(chunks)) + chunks)


def read(gltf, binary, index):
    a = gltf["accessors"][index]
    width = WIDTH[a["type"]]
    code, size = FORMATS[a["componentType"]]
    if "bufferView" not in a:
        return [(0.0,) * width] * a["count"]
    view = gltf["bufferViews"][a["bufferView"]]
    start = view.get("byteOffset", 0) + a.get("byteOffset", 0)
    stride = view.get("byteStride", size * width)
    top = {5120: 127, 5121: 255, 5122: 32767, 5123: 65535}.get(a["componentType"], 1) if a.get("normalized") else 1
    rows = (struct.unpack_from("<%d%s" % (width, code), binary, start + i * stride) for i in range(a["count"]))
    return [tuple(v / top for v in row) for row in rows] if top != 1 else list(rows)


# matrices are lists of 16 numbers, column by column, as in glTF
def multiply(a, b):
    return [sum(a[k * 4 + r] * b[c * 4 + k] for k in range(4)) for c in range(4) for r in range(4)]


def move(m, p):
    return tuple(m[r] * p[0] + m[4 + r] * p[1] + m[8 + r] * p[2] + m[12 + r] for r in range(3))


def local(node):
    if "matrix" in node:
        return node["matrix"]
    x, y, z, w = node.get("rotation", [0, 0, 0, 1])
    s, t = node.get("scale", [1, 1, 1]), node.get("translation", [0, 0, 0])
    return [(1 - 2 * (y * y + z * z)) * s[0], 2 * (x * y + z * w) * s[0], 2 * (x * z - y * w) * s[0], 0,
            2 * (x * y - z * w) * s[1], (1 - 2 * (x * x + z * z)) * s[1], 2 * (y * z + x * w) * s[1], 0,
            2 * (x * z + y * w) * s[2], 2 * (y * z - x * w) * s[2], (1 - 2 * (x * x + y * y)) * s[2], 0,
            t[0], t[1], t[2], 1]


def parents(gltf):
    out = [-1] * len(gltf.get("nodes", []))
    for i, node in enumerate(gltf.get("nodes", [])):
        for c in node.get("children", []):
            out[c] = i
    return out


def points(gltf, binary):
    """Every vertex where the mod shows it when nothing is animated, and the triangles between them."""
    nodes, parent, done = gltf.get("nodes", []), parents(gltf), {}

    def world(i):
        if i not in done:
            done[i] = local(nodes[i]) if parent[i] < 0 else multiply(world(parent[i]), local(nodes[i]))
        return done[i]

    out, faces = [], []
    for i, node in enumerate(nodes):
        if "mesh" not in node:
            continue
        bones = None
        if "skin" in node:
            skin = gltf["skins"][node["skin"]]
            bind = read(gltf, binary, skin["inverseBindMatrices"]) if "inverseBindMatrices" in skin else None
            bones = [multiply(world(j), bind[k]) if bind else world(j) for k, j in enumerate(skin["joints"])]
        for p in gltf["meshes"][node["mesh"]]["primitives"]:
            if p.get("mode", 4) != 4:
                continue
            attributes = p["attributes"]
            position = read(gltf, binary, attributes["POSITION"])
            index = [int(r[0]) for r in read(gltf, binary, p["indices"])] if "indices" in p else range(len(position))
            faces.extend(tuple(len(out) + v for v in index[k:k + 3]) for k in range(0, len(index) - 2, 3))
            if bones and "JOINTS_0" in attributes and "WEIGHTS_0" in attributes:
                for v, j, w in zip(position, read(gltf, binary, attributes["JOINTS_0"]), read(gltf, binary, attributes["WEIGHTS_0"])):
                    parts = [(w[k], move(bones[int(j[k])], v)) for k in range(4) if w[k] > 0]
                    out.append(tuple(sum(a * q[c] for a, q in parts) for c in range(3)))
            else:
                out.extend(move(world(i), v) for v in position)
    return out, faces


def slices(vertices, faces, low, height):
    """Width and depth of ten layers from the bottom to the top, or None where there is nothing."""
    out = [[] for _ in range(10)]
    for face in faces:
        for a, b in ((face[0], face[1]), (face[1], face[2]), (face[2], face[0])):
            a, b = sorted((vertices[a], vertices[b]), key=lambda v: v[1])
            start, end = [(v[1] - low) / height * 10 for v in (a, b)]
            for k in range(max(0, int(start)), min(9, int(end)) + 1):
                for cut in (max(start, k), min(end, k + 1)):
                    t = (cut - start) / (end - start) if end - start > 1e-9 else 0
                    out[k].append(tuple(a[c] + (b[c] - a[c]) * t for c in range(3)))
    return [None if not part else [(h - l) / height for l, h in zip(*box(part))] for part in out]


def guess(name):
    """The type that "physics": "auto" makes of the name of a bone."""
    words = re.findall(r"[^\W\d_]+", re.sub(r"([a-zа-я])([A-ZА-Я])", r"\1 \2", name).lower())
    for kind, known in WORDS:
        if any(w in words if ord(w[0]) < 0x500 else w in name for w in known.split()):
            return kind


def box(vertices):
    return [min(v[c] for v in vertices) for c in range(3)], [max(v[c] for v in vertices) for c in range(3)]


def format_problems(gltf):
    out = []
    for e in gltf.get("extensionsRequired", []):
        if e not in EXTENSIONS:
            out.append("uses %s, the mod cannot read it: export again without compression" % e)
    for image in gltf.get("images", []):
        if "bufferView" not in image:
            out.append("a picture is not inside the file: export again as .glb")
        elif image.get("mimeType") not in (None, "image/png", "image/jpeg"):
            out.append("a picture is %s: only PNG and JPEG work" % image["mimeType"])
    if any("KHR_texture_transform" in m.get("pbrMetallicRoughness", {}).get("baseColorTexture", {}).get("extensions", {})
           for m in gltf.get("materials", [])):
        out.append("note: moves its picture with a texture transform, which the mod ignores; it may look wrong")
    return out


def triangles(gltf):
    total = 0
    for node in gltf.get("nodes", []):
        for p in gltf["meshes"][node["mesh"]]["primitives"] if "mesh" in node else []:
            total += gltf["accessors"][p.get("indices", p["attributes"]["POSITION"])]["count"] // 3
    return total


def clips(gltf):
    return [(a.get("name", "clip%d" % i), max([gltf["accessors"][s["input"]].get("max", [0])[0] for s in a["samplers"]] or [0]))
            for i, a in enumerate(gltf.get("animations", []))]


def names(gltf):
    """Names that rules for the physics can use."""
    return [n.get("name", "node%d" % i) for i, n in enumerate(gltf.get("nodes", [])) if not ("mesh" in n and "skin" in n)]


def inspect(path):
    gltf, binary = load(path)
    problems = format_problems(gltf)
    print("triangles:", triangles(gltf))
    print("animations:", ", ".join("%s (%.1f s)" % c for c in clips(gltf)) or "none")
    for p in problems:
        print("PROBLEM:", p)
    if any("uses " in p for p in problems):
        return
    vertices, faces = points(gltf, binary)
    if not vertices:
        print("PROBLEM: nothing to show in this file")
        return
    low, high = box(vertices)
    size = [high[c] - low[c] for c in range(3)]
    height = max(size[1], 1e-9)
    print("size: X %.3g  Y %.3g (height)  Z %.3g" % tuple(size))
    middle = [(low[c] + high[c]) / 2 / height for c in (0, 2)]
    if max(abs(v) for v in middle) > 0.15:
        print("PROBLEM: not over the origin, run fix")
    if max(size[0], size[2]) > 1.5 * height:
        longest = "X" if size[0] > size[2] else "Z"
        print("PROBLEM: longest along %s, so it lies down. If it should stand: fix --turn %s" % (longest, "0 0 90" if longest == "X" else "-90 0 0"))
    print("width from bottom to top:")
    for k, size in enumerate(slices(vertices, faces, low[1], height)):
        print("  %3d%%  " % (k * 10) + ("X %.3f  Z %.3f" % (size[0], size[2]) if size else "nothing"))
    if not gltf.get("skins"):
        print("bones: none, the model is rigid, leave physics out")
        return
    parent, nodes = parents(gltf), gltf["nodes"]
    joints = {j for s in gltf["skins"] for j in s["joints"]}
    print("bones (arrows show what physics auto recognises by name):")

    def tree(i, depth):
        if i in joints:
            name = nodes[i].get("name", "node%d" % i)
            print("  " * depth + name + (" <- " + guess(name) if guess(name) else ""))
        for c in nodes[i].get("children", []):
            tree(c, depth + (i in joints))
    for i in range(len(nodes)):
        if parent[i] < 0:
            tree(i, 1)


def fix(source, target, turn):
    gltf, binary = load(source)
    blocking = [p for p in format_problems(gltf) if p.startswith("uses ")]
    if blocking:
        raise ValueError(blocking[0])
    q = [0.0, 0.0, 0.0, 1.0]
    for axis, degrees in enumerate(turn):
        half = math.radians(degrees) / 2
        x, y, z = [math.sin(half) if c == axis else 0.0 for c in range(3)]
        w, (a, b, c, d) = math.cos(half), q
        q = [w * a + x * d + y * c - z * b, w * b - x * c + y * d + z * a, w * c + x * b - y * a + z * d, w * d - x * a - y * b - z * c]
    root = {"name": "liveitems_root", "rotation": q}
    low, high = box([move(local(root), v) for v in points(gltf, binary)[0]])
    root["translation"] = [-(low[0] + high[0]) / 2, -low[1], -(low[2] + high[2]) / 2]
    tops = [i for i, p in enumerate(parents(gltf)) if p < 0]
    root["children"] = tops
    gltf["nodes"].append(root)
    gltf["scenes"] = [{"nodes": [len(gltf["nodes"]) - 1]}]
    gltf["scene"] = 0
    save(target, gltf, binary)
    print("saved", target)


def check(folder, make_zip):
    errors, notes, profiles = [], [], 0
    folder = os.path.abspath(folder)
    if not re.fullmatch(r"[a-z0-9_]+", os.path.basename(folder)):
        notes.append("better name the folder with a-z, 0-9 and _ only")
    used = set()
    for file in sorted(os.listdir(folder)):
        if not file.endswith(".json") or file.endswith(".physics.json"):
            continue
        try:
            with open(os.path.join(folder, file), encoding="utf-8") as f:
                o = json.load(f)
        except ValueError as e:
            errors.append("%s: %s" % (file, e))
            continue
        if file == "pack.json":
            continue
        profiles += 1

        def error(text):
            errors.append("%s: %s" % (file, text))
        for key in o:
            if key not in FIELDS:
                error("unknown field '%s'" % key)
        if not re.fullmatch(r"[a-z0-9_.-]+:[a-z0-9_./-]+", str(o.get("item", ""))):
            error("item must look like minecraft:diamond_sword")
        for key, allowed in (("hold", ("item", "fist")), ("gui", ("model",)), ("lighting", ("flat",))):
            if key in o and o[key] not in allowed:
                error("%s must be '%s' or left out" % (key, allowed[0]))
        models = {}
        for key, name in [(k, o[k]) for k in ("model", "model_mid", "model_low") if k in o] + [("animation_files", n) for n in o.get("animation_files", [])]:
            used.add(name)
            if not os.path.isfile(os.path.join(folder, name)):
                error("no file '%s'" % name)
                continue
            if name not in os.listdir(folder):
                error("'%s' must be written exactly like the name of the file and lie next to the profile" % name)
            try:
                models[name] = load(os.path.join(folder, name))[0]
            except ValueError as e:
                error("%s: %s" % (name, e))
                continue
            for p in format_problems(models[name]):
                (notes if p.startswith("note") else errors).append("%s: %s" % (name, p))
            if triangles(models[name]) > 50000:
                notes.append("%s: %d triangles is a lot" % (name, triangles(models[name])))
        if "model" not in o:
            error("no 'model'")
        main = models.get(o.get("model"))
        known = {c[0] for name, m in models.items() if name == o.get("model") or name in o.get("animation_files", []) for c in clips(m)}
        for event, action in o.get("animations", {}).items():
            clip = action.get("clip") if isinstance(action, dict) else action
            if event not in EVENTS:
                error("unknown event '%s', there are: %s" % (event, ", ".join(EVENTS)))
            if main and clip != "*" and clip not in known:
                error("no animation '%s', there are: %s" % (clip, ", ".join(sorted(known)) or "none"))
        for place, d in o.get("display", {}).items():
            if place not in PLACES:
                error("unknown place '%s', there are: %s" % (place, ", ".join(PLACES)))
            for key, value in d.items():
                good = isinstance(value, (int, float)) if key == "scale" else key in ("rotation", "translation") and isinstance(value, list) \
                    and len(value) == 3 and all(isinstance(v, (int, float)) for v in value)
                if not good:
                    error("%s: wrong '%s'" % (place, key))
        rules = o.get("physics")
        if isinstance(rules, dict):
            for bone, rule in rules.items():
                if bone == "auto":
                    continue
                kind = rule.get("type") if isinstance(rule, dict) else rule
                if kind not in TYPES:
                    error("unknown physics type '%s', there are: %s" % (kind, ", ".join(TYPES)))
                pattern = bone.lower().replace("[", "[[]").replace("?", "[?]")
                if main and not any(fnmatch.fnmatchcase(n.lower(), pattern) for n in names(main)):
                    error("no bone '%s'" % bone)
        elif rules not in (None, "auto", "off"):
            error("physics must be 'auto', 'off' or rules")
    if not profiles:
        errors.append("no profile: there must be a .json besides pack.json")
    for file in os.listdir(folder):
        if file.endswith(".glb") and file not in used:
            notes.append("%s is not used by any profile" % file)
    for n in notes:
        print("note:", n)
    for e in errors:
        print("ERROR:", e)
    if errors:
        return 1
    print("OK, profiles:", profiles)
    if make_zip:
        with zipfile.ZipFile(folder + ".zip", "w", zipfile.ZIP_DEFLATED) as z:
            for base, _, files in os.walk(folder):
                for file in files:
                    path = os.path.join(base, file)
                    z.write(path, os.path.relpath(path, os.path.dirname(folder)))
        print("saved", folder + ".zip")
    return 0


if __name__ == "__main__":
    args = sys.argv[1:]
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    try:
        if args[:1] == ["inspect"] and len(args) == 2:
            inspect(args[1])
        elif args[:1] == ["fix"] and (len(args) == 3 or len(args) == 7 and args[3] == "--turn"):
            fix(args[1], args[2], [float(a) for a in args[4:]] or [0, 0, 0])
        elif args[:1] == ["check"] and len(args) >= 2:
            sys.exit(check(args[1], "--zip" in args))
        else:
            sys.exit("usage: inspect model.glb | fix in.glb out.glb [--turn X Y Z] | check folder [--zip]")
    except (ValueError, OSError) as e:
        sys.exit("ERROR: %s" % e)
```
