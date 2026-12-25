package org.haruyq.mediasystems.platform;

import java.io.IOException;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Loader-agnostic TOML configuration facade backed by NeoForge {@code ModConfigSpec} (1.21.1 NeoForge),
 * Forge {@code ForgeConfigSpec} (1.20.1 Forge), or Forge Config API Port bundled via Ponder (1.21.1/1.20.1 Fabric).
 */
public final class MsConfig {
    public enum Side {
        CLIENT,
        SERVER
    }

    public interface Value<T> extends Supplier<T> {
        @Override
        T get();

        void set(T value);

        void save();
    }

    public interface IntValue extends Value<Integer> {
        int getAsInt();
    }

    public interface BooleanValue extends Value<Boolean> {
        boolean getAsBoolean();
    }

    public interface DoubleValue extends Value<Double> {
        double getAsDouble();
    }

    public interface EnumValue<E extends Enum<E>> extends Value<E> {
    }

    public interface Builder {
        Builder comment(String comment);

        BooleanValue define(String key, boolean defaultValue);

        Value<String> define(String key, String defaultValue);

        IntValue defineInRange(String key, int defaultValue, int min, int max);

        DoubleValue defineInRange(String key, double defaultValue, double min, double max);

        <E extends Enum<E>> EnumValue<E> defineEnum(String key, E defaultValue);

        Value<List<? extends String>> defineListAllowEmpty(String key, List<String> defaultValue,
                                                           Supplier<String> elementSupplier, Predicate<Object> validator);

        Spec build();
    }

    public interface Spec {
        boolean isLoaded();

        void save();

        /** Registers this spec with the active mod loader and invokes {@code onReload} when reloaded from disk. */
        void register(Side side, String fileName, Runnable onReload);

        /** Full path of the backing config file on disk. */
        java.nio.file.Path filePath();

        /** Re-reads the config file from disk, validates and applies it; returns false if invalid. */
        boolean reloadFromDisk() throws IOException;

        /** Validates and applies a TOML document received from the server; returns false if invalid. */
        boolean applyToml(String toml);

        /** Serializes the currently loaded config as a TOML string for syncing to clients. */
        String toToml();
    }

    private MsConfig() {
    }

    public static Builder builder() {
        return MsPlatform.services().createConfigBuilder();
    }
}
