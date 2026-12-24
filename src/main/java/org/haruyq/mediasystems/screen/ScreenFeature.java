package org.haruyq.mediasystems.screen;

import static org.haruyq.mediasystems.MediaSystems.BLOCKS;
import static org.haruyq.mediasystems.MediaSystems.BLOCK_ENTITIES;
import static org.haruyq.mediasystems.MediaSystems.ITEMS;

import java.util.function.Supplier;

import org.haruyq.mediasystems.Feature;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.ItemEntry;

/**
 * The screen share server, which shares its user's window or monitor with the Blu-ray Player beside it, and the monitor
 * it needs on top, which shows the share.
 */
public final class ScreenFeature implements Feature {
    public static final BlockEntry<ScreenServerBlock> SERVER = BLOCKS.register("screen_share_server",
            () -> new ScreenServerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK)));
    public static final ItemEntry<?> SERVER_ITEM = ITEMS.registerSimpleBlockItem("screen_share_server", SERVER);
    public static final Supplier<BlockEntityType<ScreenServerBlock.Entity>> SERVER_ENTITY = BLOCK_ENTITIES.register(
            "screen_share_server", () -> BlockEntityType.Builder.of(ScreenServerBlock.Entity::new, SERVER.get()).build(null));
    public static final BlockEntry<ScreenMonitorBlock> MONITOR = BLOCKS.register("screen_share_monitor",
            () -> new ScreenMonitorBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).noOcclusion()));
    public static final ItemEntry<?> MONITOR_ITEM = ITEMS.registerSimpleBlockItem("screen_share_monitor", MONITOR);

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        ScreenServerBlock.registerPayloads(registrar);
    }
}
