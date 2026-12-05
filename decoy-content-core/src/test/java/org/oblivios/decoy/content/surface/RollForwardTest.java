// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;

class RollForwardTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");

    private static CountryPack nl() {
        return Packs.forDevice("NL", ZONE, Locale.ROOT).pack();
    }

    private record Setup(Persona persona, People people) {}

    private static Setup setup(long n) {
        Persona p = org.oblivios.decoy.content.TestSetup.derive(Seed.of(n, 1), PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZONE, Locale.forLanguageTag("nl-NL"))), 2026);
        List<MonthCount> months = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            months.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(29 - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        org.oblivios.decoy.content.TestSetup.Told told = org.oblivios.decoy.content.TestSetup.tell(p,
                VolumeModel.fromCounts(new VolumeCounts(months), org.oblivios.decoy.content.Draws.of(Seed.of(n, 2))), nl(), NOW, org.oblivios.decoy.content.Draws.of(Seed.of(n, 3)),
                org.oblivios.decoy.content.Draws.of(Seed.of(n, 4)));
        return new Setup(p, told.people());
    }

    // ---- roll-forward ---------------------------------------------------------------------------------------

    private static ContentSnapshot snapshot(Setup s, Instant latestEvent) {
        return new ContentSnapshot(ZONE, latestEvent, callees(s.people().contacts()));
    }

    /** What the platform reads back: the contacts that have a number, by id and star. */
    private static List<ContentSnapshot.Callee> callees(List<Contact> contacts) {
        return contacts.stream().filter(c -> !c.numbers().isEmpty())
                .map(c -> new ContentSnapshot.Callee(c.id(), c.starred())).toList();
    }

    @Test
    void callsNeedNeitherAProfileNorAReserve() {
        ContentSnapshot snap = new ContentSnapshot(ZONE, NOW.minus(Duration.ofDays(60)), List.of(new ContentSnapshot.Callee("7", false)));
        RollForwardPlan plan = RollForward.plan(snap, NOW, Seed.of(9, 9), List.of());
        assertTrue(count(plan, "CALL") >= 10, "calls " + count(plan, "CALL"));
        assertEquals(plan.events().size(), count(plan, "CALL"));
        for (RollForwardEvent e : plan.events()) {
            assertEquals("7", e.detail().split("\\|")[0]);
        }
    }

    /** Eight rewritten conversations of twenty messages with the first contacts, each text naming its contact. */
    private static List<FilledConversation> reserve(Setup s) {
        List<FilledConversation> out = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Contact c = s.people().contacts().get(i);
            List<SmsMessage> m = new ArrayList<>();
            Instant base = NOW.minus(Duration.ofDays(100));
            for (int k = 0; k < 20; k++) {
                m.add(org.oblivios.decoy.content.check.RuleFixtures.sms(base.plus(Duration.ofMinutes(3L * k)), k % 2 == 1,
                        "see you soon " + c.label().split(" ")[0] + " " + k, null));
            }
            out.add(new FilledConversation("r" + i, "test", null, List.of(c.id()), Set.of(), m, true));
        }
        return out;
    }

    private static long count(RollForwardPlan plan, String kind) {
        return plan.events().stream().filter(e -> e.kind().equals(kind)).count();
    }

    @Test
    void rollForwardAddsOnlyAfterLastEvent() {
        Setup s = setup(1);
        Instant last = NOW.minus(Duration.ofDays(30));
        Set<String> ids = s.people().contacts().stream().map(Contact::id).collect(Collectors.toSet());
        RollForwardPlan plan = RollForward.plan(snapshot(s, last), NOW, Seed.of(9, 9), reserve(s));
        assertTrue(count(plan, "CALL") >= 1 && count(plan, "SMS") >= 1, "events " + plan.events().size());
        for (RollForwardEvent e : plan.events()) {
            assertTrue(e.when().isAfter(last), "not after the last event: " + e);
            assertFalse(e.when().isAfter(NOW), "in the future: " + e);
            assertTrue(ids.contains(e.detail().split("\\|")[0]), "unknown contact in " + e);
        }
    }

    @Test
    void longGapIsBounded() {
        Setup s = setup(1);
        for (int days : new int[] {180, 3650}) {
            RollForwardPlan plan = RollForward.plan(snapshot(s, NOW.minus(Duration.ofDays(days))), NOW, Seed.of(9, days), reserve(s));
            assertTrue(count(plan, "SMS") <= 60, days + " days: SMS " + count(plan, "SMS"));
            assertTrue(count(plan, "CALL") <= 40, days + " days: calls " + count(plan, "CALL"));
            assertEquals(plan.events().size(), count(plan, "SMS") + count(plan, "CALL"));
        }
        // a gap of 180 days is large enough to reach the caps, so the bound is the rule that holds the count
        RollForwardPlan plan = RollForward.plan(snapshot(s, NOW.minus(Duration.ofDays(180))), NOW, Seed.of(9, 180), reserve(s));
        assertTrue(count(plan, "SMS") >= 30 && count(plan, "CALL") >= 20);
    }

    @Test
    void noEventLandsOnTheLatestEventToTheMinute() {
        // a draw can hit the very minute of the latest event; thousands of plans make that happen
        Setup s = setup(1);
        Instant latest = NOW.minus(Duration.ofDays(40));
        ContentSnapshot snap = snapshot(s, latest);
        for (long n = 0; n < 8000; n++) {
            for (RollForwardEvent e : RollForward.plan(snap, NOW, Seed.of(n, 77), reserve(s)).events()) {
                assertTrue(e.when().isAfter(latest), "event at or before the latest event, seed " + n + ": " + e);
            }
        }
    }

    @Test
    void clockMovedBack() {
        Setup s = setup(1);
        RollForwardPlan plan = RollForward.plan(snapshot(s, NOW.plus(Duration.ofDays(3))), NOW, Seed.of(9, 9), reserve(s));
        assertTrue(plan.events().isEmpty());
    }

    @Test
    void noGapNoEvents() {
        Setup s = setup(1);
        assertTrue(RollForward.plan(snapshot(s, NOW), NOW, Seed.of(9, 9), reserve(s)).events().isEmpty());
        assertTrue(RollForward.plan(snapshot(s, NOW.minus(Duration.ofMinutes(20))), NOW, Seed.of(9, 9), reserve(s)).events().isEmpty());
    }

    @Test
    void noContactsNoEvents() {
        Setup s = setup(1);
        ContentSnapshot empty = new ContentSnapshot(ZONE, NOW.minus(Duration.ofDays(30)), List.of());
        assertTrue(RollForward.plan(empty, NOW, Seed.of(9, 9), reserve(s)).events().isEmpty());
    }

    @Test
    void eventsAreOrderedAndInWakingHours() {
        Setup s = setup(2);
        RollForwardPlan plan = RollForward.plan(snapshot(s, NOW.minus(Duration.ofDays(60))), NOW, Seed.of(5, 5), reserve(s));
        Instant previous = Instant.MIN;
        for (RollForwardEvent e : plan.events()) {
            assertFalse(e.when().isBefore(previous));
            previous = e.when();
            int hour = e.when().atZone(ZONE).getHour();
            assertTrue(hour >= 7 && hour <= 22, e + " at hour " + hour);
        }
    }

    @Test
    void rollForwardMessagesNameTheContactsOfTheStory() {
        Setup s = setup(1);
        Set<String> firstNames = s.people().contacts().stream().map(c -> c.label().split(" ")[0]).collect(Collectors.toSet());
        boolean named = false;
        for (long n = 0; n < 20; n++) {
            RollForwardPlan plan = RollForward.plan(snapshot(s, NOW.minus(Duration.ofDays(90))), NOW, Seed.of(n, 5), reserve(s));
            for (RollForwardEvent e : plan.events()) {
                named |= e.kind().equals("SMS") && firstNames.stream().anyMatch(f -> e.detail().split("\\|", 3)[2].contains(" " + f));
            }
        }
        assertTrue(named, "no roll-forward message names a contact");
    }

    @Test
    void rollForwardIsDeterministicPerFreshSeed() {
        Setup s = setup(1);
        ContentSnapshot snap = snapshot(s, NOW.minus(Duration.ofDays(45)));
        assertEquals(RollForward.plan(snap, NOW, Seed.of(1, 1), reserve(s)), RollForward.plan(snap, NOW, Seed.of(1, 1), reserve(s)));
        assertNotEquals(RollForward.plan(snap, NOW, Seed.of(1, 1), reserve(s)), RollForward.plan(snap, NOW, Seed.of(1, 2), reserve(s)));
    }
}
