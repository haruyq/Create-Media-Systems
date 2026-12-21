package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.jetbrains.annotations.Nullable;

/**
 * Pure Java 21 Neural Amp Modeler WaveNet implementation matching {@code NeuralAmpModelerCore/NAM/wavenet/model.cpp}.
 * <p>
 * Supports the complete NAM v0.5.x–v0.6.x WaveNet specification:
 * multiple {@code LayerArray}s, per-layer {@code kernel_sizes}/{@code dilations}/{@code activation},
 * {@code gating_mode} ({@code none}/{@code gated}/{@code blended}) and legacy {@code gated} boolean,
 * {@code bottleneck}, grouped convolutions, optional {@code layer1x1}/{@code head1x1}, all 8 FiLM hooks,
 * nested/legacy head rechannel, optional post-stack {@code head}, {@code head_scale}, and {@code condition_dsp}.
 */
public final class NamWaveNet implements NamModel {
    public enum GatingMode {
        NONE, GATED, BLENDED
    }

    private record FiLMConfig(boolean active, boolean shift, int groups) {
        static final FiLMConfig OFF = new FiLMConfig(false, false, 1);

        static FiLMConfig parse(JsonObject layerObj, String key) {
            if (!layerObj.has(key) || layerObj.get(key).isJsonNull()) return OFF;
            JsonElement el = layerObj.get(key);
            if (el.isJsonPrimitive()) {
                return el.getAsBoolean() ? new FiLMConfig(true, true, 1) : OFF;
            }
            JsonObject obj = el.getAsJsonObject();
            boolean active = !obj.has("active") || obj.get("active").getAsBoolean();
            boolean shift = !obj.has("shift") || obj.get("shift").getAsBoolean();
            int groups = obj.has("groups") ? obj.get("groups").getAsInt() : 1;
            return new FiLMConfig(active, shift, groups);
        }
    }

    private static final class Layer {
        final int channels;
        final int bottleneck;
        final int zChannels;
        final GatingMode gatingMode;
        final NamConv1D conv;
        final NamConv1x1 inputMixin;
        @Nullable final NamConv1x1 layer1x1;
        @Nullable final NamConv1x1 head1x1;
        final NamActivation primaryAct;
        @Nullable final NamActivation secondaryAct;
        @Nullable final NamFiLM convPreFilm, convPostFilm;
        @Nullable final NamFiLM mixinPreFilm, mixinPostFilm;
        @Nullable final NamFiLM actPreFilm, actPostFilm;
        @Nullable final NamFiLM layer1x1PostFilm, head1x1PostFilm;

        Layer(int conditionSize, int channels, int bottleneck, int kernelSize, int dilation,
              NamActivation primaryAct, @Nullable NamActivation secondaryAct, GatingMode gatingMode,
              int groupsInput, int groupsMixin,
              boolean layer1x1Active, int layer1x1Groups,
              boolean head1x1Active, int head1x1OutChannels, int head1x1Groups,
              FiLMConfig convPre, FiLMConfig convPost, FiLMConfig mixinPre, FiLMConfig mixinPost,
              FiLMConfig actPre, FiLMConfig actPost, FiLMConfig l1x1Post, FiLMConfig h1x1Post,
              float[] weights, int[] cursor) {
            this.channels = channels;
            this.bottleneck = bottleneck;
            this.gatingMode = gatingMode;
            this.zChannels = gatingMode != GatingMode.NONE ? 2 * bottleneck : bottleneck;
            this.primaryAct = primaryAct;
            this.secondaryAct = secondaryAct;

            // Exact weight unpacking order from detail::Layer::set_weights_ in wn_model.cpp lines 152-181:
            this.conv = new NamConv1D(channels, zChannels, kernelSize, true, dilation, groupsInput, weights, cursor);
            this.inputMixin = new NamConv1x1(conditionSize, zChannels, false, groupsMixin, weights, cursor);
            if (layer1x1Active) {
                this.layer1x1 = new NamConv1x1(bottleneck, channels, true, layer1x1Groups, weights, cursor);
            } else {
                if (bottleneck != channels) {
                    throw new IllegalArgumentException("WaveNet: layer1x1 inactive requires bottleneck == channels");
                }
                this.layer1x1 = null;
            }
            this.head1x1 = head1x1Active
                    ? new NamConv1x1(bottleneck, head1x1OutChannels, true, head1x1Groups, weights, cursor)
                    : null;

            this.convPreFilm = convPre.active ? new NamFiLM(conditionSize, channels, convPre.shift, convPre.groups, weights, cursor) : null;
            this.convPostFilm = convPost.active ? new NamFiLM(conditionSize, zChannels, convPost.shift, convPost.groups, weights, cursor) : null;
            this.mixinPreFilm = mixinPre.active ? new NamFiLM(conditionSize, conditionSize, mixinPre.shift, mixinPre.groups, weights, cursor) : null;
            this.mixinPostFilm = mixinPost.active ? new NamFiLM(conditionSize, zChannels, mixinPost.shift, mixinPost.groups, weights, cursor) : null;
            this.actPreFilm = actPre.active ? new NamFiLM(conditionSize, zChannels, actPre.shift, actPre.groups, weights, cursor) : null;
            this.actPostFilm = actPost.active ? new NamFiLM(conditionSize, bottleneck, actPost.shift, actPost.groups, weights, cursor) : null;
            this.layer1x1PostFilm = (layer1x1Active && l1x1Post.active)
                    ? new NamFiLM(conditionSize, channels, l1x1Post.shift, l1x1Post.groups, weights, cursor) : null;
            this.head1x1PostFilm = (head1x1Active && h1x1Post.active)
                    ? new NamFiLM(conditionSize, head1x1OutChannels, h1x1Post.shift, h1x1Post.groups, weights, cursor) : null;
        }

