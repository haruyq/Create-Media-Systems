package org.haruyq.createmediasystems.audio;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import org.haruyq.createmediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.ClipSource;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.Handle;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.MediaBlockSource;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.PcmCallbackSource;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.SpeakerSpec;
import org.haruyq.createmediasystems.api.audio.client.SpatialAudio.Stats;
import org.haruyq.createmediasystems.api.media.Speakers;
import org.haruyq.createmediasystems.audio.AcousticProbe.LevelVoxelWorld;
import org.haruyq.createmediasystems.audio.AcousticProbe.Snapshot;
import org.haruyq.createmediasystems.audio.SpatialAudioMixer.VirtualSpeaker;
import org.haruyq.createmediasystems.client.ClientConfig;
import org.haruyq.createmediasystems.client.Workers;
import org.haruyq.createmediasystems.client.WorldEvents;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.sound.SoundEngineLoadEvent;
import net.neoforged.neoforge.common.NeoForge;

/**
 * Client-side lifecycle coordinator for CMS's built-in 48 kHz spatial audio mixer, 3D acoustic room probe,
 * master single-source OpenAL / DirectLine output, and external mod {@link SpatialAudio} API handles.
 */
public final class SpatialAudioClient {
    private static final SpatialAudioMixer MIXER = new SpatialAudioMixer();
    private static final MasterAudioOutput OUTPUT = new MasterAudioOutput(MIXER);

    /** Active CMS media block -> shared AudioSourceNode registry (for external SpatialAudio.fromMediaBlock). */
    private static final Map<BlockPos, AudioSourceNode> MEDIA_BLOCK_SOURCES = new ConcurrentHashMap<>();
    /** External API handles waiting for or bound to a CMS media block source. */
    private static final List<ApiSpeakerHandle> API_HANDLES = new CopyOnWriteArrayList<>();
    /** Silent placeholder node used while a MediaBlockSource is currently idle. */
    private static final AudioSourceNode SILENT_NODE = AudioSourceNode.clip(new float[0], 1, false);

    private static final AtomicBoolean PROBE_BUSY = new AtomicBoolean();
    private static volatile boolean registered;
    private static volatile boolean blocksDirty;
    private static volatile Snapshot latestRawProbe = Snapshot.DEFAULT_OUTDOOR;
    private static volatile RoomProfile lastAppliedProfile = RoomProfile.OUTDOOR;
    private static Vec3 lastProbeOrigin = new Vec3(Double.NaN, Double.NaN, Double.NaN);
    private static long lastProbeTick = Long.MIN_VALUE;
    private static int idleTailTicks;

    private SpatialAudioClient() {
    }

    public static void register(IEventBus modBus) {
        if (registered) return;
        registered = true;
        NeoForge.EVENT_BUS.addListener(SpatialAudioClient::onClientTick);
        WorldEvents.onBlocksChanged(SpatialAudioClient::onBlocksChanged);
        WorldEvents.onLevelChanged(SpatialAudioClient::onLevelChanged);
        modBus.addListener((SoundEngineLoadEvent event) -> OUTPUT.onSoundEngineReload());
    }

    public static boolean isActive() {
        if (!ClientConfig.isLoaded()) {
            return true;
        }
        try {
            return ClientConfig.SPATIAL_ACOUSTICS_ENABLED.get();
        } catch (IllegalStateException | NullPointerException notLoadedYet) {
            return true;
        }
    }

    public static SpatialAudioMixer mixer() {
        return MIXER;
    }

    public static MasterAudioOutput output() {
        return OUTPUT;
    }

    public static Stats stats() {
        return MIXER.stats();
    }

    /** Exposes a playing CMS media source block so external mods can bind unlimited virtual speakers to it. */
    public static void registerMediaSource(BlockPos sourceBlock, AudioSourceNode node) {
        MEDIA_BLOCK_SOURCES.put(sourceBlock.immutable(), node);
    }

    public static void unregisterMediaSource(BlockPos sourceBlock, AudioSourceNode node) {
        MEDIA_BLOCK_SOURCES.remove(sourceBlock, node);
    }

    @Nullable
    public static AudioSourceNode mediaSource(BlockPos sourceBlock) {
        return MEDIA_BLOCK_SOURCES.get(sourceBlock);
    }

    /** Registers a CMS-internal virtual speaker and ensures master output is running. */
    public static VirtualSpeaker addInternalSpeaker(AudioSourceNode source, Vec3 position, Vec3 direction,
                                                    SpatialAudio.Directivity directivity, Speakers.Channel channel,
                                                    SoundSource category, float volume, float maxRange,
                                                    boolean spatialAcoustics, boolean propagationDelay, boolean enabled) {
        VirtualSpeaker sp = MIXER.addSpeaker(source, position, direction, directivity, channel, category,
                volume, maxRange, spatialAcoustics, propagationDelay, enabled);
        OUTPUT.ensureRunning();
        return sp;
    }

    public static void removeInternalSpeaker(@Nullable VirtualSpeaker sp) {
        if (sp != null) {
            MIXER.removeSpeaker(sp);
        }
    }

