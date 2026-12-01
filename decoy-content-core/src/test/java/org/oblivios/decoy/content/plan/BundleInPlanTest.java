// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.FriendGroup;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.world.Habits.LabelHabit;
import org.oblivios.decoy.content.world.WorldPerson;

class BundleInPlanTest {
    private static ContentPlan plan(long n) {
        return PlanHarness.plan(PersonaProfile.builder(PlanHarness.inputs("nl", "NL"))
                .friendGroups(java.util.Set.of(FriendGroup.SPORT)).build(), Seed.of(n, 13 * n + 1));
    }

    @Test
    void theWordsOfTheContactsComeFromTheBundle() {
        int grouped = 0;
        int plain = 0;
        int contexts = 0;
        for (long n = 0; n < 60; n++) {
            ContentPlan p = plan(n);
            String own = p.persona().gender().name().equals("FEMALE") ? "test-1 " : "test-3 "; // test.bundle: one per gender
            assertTrue(p.dataVersions().get("bundle").startsWith(own), p.dataVersions().toString());
            boolean groups = p.world().habits().contactGroups();
            grouped += groups ? 1 : 0;
            plain += groups ? 0 : 1;
            for (Contact c : p.people().contacts()) {
                // the bundle names a group for the family only: every other contact is in none
                boolean family = p.world().person(c.origin().id()).map(w -> w.relation().isFamily()).orElse(false);
                assertEquals(groups && family ? "zzfam" : null, c.group(), n + " " + c.label());
            }
            for (WorldPerson w : p.world().people()) {
                if (w.label() != null && w.label().endsWith(" zzsport")) {
                    contexts++;
                    assertEquals(LabelHabit.CONTEXT, p.world().habits().labels());
                    assertEquals(FriendGroup.SPORT, w.group());
                    assertEquals(w.given() + " zzsport", w.label());
                }
            }
        }
        assertTrue(grouped > 0 && plain > 0, grouped + " grouped, " + plain + " not");
        assertTrue(contexts > 0, "no contact was saved with the bundle's word");
    }
}