        int headOutChannels() {
            return head1x1 != null ? head1x1.outChannels : bottleneck;
        }

        int receptiveField() {
            return conv.lookback;
        }

        boolean hasAnyFilm() {
            return convPreFilm != null || convPostFilm != null || mixinPreFilm != null || mixinPostFilm != null
                    || actPreFilm != null || actPostFilm != null || layer1x1PostFilm != null || head1x1PostFilm != null;
        }
    }

    private static final class LayerArray {
        final int inputSize;
        final int channels;
        final int headOutputSize;
        final int headSize;
        final NamConv1x1 rechannel;
        final Layer[] layers;
        final NamConv1D headRechannel;

        LayerArray(JsonObject obj, float[] weights, int[] cursor) {
            this.inputSize = obj.get("input_size").getAsInt();
            int conditionSize = obj.get("condition_size").getAsInt();
            this.channels = obj.get("channels").getAsInt();
            int bottleneck = obj.has("bottleneck") ? obj.get("bottleneck").getAsInt() : channels;
            int groupsInput = obj.has("groups_input") ? obj.get("groups_input").getAsInt() : 1;
            int groupsMixin = obj.has("groups_input_mixin") ? obj.get("groups_input_mixin").getAsInt() : 1;

            boolean layer1x1Active = true;
            int layer1x1Groups = 1;
            if (obj.has("layer1x1") && obj.get("layer1x1").isJsonObject()) {
                JsonObject l1 = obj.getAsJsonObject("layer1x1");
                layer1x1Active = l1.get("active").getAsBoolean();
                layer1x1Groups = l1.get("groups").getAsInt();
            }

            boolean head1x1Active = false;
            int head1x1Out = channels;
            int head1x1Groups = 1;
            if (obj.has("head1x1") && obj.get("head1x1").isJsonObject()) {
                JsonObject h1 = obj.getAsJsonObject("head1x1");
                head1x1Active = h1.get("active").getAsBoolean();
                head1x1Out = h1.get("out_channels").getAsInt();
                head1x1Groups = h1.get("groups").getAsInt();
            }
            this.headOutputSize = head1x1Active ? head1x1Out : bottleneck;

            int headDilation = 1;
            int headKernelSize = 1;
            boolean headBias;
            if (obj.has("head") && obj.get("head").isJsonObject()) {
                JsonObject hObj = obj.getAsJsonObject("head");
                this.headSize = hObj.get("out_channels").getAsInt();
                if (hObj.has("head_dilation")) headDilation = hObj.get("head_dilation").getAsInt();
                headKernelSize = hObj.get("kernel_size").getAsInt();
                headBias = hObj.get("bias").getAsBoolean();
            } else {
                this.headSize = obj.get("head_size").getAsInt();
                headBias = obj.get("head_bias").getAsBoolean();
            }

            JsonArray dilArr = obj.getAsJsonArray("dilations");
            int numLayers = dilArr.size();
            int[] dilations = new int[numLayers];
            for (int i = 0; i < numLayers; i++) dilations[i] = dilArr.get(i).getAsInt();

            int[] kernelSizes = new int[numLayers];
            if (obj.has("kernel_sizes")) {
                JsonArray ksArr = obj.getAsJsonArray("kernel_sizes");
                for (int i = 0; i < numLayers; i++) kernelSizes[i] = ksArr.get(i).getAsInt();
            } else {
                Arrays.fill(kernelSizes, obj.get("kernel_size").getAsInt());
            }

            NamActivation[] primaryActs = new NamActivation[numLayers];
            JsonElement actEl = obj.get("activation");
            if (actEl.isJsonArray()) {
                JsonArray arr = actEl.getAsJsonArray();
                for (int i = 0; i < numLayers; i++) primaryActs[i] = NamActivation.fromJson(arr.get(i));
            } else {
                NamActivation single = NamActivation.fromJson(actEl);
                Arrays.fill(primaryActs, single);
            }

            GatingMode[] gatingModes = new GatingMode[numLayers];
            NamActivation[] secondaryActs = new NamActivation[numLayers];
            if (obj.has("gating_mode")) {
                JsonElement gmEl = obj.get("gating_mode");
                JsonElement secEl = obj.has("secondary_activation") ? obj.get("secondary_activation") : null;
                if (gmEl.isJsonArray()) {
                    JsonArray arr = gmEl.getAsJsonArray();
                    for (int i = 0; i < numLayers; i++) {
                        gatingModes[i] = parseGatingMode(arr.get(i).getAsString());
                        if (gatingModes[i] != GatingMode.NONE) {
                            if (secEl == null || secEl.isJsonNull()) {
                                secondaryActs[i] = NamActivation.SIGMOID;
                            } else if (secEl.isJsonArray()) {
                                secondaryActs[i] = NamActivation.fromJson(secEl.getAsJsonArray().get(i));
                            } else {
                                secondaryActs[i] = NamActivation.fromJson(secEl);
                            }
                        }
                    }
                } else {
                    GatingMode gm = parseGatingMode(gmEl.getAsString());
                    Arrays.fill(gatingModes, gm);
                    if (gm != GatingMode.NONE) {
                        NamActivation sec = (secEl == null || secEl.isJsonNull())
                                ? NamActivation.SIGMOID : NamActivation.fromJson(secEl);
                        Arrays.fill(secondaryActs, sec);
                    }
                }
            } else if (obj.has("gated")) {
                boolean gated = obj.get("gated").getAsBoolean();
                Arrays.fill(gatingModes, gated ? GatingMode.GATED : GatingMode.NONE);
                if (gated) Arrays.fill(secondaryActs, NamActivation.SIGMOID);
            } else {
                Arrays.fill(gatingModes, GatingMode.NONE);
            }

            FiLMConfig convPre = FiLMConfig.parse(obj, "conv_pre_film");
            FiLMConfig convPost = FiLMConfig.parse(obj, "conv_post_film");
            FiLMConfig mixinPre = FiLMConfig.parse(obj, "input_mixin_pre_film");
            FiLMConfig mixinPost = FiLMConfig.parse(obj, "input_mixin_post_film");
            FiLMConfig actPre = FiLMConfig.parse(obj, "activation_pre_film");
            FiLMConfig actPost = FiLMConfig.parse(obj, "activation_post_film");
            FiLMConfig l1x1Post = FiLMConfig.parse(obj, "layer1x1_post_film");
            FiLMConfig h1x1Post = FiLMConfig.parse(obj, "head1x1_post_film");

            // Exact weight unpacking order from LayerArray::set_weights_ (wn_model.cpp line 566):
            // 1. _rechannel (input_size -> channels, bias=false)
            // 2. each layer in order
            // 3. _head_rechannel (headOutputSize -> headSize, kernel=headKernelSize, bias=headBias, dilation=headDilation)
            this.rechannel = new NamConv1x1(inputSize, channels, false, 1, weights, cursor);
            this.layers = new Layer[numLayers];
            for (int i = 0; i < numLayers; i++) {
                this.layers[i] = new Layer(
                        conditionSize, channels, bottleneck, kernelSizes[i], dilations[i],
                        primaryActs[i], secondaryActs[i], gatingModes[i],
                        groupsInput, groupsMixin,
                        layer1x1Active, layer1x1Groups,
                        head1x1Active, head1x1Out, head1x1Groups,
                        convPre, convPost, mixinPre, mixinPost, actPre, actPost, l1x1Post, h1x1Post,
                        weights, cursor);
            }
            this.headRechannel = new NamConv1D(headOutputSize, headSize, headKernelSize, headBias, headDilation, 1, weights, cursor);
        }

