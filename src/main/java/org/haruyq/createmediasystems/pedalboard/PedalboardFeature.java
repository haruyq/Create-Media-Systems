package org.haruyq.createmediasystems.pedalboard;

import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.Feature;
import org.haruyq.createmediasystems.amp.AmpFeature;

/**
 * Registers the unified pedalboard platform: all pedals, utilities, 4 board sizes, 3 cable types,
 * DataComponents, custom finish/color recipes, and server network synchronization.
 */
public final class PedalboardFeature implements Feature {
    public static final Supplier<DataComponentType<PedalState>> PEDAL_STATE = CreateMediaSystems.COMPONENTS
            .registerComponentType("pedal_state", b -> b.persistent(PedalState.CODEC).networkSynchronized(PedalState.STREAM_CODEC));
    public static final Supplier<DataComponentType<PedalboardContents>> BOARD_CONTENTS = CreateMediaSystems.COMPONENTS
            .registerComponentType("pedalboard_contents", b -> b.persistent(PedalboardContents.CODEC).networkSynchronized(PedalboardContents.STREAM_CODEC));
    public static final Supplier<DataComponentType<CableColor>> CABLE_COLOR = CreateMediaSystems.COMPONENTS
            .registerComponentType("cable_color", b -> b.persistent(CableColor.CODEC).networkSynchronized(CableColor.STREAM_CODEC));

    // Unified Pedal & Utility Blocks (preserving legacy IDs for MT-2 and the 4 upgraded pedals)
    public static final DeferredBlock<PedalBlock> TUNER = registerPedalBlock(PedalRegistry.TUNER_ID);
    public static final DeferredBlock<PedalBlock> COMPRESSOR = registerPedalBlock(PedalRegistry.COMPRESSOR_ID);
    public static final DeferredBlock<PedalBlock> NOISE_SUPPRESSOR = registerPedalBlock(PedalRegistry.NOISE_SUPPRESSOR_ID);
    public static final DeferredBlock<PedalBlock> GRAPHIC_EQ = registerPedalBlock(PedalRegistry.GRAPHIC_EQ_ID);
    public static final DeferredBlock<PedalBlock> WAH = registerPedalBlock(PedalRegistry.WAH_ID);
    public static final DeferredBlock<PedalBlock> DYNAMIC_WAH = registerPedalBlock(PedalRegistry.DYNAMIC_WAH_ID);
    public static final DeferredBlock<PedalBlock> BLUES_DRIVER = registerPedalBlock(PedalRegistry.BLUES_DRIVER_ID);
    public static final DeferredBlock<PedalBlock> OVERDRIVE = registerPedalBlock(PedalRegistry.OVERDRIVE_ID);
    public static final DeferredBlock<PedalBlock> TUBE_SCREAMER = registerPedalBlock(PedalRegistry.TUBE_SCREAMER_ID);
    public static final DeferredBlock<PedalBlock> SUPER_OVERDRIVE = registerPedalBlock(PedalRegistry.SUPER_OVERDRIVE_ID);
    public static final DeferredBlock<PedalBlock> DISTORTION = registerPedalBlock(PedalRegistry.DISTORTION_ID);
    public static final DeferredBlock<PedalBlock> RAT_2 = registerPedalBlock(PedalRegistry.RAT_2_ID);
    public static final DeferredBlock<PedalBlock> METAL_ZONE = registerPedalBlock(PedalRegistry.METAL_ZONE_ID);
    public static final DeferredBlock<PedalBlock> BIG_MUFF = registerPedalBlock(PedalRegistry.BIG_MUFF_ID);
    public static final DeferredBlock<PedalBlock> PHASE_90 = registerPedalBlock(PedalRegistry.PHASE_90_ID);
    public static final DeferredBlock<PedalBlock> CHORUS = registerPedalBlock(PedalRegistry.CHORUS_ID);
    public static final DeferredBlock<PedalBlock> FLANGER = registerPedalBlock(PedalRegistry.FLANGER_ID);
    public static final DeferredBlock<PedalBlock> TREMOLO = registerPedalBlock(PedalRegistry.TREMOLO_ID);
    public static final DeferredBlock<PedalBlock> DIGITAL_DELAY = registerPedalBlock(PedalRegistry.DIGITAL_DELAY_ID);
    public static final DeferredBlock<PedalBlock> REVERB = registerPedalBlock(PedalRegistry.REVERB_ID);
    public static final DeferredBlock<PedalBlock> JUNCTION_BOX = registerPedalBlock(PedalRegistry.JUNCTION_BOX_ID);
    public static final DeferredBlock<PedalBlock> POWER_SUPPLY_SMALL = registerPedalBlock(PedalRegistry.POWER_SUPPLY_SMALL_ID);
    public static final DeferredBlock<PedalBlock> POWER_SUPPLY = registerPedalBlock(PedalRegistry.POWER_SUPPLY_ID);
    public static final DeferredBlock<PedalBlock> POWER_SUPPLY_LARGE = registerPedalBlock(PedalRegistry.POWER_SUPPLY_LARGE_ID);
    public static final DeferredBlock<PedalBlock> RISER = registerPedalBlock(PedalRegistry.RISER_ID);

