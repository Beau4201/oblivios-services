// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.oblivios.decoy.content.country.SenderKind;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.check.ExaminerRule;
import org.oblivios.decoy.content.check.PhoneViews;
import org.oblivios.decoy.content.check.Violation;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Sender;
import org.oblivios.decoy.content.data.SiteData;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.MailMessage;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * {@code G-TIDY}: a phone whose loose ends lie outside the ranges {@code tidiness.*} of the spreads, too tidy as much
 * as too loose (ADR-337). Two shares, each judged from 20 items on ({@code [assumption]}): contacts with a number
 * that no call, voicemail or thread reaches; and service texts and mails whose cause shows nowhere: the sender, by name or
 * by the domain of its site, in no visit, saved login, calendar entry or note, and for a parcel carrier no mail of a shop
 * shortly before; a shop's own mail is left to {@code S-CAUSE} (owner, 2026-12-03), and an operator's welcome abroad needs none. A third, calendar entries with every trace, is removed (ADR-384): an examiner cannot know a
 * person's habits and nothing in the generator wrote the traces it asked for.
 */
public final class GTidy implements ExaminerRule {
    private static final int ENOUGH = 20;
    /** How long before a carrier's message the order may lie: delivery takes 4 days, and waits out a trip {@code [assumption]}. */
    private static final Duration ORDERED_WITHIN = Duration.ofDays(21);

    private record Sent(String company, Instant at) {}

    @Override
    public String id() {
        return "G-TIDY";
    }

    @Override
    public void check(PhoneViews v, Persona persona, CountryPack pack, Instant now, List<Violation> out) {
        Spreads spreads = Spreads.load(pack.code());
        unusedContacts(v, spreads, out);
        unexplainedMessages(v, pack, spreads, out);
    }

    private void unusedContacts(PhoneViews v, Spreads spreads, List<Violation> out) {
        Set<String> reached = new HashSet<>();
        v.people().calls().forEach(c -> reached.add(c.number()));
        v.people().voicemails().forEach(m -> reached.add(m.fromNumber()));
        v.people().threads().forEach(t -> {
            reached.addAll(Arrays.asList(t.address().split(";")));
            reached.addAll(t.members());
        });
        // a contact with an address and no number cannot be called or texted: no loose end, and outside the persona's draw
        List<Contact> callable = v.people().contacts().stream().filter(c -> !c.numbers().isEmpty()).toList();
        long unused = callable.stream().filter(c -> c.numbers().stream().noneMatch(n -> reached.contains(n.e164()))).count();
        judge(unused, callable.size(), "tidiness.unusedContacts", "contacts never used", spreads, out);
    }

    private void unexplainedMessages(PhoneViews v, CountryPack pack, Spreads spreads, List<Violation> out) {
        Map<String, String> companies = new HashMap<>(); // a thread shows the sender id, the other stores name the company
        for (SenderKind kind : SenderKind.values()) {
            pack.senders(kind).stream().filter(s -> !s.id().isEmpty()).forEach(s -> companies.put(s.id(), s.name()));
        }
        List<Sent> sent = new ArrayList<>();
        for (SmsThread t : v.people().threads()) {
            if (t.senderKind() != null) {
                String company = companies.getOrDefault(t.address(), t.address());
                // an operator's text without a code is its welcome abroad, which crossing the border causes: no page,
                // login or order goes before it
                t.messages().stream().filter(SmsMessage::incoming)
                        .filter(m -> t.senderKind() != SenderKind.OPERATOR || SCause.CODE.matcher(m.body()).find())
                        .forEach(m -> sent.add(new Sent(company, m.at())));
            }
        }
        v.mail().messages().forEach(m -> sent.add(new Sent(m.from(), m.date())));
        String elsewhere = joined(Stream.of(
                v.browser().history().stream().map(x -> x.domain() + " " + x.url()),
                v.vault().entries().stream().map(x -> x.domain()),
                v.calendar().events().stream().map(CalEvent::title),
                v.calendar().notes().stream().map(x -> x.text())).flatMap(s -> s));
        Set<String> carriers = names(pack, SenderKind.PARCEL);
        Set<String> shops = names(pack, SenderKind.SHOP);
        List<Instant> shopMails = v.mail().messages().stream().filter(m -> shops.contains(m.from())).map(MailMessage::date).toList();
        // a shop's mail has its cause in an order that S-CAUSE judges, and years of it show in no 90 days of history
        sent.removeIf(s -> shops.contains(s.company()));
        SiteData sites = SiteData.load(pack.code());
        long unexplained = sent.stream()
                .filter(s -> !elsewhere.contains(plain(s.company())))
                // a company whose site is not named after it shows by the site's domain
                .filter(s -> sites.ofCompany(s.company()).map(x -> !elsewhere.contains(plain(x.domain()))).orElse(true))
                // a parcel's cause is an order, which a mail of a shop shortly before shows
                .filter(s -> !carriers.contains(s.company()) || shopMails.stream()
                        .noneMatch(at -> !at.isAfter(s.at()) && !at.isBefore(s.at().minus(ORDERED_WITHIN))))
                .count();
        judge(unexplained, sent.size(), "tidiness.unexplainedMessages", "service messages whose cause shows nowhere", spreads,
                out);
    }

    private static Set<String> names(CountryPack pack, SenderKind kind) {
        return pack.senders(kind).stream().map(Sender::name).collect(Collectors.toSet());
    }

    /** One line for each text, so that nothing is found across two of them. */
    private static String joined(Stream<String> texts) {
        return texts.map(GTidy::plain).collect(Collectors.joining("\n"));
    }

    private static String plain(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private void judge(long part, int all, String key, String what, Spreads spreads, List<Violation> out) {
        if (all < ENOUGH) {
            return;
        }
        double share = (double) part / all;
        double low = spreads.value(key + ".low");
        double high = spreads.value(key + ".high");
        if (share < low || share > high) {
            out.add(new Violation(id(), String.format(Locale.ROOT, "%d of %d %s: %.2f, outside %.2f to %.2f", part, all, what,
                    share, low, high)));
        }
    }
}
