package org.haruyq.mediasystems;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Minimal synced BlockEntity replacing Create's SmartBlockEntity for devices that sync NBT to clients.
 */
public abstract class SyncedBlockEntity extends CompatBlockEntity {
    protected SyncedBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    public void tick() {
    }

    public void sendData() {
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    protected abstract void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket);

    protected abstract void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket);

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        write(tag, registries, false);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        //? if fabric {
        /*read(tag, registries, level != null && level.isClientSide);*/
        //?} else {
        read(tag, registries, false);
        //?}
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        write(tag, registries, true);
        return tag;
    }

    //? if !fabric {
    //? if >=1.21 {
    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        read(tag, registries, true);
    }
    //?} else {
    /*@Override
    public void handleUpdateTag(CompoundTag tag) {
        read(tag, registries(), true);
    }*/
    //?}
    //?}

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    //? if !fabric {
    //? if >=1.21 {
    @Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt, HolderLookup.Provider registries) {
        CompoundTag tag = pkt.getTag();
        read(tag == null ? new CompoundTag() : tag, registries, true);
    }
    //?} else {
    /*@Override
    public void onDataPacket(Connection net, ClientboundBlockEntityDataPacket pkt) {
        CompoundTag tag = pkt.getTag();
        read(tag == null ? new CompoundTag() : tag, registries(), true);
    }*/
    //?}
    //?}
}
