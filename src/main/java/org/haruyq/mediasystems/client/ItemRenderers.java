package org.haruyq.mediasystems.client;

import java.util.function.Supplier;

import org.haruyq.mediasystems.platform.MsClientEvents;

import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.world.item.Item;

public final class ItemRenderers {
    private ItemRenderers() {
    }

    /** Draws {@code items} with one renderer, made the first time the game asks for it. */
    public static void register(MsClientEvents.ItemRendererRegistrar registrar,
                                Supplier<? extends BlockEntityWithoutLevelRenderer> renderer, Item... items) {
        registrar.register(renderer, items);
    }
}
