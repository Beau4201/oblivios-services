// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.RuleFixtures;
import org.oblivios.decoy.content.harness.PlanHarness.Config;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.surface.BrowserPlan;
import org.oblivios.decoy.content.surface.People;
import org.oblivios.decoy.content.surface.UsagePlan;

/** The findings of the whole-branch review of 2026-12-03 that are about the harness. */
class ReviewHarnessTest {
    record Tags(Set<String> tags) {}

    /** B-11: the order of an immutable set differs from one run of the machine to the next. */
    @Test
    void aSetIsRenderedSorted() {
        assertEquals(List.of("- Tags tags=[\"a\", \"b\", \"c\"]"),
                PhoneRenderer.storeLines(List.of(new Tags(new LinkedHashSet<>(List.of("c", "a", "b"))))));
    }

    /** B-12 */
    @Test
    void theBlockedNumbersTheOpenTabsAndTheLastUseAreRendered() {
        ContentPlan p = RuleFixtures.with(RuleFixtures.bare(),
                new People(List.of(), List.of(), List.of(), List.of(), List.of("+31699000111")),
                new BrowserPlan(List.of(), List.of(), List.of(), List.of("https://tab.example/page")),
                new UsagePlan(List.of(), Map.of("org.example.last", Instant.parse("2026-11-20T10:00:00Z"))));
        String text = PhoneRenderer.render(PhoneViews.of(p), PersonaProfile.open(RuleFixtures.inputs()));
        for (String part : List.of("\n## Blocked numbers\n", "+31699000111", "\n## Open tabs\n", "https://tab.example/page",
                "\n## Last used\n", "org.example.last")) {
            assertTrue(text.contains(part), part);
        }
    }

    /** B-18: an error of the generator is no refused persona class. */
    @Test
    void anErrorThatNamesNoFieldIsNotCountedARefusal() {
        Config c = new Config(PersonaClass.all("nl", "NL"), 1, List.of(), PlanHarness.NOW, false);
        assertThrows(IllegalArgumentException.class, () -> PlanHarness.run(c));
        assertThrows(IllegalArgumentException.class, () -> PoolDemand.run(c));
    }
}
