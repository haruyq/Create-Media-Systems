package org.haruyq.createmediasystems.mod;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.advancement.AdvancementFeature;
import org.haruyq.createmediasystems.amp.AmpFeature;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.boombox.zsrs81bt.BoomboxFeature;
import org.haruyq.createmediasystems.blocks.dj.ddjflx4.DjFeature;
import org.haruyq.createmediasystems.blocks.broadcast.BroadcastFeature;
import org.haruyq.createmediasystems.blocks.radio.RadioFeature;
import org.haruyq.createmediasystems.items.walkman.nws310.LoudmanFeature;
import org.haruyq.createmediasystems.disc.DiscFeature;
import org.haruyq.createmediasystems.blocks.display.DisplayFeature;
import org.haruyq.createmediasystems.blocks.component.m700.HifiFeature;
import org.haruyq.createmediasystems.blocks.keyboard.a88mkii.KeyboardFeature;
import org.haruyq.createmediasystems.items.instrument.InstrumentFeature;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments;
import org.haruyq.createmediasystems.pedalboard.PedalboardFeature;
import org.haruyq.createmediasystems.items.launcher.LauncherFeature;
import org.haruyq.createmediasystems.lighting.LightingFeature;
import org.haruyq.createmediasystems.items.megaphone.megaphone30.MegaphoneFeature;
import org.haruyq.createmediasystems.p2p.P2pFeature;
import org.haruyq.createmediasystems.screen.ScreenFeature;
import org.haruyq.createmediasystems.items.partybox.stage320.PartyBoxFeature;
import org.haruyq.createmediasystems.blocks.piano.grand.PianoFeature;
import org.haruyq.createmediasystems.blocks.soundproof.SoundproofFeature;
import org.haruyq.createmediasystems.blocks.speaker.model301v.Speaker301vFeature;
import org.haruyq.createmediasystems.blocks.turntable.atlpa2.TurntableFeature;
import org.haruyq.createmediasystems.blocks.stagecustom.StageCustomFeature;
import org.haruyq.createmediasystems.blocks.steelpan.SteelpanFeature;
import org.haruyq.createmediasystems.items.power.PowerFeature;
import org.haruyq.createmediasystems.blocks.piano.pxs1100we.PxS1100Feature;
import org.haruyq.createmediasystems.stream.StreamFeature;
import org.haruyq.createmediasystems.blocks.train.TrainFeature;
import org.haruyq.createmediasystems.blocks.video.VideoFeature;

import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;

@Mod(CreateMediaSystems.MOD_ID)
public final class CreateMediaSystemsMod {
    /** Making each loads its registry entries. */
    private static final List<Feature> FEATURES = List.of(new StreamFeature(), new PowerFeature(), new PxS1100Feature(), new MegaphoneFeature(),
            new PartyBoxFeature(), new LauncherFeature(), new AudioFeature(), new TrainFeature(), new DiscFeature(), new VideoFeature(),
            new DisplayFeature(), new LightingFeature(), new HifiFeature(), new P2pFeature(), new BroadcastFeature(),
            new KeyboardFeature(), new PianoFeature(), new WearableInstruments(), new InstrumentFeature(), new PedalboardFeature(), new AmpFeature(), new SteelpanFeature(),
            new StageCustomFeature(), new ScreenFeature(),
            new RadioFeature(), new LoudmanFeature(), new BoomboxFeature(), new DjFeature(), new SoundproofFeature(),
            new TurntableFeature(), new Speaker301vFeature(), new AdvancementFeature());

    public static final Supplier<CreativeModeTab> TAB = CreateMediaSystems.TABS.register("main", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.create_media_systems"))
            .icon(() -> new ItemStack(AudioFeature.CUSTOM_DISC.get()))
            .displayItems((params, output) -> {
                Set<Item> items = new LinkedHashSet<>();
                sections().values().forEach(section -> section.forEach(item -> items.add(item.get())));
                CreateMediaSystems.ITEMS.getEntries().forEach(item -> items.add(item.get()));
                items.forEach(item -> {
                    output.accept(item);
                    if (item == WearableInstruments.KEYTAR.get()) WearableInstruments.addKeytarFinishes(output);
                    PedalboardFeature.addCreativeVariants(item, output);
                });
            })
            .build());

    public CreateMediaSystemsMod(IEventBus modBus, ModContainer container) {
        CreateMediaSystems.register(modBus, container, FEATURES);
    }

