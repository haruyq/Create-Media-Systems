package org.haruyq.mediasystems.blocks.display;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.platform.MsItemData;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.haruyq.mediasystems.blocks.radio.RadioFeature;
import org.haruyq.mediasystems.lighting.LightingFeature;
import org.haruyq.mediasystems.lighting.LightingLinkItem;
import org.haruyq.mediasystems.stream.Link;
import org.haruyq.mediasystems.stream.VideoSource;

import org.jetbrains.annotations.Nullable;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What the Tuning Wrench does for screens. A right-click on a Blu-ray player or hi-fi stack picks it, while no lighting
 * console or transmitter is picked (a click on the player is theirs then). A right-click on a display links it to the
 * picked player if not yet linked to it, or selects the display for resizing (and clicking the selected screen again,
 * or empty space, clears the selection). Shift+right-click unlinks a display or toggles an image viewer's frame.
 * Decided in one place, from the wrench and the block clicked, so the client knows whether it is a target (targets)
 * and the server does it (perform). Sizes and lighting come in packets of their own (see DisplayWrenchHandler).
 */
public final class DisplayWrench {
    /** How far a player may step back before a selected screen is automatically cleared. */
    private static final double KEEP_SELECTED_REACH = Reach.WRENCH_ALLOWED * 2;

    private enum Kind {
        /** Picks the player clicked. */
        PICK,
        /** Links the display to the picked player. */
        LINK,
        /** Selects the display or image viewer clicked for resizing. */
        SELECT,
        /** Clears the selected display or image viewer. */
        DESELECT,
        /** Unlinks the display (Shift). */
        UNLINK,
        /** Takes the image viewer's frame away, or puts it back (Shift). */
        FRAME
    }

    private record Action(Kind kind, BlockPos at, @Nullable BlockPos picked) {
    }

    private DisplayWrench() {
    }

    /** Client → server: the wrench resized a screen (sixteenths of a block) and set its {@link DisplayBlock.Ratio}. */
    public record ResizeDisplay(BlockPos display, int width, int height, int ratio) implements MsPacket {
        public static final PacketType<ResizeDisplay> TYPE = PacketType.of(MediaSystems.id("resize_display"), ResizeDisplay.class);
        public static final PacketCodec<ByteBuf, ResizeDisplay> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, ResizeDisplay::display,
                PacketCodecs.VAR_INT, ResizeDisplay::width,
                PacketCodecs.VAR_INT, ResizeDisplay::height,
                PacketCodecs.VAR_INT, ResizeDisplay::ratio,
                ResizeDisplay::new);

