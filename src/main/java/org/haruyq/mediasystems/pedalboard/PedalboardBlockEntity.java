package org.haruyq.mediasystems.pedalboard;

import org.haruyq.mediasystems.platform.MsMath;

import org.haruyq.mediasystems.DeviceInfo;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.haruyq.mediasystems.advancement.CmsAdvancements;
import org.haruyq.mediasystems.advancement.CmsEvent;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.mediasystems.pedalboard.PedalboardContents.Waypoint;
import org.haruyq.mediasystems.stream.LiveSource;
import org.haruyq.mediasystems.stream.Streams;
import org.jetbrains.annotations.Nullable;

/**
 * Root BlockEntity of a multi-block pedalboard.
 * Owns all mounted pedals, internal patch/DC cables, stomp press animations, and LiveSource speaker relays.
 */
public final class PedalboardBlockEntity extends org.haruyq.mediasystems.CompatBlockEntity implements LiveSource, DeviceInfo {
    static final int STOMP_EVENT_BASE = 100;

    private BoardSize.Finish finish = BoardSize.Finish.SLATTED_BLACK;
    private final List<MountedPedal> pedals = new ArrayList<>();
    private final List<MountedPedal> pedalsView = Collections.unmodifiableList(pedals);
    private final List<BoardCable> cables = new ArrayList<>();
    private final List<BoardCable> cablesView = Collections.unmodifiableList(cables);
    private int visualRevision;
    private int nextUnitId = 1;
    private int nextCableId = 1;
    /** Client-only stomp animation timestamps keyed by unitId. */
    private final Map<Integer, Long> pressedAt = new HashMap<>();
    private final LiveOutputTracker outputs = new LiveOutputTracker();

    public PedalboardBlockEntity(BlockPos pos, BlockState state) {
        super(PedalboardFeature.PEDALBOARD_ENTITY.get(), pos, state);
    }

    public BoardSize size() {
        return getBlockState().getBlock() instanceof PedalboardBlock block ? block.size() : BoardSize.MEDIUM;
    }

    public Direction facing() {
        return getBlockState().getValue(PedalboardBlock.FACING);
    }

    public BoardSize.Finish finish() {
        return finish;
    }

    public List<MountedPedal> pedals() {
        return List.copyOf(pedals);
    }

    /** Zero-copy unmodifiable view of mounted pedals for render-thread hashing and drawing. */
    public List<MountedPedal> pedalsView() {
        return pedalsView;
    }

    public List<BoardCable> cables() {
        return List.copyOf(cables);
    }

    /** Zero-copy unmodifiable view of internal cables for render-thread drawing. */
    public List<BoardCable> cablesView() {
        return cablesView;
    }

    /** Monotonic revision incremented whenever finish, mounted pedals, or internal cables change. */
    public int visualRevision() {
        return visualRevision;
    }

    public PedalboardContents snapshot() {
        return new PedalboardContents(finish, pedals, cables);
    }

    public void loadContents(PedalboardContents contents) {
        finish = contents.finish();
        pedals.clear();
        pedals.addAll(contents.pedals());
        cables.clear();
        cables.addAll(contents.cables());
        nextUnitId = pedals.stream().mapToInt(MountedPedal::unitId).max().orElse(0) + 1;
        nextCableId = cables.stream().mapToInt(BoardCable::id).max().orElse(0) + 1;
        visualRevision++;
        sync();
    }

    @Nullable
    public MountedPedal pedal(int unitId) {
        for (MountedPedal p : pedals) {
            if (p.unitId() == unitId) return p;
        }
        return null;
    }

    /** Returns true if the mounted unit has DC power (or is passive/doesn't require DC). */
    public boolean isUnitPowered(int unitId) {
        MountedPedal unit = pedal(unitId);
        return unit != null && isUnitPowered(unit);
    }

    /** Zero-lookup overload when the caller already holds the {@link MountedPedal} entry. */
    public boolean isUnitPowered(MountedPedal unit) {
        PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
        if (spec == null || !spec.requiresPower) return true;
        int unitId = unit.unitId();
        for (BoardCable cable : cables) {
            if (cable.kind() != CableKind.DC) continue;
            if (cable.toUnit() == unitId && isPowerSource(cable.fromUnit())) return true;
            if (cable.fromUnit() == unitId && isPowerSource(cable.toUnit())) return true;
        }
        return false;
    }

    private boolean isPowerSource(int unitId) {
        MountedPedal unit = pedal(unitId);
        if (unit == null) return false;
        PedalSpec spec = PedalRegistry.get(unit.state().pedalId());
        return spec != null && spec.category == PedalSpec.Category.POWER_SUPPLY;
    }

    public boolean isJackOccupiedInternally(int unitId, String jackName) {
        for (BoardCable cable : cables) {
            if (cable.touches(unitId, jackName)) return true;
        }
        return false;
    }

