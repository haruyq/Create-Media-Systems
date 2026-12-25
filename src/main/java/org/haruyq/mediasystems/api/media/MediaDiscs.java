package org.haruyq.mediasystems.api.media;

import org.haruyq.mediasystems.platform.MsItemData;

import java.util.List;

import org.haruyq.mediasystems.blocks.audio.AudioFeature;
import org.haruyq.mediasystems.disc.DiscFeature;
import org.haruyq.mediasystems.stream.DiscKind;
import org.haruyq.mediasystems.stream.MediaItem;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.world.item.ItemStack;

/**
 * CMS's discs, cassettes and custom discs as items: made with links on them (a loot table's, a villager's, a quest
 * reward's), and read. Put one into a source with MediaSources#insert.
 */
@ApiStatus.Experimental
public final class MediaDiscs {
    private MediaDiscs() {
    }

    /** A kind of disc; may gain constants: switch with a default. */
    public enum Kind {
        /** Plays its one link in a jukebox, a disc reader or a portable player. */
        CUSTOM_DISC(DiscKind.CUSTOM_DISC),
        DVD(DiscKind.DVD),
        BLU_RAY(DiscKind.BLU_RAY),
        CD(DiscKind.CD),
        CASSETTE(DiscKind.CASSETTE);

        private final DiscKind kind;

        Kind(DiscKind kind) {
            this.kind = kind;
        }

        /** How many links it holds. */
        public int entries() {
            return kind.entries;
        }

        /** The tallest picture (pixels) its displays show of it; 0 for sound alone. */
        public int videoHeight() {
            return kind.pictureHeight;
        }

        @Nullable
        private static Kind of(DiscKind kind) {
            for (Kind each : values()) {
                if (each.kind == kind) {
                    return each;
                }
            }
            return null;
        }
    }

    /**
     * A {@code kind} of disc holding {@code links} in order, blank ones dropped: as a player writes one, only with
     * links this server allows (see MediaLinks#allowed). Server, where its settings are. Empty for more links than it
     * holds, or one it doesn't allow; a blank disc for none.
     */
    public static ItemStack create(Kind kind, List<String> links) {
        List<String> kept = links.stream().map(String::trim).filter(link -> !link.isEmpty()).toList();
        if (kept.size() > kind.entries() || !kept.stream().allMatch(MediaLinks::allowed)) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = switch (kind) {
            case CUSTOM_DISC -> new ItemStack(AudioFeature.CUSTOM_DISC.get());
            case DVD -> new ItemStack(DiscFeature.DVD.get());
            case BLU_RAY -> new ItemStack(DiscFeature.BLU_RAY.get());
            case CD -> new ItemStack(DiscFeature.CD.get());
            case CASSETTE -> new ItemStack(DiscFeature.CASSETTE.get());
        };
        if (kept.isEmpty()) {
            return stack;
        }
        if (kind == Kind.CUSTOM_DISC) {
            MsItemData.set(stack, AudioFeature.URL, kept.get(0));
        } else {
            MsItemData.set(stack, DiscFeature.PLAYLIST, kept);
        }
        return stack;
    }

    /** What kind of disc {@code stack} is; null for none of CMS's. */
    @Nullable
    public static Kind kind(ItemStack stack) {
        DiscKind kind = MediaItem.kindOf(stack);
        return kind == null ? null : Kind.of(kind);
    }

    /** The links on {@code stack}, in order; empty for none, or no disc of CMS's. */
    public static List<String> links(ItemStack stack) {
        return List.copyOf(MediaItem.linksOf(stack));
    }
}
