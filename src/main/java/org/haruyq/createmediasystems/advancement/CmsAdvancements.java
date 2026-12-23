package org.haruyq.createmediasystems.advancement;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.haruyq.createmediasystems.SableCompat;
import org.haruyq.createmediasystems.amp.AmpRegistry;
import org.haruyq.createmediasystems.amp.AmpSpec;
import org.haruyq.createmediasystems.amp.AmpState;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.blocks.broadcast.BroadcastTowerBlock;
import org.haruyq.createmediasystems.blocks.component.m700.Cable;
import org.haruyq.createmediasystems.blocks.component.m700.HifiStackBlock;
import org.haruyq.createmediasystems.blocks.component.m700.Unit;
import org.haruyq.createmediasystems.blocks.radio.RadioFeature;
import org.haruyq.createmediasystems.blocks.radio.RadioTransmitterBlock;
import org.haruyq.createmediasystems.items.instrument.InstrumentItem;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments;
import org.haruyq.createmediasystems.lighting.LightingConsoleBlock;
import org.haruyq.createmediasystems.lighting.LightingSettings;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkData;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot;
import org.haruyq.createmediasystems.pedalboard.PedalRegistry;
import org.haruyq.createmediasystems.pedalboard.PedalSpec;
import org.haruyq.createmediasystems.pedalboard.PedalboardBlockEntity;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents;
import org.haruyq.createmediasystems.pedalboard.dsp.PedalChainDsp;
import org.haruyq.createmediasystems.stream.Link;
import org.haruyq.createmediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;

/** Central entry point for awarding Create: Media Systems advancements on the server. */
public final class CmsAdvancements {
    public static final int SKYTREE_MIN_REACH = 1000;
    public static final int PEDALBOARD_CROWDED_COUNT = 8;

    private CmsAdvancements() {
    }

    public static void award(@Nullable Player player, CmsEvent event) {
        if (player instanceof ServerPlayer serverPlayer && !serverPlayer.isRemoved()) {
            AdvancementFeature.CMS_EVENT.get().trigger(serverPlayer, event);
        }
    }

    public static void awardInstrument(@Nullable Player player, CmsEvent instrumentEvent) {
        award(player, CmsEvent.FIRST_TONE);
        award(player, instrumentEvent);
    }

    public static void awardNearby(ServerLevel level, Vec3 worldPos, double radius, CmsEvent event) {
        double r2 = radius * radius;
        for (ServerPlayer player : level.players()) {
            if (!player.isSpectator() && player.distanceToSqr(worldPos) <= r2) {
                award(player, event);
            }
        }
    }

    public static void awardNearby(ServerLevel level, BlockPos pos, double radius, CmsEvent event) {
        awardNearby(level, SableCompat.toWorld(level, pos, pos.getCenter()), radius, event);
    }

