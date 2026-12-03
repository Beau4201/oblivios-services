// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.check.rules;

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
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.surface.SmsThread;

/**
 * {@code G-TIDY}: a phone whose loose ends lie outside the ranges {@code tidiness.*} of the spreads, too tidy as much
 * as too loose (ADR-337). Two shares, each judged from 20 items on ({@code [assumption]}): contacts with a number
 * that no call, voicemail or thread reaches; and service texts and mails whose sender shows nowhere else, in no visit, saved login,
 * calendar entry or note. A third, calendar entries with every trace, is removed (ADR-384): an examiner cannot know a
 * person's habits and nothing in the generator wrote the traces it asked for.
 */
public final class GTidy implements ExaminerRule {
    private static final int ENOUGH = 20;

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
        List<String> senders = new ArrayList<>();
        for (SmsThread t : v.people().threads()) {
            if (t.senderKind() != null) {
                String company = companies.getOrDefault(t.address(), t.address());
                t.messages().stream().filter(SmsMessage::incoming).forEach(m -> senders.add(company));
            }
        }
        v.mail().messages().forEach(m -> senders.add(m.from()));
        String elsewhere = joined(Stream.of(
                v.browser().history().stream().map(x -> x.domain() + " " + x.url()),
                v.vault().entries().stream().map(x -> x.domain()),
                v.calendar().events().stream().map(CalEvent::title),
                v.calendar().notes().stream().map(x -> x.text())).flatMap(s -> s));
        long unexplained = senders.stream().filter(s -> !elsewhere.contains(plain(s))).count();
        judge(unexplained, senders.size(), "tidiness.unexplainedMessages", "service messages whose cause shows nowhere", spreads,
                out);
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
