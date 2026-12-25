package org.haruyq.mediasystems.stream;

import java.util.List;
import java.util.Optional;

import org.haruyq.mediasystems.ServerConfig;
import org.haruyq.mediasystems.platform.MsCompat;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.HolderLookup;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
//? if >=1.21 {
import net.minecraft.core.Holder;
import net.minecraft.world.item.JukeboxSong;
//?} else {
/*import net.minecraft.world.item.RecordItem;*/
//?}

/**
 * An item that carries media: its kind (see DiscKind), and where on it its links are kept. Whatever plays an item asks
 * this, never which item it is. A media item without links plays nothing, never its jukebox placeholder song.
 */
public interface MediaItem {
    /** Longest a track is taken to be (seconds): a length told beyond it is wrong. */
    double MAX_LENGTH_SECONDS = 86400;

    DiscKind kind();

    /** The links {@code stack} holds, in order; empty for none. */
    List<String> links(ItemStack stack);

    @Nullable
    static DiscKind kindOf(ItemStack stack) {
        return stack.getItem() instanceof MediaItem media ? media.kind() : null;
    }

    static List<String> linksOf(ItemStack stack) {
        return stack.getItem() instanceof MediaItem media ? media.links(stack) : List.of();
    }

    static boolean fits(ItemStack stack, DiscKind.Slot slot) {
        DiscKind kind = kindOf(stack);
        return kind != null ? kind.fits(slot)
                : slot == DiscKind.Slot.PORTABLE && MsCompat.isMusicDisc(stack);
    }

    /** The first link on {@code stack}, which a portable player plays; null for none. */
    @Nullable
    static String url(ItemStack stack) {
        List<String> links = linksOf(stack);
        return links.isEmpty() || links.get(0).isBlank() ? null : links.get(0);
    }

    static boolean silent(ItemStack stack) {
        return stack.getItem() instanceof MediaItem && url(stack) == null;
    }

    /** Whether this server and its clients may play {@code stack}'s link (see UrlPolicy#isAllowed); one with none may. */
    static boolean allowed(ItemStack stack) {
        String url = url(stack);
        return url == null || UrlPolicy.isAllowed(url);
    }

    //? if >=1.21 {
    static Optional<Holder<JukeboxSong>> song(ItemStack stack, HolderLookup.Provider registries) {
        return stack.getItem() instanceof MediaItem ? Optional.empty() : JukeboxSong.fromStack(registries, stack);
    }
    //?}

    static Optional<SoundEvent> songSound(ItemStack stack, HolderLookup.Provider registries) {
        if (stack.getItem() instanceof MediaItem) {
            return Optional.empty();
        }
        //? if >=1.21 {
        return JukeboxSong.fromStack(registries, stack).map(s -> s.value().soundEvent().value());
        //?} else {
        /*return stack.getItem() instanceof RecordItem record ? Optional.of(record.getSound()) : Optional.empty();*/
        //?}
    }

    /** Server: how long (seconds) what {@code stack} plays is; -1 while unknown, or for nothing. */
    static double lengthSeconds(ItemStack stack, HolderLookup.Provider registries) {
        String url = url(stack);
        if (url != null) {
            return Streams.duration(url);
        }
        //? if >=1.21 {
        return song(stack, registries).map(song -> (double) song.value().lengthInSeconds()).orElse(-1.0);
        //?} else {
        /*return stack.getItem() instanceof RecordItem record && !(stack.getItem() instanceof MediaItem)
                ? record.getLengthInTicks() / 20.0 : -1.0;*/
        //?}
    }

    static boolean plausibleLength(double seconds) {
        return Double.isFinite(seconds) && seconds > 0 && seconds <= MAX_LENGTH_SECONDS;
    }
}
