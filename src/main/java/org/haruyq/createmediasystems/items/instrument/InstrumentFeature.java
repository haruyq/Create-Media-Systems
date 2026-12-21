package org.haruyq.createmediasystems.items.instrument;

import java.util.List;
import java.util.function.Supplier;

import net.minecraft.core.component.DataComponentType;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments.Kind;

public final class InstrumentFeature implements Feature {
    /** Kept registered for legacy save compatibility; new wiring lives in PedalNetworkData. */
    public static final Supplier<DataComponentType<GuitarPatch>> PATCH = CreateMediaSystems.COMPONENTS.registerComponentType(
            "guitar_patch", builder -> builder.persistent(GuitarPatch.CODEC).networkSynchronized(GuitarPatch.STREAM_CODEC));
    static final Supplier<DataComponentType<GuitarAmp>> GUITAR_AMP = CreateMediaSystems.COMPONENTS.registerComponentType(
            "guitar_amp", builder -> builder.persistent(GuitarAmp.CODEC));

    public static final DeferredItem<InstrumentItem> CORAL_RED = stratocaster("coral_red");
    public static final DeferredItem<InstrumentItem> POLAR_WHITE = stratocaster("polar_white");
    public static final DeferredItem<InstrumentItem> SUNBURST = stratocaster("sunburst");
    public static final DeferredItem<InstrumentItem> BLACK = stratocaster("black");
    public static final DeferredItem<InstrumentItem> FLUTE = item(Kind.FLUTE, "yfl_212");
    public static final DeferredItem<InstrumentItem> TRUMPET = item(Kind.TRUMPET, "ytr_2330");
    public static final List<DeferredItem<InstrumentItem>> ITEMS = List.of(CORAL_RED, POLAR_WHITE, SUNBURST, BLACK, FLUTE, TRUMPET);

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
    }

    private static DeferredItem<InstrumentItem> stratocaster(String finish) {
        return item(Kind.STRATOCASTER, "player_ii_stratocaster_" + finish);
    }

    private static DeferredItem<InstrumentItem> item(Kind kind, String id) {
        return CreateMediaSystems.ITEMS.register(id, () -> new InstrumentItem.TwoHanded(kind, id));
    }
}
