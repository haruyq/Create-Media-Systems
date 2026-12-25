package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.Supplier;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;

/** Fabric 1.21.1 implementation of {@link MsItemData.Backend} using vanilla {@link DataComponentType}. */
public final class FabricItemData implements MsItemData.Backend {
    private static final List<KeyImpl<?>> KEYS = new ArrayList<>();
    private static boolean flushed;

    public static void registerAll() {
        List<KeyImpl<?>> snapshot;
        synchronized (KEYS) {
            flushed = true;
            snapshot = new ArrayList<>(KEYS);
        }
        for (KeyImpl<?> key : snapshot) {
            key.ensureRegistered();
        }
    }

    private static MsItemData.ItemSlots fromContainer(ItemContainerContents contents) {
        return MsItemData.ItemSlots.of(contents.stream().toList());
    }

    private static ItemContainerContents toContainer(MsItemData.ItemSlots slots) {
        return slots.isEmpty() ? ItemContainerContents.EMPTY : ItemContainerContents.fromItems(slots.rawItems());
    }

    private static <T> KeyImpl<T> registerKey(String name, Supplier<DataComponentType<T>> factory) {
        ResourceLocation id = MediaSystems.id(name);
        KeyImpl<T> key = new KeyImpl<>(id, factory);
        synchronized (KEYS) {
            KEYS.add(key);
            if (flushed) {
                key.ensureRegistered();
            }
        }
        return key;
    }

    @Override
    public <T> MsItemData.Key<T> register(
            String name, Codec<T> codec, @Nullable PacketCodec<? super RegistryFriendlyByteBuf, T> syncCodec) {
        return registerKey(name, () -> {
            DataComponentType.Builder<T> builder = DataComponentType.<T>builder().persistent(codec);
            if (syncCodec != null) {
                builder.networkSynchronized(StreamCodec.of(syncCodec::encode, syncCodec::decode));
            }
            return builder.build();
        });
    }

    @Override
    public MsItemData.Key<MsItemData.ItemSlots> registerSlots(String name) {
        return registerKey(name, () -> DataComponentType.<MsItemData.ItemSlots>builder()
                .persistent(ItemContainerContents.CODEC.xmap(
                        FabricItemData::fromContainer, FabricItemData::toContainer))
                .networkSynchronized(ItemContainerContents.STREAM_CODEC.map(
                        FabricItemData::fromContainer, FabricItemData::toContainer))
                .build());
    }

    @Override
    @Nullable
    public <T> T get(ItemStack stack, MsItemData.Key<T> key) {
        return stack.get(key.get());
    }

    @Override
    public <T> T getOrDefault(ItemStack stack, MsItemData.Key<T> key, T fallback) {
        return stack.getOrDefault(key.get(), fallback);
    }

    @Override
    public boolean has(ItemStack stack, MsItemData.Key<?> key) {
        return stack.has(key.get());
    }

    @Override
    public <T> void set(ItemStack stack, MsItemData.Key<T> key, @Nullable T value) {
        if (value == null) {
            stack.remove(key.get());
        } else {
            stack.set(key.get(), value);
        }
    }

    @Override
    public void remove(ItemStack stack, MsItemData.Key<?> key) {
        stack.remove(key.get());
    }

    @Override
    public Collection<MsItemData.Key<?>> allKeys() {
        return Collections.unmodifiableList(KEYS);
    }

    private static final class KeyImpl<T> implements MsItemData.Key<T> {
        private final ResourceLocation id;
        private final Supplier<DataComponentType<T>> factory;
        private DataComponentType<T> type;

        KeyImpl(ResourceLocation id, Supplier<DataComponentType<T>> factory) {
            this.id = id;
            this.factory = factory;
        }

        void ensureRegistered() {
            if (type == null) {
                type = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE, id, factory.get());
            }
        }

        @Override
        public ResourceLocation getId() {
            return id;
        }

        @Override
        public DataComponentType<T> get() {
            ensureRegistered();
            return type;
        }
    }
}
