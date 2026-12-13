// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.pool.LaterGate;
import org.oblivios.decoy.content.pool.PoolConversation;
import org.oblivios.decoy.content.pool.PoolMessage;
import org.oblivios.decoy.content.pool.ThreadMatch;

/**
 * The events a decoy gains while it was not used: calls with its contacts and messages in its threads between the
 * latest event and now. The count follows the gap at a fixed rate and is capped (about 60 messages, 40 calls), so a
 * gap of months adds a believable amount and never a flood; a clock that moved back, an empty gap or no contact adds
 * nothing. No event lies at or before the latest event or after now.
 */
public final class RollForward {
    static final int MAX_SMS = 60;
    static final int MAX_CALLS = 40;
    private static final double SMS_PER_DAY = 0.5;
    private static final double CALLS_PER_DAY = 0.25;
    private static final LocalTime WAKE = LocalTime.of(7, 30);
    private static final LocalTime SLEEP = LocalTime.of(22, 30);
    /** Two exchanges of one thread are at least this far apart [assumption]. */
    private static final Duration BETWEEN = Duration.ofHours(1);
    /** The draws for a time that lies in the gap, in waking hours and clear of the thread's other exchanges. */
    private static final int ATTEMPTS = 8;

    private RollForward() {}

    private record Thread(String contactId, double weight, List<PoolConversation> eligible, List<Instant[]> taken) {}

    /**
     * A thread gets messages only when {@code match} finds its relation from its texts; its messages are whole exchanges
     * of {@code later} that fit it, each used once, and none whose longest text already stands in a thread.
     */
    public static RollForwardPlan plan(ContentSnapshot snapshot, Instant now, Seed fresh, List<ThreadSeen> threads,
            ThreadMatch match, List<PoolConversation> later) {
        Instant latest = snapshot.latestEvent();
        // a clock that moved back or an empty gap gives a gap of zero or less, hence no event
        if (snapshot.contacts().isEmpty()) {
            return new RollForwardPlan(List.of());
        }
        RandomGenerator r = Draws.of(fresh).stream("rollforward");
        ZoneId zone = snapshot.zone();
        double gapDays = Duration.between(latest, now).toMinutes() / 1440.0;
        int calls = (int) Math.min(MAX_CALLS, Math.round(gapDays * CALLS_PER_DAY * (0.8 + 0.4 * r.nextDouble())));
        int sms = (int) Math.min(MAX_SMS, Math.round(gapDays * SMS_PER_DAY * (0.8 + 0.4 * r.nextDouble())));

        List<RollForwardEvent> events = new ArrayList<>();
        for (int i = 0; i < calls; i++) {
            Instant when = drawn(r, latest, now, zone);
            if (when == null) {
                continue;
            }
            int roll = r.nextInt(100);
            CallType type = roll < 40 ? CallType.INCOMING : roll < 80 ? CallType.OUTGOING : CallType.MISSED;
            int seconds = type == CallType.MISSED ? 0 : (int) Math.min(3600, 5 + Math.abs(r.nextGaussian()) * 240);
            events.add(new RollForwardEvent("CALL", when, contact(snapshot, r).id() + "|" + type + "|" + seconds));
        }

        List<Thread> open = open(snapshot, now, threads, match, later);
        Set<String> used = new HashSet<>();
        while (sms > 0) {
            open.removeIf(t -> t.eligible().stream().allMatch(e -> used.contains(e.id())));
            if (open.isEmpty()) {
                break;
            }
            Thread thread = weighted(open, r);
            List<PoolConversation> left = thread.eligible().stream().filter(e -> !used.contains(e.id())).toList();
            PoolConversation exchange = left.get(r.nextInt(left.size()));
            used.add(exchange.id());
            int size = exchange.messages().size();
            // an exchange that is longer than the room left is taken now and then, so the last one is not always short
            if (size > sms && r.nextInt(size) >= sms) {
                continue;
            }
            List<RollForwardEvent> placed = placed(exchange, thread, latest, now, zone, r);
            events.addAll(placed);
            sms -= placed.size();
        }
        events.sort(Comparator.comparing(RollForwardEvent::when).thenComparing(RollForwardEvent::kind).thenComparing(RollForwardEvent::detail));
        return new RollForwardPlan(events);
    }

