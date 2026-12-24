package org.haruyq.mediasystems.audio;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import org.haruyq.mediasystems.api.audio.client.AcousticZones.RoomProfile;
import org.haruyq.mediasystems.api.audio.client.SpatialAudio.Directivity;
import org.haruyq.mediasystems.api.audio.client.SpatialAudio.Stats;
import org.haruyq.mediasystems.api.media.Speakers;
import org.haruyq.mediasystems.audio.AcousticProbe.PathResult;
import org.haruyq.mediasystems.audio.AcousticProbe.Snapshot;
import org.haruyq.mediasystems.audio.AcousticProbe.VoxelWorld;
import org.jetbrains.annotations.Nullable;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import net.minecraft.core.SectionPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/**
 * 48 kHz unlimited-speaker spatial audio mixer with 4-tier acoustic culling, spatial clustering,
 * binaural ITD/ILD + head-shadow rendering, speed-of-sound propagation delay, directional early
 * reflections, and shared O(1) 16-channel modulated Hadamard FDN reverberation.
 *
 * <p>All DSP state is pure Java with zero per-block heap allocations on the audio render thread,
 * making both live Minecraft playback and deterministic headless JUnit testing identical.</p>
 */
public final class SpatialAudioMixer {
    public static final int MAX_INDIVIDUAL_VOICES_LIMIT = 96;
    public static final int MAX_CLUSTER_VOICES = 16;
    private static final int TOTAL_VOICE_SLOTS = MAX_INDIVIDUAL_VOICES_LIMIT + MAX_CLUSTER_VOICES;
    private static final float CULL_GAIN_THRESHOLD = 0.001f;       // -60 dB (Tier 1)
    private static final float VIRTUALIZE_GAIN_THRESHOLD = 0.00025f; // -72 dB (Tier 0)
    /** Pitch-free delay crossfade duration (~48 ms) used only when optional propagation delay is enabled. */
    private static final int DELAY_XFADE_SAMPLES = 2304;
    /** Precomputed 257-entry equal-power pan LUT (exact to < 0.002 dB, ~25x faster than Math.sin/cos per sample). */
    private static final int PAN_LUT_SIZE = 256;
    private static final float[] PAN_COS = new float[PAN_LUT_SIZE + 1];
    private static final float[] PAN_SIN = new float[PAN_LUT_SIZE + 1];

    static {
        for (int i = 0; i <= PAN_LUT_SIZE; i++) {
            double angle = (i / (double) PAN_LUT_SIZE) * (Math.PI * 0.5);
            PAN_COS[i] = (float) Math.cos(angle);
            PAN_SIN[i] = (float) Math.sin(angle);
        }
    }

    private static final AtomicLong NEXT_ID = new AtomicLong(1);

    /** One registered virtual speaker (unlimited count; indexed by 16x16x16 section). */
    public static final class VirtualSpeaker {
        public final long id = NEXT_ID.getAndIncrement();
        volatile AudioSourceNode source;
        volatile Vec3 position;
        volatile Vec3 direction;
        volatile Directivity directivity;
        volatile Speakers.Channel channel;
        volatile SoundSource category;
        volatile float volume;
        volatile float maxRange;
        volatile boolean spatialAcoustics;
        volatile boolean propagationDelay;
        volatile boolean enabled;
        volatile boolean removed;
        /** Optional custom gain override (e.g. EmitterRange area gain). Negative means use built-in linear falloff. */
        volatile float customDistanceGain = -1f;
        /** Spatial hash section key (scheduler thread only). */
        long sectionKey = Long.MIN_VALUE;
        /** Cached 3-band occlusion & doorway diffraction path (scheduler thread only). */
        PathResult cachedPath = PathResult.CLEAR;
        /** Sticky doorway/corridor portal position so hallway walk-bys never snap off at 45 deg or partition walls. */
        @Nullable
        Vec3 lastPortalPos;
        /** Last path computed when every chunk along the ray was loaded locally (scheduler thread only). */
        @Nullable
        PathResult lastCompletePath;
        /** Authoritative server-computed occlusion when speaker/path extends past client render distance. */
        @Nullable
        volatile PathResult serverOcclusion;
        @Nullable
        PathResult lastSeenServerOcclusion;
        long pathTick = Long.MIN_VALUE;
        Vec3 lastPathSpeaker = Vec3.ZERO;
        Vec3 lastPathListener = Vec3.ZERO;

        VirtualSpeaker(AudioSourceNode source, Vec3 position, Vec3 direction, Directivity directivity,
                       Speakers.Channel channel, SoundSource category, float volume, float maxRange,
                       boolean spatialAcoustics, boolean propagationDelay, boolean enabled) {
            this.source = source;
            this.position = position;
            this.direction = direction.lengthSqr() > 1e-6 ? direction.normalize() : new Vec3(0, 0, 1);
            this.directivity = directivity;
            this.channel = channel;
            this.category = category;
            this.volume = volume;
            this.maxRange = maxRange;
            this.spatialAcoustics = spatialAcoustics;
            this.propagationDelay = propagationDelay;
            this.enabled = enabled;
        }

        public void updateTransform(Vec3 position, Vec3 direction) {
            this.position = position;
            if (direction.lengthSqr() > 1e-6) {
                this.direction = direction.normalize();
            }
        }

        public void setPosition(Vec3 position) {
            this.position = position;
        }

        public void setVolume(float volume) {
            this.volume = MsMath.clamp(volume, 0f, 2f);
        }

        public void setCustomDistanceGain(float gain) {
            this.customDistanceGain = gain;
        }

        public void setMaxRange(float maxRange) {
            this.maxRange = Math.max(1f, maxRange);
        }

        public void setDirectivity(Directivity directivity) {
            this.directivity = directivity;
        }

        public void setChannel(Speakers.Channel channel) {
            this.channel = channel;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public void setPropagationDelay(boolean propagationDelay) {
            this.propagationDelay = propagationDelay;
        }

        public void setSpatialAcoustics(boolean spatialAcoustics) {
            this.spatialAcoustics = spatialAcoustics;
        }

        public void setServerOcclusion(@Nullable PathResult serverOcclusion) {
            this.serverOcclusion = serverOcclusion;
        }
    }

    /** Immutable per-voice DSP parameters handed lock-free from scheduler to audio render thread. */
    private record VoiceTarget(
            long key,
            AudioSourceNode source,
            Speakers.Channel channel,
            float gain,
            float pan,
            float spread,
            float delaySamples,
            float directCutoffHz,
            float earlySend,
            float lateSend,
            float portalGain,
            float portalPan,
            float portalDelaySamples,
            float portalCutoffHz
    ) {}

    /** Zero-allocation DSP state for one active rendered voice (Tier 2 individual or Tier 3 cluster). */
    private static final class VoiceSlot {
        boolean active;
        boolean fadingOut;
        long key;
        AudioSourceNode source;
        Speakers.Channel channel = Speakers.Channel.MIX;

