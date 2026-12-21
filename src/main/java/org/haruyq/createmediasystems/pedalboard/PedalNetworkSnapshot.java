package org.haruyq.createmediasystems.pedalboard;

import io.netty.buffer.ByteBuf;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

/**
 * Immutable synced snapshot of all external cables, waiting floor shield plugs, and active player instrument links
 * in one dimension, plus the shared signal-graph resolver used by both server and client audio.
 */
public record PedalNetworkSnapshot(
        List<WorldCable> cables,
        List<WaitingCable> waiting,
        List<InstrumentLink> instruments) {

    public static final PedalNetworkSnapshot EMPTY = new PedalNetworkSnapshot(List.of(), List.of(), List.of());
    private static final int MAX_CHAIN_HOPS = 64;

    private static final StreamCodec<ByteBuf, Vec3> VEC3_CODEC = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Vec3::x,
            ByteBufCodecs.DOUBLE, Vec3::y,
            ByteBufCodecs.DOUBLE, Vec3::z,
            Vec3::new);

    private static final StreamCodec<ByteBuf, LiveOutputTracker.Output> OUTPUT_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, LiveOutputTracker.Output::pos,
            VEC3_CODEC, LiveOutputTracker.Output::origin,
            ByteBufCodecs.optional(VEC3_CODEC), LiveOutputTracker.Output::aim,
            Streams.Channel.CODEC, LiveOutputTracker.Output::channel,
            ByteBufCodecs.FLOAT, LiveOutputTracker.Output::volume,
            LiveOutputTracker.Output::new);

    /** A physical cable connecting two jacks across blocks in the world. */
    public record WorldCable(int id, PedalCableItem.Kind kind, CableColor color, JackAddress from, JackAddress to) {
        public static final StreamCodec<ByteBuf, WorldCable> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WorldCable::id,
                ByteBufCodecs.idMapper(i -> PedalCableItem.Kind.values()[Math.clamp(i, 0, PedalCableItem.Kind.values().length - 1)], Enum::ordinal),
                WorldCable::kind,
                CableColor.STREAM_CODEC, WorldCable::color,
                JackAddress.STREAM_CODEC, WorldCable::from,
                JackAddress.STREAM_CODEC, WorldCable::to,
                WorldCable::new);

        public boolean touches(JackAddress jack) {
            return from.equals(jack) || to.equals(jack);
        }

        public boolean touchesBlock(BlockPos pos) {
            return from.pos().equals(pos) || to.pos().equals(pos);
        }

        public boolean touchesUnit(BlockPos boardRoot, int unitId) {
            return (from.pos().equals(boardRoot) && from.unitId() == unitId)
                    || (to.pos().equals(boardRoot) && to.unitId() == unitId);
        }

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Id", id);
            tag.putInt("Kind", kind.ordinal());
            tag.putInt("Color", color.ordinal());
            tag.put("From", from.save());
            tag.put("To", to.save());
            return tag;
        }

        public static WorldCable load(CompoundTag tag) {
            int kindIdx = Math.clamp(tag.getInt("Kind"), 0, PedalCableItem.Kind.values().length - 1);
            int colorIdx = Math.clamp(tag.getInt("Color"), 0, CableColor.values().length - 1);
            return new WorldCable(
                    tag.getInt("Id"),
                    PedalCableItem.Kind.values()[kindIdx],
                    CableColor.values()[colorIdx],
                    JackAddress.load(tag.getCompound("From")),
                    JackAddress.load(tag.getCompound("To")));
        }
    }

    /** A shield cable plugged into an AUDIO_IN jack with its loose 1/4" plug resting on the floor, ready to grab. */
    public record WaitingCable(int id, CableColor color, JackAddress anchor, Vec3 restPos) {
        public static final StreamCodec<ByteBuf, WaitingCable> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WaitingCable::id,
                CableColor.STREAM_CODEC, WaitingCable::color,
                JackAddress.STREAM_CODEC, WaitingCable::anchor,
                VEC3_CODEC, WaitingCable::restPos,
                WaitingCable::new);

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.putInt("Id", id);
            tag.putInt("Color", color.ordinal());
            tag.put("Anchor", anchor.save());
            tag.putDouble("X", restPos.x);
            tag.putDouble("Y", restPos.y);
            tag.putDouble("Z", restPos.z);
            return tag;
        }

        public static WaitingCable load(CompoundTag tag) {
            int colorIdx = Math.clamp(tag.getInt("Color"), 0, CableColor.values().length - 1);
            return new WaitingCable(
                    tag.getInt("Id"),
                    CableColor.values()[colorIdx],
                    JackAddress.load(tag.getCompound("Anchor")),
                    new Vec3(tag.getDouble("X"), tag.getDouble("Y"), tag.getDouble("Z")));
        }
    }

    /** A live shield connection from a player's held instrument to an AUDIO_IN jack. */
    public record InstrumentLink(UUID playerId, CableColor color, JackAddress target, Vec3 fallbackRestPos,
                                 List<LiveOutputTracker.Output> directOutputs) {
        public static final StreamCodec<ByteBuf, InstrumentLink> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, InstrumentLink::playerId,
                CableColor.STREAM_CODEC, InstrumentLink::color,
                JackAddress.STREAM_CODEC, InstrumentLink::target,
                VEC3_CODEC, InstrumentLink::fallbackRestPos,
                OUTPUT_CODEC.apply(ByteBufCodecs.list(32)), InstrumentLink::directOutputs,
                InstrumentLink::new);

        public InstrumentLink {
            directOutputs = List.copyOf(directOutputs);
        }
    }

    /** Result of tracing a player's signal graph from their guitar/keytar shield through pedals to speakers. */
    public record ResolvedRig(
            boolean connected,
            List<PedalChainDsp.Node> chain,
            List<LiveOutputTracker.Output> outputs,
            boolean powerBroken,
            List<JackAddress> activeTuners) {
        public static final ResolvedRig DISCONNECTED = new ResolvedRig(false, List.of(), List.of(), false, List.of());

        public boolean audibleElectrically() {
            return connected && !powerBroken && !outputs.isEmpty();
        }
    }

    public static final StreamCodec<ByteBuf, PedalNetworkSnapshot> STREAM_CODEC = StreamCodec.composite(
            WorldCable.STREAM_CODEC.apply(ByteBufCodecs.list(512)), PedalNetworkSnapshot::cables,
            WaitingCable.STREAM_CODEC.apply(ByteBufCodecs.list(256)), PedalNetworkSnapshot::waiting,
            InstrumentLink.STREAM_CODEC.apply(ByteBufCodecs.list(128)), PedalNetworkSnapshot::instruments,
            PedalNetworkSnapshot::new);

    public PedalNetworkSnapshot {
        cables = List.copyOf(cables);
        waiting = List.copyOf(waiting);
        instruments = List.copyOf(instruments);
    }

    @Nullable
    public InstrumentLink instrumentOf(UUID playerId) {
        for (InstrumentLink link : instruments) {
            if (link.playerId().equals(playerId)) return link;
        }
        return null;
    }

    public boolean isJackOccupiedExternally(JackAddress jack) {
        for (WorldCable c : cables) if (c.touches(jack)) return true;
        for (WaitingCable w : waiting) if (w.anchor().equals(jack)) return true;
        for (InstrumentLink i : instruments) if (i.target().equals(jack)) return true;
        return false;
    }

    /** Finds an external DC power feed supplying {@code dcInJack} from any Power Supply. */
    public boolean hasExternalDcPower(Level level, JackAddress dcInJack) {
        for (WorldCable c : cables) {
            if (c.kind() != PedalCableItem.Kind.DC) continue;
            JackAddress other = null;
            if (c.to().equals(dcInJack)) other = c.from();
            else if (c.from().equals(dcInJack)) other = c.to();
            if (other == null) continue;
            if (isPowerSupplyJack(level, other)) return true;
        }
        return false;
    }

    private static boolean isPowerSupplyJack(Level level, JackAddress jack) {
        if (!level.isLoaded(jack.pos())) return false;
        if (jack.isBoard()) {
            if (level.getBlockEntity(jack.pos()) instanceof PedalboardBlockEntity board) {
                var u = board.pedal(jack.unitId());
                if (u != null) {
                    PedalSpec spec = PedalRegistry.get(u.state().pedalId());
                    return spec != null && spec.category == PedalSpec.Category.POWER_SUPPLY;
                }
            }
            return false;
        }
        if (level.getBlockEntity(jack.pos()) instanceof PedalBlockEntity be) {
            PedalSpec spec = be.spec();
            return spec != null && spec.category == PedalSpec.Category.POWER_SUPPLY;
        }
        return false;
    }

    /**
     * Traces the complete signal chain from a player's connected shield cable through any number of
     * pedalboards, floor pedals, and junction boxes to the terminal audio outputs.
     */
    public ResolvedRig resolveForPlayer(Level level, UUID playerId) {
        InstrumentLink link = instrumentOf(playerId);
        if (link == null) return ResolvedRig.DISCONNECTED;
        return resolveFrom(level, link.target(), link.directOutputs());
    }

    public ResolvedRig resolveFrom(Level level, JackAddress entry, List<LiveOutputTracker.Output> directOutputs) {
        List<PedalChainDsp.Node> chain = new ArrayList<>();
        List<LiveOutputTracker.Output> outputs = new ArrayList<>();
        List<JackAddress> tuners = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        boolean powerBroken = false;

        JackAddress current = entry;
        for (int hop = 0; hop < MAX_CHAIN_HOPS && current != null; hop++) {
            String visitKey = current.pos().asLong() + ":" + current.unitId() + ":" + current.jackName();
            if (!visited.add(visitKey)) break;
            if (!level.isLoaded(current.pos())) break;

            // Terminal output block: SpeakerBlock
            if (current.isSpeaker() && level.getBlockEntity(current.pos()) instanceof SpeakerBlock.Entity speaker) {
                BlockState state = speaker.getBlockState();
                if (state.getBlock() instanceof SpeakerBlock block) {
                    addUniqueOutput(outputs, new LiveOutputTracker.Output(
                            current.pos(),
                            block.mouth(current.pos(), state),
                            Optional.of(block.aim(state)),
                            speaker.channel(),
                            speaker.volume()));
                }
                break;
            }

            // Terminal output block: LineMixerBlock (resolve linked speakers immediately + merge synced outputs!)
            if (current.mixerChannelIndex() >= 0 && level.getBlockEntity(current.pos()) instanceof LineMixerBlock.Entity) {
                for (var out : directOutputs) addUniqueOutput(outputs, out);
                for (var out : resolveMixerOutputs(level, current.pos(), current.mixerChannelIndex())) {
                    addUniqueOutput(outputs, out);
                }
                break;
            }

            // Mounted pedal inside a PedalboardBlockEntity
            if (current.isBoard()) {
                if (!(level.getBlockEntity(current.pos()) instanceof PedalboardBlockEntity board)) break;
                MountedPedal unit = board.pedal(current.unitId());
                if (unit == null) break;
                PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
                if (spec == null) break;

                boolean powered = board.isUnitPowered(unit.unitId())
                        || (!spec.requiresPower)
                        || hasExternalDcPower(level, JackAddress.board(current.pos(), unit.unitId(), "dc"));
                if (spec.id.equals(PedalRegistry.TUNER_ID) && powered) {
                    tuners.add(current);
                }
                chain.add(new PedalChainDsp.Node(
                        "b:" + current.pos().asLong() + ":" + unit.unitId(),
                        unit.state(),
                        powered));
                if (spec.requiresPower && !powered) {
                    powerBroken = true;
                    break;
                }

                String outJack = resolveOutJack(spec, current.jackName());
                if (outJack == null) break;
                JackAddress next = followBoardOrWorldAudio(board, current.pos(), unit.unitId(), outJack);
                if (next == null) {
                    // Terminal end of chain: check if speakers/mixers are listening to this board via LiveSource!
                    for (var out : board.liveOutputs()) addUniqueOutput(outputs, out);
                    break;
                }
                // If outgoing cable points straight to a mixer, combine synced liveOutputs + direct loaded speaker scan!
                if (next.mixerChannelIndex() >= 0) {
                    for (var out : board.liveOutputs()) addUniqueOutput(outputs, out);
                    for (var out : resolveMixerOutputs(level, next.pos(), next.mixerChannelIndex())) {
                        addUniqueOutput(outputs, out);
                    }
                    break;
                }
                if (next.isSpeaker()) {
                    for (var out : board.liveOutputs()) addUniqueOutput(outputs, out);
                }
                current = next;
                continue;
            }

            // Floor 1.0x PedalBlockEntity (always powered standalone!)
            if (level.getBlockEntity(current.pos()) instanceof PedalBlockEntity pedal) {
                PedalSpec spec = pedal.spec();
                if (spec == null) break;
                if (spec.id.equals(PedalRegistry.TUNER_ID)) {
                    tuners.add(current);
                }
                chain.add(new PedalChainDsp.Node("f:" + current.pos().asLong(), pedal.pedalState(), true));

                String outJack = resolveOutJack(spec, current.jackName());
                if (outJack == null) break;
                JackAddress outAddr = JackAddress.floor(current.pos(), outJack);
                JackAddress next = findOutgoingWorldAudio(outAddr);
                if (next == null) {
                    for (var out : pedal.liveOutputs()) addUniqueOutput(outputs, out);
                    break;
                }
                if (next.mixerChannelIndex() >= 0) {
                    for (var out : pedal.liveOutputs()) addUniqueOutput(outputs, out);
                    for (var out : resolveMixerOutputs(level, next.pos(), next.mixerChannelIndex())) {
                        addUniqueOutput(outputs, out);
                    }
                    break;
                }
                if (next.isSpeaker()) {
                    for (var out : pedal.liveOutputs()) addUniqueOutput(outputs, out);
                }
                current = next;
                continue;
            }
            break;
        }
        return new ResolvedRig(true, chain, outputs, powerBroken, tuners);
    }

    private static void addUniqueOutput(List<LiveOutputTracker.Output> list, LiveOutputTracker.Output candidate) {
        for (var existing : list) {
            if (existing.pos().equals(candidate.pos())) return;
        }
        list.add(candidate);
    }

    /** Instant client/server fallback resolving speakers linked to a LineMixer row without waiting for relay ticks. */
    private static List<LiveOutputTracker.Output> resolveMixerOutputs(Level level, BlockPos mixerPos, int ch) {
        if (!level.isLoaded(mixerPos) || !(level.getBlockEntity(mixerPos) instanceof LineMixerBlock.Entity mixer)) {
            return List.of();
        }
        if (ch < 0 || ch >= mixer.channels()) return List.of();
        var row = mixer.row();
        if (row.isEmpty()) return List.of();
        float gain = LineMixerBlock.gain(mixer.fader(ch)) * LineMixerBlock.gain(row.getLast().fader(LineMixerBlock.MASTER));
        if (gain <= 0f) return List.of();
        Set<BlockPos> mixerPositions = new HashSet<>();
        for (var unit : row) mixerPositions.add(unit.getBlockPos());

        List<LiveOutputTracker.Output> found = new ArrayList<>();
        int radius = 32;
        for (int cx = (mixerPos.getX() - radius) >> 4; cx <= (mixerPos.getX() + radius) >> 4; cx++) {
            for (int cz = (mixerPos.getZ() - radius) >> 4; cz <= (mixerPos.getZ() + radius) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) continue;
                var chunk = level.getChunk(cx, cz);
                for (var be : chunk.getBlockEntities().values()) {
                    if (be instanceof SpeakerBlock.Entity speaker
                            && speaker.source().map(mixerPositions::contains).orElse(false)) {
                        BlockState state = speaker.getBlockState();
                        if (state.getBlock() instanceof SpeakerBlock block) {
                            found.add(new LiveOutputTracker.Output(
                                    speaker.getBlockPos(),
                                    block.mouth(speaker.getBlockPos(), state),
                                    Optional.of(block.aim(state)),
                                    speaker.channel(),
                                    speaker.volume() * gain));
                        }
                    }
                }
            }
        }
        return found;
    }

    @Nullable
    private static String resolveOutJack(PedalSpec spec, String inJackName) {
        for (var route : spec.internalRoutes) {
            if (route.inJack().equals(inJackName)) return route.outJack();
        }
        PedalSpec.JackSpec out = spec.firstJack(PedalSpec.JackKind.AUDIO_OUT);
        return out == null ? null : out.name();
    }

    @Nullable
    private JackAddress followBoardOrWorldAudio(PedalboardBlockEntity board, BlockPos boardPos, int unitId, String outJack) {
        // 1. Check board-internal patch cables first.
        for (BoardCable cable : board.cables()) {
            if (cable.kind() != CableKind.PATCH) continue;
            if (cable.fromUnit() == unitId && cable.fromJack().equals(outJack)) {
                return JackAddress.board(boardPos, cable.toUnit(), cable.toJack());
            }
            if (cable.toUnit() == unitId && cable.toJack().equals(outJack)) {
                return JackAddress.board(boardPos, cable.fromUnit(), cable.fromJack());
            }
        }
        // 2. Otherwise check external world cables leaving this board jack.
        return findOutgoingWorldAudio(JackAddress.board(boardPos, unitId, outJack));
    }

    @Nullable
    private JackAddress findOutgoingWorldAudio(JackAddress outJack) {
        for (WorldCable c : cables) {
            if (c.kind() == PedalCableItem.Kind.DC) continue;
            if (c.from().equals(outJack)) return c.to();
            if (c.to().equals(outJack)) return c.from();
        }
        return null;
    }
}
