// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.PackChoice;
import org.oblivios.decoy.content.country.PhoneNumber;
import org.oblivios.decoy.content.data.CityRef;
import org.oblivios.decoy.content.data.HolidayData;
import org.oblivios.decoy.content.data.NameData;
import org.oblivios.decoy.content.data.PhoneNumbers;
import org.oblivios.decoy.content.data.PlaceData;
import org.oblivios.decoy.content.data.SchoolHoliday;
import org.oblivios.decoy.content.data.TripwireNumbers;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.surface.CalEvent;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;
import org.oblivios.decoy.content.surface.ContactNumber;

/**
 * The decoy of one app (Tripwire design 5.3, ADR-469, ADR-470). It builds no world and no life story: names, numbers and
 * days off come straight from the sourced data. The same seed gives the same address book for good, and a call keeps its
 * day as the days pass, so an app that reads twice sees one history. No message is served: the service texts need a
 * world, and no text is made up.
 */
public final class TripwirePersonaFactory {
    private static final int MIN_CONTACTS = 6;
    private static final int MAX_CONTACTS = 15;
    private static final int FIRST_BIRTH_YEAR = 1955;
    private static final int LAST_BIRTH_YEAR = 2005;
    // a fixed date, not one counted back from now: a contact keeps the day it was made, and a call its number in the log
    private static final LocalDate FIRST_DAY = LocalDate.of(2024, 1, 1);
    private static final int CREATED_SPAN_DAYS = 700;
    // what a phone keeps per SIM: config_maximumCallLogEntriesPerSim of the platform
    private static final int MAX_CALLS = 500;
    private static final int CALLS_A_DAY = 2;
    // shortcut: hours of UTC, within waking hours in the one country with a number rule; a zone of the pack would replace it
    private static final int FIRST_HOUR = 7;
    private static final int WAKING_MILLIS = 13 * 3_600_000;
    // shortcut: uniform durations; the call shape data would replace them if an app could tell
    private static final int MIN_SECONDS = 20;
    private static final int MAX_SECONDS = 600;

    private TripwirePersonaFactory() {}

    /** Empty for a device without a country pack or a country without a number rule: the real data then stays. */
    public static Optional<TripwirePersona> make(long seed, PackChoice choice, Instant now) {
        CountryPack pack = choice.pack();
        if (choice.fellBack() || !TripwireNumbers.supports(pack.code())) {
            return Optional.empty();
        }
        Draws draws = Draws.of(Seed.of(seed, 0));
        List<CityRef> places = PlaceData.load(pack.code()).municipalities();
        CityRef home = places.get(draws.stream("tripwire.home").nextInt(places.size()));
        List<Contact> contacts = contacts(draws, pack.code(), home);
        LocalDate today = LocalDate.ofInstant(now, ZoneOffset.UTC);
        List<Call> calls = calls(draws, contacts, today);
        int dropped = Math.max(0, calls.size() - MAX_CALLS);
        return Optional.of(new TripwirePersona(pack.code(), contacts, calls.subList(dropped, calls.size()), dropped, List.of(),
                events(pack, home, today)));
    }

    private static List<Contact> contacts(Draws draws, String country, CityRef home) {
        NameData names = NameData.load(country);
        PhoneNumbers numbers = PhoneNumbers.of(country);
        int count = MIN_CONTACTS + draws.stream("tripwire.contacts").nextInt(MAX_CONTACTS - MIN_CONTACTS + 1);
        List<Contact> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String id = "tripwire.contact." + i;
            RandomGenerator r = draws.stream(id);
            Gender gender = Gender.values()[r.nextInt(Gender.values().length)];
            String label = names.given(gender, r.nextInt(FIRST_BIRTH_YEAR, LAST_BIRTH_YEAR + 1), r) + " "
                    + names.family(gender, r);
            PhoneNumber n = TripwireNumbers.fixedLine(country, home.municipality(), r);
            Instant created = awake(FIRST_DAY.plusDays(r.nextInt(CREATED_SPAN_DAYS)), r);
            out.add(new Contact(id, label, List.of(new ContactNumber(n.e164(), numbers.stored(n, false), n.type())),
                    List.of(), null, null, null, false, null, null, null, created, created, Origin.world(id)));
        }
        return out;
    }

    /** A moment of that day, as exact as the clock of a phone. */
    private static Instant awake(LocalDate day, RandomGenerator r) {
        return day.atTime(FIRST_HOUR, 0).toInstant(ZoneOffset.UTC).plusMillis(r.nextInt(WAKING_MILLIS));
    }

    /** Every call from the first day to yesterday, each day drawn from its date alone, the oldest first. */
    private static List<Call> calls(Draws draws, List<Contact> contacts, LocalDate today) {
        List<Call> out = new ArrayList<>();
        for (LocalDate day = FIRST_DAY; day.isBefore(today); day = day.plusDays(1)) {
            String id = "tripwire.call." + day.toEpochDay();
            RandomGenerator r = draws.stream(id);
            List<Call> ofDay = new ArrayList<>();
            for (int i = r.nextInt(CALLS_A_DAY + 1); i > 0; i--) {
                String number = contacts.get(r.nextInt(contacts.size())).numbers().get(0).e164();
                CallType type = List.of(CallType.INCOMING, CallType.OUTGOING, CallType.MISSED).get(r.nextInt(3));
                int seconds = type == CallType.MISSED ? 0 : r.nextInt(MIN_SECONDS, MAX_SECONDS + 1);
                Instant at = awake(day, r);
                ofDay.add(new Call(number, at, seconds, type, Call.Presentation.ALLOWED, Origin.event(id + "." + i)));
            }
            ofDay.sort(Comparator.comparing(Call::at));
            out.addAll(ofDay);
        }
        return out;
    }

    /**
     * The public holidays of the country and the school holidays of the home region, the earliest first, from the year of the
     * first day to next year: at New Year the entries of a further year come behind the ones that an app has numbers of.
     */
    private static List<CalEvent> events(CountryPack pack, CityRef home, LocalDate today) {
        LanguagePack names = LanguagePack.forService(pack, "");
        int first = FIRST_DAY.getYear();
        int last = today.getYear() + 1;
        List<CalEvent> out = new ArrayList<>();
        for (int year = first; year <= last; year++) {
            for (LocalDate day : pack.publicHolidays(year)) {
                String key = pack.holidayKey(day).orElseThrow();
                if (names.has(key)) {
                    out.add(allDay(names.text(key), day, day, "tripwire.holiday." + day));
                }
            }
        }
        for (SchoolHoliday h : HolidayData.load(pack.code()).holidays(home.schoolRegion())) {
            if (h.to().getYear() >= first && h.from().getYear() <= last) {
                out.add(allDay(h.name(), h.from(), h.to(), "tripwire.school." + h.from()));
            }
        }
        out.sort(Comparator.comparing(CalEvent::start));
        return out;
    }

    private static CalEvent allDay(String title, LocalDate from, LocalDate to, String id) {
        return new CalEvent(title, from.atStartOfDay(ZoneOffset.UTC).toInstant(),
                to.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant(), true, "", "", List.of(), "", null, Set.of(),
                Origin.world(id));
    }
}
