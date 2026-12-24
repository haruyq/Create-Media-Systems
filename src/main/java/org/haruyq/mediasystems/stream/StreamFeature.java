package org.haruyq.mediasystems.stream;

import static org.haruyq.mediasystems.MediaSystems.SOUNDS;

import java.util.UUID;

import org.haruyq.mediasystems.Feature;
import org.haruyq.mediasystems.platform.HolderEntry;
import org.haruyq.mediasystems.platform.MsAttachments;

import net.minecraft.core.UUIDUtil;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerAboutToStartEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

public final class StreamFeature implements Feature {
    /** Placeholder event: every stream plays through it, the audio itself comes from {@code getStream}. */
    public static final HolderEntry<SoundEvent> STREAM =
            SOUNDS.register("stream", SoundEvent::createVariableRangeEvent);
    public static final MsAttachments.Key<UUID> SOURCE_ID = MsAttachments.registerPersistent(
            "source_id", UUID::randomUUID, UUIDUtil.CODEC);

    @Override
    public void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener((ServerAboutToStartEvent event) -> TitleCache.serverStarting(event.getServer()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) ->
                TitleCache.playerLoggedOut(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            Streams.serverStopped();
            AudioClips.serverStopped();
            TitleCache.serverStopped();
        });
    }

    @Override
    public void registerPayloads(PayloadRegistrar registrar) {
        StreamPackets.registerPayloads(registrar);
        Portable.Length.register(registrar);
        AudioClips.registerPayloads(registrar);
        TitleCache.registerPayloads(registrar);
    }
}