        // Smoothed runtime parameters (audio thread only)
        float gain, targetGain;
        float pan, targetPan;
        float spread, targetSpread;
        // Pitch-free dual-tap crossfaded propagation delay (ZERO Doppler pitch-bend when running/flying!)
        float delaySamples, prevDelaySamples, targetDelaySamples;
        int delayXfadePos = DELAY_XFADE_SAMPLES;
        float directCutoffHz = 18_000f, targetDirectCutoffHz = 18_000f;
        float earlySend, targetEarlySend;
        float lateSend, targetLateSend;
        float portalGain, targetPortalGain;
        float portalPan, targetPortalPan;
        float portalDelaySamples, prevPortalDelaySamples, targetPortalDelaySamples;
        int portalDelayXfadePos = DELAY_XFADE_SAMPLES;
        float portalCutoffHz = 2400f, targetPortalCutoffHz = 2400f;

        // Per-voice lightweight occlusion & portal diffraction filters
        final AcousticDsp.OnePoleLowpass directLp = new AcousticDsp.OnePoleLowpass();
        final AcousticDsp.OnePoleLowpass portalLp = new AcousticDsp.OnePoleLowpass();

        void assign(VoiceTarget t, boolean fresh) {
            this.active = true;
            this.fadingOut = false;
            this.key = t.key;
            this.source = t.source;
            this.channel = t.channel;
            this.targetGain = t.gain;
            this.targetPan = t.pan;
            this.targetSpread = t.spread;
            this.targetDelaySamples = t.delaySamples;
            this.targetDirectCutoffHz = t.directCutoffHz;
            this.targetEarlySend = t.earlySend;
            this.targetLateSend = t.lateSend;
            this.targetPortalGain = t.portalGain;
            this.targetPortalPan = t.portalPan;
            this.targetPortalDelaySamples = t.portalDelaySamples;
            this.targetPortalCutoffHz = t.portalCutoffHz;
            if (fresh) {
                this.gain = 0f; // smooth fade-in from 0 avoids clicks
                this.pan = t.pan;
                this.spread = t.spread;
                this.delaySamples = t.delaySamples;
                this.prevDelaySamples = t.delaySamples;
                this.delayXfadePos = DELAY_XFADE_SAMPLES;
                this.directCutoffHz = t.directCutoffHz;
                this.earlySend = t.earlySend;
                this.lateSend = t.lateSend;
                this.portalGain = 0f;
                this.portalPan = t.portalPan;
                this.portalDelaySamples = t.portalDelaySamples;
                this.prevPortalDelaySamples = t.portalDelaySamples;
                this.portalDelayXfadePos = DELAY_XFADE_SAMPLES;
                this.portalCutoffHz = t.portalCutoffHz;
                this.directLp.reset();
                this.portalLp.reset();
            } else {
                // If portal was completely silent and is now fading in, snap portalPan/cutoff & reset filter to prevent pops
                if (this.portalGain < 1e-4f && t.portalGain >= 1e-4f) {
                    this.portalPan = t.portalPan;
                    this.portalCutoffHz = t.portalCutoffHz;
                    this.portalLp.reset();
                }
                // Only update fixed delay taps via pitch-free crossfade when distance shifted > ~1.5 ms
                if (this.delayXfadePos >= DELAY_XFADE_SAMPLES && Math.abs(t.delaySamples - this.delaySamples) > 72f) {
                    this.prevDelaySamples = this.delaySamples;
                    this.delaySamples = t.delaySamples;
                    this.delayXfadePos = 0;
                }
                if (this.portalDelayXfadePos >= DELAY_XFADE_SAMPLES && Math.abs(t.portalDelaySamples - this.portalDelaySamples) > 72f) {
                    this.prevPortalDelaySamples = this.portalDelaySamples;
                    this.portalDelaySamples = t.portalDelaySamples;
                    this.portalDelayXfadePos = 0;
                }
            }
        }

        void beginFadeOut() {
            fadingOut = true;
            targetGain = 0f;
            targetPortalGain = 0f;
            targetEarlySend = 0f;
            targetLateSend = 0f;
        }
    }

    /** Temporary candidate used during Tier 1-3 culling on scheduler thread. */
    private static final class Candidate {
        final VirtualSpeaker speaker;
        final float distance;
        final float priorityScore;
        final float acousticGain;
        final float effectiveGain;
        final float dirCutoffHz;
        final float airCutoffHz;
        final Vec3 toSpeakerNorm;

        Candidate(VirtualSpeaker speaker, float distance, float priorityScore, float acousticGain,
                  float effectiveGain, float dirCutoffHz, float airCutoffHz, Vec3 toSpeakerNorm) {
            this.speaker = speaker;
            this.distance = distance;
            this.priorityScore = priorityScore;
            this.acousticGain = acousticGain;
            this.effectiveGain = effectiveGain;
            this.dirCutoffHz = dirCutoffHz;
            this.airCutoffHz = airCutoffHz;
            this.toSpeakerNorm = toSpeakerNorm;
        }
    }

    /** Grouping key for per-source acoustic power normalization (keeps stereo L/R independent). */
    private record SourceChannelKey(AudioSourceNode source, Speakers.Channel channel) {}

    /**
     * Physical ISO 9613-2 free-field distance attenuation calibrated for full, present listening
     * loudness indoors and in front of stages (unity to 3 m, -2.6 dB at 8 m, -7.3 dB at 20 m,
     * -17.1 dB at 64 m, -28.4 dB at 150 m) with a gentle smoothstep taper only in the outer 15% of {@code maxRange}.
     */
    public static float physicalDistanceGain(float dist, float maxRange) {
        if (dist >= maxRange) return 0f;
        float d = Math.max(0f, dist - 3.0f);
        float invLaw = 1.0f / (1.0f + d / 16.0f);
        float airGround = (float) Math.exp(-0.0065f * d);
        float taperWidth = Math.max(4.0f, maxRange * 0.15f);
        float edge = MsMath.clamp((maxRange - dist) / taperWidth, 0f, 1f);
        float smoothEdge = edge * edge * (3f - 2f * edge);
        return invLaw * airGround * smoothEdge;
    }

    /** Spatial cluster accumulator for Tier 3 overflow speakers. */
    private record ClusterKey(AudioSourceNode source, Speakers.Channel channel, long cellKey) {}

    private static final class ClusterAccum {
        final AudioSourceNode source;
        final Speakers.Channel channel;
        double powerSum;
        double wx, wy, wz;
        double dx, dy, dz;
        double delaySum;
        double cutoffSum;
        double earlySum;
        double lateSum;

        ClusterAccum(AudioSourceNode source, Speakers.Channel channel) {
            this.source = source;
            this.channel = channel;
        }
    }

