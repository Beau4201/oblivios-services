// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.country.SenderKind;
import org.oblivios.decoy.content.data.MailTexts;
import org.oblivios.decoy.content.data.MailTexts.What;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.surface.MailMessage.MailFolder;
import org.oblivios.decoy.content.world.World;

/**
 * The mailbox of the story as a view of the chronicle: the mail of an order and of a booking right after it, the mail
 * of a delivery shortly before the door, and the newsletters of the shops the persona ordered from, all from the
 * companies of the country pack and worded by the texts of {@link MailTexts}. An event whose company has no text leaves
 * no mail, and there is no personal mail, because a contact has no address and an invented one could belong to a real
 * person, and no mail of the apps the owner signs in to, because that mail is real (ADR-317). When the server ignores
 * the date of an appended message the plan is empty and carries the notice that refuses the step. The shares and spans
 * below have no source and are {@code [assumption]}.
 */
public final class MailSurface {
    private static final DateTimeFormatter APPEND = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss Z", Locale.US);

    private static final long SOONEST_MILLIS = 5_000;
    private static final long LATEST_MILLIS = 300_000;
    private static final int PARCEL_AHEAD_MINUTES = 240;
    private static final int PARCEL_AT_LEAST_MINUTES = 60;
    /** The first newsletter comes within this many days of the first order of the shop. */
    private static final int FIRST_NEWSLETTER_DAYS = 14;
    /** The days between two newsletters of a shop: under a month, so a subscribed mailbox is never a month old. */
    private static final int NEWSLETTER_EVERY_MIN = 14;
    private static final int NEWSLETTER_EVERY_MAX = 28;
    /** The shop of the latest order is subscribed (an opt-in at the checkout), every other shop with this chance. */
    private static final double OTHER_SHOP_SUBSCRIBED = 0.5;
    private static final LocalTime NEWSLETTER_FROM = LocalTime.of(7, 0);
    private static final int NEWSLETTER_SPAN_SECONDS = 14 * 3600;

    private MailSurface() {}

    /** The IMAP internal date of an appended message: {@code 01-Jan-2023 09:15:00 +0100}. */
    public static String appendDate(Instant when, ZoneId zone) {
        return APPEND.withZone(zone).format(when);
    }

    public static MailPlan generate(Persona p, World world, Chronicle chronicle, CountryPack country, MailTexts texts,
            ServerProbe probe, Draws draws) {
        if (probe == ServerProbe.IGNORED) {
            return new MailPlan(List.of(), Optional.of("The mail server ignores the date of an appended message, so a mailbox of old mail "
                    + "cannot be built here: every message would carry today's date, which is a tell. Use another address, or skip the mailbox step."));
        }
        View v = new View(p.inputs().givenName().split(" ")[0], chronicle, country, texts, draws);
        List<MailMessage> out = new ArrayList<>();
        v.ofEvents(out);
        v.newsletters(out);
        out.sort(Comparator.comparing(MailMessage::date).thenComparing(MailMessage::from).thenComparing(MailMessage::subject));
        // the newest is unread by the habit, the others were read
        if (!out.isEmpty() && draws.stream("mail.unread").nextDouble() < world.habits().unreadShare()) {
            MailMessage m = out.get(out.size() - 1);
            out.set(out.size() - 1, new MailMessage(m.from(), m.subject(), m.body(), m.date(), m.folder(), false, m.attachmentKeys(), m.origin()));
        }
        return new MailPlan(out, Optional.empty());
    }

    private static final class View {
        private final String name;
        private final Chronicle chronicle;
        private final CountryPack country;
        private final MailTexts texts;
        private final Draws draws;
        private final ZoneId zone;

        View(String name, Chronicle chronicle, CountryPack country, MailTexts texts, Draws draws) {
            this.name = name;
            this.chronicle = chronicle;
            this.country = country;
            this.texts = texts;
            this.draws = draws;
            this.zone = chronicle.zone();
        }

        /** The company of every booking: one of the transport senders of the pack that has a text, the same for the whole phone. */
        private Optional<String> bookingCompany() {
            List<String> from = country.senders(SenderKind.TRANSPORT).stream().map(Sender::name)
                    .filter(n -> !texts.texts(n, What.BOOKING).isEmpty()).sorted().toList();
            return from.isEmpty() ? Optional.empty() : Optional.of(from.get(draws.stream("mail.booking.company").nextInt(from.size())));
        }

