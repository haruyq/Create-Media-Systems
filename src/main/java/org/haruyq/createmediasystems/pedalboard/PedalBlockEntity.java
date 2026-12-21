package org.haruyq.createmediasystems.pedalboard;

import com.simibubi.create.api.equipment.goggles.IHaveGoggleInformation;
import java.util.List;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.stream.LiveSource;
import org.haruyq.createmediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

/**
 * Unified BlockEntity for any floor-placed 1.0x pedal or utility unit.
 * Keeps full knob state, stomp animation time, and LiveSource speaker relays.
 */
public final class PedalBlockEntity extends BlockEntity implements LiveSource, IHaveGoggleInformation {
    static final int PRESS_EVENT = 1;

    private PedalState state;
    private long pressedAt;
    private final LiveOutputTracker outputs = new LiveOutputTracker();

    public PedalBlockEntity(BlockPos pos, BlockState blockState) {
        super(PedalboardFeature.PEDAL_ENTITY.get(), pos, blockState);
        ResourceLocation id = blockState.getBlock() instanceof PedalBlock pedal
                ? pedal.pedalId() : PedalRegistry.METAL_ZONE_ID;
        PedalSpec spec = PedalRegistry.get(id);
        this.state = spec != null ? spec.defaultState() : new PedalState(id, true, new int[0]);
    }

    public PedalState pedalState() {
        return state;
    }

    @Nullable
    public PedalSpec spec() {
        return PedalRegistry.get(state.pedalId());
    }

    public void applyState(PedalState next) {
        if (state.equals(next)) return;
        state = next;
        sync();
    }

    public void setControl(int controlIndex, int value) {
        PedalState next = state.withValue(controlIndex, value);
        if (next.equals(state)) return;
        state = next;
        sync();
    }

    public void setEnabled(boolean enabled) {
        PedalState next = state.withEnabled(enabled);
        if (next.equals(state)) return;
        state = next;
        if (level != null && !level.isClientSide) {
            BlockState bs = getBlockState();
            if (bs.hasProperty(BlockStateProperties.LIT) && bs.getValue(BlockStateProperties.LIT) != enabled) {
                level.setBlock(worldPosition, bs.setValue(BlockStateProperties.LIT, enabled), Block.UPDATE_ALL);
            }
        }
        sync();
    }

    public long pressedAt() {
        return pressedAt;
    }

    public List<LiveOutputTracker.Output> liveOutputs() {
        return outputs.outputs();
    }

    public void serverTick(ServerLevel serverLevel) {
        if (Streams.relayDue(serverLevel) && outputs.expire(serverLevel)) {
            sync();
        }
    }

    @Override
    public void heardThrough(ServerLevel level, BlockPos emitter, Vec3 origin, Optional<Vec3> aim,
                             Streams.Channel channel, float volume) {
        if (outputs.heardThrough(level, emitter, origin, aim, channel, volume)) {
            sync();
        }
    }

    @Override
    public boolean triggerEvent(int id, int value) {
        if (id != PRESS_EVENT) return super.triggerEvent(id, value);
        if (level != null && level.isClientSide) pressedAt = System.nanoTime();
        return true;
    }

    private void sync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            BlockState bs = getBlockState();
            level.sendBlockUpdated(worldPosition, bs, bs, Block.UPDATE_CLIENTS);
            if (level instanceof ServerLevel serverLevel) {
                PedalNetworkData.get(serverLevel).notifyTopologyChanged(serverLevel);
            }
        }
    }

    @Override
    public boolean addToGoggleTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        PedalSpec spec = spec();
        if (spec == null) return false;
        tooltip.add(Component.literal("    ").append(spec.displayName()));
        if (spec.hasFootSwitch()) {
            tooltip.add(Component.literal("     ")
                    .append(Component.translatable(state.enabled()
                            ? "pedalboard.create_media_systems.goggles.on"
                            : "pedalboard.create_media_systems.goggles.bypass"))
                    .withStyle(state.enabled() ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
        }
        for (var control : spec.controls) {
            tooltip.add(Component.literal("     ")
                    .append(spec.controlLabel(control).copy().withStyle(ChatFormatting.GRAY))
                    .append(Component.literal("  " + control.readout().apply(state.value(control.index())))
                            .withStyle(ChatFormatting.WHITE)));
        }
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Pedal", state.save());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ResourceLocation fallback = getBlockState().getBlock() instanceof PedalBlock pedal
                ? pedal.pedalId() : state.pedalId();
        if (tag.contains("Pedal")) {
            state = PedalState.load(tag.getCompound("Pedal"), fallback);
        } else {
            // Backward compatibility with legacy BOSS MT-2 saves (LEVEL/LOW/HIGH/MID_FREQ/MIDDLE/DIST ints).
            int[] legacy = loadLegacyMetalZone(tag, fallback);
            if (legacy != null) {
                boolean lit = !getBlockState().hasProperty(BlockStateProperties.LIT)
                        || getBlockState().getValue(BlockStateProperties.LIT);
                state = new PedalState(fallback, lit, legacy);
            }
        }
        outputs.readUpdate(tag);
    }

    @Nullable
    private static int[] loadLegacyMetalZone(CompoundTag tag, ResourceLocation id) {
        if (!PedalRegistry.METAL_ZONE_ID.equals(id)) return null;
        String[] keys = {"LEVEL", "LOW", "HIGH", "MID_FREQ", "MIDDLE", "DIST"};
        boolean any = false;
        int[] values = {55, 50, 50, 50, 50, 55};
        for (int i = 0; i < keys.length; i++) {
            if (tag.contains(keys[i])) {
                values[i] = tag.getInt(keys[i]);
                any = true;
            }
        }
        return any ? values : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = saveWithoutMetadata(registries);
        outputs.writeUpdate(tag);
        return tag;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
