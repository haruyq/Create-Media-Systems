package org.haruyq.mediasystems.platform.forge;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.mod.MediaSystemsClient;
import org.haruyq.mediasystems.mod.MediaSystemsMod;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(MediaSystems.MOD_ID)
public final class ForgeMediaSystemsMod {
    public ForgeMediaSystemsMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ForgePlatformServices.bind(modBus);
        MediaSystemsMod.init();
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> MediaSystemsClient::init);
    }
}
