// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.origin.Origin;

/**
 * The notification history, as a view of the chronicle: a notification for each event that arrives from outside (a
 * message of a company, a reminder of the calendar) in the last {@value #KEPT_DAYS} days {@code [assumption]}, worded as
 * the app words it ({@link DeviceFacts#notificationStrings()}). An app the image has no strings of gets none: no
 * title is written by hand. The times of the cache directories are the platform's own.
 */
public final class TracesSurface {
    static final int KEPT_DAYS = 3;

    private TracesSurface() {}

    /** The apps that notify for an event. */
    public static Set<String> notifying(Event e) {
        Set<String> pkgs = new LinkedHashSet<>();
        for (Trace t : EnumSet.copyOf(e.traces().isEmpty() ? EnumSet.noneOf(Trace.class) : e.traces())) {
            SystemApps.notifies(t).ifPresent(pkgs::add);
        }
        return pkgs;
    }

    public static TracesPlan generate(Chronicle chronicle, DeviceFacts facts, Draws draws) {
        RandomGenerator r = draws.stream("traces");
        Instant from = chronicle.now().minus(Duration.ofDays(KEPT_DAYS));
        if (from.isBefore(chronicle.phoneStart())) {
            from = chronicle.phoneStart();
        }
        List<NotificationRecord> notifications = new ArrayList<>();
        List<Event> events = chronicle.events().stream().sorted(Comparator.comparing(Event::start).thenComparing(Event::id)).toList();
        for (Event e : events) {
            if (e.start().isBefore(from) || e.start().isAfter(chronicle.now())) {
                continue;
            }
            for (String pkg : notifying(e)) {
                List<String> strings = facts.notificationStrings().getOrDefault(pkg, List.of());
                if (!strings.isEmpty()) {
                    notifications.add(new NotificationRecord(pkg, strings.get(r.nextInt(strings.size())), e.start(), Origin.event(e.id())));
                }
            }
        }
        return new TracesPlan(notifications);
    }
}
