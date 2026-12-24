package org.haruyq.createmediasystems.blocks.steelpan;

import java.util.function.Supplier;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;

public final class SteelpanFeature implements Feature {
    public static final DeferredBlock<SteelpanBlock> BLOCK = CreateMediaSystems.BLOCKS.register("steelpan_low_c",
            () -> new SteelpanBlock(BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.METAL)
                    .noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> ITEM = CreateMediaSystems.ITEMS.register("steelpan_low_c",
            () -> new BlockItem(BLOCK.get(), new Item.Properties().stacksTo(1)));
    public static final Supplier<BlockEntityType<SteelpanBlock.Entity>> ENTITY = CreateMediaSystems.BLOCK_ENTITIES.register(
            "steelpan_low_c", () -> BlockEntityType.Builder.of(SteelpanBlock.Entity::new, BLOCK.get()).build(null));
    public static final Supplier<SoundEvent> PLAYED = CreateMediaSystems.SOUNDS.register("steelpan", SoundEvent::createVariableRangeEvent);

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        SteelpanPackets.register(registrar);
    }
}
