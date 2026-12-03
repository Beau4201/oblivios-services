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
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.plan.ContentPlan;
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
            "F-PRESUMES", "S-ONE", "S-CAUSE", "B-ADDRESS", "E-STALE", "H-HARDWARE", "G-PLATFORM", "V-VERSION", "T-USAGE", "F-ROLE", "M-RAW",
            "N-NUMBER", "M-RESERVED", "T-OVERLAP", "M-EXIF", "L-LANGUAGE", "T-ONE-PLACE", "G-CLOCK", "G-ORIGIN", "T-AWAY", "T-ASLEEP", "G-TIDY", "C-CLOSENESS", "N-CREATED"));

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
    static final Set<String> KNOWN_FAILING = Set.of("G-SIGNATURE");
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

    /** Hostile reading 2026-12-02: two sleeps of a night worker on one day overlapped. */
    @Test
    void aNightWorkerNeverSleepsTwiceAtOnce() {
        org.oblivios.decoy.content.persona.PersonaProfile nights = org.oblivios.decoy.content.persona.Profiles
                .fullBuilder(org.oblivios.decoy.content.persona.Profiles.inputs())
                .job(org.oblivios.decoy.content.persona.PersonaProfile.JobKind.SHIFT)
                .work(new org.oblivios.decoy.content.persona.WorkPattern(java.util.EnumSet.allOf(java.time.DayOfWeek.class),
                        java.time.LocalTime.of(22, 0), java.time.LocalTime.of(6, 0), true))
                .build();
        for (long seed = 1; seed <= 30; seed++) {
            var plan = PlanHarness.plan(nights, org.oblivios.decoy.content.Seed.of(seed, 1));
            assertEquals(java.util.List.of(), org.oblivios.decoy.content.check.Checks.all(plan).stream()
                    .filter(v -> v.ruleId().equals("T-OVERLAP")).toList(), "seed " + seed);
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

    /** The first plan of the classes that builds, with the answers it was built from (a class can be refused). */
    private static Object[] firstPlan(Config c) {
        int year = c.now().atZone(java.time.ZoneOffset.UTC).getYear();
        for (int n = 0; n < c.seeds(); n++) {
            PersonaProfile answers = PlanHarness.profile(c, n, year);
            try {
                return new Object[] {PlanHarness.build(answers, PlanHarness.seed(n), POOL, c.bundles(), c.now()), answers};
            } catch (IllegalArgumentException refused) {
                // the next class
            }
        }
        throw new AssertionError("no plan was built");
    }

    @Test
    void renderHoldsEveryStore() {
        Object[] built = firstPlan(new Config(PersonaClass.all("nl", "NL"), 8, POOL, PlanHarness.NOW, false));
        PhoneViews v = PhoneViews.of((ContentPlan) built[0]);
        PersonaProfile answers = (PersonaProfile) built[1];
        String text = PhoneRenderer.render(v, answers);
        assertTrue(text.startsWith("# Setup answers\n"), "the setup answers come first");
        assertTrue(text.contains("Sanne"), "the given name is a setup answer");
        int at = -1;
        for (String store : PhoneRenderer.STORES) {
            int next = text.indexOf("\n## " + store + "\n");
            assertTrue(next > at, store + ": missing or out of order");
            at = next;
        }
        // one line per item, and a reader's line is never split by a value that holds a line break
        // the sourced items, and one line each for the stores that hold plain values
        assertEquals(v.items().size() + v.people().blocked().size() + v.browser().openTabs().size() + v.usage().lastUsed().size(),
                text.lines().filter(l -> l.stripLeading().startsWith("- ")).count());
        assertTrue(text.contains(v.people().contacts().get(0).label()), "a contact is missing");
        assertEquals(text, PhoneRenderer.render(v, answers), "the same views are rendered the same");
    }

    /** What the examiner may read is the phone; where a fact came from is the story. */
    @Test
    void renderLeavesTheStoryOut() {
        Object[] built = firstPlan(new Config(PersonaClass.all("nl", "NL"), 8, POOL, PlanHarness.NOW, false));
        ContentPlan plan = (ContentPlan) built[0];
        String text = PhoneRenderer.render(PhoneViews.of(plan), (PersonaProfile) built[1]);
        assertFalse(text.contains("origin="), "an origin is shown");
    }

    record Sample(String kind, int n, String note) {}

    @Test
    void aValueThatIsTheSameOnEveryItemIsWrittenOnce() {
        List<String> lines = PhoneRenderer.storeLines(List.of(new Sample("A", 1, "x\ny"), new Sample("A", 2, null), new Sample("A", 3, "x\ny")));
        assertEquals("(the same on every item: kind=\"A\")", lines.get(0));
        assertEquals(List.of("- Sample n=1 note=\"x\\ny\"", "- Sample n=2", "- Sample n=3 note=\"x\\ny\""), lines.subList(1, 4));
        // a note that is missing on one item is not the same on every item; two items are too few to compare
        assertEquals(List.of("- Sample kind=\"A\" n=1", "- Sample kind=\"A\" n=2"),
                PhoneRenderer.storeLines(List.of(new Sample("A", 1, null), new Sample("A", 2, null))));
    }

    record Stamped(java.time.Instant at, int n) {}

    @Test
    void aLargeStoreIsSummarisedByMonthAndByHour() {
        List<Stamped> items = new java.util.ArrayList<>();
        for (int i = 0; i < 100; i++) { // 23:30Z on 31 January is 00:30 in Amsterdam on 1 February; 10:00Z in June is 12:00
            items.add(new Stamped(i < 50 ? java.time.Instant.parse("2026-01-31T23:30:00Z") : java.time.Instant.parse("2026-06-01T10:00:00Z"), i));
        }
        List<String> lines = PhoneRenderer.storeLines(items, 60, java.time.ZoneId.of("Europe/Amsterdam"));
        assertEquals(2 * PhoneRenderer.EDGE, lines.stream().filter(l -> l.startsWith("- ")).count(), "the first and the last are written out");
        assertTrue(lines.contains("(" + (100 - 2 * PhoneRenderer.EDGE) + " items not written out)"));
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("Per month (at): ") && l.contains("2026-02=50") && l.contains("2026-06=50")), lines.toString());
        assertTrue(lines.stream().anyMatch(l -> l.startsWith("Per hour of the day") && l.contains("00=50") && l.contains("12=50") && l.contains("03=0")),
                lines.toString());
        // at or under the limit, and with the limit off, every item is written out
        assertEquals(100, PhoneRenderer.storeLines(items, 100, java.time.ZoneOffset.UTC).stream().filter(l -> l.startsWith("- ")).count());
        assertEquals(100, PhoneRenderer.storeLines(items, 0, java.time.ZoneOffset.UTC).stream().filter(l -> l.startsWith("- ")).count());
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
    void timingHasOneLineForEveryBuiltPlanAndLeavesTheReportEqual() {
        Config c = new Config(PersonaClass.all("nl", "NL"), 6, POOL, PlanHarness.NOW, false);
        List<String> lines = new java.util.ArrayList<>();
        Report timed = PlanHarness.run(c, v -> { }, lines::add);
        assertEquals(PlanHarness.run(c), timed);
        assertEquals(timed.plans(), lines.size());
        assertTrue(lines.stream().allMatch(l -> l.split("\t").length == 3 && l.matches("\\d+\t\\d+\t\\d+")), lines.toString());
    }

    @Test
    void sameSeedsSameReport() {
        Config c = new Config(PersonaClass.all("nl", "NL"), 6, POOL, PlanHarness.NOW, false);
        assertEquals(PlanHarness.run(c), PlanHarness.run(c));
    }
}
