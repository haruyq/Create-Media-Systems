package org.haruyq.mediasystems.blocks.video;

import org.haruyq.mediasystems.platform.PacketCodecs;

import org.haruyq.mediasystems.platform.PacketCodec;

import org.haruyq.mediasystems.platform.PacketType;

import org.haruyq.mediasystems.platform.MsPacket;

import org.haruyq.mediasystems.platform.MsNetwork;

import org.haruyq.mediasystems.stream.MediaSource;

import java.util.List;

import org.haruyq.mediasystems.MediaSystems;
import org.haruyq.mediasystems.DeviceInfo;
import org.haruyq.mediasystems.ItemSlot;
import org.haruyq.mediasystems.Reach;
import org.haruyq.mediasystems.SableCompat;
import org.haruyq.mediasystems.SyncedBlockEntity;
import org.haruyq.mediasystems.Wrenchable;
import org.haruyq.mediasystems.lighting.LightingFeature;
import org.haruyq.mediasystems.playback.NativeAudio;
import org.haruyq.mediasystems.disc.DriveEmulatorBlock;
import org.haruyq.mediasystems.screen.ScreenServerBlock;
import org.haruyq.mediasystems.stream.DiscDrive;
import org.haruyq.mediasystems.stream.DiscKind;
import org.haruyq.mediasystems.stream.DiscTransport;
import org.haruyq.mediasystems.stream.Downloads;
import org.haruyq.mediasystems.stream.MediaItem;
import org.haruyq.mediasystems.stream.PlaybackClock;
import org.haruyq.mediasystems.stream.Remotable;
import org.haruyq.mediasystems.stream.Tone;
import org.haruyq.mediasystems.stream.VideoSource;
import org.haruyq.mediasystems.stream.Streams;

import org.jetbrains.annotations.Nullable;

import com.mojang.serialization.MapCodec;

import io.netty.buffer.ByteBuf;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
//? if >=1.21 {
import net.minecraft.world.ItemInteractionResult;
//?}
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

