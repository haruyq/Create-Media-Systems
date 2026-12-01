package org.haruyq.createmediasystems.api.media;

import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.video.EqualizerBlock;
import org.haruyq.createmediasystems.stream.Link;
import org.haruyq.createmediasystems.stream.MediaSource;
import org.haruyq.createmediasystems.stream.MixBus;
import org.haruyq.createmediasystems.stream.Tone;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;

/**
 * Line mixers, which mix several sources for the speakers linked to them, and equalizers, which shape the sound of
 * the Blu-ray player beside them, as their own controls set them. Either half of a mixer stands for it. Getters work
 * on either side, a client's as last sent; setters on the server, false on a client.
 */
@ApiStatus.Experimental
public final class SoundDesks {
    /** The master fader's number, after every channel's. */
    public static final int MASTER = LineMixerBlock.MASTER;
    /** How many faders an equalizer has, each lifting (or lowering) two bands. */
    public static final int EQUALIZER_FADERS = EqualizerBlock.FADERS;
    /** The most an equalizer's fader lifts or lowers its bands, in dB. */
    public static final float MAX_GAIN = Tone.MAX_GAIN;

    private SoundDesks() {
    }

    /**
     * How many channels the mixer at {@code pos} has (an extension, with a mixer to its right, has more and no
     * master); 0 for no mixer.
     */
    public static int channels(Level level, BlockPos pos) {
        LineMixerBlock.Entity mixer = mixer(level, pos);
        return mixer == null ? 0 : mixer.channels();
    }

    /** The source plugged into channel {@code channel} (from 0) of the mixer at {@code pos}; null for none. */
    @Nullable
    public static BlockPos input(Level level, BlockPos pos, int channel) {
        LineMixerBlock.Entity mixer = mixer(level, pos);
        return mixer == null || channel < 0 || channel >= mixer.channels() ? null : mixer.input(channel);
    }

    /**
     * Plugs the source at {@code source} into channel {@code channel} of the mixer at {@code pos}, out of any other
     * channel of its row, as a range quill does: within Link's reach, and no mixer into a mixer. Null unplugs the
     * channel. Whether it was plugged.
     */
    public static boolean plug(Level level, BlockPos pos, int channel, @Nullable BlockPos source) {
        LineMixerBlock.Entity mixer = level instanceof ServerLevel ? mixer(level, pos) : null;
        if (mixer == null || channel < 0 || channel >= mixer.channels() || source != null
                && (!Link.linkable(level, source, mixer.getBlockPos(), MediaSource.class) || level.getBlockEntity(source) instanceof MixBus)) {
            return false;
        }
        mixer.plug((ServerLevel) level, channel, source);
        return true;
    }

    /** Where fader {@code fader} (a channel, from 0, or {@link #MASTER}) of the mixer at {@code pos} is, 0 to 1; -1 for none. */
    public static float fader(Level level, BlockPos pos, int fader) {
        LineMixerBlock.Entity mixer = mixer(level, pos);
        boolean has = mixer != null && (fader == MASTER ? !mixer.extension() : fader >= 0 && fader < mixer.channels());
        return has ? mixer.fader(fader) : -1;
    }

    /**
     * Moves fader {@code fader} (a channel, from 0, or {@link #MASTER} of the rightmost mixer) to {@code position}
     * (0 to 1, to a hundredth), every listener hearing it at once. Whether the mixer has that fader.
     */
    public static boolean setFader(Level level, BlockPos pos, int fader, float position) {
        if (level.isClientSide() || fader(level, pos, fader) < 0 || !Float.isFinite(position)) {
            return false;
        }
        mixer(level, pos).setFader(fader, position);
        return true;
    }

    /** How much fader {@code fader} of the equalizer at {@code pos} lifts its bands (dB, lowers if negative); NaN for none. */
    public static float equalizerGain(Level level, BlockPos pos, int fader) {
        return fader >= 0 && fader < EQUALIZER_FADERS && level.isLoaded(pos)
                && level.getBlockEntity(pos) instanceof EqualizerBlock.Entity equalizer ? equalizer.gain(fader) : Float.NaN;
    }

    /**
     * Sets fader {@code fader} of the equalizer at {@code pos} to {@code gain} dB, to a half and within
     * {@link #MAX_GAIN}, every listener hearing it at once. Whether it has that fader.
     */
    public static boolean setEqualizerGain(Level level, BlockPos pos, int fader, float gain) {
        if (level.isClientSide() || Float.isNaN(equalizerGain(level, pos, fader)) || !Float.isFinite(gain)) {
            return false;
        }
        ((EqualizerBlock.Entity) level.getBlockEntity(pos)).set(fader, gain);
        return true;
    }

    @Nullable
    private static LineMixerBlock.Entity mixer(Level level, BlockPos pos) {
        if (!level.isLoaded(pos) || !(level.getBlockState(pos).getBlock() instanceof LineMixerBlock)) {
            return null;
        }
        BlockPos root = LineMixerBlock.root(pos, level.getBlockState(pos));
        return level.isLoaded(root) && level.getBlockEntity(root) instanceof LineMixerBlock.Entity mixer ? mixer : null;
    }
}
