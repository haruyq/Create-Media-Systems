package org.haruyq.mediasystems.platform.legacy120;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.items.power.BatteryItem;
import org.haruyq.mediasystems.items.power.PowerFeature;
import org.haruyq.mediasystems.platform.MsItemData;
import org.haruyq.mediasystems.platform.PacketCodec;
import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.Codec;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * MC 1.20.1 NBT-backed implementation of {@link MsItemData.Backend}, shared by 1.20.1 Forge and 1.20.1 Fabric.
 * Persists and syncs every registered {@link MsItemData.Key} inside {@code stack.tag.MediaSystemsData} using the
 * same {@link Codec} definitions used on MC 1.21.1.
 */
public final class Legacy120ItemData implements MsItemData.Backend {
    private static final String ROOT_TAG = "MediaSystemsData";
    private final List<KeyImpl<?>> keys = new ArrayList<>();

    private static final Codec<MsItemData.ItemSlots> SLOTS_CODEC = CompoundTag.CODEC.xmap(
            Legacy120ItemData::decodeSlots, Legacy120ItemData::encodeSlots);

    private static CompoundTag encodeSlots(MsItemData.ItemSlots slots) {
        CompoundTag root = new CompoundTag();
        ListTag list = new ListTag();
        List<ItemStack> items = slots.rawItems();
        for (int i = 0; i < items.size(); i++) {
            ItemStack s = items.get(i);
            if (!s.isEmpty()) {
                CompoundTag entry = new CompoundTag();
                entry.putInt("Slot", i);
                entry.put("Item", s.save(new CompoundTag()));
                list.add(entry);
            }
        }
        root.put("Items", list);
        return root;
    }

    private static MsItemData.ItemSlots decodeSlots(CompoundTag root) {
        ListTag list = root.getList("Items", Tag.TAG_COMPOUND);
        if (list.isEmpty()) {
            return MsItemData.ItemSlots.EMPTY;
        }
        int maxSlot = -1;
        for (int i = 0; i < list.size(); i++) {
            int slot = list.getCompound(i).getInt("Slot");
            if (slot > maxSlot) {
                maxSlot = slot;
            }
        }
        if (maxSlot < 0 || maxSlot > 255) {
            return MsItemData.ItemSlots.EMPTY;
        }
        List<ItemStack> items = new ArrayList<>(Collections.nCopies(maxSlot + 1, ItemStack.EMPTY));
        for (int i = 0; i < list.size(); i++) {
            CompoundTag entry = list.getCompound(i);
            int slot = entry.getInt("Slot");
            if (slot >= 0 && slot <= maxSlot) {
                items.set(slot, ItemStack.of(entry.getCompound("Item")));
            }
        }
        return MsItemData.ItemSlots.of(items);
    }

    @Override
    public <T> MsItemData.Key<T> register(String name, Codec<T> codec,
                                          @Nullable PacketCodec<? super FriendlyByteBuf, T> syncCodec) {
        KeyImpl<T> key = new KeyImpl<>(MediaSystems.id(name), codec);
        keys.add(key);
        return key;
    }

    @Override
    public MsItemData.Key<MsItemData.ItemSlots> registerSlots(String name) {
        KeyImpl<MsItemData.ItemSlots> key = new KeyImpl<>(MediaSystems.id(name), SLOTS_CODEC);
        keys.add(key);
        return key;
    }

    @SuppressWarnings("unchecked")
    private static <T> KeyImpl<T> unwrap(MsItemData.Key<T> key) {
        return (KeyImpl<T>) key;
    }

    @Override
    @Nullable
    @SuppressWarnings("unchecked")
    public <T> T get(ItemStack stack, MsItemData.Key<T> key) {
        KeyImpl<T> impl = unwrap(key);
        CompoundTag root = stack.getTagElement(ROOT_TAG);
        if (root != null && root.contains(impl.storageKey)) {
            Tag raw = root.get(impl.storageKey);
            if (raw != null) {
                return impl.codec.parse(NbtOps.INSTANCE, raw).result().orElse(null);
            }
        }
        // Equivalent of MC 1.21.1's default component on BatteryItem (PowerFeature.ENERGY = BatteryItem.CAPACITY).
        if (key == PowerFeature.ENERGY && stack.getItem() instanceof BatteryItem) {
            return (T) Integer.valueOf(BatteryItem.CAPACITY);
        }
        return null;
    }

    @Override
    public <T> T getOrDefault(ItemStack stack, MsItemData.Key<T> key, T fallback) {
        T val = get(stack, key);
        return val != null ? val : fallback;
    }

    @Override
    public boolean has(ItemStack stack, MsItemData.Key<?> key) {
        KeyImpl<?> impl = unwrap(key);
        CompoundTag root = stack.getTagElement(ROOT_TAG);
        if (root != null && root.contains(impl.storageKey)) {
            return true;
        }
        return key == PowerFeature.ENERGY && stack.getItem() instanceof BatteryItem;
    }

    @Override
    public <T> void set(ItemStack stack, MsItemData.Key<T> key, @Nullable T value) {
        if (value == null) {
            remove(stack, key);
            return;
        }
        KeyImpl<T> impl = unwrap(key);
        impl.codec.encodeStart(NbtOps.INSTANCE, value).result().ifPresent(encoded ->
                stack.getOrCreateTagElement(ROOT_TAG).put(impl.storageKey, encoded));
    }

    @Override
    public void remove(ItemStack stack, MsItemData.Key<?> key) {
        KeyImpl<?> impl = unwrap(key);
        CompoundTag root = stack.getTagElement(ROOT_TAG);
        if (root != null) {
            root.remove(impl.storageKey);
            if (root.isEmpty()) {
                stack.removeTagKey(ROOT_TAG);
            }
        }
    }

    @Override
    public Collection<MsItemData.Key<?>> allKeys() {
        return Collections.unmodifiableList(keys);
    }

    private static final class KeyImpl<T> implements MsItemData.Key<T> {
        private final ResourceLocation id;
        final String storageKey;
        final Codec<T> codec;

        KeyImpl(ResourceLocation id, Codec<T> codec) {
            this.id = id;
            this.storageKey = id.toString();
            this.codec = codec;
        }

        @Override
        public ResourceLocation getId() {
            return id;
        }
    }
}
