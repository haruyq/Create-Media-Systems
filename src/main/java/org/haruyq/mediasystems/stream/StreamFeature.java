package org.haruyq.mediasystems.stream;

import org.haruyq.mediasystems.platform.MsNetwork;

import static org.haruyq.mediasystems.MediaSystems.SOUNDS;

import java.util.UUID;

import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.platform.HolderEntry;
import org.haruyq.mediasystems.platform.MsAttachments;

import net.minecraft.core.UUIDUtil;
import org.haruyq.mediasystems.platform.MsEvents;
import net.minecraft.sounds.SoundEvent;

public final class StreamFeature implements Feature {
    /** Placeholder event: every stream plays through it, the audio itself comes from {@code getStream}. */
    public static final HolderEntry<SoundEvent> STREAM =
            SOUNDS.register("stream", SoundEvent::createVariableRangeEvent);
    public static final MsAttachments.Key<UUID> SOURCE_ID = MsAttachments.registerPersistent(
            "source_id", UUID::randomUUID, UUIDUtil.CODEC);

    @Override
    public void register() {
        MsEvents.onServerAboutToStart(TitleCache::serverStarting);
        MsEvents.onPlayerLoggedOut(player -> TitleCache.playerLoggedOut(player.getUUID()));
        MsEvents.onServerStopped(server -> {
            Streams.serverStopped();
            AudioClips.serverStopped();
            TitleCache.serverStopped();
        });
    }

    @Override
    public void registerPayloads(MsNetwork.Registrar registrar) {
        StreamPackets.registerPayloads(registrar);
        Portable.Length.register(registrar);
        AudioClips.registerPayloads(registrar);
        TitleCache.registerPayloads(registrar);
    }
}
