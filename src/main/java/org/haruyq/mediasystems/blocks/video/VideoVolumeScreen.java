package org.haruyq.mediasystems.blocks.video;

import org.haruyq.mediasystems.client.PanelWidgets;
import org.haruyq.mediasystems.client.PanelWidgets.Icon;
import org.haruyq.mediasystems.client.PanelWidgets.IconButton;
import org.haruyq.mediasystems.client.PanelWidgets.Label;
import org.haruyq.mediasystems.client.PanelWidgets.ScrollInput;
import org.haruyq.mediasystems.lighting.LightingFeature;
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
    private ScrollInput volume;

    VideoVolumeScreen(VideoPlayerBlock.Entity player) {
        super(Component.translatable("media_systems.video_player.volume"));
        this.playerPos = player.getBlockPos();
        this.initialVolume = Math.round(player.volume() * 100);
        this.currentVolume = initialVolume;
    }

    @Override
    protected void init() {
        setWindowSize(PanelWidgets.WIDTH, PanelWidgets.HEIGHT);
        super.init();
        int x = guiLeft;
        int y = guiTop + 2;

        Label volumeLabel = new Label(x + 49, y + 26, Component.empty()).withShadow();
        volume = new ScrollInput(x + 45, y + 21, 139, 18)
                .withRange(0, 101)
                .withShiftStep(10)
                .titled(Component.translatable("media_systems.video_player.volume"))
                .format(v -> Component.translatable("media_systems.range.volume_value", v))
                .writingTo(volumeLabel);
        volume.setState(currentVolume);
        volume.onChanged();
        volume.calling(v -> {
            currentVolume = volume.getState();
            send(currentVolume);
        });
        addRenderableWidget(volumeLabel);

        IconButton revert = new IconButton(x + 7, y + 53, Icon.TRASH);
        revert.withCallback(() -> {
            send(initialVolume);
            onClose();
        });
        revert.setToolTip(Component.translatable("media_systems.display.lighting_revert"));
        addRenderableWidget(revert);

        IconButton reset = new IconButton(x + 158, y + 53, Icon.REFRESH);
        reset.withCallback(() -> {
            volume.setState(100);
            volume.onChanged();
        });
        reset.setToolTip(Component.translatable("media_systems.display.lighting_reset"));
        addRenderableWidget(reset);

        IconButton confirm = new IconButton(x + 180, y + 53, Icon.CONFIRM);
        confirm.withCallback(this::onClose);
        confirm.setToolTip(Component.translatable("media_systems.range.confirm"));
        addRenderableWidget(confirm);

        addRenderableWidget(volume);
    }

    private void send(int percent) {
        PacketDistributor.sendToServer(new VideoPlayerBlock.SetVolume(playerPos, percent));
    }

    @Override
    protected void renderWindow(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        int x = guiLeft;
        int y = guiTop;
        PanelWidgets.renderBackground(graphics, x, y);
        graphics.drawString(font, title, x + (PanelWidgets.WIDTH - 8 - font.width(title)) / 2, y + 4, 0x505050, false);
        GuiGameElement.of(new ItemStack(VideoFeature.VIDEO_PLAYER_ITEM.get()))
                .at(x + 22, y + 24, 0).render(graphics);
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
