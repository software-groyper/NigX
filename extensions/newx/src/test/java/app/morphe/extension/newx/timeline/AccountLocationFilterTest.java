package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Set;

import org.junit.Test;

public final class AccountLocationFilterTest {
    @Test
    public void normalizesCountryNamesCodesAndRegionLabels() {
        assertEquals("US", AccountLocationFilter.locationCode(" United States "));
        assertEquals("GB", AccountLocationFilter.locationCode("uk"));
        assertEquals("BR", AccountLocationFilter.locationCode("br"));
        assertEquals("034", AccountLocationFilter.locationCode("South Asia"));
        assertNull(AccountLocationFilter.locationCode("@someaccount"));
        assertNull(AccountLocationFilter.locationCode("Earth"));
    }

    @Test
    public void missingAndUnmatchedLocationsStayVisible() {
        assertFalse(AccountLocationFilter.matchesLocation(null, Set.of("BR", "034")));
        assertFalse(AccountLocationFilter.matchesLocation("US", Set.of("BR")));
        assertFalse(AccountLocationFilter.matchesLocation("034", Set.of("IN")));
        assertTrue(AccountLocationFilter.matchesLocation("BR", Set.of("BR")));
        assertTrue(AccountLocationFilter.matchesLocation("034", Set.of("034")));
        assertTrue(AccountLocationFilter.matchesLocation("IN", Set.of("034")));
        assertFalse(AccountLocationFilter.matchesLocation("GB", Set.of("034")));
    }
}
