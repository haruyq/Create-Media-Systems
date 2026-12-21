package org.haruyq.createmediasystems.amp.nam;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads standard Neural Amp Modeler {@code .nam} JSON files (versions {@code 0.5.x}–{@code 0.6.x},
 * architectures {@code WaveNet}, {@code LSTM}, {@code ConvNet}, {@code Linear}).
 */
public final class NamLoader {
    private NamLoader() {
    }

    public static NamModel load(Path path) throws IOException {
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return parse(reader);
        }
    }

    public static NamModel load(InputStream stream) throws IOException {
        try (Reader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            return parse(reader);
        }
    }

    public static NamModel parse(String json) {
        JsonElement root = JsonParser.parseString(json);
        if (!root.isJsonObject()) {
            throw new IllegalArgumentException("NAM file root must be a JSON object");
        }
        return parseJsonObject(root.getAsJsonObject());
    }

    public static NamModel parse(Reader reader) {
        JsonElement root = JsonParser.parseReader(reader);
        if (!root.isJsonObject()) {
            throw new IllegalArgumentException("NAM file root must be a JSON object");
        }
        return parseJsonObject(root.getAsJsonObject());
    }

    static NamModel parseJsonObject(JsonObject root) {
        String version = root.has("version") && !root.get("version").isJsonNull()
                ? root.get("version").getAsString() : "0.5.4";
        verifyVersion(version);

        String architecture = root.get("architecture").getAsString();
        JsonObject config = root.getAsJsonObject("config");
        JsonArray weightsJson = root.getAsJsonArray("weights");
        float[] weights = new float[weightsJson.size()];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = weightsJson.get(i).getAsFloat();
        }

        double sampleRate = NamModel.Metadata.UNKNOWN_SAMPLE_RATE;
        if (root.has("sample_rate") && !root.get("sample_rate").isJsonNull()) {
            sampleRate = root.get("sample_rate").getAsDouble();
        }

        boolean hasLoudness = false;
        double loudness = 0.0;
        boolean hasInputLevel = false;
        double inputLevel = 0.0;
        boolean hasOutputLevel = false;
        double outputLevel = 0.0;
        if (root.has("metadata") && root.get("metadata").isJsonObject()) {
            JsonObject meta = root.getAsJsonObject("metadata");
            if (meta.has("loudness") && meta.get("loudness").isJsonPrimitive() && meta.get("loudness").getAsJsonPrimitive().isNumber()) {
                hasLoudness = true;
                loudness = meta.get("loudness").getAsDouble();
            }
            if (meta.has("input_level_dbu") && meta.get("input_level_dbu").isJsonPrimitive() && meta.get("input_level_dbu").getAsJsonPrimitive().isNumber()) {
                hasInputLevel = true;
                inputLevel = meta.get("input_level_dbu").getAsDouble();
            }
            if (meta.has("output_level_dbu") && meta.get("output_level_dbu").isJsonPrimitive() && meta.get("output_level_dbu").getAsJsonPrimitive().isNumber()) {
                hasOutputLevel = true;
                outputLevel = meta.get("output_level_dbu").getAsDouble();
            }
        }

        NamModel.Metadata metadata = new NamModel.Metadata(
                architecture, version, sampleRate,
                hasLoudness, loudness, hasInputLevel, inputLevel, hasOutputLevel, outputLevel);

        return switch (architecture) {
            case "WaveNet" -> new NamWaveNet(metadata, config, weights);
            case "LSTM" -> new NamLstm(metadata, config, weights);
            case "ConvNet" -> new NamConvNet(metadata, config, weights);
            case "Linear" -> new NamLinear(metadata, config, weights);
            default -> throw new IllegalArgumentException("Unsupported NAM architecture: " + architecture);
        };
    }

    private static void verifyVersion(String version) {
        String[] parts = version.split("\\.");
        if (parts.length < 2) {
            throw new IllegalArgumentException("Invalid NAM version string: " + version);
        }
        int major = Integer.parseInt(parts[0]);
        int minor = Integer.parseInt(parts[1]);
        if (major != 0 || (minor != 5 && minor != 6)) {
            throw new IllegalArgumentException("Unsupported NAM model version: " + version + " (expected 0.5.x or 0.6.x)");
        }
    }
}
