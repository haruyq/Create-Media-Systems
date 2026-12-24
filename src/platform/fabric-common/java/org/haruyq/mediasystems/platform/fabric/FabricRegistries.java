package org.haruyq.mediasystems.platform.fabric;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.function.Function;
import java.util.function.Supplier;

import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.HolderEntry;
import org.haruyq.mediasystems.platform.ItemEntry;
import org.haruyq.mediasystems.platform.MsBlockRegistry;
import org.haruyq.mediasystems.platform.MsItemRegistry;
import org.haruyq.mediasystems.platform.MsRegistry;
import org.haruyq.mediasystems.platform.RegistryEntry;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;

/**
 * Deferred-flush Fabric registry backend backed by vanilla {@link BuiltInRegistries}.
 * Entries are collected during static feature class initialization and registered in deterministic dependency order
 * (sounds -> blocks -> items -> block entities -> entities -> menus -> recipes -> triggers -> tabs) when
 * {@link #registerAll()} is invoked from {@code MediaSystems.register}.
 */
public final class FabricRegistries {
    private static final List<Base<?>> ALL = new ArrayList<>();
    private static boolean flushed;

    private FabricRegistries() {
    }

    private static int priorityOf(ResourceKey<? extends Registry<?>> key) {
        if (key.equals(Registries.SOUND_EVENT)) return 0;
        if (key.equals(Registries.BLOCK)) return 10;
        if (key.equals(Registries.ITEM)) return 20;
        if (key.equals(Registries.BLOCK_ENTITY_TYPE)) return 30;
        if (key.equals(Registries.ENTITY_TYPE)) return 40;
        if (key.equals(Registries.MENU)) return 50;
        if (key.equals(Registries.RECIPE_SERIALIZER)) return 60;
        if (key.equals(Registries.TRIGGER_TYPE)) return 70;
        if (key.equals(Registries.CREATIVE_MODE_TAB)) return 90;
        return 80;
    }

    public static void registerAll() {
        List<Base<?>> snapshot;
        synchronized (ALL) {
            flushed = true;
            snapshot = new ArrayList<>(ALL);
        }
        snapshot.sort(Comparator.comparingInt(r -> priorityOf(r.registryKey)));
        for (Base<?> reg : snapshot) {
            reg.flush();
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> Registry<T> lookup(ResourceKey<? extends Registry<T>> key) {
        Registry<T> reg = (Registry<T>) BuiltInRegistries.REGISTRY.get(key.location());
        if (reg == null) {
            throw new IllegalStateException("Unknown built-in registry: " + key.location());
        }
        return reg;
    }

    private static ResourceLocation id(String namespace, String path) {
        //? if >=1.21 {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
        //?} else {
        /*return new ResourceLocation(namespace, path);*/
        //?}
    }

    private abstract static class Base<T> {
        final ResourceKey<? extends Registry<T>> registryKey;
        final String modId;
        final List<EntryImpl<T, ? extends T>> rawEntries = new ArrayList<>();

        Base(ResourceKey<? extends Registry<T>> registryKey, String modId) {
            this.registryKey = registryKey;
            this.modId = modId;
            synchronized (ALL) {
                ALL.add(this);
            }
        }

        <I extends T> EntryImpl<T, I> addEntry(String name, Supplier<I> factory) {
            ResourceLocation loc = id(modId, name);
            EntryImpl<T, I> entry = new EntryImpl<>(loc, factory);
            rawEntries.add(entry);
            if (flushed) {
                entry.registerInto(lookup(registryKey));
            }
            return entry;
        }

        void flush() {
            Registry<T> registry = lookup(registryKey);
            for (EntryImpl<T, ? extends T> entry : rawEntries) {
                entry.registerInto(registry);
            }
        }
    }

    public static final class Generic<T> extends Base<T> implements MsRegistry<T> {
        public Generic(ResourceKey<? extends Registry<T>> registryKey, String modId) {
            super(registryKey, modId);
        }

        @Override
        public <V extends T> RegistryEntry<V> register(String name, Supplier<V> factory) {
            return addEntry(name, factory);
        }

        @Override
        public HolderEntry<T> register(String name, Function<ResourceLocation, T> factory) {
            ResourceLocation loc = id(modId, name);
            return addEntry(name, () -> factory.apply(loc));
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
            // Legacy ID migration aliases are NeoForge 1.21.1 only.
        }

        @Override
        public Collection<? extends RegistryEntry<? extends T>> getEntries() {
            return Collections.unmodifiableList(rawEntries);
        }
    }

    public static final class Blocks extends Base<Block> implements MsBlockRegistry {
        private final List<BlockEntry<? extends Block>> blockEntries = new ArrayList<>();

        public Blocks(String modId) {
            super(Registries.BLOCK, modId);
        }

        @Override
        public <B extends Block> BlockEntry<B> register(String name, Supplier<B> factory) {
            EntryImpl<Block, B> entry = addEntry(name, factory);
            BlockEntry<B> wrapped = new BlockEntry<>() {
                @Override public ResourceLocation getId() { return entry.getId(); }
                @Override public B get() { return entry.get(); }
            };
            blockEntries.add(wrapped);
            return wrapped;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
        }

        @Override
        public Collection<? extends BlockEntry<? extends Block>> getEntries() {
            return Collections.unmodifiableList(blockEntries);
        }
    }

    public static final class Items extends Base<Item> implements MsItemRegistry {
        private final List<ItemEntry<? extends Item>> itemEntries = new ArrayList<>();

        public Items(String modId) {
            super(Registries.ITEM, modId);
        }

        @Override
        public <I extends Item> ItemEntry<I> register(String name, Supplier<I> factory) {
            EntryImpl<Item, I> entry = addEntry(name, factory);
            ItemEntry<I> wrapped = new ItemEntry<>() {
                @Override public ResourceLocation getId() { return entry.getId(); }
                @Override public I get() { return entry.get(); }
            };
            itemEntries.add(wrapped);
            return wrapped;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
        }

        @Override
        public Collection<? extends ItemEntry<? extends Item>> getEntries() {
            return Collections.unmodifiableList(itemEntries);
        }
    }

    private static final class EntryImpl<R, I extends R> implements HolderEntry<I> {
        private final ResourceLocation id;
        private final Supplier<I> factory;
        private I value;
        private Holder<R> holder;

        EntryImpl(ResourceLocation id, Supplier<I> factory) {
            this.id = id;
            this.factory = factory;
        }

        void registerInto(Registry<R> registry) {
            if (this.value != null) {
                return;
            }
            I created = factory.get();
            Holder<R> h = Registry.registerForHolder(registry, id, created);
            this.value = created;
            this.holder = h;
        }

        @Override
        public ResourceLocation getId() {
            return id;
        }

        @Override
        public I get() {
            if (value == null) {
                throw new IllegalStateException("Registry entry not registered yet: " + id);
            }
            return value;
        }

        @Override
        @SuppressWarnings("unchecked")
        public Holder<I> holder() {
            if (holder == null) {
                throw new IllegalStateException("Registry holder not registered yet: " + id);
            }
            return (Holder<I>) holder;
        }
    }
}
