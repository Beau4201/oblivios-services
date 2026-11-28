// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import java.util.stream.Stream;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.data.ServiceTexts;
import org.oblivios.decoy.content.data.ServiceTexts.What;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.world.World;

/**
 * The service threads as a view of the chronicle: a parcel text for a delivery that leaves one, a code after its
 * log-in, a text of the persona's own bank after a payment, and a welcome of the persona's own operator on each trip
 * abroad. An event whose sender has no read sender id, or no text, leaves no message. When each text comes after, or
 * before, its cause is {@code [assumption]}.
 */
final class ServiceMessages {
    private static final long CODE_MILLIS = 20_000;
    private static final long PAYMENT_MILLIS = 60_000;
    private static final long WELCOME_MILLIS = 900_000;
    private static final long SOONEST_MILLIS = 2_000;
    private static final int PARCEL_AHEAD_MINUTES = 240;
    private static final int PARCEL_AT_LEAST_MINUTES = 60;

    private record Made(Sender sender, SmsMessage message) {}

    private final World world;
    private final Chronicle chronicle;
    private final CountryPack pack;
    private final ServiceTexts texts;
    private final Draws draws;
    private final List<Made> made = new ArrayList<>();

    private ServiceMessages(World world, Chronicle chronicle, CountryPack pack, ServiceTexts texts, Draws draws) {
        this.world = world;
        this.chronicle = chronicle;
        this.pack = pack;
        this.texts = texts;
        this.draws = draws;
    }

    /** One thread per sender id, in the order of its first message. */
    static List<SmsThread> of(World world, Chronicle chronicle, CountryPack pack, ServiceTexts texts, Draws draws) {
        ServiceMessages view = new ServiceMessages(world, chronicle, pack, texts, draws);
        chronicle.events().forEach(view::traces);
        chronicle.trips().forEach(view::welcome);
        view.made.sort(Comparator.comparing(m -> m.message().at()));
        Map<String, List<Made>> bySender = new LinkedHashMap<>();
        view.made.forEach(m -> bySender.computeIfAbsent(m.sender().id(), k -> new ArrayList<>()).add(m));
        List<SmsThread> out = new ArrayList<>();
        bySender.forEach((id, list) -> {
            List<SmsMessage> messages = new ArrayList<>(list.stream().map(Made::message).toList());
            if (draws.stream("service.unread." + id).nextDouble() < world.habits().unreadShare()) {
                SmsMessage m = messages.get(messages.size() - 1);
                messages.set(messages.size() - 1, new SmsMessage(m.at(), m.sent(), true, m.body(), false, null, m.status(),
                        null, m.origin()));
            }
            out.add(new SmsThread(id, list.get(0).sender().kind(), messages, List.of(), messages.get(0).origin()));
        });
        return List.copyOf(out);
    }

    private void traces(Event e) {
        String company = e.company();
        if (e.traces().contains(Trace.PARCEL_SMS)) {
            RandomGenerator r = draws.stream("service.parcel." + e.id());
            Instant at = e.start().minusSeconds(60L * r.nextInt(PARCEL_AT_LEAST_MINUTES, PARCEL_AHEAD_MINUTES));
            // never before the order it belongs to
            Instant ordered = chronicle.event(e.origin().id()).map(Event::start).orElse(at);
            add(company, What.PARCEL, at.isAfter(ordered) ? at : e.start(), e, r);
        }
        if (e.traces().contains(Trace.CODE_SMS)) {
            RandomGenerator r = draws.stream("service.after." + e.id());
            add(company, What.CODE, e.start().plusMillis(r.nextLong(SOONEST_MILLIS, CODE_MILLIS)), e, r);
        }
        if (e.traces().contains(Trace.PAYMENT_SMS)) {
            RandomGenerator r = draws.stream("service.paid." + e.id());
            add(world.choices().bank(), What.PAYMENT,
                    e.start().plusMillis(r.nextLong(SOONEST_MILLIS, PAYMENT_MILLIS)), e, r);
        }
    }

    /** A place abroad has no municipality of the home country. */
    private void welcome(Trip trip) {
        if (trip.places().stream().anyMatch(p -> !p.municipality().isEmpty())) {
            return;
        }
        chronicle.events().stream()
                .filter(e -> e.kind() == EventKind.TRAVEL_LEG && e.origin().equals(Origin.event(trip.id()))
                        && trip.places().stream().anyMatch(p -> p.id().equals(e.placeId())))
                .findFirst().ifPresent(arrival -> {
                    RandomGenerator r = draws.stream("service.welcome." + trip.id());
                    add(world.choices().operator(), What.ROAMING,
                            arrival.end().plusMillis(r.nextLong(SOONEST_MILLIS, WELCOME_MILLIS)),
                            Origin.event(trip.id()), Origin.event(trip.id()), r);
                });
    }

    private void add(String company, What what, Instant at, Event cause, RandomGenerator r) {
        // every text of one order shows the same reference
        Origin of = cause.origin().kind() == Origin.Kind.EVENT ? cause.origin() : Origin.event(cause.id());
        add(company, what, at, Origin.event(cause.id()), of, r);
    }

    private void add(String company, What what, Instant at, Origin origin, Origin reference, RandomGenerator r) {
        Sender sender = Stream.of(SenderKind.values()).flatMap(k -> pack.senders(k).stream())
                .filter(s -> s.name().equals(company)).findFirst().orElse(null);
        if (sender == null || sender.id().isEmpty() || !at.isBefore(chronicle.now()) || at.isBefore(chronicle.phoneStart())) {
            return;
        }
        texts.text(company, what).ifPresent(t -> {
            String body = t.fill(draws.stream("service.ref." + reference.id()), draws.stream("service.code." + origin.id()));
            Instant sent = at.minusMillis(r.nextLong(800, 6_000));
            made.add(new Made(sender, new SmsMessage(at, sent, true, body, true, null,
                    SmsMessage.MessageStatus.RECEIVED, null, origin)));
        });
    }
}