        int receptiveField() {
            int rf = 0;
            for (Layer l : layers) rf += l.receptiveField();
            rf += headRechannel.lookback;
            return rf;
        }
    }

    private static final class PostStackHead {
        final int inChannels;
        final int outChannels;
        final NamActivation[] activations;
        final NamConv1D[] convs;

        PostStackHead(int inChannels, JsonObject obj, float[] weights, int[] cursor) {
            this.inChannels = inChannels;
            int channels = obj.get("channels").getAsInt();
            this.outChannels = obj.get("out_channels").getAsInt();
            JsonArray ksArr = obj.getAsJsonArray("kernel_sizes");
            int n = ksArr.size();
            NamActivation act = NamActivation.fromJson(obj.get("activation"));
            this.activations = new NamActivation[n];
            this.convs = new NamConv1D[n];
            int cin = inChannels;
            for (int i = 0; i < n; i++) {
                int cout = (i + 1 == n) ? outChannels : channels;
                int k = ksArr.get(i).getAsInt();
                this.activations[i] = act;
                this.convs[i] = new NamConv1D(cin, cout, k, true, 1, 1, weights, cursor);
                cin = cout;
            }
        }

        int receptiveField() {
            int rf = 1;
            for (NamConv1D c : convs) rf += c.kernelSize - 1;
            return rf;
        }
    }

