// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.origin.Origin;

class AvailabilityTest {
    private static final Instant T0 = Instant.parse("2026-03-01T00:00:00Z");
    private static final ZoneId ZONE = ZoneId.of("Europe/Amsterdam");

    private static Event event(String id, EventKind kind, Instant start, Instant end) {
        return new Event(id, kind, start, end, ZONE, "", List.of(), Event.Layer.ROUTINE, Set.of(), Map.of(), Origin.world("self"));
    }

    private static Instant at(long minutes) {
        return T0.plus(Duration.ofMinutes(minutes));
    }

    @Test
    void freeBetweenTwoMomentsFollowsTheEventsThatTakeTime() {
        Availability a = new Availability(List.of(event("w", EventKind.WORK, at(540), at(1020)), event("t", EventKind.TRIP, at(0), at(5000))));
        assertTrue(a.free(at(0), at(540)), "an event that starts when the span ends is not in it");
        assertFalse(a.free(at(539), at(541)));
        assertFalse(a.free(at(1019), at(1100)));
        assertTrue(a.free(at(1020), at(1100)), "an event that ends when the span starts is not in it");
        assertTrue(a.free(at(100), at(100)), "an empty span holds nothing");
    }

    /** Asleep within the edge of one sleep, as the sleeps that {@code awake} steps over: two sleeps never add up. */
    @Test
    void asleepWithinReadsOneSleep() {
        java.time.Duration edge = Availability.SLEEP_EDGE;
        Availability a = new Availability(List.of(event("a", EventKind.SLEEP, at(0), at(240)), event("b", EventKind.SLEEP, at(260), at(500))));
        assertTrue(a.asleepWithin(at(120), edge));
        assertFalse(a.asleepWithin(at(250), edge), "awake between two sleeps");
        assertFalse(a.asleepWithin(at(30), edge), "on the edge of its start");
        assertFalse(a.asleepWithin(at(210), edge), "on the edge of its end");
        assertTrue(a.asleepWithin(at(31), edge));
        assertEquals(at(250), a.awake(at(250), new Random(1)));
    }

    @Test
    void freeBetweenTwoMomentsEqualsAScanOfEveryEvent() {
        Random r = new Random(11);
        List<Event> events = new ArrayList<>();
        for (int i = 0; i < 400; i++) {
            long start = r.nextInt(60 * 24 * 90);
            long length = r.nextInt(10) == 0 ? 60 * 24 + r.nextInt(60 * 24) : r.nextInt(600); // some run longer than a day, none beyond two
            events.add(event("e" + i, EventKind.values()[r.nextInt(EventKind.values().length)], at(start), at(start + length)));
        }
        Availability a = new Availability(events);
        List<Event> busy = events.stream().filter(e -> !e.kind().marksDays() && e.end().isAfter(e.start())).toList();
        for (int i = 0; i < 5000; i++) {
            long from = r.nextInt(60 * 24 * 90);
            long to = from + r.nextInt(60 * 24);
            boolean scan = busy.stream().noneMatch(e -> e.start().isBefore(at(to)) && e.end().isAfter(at(from)));
            assertEquals(scan, a.free(at(from), at(to)), "from " + from + " to " + to);
        }
    }
}
