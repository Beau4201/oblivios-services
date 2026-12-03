// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.check.Checks;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.harness.PlanHarness;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.plan.ContentPlan;
import org.oblivios.decoy.content.world.Habits;
import org.oblivios.decoy.content.world.World;

/** The call log and the voicemail as views of the chronicle. */
class CallsTest {
    private static final int PLANS = 12;
    private static final List<ContentPlan> BUILT = new ArrayList<>();

    @BeforeAll
    static void build() {
        for (int n = 0; n < PLANS; n++) {
            BUILT.add(PlanHarness.plan(Profiles.full(), Seed.of(n, 311L * n + 1)));
        }
    }

    private static Set<String> contactNumbers(ContentPlan p) {
        return p.people().savedNumbers();
    }

    private static Event cause(ContentPlan p, Origin o) {
        assertEquals(Origin.Kind.EVENT, o.kind(), "not caused by an event: " + o);
        return p.chronicle().event(o.id()).orElseThrow(() -> new AssertionError("no such event: " + o.id()));
    }

    @Test
    void everyCallComesFromTheChronicle() {
        for (ContentPlan p : BUILT) {
            for (Call c : p.people().calls()) {
                Event e = cause(p, c.origin());
                assertTrue(e.kind() == EventKind.CALL || e.kind() == EventKind.DELIVERY, c + " from " + e);
                assertFalse(c.at().isBefore(e.start().minus(Duration.ofHours(1))), c + " long before " + e);
            }
            Set<String> shown = p.people().calls().stream().map(c -> c.origin().id()).collect(Collectors.toSet());
            List<Event> calls = p.chronicle().events().stream().filter(e -> e.kind() == EventKind.CALL).toList();
            long missing = calls.stream().filter(e -> !shown.contains(e.id())).count();
            // a call that a longer one pushes into busy time or past now is left out
            assertTrue(missing * 50 <= calls.size(), missing + " of " + calls.size() + " call events are not in the log");
        }
    }

    /** The entry of a call that rang in a sleep; a call back is outgoing and made awake. */
    private static boolean rangAtNight(ContentPlan p, Call c) {
        return c.type() != CallType.OUTGOING && cause(p, c.origin()).night();
    }

    @Test
    void aNightCallIsMissedOrSometimesAnsweredAndLeavesItsStay() {
        int missed = 0;
        int answered = 0;
        for (ContentPlan p : BUILT) {
            Instant kept = p.chronicle().now().minus(Duration.ofDays(27));
            for (Call c : p.people().calls()) {
                if (!rangAtNight(p, c)) {
                    continue;
                }
                assertTrue(p.chronicle().availability().asleep(c.at()), "a night call by day: " + c);
                missed += c.type() == CallType.MISSED ? 1 : 0;
                answered += c.type() == CallType.INCOMING ? 1 : 0;
                if (c.type() == CallType.INCOMING && c.at().isAfter(kept)) {
                    assertTrue(p.usage().sessions().stream().anyMatch(s -> s.pkg().equals(SystemApps.DIALER)
                            && s.origin().equals(c.origin())), "no stay of the dialer: " + c);
                }
            }
        }
        assertTrue(answered > 0 && missed > answered, missed + " missed and " + answered + " answered");
    }

    @Test
    void callsLieInsideAvailability() {
        for (ContentPlan p : BUILT) {
            Availability free = p.chronicle().availability();
            Instant before = Instant.MIN;
            for (Call c : p.people().calls()) {
                assertTrue(free.free(c.at()) || rangAtNight(p, c), "a call while busy: " + c);
                assertTrue(c.at().isBefore(p.chronicle().now()), c.toString());
                assertFalse(c.at().isBefore(p.chronicle().phoneStart()), c.toString());
                assertFalse(c.at().isBefore(before), "two calls at once: " + c);
                before = c.at().plusSeconds(c.durationSeconds());
            }
        }
    }

