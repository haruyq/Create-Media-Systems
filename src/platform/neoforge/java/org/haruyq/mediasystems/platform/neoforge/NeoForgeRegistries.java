package org.haruyq.mediasystems.platform.neoforge;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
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
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

final class NeoForgeRegistries {
    private NeoForgeRegistries() {
    }

    static final class Generic<T> implements MsRegistry<T> {
        private final DeferredRegister<T> delegate;
        private final List<RegistryEntry<? extends T>> entries = new ArrayList<>();

        Generic(ResourceKey<? extends Registry<T>> registryKey, String modId) {
            this.delegate = NeoForgePlatformServices.track(DeferredRegister.create(registryKey, modId));
        }

        @Override
        public <V extends T> RegistryEntry<V> register(String name, Supplier<V> factory) {
            DeferredHolder<T, V> holder = delegate.register(name, factory);
            RegistryEntry<V> entry = new RegistryEntry<>() {
                @Override
                public V get() {
                    return holder.get();
                }

                @Override
                public ResourceLocation getId() {
                    return holder.getId();
                }
            };
            entries.add(entry);
            return entry;
        }

        @Override
        public HolderEntry<T> register(String name, Function<ResourceLocation, T> factory) {
            DeferredHolder<T, T> holder = delegate.register(name, factory);
            HolderEntry<T> entry = new HolderEntry<>() {
                @Override
                public T get() {
                    return holder.get();
                }

                @Override
                public ResourceLocation getId() {
                    return holder.getId();
                }

                @Override
                public Holder<T> holder() {
                    return holder;
                }
            };
            entries.add(entry);
            return entry;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
            delegate.addAlias(from, to);
        }

        @Override
        public Collection<? extends RegistryEntry<? extends T>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }

    static final class Blocks implements MsBlockRegistry {
        private final DeferredRegister.Blocks delegate;
        private final List<BlockEntry<? extends Block>> entries = new ArrayList<>();

        Blocks(String modId) {
            this.delegate = NeoForgePlatformServices.track(DeferredRegister.createBlocks(modId));
        }

        @Override
        public <B extends Block> BlockEntry<B> register(String name, Supplier<B> factory) {
            DeferredBlock<B> holder = delegate.register(name, factory);
            BlockEntry<B> entry = new BlockEntry<>() {
                @Override
                public B get() {
                    return holder.get();
                }

                @Override
                public ResourceLocation getId() {
                    return holder.getId();
                }
            };
            entries.add(entry);
            return entry;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
            delegate.addAlias(from, to);
        }

        @Override
        public Collection<? extends BlockEntry<? extends Block>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }

    static final class Items implements MsItemRegistry {
        private final DeferredRegister.Items delegate;
        private final List<ItemEntry<? extends Item>> entries = new ArrayList<>();

        Items(String modId) {
            this.delegate = NeoForgePlatformServices.track(DeferredRegister.createItems(modId));
        }

        @Override
        public <I extends Item> ItemEntry<I> register(String name, Supplier<I> factory) {
            DeferredItem<I> holder = delegate.register(name, factory);
            ItemEntry<I> entry = new ItemEntry<>() {
                @Override
                public I get() {
                    return holder.get();
                }

                @Override
                public ResourceLocation getId() {
                    return holder.getId();
                }
            };
            entries.add(entry);
            return entry;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
            delegate.addAlias(from, to);
        }

        @Override
        public Collection<? extends ItemEntry<? extends Item>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }
}