    // Registered speakers (concurrently added/removed from game thread; indexed on scheduler tick)
    private final Set<VirtualSpeaker> allSpeakers = ConcurrentHashMap.newKeySet();
    private final Long2ObjectOpenHashMap<ArrayList<VirtualSpeaker>> sectionGrid = new Long2ObjectOpenHashMap<>();

    // Listener orientation (updated every tick/frame, read lock-free by audio thread)
    private volatile Vec3 listenerPos = Vec3.ZERO;
    private volatile float listenerRightX = 1f, listenerRightY = 0f, listenerRightZ = 0f;
    private volatile float listenerFwdX = 0f, listenerFwdY = 0f, listenerFwdZ = 1f;

    // Runtime configuration
    private volatile int maxIndividualVoices = 48;
    private volatile int maxActiveStreams = 24;
    private volatile boolean propagationDelayEnabled = false;
    private volatile float videoMaxDelayMs = 40.0f;
    private volatile float reverbWetScale = 1.0f;
    private volatile float[] categoryVolumes = defaultCategoryVolumes();

    // Handoff from scheduler -> audio thread
    private volatile VoiceTarget[] scheduledTargets = new VoiceTarget[0];
    private volatile AudioSourceNode[] scheduledSources = new AudioSourceNode[0];
    private volatile Snapshot pendingProbe;
    private volatile boolean probeDirty;

    // Audio-thread-only DSP state
    private final VoiceSlot[] voices = new VoiceSlot[TOTAL_VOICE_SLOTS];
    private final AcousticDsp.EarlyReflections16 earlyReflections = new AcousticDsp.EarlyReflections16();
    private final AcousticDsp.FdnReverb16 fdnReverb = new AcousticDsp.FdnReverb16();
    private final AcousticDsp.MasterLimiter limiter = new AcousticDsp.MasterLimiter();
    private float[] wetEarlyMono = new float[MasterAudioOutput.BLOCK_FRAMES];
    private float[] wetLateL = new float[MasterAudioOutput.BLOCK_FRAMES];
    private float[] wetLateR = new float[MasterAudioOutput.BLOCK_FRAMES];
    private volatile float lastBlockMicros;
    private long renderBlockSeq;
    /** Monotonic 48 kHz master rendered sample counter shared by all streams for sample-exact L/R sync. */
    private final AtomicLong masterRenderedFrames = new AtomicLong();

    // Telemetry
    private volatile Stats latestStats = Stats.EMPTY;
    private long scheduleTick;

    public SpatialAudioMixer() {
        for (int i = 0; i < TOTAL_VOICE_SLOTS; i++) {
            voices[i] = new VoiceSlot();
        }
        applyProbeNow(Snapshot.DEFAULT_OUTDOOR);
    }

    private static float[] defaultCategoryVolumes() {
        float[] v = new float[SoundSource.values().length];
        Arrays.fill(v, 1.0f);
        return v;
    }

    public void configure(int maxVoices, int maxStreams, boolean propDelay, float videoDelayMs, float reverbScale) {
        this.maxIndividualVoices = MsMath.clamp(maxVoices, 8, MAX_INDIVIDUAL_VOICES_LIMIT);
        this.maxActiveStreams = MsMath.clamp(maxStreams, 2, 128);
        this.propagationDelayEnabled = propDelay;
        this.videoMaxDelayMs = MsMath.clamp(videoDelayMs, 0f, 350f);
        this.reverbWetScale = MsMath.clamp(reverbScale, 0f, 2.0f);
    }

    public void setCategoryVolumes(float[] volumes) {
        this.categoryVolumes = volumes;
    }

    public void setListenerPose(Vec3 pos, Vec3 forward, Vec3 right) {
        this.listenerPos = pos;
        Vec3 r = right.lengthSqr() > 1e-6 ? right.normalize() : new Vec3(1, 0, 0);
        Vec3 f = forward.lengthSqr() > 1e-6 ? forward.normalize() : new Vec3(0, 0, 1);
        this.listenerRightX = (float) r.x;
        this.listenerRightY = (float) r.y;
        this.listenerRightZ = (float) r.z;
        this.listenerFwdX = (float) f.x;
        this.listenerFwdY = (float) f.y;
        this.listenerFwdZ = (float) f.z;
    }

    public void setAcousticSnapshot(Snapshot snapshot) {
        this.pendingProbe = snapshot;
        this.probeDirty = true;
    }

    private void applyProbeNow(Snapshot snapshot) {
        RoomProfile p = snapshot.profile();
        earlyReflections.setTaps(snapshot.earlyTaps(), p.earlyLevel() * reverbWetScale);
        fdnReverb.setProfile(p, reverbWetScale);
    }

    public VirtualSpeaker addSpeaker(AudioSourceNode source, Vec3 position, Vec3 direction, Directivity directivity,
                                     Speakers.Channel channel, SoundSource category, float volume, float maxRange,
                                     boolean spatialAcoustics, boolean propagationDelay, boolean enabled) {
        VirtualSpeaker sp = new VirtualSpeaker(source, position, direction, directivity, channel, category,
                volume, maxRange, spatialAcoustics, propagationDelay, enabled);
        source.incrementSpeakers();
        allSpeakers.add(sp);
        return sp;
    }

    public void removeSpeaker(VirtualSpeaker sp) {
        if (!sp.removed) {
            sp.removed = true;
            sp.enabled = false;
            allSpeakers.remove(sp);
            AudioSourceNode src = sp.source;
            if (src != null) {
                src.decrementSpeakers();
            }
        }
    }

    public int registeredSpeakerCount() {
        return allSpeakers.size();
    }

    /** Total 48 kHz frames rendered by the master mixer so far (shared monotonic audio clock). */
    public long masterRenderedFrames() {
        return masterRenderedFrames.get();
    }

    public Stats stats() {
        return latestStats;
    }

    /** Removes all speakers and resets DSP tail (called on world change). */
    public void clearAll() {
        for (VirtualSpeaker sp : allSpeakers) {
            sp.removed = true;
            AudioSourceNode src = sp.source;
            if (src != null) src.decrementSpeakers();
        }
        allSpeakers.clear();
        sectionGrid.clear();
        scheduledTargets = new VoiceTarget[0];
        scheduledSources = new AudioSourceNode[0];
        latestStats = Stats.EMPTY;
    }

    public void resetDsp() {
        for (VoiceSlot v : voices) {
            v.active = false;
            v.fadingOut = false;
            v.source = null;
        }
        earlyReflections.reset();
        fdnReverb.reset();
        limiter.reset();
    }

