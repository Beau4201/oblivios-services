// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleKind;
import org.oblivios.decoy.content.bundle.BundleLine;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.DeviceFacts;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.PhoneNumber;
import org.oblivios.decoy.content.country.PhoneNumber.NumberType;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.data.ServiceTexts;
import org.oblivios.decoy.content.data.Spreads;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.pool.FilledConversation;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.Labels;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;

/** Contacts, call log, SMS threads and voicemail, all of one life story. */
public final class PeopleSurface {
    /** The ten closest people count as close, [assumption]. */
    private static final int CLOSE = 10;
    /** A restore brings the older contacts onto the phone within this time of its first day, [assumption]. */
    static final Duration RESTORE = Duration.ofMinutes(10);

    private PeopleSurface() {}

    /**
     * The contacts are the people the persona saved, the closest first, so the starred ones are the closest, and the
     * practices of its life. The calls, the voicemail and the blocked numbers are a view of the chronicle. Throws
     * {@link IllegalArgumentException} for a country without number data: no number is invented.
     */
    public static People generate(World world, Chronicle chronicle, CountryPack c, DeviceFacts device, Draws s) {
        PhoneNumbers phones = PhoneNumbers.of(c.code());
        LanguagePack lang = LanguagePack.of(world.choices().language());
        LanguagePack service = LanguagePack.forService(c, lang.tag());
        CallLog log = CallLog.of(world, chronicle, phones, s);

        // personal and group threads come from the conversation pool (withConversations); only service threads are made here
        List<SmsThread> threads = ServiceMessages.of(world, chronicle, c, ServiceTexts.of(c, service.tag()), s);

        List<Contact> contacts = contacts(world, chronicle, phones, lang, Spreads.load(c.code()), device, firstSeen(log), s);
        return new People(contacts, log.calls(), threads, log.voicemails(), log.blocked());
    }

    private static List<Contact> contacts(World world, Chronicle chronicle, PhoneNumbers phones, LanguagePack lang,
            Spreads spreads, DeviceFacts device, Map<String, Instant> seen, Draws s) {
        boolean international = world.habits().savesInternational();
        List<WorldPerson> saved = world.people().stream().filter(w -> !w.label().isEmpty()).toList();
        List<String> tones = device.ringtones().stream().filter(t -> !t.equals(device.defaultRingtone())).toList();
        List<Contact> out = new ArrayList<>();
        for (int i = 0; i < saved.size(); i++) {
            WorldPerson w = saved.get(i);
            RandomGenerator r = s.stream("contacts." + w.id());
            List<ContactNumber> numbers = w.phone() == null ? List.of() : List.of(number(phones, w.phone(), international));
            double known = spreads.value(w.closeness() < CLOSE ? "contacts.birthday.close.percent"
                    : "contacts.birthday.other.percent");
            LocalDate birthday = r.nextInt(100) < known ? w.birthDate() : null;
            // the first is the closest person: the one with a ringtone of its own, where the habit gives one
            String ringtone = i == 0 && world.habits().contactRingtone() && !tones.isEmpty()
                    ? tones.get(s.stream("contacts.ringtone").nextInt(tones.size())) : null;
            Instant created = created(chronicle, spreads, w.phone() == null ? null : seen.get(w.phone().e164()), r);
            out.add(new Contact(w.id(), w.label(), numbers, List.of(), null, null, null, i < world.habits().favourites(),
                    null, birthday, ringtone, created, changed(created, chronicle, spreads, r), Origin.world(w.id())));
        }
        for (WorldPlace place : world.places()) {
            if (place.kind() != PlaceKind.DOCTOR && place.kind() != PlaceKind.DENTIST) {
                continue;
            }
            // a language without a word for the role saves no practice: no label is made up
            Labels.roleLabel(place.kind(), lang).ifPresent(label -> {
                RandomGenerator r = s.stream("contacts." + place.id());
                PhoneNumber landline = new PhoneNumber(CallLog.venueNumber(world, place.id(), phones, s), NumberType.FIXED);
                Instant created = created(chronicle, spreads, seen.get(landline.e164()), r);
                out.add(new Contact(place.id(), label, List.of(number(phones, landline, international)), List.of(),
                        place.name(), null, null, false, null, null, null, created,
                        changed(created, chronicle, spreads, r), Origin.world(place.id())));
            });
        }
        if (world.habits().duplicateContact()) {
            duplicate(world, chronicle, phones, spreads, saved, out, seen, s);
        }
        return out;
    }

    /**
     * One person saved twice, as real lists hold them: the same label and number, once with the country code and once
     * with the national prefix. Never a starred one, and without the birthday, which the calendar would show twice.
     */
    private static void duplicate(World world, Chronicle chronicle, PhoneNumbers phones, Spreads spreads,
            List<WorldPerson> saved, List<Contact> out, Map<String, Instant> seen, Draws s) {
        List<WorldPerson> candidates = saved.stream().skip(world.habits().favourites()).filter(w -> w.phone() != null)
                .toList();
        if (candidates.isEmpty()) {
            return;
        }
        RandomGenerator r = s.stream("contacts.duplicate");
        WorldPerson w = candidates.get(r.nextInt(candidates.size()));
        Instant created = created(chronicle, spreads, seen.get(w.phone().e164()), r);
        out.add(new Contact(w.id() + "#2", w.label(),
                List.of(number(phones, w.phone(), !world.habits().savesInternational())), List.of(), null, null, null,
                false, null, null, null, created, created, Origin.world(w.id())));
    }

    private static ContactNumber number(PhoneNumbers phones, PhoneNumber n, boolean international) {
        return new ContactNumber(n.e164(), phones.stored(n, international), n.type());
    }

