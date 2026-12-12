package dev.liveitems.dev;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.mojang.blaze3d.platform.InputConstants;

import dev.liveitems.LiveConfig;
import dev.liveitems.LiveItems;
import dev.liveitems.anim.Animator;
import dev.liveitems.anim.Trigger;
import dev.liveitems.gui.LiveMenu;
import dev.liveitems.pack.LiveDef;
import dev.liveitems.pack.PackLoader;
import dev.liveitems.pack.Packs;
import dev.liveitems.pack.Profiles;
import dev.liveitems.pack.Workshop;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.core.registries.Registries;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;

/** Development only (-Dliveitems.shots=true): creates a world, shows the item from every side, saves screenshots and quits. */
public final class DevShots {
    private static final MouseButtonInfo CLICK = new MouseButtonInfo(InputConstants.MOUSE_BUTTON_LEFT, 0);
    private static final Map<Integer, Runnable> STEPS = new TreeMap<>();
    private static final boolean PLAY = Boolean.getBoolean("liveitems.play");
    private static boolean creating;
    private static int ticks;

    private DevShots() {}

    public static void install() {
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            if (STEPS.isEmpty() && !creating) plan();
            tick();
        });
    }

    /** Not earlier: mods are created before the game itself. */
    private static void plan() {
        Minecraft mc = Minecraft.getInstance();
        if (PLAY) { // gradlew runClient -Pplay: the same world, left to the human
            at(20, () -> {
                for (String c : new String[] {"time set 6000", "weather clear", "gamerule advance_time false", "gamerule spawn_mobs false",
                        "give @s minecraft:totem_of_undying 5"}) {
                    command(c);
                }
            });
            return;
        }
        at(20, () -> {
            for (String c : new String[] {"gamerule send_command_feedback false", "time set 6000", "weather clear", "gamerule advance_time false", "gamerule spawn_mobs false",
                    "item replace entity @s weapon.mainhand with minecraft:totem_of_undying",
                    "tp @s ~ ~ ~ 200 5", "summon item ^2 ^1 ^4 {Item:{id:\"minecraft:totem_of_undying\",count:1},PickupDelay:32767}"}) {
                command(c);
            }
        });
        at(90, () -> {
            LiveConfig.choose(LiveConfig.Preset.QUALITY);
            LiveItems.LOG.info("Improved transparency {}", mc.options.improvedTransparency().get());
        });
        shot(120, "1_firstperson");
        at(122, () -> Animator.localUse(InteractionHand.MAIN_HAND));
        shot(165, "2_use");
        at(200, () -> {
            mc.gui.hud.toggle();
            mc.options.fov().set(40);
            mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
        });
        shot(260, "3_front");
        at(262, () -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK));
        shot(290, "4_back");
        for (int t = 291; t < 298; t++) at(t, () -> mc.player.setYRot(mc.player.getYRot() - 25));
        shot(299, "4_back_turning");
        at(310, () -> {
            mc.gui.hud.toggle();
            mc.options.fov().set(70);
            mc.options.setCameraType(CameraType.FIRST_PERSON);
        });
        // turning quickly: live hair has to lag behind
        for (int t = 315; t < 322; t++) at(t, () -> mc.player.setYRot(mc.player.getYRot() + 25));
        shot(322, "5_turning");
        shot(325, "5_turning2");
        at(326, () -> {
            mc.player.setXRot(60); // looking down: hair has to fall towards the ground, away from the viewer
        });
        shot(329, "5_down");
        at(330, () -> mc.player.setXRot(5));
        at(331, () -> mc.gui.setScreen(new LiveMenu()));
        shot(345, "6_menu_packs");
        at(346, () -> mc.gui.screen().mouseScrolled(20, 100, 0, -20));
        shot(352, "6_menu_packs_scrolled");
        at(353, () -> press("liveitems.unload"));
        at(380, () -> LiveItems.LOG.info("UNLOADED {} bytes {} model {}", Packs.isLoaded("genshin"), PackLoader.bytes(), model()));
        shot(381, "6_menu_unloaded");
        at(382, () -> press("liveitems.load"));
        at(460, () -> LiveItems.LOG.info("LOADED {} bytes {} model {}", Packs.isLoaded("genshin"), PackLoader.bytes(), model()));
        at(461, () -> press("liveitems.for_item"));
        shot(470, "6_menu_item");
        at(471, () -> Profiles.active(Items.TOTEM_OF_UNDYING).actions.put(Trigger.USE, new LiveDef.Action(LiveDef.RANDOM, 1, 0.25f)));
        for (int i = 0; i < 8; i++) {
            at(472 + i * 8, () -> Animator.localUse(InteractionHand.MAIN_HAND));
            at(474 + i * 8, () -> LiveItems.LOG.info("CLICK {}", Animator.playing()));
        }
        for (int i = 0; i < 8; i++) {
            at(545 + i * 4, () -> Animator.localUse(InteractionHand.MAIN_HAND));
            at(546 + i * 4, () -> LiveItems.LOG.info("HOLD {}", Animator.playing()));
        }
        int tick = 580;
        for (String name : new String[] {"emotes", "place", "quality"}) {
            int index = List.of("profiles", "emotes", "place", "quality").indexOf(name);
            at(tick, () -> ((Button) mc.gui.screen().children().get(index)).onPress(CLICK));
            shot(tick + 12, "7_menu_" + name);
            tick += 14;
        }
        at(tick, () -> {
            for (var child : List.copyOf(mc.gui.screen().children())) {
                if (!(child instanceof net.minecraft.client.gui.components.AbstractSliderButton s) || !s.getMessage().getString().contains(
                        net.minecraft.network.chat.Component.translatable("liveitems.tone.color").getString())) continue;
                s.mouseClicked(new MouseButtonEvent(s.getX() + s.getWidth() * 0.95, s.getY() + 5, CLICK), false);
                s.mouseReleased(new MouseButtonEvent(s.getX() + s.getWidth() * 0.95, s.getY() + 5, CLICK));
            }
        });
        shot(tick + 25, "7_menu_tone");
        at(tick + 26, () -> {
            LiveDef d = Profiles.active(Items.TOTEM_OF_UNDYING);
            LiveItems.LOG.info("TONE {} {}", d.id, d.tone());
            press("liveitems.reset");
        });
        at(tick + 50, () -> LiveItems.LOG.info("TONE RESET {} {}", Profiles.active(Items.TOTEM_OF_UNDYING).ownTone, Profiles.active(Items.TOTEM_OF_UNDYING).tone()));
        tick += 52;
        for (LiveConfig.Preset p : LiveConfig.Preset.values()) {
            at(tick, () -> {
                mc.gui.setScreen(null);
                LiveConfig.choose(p);
            });
            at(tick + 80, () -> LiveItems.LOG.info("COST {}: pose {} + springs {} + skin {} + draw {} us, {} fps", p, Math.round(Animator.poseMicros),
                    Math.round(Animator.springMicros), Math.round(Animator.skinMicros), Math.round(Animator.drawMicros), mc.getFps()));
            if (p.ordinal() < 3) shot(tick + 70, "8_" + p.name().toLowerCase(java.util.Locale.ROOT));
            tick += 82;
        }
        at(tick, () -> {
            LiveConfig.choose(LiveConfig.Preset.QUALITY);
            Profiles.of(Items.TOTEM_OF_UNDYING).stream().filter(d -> d.source == LiveDef.Source.BUILT_IN).findFirst()
                    .ifPresent(d -> Profiles.choose(Items.TOTEM_OF_UNDYING, d));
            PackLoader.reload();
        });
        shot(tick + 50, "9_built_in");
        at(tick + 52, () -> Profiles.of(Items.TOTEM_OF_UNDYING).stream().findFirst().ifPresent(d -> {
            Profiles.choose(Items.TOTEM_OF_UNDYING, d);
            PackLoader.reload();
        }));
        at(tick + 54, () -> { // everything the menu does with files
            LiveDef own = Profiles.editable(Profiles.active(Items.TOTEM_OF_UNDYING));
            own.setDisplay("firstperson", new LiveDef.Display(new org.joml.Vector3f(0, -50, 0), new org.joml.Vector3f(-0.3f, 0.1f, 0), 0.4f));
            Profiles.save(own);
            String ref = Profiles.importModel(mc.gameDirectory.toPath().resolve("../src/main/resources/assets/liveitems/liveitems/wisp.glb"));
            com.google.gson.JsonObject json = new com.google.gson.JsonObject();
            json.addProperty("model", ref);
            Profiles.create(Items.DIAMOND_SWORD, json, "Test sword");
            PackLoader.reload();
        });
        at(tick + 100, () -> {
            LiveDef a = Profiles.active(Items.TOTEM_OF_UNDYING), b = Profiles.active(Items.DIAMOND_SWORD);
            LiveItems.LOG.info("PROFILES totem {} x {} / sword {} {} read {}", a.id, a.display("firstperson").translation().x, b.id, b.modelRef, b.model != null);
        });
        shot(tick + 105, "a_own_profile");
        // making packs: the example, the mistakes shown in the menu, rules for physics
        int make = tick + 110;
        at(make, () -> {
            command("item replace entity @s weapon.mainhand with minecraft:stick");
            java.nio.file.Path example = Workshop.example();
            LiveItems.LOG.info("EXAMPLE {} GUIDE {}", example, Workshop.guide());
            Packs.setLoaded(example.getFileName().toString(), true);
            PackLoader.reload();
        });
        at(make + 10, () -> {
            Profiles.switchOn(Profiles.of(Items.STICK).getFirst(), true);
            PackLoader.reload();
        });
        at(make + 30, () -> mc.gui.setScreen(new LiveMenu()));
        at(make + 31, () -> press("liveitems.tab.profiles"));
        at(make + 32, () -> press("liveitems.for_item"));
        shot(make + 40, "b_example_item");
        at(make + 41, () -> {
            LiveDef d = Profiles.active(Items.STICK);
            LiveItems.LOG.info("STICK {} physics {} problems {} report {}", d.id, d.model.physics != null, d.model.problems, Workshop.report(d));
        });
        at(make + 42, () -> press("liveitems.packs"));
        shot(make + 50, "b_errors");
        at(make + 51, () -> mc.gui.screen().mouseScrolled(20, 100, 0, -60));
        shot(make + 58, "b_packs_end");
        at(make + 59, () -> {
            mc.gui.setScreen(null);
            command("item replace entity @s weapon.mainhand with minecraft:blaze_rod");
        });
        at(make + 75, () -> mc.gui.setScreen(new LiveMenu()));
        at(make + 76, () -> press("liveitems.tab.profiles"));
        at(make + 77, () -> press("liveitems.for_item"));
        at(make + 80, () -> mc.gui.screen().mouseScrolled(20, 100, 0, -60));
        shot(make + 88, "b_auto");
        at(make + 90, () -> press("liveitems.physics"));
        at(make + 110, () -> {
            LiveDef d = Profiles.active(Items.BLAZE_ROD);
            LiveItems.LOG.info("NEXT MODE {} {} physics {} problems {}", d.id, d.physics, d.model.physics != null, d.model.problems);
            mc.gui.setScreen(null);
        });
        for (int t = make + 120; t < make + 127; t++) at(t, () -> mc.player.setYRot(mc.player.getYRot() + 25));
        shot(make + 126, "b_auto_turning");
        at(make + 130, () -> {
            command("kill @e[type=item]");
            command("item replace entity @s weapon.mainhand with minecraft:totem_of_undying");
            mc.gui.setScreen(new LiveMenu());
            press("liveitems.packs");
        });
        at(make + 150, () -> LiveItems.LOG.info("IN VIEW bytes {}", PackLoader.bytes()));
        for (int i = 0; i < 2; i++) {
            String name = i == 0 ? "Аяка" : "Шилонен";
            at(make + 151 + i * 30, () -> mc.gui.screen().children().stream().filter(c -> c instanceof Button b && b.getMessage().getString().equals(name))
                    .findFirst().ifPresentOrElse(c -> ((Button) c).onPress(CLICK), () -> LiveItems.LOG.error("No button {}", name)));
            at(make + 175 + i * 30, () -> LiveItems.LOG.info("SWITCHED {} bytes {}", model(), PackLoader.bytes()));
            shot(make + 176 + i * 30, "c_choice_" + i);
        }
        at(make + 215, () -> {
            mc.gui.setScreen(null);
            command("clear @s");
        });
        at(make + 900, () -> LiveItems.LOG.info("NOT SEEN bytes {}", PackLoader.bytes()));
        at(make + 901, () -> command("give @s minecraft:totem_of_undying"));
        at(make + 940, () -> LiveItems.LOG.info("SEEN AGAIN {} bytes {}", model(), PackLoader.bytes()));
        shot(make + 941, "c_again");
        at(make + 943, () -> mc.gameRenderer.displayItemActivation(new net.minecraft.world.item.ItemStack(Items.TOTEM_OF_UNDYING)));
        shot(make + 960, "d_totem");
        at(make + 965, mc::stop);
    }

    private static String model() {
        LiveDef def = Profiles.active(Items.TOTEM_OF_UNDYING);
        return def == null ? "none" : def.id + (def.model == null ? " without model" : "");
    }

    /** Presses the first button with this text. */
    private static void press(String key) {
        String text = net.minecraft.network.chat.Component.translatable(key).getString();
        for (var child : Minecraft.getInstance().gui.screen().children()) {
            if (child instanceof Button b && b.active && (b.getMessage().getString().equals(text) || b.getMessage().getString().startsWith(text + ":"))) {
                b.onPress(CLICK);
                return;
            }
        }
        LiveItems.LOG.error("No button {}", text);
    }

    private static void at(int tick, Runnable step) {
        STEPS.put(tick, step);
    }

    private static void shot(int tick, String name) {
        at(tick, () -> {
            Minecraft mc = Minecraft.getInstance();
            LiveItems.LOG.info("SHOT {} at {} fps", name, mc.getFps());
            Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1, m -> {});
        });
    }

    private static void command(String command) {
        Minecraft.getInstance().player.connection.sendCommand(command);
    }

    private static void tick() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            if (!creating && mc.gui.screen() instanceof TitleScreen && mc.gui.overlay() == null) {
                creating = true;
                mc.options.pauseOnLostFocus = false;
                mc.options.getSoundSourceOptionInstance(SoundSource.MASTER).set(PLAY ? 0.4 : 0.0);
                LevelSettings settings = new LevelSettings("liveitems_dev", GameType.CREATIVE,
                        new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
                if (PLAY && mc.getLevelSource().levelExists("liveitems_dev")) {
                    STEPS.clear();
                    mc.createWorldOpenFlows().openWorld("liveitems_dev", () -> {});
                    return;
                }
                mc.createWorldOpenFlows().createFreshLevel("liveitems_dev", settings, new WorldOptions(1, false, false),
                        r -> r.lookupOrThrow(Registries.WORLD_PRESET).getOrThrow(WorldPresets.FLAT).value().createWorldDimensions(),
                        mc.gui.screen());
            }
            return;
        }
        if (mc.player == null) return;
        Runnable step = STEPS.get(++ticks);
        if (step != null) step.run();
    }
}
