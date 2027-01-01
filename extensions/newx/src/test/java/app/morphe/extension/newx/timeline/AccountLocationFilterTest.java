package app.morphe.extension.newx.timeline;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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

    @Test
    public void savesAndReloadsValidCacheEntriesOnly() throws Exception {
        File dir = Files.createTempDirectory("location-cache-test").toFile();
        File file = new File(dir, "nigx_account_locations.cache");
        long now = 1_000_000L;
        try {
            AccountLocationFilter.clearCacheForTest();
            AccountLocationFilter.putCacheForTest("12345", "US", now + 60_000L);
            AccountLocationFilter.putCacheForTest("67890", "034", now + 60_000L);
            AccountLocationFilter.putCacheForTest("11111", null, now + 60_000L);
            AccountLocationFilter.putCacheForTest("22222", "BR", now - 1L);

            AccountLocationFilter.saveCacheToFile(file, now);

            AccountLocationFilter.clearCacheForTest();
            AccountLocationFilter.loadCacheFromFile(file, now);

            assertEquals("US", AccountLocationFilter.cachedCodeForTest("12345", now));
            assertEquals("034", AccountLocationFilter.cachedCodeForTest("67890", now));
            assertNull(AccountLocationFilter.cachedCodeForTest("11111", now));
            assertNull(AccountLocationFilter.cachedCodeForTest("22222", now));
        } finally {
            AccountLocationFilter.clearCacheForTest();
            file.delete();
            dir.delete();
        }
    }

    @Test
    public void ignoresMalformedAndExpiredLinesWhenLoadingCache() throws Exception {
        File dir = Files.createTempDirectory("location-cache-malformed").toFile();
        File file = new File(dir, "nigx_account_locations.cache");
        long now = 1_000_000L;
        try {
            Files.writeString(
                    file.toPath(),
                    "badline\n"
                            + "abc\tUS\t" + (now + 60_000L) + "\n"
                            + "123\tINVALID\t" + (now + 60_000L) + "\n"
                            + "456\tJP\tnotanumber\n"
                            + "789\tDE\t" + (now - 1L) + "\n"
                            + "999\tGB\t" + (now + 60_000L) + "\n",
                    StandardCharsets.UTF_8
            );
            AccountLocationFilter.clearCacheForTest();
            AccountLocationFilter.loadCacheFromFile(file, now);

            assertNull(AccountLocationFilter.cachedCodeForTest("123", now));
            assertNull(AccountLocationFilter.cachedCodeForTest("456", now));
            assertNull(AccountLocationFilter.cachedCodeForTest("789", now));
            assertEquals("GB", AccountLocationFilter.cachedCodeForTest("999", now));
        } finally {
            AccountLocationFilter.clearCacheForTest();
            file.delete();
            dir.delete();
        }
    }

    @Test
    public void parsesValidCloudLookupResponseAndSkipsInvalidEntries() {
        Map<String, String> parsed = AccountLocationFilter.parseLookupResponse(
                "{\"locations\":{\"44196397\":\"US\",\"12345\":\"034\",\"bad\":\"US\",\"67890\":\"INVALID\",\"111\":123},\"extra\":true}"
        );
        assertEquals("US", parsed.get("44196397"));
        assertEquals("034", parsed.get("12345"));
        assertNull(parsed.get("bad"));
        assertNull(parsed.get("67890"));
        assertNull(parsed.get("111"));
        assertEquals(2, parsed.size());
        assertTrue(AccountLocationFilter.parseLookupResponse("not-json").isEmpty());
    }

    @Test
    public void onlyPausesQueueOnActualErrorsOrUnobservedResponses() {
        assertFalse(AccountLocationFilter.shouldPauseOnFinish(false, true));
        assertTrue(AccountLocationFilter.shouldPauseOnFinish(true, true));
        assertTrue(AccountLocationFilter.shouldPauseOnFinish(true, false));
        assertTrue(AccountLocationFilter.shouldPauseOnFinish(false, false));
    }

    @Test
    public void recognizesCommonEnglishCountryAliases() {
        assertEquals("MM", AccountLocationFilter.locationCode("Myanmar"));
        assertEquals("PS", AccountLocationFilter.locationCode("Palestine"));
        assertEquals("CD", AccountLocationFilter.locationCode("Democratic Republic of the Congo"));
        assertEquals("CI", AccountLocationFilter.locationCode("Ivory Coast"));
        assertEquals("CG", AccountLocationFilter.locationCode("Congo"));
        assertEquals("ST", AccountLocationFilter.locationCode("Sao Tome and Principe"));
        assertEquals("CV", AccountLocationFilter.locationCode("Cabo Verde"));
        assertEquals("TR", AccountLocationFilter.locationCode("Turkey"));
    }

    @Test
    public void treatsEmptyAndWhitespaceArraysAsDisabled() {
        assertTrue(AccountLocationFilter.isDisabledInput(null));
        assertTrue(AccountLocationFilter.isDisabledInput("[]"));
        assertTrue(AccountLocationFilter.isDisabledInput("  [  ]  "));
        assertFalse(AccountLocationFilter.isDisabledInput("[\"US\"]"));
        assertFalse(AccountLocationFilter.isDisabledInput("invalid"));
    }

    @Test
    public void generatesFlagAndGlobeEmojis() {
        assertEquals("\uD83C\uDDFA\uD83C\uDDF8", AccountLocationFilter.flagEmoji("US"));
        assertEquals("\uD83C\uDDEE\uD83C\uDDF3", AccountLocationFilter.flagEmoji("IN"));
        assertEquals("\uD83C\uDF10", AccountLocationFilter.flagEmoji("034"));
        assertEquals("\uD83C\uDF10", AccountLocationFilter.flagEmoji(null));
    }

    @Test
    public void catalogIncludesAllRegionsAndIsoCountriesAndRoundTrips() {
        List<AccountLocationFilter.LocationOption> catalog = AccountLocationFilter.locationCatalog();
        int regionCount = 0;
        int countryCount = 0;
        Set<String> allCodes = new LinkedHashSet<>();
        for (AccountLocationFilter.LocationOption option : catalog) {
            assertTrue(allCodes.add(option.code));
            assertFalse(option.displayName.isEmpty());
            if (option.region) {
                regionCount++;
                assertEquals("\uD83C\uDF10", option.emoji);
            } else {
                countryCount++;
                assertEquals(AccountLocationFilter.flagEmoji(option.code), option.emoji);
            }
        }
        assertEquals(18, regionCount);
        assertEquals(Locale.getISOCountries().length, countryCount);

        String serializedAll = AccountLocationFilter.serializeBlockedCodes(allCodes);
        assertTrue(serializedAll.startsWith("[") && serializedAll.endsWith("]"));
        assertTrue(serializedAll.length() <= 8_192);
        Set<String> roundTripped = new LinkedHashSet<>();
        for (String token : serializedAll.substring(1, serializedAll.length() - 1).split(",")) {
            assertTrue(token.startsWith("\"") && token.endsWith("\""));
            String label = token.substring(1, token.length() - 1);
            String code = AccountLocationFilter.locationCode(label);
            assertTrue("Unrecognized serialized label: " + label, code != null);
            roundTripped.add(code);
        }
        assertEquals(allCodes, roundTripped);
    }

    @Test
    public void serializesMixedCountryAndRegionSelections() {
        Set<String> codes = new LinkedHashSet<>(List.of("IN", "US", "145", "034"));
        assertEquals("[\"IN\",\"US\",\"Western Asia\",\"South Asia\"]", AccountLocationFilter.serializeBlockedCodes(codes));
        assertEquals("[]", AccountLocationFilter.serializeBlockedCodes(Set.of()));
    }
}
