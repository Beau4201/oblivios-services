// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.data.CallShape;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.world.World;

/**
 * The call log, the voicemail and the blocked numbers as a view of the chronicle: every event that leaves a call is one
 * entry, a missed call may leave a voicemail and may be returned by the persona's habit. How long calls last, how many
 * are missed and how many go unanswered come from the shape of real calls; that a call of 0 seconds there is an outgoing
 * call nobody took, and every other share here, is {@code [assumption]}. An event on the phone takes no time in the
 * chronicle, so a call that would start while the one before it still runs starts after it, and one that this pushes
 * into busy time or past now is left out.
 */
record CallLog(List<Call> calls, List<Voicemail> voicemails, List<String> blocked) {
    private static final double REJECTED = 0.03;
    private static final double VOICEMAIL_LEFT = 0.15;
    private static final double VENUE_CALLED_BY_PERSONA = 0.7;
    private static final double VENUE_HIDDEN = 0.3;
    private static final double SPAM_HIDDEN = 0.15;
    private static final double SPAM_BLOCKED = 0.4;
    private static final int SPAM_SOURCES = 8;
    private static final int LONGEST_SPAM_SECONDS = 60;
    private static final int RING_SECONDS = 25;
    private static final double NIGHT_ANSWERED = 0.25;
    private static final double RETURNED_AFTER_MINUTES = 20;
    private static final Duration LATEST_RETURN = Duration.ofHours(12);

    private enum Party { PERSON, VENUE, SPAM, COURIER }

    private record Due(Instant at, Event event, Party party, String number, boolean returning) {}

    static CallLog of(World world, Chronicle chronicle, PhoneNumbers phones, Draws draws) {
        CallShape shape = CallShape.load();
        Set<String> saved = new HashSet<>();
        world.people().stream().filter(p -> p.phone() != null).forEach(p -> saved.add(p.phone().e164()));
        PriorityQueue<Due> queue = new PriorityQueue<>(Comparator.comparing(Due::at)
                .thenComparing(d -> d.event().id()).thenComparing(Due::returning));
        for (Event e : chronicle.events()) {
            if (e.traces().contains(Trace.CALL)) {
                queue.add(due(e, world, phones, saved, draws));
            }
        }
        List<Call> calls = new ArrayList<>();
        List<Voicemail> voicemails = new ArrayList<>();
        Set<String> blocked = new LinkedHashSet<>();
        Availability free = chronicle.availability();
        Instant busyUntil = chronicle.phoneStart();
        while (!queue.isEmpty()) {
            Due due = queue.poll();
            Event e = due.event();
            RandomGenerator r = draws.stream((due.returning() ? "calls.back." : "calls.entry.") + e.id());
            boolean pushed = due.at().isBefore(busyUntil);
            Instant at = pushed ? busyUntil.plusMillis(r.nextLong(4_000, 60_000)) : due.at();
            // A call that the line's own busy time pushed into other busy time moves on to free time, as a returned call does:
            // leaving it out takes a call from the log that the chronicle, and the closest calls placed from it, count (C-CLOSENESS).
            // a call that rings in the night is never moved: on a busy line it is left out, not rung by day
            boolean night = e.night() && !due.returning();
            if (night && pushed) {
                continue;
            }
            while (pushed && !free.free(at) && at.isBefore(due.at().plus(LATEST_RETURN))) {
                at = at.plus(Duration.ofMinutes(15));
            }
            if (!at.isBefore(chronicle.now()) || at.isBefore(chronicle.phoneStart()) || !night && !free.free(at)) {
                continue;
            }
            CallType type;
            int seconds = 0;
            Call.Presentation shown = Call.Presentation.ALLOWED;
            double scale = world.habits().activity().callLength();
            if (due.returning() || due.party() == Party.VENUE && r.nextDouble() < VENUE_CALLED_BY_PERSONA) {
                type = CallType.OUTGOING;
                // fewer than all calls are dialled, so more of the dialled ones go unanswered than the shape's share
                double unanswered = shape.shareZero() / (1 - shape.shareMissed());
                seconds = r.nextDouble() < unanswered ? 0 : seconds(shape, scale, r);
            } else if (night) {
                type = r.nextDouble() < NIGHT_ANSWERED ? CallType.INCOMING : CallType.MISSED;
                seconds = type == CallType.INCOMING ? seconds(shape, scale, r) : 0;
            } else if (due.party() == Party.PERSON) {
                double roll = r.nextDouble();
                if (roll < shape.shareMissed()) {
                    type = CallType.MISSED;
                } else if (roll < shape.shareMissed() + shape.shareZero()) {
                    type = CallType.OUTGOING;
                } else if (r.nextDouble() < REJECTED) {
                    type = CallType.REJECTED;
                } else {
                    type = r.nextBoolean() ? CallType.INCOMING : CallType.OUTGOING;
                    seconds = seconds(shape, scale, r);
                }
            } else if (due.party() == Party.SPAM && blocked.contains(due.number())) {
                type = CallType.BLOCKED;
            } else if (due.party() == Party.SPAM) {
                double roll = r.nextDouble();
                type = roll < 0.5 ? CallType.MISSED : roll < 0.7 ? CallType.REJECTED : CallType.INCOMING;
                if (type == CallType.INCOMING) {
                    seconds = Math.min(seconds(shape, scale, r), LONGEST_SPAM_SECONDS);
                }
                if (r.nextDouble() < SPAM_HIDDEN) {
                    shown = Call.Presentation.UNKNOWN;
                }
            } else {
                type = r.nextDouble() < 0.4 ? CallType.MISSED : CallType.INCOMING;
                if (type == CallType.INCOMING) {
                    seconds = seconds(shape, scale, r);
                }
                if (due.party() == Party.VENUE && r.nextDouble() < VENUE_HIDDEN) {
                    shown = Call.Presentation.RESTRICTED;
                }
            }
            if (seconds > 0) {
                // a call that still runs at now is cut there; one that has not run a second yet is not logged
                seconds = (int) Math.min(seconds, Duration.between(at, chronicle.now()).toSeconds());
                if (seconds == 0) {
                    continue;
                }
            }
            String number = shown == Call.Presentation.ALLOWED ? due.number() : "";
            Origin origin = Origin.event(e.id());
            calls.add(new Call(number, at, seconds, type, shown, origin));
            busyUntil = at.plusSeconds(seconds > 0 ? seconds : RING_SECONDS);
            if (due.party() == Party.SPAM && !number.isEmpty() && r.nextDouble() < SPAM_BLOCKED) {
                blocked.add(number);
            }
            if (type != CallType.MISSED || number.isEmpty() || due.party() == Party.SPAM) {
                continue;
            }
            if (r.nextDouble() < VOICEMAIL_LEFT) {
                Instant left = at.plusMillis(r.nextLong(20_000, 55_000));
                int length = (int) Math.max(3, Math.min(180, Math.round(Math.exp(Math.log(20) + 0.7 * r.nextGaussian()))));
                if (!left.plusSeconds(length).isAfter(chronicle.now())) {
                    voicemails.add(new Voicemail(number, left, length, origin));
                    busyUntil = left.plusSeconds(length);
                }
            }
            if (!due.returning() && due.party() != Party.COURIER && r.nextDouble() < world.habits().callBackShare()) {
                long millis = 60_000 + (long) (-Math.log(1 - r.nextDouble()) * RETURNED_AFTER_MINUTES * 60_000);
                Instant back = busyUntil.plusMillis(millis);
                while (!free.free(back) && back.isBefore(at.plus(LATEST_RETURN))) {
                    back = back.plus(Duration.ofMinutes(15));
                }
                queue.add(new Due(back, e, due.party(), due.number(), true));
            }
        }
        return new CallLog(List.copyOf(calls), List.copyOf(voicemails), List.copyOf(blocked));
    }

