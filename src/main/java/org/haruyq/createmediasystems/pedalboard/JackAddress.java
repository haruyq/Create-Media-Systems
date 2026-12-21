package org.haruyq.createmediasystems.pedalboard;

import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.amp.AmpBlockEntity;
import org.haruyq.createmediasystems.amp.AmpSpec;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.jetbrains.annotations.Nullable;

/**
 * Globally addresses any audio or DC jack in a level:
 * - {@code unitId >= 0}: a mounted unit inside a {@link PedalboardBlockEntity} at root {@code pos}
 * - {@code unitId == -1}: a floor {@link PedalBlockEntity}, a {@link LineMixerBlock.Entity} channel ("ch_N"),
 *   or a {@link SpeakerBlock.Entity} ("speaker_in")
 */
public record JackAddress(BlockPos pos, int unitId, String jackName) {
    public static final int FLOOR_UNIT = -1;
    public static final String SPEAKER_IN = "speaker_in";
    public static final String MIXER_CH_PREFIX = "ch_";

    public static final StreamCodec<ByteBuf, JackAddress> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, JackAddress::pos,
            ByteBufCodecs.VAR_INT, JackAddress::unitId,
            ByteBufCodecs.STRING_UTF8, JackAddress::jackName,
            JackAddress::new);

    public JackAddress {
        pos = pos.immutable();
    }

    public static JackAddress floor(BlockPos pos, String jackName) {
        return new JackAddress(pos, FLOOR_UNIT, jackName);
    }

    public static JackAddress board(BlockPos boardRoot, int unitId, String jackName) {
        return new JackAddress(boardRoot, unitId, jackName);
    }

    public static JackAddress mixerChannel(BlockPos mixerRoot, int channel) {
        return new JackAddress(mixerRoot, FLOOR_UNIT, MIXER_CH_PREFIX + channel);
    }

    public static JackAddress speaker(BlockPos speakerPos) {
        return new JackAddress(speakerPos, FLOOR_UNIT, SPEAKER_IN);
    }

    public boolean isBoard() {
        return unitId >= 0;
    }

    public boolean isSpeaker() {
        return unitId == FLOOR_UNIT && SPEAKER_IN.equals(jackName);
    }

    public int mixerChannelIndex() {
        if (unitId != FLOOR_UNIT || !jackName.startsWith(MIXER_CH_PREFIX)) return -1;
        try {
            return Integer.parseInt(jackName.substring(MIXER_CH_PREFIX.length()));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    @Nullable
    public PedalSpec.JackKind resolveKind(Level level) {
        if (!level.isLoaded(pos)) return null;
        if (isBoard()) {
            if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                var unit = board.pedal(unitId);
                if (unit == null) return null;
                PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
                return jack == null ? null : jack.kind();
            }
            return null;
        }
        var be = level.getBlockEntity(pos);
        if (be instanceof PedalBlockEntity pedal) {
            PedalSpec spec = pedal.spec();
            PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
            return jack == null ? null : jack.kind();
        }
        if (be instanceof AmpBlockEntity amp) {
            AmpSpec spec = amp.spec();
            PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
            return jack == null ? null : jack.kind();
        }
        if (be instanceof LineMixerBlock.Entity mixer) {
            int ch = mixerChannelIndex();
            return ch >= 0 && ch < mixer.channels() ? PedalSpec.JackKind.AUDIO_IN : null;
        }
        if (be instanceof SpeakerBlock.Entity && isSpeaker()) {
            return PedalSpec.JackKind.AUDIO_IN;
        }
        return null;
    }

    @Nullable
    public Vec3 worldPosition(Level level) {
        if (!level.isLoaded(pos)) return null;
        if (isBoard()) {
            if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                var unit = board.pedal(unitId);
                if (unit == null) return null;
                PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
                if (jack == null) return null;
                return BoardGeometry.mountedJackWorld(pos, board.facing(), board.size(), board.finish(),
                        board.pedals(), unit, jack);
            }
            return null;
        }
        var be = level.getBlockEntity(pos);
        if (be instanceof PedalBlockEntity pedal) {
            PedalSpec spec = pedal.spec();
            PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
            if (jack == null) return null;
            Direction front = pedal.getBlockState().getValue(PedalBlock.FACING);
            return PedalSpec.floorWorldPoint(pos, front, jack.position());
        }
        if (be instanceof AmpBlockEntity amp) {
            AmpSpec spec = amp.spec();
            PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
            if (jack == null) return null;
            return AmpSpec.worldPoint(pos, amp.facing(), jack.position());
        }
        if (be instanceof LineMixerBlock.Entity mixer) {
            int ch = mixerChannelIndex();
            if (ch < 0 || ch >= mixer.channels()) return null;
            boolean ext = mixer.extension();
            float across = (ext ? 2f : 1f) + 4f * ch + 1.5f;
            BlockState state = mixer.getBlockState();
            return Vec3.atLowerCornerOf(pos).add(LineMixerBlock.place(state.getValue(LineMixerBlock.FACING), across, 2.2f, 0.3f));
        }
        if (be instanceof SpeakerBlock.Entity speaker && isSpeaker()) {
            Direction front = speaker.getBlockState().getValue(SpeakerBlock.FACING);
            return pos.getCenter().add(Vec3.atLowerCornerOf(front.getOpposite().getNormal()).scale(0.5));
        }
        return null;
    }

    public Vec3 worldDirection(Level level) {
        if (!level.isLoaded(pos)) return new Vec3(0, 1, 0);
        if (isBoard()) {
            if (level.getBlockEntity(pos) instanceof PedalboardBlockEntity board) {
                var unit = board.pedal(unitId);
                if (unit != null) {
                    PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                    PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
                    if (jack != null) {
                        return BoardGeometry.mountedJackWorldDir(pos, board.facing(), board.size(), board.finish(),
                                board.pedals(), unit, jack);
                    }
                }
            }
        } else {
            var be = level.getBlockEntity(pos);
            if (be instanceof PedalBlockEntity pedal) {
                PedalSpec spec = pedal.spec();
                PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
                if (jack != null) {
                    return PedalSpec.floorWorldDir(pedal.getBlockState().getValue(PedalBlock.FACING), jack.direction());
                }
            } else if (be instanceof AmpBlockEntity amp) {
                AmpSpec spec = amp.spec();
                PedalSpec.JackSpec jack = spec == null ? null : spec.jack(jackName);
                if (jack != null) {
                    return AmpSpec.worldDir(amp.facing(), jack.direction());
                }
            } else if (be instanceof LineMixerBlock.Entity mixer) {
                Direction back = mixer.getBlockState().getValue(LineMixerBlock.FACING).getOpposite();
                return Vec3.atLowerCornerOf(back.getNormal());
            } else if (be instanceof SpeakerBlock.Entity speaker) {
                Direction back = speaker.getBlockState().getValue(SpeakerBlock.FACING).getOpposite();
                return Vec3.atLowerCornerOf(back.getNormal());
            }
        }
        return new Vec3(0, 1, 0);
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putLong("Pos", pos.asLong());
        tag.putInt("Unit", unitId);
        tag.putString("Jack", jackName);
        return tag;
    }

    public static JackAddress load(CompoundTag tag) {
        return new JackAddress(BlockPos.of(tag.getLong("Pos")), tag.getInt("Unit"), tag.getString("Jack"));
    }
}