    /** The threads that have a relation, a contact and at least one exchange that fits and is in no thread yet. */
    private static List<Thread> open(ContentSnapshot snapshot, Instant now, List<ThreadSeen> threads, ThreadMatch match,
            List<PoolConversation> later) {
        Set<String> contacts = new HashSet<>();
        snapshot.contacts().forEach(c -> contacts.add(c.id()));
        Set<String> written = new HashSet<>();
        threads.forEach(t -> written.addAll(t.bodies()));
        List<PoolConversation> unused = later.stream()
                .filter(e -> !written.contains(e.messages().stream().map(PoolMessage::text)
                        .max(Comparator.comparingInt(String::length)).orElseThrow()))
                .sorted(Comparator.comparing(PoolConversation::id)).toList();
        List<Thread> out = new ArrayList<>();
        for (ThreadSeen t : threads.stream().sorted(Comparator.comparing(ThreadSeen::contactId)).toList()) {
            if (!contacts.contains(t.contactId())) {
                continue;
            }
            match.find(t.bodies()).ifPresent(held -> {
                List<PoolConversation> eligible = unused.stream().filter(e -> LaterGate.fits(e, held)).toList();
                if (!eligible.isEmpty()) {
                    double days = Math.max(0, Duration.between(t.latest(), now).toMinutes() / 1440.0);
                    out.add(new Thread(t.contactId(), 1 / (1 + days), eligible, new ArrayList<>()));
                }
            });
        }
        return out;
    }

    private static Thread weighted(List<Thread> threads, RandomGenerator r) {
        double at = r.nextDouble() * threads.stream().mapToDouble(Thread::weight).sum();
        for (Thread t : threads) {
            at -= t.weight();
            if (at < 0) {
                return t;
            }
        }
        return threads.get(threads.size() - 1);
    }

    /** The messages of the exchange at a drawn time, with its own minute gaps; empty when no draw finds room. */
    private static List<RollForwardEvent> placed(PoolConversation exchange, Thread thread, Instant latest, Instant now,
            ZoneId zone, RandomGenerator r) {
        int first = exchange.messages().get(0).minute();
        Duration span = Duration.ofMinutes(exchange.messages().get(exchange.messages().size() - 1).minute() - first + 1L);
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            Instant start = drawn(r, latest, now, zone);
            if (start == null) {
                continue;
            }
            Instant end = start.plus(span);
            LocalTime time = start.atZone(zone).toLocalTime();
            if (end.isAfter(now) || time.isBefore(WAKE) || time.isAfter(SLEEP.minus(span))
                    || thread.taken().stream().anyMatch(s -> start.isBefore(s[1].plus(BETWEEN)) && s[0].isBefore(end.plus(BETWEEN)))) {
                continue;
            }
            thread.taken().add(new Instant[] {start, end});
            List<RollForwardEvent> out = new ArrayList<>();
            Instant previous = start;
            for (PoolMessage m : exchange.messages()) {
                Instant at = start.plus(Duration.ofMinutes(m.minute() - first)).plusMillis(r.nextInt(50_000));
                if (!at.isAfter(previous.plusSeconds(2))) {
                    at = previous.plusSeconds(2).plusMillis(r.nextInt(3_000));
                }
                previous = at;
                out.add(new RollForwardEvent("SMS", at, thread.contactId() + "|" + (m.side() == 'A' ? "OUT" : "IN") + "|" + m.text()));
            }
            return out;
        }
        return List.of();
    }

    /** A waking-hours time strictly after {@code latest} and not after {@code now}; null when the draw landed outside the gap. */
    private static Instant drawn(RandomGenerator r, Instant latest, Instant now, ZoneId zone) {
        Instant when = Events.randomInstant(r, latest, now, zone, WAKE, SLEEP);
        return when.isAfter(latest) && !when.isAfter(now) ? when : null;
    }

    /** Starred contacts are chosen about four times as often as the others. */
    private static ContentSnapshot.Callee contact(ContentSnapshot snapshot, RandomGenerator r) {
        List<ContentSnapshot.Callee> contacts = snapshot.contacts();
        for (int attempt = 0; attempt < 8; attempt++) {
            ContentSnapshot.Callee c = contacts.get(r.nextInt(contacts.size()));
            if (c.starred() || r.nextInt(4) == 0) {
                return c;
            }
        }
        return contacts.get(r.nextInt(contacts.size()));
    }
}
