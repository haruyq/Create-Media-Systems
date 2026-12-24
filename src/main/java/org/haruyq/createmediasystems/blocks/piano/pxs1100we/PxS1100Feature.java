package org.haruyq.createmediasystems.blocks.piano.pxs1100we;

import java.util.function.Supplier;

import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;

public final class PxS1100Feature implements Feature {
    public static final Supplier<SoundEvent> SYNTH = CreateMediaSystems.SOUNDS.register("keyboard_synth", SoundEvent::createVariableRangeEvent);
    public static final DeferredBlock<KeyboardBlock> BLOCK = CreateMediaSystems.BLOCKS.register("px_s1100",
            () -> new KeyboardBlock(BlockBehaviour.Properties.of().strength(2.5f).sound(SoundType.METAL)
                    .noOcclusion().pushReaction(PushReaction.BLOCK)));
    public static final DeferredItem<BlockItem> ITEM = CreateMediaSystems.ITEMS.register("px_s1100",
            () -> new BlockItem(BLOCK.get(), new Item.Properties().stacksTo(1)) {
                @Override protected boolean placeBlock(BlockPlaceContext context, BlockState state) {
                    var level = context.getLevel();
                    return level.isClientSide ? super.placeBlock(context, state)
                            : KeyboardBlock.place(level, context.getClickedPos(), state);
                }
            });
    public static final Supplier<BlockEntityType<KeyboardBlockEntity>> ENTITY = CreateMediaSystems.BLOCK_ENTITIES.register(
            "px_s1100", () -> BlockEntityType.Builder.of(KeyboardBlockEntity::new, BLOCK.get()).build(null));

    @Override public void registerPayloads(PayloadRegistrar registrar) {
        KeyboardPackets.register(registrar.versioned("6"));
    }
}
