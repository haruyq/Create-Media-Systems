package org.haruyq.createmediasystems.advancement;

import java.util.Locale;

/**
 * Every custom advancement event triggered by Create: Media Systems.
 * Each constant's {@link #id()} matches the {@code event} condition in advancement JSONs.
 */
public enum CmsEvent {
    // Audio & Media
    PROBABLY_DOLBY_ATMOS,
    SPEAKER_SHAPES,
    KARAOKE_BOX,
    PA_ENGINEER,
    PARENTS_LIVING_ROOM,
    REWIND_WITH_PENCIL,
    DROP_THE_NEEDLE,
    CHIPMUNK_SPEED,
    NO_AUTO_RETURN,
    DJ_M_NAGA,

    // Video & Display
    LINK_DISPLAY,
    PAIR_REMOTE,
    DISPLAY_LARGE,
    DISPLAY_CINEMATIC_LIGHT,
    DR_ACOUSTICS,
    OSHI_ON_THE_WALL,
    PHYSICAL_MEDIA,
    ON_AIR,

    // Instruments
    FIRST_TONE,
    PLAY_MIDI_KEYBOARD,
    PLAY_PX_S1100,
    COAL_POWERED_PIANO,
    PLAY_GRAND_PIANO,
    CONCERT_HALL,
    WATCH_YOUR_FINGERS,
    FINAL_RECITAL,
    PLAY_MELODICA,
    PLAY_KEYTAR,
    PLAY_CUSTOM_KEYTAR,
    PLAY_STEELPAN,
    PLAY_DRUM_KIT,
    PLAY_FLUTE,
    PLAY_TRUMPET,
    PLAY_STRATOCASTER,
    ELECTRIC_AWAKENING,

    // Pedalboard & Guitar Amps
    GLOWING_FEET,
    NEAT_WIRING,
    LEGENDARY_METAL_ZONE,
    NO_ROOM_TO_STEP,
    NOISE_COMPLAINT,
    FOUR_CABLE_METHOD,
    NO_SOUND,
    OOPS_UNPLUGGED,

    // Lighting, Soundproofing & Broadcast
    LIGHTING_DESIGNER,
    LIGHT_AND_SOUND_SYNC,
    LOOK_AT_ME,
    ELECTRICITY_BILL,
    APPLY_SOUND_INSULATION_SHEET,
    PLACE_ACOUSTIC_PANEL,
    PLACE_SOUNDPROOF_DOOR,
    FM_STATION_OPEN,
    RADIO_IN_POCKET,
    BOOMBOX_GENERATION,
    SKYTREE,
    FIVE_PM_CHIME,
    REACH_800M,
    ROLLING_SIREN,

    // Portable, Launcher & Misc
    FULLY_CHARGED,
    SIGMA_BOY,
    EARDRUM_BREAKER,
    FORCED_LISTENING,
    AIM_ASSIST,
    MIND_BLOWING_MUSIC,
    GOOD_EARS,
    DO_NOT_RETUNE;

    private final String id = name().toLowerCase(Locale.ROOT);

    public String id() {
        return id;
    }
}
