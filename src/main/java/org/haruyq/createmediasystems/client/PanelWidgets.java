package org.haruyq.createmediasystems.client;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.IntFunction;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * Self-contained dark studio-panel widgets replacing Create's SCHEMATIC_PROMPT / ScrollInput / IconButton
 * for the Range Quill, Display Lighting, and Blu-ray Player volume panels.
 */
public final class PanelWidgets {
    public static final int WIDTH = 212;
    public static final int HEIGHT = 80;

    private PanelWidgets() {
    }

    public static void drawFrame(GuiGraphics g, Font font, int x, int y, int w, int h, Component title) {
        g.fill(x, y, x + w, y + h, 0xEC181C22);
        g.fill(x, y, x + w, y + 17, 0xFF232A34);
        g.fill(x, y, x + w, y + 1, 0xFF4B6475);
        g.fill(x, y + 17, x + w, y + 18, 0xFF33404D);
        g.fill(x, y + h - 1, x + w, y + h, 0xFF2B3540);
        g.fill(x, y, x + 1, y + h, 0xFF3A4C5A);
        g.fill(x + w - 1, y, x + w, y + h, 0xFF3A4C5A);
        g.drawCenteredString(font, title, x + w / 2, y + 5, 0xE8EEF2);
    }

    /** Scrollable numeric or option selector box with hover tooltip. */
    public static final class ScrollField extends AbstractWidget {
        private final int min;
        private final int maxExclusive;
        private int shiftStep = 10;
        private int state;
        private Component title = Component.empty();
        private IntFunction<Component> formatter = v -> Component.literal(Integer.toString(v));
        private IntConsumer onChange = v -> {};

        public ScrollField(int x, int y, int width, int height, int min, int maxExclusive) {
            super(x, y, width, height, Component.empty());
            this.min = min;
            this.maxExclusive = maxExclusive;
            this.state = min;
        }

        public ScrollField shiftStep(int step) {
            this.shiftStep = Math.max(1, step);
            return this;
        }

        public ScrollField titled(Component title) {
            this.title = title;
            return this;
        }

        public ScrollField format(IntFunction<Component> formatter) {
            this.formatter = formatter;
            return this;
        }

        public ScrollField calling(IntConsumer onChange) {
            this.onChange = onChange;
            return this;
        }

        public int state() {
            return state;
        }

        public void setState(int value) {
            this.state = Mth.clamp(value, min, maxExclusive - 1);
        }

        public void setStateAndNotify(int value) {
            int next = Mth.clamp(value, min, maxExclusive - 1);
            if (next != state) {
                state = next;
                onChange.accept(state);
            }
        }

        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
            if (!isMouseOver(mouseX, mouseY) || scrollY == 0) return false;
            int step = Screen.hasShiftDown() ? shiftStep : 1;
            int dir = scrollY > 0 ? 1 : -1;
            setStateAndNotify(state + dir * step);
            return true;
        }

        @Override
        public void onClick(double mouseX, double mouseY, int button) {
            int dir = button == 1 ? -1 : 1;
            int range = maxExclusive - min;
            if (range <= 1) return;
            if (range <= 8) {
                int next = min + Math.floorMod(state - min + dir, range);
                setStateAndNotify(next);
            } else {
                int step = Screen.hasShiftDown() ? shiftStep : 5;
                setStateAndNotify(state + dir * step);
            }
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hovered = isHovered();
            g.fill(getX(), getY(), getX() + width, getY() + height, hovered ? 0xFF283440 : 0xFF1F262F);
            int border = hovered ? 0xFF5CC8B0 : 0xFF3E4D5C;
            g.fill(getX(), getY(), getX() + width, getY() + 1, border);
            g.fill(getX(), getY() + height - 1, getX() + width, getY() + height, border);
            g.fill(getX(), getY(), getX() + 1, getY() + height, border);
            g.fill(getX() + width - 1, getY(), getX() + width, getY() + height, border);
            Font font = Minecraft.getInstance().font;
            Component label = formatter.apply(state);
            g.drawString(font, label, getX() + 5, getY() + (height - 8) / 2, 0xF0F4F8, true);
            if (hovered && !title.getString().isEmpty()) {
                g.renderComponentTooltip(font, List.of(
                        title.copy().withStyle(ChatFormatting.WHITE),
                        Component.literal("Scroll to adjust").withStyle(ChatFormatting.GRAY)), mouseX, mouseY);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }

    /** Compact square glyph button with hover tint and tooltip. */
    public static final class ActionButton extends AbstractWidget {
        private final String glyph;
        private final int accent;
        private final Component tooltip;
        private final Runnable action;

        public ActionButton(int x, int y, String glyph, int accent, Component tooltip, Runnable action) {
            super(x, y, 18, 18, Component.empty());
            this.glyph = glyph;
            this.accent = accent;
            this.tooltip = tooltip;
            this.action = action;
        }

        @Override
        public void onClick(double mouseX, double mouseY, int button) {
            action.run();
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            boolean hovered = isHovered();
            g.fill(getX(), getY(), getX() + width, getY() + height, hovered ? 0xFF2C3642 : 0xFF20262E);
            int border = hovered ? accent : 0xFF3D4B59;
            g.fill(getX(), getY(), getX() + width, getY() + 1, border);
            g.fill(getX(), getY() + height - 1, getX() + width, getY() + height, border);
            g.fill(getX(), getY(), getX() + 1, getY() + height, border);
            g.fill(getX() + width - 1, getY(), getX() + width, getY() + height, border);
            Font font = Minecraft.getInstance().font;
            g.drawCenteredString(font, glyph, getX() + width / 2, getY() + 5, hovered ? accent : 0xDCE4EC);
            if (hovered && tooltip != null) {
                g.renderTooltip(font, tooltip, mouseX, mouseY);
            }
        }

        @Override
        protected void updateWidgetNarration(NarrationElementOutput output) {
        }
    }
}