    private static GatingMode parseGatingMode(String s) {
        return switch (s) {
            case "none" -> GatingMode.NONE;
            case "gated" -> GatingMode.GATED;
            case "blended" -> GatingMode.BLENDED;
            default -> throw new IllegalArgumentException("Invalid WaveNet gating_mode: " + s);
        };
    }

    private final Metadata metadata;
    private final int inChannels;
    private final int outChannels;
    private final int conditionOutChannels;
    @Nullable private final NamModel conditionDsp;
    private final LayerArray[] layerArrays;
    @Nullable private final PostStackHead postStackHead;
    private final float headScale;
    private final int prewarmSamples;

    public NamWaveNet(Metadata metadata, JsonObject config, float[] weights) {
        this.metadata = metadata;
        this.inChannels = config.has("in_channels") ? config.get("in_channels").getAsInt() : 1;

        if (config.has("condition_dsp") && !config.get("condition_dsp").isJsonNull()) {
            this.conditionDsp = NamLoader.parseJsonObject(config.getAsJsonObject("condition_dsp"));
            this.conditionOutChannels = conditionDsp.outputChannels();
        } else {
            this.conditionDsp = null;
            this.conditionOutChannels = this.inChannels;
        }

        JsonArray layersJson = config.getAsJsonArray("layers");
        if (layersJson == null || layersJson.isEmpty()) {
            throw new IllegalArgumentException("WaveNet config requires at least one layer array");
        }

        int[] cursor = {0};
        this.layerArrays = new LayerArray[layersJson.size()];
        for (int i = 0; i < layersJson.size(); i++) {
            this.layerArrays[i] = new LayerArray(layersJson.get(i).getAsJsonObject(), weights, cursor);
        }

        if (config.has("head") && !config.get("head").isJsonNull()) {
            int impliedIn = layerArrays[layerArrays.length - 1].headSize;
            this.postStackHead = new PostStackHead(impliedIn, config.getAsJsonObject("head"), weights, cursor);
            this.outChannels = postStackHead.outChannels;
        } else {
            this.postStackHead = null;
            this.outChannels = layerArrays[layerArrays.length - 1].headSize;
        }

        // Final weight is head_scale (wn_model.cpp line 675: this->_head_scale = *(it++))
        if (cursor[0] < weights.length) {
            this.headScale = weights[cursor[0]++];
        } else {
            this.headScale = config.get("head_scale").getAsFloat();
        }
        if (cursor[0] != weights.length) {
            throw new IllegalArgumentException("WaveNet weight count mismatch: consumed "
                    + cursor[0] + " of " + weights.length);
        }

        int stackRf = 0;
        for (LayerArray la : layerArrays) stackRf += la.receptiveField();
        if (postStackHead != null) stackRf += postStackHead.receptiveField() - 1;
        this.prewarmSamples = stackRf + (conditionDsp != null ? conditionDsp.prewarmSamples() : 1);
    }

