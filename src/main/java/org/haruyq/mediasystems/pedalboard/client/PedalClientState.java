package org.haruyq.mediasystems.pedalboard.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.pedalboard.JackAddress;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot;
import org.haruyq.mediasystems.pedalboard.PedalNetworkSnapshot.ResolvedRig;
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

    /** Exact world-space output jack position & exit direction captured from the rendered guitar/keytar model. */
    public record RenderedJack(Vec3 worldPos, Vec3 worldExitDir, long updatedAtNanos) {
        public boolean fresh(long nowNanos) {
            return nowNanos - updatedAtNanos < 150_000_000L;
        }
    }

    private static final Map<String, TunerReading> TUNERS = new ConcurrentHashMap<>();
    private static final Map<UUID, RenderedJack> INSTRUMENT_JACKS = new ConcurrentHashMap<>();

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
        INSTRUMENT_JACKS.clear();
    }

    public static void recordInstrumentJack(UUID playerId, Vec3 worldPos, Vec3 worldExitDir) {
        INSTRUMENT_JACKS.put(playerId, new RenderedJack(worldPos, worldExitDir, System.nanoTime()));
    }

    @Nullable
    public static RenderedJack renderedJack(UUID playerId) {
        RenderedJack j = INSTRUMENT_JACKS.get(playerId);
        return j != null && j.fresh(System.nanoTime()) ? j : null;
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
        TunerReading reading = new TunerReading(midiNote, MsMath.clamp(cents, -50f, 50f), now);
        for (JackAddress addr : tuners) {
            TUNERS.put(tunerKey(addr.pos().asLong(), addr.unitId()), reading);
        }
    }

    @Nullable
    public static TunerReading tunerReading(long posLong, int unitId) {
        if (TUNERS.isEmpty()) return null;
        TunerReading r = TUNERS.get(tunerKey(posLong, unitId));
        return r != null && r.fresh(System.nanoTime()) ? r : null;
    }

    private static String tunerKey(long posLong, int unitId) {
        return posLong + ":" + unitId;
    }
}
