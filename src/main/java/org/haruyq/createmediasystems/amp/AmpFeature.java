package org.haruyq.createmediasystems.amp;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.pedalboard.PedalCableItem;

/**
 * Registers all Neural Amp Modeler (NAM) Guitar Amplifiers (Combos & Heads), 4x12 Cabinets,
 * Speaker Cable item, AmpState DataComponent, BlockEntityType, and network payloads.
 */
public final class AmpFeature implements Feature {
    public static final Supplier<DataComponentType<AmpState>> AMP_STATE = CreateMediaSystems.COMPONENTS
            .registerComponentType("amp_state", b -> b.persistent(AmpState.CODEC).networkSynchronized(AmpState.STREAM_CODEC));

    // 5 Real-World Amplifiers + 3 4x12 Speaker Cabinets
    public static final DeferredBlock<AmpBlock> ROLAND_JC_120 = registerAmpBlock(AmpRegistry.ROLAND_JC_120_ID);
    public static final DeferredBlock<AmpBlock> FENDER_TWIN_REVERB = registerAmpBlock(AmpRegistry.FENDER_TWIN_REVERB_ID);
    public static final DeferredBlock<AmpBlock> MARSHALL_JCM800 = registerAmpBlock(AmpRegistry.MARSHALL_JCM800_ID);
    public static final DeferredBlock<AmpBlock> MARSHALL_1960A = registerAmpBlock(AmpRegistry.MARSHALL_1960A_ID);
    public static final DeferredBlock<AmpBlock> MESA_DUAL_RECTIFIER = registerAmpBlock(AmpRegistry.MESA_DUAL_RECTIFIER_ID);
    public static final DeferredBlock<AmpBlock> MESA_RECTIFIER_4X12 = registerAmpBlock(AmpRegistry.MESA_RECTIFIER_4X12_ID);
    public static final DeferredBlock<AmpBlock> EVH_5150III = registerAmpBlock(AmpRegistry.EVH_5150III_ID);
    public static final DeferredBlock<AmpBlock> EVH_5150III_4X12 = registerAmpBlock(AmpRegistry.EVH_5150III_4X12_ID);

    public static final List<DeferredBlock<AmpBlock>> AMP_BLOCKS = List.of(
            ROLAND_JC_120, FENDER_TWIN_REVERB,
            MARSHALL_JCM800, MARSHALL_1960A,
            MESA_DUAL_RECTIFIER, MESA_RECTIFIER_4X12,
            EVH_5150III, EVH_5150III_4X12);

    public static final DeferredItem<AmpItem> ROLAND_JC_120_ITEM = registerAmpItem(ROLAND_JC_120);
    public static final DeferredItem<AmpItem> FENDER_TWIN_REVERB_ITEM = registerAmpItem(FENDER_TWIN_REVERB);
    public static final DeferredItem<AmpItem> MARSHALL_JCM800_ITEM = registerAmpItem(MARSHALL_JCM800);
    public static final DeferredItem<AmpItem> MARSHALL_1960A_ITEM = registerAmpItem(MARSHALL_1960A);
    public static final DeferredItem<AmpItem> MESA_DUAL_RECTIFIER_ITEM = registerAmpItem(MESA_DUAL_RECTIFIER);
    public static final DeferredItem<AmpItem> MESA_RECTIFIER_4X12_ITEM = registerAmpItem(MESA_RECTIFIER_4X12);
    public static final DeferredItem<AmpItem> EVH_5150III_ITEM = registerAmpItem(EVH_5150III);
    public static final DeferredItem<AmpItem> EVH_5150III_4X12_ITEM = registerAmpItem(EVH_5150III_4X12);

    // Heavy-duty black 14-AWG Speaker Cable (Amp Head SPEAKER OUT <-> 4x12 Cabinet SPEAKER IN / THRU)
    public static final DeferredItem<PedalCableItem> SPEAKER_CABLE = CreateMediaSystems.ITEMS.register("speaker_cable",
            () -> new PedalCableItem(PedalCableItem.Kind.SPEAKER, new Item.Properties().stacksTo(16)));

    public static final List<DeferredItem<AmpItem>> AMP_ITEMS = List.of(
            ROLAND_JC_120_ITEM, FENDER_TWIN_REVERB_ITEM,
            MARSHALL_JCM800_ITEM, MARSHALL_1960A_ITEM,
            MESA_DUAL_RECTIFIER_ITEM, MESA_RECTIFIER_4X12_ITEM,
            EVH_5150III_ITEM, EVH_5150III_4X12_ITEM);

    public static final List<DeferredItem<? extends Item>> CREATIVE_ITEMS = List.of(
            ROLAND_JC_120_ITEM, FENDER_TWIN_REVERB_ITEM,
            MARSHALL_JCM800_ITEM, MARSHALL_1960A_ITEM,
            MESA_DUAL_RECTIFIER_ITEM, MESA_RECTIFIER_4X12_ITEM,
            EVH_5150III_ITEM, EVH_5150III_4X12_ITEM,
            SPEAKER_CABLE);

    public static final Supplier<BlockEntityType<AmpBlockEntity>> AMP_ENTITY = CreateMediaSystems.BLOCK_ENTITIES.register(
            "guitar_amp", () -> {
                Block[] blocks = AMP_BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new);
                return BlockEntityType.Builder.of(AmpBlockEntity::new, blocks).build(null);
            });

    private static DeferredBlock<AmpBlock> registerAmpBlock(ResourceLocation id) {
        return CreateMediaSystems.BLOCKS.register(id.getPath(),
                () -> new AmpBlock(id, BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.WOOD).noOcclusion()));
    }

    private static DeferredItem<AmpItem> registerAmpItem(DeferredBlock<AmpBlock> block) {
        return CreateMediaSystems.ITEMS.register(block.getId().getPath(),
                () -> new AmpItem(block.get(), block.getId(), new Item.Properties()));
    }

    @Override
    public void register(IEventBus modBus) {
        // Registries are populated via static initializers above.
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        AmpPackets.register(registrar);
    }
}