    /** Who a call of this event is with, and when it is due. */
    private static Due due(Event e, World world, PhoneNumbers phones, Set<String> saved, Draws draws) {
        if (e.kind() == EventKind.DELIVERY) {
            RandomGenerator r = draws.stream("calls.courier." + e.id());
            Instant ahead = e.start().minusSeconds(r.nextInt(120, 1_200));
            return new Due(ahead, e, Party.COURIER, unsaved(r, phones, saved), false);
        }
        if (!e.people().isEmpty()) {
            String number = world.person(e.people().get(0)).orElseThrow().phone().e164();
            return new Due(e.start(), e, Party.PERSON, number, false);
        }
        if (!e.placeId().isEmpty()) {
            return new Due(e.start(), e, Party.VENUE, venueNumber(world, e.placeId(), phones, draws), false);
        }
        int source = draws.stream("calls.source." + e.id()).nextInt(SPAM_SOURCES);
        return new Due(e.start(), e, Party.SPAM, unsaved(draws.stream("calls.spam." + source), phones, saved), false);
    }

    /** The landline of a place of the world: one number for each, so that a saved practice and its calls agree. */
    static String venueNumber(World world, String placeId, PhoneNumbers phones, Draws draws) {
        String municipality = world.place(placeId).orElseThrow().municipality();
        return phones.landline(municipality, draws.stream("calls.venue." + placeId)).e164();
    }

    private static String unsaved(RandomGenerator r, PhoneNumbers phones, Set<String> saved) {
        String number = phones.mobile(r).e164();
        while (saved.contains(number)) {
            number = phones.mobile(r).e164();
        }
        return number;
    }

    /** Seconds of an answered call: a place between two quantiles of the shape, scaled by the persona's own length. */
    private static int seconds(CallShape shape, double scale, RandomGenerator r) {
        List<Integer> q = shape.secondsQuantiles();
        double u = r.nextDouble() * (q.size() - 1);
        int k = (int) u;
        // between two quantiles the lengths are spread by their ratio, so that the long tail does not fill up
        double found = q.get(k) * Math.pow((double) q.get(k + 1) / q.get(k), u - k);
        return (int) Math.max(1, Math.round(found * scale));
    }
}
