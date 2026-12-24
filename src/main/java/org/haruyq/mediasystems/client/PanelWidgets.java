package org.haruyq.mediasystems.client;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

import org.haruyq.mediasystems.MediaSystems;
import org.lwjgl.glfw.GLFW;

import com.mojang.blaze3d.systems.RenderSystem;

import net.createmod.catnip.gui.element.ScreenElement;
import net.createmod.catnip.gui.widget.AbstractSimiWidget;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;

/**
 * Create-identical panel widgets ({@code SCHEMATIC_PROMPT} background, {@link Label}, {@link ScrollInput},
 * {@link SelectionScrollInput}, {@link IconButton}, and {@link Icon}) built directly on Catnip's
 * {@link AbstractSimiWidget}, without requiring the Create mod at runtime.
 * Sprite sheet {@code textures/gui/panel.png} packs Create's MIT-licensed prompt/button/icon regions.
 */
public final class PanelWidgets {
    public static final ResourceLocation PANEL_TEXTURE = MediaSystems.id("textures/gui/panel.png");
    public static final int WIDTH = 213;
    public static final int HEIGHT = 79;

    private static final int BUTTON_Y = 80;
    private static final int BUTTON_U = 0;
    private static final int BUTTON_HOVER_U = 18;
    private static final int BUTTON_DOWN_U = 36;
    private static final int BUTTON_GREEN_U = 54;
    private static final int BUTTON_DISABLED_U = 72;

    private PanelWidgets() {
    }

    public static void renderBackground(GuiGraphics graphics, int x, int y) {
        graphics.blit(PANEL_TEXTURE, x, y, 0, 0, WIDTH, HEIGHT, 256, 256);
    }

    public enum Icon implements ScreenElement {
        TRASH(0, 100),
        CONFIRM(16, 100),
        REFRESH(32, 100);

        private final int u;
        private final int v;

        Icon(int u, int v) {
            this.u = u;
            this.v = v;
        }

        @Override
        public void render(GuiGraphics graphics, int x, int y) {
            graphics.blit(PANEL_TEXTURE, x, y, 0, u, v, 16, 16, 256, 256);
        }
    }

    /** Exact port of Create's {@code IconButton} (18x18 beveled button with a 16x16 centered icon). */
    public static class IconButton extends AbstractSimiWidget {
        protected ScreenElement icon;
        public boolean green;

        public IconButton(int x, int y, ScreenElement icon) {
            this(x, y, 18, 18, icon);
        }

        public IconButton(int x, int y, int w, int h, ScreenElement icon) {
            super(x, y, w, h);
            this.icon = icon;
        }

        @Override
        public void doRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
            if (!visible) {
                return;
            }
            isHovered = mouseX >= getX() && mouseY >= getY() && mouseX < getX() + width && mouseY < getY() + height;
            int u;
            if (!active) {
                u = BUTTON_DISABLED_U;
            } else if (isHovered && isLeftMouseDown()) {
                u = BUTTON_DOWN_U;
            } else if (isHovered) {
                u = BUTTON_HOVER_U;
            } else if (green) {
                u = BUTTON_GREEN_U;
            } else {
                u = BUTTON_U;
            }

            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            graphics.blit(PANEL_TEXTURE, getX(), getY(), u, BUTTON_Y, 18, 18, 256, 256);
            icon.render(graphics, getX() + 1, getY() + 1);
        }

