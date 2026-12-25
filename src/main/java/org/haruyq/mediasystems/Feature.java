package org.haruyq.mediasystems;

import org.haruyq.mediasystems.platform.MsNetwork;

/**
 * One feature of the mod. Its blocks, items and other registry entries, and its server settings, are static fields of
 * the implementing class, added to MediaSystems' registers and ServerConfig as the class loads.
 */
public interface Feature {
    /** Adds its listeners while the mod is constructed. */
    default void register() {
    }

    default void registerPayloads(MsNetwork.Registrar registrar) {
    }
}
