package org.haruyq.mediasystems.platform.fabric;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsConfig;
import org.jetbrains.annotations.Nullable;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.toml.TomlFormat;

import fuzs.forgeconfigapiport.fabric.api.neoforge.v4.NeoForgeConfigRegistry;
import fuzs.forgeconfigapiport.fabric.api.neoforge.v4.NeoForgeModConfigEvents;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;

/** Fabric 1.21.1 config backend powered by Ponder's bundled ForgeConfigAPIPort (NeoForge v4). */
public final class FabricConfig {
    private FabricConfig() {
    }

    static final class BuilderImpl implements MsConfig.Builder {
        private final ModConfigSpec.Builder delegate = new ModConfigSpec.Builder();

        @Override
        public MsConfig.Builder comment(String comment) {
            delegate.comment(comment);
            return this;
        }

        @Override
        public MsConfig.BooleanValue define(String key, boolean defaultValue) {
            ModConfigSpec.BooleanValue raw = delegate.define(key, defaultValue);
            return new MsConfig.BooleanValue() {
                @Override public Boolean get() { return raw.get(); }
                @Override public boolean getAsBoolean() { return raw.getAsBoolean(); }
                @Override public void set(Boolean value) { raw.set(value); }
                @Override public void save() { raw.save(); }
            };
        }

        @Override
        public MsConfig.Value<String> define(String key, String defaultValue) {
            return wrap(delegate.define(key, defaultValue));
        }

        @Override
        public MsConfig.IntValue defineInRange(String key, int defaultValue, int min, int max) {
            ModConfigSpec.IntValue raw = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.IntValue() {
                @Override public Integer get() { return raw.get(); }
                @Override public int getAsInt() { return raw.getAsInt(); }
                @Override public void set(Integer value) { raw.set(value); }
                @Override public void save() { raw.save(); }
            };
        }

        @Override
        public MsConfig.DoubleValue defineInRange(String key, double defaultValue, double min, double max) {
            ModConfigSpec.DoubleValue raw = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.DoubleValue() {
                @Override public Double get() { return raw.get(); }
                @Override public double getAsDouble() { return raw.getAsDouble(); }
                @Override public void set(Double value) { raw.set(value); }
                @Override public void save() { raw.save(); }
            };
        }

        @Override
        public <E extends Enum<E>> MsConfig.EnumValue<E> defineEnum(String key, E defaultValue) {
            ModConfigSpec.EnumValue<E> raw = delegate.defineEnum(key, defaultValue);
            return new MsConfig.EnumValue<>() {
                @Override public E get() { return raw.get(); }
                @Override public void set(E value) { raw.set(value); }
                @Override public void save() { raw.save(); }
            };
        }

        @Override
        public MsConfig.Value<List<? extends String>> defineListAllowEmpty(
                String key, List<String> defaultValue, Supplier<String> elementSupplier, Predicate<Object> validator) {
            return wrap(delegate.defineListAllowEmpty(key, defaultValue, elementSupplier, validator));
        }

        @Override
        public MsConfig.Spec build() {
            return new SpecImpl(delegate.build());
        }

        private static <T> MsConfig.Value<T> wrap(ModConfigSpec.ConfigValue<T> raw) {
            return new MsConfig.Value<>() {
                @Override public T get() { return raw.get(); }
                @Override public void set(T value) { raw.set(value); }
                @Override public void save() { raw.save(); }
            };
        }
    }

    private static final class SpecImpl implements MsConfig.Spec {
        private final ModConfigSpec spec;
        private volatile ModConfig modConfig;

        SpecImpl(ModConfigSpec spec) {
            this.spec = spec;
        }

        @Override
        public boolean isLoaded() {
            return spec.isLoaded();
        }

        @Override
        public void save() {
            spec.save();
        }

        @Override
        public void register(MsConfig.Side side, String fileName, @Nullable Runnable onReload) {
            ModConfig.Type type = side == MsConfig.Side.CLIENT ? ModConfig.Type.CLIENT : ModConfig.Type.SERVER;
            this.modConfig = NeoForgeConfigRegistry.INSTANCE.register(MediaSystems.MOD_ID, type, spec, fileName);
            if (onReload != null) {
                NeoForgeModConfigEvents.reloading(MediaSystems.MOD_ID).register(config -> {
                    if (config.getSpec() == spec) {
                        onReload.run();
                    }
                });
            }
        }

        private ModConfig requireConfig() {
            ModConfig cfg = modConfig;
            if (cfg == null) {
                throw new IllegalStateException("Config spec not registered yet");
            }
            return cfg;
        }

        @Override
        public Path filePath() {
            return requireConfig().getFullPath();
        }

        @Override
        public boolean reloadFromDisk() throws IOException {
            try {
                CommentedConfig fresh = TomlFormat.instance().createParser()
                        .parse(requireConfig().getFullPath(), FileNotFoundAction.THROW_ERROR);
                return apply(fresh);
            } catch (RuntimeException e) {
                throw new IOException(e.getMessage(), e);
            }
        }

        @Override
        public boolean applyToml(String toml) {
            return apply(TomlFormat.instance().createParser().parse(toml));
        }

        @Override
        public String toToml() {
            return TomlFormat.instance().createWriter().writeToString(requireConfig().getLoadedConfig().config());
        }

        private boolean apply(CommentedConfig fresh) {
            if (!spec.isCorrect(fresh)) {
                return false;
            }
            requireConfig().getLoadedConfig().config().putAll(fresh);
            spec.afterReload();
            return true;
        }
    }
}
