package org.haruyq.mediasystems.playback;

import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.lwjgl.system.JNI;

/**
 * Dynamic binding for OpenAL Soft's {@code AL_SOFT_source_start_delay} extension ({@code alSourcePlayAtTimeSOFT}).
 * Avoids a compile-time dependency on {@code org.lwjgl.openal.SOFTSourceStartDelay}, which was introduced after
 * MC 1.20.1's LWJGL 3.3.1 while still using the native extension whenever OpenAL Soft provides it.
 */
public final class OpenAlStartDelay {
    private static volatile long cachedContext;
    private static volatile long cachedAddr;

    private OpenAlStartDelay() {
    }

    private static long address() {
        long context = ALC10.alcGetCurrentContext();
        if (context == 0L) {
            return 0L;
        }
        if (context == cachedContext) {
            return cachedAddr;
        }
        long resolved = AL10.alIsExtensionPresent("AL_SOFT_source_start_delay")
                ? AL10.alGetProcAddress("alSourcePlayAtTimeSOFT")
                : 0L;
        cachedAddr = resolved;
        cachedContext = context;
        return resolved;
    }

    /** Whether the current OpenAL context supports {@code AL_SOFT_source_start_delay}. */
    public static boolean isSupported() {
        return address() != 0L;
    }

    /** Calls {@code alSourcePlayAtTimeSOFT(source, startTime)}, falling back to {@code alSourcePlay} if unavailable. */
    public static void playAtTime(int source, long startTime) {
        long addr = address();
        if (addr != 0L) {
            JNI.callJV(source, startTime, addr);
        } else {
            AL10.alSourcePlay(source);
        }
    }
}
