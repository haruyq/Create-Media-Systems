package org.haruyq.createmediasystems.blocks.audio;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import org.haruyq.createmediasystems.blocks.broadcast.BroadcastTowerBlock;
import org.haruyq.createmediasystems.client.PanelWidgets;
import org.haruyq.createmediasystems.stream.EmitterRange;
import org.haruyq.createmediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;

import net.createmod.catnip.gui.AbstractSimiScreen;
import net.createmod.catnip.gui.element.GuiGameElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.network.PacketDistributor;

/** The range quill's save panel for jukebox ranges and speaker/tower linking. */
final class RangeQuillScreen extends AbstractSimiScreen {
    /** Called with (volume 0..1, reset pressed, chosen option or 0). */
    interface Save {
        void apply(float volume, boolean reset, int option);
    }

    private final ItemStack icon;
    private final int initialVolume;
    @Nullable
    private final List<Component> options;
    private final int initialOption;
    private final Supplier<Component> status;
    private final Component resetTooltip;
    private final Save save;
    private final Runnable discard;
    private PanelWidgets.ScrollField volume;
    @Nullable
    private PanelWidgets.ScrollField option;

    private RangeQuillScreen(Component title, ItemStack icon, float initialVolume, @Nullable List<Component> options,
                             int initialOption, Supplier<Component> status, Component resetTooltip, Save save,
                             Runnable discard) {
        super(title);
        this.icon = icon;
        this.initialVolume = Math.round(initialVolume * 100);
        this.options = options;
        this.initialOption = initialOption;
        this.status = status;
        this.resetTooltip = resetTooltip;
        this.save = save;
        this.discard = discard;
    }

    static RangeQuillScreen forJukebox() {
        EmitterRange current = RangeQuillHandler.current();
        return new RangeQuillScreen(Component.translatable("create_media_systems.range.title"), new ItemStack(Items.JUKEBOX),
                current == null ? 1 : current.volume(), null, 0, RangeQuillScreen::rangeStatus,
                Component.translatable("create_media_systems.range.reset", (int) EmitterRange.DEFAULT_RANGE),
                (volume, reset, option) -> RangeQuillHandler.save(volume, reset), RangeQuillHandler::discard);
    }

    /** {@code picked} is the quill's picked source; saving links the speaker to it. */
    static RangeQuillScreen forSpeaker(RangeQuill.SpeakerInfo info, @Nullable BlockPos picked) {
        Optional<BlockPos> connectTo = Optional.ofNullable(picked).filter(p -> !p.equals(info.source().orElse(null)));
        Supplier<Component> status = () -> connectTo.map(p -> Component.translatable("create_media_systems.speaker.status_connect", xyz(p)))
                .or(() -> info.source().map(p -> Component.translatable("create_media_systems.speaker.status_connected", xyz(p))))
                .orElseGet(() -> Component.translatable("create_media_systems.speaker.status_unlinked"));
        List<Component> channels = Arrays.stream(Streams.Channel.values()).map(Streams.Channel::label).toList();
        var level = Minecraft.getInstance().level;
        var block = level == null ? AudioFeature.SPEAKER.get() : level.getBlockState(info.speaker()).getBlock();
        var icon = block instanceof BroadcastTowerBlock || block instanceof SpeakerShapeBlock
                ? new ItemStack(block) : new ItemStack(AudioFeature.SPEAKER_ITEM.get());
        return new RangeQuillScreen(Component.translatable("create_media_systems.speaker.title"), icon,
                info.volume(), channels, info.channel().ordinal(), status, Component.translatable("create_media_systems.speaker.disconnect"),
                (volume, reset, channel) -> PacketDistributor.sendToServer(new RangeQuill.SetSpeaker(
                        info.speaker(), reset ? Optional.empty() : connectTo, reset, volume, Streams.Channel.byId(channel))),
                () -> { });
    }

    @Override
    protected void init() {
        setWindowSize(PanelWidgets.WIDTH, PanelWidgets.HEIGHT);
        super.init();
        int x = guiLeft;
        int y = guiTop;
        int volumeWidth = options == null ? 148 : 74;

        volume = new PanelWidgets.ScrollField(x + 48, y + 25, volumeWidth, 18, 0, 101)
                .shiftStep(10)
                .titled(Component.translatable("create_media_systems.range.volume"))
                .format(v -> Component.translatable("create_media_systems.range.volume_value", v));
        volume.setState(initialVolume);

        if (options != null) {
            option = new PanelWidgets.ScrollField(x + 48 + volumeWidth + 6, y + 25, 148 - volumeWidth - 6, 18, 0, options.size())
                    .shiftStep(1)
                    .titled(Component.translatable("create_media_systems.speaker.channel"))
                    .format(options::get);
            option.setState(initialOption);
        }

        addRenderableWidget(new PanelWidgets.ActionButton(x + 8, y + 54, "×", 0xFFE86868,
                Component.translatable("create_media_systems.range.discard"), () -> {
            discard.run();
            onClose();
        }));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 162, y + 54, "↺", 0xFFF0C040,
                resetTooltip, () -> save(true)));
        addRenderableWidget(new PanelWidgets.ActionButton(x + 184, y + 54, "✓", 0xFF5CC8B0,
                Component.translatable("create_media_systems.range.confirm"), () -> save(false)));

        addRenderableWidget(volume);
        if (option != null) {
            addRenderableWidget(option);
        }
    }

    @Override
    protected void renderWindow(GuiGraphics graphics, int mouseX, int mouseY, float partialTicks) {
        int x = guiLeft;
        int y = guiTop;
        PanelWidgets.drawFrame(graphics, font, x, y, PanelWidgets.WIDTH, PanelWidgets.HEIGHT, title);
        graphics.drawCenteredString(font, status.get(), x + PanelWidgets.WIDTH / 2, y + PanelWidgets.HEIGHT + 5,
                0xFFFFFF);
        GuiGameElement.of(icon).at(x + 18, y + 26, 0).render(graphics);
        GuiGameElement.of(new ItemStack(AudioFeature.RANGE_QUILL.get()))
                .scale(3)
                .at(x + PanelWidgets.WIDTH + 6, y + PanelWidgets.HEIGHT - 38, -200)
                .render(graphics);
    }

    private static Component rangeStatus() {
        BoundingBox selection = RangeQuillHandler.selection();
        if (selection != null) {
            return Component.translatable("create_media_systems.range.status_new", size(selection));
        }
        EmitterRange current = RangeQuillHandler.current();
        return current == null || current.area().isEmpty()
                ? Component.translatable("create_media_systems.range.status_default", (int) EmitterRange.DEFAULT_RANGE)
                : Component.translatable("create_media_systems.range.status_kept", size(current.area().get()));
    }

    private static String size(BoundingBox box) {
        return box.getXSpan() + "x" + box.getYSpan() + "x" + box.getZSpan();
    }

    private static String xyz(BlockPos pos) {
        return pos.getX() + ", " + pos.getY() + ", " + pos.getZ();
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER) {
            save(false);
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void save(boolean reset) {
        save.apply(volume.state() / 100f, reset, option == null ? 0 : option.state());
        onClose();
    }
}
