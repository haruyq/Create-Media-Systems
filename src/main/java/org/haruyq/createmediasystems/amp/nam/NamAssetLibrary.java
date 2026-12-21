package org.haruyq.createmediasystems.amp.nam;

import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Thread-safe loader and cache for built-in bundled {@code .nam} amplifier models and 48 kHz {@code .wav} cabinet IRs
 * stored under {@code /assets/create_media_systems/nam/} and {@code /assets/create_media_systems/ir/}.
 */
public final class NamAssetLibrary {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String BUILTIN_PREFIX = "builtin:";

    private static final Map<String, NamModel> NAM_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, float[]> IR_CACHE = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> FAILED_KEYS = new ConcurrentHashMap<>();

    private NamAssetLibrary() {
    }

    public static void clearCaches() {
        NAM_CACHE.clear();
        IR_CACHE.clear();
        FAILED_KEYS.clear();
    }

    @Nullable
    public static NamModel getNam(String key) {
        if (key == null || key.isEmpty()) return null;
        NamModel cached = NAM_CACHE.get(key);
        if (cached != null) return cached;
        if (FAILED_KEYS.containsKey("nam:" + key)) return null;

        try {
            String name = key.startsWith(BUILTIN_PREFIX) ? key.substring(BUILTIN_PREFIX.length()) : key;
            if (!name.endsWith(".nam")) name = name + ".nam";
            String resource = "/assets/" + CreateMediaSystems.MOD_ID + "/nam/" + name;
            try (InputStream in = NamAssetLibrary.class.getResourceAsStream(resource)) {
                if (in == null) {
                    FAILED_KEYS.put("nam:" + key, Boolean.TRUE);
                    return null;
                }
                NamModel loaded = NamLoader.load(in);
                NAM_CACHE.put(key, loaded);
                return loaded;
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load built-in NAM model '{}': {}", key, e.getMessage());
            FAILED_KEYS.put("nam:" + key, Boolean.TRUE);
            return null;
        }
    }

    @Nullable
    public static float[] getIr(String key) {
        if (key == null || key.isEmpty()) return null;
        float[] cached = IR_CACHE.get(key);
        if (cached != null) return cached;
        if (FAILED_KEYS.containsKey("ir:" + key)) return null;

        try {
            String name = key.startsWith(BUILTIN_PREFIX) ? key.substring(BUILTIN_PREFIX.length()) : key;
            if (!name.endsWith(".wav")) name = name + ".wav";
            String resource = "/assets/" + CreateMediaSystems.MOD_ID + "/ir/" + name;
            try (InputStream in = NamAssetLibrary.class.getResourceAsStream(resource)) {
                if (in == null) {
                    FAILED_KEYS.put("ir:" + key, Boolean.TRUE);
                    return null;
                }
                float[] loaded = WavIrLoader.load(in);
                IR_CACHE.put(key, loaded);
                return loaded;
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to load built-in cabinet IR '{}': {}", key, e.getMessage());
            FAILED_KEYS.put("ir:" + key, Boolean.TRUE);
            return null;
        }
    }
}