    /** Mounts a pedal onto the board if geometry/OBB/plug checks pass; returns the created unitId or -1. */
    public int mountPedal(PedalState pedalState, float u, float v, float yawDeg, boolean under) {
        PedalSpec spec = PedalRegistry.get(pedalState.pedalId());
        if (spec == null) return -1;
        float su = BoardGeometry.snap(u);
        float sv = BoardGeometry.snap(v);
        float syaw = BoardGeometry.normalizeYaw(yawDeg);
        var check = BoardGeometry.validatePlacement(size(), finish, pedals, cables, spec, su, sv, syaw, under);
        if (!check.valid()) return -1;
        int id = nextUnitId++;
        pedals.add(new MountedPedal(id, su, sv, syaw, check.resolvedLayer(), check.riserUnitId(), pedalState));
        visualRevision++;
        sync();
        return id;
    }

    /** Removes a mounted pedal (and any pedals stacked on it if it's a riser, plus attached cables); returns returned items. */
    public List<ItemStack> unmountPedal(int unitId) {
        MountedPedal target = pedal(unitId);
        if (target == null) return List.of();
        List<ItemStack> dropped = new ArrayList<>();
        List<Integer> toRemove = new ArrayList<>();
        toRemove.add(unitId);
        for (MountedPedal p : pedals) {
            if (p.riserUnitId() == unitId) toRemove.add(p.unitId());
        }
        for (int removeId : toRemove) {
            MountedPedal removing = pedal(removeId);
            if (removing == null) continue;
            pedals.removeIf(p -> p.unitId() == removeId);
            ItemStack pedalStack = PedalboardFeature.createPedalStack(removing.state());
            if (!pedalStack.isEmpty()) dropped.add(pedalStack);
            cables.removeIf(cable -> {
                if (!cable.touchesUnit(removeId)) return false;
                dropped.add(PedalboardFeature.createBoardCableStack(cable.kind(), cable.color()));
                return true;
            });
            if (level instanceof ServerLevel serverLevel) {
                dropped.addAll(PedalNetworkData.get(serverLevel).disconnectUnit(serverLevel, worldPosition, removeId));
            }
        }
        visualRevision++;
        sync();
        return dropped;
    }

    /** Connects two internal jacks with a patch or DC cable (with optional waypoints/under-board routing). */
    public boolean connectInternal(CableKind kind, CableColor color,
                                   int fromUnit, String fromJack, int toUnit, String toJack,
                                   List<Waypoint> waypoints) {
        if (fromUnit == toUnit) return false;
        MountedPedal a = pedal(fromUnit), b = pedal(toUnit);
        if (a == null || b == null) return false;
        PedalSpec specA = PedalRegistry.get(a.state().pedalId());
        PedalSpec specB = PedalRegistry.get(b.state().pedalId());
        if (specA == null || specB == null) return false;
        PedalSpec.JackSpec ja = specA.jack(fromJack), jb = specB.jack(toJack);
        if (ja == null || jb == null || !ja.kind().compatibleWith(jb.kind())) return false;
        if (kind == CableKind.PATCH && !ja.kind().isAudio()) return false;
        if (kind == CableKind.DC && !ja.kind().isDc()) return false;
        if (isJackOccupiedInternally(fromUnit, fromJack) || isJackOccupiedInternally(toUnit, toJack)) return false;
        if (level instanceof ServerLevel serverLevel) {
            var net = PedalNetworkData.get(serverLevel);
            if (net.isJackOccupied(new JackAddress(worldPosition, fromUnit, fromJack))
                    || net.isJackOccupied(new JackAddress(worldPosition, toUnit, toJack))) {
                return false;
            }
        }
        if (!BoardGeometry.hasJackClearance(size(), finish, pedals, a, ja)
                || !BoardGeometry.hasJackClearance(size(), finish, pedals, b, jb)) {
            return false;
        }
        // Normalize direction: always store OUT -> IN so graph traversal is trivial.
        int srcUnit = fromUnit, dstUnit = toUnit;
        String srcJack = fromJack, dstJack = toJack;
        List<Waypoint> orderedWps = new ArrayList<>(waypoints);
        if (ja.kind() == PedalSpec.JackKind.AUDIO_IN || ja.kind() == PedalSpec.JackKind.DC_IN) {
            srcUnit = toUnit;
            srcJack = toJack;
            dstUnit = fromUnit;
            dstJack = fromJack;
            java.util.Collections.reverse(orderedWps);
        }
        // Clamp waypoints to usable board space & disable under-board on flat cases.
        List<Waypoint> cleanWps = new ArrayList<>();
        for (Waypoint wp : orderedWps) {
            if (cleanWps.size() >= 12) break;
            cleanWps.add(new Waypoint(
                    MsMath.clamp(BoardGeometry.snap(wp.u()), 0.3f, size().widthPx() - 0.3f),
                    MsMath.clamp(BoardGeometry.snap(wp.v()), 0.3f, size().depthPx() - 0.3f),
                    finish.slatted && wp.underBoard()));
        }
        cables.add(new BoardCable(nextCableId++, kind, kind == CableKind.DC ? CableColor.BLACK : color,
                srcUnit, srcJack, dstUnit, dstJack, cleanWps));
        visualRevision++;
        sync();
        return true;
    }