    /**
     * Executes Tier 0–3 acoustic culling, path occlusion/diffraction refresh, and voice scheduling.
     * Call once per client tick (or manually in unit tests).
     */
    public void updateSchedule(@Nullable VoxelWorld world, boolean blocksChanged) {
        scheduleTick++;
        Vec3 ear = listenerPos;
        float rX = listenerRightX, rY = listenerRightY, rZ = listenerRightZ;
        float fX = listenerFwdX, fY = listenerFwdY, fZ = listenerFwdZ;
        float[] catVols = categoryVolumes;

        // Maintain 16x16x16 section index for fast spatial lookup across arbitrary speaker counts
        syncSectionIndex();

        // Collect all active sources & evaluate Tier 0 virtualization + Tier 1 spatial culling
        Map<AudioSourceNode, Float> sourceMaxScore = new IdentityHashMap<>();
        List<Candidate> audible = new ArrayList<>();
        int totalRegistered = 0;
        int culled = 0;

        // Determine max search radius across sections (bounded by 256 blocks = 16 sections)
        int earSx = SectionPos.blockToSectionCoord(Mth.floor(ear.x));
        int earSy = SectionPos.blockToSectionCoord(Mth.floor(ear.y));
        int earSz = SectionPos.blockToSectionCoord(Mth.floor(ear.z));

        for (VirtualSpeaker sp : allSpeakers) {
            totalRegistered++;
            AudioSourceNode src = sp.source;
            if (sp.removed || !sp.enabled || src == null || src.isFinished() || sp.volume <= 1e-4f) {
                culled++;
                continue;
            }
            sourceMaxScore.putIfAbsent(src, 0f);

            // Fast section distance reject before exact math
            int spSx = SectionPos.blockToSectionCoord(Mth.floor(sp.position.x));
            int spSy = SectionPos.blockToSectionCoord(Mth.floor(sp.position.y));
            int spSz = SectionPos.blockToSectionCoord(Mth.floor(sp.position.z));
            int maxSecDelta = (int) Math.ceil(sp.maxRange / 16.0f) + 1;
            if (Math.abs(spSx - earSx) > maxSecDelta || Math.abs(spSy - earSy) > maxSecDelta
                    || Math.abs(spSz - earSz) > maxSecDelta) {
                culled++;
                continue;
            }

            Vec3 toSp = sp.position.subtract(ear);
            double distSq = toSp.lengthSqr();
            float range = sp.maxRange;
            if (distSq >= (double) range * range) {
                culled++;
                continue;
            }
            float dist = (float) Math.sqrt(distSq);
            Vec3 toSpNorm = dist > 1e-4f ? toSp.scale(1.0 / dist) : new Vec3(0, 0, 1);

            float distGain;
            if (sp.customDistanceGain >= 0f) {
                distGain = sp.customDistanceGain;
            } else {
                distGain = physicalDistanceGain(dist, range);
            }

            // Speaker directivity cone (both volume and off-axis high-frequency rolloff)
            float dirGain = 1.0f;
            float dirCutoff = 20_000f;
            Directivity d = sp.directivity;
            if (d.innerConeDegrees() < 359f && dist > 0.1f) {
                // Vector from speaker toward listener is -toSpNorm
                float cosAngle = (float) (-toSpNorm.dot(sp.direction));
                float angleDeg = (float) Math.toDegrees(Math.acos(MsMath.clamp(cosAngle, -1f, 1f)));
                float halfInner = d.innerConeDegrees() * 0.5f;
                float halfOuter = d.outerConeDegrees() * 0.5f;
                if (angleDeg > halfInner) {
                    float t = halfOuter > halfInner
                            ? MsMath.clamp((angleDeg - halfInner) / (halfOuter - halfInner), 0f, 1f)
                            : 1.0f;
                    float smooth = t * t * (3f - 2f * t);
                    dirGain = 1.0f + (d.outerGain() - 1.0f) * smooth;
                    dirCutoff = 20_000f * (float) Math.pow(d.outerHighCutHz() / 20_000f, smooth);
                }
            }

            float catVol = sp.category.ordinal() < catVols.length ? catVols[sp.category.ordinal()] : 1.0f;
            if (catVol <= 1e-4f) {
                culled++;
                continue;
            }
            // Threshold against acoustic gain BEFORE catVol so lowering MC's Records slider never shrinks speaker reach!
            float acousticGain = sp.volume * distGain * dirGain;
            float preGain = acousticGain * catVol;
            if (acousticGain < VIRTUALIZE_GAIN_THRESHOLD) {
                culled++;
                continue;
            }

            // Update source peak score for Tier 0 virtualization using occlusion-weighted audibility
            // so open-door karaoke rooms always outrank closed soundproof rooms, plus hysteresis to stop flapping!
            float occWeight = 1.0f;
            if (!blocksChanged && sp.spatialAcoustics && sp.pathTick != Long.MIN_VALUE) {
                float trans = Math.max(sp.cachedPath.directLow(),
                        Math.max(sp.cachedPath.portalLow(), sp.cachedPath.portalMid()));
                occWeight = MsMath.clamp(trans, 0.05f, 1.0f);
            }
            float tier0Score = acousticGain * occWeight * (src.isVirtualized() ? 1.0f : 1.35f);
            float prevMax = sourceMaxScore.getOrDefault(src, 0f);
            if (tier0Score > prevMax) {
                sourceMaxScore.put(src, tier0Score);
            }

            if (acousticGain < CULL_GAIN_THRESHOLD) {
                culled++;
                continue;
            }

            // Gentle atmospheric high-frequency absorption ONLY past 24 blocks so close/mid-field music stays 100% hi-fi!
            float airCutoff = dist <= 24f
                    ? 20_000f
                    : MsMath.clamp(20_000f / (1.0f + (dist - 24f) * 0.035f), 1800f, 20_000f);
            audible.add(new Candidate(sp, dist, acousticGain * occWeight, acousticGain, preGain, dirCutoff, airCutoff, toSpNorm));
        }

        // Tier 0: Source Virtualization (pause decoders with no audible speakers or past active stream budget)
        List<Map.Entry<AudioSourceNode, Float>> rankedSources = new ArrayList<>(sourceMaxScore.entrySet());
        rankedSources.sort((a, b) -> Float.compare(b.getValue(), a.getValue()));
        int activeSources = 0;
        int virtualizedSources = 0;
        Set<AudioSourceNode> allowedSources = ConcurrentHashMap.newKeySet();
        for (var entry : rankedSources) {
            AudioSourceNode node = entry.getKey();
            float score = entry.getValue();
            boolean shouldRun = score >= VIRTUALIZE_GAIN_THRESHOLD && activeSources < maxActiveStreams;
            if (shouldRun) {
                node.setVirtualized(false);
                allowedSources.add(node);
                activeSources++;
            } else {
                node.setVirtualized(true);
                virtualizedSources++;
            }
        }

        // Remove candidates whose source was virtualized by stream cap
        audible.removeIf(c -> !allowedSources.contains(c.speaker.source));
        audible.sort(Comparator.comparingDouble((Candidate c) -> c.priorityScore).reversed());

        // Fair per-source Tier 2 voice reservation: guarantee every active source gets at least its top 2
        // speakers in Tier 2 (full occlusion + doorway portal diffraction) so a large outdoor speaker wall
        // can never crowd out an indoor studio speaker into Tier 3!
        int individualCap = Math.min(maxIndividualVoices, audible.size());
        List<Candidate> tier2Candidates = new ArrayList<>(individualCap);
        List<Candidate> tier3Candidates = new ArrayList<>(Math.max(0, audible.size() - individualCap));
        if (audible.size() <= individualCap) {
            tier2Candidates.addAll(audible);
        } else {
            Map<AudioSourceNode, Integer> reservedPerSource = new IdentityHashMap<>();
            boolean[] picked = new boolean[audible.size()];
            for (int i = 0; i < audible.size() && tier2Candidates.size() < individualCap; i++) {
                Candidate c = audible.get(i);
                int count = reservedPerSource.getOrDefault(c.speaker.source, 0);
                if (count < 2) {
                    reservedPerSource.put(c.speaker.source, count + 1);
                    tier2Candidates.add(c);
                    picked[i] = true;
                }
            }
            for (int i = 0; i < audible.size(); i++) {
                if (picked[i]) continue;
                if (tier2Candidates.size() < individualCap) {
                    tier2Candidates.add(audible.get(i));
                } else {
                    tier3Candidates.add(audible.get(i));
                }
            }
        }

        List<VoiceTarget> targets = new ArrayList<>(individualCap + MAX_CLUSTER_VOICES);
        Set<AudioSourceNode> activeNodeSet = ConcurrentHashMap.newKeySet();

        // Tier 2: Individual high-precision 3D voices (top K audible speakers + per-source reserved slots)
        for (int i = 0; i < tier2Candidates.size(); i++) {
            Candidate c = tier2Candidates.get(i);
            VirtualSpeaker sp = c.speaker;
            PathResult path = evaluatePath(world, sp, ear, blocksChanged);

            // Drive the 1-pole occlusion LPF at directLow gain and solve fc from [directLow, directMid, directHigh]
            // so mids/highs are NEVER double-attenuated and bass leaks naturally through closed studio doors & walls!
            float directGain = c.effectiveGain * path.directLow();
            float portalPreTrans = path.portalLow() > 0f ? path.portalLow() : path.portalMid();
            float portalGain = c.effectiveGain * portalPreTrans;
            if (c.acousticGain * path.directLow() < CULL_GAIN_THRESHOLD
                    && c.acousticGain * portalPreTrans < CULL_GAIN_THRESHOLD) {
                culled++;
                continue;
            }

            float pan = MsMath.clamp((float) (c.toSpeakerNorm.x * rX + c.toSpeakerNorm.y * rY + c.toSpeakerNorm.z * rZ), -1f, 1f);
            float fwdDot = (float) (c.toSpeakerNorm.x * fX + c.toSpeakerNorm.y * fY + c.toSpeakerNorm.z * fZ);
            float delaySec = computeDelaySeconds(c.distance, sp);

            // Subtle natural pinna warmth cue ONLY behind the listener's head (front hemisphere stays 100% +0.00 dB flat!)
            float backCutoff = fwdDot < -0.25f
                    ? MsMath.clamp(20_000f - 10_500f * ((-fwdDot - 0.25f) / 0.75f), 9_500f, 20_000f)
                    : 20_000f;

            // Physically matched 1-pole LPF cutoff: unoccluded -> 20 kHz bypass; closed soundproof door -> ~575 Hz;
            // wood wall -> ~645 Hz; stone wall -> ~475 Hz; double wall -> 240 Hz (zero double-attenuation!)
            float occCutoff = path.occlusionFactor() > 0.02f
                    ? solveOcclusionCutoffHz(path.directLow(), path.directMid(), path.directHigh())
                    : 20_000f;
            float directCutoff = Math.min(Math.min(Math.min(c.airCutoffHz, c.dirCutoffHz), backCutoff), occCutoff);

            float portalPan = portalGain > 1e-4f
                    ? MsMath.clamp(path.portalDirX() * rX + path.portalDirY() * rY + path.portalDirZ() * rZ, -1f, 1f)
                    : pan;
            float portalDelaySec = propagationDelayEnabled ? (delaySec + path.portalExtraDelaySec()) : 0f;
            // Open doorways pass bright highs; closed-door leak portals apply their door's muffled LPF cutoff!
            float extraMeters = path.portalExtraDelaySec() * AcousticProbe.SPEED_OF_SOUND;
            float naturalPortalCut = MsMath.clamp(11_000f / (1.0f + extraMeters * 0.65f), 2600f, 11_000f);
            float portalOccCut = (path.portalLow() > 1e-4f && path.portalHigh() / path.portalLow() < 0.65f)
                    ? solveOcclusionCutoffHz(path.portalLow(), path.portalMid(), path.portalHigh())
                    : 20_000f;
            float portalCutoff = Math.min(Math.min(c.airCutoffHz, naturalPortalCut), portalOccCut);

            // True critical-distance Direct-to-Reverb perspective:
            // Scale wet reverb send by mid-band transmission so muffled bass leaks stay localized to the door/wall!
            float distPerspective = 0.55f + 0.13f * Math.min(c.distance, 14.0f);
            float midDirect = c.effectiveGain * path.directMid();
            float midPortal = c.effectiveGain * path.portalMid();
            float wetBase = sp.spatialAcoustics ? (midDirect + midPortal * 1.15f) * distPerspective : 0f;
            float earlySend = wetBase * 0.85f;
            float lateSend = wetBase * 0.58f;

            targets.add(new VoiceTarget(
                    sp.id, sp.source, sp.channel,
                    directGain, pan, 0f,
                    delaySec * AcousticDsp.SAMPLE_RATE,
                    directCutoff,
                    earlySend, lateSend,
                    portalGain, portalPan,
                    portalDelaySec * AcousticDsp.SAMPLE_RATE,
                    portalCutoff
            ));
            activeNodeSet.add(sp.source);
        }

        // Tier 3: Spatial Cluster Voices for any remaining audible speakers beyond top K
        int clusteredCount = 0;
        if (!tier3Candidates.isEmpty()) {
            Map<ClusterKey, ClusterAccum> clusters = new HashMap<>();
            for (int i = 0; i < tier3Candidates.size(); i++) {
                Candidate c = tier3Candidates.get(i);
                VirtualSpeaker sp = c.speaker;
                // Coarse 8x8x8 spatial cell key
                long cellKey = BlockPosKey.pack(
                        Mth.floor(sp.position.x) >> 3,
                        Mth.floor(sp.position.y) >> 3,
                        Mth.floor(sp.position.z) >> 3);
                ClusterKey ck = new ClusterKey(sp.source, sp.channel, cellKey);
                ClusterAccum acc = clusters.computeIfAbsent(ck, k -> new ClusterAccum(k.source, k.channel));
                // Evaluate cached obstacle occlusion on Tier 3 speakers too so walled-off arrays never leak through!
                PathResult t3Path = evaluatePath(world, sp, ear, blocksChanged);
                float t3Portal = t3Path.portalLow() > 0f ? t3Path.portalLow() : t3Path.portalMid();
                float t3Trans = Math.max(t3Path.directLow(), t3Portal);
                if (c.acousticGain * t3Trans < CULL_GAIN_THRESHOLD) {
                    culled++;
                    continue;
                }
                float g = c.effectiveGain * t3Trans;
                double p = g * g;
                acc.powerSum += p;
                acc.wx += p * sp.position.x;
                acc.wy += p * sp.position.y;
                acc.wz += p * sp.position.z;
                acc.dx += p * c.toSpeakerNorm.x;
                acc.dy += p * c.toSpeakerNorm.y;
                acc.dz += p * c.toSpeakerNorm.z;
                acc.delaySum += p * computeDelaySeconds(c.distance, sp);
                float t3Cut = t3Path.occlusionFactor() > 0.02f
                        ? solveOcclusionCutoffHz(t3Path.directLow(), t3Path.directMid(), t3Path.directHigh())
                        : Math.min(c.airCutoffHz, c.dirCutoffHz);
                acc.cutoffSum += p * Math.min(Math.min(c.airCutoffHz, c.dirCutoffHz), t3Cut);
                if (sp.spatialAcoustics) {
                    acc.earlySum += p * 0.55;
                    acc.lateSum += p * 0.45;
                }
            }
            List<Map.Entry<ClusterKey, ClusterAccum>> sortedClusters = new ArrayList<>(clusters.entrySet());
            sortedClusters.sort((a, b) -> Double.compare(b.getValue().powerSum, a.getValue().powerSum));
            int cap = Math.min(MAX_CLUSTER_VOICES, sortedClusters.size());
            for (int i = 0; i < cap; i++) {
                var e = sortedClusters.get(i);
                ClusterAccum acc = e.getValue();
                if (acc.powerSum <= 1e-8) continue;
                float gain = Math.min(1.5f, (float) Math.sqrt(acc.powerSum));
                double invP = 1.0 / acc.powerSum;
                double mx = acc.dx * invP, my = acc.dy * invP, mz = acc.dz * invP;
                float focus = (float) MsMath.clamp(Math.sqrt(mx * mx + my * my + mz * mz), 0.0, 1.0);
                float spread = 1.0f - focus;
                float pan = focus > 1e-3f
                        ? MsMath.clamp((float) ((mx * rX + my * rY + mz * rZ) / focus), -1f, 1f)
                        : 0f;
                float delaySec = (float) (acc.delaySum * invP);
                float cutoff = (float) (acc.cutoffSum * invP);
                float earlySend = (float) Math.sqrt(acc.earlySum);
                float lateSend = (float) Math.sqrt(acc.lateSum);
                long clusterVoiceKey = -1L - (Math.abs((long) e.getKey().hashCode()) + 1L);
                targets.add(new VoiceTarget(
                        clusterVoiceKey, acc.source, acc.channel,
                        gain, pan, spread,
                        delaySec * AcousticDsp.SAMPLE_RATE,
                        cutoff, earlySend, lateSend,
                        0f, 0f, 0f, 2400f
                ));
                activeNodeSet.add(acc.source);
                clusteredCount++;
            }
        }

        // Per-source coherent/power gain normalization (matches CMS ClientStreams.Mix loudness physics):
        // Prevents a 20-50 speaker wall playing one loud outdoor source from summing to +25 dB and slamming
        // the master limiter into ducking quieter separate sources (such as an indoor studio through an open door).
        normalizePerSourceHeadroom(targets);

        scheduledTargets = targets.toArray(new VoiceTarget[0]);
        scheduledSources = activeNodeSet.toArray(new AudioSourceNode[0]);

        Snapshot snap = pendingProbe;
        RoomProfile prof = snap != null ? snap.profile() : RoomProfile.OUTDOOR;
        latestStats = new Stats(
                totalRegistered,
                targets.size() - clusteredCount,
                clusteredCount,
                culled,
                activeSources,
                virtualizedSources,
                lastBlockMicros,
                prof.rt60Mid(),
                prof.openSkyRatio()
        );
    }