    /** Public API entry point called by {@link SpatialAudio#addSpeaker}. */
    public static Handle addApiSpeaker(Level level, SpeakerSpec spec) {
        ApiSpeakerHandle handle = new ApiSpeakerHandle(level, spec);
        API_HANDLES.add(handle);
        OUTPUT.ensureRunning();
        return handle;
    }

    private static void onBlocksChanged(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
        blocksDirty = true;
    }

    private static void onLevelChanged() {
        for (ApiSpeakerHandle h : API_HANDLES) {
            h.close();
        }
        API_HANDLES.clear();
        MEDIA_BLOCK_SOURCES.clear();
        SpatialStreamFeeder.stopAll();
        MIXER.clearAll();
        MIXER.resetDsp();
        AcousticZoneRegistry.clearAll();
        AcousticMaterialRegistry.clearCache();
        latestRawProbe = Snapshot.DEFAULT_OUTDOOR;
        lastAppliedProfile = RoomProfile.OUTDOOR;
        lastProbeOrigin = new Vec3(Double.NaN, Double.NaN, Double.NaN);
        lastProbeTick = Long.MIN_VALUE;
        blocksDirty = false;
        OUTPUT.stop();
    }

    private static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (!isActive() || mc.level == null || mc.player == null) {
            if (MIXER.registeredSpeakerCount() == 0) {
                OUTPUT.stop();
            }
            return;
        }

        // Sync live configuration values once ClientConfig is loaded
        if (ClientConfig.isLoaded()) {
            MasterAudioOutput.Backend desiredBackend = "direct_line".equalsIgnoreCase(ClientConfig.SPATIAL_AUDIO_BACKEND.get())
                    ? MasterAudioOutput.Backend.DIRECT_LINE
                    : MasterAudioOutput.Backend.OPENAL_SINGLE;
            OUTPUT.configure(desiredBackend);
            MIXER.configure(
                    ClientConfig.SPATIAL_MAX_VOICES.get(),
                    ClientConfig.SPATIAL_MAX_ACTIVE_STREAMS.get(),
                    ClientConfig.SPATIAL_PROPAGATION_DELAY.get(),
                    ClientConfig.SPATIAL_VIDEO_MAX_DELAY_MS.get(),
                    ClientConfig.SPATIAL_REVERB_SCALE.get().floatValue()
            );
        }

        // Refresh category volumes (respecting Minecraft pause & sound settings)
        SoundSource[] cats = SoundSource.values();
        float[] vols = new float[cats.length];
        boolean paused = mc.isPaused();
        for (int i = 0; i < cats.length; i++) {
            vols[i] = paused ? 0f : mc.options.getSoundSourceVolume(cats[i]);
        }
        MIXER.setCategoryVolumes(vols);

        // Update listener position and right-handed basis (look x up = right)
        Camera camera = mc.gameRenderer.getMainCamera();
        Vec3 ear = camera.getPosition();
        Vector3f look = camera.getLookVector();
        Vector3f up = camera.getUpVector();
        Vector3f right = new Vector3f(look).cross(up);
        if (right.lengthSquared() < 1e-6f) {
            right.set(1f, 0f, 0f);
        } else {
            right.normalize();
        }
        MIXER.setListenerPose(ear, new Vec3(look.x, look.y, look.z), new Vec3(right.x, right.y, right.z));

        // Keep API MediaBlockSource handles dynamically bound to active CMS media blocks
        for (ApiSpeakerHandle handle : API_HANDLES) {
            handle.refreshBinding();
        }

        // Async 3D acoustic room probe on genuine room travel (>= 2.5 blocks horizontally or >= 2.5 blocks vertically);
        // ignores 1.25-block vertical jump arcs so sprint-jumping never churns Early Reflections or wipes FDN reverb!
        long gameTime = mc.level.getGameTime();
        boolean dirty = blocksDirty;
        blocksDirty = false;
        boolean moved;
        if (Double.isNaN(lastProbeOrigin.x)) {
            moved = true;
        } else {
            double hdx = ear.x - lastProbeOrigin.x;
            double hdz = ear.z - lastProbeOrigin.z;
            double vdy = Math.abs(ear.y - lastProbeOrigin.y);
            moved = (hdx * hdx + hdz * hdz >= 6.25) || (vdy >= 2.5);
        }
        boolean periodic = gameTime - lastProbeTick >= 100;
        if ((moved || dirty || periodic) && PROBE_BUSY.compareAndSet(false, true)) {
            Level level = mc.level;
            Vec3 probePos = ear;
            lastProbeOrigin = probePos;
            lastProbeTick = gameTime;
            CompletableFuture.supplyAsync(() -> AcousticProbe.probe(new LevelVoxelWorld(level), probePos), Workers.LIGHT)
                    .whenComplete((snapshot, error) -> {
                        PROBE_BUSY.set(false);
                        if (snapshot != null && error == null) {
                            latestRawProbe = snapshot;
                            AcousticZoneRegistry.updateLatestProbe(level, snapshot.profile());
                            RoomProfile effective = AcousticZoneRegistry.applyOverrides(level, probePos, snapshot.profile());
                            lastAppliedProfile = effective;
                            Snapshot finalSnap = effective.equals(snapshot.profile())
                                    ? snapshot
                                    : new Snapshot(snapshot.origin(), effective, snapshot.earlyTaps(), snapshot.computedNanos());
                            MIXER.setAcousticSnapshot(finalSnap);
                        }
                    });
        } else if (moved) {
            // Only push immediately if an AcousticZone override actually changed the effective profile
            Snapshot raw = latestRawProbe;
            RoomProfile effective = AcousticZoneRegistry.applyOverrides(mc.level, ear, raw.profile());
            if (!effective.equals(lastAppliedProfile)) {
                lastAppliedProfile = effective;
                MIXER.setAcousticSnapshot(new Snapshot(ear, effective, raw.earlyTaps(), raw.computedNanos()));
            }
        }