    @Override
    public Metadata metadata() {
        return metadata;
    }

    @Override
    public int inputChannels() {
        return inChannels;
    }

    @Override
    public int outputChannels() {
        return outChannels;
    }

    @Override
    public int prewarmSamples() {
        return prewarmSamples;
    }

    @Override
    public Instance createInstance(int maxFrames) {
        return new WaveNetInstance(this, Math.max(64, maxFrames));
    }

    private static final class WaveNetInstance implements Instance {
        private final NamWaveNet model;
        private final int maxFrames;
        @Nullable private final Instance condInstance;
        private final float[][] condInWrap;
        private final float[][] condOutWrap;

        // Streaming Conv1D states: [layerArray][layer] and [layerArray] headRechannel
        private final NamConv1D.State[][] layerConvStates;
        private final NamConv1D.State[] headRechannelStates;
        private final NamConv1D.State[] postHeadConvStates;

        // Reusable zero-allocation channel-major scratch buffers (stride = maxFrames)
        private final float[] condInputBuf;
        private final float[] condOutputBuf;
        private final float[] layerCur;
        private final float[] layerNext;
        private final float[] headAccum;
        private final float[] headOut;
        private final float[] zBuf;
        private final float[] mixinBuf;
        private final float[] tempChBuf;
        private final float[] head1x1Out;
        private final float[] filmScratch;
        private final float[] filmTemp;
        private final float[] postHeadWorkA;
        private final float[] postHeadWorkB;
        private final float[][] monoInWrap = new float[1][];
        private final float[][] monoOutWrap = new float[1][];

        private boolean prewarmCached = false;

        WaveNetInstance(NamWaveNet model, int maxFrames) {
            this.model = model;
            this.maxFrames = maxFrames;
            this.condInstance = model.conditionDsp != null ? model.conditionDsp.createInstance(maxFrames) : null;
            if (condInstance != null) {
                this.condInWrap = new float[model.inChannels][maxFrames];
                this.condOutWrap = new float[model.conditionOutChannels][maxFrames];
            } else {
                this.condInWrap = null;
                this.condOutWrap = null;
            }

            int maxChannels = Math.max(model.inChannels, model.outChannels);
            int maxZ = 1;
            int maxHead = 1;
            int maxFilmDim = 1;
            boolean anyFilm = false;

            this.layerConvStates = new NamConv1D.State[model.layerArrays.length][];
            this.headRechannelStates = new NamConv1D.State[model.layerArrays.length];
            for (int a = 0; a < model.layerArrays.length; a++) {
                LayerArray la = model.layerArrays[a];
                maxChannels = Math.max(maxChannels, Math.max(la.inputSize, la.channels));
                maxHead = Math.max(maxHead, Math.max(la.headOutputSize, la.headSize));
                layerConvStates[a] = new NamConv1D.State[la.layers.length];
                for (int l = 0; l < la.layers.length; l++) {
                    Layer layer = la.layers[l];
                    layerConvStates[a][l] = layer.conv.createState(maxFrames);
                    maxZ = Math.max(maxZ, layer.zChannels);
                    maxHead = Math.max(maxHead, layer.headOutChannels());
                    if (layer.hasAnyFilm()) {
                        anyFilm = true;
                        maxFilmDim = Math.max(maxFilmDim, Math.max(layer.zChannels,
                                Math.max(layer.channels, Math.max(model.conditionOutChannels, layer.headOutChannels()))));
                    }
                }
                headRechannelStates[a] = la.headRechannel.createState(maxFrames);
            }

            int maxPostHeadCh = 0;
            if (model.postStackHead != null) {
                int n = model.postStackHead.convs.length;
                this.postHeadConvStates = new NamConv1D.State[n];
                for (int i = 0; i < n; i++) {
                    NamConv1D c = model.postStackHead.convs[i];
                    postHeadConvStates[i] = c.createState(maxFrames);
                    maxPostHeadCh = Math.max(maxPostHeadCh, Math.max(c.inChannels, c.outChannels));
                }
            } else {
                this.postHeadConvStates = null;
            }

            this.condInputBuf = new float[model.inChannels * maxFrames];
            this.condOutputBuf = new float[model.conditionOutChannels * maxFrames];
            this.layerCur = new float[maxChannels * maxFrames];
            this.layerNext = new float[maxChannels * maxFrames];
            this.headAccum = new float[maxHead * maxFrames];
            this.headOut = new float[maxHead * maxFrames];
            this.zBuf = new float[maxZ * maxFrames];
            this.mixinBuf = new float[maxZ * maxFrames];
            this.tempChBuf = new float[maxChannels * maxFrames];
            this.head1x1Out = new float[maxHead * maxFrames];
            this.filmScratch = anyFilm ? new float[2 * maxFilmDim * maxFrames] : null;
            this.filmTemp = anyFilm ? new float[maxFilmDim * maxFrames] : null;
            this.postHeadWorkA = maxPostHeadCh > 0 ? new float[maxPostHeadCh * maxFrames] : null;
            this.postHeadWorkB = maxPostHeadCh > 0 ? new float[maxPostHeadCh * maxFrames] : null;

            reset();
        }

