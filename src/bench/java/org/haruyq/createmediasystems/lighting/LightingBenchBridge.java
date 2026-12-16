package org.haruyq.createmediasystems.lighting;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;

/**
 * Package-private bridge to inspect LightingIllumination and LightingOcclusion
 * settlement and mesh counts across Baseline, Phase 1, Phase 2, and Phase 3.
 */
public final class LightingBenchBridge {
    private LightingBenchBridge() {}

    public record Stats(boolean occlusionReady, int activeBeams, int gpuBeams, int settledBeams, int totalFaces) {}

    @SuppressWarnings("unchecked")
    public static Stats inspect() {
        boolean occlusionReady = false;
        try {
            Field originField = LightingOcclusion.class.getDeclaredField("origin");
            Field buildingField = LightingOcclusion.class.getDeclaredField("building");
            originField.setAccessible(true);
            buildingField.setAccessible(true);
            occlusionReady = originField.get(null) != null && buildingField.get(null) == null;
        } catch (ReflectiveOperationException ignored) {}

        int active = 0;
        int gpu = 0;
        int settled = 0;
        int faces = 0;
        try {
            Field beamsField = LightingIllumination.class.getDeclaredField("BEAMS");
            beamsField.setAccessible(true);
            Map<StageLightBlock.Entity, Object> beams = (Map<StageLightBlock.Entity, Object>) beamsField.get(null);
            for (Object beam : beams.values()) {
                active++;
                Field gpuField = beam.getClass().getDeclaredField("gpu");
                Field meshedField = beam.getClass().getDeclaredField("meshed");
                Field scanningField = beam.getClass().getDeclaredField("scanning");
                Field facesField = beam.getClass().getDeclaredField("faces");
                gpuField.setAccessible(true);
                meshedField.setAccessible(true);
                scanningField.setAccessible(true);
                facesField.setAccessible(true);
                if (gpuField.getBoolean(beam)) gpu++;
                if (meshedField.getBoolean(beam) && scanningField.get(null == beam ? null : beam) == null) settled++;
                List<?> list = (List<?>) facesField.get(beam);
                if (list != null) faces += list.size();
            }
        } catch (ReflectiveOperationException ignored) {}
        return new Stats(occlusionReady, active, gpu, settled, faces);
    }
}