    public static final List<DeferredBlock<PedalBlock>> PEDAL_BLOCKS = List.of(
            TUNER, COMPRESSOR, NOISE_SUPPRESSOR, GRAPHIC_EQ, WAH, DYNAMIC_WAH,
            BLUES_DRIVER, OVERDRIVE, TUBE_SCREAMER, SUPER_OVERDRIVE, DISTORTION, RAT_2, METAL_ZONE, BIG_MUFF,
            PHASE_90, CHORUS, FLANGER, TREMOLO, DIGITAL_DELAY, REVERB,
            JUNCTION_BOX, POWER_SUPPLY_SMALL, POWER_SUPPLY, POWER_SUPPLY_LARGE, RISER);

    public static final DeferredItem<PedalItem> TUNER_ITEM = registerPedalItem(TUNER);
    public static final DeferredItem<PedalItem> COMPRESSOR_ITEM = registerPedalItem(COMPRESSOR);
    public static final DeferredItem<PedalItem> NOISE_SUPPRESSOR_ITEM = registerPedalItem(NOISE_SUPPRESSOR);
    public static final DeferredItem<PedalItem> GRAPHIC_EQ_ITEM = registerPedalItem(GRAPHIC_EQ);
    public static final DeferredItem<PedalItem> WAH_ITEM = registerPedalItem(WAH);
    public static final DeferredItem<PedalItem> DYNAMIC_WAH_ITEM = registerPedalItem(DYNAMIC_WAH);
    public static final DeferredItem<PedalItem> BLUES_DRIVER_ITEM = registerPedalItem(BLUES_DRIVER);
    public static final DeferredItem<PedalItem> OVERDRIVE_ITEM = registerPedalItem(OVERDRIVE);
    public static final DeferredItem<PedalItem> TUBE_SCREAMER_ITEM = registerPedalItem(TUBE_SCREAMER);
    public static final DeferredItem<PedalItem> SUPER_OVERDRIVE_ITEM = registerPedalItem(SUPER_OVERDRIVE);
    public static final DeferredItem<PedalItem> DISTORTION_ITEM = registerPedalItem(DISTORTION);
    public static final DeferredItem<PedalItem> RAT_2_ITEM = registerPedalItem(RAT_2);
    public static final DeferredItem<PedalItem> METAL_ZONE_ITEM = registerPedalItem(METAL_ZONE);
    public static final DeferredItem<PedalItem> BIG_MUFF_ITEM = registerPedalItem(BIG_MUFF);
    public static final DeferredItem<PedalItem> PHASE_90_ITEM = registerPedalItem(PHASE_90);
    public static final DeferredItem<PedalItem> CHORUS_ITEM = registerPedalItem(CHORUS);
    public static final DeferredItem<PedalItem> FLANGER_ITEM = registerPedalItem(FLANGER);
    public static final DeferredItem<PedalItem> TREMOLO_ITEM = registerPedalItem(TREMOLO);
    public static final DeferredItem<PedalItem> DIGITAL_DELAY_ITEM = registerPedalItem(DIGITAL_DELAY);
    public static final DeferredItem<PedalItem> REVERB_ITEM = registerPedalItem(REVERB);
    public static final DeferredItem<PedalItem> JUNCTION_BOX_ITEM = registerPedalItem(JUNCTION_BOX);
    public static final DeferredItem<PedalItem> POWER_SUPPLY_SMALL_ITEM = registerPedalItem(POWER_SUPPLY_SMALL);
    public static final DeferredItem<PedalItem> POWER_SUPPLY_ITEM = registerPedalItem(POWER_SUPPLY);
    public static final DeferredItem<PedalItem> POWER_SUPPLY_LARGE_ITEM = registerPedalItem(POWER_SUPPLY_LARGE);
    public static final DeferredItem<PedalItem> RISER_ITEM = registerPedalItem(RISER);

