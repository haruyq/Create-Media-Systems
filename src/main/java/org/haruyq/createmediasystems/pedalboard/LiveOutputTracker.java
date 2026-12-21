package org.haruyq.createmediasystems.pedalboard;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.stream.Streams;

/**
 * Tracks speakers (direct or behind a {@link org.haruyq.createmediasystems.blocks.audio.LineMixerBlock})
 * that relay a {@link org.haruyq.createmediasystems.stream.LiveSource} pedal or pedalboard.
 */
public final class LiveOutputTracker {
    public record Output(BlockPos pos, Vec3 origin, Optional<Vec3> aim, Streams.Channel channel, float volume) {
    }

    private final Map<BlockPos, Output> outputs = new HashMap<>();
    private final Map<BlockPos, Long> heardAt = new HashMap<>();

    public List<Output> outputs() {
        return List.copyOf(outputs.values());
    }

    public boolean isEmpty() {
        return outputs.isEmpty();
    }

    /** Records an active speaker relay; returns true if synced state changed. */
    public boolean heardThrough(ServerLevel level, BlockPos emitter, Vec3 origin, Optional<Vec3> aim,
                                Streams.Channel channel, float volume) {
        Output output = new Output(emitter.immutable(), origin, aim, channel, volume);
        heardAt.put(output.pos(), level.getGameTime());
        return !output.equals(outputs.put(output.pos(), output));
    }

    /** Expires stale speakers that stopped relaying; returns true if any expired. */
    public boolean expire(ServerLevel level) {
        long now = level.getGameTime();
        if (heardAt.values().removeIf(at -> now - at > 2L * Streams.RELAY_TICKS)) {
            outputs.keySet().retainAll(heardAt.keySet());
            return true;
        }
        return false;
    }

    public void writeUpdate(CompoundTag tag) {
        ListTag list = new ListTag();
        for (Output out : outputs.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putLong("Pos", out.pos().asLong());
            entry.putDouble("X", out.origin().x);
            entry.putDouble("Y", out.origin().y);
            entry.putDouble("Z", out.origin().z);
            out.aim().ifPresent(aim -> {
                entry.putDouble("AimX", aim.x);
                entry.putDouble("AimY", aim.y);
                entry.putDouble("AimZ", aim.z);
            });
            entry.putInt("Channel", out.channel().ordinal());
            entry.putFloat("Volume", out.volume());
            list.add(entry);
        }
        tag.put("LiveOutputs", list);
    }

    public void readUpdate(CompoundTag tag) {
        if (!tag.contains("LiveOutputs", Tag.TAG_LIST)) return;
        outputs.clear();
        for (Tag raw : tag.getList("LiveOutputs", Tag.TAG_COMPOUND)) {
            CompoundTag entry = (CompoundTag) raw;
            Output out = new Output(
                    BlockPos.of(entry.getLong("Pos")),
                    new Vec3(entry.getDouble("X"), entry.getDouble("Y"), entry.getDouble("Z")),
                    entry.contains("AimX")
                            ? Optional.of(new Vec3(entry.getDouble("AimX"), entry.getDouble("AimY"), entry.getDouble("AimZ")))
                            : Optional.empty(),
                    Streams.Channel.byId(entry.getInt("Channel")),
                    entry.getFloat("Volume"));
            outputs.put(out.pos(), out);
        }
    }
}
