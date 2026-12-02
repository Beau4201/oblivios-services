// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.origin.Origin;

/**
 * The usage trail Android keeps, as a view of the chronicle: one stay in an app behind each event that has the persona
 * use one (a call, a message, a photo, a page, a booking made on an app the owner picked), in the days the platform
 * keeps. No stay without an event, so no time lies in a sleep or at a place the story does not hold. The length is the
 * span of the event, between {@value #MIN_SECONDS} and {@value #MAX_SECONDS} seconds {@code [assumption]}; an event
 * longer than {@link #MAX_EVENT} (a trip, a working day) opens an app at no known moment and makes none.
 */
public final class UsageSurface {
    /** The days of usage the platform keeps. */
    public static final int WINDOW_DAYS = 28;
    public static final Duration MAX_EVENT = Duration.ofHours(2);
    static final int MIN_SECONDS = 10;
    static final int MAX_SECONDS = 900;

    private UsageSurface() {}

    /** The first moment the trail holds: the days kept by the platform, and never before the phone was started. */
    public static Instant windowStart(Chronicle chronicle) {
        Instant kept = chronicle.now().minus(Duration.ofDays(WINDOW_DAYS));
        return kept.isBefore(chronicle.phoneStart()) ? chronicle.phoneStart() : kept;
    }

    /** Whether the event is one that leaves a stay in the trail. */
    public static boolean leavesStay(Event e, Chronicle chronicle) {
        return leavesStay(e, chronicle, chronicle.availability());
    }

    /**
     * As above, with the availability of the chronicle, which sorts every event when it is built. An event in a sleep
     * (further than the edge of {@code T-ASLEEP} from both ends) is something done to the phone, a courier's ring at
     * the door, not something the persona does: no app opens.
     */
    private static boolean leavesStay(Event e, Chronicle chronicle, Availability availability) {
        return !e.start().isBefore(windowStart(chronicle)) && !e.start().isAfter(chronicle.now())
                && Duration.between(e.start(), e.end()).compareTo(MAX_EVENT) <= 0
                && !availability.asleepWithin(e.start(), Availability.SLEEP_EDGE);
    }

    /** The packages that an event opens: those of its traces, and the picked app of the site it logs in to. */
    public static Set<String> opened(Event e, List<AppSpec> picked) {
        Set<String> pkgs = new LinkedHashSet<>();
        for (Trace t : EnumSet.copyOf(e.traces().isEmpty() ? EnumSet.noneOf(Trace.class) : e.traces())) {
            SystemApps.opens(t).ifPresent(pkgs::add);
        }
        picked.stream().filter(a -> a.domain().equals(e.site())).forEach(a -> pkgs.add(a.pkg()));
        return pkgs;
    }

    /**
     * When the app opens: 1 to 9 seconds before the event it serves, since a call is logged when it starts and the
     * dialer opened before that; never before the trail starts. shortcut: the offset is a hash of event and package,
     * not a draw ({@code generate} has no {@code Draws}); upgrade when the sessions get a stream of their own.
     */
    static Instant opensAt(Event e, String pkg, Chronicle chronicle) {
        long millis = 1_000 + Math.floorMod((e.id() + "/" + pkg).hashCode(), 8_000);
        Instant opens = e.start().minusMillis(millis);
        return opens.isBefore(windowStart(chronicle)) ? windowStart(chronicle) : opens;
    }

    public static UsagePlan generate(Chronicle chronicle, List<AppSpec> picked) {
        List<UsageSession> sessions = new ArrayList<>();
        Availability availability = chronicle.availability();
        for (Event e : chronicle.events()) {
            if (!leavesStay(e, chronicle, availability)) {
                continue;
            }
            int seconds = (int) Math.max(MIN_SECONDS, Math.min(MAX_SECONDS, Duration.between(e.start(), e.end()).toSeconds()));
            for (String pkg : opened(e, picked)) {
                sessions.add(new UsageSession(opensAt(e, pkg, chronicle), seconds, pkg, Origin.event(e.id())));
            }
        }
        sessions.sort(Comparator.comparing(UsageSession::start).thenComparing(UsageSession::pkg)
                .thenComparing(s -> s.origin().id()));
        Map<String, Instant> lastUsed = new LinkedHashMap<>();
        for (UsageSession s : sessions) {
            lastUsed.merge(s.pkg(), s.start(), (a, b) -> a.isAfter(b) ? a : b);
        }
        return new UsagePlan(sessions, lastUsed);
    }
}
