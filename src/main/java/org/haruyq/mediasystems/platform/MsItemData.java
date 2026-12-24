package org.haruyq.mediasystems.platform;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
//? if >=1.21 {
import java.util.function.Supplier;
//?}

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import net.minecraft.core.NonNullList;
//? if >=1.21 {
import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.RegistryFriendlyByteBuf;
//?} else {
/*import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.item.Item;*/
//?}
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * Version- and loader-neutral item custom data storage.
 * On MC 1.21.1, backed directly by vanilla {@link DataComponentType}.
 * On MC 1.20.1, backed by {@code ItemStack} NBT compound entries serialized with the same {@link Codec}.
 */
public final class MsItemData {
    /** Handle to a registered item data key; implements {@code Supplier<DataComponentType<T>>} on MC 1.21.1. */
    //? if >=1.21 {
    public interface Key<T> extends Supplier<DataComponentType<T>> {
        ResourceLocation getId();

        @Override
        DataComponentType<T> get();
    }
    //?} else {
    /*public interface Key<T> {
        ResourceLocation getId();
    }*/
    //?}

    /**
     * Version-neutral replacement for MC 1.21's {@code ItemContainerContents}, preserving identical on-disk
     * and wire representation on MC 1.21.1.
     */
    public static final class ItemSlots {
        public static final ItemSlots EMPTY = new ItemSlots(List.of());
        private final List<ItemStack> items;

        private ItemSlots(List<ItemStack> items) {
            this.items = items;
        }

        public static ItemSlots of(List<ItemStack> stacks) {
            int lastNonEmpty = -1;
            for (int i = stacks.size() - 1; i >= 0; i--) {
                if (!stacks.get(i).isEmpty()) {
                    lastNonEmpty = i;
                    break;
                }
            }
            if (lastNonEmpty < 0) {
                return EMPTY;
            }
            List<ItemStack> copy = new ArrayList<>(lastNonEmpty + 1);
            for (int i = 0; i <= lastNonEmpty; i++) {
                ItemStack s = stacks.get(i);
                copy.add(s.isEmpty() ? ItemStack.EMPTY : s.copy());
            }
            return new ItemSlots(List.copyOf(copy));
        }

        public boolean isEmpty() {
            return items.isEmpty();
        }

        public List<ItemStack> rawItems() {
            return items;
        }

        public ItemStack copyOne() {
            return items.isEmpty() ? ItemStack.EMPTY : items.get(0).copy();
        }

        public void copyInto(NonNullList<ItemStack> target) {
            for (int i = 0; i < target.size(); i++) {
                ItemStack stack = i < items.size() ? items.get(i) : ItemStack.EMPTY;
                target.set(i, stack.copy());
            }
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof ItemSlots other) || items.size() != other.items.size()) return false;
            for (int i = 0; i < items.size(); i++) {
                if (!ItemStack.matches(items.get(i), other.items.get(i))) return false;
            }
            return true;
        }

        @Override
        public int hashCode() {
            int h = 1;
            for (ItemStack s : items) {
                //? if >=1.21 {
                h = 31 * h + ItemStack.hashItemAndComponents(s);
                //?} else {
                /*h = 31 * h + Objects.hash(Item.getId(s.getItem()), s.getCount(), s.getTag());*/
                //?}
            }
            return h;
        }
    }

    public interface Backend {
        //? if >=1.21 {
        <T> Key<T> register(String name, Codec<T> codec,
                            @Nullable PacketCodec<? super RegistryFriendlyByteBuf, T> syncCodec);
        //?} else {
        /*<T> Key<T> register(String name, Codec<T> codec,
                            @Nullable PacketCodec<? super FriendlyByteBuf, T> syncCodec);*/
        //?}

        Key<ItemSlots> registerSlots(String name);

        @Nullable
        <T> T get(ItemStack stack, Key<T> key);

        <T> T getOrDefault(ItemStack stack, Key<T> key, T fallback);

        boolean has(ItemStack stack, Key<?> key);

        <T> void set(ItemStack stack, Key<T> key, @Nullable T value);

        void remove(ItemStack stack, Key<?> key);

        java.util.Collection<Key<?>> allKeys();
    }

    private MsItemData() {
    }

    private static Backend backend() {
        return MsPlatform.services().itemData();
    }

    //? if >=1.21 {
    public static <T> Key<T> register(String name, Codec<T> codec,
                                      @Nullable PacketCodec<? super RegistryFriendlyByteBuf, T> syncCodec) {
        return backend().register(name, codec, syncCodec);
    }

    public static <T> Key<T> registerStream(String name, Codec<T> codec,
                                            net.minecraft.network.codec.StreamCodec<? super RegistryFriendlyByteBuf, T> syncCodec) {
        return backend().register(name, codec, PacketCodec.of(syncCodec::encode, syncCodec::decode));
    }
    //?} else {
    /*public static <T> Key<T> register(String name, Codec<T> codec,
                                      @Nullable PacketCodec<? super FriendlyByteBuf, T> syncCodec) {
        return backend().register(name, codec, syncCodec);
    }*/
    //?}

    public static <T> Key<T> registerPersistentOnly(String name, Codec<T> codec) {
        return backend().register(name, codec, null);
    }

    public static <T> net.minecraft.world.item.Item.Properties defaultValue(
            net.minecraft.world.item.Item.Properties properties, Key<T> key, T value) {
        //? if >=1.21 {
        return properties.component(key.get(), value);
        //?} else {
        /*return properties;*/
        //?}
    }

    public static Key<ItemSlots> registerSlots(String name) {
        return backend().registerSlots(name);
    }

    @Nullable
    public static <T> T get(ItemStack stack, Key<T> key) {
        return backend().get(stack, key);
    }

    public static <T> T getOrDefault(ItemStack stack, Key<T> key, T fallback) {
        return backend().getOrDefault(stack, key, fallback);
    }

    public static boolean has(ItemStack stack, Key<?> key) {
        return backend().has(stack, key);
    }

    public static <T> void set(ItemStack stack, Key<T> key, @Nullable T value) {
        backend().set(stack, key, value);
    }

    public static void remove(ItemStack stack, Key<?> key) {
        backend().remove(stack, key);
    }

    public static java.util.Collection<Key<?>> allKeys() {
        return backend().allKeys();
    }
}
