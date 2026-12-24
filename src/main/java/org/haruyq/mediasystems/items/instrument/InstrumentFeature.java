package org.haruyq.mediasystems.items.instrument;

import java.util.List;

import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.mediasystems.platform.ItemEntry;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.items.instrument.WearableInstruments.Kind;

public final class InstrumentFeature implements Feature {
    /** Kept registered for legacy save compatibility; new wiring lives in PedalNetworkData. */
    public static final MsItemData.Key<GuitarPatch> PATCH = MsItemData.registerStream(
            "guitar_patch", GuitarPatch.CODEC, GuitarPatch.STREAM_CODEC);
    static final MsItemData.Key<GuitarAmp> GUITAR_AMP = MsItemData.registerPersistentOnly(
            "guitar_amp", GuitarAmp.CODEC);

    public static final ItemEntry<InstrumentItem> CORAL_RED = stratocaster("coral_red");
    public static final ItemEntry<InstrumentItem> POLAR_WHITE = stratocaster("polar_white");
    public static final ItemEntry<InstrumentItem> SUNBURST = stratocaster("sunburst");
    public static final ItemEntry<InstrumentItem> BLACK = stratocaster("black");
    public static final ItemEntry<InstrumentItem> FLUTE = item(Kind.FLUTE, "yfl_212");
    public static final ItemEntry<InstrumentItem> TRUMPET = item(Kind.TRUMPET, "ytr_2330");
    public static final List<ItemEntry<InstrumentItem>> ITEMS = List.of(CORAL_RED, POLAR_WHITE, SUNBURST, BLACK, FLUTE, TRUMPET);

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
    }

    private static ItemEntry<InstrumentItem> stratocaster(String finish) {
        return item(Kind.STRATOCASTER, "player_ii_stratocaster_" + finish);
    }

    private static ItemEntry<InstrumentItem> item(Kind kind, String id) {
        return MediaSystems.ITEMS.register(id, () -> new InstrumentItem.TwoHanded(kind, id));
    }
}
