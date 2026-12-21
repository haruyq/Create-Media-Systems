package org.haruyq.createmediasystems.pedalboard.client;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.Level;
import org.haruyq.createmediasystems.pedalboard.JackAddress;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig;
import org.jetbrains.annotations.Nullable;

/**
 * Client-side synced cache of the active dimension's pedal/cable network and live chromatic tuner readouts.
 */
public final class PedalClientState {
    private static volatile PedalNetworkSnapshot snapshot = PedalNetworkSnapshot.EMPTY;

    /** Live tuner reading pushed from the active guitar/instrument signal. */
    public record TunerReading(int midiNote, float cents, long updatedAtNanos) {
        public boolean fresh(long nowNanos) {
            return nowNanos - updatedAtNanos < 700_000_000L;
        }
    }

    private static final Map<String, TunerReading> TUNERS = new ConcurrentHashMap<>();

    private PedalClientState() {
    }

    public static PedalNetworkSnapshot snapshot() {
        return snapshot;
    }

    public static void update(PedalNetworkSnapshot next) {
        snapshot = next;
    }

    public static void clear() {
        snapshot = PedalNetworkSnapshot.EMPTY;
        TUNERS.clear();
    }

    public static ResolvedRig resolveForPlayer(@Nullable Level level, UUID playerId) {
        if (level == null) return ResolvedRig.DISCONNECTED;
        return snapshot.resolveForPlayer(level, playerId);
    }

    public static boolean isConnected(UUID playerId) {
        return snapshot.instrumentOf(playerId) != null;
    }

    public static void reportTunerPitch(List<JackAddress> tuners, int midiNote, float cents) {
        if (tuners.isEmpty() || midiNote <= 0) return;
        long now = System.nanoTime();
        TunerReading reading = new TunerReading(midiNote, Math.clamp(cents, -50f, 50f), now);
        for (JackAddress addr : tuners) {
            TUNERS.put(tunerKey(addr.pos().asLong(), addr.unitId()), reading);
        }
    }

    @Nullable
    public static TunerReading tunerReading(long posLong, int unitId) {
        TunerReading r = TUNERS.get(tunerKey(posLong, unitId));
        return r != null && r.fresh(System.nanoTime()) ? r : null;
    }

    private static String tunerKey(long posLong, int unitId) {
        return posLong + ":" + unitId;
    }
}
