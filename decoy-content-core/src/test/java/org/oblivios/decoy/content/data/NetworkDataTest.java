package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.story.PlaceKind;

/** Task 20: the forms of Wi-Fi names and the accessories, read from {@code network/<CC>.properties}. */
class NetworkDataTest {
    private static final String HEAD = "# source: test\n# licence: test\n# version: test\n";
    private static final NetworkData NL = NetworkData.load("NL");

    private static RandomGenerator r(long n) {
        return Draws.of(Seed.of(n, 1)).stream("network.test");
    }

    @Test
    void theFileOfTheNetherlandsReadsAndIsVersioned() {
        assertFalse(NL.version().isBlank());
        assertEquals(List.of("KPN^^^^^^"), NL.operatorForms("KPN"));
        assertEquals(2, NL.operatorForms("VodafoneZiggo").size());
        assertTrue(NL.operatorForms("Simyo").isEmpty(), "Simyo sells no router");
    }

    @Test
    void aFormFillsDigitsHexAndSlots() {
        for (long n = 0; n < 50; n++) {
            assertTrue(NetworkData.fill("Ziggo#######", Map.of(), r(n)).matches("Ziggo[0-9]{7}"));
            assertTrue(NetworkData.fill("KPN^^^^^^", Map.of(), r(n)).matches("KPN[0-9A-F]{6}"));
            assertEquals("Café X Guest", NetworkData.fill("{name} Guest", Map.of("name", "Café X"), r(n)));
        }
    }

    @Test
    void aSlotWithoutAValueIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> NetworkData.fill("{name} Guest", Map.of(), r(1)));
    }

    @Test
    void anOperatorWithoutARouterTakesTheFormOfAnotherByWeight() {
        Map<String, Integer> seen = new HashMap<>();
        for (long n = 0; n < 4000; n++) {
            String form = NL.homeForm("Simyo", r(n)).orElseThrow();
            seen.merge(form.startsWith("Ziggo") ? "Ziggo" : form.startsWith("KPN") ? "KPN" : "Odido", 1, Integer::sum);
        }
        // the counts read are 4,384,504, 1,504,888 and 418,339: about 69, 24 and 7 percent
        assertTrue(seen.get("Ziggo") > seen.get("KPN") && seen.get("KPN") > seen.get("Odido"), seen.toString());
        assertTrue(seen.get("Odido") > 100, seen.toString());
    }

    @Test
    void renamedNamesNeedTheirSlotsAndExistOnlyWhenRead() {
        assertTrue(NL.hasRenamed(), "the data holds the renamed forms of the owner's decision of 2026-12-01");
        assertTrue(NL.renamedPercent() > 0 && NL.renamedPercent() < 100, "share " + NL.renamedPercent());
        NetworkData read = NetworkData.parse("NL", HEAD + "# source: test\nssid.renamed.forms=Fam {surname}:3|{given}'s WiFi:1\nssid.renamed.percent=40\n");
        assertTrue(read.hasRenamed());
        assertEquals(40, read.renamedPercent());
        Optional<String> only = read.renamed(Map.of("surname", "Visser"), r(1));
        assertEquals(Optional.of("Fam Visser"), only, "a form with no value for its slot is not drawn");
        assertTrue(read.renamed(Map.of(), r(1)).isEmpty());
    }

    @Test
    void aKeyWithoutASourceIsRefused() {
        assertThrows(IllegalStateException.class, () -> NetworkData.parse("NL", HEAD + "ssid.operator.X=X#\n"));
    }

    @Test
    void venuesHaveFormsOnlyForTheKindsRead() {
        assertTrue(NL.venueForm(PlaceKind.CAFE, r(1)).isPresent());
        assertTrue(NL.venueForm(PlaceKind.WORK, r(1)).isEmpty(), "no source gave a work network");
        assertTrue(NL.venueSavedPercent() > 0);
    }

    @Test
    void accessoriesNeedNamePrefixAndClass() {
        NetworkData ok = NetworkData.parse("NL", HEAD + "# source: test\naccessory.CAR=Car:3CE0F9:1032:2000-01-01\n");
        assertEquals(List.of("CAR"), ok.accessoryKinds());
        assertEquals("3CE0F9", ok.accessories("CAR").get(0).prefix());
        NetworkData bad = NetworkData.parse("NL", HEAD + "# source: test\naccessory.CAR=Car:3CE0:1032:2000-01-01\n");
        assertThrows(IllegalStateException.class, () -> bad.accessories("CAR"));
    }

    @Test
    void aCountryWithoutTheFileHasNoNames() {
        NetworkData none = NetworkData.load("XX");
        assertTrue(none.homeForm("KPN", r(1)).isEmpty());
        assertTrue(none.accessoryKinds().isEmpty());
        assertFalse(none.hasRenamed());
    }
}
