package org.haruyq.mediasystems.blocks.radio;

import org.haruyq.mediasystems.platform.MsItemData;

import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.mediasystems.blocks.display.DisplayFeature;
import org.haruyq.mediasystems.lighting.LightingFeature;
import org.haruyq.mediasystems.stream.Link;
import org.haruyq.mediasystems.stream.LiveSource;
import org.haruyq.mediasystems.stream.MediaSource;

import org.jetbrains.annotations.Nullable;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * What the Tuning Wrench does for a radio station: a right-click on a transmitter picks it, then one on a tower (any
 * mast of it, or its antenna) or on a media source links that to the picked transmitter. Decided in one place, from
 * the wrench and the block clicked alone, so the client knows whether it is a target (targets) and the server does it
 * (perform); anything else is the lighting link's (see lighting.LinkAction).
 */
public final class RadioLink {
    private enum Kind { PICK, TOWER, SOURCE, TOO_FAR }

    /** What a click on {@code at} does. */
    private record Action(Kind kind, BlockPos at, @Nullable BlockPos picked) {
    }

    private RadioLink() {
    }

    /** The transmitter {@code wrench} has picked in {@code level}; null for none. */
    @Nullable
    public static BlockPos picked(ItemStack wrench, Level level) {
        GlobalPos picked = MsItemData.get(wrench, RadioFeature.RADIO_TARGET);
        return picked != null && picked.dimension().equals(level.dimension()) ? picked.pos() : null;
    }

    @Nullable
    private static Action resolve(Player player, BlockPos pos) {
        Level level = player.level();
        ItemStack wrench = player.getMainHandItem();
        if (!wrench.is(LightingFeature.LIGHTING_LINK.get()) || !player.mayBuild() || !level.isLoaded(pos)
                || !SableCompat.mayInteract(level, player, pos)
                || player.distanceToSqr(SableCompat.toWorld(level, pos.getCenter())) > Reach.WRENCH_ALLOWED * Reach.WRENCH_ALLOWED) {
            return null;
        }
        BlockState state = level.getBlockState(pos);
        if (state.is(RadioFeature.TRANSMITTER.get())) {
            return player.isShiftKeyDown() ? null : new Action(Kind.PICK, pos, null);
        }
        BlockPos picked = picked(wrench, level);
        if (picked == null) {
            return null;
        }
        BlockPos source = state.getBlock() instanceof LineMixerBlock ? LineMixerBlock.root(pos, state) : pos;
        boolean plays = level.getBlockEntity(source) instanceof MediaSource media && !(media instanceof LiveSource);
        if (!(state.getBlock() instanceof RadioMastBlock) && !plays) {
            return null;
        }
        return !Link.inReach(level, picked, pos) ? new Action(Kind.TOO_FAR, pos, picked)
                : plays ? new Action(Kind.SOURCE, source, picked) : new Action(Kind.TOWER, pos, picked);
    }

    /** Whether {@code player}'s right-click on {@code pos} with the wrench acts on a radio station. */
    public static boolean targets(Player player, BlockPos pos) {
        return resolve(player, pos) != null;
    }

    /** Does it, on the server, and tells {@code player}; false if the click is none of a radio station's. */
    public static boolean perform(Player player, BlockPos pos) {
        Action action = resolve(player, pos);
        if (action == null || !(player.level() instanceof ServerLevel level)) {
            return false;
        }
        ItemStack wrench = player.getMainHandItem();
        if (action.kind == Kind.PICK) {
            MsItemData.set(wrench, RadioFeature.RADIO_TARGET, GlobalPos.of(level.dimension(), pos.immutable()));
            // One device picked at a time: a click on a media source means this transmitter's now.
            MsItemData.remove(wrench, LightingFeature.LIGHTING_TARGET);
            MsItemData.remove(wrench, LightingFeature.LIGHTING_SOURCE);
            MsItemData.remove(wrench, DisplayFeature.DISPLAY_SOURCE);
            MsItemData.remove(wrench, DisplayFeature.DISPLAY_TARGET);
            say(player, message("picked").withStyle(ChatFormatting.GREEN));
            return true;
        }
        if (action.kind == Kind.TOO_FAR) {
            say(player, tooFar());
            return true;
        }
        if (!(level.getBlockEntity(action.picked) instanceof RadioTransmitterBlock.Transmitter transmitter)
                || !SableCompat.mayInteract(level, player, action.picked)) {
            MsItemData.remove(wrench, RadioFeature.RADIO_TARGET);
            say(player, message("gone").withStyle(ChatFormatting.RED));
            return true;
        }
        // ponytail: a source is replaced by linking another, never unlinked; add a toggle if stations need to go quiet.
        if (action.kind == Kind.SOURCE) {
            transmitter.configure(level, action.at, transmitter.volume(), transmitter.channel());
            CmsAdvancements.checkRadioTransmitter(player, transmitter);
            say(player, message("source_linked").withStyle(ChatFormatting.GREEN));
        } else if (transmitter.linkTower(level, action.at)) {
            CmsAdvancements.checkRadioTransmitter(player, transmitter);
            say(player, message("tower_linked").withStyle(ChatFormatting.GREEN));
        } else {
            say(player, message("no_antenna").withStyle(ChatFormatting.GOLD));
        }
        return true;
    }

    private static MutableComponent message(String key) {
        return Component.translatable("media_systems.radio." + key);
    }

    private static Component tooFar() {
        return Component.translatable("media_systems.radio.too_far", Link.MAX_DISTANCE).withStyle(ChatFormatting.RED);
    }

    private static void say(Player player, Component message) {
        player.displayClientMessage(message, true);
    }
}
