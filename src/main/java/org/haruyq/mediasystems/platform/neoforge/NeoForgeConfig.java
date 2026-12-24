package org.haruyq.mediasystems.platform.neoforge;

import java.io.IOException;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsConfig;

import com.electronwill.nightconfig.core.CommentedConfig;
import com.electronwill.nightconfig.core.file.FileNotFoundAction;
import com.electronwill.nightconfig.toml.TomlFormat;

import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.config.ModConfigs;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;

final class NeoForgeConfig {
    private NeoForgeConfig() {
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
            ModConfigSpec.BooleanValue v = delegate.define(key, defaultValue);
            return new MsConfig.BooleanValue() {
                @Override public Boolean get() { return v.get(); }
                @Override public boolean getAsBoolean() { return v.getAsBoolean(); }
                @Override public void set(Boolean value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.Value<String> define(String key, String defaultValue) {
            ModConfigSpec.ConfigValue<String> v = delegate.define(key, defaultValue);
            return wrap(v);
        }

        @Override
        public MsConfig.IntValue defineInRange(String key, int defaultValue, int min, int max) {
            ModConfigSpec.IntValue v = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.IntValue() {
                @Override public Integer get() { return v.get(); }
                @Override public int getAsInt() { return v.getAsInt(); }
                @Override public void set(Integer value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.DoubleValue defineInRange(String key, double defaultValue, double min, double max) {
            ModConfigSpec.DoubleValue v = delegate.defineInRange(key, defaultValue, min, max);
            return new MsConfig.DoubleValue() {
                @Override public Double get() { return v.get(); }
                @Override public double getAsDouble() { return v.getAsDouble(); }
                @Override public void set(Double value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public <E extends Enum<E>> MsConfig.EnumValue<E> defineEnum(String key, E defaultValue) {
            ModConfigSpec.EnumValue<E> v = delegate.defineEnum(key, defaultValue);
            return new MsConfig.EnumValue<>() {
                @Override public E get() { return v.get(); }
                @Override public void set(E value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }

        @Override
        public MsConfig.Value<List<? extends String>> defineListAllowEmpty(String key, List<String> defaultValue,
                Supplier<String> elementSupplier, Predicate<Object> validator) {
            ModConfigSpec.ConfigValue<List<? extends String>> v =
                    delegate.defineListAllowEmpty(key, defaultValue, elementSupplier, validator);
            return wrap(v);
        }

        @Override
        public MsConfig.Spec build() {
            return new SpecImpl(delegate.build());
        }

        private static <T> MsConfig.Value<T> wrap(ModConfigSpec.ConfigValue<T> v) {
            return new MsConfig.Value<>() {
                @Override public T get() { return v.get(); }
                @Override public void set(T value) { v.set(value); }
                @Override public void save() { v.save(); }
            };
        }
    }

    private static final class SpecImpl implements MsConfig.Spec {
        private final ModConfigSpec spec;
        private ModConfig.Type type;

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
        public void register(MsConfig.Side side, String fileName, Runnable onReload) {
            this.type = side == MsConfig.Side.CLIENT ? ModConfig.Type.CLIENT : ModConfig.Type.SERVER;
            NeoForgePlatformServices.modContainer().registerConfig(this.type, spec, fileName);
            if (onReload != null) {
                NeoForgePlatformServices.modBus().addListener((ModConfigEvent.Reloading event) -> {
                    if (event.getConfig().getSpec() == spec) {
                        onReload.run();
                    }
                });
            }
        }

        private ModConfig file() {
            return ModConfigs.getModConfigs(MediaSystems.MOD_ID).stream()
                    .filter(c -> c.getType() == type)
                    .findFirst()
                    .orElseThrow();
        }

        @Override
        public java.nio.file.Path filePath() {
            return file().getFullPath();
        }

        @Override
        public boolean reloadFromDisk() throws IOException {
            try {
                CommentedConfig fresh = TomlFormat.instance().createParser()
                        .parse(file().getFullPath(), FileNotFoundAction.THROW_ERROR);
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
            return TomlFormat.instance().createWriter().writeToString(file().getLoadedConfig().config());
        }

        private boolean apply(CommentedConfig fresh) {
            if (!spec.isCorrect(fresh)) {
                return false;
            }
            file().getLoadedConfig().config().putAll(fresh);
            spec.afterReload();
            return true;
        }
    }
}