    /**
     * C-CLOSENESS, seed 970 of the 1000-seed run: the call to a close friend was pushed by a long call into busy time and
     * left out of the log, though the chronicle (and the placer of the closest calls) counted it.
     */
    @Test
    void aCallThatALongerOnePushesIntoBusyTimeMovesOnAndDoesNotVanish() {
        ContentPlan p = BUILT.get(0);
        var people = p.world().people().stream().filter(x -> x.phone() != null).toList();
        Chronicle c = p.chronicle();
        Instant first = c.now().minus(Duration.ofDays(10)).truncatedTo(ChronoUnit.DAYS).plus(Duration.ofHours(12));
        Event a = new Event("a", EventKind.CALL, first, first, c.zone(), "", List.of(people.get(0).id()), Event.Layer.SMALL,
                Set.of(Trace.CALL), Map.of(), Origin.world(people.get(0).id()));
        Event b = new Event("b", EventKind.CALL, first.plusSeconds(20), first.plusSeconds(20), c.zone(), "",
                List.of(people.get(1).id()), Event.Layer.SMALL, Set.of(Trace.CALL), Map.of(), Origin.world(people.get(1).id()));
        // busy from 10 seconds after the first call: the second call, due 20 seconds after it, is pushed behind it into this
        Event block = new Event("block", EventKind.WORK, first.plusSeconds(10), first.plus(Duration.ofHours(6)), c.zone(), "",
                List.of(), Event.Layer.ROUTINE, Set.of(), Map.of(), Origin.world("test"));
        Chronicle only = new Chronicle(List.of(a, b, block), c.routine(), List.of(), c.phoneStart(), c.now(), c.zone());
        List<Call> calls = CallLog.of(p.world(), only, PhoneNumbers.of("NL"), Draws.of(Seed.of(1, 2))).calls();
        Call second = calls.stream().filter(x -> x.origin().id().equals("b")).findFirst()
                .orElseThrow(() -> new AssertionError("the call of event b vanished from " + calls));
        assertTrue(only.availability().free(second.at()), "the moved call lies in busy time: " + second);
    }

    @Test
    void outgoingUnansweredIsZeroSeconds() {
        int unanswered = 0;
        int outgoing = 0;
        for (ContentPlan p : BUILT) {
            for (Call c : p.people().calls()) {
                if (c.type() == CallType.MISSED || c.type() == CallType.REJECTED || c.type() == CallType.BLOCKED) {
                    assertEquals(0, c.durationSeconds(), c.toString());
                }
                if (c.type() == CallType.INCOMING) {
                    assertTrue(c.durationSeconds() > 0, c.toString());
                }
                if (c.type() == CallType.OUTGOING) {
                    outgoing++;
                    unanswered += c.durationSeconds() == 0 ? 1 : 0;
                }
            }
        }
        double share = (double) unanswered / outgoing;
        assertTrue(share > 0.05 && share < 0.5, "unanswered outgoing calls: " + share);
    }

    private static CallLog log(ContentPlan p, double callBackShare) {
        World w = p.world();
        Habits h = w.habits();
        Habits next = new Habits(h.labels(), h.savesInternational(), h.calendarShare(), h.photoShare(), h.screenshots(),
                h.paymentTexts(), callBackShare, h.unreadShare(), h.dnd(), h.fontScale(), h.renamesDevice(),
                h.contactGroups(), h.favourites(), h.duplicateContact(), h.contactRingtone(), h.notes(), h.rhythm(), h.rankExponent(), h.activity(), h.tidiness(),
                h.origin());
        World with = new World(w.self(), w.people(), w.pets(), w.places(), w.choices(), next);
        return CallLog.of(with, p.chronicle(), PhoneNumbers.of("NL"), Draws.of(Seed.of(1, 2)));
    }

    /** {missed calls from a number that can be called, those with an outgoing call to it within 13 hours}. */
    private static int[] calledBack(List<Call> calls, Set<String> numbers) {
        int[] out = new int[2];
        for (Call missed : calls) {
            if (missed.type() == CallType.MISSED && numbers.contains(missed.number())) {
                out[0]++;
                out[1] += calls.stream().anyMatch(c -> c.type() == CallType.OUTGOING && c.number().equals(missed.number())
                        && c.at().isAfter(missed.at()) && c.at().isBefore(missed.at().plus(Duration.ofHours(13)))) ? 1 : 0;
            }
        }
        return out;
    }

