// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.pool.AgeBand;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.PoolMessage;
import org.oblivios.decoy.content.pool.PoolSide;
import org.oblivios.decoy.content.pool.ThreadMatch;
import org.oblivios.decoy.content.style.StyleVector.Register;

class RollForwardTest {
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");
    private static final Instant LAST = NOW.minus(Duration.ofDays(14));

    private static PoolConversation conversation(String id, Relation relation, AgeBand age, Gender gender, String mix, String... texts) {
        List<PoolMessage> messages = new ArrayList<>();
        for (int i = 0; i < texts.length; i++) {
            messages.add(new PoolMessage(0, 720 + 7 * i, i % 2 == 0 ? 'A' : 'B', texts[i]));
        }
        return new PoolConversation(id, "t", "nl", null,
                List.of(new PoolSide('A', null, new AgeBand(30, 40), Gender.FEMALE, Register.CASUAL),
                        new PoolSide('B', relation, age, gender, Register.CASUAL)),
                List.of("daily"), Set.of(), mix, messages);
    }

    private static PoolConversation friendly(String id, Relation relation) {
        return conversation(id, relation, new AgeBand(30, 40), Gender.FEMALE, "", id + " a", id + " lang midden", id + " c");
    }

    private static final ThreadMatch MATCH = new ThreadMatch(List.of(
            conversation("p-friend", Relation.FRIEND, new AgeBand(30, 40), Gender.FEMALE, "", "vriend een", "vriend twee", "vriend drie"),
            conversation("p-parent", Relation.PARENT, new AgeBand(30, 40), Gender.FEMALE, "", "ouder een", "ouder twee", "ouder drie")));

    private static List<PoolConversation> later(int friends, int parents) {
        List<PoolConversation> out = new ArrayList<>();
        for (int i = 0; i < friends; i++) {
            out.add(friendly("f" + i, Relation.FRIEND));
        }
        for (int i = 0; i < parents; i++) {
            out.add(friendly("q" + i, Relation.PARENT));
        }
        return out;
    }

    private static List<ThreadSeen> threads(String... extraFriendBodies) {
        List<String> friend = new ArrayList<>(List.of("vriend een", "vriend twee"));
        friend.addAll(List.of(extraFriendBodies));
        return List.of(new ThreadSeen("c1", LAST, friend), new ThreadSeen("c2", LAST, List.of("ouder een", "ouder twee")),
                new ThreadSeen("c3", LAST, List.of("zomaar", "iets")));
    }

    private static ContentSnapshot snapshot(Instant latest) {
        return new ContentSnapshot(ZONE, latest, List.of(new ContentSnapshot.Callee("c1", false),
                new ContentSnapshot.Callee("c2", false), new ContentSnapshot.Callee("c3", true)));
    }

    private static RollForwardPlan plan(Instant latest, long seed, List<ThreadSeen> threads, List<PoolConversation> later) {
        return RollForward.plan(snapshot(latest), NOW, Seed.of(seed, 9), threads, MATCH, later);
    }

    private static List<RollForwardEvent> sms(RollForwardPlan plan) {
        return plan.events().stream().filter(e -> e.kind().equals("SMS")).toList();
    }

    private static long calls(RollForwardPlan plan) {
        return plan.events().stream().filter(e -> e.kind().equals("CALL")).count();
    }

    private static String[] parts(RollForwardEvent e) {
        return e.detail().split("\\|", 3);
    }

    @Test
    void messagesGoToAMatchedThreadOfTheSameRelation() {
        int seen = 0;
        for (long seed = 0; seed < 50; seed++) {
            for (RollForwardEvent e : sms(plan(LAST, seed, threads(), later(12, 4)))) {
                assertEquals(parts(e)[0].equals("c1") ? "f" : "q", parts(e)[2].substring(0, 1), e.detail());
                assertTrue(parts(e)[0].equals("c1") || parts(e)[0].equals("c2"), e.detail());
                seen++;
            }
        }
        assertTrue(seen > 0);
    }

    @Test
    void aThreadWithoutAMatchGetsNone() {
        List<ThreadSeen> unmatched = List.of(new ThreadSeen("c3", LAST, List.of("zomaar", "iets")));
        assertEquals(List.of(), sms(plan(LAST, 1, unmatched, later(12, 4))));
    }

    @Test
    void eventsLieAfterTheLatestAndBeforeNow() {
        for (long seed = 0; seed < 500; seed++) {
            for (RollForwardEvent e : plan(LAST, seed, threads(), later(12, 4)).events()) {
                assertTrue(e.when().isAfter(LAST), "at or before the latest, seed " + seed + ": " + e);
                assertFalse(e.when().isAfter(NOW), "in the future, seed " + seed + ": " + e);
                LocalTime time = e.when().atZone(ZONE).toLocalTime();
                assertTrue(!time.isBefore(LocalTime.of(7, 30)) && time.isBefore(LocalTime.of(22, 32)), "seed " + seed + ": " + e);
            }
        }
    }

    @Test
    void noEventLandsOnTheLatestEventToTheMinute() {
        // a draw can hit the very minute of the latest event; thousands of plans make that happen
        Instant latest = NOW.minus(Duration.ofDays(40));
        for (long seed = 0; seed < 8000; seed++) {
            for (RollForwardEvent e : plan(latest, seed, List.of(), List.of()).events()) {
                assertTrue(e.when().isAfter(latest), "at or before the latest, seed " + seed + ": " + e);
            }
        }
    }

