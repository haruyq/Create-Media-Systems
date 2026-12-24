package org.haruyq.mediasystems.platform.neoforge;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.mod.MediaSystemsMod;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(MediaSystems.MOD_ID)
public final class NeoForgeMediaSystemsMod {
    public NeoForgeMediaSystemsMod(IEventBus modBus, ModContainer container) {
        NeoForgePlatformServices.bind(modBus, container);
        MediaSystemsMod.init();
    }
}