    public static final List<DeferredItem<PedalItem>> PEDAL_ITEMS = List.of(
            TUNER_ITEM, COMPRESSOR_ITEM, NOISE_SUPPRESSOR_ITEM, GRAPHIC_EQ_ITEM, WAH_ITEM, DYNAMIC_WAH_ITEM,
            BLUES_DRIVER_ITEM, OVERDRIVE_ITEM, TUBE_SCREAMER_ITEM, SUPER_OVERDRIVE_ITEM, DISTORTION_ITEM, RAT_2_ITEM,
            METAL_ZONE_ITEM, BIG_MUFF_ITEM, PHASE_90_ITEM, CHORUS_ITEM, FLANGER_ITEM, TREMOLO_ITEM,
            DIGITAL_DELAY_ITEM, REVERB_ITEM,
            JUNCTION_BOX_ITEM, POWER_SUPPLY_SMALL_ITEM, POWER_SUPPLY_ITEM, POWER_SUPPLY_LARGE_ITEM, RISER_ITEM);

    // Pedalboard Blocks (4 sizes × 5 finishes via BOARD_CONTENTS)
    public static final DeferredBlock<PedalboardBlock> BOARD_SMALL = registerBoardBlock(BoardSize.SMALL);
    public static final DeferredBlock<PedalboardBlock> BOARD_MEDIUM = registerBoardBlock(BoardSize.MEDIUM);
    public static final DeferredBlock<PedalboardBlock> BOARD_LARGE = registerBoardBlock(BoardSize.LARGE);
    public static final DeferredBlock<PedalboardBlock> BOARD_XL = registerBoardBlock(BoardSize.XL);

    public static final DeferredItem<PedalboardItem> BOARD_SMALL_ITEM = registerBoardItem(BOARD_SMALL);
    public static final DeferredItem<PedalboardItem> BOARD_MEDIUM_ITEM = registerBoardItem(BOARD_MEDIUM);
    public static final DeferredItem<PedalboardItem> BOARD_LARGE_ITEM = registerBoardItem(BOARD_LARGE);
    public static final DeferredItem<PedalboardItem> BOARD_XL_ITEM = registerBoardItem(BOARD_XL);

    public static final List<DeferredItem<PedalboardItem>> BOARD_ITEMS = List.of(
            BOARD_SMALL_ITEM, BOARD_MEDIUM_ITEM, BOARD_LARGE_ITEM, BOARD_XL_ITEM);

    // 3 Dedicated Cable Items (Shield 15m, Patch, DC)
    public static final DeferredItem<PedalCableItem> SHIELD_CABLE = CreateMediaSystems.ITEMS.register("shield_cable",
            () -> new PedalCableItem(PedalCableItem.Kind.SHIELD, new Item.Properties().stacksTo(16)));
    public static final DeferredItem<PedalCableItem> PATCH_CABLE = CreateMediaSystems.ITEMS.register("patch_cable",
            () -> new PedalCableItem(PedalCableItem.Kind.PATCH, new Item.Properties().stacksTo(32)));
    public static final DeferredItem<PedalCableItem> DC_CABLE = CreateMediaSystems.ITEMS.register("dc_cable",
            () -> new PedalCableItem(PedalCableItem.Kind.DC, new Item.Properties().stacksTo(32)));

    public static final List<DeferredItem<PedalCableItem>> CABLE_ITEMS = List.of(SHIELD_CABLE, PATCH_CABLE, DC_CABLE);

    // Unified BlockEntityTypes (preserving legacy boss_mt_2 block entity ID alias!)
    public static final Supplier<BlockEntityType<PedalBlockEntity>> PEDAL_ENTITY = CreateMediaSystems.BLOCK_ENTITIES.register(
            "pedal", () -> {
                Block[] blocks = PEDAL_BLOCKS.stream().map(DeferredBlock::get).toArray(Block[]::new);
                return BlockEntityType.Builder.of(PedalBlockEntity::new, blocks).build(null);
            });
    public static final Supplier<BlockEntityType<PedalboardBlockEntity>> PEDALBOARD_ENTITY = CreateMediaSystems.BLOCK_ENTITIES.register(
            "pedalboard", () -> BlockEntityType.Builder.of(PedalboardBlockEntity::new,
                    BOARD_SMALL.get(), BOARD_MEDIUM.get(), BOARD_LARGE.get(), BOARD_XL.get()).build(null));

