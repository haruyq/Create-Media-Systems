package org.haruyq.mediasystems.platform.neoforge;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.mod.MediaSystemsClient;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(value = MediaSystems.MOD_ID, dist = Dist.CLIENT)
public final class NeoForgeMediaSystemsClient {
    public NeoForgeMediaSystemsClient(IEventBus modBus, ModContainer container) {
        NeoForgePlatformServices.bind(modBus, container);
        MediaSystemsClient.init();
    }
}
