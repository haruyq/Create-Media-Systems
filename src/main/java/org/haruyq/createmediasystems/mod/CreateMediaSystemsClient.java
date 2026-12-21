package org.haruyq.createmediasystems.mod;

import java.util.List;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.amp.client.AmpClient;
import org.haruyq.createmediasystems.amp.client.AmpPonder;
import org.haruyq.createmediasystems.audio.SpatialAudioClient;
import org.haruyq.createmediasystems.blocks.audio.AudioClient;
import org.haruyq.createmediasystems.blocks.broadcast.client.BroadcastClient;
import org.haruyq.createmediasystems.blocks.boombox.zsrs81bt.client.BoomboxClient;
import org.haruyq.createmediasystems.blocks.dj.ddjflx4.client.DjClient;
import org.haruyq.createmediasystems.blocks.radio.client.RadioClient;
import org.haruyq.createmediasystems.blocks.radio.client.RadioPonder;
import org.haruyq.createmediasystems.items.walkman.nws310.client.LoudmanClient;
import org.haruyq.createmediasystems.client.ClientConfig;
import org.haruyq.createmediasystems.client.ClientFeature;
import org.haruyq.createmediasystems.client.PointLights;
import org.haruyq.createmediasystems.client.BlockMeshCache;
import org.haruyq.createmediasystems.client.ScreenLight;
import org.haruyq.createmediasystems.client.TabSections;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.haruyq.createmediasystems.disc.DiscClient;
import org.haruyq.createmediasystems.blocks.display.DisplayClient;
import org.haruyq.createmediasystems.blocks.component.m700.HifiClient;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.client.KeyboardClient;
import org.haruyq.createmediasystems.items.instrument.client.InstrumentClient;
import org.haruyq.createmediasystems.items.instrument.client.InstrumentPonder;
import org.haruyq.createmediasystems.items.instrument.client.WearableClient;
import org.haruyq.createmediasystems.pedalboard.client.PedalboardClient;
import org.haruyq.createmediasystems.pedalboard.client.PedalboardPonder;
import org.haruyq.createmediasystems.items.launcher.client.LauncherClient;
import org.haruyq.createmediasystems.lighting.LightingClient;
import org.haruyq.createmediasystems.items.megaphone.megaphone30.client.MegaphoneClient;
import org.haruyq.createmediasystems.blocks.piano.grand.client.PianoClient;
import org.haruyq.createmediasystems.blocks.piano.grand.client.PianoPonder;
import org.haruyq.createmediasystems.blocks.broadcast.client.BroadcastPonder;
import org.haruyq.createmediasystems.disc.DrivePonder;
import org.haruyq.createmediasystems.screen.ScreenClient;
import org.haruyq.createmediasystems.screen.ScreenPonder;
import org.haruyq.createmediasystems.items.instrument.client.WearablePonder;
import org.haruyq.createmediasystems.items.launcher.client.LauncherPonder;
import org.haruyq.createmediasystems.items.megaphone.megaphone30.client.MegaphonePonder;
import org.haruyq.createmediasystems.items.partybox.stage320.client.PartyBoxPonder;
import org.haruyq.createmediasystems.blocks.soundproof.client.SoundproofClient;
import org.haruyq.createmediasystems.blocks.speaker.model301v.client.Speaker301vPonder;
import org.haruyq.createmediasystems.blocks.turntable.atlpa2.client.TurntableClient;
import org.haruyq.createmediasystems.blocks.stagecustom.client.StageCustomClient;
import org.haruyq.createmediasystems.blocks.stagecustom.client.StageCustomPonder;
import org.haruyq.createmediasystems.blocks.steelpan.client.SteelpanPonder;
import org.haruyq.createmediasystems.blocks.steelpan.client.SteelpanClient;
import org.haruyq.createmediasystems.p2p.P2pClient;
import org.haruyq.createmediasystems.items.partybox.stage320.client.PartyBoxClient;
import org.haruyq.createmediasystems.playback.ClientStreams;
import org.haruyq.createmediasystems.playback.EmitterAudioManager;
import org.haruyq.createmediasystems.blocks.piano.pxs1100we.client.PxS1100Client;
import org.haruyq.createmediasystems.items.power.client.BatteryRenderer;
import org.haruyq.createmediasystems.blocks.train.TrainClient;
import org.haruyq.createmediasystems.blocks.video.VideoClient;

import net.createmod.ponder.api.registration.PonderPlugin;
import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.createmod.ponder.foundation.PonderIndex;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;

@Mod(value = CreateMediaSystems.MOD_ID, dist = Dist.CLIENT)
public final class CreateMediaSystemsClient {
    /** In the order their listeners are added, which is the order they hear an event in. */
    private static final List<ClientFeature> FEATURES = List.of(BatteryRenderer.CLIENT,
            ClientFeature.withPonder(LauncherClient::register, LauncherPonder::register),
            ClientFeature.withPonder(PartyBoxClient::register, PartyBoxPonder::register),
            ClientFeature.withPonder(MegaphoneClient::register, MegaphonePonder::register),
            EmitterAudioManager::register, ClientStreams::register,
            // Before AudioClient: the 301V's own scene is shown before the speakers' scene,
            // and pedalboard/shield interactions win over line-mixer fader drags.
            ClientFeature.withPonder(modBus -> { }, Speaker301vPonder::register),
            ClientFeature.withPonder(PedalboardClient::register, PedalboardPonder::register),
            ClientFeature.withPonder(AmpClient::register, AmpPonder::register),
            new AudioClient(),
            PxS1100Client.INSTANCE, new DisplayClient(),
            new VideoClient(), new HifiClient(), new TrainClient(), new LightingClient(), P2pClient::register,
            ClientFeature.withPonder(DiscClient::register, DrivePonder::register),
            ClientFeature.withPonder(BroadcastClient::register, BroadcastPonder::register), new KeyboardClient(),
            ClientFeature.withPonder(PianoClient::register, PianoPonder::register),
            ClientFeature.withPonder(WearableClient::register, WearablePonder::register),
            ClientFeature.withPonder(InstrumentClient::register, InstrumentPonder::register),
            ClientFeature.withPonder(SteelpanClient::register, SteelpanPonder::register),
            ClientFeature.withPonder(StageCustomClient::register, StageCustomPonder::register),
            ClientFeature.withPonder(ScreenClient::register, ScreenPonder::register),
            ClientFeature.withPonder(RadioClient::register, RadioPonder::register), LoudmanClient::register,
            new BoomboxClient(), new DjClient(), new SoundproofClient(), new TurntableClient());

    public CreateMediaSystemsClient(IEventBus modBus, ModContainer container) {
        FEATURES.forEach(feature -> feature.register(modBus));
        ClientConfig.register(container);
        ScreenLight.register();
        TabSections.register();
        WorldEvents.register();
        BlockMeshCache.register(modBus);
        SpatialAudioClient.register(modBus);
        PointLights.register(modBus);
        modBus.addListener((FMLClientSetupEvent event) -> PonderIndex.addPlugin(new PonderPlugin() {
            @Override
            public String getModId() {
                return CreateMediaSystems.MOD_ID;
            }

            @Override
            public void registerScenes(PonderSceneRegistrationHelper<ResourceLocation> helper) {
                FEATURES.forEach(feature -> feature.registerPonder(helper));
            }
        }));
    }
}
