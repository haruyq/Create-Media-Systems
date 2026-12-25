package org.haruyq.mediasystems.blocks.display;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.client.TextPromptScreen;
import org.haruyq.mediasystems.stream.StreamPackets;
import org.haruyq.mediasystems.stream.UrlPolicy;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
//? if >=1.21 {
import net.minecraft.world.ItemInteractionResult;
//?}
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.haruyq.mediasystems.platform.MsTags;

/**
 * A picture on a wall, like WaterMedia's images in WaterFrames' frames: a display (same size and quill) that shows
 * an image from a link instead of a Blu-ray player's video, see-through where the image is. Right-click it with a
 * wrench to change the link; Shift+right-click with the Tuning Wrench takes its frame (the black panel) away or puts it back.
 */
public class ImageViewerBlock extends DisplayBlock {
//? if >=1.21 {
    private static final MapCodec<ImageViewerBlock> CODEC = simpleCodec(ImageViewerBlock::new);
//?}
    /** With its frame, the picture sits on a black panel; without, only the picture shows. */
    public static final BooleanProperty FRAMED = BooleanProperty.create("framed");

    public ImageViewerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FRAMED, true));
    }

//? if >=1.21 {
    @Override
    protected MapCodec<ImageViewerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FRAMED);
    }

    //? if >=1.21 {
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(MsTags.Items.TOOLS_WRENCH)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (level.isClientSide && level.getBlockEntity(anchor(level, pos)) instanceof Entity viewer) {
            TextPromptScreen.open("media_systems.screen.image", viewer.image(), UrlPolicy.MAX_LENGTH,
                    value -> MsNetwork.sendToServer(new SetImage(viewer.getBlockPos(), value)));
        }
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }
    //?} else {
    /*@Override
    public net.minecraft.world.InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                                     InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        if (!stack.is(MsTags.Items.TOOLS_WRENCH)) {
            return net.minecraft.world.InteractionResult.PASS;
        }
        if (level.isClientSide && level.getBlockEntity(anchor(level, pos)) instanceof Entity viewer) {
            TextPromptScreen.open("media_systems.screen.image", viewer.image(), UrlPolicy.MAX_LENGTH,
                    value -> MsNetwork.sendToServer(new SetImage(viewer.getBlockPos(), value)));
        }
        return net.minecraft.world.InteractionResult.sidedSuccess(level.isClientSide);
    }*/
    //?}

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    /** Nothing to relay: its picture is fetched by each computer that shows it. */
    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return null;
    }

    /** An image viewer: the link of its picture, which every client fetches itself (see Images). */
    public static class Entity extends ScreenEntity {
        private String image = "";

        public Entity(BlockPos pos, BlockState state) {
            super(DisplayFeature.IMAGE_VIEWER_ENTITY.get(), pos, state);
        }

        public String image() {
            return image;
        }

        public void setImage(String image) {
            this.image = image;
            changed();
        }

        public boolean framed() {
            return getBlockState().getValue(FRAMED);
        }

        /** Its picture stops light only in its frame. */
        @Override
        public boolean occludes() {
            return framed();
        }

        @Override
        protected Component shows() {
            return image.isEmpty() ? Component.translatable("media_systems.image_viewer.empty")
                    : Component.literal(image.length() > 48 ? image.substring(0, 47) + "…" : image);
        }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (!image.isEmpty()) {
                tag.putString("Image", image);
            }
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            image = tag.getString("Image");
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            CompoundTag tag = super.getUpdateTag(registries);
            // Every client fetches the image itself: a link the server no longer allows reaches none of them.
            if (!UrlPolicy.isAllowed(image)) {
                tag.remove("Image");
            }
            return tag;
        }
    }

    /** Client → server: a wrench set the link of the image viewer at {@code viewer}; empty clears it. */
    public record SetImage(BlockPos viewer, String url) implements MsPacket {
        public static final PacketType<SetImage> TYPE = PacketType.of(MediaSystems.id("set_image"), SetImage.class);
        public static final PacketCodec<ByteBuf, SetImage> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetImage::viewer,
                StreamPackets.URL, SetImage::url,
                SetImage::new);

        @Override
        public PacketType<SetImage> packetType() {
            return TYPE;
        }
    }

    /** A wrench holder set an image viewer's link (empty clears it); only to a host the server allows. */
    static void setImage(ServerPlayer player, SetImage payload) {
        BlockPos pos = payload.viewer();
        Entity viewer = ScreenEntity.near(player, pos, Reach.HAND, Entity.class);
        if (!player.isHolding(stack -> stack.is(MsTags.Items.TOOLS_WRENCH)) || viewer == null) {
            return;
        }
        String url = payload.url().trim();
        if (!url.isEmpty() && !UrlPolicy.isAllowed(url)) {
            player.displayClientMessage(Component.translatable("media_systems.url.rejected").withStyle(ChatFormatting.RED), true);
            return;
        }
        viewer.setImage(url);
    }

    public static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetImage.TYPE, SetImage.CODEC,
                (payload, context) -> setImage((ServerPlayer) context.player(), payload));
    }
}
