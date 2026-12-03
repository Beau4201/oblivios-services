// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.world.WorldBuilder;

/** What keeps the persona busy at a moment: the events of a chronicle that take time, not the ones that mark days. */
public final class Availability {
    /** The look at the phone before sleeping or on waking that is no sleep; {@code [assumption]}. */
    public static final Duration SLEEP_EDGE = Duration.ofMinutes(30);
    /** {@link #awake} follows at most this many overlapping sleeps; more than a night and a day sleep is not expected. */
    private static final int MOST_SLEEPS_IN_A_ROW = 4;
    /** No event that takes time is longer than this, so a search goes back no further. */
    private static final Duration LONGEST = Duration.ofDays(2);

    private final List<Event> busy;

    Availability(List<Event> events) {
        // an event that ends when it starts, as one done on the phone does, takes no time
        busy = events.stream().filter(e -> !e.kind().marksDays() && e.end().isAfter(e.start()))
                .sorted(Comparator.comparing(Event::start)).toList();
    }

    public Optional<Block> at(Instant t) {
        return event(t, e -> true).map(e -> new Block(e.kind(), LocalTime.ofInstant(e.start(), e.zone()),
                LocalTime.ofInstant(e.end(), e.zone()), e.placeId(), e.people(), e.origin()));
    }

    public boolean asleep(Instant t) {
        return event(t, e -> e.kind() == EventKind.SLEEP).isPresent();
    }

    /**
     * Whether {@code t} lies in one sleep and further than {@code edge} from both its ends: a look at the phone just before
     * sleeping or just after waking is no sleep. The rule {@code T-ASLEEP} judges by the same edge.
     */
    public boolean asleepWithin(Instant t, Duration edge) {
        return sleepAround(t, edge).isPresent();
    }

    public Instant awake(Instant t, RandomGenerator r) {
        // sleeps may overlap (a night worker's day sleep and the night's), so the end of one can lie in the next
        Instant at = t;
        for (int i = 0; i < MOST_SLEEPS_IN_A_ROW; i++) {
            Optional<Event> sleep = sleepAround(at, SLEEP_EDGE);
            if (sleep.isEmpty()) {
                return at;
            }
            at = sleep.get().end().plus(SLEEP_EDGE).plusSeconds(r.nextLong(SLEEP_EDGE.getSeconds()));
        }
        return at;
    }

    public Instant awakeBefore(Instant t, RandomGenerator r) {
        Instant at = t;
        for (int i = 0; i < MOST_SLEEPS_IN_A_ROW; i++) {
            Optional<Event> sleep = sleepAround(at, SLEEP_EDGE);
            if (sleep.isEmpty()) {
                return at;
            }
            at = sleep.get().start().minus(SLEEP_EDGE).minusSeconds(r.nextLong(Duration.ofHours(1).getSeconds()));
        }
        return at;
    }

    /** The sleep {@code T-ASLEEP} judges by: one that holds {@code t} further than the edge from both its ends. */
    private Optional<Event> sleepAround(Instant t, Duration edge) {
        return event(t, e -> e.kind() == EventKind.SLEEP && t.isAfter(e.start().plus(edge)) && t.isBefore(e.end().minus(edge)));
    }

    public boolean free(Instant t) {
        return event(t, e -> true).isEmpty();
    }

    /** Whether nothing takes any part of the time from {@code from} up to {@code to}. */
    public boolean free(Instant from, Instant to) {
        // the events that start before `to` are the first `high`; of those only ones within LONGEST before `from` can reach it
        int low = 0;
        int high = busy.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (busy.get(middle).start().isBefore(to)) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        for (int i = low - 1; i >= 0 && !busy.get(i).start().isBefore(from.minus(LONGEST)); i--) {
            if (busy.get(i).end().isAfter(from)) {
                return false;
            }
        }
        return true;
    }

    /** The place of what the persona does at {@code t}; home where nothing says another. */
    public String placeAt(Instant t) {
        return event(t, e -> true).map(Event::placeId).filter(id -> !id.isEmpty()).orElse(WorldBuilder.HOME);
    }

    private Optional<Event> event(Instant t, Predicate<Event> wanted) {
        int low = 0;
        int high = busy.size();
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (busy.get(middle).start().isAfter(t)) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        for (int i = low - 1; i >= 0 && !busy.get(i).start().isBefore(t.minus(LONGEST)); i--) {
            if (busy.get(i).end().isAfter(t) && wanted.test(busy.get(i))) {
                return Optional.of(busy.get(i));
            }
        }
        return Optional.empty();
    }
}