    @Test
    void anExchangeStaysWhole() {
        for (long seed = 0; seed < 200; seed++) {
            List<RollForwardEvent> events = sms(plan(LAST, seed, threads(), later(12, 4)));
            assertFalse(events.isEmpty(), "seed " + seed);
            for (String contact : List.of("c1", "c2")) {
                List<RollForwardEvent> thread = events.stream().filter(e -> parts(e)[0].equals(contact)).toList();
                assertEquals(0, thread.size() % 3, "seed " + seed);
                for (int i = 0; i < thread.size(); i += 3) {
                    String id = parts(thread.get(i))[2].split(" ")[0];
                    List<String> got = thread.subList(i, i + 3).stream().map(e -> parts(e)[1] + " " + parts(e)[2]).toList();
                    assertEquals(List.of("OUT " + id + " a", "IN " + id + " lang midden", "OUT " + id + " c"), got, "seed " + seed);
                    for (int k = i + 1; k < i + 3; k++) {
                        long seconds = Duration.between(thread.get(k - 1).when(), thread.get(k).when()).getSeconds();
                        assertTrue(seconds > 6 * 60 && seconds < 8 * 60, "seed " + seed + ": gap of " + seconds);
                    }
                }
            }
        }
    }

    @Test
    void anExchangeAlreadyInAThreadIsNotUsedAgain() {
        for (long seed = 0; seed < 100; seed++) {
            for (RollForwardEvent e : sms(plan(LAST, seed, threads("f0 lang midden"), later(2, 0)))) {
                assertTrue(parts(e)[2].startsWith("f1 "), e.detail());
            }
        }
    }

    @Test
    void noExchangeTwiceInOnePlan() {
        for (long seed = 0; seed < 100; seed++) {
            List<String> texts = sms(plan(NOW.minus(Duration.ofDays(60)), seed, threads(), later(12, 4))).stream()
                    .map(e -> parts(e)[2]).toList();
            assertEquals(texts.size(), texts.stream().distinct().count(), "seed " + seed + ": " + texts);
        }
    }

    @Test
    void aYearStaysUnderTheCap() {
        Instant year = NOW.minus(Duration.ofDays(365));
        for (long seed = 0; seed < 20; seed++) {
            int many = sms(plan(year, seed, threads(), later(100, 0))).size();
            assertTrue(many >= 55 && many <= 65, "seed " + seed + ": " + many);
            assertEquals(12, sms(plan(year, seed, threads(), later(4, 0))).size(), "seed " + seed);
            assertTrue(calls(plan(year, seed, threads(), later(4, 0))) <= 40);
        }
    }

    @Test
    void aClockMovedBackAddsNothing() {
        assertEquals(List.of(), plan(NOW.plus(Duration.ofDays(3)), 1, threads(), later(12, 4)).events());
        assertEquals(List.of(), plan(NOW, 1, threads(), later(12, 4)).events());
    }

    @Test
    void otherGenderOrAgeNeedsMixAny() {
        List<PoolConversation> man = List.of(conversation("m0", Relation.FRIEND, new AgeBand(30, 40), Gender.MALE, "", "x", "y"));
        List<PoolConversation> old = List.of(conversation("o0", Relation.FRIEND, new AgeBand(60, 70), Gender.FEMALE, "", "x", "y"));
        List<PoolConversation> any = List.of(conversation("a0", Relation.FRIEND, new AgeBand(60, 70), Gender.MALE, "any", "x", "y"));
        assertEquals(List.of(), sms(plan(LAST, 1, threads(), man)));
        assertEquals(List.of(), sms(plan(LAST, 1, threads(), old)));
        assertEquals(2, sms(plan(LAST, 1, threads(), any)).size());
    }

    @Test
    void anExchangeOfAnotherLanguageIsNotUsed() {
        PoolConversation source = friendly("f0", Relation.FRIEND);
        PoolConversation english = new PoolConversation(source.id(), source.situation(), "en", null, source.sides(), source.topics(),
                source.requires(), source.mix(), source.messages());
        assertEquals(3, sms(plan(LAST, 1, threads(), List.of(source))).size());
        assertEquals(List.of(), sms(plan(LAST, 1, threads(), List.of(english))));
    }

    @Test
    void theSameSeedGivesTheSamePlan() {
        assertEquals(plan(LAST, 1, threads(), later(12, 4)), plan(LAST, 1, threads(), later(12, 4)));
        assertNotEquals(plan(LAST, 1, threads(), later(12, 4)), plan(LAST, 2, threads(), later(12, 4)));
    }

    @Test
    void callsNeedNoThread() {
        ContentSnapshot snap = new ContentSnapshot(ZONE, NOW.minus(Duration.ofDays(60)), List.of(new ContentSnapshot.Callee("7", false)));
        RollForwardPlan plan = RollForward.plan(snap, NOW, Seed.of(9, 9), List.of(), MATCH, List.of());
        assertTrue(calls(plan) >= 10, "calls " + calls(plan));
        assertEquals(plan.events().size(), calls(plan));
        for (RollForwardEvent e : plan.events()) {
            assertEquals("7", parts(e)[0]);
        }
    }

    @Test
    void noContactsNoEvents() {
        ContentSnapshot empty = new ContentSnapshot(ZONE, LAST, List.of());
        assertEquals(List.of(), RollForward.plan(empty, NOW, Seed.of(9, 9), threads(), MATCH, later(12, 4)).events());
    }
}
