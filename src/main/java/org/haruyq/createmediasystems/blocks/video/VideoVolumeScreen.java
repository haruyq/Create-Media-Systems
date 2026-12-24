package org.haruyq.createmediasystems.blocks.video;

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
 * Blu-ray Player volume panel, opened by Ctrl+right-clicking a Blu-ray Player with the Tuning Wrench.
 */
final class VideoVolumeScreen extends AbstractSimiScreen {
    private final BlockPos playerPos;
    private final int initialVolume;
    private int currentVolume;
    private PanelWidgets.ScrollField volume;

    VideoVolumeScreen(VideoPlayerBlock.Entity player) {
        super(Component.translatable("create_media_systems.video_player.volume"));
        this.playerPos = player.getBlockPos();
        this.initialVolume = Math.round(player.volume() * 100);
        this.currentVolume = initialVolume;
    }

    @Override
    protected void init() {
        setWindowSize(PanelWidgets.WIDTH, PanelWidgets.HEIGHT);
        super.init();
        int x = guiLeft;
        int y = guiTop;

        volume = new PanelWidgets.ScrollField(x + 48, y + 25, 146, 18, 0, 101)
                .shiftStep(10)
                .titled(Component.translatable("create_media_systems.video_player.volume"))
                .format(v -> Component.translatable("create_media_systems.range.volume_value", v))
                .calling(v -> {
                    currentVolume = v;
                    send(v);
                });
        volume.setState(currentVolume);

        addRenderableWidget(new PanelWidgets.ActionButton(x + 8, y + 54, "×", 0xFFE86868,
                Component.translatable("create_media_systems.display.lighting_revert"), () -> {
            send(initialVolume);
            onClose();
        }));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 162, y + 54, "↺", 0xFFF0C040,
                Component.translatable("create_media_systems.display.lighting_reset"), () -> volume.setStateAndNotify(100)));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 184, y + 54, "✓", 0xFF5CC8B0,
                Component.translatable("create_media_systems.range.confirm"), this::onClose));
        addRenderableWidget(volume);
    }

    private void send(int percent) {
        PacketDistributor.sendToServer(new VideoPlayerBlock.SetVolume(playerPos, percent));
    }

    @Override
    protected void renderWindow(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        PanelWidgets.drawFrame(graphics, font, guiLeft, guiTop, PanelWidgets.WIDTH, PanelWidgets.HEIGHT, title);
        GuiGameElement.of(new ItemStack(VideoFeature.VIDEO_PLAYER_ITEM.get()))
                .at(guiLeft + 18, guiTop + 26, 0).render(graphics);
        GuiGameElement.of(new ItemStack(LightingFeature.LIGHTING_LINK.get()))
                .scale(3)
                .at(guiLeft + PanelWidgets.WIDTH + 6, guiTop + PanelWidgets.HEIGHT - 38, -200)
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
