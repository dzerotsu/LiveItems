package dev.liveitems.gui;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.DoubleFunction;
import java.util.function.Function;

import com.mojang.blaze3d.platform.InputConstants;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;

/** The look of the menu: flat dark widgets with one violet accent. */
final class Flat {
    static final int ACCENT = 0xFF8B6FE8, TEXT = 0xFFEDEAF7, DIM = 0xFF9C97B5, LINE = 0xFF353048;

    private Flat() {}

    static void box(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int border) {
        g.fill(x + 1, y, x + w - 1, y + h, border);
        g.fill(x, y + 1, x + w, y + h - 1, border);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, fill);
    }

    private static void label(GuiGraphicsExtractor g, AbstractWidget w, int color) {
        w.extractScrollingStringOverContents(g.textRenderer(), Component.empty().append(w.getMessage()).withColor(color & 0xFFFFFF), 4);
    }

    enum Style { NORMAL, ACCENT, DANGER, TAB }

    static class Button extends net.minecraft.client.gui.components.Button {
        private final Style style;
        boolean selected;

        Button(Component label, Style style, Runnable action) {
            super(0, 0, 10, 20, label, b -> action.run(), DEFAULT_NARRATION);
            this.style = style;
        }

        @Override
        protected void extractContents(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            boolean hot = active && isHoveredOrFocused();
            int x = getX(), y = getY(), w = getWidth(), h = getHeight();
            if (style == Style.TAB) {
                if (hot && !selected) g.fill(x, y, x + w, y + h, 0x20FFFFFF);
                if (selected) g.fill(x + 4, y + h - 2, x + w - 4, y + h, Flat.ACCENT);
            } else {
                int fill = style == Style.ACCENT ? hot ? 0xFF9A80F0 : 0xFF6F55C8 : hot ? 0xFF3A3452 : selected ? 0xFF332A55 : 0xFF262236;
                int border = style == Style.ACCENT ? Flat.ACCENT : selected ? Flat.ACCENT : style == Style.DANGER && hot ? 0xFFD05A6A : LINE;
                box(g, x, y, w, h, active ? fill : 0xFF1C1928, active ? border : 0xFF262236);
            }
            int color = !active ? 0xFF6A6580 : style == Style.DANGER ? 0xFFF09AA6 : style == Style.TAB && !selected && !hot ? DIM : TEXT;
            label(g, this, color);
        }
    }

    /** Left click: next value, right click: the previous one. */
    static final class Cycle<T> extends Button {
        private final List<T> values;
        private final Component label;
        private final Function<T, Component> name;
        private final Consumer<T> action;
        private int index;

        Cycle(Component label, List<T> values, T current, Function<T, Component> name, Consumer<T> action) {
            super(label, Style.NORMAL, () -> {});
            this.values = values;
            this.label = label;
            this.name = name;
            this.action = action;
            index = Math.max(0, values.indexOf(current));
            show();
        }

        private void show() {
            setMessage(Component.empty().append(label).append(": ").append(Component.empty().append(name.apply(values.get(index))).withColor(0xC9B8FF)));
        }

        private void step(int by) {
            index = Math.floorMod(index + by, values.size());
            show();
            action.accept(values.get(index));
        }

        @Override
        public void onPress(InputWithModifiers input) {
            step(1);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent click, boolean twice) {
            if (click.button() != InputConstants.MOUSE_BUTTON_RIGHT || !active || !visible || !isMouseOver(click.x(), click.y())) return super.mouseClicked(click, twice);
            playDownSound(Minecraft.getInstance().getSoundManager());
            step(-1);
            return true;
        }
    }

    static final class Slider extends AbstractSliderButton {
        private final double min, max;
        private final DoubleFunction<Component> label;
        private final DoubleConsumer action;

        Slider(double min, double max, double value, DoubleFunction<Component> label, DoubleConsumer action) {
            super(0, 0, 10, 20, Component.empty(), Math.clamp((value - min) / (max - min), 0, 1));
            this.min = min;
            this.max = max;
            this.label = label;
            this.action = action;
            updateMessage();
        }

        private double real() {
            return min + (max - min) * value;
        }

        @Override
        protected void updateMessage() {
            setMessage(label.apply(real()));
        }

        @Override
        protected void applyValue() {
            action.accept(real());
        }

        @Override
        public void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            int x = getX(), y = getY(), w = getWidth(), h = getHeight(), knob = x + 1 + (int) Math.round(value * (w - 4));
            box(g, x, y, w, h, 0xFF1E1B2B, isHoveredOrFocused() ? ACCENT : LINE);
            g.fill(x + 1, y + 1, knob, y + h - 1, 0xFF443778);
            g.fill(knob, y + 1, knob + 2, y + h - 1, 0xFFB7A2FF);
            label(g, this, TEXT);
        }
    }

    /** Picture, name and description of a pack; the buttons are separate widgets on top of it. */
    static final class Card extends AbstractWidget {
        static final int HEIGHT = 66, PICTURE = 44;

        private final Identifier picture;
        private final int pictureWidth, pictureHeight, color;
        private final String letter;
        private final Component footer;
        private final List<FormattedCharSequence> description;
        private final boolean loaded;

        Card(int width, Component title, String description, Component footer, Identifier picture, int pictureWidth, int pictureHeight, boolean loaded) {
            super(0, 0, width, HEIGHT, title);
            active = false;
            this.picture = picture;
            this.pictureWidth = pictureWidth;
            this.pictureHeight = pictureHeight;
            this.footer = footer;
            this.loaded = loaded;
            String name = title.getString();
            letter = name.isEmpty() ? "?" : name.substring(0, name.offsetByCodePoints(0, 1)).toUpperCase(Locale.ROOT);
            color = 0xFF000000 | Mth.hsvToRgb(Math.floorMod(name.hashCode(), 360) / 360f, 0.45f, 0.55f);
            Font font = Minecraft.getInstance().font;
            List<FormattedCharSequence> lines = font.split(FormattedText.of(description), width - PICTURE - 18);
            this.description = lines.subList(0, Math.min(2, lines.size()));
            setTooltip(Tooltip.create(Component.literal(description.isEmpty() ? name : name + "\n" + description).append("\n").append(footer)));
        }

        @Override
        protected void extractWidgetRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
            Font font = Minecraft.getInstance().font;
            int x = getX(), y = getY(), w = getWidth(), px = x + 5, py = y + 5, tx = px + PICTURE + 7;
            box(g, x, y, w, HEIGHT, isHovered() ? 0xFF2A2540 : 0xFF211D30, loaded ? ACCENT : LINE);
            if (picture != null) {
                // the middle square of a picture of any shape
                int side = Math.min(pictureWidth, pictureHeight);
                g.blit(RenderPipelines.GUI_TEXTURED, picture, px, py, (pictureWidth - side) / 2f, (pictureHeight - side) / 2f, PICTURE, PICTURE, side, side, pictureWidth, pictureHeight);
            } else {
                g.fill(px, py, px + PICTURE, py + PICTURE, color);
                g.pose().pushMatrix();
                g.pose().translate(px + PICTURE / 2f, py + PICTURE / 2f);
                g.pose().scale(2, 2);
                g.text(font, letter, -font.width(letter) / 2, -4, 0xFFFFFFFF, false);
                g.pose().popMatrix();
            }
            line(g, font, getMessage(), tx, y + 6, x + w - 6, TEXT);
            for (int i = 0; i < description.size(); i++) g.text(font, description.get(i), tx, y + 18 + i * 10, 0xFFBDB8D0, false);
            line(g, font, footer, px, y + HEIGHT - 12, x + w - 84, DIM);
        }

        private static void line(GuiGraphicsExtractor g, Font font, Component text, int x, int y, int right, int color) {
            String s = text.getString();
            if (font.width(s) > right - x) s = font.plainSubstrByWidth(s, right - x - font.width("...")) + "...";
            g.text(font, s, x, y, color, false);
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput out) {
            defaultButtonNarrationText(out);
        }
    }
}