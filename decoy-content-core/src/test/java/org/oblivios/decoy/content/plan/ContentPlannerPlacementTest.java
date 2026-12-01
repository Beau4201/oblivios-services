// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.plan;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.bundle.TestBundles;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.persona.Question;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.pool.Judge;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.ContentSnapshot;
import org.oblivios.decoy.content.surface.RollForward;
import org.oblivios.decoy.content.surface.RollForwardEvent;
import org.oblivios.decoy.content.surface.SmsThread;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.TestPool;

/** The planner places the conversations of the pool between the frame of the chronicle and its completion. */
class ContentPlannerPlacementTest {
    @Test
    void theEventsOfPlacedConversationsAreInTheChronicle() {
        // a persona with voice messages: their conversations bring an event each
        ContentPlan plan = PlanHarness.plan(Profiles.alternative(Question.VOICE_NOTES), Seed.of(9, 9));
        Set<String> ids = new HashSet<>();
        plan.chronicle().events().forEach(e -> ids.add(e.id()));
        List<String> brought = plan.conversations().stream().flatMap(c -> c.eventIds().stream()).toList();
        assertFalse(brought.isEmpty(), "no conversation brought an event, so nothing was checked");
        for (String id : brought) {
            assertTrue(ids.contains(id), id + " is not an event of the chronicle");
        }
        assertTrue(plan.chronicle().events().stream().filter(e -> e.layer() == Event.Layer.CONVERSATION).count() >= brought.size());
    }

    @Test
    void aPoolWithoutAnnotationsPlacesNothingAndSaysSo() {
        List<PoolConversation> formatOne = TestPool.random(400, Seed.of(17, 17)).stream()
                .map(c -> new PoolConversation(c.id(), c.situation(), c.language(), c.group(), c.sides(), c.topics(), c.requires(), c.mix(),
                        c.messages()))
                .toList();
        ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(9, 9), formatOne, TestBundles.all(), PlanHarness.NOW);
        assertTrue(plan.conversations().isEmpty());
        assertTrue(plan.warnings().stream().anyMatch(w -> w.startsWith("pool: no conversation of format 2")), plan.warnings().toString());
    }

    @Test
    void theJudgeSeesTheContactsOfThePlanAndRejectsEveryConversation() {
        Set<String> asked = new HashSet<>();
        ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(9, 9), TestPool.random(5000, Seed.of(17, 17)), TestBundles.all(),
                PlanHarness.NOW, (c, persona, others) -> {
                    others.forEach(o -> asked.add(o.id()));
                    return new Judge.Verdict(false, "never");
                });
        assertFalse(asked.isEmpty(), "the judge was never asked");
        assertTrue(plan.conversations().isEmpty(), "a conversation the judge rejected is in the plan");
        assertTrue(plan.reserve().isEmpty());
        assertTrue(plan.people().contacts().stream().map(Contact::id).collect(java.util.stream.Collectors.toSet()).containsAll(asked));
    }

    @Test
    void theReserveComesFromTheSamePlacement() {
        // the threads take what fits a contact first, so the pool has to hold more than they take: 5,000 conversations over 29 relations do not
        ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(9, 9), TestPool.random(30_000, Seed.of(17, 17)), TestBundles.all(),
                PlanHarness.NOW);
        assertFalse(plan.reserve().isEmpty(), "the pool holds conversations that no date contradicts, so the plan has a reserve");
        Set<String> threads = new HashSet<>();
        for (FilledConversation c : plan.conversations()) {
            threads.add(c.poolId());
        }
        for (FilledConversation c : plan.reserve()) {
            assertFalse(threads.contains(c.poolId()), c.poolId() + " is in the reserve and in a thread");
            assertEquals(List.of(), c.eventIds());
        }
    }

    @Test
    void aContactIsLastContactedAtItsLatestPlacedMessageOrCall() {
        ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(12, 12), TestPool.random(30_000, Seed.of(17, 17)), TestBundles.all(),
                PlanHarness.NOW);
        assertFalse(plan.conversations().isEmpty(), "nothing was placed, so nothing was checked");
        Map<String, Instant> latest = new HashMap<>();
        plan.people().calls().forEach(c -> latest.merge(c.number(), c.at(), (a, b) -> a.isAfter(b) ? a : b));
        for (SmsThread t : plan.people().threads()) {
            if (t.senderKind() == null && t.members().isEmpty()) {
                t.messages().forEach(m -> latest.merge(t.address(), m.at(), (a, b) -> a.isAfter(b) ? a : b));
            }
        }
        for (Contact c : plan.people().contacts()) {
            if (latest.containsKey(c.number())) {
                assertFalse(c.lastContacted().isBefore(latest.get(c.number())), c.id());
            }
        }
    }

    /** The slips are made after the placement, on the phone: a correction (`*word`) exists only where `Typos` ran over the thread. */
    @Test
    void thePlanCarriesTheSlipsOfItsDecoy() {
        int corrections = 0;
        for (int s = 20; s < 26; s++) {
            ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(s, s), TestPool.random(30_000, Seed.of(17, 17)), TestBundles.all(),
                    PlanHarness.NOW);
            for (FilledConversation c : plan.conversations()) {
                corrections += (int) c.messages().stream().filter(m -> m.body().startsWith("*")).count();
            }
        }
        assertTrue(corrections > 0, "no thread of six plans holds a correction, so no slip was made");
    }

    /** The messages of the threads are no share of `G-CLOCK` (more than 5 percent of the logged instants on an exact minute). */
    @Test
    void theMessagesOfAPlanAreOnNoExactMinuteInExcess() {
        long exact = 0;
        long total = 0;
        for (int s = 30; s < 36; s++) {
            ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(s, s), TestPool.random(30_000, Seed.of(17, 17)), TestBundles.all(),
                    PlanHarness.NOW);
            for (SmsThread t : plan.people().threads()) {
                for (var m : t.messages()) {
                    total++;
                    exact += m.at().getEpochSecond() % 60 == 0 && m.at().getNano() == 0 ? 1 : 0;
                }
            }
        }
        assertTrue(total > 0, "no message, so nothing was checked");
        assertTrue(exact * 100 <= total * 5, exact + " of " + total + " thread messages are on an exact minute");
    }

    @Test
    void rollForwardSaysOnlyWhatTheReserveHolds() {
        ContentPlan plan = PlanHarness.build(Profiles.full(), Seed.of(13, 13), TestPool.random(30_000, Seed.of(17, 17)), TestBundles.all(),
                PlanHarness.NOW);
        assertFalse(plan.reserve().isEmpty(), "no reserve, so nothing was checked");
        Set<String> texts = new HashSet<>();
        plan.reserve().forEach(c -> c.messages().forEach(m -> texts.add(m.body())));
        ContentSnapshot snap = new ContentSnapshot(plan.persona(), PlanHarness.NOW.minus(Duration.ofDays(60)), plan.people().contacts());
        int sms = 0;
        for (RollForwardEvent e : RollForward.plan(snap, PlanHarness.NOW, Seed.of(1, 1), plan.reserve()).events()) {
            if (e.kind().equals("SMS")) {
                assertTrue(texts.contains(e.detail().split("\\|", 3)[2]), e.detail());
                sms++;
            }
        }
        assertTrue(sms > 0);
        assertTrue(RollForward.plan(snap, PlanHarness.NOW, Seed.of(1, 1), List.of()).events().stream().noneMatch(e -> e.kind().equals("SMS")));
    }
}