    private float computeDelaySeconds(float dist, VirtualSpeaker sp) {
        if (!propagationDelayEnabled || !sp.propagationDelay) {
            return 0f;
        }
        float delaySec = dist / AcousticProbe.SPEED_OF_SOUND;
        if (sp.source != null && sp.source.hasVideo()) {
            delaySec = Math.min(delaySec, videoMaxDelayMs * 0.001f);
        }
        return Math.min(delaySec, AudioSourceNode.MAX_DELAY_SAMPLES / (float) AcousticDsp.SAMPLE_RATE);
    }

    /**
     * Solves the exact 1-pole lowpass cutoff (Hz) matching the mid (1 kHz) and high (4 kHz) attenuation
     * relative to low-band transmission {@code low}, eliminating double-attenuation through the LPF.
     */
    static float solveOcclusionCutoffHz(float low, float mid, float high) {
        if (low <= 1e-5f) return 240f;
        float midRatio = MsMath.clamp(mid / low, 0.02f, 0.995f);
        float highRatio = MsMath.clamp(high / low, 0.005f, 0.995f);
        if (midRatio >= 0.98f && highRatio >= 0.95f) return 20_000f;
        double fcMid = 1000.0 / Math.sqrt(Math.max(1e-4, 1.0 / (midRatio * midRatio) - 1.0));
        double fcHigh = 4000.0 / Math.sqrt(Math.max(1e-4, 1.0 / (highRatio * highRatio) - 1.0));
        return (float) MsMath.clamp(Math.sqrt(fcMid * fcHigh), 240.0, 16_000.0);
    }

