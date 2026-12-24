package org.haruyq.mediasystems.mod;

import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.WorldMigration;
import org.haruyq.mediasystems.amp.client.AmpClient;
import org.haruyq.mediasystems.amp.client.AmpPonder;
import org.haruyq.mediasystems.audio.SpatialAudioClient;
import org.haruyq.mediasystems.blocks.audio.AudioClient;
import org.haruyq.mediasystems.blocks.broadcast.client.BroadcastClient;
import org.haruyq.mediasystems.blocks.boombox.zsrs81bt.client.BoomboxClient;
import org.haruyq.mediasystems.blocks.dj.ddjflx4.client.DjClient;
import org.haruyq.mediasystems.blocks.radio.client.RadioClient;
import org.haruyq.mediasystems.blocks.radio.client.RadioPonder;
import org.haruyq.mediasystems.items.walkman.nws310.client.LoudmanClient;
import org.haruyq.mediasystems.client.ClientConfig;
import org.haruyq.mediasystems.client.ClientFeature;
import org.haruyq.mediasystems.client.DeviceHud;
import org.haruyq.mediasystems.client.PointLights;
import org.haruyq.mediasystems.client.BlockMeshCache;
import org.haruyq.mediasystems.client.ScreenLight;
import org.haruyq.mediasystems.client.TabSections;
import org.haruyq.mediasystems.client.WorldEvents;
import org.haruyq.mediasystems.platform.MsPlatform;
import org.haruyq.mediasystems.platform.neoforge.NeoForgePlatformServices;
import org.haruyq.mediasystems.disc.DiscClient;
import org.haruyq.mediasystems.blocks.display.DisplayClient;
import org.haruyq.mediasystems.blocks.component.m700.HifiClient;
import org.haruyq.mediasystems.blocks.keyboard.a88mkii.client.KeyboardClient;
import org.haruyq.mediasystems.items.instrument.client.InstrumentClient;
import org.haruyq.mediasystems.items.instrument.client.InstrumentPonder;
import org.haruyq.mediasystems.items.instrument.client.WearableClient;
import org.haruyq.mediasystems.pedalboard.client.PedalboardClient;
import org.haruyq.mediasystems.pedalboard.client.PedalboardPonder;
import org.haruyq.mediasystems.items.launcher.client.LauncherClient;
import org.haruyq.mediasystems.lighting.LightingClient;
import org.haruyq.mediasystems.blocks.piano.grand.client.PianoClient;
import org.haruyq.mediasystems.blocks.piano.grand.client.PianoPonder;
import org.haruyq.mediasystems.blocks.broadcast.client.BroadcastPonder;
import org.haruyq.mediasystems.disc.DrivePonder;
import org.haruyq.mediasystems.screen.ScreenClient;
import org.haruyq.mediasystems.screen.ScreenPonder;
import org.haruyq.mediasystems.items.instrument.client.WearablePonder;
import org.haruyq.mediasystems.items.launcher.client.LauncherPonder;
import org.haruyq.mediasystems.items.partybox.stage320.client.PartyBoxPonder;
import org.haruyq.mediasystems.blocks.soundproof.client.SoundproofClient;
import org.haruyq.mediasystems.blocks.speaker.model301v.client.Speaker301vPonder;
import org.haruyq.mediasystems.blocks.turntable.atlpa2.client.TurntableClient;
import org.haruyq.mediasystems.blocks.steelpan.client.SteelpanPonder;
import org.haruyq.mediasystems.blocks.steelpan.client.SteelpanClient;
import org.haruyq.mediasystems.p2p.P2pClient;
import org.haruyq.mediasystems.items.partybox.stage320.client.PartyBoxClient;
import org.haruyq.mediasystems.playback.ClientStreams;
import org.haruyq.mediasystems.playback.EmitterAudioManager;
import org.haruyq.mediasystems.blocks.piano.pxs1100we.client.PxS1100Client;
import org.haruyq.mediasystems.items.power.client.BatteryRenderer;
import org.haruyq.mediasystems.blocks.video.VideoClient;

import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = MediaSystems.MOD_ID, dist = Dist.CLIENT)
public final class MediaSystemsClient {
    /** In the order their listeners are added, which is the order they hear an event in. */
    private static final List<ClientFeature> FEATURES = List.of(BatteryRenderer.CLIENT,
            ClientFeature.withPonder(LauncherClient::register, LauncherPonder::register),
            ClientFeature.withPonder(PartyBoxClient::register, PartyBoxPonder::register),
            EmitterAudioManager::register, ClientStreams::register,
            // Before AudioClient: the 301V's own scene is shown before the speakers' scene,
            // and pedalboard/shield interactions win over line-mixer fader drags.
            ClientFeature.withPonder(modBus -> { }, Speaker301vPonder::register),
            ClientFeature.withPonder(PedalboardClient::register, PedalboardPonder::register),
            ClientFeature.withPonder(AmpClient::register, AmpPonder::register),
            new AudioClient(),
            PxS1100Client.INSTANCE, new DisplayClient(),
            new VideoClient(), new HifiClient(), new LightingClient(), P2pClient::register,
            ClientFeature.withPonder(DiscClient::register, DrivePonder::register),
            ClientFeature.withPonder(BroadcastClient::register, BroadcastPonder::register), new KeyboardClient(),
            ClientFeature.withPonder(PianoClient::register, PianoPonder::register),
            ClientFeature.withPonder(WearableClient::register, WearablePonder::register),
            ClientFeature.withPonder(InstrumentClient::register, InstrumentPonder::register),
            ClientFeature.withPonder(SteelpanClient::register, SteelpanPonder::register),
            ClientFeature.withPonder(ScreenClient::register, ScreenPonder::register),
            ClientFeature.withPonder(RadioClient::register, RadioPonder::register), LoudmanClient::register,
            new BoomboxClient(), new DjClient(), new SoundproofClient(), new TurntableClient());

    public MediaSystemsClient(IEventBus modBus, ModContainer container) {
        NeoForgePlatformServices.bind(modBus, container);
        WorldMigration.migrateClientDirectories(MsPlatform.gameDir(), MsPlatform.configDir());
        FEATURES.forEach(feature -> feature.register(modBus));
        ClientConfig.register();
        ScreenLight.register();
        TabSections.register();
        WorldEvents.register();
        BlockMeshCache.register(modBus);
        SpatialAudioClient.register(modBus);
        PointLights.register(modBus);
        DeviceHud.register(modBus);
        modBus.addListener((FMLClientSetupEvent event) -> PonderIndex.addPlugin(new PonderPlugin() {
            @Override
            public String getModId() {
                return MediaSystems.MOD_ID;
            }

            @Override
            public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
                FEATURES.forEach(feature -> feature.registerPonder(helper));
            }
        }));
    }
}
