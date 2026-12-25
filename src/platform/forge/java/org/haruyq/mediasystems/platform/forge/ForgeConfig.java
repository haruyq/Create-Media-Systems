package org.haruyq.mediasystems.platform.forge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.haruyq.mediasystems.platform.MsConfig;
import org.jetbrains.annotations.Nullable;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.toml.TomlFormat;

import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.event.config.ModConfigEvent;

final class ForgeConfig {
    private ForgeConfig() {
    }

    static final class BuilderImpl implements MsConfig.Builder {
        private final ForgeConfigSpec.Builder delegate = new ForgeConfigSpec.Builder();

        @Override
        public MsConfig.Builder comment(String comment) {
            delegate.comment(comment);
            return this;
        }

        @Override
        public MsConfig.BooleanValue define(String key, boolean defaultValue) {
            ForgeConfigSpec.BooleanValue v = delegate.define(key, defaultValue);
            return new MsConfig.BooleanValue() {
                @Override public Boolean get() { return v.get(); }
                @Override public boolean getAsBoolean() { return v.get(); }
                @Override public void set(Boolean value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.Value<String> define(String key, String defaultValue) {
            return wrap(delegate.define(key, defaultValue));
        }

        @Override
        public MsConfig.IntValue defineInRange(String key, int defaultValue, int min, int max) {
            ForgeConfigSpec.IntValue v = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.IntValue() {
                @Override public Integer get() { return v.get(); }
                @Override public int getAsInt() { return v.get(); }
                @Override public void set(Integer value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.DoubleValue defineInRange(String key, double defaultValue, double min, double max) {
            ForgeConfigSpec.DoubleValue v = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.DoubleValue() {
                @Override public Double get() { return v.get(); }
                @Override public double getAsDouble() { return v.get(); }
                @Override public void set(Double value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public <E extends Enum<E>> MsConfig.EnumValue<E> defineEnum(String key, E defaultValue) {
            ForgeConfigSpec.EnumValue<E> v = delegate.defineEnum(key, defaultValue);
            return new MsConfig.EnumValue<>() {
                @Override public E get() { return v.get(); }
                @Override public void set(E value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.Value<List<? extends String>> defineListAllowEmpty(
                String key, List<String> defaultValue, Supplier<String> elementSupplier, Predicate<Object> validator) {
            return wrap(delegate.defineListAllowEmpty(key, defaultValue, validator));
        }

        @Override
        public MsConfig.Spec build() {
            return new SpecImpl(delegate.build());
        }

        private static <T> MsConfig.Value<T> wrap(ForgeConfigSpec.ConfigValue<T> v) {
            return new MsConfig.Value<>() {
                @Override public T get() { return v.get(); }
                @Override public void set(T value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }
    }

    private static final class SpecImpl implements MsConfig.Spec {
        private final ForgeConfigSpec spec;
        private volatile ModConfig modConfig;

        SpecImpl(ForgeConfigSpec spec) {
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
            ModLoadingContext.get().registerConfig(type, spec, fileName);
            ForgePlatformServices.modBus().addListener((ModConfigEvent.Loading event) -> {
                if (event.getConfig().getSpec() == spec) {
                    this.modConfig = event.getConfig();
                }
            });
            ForgePlatformServices.modBus().addListener((ModConfigEvent.Reloading event) -> {
                if (event.getConfig().getSpec() == spec) {
                    this.modConfig = event.getConfig();
                    if (onReload != null) {
                        onReload.run();
                    }
                }
            });
        }

        private ModConfig requireConfig() {
            ModConfig cfg = modConfig;
            if (cfg == null) {
                throw new IllegalStateException("Config spec not loaded yet");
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
            return TomlFormat.instance().createWriter().writeToString(requireConfig().getConfigData());
        }

        private boolean apply(CommentedConfig fresh) {
            if (!spec.isCorrect(fresh)) {
                return false;
            }
            requireConfig().getConfigData().putAll(fresh);
            spec.afterReload();
            return true;
        }
    }
}
