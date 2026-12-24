package org.haruyq.mediasystems.platform.forge;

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
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.RegistryObject;

final class ForgeRegistries {
    private ForgeRegistries() {
    }

    static final class Generic<T> implements MsRegistry<T> {
        private final DeferredRegister<T> delegate;
        private final String modId;
        private final List<RegistryEntry<? extends T>> entries = new ArrayList<>();

        Generic(ResourceKey<? extends Registry<T>> registryKey, String modId) {
            this.delegate = ForgePlatformServices.track(DeferredRegister.create(registryKey, modId));
            this.modId = modId;
        }

        @Override
        public <V extends T> RegistryEntry<V> register(String name, Supplier<V> factory) {
            RegistryObject<V> holder = delegate.register(name, factory);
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
            ResourceLocation id = new ResourceLocation(modId, name);
            RegistryObject<T> holder = delegate.register(name, () -> factory.apply(id));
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
                    return holder.getHolder().orElseGet(() -> Holder.direct(holder.get()));
                }
            };
            entries.add(entry);
            return entry;
        }

        @Override
        public void addAlias(ResourceLocation from, ResourceLocation to) {
            // Legacy ID migration is 1.21.1 NeoForge only.
        }

        @Override
        public Collection<? extends RegistryEntry<? extends T>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }

    static final class Blocks implements MsBlockRegistry {
        private final DeferredRegister<Block> delegate;
        private final List<BlockEntry<? extends Block>> entries = new ArrayList<>();

        Blocks(String modId) {
            this.delegate = ForgePlatformServices.track(DeferredRegister.create(Registries.BLOCK, modId));
        }

        @Override
        public <B extends Block> BlockEntry<B> register(String name, Supplier<B> factory) {
            RegistryObject<B> holder = delegate.register(name, factory);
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
        }

        @Override
        public Collection<? extends BlockEntry<? extends Block>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }

    static final class Items implements MsItemRegistry {
        private final DeferredRegister<Item> delegate;
        private final List<ItemEntry<? extends Item>> entries = new ArrayList<>();

        Items(String modId) {
            this.delegate = ForgePlatformServices.track(DeferredRegister.create(Registries.ITEM, modId));
        }

        @Override
        public <I extends Item> ItemEntry<I> register(String name, Supplier<I> factory) {
            RegistryObject<I> holder = delegate.register(name, factory);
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
        }

        @Override
        public Collection<? extends ItemEntry<? extends Item>> getEntries() {
            return Collections.unmodifiableList(entries);
        }
    }
}
