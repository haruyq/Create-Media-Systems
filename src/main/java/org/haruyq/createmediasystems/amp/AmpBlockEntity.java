package org.haruyq.createmediasystems.amp;

import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.pedalboard.LiveOutputTracker;
import org.haruyq.createmediasystems.stream.LiveSource;
import org.haruyq.createmediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

/**
 * BlockEntity for Guitar Amplifiers (Combos & Heads) and 4x12 Speaker Cabinets.
 * Persists knobs, channel selection, custom NAM/IR overrides, and also relays CMS {@link LiveSource}
 * speaker links when patched via LINE OUT to a mixer or speaker.
 */
public final class AmpBlockEntity extends BlockEntity implements LiveSource {
    private AmpState ampState;
    private final LiveOutputTracker outputs = new LiveOutputTracker();

    public AmpBlockEntity(BlockPos pos, BlockState state) {
        super(AmpFeature.AMP_ENTITY.get(), pos, state);
        ResourceLocation id = state.getBlock() instanceof AmpBlock b ? b.ampId() : AmpRegistry.MARSHALL_JCM800_ID;
        AmpSpec spec = AmpRegistry.get(id);
        this.ampState = spec != null ? spec.defaultState() : new AmpState(id, new int[0], "", "", false);
    }

    @Nullable
    public AmpSpec spec() {
        return AmpRegistry.get(ampState.ampId());
    }

    public AmpState ampState() {
        return ampState;
    }

    public Direction facing() {
        return getBlockState().hasProperty(AmpBlock.FACING) ? getBlockState().getValue(AmpBlock.FACING) : Direction.SOUTH;
    }

    public List<LiveOutputTracker.Output> liveOutputs() {
        return outputs.outputs();
    }

    /** Returns the spatial OpenAL output emitter right at this Combo/Cabinet's front speaker grille mouth. */
    @Nullable
    public LiveOutputTracker.Output selfSpeakerOutput() {
        AmpSpec spec = spec();
        if (spec == null || !spec.hasBuiltInSpeaker()) return null;
        Direction front = facing();
        Vec3 mouth = spec.speakerMouth(worldPosition, front);
        Vec3 aim = Streams.Sound.toward(front);
        float vol = spec.formFactor == AmpSpec.FormFactor.CABINET ? 1.15f : 1.05f;
        return new LiveOutputTracker.Output(worldPosition.immutable(), mouth, Optional.of(aim), Streams.Channel.MIX, vol);
    }

    public void setAmpState(AmpState next) {
        AmpSpec spec = AmpRegistry.get(next.ampId());
        this.ampState = spec != null ? next.normalized(spec) : next;
        sync();
    }

    public void setControl(int index, int value) {
        AmpState next = ampState.withValue(index, value);
        if (!next.equals(ampState)) {
            this.ampState = next;
            sync();
        }
    }

    public void setAssets(String customNam, String customIr, boolean cabBypass) {
        AmpState next = ampState.withCustomNam(customNam).withCustomIr(customIr).withCabBypass(cabBypass);
        if (!next.equals(ampState)) {
            this.ampState = next;
            sync();
        }
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    void serverTick(ServerLevel level) {
        if (outputs.expire(level)) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void heardThrough(ServerLevel level, BlockPos emitter, Vec3 origin, Optional<Vec3> aim,
                             Streams.Channel channel, float volume) {
        if (outputs.heardThrough(level, emitter, origin, aim, channel, volume)) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("AmpState", ampState.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ResourceLocation fallback = getBlockState().getBlock() instanceof AmpBlock b
                ? b.ampId() : AmpRegistry.MARSHALL_JCM800_ID;
        if (tag.contains("AmpState")) {
            this.ampState = AmpState.load(tag.getCompound("AmpState"), fallback);
        }
        outputs.readUpdate(tag);
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        outputs.writeUpdate(tag);
        return tag;
    }

    @Override
    @Nullable
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
