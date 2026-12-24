package org.haruyq.mediasystems.blocks.broadcast;

import static org.haruyq.mediasystems.MediaSystems.BLOCKS;
import static org.haruyq.mediasystems.MediaSystems.BLOCK_ENTITIES;
import static org.haruyq.mediasystems.MediaSystems.ITEMS;

import java.util.function.Supplier;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.haruyq.mediasystems.platform.BlockEntry;
import org.haruyq.mediasystems.platform.ItemEntry;
import org.haruyq.mediasystems.Feature;

public final class BroadcastFeature implements Feature {
    public static final BlockEntry<BroadcastBaseBlock> BASE = BLOCKS.register("broadcast_base",
            () -> new BroadcastBaseBlock(metal()));
    public static final BlockEntry<BroadcastMastBlock> MAST = BLOCKS.register("broadcast_mast",
            () -> new BroadcastMastBlock(metal()));
    public static final BlockEntry<BroadcastTowerBlock> HORN = BLOCKS.register("broadcast_horn",
            () -> new BroadcastTowerBlock(metal(), BroadcastProfile.HORN));
    public static final BlockEntry<BroadcastTowerBlock> ARRAY = BLOCKS.register("broadcast_array",
            () -> new BroadcastTowerBlock(metal(), BroadcastProfile.ARRAY));
    public static final BlockEntry<BroadcastTowerBlock> DIGITAL_HORN = BLOCKS.register("broadcast_digital_horn",
            () -> new BroadcastTowerBlock(metal(), BroadcastProfile.DIGITAL_HORN));

    public static final ItemEntry<BlockItem> BASE_ITEM = ITEMS.registerSimpleBlockItem(BASE);
    public static final ItemEntry<BlockItem> MAST_ITEM = ITEMS.registerSimpleBlockItem(MAST);
    public static final ItemEntry<BlockItem> HORN_ITEM = ITEMS.registerSimpleBlockItem(HORN);
    public static final ItemEntry<BlockItem> ARRAY_ITEM = ITEMS.registerSimpleBlockItem(ARRAY);
    public static final ItemEntry<BlockItem> DIGITAL_HORN_ITEM = ITEMS.registerSimpleBlockItem(DIGITAL_HORN);

    public static final Supplier<BlockEntityType<BroadcastBaseBlock.Base>> BASE_ENTITY = BLOCK_ENTITIES.register("broadcast_base",
            () -> BlockEntityType.Builder.of(BroadcastBaseBlock.Base::new, BASE.get()).build(null));
    public static final Supplier<BlockEntityType<BroadcastTowerBlock.Tower>> TOWER_ENTITY = BLOCK_ENTITIES.register("broadcast_tower",
            () -> BlockEntityType.Builder.of(BroadcastTowerBlock.Tower::new, HORN.get(), DIGITAL_HORN.get(), ARRAY.get()).build(null));

    private static BlockBehaviour.Properties metal() {
        return BlockBehaviour.Properties.of().strength(2.5f, 6).sound(SoundType.METAL).noOcclusion().requiresCorrectToolForDrops();
    }


    @Override
    public void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(BroadcastCoverage::tick);
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        MovingBroadcastPackets.register(registrar);
    }
}
