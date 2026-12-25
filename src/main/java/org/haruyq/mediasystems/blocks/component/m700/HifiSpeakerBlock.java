package org.haruyq.mediasystems.blocks.component.m700;

import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.mediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
//? if >=1.21 {
import net.minecraft.world.ItemInteractionResult;
//?}
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class HifiSpeakerBlock extends SpeakerBlock implements SableCompat.SilentAssemblyRemoval {
//? if >=1.21 {
    private static final MapCodec<HifiSpeakerBlock> CODEC = simpleCodec(HifiSpeakerBlock::new);
//?}
    private static final VoxelShape ALONG_Z = Shapes.or(Block.box(2.5, 0, 3, 13.5, 1, 13), Block.box(3.5, 1, 4, 12.5, 16, 12));
    private static final VoxelShape ALONG_X = Shapes.or(Block.box(3, 0, 2.5, 13, 1, 13.5), Block.box(4, 1, 3.5, 12, 16, 12.5));

    public HifiSpeakerBlock(Properties properties) {
        super(properties);
    }

//? if >=1.21 {
    @Override
    protected MapCodec<? extends SpeakerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public InteractionResult onWrenched(BlockState state, UseOnContext context) {
        Level level = context.getLevel();
        if (!level.isClientSide) {
            level.setBlock(context.getClickedPos(), state.setValue(FACING, state.getValue(FACING).getClockWise()), Block.UPDATE_ALL);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return state.getValue(FACING).getAxis() == Direction.Axis.X ? ALONG_X : ALONG_Z;
    }

    //? if >=1.21 {
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(HifiFeature.HIFI_CABLE.get())) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof Entity speaker) {
            speaker.connect((ServerPlayer) player, stack);
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return unplugInteraction(level, pos, player);
    }
    //?} else {
    /*@Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        if (stack.is(HifiFeature.HIFI_CABLE.get())) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof Entity speaker) {
                speaker.connect((ServerPlayer) player, stack);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return unplugInteraction(level, pos, player);
    }*/
    //?}

    private InteractionResult unplugInteraction(Level level, BlockPos pos, Player player) {
        if (!player.isShiftKeyDown() || !(level.getBlockEntity(pos) instanceof Entity speaker) || speaker.source().isEmpty()) {
            return InteractionResult.PASS;
        }
        if (level instanceof ServerLevel server) {
            player.getInventory().placeItemBackInInventory(speaker.unplug(server));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof Entity speaker && speaker.cabled) {
            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(HifiFeature.HIFI_CABLE.get()));
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != HifiFeature.HIFI_SPEAKER_ENTITY.get() ? null
                : (l, p, s, be) -> ((Entity) be).tick((ServerLevel) l);
    }

    public static class Entity extends SpeakerBlock.Entity {
        /** Whether a cable was used up to link it, which pulling it out gives back (a range quill links it without one). */
        private boolean cabled;

        public Entity(BlockPos pos, BlockState state) {
            super(HifiFeature.HIFI_SPEAKER_ENTITY.get(), pos, state);
        }

        void connect(ServerPlayer player, ItemStack cable) {
            HifiCableItem.From from = HifiCableItem.picked(player);
            ServerLevel level = player.serverLevel();
            if (from == null || from.stack().dimension() != level.dimension() || !level.isLoaded(from.stack().pos())
                    || !(level.getBlockEntity(from.stack().pos()) instanceof HifiStackBlock.Entity stack)
                    || !stack.has(Unit.AMPLIFIER)) {
                player.displayClientMessage(Component.translatable("media_systems.hifi.pick_terminal")
                        .withStyle(ChatFormatting.RED), true);
                return;
            }
            if (SableCompat.distance(level, from.stack().pos(), worldPosition) > HifiCableItem.MAX_LENGTH) {
                player.displayClientMessage(Component.translatable("media_systems.hifi.cable_too_short",
                        HifiCableItem.MAX_LENGTH).withStyle(ChatFormatting.RED), true);
                return;
            }
            if (!cabled) {
                org.haruyq.mediasystems.platform.MsCompat.consume(cable, 1, player);
                cabled = true;
            }
            configure(level, from.stack().pos(), 1, from.channel());
            CmsAdvancements.checkStereoSpeakers(player, level, from.stack().pos());
            HifiCableItem.done(player);
            level.playSound(null, worldPosition, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.4f, 1.3f);
            player.displayClientMessage(Component.translatable("media_systems.hifi.speaker_connected",
                    from.channel().label()), true);
        }

        ItemStack unplug(ServerLevel level) {
            ItemStack cable = cabled ? new ItemStack(HifiFeature.HIFI_CABLE.get()) : ItemStack.EMPTY;
            cabled = false;
            configure(level, null, 1, Streams.Channel.MIX);
            level.playSound(null, worldPosition, SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.4f, 0.8f);
            return cable;
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putBoolean("Cabled", cabled);
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            cabled = tag.getBoolean("Cabled");
        }
    }
}
