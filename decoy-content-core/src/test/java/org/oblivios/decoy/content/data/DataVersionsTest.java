// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;

class DataVersionsTest {
    private static PersonaProfile.Builder profile() {
        return PersonaProfile.builder(PlanHarness.inputs("nl", "NL"));
    }

    @Test
    void aPlanNamesTheVersionOfEveryDataFileItRead() {
        ContentPlan p = PlanHarness.plan(profile().background("NL").build(), Seed.of(1, 2));
        assertEquals(NameData.load("NL").version(), p.dataVersions().get("names/NL"));
        // the world draws the backgrounds of those who are no family from the population figures
        assertEquals(Set.of("names/NL", "places/NL", "holidays/NL", "numbers/NL", "spreads/NL", "interests/NL",
                "population/NL", "spreads/callshape", "pool", "bundle", "sites/NL", "network/NL"), p.dataVersions().keySet());
        assertEquals(PlaceData.load("NL").version(), p.dataVersions().get("places/NL"));
        assertTrue(PlanHarness.plan(profile().build(), Seed.of(1, 2)).dataVersions().containsKey("population/NL"));
        assertTrue(p.dataVersions().get("pool").matches("sha256:[0-9a-f]{16}"), p.dataVersions().get("pool"));
        assertEquals(p.dataVersions(), PlanHarness.plan(profile().background("NL").build(), Seed.of(3, 4)).dataVersions());
    }

    /** The version of the places names every file a place can come from, the squares where people live among them. */
    @Test
    void theVersionOfThePlacesNamesTheSquares() {
        String cities = Tables.read("places/NL/cities.tsv", Tables.open("places/NL/cities.tsv"), 6, c -> { });
        String points = Tables.read("places/NL/points.tsv.gz", Tables.open("places/NL/points.tsv.gz"), 4, c -> { });
        assertTrue(PlaceData.load("NL").version().startsWith(cities + "; " + points + "; "), PlaceData.load("NL").version());
    }

    @Test
    void aBackgroundWithoutNameDataIsRefusedByItsField() {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> PlanHarness.plan(profile().background("IQ").build(), Seed.of(1, 2)));
        assertEquals("background: no name data for background IQ", e.getMessage());
    }
}
