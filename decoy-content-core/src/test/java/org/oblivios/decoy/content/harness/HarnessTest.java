// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.harness;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.ContentPlanValidator;
import org.oblivios.decoy.content.harness.PlanHarness.Config;
import org.oblivios.decoy.content.harness.PlanHarness.Report;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.TestPool;

/**
 * The checkers over persona classes. {@link #MUST_PASS} holds the rules that report nothing; {@link #KNOWN_FAILING}
 * the rules the first 40-seed run reported. A task that fixes a rule moves it from the second set to the first.
 */
public class HarnessTest {
    public static final Set<String> MUST_PASS = union(ContentPlanValidator.RULES, Set.of("N-GENDER", "N-COHORT",
            "N-FAMILY", "N-BACKGROUND", "N-LABEL", "N-DISTINCT", "S-PHYSICAL", "O-PRESUMES", "G-SPREAD", "T-DAY-KIND",
            "C-CALLS", "C-VOLUME", "N-SHARE", "N-RHYTHM", "N-BURST", "N-CALLSHAPE",
            "F-PRESUMES", "S-ONE", "S-CAUSE", "B-ADDRESS", "E-STALE", "H-HARDWARE", "G-PLATFORM", "V-VERSION", "T-USAGE", "F-ROLE", "T-DAYPART", "M-RAW",
            "N-NUMBER", "M-RESERVED", "T-OVERLAP", "M-EXIF", "L-LANGUAGE", "T-ONE-PLACE", "G-CLOCK"));

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> out = new HashSet<>(a);
        out.addAll(b);
        return Set.copyOf(out);
    }

    /**
     * Read from the first run on 2026-11-26: 32 plans built, 8 refused, each of these rules in at least one plan.
     * {@code G-SIGNATURE} reports because {@code test.bundle} holds two notes and a few titles, so every plan shares them
     * (a bundle of production size would not), and a birthday title carries a given name, whose legitimate share is the
     * name's frequency, which the rule does not read yet (plan, ruling 150).
     */
    static final Set<String> KNOWN_FAILING = Set.of("C-CLOSENESS", "G-ORIGIN",
            "G-SIGNATURE", "T-AWAY", "T-ASLEEP", "G-TIDY");
    private static final List<PoolConversation> POOL = TestPool.random(5000, Seed.of(17, 17));
    private static Report forty;

    private static synchronized Report forty() {
        if (forty == null) {
            forty = PlanHarness.run(new Config(PersonaClass.all("nl", "NL"), 40, POOL, PlanHarness.NOW, false));
        }
        return forty;
    }

    /** A rule that no set names is held by no test of this class. */
    @Test
    void everyRuleIsInExactlyOneSet() {
        Set<String> both = new HashSet<>(MUST_PASS);
        both.retainAll(KNOWN_FAILING);
        assertEquals(Set.of(), both, "in both sets");
        Set<String> listed = new HashSet<>(MUST_PASS);
        listed.addAll(KNOWN_FAILING);
        assertEquals(new TreeSet<>(Checks.ids()), new TreeSet<>(listed));
    }

    @Test
    void mustPassRulesPass() {
        Report r = forty();
        for (String id : MUST_PASS) {
            assertEquals(0, r.plansByRule().getOrDefault(id, 0), id + ": " + r.examples().get(id));
        }
    }

    @Test
    void knownFailingRulesStillFail() {
        Report r = forty();
        Set<String> silent = new TreeSet<>();
        for (String id : KNOWN_FAILING) {
            if (r.plansByRule().getOrDefault(id, 0) == 0) {
                silent.add(id);
            }
        }
        assertEquals(Set.of(), silent, "these report nothing: move them to MUST_PASS");
    }

    @Test
    void everyClassIsBuiltOrRefusedWithAReason() {
        List<PersonaClass> eight = PersonaClass.all("nl", "NL").subList(0, 8);
        Report r = PlanHarness.run(new Config(eight, eight.size(), POOL, PlanHarness.NOW, false));
        for (PersonaClass c : eight) {
            int[] n = r.classes().get(c);
            assertNotNull(n, c.name() + " was not run");
            assertEquals(1, n[0] + n[1], c.name());
            if (n[0] == 0) {
                List<String> reasons = r.examples().get(PlanHarness.classKey(c));
                assertNotNull(reasons, c.name() + " was refused without a reason");
                assertFalse(reasons.isEmpty(), c.name());
                reasons.forEach(why -> assertTrue(why.matches("[a-zA-Z.]+: .+"), c.name() + ": the refusal names no field: " + why));
            }
        }
    }

    /** A pool too small to fill every thread, so that places stay empty. */
    private static final List<PoolConversation> SMALL = POOL.subList(0, 60);

    @Test
    void demandIsWrittenForUnfilledPlaces() throws IOException {
        Config c = new Config(PersonaClass.all("nl", "NL"), 8, SMALL, PlanHarness.NOW, false);
        PoolDemand.Result r = PoolDemand.run(c);
        assertTrue(r.plans() > 0 && r.places() > 0, "no plan built or no place left empty, so nothing was checked");
        // every place a placement reports empty is in a row: the sum of the missing places of the plans built again
        int missing = 0;
        int year = PlanHarness.NOW.atZone(java.time.ZoneOffset.UTC).getYear();
        for (int n = 0; n < c.seeds(); n++) {
            try {
                missing += PlanHarness.build(PlanHarness.profile(c, n, year), PlanHarness.seed(n), SMALL, c.bundles(), c.now()).supply().demand()
                        .stream().mapToInt(d -> d.missing()).sum();
            } catch (IllegalArgumentException refused) {
                // a class the plan refuses has no places
            }
        }
        assertEquals(missing, r.places());
        Path out = Files.createTempFile("demand", ".tsv");
        PoolDemand.write(r, out);
        List<String> lines = Files.readAllLines(out);
        int header = lines.indexOf(PoolDemand.HEADER);
        assertTrue(header > 0, "the header is missing");
        assertTrue(lines.subList(0, header).stream().allMatch(l -> l.startsWith("# ")));
        int sum = 0;
        for (String row : lines.subList(header + 1, lines.size())) {
            String[] cols = row.split("\t", -1);
            assertEquals(8, cols.length, row);
            assertTrue(cols[2].matches("\\d+-\\d+/\\d+-\\d+"), row);
            sum += Integer.parseInt(cols[7]);
        }
        assertEquals(r.places(), sum);
        assertEquals(lines.subList(header + 1, lines.size()).stream().map(l -> Integer.parseInt(l.split("\t")[7])).sorted(java.util.Comparator.reverseOrder()).toList(),
                lines.subList(header + 1, lines.size()).stream().map(l -> Integer.parseInt(l.split("\t")[7])).toList(), "the most missing first");
    }

    @Test
    void aLargerPoolLeavesFewerPlacesEmpty() {
        // the large pool fills far more places than the small one
        Config big = new Config(PersonaClass.all("nl", "NL"), 8, POOL, PlanHarness.NOW, false);
        Config small = new Config(PersonaClass.all("nl", "NL"), 8, SMALL, PlanHarness.NOW, false);
        assertTrue(PoolDemand.run(big).places() < PoolDemand.run(small).places());
    }

    @Test
    void theLimitNamesTheStageWhereTheSupplyEnded() {
        assertEquals("relation", PoolDemand.limit(demand(0, 0, 0, 0)));
        assertEquals("sides", PoolDemand.limit(demand(5, 0, 0, 0)));
        assertEquals("place", PoolDemand.limit(demand(5, 3, 2, 1)));
        assertEquals("judge", PoolDemand.limit(demand(5, 3, 1, 2)));
        assertEquals("used", PoolDemand.limit(demand(5, 3, 0, 0)));
    }

    private static org.oblivios.decoy.content.pool.Demand demand(int ofRelation, int fitting, int unplaceable, int refused) {
        return new org.oblivios.decoy.content.pool.Demand("c1", org.oblivios.decoy.content.surface.Relation.FRIEND, 30,
                org.oblivios.decoy.content.persona.PersonaProfile.Gender.FEMALE, org.oblivios.decoy.content.style.StyleVector.Register.NEUTRAL, 31,
                org.oblivios.decoy.content.persona.PersonaProfile.Gender.MALE, org.oblivios.decoy.content.style.StyleVector.Register.CASUAL,
                Set.of(), 2, 1, ofRelation, fitting, unplaceable, refused);
    }

    @Test
    void anAgeIsWrittenAsItsDecade() {
        assertEquals("30-39", PoolDemand.band(34, 16));
        assertEquals("16-19", PoolDemand.band(17, 16));
        assertEquals("12-19", PoolDemand.band(14, 12));
        assertEquals("80-89", PoolDemand.band(80, 16));
    }

    @Test
    void sameSeedsSameReport() {
        Config c = new Config(PersonaClass.all("nl", "NL"), 6, POOL, PlanHarness.NOW, false);
        assertEquals(PlanHarness.run(c), PlanHarness.run(c));
    }
}