        @Override
        public NamModel model() {
            return model;
        }

        @Override
        public void reset() {
            if (condInstance != null) {
                condInstance.reset();
            } else if (prewarmCached) {
                for (NamConv1D.State[] arr : layerConvStates) {
                    for (NamConv1D.State st : arr) st.restorePrewarm();
                }
                for (NamConv1D.State st : headRechannelStates) st.restorePrewarm();
                if (postHeadConvStates != null) {
                    for (NamConv1D.State st : postHeadConvStates) st.restorePrewarm();
                }
                return;
            }

            for (NamConv1D.State[] arr : layerConvStates) {
                for (NamConv1D.State st : arr) st.clear();
            }
            for (NamConv1D.State st : headRechannelStates) st.clear();
            if (postHeadConvStates != null) {
                for (NamConv1D.State st : postHeadConvStates) st.clear();
            }

            // Prewarm with silence so DC biases / dilated convolution states settle smoothly before audio starts.
            int remaining = model.prewarmSamples;
            if (remaining > 0) {
                float[][] zerosIn = new float[model.inChannels][maxFrames];
                float[][] discardOut = new float[model.outChannels][maxFrames];
                while (remaining > 0) {
                    int n = Math.min(remaining, maxFrames);
                    processChunk(zerosIn, discardOut, 0, n);
                    remaining -= n;
                }
            }
            if (condInstance == null) {
                for (NamConv1D.State[] arr : layerConvStates) {
                    for (NamConv1D.State st : arr) st.cachePrewarm();
                }
                for (NamConv1D.State st : headRechannelStates) st.cachePrewarm();
                if (postHeadConvStates != null) {
                    for (NamConv1D.State st : postHeadConvStates) st.cachePrewarm();
                }
                prewarmCached = true;
            }
        }

        @Override
        public void process(float[] in, float[] out, int frames) {
            if (frames <= 0) return;
            monoInWrap[0] = in;
            monoOutWrap[0] = out;
            processMulti(monoInWrap, monoOutWrap, frames);
        }

        @Override
        public void processMulti(float[][] in, float[][] out, int frames) {
            int offset = 0;
            while (offset < frames) {
                int chunk = Math.min(frames - offset, maxFrames);
                processChunk(in, out, offset, chunk);
                offset += chunk;
            }
        }

