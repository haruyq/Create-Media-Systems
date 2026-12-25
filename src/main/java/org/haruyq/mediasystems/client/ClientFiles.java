package org.haruyq.mediasystems.client;

import java.nio.file.Path;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsPlatform;

/** Where CMS keeps its files on this computer, all in the game directory. */
public final class ClientFiles {
    /** CMS's folder: its tools, VLC, WebRTC's library and cookies. */
    public static final Path DIR = MsPlatform.gameDir().resolve(MediaSystems.MOD_ID);
    /** Records' kept audio (see playback.AudioCache), beside DIR rather than in it, where it has always been. */
    public static final Path AUDIO_CACHE = MsPlatform.gameDir().resolve(MediaSystems.MOD_ID + "-cache");
    /** Displays' kept videos (see playback.VideoCache), beside DIR like the audio. */
    public static final Path VIDEO_CACHE = MsPlatform.gameDir().resolve(MediaSystems.MOD_ID + "-video-cache");

    private ClientFiles() {
    }
}
