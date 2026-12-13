# LiveItems

[По-русски](README_ru.md) · **[Guide with screenshots](docs/guide.md)**

A client-side mod for **NeoForge** that shows animated 3D models (GLB) in place of items: in your hand, in the inventory, on the ground and in item frames. Hair, cloth and tails move by themselves.

![The example model instead of an item](docs/images/wisp.png)

## Features
- **Any item, any model.** Drop a `.glb` file on the game window and it replaces the item you hold.
- **Animations** for holding, right click, attack, damage and the totem, or a random one each time.
- **Live physics** for hair, skirts, ribbons and tails. `"physics": "auto"` finds them by the names of the bones.
- **Packs without code.** A pack is a folder with models and text files. It cannot run anything on your computer.
- **Menu on H**: packs, animations, position and size, graphics levels from weak to strong computers.
- **Light on memory.** Only models that are switched on and in view are loaded.
- **Shader packs.** Works with Iris, with colour sliders for every model. Tested with Complementary Reimagined.

Only you see the models; the server does not need the mod.

## Versions
| Minecraft | NeoForge | File | Source |
|---|---|---|---|
| 26.3 | 26.3.0.78+ | `liveitems-mc26.3-0.1.0.jar` | [mc/26.3](https://github.com/dzerotsu/LiveItems/tree/mc/26.3) |
| 26.2 | 26.2.0.57+ | `liveitems-mc26.2-0.1.0.jar` | [mc/26.2](https://github.com/dzerotsu/LiveItems/tree/mc/26.2) |
| 1.21.11 | 21.11.38-beta+ | `liveitems-mc1.21.11-0.1.0.jar` | [mc/1.21.11](https://github.com/dzerotsu/LiveItems/tree/mc/1.21.11) |
| 1.21.1 | 21.1.200+ | `liveitems-0.1.0.jar` | [main](https://github.com/dzerotsu/LiveItems) |

Shaders on 26.2: Iris 1.11.4 needs Sodium 0.9.2, the game does not start with Sodium 0.9.4.

## Installation
1. Install NeoForge for your Minecraft version, download the matching jar from [Releases](https://github.com/dzerotsu/LiveItems/releases) and put it into `mods`.
2. Start the game. A folder `liveitems` appears next to `mods`.
3. Put packs into `liveitems/packs`, press **H**, "Profiles", "Packs", "Load".

The mod comes with one small example model, the Wisp. Character models are not included.

## Make your own pack
**The easy way:** give your model and [our instructions](ai/liveitems-pack/SKILL.md) to an AI assistant, it makes the pack for you. [How to do it](docs/guide.md#let-an-ai-make-the-pack)

Press **H** → "Profiles" → "Packs" → **"Guide"** for step-by-step instructions, and **"Create example"** for a small pack in which every line is explained. The same with screenshots, Blender and scripts: [the guide](docs/guide.md).

```
liveitems/packs/my_pack/
  pack.json     {"title": "My pack", "description": "...", "author": "..."}
  pack.png      square picture (optional)
  fox.glb
  fox.json
```

```json
{
  "title": "Fox",
  "item": "minecraft:totem_of_undying",
  "model": "fox.glb",
  "gui": "model",
  "animations": { "idle": "idle", "use": "*" },
  "physics": "auto"
}
```

Please share only models you made yourself or may redistribute.

## Known problems
- Cloth of a figure that lies on its side can tremble.
- Other players do not see your right-click animation.

## Building
JDK 21, then `gradlew build`. The jar appears in `build/libs`. Converter and test tools are described in the [Russian README](README_ru.md).

## License
[MIT](LICENSE), including the Wisp model. Models in other people's packs have their own terms.

## Credits
Techniques for hair and cloth: [KawaiiPhysics](https://github.com/pafuhana1213/KawaiiPhysics) (pafuhana1213, MIT), [Fast Simulation of Inextensible Hair and Fur](https://matthias-research.github.io/pages/publications/FTLHairFur.pdf) (Müller, Kim, Chentanez), [Fix Your Timestep!](https://gafferongames.com/post/fix_your_timestep/) (Glenn Fiedler).