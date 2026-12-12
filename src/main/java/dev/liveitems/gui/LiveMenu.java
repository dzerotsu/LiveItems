package dev.liveitems.gui;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;

import org.joml.Vector3f;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.blaze3d.platform.NativeImage;

import dev.liveitems.LiveConfig;
import dev.liveitems.LiveItems;
import dev.liveitems.anim.Animator;
import dev.liveitems.anim.Trigger;
import dev.liveitems.pack.LiveDef;
import dev.liveitems.pack.PackLoader;
import dev.liveitems.pack.Packs;
import dev.liveitems.model.AutoPhysics;
import dev.liveitems.pack.Profiles;
import dev.liveitems.pack.Workshop;
import dev.liveitems.render.ShaderTone;
import dev.liveitems.render.SmoothTexture;
import com.mojang.blaze3d.Blaze3D;
import net.minecraft.util.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** Panel on the left, the held model stays visible on the right and reacts at once. */
public final class LiveMenu extends Screen {
    private enum Tab { PROFILES, EMOTES, PLACE, QUALITY }

    private record Cell(AbstractWidget widget, int y) {}

    /** Picture of a pack on the graphics card. */
    private record Picture(Identifier id, int width, int height) {}

    private static final int ROW = 23, TOP = 34, MARGIN = 8, FOOTER = 18;

    private static int pictureNumber;
    private static Tab tab = Tab.PROFILES;
    /** The profiles tab shows either all packs or the profiles of the held item. */
    private static boolean packs = true;
    private static boolean repeat;
    private static String place = "firstperson";

    /** Scrolled part of the panel, positions are relative to its top. */
    private final List<Cell> cells = new ArrayList<>();
    private final Map<Path, Picture> pictures = new HashMap<>();
    private final CameraType cameraBefore;
    private int panel, contentHeight;
    private double scroll, scrollTarget;
    private boolean unsaved, dragging, recolor;
    private int version;
    private LiveDef def;
    private Item item;
    private Component notice;
    public LiveMenu() {
        super(tr("title"));
        cameraBefore = net.minecraft.client.Minecraft.getInstance().options.getCameraType();
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable("liveitems." + key, args);
    }

    // ---- layout ----

    @Override
    protected void init() {
        panel = Math.clamp(width * 48L / 100, 200, 300);
        ItemStack held = minecraft.player == null ? ItemStack.EMPTY : minecraft.player.getMainHandItem();
        if (held.isEmpty() && minecraft.player != null) held = minecraft.player.getOffhandItem();
        item = held.isEmpty() ? null : held.getItem();
        def = held.isEmpty() ? null : Profiles.find(held);
        version = PackLoader.version();

        int w = (panel - MARGIN * 2) / Tab.values().length;
        for (Tab t : Tab.values()) {
            Flat.Button b = new Flat.Button(tr("tab." + lower(t)), Flat.Style.TAB, () -> open(t));
            b.setRectangle(w, 22, MARGIN + t.ordinal() * w, 5);
            b.selected = t == tab;
            addRenderableWidget(b);
        }
        cells.clear();
        contentHeight = 0;
        if (tab == Tab.QUALITY) quality();
        else if (tab == Tab.PROFILES) profiles();
        else if (item == null) text(tr("no_item"));
        else if (def == null) text(tr("no_profile"));
        else if (def.model == null) missing();
        else if (tab == Tab.EMOTES) emotes();
        else place();
        cells.forEach(c -> addWidget(c.widget));
        layout();
    }
    private void open(Tab t) {
        tab = t;
        scroll = scrollTarget = 0;
        notice = null;
        camera();
        rebuildWidgets();
    }

    /** The place tab shows the hand that is being adjusted. */
    private void camera() {
        boolean third = tab == Tab.PLACE && place.equals("thirdperson");
        minecraft.options.setCameraType(third ? CameraType.THIRD_PERSON_FRONT : CameraType.FIRST_PERSON);
    }