        void ofEvents(List<MailMessage> out) {
            Optional<String> booking = bookingCompany();
            for (Event e : chronicle.events()) {
                if (!e.traces().contains(Trace.MAIL)) {
                    continue;
                }
                RandomGenerator r = draws.stream("mail.after." + e.id());
                switch (e.kind()) {
                    case ORDER -> add(out, e.company(), What.ORDER, e.start().plusMillis(r.nextLong(SOONEST_MILLIS, LATEST_MILLIS)), e);
                    case BOOKING -> booking.ifPresent(company -> add(out, company, What.BOOKING,
                            e.start().plusMillis(r.nextLong(SOONEST_MILLIS, LATEST_MILLIS)), e));
                    case DELIVERY -> {
                        Instant ahead = e.start().minusSeconds(60L * r.nextInt(PARCEL_AT_LEAST_MINUTES, PARCEL_AHEAD_MINUTES));
                        // never before the order it belongs to
                        Instant ordered = chronicle.event(e.origin().id()).map(Event::start).orElse(ahead);
                        add(out, e.company(), What.DELIVERY, ahead.isAfter(ordered) ? ahead : e.start(), e);
                    }
                    default -> {
                        // no other event leaves a mail
                    }
                }
            }
        }

        private void add(List<MailMessage> out, String company, What what, Instant at, Event cause) {
            List<MailTexts.Template> variants = texts.texts(company, what);
            if (variants.isEmpty() || !at.isBefore(chronicle.now()) || at.isBefore(chronicle.phoneStart())) {
                return;
            }
            MailTexts.Template template = variants.get(draws.stream("mail.pick." + cause.id()).nextInt(variants.size()));
            // every text of one order shows the same reference, the same as its parcel text does
            Origin reference = cause.origin().kind() == Origin.Kind.EVENT ? cause.origin() : Origin.event(cause.id());
            MailTexts.Filled text = template.fill(name, draws.stream("service.ref." + reference.id()));
            out.add(new MailMessage(company, text.subject(), text.body(), at, MailFolder.INBOX, true, List.of(), Origin.event(cause.id())));
        }

        /** The newsletters of the shops ordered from, from the first order on, never twice the same text in a row. */
        void newsletters(List<MailMessage> out) {
            Map<String, List<Event>> orders = new LinkedHashMap<>();
            String latest = "";
            for (Event e : chronicle.events()) {
                if (e.kind() == EventKind.ORDER && !e.company().isEmpty()) {
                    orders.computeIfAbsent(e.company(), k -> new ArrayList<>()).add(e);
                    latest = e.company();
                }
            }
            for (Map.Entry<String, List<Event>> shop : orders.entrySet()) {
                String company = shop.getKey();
                List<MailTexts.Template> variants = texts.texts(company, What.NEWSLETTER);
                boolean subscribed = company.equals(latest)
                        || draws.stream("mail.news.subscribed." + company).nextDouble() < OTHER_SHOP_SUBSCRIBED;
                if (variants.isEmpty() || !subscribed) {
                    continue;
                }
                Event first = shop.getValue().get(0);
                RandomGenerator r = draws.stream("mail.news." + company);
                LocalDate day = first.start().atZone(zone).toLocalDate().plusDays(r.nextInt(1, FIRST_NEWSLETTER_DAYS + 1));
                int previous = -1;
                while (true) {
                    Instant at = day.atTime(NEWSLETTER_FROM).atZone(zone).toInstant()
                            .plusSeconds(r.nextInt(NEWSLETTER_SPAN_SECONDS)).plusMillis(r.nextInt(1000));
                    if (!at.isBefore(chronicle.now())) {
                        break;
                    }
                    if (!at.isBefore(chronicle.phoneStart())) {
                        int pick = previous < 0 || variants.size() == 1 ? r.nextInt(variants.size())
                                : (previous + 1 + r.nextInt(variants.size() - 1)) % variants.size();
                        previous = pick;
                        MailTexts.Filled text = variants.get(pick).fill(name, draws.stream("mail.news.ref." + company + "." + at.toEpochMilli()));
                        out.add(new MailMessage(company, text.subject(), text.body(), at, MailFolder.INBOX, true, List.of(), Origin.event(first.id())));
                    }
                    day = day.plusDays(r.nextInt(NEWSLETTER_EVERY_MIN, NEWSLETTER_EVERY_MAX + 1));
                }
            }
        }
    }
}
