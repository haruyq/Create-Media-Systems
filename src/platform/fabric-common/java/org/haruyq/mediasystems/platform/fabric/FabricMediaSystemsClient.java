package org.haruyq.mediasystems.platform.fabric;

import org.haruyq.mediasystems.mod.MediaSystemsClient;

import net.fabricmc.api.ClientModInitializer;

public final class FabricMediaSystemsClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        MediaSystemsClient.init();
        FabricClientPlatformServices.initializeClient();
    }
}