    /** Disconnects any internal cable touching (unitId, jackName) and returns its item stack. */
    public ItemStack disconnectInternalJack(int unitId, String jackName) {
        for (int i = 0; i < cables.size(); i++) {
            BoardCable c = cables.get(i);
            if (c.touches(unitId, jackName)) {
                cables.remove(i);
                visualRevision++;
                sync();
                return PedalboardFeature.createBoardCableStack(c.kind(), c.color());
            }
        }
        return ItemStack.EMPTY;
    }

    public void setControl(int unitId, int controlIndex, int value) {
        for (int i = 0; i < pedals.size(); i++) {
            MountedPedal p = pedals.get(i);
            if (p.unitId() == unitId) {
                PedalState next = p.state().withValue(controlIndex, value);
                if (!next.equals(p.state())) {
                    pedals.set(i, p.withState(next));
                    visualRevision++;
                    sync();
                }
                return;
            }
        }
    }

    public boolean toggleStomp(int unitId, @Nullable Player player) {
        for (int i = 0; i < pedals.size(); i++) {
            MountedPedal p = pedals.get(i);
            if (p.unitId() == unitId) {
                PedalSpec spec = PedalRegistry.get(p.state().pedalId());
                if (spec == null || !spec.hasFootSwitch()) return false;
                if (spec.requiresPower && !isUnitPowered(unitId)) {
                    CmsAdvancements.award(player, CmsEvent.NO_SOUND);
                }
                PedalState next = p.state().toggle();
                pedals.set(i, p.withState(next));
                visualRevision++;
                sync();
                if (level != null) {
                    level.blockEvent(worldPosition, getBlockState().getBlock(), STOMP_EVENT_BASE + (unitId & 0xFF), unitId);
                    level.playSound(null, worldPosition,
                            next.enabled() ? SoundEvents.STONE_BUTTON_CLICK_ON : SoundEvents.STONE_BUTTON_CLICK_OFF,
                            SoundSource.BLOCKS, .30f, 1.20f);
                }
                return true;
            }
        }
        return false;
    }

    public long pressedAt(int unitId) {
        return pressedAt.getOrDefault(unitId, 0L);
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
        if (id >= STOMP_EVENT_BASE) {
            if (level != null && level.isClientSide) {
                pressedAt.put(value, System.nanoTime());
            }
            return true;
        }
        return super.triggerEvent(id, value);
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
    public boolean addToDeviceTooltip(List<Component> tooltip, boolean isPlayerSneaking) {
        tooltip.add(Component.literal("    ").append(getBlockState().getBlock().getName())
                .append(Component.literal(" (").withStyle(ChatFormatting.DARK_GRAY))
                .append(finish.displayName().copy().withStyle(ChatFormatting.GRAY))
                .append(Component.literal(")").withStyle(ChatFormatting.DARK_GRAY)));
        if (pedals.isEmpty()) {
            tooltip.add(Component.literal("     ")
                    .append(Component.translatable("pedalboard.media_systems.goggles.empty"))
                    .withStyle(ChatFormatting.DARK_GRAY));
            return true;
        }
        for (MountedPedal p : pedals) {
            PedalSpec spec = PedalRegistry.get(p.state().pedalId());
            if (spec == null) continue;
            boolean powered = isUnitPowered(p.unitId());
            ChatFormatting color = !powered && spec.requiresPower ? ChatFormatting.RED
                    : p.state().enabled() ? ChatFormatting.GREEN : ChatFormatting.GRAY;
            String tagKey = p.layer() == MountLayer.UNDER ? "pedalboard.media_systems.goggles.tag_under"
                    : !powered && spec.requiresPower ? "pedalboard.media_systems.goggles.tag_unpowered"
                    : spec.hasFootSwitch()
                            ? (p.state().enabled() ? "pedalboard.media_systems.goggles.tag_on"
                                    : "pedalboard.media_systems.goggles.tag_bypass")
                            : null;
            var line = Component.literal("     ").append(spec.displayName().copy().withStyle(color));
            if (tagKey != null) {
                line.append(Component.literal(" [").withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.translatable(tagKey).withStyle(ChatFormatting.DARK_GRAY))
                        .append(Component.literal("]").withStyle(ChatFormatting.DARK_GRAY));
            }
            tooltip.add(line);
        }
        return true;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.put("Contents", snapshot().save());
        tag.putInt("NextUnit", nextUnitId);
        tag.putInt("NextCable", nextCableId);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        PedalboardContents contents = PedalboardContents.load(tag.getCompound("Contents"));
        finish = contents.finish();
        pedals.clear();
        pedals.addAll(contents.pedals());
        cables.clear();
        cables.addAll(contents.cables());
        nextUnitId = Math.max(tag.getInt("NextUnit"), pedals.stream().mapToInt(MountedPedal::unitId).max().orElse(0) + 1);
        nextCableId = Math.max(tag.getInt("NextCable"), cables.stream().mapToInt(BoardCable::id).max().orElse(0) + 1);
        visualRevision++;
        outputs.readUpdate(tag);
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
