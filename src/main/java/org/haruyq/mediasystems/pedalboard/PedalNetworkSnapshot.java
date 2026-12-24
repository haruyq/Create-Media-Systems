package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsLists;

import org.haruyq.mediasystems.platform.MsMath;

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
import org.haruyq.mediasystems.amp.AmpBlockEntity;
import org.haruyq.mediasystems.amp.AmpSpec;
import org.haruyq.mediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.mediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.mediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.mediasystems.stream.Streams;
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
                ByteBufCodecs.idMapper(i -> PedalCableItem.Kind.values()[MsMath.clamp(i, 0, PedalCableItem.Kind.values().length - 1)], Enum::ordinal),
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
            color.saveNbt(tag, "Color");
            tag.put("From", from.save());
            tag.put("To", to.save());
            return tag;
        }

        public static WorldCable load(CompoundTag tag) {
            int kindIdx = MsMath.clamp(tag.getInt("Kind"), 0, PedalCableItem.Kind.values().length - 1);
            return new WorldCable(
                    tag.getInt("Id"),
                    PedalCableItem.Kind.values()[kindIdx],
                    CableColor.loadNbt(tag, "Color"),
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
            color.saveNbt(tag, "Color");
            tag.put("Anchor", anchor.save());
            tag.putDouble("X", restPos.x);
            tag.putDouble("Y", restPos.y);
            tag.putDouble("Z", restPos.z);
            return tag;
        }

        public static WaitingCable load(CompoundTag tag) {
            return new WaitingCable(
                    tag.getInt("Id"),
                    CableColor.loadNbt(tag, "Color"),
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

    /** Result of tracing a player's signal graph from their guitar/keytar shield through pedals, NAM amps, FX loops, and cabinets/speakers. */
    public record ResolvedRig(
            boolean connected,
            List<PedalChainDsp.Node> chain,
            List<PedalChainDsp.RigStage> stages,
            List<LiveOutputTracker.Output> outputs,
            boolean powerBroken,
            List<JackAddress> activeTuners) {
        public static final ResolvedRig DISCONNECTED = new ResolvedRig(false, List.of(), List.of(), List.of(), false, List.of());

        /** Backwards-compatible constructor for pedal-only test rigs. */
        public ResolvedRig(boolean connected, List<PedalChainDsp.Node> chain,
                           List<LiveOutputTracker.Output> outputs, boolean powerBroken, List<JackAddress> activeTuners) {
            this(connected, chain,
                    chain.stream().map(n -> (PedalChainDsp.RigStage) new PedalChainDsp.PedalStageSpec(n.key(), n.state(), n.powered())).toList(),
                    outputs, powerBroken, activeTuners);
        }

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
        return hasExternalDcPower(level, dcInJack.pos(), dcInJack.unitId(), dcInJack.jackName());
    }

    /** Zero-allocation overload for render-thread DC power checks without constructing a {@link JackAddress}. */
    public boolean hasExternalDcPower(Level level, BlockPos pos, int unitId, String jackName) {
        if (cables.isEmpty()) return false;
        for (WorldCable c : cables) {
            if (c.kind() != PedalCableItem.Kind.DC) continue;
            JackAddress other = null;
            if (matchesJack(c.to(), pos, unitId, jackName)) other = c.from();
            else if (matchesJack(c.from(), pos, unitId, jackName)) other = c.to();
            if (other == null) continue;
            if (isPowerSupplyJack(level, other)) return true;
        }
        return false;
    }

    private static boolean matchesJack(JackAddress addr, BlockPos pos, int unitId, String jackName) {
        return addr.unitId() == unitId && addr.pos().equals(pos) && addr.jackName().equals(jackName);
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
        List<PedalChainDsp.RigStage> stages = new ArrayList<>();
        List<LiveOutputTracker.Output> outputs = new ArrayList<>();
        List<JackAddress> tuners = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        boolean[] powerBroken = {false};

        traceSignal(level, entry, directOutputs, null, chain, stages, outputs, tuners, visited, powerBroken, 0);
        return new ResolvedRig(true, chain, stages, outputs, powerBroken[0], tuners);
    }

    /**
     * Traces an audio signal forward from {@code entry}. When {@code stopAtReturn} is non-null, stops and returns
     * {@code true} if the chain returns cleanly into that amp's {@code fx_return} jack (serial FX loop!).
     */
    private boolean traceSignal(Level level, JackAddress entry, List<LiveOutputTracker.Output> directOutputs,
                                @Nullable JackAddress stopAtReturn,
                                List<PedalChainDsp.Node> chain, List<PedalChainDsp.RigStage> stages,
                                List<LiveOutputTracker.Output> outputs, List<JackAddress> tuners,
                                Set<String> visited, boolean[] powerBroken, int depth) {
        if (depth > 8) return false;
        JackAddress current = entry;
        for (int hop = 0; hop < MAX_CHAIN_HOPS && current != null; hop++) {
            if (stopAtReturn != null && current.equals(stopAtReturn)) {
                return true;
            }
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

            // Guitar Amplifier (Combo / Head) or 4x12 Cabinet!
            if (!current.isBoard() && level.getBlockEntity(current.pos()) instanceof AmpBlockEntity amp) {
                AmpSpec spec = amp.spec();
                if (spec == null) break;
                if (spec.isAmplifier()) {
                    String keyPrefix = "amp:" + current.pos().asLong();
                    boolean enteredReturn = "fx_return".equals(current.jackName());
                    if (!enteredReturn) {
                        stages.add(new PedalChainDsp.AmpPreampSpec(keyPrefix + ":pre", amp.ampState(), current.jackName()));
                        // Check real Serial FX Loop: fx_send -> external pedals -> fx_return!
                        JackAddress sendAddr = JackAddress.floor(current.pos(), "fx_send");
                        JackAddress sendTarget = findOutgoingWorldAudio(sendAddr);
                        if (sendTarget != null) {
                            JackAddress returnAddr = JackAddress.floor(current.pos(), "fx_return");
                            boolean loopedBack = traceSignal(level, sendTarget, List.of(), returnAddr,
                                    chain, stages, outputs, tuners, visited, powerBroken, depth + 1);
                            if (powerBroken[0] || !loopedBack) {
                                // Either a pedal in the FX loop lost DC power, or fx_send went out to another amp/mixer directly!
                                break;
                            }
                        }
                    }
                    // Power Amp stage (Presence, Resonance, Rectifier Sag, JC-120 Stereo Chorus, Twin Reverb Spring & Tremolo, Standby)
                    stages.add(new PedalChainDsp.AmpPowerSpec(keyPrefix + ":pwr", amp.ampState(), current.jackName()));

                    // Resolve Speaker Outputs (Combo built-in speaker + any external 4x12 Cabinets via Speaker Cable)
                    boolean cabIrAdded = false;
                    if (spec.formFactor == AmpSpec.FormFactor.COMBO) {
                        stages.add(new PedalChainDsp.CabinetIrSpec(keyPrefix + ":cab", amp.ampState()));
                        cabIrAdded = true;
                        LiveOutputTracker.Output selfOut = amp.selfSpeakerOutput();
                        if (selfOut != null) addUniqueOutput(outputs, selfOut);
                    }

                    // Follow all outgoing SPEAKER_OUT jacks (speaker_out, speaker_out_2, ext_speaker) -> 4x12 Cabinets (and daisy-chained thru cabs!)
                    for (var jack : spec.jacks) {
                        if (jack.kind() != PedalSpec.JackKind.SPEAKER_OUT) continue;
                        JackAddress speakerTarget = findOutgoingSpeakerCable(JackAddress.floor(current.pos(), jack.name()));
                        if (speakerTarget != null) {
                            cabIrAdded = collectConnectedCabinets(level, speakerTarget, stages, outputs, visited, cabIrAdded);
                        }
                    }

                    // Follow optional LINE OUT to LineMixer / SpeakerBlock / downstream pedals
                    JackAddress lineOutTarget = findOutgoingWorldAudio(JackAddress.floor(current.pos(), "line_out"));
                    if (lineOutTarget != null) {
                        traceSignal(level, lineOutTarget, amp.liveOutputs(), null,
                                chain, stages, outputs, tuners, visited, powerBroken, depth + 1);
                    } else if (!amp.liveOutputs().isEmpty()) {
                        for (var out : amp.liveOutputs()) addUniqueOutput(outputs, out);
                    }
                    break;
                } else {
                    // Direct entry into a Cabinet (e.g., daisy-chain)
                    collectConnectedCabinets(level, current, stages, outputs, visited, false);
                    break;
                }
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
                String nodeKey = "b:" + current.pos().asLong() + ":" + unit.unitId();
                chain.add(new PedalChainDsp.Node(nodeKey, unit.state(), powered));
                stages.add(new PedalChainDsp.PedalStageSpec(nodeKey, unit.state(), powered));
                if (spec.requiresPower && !powered) {
                    powerBroken[0] = true;
                    break;
                }

                String outJack = resolveOutJack(spec, current.jackName());
                if (outJack == null) break;
                JackAddress next = followBoardOrWorldAudio(board, current.pos(), unit.unitId(), outJack);
                if (next == null) {
                    if (stopAtReturn == null) {
                        for (var out : board.liveOutputs()) addUniqueOutput(outputs, out);
                    }
                    break;
                }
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
                String nodeKey = "f:" + current.pos().asLong();
                chain.add(new PedalChainDsp.Node(nodeKey, pedal.pedalState(), true));
                stages.add(new PedalChainDsp.PedalStageSpec(nodeKey, pedal.pedalState(), true));

                String outJack = resolveOutJack(spec, current.jackName());
                if (outJack == null) break;
                JackAddress outAddr = JackAddress.floor(current.pos(), outJack);
                JackAddress next = findOutgoingWorldAudio(outAddr);
                if (next == null) {
                    if (stopAtReturn == null) {
                        for (var out : pedal.liveOutputs()) addUniqueOutput(outputs, out);
                    }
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
        return false;
    }

    /** Follows a Speaker Cable chain through 1 or more 4x12 Cabinets (supporting Full Stack THRU daisy-chaining!). */
    private boolean collectConnectedCabinets(Level level, JackAddress startCabJack,
                                             List<PedalChainDsp.RigStage> stages,
                                             List<LiveOutputTracker.Output> outputs,
                                             Set<String> visited, boolean cabIrAlreadyAdded) {
        JackAddress cur = startCabJack;
        boolean irAdded = cabIrAlreadyAdded;
        for (int hops = 0; hops < 8 && cur != null; hops++) {
            String key = "spk:" + cur.pos().asLong() + ":" + cur.jackName();
            if (!visited.add(key) || !level.isLoaded(cur.pos())) break;
            if (!(level.getBlockEntity(cur.pos()) instanceof AmpBlockEntity cab)) break;
            AmpSpec spec = cab.spec();
            if (spec == null || spec.formFactor != AmpSpec.FormFactor.CABINET) break;

            if (!irAdded) {
                stages.add(new PedalChainDsp.CabinetIrSpec("cab:" + cur.pos().asLong(), cab.ampState()));
                irAdded = true;
            }
            LiveOutputTracker.Output selfOut = cab.selfSpeakerOutput();
            if (selfOut != null) addUniqueOutput(outputs, selfOut);

            // Follow optional THRU speaker out to a second stacked 4x12 cabinet!
            cur = findOutgoingSpeakerCable(JackAddress.floor(cur.pos(), "thru"));
        }
        return irAdded;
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
        float gain = LineMixerBlock.gain(mixer.fader(ch)) * LineMixerBlock.gain(MsLists.last(row).fader(LineMixerBlock.MASTER));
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
            if (c.kind() == PedalCableItem.Kind.DC || c.kind() == PedalCableItem.Kind.SPEAKER) continue;
            if (c.from().equals(outJack)) return c.to();
            if (c.to().equals(outJack)) return c.from();
        }
        return null;
    }

    @Nullable
    private JackAddress findOutgoingSpeakerCable(JackAddress speakerOutJack) {
        for (WorldCable c : cables) {
            if (c.kind() != PedalCableItem.Kind.SPEAKER) continue;
            if (c.from().equals(speakerOutJack)) return c.to();
            if (c.to().equals(speakerOutJack)) return c.from();
        }
        return null;
    }
}
