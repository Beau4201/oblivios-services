// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleKind;
import org.oblivios.decoy.content.bundle.BundleLine;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.data.ServiceTexts;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;

/** Contacts, call log, SMS threads and voicemail, all of one life story. */
public final class PeopleSurface {
    private PeopleSurface() {}

    /**
     * The contacts are the world's people with a phone, the closest first, so the favourites are the closest people. The
     * calls, the voicemail and the blocked numbers are a view of the chronicle. Throws
     * {@link IllegalArgumentException} for a country without number data: no number is invented.
     */
    public static People generate(Persona p, World world, Chronicle chronicle, CountryPack c, Draws s) {
        PhoneNumbers phones = PhoneNumbers.of(c.code());
        RandomGenerator r = s.stream("people");
        LanguagePack lang = LanguagePack.of(p.language());
        LanguagePack service = LanguagePack.forService(c, lang.tag());
        List<WorldPerson> circle = world.people().stream().filter(w -> w.phone() != null).toList();
        int count = circle.size();
        Set<String> used = new HashSet<>();
        circle.forEach(w -> used.add(w.phone().e164()));
        String own = freshNumber(phones, r, used);

        String[] numbers = new String[count];
        boolean[] favourite = new boolean[count];
        LocalDate[] birthdays = new LocalDate[count];
        PhotoKind[] photos = new PhotoKind[count];
        for (int i = 0; i < count; i++) {
            numbers[i] = circle.get(i).phone().e164();
            favourite[i] = i < world.habits().favourites();
            birthdays[i] = r.nextInt(100) < 40 ? circle.get(i).birthDate() : null;
            photos[i] = r.nextInt(100) < 15 ? PhotoKind.INITIALS : PhotoKind.NONE;
        }

        CallLog log = CallLog.of(world, chronicle, phones, s);

        // personal and group threads come from the conversation pool (withConversations); only service threads are made here
        List<SmsThread> threads = ServiceMessages.of(world, chronicle, c, ServiceTexts.of(c, service.tag()), s);

        Map<String, Instant> lastCall = new HashMap<>();
        for (Call call : log.calls()) {
            lastCall.merge(call.number(), call.at(), (a, b) -> a.isAfter(b) ? a : b);
        }
        List<Contact> contacts = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            WorldPerson w = circle.get(i);
            contacts.add(new Contact(w.id(), w.label(), numbers[i], favourite[i], null, birthdays[i], lastCall.get(numbers[i]),
                    photos[i], w.relation(), w.birthDate().getYear(), w.gender(), w.group()));
        }
        return new People(own, contacts, log.calls(), threads, log.voicemails(), log.blocked());
    }

    /**
     * The people with their contacts in the groups the persona's writer bundle names, for a persona whose habit uses
     * groups: family, friends and work, each only where the bundle has a name for it (ADR-353).
     */
    public static People withGroups(People people, World world, Bundle words, Set<Fact> facts) {
        if (!world.habits().contactGroups()) {
            return people;
        }
        List<Contact> contacts = people.contacts().stream()
                .map(c -> new Contact(c.id(), c.name(), c.number(), c.favourite(), group(words, c.relation(), facts),
                        c.birthday(), c.lastContacted(), c.photo(), c.relation(), c.birthYear(), c.gender(), c.origin()))
                .toList();
        return new People(people.ownNumber(), contacts, people.calls(), people.threads(), people.voicemails(),
                people.blocked());
    }

    private static String group(Bundle words, Relation relation, Set<Fact> facts) {
        BundleKind kind = relation.isFamily() ? BundleKind.CONTACT_GROUP_FAMILY : switch (relation) {
            case BEST_FRIEND, FRIEND, OLD_FRIEND -> BundleKind.CONTACT_GROUP_FRIENDS;
            case COLLEAGUE, MANAGER, REPORT -> BundleKind.CONTACT_GROUP_WORK;
            default -> null;
        };
        return kind == null ? null
                : words.lines(kind, facts).stream().map(BundleLine::text).findFirst().orElse(null);
    }

    /**
     * The people with the picked conversations as threads: the conversations of one contact form one thread, each group
     * conversation its own. The time a contact was last contacted follows its calls and its one-to-one messages.
     */
    public static People withConversations(People people, List<FilledConversation> conversations) {
        Map<String, Contact> byId = new LinkedHashMap<>();
        people.contacts().forEach(c -> byId.put(c.id(), c));
        Map<String, List<SmsMessage>> personal = new LinkedHashMap<>();
        List<SmsThread> groups = new ArrayList<>();
        for (FilledConversation f : conversations) {
            if (f.group() == null) {
                personal.computeIfAbsent(f.contactIds().get(0), k -> new ArrayList<>()).addAll(f.messages());
            } else {
                List<SmsMessage> msgs = new ArrayList<>(f.messages());
                msgs.sort(Comparator.comparing(SmsMessage::at));
                List<String> numbers = f.contactIds().stream().map(id -> byId.get(id).number()).toList();
                groups.add(new SmsThread(String.join(";", numbers), null, msgs, f.contactIds(),
                        Origin.world(f.contactIds().get(0))));
            }
        }
        List<SmsThread> threads = new ArrayList<>(people.threads());
        Map<String, Instant> lastSms = new HashMap<>();
        for (Contact c : people.contacts()) {
            List<SmsMessage> msgs = personal.get(c.id());
            if (msgs == null) {
                continue;
            }
            msgs.sort(Comparator.comparing(SmsMessage::at));
            threads.add(new SmsThread(c.number(), null, msgs, List.of(), Origin.world(c.id())));
            lastSms.put(c.id(), msgs.get(msgs.size() - 1).at());
        }
        threads.addAll(groups);
        List<Contact> contacts = new ArrayList<>();
        for (Contact c : people.contacts()) {
            Instant a = c.lastContacted();
            Instant b = lastSms.get(c.id());
            Instant last = a == null ? b : b == null ? a : a.isAfter(b) ? a : b;
            contacts.add(new Contact(c.id(), c.name(), c.number(), c.favourite(), c.group(), c.birthday(), last, c.photo(), c.relation(),
                    c.birthYear(), c.gender(), c.origin()));
        }
        return new People(people.ownNumber(), contacts, people.calls(), threads, people.voicemails(), people.blocked());
    }

    private static String freshNumber(PhoneNumbers phones, RandomGenerator r, Set<String> used) {
        for (;;) {
            String n = phones.mobile(r).e164();
            if (used.add(n)) {
                return n;
            }
        }
    }
}
