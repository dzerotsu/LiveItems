# LiveItems guide

[По-русски](guide_ru.md) · [Download the mod](https://github.com/dzerotsu/LiveItems/releases) · [About the mod](../README.md)

![Three figures in the hand](images/guide/figures.jpg)

**Just playing:** [Installation](#installation) · [Add a pack](#add-a-pack) · [Add a single model](#add-a-single-model) · [The menu and every setting](#the-menu-and-every-setting) · [Weak computers and shaders](#weak-computers-and-shaders)

**Making your own:** [Let an AI make the pack](#let-an-ai-make-the-pack) · [Take the example apart](#take-the-example-apart) · [A pack from scratch](#a-pack-from-scratch) · [A model from Blender](#a-model-from-blender) · [Animations](#animations) · [Physics](#physics) · [Scripts](#scripts) · [Something does not work](#something-does-not-work) · [Sharing](#sharing)

> The characters in the screenshots are only a demonstration. They are not part of the mod and cannot be downloaded here. The mod comes with the Wisp, the little blue one in a hat. [Model authors](#authors-of-the-models-in-the-screenshots)

---

## Installation

1. Install NeoForge for your Minecraft version.
2. Download the mod file **for the same version** and put it into the `mods` folder.

| Minecraft | File |
|---|---|
| 26.3 | `liveitems-mc26.3-0.1.0.jar` |
| 26.2 | `liveitems-mc26.2-0.1.0.jar` |
| 1.21.11 | `liveitems-mc1.21.11-0.1.0.jar` |
| 1.21.1 | `liveitems-0.1.0.jar` |

3. Start the game. A folder `liveitems` appears next to `mods`:

```
liveitems/
  packs/      packs, each in its own folder
  models/     single .glb models
  profiles/   your settings of the models
  info/       lists of bones and animations (see "Physics")
```

Only you need the mod: the server does not need it, and other players do not see the models. The menu follows the language of Minecraft: English or Russian.

## Add a pack

1. Hold an item and press **H** (you can change the key in the controls).
2. Open "Profiles" → "Packs".
3. Drop the folder of the pack on the game window. Or press "Packs folder", put it there yourself and press "Refresh". Unpack archives first.
4. Press "Load". If the pack has several models, switch on the one you want with its button below the pack.

![List of packs](images/guide/en/menu_packs.jpg)

No pack yet? Press "Create example", then "Load", and hold a stick:

![The example is loaded](images/guide/en/menu_loaded.jpg)

## Add a single model

Got a `.glb` file? You do not need a pack for it:

1. Hold the item you want to replace and press **H**.
2. Open "Profiles" → "Held item".
3. Drop the `.glb` on the game window.

![Before and after](images/guide/en/drop.jpg)

The mod puts the model in your hand and tries to bring hair, tail and skirt to life.

---

## The menu and every setting

The menu opens with **H**. Hold the item you want to set up.

### Profiles → Held item

![Profiles of an item](images/guide/en/menu_item.jpg)

A profile is a model together with its settings. An item can have several, one is switched on.

| Button | What it does |
|---|---|
| Normal item, no model | back to the usual look |
| New profile, Copy | make your own profile from scratch or from the selected one |
| Model, Apply model | use another `.glb` from the folder `liveitems/models` |
| Light | flat (good for anime) or normal, with shading |
| Held | the figure stands in the fist, or is held like an item (good for swords) |
| Physics | from the model, auto, off or your own rules |
| Model bones | save and open a list of bones and animations |
| Delete profile | remove your profile; the file stays there with the ending `.deleted` |

Profiles from packs are never changed: your first edit makes your own copy.

### Emotes

![Emotes](images/guide/en/menu_emotes.jpg)

- The upper buttons play an animation right away. "Repeat" loops it, "Stop" ends it.
- Below you choose the animation for every event and its speed from 0.25 to 3. A right click on a button goes back to the previous choice.
- Drop a `.glb` here to add its animations to the current model. The bones must have the same names.

![An emote in the hand](images/guide/emote.gif)

### Position

![Position](images/guide/en/menu_place.jpg)

First choose the place with "Where", then move the sliders. Every place has its own settings: first person, third person, inventory, on the ground, frame and totem, on the head.

![In the hand of the player](images/guide/third.jpg)
![In a frame, on the ground and in the hand](images/guide/places.jpg)

The sliders: move by up to 1.5 blocks, turn and tilt by up to 180°, size from 0.1 to 3. "Reset" undoes it.

### Quality

![Quality](images/guide/en/menu_quality.jpg)

| Level | Animation fps | Model | Physics | Animated / visible up to, blocks |
|---|---|---|---|---|
| Economy | 15 | simplified | recorded | 12 / 24 |
| Balanced | 30 | medium | live | 24 / 48 |
| Quality | 60 | full | live | 32 / 64 |
| Ultra | 120 | full | live | 64 / 128 |

The medium and simplified models only work if the author of the pack included them. "Recorded" physics is movement saved in the animation itself.

**My settings** lets you change everything separately:

![My settings](images/guide/en/menu_custom.jpg)

| Setting | What it does |
|---|---|
| Animation fps | from 5 to 120 |
| Model | full, medium, simplified |
| Physics | live or recorded |
| Cloth collisions | full: cloth stays out of the body and other cloth; simple: only out of the body, faster |
| Weight of hair, weight of cloth | from 1 to 5: more means it falls and settles faster |
| Gravity | from 0 to 3, normally 1 |
| Reaction to movement | from 0 to 3: how much things swing when you walk and turn |
| Animate and show up to, blocks | farther away the model stands still, then is not drawn at all |
| Model in inventory | show the model instead of the icon |

## Weak computers and shaders

- Low fps: "Quality" → "Economy". The bottom of the menu shows how many milliseconds the model takes.
- Only models that are switched on use memory, and only while the item is around. After 3 minutes without it the model is unloaded.
- With Iris there are colour sliders at the bottom of "Quality". Shaders bleach light colours, so if the skin is white, move "Skin and light warm tones". Every model has its own numbers.
- On 26.2, Iris 1.11.4 needs Sodium 0.9.2, the game does not start with 0.9.4.

---

# Making your own

No programming needed. A pack is a folder with a model and a text file.

## Let an AI make the pack

Do not want to write files? Give the model to an AI assistant (Claude, ChatGPT or another one that accepts files) together with our instructions for it. It checks the model, turns it upright if needed, writes the files and gives you a finished pack.

1. Download the instructions: open [SKILL.md](../ai/liveitems-pack/SKILL.md) and press the download button at the top right.
2. Start a new chat, attach `SKILL.md` and your `.glb` model.
3. Send this text, with your own item:

```
Read the attached SKILL.md and follow it. Make a LiveItems pack from my model.
Item to replace: diamond sword. Give me the finished pack as a zip.
```

4. Unpack the zip, put the folder into `liveitems/packs`, then in the game: **H** → "Profiles" → "Packs" → "Refresh" → "Load".

![A sword made this way](images/guide/sword.jpg)

- **Claude:** you can add the instructions as a skill once and not attach them again. Upload [liveitems-pack.zip](../ai/liveitems-pack.zip) in the settings under Skills. For Claude Code put the folder `liveitems-pack` into `.claude/skills` in your user folder.
- The AI needs to be able to run code to check and repair the model. Without that it can still write the settings.
- It does not see the game. If the model sits a little wrong, move it on the "Position" tab.
- Animations have to be in the model already, see [Animations](#animations).
## Take the example apart

1. **H** → "Profiles" → "Packs" → "Create example", then "Load".
2. Press "Packs folder", open `example`, then `wisp.json` in any text editor. Every line is explained there.
3. Change something, save, press "Refresh" in the game.

![The example was created](images/guide/en/menu_example.jpg)

You may change the Wisp, use it in your packs and share it.

## A pack from scratch

Create a folder in `liveitems/packs`:

```
liveitems/packs/my_pack/
  pack.json     title and description (optional)
  pack.png      picture, best square (optional)
  wisp.glb      the model
  wisp.json     its settings
```

`pack.json`:

```json
{
  "title": "My pack",
  "description": "A wisp instead of the totem",
  "author": "Your name"
}
```

`wisp.json`, the shortest version:

```json
{
  "title": "My Wisp",
  "item": "minecraft:totem_of_undying",
  "model": "wisp.glb",
  "gui": "model",
  "physics": "auto"
}
```

In the game press "Refresh" and "Load". A pack can have any number of models, each with its own `.json`.

![Your own pack in the game](images/guide/en/my_pack.jpg)

### All fields

| Field | Meaning |
|---|---|
| `item` | **required**: the item to replace, for example `minecraft:diamond_sword` |
| `model` | **required**: the model file next to this one |
| `title` | name in the menu |
| `name` | the model is only shown if the item was given this name on an anvil |
| `gui` | `"model"`: the model in the inventory too, otherwise the usual icon |
| `lighting` | `"flat"`: even light without shading |
| `hold` | `"item"`: held like a normal item, otherwise the figure stands in the fist |
| `animations` | which animation when, see [Animations](#animations) |
| `animation_files` | more files with animations for the same bones: `["dance.glb"]` |
| `physics` | what moves by itself, see [Physics](#physics) |
| `model_mid`, `model_low` | simpler models for "Balanced" and "Economy" |
| `shader_color` | colours with shaders: `{"brightness": 0.9, "color": 1.15, "skin": 2.5}`, 1 means "as in the file" |
| `display` | position and size in every place |

Better not write `display` by hand: set everything on the "Position" tab, then open your copy in `liveitems/profiles` and move its `"display"` part to the pack. It looks like this:

```json
"display": {
  "firstperson": { "rotation": [0, -50, 0], "translation": [-0.08, 0.02, 0], "scale": 0.5 }
}
```

The places are `firstperson`, `thirdperson`, `gui`, `ground`, `fixed` (frame and totem), `head`. Rotation is in degrees, translation in blocks.

## A model from Blender

1. The model stands upright and looks at you in the front view (numpad 1). Any size: the mod makes it one block high.
2. The picture of the material is connected to **Base Color** of the Principled BSDF. Roughness and normal maps are not shown.
3. Select the model **and** its armature, then File → Export → glTF 2.0.
4. Set it up as in the picture:
   - Format: **glTF Binary (.glb)**
   - Include: **Selected Objects** on
   - Animation Mode: **NLA Tracks**
   - Data → Compression **off**

![Export settings](images/guide/blender_export.jpg)

Up to 25 thousand triangles is fine, weak computers notice more than 50 thousand. The Decimate modifier reduces them.

## Animations

You need an armature. Try it on the Wisp: File → Import → glTF 2.0, the file `liveitems/packs/example/wisp.glb`. It has the bones `body`, `arm.L`, `arm.R` and a chain `tassel0`…`tassel3` on the hat.

![Bones of the Wisp](images/guide/blender_bones.jpg)

### Step 1. The movement

1. Select the armature and switch to **Pose Mode**.
2. Open the **Dope Sheet** below and switch it to **Action Editor**. Press **New** and name the movement, for example `sway`.
3. Go to frame 1, rotate a bone and press **I**: a key appears.
4. Go to another frame, rotate, press **I** again. For a loop without a jerk, the last key must be the same as the first.

![Keys of the movement](images/guide/blender_action.jpg)

### Step 2. Turn it into a track

Press **Push Down** (in the Action Editor: menu Action → Push Down Action). The movement becomes a track in the **NLA Editor**. Double-click the name of the track to rename it. **This is the name the mod sees**, so keep it simple: `idle`, `wave`.

![Tracks](images/guide/blender_nla.jpg)

Repeat for every movement and save the `.glb` as in the [previous part](#a-model-from-blender).

### Step 3. Tell the mod when to play what

```json
"animations": {
  "idle": "sway",
  "equip": "wave",
  "use": "*",
  "swing": { "clip": "spin", "speed": 1.5 },
  "hurt": "shock"
}
```

| Event | When |
|---|---|
| `idle` | nothing happens, repeats |
| `equip` | the item was taken in hand |
| `swing` | attack |
| `use` | right mouse button |
| `hurt` | you were hurt |
| `totem_pop` | the totem saved you |

The lower an event is in the table, the more important it is: it interrupts those above.

- `"*"` instead of a name: a random animation each time, except `idle`.
- `speed`: 2 is twice as fast, 0.5 half as fast.
- `fade`: seconds of smooth change from the previous pose, normally 0.25.

Do not animate hair, tail and skirt, physics takes care of them.

## Physics

![Hair and cloth while turning](images/guide/turn.gif)

Physics moves bones while you walk and turn. It needs one thing: the tail, hair or skirt must have **its own chain of bones**, each growing from the one before. In the picture of the bones above it is `tassel0`…`tassel3`.

### Step 1. Let the mod decide

```json
"physics": "auto"
```

The mod looks for words such as `tail`, `hair`, `skirt`, `cape`, `ribbon` and `ear` in the names of bones, also in Russian, Chinese and Japanese. Call your bones `Tail_1`, `Tail_2` and it just works.

### Step 2. Or write your own rules

```json
"physics": {
  "Tail_1": "tail",
  "Hair*": "hair",
  "Skirt*": { "type": "cloth", "softness": 0.7 }
}
```

Left is the name of a bone, right the type. A rule also works on all bones growing from this one, so the first bone is enough. A star stands for any letters: `Hair*` means `Hair_L` as well as `Hair_Back`. If two rules fit, the more exact name wins.

| Type | For |
|---|---|
| `tail` | a tail: keeps its shape and follows the body softly |
| `hair` | hair: keeps the hairstyle and sways a little |
| `braid` | a braid or a long ponytail: hangs down |
| `cloth` | skirt, cape: neighbouring strips stay together and keep out of the legs |
| `ribbon` | ribbons, tassels, earrings: hang freely |
| `ears` | ears: springy |
| `off` | leave this bone alone |

Fine tuning, all optional:

| Line | What it does |
|---|---|
| `"softness": 0.5` | from 0 (almost stiff) to 1 (very soft), normally 0.5 |
| `"hang": true` | `true`: hangs down; `false`: remembers the shape of the model |
| `"collide": false` | is not pushed away by the body; helps when something gets stuck |

You can mix them. Here the mod decides by itself but leaves the fringe alone:

```json
"physics": {
  "auto": true,
  "Hair_Front*": "off"
}
```

### You do not know the names of the bones?

"Profiles" → "Held item" → **"Model bones"**. It opens a file from `liveitems/info`: all animations with their length, the tree of bones (live ones are marked with an arrow) and a ready `"physics"` part to copy into the profile and change.

For experts: exact numbers for every bone can be put next to the model in `name.physics.json`. It is only read if the profile has no `physics` field.

## Scripts

**There are no scripts inside packs, and there will not be.** A pack is only models and settings, it runs nothing on your computer, so packs of other people are safe to install. The scripts below run in Blender and help you make models.

### Ready for Blender

| Script | What it does |
|---|---|
| [add_sway.py](scripts/add_sway.py) | adds a gentle sway of a bone, ready to use as `idle` |
| [export_glb.py](scripts/export_glb.py) | saves the `.glb` with the right settings |

How to run them:

1. Open the file by its link and press the download button at the top right.
2. In Blender select the armature (for the export also the model) and open the **Scripting** tab.
3. Press **Open** and choose the file. In `add_sway.py` change the lines at the top: bone, name, length, angle.
4. Press ▶.

![The script in Blender](images/guide/blender_script.jpg)

`export_glb.py` puts the model next to the `.blend` file, so save that first.

### For programmers

| File | What it does |
|---|---|
| [tools/make_wisp.py](../tools/make_wisp.py) | makes the whole Wisp: mesh, bones, animations, export. A good sample |
| [tools/pmx_to_glb.py](../tools/pmx_to_glb.py) | converts PMX and VMD (MikuMikuDance) to `.glb`. Needs the `mmd_tools` add-on, sample settings are in [tools/example.json](../tools/example.json) |
| [tools/lab.ps1](../tools/lab.ps1) | a window to play with cloth physics without the game |

More in the [Russian README](../README_ru.md#pmx--vmd---glb).

## Something does not work

If the mod could not read a file, it says so in red: "Profiles" → "Packs". Here a comma is missing in line 3, so the mod stumbled at line 4:

![A mistake in a file](images/guide/en/menu_error.jpg)

| What you see | What to do |
|---|---|
| A red line with `.json` and the word line | a typo in that line or the one above, usually a comma or quotation mark |
| The error mentions compression | save the model from Blender with Compression off |
| The pack is loaded but the item looks normal | switch the model on with its button below the pack |
| The model is white | the picture is not connected to Base Color |
| Skin is too pale with shaders | "Quality", colour sliders at the bottom |
| No animations | Push Down was not pressed, or NLA Tracks was not chosen in the export |
| Hair does not move | look at "Model bones": does the hair have its own bones? Also check the level: "Economy" has no live physics |
| The whole head swings at once | the rule is on a bone that is too important, name the next one |
| Too loose | lower `softness` |
| The model shows its back | "Position" → "Turn" |

Details of errors are in `logs/latest.log`. Still stuck? Write in [Issues](https://github.com/dzerotsu/LiveItems/issues) and attach that file.

## Sharing

Zip the folder of the pack and send it. The other person unpacks it and drops it on the game window.

Only share what you made yourself or have permission for. Many authors of game and anime models forbid uploading them again, it says so in a file next to the model.

---

## Authors of the models in the screenshots

The Genshin Impact characters belong to HoYoverse. Models: 观海. Animations: 动作 by RK贝今天也很快乐. They are shown only as a demonstration, are not part of the mod and are not distributed here. The Wisp was made for LiveItems, [MIT](../LICENSE) license.