        private void processChunk(float[][] in, float[][] out, int offset, int frames) {
            final int stride = maxFrames;

            // 1. Copy input into channel-major condInputBuf
            for (int c = 0; c < model.inChannels; c++) {
                System.arraycopy(in[c], offset, condInputBuf, c * stride, frames);
            }

            // 2. Process optional condition DSP (otherwise condition == input)
            if (condInstance == null) {
                for (int c = 0; c < model.inChannels; c++) {
                    System.arraycopy(condInputBuf, c * stride, condOutputBuf, c * stride, frames);
                }
            } else {
                for (int c = 0; c < model.inChannels; c++) {
                    System.arraycopy(condInputBuf, c * stride, condInWrap[c], 0, frames);
                }
                condInstance.processMulti(condInWrap, condOutWrap, frames);
                for (int c = 0; c < model.conditionOutChannels; c++) {
                    System.arraycopy(condOutWrap[c], 0, condOutputBuf, c * stride, frames);
                }
            }

            // 3. Process LayerArrays sequentially
            float[] curArrayInput = condInputBuf;
            for (int a = 0; a < model.layerArrays.length; a++) {
                LayerArray la = model.layerArrays[a];
                if (a == 0) {
                    // First LayerArray zeros head accumulator
                    for (int c = 0; c < la.headOutputSize; c++) {
                        Arrays.fill(headAccum, c * stride, c * stride + frames, 0.0f);
                    }
                } else {
                    // Subsequent LayerArrays start with previous LayerArray's head output!
                    for (int c = 0; c < la.headOutputSize; c++) {
                        System.arraycopy(headOut, c * stride, headAccum, c * stride, frames);
                    }
                }

                // Rechannel input -> layerCur (channels x frames)
                la.rechannel.process(curArrayInput, 0, stride, layerCur, stride, frames);

                float[] xIn = layerCur;
                float[] xOut = layerNext;
                for (int l = 0; l < la.layers.length; l++) {
                    Layer layer = la.layers[l];
                    NamConv1D.State convState = layerConvStates[a][l];
                    processLayer(layer, convState, xIn, condOutputBuf, xOut, headAccum, stride, frames);
                    // Swap residual ping-pong buffers for next layer
                    float[] tmp = xIn;
                    xIn = xOut;
                    xOut = tmp;
                }

                // Head rechannel (causal Conv1D)
                headRechannelStates[a].process(headAccum, stride, headOut, stride, frames);
                // Output of last layer in xIn becomes input for the next LayerArray
                curArrayInput = xIn;
            }

            // 4. Optional post-stack head or direct head_scale output
            if (model.postStackHead != null) {
                PostStackHead head = model.postStackHead;
                float scale = model.headScale;
                for (int c = 0; c < head.inChannels; c++) {
                    int off = c * stride;
                    for (int f = 0; f < frames; f++) {
                        postHeadWorkA[off + f] = headOut[off + f] * scale;
                    }
                }
                float[] src = postHeadWorkA;
                float[] dst = postHeadWorkB;
                for (int i = 0; i < head.convs.length; i++) {
                    int inCh = head.convs[i].inChannels;
                    head.activations[i].applyChannelMajor(src, 0, inCh, stride, frames);
                    postHeadConvStates[i].process(src, stride, dst, stride, frames);
                    float[] swap = src;
                    src = dst;
                    dst = swap;
                }
                for (int c = 0; c < model.outChannels; c++) {
                    System.arraycopy(src, c * stride, out[c], offset, frames);
                }
                return;
            }

            float scale = model.headScale;
            for (int c = 0; c < model.outChannels; c++) {
                int off = c * stride;
                float[] dst = out[c];
                for (int f = 0; f < frames; f++) {
                    dst[offset + f] = headOut[off + f] * scale;
                }
            }
        }

