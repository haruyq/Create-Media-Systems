package org.haruyq.mediasystems.platform.fabric;

import org.haruyq.mediasystems.mod.MediaSystemsMod;

import net.fabricmc.api.ModInitializer;

public final class FabricMediaSystemsMod implements ModInitializer {
    @Override
    public void onInitialize() {
        FabricPlatformServices.ensureServerTracking();
        MediaSystemsMod.init();
        FabricEvents.registerBuiltinCallbacks();
    }
}
