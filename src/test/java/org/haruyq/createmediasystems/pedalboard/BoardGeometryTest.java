package org.haruyq.createmediasystems.pedalboard;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.BoardCable;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.CableKind;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountLayer;
import org.haruyq.createmediasystems.pedalboard.PedalboardContents.MountedPedal;
import org.junit.jupiter.api.Test;

final class BoardGeometryTest {
    @Test
    void rotatedObbDetectsDiagonalCollisionsAndAllowsCloseNonOverlappingFits() {
        PedalSpec mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID);
        assertNotNull(mt2);
        List<MountedPedal> placed = List.of(
                new MountedPedal(1, 10.0f, 8.0f, 30f, MountLayer.TOP, -1, mt2.defaultState()));

        // Overlapping diagonal candidate must be rejected
        var hit = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                placed, List.of(), mt2, 12.0f, 8.5f, 30f, false);
        assertEquals(BoardGeometry.PlacementStatus.OVERLAPS_PEDAL, hit.status());

        // Properly spaced parallel diagonal candidate at 30° succeeds!
        var ok = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                placed, List.of(), mt2, 15.5f, 8.0f, 30f, false);
        assertTrue(ok.valid(), "Non-overlapping diagonal placement should succeed, got " + ok.status());
    }

    @Test
    void jackPlugClearanceBlocksTooTightSideBySidePlacement() {
        PedalSpec mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID);
        PedalSpec chorus = PedalRegistry.get(PedalRegistry.CHORUS_ID);
        assertNotNull(mt2);
        assertNotNull(chorus);

        // Place MT-2 and Chorus tightly side-by-side (gap < 0.25px): OBBs don't overlap, but side jacks have no room for plugs!
        MountedPedal a = new MountedPedal(1, 10.0f, 8.0f, 0f, MountLayer.TOP, -1, mt2.defaultState());
        MountedPedal bTight = new MountedPedal(2, 14.0f, 8.0f, 0f, MountLayer.TOP, -1, chorus.defaultState());
        assertFalse(BoardGeometry.hasJackClearance(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                List.of(a, bTight), a, mt2.jack("in")), "Side plug should collide with tightly adjacent pedal");

        // Spacing them ~1.5px apart leaves room for realistic L-plugs!
        MountedPedal bSpaced = new MountedPedal(2, 15.5f, 8.0f, 0f, MountLayer.TOP, -1, chorus.defaultState());
        assertTrue(BoardGeometry.hasJackClearance(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                List.of(a, bSpaced), a, mt2.jack("in")), "Spaced pedals should have plug clearance");
    }

    @Test
    void powerSupplyMountsUnderSlattedBoardRearAndFailsOnFlatCaseOrShallowFront() {
        PedalSpec psu = PedalRegistry.get(PedalRegistry.POWER_SUPPLY_ID);
        assertNotNull(psu);

        // Slatted board rear half has plenty of height underneath -> OK!
        var underOk = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                List.of(), List.of(), psu, 16.0f, 4.0f, 0f, true);
        assertTrue(underOk.valid());
        assertEquals(MountLayer.UNDER, underOk.resolvedLayer());

        // Front edge of slatted board is too low -> NO_UNDER_CLEARANCE!
        var tooLow = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                List.of(), List.of(), psu, 16.0f, 13.0f, 0f, true);
        assertEquals(BoardGeometry.PlacementStatus.NO_UNDER_CLEARANCE, tooLow.status());

        // Flat hardcase cannot under-mount -> NEEDS_SLATTED_BOARD!
        var flatCase = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.CASE_BLACK,
                List.of(), List.of(), psu, 16.0f, 4.0f, 0f, true);
        assertEquals(BoardGeometry.PlacementStatus.NEEDS_SLATTED_BOARD, flatCase.status());

        // Small (5-out) & Large (12-out) OBJ power supplies also under-mount cleanly at slatted board rear!
        PedalSpec smallPsu = PedalRegistry.get(PedalRegistry.POWER_SUPPLY_SMALL_ID);
        PedalSpec largePsu = PedalRegistry.get(PedalRegistry.POWER_SUPPLY_LARGE_ID);
        assertNotNull(smallPsu);
        assertNotNull(largePsu);
        assertEquals(5, smallPsu.jacks.size());
        assertEquals(8, psu.jacks.size());
        assertEquals(12, largePsu.jacks.size());
        assertTrue(BoardGeometry.validatePlacement(BoardSize.SMALL, BoardSize.Finish.SLATTED_BLACK,
                List.of(), List.of(), smallPsu, 8.0f, 4.0f, 0f, true).valid());
        assertTrue(BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                List.of(), List.of(), largePsu, 16.0f, 3.5f, 0f, true).valid());
    }

    @Test
    void riserElevatesPedalPlacedOnTop() {
        PedalSpec riser = PedalRegistry.get(PedalRegistry.RISER_ID);
        PedalSpec mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID);
        assertNotNull(riser);
        assertNotNull(mt2);
        List<MountedPedal> placed = List.of(
                new MountedPedal(1, 10.0f, 6.0f, 0f, MountLayer.TOP, -1, riser.defaultState()));

        var onRiser = BoardGeometry.validatePlacement(BoardSize.MEDIUM, BoardSize.Finish.SLATTED_BLACK,
                placed, List.of(), mt2, 10.0f, 6.0f, 0f, false);
        assertTrue(onRiser.valid());
        assertEquals(MountLayer.ON_RISER, onRiser.resolvedLayer());
        assertEquals(1, onRiser.riserUnitId());
    }

    @Test
    void worldBoardAndTiltedMountedCoordinateTransformsRoundTripAccurately() {
        PedalSpec mt2 = PedalRegistry.get(PedalRegistry.METAL_ZONE_ID);
        assertNotNull(mt2);
        MountedPedal unit = new MountedPedal(1, 14.25f, 7.5f, 35f, MountLayer.TOP, -1, mt2.defaultState());
        Vec3 localKnob = new Vec3(11.09, 6.2, 2.91);

        for (BoardSize size : BoardSize.values()) {
            for (Direction facing : Direction.Plane.HORIZONTAL) {
                BlockPos root = new BlockPos(12, 65, -8);
                Vec3 boardPt = BoardGeometry.pedalLocalToBoard(size, BoardSize.Finish.SLATTED_BLACK, List.of(unit), unit, localKnob);
                Vec3 worldPt = BoardGeometry.boardToWorld(root, facing, size, (float) boardPt.x, (float) boardPt.y, (float) boardPt.z);
                Vec3 backBoard = BoardGeometry.worldToBoard(root, facing, size, worldPt);
                Vec3 backLocal = BoardGeometry.boardToPedalLocal(size, BoardSize.Finish.SLATTED_BLACK, List.of(unit), unit, backBoard);
                assertEquals(localKnob.x, backLocal.x, 1e-3);
                assertEquals(localKnob.y, backLocal.y, 1e-3);
                assertEquals(localKnob.z, backLocal.z, 1e-3);
            }
        }
    }
}