    /**
     * The tab's sections in order. The client shows each under a banner, the sprite tab_section/<name>, titled
     * itemGroup.create_media_systems.<name> (see TabSections). An item of no section is listed after the last one.
     */
    public static Map<String, List<Supplier<? extends Item>>> sections() {
        List<Supplier<? extends Item>> audio = new ArrayList<>(List.of(
                AudioFeature.DISC_READER_ITEM, AudioFeature.SPEAKER_ITEM, AudioFeature.SPEAKER_LAYER_ITEM,
                AudioFeature.SPEAKER_HALF_LAYER_ITEM, AudioFeature.SPEAKER_SLOPE_ITEM, AudioFeature.SPEAKER_CABINET_ITEM,
                AudioFeature.LINE_MIXER_ITEM));
        audio.addAll(HifiFeature.hifiUnits());
        audio.addAll(List.of(HifiFeature.HIFI_SPEAKER_ITEM, Speaker301vFeature.ITEM, DjFeature.ITEM,
                TurntableFeature.ITEM));
        List<Supplier<? extends Item>> instruments = new ArrayList<>(List.of(
                KeyboardFeature.KEYBOARD_ITEM, PxS1100Feature.ITEM, PxS1100Feature.ADAPTER_ITEM, PianoFeature.PIANO_ITEM,
                SteelpanFeature.ITEM, StageCustomFeature.ITEM, StageCustomFeature.COMPLETE_ITEM,
                WearableInstruments.KEYTAR, WearableInstruments.MELODICA));
        instruments.addAll(InstrumentFeature.ITEMS);
        List<Supplier<? extends Item>> effectors = new ArrayList<>();
        effectors.addAll(PedalboardFeature.PEDAL_ITEMS);
        effectors.addAll(PedalboardFeature.BOARD_ITEMS);
        effectors.addAll(AmpFeature.AMP_ITEMS);
        List<Supplier<? extends Item>> cables = new ArrayList<>();
        cables.addAll(PedalboardFeature.CABLE_ITEMS);
        cables.add(AmpFeature.SPEAKER_CABLE);
        cables.add(HifiFeature.HIFI_CABLE);
        List<Supplier<? extends Item>> portable = new ArrayList<>(List.of(
                PartyBoxFeature.PARTYBOX, PowerFeature.BATTERY, MegaphoneFeature.MEGAPHONE_WHITE, MegaphoneFeature.MEGAPHONE_BLACK,
                LauncherFeature.DISC_LAUNCHER, LauncherFeature.LAUNCHER_AIM_MODULE_ITEM, LauncherFeature.DISC_CELL_CHARGER_ITEM));
        portable.addAll(LoudmanFeature.all());

        Map<String, List<Supplier<? extends Item>>> sections = new LinkedHashMap<>();
        sections.put("media", List.of(
                AudioFeature.CUSTOM_DISC, DiscFeature.CD, DiscFeature.CASSETTE, DiscFeature.DVD, DiscFeature.BLU_RAY));
        sections.put("audio", audio);
        sections.put("instruments", instruments);
        sections.put("effectors", effectors);
        sections.put("cables", cables);
        sections.put("soundproof", List.of(
                SoundproofFeature.DOOR_ITEM, SoundproofFeature.GLASS_DOOR_ITEM, SoundproofFeature.SLIDING_DOOR_ITEM,
                SoundproofFeature.DOUBLE_DOOR_ITEM, SoundproofFeature.PANEL_ITEM, SoundproofFeature.SHEET));
        sections.put("video", List.of(
                VideoFeature.VIDEO_PLAYER_ITEM, DiscFeature.DRIVE_EMULATOR_ITEM, ScreenFeature.SERVER_ITEM, ScreenFeature.MONITOR_ITEM, VideoFeature.EQUALIZER_ITEM,
                DisplayFeature.DISPLAY_ITEM, DisplayFeature.IMAGE_VIEWER_ITEM));
        sections.put("lighting", List.of(
                LightingFeature.STAGE_LIGHT_ITEM, LightingFeature.STRIP_LIGHT_ITEM, LightingFeature.LASER_PROJECTOR_ITEM,
                LightingFeature.LIGHTING_CONSOLE_ITEM, LightingFeature.LIGHTING_MONITOR_ITEM));
        sections.put("broadcast", List.of(
                BroadcastFeature.BASE_ITEM, BroadcastFeature.MAST_ITEM, BroadcastFeature.HORN_ITEM,
                BroadcastFeature.DIGITAL_HORN_ITEM, BroadcastFeature.ARRAY_ITEM,
                RadioFeature.TRANSMITTER_ITEM, RadioFeature.MAST_ITEM, RadioFeature.ANTENNA_ITEM, BoomboxFeature.ITEM,
                TrainFeature.TRAIN_DISC_READER_ITEM, TrainFeature.TRAIN_DETECTOR_ITEM,
                TrainFeature.TRAIN_SIGNAL_RECEIVER_ITEM, TrainFeature.ANNOUNCEMENT_SCHEDULE));
        sections.put("tools", List.of(
                AudioFeature.RANGE_QUILL, LightingFeature.LIGHTING_LINK, VideoFeature.REMOTE));
        sections.put("portable", portable);
        return sections;
    }
}
