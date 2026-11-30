package org.haruyq.createmediasystems.items.partybox.stage320;
import org.haruyq.createmediasystems.items.power.BatteryItem;

/** JBL's Stage 320 dimensions and rated figures; FE/range are explicit Minecraft adaptations. */
public final class PartyBoxSpecs {
    public static final float WIDTH = .335f;
    public static final long RATED_TICKS = 18L * 60 * 60 * 20;
    public static final double HEAR_RANGE = 64;
    /** A full battery lasts its rated 18 hours of play. */
    public static final double DRAIN_PER_TICK = BatteryItem.CAPACITY / (double) RATED_TICKS;
    private PartyBoxSpecs() {}
}