/** Plays a disc's playlist for its linked displays and speakers. */
public class VideoPlayerBlock extends HorizontalDirectionalBlock implements EntityBlock, Wrenchable,
        SableCompat.SilentAssemblyRemoval {
//? if >=1.21 {
    private static final MapCodec<VideoPlayerBlock> CODEC = simpleCodec(VideoPlayerBlock::new);
//?}

    public record SetVolume(BlockPos pos, int volume) implements MsPacket {
        public static final PacketType<SetVolume> TYPE = PacketType.of(MediaSystems.id("video_player_volume"), SetVolume.class);
        public static final PacketCodec<ByteBuf, SetVolume> CODEC = PacketCodec.composite(
                PacketCodecs.BLOCK_POS, SetVolume::pos,
                PacketCodecs.VAR_INT, SetVolume::volume,
                SetVolume::new);

        @Override
        public PacketType<SetVolume> packetType() {
            return TYPE;
        }
    }

    static void registerPayloads(MsNetwork.Registrar registrar) {
        registrar.playToServer(SetVolume.TYPE, SetVolume.CODEC, (payload, context) -> {
            Player player = context.player();
            if (!player.getMainHandItem().is(LightingFeature.LIGHTING_LINK.get()) || !player.mayBuild()
                    || !SableCompat.mayInteract(player.level(), player, payload.pos())) {
                return;
            }
            Entity entity = Reach.blockEntity(player, payload.pos(), Reach.WRENCH_ALLOWED, Entity.class);
            if (entity != null) {
                entity.setVolume(payload.volume());
            }
        });
    }

    public VideoPlayerBlock(Properties properties) {
        super(properties);
        registerDefaultState(defaultBlockState().setValue(FACING, Direction.NORTH));
    }

//? if >=1.21 {
    @Override
    protected MapCodec<VideoPlayerBlock> codec() {
        return CODEC;
    }
//?}

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    //? if >=1.21 {
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        return ItemSlot.useItemOn(stack, level, pos, player, hand);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player,
                                               BlockHitResult hit) {
        return ItemSlot.useWithoutItem(level, pos, player);
    }
    //?} else {
    /*@Override
    public InteractionResult use(BlockState state, Level level, BlockPos pos, Player player,
                                 InteractionHand hand, BlockHitResult hit) {
        return ItemSlot.use(player.getItemInHand(hand), level, pos, player, hand);
    }*/
    //?}

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        ItemSlot.onRemove(this, state, level, pos, newState);
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Entity(pos, state);
    }

    @Override
    @Nullable
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide || type != VideoFeature.VIDEO_PLAYER_ENTITY.get() ? null
                : (l, p, s, be) -> ((Entity) be).tick();
    }

    public static class Entity extends SyncedBlockEntity implements DeviceInfo, VideoSource, Remotable, MediaSource.Captured,
            DiscDrive.Fed, DiscTransport.Deck, ItemSlot.Holder {
        private static final DiscTransport.Keys KEYS = new DiscTransport.Keys("Index", "Playing", "Paused", "From", "Ticks");
        private final ItemSlot cd = new ItemSlot("Cd", stack -> MediaItem.fits(stack, DiscKind.Slot.PICTURE));
        private final DiscTransport transport = new DiscTransport(this, false, new PlaybackClock());
        private int volume = 100;
        /** How much of the video playing its listeners have downloaded. Not saved. */
        private final Downloads downloads = new Downloads();

        public Entity(BlockPos pos, BlockState state) {
            super(VideoFeature.VIDEO_PLAYER_ENTITY.get(), pos, state);
        }

        @Nullable
        private DiscDrive drive() {
            return cd.isEmpty() && level != null ? DiscDrive.feeding(level, worldPosition, this) : null;
        }

        @Override
        public List<String> playlist() {
            DiscDrive drive = drive();
            return drive != null ? List.of(drive.link()) : MediaItem.linksOf(cd.get());
        }

        @Override
        public boolean plays(DiscKind kind) {
            return kind.fits(DiscKind.Slot.PICTURE);
        }

        @Override
        public void driveChanged(@Nullable Player by) {
            if (cd.isEmpty()) {
                insert(ItemStack.EMPTY, by);
            }
        }

        @Override
        public void driveRelinked(@Nullable Player by) {
            if (cd.isEmpty() && level != null) {
                // A seek to where it is: every listener loads the new link there, and they start together.
                transport.control(Action.SEEK_BY, 0, by, level.getGameTime());
            }
        }

        @Override
        public int index() {
            return transport.index();
        }

        public DiscTransport transport() {
            return transport;
        }

        @Override
        public void tickCaptured(long now) {
            transport.clock().tick(now);
            transport.advance(now);
        }

        @Override
        public float volume() {
            return volume / 100f;
        }

        public void setVolume(int percent) {
            int clamped = Mth.clamp(percent, 0, 100);
            if (clamped != volume) {
                volume = clamped;
                soundChanged();
            }
        }

        @Override
        public Tone tone() {
            return level == null ? Tone.FLAT : new Tone(EqualizerBlock.bands(level, worldPosition), 1);
        }

        private void soundChanged() {
            changed();
            if (level instanceof ServerLevel server) {
                Streams.changed(server, worldPosition);
            }
        }

        @Override
        @Nullable
        public Streams.Source nowPlaying() {
            DiscDrive drive = drive();
            DiscKind kind = drive != null ? drive.ready() : MediaItem.kindOf(cd.get());
            return kind == null ? null : transport.source(worldPosition, kind);
        }

        @Override
        public ItemSlot slot() {
            return cd;
        }

        @Override
        public void insert(ItemStack stack, @Nullable Player by) {
            cd.set(stack);
            transport.insert(by);
        }

        /** Every listener loads the entry from where it now is, and they start together (see Streams#loading). */
        @Override
        public void started(@Nullable Player by, boolean sought) {
            if (!sought) {
                downloads.clear();
            }
            if (level != null) {
                Streams.loading(this, by, transport.clock(), level.getGameTime());
            }
        }

        /** {@code action} from {@code by}'s remote; {@code value} is the entry (from 1) to select, or the volume in percent. */
        @Override
        public void control(Action action, int value, @Nullable Player by) {
            if (action == Action.VOLUME) {
                setVolume(value);
            } else if (level != null) {
                transport.control(action, value, by, level.getGameTime());
            }
        }

        @Override
        public void tick() {
            super.tick();
            if (level == null || level.isClientSide) {
                return;
            }
            long now = level.getGameTime();
            Streams.tick(this, transport.clock(), now);
            transport.advance(now);
            if (transport.clock().running()) {
                setChanged();
            }
        }

        @Override
        public void downloaded(ServerPlayer player, String url, float fraction) {
            List<String> playlist = playlist();
            if (transport.playing() && transport.index() < playlist.size() && playlist.get(transport.index()).equals(url)
                    && downloads.told(player, fraction)) {
                changed();
            }
        }

        @Override
        public void changed() {
            setChanged();
            if (level != null && !level.isClientSide) {
                sendData();
            }
        }

        @Override
        public Component state() {
            return transport.state();
        }

        @Override
        public boolean playing() {
            return transport.playing();
        }

        @Override
        public boolean paused() {
            return transport.paused();
        }

        @Override
        public boolean addToDeviceTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
            tooltip.add(Component.literal("    ").append(getBlockState().getBlock().getName()));
            List<String> playlist = playlist();
            boolean playing = transport.playing();
            tooltip.add(Component.literal("     ").append(state()).withStyle(playlist.isEmpty() ? ChatFormatting.GRAY
                    : !playing ? ChatFormatting.RED : transport.paused() ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
            DriveEmulatorBlock.Entity beside = cd.isEmpty() ? DriveEmulatorBlock.beside(level, worldPosition) : null;
            // A live screen share: what it shows and whose it is, not its link, its place in a list or a position.
            ScreenServerBlock.Entity sharing = beside == null && !playlist.isEmpty()
                    ? ScreenServerBlock.sharing(level, worldPosition, playlist.get(shownIndex())) : null;
            if (beside != null) {
                beside.describe(tooltip);
                tooltip.add(Component.empty());
            } else if (sharing != null) {
                sharing.describe(tooltip);
                tooltip.add(Component.empty());
            } else if (!playlist.isEmpty()) {
                tooltip.add(Component.literal("     ").append(track()).withStyle(ChatFormatting.GOLD));
                tooltip.add(Component.literal("     " + shorten(playlist.get(shownIndex())))
                        .withStyle(ChatFormatting.DARK_GRAY));
                tooltip.add(Component.empty());
            }
            if (playing && !transport.paused() && level != null && level.isClientSide) {
                NativeAudio.Playback playback = NativeAudio.playback(worldPosition);
                NativeAudio.Progress progress = playback == null ? null : playback.progress();
                if (progress != null && (sharing == null || progress.loading())) {
                    tooltip.add(Component.literal("     ").append(progress.loading()
                            ? Component.translatable("media_systems.video_player.loading").withStyle(ChatFormatting.YELLOW)
                            : Component.translatable("media_systems.video_player.position", value(PlaybackClock.format(progress.seconds())
                            + (progress.length() > 0 ? " / " + PlaybackClock.format(progress.length()) : ""), ChatFormatting.WHITE)))
                            .withStyle(ChatFormatting.GRAY));
                }
            }
            if (playing) {
                downloads.addTo(tooltip, "     ");
            }
            tooltip.add(Component.literal("     ").append(Component.translatable("media_systems.video_player.volume_value",
                    value(volume + "%", ChatFormatting.AQUA))).withStyle(ChatFormatting.GRAY));
            return true;
        }

        private static Component value(Object value, ChatFormatting color) {
            return Component.literal(String.valueOf(value)).withStyle(color);
        }

        private static String shorten(String url) {
            return url.length() > 40 ? url.substring(0, 39) + "…" : url;
        }

        @Override
        protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            tag.putInt("Volume", volume);
            cd.save(tag, registries);
            transport.save(tag, KEYS);
            if (clientPacket) {
                downloads.write(tag);
            }
        }

        @Override
        protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
            volume = tag.contains("Volume") ? Mth.clamp(tag.getInt("Volume"), 0, 100) : 100;
            cd.load(tag, registries);
            transport.load(tag, KEYS);
            if (clientPacket) {
                downloads.read(tag);
            }
        }
    }
}
