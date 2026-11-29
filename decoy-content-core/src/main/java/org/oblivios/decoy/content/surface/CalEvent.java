// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;

/**
 * One entry of the calendar as the store keeps it. An all-day entry starts at a midnight of UTC and ends at the next
 * one; {@code recurrence} is an RRULE ({@link #YEARLY} for a birthday) or empty; {@code place} and {@code description}
 * are empty where the entry has none; {@code organizer} is the label of the person who invited, or null.
 * {@code presumes} are the facts of the persona that the title presumes, tagged by the line it was written from
 * (F-PRESUMES).
 */
public record CalEvent(String title, Instant start, Instant end, boolean allDay, String place, String description,
        List<Integer> remindersMinutes, String recurrence, String organizer, Set<Fact> presumes, Origin origin)
        implements Sourced {
    /** The rule of a birthday: once a year, on the day. */
    public static final String YEARLY = "FREQ=YEARLY";

    public CalEvent {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(end, "end");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(recurrence, "recurrence");
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("calendar entry: ends before it starts");
        }
        remindersMinutes = List.copyOf(remindersMinutes);
        presumes = Set.copyOf(presumes.isEmpty() ? EnumSet.noneOf(Fact.class) : EnumSet.copyOf(presumes));
    }

    /** Whether the entry repeats every year, as the entries of the birthdays do. */
    public boolean yearly() {
        return YEARLY.equals(recurrence);
    }
}
