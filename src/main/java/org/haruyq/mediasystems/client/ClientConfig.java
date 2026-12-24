package org.haruyq.mediasystems.client;

import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** This computer's own settings. */
public final class ClientConfig {
    public static final String FILE_NAME = "cms-client.toml";

    /** Features add their own settings to it while they register (see ClientFeature), before the file is built. */
    public static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    public static final ModConfigSpec.IntValue AUDIO_CACHE_DAYS = BUILDER
            .comment("Days a record's audio (YouTube and the like) is kept on this computer after it last played, so it plays again without downloading. 0 keeps none.")
            .defineInRange("audioCacheDays", 7, 0, 365);
    public static final ModConfigSpec.IntValue AUDIO_CACHE_MEGABYTES = BUILDER
            .comment("Most disk space the kept audio may take, in MB; the longest unplayed goes first. 0 keeps none.")
            .defineInRange("audioCacheMegabytes", 512, 0, 1 << 20);
    public static final ModConfigSpec.IntValue VIDEO_CACHE_MEGABYTES = BUILDER
            .comment("Most disk space displays' kept videos may take, in MB; the longest unplayed goes first. 0 keeps none, and fetches no video ahead.")
            .defineInRange("videoCacheMegabytes", 5120, 0, 1 << 22);
    public static final ModConfigSpec.IntValue MAX_AUDIBLE_DISC_PROJECTIONS = BUILDER
            .comment("Nearest portable music sources (launched CDs, PartyBoxes) played at once on this computer, all kinds together. Every source's server playback clock keeps running, including outside this voice budget. Returning sources seek to their own current position.")
            .defineInRange("maxAudibleDiscProjections", 12, 1, 64);
    public static final ModConfigSpec.BooleanValue PIANO_NOTE_TRAILS = BUILDER
            .comment("Show colored rising notes above electronic keyboards in the world.")
            .define("pianoNoteTrails", true);
    public static final ModConfigSpec.IntValue PIANO_NOTE_SPEED = BUILDER
            .comment("Travel speed of the electronic keyboards' note lights, as a percentage.")
            .defineInRange("pianoNoteSpeed", 100, 25, 250);
    private static final ModConfigSpec.IntValue MAX_VIDEO_HEIGHT = BUILDER
            .comment("Tallest video (in pixels) displays pick when a page offers several, so this computer can decode it in time (4K AV1 can't be, in software, on most). 0 picks the best there is.")
            .defineInRange("maxVideoHeight", 1080, 0, 4320);
    public static final ModConfigSpec.BooleanValue YOUTUBE_COOKIES = BUILDER
            .comment("Take YouTube cookies from the VRCVideoCacher Cookies Exporter browser extension (127.0.0.1:9696), so yt-dlp plays displays' YouTube videos signed in. A throwaway account is safer: YouTube may restrict accounts used this way.")
            .define("youtubeCookies", true);
    public static final ModConfigSpec.ConfigValue<String> DISC_FFMPEG_PATH = BUILDER
            .comment("FFmpeg for disc sharing. The default 'ffmpeg', an empty value or an old managed path downloads the managed build for 64-bit Windows, Linux (x86_64/arm64) and macOS (x86_64/arm64), and falls back to PATH elsewhere. An external executable path overrides it; needs dvdvideo, H.264 and AC-3 support.")
            .define("discFfmpegPath", "ffmpeg");
    public static final ModConfigSpec.ConfigValue<String> DISC_FFPROBE_PATH = BUILDER
            .comment("FFprobe for disc titles. The default 'ffprobe' or an empty value uses the managed download on 64-bit Windows, Linux and macOS, and the ffprobe on PATH elsewhere. For a custom FFmpeg, set the FFprobe path from the same installation.")
            .define("discFfprobePath", "ffprobe");
    public static final ModConfigSpec.ConfigValue<String> DISC_DRIVE = BUILDER
            .comment("The real drive a disc drive emulator shows, like 'E:/'; a folder holding BDMV, VIDEO_TS or a CD image (.bin) works too. Empty takes the first optical drive of this computer with a disc in it.")
            .define("discDrive", "");
    public static final ModConfigSpec.ConfigValue<String> SCREEN_AUDIO_PATH = BUILDER
            .comment("cms-screen-audio helper binary, which takes the sound a screen or DJ share sends (an app's, the PC's, or a microphone's on Windows, Linux and macOS). Empty uses the one bundled with the mod; a path overrides it.")
            .define("screenAudioPath", "");
    public static final ModConfigSpec.ConfigValue<String> MIDI_DEVICE = BUILDER
            .comment("The MIDI input every instrument is played from, as its screen's MIDI button last picked it: the input's id, or 'off'. Empty, or an input not plugged in, takes the first input, and every input on a keyboard block. A part of a device's name, as this once held, takes the inputs whose names hold it.")
            .define("midiDevice", "");
    public static final ModConfigSpec.ConfigValue<String> DJ_MIDI_OUT = BUILDER
            .comment("The MIDI output a DDJ-FLX4 you host sends its in-game controls to, as a part of its name: a virtual port (loopMIDI) that your rekordbox has mapped as a controller. Empty sends them nowhere.")
            .define("djMidiOut", "loopMIDI");
    public static final ModConfigSpec.ConfigValue<String> DJ_SOUND_DEVICE = BUILDER
            .comment("Where a DDJ-FLX4 you host takes its sound from. Empty takes what rekordbox itself plays (Windows 11); the id of a capture device, as 'cms-screen-audio.exe list' prints it, takes that device instead, for a rekordbox whose sound the first way does not reach.")
            .define("djSoundDevice", "");
    public static final ModConfigSpec.BooleanValue SPATIAL_ACOUSTICS_ENABLED = BUILDER
            .comment("Use CMS's built-in 48 kHz spatial audio mixer and physical room acoustics engine (unlimited speakers via a single master output, directional early reflections, 16ch FDN room reverb, 3-band soundproofing/diffraction). Set false to fall back to legacy OpenAL + Sound Physics Remastered.")
            .define("spatialAcousticsEnabled", true);
    public static final ModConfigSpec.ConfigValue<String> SPATIAL_AUDIO_BACKEND = BUILDER
            .comment("Output backend for CMS's spatial audio mixer: 'openal' (default: 1 fixed OpenAL stereo source, ~25 ms latency, follows Minecraft audio device) or 'direct_line' (0 OpenAL sources, ~10 ms ultra-low-latency JavaSound line for live instruments).")
            .define("spatialAudioBackend", "openal");
    public static final ModConfigSpec.IntValue SPATIAL_MAX_VOICES = BUILDER
            .comment("Maximum individual 3D speaker voices rendered simultaneously (Tier 2). Audible speakers beyond this cap automatically merge into spatial cluster voices (Tier 3) with zero dropouts.")
            .defineInRange("spatialMaxVoices", 48, 16, 96);
    public static final ModConfigSpec.IntValue SPATIAL_MAX_ACTIVE_STREAMS = BUILDER
            .comment("Maximum simultaneous distinct decoded CMS media streams (Tier 0 virtualization cap). Distant or fully soundproofed streams pause decoding automatically while preserving their server playback clock.")
            .defineInRange("spatialMaxActiveStreams", 24, 2, 128);
    public static final ModConfigSpec.BooleanValue SPATIAL_PROPAGATION_DELAY = BUILDER
            .comment("Enable experimental speed-of-sound propagation delay (343 m/s) for distant speakers. Disabled by default so sprinting/flying around music speakers never introduces Doppler pitch shift or comb-filtering.")
            .define("spatialSpeedOfSoundDelay", false);
    public static final ModConfigSpec.IntValue SPATIAL_VIDEO_MAX_DELAY_MS = BUILDER
            .comment("Maximum propagation delay in milliseconds applied to video-linked displays to preserve lip-sync (0 = none, 40 = balanced default, 350 = pure physical speed of sound).")
            .defineInRange("spatialVideoMaxDelayMs", 40, 0, 350);
    public static final ModConfigSpec.DoubleValue SPATIAL_REVERB_SCALE = BUILDER
            .comment("Overall wet level multiplier for CMS room acoustics (early reflections and late reverberation). 0 = dry, 1 = physically calibrated default.")
            .defineInRange("spatialReverbScale", 1.0, 0.0, 2.0);

    private static volatile ModConfigSpec spec;

    private ClientConfig() {
    }

    /** After every feature has added its settings. */
    public static void register(ModContainer container) {
        spec = BUILDER.build();
        container.registerConfig(ModConfig.Type.CLIENT, spec, FILE_NAME);
    }

    public static boolean isLoaded() {
        ModConfigSpec current = spec;
        return current != null && current.isLoaded();
    }

    /** The tallest picture to play: {@code disc}'s, or this computer's limit (maxVideoHeight) if lower. */
    public static int maxHeight(int disc) {
        int own = MAX_VIDEO_HEIGHT.get();
        return own <= 0 ? disc : disc <= 0 ? own : Math.min(own, disc);
    }
}