    // Custom Recipes (Cable Color & Board Finish)
    public static final Supplier<CableColorRecipe.Serializer> CABLE_COLOR_RECIPE = CreateMediaSystems.RECIPE_SERIALIZERS
            .register("cable_color", CableColorRecipe.Serializer::new);
    public static final Supplier<BoardFinishRecipe.Serializer> BOARD_FINISH_RECIPE = CreateMediaSystems.RECIPE_SERIALIZERS
            .register("board_finish", BoardFinishRecipe.Serializer::new);

    private static DeferredBlock<PedalBlock> registerPedalBlock(ResourceLocation id) {
        return CreateMediaSystems.BLOCKS.register(id.getPath(),
                () -> new PedalBlock(id, BlockBehaviour.Properties.of().strength(1.5f).sound(SoundType.METAL).noOcclusion()));
    }

    private static DeferredItem<PedalItem> registerPedalItem(DeferredBlock<PedalBlock> block) {
        return CreateMediaSystems.ITEMS.register(block.getId().getPath(),
                () -> new PedalItem(block.get(), block.getId(), new Item.Properties()));
    }

    private static DeferredBlock<PedalboardBlock> registerBoardBlock(BoardSize size) {
        return CreateMediaSystems.BLOCKS.register(size.blockId,
                () -> new PedalboardBlock(size, BlockBehaviour.Properties.of().strength(2.0f).sound(SoundType.METAL).noOcclusion()));
    }

    private static DeferredItem<PedalboardItem> registerBoardItem(DeferredBlock<PedalboardBlock> block) {
        return CreateMediaSystems.ITEMS.register(block.getId().getPath(),
                () -> new PedalboardItem(block.get(), new Item.Properties()));
    }

    /** Creates an ItemStack for any registered pedal with its saved {@link PedalState}. */
    public static ItemStack createPedalStack(PedalState state) {
        for (var item : PEDAL_ITEMS) {
            if (item.getId().equals(state.pedalId())) {
                return PedalItem.withState(new ItemStack(item.get()), state);
            }
        }
        return ItemStack.EMPTY;
    }

    public static ItemStack createBoardCableStack(PedalboardContents.CableKind kind, CableColor color) {
        return kind == PedalboardContents.CableKind.DC
                ? new ItemStack(DC_CABLE.get())
                : PedalCableItem.withColor(new ItemStack(PATCH_CABLE.get()), color);
    }

    public static ItemStack createCableStack(PedalCableItem.Kind kind, CableColor color) {
        return switch (kind) {
            case SHIELD -> PedalCableItem.withColor(new ItemStack(SHIELD_CABLE.get()), color);
            case PATCH -> PedalCableItem.withColor(new ItemStack(PATCH_CABLE.get()), color);
            case DC -> new ItemStack(DC_CABLE.get());
            case SPEAKER -> new ItemStack(AmpFeature.SPEAKER_CABLE.get());
        };
    }

    /** Populates extra color/finish showcase variants in the Creative Tab. */
    public static void addCreativeVariants(Item item, CreativeModeTab.Output output) {
        if (item instanceof PedalCableItem cable && cable.kind.colorable) {
            for (CableColor color : CableColor.values()) {
                if (color != CableColor.BLACK) {
                    output.accept(PedalCableItem.withColor(new ItemStack(cable), color));
                }
            }
        } else if (item instanceof PedalboardItem board) {
            for (BoardSize.Finish finish : BoardSize.Finish.values()) {
                if (finish != BoardSize.Finish.SLATTED_BLACK) {
                    output.accept(PedalboardItem.withContents(new ItemStack(board),
                            PedalboardContents.EMPTY.withFinish(finish)));
                }
            }
        }
    }

    @Override
    public void register(IEventBus modBus) {
        CreateMediaSystems.BLOCK_ENTITIES.addAlias(CreateMediaSystems.id("boss_mt_2"), CreateMediaSystems.id("pedal"));
        for (String legacyNs : CreateMediaSystems.LEGACY_IDS) {
            CreateMediaSystems.BLOCK_ENTITIES.addAlias(
                    ResourceLocation.fromNamespaceAndPath(legacyNs, "boss_mt_2"), CreateMediaSystems.id("pedal"));
        }

        NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
            if (event.getLevel() instanceof ServerLevel serverLevel) {
                PedalNetworkData.get(serverLevel).serverTick(serverLevel);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.level() instanceof ServerLevel level) {
                PedalNetworkData.get(level).syncTo(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.level() instanceof ServerLevel level) {
                PedalNetworkData.get(level).syncTo(player);
            }
        });
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player && player.level() instanceof ServerLevel level) {
                PedalNetworkData.get(level).onPlayerLoggedOut(level, player);
            }
        });
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        PedalboardPackets.register(registrar);
    }
}