        // Run Tier 0-3 culling & voice scheduling
        if (MIXER.registeredSpeakerCount() > 0) {
            OUTPUT.ensureRunning();
            idleTailTicks = 100; // keep output running ~5s after last speaker stops so reverb tail decays naturally
            MIXER.updateSchedule(new LevelVoxelWorld(mc.level), dirty);
        } else if (idleTailTicks > 0) {
            idleTailTicks--;
            MIXER.updateSchedule(null, false);
            if (idleTailTicks == 0) {
                OUTPUT.stop();
            }
        }
    }

    private static final class ApiSpeakerHandle implements Handle {
        private final Level level;
        private volatile SpeakerSpec spec;
        private volatile boolean active = true;
        private final boolean ownsNode;
        private final AudioSourceNode ownedNode;
        private final VirtualSpeaker speaker;

        ApiSpeakerHandle(Level level, SpeakerSpec spec) {
            this.level = level;
            this.spec = spec;
            if (spec.source() instanceof MediaBlockSource media) {
                this.ownsNode = false;
                this.ownedNode = null;
                AudioSourceNode bound = MEDIA_BLOCK_SOURCES.getOrDefault(media.sourceBlock(), SILENT_NODE);
                this.speaker = MIXER.addSpeaker(bound, spec.position(), spec.direction(), spec.directivity(),
                        spec.channel(), spec.category(), spec.volume(), spec.maxRange(),
                        spec.spatialAcoustics(), spec.propagationDelay(), spec.enabled());
            } else if (spec.source() instanceof PcmCallbackSource pcb) {
                this.ownsNode = true;
                this.ownedNode = AudioSourceNode.callback(pcb.provider());
                this.speaker = MIXER.addSpeaker(ownedNode, spec.position(), spec.direction(), spec.directivity(),
                        spec.channel(), spec.category(), spec.volume(), spec.maxRange(),
                        spec.spatialAcoustics(), spec.propagationDelay(), spec.enabled());
            } else if (spec.source() instanceof ClipSource clip) {
                this.ownsNode = true;
                this.ownedNode = AudioSourceNode.clip(clip.interleavedPcm(), clip.channels(), clip.looping());
                this.speaker = MIXER.addSpeaker(ownedNode, spec.position(), spec.direction(), spec.directivity(),
                        spec.channel(), spec.category(), spec.volume(), spec.maxRange(),
                        spec.spatialAcoustics(), spec.propagationDelay(), spec.enabled());
            } else {
                throw new IllegalArgumentException("Unsupported SpatialAudio.Source: " + spec.source());
            }
        }

        void refreshBinding() {
            if (!active) return;
            if (spec.source() instanceof MediaBlockSource media) {
                AudioSourceNode target = MEDIA_BLOCK_SOURCES.getOrDefault(media.sourceBlock(), SILENT_NODE);
                if (speaker.source != target) {
                    if (speaker.source != null) speaker.source.decrementSpeakers();
                    speaker.source = target;
                    target.incrementSpeakers();
                }
            }
        }

        @Override
        public void update(SpeakerSpec next) {
            if (!active) return;
            this.spec = next;
            speaker.position = next.position();
            speaker.direction = next.direction();
            speaker.directivity = next.directivity();
            speaker.channel = next.channel();
            speaker.category = next.category();
            speaker.volume = next.volume();
            speaker.maxRange = next.maxRange();
            speaker.spatialAcoustics = next.spatialAcoustics();
            speaker.propagationDelay = next.propagationDelay();
            speaker.enabled = next.enabled();
        }

        @Override
        public void setPosition(Vec3 position, Vec3 direction) {
            if (!active) return;
            speaker.position = position;
            if (direction.lengthSqr() > 1e-6) {
                speaker.direction = direction.normalize();
            }
        }

        @Override
        public void setVolume(float volume) {
            if (!active) return;
            speaker.volume = Math.clamp(volume, 0f, 2f);
        }

        @Override
        public void setEnabled(boolean enabled) {
            if (!active) return;
            speaker.enabled = enabled;
        }

        @Override
        public boolean isActive() {
            return active;
        }

        @Override
        public void close() {
            if (active) {
                active = false;
                API_HANDLES.remove(this);
                MIXER.removeSpeaker(speaker);
                if (ownsNode && ownedNode != null) {
                    ownedNode.close();
                }
            }
        }
    }
}
