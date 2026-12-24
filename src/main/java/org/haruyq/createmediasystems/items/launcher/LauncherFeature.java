package org.haruyq.createmediasystems.items.launcher;

import com.simibubi.create.api.behaviour.interaction.MovingInteractionBehaviour;
import com.simibubi.create.api.behaviour.movement.MovementBehaviour;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import static org.haruyq.createmediasystems.CreateMediaSystems.BLOCKS;
import static org.haruyq.createmediasystems.CreateMediaSystems.BLOCK_ENTITIES;
import static org.haruyq.createmediasystems.CreateMediaSystems.COMPONENTS;
import static org.haruyq.createmediasystems.CreateMediaSystems.ITEMS;

import java.util.function.Supplier;

import org.haruyq.createmediasystems.Feature;

import com.mojang.serialization.Codec;

import net.minecraft.core.component.DataComponentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;

public final class LauncherFeature implements Feature {
    /**
     * What a disc cell held before batteries replaced cells: its disc and start time. A cell loads as a battery that
     * still carries them, and gives its disc back the first time it is carried (BatteryItem#settleLegacy). They stay
     * registered so that such a stack still loads.
     */
    public static final Supplier<DataComponentType<ItemContainerContents>> CELL_MASTER = COMPONENTS.registerComponentType(
            "cell_master", b -> b.persistent(ItemContainerContents.CODEC).networkSynchronized(ItemContainerContents.STREAM_CODEC));
    public static final Supplier<DataComponentType<Integer>> CELL_START_SECONDS = COMPONENTS.registerComponentType(
            "cell_start_seconds", b -> b.persistent(Codec.INT).networkSynchronized(ByteBufCodecs.VAR_INT));

    public static final DeferredBlock<DiscCellChargerBlock> DISC_CELL_CHARGER = BLOCKS.register("disc_cell_charger",
            () -> new DiscCellChargerBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.IRON_BLOCK).noOcclusion()
                    .lightLevel(state -> state.getValue(DiscCellChargerBlock.CHARGING) ? 12 : 0)));
    public static final DeferredItem<?> DISC_CELL_CHARGER_ITEM = ITEMS.registerSimpleBlockItem("disc_cell_charger", DISC_CELL_CHARGER);
    public static final Supplier<BlockEntityType<DiscCellCharger>> DISC_CELL_CHARGER_ENTITY = BLOCK_ENTITIES.register(
            "disc_cell_charger", () -> BlockEntityType.Builder.of(DiscCellCharger::new, DISC_CELL_CHARGER.get()).build(null));

    @Override
    public void register(IEventBus modBus) {
        modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(() -> {
            MovementBehaviour.REGISTRY.register(DISC_CELL_CHARGER.get(), new MovingDiscCellCharger());
            MovingInteractionBehaviour.REGISTRY.register(DISC_CELL_CHARGER.get(), new MovingDiscCellCharger.Interaction());
        }));
        modBus.addListener(DiscCellCharger::registerCapabilities);
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        MovingDiscCellCharger.register(registrar);
    }
}
