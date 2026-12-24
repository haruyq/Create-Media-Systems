package org.haruyq.createmediasystems.blocks.display;

import static org.haruyq.createmediasystems.CreateMediaSystems.BLOCKS;
import static org.haruyq.createmediasystems.CreateMediaSystems.BLOCK_ENTITIES;
import static org.haruyq.createmediasystems.CreateMediaSystems.COMPONENTS;
import static org.haruyq.createmediasystems.CreateMediaSystems.ITEMS;

import java.util.function.Supplier;

import org.haruyq.createmediasystems.Feature;

import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.PushReaction;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

/** Displays that show a Blu-ray player's video, and image viewers; the Tuning Wrench links and sizes them (see DisplayWrench). */
public final class DisplayFeature implements Feature {
    /** The Blu-ray player or hi-fi stack a Tuning Wrench has picked, which it links displays to. */
    public static final Supplier<DataComponentType<GlobalPos>> DISPLAY_SOURCE = COMPONENTS.registerComponentType(
            "display_source", b -> b.persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC));
    /** The display or image viewer a Tuning Wrench has selected for resizing. */
    public static final Supplier<DataComponentType<GlobalPos>> DISPLAY_TARGET = COMPONENTS.registerComponentType(
            "display_target", b -> b.persistent(GlobalPos.CODEC).networkSynchronized(GlobalPos.STREAM_CODEC));
    public static final DeferredBlock<DisplayBlock> DISPLAY = BLOCKS.register("display",
            () -> new DisplayBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLACK_CONCRETE).strength(1).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredItem<?> DISPLAY_ITEM = ITEMS.registerSimpleBlockItem("display", DISPLAY);
    public static final DeferredBlock<ImageViewerBlock> IMAGE_VIEWER = BLOCKS.register("image_viewer",
            () -> new ImageViewerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BLACK_CONCRETE).strength(1).noOcclusion()
                    .pushReaction(PushReaction.BLOCK)));
    public static final DeferredItem<?> IMAGE_VIEWER_ITEM = ITEMS.registerSimpleBlockItem("image_viewer", IMAGE_VIEWER);
    /** Displays'; image viewers saved before they had their own (as displays) load as image viewers. */
    public static final Supplier<BlockEntityType<DisplayBlock.Entity>> DISPLAY_ENTITY = BLOCK_ENTITIES.register(
            "display", DisplayFeature::displayEntity);
    public static final Supplier<BlockEntityType<ImageViewerBlock.Entity>> IMAGE_VIEWER_ENTITY = BLOCK_ENTITIES.register(
            "image_viewer", () -> BlockEntityType.Builder.of(ImageViewerBlock.Entity::new, IMAGE_VIEWER.get()).build(null));

    /**
     * The display type, whose factory gives an image viewer's state an image viewer: vanilla makes a saved block
     * entity by the type it was saved as, and those saved before the split say "display". Only vanilla's loading calls
     * it with such a state, and it takes any block entity.
     */
    @SuppressWarnings("unchecked")
    private static BlockEntityType<DisplayBlock.Entity> displayEntity() {
        BlockEntityType.BlockEntitySupplier<BlockEntity> create = (pos, state) -> state.is(IMAGE_VIEWER.get())
                ? new ImageViewerBlock.Entity(pos, state) : new DisplayBlock.Entity(pos, state);
        return (BlockEntityType<DisplayBlock.Entity>) (BlockEntityType<?>) BlockEntityType.Builder.of(create, DISPLAY.get())
                .build(null);
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        DisplayWrench.registerPayloads(registrar);
        ImageViewerBlock.registerPayloads(registrar);
    }
}