    /** Checks if at least one LEFT and one RIGHT speaker are linked to {@code source}. */
    public static void checkStereoSpeakers(@Nullable Player player, ServerLevel level, BlockPos source) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        boolean left = false;
        boolean right = false;
        int radius = Link.MAX_DISTANCE;
        int minCx = (source.getX() - radius) >> 4;
        int maxCx = (source.getX() + radius) >> 4;
        int minCz = (source.getZ() - radius) >> 4;
        int maxCz = (source.getZ() + radius) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (BlockEntity be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be instanceof SpeakerBlock.Entity speaker
                            && !(speaker instanceof BroadcastTowerBlock.Tower)
                            && !(speaker instanceof RadioTransmitterBlock.Transmitter)
                            && speaker.source().filter(source::equals).isPresent()) {
                        if (speaker.channel() == Streams.Channel.LEFT) {
                            left = true;
                        } else if (speaker.channel() == Streams.Channel.RIGHT) {
                            right = true;
                        }
                        if (left && right) {
                            award(serverPlayer, CmsEvent.PROBABLY_DOLBY_ATMOS);
                            if (level.isLoaded(source) && level.getBlockEntity(source) instanceof HifiStackBlock.Entity stack) {
                                checkHifiFullStack(serverPlayer, stack);
                            }
                            return;
                        }
                    }
                }
            }
        }
    }

    /** Checks if a PIONEAR Hi-Fi stack has all 5 units, all 5 cables, stereo speakers, and is playing. */
    public static void checkHifiFullStack(@Nullable Player player, HifiStackBlock.Entity stack) {
        if (!(player instanceof ServerPlayer serverPlayer) || !(stack.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (stack.units().size() < Unit.values().length || !stack.power() || stack.nowPlaying() == null) {
            return;
        }
        for (Cable cable : Cable.values()) {
            if (!stack.wired(cable)) {
                return;
            }
        }
        BlockPos source = stack.getBlockPos();
        boolean left = false;
        boolean right = false;
        int radius = Link.MAX_DISTANCE;
        for (int cx = (source.getX() - radius) >> 4; cx <= (source.getX() + radius) >> 4; cx++) {
            for (int cz = (source.getZ() - radius) >> 4; cz <= (source.getZ() + radius) >> 4; cz++) {
                if (!level.hasChunk(cx, cz)) {
                    continue;
                }
                for (BlockEntity be : level.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be instanceof SpeakerBlock.Entity speaker
                            && !(speaker instanceof BroadcastTowerBlock.Tower)
                            && !(speaker instanceof RadioTransmitterBlock.Transmitter)
                            && speaker.source().filter(source::equals).isPresent()) {
                        if (speaker.channel() == Streams.Channel.LEFT) left = true;
                        else if (speaker.channel() == Streams.Channel.RIGHT) right = true;
                        if (left && right) {
                            award(serverPlayer, CmsEvent.PARENTS_LIVING_ROOM);
                            return;
                        }
                    }
                }
            }
        }
    }

    /** Checks if a line mixer row is expanded (2+ units) and mixes 2+ distinct audio sources. */
    public static void checkLineMixer(@Nullable Player player, LineMixerBlock.Entity mixer) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        List<LineMixerBlock.Entity> row = mixer.row();
        if (row.size() < 2) {
            return;
        }
        Set<BlockPos> sources = new HashSet<>();
        for (int unit = 0; unit < row.size(); unit++) {
            LineMixerBlock.Entity each = row.get(unit);
            int channels = LineMixerBlock.channels(unit < row.size() - 1);
            for (int ch = 0; ch < channels; ch++) {
                BlockPos input = each.input(ch);
                if (input != null) {
                    sources.add(input);
                }
            }
        }
        if (sources.size() >= 2) {
            award(serverPlayer, CmsEvent.PA_ENGINEER);
        }
    }

    /** Checks Lighting Console sync and 64-fixture full-power achievements. */
    public static void checkLightingConsole(@Nullable Player player, LightingConsoleBlock.Entity console) {
        if (!(player instanceof ServerPlayer serverPlayer) || !console.formed()) {
            return;
        }
        LightingSettings settings = console.settings;
        boolean lit = settings.enabled && settings.master > 0;
        boolean anyGroupLit = false;
        boolean anyAudio = false;
        boolean anyVideo = false;
        for (LightingSettings.Group g : settings.groups) {
            if (g.brightness > 0) anyGroupLit = true;
            if (g.audio) anyAudio = true;
            if (g.colorMode == LightingSettings.ColorMode.VIDEO) anyVideo = true;
        }
        if (console.audioSource() != null && console.videoSource() != null && anyAudio && anyVideo) {
            award(serverPlayer, CmsEvent.LIGHT_AND_SOUND_SYNC);
        }
        if (console.fixtures().size() >= LightingConsoleBlock.MAX_LIGHTS && lit && anyGroupLit) {
            award(serverPlayer, CmsEvent.ELECTRICITY_BILL);
        }
    }

    /** Checks Radio Transmitter FM launch and 1000m Skytree range achievements. */
    public static void checkRadioTransmitter(@Nullable Player player, RadioTransmitterBlock.Transmitter transmitter) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        if (transmitter.antenna() != null) {
            if (transmitter.source().isPresent()) {
                award(serverPlayer, CmsEvent.FM_STATION_OPEN);
            }
            if (RadioFeature.reach(transmitter.masts()) >= SKYTREE_MIN_REACH) {
                award(serverPlayer, CmsEvent.SKYTREE);
            }
        }
    }

    /** Evaluates a player's active guitar/keytar signal chain when playing through a shield cable. */
    public static void checkGuitarRig(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        PedalNetworkSnapshot snapshot = PedalNetworkData.get(level).snapshot();
        PedalNetworkSnapshot.ResolvedRig rig = snapshot.resolveForPlayer(level, player.getUUID());
        if (!rig.connected()) {
            return;
        }
        boolean ampMuted = hasMutedAmp(rig.stages());
        if (rig.powerBroken() || rig.outputs().isEmpty() || ampMuted) {
            award(player, CmsEvent.NO_SOUND);
            return;
        }
        if (!rig.audibleElectrically()) {
            return;
        }

        if (holdsStratocaster(player)) {
            award(player, CmsEvent.ELECTRIC_AWAKENING);
        }

        boolean throughPoweredBoardPedal = false;
        boolean hasPoweredHead = false;
        boolean hasExternalCabinet = false;
        boolean insidePreamp = false;
        boolean pedalAfterPreamp = false;
        Map<Long, Set<Integer>> boardPedalsPassed = new HashMap<>();

        for (PedalChainDsp.RigStage stage : rig.stages()) {
            if (stage instanceof PedalChainDsp.PedalStageSpec pedal) {
                if (insidePreamp) {
                    pedalAfterPreamp = true;
                }
                PedalSpec spec = PedalRegistry.get(pedal.state().pedalId());
                if (pedal.powered() && pedal.state().enabled()
                        && pedal.state().pedalId().equals(PedalRegistry.METAL_ZONE_ID)) {
                    award(player, CmsEvent.LEGENDARY_METAL_ZONE);
                }
                if (pedal.key().startsWith("b:") && pedal.powered()) {
                    if (spec != null && spec.requiresPower) {
                        throughPoweredBoardPedal = true;
                    }
                    String[] parts = pedal.key().split(":");
                    if (parts.length == 3) {
                        try {
                            long boardPos = Long.parseLong(parts[1]);
                            int unitId = Integer.parseInt(parts[2]);
                            if (spec != null && isEffectOrTuner(spec)) {
                                boardPedalsPassed.computeIfAbsent(boardPos, k -> new HashSet<>()).add(unitId);
                            }
                        } catch (NumberFormatException ignored) {
                        }
                    }
                }
            } else if (stage instanceof PedalChainDsp.AmpPreampSpec pre) {
                insidePreamp = true;
                pedalAfterPreamp = false;
                AmpSpec spec = AmpRegistry.get(pre.state().ampId());
                if (spec != null && spec.formFactor == AmpSpec.FormFactor.HEAD && isAmpActive(spec, pre.state())) {
                    hasPoweredHead = true;
                }
            } else if (stage instanceof PedalChainDsp.AmpPowerSpec) {
                if (insidePreamp && pedalAfterPreamp) {
                    award(player, CmsEvent.FOUR_CABLE_METHOD);
                }
                insidePreamp = false;
                pedalAfterPreamp = false;
            } else if (stage instanceof PedalChainDsp.CabinetIrSpec cab) {
                AmpSpec spec = AmpRegistry.get(cab.state().ampId());
                if (spec != null && spec.formFactor == AmpSpec.FormFactor.CABINET) {
                    hasExternalCabinet = true;
                }
            }
        }

        if (throughPoweredBoardPedal) {
            award(player, CmsEvent.GLOWING_FEET);
        }
        if (hasPoweredHead && hasExternalCabinet) {
            award(player, CmsEvent.NOISE_COMPLAINT);
        }
        for (var entry : boardPedalsPassed.entrySet()) {
            if (entry.getValue().size() >= PEDALBOARD_CROWDED_COUNT) {
                award(player, CmsEvent.NO_ROOM_TO_STEP);
                break;
            }
            BlockPos pos = BlockPos.of(entry.getKey());
            if (level.isLoaded(pos) && level.getBlockEntity(pos) instanceof PedalboardBlockEntity board
                    && countWiredPoweredPedals(board) >= PEDALBOARD_CROWDED_COUNT) {
                award(player, CmsEvent.NO_ROOM_TO_STEP);
                break;
            }
        }
    }

    private static boolean holdsStratocaster(ServerPlayer player) {
        return isStratocaster(player.getMainHandItem()) || isStratocaster(player.getOffhandItem());
    }

    private static boolean isStratocaster(ItemStack stack) {
        return stack.getItem() instanceof InstrumentItem item && item.kind == WearableInstruments.Kind.STRATOCASTER;
    }

    private static boolean hasMutedAmp(List<PedalChainDsp.RigStage> stages) {
        for (PedalChainDsp.RigStage stage : stages) {
            if (stage instanceof PedalChainDsp.AmpPreampSpec pre) {
                AmpSpec spec = AmpRegistry.get(pre.state().ampId());
                if (spec != null && !isAmpActive(spec, pre.state())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isAmpActive(AmpSpec spec, AmpState state) {
        if (spec.powerControlIndex >= 0 && state.value(spec.powerControlIndex) == 0) {
            return false;
        }
        if (spec.standbyControlIndex >= 0 && state.value(spec.standbyControlIndex) == 0) {
            return false;
        }
        return true;
    }

    private static boolean isEffectOrTuner(PedalSpec spec) {
        return spec.category != PedalSpec.Category.POWER_SUPPLY && spec.category != PedalSpec.Category.UTILITY;
    }

    private static int countWiredPoweredPedals(PedalboardBlockEntity board) {
        Set<Integer> patchedUnits = new HashSet<>();
        for (PedalboardContents.BoardCable cable : board.cables()) {
            if (cable.kind() == PedalboardContents.CableKind.PATCH) {
                patchedUnits.add(cable.fromUnit());
                patchedUnits.add(cable.toUnit());
            }
        }
        int count = 0;
        for (PedalboardContents.MountedPedal unit : board.pedals()) {
            PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
            if (spec != null && isEffectOrTuner(spec) && board.isUnitPowered(unit.unitId())
                    && patchedUnits.contains(unit.unitId())) {
                count++;
            }
        }
        return count;
    }
}