    private int bottom() {
        return height - FOOTER;
    }

    private int maxScroll() {
        return Math.max(0, contentHeight - (bottom() - TOP));
    }

    private void layout() {
        scrollTarget = Math.clamp(scrollTarget, 0, maxScroll());
        scroll = Math.clamp(scroll, 0, maxScroll());
        for (Cell c : cells) {
            int y = TOP + c.y - (int) Math.round(scroll);
            c.widget.setY(y);
            c.widget.visible = y + c.widget.getHeight() > TOP && y < bottom();
        }
    }

    @Override
    public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (x > panel) return super.mouseScrolled(x, y, dx, dy);
        scrollTarget -= dy * 33;
        layout();
        return true;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
        double x = click.x(), y = click.y();
        if (x >= panel - 7 && x <= panel && y >= TOP && y < bottom() && maxScroll() > 0) {
            dragging = true;
            drag(y);
            return true;
        }
        // rows that are scrolled under the tabs or the bottom line must not react
        if (x < panel && y >= bottom() || x < panel && y >= 27 && y < TOP) return false;
        if (x < panel && y < TOP) {
            for (var child : children()) if (child instanceof Flat.Button b && b.getY() == 5 && b.getHeight() == 22 && b.mouseClicked(click, twice)) return true;
            return false;
        }
        return super.mouseClicked(click, twice);
    }

    private void drag(double y) {
        scroll = scrollTarget = Math.clamp((y - TOP) / (bottom() - TOP), 0, 1) * maxScroll();
        layout();
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent click, double dx, double dy) {
        if (!dragging) return super.mouseDragged(click, dx, dy);
        drag(click.y());
        return true;
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent click) {
        dragging = false;
        return super.mouseReleased(click);
    }

    /** Room for the content, without the scroll bar. */
    private int inner() {
        return panel - MARGIN * 2 - 2;
    }

    private void row(AbstractWidget... widgets) {
        int w = (inner() + 3) / widgets.length;
        for (int i = 0; i < widgets.length; i++) {
            widgets[i].setX(MARGIN + i * w);
            widgets[i].setWidth(w - 3);
            cells.add(new Cell(widgets[i], contentHeight));
        }
        contentHeight += ROW;
    }

    private void text(Component text) {
        MultiLineTextWidget w = new MultiLineTextWidget(Component.empty().append(text).withColor(0xBDB8D0), font).setMaxWidth(inner());
        w.setX(MARGIN);
        cells.add(new Cell(w, contentHeight + 3));
        contentHeight += w.getHeight() + 8;
    }

    private Flat.Button button(Component label, Runnable action) {
        return new Flat.Button(label, Flat.Style.NORMAL, action);
    }

    private Flat.Button choice(Component label, boolean selected, Runnable action) {
        Flat.Button b = button(label, action);
        b.selected = selected;
        return b;
    }

    private <T> Flat.Cycle<T> cycle(Component label, List<T> values, T current, java.util.function.Function<T, Component> name, Consumer<T> action) {
        return new Flat.Cycle<>(label, values, current, name, action);
    }
    private Flat.Slider slider(String key, double min, double max, double value, String format, DoubleConsumer action) {
        return new Flat.Slider(min, max, value, v -> Component.empty().append(tr(key)).append(": " + String.format(Locale.ROOT, format, v)), action);
    }

    // ---- tabs ----

    private void emotes() {
        row(cycle(tr("repeat"), List.of(false, true), repeat, v -> tr(v ? "yes" : "no"), v -> repeat = v), button(tr("stop"), Animator::stopEmote));
        List<String> clips = List.copyOf(def.model.glb.clips.keySet());
        for (int i = 0; i < clips.size(); i += 2) {
            Flat.Button[] pair = new Flat.Button[2];
            for (int k = 0; k < 2; k++) {
                String clip = i + k < clips.size() ? clips.get(i + k) : null;
                pair[k] = button(clip == null ? Component.empty() : clipName(clip), () -> Animator.emote(clip, repeat));
                pair[k].active = clip != null;
            }
            row(pair);
        }
        text(tr("bindings"));
        List<String> options = new ArrayList<>(clips);
        options.addFirst("");
        List<String> withRandom = new ArrayList<>(options);
        withRandom.add(1, LiveDef.RANDOM);
        for (Trigger t : Trigger.values()) {
            LiveDef.Action a = def.actions.get(t);
            String current = a == null || !withRandom.contains(a.clip()) ? "" : a.clip();
            row(cycle(tr("trigger." + lower(t)), t == Trigger.IDLE ? options : withRandom, current, this::clipName, v -> edit(d -> {
                if (v.isEmpty()) d.actions.remove(t);
                else {
                    LiveDef.Action now = d.actions.get(t);
                    d.actions.put(t, new LiveDef.Action(v, now == null ? 1 : now.speed(), now == null ? 0.25f : now.fade()));
                }
            })), slider("speed", 0.25, 3, a == null ? 1 : a.speed(), "%.2f", v -> edit(d -> {
                LiveDef.Action now = d.actions.get(t);
                if (now != null) d.actions.put(t, new LiveDef.Action(now.clip(), (float) v, now.fade()));
            })));
        }
    }

    /** Known clips get a translated name, others are shown as they are called in the file. */
    private Component clipName(String clip) {
        if (clip.equals(LiveDef.RANDOM)) return tr("random");
        return clip.isEmpty() ? tr("none") : Component.translatableWithFallback("liveitems.clip." + clip, clip);
    }

    /** The profile exists but its model is not there. */
    private void missing() {
        Packs.Info pack = def.pack() == null ? null : Packs.get(def.pack());
        if (pack != null && !Packs.isLoaded(pack.id())) {
            text(tr("pack_off", pack.title()));
            row(new Flat.Button(tr("load"), Flat.Style.ACCENT, () -> load(pack)));
        } else {
            text(def.broken ? tr("broken", def.title) : tr("loading"));
        }
    }

    private void profiles() {
        row(choice(tr("packs"), packs, () -> show(true)), choice(tr("for_item"), !packs, () -> show(false)));
        contentHeight += 3;
        if (packs) packs();
        else if (item == null) text(tr("no_item"));
        else itemProfiles();
    }

    private void show(boolean allPacks) {
        packs = allPacks;
        scroll = scrollTarget = 0;
        notice = null;
        rebuildWidgets();
    }

    private void packs() {
        if (!Packs.errors().isEmpty()) {
            text(tr("errors").withStyle(net.minecraft.ChatFormatting.RED));
            for (String line : Packs.errors().stream().limit(6).toList()) text(Component.literal(line).withStyle(net.minecraft.ChatFormatting.RED));
        }
        if (Packs.all().isEmpty()) text(tr("no_packs"));
        for (Packs.Info pack : Packs.all()) {
            boolean loaded = Packs.isLoaded(pack.id());
            Picture picture = pack.icon() == null ? null : pictures.computeIfAbsent(pack.icon(), LiveMenu::picture);
            MutableComponent footer = tr("pack_info", pack.defs().size(), Math.max(1, Math.round(pack.size() / 1048576.0)));
            if (!pack.author().isEmpty()) footer.append(" · " + pack.author());
            Flat.Card card = new Flat.Card(inner(), Component.literal(pack.title()), pack.description(), footer,
                    picture == null ? null : picture.id, picture == null ? 0 : picture.width, picture == null ? 0 : picture.height, loaded);
            card.setX(MARGIN);
            cells.add(new Cell(card, contentHeight));
            Flat.Button b = new Flat.Button(tr(loaded ? "unload" : "load"), loaded ? Flat.Style.NORMAL : Flat.Style.ACCENT, () -> {
                if (loaded) unload(pack);
                else load(pack);
            });
            b.active = !PackLoader.isLoading();
            b.setX(MARGIN + inner() - 78);
            b.setWidth(74);
            b.setHeight(16);
            cells.add(new Cell(b, contentHeight + Flat.Card.HEIGHT - 20));
            contentHeight += Flat.Card.HEIGHT + 5;
            if (loaded) models(pack);
        }
        row(button(tr("pack_folder"), () -> folder(Packs.FOLDER)), button(tr("refresh"), this::reload));
        text(tr("drop_pack"));
        contentHeight += 3;
        text(tr("make_pack"));
        row(button(tr("guide"), () -> open(Workshop.guide())), button(tr("example"), () -> {
            Path folder = Workshop.example();
            reload();
            notice = folder == null ? tr("failed") : tr("example_added", folder.getFileName().toString());
        }));
    }

    /** Switches for the models of a loaded pack; an item can show only one of them. */
    private void models(Packs.Info pack) {
        Map<Item, List<LiveDef>> byItem = new java.util.LinkedHashMap<>();
        for (LiveDef d : pack.defs()) byItem.computeIfAbsent(BuiltInRegistries.ITEM.getValue(d.item), k -> new ArrayList<>()).add(d);
        byItem.forEach((target, defs) -> {
            text(tr("instead_of", new ItemStack(target).getHoverName()));
            for (int i = 0; i < defs.size(); i += 2) {
                List<Flat.Button> pair = new ArrayList<>();
                for (LiveDef d : defs.subList(i, Math.min(defs.size(), i + 2))) {
                    boolean on = Profiles.all().stream().anyMatch(x -> x.id.equals(d.id) && Profiles.isOn(x));
                    Flat.Button b = choice(Component.literal(d.title), on, () -> {
                        save();
                        Profiles.switchOn(d, !on);
                        reload();
                    });
                    b.setTooltip(Tooltip.create(d.name != null ? tr("named", d.name) : tr(on ? "model_on" : "model_off")));
                    pair.add(b);
                }
                row(pair.toArray(Flat.Button[]::new));
            }
        });
        if (byItem.size() > 1) {
            row(button(tr("all_on"), () -> all(pack, byItem, true)), button(tr("all_off"), () -> all(pack, byItem, false)));
        }
        contentHeight += 6;
    }

    private void all(Packs.Info pack, Map<Item, List<LiveDef>> byItem, boolean on) {
        save();
        byItem.forEach((target, defs) -> {
            for (LiveDef d : defs) if (d.name != null) Profiles.switchOn(d, on);
            LiveDef now = Profiles.active(target);
            boolean own = now != null && pack.id().equals(now.pack()) && now.source == LiveDef.Source.FOLDER;
            if (on != own) defs.stream().filter(d -> d.name == null).findFirst().ifPresent(d -> Profiles.switchOn(d, on));
        });
        reload();
    }

    /** @return null when the file is no readable PNG */
    private static Picture picture(Path file) {
        try (InputStream in = Files.newInputStream(file)) {
            NativeImage image = NativeImage.read(in);
            int w = image.getWidth(), h = image.getHeight();
            Identifier id = Identifier.fromNamespaceAndPath(LiveItems.ID, "picture/" + pictureNumber++);
            net.minecraft.client.Minecraft.getInstance().getTextureManager().register(id, new SmoothTexture(id.getPath(), image));
            return new Picture(id, w, h);
        } catch (IOException | RuntimeException e) {
            LiveItems.LOG.warn("Could not read {}: {}", file, e.toString());
            return null;
        }
    }

    private void load(Packs.Info pack) {
        save();
        Packs.setLoaded(pack.id(), true);
        LiveDef only = pack.defs().size() == 1 ? pack.defs().getFirst() : null;
        boolean use = only != null && only.name == null && Profiles.isFree(BuiltInRegistries.ITEM.getValue(only.item));
        if (use) Profiles.switchOn(only, true);
        reload();
        if (!use && !pack.defs().isEmpty()) notice = tr("choose_models");
        rebuildWidgets();
    }

    private void unload(Packs.Info pack) {
        save();
        Packs.setLoaded(pack.id(), false);
        reload();
        rebuildWidgets();
    }

    private void choose(LiveDef d) {
        save();
        Profiles.choose(item, d);
        if (d != null && d.pack() != null) Packs.setLoaded(d.pack(), true);
        reload();
    }

    private void open(Path file) {
        if (file == null) notice = tr("failed");
        else Blaze3D.openPath(file);
    }

    private void folder(Path folder) {
        try {
            Files.createDirectories(folder);
        } catch (IOException e) {
            LiveItems.LOG.error("Could not create {}", folder, e);
        }
        Blaze3D.openPath(folder);
    }

    private void itemProfiles() {
        text(new ItemStack(item).getHoverName());
        for (LiveDef d : Profiles.of(item)) {
            Flat.Button b = choice(Component.literal(d.title).append(" §7").append(tr("source." + lower(d.source))), d == def, () -> choose(d));
            if (d.name != null) b.setTooltip(Tooltip.create(tr("named", d.name)));
            row(b);
        }
        row(choice(tr("off"), def == null, () -> choose(null)));

        Flat.Button add = button(tr("new"), () -> {
            String model = def != null ? def.modelRef : Profiles.models().getFirst();
            create(model);
        });
        add.active = !Profiles.models().isEmpty();
        Flat.Button copy = button(tr("copy"), () -> {
            Profiles.create(item, def.toJson(), def.title + " 2");
            reload();
        });
        copy.active = def != null;
        row(add, copy);
        if (def != null) {
            text(tr("edit", def.title));
            boolean own = def.source == LiveDef.Source.USER;
            if (own) {
                EditBox title = new EditBox(font, 0, 0, 10, 18, tr("name"));
                title.setMaxLength(40);
                title.setValue(def.title);
                title.moveCursorToStart(false); // it was narrow when the text was set and would show nothing
                title.setResponder(v -> {
                    def.title = v.isBlank() ? def.id : v;
                    unsaved = true;
                });
                row(title);
                List<String> models = new ArrayList<>(Profiles.models());
                if (!models.contains(def.modelRef)) models.add(def.modelRef);
                row(cycle(tr("model"), models, def.modelRef, v -> Component.literal(v.substring(v.lastIndexOf('/') + 1).replace("file:", "")), v -> {
                    def.modelRef = v;
                    def.midModelRef = null;
                    def.lowModelRef = null;
                    unsaved = true;
                }));
                row(button(tr("apply_model"), this::reload), new Flat.Button(tr("delete"), Flat.Style.DANGER, () -> {
                    Profiles.delete(def);
                    unsaved = false;
                    reload();
                }));
                row(cycle(tr("lighting"), List.of(true, false), def.flatLight, v -> tr(v ? "lighting.flat" : "lighting.world"), v -> edit(d -> d.flatLight = v)),
                        cycle(tr("hold"), List.of(true, false), def.inFist, v -> tr(v ? "hold.fist" : "hold.item"), v -> edit(d -> d.inFist = v)));
            } else {
                text(tr("read_only"));
            }
            if (def.model != null) physics();
            else if (def.broken) text(tr("broken", def.title).withStyle(net.minecraft.ChatFormatting.RED));
        }
        row(button(tr("folder"), () -> folder(Profiles.MODELS)), button(tr("refresh"), this::reload));
        text(tr("drop"));
    }
    /** Who moves hair, cloth and tails of this profile, and what is wrong with the rules for it. */
    private void physics() {
        JsonElement now = def.physics;
        boolean rules = now != null && now.isJsonObject();
        List<String> modes = new ArrayList<>(List.of("file", "auto", "off"));
        if (rules) modes.add("rules");
        String mode = rules ? "rules" : now == null ? "file" : now.getAsString();
        if (!modes.contains(mode)) modes.add(mode);
        row(cycle(tr("physics"), modes, mode, v -> Component.translatableWithFallback("liveitems.physics." + v, v), v -> {
            edit(d -> d.physics = v.equals("file") ? null : v.equals("rules") ? now : new JsonPrimitive(v));
            reload();
        }), button(tr("bones"), () -> open(Workshop.report(def))));
        int moving = 0;
        if (def.model.physics != null) for (boolean b : def.model.physics.simulated) if (b) moving++;
        text(moving == 0 ? tr("physics_none") : tr("physics_bones", moving));
        for (AutoPhysics.Problem p : def.model.problems) text(tr("problem." + p.key(), p.value()).withStyle(net.minecraft.ChatFormatting.RED));
        def.actions.forEach((trigger, a) -> {
            if (!a.clip().equals(LiveDef.RANDOM) && !def.model.glb.clips.containsKey(a.clip())) {
                text(tr("problem.clip", a.clip()).withStyle(net.minecraft.ChatFormatting.RED));
            }
        });
    }
    private void place() {
        row(cycle(tr("place"), LiveDef.PLACES, place, v -> tr("place." + v), v -> {
            place = v;
            camera();
            rebuildWidgets();
        }));
        LiveDef.Display d = def.display(place);
        axis("move_x", -1.5, 1.5, d.translation().x, "%.2f", (x, v) -> x.translation().x = v);
        axis("move_y", -1.5, 1.5, d.translation().y, "%.2f", (x, v) -> x.translation().y = v);
        axis("move_z", -1.5, 1.5, d.translation().z, "%.2f", (x, v) -> x.translation().z = v);
        axis("turn_y", -180, 180, d.rotation().y, "%.0f°", (x, v) -> x.rotation().y = v);
        axis("turn_x", -180, 180, d.rotation().x, "%.0f°", (x, v) -> x.rotation().x = v);
        axis("turn_z", -180, 180, d.rotation().z, "%.0f°", (x, v) -> x.rotation().z = v);
        row(slider("scale", 0.1, 3, d.scale(), "%.2f", v -> edit(x -> {
            LiveDef.Display now = x.display(place);
            x.setDisplay(place, new LiveDef.Display(now.rotation(), now.translation(), (float) v));
        })));
        row(button(tr("reset"), () -> {
            edit(x -> x.setDisplay(place, null));
            rebuildWidgets();
        }));
    }

    private interface AxisSetter {
        void set(LiveDef.Display display, float value);
    }

    private void axis(String key, double min, double max, double value, String format, AxisSetter setter) {
        row(slider(key, min, max, value, format, v -> edit(x -> {
            LiveDef.Display now = x.display(place);
            LiveDef.Display changed = new LiveDef.Display(new Vector3f(now.rotation()), new Vector3f(now.translation()), now.scale());
            setter.set(changed, (float) v);
            x.setDisplay(place, changed);
        })));
    }

    private void quality() {
        LiveConfig.Preset preset = LiveConfig.PRESET.get();
        for (LiveConfig.Preset p : LiveConfig.Preset.values()) {
            Flat.Button b = choice(tr("preset." + lower(p)), p == preset, () -> {
                LiveConfig.choose(p);
                rebuildWidgets();
            });
            b.setTooltip(Tooltip.create(tr("preset." + lower(p) + ".hint")));
            row(b);
        }
        if (preset != LiveConfig.Preset.CUSTOM) text(tr("preset." + lower(preset) + ".hint"));
        if (preset != LiveConfig.Preset.CUSTOM) {
            tone();
            return;
        }
        row(slider("fps", 5, 120, LiveConfig.FPS.get(), "%.0f", v -> LiveConfig.FPS.set((int) Math.round(v))));
        row(cycle(tr("detail"), List.of(LiveConfig.Detail.values()), LiveConfig.DETAIL.get(), v -> tr("detail." + lower(v)), LiveConfig.DETAIL::set));
        row(cycle(tr("physics"), List.of(true, false), LiveConfig.LIVE_PHYSICS.get(), v -> tr(v ? "physics.live" : "physics.recorded"), LiveConfig.LIVE_PHYSICS::set));
        row(cycle(tr("contacts"), List.of(true, false), LiveConfig.CONTACTS.get(), v -> tr(v ? "contacts.full" : "contacts.simple"), LiveConfig.CONTACTS::set));
        row(slider("hair_weight", 1, 5, LiveConfig.HAIR_WEIGHT.get(), "%.1f", LiveConfig.HAIR_WEIGHT::set));
        row(slider("weight", 1, 5, LiveConfig.WEIGHT.get(), "%.1f", LiveConfig.WEIGHT::set));
        row(slider("gravity", 0, 3, LiveConfig.GRAVITY.get(), "%.2f", LiveConfig.GRAVITY::set));
        row(slider("inertia", 0, 3, LiveConfig.INERTIA.get(), "%.2f", LiveConfig.INERTIA::set));
        row(slider("animation_distance", 0, 128, LiveConfig.ANIMATION_DISTANCE.get(), "%.0f", v -> LiveConfig.ANIMATION_DISTANCE.set((int) Math.round(v))));
        row(slider("model_distance", 0, 256, LiveConfig.MODEL_DISTANCE.get(), "%.0f", v -> LiveConfig.MODEL_DISTANCE.set((int) Math.round(v))));
        row(cycle(tr("gui_models"), List.of(true, false), LiveConfig.GUI_MODELS.get(), v -> tr(v ? "yes" : "no"), LiveConfig.GUI_MODELS::set));
        tone();
    }

    /** Colours of this model under shader packs; every model needs something else, so they belong to the profile. */
    private void tone() {
        if (!ShaderTone.possible() || def == null || def.model == null) return;
        contentHeight += 3;
        text(tr("tone", def.title));
        LiveDef.Tone now = def.tone();
        row(slider("tone.brightness", 0.3, 1.5, now.brightness(), "%.2f", v -> tone(t -> new LiveDef.Tone((float) v, t.skin(), t.color()))));
        row(slider("tone.color", 0, 3, now.color(), "%.2f", v -> tone(t -> new LiveDef.Tone(t.brightness(), t.skin(), (float) v))));
        row(slider("tone.skin", 0, 5, now.skin(), "%.2f", v -> tone(t -> new LiveDef.Tone(t.brightness(), (float) v, t.color()))));
        row(button(tr("reset"), () -> tone(t -> null)));
        text(tr("tone.hint"));
    }

    private void tone(java.util.function.UnaryOperator<LiveDef.Tone> change) {
        edit(d -> d.ownTone = change.apply(d.tone()));
        recolor = true;
    }

    /** The textures are made again once the slider is let go. */
    @Override
    public void tick() {
        if (minecraft.mouseHandler.isLeftPressed() || PackLoader.isLoading()) return;
        if (recolor) {
            recolor = false;
            reload();
        } else if (version != PackLoader.version()) {
            rebuildWidgets(); // a model came into view and has been read
        }
    }

    // ---- actions ----

    private void edit(Consumer<LiveDef> change) {
        LiveDef own = Profiles.editable(def);
        if (own != def) {
            notice = tr("copied", own.title);
            def = own;
        }
        change.accept(def);
        unsaved = true;
    }

    private void create(String model) {
        JsonObject json = new JsonObject();
        json.addProperty("model", model);
        json.addProperty("lighting", "flat");
        json.addProperty("gui", "model");
        // a profile for the same model usually wants the same animations
        Profiles.all().stream().filter(d -> Objects.equals(d.modelRef, model)).findFirst().ifPresent(d -> {
            JsonObject same = d.toJson();
            for (String key : new String[] {"animations", "model_mid", "model_low", "hold", "physics", "shader_color"}) if (same.has(key)) json.add(key, same.get(key));
        });
        if (!json.has("animations") && !PackLoader.hasPhysics(model)) json.addProperty("physics", "auto");
        Profiles.create(item, json, model.substring(Math.max(model.lastIndexOf('/'), model.indexOf(':')) + 1).replaceFirst("\\.glb$", ""));
        reload();
    }

    public void save() {
        if (unsaved && def != null) Profiles.save(def);
        unsaved = false;
    }

    private void reload() {
        save();
        notice = null;
        PackLoader.reload().thenRunAsync(() -> {
            if (minecraft.gui.screen() == this) rebuildWidgets();
        }, minecraft);
    }

    /** A dropped folder becomes a pack, a GLB a new profile or, on the emotes tab, more animations for the current one. */
    @Override
    public void onFilesDrop(List<Path> files) {
        for (Path file : files) {
            if (Files.isDirectory(file)) {
                notice = tr("copying");
                CompletableFuture.supplyAsync(() -> Packs.add(file), Util.ioPool()).thenAcceptAsync(id -> {
                    reload();
                    notice = id == null ? tr("bad_pack", file.getFileName().toString()) : tr("pack_added", id);
                }, minecraft);
                continue;
            }
            if (item == null) {
                notice = tr("no_item_short");
                continue;
            }
            String ref = Profiles.importModel(file);
            if (ref == null) {
                notice = tr("bad_file", file.getFileName().toString());
                continue;
            }
            if (tab == Tab.EMOTES && def != null) {
                edit(d -> d.animationRefs.add(ref));
                reload();
            } else {
                create(ref);
            }
        }
    }
    // ---- screen ----

    @Override
    public void extractBackground(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        g.fillGradient(0, 0, panel, height, 0xF01A1728, 0xF0100E18);
        g.fill(panel, 0, panel + 1, height, Flat.ACCENT);
        g.fillGradient(panel + 1, 0, panel + 5, height, 0x50000000, 0x50000000);
        g.fill(MARGIN, 27, panel - MARGIN, 28, Flat.LINE);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
        scroll += (scrollTarget - scroll) * 0.35;
        if (Math.abs(scrollTarget - scroll) < 0.5) scroll = scrollTarget;
        layout();
        super.extractRenderState(g, mouseX, mouseY, partialTick);
        g.enableScissor(0, TOP, panel, bottom());
        for (Cell c : cells) c.widget.extractRenderState(g, mouseX, mouseY, partialTick);
        g.disableScissor();
        if (maxScroll() > 0) {
            int track = bottom() - TOP, size = Math.max(12, track * track / contentHeight);
            int y = TOP + (int) Math.round((track - size) * scroll / maxScroll());
            g.fill(panel - 5, TOP, panel - 2, bottom(), 0x30FFFFFF);
            g.fill(panel - 5, y, panel - 2, y + size, Flat.ACCENT);
        }
        Component line = notice;
        if (line == null && PackLoader.isLoading()) line = tr("loading");
        if (line == null && tab == Tab.PROFILES) line = tr("memory", PackLoader.bytes() >> 20);
        if (line == null && tab == Tab.QUALITY && Animator.drawMicros > 0) {
            line = tr("cost", String.format(Locale.ROOT, "%.2f", (Animator.poseMicros + Animator.springMicros + Animator.skinMicros + Animator.drawMicros) / 1000),
                    String.format(Locale.ROOT, "%.2f", Animator.springMicros / 1000));
        }
        if (line != null) g.text(font, font.plainSubstrByWidth(line.getString(), panel - MARGIN * 2), MARGIN, height - 12, 0xFFC9B8FF);
    }
    @Override
    public void removed() {
        save();
        if (recolor) PackLoader.reload();
        LiveConfig.SPEC.save();
        for (Picture p : pictures.values()) if (p != null) minecraft.getTextureManager().release(p.id);
        pictures.clear();
        minecraft.options.setCameraType(cameraBefore);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String lower(Enum<?> e) {
        return e.name().toLowerCase(Locale.ROOT);
    }
}
