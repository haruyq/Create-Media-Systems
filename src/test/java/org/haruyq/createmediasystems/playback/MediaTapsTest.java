package org.haruyq.createmediasystems.playback;

import static org.junit.jupiter.api.Assertions.*;

import org.haruyq.createmediasystems.stream.Streams;

import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;

class MediaTapsTest {
    /** Keeps what it was offered. */
    static final class Recorder implements MediaTap {
        int samples;
        int clears;
        long lastPts;
        byte[] last = new byte[0];

        @Override
        public void sound(byte[] pcm, int count, int channels, long pts) {
            samples += count;
            last = pcm.clone();
            lastPts = pts;
        }

        @Override
        public void clear() {
            clears++;
        }
    }

    private static byte[] mono(int samples) {
        byte[] mono = new byte[samples * 2];
        for (int i = 0; i < samples; i++) {
            short value = (short) (i % 1000 + 1);
            mono[i * 2] = (byte) value;
            mono[i * 2 + 1] = (byte) (value >> 8);
        }
        return mono;
    }

    @Test
    void aGapInWhatATapIsOfferedStartsItOver() {
        MediaTaps taps = new MediaTaps(() -> 0);
        Recorder tap = taps.get(Recorder.class, Recorder::new);
        taps.sound(mono(10), 10, 1, 0);
        assertEquals(10, tap.samples);
        taps.sound(mono(10), 10, 1, 1_000_000);
        assertEquals(1, tap.clears, "a gap starts it over");
        assertSame(tap, taps.get(Recorder.class, Recorder::new));
    }

    @Test
    void aSourceHasNoRelayOnceItsLastRelayCloses() {
        BlockPos source = new BlockPos(12, 34, 56);
        MediaTaps taps = new MediaTaps(() -> 0);
        MediaTaps.Relay relay = new MediaTaps.Relay() {
            @Override public Streams.Channel channel() { return Streams.Channel.MIX; }
            @Override public String track() { return "track"; }
            @Override public MediaTaps taps() { return taps; }
            @Override public double heardSeconds(long now) { return 0; }
        };
        MediaTaps.open(source, relay);
        try {
            assertEquals(1, MediaTaps.relays(source).size());
            assertEquals("track", MediaTaps.relays(source).getFirst().track());
        } finally {
            MediaTaps.close(source, relay);
        }
        assertTrue(MediaTaps.relays(source).isEmpty());
    }
}
