// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import org.oblivios.decoy.content.Draws;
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
 * <li>the messaging app behind each message sent that the SMS store holds, from 1 to 9 seconds before it, a glance of
 * the app's own range {@code [assumption]}; an event of a message of which the store holds none opens nothing;</li>
 * <li>the app of an event that is none of these (a booking made on an app the owner picked): a glance of the app's own
 * range {@code [assumption]}, and the camera only for an event of which the gallery holds a photo; an event longer than
 * {@link #MAX_EVENT} (a trip, a working day) opens an app at no known moment and makes none.</li>
 * </ul>
 * No stay opens in a sleep or runs past now. One app is in front at a time: a stay ends where the next one begins.
 * Messages sent while the messaging app is still in front share one stay; each page is a stay of its own.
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

    /** As {@link #leavesStayAt}; a call answered in a sleep woke the persona, so it leaves a stay too. */
    public static boolean leavesStayOf(Call call, Chronicle chronicle, Availability availability) {
        if (call.type() == CallType.INCOMING && call.durationSeconds() > 0) {
            return !call.at().isBefore(windowStart(chronicle)) && !call.at().isAfter(chronicle.now());
        }
        return leavesStayAt(call.at(), chronicle, availability);
    }

    /**
     * The packages that an event opens: those of its traces, and the picked app of the site it logs in to. A call, a
     * page and a message are no part of it: their stays come from the call log, the history and the SMS store, which hold
     * the moment of each.
     */
    public static Set<String> opened(Event e, List<AppSpec> picked) {
        Set<String> pkgs = new LinkedHashSet<>();
        for (Trace t : EnumSet.copyOf(e.traces().isEmpty() ? EnumSet.noneOf(Trace.class) : e.traces())) {
            if (t != Trace.CALL && t != Trace.VISIT && t != Trace.MESSAGE && t != Trace.MMS) {
                SystemApps.opens(t).ifPresent(pkgs::add);
            }
        }
        picked.stream().filter(a -> a.domain().equals(e.site())).forEach(a -> pkgs.add(a.pkg()));
        return pkgs;
    }

    /**
     * When the app opens: 1 to 9 seconds before the action it serves, since an action is logged when it starts and the app
     * opened before that; never before the trail starts, and at the action itself where the moment before it lies in a
     * sleep. shortcut: the offset is a hash of the action and the package, not a draw ({@code generate} has no
     * {@code Draws}); upgrade when the sessions get a stream of their own.
     */
    private static Instant opensBefore(String key, Instant at, Chronicle chronicle, Availability availability) {
        Instant opens = at.minusMillis(OPENS_MIN_MILLIS + Math.floorMod(key.hashCode(), OPENS_SPREAD_MILLIS));
        if (availability.asleepWithin(opens, Availability.SLEEP_EDGE)) {
            return at;
        }
        return opens.isBefore(windowStart(chronicle)) ? windowStart(chronicle) : opens;
    }

    /** Between two bounds, by a hash (see {@link #opensBefore}). */
    private static int within(int hash, int low, int high) {
        return low + Math.floorMod(hash, high - low + 1);
    }

    /** How long an app is looked at, by its own range. */
    private static int glance(int hash, String pkg) {
        int[] glance = GLANCE.getOrDefault(pkg, GLANCE_OF_ANY_OTHER);
        return within(hash, glance[0], glance[1]);
    }

    private static int itemSeconds(long seconds) {
        return (int) Math.max(MIN_SECONDS, Math.min(MAX_ITEM_SECONDS, seconds));
    }

    /** The dialer's stay behind a call, none behind a call the persona neither made nor answered. */
    private static Optional<UsageSession> dialerStay(Call call, Chronicle chronicle, Availability availability) {
        boolean answered = call.type() == CallType.INCOMING && call.durationSeconds() > 0;
        if (call.type() != CallType.OUTGOING && !answered) {
            return Optional.empty();
        }
        String key = "call." + call.origin().id() + "." + call.at().toEpochMilli();
        if (answered) {
            Instant opens = call.at().plusMillis(ANSWER_MIN_MILLIS + Math.floorMod(key.hashCode(), ANSWER_SPREAD_MILLIS));
            // a stay lasts a second at the least, and that second lies before now
            Instant latest = chronicle.now().minusSeconds(1);
            if (opens.isAfter(latest) || availability.asleepWithin(opens, Availability.SLEEP_EDGE)) {
                opens = call.at();
            }
            return Optional.of(new UsageSession(opens, itemSeconds(call.durationSeconds()), SystemApps.DIALER, call.origin()));
        }
        Instant opens = opensBefore(key, call.at(), chronicle, availability);
        long lead = Duration.between(opens, call.at()).toSeconds();
        long talk = call.durationSeconds() > 0 ? call.durationSeconds() : RING_SECONDS;
        return Optional.of(new UsageSession(opens, itemSeconds(lead + talk), SystemApps.DIALER, call.origin()));
    }

    private static UsageSession browserStay(Visit visit, Chronicle chronicle, Availability availability) {
        Instant opens = opensBefore("visit." + visit.url() + "." + visit.at().toEpochMilli(), visit.at(), chronicle, availability);
        long lead = Duration.between(opens, visit.at()).toSeconds();
        return new UsageSession(opens, itemSeconds(lead + visit.seconds()), SystemApps.BROWSER, visit.origin());
    }

    private static UsageSession messageStay(SmsMessage m, Chronicle chronicle, Availability availability) {
        String key = "message." + m.origin().id() + "." + m.at().toEpochMilli();
        // the shortest glance is longer than the longest lead, so the app is in front when the message goes
        return new UsageSession(opensBefore(key, m.at(), chronicle, availability), glance(key.hashCode(), SystemApps.MESSAGING),
                SystemApps.MESSAGING, m.origin());
    }

    /** As {@link #generate(Chronicle, List, List, List, List, List)}, for a story with no SMS store and no gallery. */
    public static UsagePlan generate(Chronicle chronicle, List<AppSpec> picked, List<Call> calls, List<Visit> visits) {
        return generate(chronicle, picked, calls, visits, List.of(), List.of());
    }

    /**
     * The trail of a chronicle with the call log, the browser history, the SMS store and the gallery it left. A stay of an
     * event opens at the event, a stay of a call, a visit or a message sent at that action itself.
     */
    public static UsagePlan generate(Chronicle chronicle, List<AppSpec> picked, List<Call> calls, List<Visit> visits,
            List<SmsThread> threads, List<MediaItem> media) {
        List<UsageSession> sessions = new ArrayList<>();
        Availability availability = chronicle.availability();
        Set<String> photographed = media.stream().filter(i -> i.kind() == MediaKind.CAMERA_CHOSEN).map(i -> i.origin().id())
                .collect(Collectors.toSet());
        for (Event e : chronicle.events()) {
            if (!leavesStay(e, chronicle, availability)) {
                continue;
            }
            for (String pkg : opened(e, picked)) {
                if (!pkg.equals(SystemApps.CAMERA) || photographed.contains(e.id())) {
                    sessions.add(new UsageSession(opensBefore(e.id() + "/" + pkg, e.start(), chronicle, availability),
                            glance(Objects.hash(e.id(), pkg), pkg), pkg, Origin.event(e.id())));
                }
            }
        }
        for (Call call : calls) {
            if (leavesStayOf(call, chronicle, availability)) {
                dialerStay(call, chronicle, availability).ifPresent(sessions::add);
            }
        }
        for (Visit visit : visits) {
            if (leavesStayAt(visit.at(), chronicle, availability)) {
                sessions.add(browserStay(visit, chronicle, availability));
            }
        }
        for (SmsThread thread : threads) {
            for (SmsMessage m : thread.messages()) {
                if (!m.incoming() && leavesStayAt(m.at(), chronicle, availability)) {
                    sessions.add(messageStay(m, chronicle, availability));
                }
            }
        }
        sessions.sort(Comparator.comparing(UsageSession::start).thenComparing(UsageSession::pkg)
                .thenComparing(s -> s.origin().id()));
        // a message sent while the messaging app is still in front is part of that stay: a quick chat is one stay
        List<UsageSession> merged = new ArrayList<>(sessions.size());
        for (UsageSession s : sessions) {
            UsageSession last = merged.isEmpty() ? null : merged.get(merged.size() - 1);
            if (last != null && s.pkg().equals(SystemApps.MESSAGING) && last.pkg().equals(SystemApps.MESSAGING)
                    && !s.start().isAfter(last.start().plusSeconds(last.seconds()))) {
                long upTo = Duration.between(last.start(), s.start().plusSeconds(s.seconds())).toSeconds();
                merged.set(merged.size() - 1, new UsageSession(last.start(), (int) Math.max(last.seconds(), upTo), last.pkg(), last.origin()));
            } else {
                merged.add(s);
            }
        }
        // one app is in front at a time: a stay ends where the next begins or at now, and lasts a second at the least
        List<UsageSession> trail = new ArrayList<>(merged.size());
        for (int i = 0; i < merged.size(); i++) {
            UsageSession s = merged.get(i);
            Instant until = i + 1 < merged.size() ? merged.get(i + 1).start() : chronicle.now();
            long room = Duration.between(s.start(), until).toSeconds();
            if (s.seconds() > room) {
                s = new UsageSession(s.start(), (int) Math.max(1, room), s.pkg(), s.origin());
            }
            trail.add(s);
        }
        Map<String, Instant> lastUsed = new LinkedHashMap<>();
        for (UsageSession s : trail) {
            lastUsed.merge(s.pkg(), s.start(), (a, b) -> a.isAfter(b) ? a : b);
        }
        return new UsagePlan(trail, lastUsed);
    }

    // ---- the interval files of the old phone (ADR-434) ----

    /** What the platform keeps of each interval type, in days: {@code UsageStatsDatabase.prune}, which the backup calls first. */
    private static final int[] KEEP_DAYS = {10, 28, 180, 730};
    /** How long an interval lasts, in days, as the platform counts: {@code UnixCalendar} has 30-day months and 365-day years. */
    private static final int[] LENGTH_DAYS = {1, 7, 30, 365};
    /** A day before the 28 the story holds is the package's mean day times a factor in [0.3, 1.7) {@code [assumption]}. */
    private static final double MEAN_LOW = 0.3;
    private static final double MEAN_SPREAD = 1.4;

    /** One use of a package: its time in front, the times it was opened and the last time. {@code at} places it in a file. */
    private record UseEvent(String pkg, Instant at, long seconds, int launches, Instant lastUsed) {}

    /**
     * The interval files of the old phone, as the usage stats service of the platform makes them
     * ({@code UserUsageStatsService.loadActiveStats} and {@code updateRolloverDeadline}, read 2026-12-09): a daily file
     * begins at the first use after the day before it expired, so at no round time, and lasts 24 hours; the weekly, monthly
     * (30 days) and yearly (365 days) files begin at such a moment too, at the first daily rollover after the file before
     * them expired. The backup is of the day before the set-up, kept as {@code UsageStatsDatabase.prune} keeps it: the files
     * that begin within 10 days, 4 weeks, 6 months and 2 years of it. The newest file of a type is the one in progress,
     * which a backup holds too. A day of the 28 that {@code sessions} cover is exactly that of its sessions, so the files
     * agree with the trail; a day before them, from the day the phone started, is one use of each package, the mean day
     * times a factor that a stream of the package and the day draws, at a time between 08:00 and 22:00.
     * {@code [assumption]}: the factor and the time of day; a real phone's first use of a day is any app and the screen
     * events of the night, which this does not model. A file ends where the next one begins (the platform ends it a
     * millisecond before the rollover), the newest at the backup.
     */
    public static UsageRestore restore(Chronicle chronicle, List<UsageSession> sessions, Collection<String> installed,
            Instant setUp, Draws draws) {
        ZoneId zone = chronicle.zone();
        LocalDate endDay = setUp.atZone(zone).toLocalDate();
        Instant cutoff = endDay.atStartOfDay(zone).toInstant();
        LocalDate phone = chronicle.phoneStart().atZone(zone).toLocalDate();
        Instant window = windowStart(chronicle);
        LocalDate windowDay = window.atZone(zone).toLocalDate();
        LocalDate firstCovered = window.equals(windowDay.atStartOfDay(zone).toInstant()) ? windowDay : windowDay.plusDays(1);
        long covered = ChronoUnit.DAYS.between(firstCovered, endDay);
        Instant coveredFrom = firstCovered.atStartOfDay(zone).toInstant();
        List<UseEvent> events = new ArrayList<>();
        Map<String, long[]> sums = new TreeMap<>();
        for (UsageSession s : sessions) {
            if (installed.contains(s.pkg()) && !s.start().isBefore(coveredFrom) && s.start().isBefore(cutoff)) {
                events.add(new UseEvent(s.pkg(), s.start(), s.seconds(), 1, s.start().plusSeconds(s.seconds())));
                long[] sum = sums.computeIfAbsent(s.pkg(), k -> new long[2]);
                sum[0] += s.seconds();
                sum[1] += 1;
            }
        }
        if (covered <= 0 || events.isEmpty()) {
            return new UsageRestore(List.of());
        }
        for (Map.Entry<String, long[]> e : sums.entrySet()) {
            for (LocalDate d = phone; d.isBefore(firstCovered); d = d.plusDays(1)) {
                RandomGenerator g = draws.stream("usage.restore." + e.getKey() + "." + d);
                double factor = MEAN_LOW + MEAN_SPREAD * g.nextDouble();
                long seconds = Math.round(e.getValue()[0] / (double) covered * factor);
                if (seconds >= 1) {
                    // between 08:00 and 22:00 of the day
                    Instant at = d.atStartOfDay(zone).toInstant().plusSeconds(8 * 3_600L + (long) (g.nextDouble() * 14 * 3_600));
                    events.add(new UseEvent(e.getKey(), at, seconds, (int) Math.max(1, Math.round(e.getValue()[1] / (double) covered * factor)), at));
                }
            }
        }
        events.sort(Comparator.comparing(UseEvent::at).thenComparing(UseEvent::pkg));
        // the daily chain: the first use after the file before it expired; every other chain follows the daily rollovers
        List<Instant> rollovers = new ArrayList<>();
        Instant expires = null;
        for (UseEvent e : events) {
            if (expires == null || !e.at().isBefore(expires)) {
                rollovers.add(e.at());
                expires = e.at().plus(Duration.ofDays(LENGTH_DAYS[RestoredInterval.DAILY]));
            }
        }
        List<RestoredInterval> out = new ArrayList<>();
        for (int type = RestoredInterval.DAILY; type <= RestoredInterval.YEARLY; type++) {
            List<Instant> begins = new ArrayList<>();
            for (Instant r : rollovers) {
                if (begins.isEmpty() || !r.isBefore(begins.get(begins.size() - 1).plus(Duration.ofDays(LENGTH_DAYS[type])))) {
                    begins.add(r);
                }
            }
            Instant kept = cutoff.minus(Duration.ofDays(KEEP_DAYS[type]));
            for (int i = 0; i < begins.size(); i++) {
                Instant begin = begins.get(i);
                Instant end = i + 1 < begins.size() ? begins.get(i + 1) : cutoff;
                if (begin.isBefore(kept)) {
                    continue;
                }
                Map<String, long[]> totals = new TreeMap<>();
                Map<String, Instant> last = new HashMap<>();
                for (UseEvent e : events) {
                    if (!e.at().isBefore(begin) && e.at().isBefore(end)) {
                        long[] t = totals.computeIfAbsent(e.pkg(), k -> new long[2]);
                        t[0] += e.seconds();
                        t[1] += e.launches();
                        Instant used = e.lastUsed().isAfter(end) ? end : e.lastUsed(); // a stay across the rollover ends at it
                        last.merge(e.pkg(), used, (a, b) -> a.isAfter(b) ? a : b);
                    }
                }
                List<PackageTotal> list = new ArrayList<>();
                // A stay that begins shortly before the interval ends is counted whole, and a short last interval could
                // hold less time than that: the platform refuses a foreground time longer than its interval.
                final long length = Duration.between(begin, end).toMillis();
                totals.forEach((pkg, t) -> list.add(new PackageTotal(pkg, Math.min(t[0] * 1000, length), last.get(pkg), (int) t[1])));
                if (!list.isEmpty()) {
                    out.add(new RestoredInterval(type, begin, end, List.copyOf(list)));
                }
            }
        }
        return new UsageRestore(List.copyOf(out));
    }
}
