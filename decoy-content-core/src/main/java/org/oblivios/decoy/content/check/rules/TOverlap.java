// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.oblivios.decoy.content.check.OriginRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.PlanStory;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.world.WorldBuilder;

/**
 * {@code T-OVERLAP}: two events that take the persona's time overlap while the persona is at two places. An event that
 * only marks days (a holiday, a trip, leave) takes no time, and an event that ends when it starts takes none either.
 * Two sleeps overlap whatever their place: nobody sleeps twice at once, also not at home. Both events are named as the
 * facts of the violation. An origin rule because the events are the chronicle, not a view;
 * the review reads it to refuse a moved event (plan Task 28).
 */
public final class TOverlap implements OriginRule {
    @Override
    public String id() {
        return "T-OVERLAP";
    }

    @Override
    public void check(PhoneViews v, PlanStory story, List<Violation> out) {
        List<Event> busy = story.chronicle().events().stream()
                .filter(e -> !e.kind().marksDays() && e.end().isAfter(e.start()))
                .sorted(Comparator.comparing(Event::start).thenComparing(Event::id)).toList();
        List<Event> open = new ArrayList<>();
        for (Event e : busy) {
            open.removeIf(o -> !o.end().isAfter(e.start()));
            for (Event o : open) {
                if (!place(o).equals(place(e)) || (o.kind() == EventKind.SLEEP && e.kind() == EventKind.SLEEP)) {
                    out.add(new Violation(id(), o.id() + " (" + o.kind() + " at " + place(o) + ") and " + e.id() + " ("
                            + e.kind() + " at " + place(e) + ") overlap", List.of(o.origin(), e.origin())));
                }
            }
            open.add(e);
        }
    }

    /** Where an event is: its place, home where it names none. */
    private static String place(Event e) {
        return e.placeId().isEmpty() ? WorldBuilder.HOME : e.placeId();
    }
}
