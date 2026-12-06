// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.surface.MediaItem;
import org.oblivios.decoy.content.surface.MediaKind;

/** The owner's yes to the download decides whether the plan holds saved images at all (ADR-430). */
class SavedImagesYesTest {
    private static final PersonaProfile PROFILE = PersonaProfile.builder(PlanHarness.inputs("nl", "NL")).build();

    private static long saved(ContentPlan plan) {
        return plan.media().items().stream().filter(i -> i.kind() == MediaKind.SAVED).count();
    }

    @Test
    void withoutTheYesThePlanHoldsNoSavedImageAndWithItSome() {
        for (long n = 0; n < 3; n++) {
            assertEquals(0, saved(PlanHarness.plan(PROFILE, Seed.of(n, 5), false)), "seed " + n);
            assertTrue(saved(PlanHarness.plan(PROFILE, Seed.of(n, 5), true)) > 0, "seed " + n);
        }
    }

    @Test
    void theAnswerLeavesThePeopleAndTheCalendarAsTheyAre() {
        ContentPlan off = PlanHarness.plan(PROFILE, Seed.of(1, 5), false);
        ContentPlan on = PlanHarness.plan(PROFILE, Seed.of(1, 5), true);
        assertEquals(on.people().contacts(), off.people().contacts());
        assertEquals(on.calendar(), off.calendar());
        assertEquals(on.persona(), off.persona());
    }

    @Test
    void thePlanWithoutTheYesCarriesNoKeyOfAPicture() {
        for (MediaItem i : PlanHarness.plan(PROFILE, Seed.of(2, 5), false).media().items()) {
            assertTrue(!i.sourceId().startsWith("saved:"), i.sourceId());
        }
    }
}
