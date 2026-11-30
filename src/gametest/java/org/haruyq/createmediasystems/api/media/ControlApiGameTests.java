package org.haruyq.createmediasystems.api.media;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.AudioFeature;
import org.haruyq.createmediasystems.blocks.display.DisplayBlock;
import org.haruyq.createmediasystems.blocks.display.DisplayFeature;
import org.haruyq.createmediasystems.blocks.soundproof.SoundproofFeature;
import org.haruyq.createmediasystems.blocks.video.VideoFeature;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The API that works CMS's blocks as their own controls do, on the server. */
@GameTestHolder(CreateMediaSystems.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ControlApiGameTests {
    private static final String FIRST = "https://www.youtube.com/watch?v=first";
    private static final String SECOND = "https://www.youtube.com/watch?v=second";

    @GameTest(template = "empty")
    public static void discsAreMadeWithAllowedLinksOnly(GameTestHelper h) {
        h.assertTrue(MediaDiscs.create(MediaDiscs.Kind.DVD, List.of("https://example.com/a.mp4")).isEmpty(),
                "A host the server doesn't allow makes no disc");
        h.assertTrue(MediaDiscs.create(MediaDiscs.Kind.CUSTOM_DISC, List.of(FIRST, SECOND)).isEmpty(),
                "Nor do more links than the disc holds");
        ItemStack disc = MediaDiscs.create(MediaDiscs.Kind.BLU_RAY, List.of(" " + FIRST, "", SECOND));
        h.assertTrue(MediaDiscs.kind(disc) == MediaDiscs.Kind.BLU_RAY, "A Blu-ray: " + disc);
        h.assertTrue(MediaDiscs.links(disc).equals(List.of(FIRST, SECOND)), "Its links, trimmed, blanks dropped: "
                + MediaDiscs.links(disc));
        ItemStack custom = MediaDiscs.create(MediaDiscs.Kind.CUSTOM_DISC, List.of(FIRST));
        h.assertTrue(MediaDiscs.links(custom).equals(List.of(FIRST)), "A custom disc holds its one link");
        h.assertTrue(MediaDiscs.links(MediaDiscs.create(MediaDiscs.Kind.CD, List.of())).isEmpty(), "A blank disc");
        h.assertTrue(MediaDiscs.kind(new ItemStack(Blocks.STONE)) == null, "Stone is no disc");
        h.assertFalse(MediaLinks.allowed("https://example.com/a.mp4"), "example.com isn't allowed");
        h.assertTrue(MediaLinks.allowed(FIRST), "YouTube is");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void aBluRayPlayerIsWorkedLikeItsRemote(GameTestHelper h) {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(1, 2, 1));
        List<String> started = new ArrayList<>();
        MediaSources.onStarted((at, source, url, by) -> {
            if (at == level && source.equals(pos)) {
                started.add(url);
            }
        });
        level.setBlockAndUpdate(pos, VideoFeature.VIDEO_PLAYER.get().defaultBlockState());
        h.assertTrue(MediaSources.isSource(level, pos) && MediaSources.remotable(level, pos), "A Blu-ray player is a remotable source");
        h.assertTrue(MediaSources.entry(level, pos) == -1 && !MediaSources.play(level, pos), "Empty, it plays nothing");

        h.assertTrue(MediaSources.insert(level, pos, new ItemStack(AudioFeature.CUSTOM_DISC.get())) == null,
                "It takes no custom disc");
        ItemStack disc = MediaDiscs.create(MediaDiscs.Kind.BLU_RAY, List.of(FIRST, SECOND));
        ItemStack before = MediaSources.insert(level, pos, disc);
        h.assertTrue(before != null && before.isEmpty(), "It held nothing before");
        h.assertTrue(MediaSources.playlist(level, pos).equals(List.of(FIRST, SECOND)), "It plays the disc's links");
        h.assertTrue(MediaSources.isPlaying(level, pos, false) && MediaSources.entry(level, pos) == 0, "From its first entry");
        h.assertTrue(started.equals(List.of(FIRST)), "Listeners heard it start: " + started);

        h.assertTrue(MediaSources.select(level, pos, 1) && MediaSources.entry(level, pos) == 1, "It plays the second entry");
        h.assertFalse(MediaSources.select(level, pos, 2), "It has no third");
        h.assertTrue(MediaSources.seek(level, pos, 30), "It goes thirty seconds in");
        h.assertTrue(MediaSources.previous(level, pos) && MediaSources.entry(level, pos) == 0, "Back to the first");
        h.assertTrue(MediaSources.hold(level, pos, true) && MediaSources.isPlaying(level, pos, true)
                && !MediaSources.isPlaying(level, pos, false), "Paused");
        h.assertTrue(MediaSources.play(level, pos), "Played on");
        h.assertTrue(MediaSources.setVolume(level, pos, .25f) && MediaSources.volume(level, pos) == .25f,
                "Its volume set: " + MediaSources.volume(level, pos));
        h.assertTrue(MediaSources.stop(level, pos) && !MediaSources.isPlaying(level, pos, true), "Stopped");
        // Pausing and playing on load nothing anew.
        h.assertTrue(started.equals(List.of(FIRST, SECOND, SECOND, FIRST)), "Each start and seek told: " + started);

        h.assertTrue(MediaDiscs.links(MediaSources.disc(level, pos)).equals(List.of(FIRST, SECOND)), "Its disc, read");
        ItemStack out = MediaSources.insert(level, pos, ItemStack.EMPTY);
        h.assertTrue(out != null && MediaDiscs.kind(out) == MediaDiscs.Kind.BLU_RAY, "Taken out, the disc comes back");
        h.assertTrue(MediaSources.playlist(level, pos).isEmpty() && MediaSources.disc(level, pos).isEmpty(), "Empty again");
        h.assertFalse(MediaSources.stop(level, h.absolutePos(new BlockPos(3, 2, 3))), "Nothing to stop where there is no source");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void speakersAndJukeboxesAreSetAsAQuillSetsThem(GameTestHelper h) {
        var level = h.getLevel();
        var reader = h.absolutePos(new BlockPos(1, 2, 1));
        var speaker = h.absolutePos(new BlockPos(3, 2, 1));
        level.setBlockAndUpdate(reader, AudioFeature.DISC_READER.get().defaultBlockState());
        level.setBlockAndUpdate(speaker, AudioFeature.SPEAKER.get().defaultBlockState());
        h.assertTrue(Speakers.speaker(level, reader) == null, "A disc reader is no speaker");
        h.assertTrue(Speakers.speaker(level, speaker).source() == null, "A speaker just placed is linked to nothing");
        h.assertFalse(Speakers.link(level, speaker, speaker, 1, Speakers.Channel.MIX), "A speaker is no source");
        h.assertTrue(Speakers.link(level, speaker, reader, .5f, Speakers.Channel.LEFT), "Linked to the reader");
        Speakers.Speaker set = Speakers.speaker(level, speaker);
        h.assertTrue(reader.equals(set.source()) && set.volume() == .5f && set.channel() == Speakers.Channel.LEFT, "As set: " + set);
        h.assertTrue(Speakers.link(level, speaker, null, 1, Speakers.Channel.MIX) && Speakers.speaker(level, speaker).source() == null,
                "Unlinked");

        var jukebox = h.absolutePos(new BlockPos(1, 2, 3));
        level.setBlockAndUpdate(jukebox, Blocks.JUKEBOX.defaultBlockState());
        h.assertTrue(Speakers.jukeboxArea(level, jukebox) == null && Speakers.jukeboxVolume(level, jukebox) == 1,
                "A jukebox plays at its default range");
        BoundingBox area = new BoundingBox(jukebox.getX() - 4, jukebox.getY(), jukebox.getZ() - 4,
                jukebox.getX() + 4, jukebox.getY() + 3, jukebox.getZ() + 4);
        h.assertTrue(Speakers.setJukeboxRange(level, jukebox, area, .75f), "Its range set");
        h.assertTrue(area.equals(Speakers.jukeboxArea(level, jukebox)) && Speakers.jukeboxVolume(level, jukebox) == .75f,
                "Read back in the world: " + Speakers.jukeboxArea(level, jukebox));
        h.assertFalse(Speakers.setJukeboxRange(level, jukebox, area.inflatedBy(Speakers.MAX_AREA), 1), "Too big an area");
        h.assertFalse(Speakers.setJukeboxRange(level, reader, null, 1), "A disc reader is no jukebox");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void displaysAndImageViewersAreSetAsAWrenchSetsThem(GameTestHelper h) {
        var level = h.getLevel();
        var player = h.absolutePos(new BlockPos(1, 2, 1));
        var reader = h.absolutePos(new BlockPos(1, 2, 3));
        var anchor = h.absolutePos(new BlockPos(6, 2, 3));
        level.setBlockAndUpdate(player, VideoFeature.VIDEO_PLAYER.get().defaultBlockState());
        level.setBlockAndUpdate(reader, AudioFeature.DISC_READER.get().defaultBlockState());
        level.setBlockAndUpdate(anchor, DisplayFeature.DISPLAY.get().defaultBlockState().setValue(DisplayBlock.FACING, Direction.NORTH));
        h.assertTrue(Displays.resize(level, anchor, 3, 2), "Resized");
        MediaSources.Screen screen = Displays.screen(level, anchor);
        h.assertTrue(screen != null && screen.width() == 3 && screen.height() == 2 && screen.facing() == Direction.NORTH,
                "Three by two, facing north: " + screen);
        BlockPos part = anchor.west();
        h.assertTrue(Displays.screen(level, part) != null, "Any of its blocks stands for it");
        h.assertFalse(Displays.link(level, part, reader), "A disc reader has no picture");
        h.assertTrue(Displays.link(level, part, player) && player.equals(Displays.source(level, anchor)), "Linked to the player");
        h.assertTrue(Displays.setLighting(level, anchor, .3f, .6f), "Its lighting set");
        Displays.Lighting lighting = Displays.lighting(level, anchor);
        h.assertTrue(lighting.glow() == .3f && lighting.light() == .6f, "Read back: " + lighting);
        h.assertTrue(Displays.link(level, anchor, null) && Displays.source(level, anchor) == null, "Unlinked");
        h.assertFalse(Displays.setImage(level, anchor, FIRST), "A display's picture is its source's");

        var viewer = h.absolutePos(new BlockPos(1, 2, 5));
        level.setBlockAndUpdate(viewer, DisplayFeature.IMAGE_VIEWER.get().defaultBlockState());
        h.assertTrue("".equals(Displays.image(level, viewer)), "An image viewer shows nothing at first");
        h.assertFalse(Displays.setImage(level, viewer, "https://example.com/a.png"), "Nor a host the server doesn't allow");
        h.assertTrue(Displays.setImage(level, viewer, " https://cdn.discordapp.com/a.png ")
                && "https://cdn.discordapp.com/a.png".equals(Displays.image(level, viewer)), "An allowed one, trimmed");
        h.assertTrue(Displays.lighting(level, viewer) == null, "An image viewer has no lighting");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void mixersAndEqualizersAreSetAsTheirFadersAre(GameTestHelper h) {
        var level = h.getLevel();
        var reader = h.absolutePos(new BlockPos(1, 2, 1));
        var mixer = h.absolutePos(new BlockPos(3, 2, 3));
        level.setBlockAndUpdate(reader, AudioFeature.DISC_READER.get().defaultBlockState());
        level.setBlockAndUpdate(mixer, AudioFeature.LINE_MIXER.get().defaultBlockState());
        level.getBlockState(mixer).getBlock().setPlacedBy(level, mixer, level.getBlockState(mixer), null, ItemStack.EMPTY);
        int channels = SoundDesks.channels(level, mixer);
        h.assertTrue(channels > 0, "A mixer has channels: " + channels);
        h.assertFalse(SoundDesks.plug(level, mixer, 0, mixer), "A mixer is not plugged into itself");
        h.assertTrue(SoundDesks.plug(level, mixer, 0, reader) && reader.equals(SoundDesks.input(level, mixer, 0)), "Plugged");
        h.assertFalse(SoundDesks.plug(level, mixer, channels, reader), "No channel past its last");
        h.assertTrue(SoundDesks.setFader(level, mixer, 0, .5f) && SoundDesks.fader(level, mixer, 0) == .5f, "Its fader moved");
        h.assertTrue(SoundDesks.setFader(level, mixer, SoundDesks.MASTER, .2f) && SoundDesks.fader(level, mixer, SoundDesks.MASTER) == .2f,
                "Its master moved");
        h.assertTrue(SoundDesks.plug(level, mixer, 0, null) && SoundDesks.input(level, mixer, 0) == null, "Unplugged");

        var equalizer = h.absolutePos(new BlockPos(1, 2, 5));
        level.setBlockAndUpdate(equalizer, VideoFeature.EQUALIZER.get().defaultBlockState());
        h.assertTrue(SoundDesks.equalizerGain(level, equalizer, 0) == 0, "Flat at first");
        h.assertTrue(SoundDesks.setEqualizerGain(level, equalizer, 1, 3.3f) && SoundDesks.equalizerGain(level, equalizer, 1) == 3.5f,
                "Set to a half dB");
        h.assertTrue(SoundDesks.setEqualizerGain(level, equalizer, 2, 99) && SoundDesks.equalizerGain(level, equalizer, 2) == SoundDesks.MAX_GAIN,
                "Kept within its reach");
        h.assertFalse(SoundDesks.setEqualizerGain(level, equalizer, SoundDesks.EQUALIZER_FADERS, 1), "No fader past its last");
        h.assertTrue(Float.isNaN(SoundDesks.equalizerGain(level, reader, 0)), "A disc reader is no equalizer");
        h.succeed();
    }

    @GameTest(template = "empty")
    public static void soundproofingLetsAQuarterThroughALayer(GameTestHelper h) {
        var level = h.getLevel();
        var from = h.absolutePos(new BlockPos(1, 2, 1)).getCenter();
        var to = h.absolutePos(new BlockPos(5, 2, 1)).getCenter();
        h.assertTrue(Soundproofing.transmission(level, from, to) == 1, "Through air, all of it");
        var wall = h.absolutePos(new BlockPos(3, 2, 1));
        level.setBlockAndUpdate(wall, SoundproofFeature.PANEL.get().against(Direction.WEST));
        double through = Soundproofing.transmission(level, from, to);
        h.assertTrue(through == .25, "Through a panel, a quarter: " + through);
        h.assertFalse(Soundproofing.sheeted(level, wall), "A panel is no sheet");
        h.succeed();
    }
}
