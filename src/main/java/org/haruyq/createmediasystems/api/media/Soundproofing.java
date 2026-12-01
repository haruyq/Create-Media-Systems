package org.haruyq.createmediasystems.api.media;

import org.jetbrains.annotations.ApiStatus;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/**
 * How much of CMS's sound gets through soundproofing: acoustic panels, soundproof doors (the soundproof block tag)
 * and full blocks with an insulation sheet in them, each layer on the line letting a quarter through. Either side, a
 * client's as its chunks were last sent.
 */
@ApiStatus.Experimental
public final class Soundproofing {
    private Soundproofing() {
    }

    /**
     * The part (0 to 1) of a sound made at {@code from} that is heard at {@code to}, both in the world. A sheet in the
     * block the sound starts in doesn't count, so a speaker set into a sheeted wall is heard.
     */
    public static double transmission(Level level, Vec3 from, Vec3 to) {
        return org.haruyq.createmediasystems.blocks.soundproof.Soundproofing.transmission(level,
                pos -> sheeted(level, pos), from, to);
    }

    /** Whether the block at {@code pos} has an insulation sheet in it. */
    public static boolean sheeted(Level level, BlockPos pos) {
        return org.haruyq.createmediasystems.blocks.soundproof.Soundproofing.sheeted(level, pos);
    }
}
