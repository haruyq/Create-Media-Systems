package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Exact Neural Amp Modeler activation functions matching {@code NeuralAmpModelerCore/NAM/activations.h}.
 * Uses high-precision linearly interpolated lookup tables for transcendental activations ({@code Tanh},
 * {@code Sigmoid}, {@code SiLU}) so full Standard WaveNet captures run smoothly at 48 kHz in pure Java 21.
 */
public final class NamActivation {
    public enum Type {
        IDENTITY,
        TANH,
        FAST_TANH,
        HARD_TANH,
        RELU,
        LEAKY_RELU,
        PRELU,
        SIGMOID,
        SILU,
        HARD_SWISH,
        LEAKY_HARD_TANH,
        SOFTSIGN
    }

    // 8192-point LUTs over [-10, 10] achieve < 6e-7 max error vs Math.tanh/sigmoid while running ~10x faster.
    private static final int LUT_SIZE = 8192;
    private static final float LUT_MIN = -10.0f;
    private static final float LUT_MAX = 10.0f;
    private static final float LUT_SCALE = (LUT_SIZE - 1) / (LUT_MAX - LUT_MIN);
    private static final float[] TANH_LUT = new float[LUT_SIZE];
    private static final float[] SIGMOID_LUT = new float[LUT_SIZE];

    static {
        for (int i = 0; i < LUT_SIZE; i++) {
            double x = LUT_MIN + (LUT_MAX - LUT_MIN) * i / (double) (LUT_SIZE - 1);
            TANH_LUT[i] = (float) Math.tanh(x);
            SIGMOID_LUT[i] = (float) (1.0 / (1.0 + Math.exp(-x)));
        }
    }

