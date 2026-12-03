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
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.origin.Origin;

/**
 * The usage trail Android keeps, in the days the platform keeps. One stay in an app behind each thing the persona does
 * with it, and no stay without one, so no time lies in a sleep or at a place the story does not hold:
 * <ul>
 * <li>the dialer behind each call the persona made, a stay that opens 1 to 9 seconds before the call is logged (the
 * dialer is open before it dials), and behind each call the persona answered, one that opens 0.3 to 2 seconds after it is
 * logged (the in-call screen comes with the ring); a call that was missed, rejected or blocked opens nothing;</li>
 * <li>the browser behind each visit of the history, from 1 to 9 seconds before the visit to the end of the page;</li>
 * <li>the app of an event that is neither (a message, a photo, a booking made on an app the owner picked): for the
 * messaging app the span of the event, between {@value #MIN_SECONDS} and {@value #MAX_SECONDS} seconds, for any other app,
 * and for a message that has no span, a glance of the app's own range {@code [assumption]}; an event longer than
 * {@link #MAX_EVENT} (a trip, a working day) opens an app at no known moment and makes none.</li>
 * </ul>
 * One app is in front at a time: a stay ends where the next one begins.
 */
public final class UsageSurface {
    /** The days of usage the platform keeps. */
    public static final int WINDOW_DAYS = 28;
    public static final Duration MAX_EVENT = Duration.ofHours(2);
    /** How long before the action it serves an app opens, at the most: the rule {@code T-USAGE} looks this far. */
    public static final Duration OPENS_LEAD = Duration.ofSeconds(10);
    /** How long after a call that is answered the dialer opens, at the most. */
    public static final Duration ANSWER_LAG = Duration.ofSeconds(3);
    /** How far two stays may overlap: the cut at the next stay is made in whole seconds, and no stay is shorter than one. */
    public static final Duration OVERLAP = Duration.ofSeconds(1);
    static final int MIN_SECONDS = 10;
    static final int MAX_SECONDS = 900;
    /** A call or a page open for longer than this is no stay of one action. */
    static final int MAX_ITEM_SECONDS = 3_600;
    /** How long the dialer is in front of a call nobody answers: the ring. */
    static final int RING_SECONDS = 25;
    private static final long OPENS_MIN_MILLIS = 1_000;
    private static final long OPENS_SPREAD_MILLIS = 8_000;
    private static final long ANSWER_MIN_MILLIS = 300;
    private static final long ANSWER_SPREAD_MILLIS = 1_700;
    /** The seconds of a glance at an app when its event has no span of its own, per app {@code [assumption]}: no measured source. */
    private static final Map<String, int[]> GLANCE = Map.of(SystemApps.MESSAGING, new int[] {15, 120}, SystemApps.CAMERA,
            new int[] {15, 90}, SystemApps.BROWSER, new int[] {20, 180}, SystemApps.CALENDAR, new int[] {10, 45});
    private static final int[] GLANCE_OF_ANY_OTHER = {15, 120};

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
        return leavesStayAt(e.start(), chronicle, availability)
                && Duration.between(e.start(), e.end()).compareTo(MAX_EVENT) <= 0;
    }

    /** Whether something the persona does at {@code at} (a call, a page) leaves a stay: in the days kept, and not in a sleep. */
    public static boolean leavesStayAt(Instant at, Chronicle chronicle, Availability availability) {
        return !at.isBefore(windowStart(chronicle)) && !at.isAfter(chronicle.now())
                && !availability.asleepWithin(at, Availability.SLEEP_EDGE);
    }

    /**
     * The packages that an event opens: those of its traces, and the picked app of the site it logs in to. A call and a
     * page are no part of it: their stays come from the call log and the history, which hold the moment of each.
     */
    public static Set<String> opened(Event e, List<AppSpec> picked) {
        Set<String> pkgs = new LinkedHashSet<>();
        for (Trace t : EnumSet.copyOf(e.traces().isEmpty() ? EnumSet.noneOf(Trace.class) : e.traces())) {
            if (t != Trace.CALL && t != Trace.VISIT) {
                SystemApps.opens(t).ifPresent(pkgs::add);
            }
        }
        picked.stream().filter(a -> a.domain().equals(e.site())).forEach(a -> pkgs.add(a.pkg()));
        return pkgs;
    }

    /**
     * When the app opens: 1 to 9 seconds before the event it serves, since an action is logged when it starts and the app
     * opened before that; never before the trail starts. shortcut: the offset is a hash of event and package, not a draw
     * ({@code generate} has no {@code Draws}); upgrade when the sessions get a stream of their own.
     */
    static Instant opensAt(Event e, String pkg, Chronicle chronicle) {
        return opensBefore(e.id() + "/" + pkg, e.start(), chronicle);
    }

    private static Instant opensBefore(String key, Instant at, Chronicle chronicle) {
        Instant opens = at.minusMillis(OPENS_MIN_MILLIS + Math.floorMod(key.hashCode(), OPENS_SPREAD_MILLIS));
        return opens.isBefore(windowStart(chronicle)) ? windowStart(chronicle) : opens;
    }

    /** Between two bounds, by a hash (see {@link #opensAt}). */
    private static int within(int hash, int low, int high) {
        return low + Math.floorMod(hash, high - low + 1);
    }

    private static int eventSeconds(Event e, String pkg) {
        long span = Duration.between(e.start(), e.end()).toSeconds();
        // only a conversation keeps the screen on for its span: the calendar, the camera and the rest are looked at for a glance
        if (span >= MIN_SECONDS && pkg.equals(SystemApps.MESSAGING)) {
            return (int) Math.min(MAX_SECONDS, span);
        }
        int[] glance = GLANCE.getOrDefault(pkg, GLANCE_OF_ANY_OTHER);
        return within(Objects.hash(e.id(), pkg), glance[0], glance[1]);
    }

    private static int itemSeconds(long seconds) {
        return (int) Math.max(MIN_SECONDS, Math.min(MAX_ITEM_SECONDS, seconds));
    }

    /** The dialer's stay behind a call, none behind a call the persona neither made nor answered. */
    private static Optional<UsageSession> dialerStay(Call call, Chronicle chronicle) {
        boolean answered = call.type() == CallType.INCOMING && call.durationSeconds() > 0;
        if (call.type() != CallType.OUTGOING && !answered) {
            return Optional.empty();
        }
        String key = "call." + call.origin().id() + "." + call.at().toEpochMilli();
        if (answered) {
            Instant opens = call.at().plusMillis(ANSWER_MIN_MILLIS + Math.floorMod(key.hashCode(), ANSWER_SPREAD_MILLIS));
            return Optional.of(new UsageSession(opens.isAfter(chronicle.now()) ? chronicle.now() : opens,
                    itemSeconds(call.durationSeconds()), SystemApps.DIALER, call.origin()));
        }
        Instant opens = opensBefore(key, call.at(), chronicle);
        long lead = Duration.between(opens, call.at()).toSeconds();
        long talk = call.durationSeconds() > 0 ? call.durationSeconds() : RING_SECONDS;
        return Optional.of(new UsageSession(opens, itemSeconds(lead + talk), SystemApps.DIALER, call.origin()));
    }

    private static UsageSession browserStay(Visit visit, Chronicle chronicle) {
        Instant opens = opensBefore("visit." + visit.url() + "." + visit.at().toEpochMilli(), visit.at(), chronicle);
        long lead = Duration.between(opens, visit.at()).toSeconds();
        return new UsageSession(opens, itemSeconds(lead + visit.seconds()), SystemApps.BROWSER, visit.origin());
    }

    /**
     * The trail of a chronicle with the call log and the browser history it left. A stay of an event opens at the event, a
     * stay of a call or a visit at the call or the visit itself.
     */
    public static UsagePlan generate(Chronicle chronicle, List<AppSpec> picked, List<Call> calls, List<Visit> visits) {
        List<UsageSession> sessions = new ArrayList<>();
        Availability availability = chronicle.availability();
        for (Event e : chronicle.events()) {
            if (!leavesStay(e, chronicle, availability)) {
                continue;
            }
            for (String pkg : opened(e, picked)) {
                sessions.add(new UsageSession(opensAt(e, pkg, chronicle), eventSeconds(e, pkg), pkg, Origin.event(e.id())));
            }
        }
        for (Call call : calls) {
            if (leavesStayAt(call.at(), chronicle, availability)) {
                dialerStay(call, chronicle).ifPresent(sessions::add);
            }
        }
        for (Visit visit : visits) {
            if (leavesStayAt(visit.at(), chronicle, availability)) {
                sessions.add(browserStay(visit, chronicle));
            }
        }
        sessions.sort(Comparator.comparing(UsageSession::start).thenComparing(UsageSession::pkg)
                .thenComparing(s -> s.origin().id()));
        // one app is in front at a time: a stay ends where the next begins, and lasts a second at the least
        List<UsageSession> trail = new ArrayList<>(sessions.size());
        for (int i = 0; i < sessions.size(); i++) {
            UsageSession s = sessions.get(i);
            if (i + 1 < sessions.size()) {
                long room = Duration.between(s.start(), sessions.get(i + 1).start()).toSeconds();
                if (s.seconds() > room) {
                    s = new UsageSession(s.start(), (int) Math.max(1, room), s.pkg(), s.origin());
                }
            }
            trail.add(s);
        }
        Map<String, Instant> lastUsed = new LinkedHashMap<>();
        for (UsageSession s : trail) {
            lastUsed.merge(s.pkg(), s.start(), (a, b) -> a.isAfter(b) ? a : b);
        }
        return new UsagePlan(trail, lastUsed);
    }
}
