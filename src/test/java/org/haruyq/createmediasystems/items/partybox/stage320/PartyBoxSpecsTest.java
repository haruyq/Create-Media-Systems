package org.haruyq.createmediasystems.items.partybox.stage320;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
class PartyBoxSpecsTest {
    @Test void trolleyIsSlowerNearTheHandleAndHasATopSpeed(){
        assertEquals(0,PartyBoxSpecs.desiredSpeed(.01));assertTrue(PartyBoxSpecs.desiredSpeed(.2)<PartyBoxSpecs.desiredSpeed(2));
        assertEquals(PartyBoxSpecs.desiredSpeed(100),PartyBoxSpecs.desiredSpeed(1000));
    }
}
