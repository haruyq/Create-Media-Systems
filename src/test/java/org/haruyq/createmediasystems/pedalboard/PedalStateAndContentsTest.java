package org.haruyq.createmediasystems.pedalboard;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import io.netty.buffer.Unpooled;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.Waypoint;
import org.junit.jupiter.api.Test;

final class PedalStateAndContentsTest {
    @Test
    void allBuiltInPedalsHaveValidSpecsAndRoundTripState() {
        assertTrue(PedalRegistry.all().size() >= 11);
        for (PedalSpec spec : PedalRegistry.all()) {
            PedalState def = spec.defaultState();
            assertEquals(spec.controls.size(), def.count());
            PedalState modified = def.toggle();
            for (int i = 0; i < spec.controls.size(); i++) {
                modified = modified.withValue(i, (i * 23 + 17) % 101);
            }
            CompoundTag saved = modified.save();
            PedalState loaded = PedalState.load(saved, spec.id);
            assertEquals(modified, loaded, "PedalState NBT round-trip failed for " + spec.id);
        }
    }

    @Test
    void fullBoardContentsWithDiagonalPedalsUnderMountAndWaypointsRoundTripsNbt() {
        var mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID).defaultState().withValue(5, 92);
        var wah = PedalRegistry.get(PedalRegistry.WAH_ID).defaultState().withValue(0, 81).withEnabled(false);
        var psu = PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID).defaultState();

        var contents = new PedalboardContents(
                BoardSize.Finish.WOOD_WALNUT,
                List.of(
                        new MountedPedal(1, 20.25f, 9.5f, 15f, MountLayer.TOP, -1, mt2),
                        new MountedPedal(2, 11.75f, 9.5f, 345f, MountLayer.TOP, -1, wah),
                        new MountedPedal(3, 16.0f, 4.0f, 0f, MountLayer.UNDER, -1, psu)),
                List.of(
                        new BoardCable(1, CableKind.PATCH, CableColor.TWEED, 1, "out", 2, "in",
                                List.of(new Waypoint(16.0f, 7.0f, true), new Waypoint(14.0f, 9.5f, false))),
                        new BoardCable(2, CableKind.DC, CableColor.BLACK, 3, "dc_1", 1, "dc", List.of())));

        PedalboardContents restored = PedalboardContents.load(contents.save());
        assertEquals(contents, restored);
    }

    @Test
    void jackCompatibilityEnforcesAudioVsDcAndDirection() {
        assertTrue(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
        assertTrue(PedalSpec.JackKind.AUDIO_IN.compatibleWith(PedalSpec.JackKind.AUDIO_OUT));
        assertTrue(PedalSpec.JackKind.DC_OUT.compatibleWith(PedalSpec.JackKind.DC_IN));
        assertFalse(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_OUT));
        assertFalse(PedalSpec.JackKind.AUDIO_IN.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
        assertFalse(PedalSpec.JackKind.AUDIO_OUT.compatibleWith(PedalSpec.JackKind.DC_IN));
        assertFalse(PedalSpec.JackKind.DC_OUT.compatibleWith(PedalSpec.JackKind.AUDIO_IN));
    }

    @Test
    void customRecipeSerializersEncodeAndDecodeOverNetworkWithoutIdentityError() {
        var cableSerializer = new CableColorRecipe.Serializer();
        CableColorRecipe decodedCable = cableSerializer.codec().codec()
                .parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), null, null);
        cableSerializer.streamCodec().encode(buf, decodedCable);
        assertNotNull(cableSerializer.streamCodec().decode(buf));

        var boardSerializer = new BoardFinishRecipe.Serializer();
        BoardFinishRecipe decodedBoard = boardSerializer.codec().codec()
                .parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow();
        boardSerializer.streamCodec().encode(buf, decodedBoard);
        assertNotNull(boardSerializer.streamCodec().decode(buf));
    }
}
