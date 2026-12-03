// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.bundle.TestBundles;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PetAnswer;
import org.oblivios.decoy.content.persona.TripAnswer;
import org.oblivios.decoy.content.pool.TestPool;
import org.oblivios.decoy.content.review.ReviewEdits;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.world.WorldPet;

class PlannerInputsTest {
    /** The placer fills these into a conversation, so the slips of typing must leave every one of them alone. */
    @Test
    void theNamesThatASlipLeavesAloneHoldThePersonaAndThePets() {
        ContentPlan p = PlanHarness.plan(PersonaProfile.builder(PlanHarness.inputs("nl", "NL"))
                .pets(List.of(new PetAnswer(PersonaProfile.Pet.DOG, "Zzyxie"))).build(), Seed.of(1, 2));
        Set<String> names = ContentPlanner.names(p.world());
        assertTrue(names.contains("Sanne"), "the persona's own name");
        for (WorldPet pet : p.world().pets()) {
            assertTrue(names.contains(pet.name()), "the pet " + pet.name());
        }
        assertTrue(names.contains("Zzyxie"));
    }

    @Test
    void theDigestOfAPoolDoesNotDependOnItsOrder() {
        assertEquals(ContentPlanner.digest(List.of("a", "b", "c")), ContentPlanner.digest(List.of("c", "a", "b")));
    }

    /** A trip of a month before the phone was set up cannot be on it; the plan says so. */
    @Test
    void anAnsweredTripThatIsNotOnThePhoneIsReported() {
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(5L - i), 60, 10, 8, 1_000_000L));
        }
        YearMonth longAgo = YearMonth.from(PlanHarness.NOW.atZone(java.time.ZoneOffset.UTC)).minusMonths(12);
        PersonaProfile profile = PersonaProfile.builder(PlanHarness.inputs("nl", "NL"))
                .trips(List.of(new TripAnswer(longAgo, 3, "NL", PersonaProfile.TravelMode.CAR))).build();
        ContentPlan p = ContentPlanner.build(profile,
                TestSetup.inputs(new VolumeCounts(months), List.of(), List.of(), "AndroidWifi", null, null, PlanHarness.NOW),
                ReviewEdits.none(), Seed.of(1, 2), TestPool.random(200, Seed.of(17, 17)), TestBundles.all(), null, null);
        assertTrue(p.chronicle().trips().isEmpty(), p.chronicle().trips().toString());
        assertTrue(p.warnings().stream().anyMatch(w -> w.startsWith("trips: ") && w.contains(longAgo.toString())), p.warnings().toString());
    }
}