    private PathResult evaluatePath(@Nullable VoxelWorld world, VirtualSpeaker sp, Vec3 ear, boolean blocksChanged) {
        if (world == null || !sp.spatialAcoustics) {
            sp.cachedPath = PathResult.CLEAR;
            return PathResult.CLEAR;
        }
        PathResult remote = sp.serverOcclusion;
        boolean stale = blocksChanged
                || remote != sp.lastSeenServerOcclusion
                || scheduleTick - sp.pathTick >= 5
                || sp.position.distanceToSqr(sp.lastPathSpeaker) > 0.25
                || ear.distanceToSqr(sp.lastPathListener) > 0.25;
        if (stale) {
            AcousticProbe.CheckedPath checked = AcousticProbe.tracePathChecked(
                    world, sp.position, ear, sp.lastPortalPos);
            if (checked.portalPos() != null) {
                sp.lastPortalPos = checked.portalPos();
            } else if (blocksChanged || checked.path().occlusionFactor() > 0.05f) {
                sp.lastPortalPos = null;
            }
            if (!checked.hitUnloaded()) {
                sp.lastCompletePath = checked.path();
                sp.cachedPath = checked.path();
            } else if (remote != null) {
                // Combine immediate local loaded walls near listener with authoritative server remote walls
                sp.cachedPath = AcousticProbe.combineMoreOccluded(checked.path(), remote);
            } else if (sp.lastCompletePath != null) {
                sp.cachedPath = AcousticProbe.combineMoreOccluded(checked.path(), sp.lastCompletePath);
            } else {
                // Unverified unloaded chunk with no server confirmation -> never bleed through placed blocks!
                sp.cachedPath = PathResult.BLOCKED;
            }
            sp.lastSeenServerOcclusion = remote;
            sp.pathTick = scheduleTick;
            sp.lastPathSpeaker = sp.position;
            sp.lastPathListener = ear;
        }
        return sp.cachedPath;
    }

