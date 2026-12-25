package org.haruyq.mediasystems.api.audio.client;

import org.haruyq.mediasystems.platform.MsMath;

import java.util.Objects;

import org.haruyq.mediasystems.audio.AcousticMaterialRegistry;
import org.jetbrains.annotations.ApiStatus;

import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 3-band acoustic properties (absorption, transmission loss, and scattering) for blocks used by CMS's
 * spatial acoustics engine. External mods can register custom architectural materials such as acoustic panels,
 * heavy curtains, soundproof glass, or metal doors.
 */
@ApiStatus.Experimental
public final class AcousticMaterials {
    private AcousticMaterials() {
    }

    /**
     * Per-material 3-band acoustic coefficients (Low ~250 Hz, Mid ~1 kHz, High ~4 kHz).
     *
     * @param absorbLow           low-frequency reflection absorption (0..1)
     * @param absorbMid           mid-frequency reflection absorption (0..1)
     * @param absorbHigh          high-frequency reflection absorption (0..1)
     * @param transmissionDbLow   one-block low-frequency transmission loss in dB (0..60)
     * @param transmissionDbMid   one-block mid-frequency transmission loss in dB (0..60)
     * @param transmissionDbHigh  one-block high-frequency transmission loss in dB (0..60)
     * @param scattering          diffuse surface scattering ratio (0..1)
     */
    public record Material(
            float absorbLow,
            float absorbMid,
            float absorbHigh,
            float transmissionDbLow,
            float transmissionDbMid,
            float transmissionDbHigh,
            float scattering
    ) {
        public Material {
            absorbLow = MsMath.clamp(absorbLow, 0.01f, 0.99f);
            absorbMid = MsMath.clamp(absorbMid, 0.01f, 0.99f);
            absorbHigh = MsMath.clamp(absorbHigh, 0.01f, 0.99f);
            transmissionDbLow = MsMath.clamp(transmissionDbLow, 0f, 60f);
            transmissionDbMid = MsMath.clamp(transmissionDbMid, 0f, 60f);
            transmissionDbHigh = MsMath.clamp(transmissionDbHigh, 0f, 60f);
            scattering = MsMath.clamp(scattering, 0f, 1f);
        }

        public static final Material STONE = new Material(0.03f, 0.04f, 0.06f, 16f, 24f, 34f, 0.25f);
        public static final Material CONCRETE = new Material(0.02f, 0.03f, 0.05f, 18f, 26f, 36f, 0.20f);
        public static final Material METAL = new Material(0.04f, 0.05f, 0.06f, 16f, 24f, 32f, 0.15f);
        public static final Material GLASS = new Material(0.14f, 0.06f, 0.04f, 10f, 17f, 26f, 0.10f);
        public static final Material WOOD = new Material(0.14f, 0.18f, 0.24f, 9f, 15f, 24f, 0.35f);
        public static final Material WOOL = new Material(0.16f, 0.48f, 0.76f, 7f, 14f, 24f, 0.65f);
        public static final Material FOLIAGE = new Material(0.12f, 0.35f, 0.62f, 2.5f, 6f, 13f, 0.85f);
        public static final Material SOIL = new Material(0.20f, 0.42f, 0.66f, 14f, 22f, 32f, 0.60f);
        public static final Material WATER = new Material(0.02f, 0.02f, 0.03f, 8f, 14f, 22f, 0.12f);
        public static final Material SOUNDPROOF = new Material(0.42f, 0.80f, 0.94f, 12f, 19f, 28f, 0.80f);
        public static final Material DEFAULT = new Material(0.08f, 0.12f, 0.16f, 10f, 16f, 24f, 0.35f);
    }

    /** Registers custom acoustic properties for a specific block. */
    public static void register(Block block, Material material) {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(material, "material");
        AcousticMaterialRegistry.register(block, material);
    }

    /** Registers custom acoustic properties for all blocks matching {@code tag}. */
    public static void register(TagKey<Block> tag, Material material) {
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(material, "material");
        AcousticMaterialRegistry.register(tag, material);
    }

    /** Resolves the effective 3-band acoustic material for {@code state}. */
    public static Material of(BlockState state) {
        Objects.requireNonNull(state, "state");
        return AcousticMaterialRegistry.of(state);
    }
}
