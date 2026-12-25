package org.haruyq.mediasystems.playback;

import java.util.concurrent.CompletableFuture;

import net.minecraft.client.resources.sounds.Sound;
import net.minecraft.client.sounds.AudioStream;
import net.minecraft.client.sounds.SoundBufferLibrary;

/**
 * Loader-portable marker for custom streaming {@code SoundInstance}s.
 * NeoForge and Forge invoke {@link #getStream} natively via their {@code SoundInstance} extension;
 * Fabric dispatches to it from {@code FabricSoundEngineMixin}.
 */
public interface CustomAudioStreamSound {
    CompletableFuture<AudioStream> getStream(SoundBufferLibrary buffers, Sound sound, boolean looping);
}
