package org.haruyq.createmediasystems.pedalboard;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.haruyq.createmediasystems.CreateMediaSystems;
import org.haruyq.createmediasystems.blocks.audio.LineMixerBlock;
import org.haruyq.createmediasystems.blocks.audio.SpeakerBlock;
import org.haruyq.createmediasystems.items.instrument.InstrumentItem;
import org.haruyq.createmediasystems.items.instrument.WearableInstruments.Kind;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.InstrumentLink;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WaitingCable;
import org.haruyq.createmediasystems.pedalboard.PedalNetworkSnapshot.WorldCable;
import org.jetbrains.annotations.Nullable;

/**
 * Per-dimension persistent storage for external pedal/board cables, waiting floor shield plugs,
 * and active runtime player instrument shield connections (max 15m).
 */
public final class PedalNetworkData extends SavedData {
    private static final String DATA_NAME = CreateMediaSystems.MOD_ID + "_pedal_network";
    public static final double MAX_SHIELD_LENGTH = 15.0;

    private final List<WorldCable> cables = new ArrayList<>();
    private final List<WaitingCable> waiting = new ArrayList<>();
    private final Map<UUID, InstrumentLink> instruments = new HashMap<>();
    private int nextCableId = 1;
    private int nextWaitingId = 1;

    public static PedalNetworkData get(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(
                new Factory<>(PedalNetworkData::new, PedalNetworkData::load), DATA_NAME);
    }

    public PedalNetworkSnapshot snapshot() {
        return new PedalNetworkSnapshot(cables, waiting, List.copyOf(instruments.values()));
    }

    public boolean isJackOccupied(JackAddress jack) {
        for (WorldCable c : cables) if (c.touches(jack)) return true;
        for (WaitingCable w : waiting) if (w.anchor().equals(jack)) return true;
        for (InstrumentLink i : instruments.values()) if (i.target().equals(jack)) return true;
        return false;
    }

    public void syncTo(ServerPlayer player) {
        PacketDistributor.sendToPlayer(player, new PedalboardPackets.NetworkSync(snapshot()));
    }

    public void syncAll(ServerLevel level) {
        var packet = new PedalboardPackets.NetworkSync(snapshot());
        for (ServerPlayer player : level.players()) {
            PacketDistributor.sendToPlayer(player, packet);
        }
    }

    public void notifyTopologyChanged(ServerLevel level) {
        syncAll(level);
    }

