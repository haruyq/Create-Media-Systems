package org.haruyq.mediasystems.client;

import java.util.function.Consumer;

import net.createmod.ponder.api.registration.PonderSceneRegistrationHelper;
import net.minecraft.resources.ResourceLocation;

/** One feature's part of the mod on a client: its listeners and settings, and its Ponder scenes. */
public interface ClientFeature {
    /** Adds its client listeners and its settings (see ClientConfig), while the mod is constructed on a client. */
    void register();

    default void registerPonder(PonderSceneRegistrationHelper<ResourceLocation> helper) {
    }

    /** {@code feature} with the Ponder scenes {@code ponder} adds, for a feature that is only a register method. */
    static ClientFeature withPonder(ClientFeature feature, Consumer<PonderSceneRegistrationHelper<ResourceLocation>> ponder) {
        return new ClientFeature() {
            @Override
            public void register() {
                feature.register();
            }

            @Override
            public void registerPonder(PonderSceneRegistrationHelper<ResourceLocation> helper) {
                ponder.accept(helper);
            }
        };
    }
}
