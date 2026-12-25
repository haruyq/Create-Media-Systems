package org.haruyq.mediasystems.platform;

import net.minecraft.core.Holder;

/** {@link RegistryEntry} that also exposes a vanilla {@link Holder} (e.g. for {@code SoundEvent}). */
public interface HolderEntry<T> extends RegistryEntry<T> {
    Holder<T> holder();
}