    private void syncSectionIndex() {
        for (var it = sectionGrid.long2ObjectEntrySet().fastIterator(); it.hasNext(); ) {
            var entry = it.next();
            ArrayList<VirtualSpeaker> bucket = entry.getValue();
            bucket.removeIf(sp -> sp.removed || sp.sectionKey != entry.getLongKey());
            if (bucket.isEmpty()) {
                it.remove();
            }
        }
        for (VirtualSpeaker sp : allSpeakers) {
            if (sp.removed) continue;
            long sec = SectionPos.asLong(
                    SectionPos.blockToSectionCoord(Mth.floor(sp.position.x)),
                    SectionPos.blockToSectionCoord(Mth.floor(sp.position.y)),
                    SectionPos.blockToSectionCoord(Mth.floor(sp.position.z)));
            if (sp.sectionKey != sec) {
                sp.sectionKey = sec;
                sectionGrid.computeIfAbsent(sec, k -> new ArrayList<>(4)).add(sp);
            }
        }
    }

    /**
     * Renders one stereo audio block of {@code frames} samples at 48 kHz into {@code outL, outR}.
     * Runs strictly on the audio thread with zero allocations.
     */
    public void renderBlock(float[] outL, float[] outR, int frames) {
        long t0 = System.nanoTime();
        Arrays.fill(outL, 0, frames, 0f);
        Arrays.fill(outR, 0, frames, 0f);
        if (wetEarlyMono.length < frames) {
            wetEarlyMono = new float[frames];
            wetLateL = new float[frames];
            wetLateR = new float[frames];
        }
        Arrays.fill(wetEarlyMono, 0, frames, 0f);
        Arrays.fill(wetLateL, 0, frames, 0f);
        Arrays.fill(wetLateR, 0, frames, 0f);

        // Apply latest acoustic room snapshot safely on audio thread
        if (probeDirty) {
            probeDirty = false;
            Snapshot snap = pendingProbe;
            if (snap != null) {
                applyProbeNow(snap);
            }
        }

        VoiceTarget[] targets = scheduledTargets;
        AudioSourceNode[] sources = scheduledSources;
        long seq = ++renderBlockSeq;

        // 1. Reconcile persistent VoiceSlots with current scheduled targets (click-free fade transitions)
        reconcileVoices(targets);

        // 2. Prepare each unique active or fading-out source ONCE into its shared delay history ring
        long blockEndFrame = masterRenderedFrames.get() + frames;
        for (AudioSourceNode src : sources) {
            if (src.lastPreparedBlock != seq) {
                src.lastPreparedBlock = seq;
                src.prepareBlock(frames, blockEndFrame);
            }
        }
        for (VoiceSlot v : voices) {
            if (v.active && v.source != null && v.source.lastPreparedBlock != seq) {
                v.source.lastPreparedBlock = seq;
                v.source.prepareBlock(frames, blockEndFrame);
            }
        }
        masterRenderedFrames.lazySet(blockEndFrame);

        // 3. Mix all active voices (individual + clustered + fading-out)
        boolean anyWet = false;
        float panSmooth = 0.0018f;  // ~11.5 ms responsive head-tracking stereo pan
        float gainSmooth = 0.00075f; // ~28 ms silky gain/occlusion/portal crossfade (zero abrupt hallway/jump cuts!)

        for (VoiceSlot v : voices) {
            if (!v.active || v.source == null) continue;
            // Smooth LPF cutoff logarithmically per 10 ms block (~40 ms glide -> zero 1-sample wah/click on jumps!)
            float dTarget = MsMath.clamp(v.targetDirectCutoffHz, 200f, 20_000f);
            if (Math.abs(dTarget - v.directCutoffHz) < 15f) {
                v.directCutoffHz = dTarget;
            } else {
                v.directCutoffHz = (float) (v.directCutoffHz * Math.pow(dTarget / Math.max(200f, v.directCutoffHz), 0.28));
            }
            float pTarget = MsMath.clamp(v.targetPortalCutoffHz, 200f, 20_000f);
            if (Math.abs(pTarget - v.portalCutoffHz) < 15f) {
                v.portalCutoffHz = pTarget;
            } else {
                v.portalCutoffHz = (float) (v.portalCutoffHz * Math.pow(pTarget / Math.max(200f, v.portalCutoffHz), 0.28));
            }
            v.directLp.setCutoff(v.directCutoffHz);
            v.portalLp.setCutoff(v.portalCutoffHz);

            boolean hasPortal = v.portalGain > 1e-4f || v.targetPortalGain > 1e-4f;
            boolean hasWet = v.earlySend > 1e-4f || v.targetEarlySend > 1e-4f
                    || v.lateSend > 1e-4f || v.targetLateSend > 1e-4f;
            if (hasWet) anyWet = true;

            for (int i = 0; i < frames; i++) {
                v.gain += (v.targetGain - v.gain) * gainSmooth;
                v.pan += (v.targetPan - v.pan) * panSmooth;
                v.spread += (v.targetSpread - v.spread) * panSmooth;
                v.earlySend += (v.targetEarlySend - v.earlySend) * gainSmooth;
                v.lateSend += (v.targetLateSend - v.lateSend) * gainSmooth;

                // Constant tap (or pitch-free dual-tap crossfade when optional propagation delay shifts) -> ZERO Doppler!
                float raw;
                if (v.delayXfadePos < DELAY_XFADE_SAMPLES) {
                    float w = (float) v.delayXfadePos / DELAY_XFADE_SAMPLES;
                    float sOld = v.source.readDelayed(v.channel, i, v.prevDelaySamples);
                    float sNew = v.source.readDelayed(v.channel, i, v.delaySamples);
                    raw = sOld * (1.0f - w) + sNew * w;
                    v.delayXfadePos++;
                } else {
                    raw = v.source.readDelayed(v.channel, i, v.delaySamples);
                }
                float shaped = v.directLp.process(raw);

                // Phase-pure equal-power stereo panning (zero cross-ear ITD comb-filtering on stereo L/R speaker pairs!)
                float effPan = v.pan * (1.0f - 0.65f * v.spread);
                int panIdx = MsMath.clamp((int) ((effPan + 1.0f) * (PAN_LUT_SIZE * 0.5f) + 0.5f), 0, PAN_LUT_SIZE);
                float panL = PAN_COS[panIdx];
                float panR = PAN_SIN[panIdx];

                float g = shaped * v.gain;
                float sampleL = g * panL;
                float sampleR = g * panR;

                // Doorway / corridor portal diffraction secondary path (pitch-free crossfaded delay)
                if (hasPortal) {
                    v.portalGain += (v.targetPortalGain - v.portalGain) * gainSmooth;
                    v.portalPan += (v.targetPortalPan - v.portalPan) * panSmooth;
                    float pRaw;
                    if (v.portalDelayXfadePos < DELAY_XFADE_SAMPLES) {
                        float w = (float) v.portalDelayXfadePos / DELAY_XFADE_SAMPLES;
                        float pOld = v.source.readDelayed(v.channel, i, v.prevPortalDelaySamples);
                        float pNew = v.source.readDelayed(v.channel, i, v.portalDelaySamples);
                        pRaw = pOld * (1.0f - w) + pNew * w;
                        v.portalDelayXfadePos++;
                    } else {
                        pRaw = v.source.readDelayed(v.channel, i, v.portalDelaySamples);
                    }
                    float pShaped = v.portalLp.process(pRaw) * v.portalGain;
                    int pIdx = MsMath.clamp((int) ((v.portalPan + 1.0f) * (PAN_LUT_SIZE * 0.5f) + 0.5f), 0, PAN_LUT_SIZE);
                    sampleL += pShaped * PAN_COS[pIdx];
                    sampleR += pShaped * PAN_SIN[pIdx];
                }

                outL[i] += sampleL;
                outR[i] += sampleR;

                if (hasWet) {
                    wetEarlyMono[i] += shaped * v.earlySend;
                    wetLateL[i] += shaped * panL * v.lateSend;
                    wetLateR[i] += shaped * panR * v.lateSend;
                }
            }

            if (v.fadingOut && v.gain < 1e-4f && v.portalGain < 1e-4f && v.lateSend < 1e-4f) {
                v.active = false;
                v.fadingOut = false;
                v.source = null;
            }
        }

        // 4. Shared O(1) room acoustics bus: directional Early Reflections + 16ch Hadamard FDN Late Reverb
        // Always tick reverb so existing reverb tails decay naturally even after all speakers stop!
        earlyReflections.processBlock(wetEarlyMono, outL, outR, frames,
                listenerRightX, listenerRightY, listenerRightZ);
        fdnReverb.processBlock(wetLateL, wetLateR, outL, outR, frames);

        // 5. Master DC block + transparent soft-knee peak limiter
        limiter.processBlock(outL, outR, frames);
        lastBlockMicros = (System.nanoTime() - t0) / 1000.0f;
    }

