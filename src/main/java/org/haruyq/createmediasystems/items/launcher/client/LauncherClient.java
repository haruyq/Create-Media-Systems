package org.haruyq.createmediasystems.items.launcher.client;

import org.haruyq.createmediasystems.items.launcher.LauncherFeature;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;

/** Holds only client-side render hooks. Common/server classes never load client code. */
public final class LauncherClient {
    private LauncherClient() {}

    public static void register(IEventBus modBus) {
        modBus.addListener(LauncherClient::registerRenderers);
    }

    private static void registerRenderers(EntityRenderersEvent.RegisterRenderers event) {
        event.registerBlockEntityRenderer(LauncherFeature.DISC_CELL_CHARGER_ENTITY.get(), DiscCellChargerRenderer::new);
    }
}
