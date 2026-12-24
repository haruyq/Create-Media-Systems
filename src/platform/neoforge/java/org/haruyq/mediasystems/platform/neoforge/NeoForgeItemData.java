package org.haruyq.mediasystems.platform.neoforge;

import java.util.ArrayList;
import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

final class NeoForgeItemData implements MsItemData.Backend {
    private final DeferredRegister.DataComponents register = NeoForgePlatformServices.track(
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, MediaSystems.MOD_ID));
    private final List<MsItemData.Key<?>> keys = new ArrayList<>();

    private static final Codec<MsItemData.ItemSlots> SLOTS_CODEC = ItemContainerContents.CODEC.xmap(
            NeoForgeItemData::fromVanilla, NeoForgeItemData::toVanilla);
    private static final StreamCodec<RegistryFriendlyByteBuf, MsItemData.ItemSlots> SLOTS_STREAM_CODEC =
            ItemContainerContents.STREAM_CODEC.map(NeoForgeItemData::fromVanilla, NeoForgeItemData::toVanilla);

    private static MsItemData.ItemSlots fromVanilla(ItemContainerContents contents) {
        List<ItemStack> items = new ArrayList<>();
        contents.nonEmptyStream().forEach(items::add);
        // Preserve slot indices faithfully
        int slots = contents.getSlots();
        if (slots <= 0) {
            return MsItemData.ItemSlots.EMPTY;
        }
        List<ItemStack> indexed = new ArrayList<>(slots);
        for (int i = 0; i < slots; i++) {
            indexed.add(contents.getStackInSlot(i));
        }
        return MsItemData.ItemSlots.of(indexed);
    }

    private static ItemContainerContents toVanilla(MsItemData.ItemSlots slots) {
        return slots.isEmpty() ? ItemContainerContents.EMPTY : ItemContainerContents.fromItems(slots.rawItems());
    }

    private record NeoKey<T>(DeferredHolder<DataComponentType<?>, DataComponentType<T>> holder)
            implements MsItemData.Key<T> {
        @Override
        public ResourceLocation getId() {
            return holder.getId();
        }

        @Override
        public DataComponentType<T> get() {
            return holder.get();
        }
    }

    DeferredRegister.DataComponents deferredRegister() {
        return register;
    }

    @Override
    public <T> MsItemData.Key<T> register(String name, Codec<T> codec,
                                          @Nullable PacketCodec<? super RegistryFriendlyByteBuf, T> syncCodec) {
        DeferredHolder<DataComponentType<?>, DataComponentType<T>> holder = register.registerComponentType(name, b -> {
            b.persistent(codec);
            if (syncCodec != null) {
                b.networkSynchronized(StreamCodec.of(syncCodec::encode, syncCodec::decode));
            }
            return b;
        });
        NeoKey<T> key = new NeoKey<>(holder);
        keys.add(key);
        return key;
    }

    @Override
    public MsItemData.Key<MsItemData.ItemSlots> registerSlots(String name) {
        DeferredHolder<DataComponentType<?>, DataComponentType<MsItemData.ItemSlots>> holder =
                register.registerComponentType(name, b -> b.persistent(SLOTS_CODEC)
                        .networkSynchronized(SLOTS_STREAM_CODEC));
        NeoKey<MsItemData.ItemSlots> key = new NeoKey<>(holder);
        keys.add(key);
        return key;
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
    public java.util.Collection<MsItemData.Key<?>> allKeys() {
        return java.util.Collections.unmodifiableList(keys);
    }
}