        private void processLayer(Layer layer, NamConv1D.State convState,
                                  float[] input, float[] cond, float[] nextLayerOut, float[] headAccumBuf,
                                  int stride, int frames) {
            final int ch = layer.channels;
            final int bn = layer.bottleneck;
            final int zCh = layer.zChannels;

            // Step 1a: Dilated conv (with optional pre/post FiLM)
            if (layer.convPreFilm != null) {
                layer.convPreFilm.process(input, stride, cond, stride, filmTemp, stride, filmScratch, frames);
                convState.process(filmTemp, stride, zBuf, stride, frames);
            } else {
                convState.process(input, stride, zBuf, stride, frames);
            }
            if (layer.convPostFilm != null) {
                layer.convPostFilm.processInPlace(zBuf, stride, cond, stride, filmScratch, frames);
            }

            // Step 1b: Input mixin (with optional pre/post FiLM) + add into zBuf
            if (layer.mixinPreFilm != null) {
                layer.mixinPreFilm.process(cond, stride, cond, stride, filmTemp, stride, filmScratch, frames);
                layer.inputMixin.process(filmTemp, 0, stride, mixinBuf, stride, frames);
                if (layer.mixinPostFilm != null) {
                    layer.mixinPostFilm.processInPlace(mixinBuf, stride, cond, stride, filmScratch, frames);
                }
                addInPlace(zBuf, mixinBuf, zCh, stride, frames);
            } else if (layer.mixinPostFilm != null) {
                layer.inputMixin.process(cond, 0, stride, mixinBuf, stride, frames);
                layer.mixinPostFilm.processInPlace(mixinBuf, stride, cond, stride, filmScratch, frames);
                addInPlace(zBuf, mixinBuf, zCh, stride, frames);
            } else {
                // Direct fused accumulate into zBuf (common case in 99% of WaveNet .nam models!)
                layer.inputMixin.processAccumulate(cond, 0, stride, zBuf, stride, frames);
            }

            if (layer.actPreFilm != null) {
                layer.actPreFilm.processInPlace(zBuf, stride, cond, stride, filmScratch, frames);
            }

            // Step 2: Activation (NONE, GATED, or BLENDED) -> activated result lives in top bn channels of zBuf
            if (layer.gatingMode == GatingMode.NONE) {
                layer.primaryAct.applyChannelMajor(zBuf, 0, bn, stride, frames);
            } else if (layer.gatingMode == GatingMode.GATED) {
                layer.primaryAct.applyChannelMajor(zBuf, 0, bn, stride, frames);
                layer.secondaryAct.applyChannelMajor(zBuf, bn, bn, stride, frames);
                for (int c = 0; c < bn; c++) {
                    int pOff = c * stride;
                    int gOff = (c + bn) * stride;
                    for (int f = 0; f < frames; f++) {
                        zBuf[pOff + f] *= zBuf[gOff + f];
                    }
                }
            } else {
                // BLENDED: alpha * act(x) + (1 - alpha) * x
                // Copy pre-activation x into mixinBuf[0..bn) before primaryAct mutates zBuf[0..bn)
                for (int c = 0; c < bn; c++) {
                    System.arraycopy(zBuf, c * stride, mixinBuf, c * stride, frames);
                }
                layer.primaryAct.applyChannelMajor(zBuf, 0, bn, stride, frames);
                layer.secondaryAct.applyChannelMajor(zBuf, bn, bn, stride, frames);
                for (int c = 0; c < bn; c++) {
                    int pOff = c * stride;
                    int gOff = (c + bn) * stride;
                    for (int f = 0; f < frames; f++) {
                        float alpha = zBuf[gOff + f];
                        zBuf[pOff + f] = alpha * zBuf[pOff + f] + (1.0f - alpha) * mixinBuf[pOff + f];
                    }
                }
            }

            if (layer.actPostFilm != null) {
                layer.actPostFilm.processInPlace(zBuf, stride, cond, stride, filmScratch, frames);
            }

            // Step 3: Optional layer1x1 + residual connection -> nextLayerOut
            if (layer.layer1x1 != null) {
                layer.layer1x1.process(zBuf, 0, stride, tempChBuf, stride, frames);
                if (layer.layer1x1PostFilm != null) {
                    layer.layer1x1PostFilm.processInPlace(tempChBuf, stride, cond, stride, filmScratch, frames);
                }
                for (int c = 0; c < ch; c++) {
                    int off = c * stride;
                    for (int f = 0; f < frames; f++) {
                        nextLayerOut[off + f] = input[off + f] + tempChBuf[off + f];
                    }
                }
            } else {
                for (int c = 0; c < ch; c++) {
                    System.arraycopy(input, c * stride, nextLayerOut, c * stride, frames);
                }
            }

            // Step 4: Skip connection -> accumulate into headAccumBuf
            if (layer.head1x1 != null) {
                layer.head1x1.process(zBuf, 0, stride, head1x1Out, stride, frames);
                if (layer.head1x1PostFilm != null) {
                    layer.head1x1PostFilm.processInPlace(head1x1Out, stride, cond, stride, filmScratch, frames);
                }
                addInPlace(headAccumBuf, head1x1Out, layer.head1x1.outChannels, stride, frames);
            } else {
                addInPlace(headAccumBuf, zBuf, bn, stride, frames);
            }
        }

        private static void addInPlace(float[] dst, float[] src, int channels, int stride, int frames) {
            for (int c = 0; c < channels; c++) {
                int off = c * stride;
                for (int f = 0; f < frames; f++) {
                    dst[off + f] += src[off + f];
                }
            }
        }
    }
}