    /** Connects two jacks across blocks with a shield, patch, or DC cable. */
    public boolean connectWorld(ServerLevel level, PedalCableItem.Kind kind, CableColor color,
                                JackAddress a, JackAddress b, @Nullable ServerPlayer player) {
        if (a.equals(b) || (a.pos().equals(b.pos()) && a.unitId() == b.unitId())) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.incompatible_jacks")
                        .withStyle(ChatFormatting.RED), true);
            }
            return false;
        }
        var kindA = a.resolveKind(level);
        var kindB = b.resolveKind(level);
        if (kindA == null || kindB == null || !kindA.compatibleWith(kindB)) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.incompatible_jacks")
                        .withStyle(ChatFormatting.RED), true);
            }
            return false;
        }
        if (kind == PedalCableItem.Kind.DC && !kindA.isDc()) return false;
        if (kind != PedalCableItem.Kind.DC && !kindA.isAudio()) return false;
        if (isJackOccupied(a) || isJackOccupied(b) || isInternalOccupied(level, a) || isInternalOccupied(level, b)) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.jack_occupied")
                        .withStyle(ChatFormatting.RED), true);
            }
            return false;
        }

        Vec3 posA = a.worldPosition(level);
        Vec3 posB = b.worldPosition(level);
        if (posA == null || posB == null) return false;
        if (posA.distanceTo(posB) > kind.maxLength + 0.25) {
            if (player != null) {
                player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.cable_too_long",
                        (int) kind.maxLength).withStyle(ChatFormatting.RED), true);
            }
            return false;
        }

        // Normalize OUT -> IN
        JackAddress from = a, to = b;
        if (kindA == PedalSpec.JackKind.AUDIO_IN || kindA == PedalSpec.JackKind.DC_IN) {
            from = b;
            to = a;
        }
        CableColor resolvedColor = kind == PedalCableItem.Kind.DC ? CableColor.BLACK : color;
        cables.add(new WorldCable(nextCableId++, kind, resolvedColor, from, to));
        linkOutputTarget(level, from, to);
        setDirty();
        syncAll(level);
        return true;
    }

    /** Plugs a shield cable into an AUDIO_IN jack and rests its loose 1/4" plug on the floor nearby. */
    public boolean placeWaitingShield(ServerLevel level, CableColor color, JackAddress anchor, Vec3 restPos) {
        var jackKind = anchor.resolveKind(level);
        if (jackKind != PedalSpec.JackKind.AUDIO_IN) return false;
        if (isJackOccupied(anchor) || isInternalOccupied(level, anchor)) return false;
        Vec3 jackPos = anchor.worldPosition(level);
        if (jackPos == null || jackPos.distanceTo(restPos) > 4.0) return false;
        waiting.add(new WaitingCable(nextWaitingId++, color, anchor, restPos));
        setDirty();
        syncAll(level);
        return true;
    }

    /**
     * Connects a player's currently held instrument (Stratocaster / Keytar) to an AUDIO_IN jack.
     * Reuses an existing WaitingCable on that jack if present; otherwise consumes 1 ShieldCable from inventory.
     */
    public boolean plugInstrument(ServerLevel level, ServerPlayer player, JackAddress anchor, Vec3 fallbackRestPos) {
        if (!holdsShieldInstrument(player)) return false;
        var jackKind = anchor.resolveKind(level);
        if (jackKind != PedalSpec.JackKind.AUDIO_IN) return false;
        Vec3 jackPos = anchor.worldPosition(level);
        if (jackPos == null || jackPos.distanceTo(player.position()) > MAX_SHIELD_LENGTH) {
            player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.cable_too_long",
                    (int) MAX_SHIELD_LENGTH).withStyle(ChatFormatting.RED), true);
            return false;
        }

        // If player is already plugged in elsewhere, transition the old cable back to Waiting first!
        if (instruments.containsKey(player.getUUID())) {
            unplugToWaiting(level, player.getUUID(), null);
        }

        // 1. Check if this jack already has a WaitingCable ready on the floor.
        CableColor color = null;
        Vec3 rest = fallbackRestPos;
        for (int i = 0; i < waiting.size(); i++) {
            WaitingCable w = waiting.get(i);
            if (w.anchor().equals(anchor)) {
                color = w.color();
                rest = w.restPos();
                waiting.remove(i);
                break;
            }
        }

        // 2. Otherwise, if jack is empty, consume a ShieldCableItem from player's inventory (or creative).
        if (color == null) {
            if (isJackOccupied(anchor) || isInternalOccupied(level, anchor)) return false;
            ItemStack shield = findShieldCable(player);
            if (shield.isEmpty()) {
                if (player.isCreative()) {
                    color = CableColor.BLACK;
                } else {
                    player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.needs_shield")
                            .withStyle(ChatFormatting.RED), true);
                    return false;
                }
            } else {
                color = PedalCableItem.colorOf(shield);
                if (!player.isCreative()) shield.shrink(1);
            }
        }

        List<LiveOutputTracker.Output> directOutputs = resolveDirectOutputs(level, anchor);
        instruments.put(player.getUUID(), new InstrumentLink(player.getUUID(), color, anchor, rest, directOutputs));
        level.playSound(null, player.blockPosition(), SoundEvents.LEVER_CLICK, SoundSource.PLAYERS, 0.5f, 1.35f);
        player.displayClientMessage(Component.translatable("pedalboard.create_media_systems.instrument_plugged"), true);
        setDirty();
        syncAll(level);
        return true;
    }

    /** Transitions an active player shield connection back to a WaitingCable resting on the floor. */
    public boolean unplugToWaiting(ServerLevel level, UUID playerId, @Nullable Component reason) {
        InstrumentLink link = instruments.remove(playerId);
        if (link == null) return false;
        if (link.target().resolveKind(level) == PedalSpec.JackKind.AUDIO_IN) {
            waiting.add(new WaitingCable(nextWaitingId++, link.color(), link.target(), link.fallbackRestPos()));
        } else {
            // Target block vanished; drop cable on floor at fallback pos.
            ItemStack drop = PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, link.color());
            Containers.dropItemStack(level, link.fallbackRestPos().x, link.fallbackRestPos().y + 0.1, link.fallbackRestPos().z, drop);
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(playerId);
        if (player != null) {
            level.playSound(null, player.blockPosition(), SoundEvents.TRIPWIRE_DETACH, SoundSource.PLAYERS, 0.45f, 0.9f);
            if (reason != null) player.displayClientMessage(reason, true);
        }
        setDirty();
        syncAll(level);
        return true;
    }

    /** Disconnects ANY external/waiting/instrument cable touching {@code jack} and returns its ItemStack. */
    public ItemStack disconnectJack(ServerLevel level, JackAddress jack) {
        for (int i = 0; i < cables.size(); i++) {
            WorldCable c = cables.get(i);
            if (c.touches(jack)) {
                cables.remove(i);
                unlinkOutputTarget(level, c.from(), c.to());
                setDirty();
                syncAll(level);
                return PedalboardFeature.createCableStack(c.kind(), c.color());
            }
        }
        for (int i = 0; i < waiting.size(); i++) {
            WaitingCable w = waiting.get(i);
            if (w.anchor().equals(jack)) {
                waiting.remove(i);
                setDirty();
                syncAll(level);
                return PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, w.color());
            }
        }
        for (Iterator<Map.Entry<UUID, InstrumentLink>> it = instruments.entrySet().iterator(); it.hasNext(); ) {
            var entry = it.next();
            if (entry.getValue().target().equals(jack)) {
                CableColor color = entry.getValue().color();
                it.remove();
                setDirty();
                syncAll(level);
                return PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, color);
            }
        }
        return ItemStack.EMPTY;
    }

    /** Disconnects all external/waiting/instrument cables attached to a specific mounted pedal on a board. */
    public List<ItemStack> disconnectUnit(ServerLevel level, BlockPos boardRoot, int unitId) {
        List<ItemStack> dropped = new ArrayList<>();
        boolean changed = false;
        for (Iterator<WorldCable> it = cables.iterator(); it.hasNext(); ) {
            WorldCable c = it.next();
            if (c.touchesUnit(boardRoot, unitId)) {
                unlinkOutputTarget(level, c.from(), c.to());
                dropped.add(PedalboardFeature.createCableStack(c.kind(), c.color()));
                it.remove();
                changed = true;
            }
        }
        for (Iterator<WaitingCable> it = waiting.iterator(); it.hasNext(); ) {
            WaitingCable w = it.next();
            if (w.anchor().pos().equals(boardRoot) && w.anchor().unitId() == unitId) {
                dropped.add(PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, w.color()));
                it.remove();
                changed = true;
            }
        }
        for (Iterator<Map.Entry<UUID, InstrumentLink>> it = instruments.entrySet().iterator(); it.hasNext(); ) {
            InstrumentLink link = it.next().getValue();
            if (link.target().pos().equals(boardRoot) && link.target().unitId() == unitId) {
                dropped.add(PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, link.color()));
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            setDirty();
            syncAll(level);
        }
        return dropped;
    }

    /** Cleans up and drops all world/waiting/instrument cables attached to a broken block. */
    public void onBlockRemoved(ServerLevel level, BlockPos pos) {
        List<ItemStack> dropped = new ArrayList<>();
        boolean changed = false;
        for (Iterator<WorldCable> it = cables.iterator(); it.hasNext(); ) {
            WorldCable c = it.next();
            if (c.touchesBlock(pos)) {
                unlinkOutputTarget(level, c.from(), c.to());
                dropped.add(PedalboardFeature.createCableStack(c.kind(), c.color()));
                it.remove();
                changed = true;
            }
        }
        for (Iterator<WaitingCable> it = waiting.iterator(); it.hasNext(); ) {
            WaitingCable w = it.next();
            if (w.anchor().pos().equals(pos)) {
                dropped.add(PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, w.color()));
                it.remove();
                changed = true;
            }
        }
        for (Iterator<Map.Entry<UUID, InstrumentLink>> it = instruments.entrySet().iterator(); it.hasNext(); ) {
            InstrumentLink link = it.next().getValue();
            if (link.target().pos().equals(pos)) {
                dropped.add(PedalboardFeature.createCableStack(PedalCableItem.Kind.SHIELD, link.color()));
                it.remove();
                changed = true;
            }
        }
        for (ItemStack item : dropped) {
            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.25, pos.getZ() + 0.5, item);
        }
        if (changed) {
            setDirty();
            syncAll(level);
        }
    }

    /** Ticks active player instrument connections: enforces 15m cable length & stowing transitions to Waiting. */
    public void serverTick(ServerLevel level) {
        if (instruments.isEmpty()) return;
        boolean dirty = false;
        List<UUID> toWaitLength = new ArrayList<>();
        List<UUID> toWaitStowed = new ArrayList<>();
        boolean refreshDirect = level.getGameTime() % 10 == 0;

        for (var entry : instruments.entrySet()) {
            UUID id = entry.getKey();
            InstrumentLink link = entry.getValue();
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player == null || !player.isAlive() || player.level() != level || !holdsShieldInstrument(player)) {
                toWaitStowed.add(id);
                continue;
            }
            Vec3 anchorPos = link.target().worldPosition(level);
            if (anchorPos == null) {
                toWaitStowed.add(id);
                continue;
            }
            if (anchorPos.distanceTo(player.position()) > MAX_SHIELD_LENGTH) {
                toWaitLength.add(id);
                continue;
            }
            if (refreshDirect && (link.target().isSpeaker() || link.target().mixerChannelIndex() >= 0)) {
                List<LiveOutputTracker.Output> updated = resolveDirectOutputs(level, link.target());
                if (!updated.equals(link.directOutputs())) {
                    entry.setValue(new InstrumentLink(id, link.color(), link.target(), link.fallbackRestPos(), updated));
                    dirty = true;
                }
            }
        }
        for (UUID id : toWaitLength) {
            unplugToWaiting(level, id, Component.translatable("pedalboard.create_media_systems.shield_pulled_out")
                    .withStyle(ChatFormatting.YELLOW));
        }
        for (UUID id : toWaitStowed) {
            unplugToWaiting(level, id, null);
        }
        if (dirty) {
            syncAll(level);
        }
    }

    public void onPlayerLoggedOut(ServerLevel level, ServerPlayer player) {
        unplugToWaiting(level, player.getUUID(), null);
    }

    private void linkOutputTarget(ServerLevel level, JackAddress from, JackAddress to) {
        if (!level.isLoaded(to.pos())) return;
        if (to.isSpeaker() && level.getBlockEntity(to.pos()) instanceof SpeakerBlock.Entity speaker) {
            speaker.configure(level, from.pos(), speaker.volume(), speaker.channel());
        } else if (to.mixerChannelIndex() >= 0 && level.getBlockEntity(to.pos()) instanceof LineMixerBlock.Entity mixer) {
            int ch = to.mixerChannelIndex();
            if (ch < mixer.channels()) {
                mixer.plug(level, ch, from.pos());
            }
        }
    }

    private void unlinkOutputTarget(ServerLevel level, JackAddress from, JackAddress to) {
        if (!level.isLoaded(to.pos())) return;
        if (to.isSpeaker() && level.getBlockEntity(to.pos()) instanceof SpeakerBlock.Entity speaker) {
            if (speaker.source().map(from.pos()::equals).orElse(false)) {
                speaker.configure(level, null, speaker.volume(), speaker.channel());
            }
        } else if (to.mixerChannelIndex() >= 0 && level.getBlockEntity(to.pos()) instanceof LineMixerBlock.Entity mixer) {
            int ch = to.mixerChannelIndex();
            if (ch < mixer.channels() && from.pos().equals(mixer.input(ch))) {
                mixer.plug(level, ch, null);
            }
        }
    }

    /** Computes speakers for direct Guitar -> Speaker / Guitar -> LineMixer shield hookups. */
    private static List<LiveOutputTracker.Output> resolveDirectOutputs(ServerLevel level, JackAddress target) {
        if (!level.isLoaded(target.pos())) return List.of();
        if (target.isSpeaker() && level.getBlockEntity(target.pos()) instanceof SpeakerBlock.Entity speaker) {
            var state = speaker.getBlockState();
            if (state.getBlock() instanceof SpeakerBlock block) {
                return List.of(new LiveOutputTracker.Output(
                        target.pos(), block.mouth(target.pos(), state), Optional.of(block.aim(state)),
                        speaker.channel(), speaker.volume()));
            }
        }
        int ch = target.mixerChannelIndex();
        if (ch >= 0 && level.getBlockEntity(target.pos()) instanceof LineMixerBlock.Entity mixer && ch < mixer.channels()) {
            var row = mixer.row();
            if (row.isEmpty()) return List.of();
            float gain = LineMixerBlock.gain(mixer.fader(ch)) * LineMixerBlock.gain(row.getLast().fader(LineMixerBlock.MASTER));
            if (gain <= 0f) return List.of();
            var mixerPositions = new java.util.HashSet<BlockPos>();
            for (var unit : row) mixerPositions.add(unit.getBlockPos());
            List<LiveOutputTracker.Output> found = new ArrayList<>();
            int radius = 32;
            BlockPos center = target.pos();
            for (int cx = (center.getX() - radius) >> 4; cx <= (center.getX() + radius) >> 4; cx++) {
                for (int cz = (center.getZ() - radius) >> 4; cz <= (center.getZ() + radius) >> 4; cz++) {
                    if (!level.hasChunk(cx, cz)) continue;
                    var chunk = level.getChunk(cx, cz);
                    for (var be : chunk.getBlockEntities().values()) {
                        if (be instanceof SpeakerBlock.Entity speaker
                                && speaker.source().map(mixerPositions::contains).orElse(false)) {
                            var state = speaker.getBlockState();
                            if (state.getBlock() instanceof SpeakerBlock block) {
                                found.add(new LiveOutputTracker.Output(
                                        speaker.getBlockPos(), block.mouth(speaker.getBlockPos(), state),
                                        Optional.of(block.aim(state)), speaker.channel(), speaker.volume() * gain));
                            }
                        }
                    }
                }
            }
            return found;
        }
        return List.of();
    }

    private static boolean isInternalOccupied(ServerLevel level, JackAddress jack) {
        if (!jack.isBoard() || !level.isLoaded(jack.pos())) return false;
        return level.getBlockEntity(jack.pos()) instanceof PedalboardBlockEntity board
                && board.isJackOccupiedInternally(jack.unitId(), jack.jackName());
    }

    public static boolean holdsShieldInstrument(net.minecraft.world.entity.player.Player player) {
        return isShieldInstrument(player.getMainHandItem()) || isShieldInstrument(player.getOffhandItem());
    }

    public static boolean isShieldInstrument(ItemStack stack) {
        return stack.getItem() instanceof InstrumentItem item
                && (item.kind == Kind.STRATOCASTER || item.kind == Kind.KEYTAR);
    }

    private static ItemStack findShieldCable(ServerPlayer player) {
        if (player.getOffhandItem().is(PedalboardFeature.SHIELD_CABLE.get())) return player.getOffhandItem();
        for (ItemStack item : player.getInventory().items) {
            if (item.is(PedalboardFeature.SHIELD_CABLE.get())) return item;
        }
        return ItemStack.EMPTY;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag cableTags = new ListTag();
        for (WorldCable c : cables) cableTags.add(c.save());
        tag.put("Cables", cableTags);

        ListTag waitingTags = new ListTag();
        for (WaitingCable w : waiting) waitingTags.add(w.save());
        // Save any active player links as waiting cables on disk so they never vanish on server restart!
        for (InstrumentLink link : instruments.values()) {
            waitingTags.add(new WaitingCable(nextWaitingId++, link.color(), link.target(), link.fallbackRestPos()).save());
        }
        tag.put("Waiting", waitingTags);
        tag.putInt("NextCable", nextCableId);
        tag.putInt("NextWaiting", nextWaitingId);
        return tag;
    }

    private static PedalNetworkData load(CompoundTag tag, HolderLookup.Provider registries) {
        PedalNetworkData data = new PedalNetworkData();
        for (Tag raw : tag.getList("Cables", Tag.TAG_COMPOUND)) {
            data.cables.add(WorldCable.load((CompoundTag) raw));
        }
        for (Tag raw : tag.getList("Waiting", Tag.TAG_COMPOUND)) {
            data.waiting.add(WaitingCable.load((CompoundTag) raw));
        }
        data.nextCableId = Math.max(tag.getInt("NextCable"), data.cables.stream().mapToInt(WorldCable::id).max().orElse(0) + 1);
        data.nextWaitingId = Math.max(tag.getInt("NextWaiting"), data.waiting.stream().mapToInt(WaitingCable::id).max().orElse(0) + 1);
        return data;
    }
}