    @Test
    void missedCallsAreCalledBackByHabit() {
        int[] always = new int[2];
        for (ContentPlan p : BUILT) {
            int[] a = calledBack(log(p, 1).calls(), contactNumbers(p));
            always[0] += a[0];
            always[1] += a[1];
            // a call back is the outgoing call that has the cause of the missed one; other calls to the number are not
            List<Call> never = log(p, 0).calls();
            Set<Origin> missed = never.stream().filter(c -> c.type() == CallType.MISSED).map(Call::origin)
                    .collect(Collectors.toSet());
            assertTrue(never.stream().noneMatch(c -> c.type() == CallType.OUTGOING && missed.contains(c.origin())),
                    "a call back by a persona that never calls back");
        }
        assertTrue(always[0] > 50, "missed calls " + always[0]);
        assertTrue(always[1] > 0.85 * always[0], always[1] + " of " + always[0] + " called back by a persona that always does");
    }

    @Test
    void voicemailFollowsItsMissedCall() {
        int seen = 0;
        for (ContentPlan p : BUILT) {
            for (Voicemail m : p.people().voicemails()) {
                seen++;
                assertTrue(p.people().calls().stream().anyMatch(c -> c.type() == CallType.MISSED
                        && c.number().equals(m.fromNumber()) && c.origin().equals(m.origin()) && c.at().isBefore(m.at())
                        && Duration.between(c.at(), m.at()).compareTo(Duration.ofMinutes(1)) <= 0),
                        "no missed call within a minute before " + m);
                assertTrue(m.seconds() > 0 && m.seconds() <= 180, m.toString());
                assertTrue(m.at().isBefore(p.chronicle().now()), m.toString());
            }
        }
        assertTrue(seen > 0, "no voicemail at all");
    }

    @Test
    void callsToNonContactsHaveACause() {
        int landlines = 0;
        int hidden = 0;
        int blocked = 0;
        for (ContentPlan p : BUILT) {
            Set<String> contacts = contactNumbers(p);
            for (Call c : p.people().calls()) {
                if (c.presentation() != Call.Presentation.ALLOWED) {
                    hidden++;
                    assertEquals("", c.number(), "a hidden number is not stored: " + c);
                    assertTrue(c.type() != CallType.OUTGOING, "an outgoing call names its number: " + c);
                } else if (!contacts.contains(c.number())) {
                    Event e = cause(p, c.origin());
                    assertTrue(e.people().isEmpty(), "a contact's call under another number: " + c + " of " + e);
                    landlines += e.placeId().isEmpty() || e.kind() == EventKind.DELIVERY ? 0 : 1;
                }
                if (c.type() == CallType.BLOCKED) {
                    blocked++;
                    assertTrue(p.people().blocked().contains(c.number()), "blocked and not in the list: " + c);
                }
            }
            assertTrue(Collections.disjoint(p.people().blocked(), contacts), "a contact is blocked");
        }
        assertTrue(landlines > 0, "no call with a practice or shop");
        assertTrue(hidden > 0, "no hidden number");
        assertTrue(blocked > 0, "no blocked call");
    }

    @Test
    void instantsHaveMilliseconds() {
        for (ContentPlan p : BUILT) {
            long whole = p.people().calls().stream().filter(c -> c.at().getNano() == 0).count();
            assertTrue(whole * 20 < p.people().calls().size(), whole + " calls on a whole second");
        }
    }

    @Test
    void monthlyMinutesStayInTheRange() {
        Spreads s = Spreads.load("NL");
        for (ContentPlan p : BUILT) {
            double months = ChronoUnit.DAYS.between(p.chronicle().phoneStart(), p.chronicle().now()) / 30.0;
            double minutes = p.people().calls().stream().mapToInt(Call::durationSeconds).sum() / 60.0 / months;
            assertTrue(minutes >= s.value("calls.minutes.perMonth.low") && minutes <= s.value("calls.minutes.perMonth.high"),
                    "minutes a month: " + minutes);
        }
    }

    @Test
    void topContactsGetTheirShare() {
        // the mean of a dozen personas moves by more than the width of the bounds, so this one reads fifty
        List<ContentPlan> many = new ArrayList<>(BUILT);
        for (int n = PLANS; n < 50; n++) {
            many.add(PlanHarness.plan(Profiles.full(), Seed.of(n, 311L * n + 1)));
        }
        Set<String> off = new java.util.HashSet<>(Checks.ids());
        off.remove("N-SHARE");
        assertEquals(List.of(), Checks.population(many.stream().map(PhoneViews::of).toList(),
                many.stream().map(ContentPlan::persona).toList(), off));
    }

    @Test
    void sameDrawsSameCalls() {
        assertEquals(log(BUILT.get(0), 0.7), log(BUILT.get(0), 0.7));
    }
}
