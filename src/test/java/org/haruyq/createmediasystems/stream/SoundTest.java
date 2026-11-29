package org.haruyq.createmediasystems.stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.Unpooled;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

class SoundTest {
    private static final Vec3 MOUTH = new Vec3(1, 0.5, 0.5);

    @Test
    void directionalSoundIsLoudestInFrontQuietestBehind() {
        Streams.Sound speaker = new Streams.Sound(MOUTH, Optional.of(Streams.Sound.toward(Direction.EAST)), Streams.Channel.MIX, BlockPos.ZERO);
        double front = speaker.directivity(MOUTH.add(10, 0, 0));
        double side = speaker.directivity(MOUTH.add(0, 0, 10));
        double behind = speaker.directivity(MOUTH.add(-10, 0, 0));
        assertEquals(1, front, 1e-9);
        assertTrue(front > side && side > behind && behind > 0, "fades from the front round to the back");
    }

    @Test
    void anAimThatIsNoBlockSideIsSentAsItIs() {
        Streams.Sound slope = new Streams.Sound(MOUTH, Optional.of(new Vec3(1, -1, 0).normalize()), Streams.Channel.LEFT, BlockPos.ZERO);
        assertEquals(1, slope.directivity(MOUTH.add(5, -5, 0)), 1e-9);
        ByteBuf wire = Unpooled.buffer();
        Streams.Sound.CODEC.encode(wire, slope);
        assertEquals(slope, Streams.Sound.CODEC.decode(wire));
    }

    @Test
    void soundWithoutFacingIsHeardAlikeAllRound() {
        Streams.Sound jukebox = new Streams.Sound(MOUTH, Optional.empty(), Streams.Channel.MIX, BlockPos.ZERO);
        assertEquals(1, jukebox.directivity(MOUTH.add(-10, 0, 0)), 1e-9);
    }
}
