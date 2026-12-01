package org.haruyq.createmediasystems.api.radio;

import java.util.List;
import java.util.Map;

import org.haruyq.createmediasystems.blocks.radio.RadioFeature;
import org.haruyq.createmediasystems.blocks.radio.RadioMastBlock;
import org.haruyq.createmediasystems.blocks.radio.RadioStations;
import org.haruyq.createmediasystems.blocks.radio.RadioTransmitterBlock;
import org.haruyq.createmediasystems.items.walkman.nws310.LoudmanItem;
import org.haruyq.createmediasystems.stream.Link;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * Radio: a transmitter linked to a source (see api.media.Speakers#link) and to a tower of masts with an antenna on top
 * is a station on its frequency, heard by Loudmans and radio sets tuned to it within its tower's reach. Frequencies
 * are in tenths of a MHz (800 is 80.0 MHz). The server keeps the stations: ask it there.
 */
@ApiStatus.Experimental
public final class Radio {
    public static final int MIN_FREQUENCY = RadioFeature.MIN_FREQUENCY;
    public static final int MAX_FREQUENCY = RadioFeature.MAX_FREQUENCY;

    private Radio() {
    }

    /**
     * A station on air: its transmitter, its frequency, its tower's antenna, how far (blocks) that reaches, and the
     * source it plays (null for none).
     */
    public record Station(BlockPos transmitter, int frequency, BlockPos antenna, int reach, @Nullable BlockPos source) {
    }

    /** A station as it is received somewhere, and how strong: 1 well within its reach, fading to 0 at its edge. */
    public record Reception(Station station, float signal) {
    }

    /** Every station on air in {@code level}, as of the last relay (every half second). */
    public static List<Station> stations(ServerLevel level) {
        return RadioStations.stations(level).entrySet().stream().map(entry -> station(entry.getKey(), entry.getValue())).toList();
    }

    /** The station on {@code frequency} heard strongest at {@code ear} (in the world); null for none. */
    @Nullable
    public static Reception receive(ServerLevel level, int frequency, Vec3 ear) {
        RadioStations.Reception reception = RadioStations.receive(level, frequency, ear, false);
        return reception == null ? null : new Reception(station(reception.transmitter(), reception.station()), reception.signal());
    }

    /** The players whose Loudman hears the transmitter at {@code transmitter} now, and how strong. */
    public static Map<ServerPlayer, Float> listeners(ServerLevel level, BlockPos transmitter) {
        return Map.copyOf(RadioStations.audience(level, transmitter));
    }

    /** The frequency {@code player}'s Loudman is tuned to while it plays; 0 while they listen to none. */
    public static int tuned(Player player) {
        return LoudmanItem.tuned(player);
    }

    /** The frequency of the transmitter at {@code pos}; 0 for none. Either side. */
    public static int frequency(Level level, BlockPos pos) {
        return level.isLoaded(pos) && level.getBlockEntity(pos) instanceof RadioTransmitterBlock.Transmitter transmitter
                ? transmitter.frequency() : 0;
    }

    /**
     * Tunes the transmitter at {@code pos} to {@code frequency}, kept within MIN_FREQUENCY and MAX_FREQUENCY, as its
     * screen does. Server. Whether there is one.
     */
    public static boolean setFrequency(Level level, BlockPos pos, int frequency) {
        if (!(level instanceof ServerLevel server) || !level.isLoaded(pos)
                || !(level.getBlockEntity(pos) instanceof RadioTransmitterBlock.Transmitter transmitter)) {
            return false;
        }
        transmitter.tune(server, frequency);
        return true;
    }

    /**
     * Has the transmitter at {@code pos} send from the tower {@code tower} is a block of (a mast, or the antenna), as
     * a wrench does, within Link's reach of it. Server. Whether it sends from it now: false for no transmitter or
     * tower there, or a tower without an antenna, from which it is off air.
     */
    public static boolean setTower(Level level, BlockPos pos, BlockPos tower) {
        if (!(level instanceof ServerLevel server) || !level.isLoaded(pos) || !level.isLoaded(tower)
                || !(level.getBlockEntity(pos) instanceof RadioTransmitterBlock.Transmitter transmitter)
                || !(level.getBlockState(tower).getBlock() instanceof RadioMastBlock) || !Link.inReach(level, pos, tower)) {
            return false;
        }
        return transmitter.linkTower(server, tower);
    }

    private static Station station(BlockPos transmitter, RadioStations.Station station) {
        return new Station(transmitter, station.frequency(), station.antenna(), station.reach(), station.source());
    }
}