        @Override
        public PacketType<ResizeDisplay> packetType() {
            return TYPE;
        }
    }

    /** Client → server: the wrench's lighting panel set a display's cinematic and ambient lighting, in percent. */
    public record LightDisplay(BlockPos display, int cinematic, int ambient) implements MsPacket {
        public static final PacketType<LightDisplay> TYPE = PacketType.of(MediaSystems.id("light_display"), LightDisplay.class);
        public static final PacketCodec<ByteBuf, LightDisplay> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, LightDisplay::display,
                PacketCodecs.VAR_INT, LightDisplay::cinematic,
                PacketCodecs.VAR_INT, LightDisplay::ambient,
                LightDisplay::new);

        @Override
        public PacketType<LightDisplay> packetType() {
            return TYPE;
        }
    }

    /** The player {@code wrench} has picked for displays in {@code level}; null for none. */
    @Nullable
    public static BlockPos picked(ItemStack wrench, Level level) {
        GlobalPos picked = MsItemData.get(wrench, DisplayFeature.DISPLAY_SOURCE);
        return picked != null && picked.dimension().equals(level.dimension()) ? picked.pos() : null;
    }

    /** The display or image viewer {@code wrench} has selected for resizing in {@code level}; null for none. */
    @Nullable
    public static BlockPos selected(ItemStack wrench, Level level) {
        GlobalPos selected = MsItemData.get(wrench, DisplayFeature.DISPLAY_TARGET);
        return selected != null && selected.dimension().equals(level.dimension()) ? selected.pos() : null;
    }

    /** Clears any screen selected for resizing on {@code player}'s wrench and tells them; false if none was selected. */
    public static boolean clearSelected(Player player) {
        ItemStack wrench = player.getMainHandItem();
        if (!wrench.is(LightingFeature.LIGHTING_LINK.get()) || !MsItemData.has(wrench, DisplayFeature.DISPLAY_TARGET)) {
            return false;
        }
        MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
        say(player, message("put_down").withStyle(ChatFormatting.GRAY));
        return true;
    }

    /** Drops a screen selection once the wrench leaves the player's hand, the screen goes, or they move far away. */
    public static void tickSelected(ItemStack wrench, Level level, Entity holder, boolean isSelected) {
        if (level.isClientSide || !MsItemData.has(wrench, DisplayFeature.DISPLAY_TARGET)) {
            return;
        }
        if (!isSelected || !(holder instanceof Player player)) {
            MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
            return;
        }
        BlockPos pos = selected(wrench, level);
        if (pos == null || ScreenEntity.near(player, pos, KEEP_SELECTED_REACH, ScreenEntity.class) == null) {
            MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
        }
    }

    @Nullable
    private static Action resolve(Player player, BlockPos pos) {
        Level level = player.level();
        ItemStack wrench = player.getMainHandItem();
        if (!wrench.is(LightingFeature.LIGHTING_LINK.get()) || !player.mayBuild() || !level.isLoaded(pos)
                || !SableCompat.mayInteract(level, player, pos)) {
            return null;
        }
        BlockPos anchor = DisplayBlock.anchor(level, pos);
        ScreenEntity screen = ScreenEntity.near(player, anchor, Reach.WRENCH_ALLOWED, ScreenEntity.class);
        BlockPos selected = selected(wrench, level);
        if (screen instanceof ImageViewerBlock.Entity) {
            if (player.isShiftKeyDown()) {
                return new Action(Kind.FRAME, anchor, null);
            }
            return new Action(anchor.equals(selected) ? Kind.DESELECT : Kind.SELECT, anchor, null);
        }
        BlockPos picked = picked(wrench, level);
        if (screen instanceof DisplayBlock.Entity display) {
            if (player.isShiftKeyDown()) {
                if (display.source().isPresent()) {
                    return new Action(Kind.UNLINK, anchor, null);
                }
                return anchor.equals(selected) ? new Action(Kind.DESELECT, anchor, null) : null;
            }
            if (picked != null && display.source().filter(picked::equals).isEmpty()) {
                return new Action(Kind.LINK, anchor, picked);
            }
            return new Action(anchor.equals(selected) ? Kind.DESELECT : Kind.SELECT, anchor, null);
        }
        boolean near = player.distanceToSqr(SableCompat.toWorld(level, pos.getCenter())) <= Reach.WRENCH_ALLOWED * Reach.WRENCH_ALLOWED;
        return !player.isShiftKeyDown() && near && level.getBlockEntity(pos) instanceof VideoSource && LightingLinkItem.selected(player) == null
                ? new Action(Kind.PICK, pos, picked) : null;
    }

    /** Whether {@code player}'s right-click on {@code pos} with the wrench acts on a screen or video source. */
    public static boolean targets(Player player, BlockPos pos) {
        return resolve(player, pos) != null;
    }

    /** Does it, on the server, and tells {@code player}; false if the click is none of a screen's. */
    public static boolean perform(Player player, BlockPos pos) {
        Action action = resolve(player, pos);
        if (action == null || !(player instanceof ServerPlayer)) {
            return false;
        }
        Level level = player.level();
        ItemStack wrench = player.getMainHandItem();
        switch (action.kind) {
            case PICK -> {
                MsItemData.set(wrench, DisplayFeature.DISPLAY_SOURCE, GlobalPos.of(level.dimension(), pos.immutable()));
                // One device picked at a time, as a console or transmitter picked drops this one.
                MsItemData.remove(wrench, LightingFeature.LIGHTING_TARGET);
                MsItemData.remove(wrench, LightingFeature.LIGHTING_SOURCE);
                MsItemData.remove(wrench, RadioFeature.RADIO_TARGET);
                MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
                say(player, message("picked", level.getBlockState(pos).getBlock().getName()).withStyle(ChatFormatting.GREEN));
            }
            case LINK -> {
                MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
                if (!level.isLoaded(action.picked) || !(level.getBlockEntity(action.picked) instanceof VideoSource)) {
                    MsItemData.remove(wrench, DisplayFeature.DISPLAY_SOURCE);
                    say(player, message("pick_first").withStyle(ChatFormatting.YELLOW));
                } else if (!Link.inReach(level, action.picked, action.at)) {
                    say(player, message("too_far", Link.MAX_DISTANCE).withStyle(ChatFormatting.RED));
                } else {
                    ((DisplayBlock.Entity) level.getBlockEntity(action.at)).link(action.picked);
                    CmsAdvancements.award(player, CmsEvent.LINK_DISPLAY);
                    say(player, message("linked").withStyle(ChatFormatting.GREEN));
                }
            }
            case SELECT -> {
                MsItemData.set(wrench, DisplayFeature.DISPLAY_TARGET, GlobalPos.of(level.dimension(), action.at.immutable()));
                MsItemData.remove(wrench, LightingFeature.LIGHTING_TARGET);
                MsItemData.remove(wrench, LightingFeature.LIGHTING_SOURCE);
                MsItemData.remove(wrench, RadioFeature.RADIO_TARGET);
                MsItemData.remove(wrench, DisplayFeature.DISPLAY_SOURCE);
                say(player, message("picked", level.getBlockState(action.at).getBlock().getName()).withStyle(ChatFormatting.GREEN));
            }
            case DESELECT -> {
                MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
                say(player, message("put_down").withStyle(ChatFormatting.GRAY));
            }
            case UNLINK -> {
                ((DisplayBlock.Entity) level.getBlockEntity(action.at)).link(null);
                say(player, message("unlinked").withStyle(ChatFormatting.GRAY));
            }
            case FRAME -> {
                BlockState state = level.getBlockState(action.at).cycle(ImageViewerBlock.FRAMED);
                level.setBlockAndUpdate(action.at, state);
                if (!state.getValue(ImageViewerBlock.FRAMED)) {
                    CmsAdvancements.award(player, CmsEvent.OSHI_ON_THE_WALL);
                }
                say(player, Component.translatable(state.getValue(ImageViewerBlock.FRAMED)
                        ? "media_systems.image_viewer.framed" : "media_systems.image_viewer.frameless"));
            }
        }
        return true;
    }

    /** The screen of {@code kind} at {@code pos}, if {@code player} holds the wrench, may change it and is near it. */
    @Nullable
    static <T extends ScreenEntity> T withWrench(ServerPlayer player, BlockPos pos, Class<T> kind) {
        return player.getMainHandItem().is(LightingFeature.LIGHTING_LINK.get()) && player.mayBuild()
                && player.level().isLoaded(pos) && SableCompat.mayInteract(player.level(), player, pos)
                ? ScreenEntity.near(player, pos, Reach.WRENCH_ALLOWED, kind) : null;
    }

    static void resizeDisplay(ServerPlayer player, ResizeDisplay payload) {
        if (!payload.display().equals(selected(player.getMainHandItem(), player.level()))) {
            return;
        }
        ScreenEntity screen = withWrench(player, payload.display(), ScreenEntity.class);
        if (screen != null) {
            screen.resize(payload.width(), payload.height(), DisplayBlock.Ratio.byId(payload.ratio()));
            if (screen instanceof DisplayBlock.Entity && screen.widthUnits() >= 8 * DisplayBlock.UNIT) {
                CmsAdvancements.award(player, CmsEvent.DISPLAY_LARGE);
            }
        }
    }

    static void lightDisplay(ServerPlayer player, LightDisplay payload) {
        DisplayBlock.Entity display = withWrench(player, payload.display(), DisplayBlock.Entity.class);
        if (display != null) {
            display.setLighting(payload.cinematic(), payload.ambient());
            if (payload.cinematic() > 0) {
                CmsAdvancements.award(player, CmsEvent.DISPLAY_CINEMATIC_LIGHT);
            }
        }
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(ResizeDisplay.TYPE, ResizeDisplay.CODEC,
                (payload, context) -> resizeDisplay((ServerPlayer) context.player(), payload));
        registrar.playToServer(LightDisplay.TYPE, LightDisplay.CODEC,
                (payload, context) -> lightDisplay((ServerPlayer) context.player(), payload));
    }

    private static MutableComponent message(String key, Object... args) {
        return Component.translatable("media_systems.display_wrench." + key, args);
    }

    private static void say(Player player, Component message) {
        player.displayClientMessage(message, true);
    }
}