    /**
     * Most contacts came with the restore of the phone's first day; the others were saved at any time since. A saved
     * number is no bare number in the log, so a contact is made at the latest an hour before its first call or
     * voicemail ({@code seen}, null when the number has none), and nobody saves one in the middle of the night.
     */
    private static Instant created(Chronicle chronicle, Spreads spreads, Instant seen, RandomGenerator r) {
        Instant start = chronicle.phoneStart();
        long restore = RESTORE.toMillis();
        Instant drawn = r.nextInt(100) < spreads.value("contacts.restored.percent")
                ? start.plusMillis(r.nextLong(restore))
                : start.plusMillis(r.nextLong(restore + 1, Duration.between(start, chronicle.now()).toMillis()));
        if (seen != null && drawn.isAfter(seen)) {
            Instant before = seen.minusSeconds(r.nextLong(60, 3_600));
            drawn = before.isBefore(start) ? start : before;
        }
        Instant at = chronicle.availability().awake(drawn, r);
        if (at.isAfter(chronicle.now())) {
            // a sleep that runs past now: the evening before it
            Instant evening = chronicle.availability().awakeBefore(drawn, r);
            return evening.isBefore(start) ? start : evening;
        }
        if (seen != null && at.isAfter(seen)) {
            // the first trace may be a missed call in the night: the contact is then made the evening before
            Instant evening = chronicle.availability().awakeBefore(seen, r);
            return evening.isBefore(start) ? start : evening;
        }
        return at;
    }

    static Instant changed(Instant created, Chronicle chronicle, Spreads spreads, RandomGenerator r) {
        long span = Duration.between(created, chronicle.now()).toMillis();
        if (r.nextInt(100) >= spreads.value("contacts.changed.percent") || span <= 1) {
            return created;
        }
        Instant at = chronicle.availability().awake(created.plusMillis(r.nextLong(1, span)), r);
        return at.isAfter(chronicle.now()) ? created : at;
    }

    /** The first call or voicemail of each number, by E.164. */
    private static Map<String, Instant> firstSeen(CallLog log) {
        Map<String, Instant> first = new HashMap<>();
        log.calls().forEach(c -> first.merge(c.number(), c.at(), (a, b) -> a.isBefore(b) ? a : b));
        log.voicemails().forEach(v -> first.merge(v.fromNumber(), v.at(), (a, b) -> a.isBefore(b) ? a : b));
        return first;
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
                .map(c -> new Contact(c.id(), c.label(), c.numbers(), c.emails(), c.company(), c.title(), c.note(),
                        c.starred(), world.person(c.origin().id()).map(w -> group(words, w.relation(), facts)).orElse(null),
                        c.birthday(), c.ringtone(), c.created(), c.changed(), c.origin()))
                .toList();
        return new People(contacts, people.calls(), people.threads(), people.voicemails(), people.blocked());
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
     * As {@link #withConversations(People, List)}, and a contact whose number holds a message older than the contact is
     * made before that message: a saved number is no bare number in the messages either.
     */
    public static People withConversations(People people, List<FilledConversation> conversations, Chronicle chronicle, Draws s) {
        People with = withConversations(people, conversations);
        Map<String, Instant> first = new HashMap<>();
        for (SmsThread t : with.threads()) {
            for (SmsMessage m : t.messages()) {
                for (String number : t.address().split(";")) {
                    first.merge(number, m.at(), (a, b) -> a.isBefore(b) ? a : b);
                }
            }
        }
        List<Contact> contacts = with.contacts().stream().map(c -> {
            Instant seen = c.numbers().stream().map(n -> first.get(n.e164())).filter(Objects::nonNull)
                    .min(Comparator.naturalOrder()).orElse(null);
            if (seen == null || !c.created().isAfter(seen)) {
                return c;
            }
            Instant created = before(chronicle, seen, s.stream("contacts.texted." + c.id()));
            return new Contact(c.id(), c.label(), c.numbers(), c.emails(), c.company(), c.title(), c.note(), c.starred(),
                    c.group(), c.birthday(), c.ringtone(), created, c.changed().equals(c.created()) ? created : c.changed(),
                    c.origin());
        }).toList();
        return new People(contacts, with.calls(), with.threads(), with.voicemails(), with.blocked());
    }

    /** A moment of being awake before {@code seen}, a minute to an hour before it, never before the phone started. */
    private static Instant before(Chronicle chronicle, Instant seen, RandomGenerator r) {
        Instant at = chronicle.availability().awakeBefore(seen.minusSeconds(r.nextLong(60, 3_600)), r);
        return at.isBefore(chronicle.phoneStart()) ? chronicle.phoneStart() : at;
    }

    /**
     * The people with the picked conversations as threads: the conversations of one contact form one thread, each group
     * conversation its own. When a contact was last contacted is the platform's own to keep.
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
                List<String> numbers = f.contactIds().stream().map(id -> byId.get(id).numbers().get(0).e164()).toList();
                groups.add(new SmsThread(String.join(";", numbers), null, msgs, f.contactIds(),
                        Origin.world(f.contactIds().get(0))));
            }
        }
        List<SmsThread> threads = new ArrayList<>(people.threads());
        for (Contact c : people.contacts()) {
            List<SmsMessage> msgs = personal.get(c.id());
            if (msgs == null) {
                continue;
            }
            msgs.sort(Comparator.comparing(SmsMessage::at));
            threads.add(new SmsThread(c.numbers().get(0).e164(), null, msgs, List.of(), Origin.world(c.id())));
        }
        threads.addAll(groups);
        return new People(people.contacts(), people.calls(), threads, people.voicemails(), people.blocked());
    }
}