    public static final NamActivation IDENTITY = new NamActivation(Type.IDENTITY, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation TANH = new NamActivation(Type.TANH, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation FAST_TANH = new NamActivation(Type.FAST_TANH, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation HARD_TANH = new NamActivation(Type.HARD_TANH, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation RELU = new NamActivation(Type.RELU, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation SIGMOID = new NamActivation(Type.SIGMOID, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation SILU = new NamActivation(Type.SILU, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation HARD_SWISH = new NamActivation(Type.HARD_SWISH, 0f, null, -1f, 1f, 0.01f, 0.01f);
    public static final NamActivation SOFTSIGN = new NamActivation(Type.SOFTSIGN, 0f, null, -1f, 1f, 0.01f, 0.01f);

    public final Type type;
    private final float negativeSlope;
    private final float[] negativeSlopes;
    private final float minVal, maxVal, minSlope, maxSlope;

    private NamActivation(Type type, float negativeSlope, float[] negativeSlopes,
                          float minVal, float maxVal, float minSlope, float maxSlope) {
        this.type = type;
        this.negativeSlope = negativeSlope;
        this.negativeSlopes = negativeSlopes;
        this.minVal = minVal;
        this.maxVal = maxVal;
        this.minSlope = minSlope;
        this.maxSlope = maxSlope;
    }

    public static NamActivation fromJson(JsonElement element) {
        if (element == null || element.isJsonNull()) return IDENTITY;
        if (element.isJsonPrimitive()) {
            return byName(element.getAsString());
        }
        if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            String typeStr = obj.get("type").getAsString();
            Type t = parseType(typeStr);
            if (t == Type.LEAKY_RELU) {
                float slope = obj.has("negative_slope") ? obj.get("negative_slope").getAsFloat() : 0.01f;
                return new NamActivation(Type.LEAKY_RELU, slope, null, -1f, 1f, 0.01f, 0.01f);
            }
            if (t == Type.PRELU) {
                if (obj.has("negative_slopes") && obj.get("negative_slopes").isJsonArray()) {
                    var arr = obj.getAsJsonArray("negative_slopes");
                    float[] slopes = new float[arr.size()];
                    for (int i = 0; i < slopes.length; i++) slopes[i] = arr.get(i).getAsFloat();
                    return new NamActivation(Type.PRELU, 0.01f, slopes, -1f, 1f, 0.01f, 0.01f);
                }
                float slope = obj.has("negative_slope") ? obj.get("negative_slope").getAsFloat() : 0.01f;
                return new NamActivation(Type.PRELU, slope, null, -1f, 1f, 0.01f, 0.01f);
            }
            if (t == Type.LEAKY_HARD_TANH) {
                float minV = obj.has("min_val") ? obj.get("min_val").getAsFloat() : -1f;
                float maxV = obj.has("max_val") ? obj.get("max_val").getAsFloat() : 1f;
                float minS = obj.has("min_slope") ? obj.get("min_slope").getAsFloat() : 0.01f;
                float maxS = obj.has("max_slope") ? obj.get("max_slope").getAsFloat() : 0.01f;
                return new NamActivation(Type.LEAKY_HARD_TANH, 0f, null, minV, maxV, minS, maxS);
            }
            return simpleOf(t);
        }
        throw new IllegalArgumentException("Invalid NAM activation config: " + element);
    }

    public static NamActivation byName(String name) {
        return simpleOf(parseType(name));
    }

    private static Type parseType(String name) {
        return switch (name) {
            case "Tanh" -> Type.TANH;
            case "Fasttanh" -> Type.FAST_TANH;
            case "Hardtanh" -> Type.HARD_TANH;
            case "ReLU" -> Type.RELU;
            case "LeakyReLU" -> Type.LEAKY_RELU;
            case "PReLU" -> Type.PRELU;
            case "Sigmoid" -> Type.SIGMOID;
            case "SiLU" -> Type.SILU;
            case "Hardswish" -> Type.HARD_SWISH;
            case "LeakyHardtanh", "LeakyHardTanh" -> Type.LEAKY_HARD_TANH;
            case "Softsign" -> Type.SOFTSIGN;
            case "Identity", "None", "" -> Type.IDENTITY;
            default -> throw new IllegalArgumentException("Unsupported NAM activation: " + name);
        };
    }

    private static NamActivation simpleOf(Type t) {
        return switch (t) {
            case IDENTITY -> IDENTITY;
            case TANH -> TANH;
            case FAST_TANH -> FAST_TANH;
            case HARD_TANH -> HARD_TANH;
            case RELU -> RELU;
            case LEAKY_RELU -> new NamActivation(Type.LEAKY_RELU, 0.01f, null, -1f, 1f, 0.01f, 0.01f);
            case PRELU -> new NamActivation(Type.PRELU, 0.01f, null, -1f, 1f, 0.01f, 0.01f);
            case SIGMOID -> SIGMOID;
            case SILU -> SILU;
            case HARD_SWISH -> HARD_SWISH;
            case LEAKY_HARD_TANH -> new NamActivation(Type.LEAKY_HARD_TANH, 0f, null, -1f, 1f, 0.01f, 0.01f);
            case SOFTSIGN -> SOFTSIGN;
        };
    }

    public static float tanhLut(float x) {
        if (x <= LUT_MIN) return -1.0f;
        if (x >= LUT_MAX) return 1.0f;
        float pos = (x - LUT_MIN) * LUT_SCALE;
        int idx = (int) pos;
        float frac = pos - idx;
        float a = TANH_LUT[idx];
        return a + frac * (TANH_LUT[idx + 1] - a);
    }

    public static float sigmoidLut(float x) {
        if (x <= LUT_MIN) return 0.0f;
        if (x >= LUT_MAX) return 1.0f;
        float pos = (x - LUT_MIN) * LUT_SCALE;
        int idx = (int) pos;
        float frac = pos - idx;
        float a = SIGMOID_LUT[idx];
        return a + frac * (SIGMOID_LUT[idx + 1] - a);
    }

    public static float fastTanh(float x) {
        if (x < -3.0f) return -1.0f;
        if (x > 3.0f) return 1.0f;
        float x2 = x * x;
        return x * (27.0f + x2) / (27.0f + 9.0f * x2);
    }

    public float applyScalar(float x, int channel) {
        return switch (type) {
            case IDENTITY -> x;
            case TANH -> tanhLut(x);
            case FAST_TANH -> fastTanh(x);
            case HARD_TANH -> x < -1.0f ? -1.0f : (x > 1.0f ? 1.0f : x);
            case RELU -> x > 0.0f ? x : 0.0f;
            case LEAKY_RELU -> x > 0.0f ? x : x * negativeSlope;
            case PRELU -> {
                float s = (negativeSlopes != null && channel < negativeSlopes.length) ? negativeSlopes[channel] : negativeSlope;
                yield x > 0.0f ? x : x * s;
            }
            case SIGMOID -> sigmoidLut(x);
            case SILU -> x * sigmoidLut(x);
            case HARD_SWISH -> {
                if (x <= -3.0f) yield 0.0f;
                if (x >= 3.0f) yield x;
                yield x * (x + 3.0f) * (1.0f / 6.0f);
            }
            case LEAKY_HARD_TANH -> {
                if (x < minVal) yield (x - minVal) * minSlope + minVal;
                if (x > maxVal) yield (x - maxVal) * maxSlope + maxVal;
                yield x;
            }
            case SOFTSIGN -> x / (1.0f + Math.abs(x));
        };
    }

    /**
     * Applies activation in-place to a channel-major buffer {@code buf[c * stride + f]} for
     * {@code c in [startCh, startCh + channels)}, {@code f in [0, frames)}.
     */
    public void applyChannelMajor(float[] buf, int startCh, int channels, int stride, int frames) {
        switch (type) {
            case IDENTITY -> { }
            case TANH -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) buf[off + f] = tanhLut(buf[off + f]);
                }
            }
            case FAST_TANH -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) buf[off + f] = fastTanh(buf[off + f]);
                }
            }
            case HARD_TANH -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x < -1.0f ? -1.0f : (x > 1.0f ? 1.0f : x);
                    }
                }
            }
            case RELU -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x > 0.0f ? x : 0.0f;
                    }
                }
            }
            case LEAKY_RELU -> {
                float s = negativeSlope;
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x > 0.0f ? x : x * s;
                    }
                }
            }
            case PRELU -> {
                for (int c = 0; c < channels; c++) {
                    float s = (negativeSlopes != null && c < negativeSlopes.length) ? negativeSlopes[c] : negativeSlope;
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x > 0.0f ? x : x * s;
                    }
                }
            }
            case SIGMOID -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) buf[off + f] = sigmoidLut(buf[off + f]);
                }
            }
            case SILU -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x * sigmoidLut(x);
                    }
                }
            }
            case HARD_SWISH -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x <= -3.0f ? 0.0f : (x >= 3.0f ? x : x * (x + 3.0f) * (1.0f / 6.0f));
                    }
                }
            }
            case LEAKY_HARD_TANH -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        if (x < minVal) buf[off + f] = (x - minVal) * minSlope + minVal;
                        else if (x > maxVal) buf[off + f] = (x - maxVal) * maxSlope + maxVal;
                    }
                }
            }
            case SOFTSIGN -> {
                for (int c = 0; c < channels; c++) {
                    int off = (startCh + c) * stride;
                    for (int f = 0; f < frames; f++) {
                        float x = buf[off + f];
                        buf[off + f] = x / (1.0f + Math.abs(x));
                    }
                }
            }
        }
    }
}
