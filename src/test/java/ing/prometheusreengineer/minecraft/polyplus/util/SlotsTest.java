package ing.prometheusreengineer.minecraft.polyplus.util;

import org.junit.jupiter.api.Test;
import org.polyfrost.polyplus.client.network.http.responses.BodySlot;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SlotsTest {
    @Test
    void slotsRoundTripByConstantName() {
        Map<BodySlot, Integer> slots = new LinkedHashMap<>();
        slots.put(BodySlot.Hat, 12);
        slots.put(BodySlot.LeftHand, 30);
        Map<String, Integer> names = Slots.names(slots);
        assertEquals("{Hat=12, LeftHand=30}", names.toString());
        assertEquals(slots, Slots.slots(names));
    }

    @Test
    void unknownAndRemovedSlotsAreLeftOut() {
        Map<BodySlot, Integer> slots = new LinkedHashMap<>();
        slots.put(BodySlot.Unknown, 1);
        assertTrue(Slots.names(slots).isEmpty());

        Map<String, Integer> names = new LinkedHashMap<>();
        names.put("Unknown", 1);
        names.put("Jetpack", 2); // a slot this PolyPlus build doesn't have
        names.put("Cape", null);
        assertTrue(Slots.slots(names).isEmpty());
    }

    @Test
    void anEmptiedSlotStaysAChange() {
        Map<BodySlot, Integer> partial = new LinkedHashMap<>();
        partial.put(BodySlot.Cape, null);
        Map<String, Integer> names = Slots.names(partial);
        assertTrue(names.containsKey("Cape"));
        assertNull(names.get("Cape"));
    }
}