        private static boolean isLeftMouseDown() {
            long window = Minecraft.getInstance().getWindow().getWindow();
            return GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_LEFT) == GLFW.GLFW_PRESS;
        }

        public void setToolTip(Component text) {
            toolTip.clear();
            toolTip.add(text);
        }

        public void setIcon(ScreenElement icon) {
            this.icon = icon;
        }
    }

    /** Exact port of Create's {@code Label}. */
    public static class Label extends AbstractSimiWidget {
        public Component text;
        public String suffix;
        protected boolean hasShadow;
        protected int color;
        protected Font font;

        public Label(int x, int y, Component text) {
            super(x, y, Minecraft.getInstance().font.width(text), 10);
            this.font = Minecraft.getInstance().font;
            this.text = Component.literal("Label");
            this.color = 0xFFFFFF;
            this.hasShadow = false;
            this.suffix = "";
        }

        public Label colored(int color) {
            this.color = color;
            return this;
        }

        public Label withShadow() {
            this.hasShadow = true;
            return this;
        }

        public Label withSuffix(String s) {
            this.suffix = s;
            return this;
        }

        @Override
        protected void doRender(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
            if (text == null || text.getString().isEmpty()) {
                return;
            }
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
            MutableComponent copy = text.plainCopy();
            if (suffix != null && !suffix.isEmpty()) {
                copy.append(suffix);
            }
            graphics.drawString(font, copy, getX(), getY(), color, hasShadow);
        }
    }

    /** Exact port of Create's {@code ScrollInput}. */
    public static class ScrollInput extends AbstractSimiWidget {
        protected Consumer<Integer> onScroll;
        protected int state;
        protected Component title;
        protected final Component scrollToModify = Component.translatable("media_systems.gui.scroll_input.scroll_to_modify");
        protected final Component shiftScrollsFaster = Component.translatable("media_systems.gui.scroll_input.shift_scrolls_faster");
        protected Component hint;
        protected Label displayLabel;
        protected boolean inverted;
        protected boolean soundPlayed;
        protected Function<Integer, Component> formatter = v -> Component.literal(String.valueOf(v));
        protected int min = 0;
        protected int max = 1;
        protected int shiftStep = 5;

        public ScrollInput(int xIn, int yIn, int widthIn, int heightIn) {
            super(xIn, yIn, widthIn, heightIn);
            this.title = Component.translatable("media_systems.gui.scroll_input.default_title");
        }

        public ScrollInput inverted() {
            this.inverted = true;
            return this;
        }

        public ScrollInput withRange(int min, int max) {
            this.min = min;
            this.max = max;
            return this;
        }

        public ScrollInput calling(Consumer<Integer> onScroll) {
            this.onScroll = onScroll;
            return this;
        }

        public ScrollInput format(Function<Integer, Component> formatter) {
            this.formatter = formatter;
            return this;
        }

        public ScrollInput titled(MutableComponent title) {
            this.title = title;
            updateTooltip();
            return this;
        }

        public ScrollInput addHint(MutableComponent hint) {
            this.hint = hint;
            updateTooltip();
            return this;
        }

        public ScrollInput writingTo(Label label) {
            this.displayLabel = label;
            if (label != null) {
                writeToLabel();
            }
            return this;
        }

        @Override
        public void tick() {
            super.tick();
            soundPlayed = false;
        }

        public int getState() {
            return state;
        }

        public ScrollInput setState(int state) {
            this.state = state;
            clampState();
            updateTooltip();
            if (displayLabel != null) {
                writeToLabel();
            }
            return this;
        }

        public ScrollInput withShiftStep(int step) {
            this.shiftStep = step;
            return this;
        }

        //? if >=1.21 {
        @Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        //? } else {
        /*@Override
        public boolean mouseScrolled(double mouseX, double mouseY, double scrollY) {
        *///? }
            if (inverted) {
                scrollY *= -1;
            }
            int priorState = state;
            boolean shifted = Screen.hasShiftDown();
            int step = (int) Math.signum(scrollY) * (shifted ? shiftStep : 1);
            state += step;
            if (shifted) {
                state -= state % shiftStep;
            }
            clampState();
            if (priorState != state) {
                if (!soundPlayed) {
                    float pitch = 1.5f + 0.1f * (state - min) / Math.max(1, max - min);
                    Minecraft.getInstance().getSoundManager()
                            .play(SimpleSoundInstance.forUI(SoundEvents.NOTE_BLOCK_HAT.value(), pitch));
                }
                soundPlayed = true;
                onChanged();
            }
            return priorState != state;
        }

        protected void clampState() {
            if (state >= max) {
                state = max - 1;
            }
            if (state < min) {
                state = min;
            }
        }

        public void onChanged() {
            if (displayLabel != null) {
                writeToLabel();
            }
            if (onScroll != null) {
                onScroll.accept(state);
            }
            updateTooltip();
        }

        protected void writeToLabel() {
            displayLabel.text = formatter.apply(state);
        }

        protected void updateTooltip() {
            toolTip.clear();
            if (title == null) {
                return;
            }
            toolTip.add(title.plainCopy().withStyle(s -> s.withColor(HEADER_RGB.getRGB())));
            if (hint != null) {
                toolTip.add(hint.plainCopy().withStyle(s -> s.withColor(HINT_RGB.getRGB())));
            }
            toolTip.add(scrollToModify.plainCopy().withStyle(ChatFormatting.ITALIC, ChatFormatting.DARK_GRAY));
            toolTip.add(shiftScrollsFaster.plainCopy().withStyle(ChatFormatting.ITALIC, ChatFormatting.DARK_GRAY));
        }
    }

    /** Exact port of Create's {@code SelectionScrollInput}. */
    public static class SelectionScrollInput extends ScrollInput {
        private final MutableComponent scrollToSelect = Component.translatable("media_systems.gui.scroll_input.scroll_to_select");
        protected List<? extends Component> options = new ArrayList<>();

        public SelectionScrollInput(int xIn, int yIn, int widthIn, int heightIn) {
            super(xIn, yIn, widthIn, heightIn);
            inverted();
        }

        public ScrollInput forOptions(List<? extends Component> options) {
            this.options = options;
            this.max = options.size();
            format(options::get);
            updateTooltip();
            return this;
        }

        @Override
        protected void updateTooltip() {
            toolTip.clear();
            if (title == null) {
                return;
            }
            toolTip.add(title.plainCopy().withStyle(s -> s.withColor(HEADER_RGB.getRGB())));
            int minIdx = Math.min(max - 16, state - 7);
            int maxIdx = Math.max(min + 16, state + 8);
            minIdx = Math.max(minIdx, min);
            maxIdx = Math.min(maxIdx, max);
            if (minIdx > min) {
                toolTip.add(Component.literal("> ...").withStyle(ChatFormatting.GRAY));
            }
            for (int i = minIdx; i < maxIdx; i++) {
                if (i == state) {
                    toolTip.add(Component.empty().append("-> ").append(options.get(i)).withStyle(ChatFormatting.WHITE));
                } else {
                    toolTip.add(Component.empty().append("> ").append(options.get(i)).withStyle(ChatFormatting.GRAY));
                }
            }
            if (maxIdx < max) {
                toolTip.add(Component.literal("> ...").withStyle(ChatFormatting.GRAY));
            }
            if (hint != null) {
                toolTip.add(hint.plainCopy().withStyle(s -> s.withColor(HINT_RGB.getRGB())));
            }
            toolTip.add(scrollToSelect.plainCopy().withStyle(ChatFormatting.DARK_GRAY, ChatFormatting.ITALIC));
        }
    }
}
