package org.haruyq.createmediasystems.blocks.display;

import org.haruyq.createmediasystems.client.PanelWidgets;
import org.haruyq.createmediasystems.lighting.LightingFeature;

import org.lwjgl.glfw.GLFW;

import net.createmod.catnip.gui.AbstractSimiScreen;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * A display's lighting panel, opened by Ctrl+right-clicking it with the Tuning Wrench: how brightly it glows on the
 * wall around it (cinematic) and lights the room in front of it (ambient). Each change is sent as it is made, so the
 * room shows it; the discard button puts back what it was.
 */
final class DisplayLightingScreen extends AbstractSimiScreen {
    private final BlockPos display;
    private final int initialCinematic;
    private final int initialAmbient;
    /** As set now, which init (run again when the window is resized) starts the inputs at. */
    private int cinematicNow;
    private int ambientNow;
    private PanelWidgets.ScrollField cinematic;
    private PanelWidgets.ScrollField ambient;

    DisplayLightingScreen(DisplayBlock.Entity display) {
        super(Component.translatable("create_media_systems.display.lighting"));
        this.display = display.getBlockPos();
        initialCinematic = Math.round(display.cinematic() * 100);
        initialAmbient = Math.round(display.ambient() * 100);
        cinematicNow = initialCinematic;
        ambientNow = initialAmbient;
    }

    @Override
    protected void init() {
        setWindowSize(PanelWidgets.WIDTH, PanelWidgets.HEIGHT);
        super.init();
        int x = guiLeft;
        int y = guiTop;

        cinematic = percent(x + 48, y + 25, 70, "cinematic", cinematicNow);
        ambient = percent(x + 122, y + 25, 74, "ambient", ambientNow);

        addRenderableWidget(new PanelWidgets.ActionButton(x + 8, y + 54, "×", 0xFFE86868,
                Component.translatable("create_media_systems.display.lighting_revert"), () -> {
            send(initialCinematic, initialAmbient);
            onClose();
        }));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 162, y + 54, "↺", 0xFFF0C040,
                Component.translatable("create_media_systems.display.lighting_reset"), () -> {
            cinematic.setStateAndNotify(100);
            ambient.setStateAndNotify(100);
        }));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 184, y + 54, "✓", 0xFF5CC8B0,
                Component.translatable("create_media_systems.range.confirm"), this::onClose));

        addRenderableWidget(cinematic);
        addRenderableWidget(ambient);
    }

    private PanelWidgets.ScrollField percent(int x, int y, int width, String key, int initial) {
        PanelWidgets.ScrollField input = new PanelWidgets.ScrollField(x, y, width, 18, 0, 101)
                .shiftStep(10)
                .titled(Component.translatable("create_media_systems.display." + key))
                .format(v -> Component.translatable("create_media_systems.display." + key + "_value", v));
        input.setState(initial);
        input.calling(v -> {
            cinematicNow = cinematic.state();
            ambientNow = ambient.state();
            send(cinematicNow, ambientNow);
        });
        return input;
    }

    private void send(int cinematic, int ambient) {
        PacketDistributor.sendToServer(new DisplayWrench.LightDisplay(display, cinematic, ambient));
    }

    @Override
    protected void renderWindow(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        int x = guiLeft;
        int y = guiTop;
        PanelWidgets.drawFrame(graphics, font, x, y, PanelWidgets.WIDTH, PanelWidgets.HEIGHT, title);
        GuiGameElement.of(new ItemStack(DisplayFeature.DISPLAY_ITEM.get())).at(x + 18, y + 26, 0).render(graphics);
        GuiGameElement.of(new ItemStack(LightingFeature.LIGHTING_LINK.get()))
                .scale(3)
                .at(x + PanelWidgets.WIDTH + 6, y + PanelWidgets.HEIGHT - 38, -200)
                .render(graphics);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }
}
