package org.haruyq.mediasystems;

import net.minecraft.core.BlockPos;
//? if <1.21 {
/*import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.nbt.CompoundTag;*/
//?}
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Version-portable {@link BlockEntity} base bridging MC 1.21's {@code HolderLookup.Provider} NBT hooks
 * ({@code loadAdditional}, {@code saveAdditional}, {@code getUpdateTag}, {@code saveCustomOnly}) to MC 1.20.1.
 */
public abstract class CompatBlockEntity extends BlockEntity {
    protected CompatBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    //? if <1.21 {
    /*protected HolderLookup.Provider registries() {
        return level != null ? level.registryAccess() : RegistryAccess.EMPTY;
    }

    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.load(tag);
    }

    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag);
    }

    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return super.getUpdateTag();
    }

    public CompoundTag saveCustomOnly(HolderLookup.Provider registries) {
        return saveWithoutMetadata();
    }

    public CompoundTag saveWithoutMetadata(HolderLookup.Provider registries) {
        return saveWithoutMetadata();
    }

    @Override
    public void load(CompoundTag tag) {
        loadAdditional(tag, registries());
    }

    @Override
    protected void saveAdditional(CompoundTag tag) {
        saveAdditional(tag, registries());
    }

    @Override
    public CompoundTag getUpdateTag() {
        return getUpdateTag(registries());
    }*/
    //?}
}