    /**
     * Converts stacked in-phase voices sharing the same {@link AudioSourceNode} + {@link Speakers.Channel}
     * from artificial coherent linear summing (&Sigma;g) to physical acoustic power summing (&radic;&Sigma;g&sup2;)
     * with a smooth soft-knee headroom ceiling above 0.60 (never a flat brick wall), preserving natural
     * distance attenuation, wall occlusion, stereo imaging, and headroom for independent sources.
     */
    private static void normalizePerSourceHeadroom(List<VoiceTarget> targets) {
        if (targets.size() <= 1) return;
        Map<SourceChannelKey, double[]> sumByGroup = new HashMap<>();
        for (VoiceTarget t : targets) {
            SourceChannelKey key = new SourceChannelKey(t.source(), t.channel());
            double[] acc = sumByGroup.computeIfAbsent(key, k -> new double[3]); // [0]=powerSum, [1]=linearSum, [2]=count
            double amp = t.gain() + t.portalGain();
            acc[0] += amp * amp;
            acc[1] += amp;
            acc[2] += 1.0;
        }
        for (int i = 0; i < targets.size(); i++) {
            VoiceTarget t = targets.get(i);
            double[] acc = sumByGroup.get(new SourceChannelKey(t.source(), t.channel()));
            if (acc == null || acc[2] <= 1.5 || acc[1] <= 1e-6) continue;
            double powerAmp = Math.sqrt(acc[0]);
            double linearAmp = acc[1];
            // 100% linear below 0.82 (full listening volume & wall occlusion); smooth hyperbolic knee 0.82 -> 1.04
            double desiredAmp = powerAmp <= 0.82
                    ? powerAmp
                    : 0.82 + 0.22 * Math.tanh((powerAmp - 0.82) / 1.10);
            if (linearAmp > desiredAmp) {
                float scale = (float) (desiredAmp / linearAmp);
                targets.set(i, new VoiceTarget(
                        t.key(), t.source(), t.channel(),
                        t.gain() * scale, t.pan(), t.spread(),
                        t.delaySamples(), t.directCutoffHz(),
                        t.earlySend() * scale, t.lateSend() * scale,
                        t.portalGain() * scale, t.portalPan(),
                        t.portalDelaySamples(), t.portalCutoffHz()
                ));
            }
        }
    }

    private void reconcileVoices(VoiceTarget[] targets) {
        // Mark all currently active slots as fading out unless matched by an incoming target
        for (VoiceSlot v : voices) {
            if (v.active) {
                v.fadingOut = true;
            }
        }
        for (VoiceTarget t : targets) {
            VoiceSlot matched = null;
            for (VoiceSlot v : voices) {
                if (v.active && v.key == t.key && v.source == t.source) {
                    matched = v;
                    break;
                }
            }
            if (matched != null) {
                matched.assign(t, false);
            } else {
                VoiceSlot free = allocateSlot();
                if (free != null) {
                    free.assign(t, true);
                }
            }
        }
        for (VoiceSlot v : voices) {
            if (v.active && v.fadingOut) {
                v.beginFadeOut();
            }
        }
    }

    @Nullable
    private VoiceSlot allocateSlot() {
        for (VoiceSlot v : voices) {
            if (!v.active) return v;
        }
        // Steal quietest fading-out slot if pool is saturated
        VoiceSlot quietest = null;
        float minGain = Float.MAX_VALUE;
        for (VoiceSlot v : voices) {
            if (v.fadingOut && v.gain < minGain) {
                minGain = v.gain;
                quietest = v;
            }
        }
        return quietest;
    }

    /** Packs 3 signed 21-bit cell coordinates into a single long key. */
    private static final class BlockPosKey {
        static long pack(int x, int y, int z) {
            return (((long) x & 0x1FFFFFL) << 42) | (((long) y & 0xFFFFFL) << 22) | ((long) z & 0x3FFFFFL);
        }
    }
}
