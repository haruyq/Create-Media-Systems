package org.haruyq.mediasystems.lighting;

import org.haruyq.mediasystems.platform.MsItemData;

import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.haruyq.mediasystems.blocks.display.DisplayFeature;
import org.haruyq.mediasystems.blocks.radio.RadioFeature;
import org.haruyq.mediasystems.stream.Link;
import org.haruyq.mediasystems.stream.LiveSource;
import org.haruyq.mediasystems.stream.MediaSource;
import org.haruyq.mediasystems.stream.MixBus;
import org.haruyq.mediasystems.stream.VideoSource;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;

/**
 * What a right-click with the lighting link on a block does, decided in one place (resolve): the client checks it to
 * know whether the block is a target, and the server does it (perform).
 *
 * @param console the console it works on: the one clicked (PICK), the fixture's own (UNLINK), else the one picked
 * @param picked the console the link has picked, if any
 * @param target the fixture or media source clicked
 */
public record LinkAction(Kind kind, @Nullable LightingConsoleBlock.Entity console,
                         @Nullable LightingConsoleBlock.Entity picked, @Nullable BlockEntity target, int group,
                         boolean shift) {
    public enum Kind {
        /** Nothing: not a console, a fixture or a media source, or out of the player's hands. */
        NOTHING,
        /** A console's part, the console not complete. */
        ASSEMBLY,
        /** Picks the console clicked. */
        PICK,
        /** A fixture or media source, with no console picked. */
        PICK_FIRST,
        /** Too far from the picked console, or the console out of the player's hands. */
        TOO_FAR,
        /** Unlinks the fixture (Shift, or it is in the selected group already). */
        UNLINK,
        /** Links the fixture to the selected group. */
        LINK,
        /** The selected group runs another family of fixtures. */
        OTHER_FAMILY,
        /** The console has as many fixtures as it can. */
        FULL,
        /** Has the console follow the media source: its sound, and its picture if it has one (alone, with Shift). */
        SOURCE
    }

    /** What {@code player}'s right-click on {@code pos}, with the lighting link, does now. Changes nothing. */
    public static LinkAction resolve(Player player, BlockPos pos) {
        Level level = player.level();
        boolean shift = player.isShiftKeyDown();
        LightingConsoleBlock.Entity picked = LightingLinkItem.selected(player);
        if (!player.getMainHandItem().is(LightingFeature.LIGHTING_LINK.get()) || !player.mayBuild()
                || !level.isLoaded(pos) || !SableCompat.mayInteract(level, player, pos)
                || player.distanceToSqr(SableCompat.toWorld(level, pos.getCenter())) > Reach.WRENCH_ALLOWED * Reach.WRENCH_ALLOWED) {
            return nothing(picked);
        }
        Block block = level.getBlockState(pos).getBlock();
        if (block instanceof LightingConsoleBlock || block instanceof LightingMonitorBlock) {
            LightingConsoleBlock.Entity clicked = LightingConsoleBlock.find(level, pos);
            return clicked == null ? of(Kind.ASSEMBLY, null, picked, null, shift)
                    : of(Kind.PICK, clicked, picked, null, shift);
        }
        BlockEntity target = level.getBlockEntity(pos);
        boolean playableSource = target instanceof MediaSource && !(target instanceof LiveSource) && !(target instanceof MixBus);
        if (!(target instanceof StageLightBlock.Entity) && !playableSource) {
            return nothing(picked);
        }
        if (picked == null) {
            return target instanceof StageLightBlock.Entity ? of(Kind.PICK_FIRST, null, null, target, shift) : nothing(null);
        }
        if (!Link.inReach(level, picked.getBlockPos(), pos) || !SableCompat.mayInteract(level, player, picked.getBlockPos())) {
            return of(Kind.TOO_FAR, picked, picked, target, shift);
        }
        if (!(target instanceof StageLightBlock.Entity light)) {
            return of(Kind.SOURCE, picked, picked, target, shift);
        }
        LightingConsoleBlock.Entity previous = light.linked();
        if (previous != null && !SableCompat.mayInteract(level, player, previous.getBlockPos())) {
            return nothing(picked);
        }
        int group = picked.settings.selectedGroup;
        if (shift || picked.links(pos) && picked.group(pos) == group) {
            return previous == null ? nothing(picked) : of(Kind.UNLINK, previous, picked, target, shift);
        }
        Kind kind = !picked.accepts(light, group) ? Kind.OTHER_FAMILY
                : !picked.links(pos) && picked.fixtures().size() >= LightingConsoleBlock.MAX_LIGHTS ? Kind.FULL
                : Kind.LINK;
        return of(kind, picked, picked, target, shift);
    }

    private static LinkAction of(Kind kind, @Nullable LightingConsoleBlock.Entity console,
                                 @Nullable LightingConsoleBlock.Entity picked, @Nullable BlockEntity target,
                                 boolean shift) {
        return new LinkAction(kind, console, picked, target, picked == null ? 0 : picked.settings.selectedGroup, shift);
    }

    private static LinkAction nothing(@Nullable LightingConsoleBlock.Entity picked) {
        return of(Kind.NOTHING, null, picked, null, false);
    }

    /** Does it, on the server, and tells {@code player} what it did. */
    public void perform(Player player) {
        switch (kind) {
            case NOTHING -> {
            }
            case ASSEMBLY -> say(player, LightingText.message(LightingText.WARNING, "incomplete"));
            case PICK -> {
                Level level = player.level();
                Link link = Link.to(level, console.getBlockPos());
                MsItemData.set(player.getMainHandItem(), LightingFeature.LIGHTING_TARGET, GlobalPos.of(level.dimension(), link.pos()));
                MsItemData.set(player.getMainHandItem(), LightingFeature.LIGHTING_SOURCE, link.id());
                MsItemData.remove(player.getMainHandItem(), RadioFeature.RADIO_TARGET);
                MsItemData.remove(player.getMainHandItem(), DisplayFeature.DISPLAY_SOURCE);
                MsItemData.remove(player.getMainHandItem(), DisplayFeature.DISPLAY_TARGET);
                console.refreshLinks();
                CmsAdvancements.award(player, CmsEvent.LIGHTING_DESIGNER);
                say(player, LightingText.message(LightingText.ON, "picked", groupName()));
            }
            case PICK_FIRST -> say(player, LightingText.message(LightingText.WARNING, "pick_first"));
            case TOO_FAR -> say(player, LightingText.message(LightingText.WARNING, "too_far", Link.MAX_DISTANCE));
            case UNLINK -> {
                ((StageLightBlock.Entity) target).unlink();
                say(player, LightingText.message(LightingText.OFF, "link_removed"));
            }
            case LINK -> {
                BlockPos pos = target.getBlockPos();
                if (console.bind((StageLightBlock.Entity) target, group)) {
                    CmsAdvancements.checkLightingConsole(player, console);
                    say(player, LightingText.message(LightingText.ON, "linked", LightingText.group(console.settings, console.group(pos)),
                            LightingText.number(console.order(pos) + 1)));
                } else {
                    say(player, LightingText.message(LightingText.WARNING, "full", LightingConsoleBlock.MAX_LIGHTS));
                }
            }
            case SOURCE -> {
                boolean video = target instanceof VideoSource;
                if (video) {
                    console.setVideoSource(target.getBlockPos());
                }
                if (!shift || !video) {
                    console.setAudioSource(target.getBlockPos());
                }
                console.changed();
                CmsAdvancements.checkLightingConsole(player, console);
                say(player, LightingText.message(LightingText.ON,
                        !video ? "source_audio_linked" : shift ? "source_video_linked" : "source_av_linked"));
            }
            case OTHER_FAMILY -> say(player, otherFamily());
            case FULL -> say(player, LightingText.message(LightingText.WARNING, "full", LightingConsoleBlock.MAX_LIGHTS));
        }
    }

    private Component groupName() {
        LightingConsoleBlock.Entity shown = console != null ? console : picked;
        return LightingText.group(shown.settings, shown.settings.selectedGroup);
    }

    private Component otherFamily() {
        return LightingText.message(LightingText.WARNING, "other_family", LightingText.group(console.settings, group),
                StageLightBlock.familyName(console.family(group)));
    }

    private static void say(Player player, Component message) {
        player.displayClientMessage(message, true);
    }
}
