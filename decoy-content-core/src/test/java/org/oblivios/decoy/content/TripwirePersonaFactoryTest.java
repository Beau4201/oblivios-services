// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.country.PackChoice;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.data.AreaCodes;
import org.oblivios.decoy.content.surface.Call;
import org.oblivios.decoy.content.surface.CallType;
import org.oblivios.decoy.content.surface.Contact;

class TripwirePersonaFactoryTest {
    private static final Instant NOW = Instant.parse("2026-12-17T10:00:00Z");
    private static final int SEEDS = 200;

    private static PackChoice device(String country) {
        return Packs.forDevice(country, ZoneId.of("UTC"), Locale.ROOT);
    }

    private static TripwirePersona persona(long seed, Instant now) {
        return TripwirePersonaFactory.make(seed, device("NL"), now).orElseThrow();
    }

    @Test
    void neutralPackGivesNothing() {
        assertTrue(TripwirePersonaFactory.make(1, device(""), NOW).isEmpty());
        assertTrue(TripwirePersonaFactory.make(1, device("GB"), NOW).isEmpty());
        // a country without a number rule gives nothing, also where its pack was not a fall back
        assertTrue(TripwirePersonaFactory.make(1, new PackChoice(device("").pack(), false), NOW).isEmpty());
        // a pack that was fallen back to gives nothing, whatever its code
        assertTrue(TripwirePersonaFactory.make(1, new PackChoice(device("NL").pack(), true), NOW).isEmpty());
    }

    @Test
    void nlGivesSixToFifteenContacts() {
        Set<Integer> sizes = new java.util.HashSet<>();
        for (long seed = 0; seed < SEEDS; seed++) {
            List<Contact> contacts = persona(seed, NOW).contacts();
            sizes.add(contacts.size());
            assertEquals(contacts.size(), contacts.stream().map(Contact::id).distinct().count());
            assertTrue(contacts.stream().allMatch(c -> c.label().contains(" ") && c.created().isBefore(NOW)));
        }
        assertEquals(java.util.stream.IntStream.rangeClosed(6, 15).boxed().collect(Collectors.toSet()), sizes);
    }

    @Test
    void everyNumberIsTripwireNumber() {
        Set<String> areaCodes = AreaCodes.of("NL");
        for (long seed = 0; seed < SEEDS; seed++) {
            TripwirePersona p = persona(seed, NOW);
            List<String> numbers = new java.util.ArrayList<>();
            p.contacts().forEach(c -> c.numbers().forEach(n -> numbers.add(n.e164())));
            p.calls().forEach(c -> numbers.add(c.number()));
            for (String e164 : numbers) {
                assertTrue(e164.startsWith("+31"), e164);
                String national = e164.substring(3);
                assertTrue(areaCodes.stream().anyMatch(code -> national.startsWith(code)
                        && "019".indexOf(national.charAt(code.length())) >= 0), e164);
            }
        }
    }

    @Test
    void noMobileNumbers() {
        for (long seed = 0; seed < SEEDS; seed++) {
            for (Contact c : persona(seed, NOW).contacts()) {
                c.numbers().forEach(n -> {
                    assertFalse(n.e164().startsWith("+316"), n.e164());
                    assertFalse(n.stored().startsWith("06"), n.stored());
                });
            }
        }
    }

    @Test
    void callsReferenceContactsAndLieInThePast() {
        int missed = 0;
        for (long seed = 0; seed < SEEDS; seed++) {
            TripwirePersona p = persona(seed, NOW);
            Set<String> known = p.contacts().stream().flatMap(c -> c.numbers().stream()).map(n -> n.e164())
                    .collect(Collectors.toSet());
            Instant last = Instant.MIN;
            for (Call call : p.calls()) {
                assertTrue(known.contains(call.number()), call.number());
                assertTrue(call.at().isBefore(NOW.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant()));
                assertFalse(call.at().isBefore(last), "oldest first");
                assertEquals(call.type() == CallType.MISSED, call.durationSeconds() == 0);
                missed += call.type() == CallType.MISSED ? 1 : 0;
                last = call.at();
            }
        }
        assertTrue(missed > 0);
    }

    @Test
    void smsEmptyWithoutSourcedTemplate() {
        assertTrue(persona(7, NOW).threads().isEmpty());
    }

    @Test
    void sameSeedSamePersona() {
        assertEquals(persona(42, NOW), persona(42, NOW.plusSeconds(3_600)));
        assertFalse(persona(42, NOW).contacts().equals(persona(43, NOW).contacts()));
    }

    @Test
    void historyStaysPutAsDaysPass() {
        TripwirePersona today = persona(42, NOW);
        TripwirePersona later = persona(42, NOW.plusSeconds(5 * 86_400));
        assertEquals(today.contacts(), later.contacts());
        LocalDate from = LocalDate.parse("2026-11-22");
        LocalDate to = LocalDate.parse("2026-12-17");
        assertFalse(between(today, from, to).isEmpty());
        assertEquals(between(today, from, to), between(later, from, to));
    }

    private static List<Call> between(TripwirePersona p, LocalDate from, LocalDate to) {
        return p.calls().stream().filter(c -> {
            LocalDate day = LocalDate.ofInstant(c.at(), ZoneOffset.UTC);
            return !day.isBefore(from) && day.isBefore(to);
        }).toList();
    }

    @Test
    void calendarHoldsOnlyTheSourcedDaysOff() {
        var events = persona(42, NOW).events();
        assertTrue(events.stream().allMatch(e -> e.allDay() && !e.title().isEmpty() && e.end().isAfter(e.start())));
        LocalDate christmas = LocalDate.parse("2026-12-25");
        assertTrue(events.stream().anyMatch(e -> e.start().equals(christmas.atStartOfDay(ZoneOffset.UTC).toInstant())));
        assertTrue(events.stream().anyMatch(e -> e.origin().id().startsWith("tripwire.school.")));
    }
}
