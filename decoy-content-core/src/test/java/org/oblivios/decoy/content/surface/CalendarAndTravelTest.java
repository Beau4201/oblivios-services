// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.lang.LanguagePack;

/** The parts of the calendar that do not depend on the writer bundle: the birthdays, the holidays and the horizon. */
class CalendarAndTravelTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");

    @Test
    void birthdaysMatchContacts() {
        for (long n = 0; n < 10; n++) {
            CalendarTest.Setup s = CalendarTest.setup(n);
            for (Contact c : s.people().contacts()) {
                if (c.birthday() == null) {
                    continue;
                }
                boolean found = s.plan().events().stream().anyMatch(e -> e.yearly()
                        && e.start().atZone(ZoneOffset.UTC).getMonth() == c.birthday().getMonth()
                        && e.start().atZone(ZoneOffset.UTC).getDayOfMonth() == c.birthday().getDayOfMonth()
                        && e.title().contains(c.label()));
                assertTrue(found, "no yearly event for the birthday of " + c.label());
            }
        }
    }

    @Test
    void holidaysOfCountryPresent() {
        CalendarTest.Setup s = CalendarTest.setup(1);
        int year = LocalDate.ofInstant(NOW, ZoneOffset.UTC).getYear();
        LocalDate phoneStart = LocalDate.ofInstant(s.chronicle().phoneStart(), s.chronicle().zone());
        LocalDate horizon = LocalDate.ofInstant(NOW, ZoneOffset.UTC).plusDays(CalendarSurface.HORIZON_DAYS);
        for (int y = year - 2; y <= year + 1; y++) {
            for (LocalDate h : CalendarTest.nl().publicHolidays(y)) {
                if (h.isAfter(horizon) || h.isBefore(phoneStart)) {
                    continue;
                }
                boolean found = s.plan().events().stream().anyMatch(e -> !e.yearly() && e.allDay()
                        // the entry covers the day: days after one another under one name are one entry
                        && !e.start().isAfter(h.atStartOfDay(ZoneOffset.UTC).toInstant())
                        && !e.end().isBefore(h.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant())
                        && e.title().equals(LanguagePack.of("nl").text(CalendarTest.nl().holidayKey(h).orElseThrow())));
                assertTrue(found, "no event for the holiday " + h);
            }
        }
    }

    @Test
    void upcomingEntriesExistWithinTheHorizon() {
        // a calendar with nothing ahead is a tell; ahead means the coming holidays and the activities that go on, never past the horizon
        Instant limit = NOW.plus(Duration.ofDays(CalendarSurface.HORIZON_DAYS));
        for (long n = 0; n < 20; n++) {
            CalendarTest.Setup s = CalendarTest.setup(n);
            List<CalEvent> ahead = s.plan().events().stream().filter(e -> !e.yearly() && e.start().isAfter(NOW)).toList();
            assertFalse(ahead.isEmpty(), "nothing ahead for seed " + n);
            for (CalEvent e : ahead) {
                assertFalse(e.start().isAfter(limit), "beyond the horizon: " + e);
            }
            assertFalse(s.plan().events().stream().anyMatch(e -> e.yearly() && e.start().isAfter(NOW)));
        }
    }

    @Test
    void noEventBeyondTheHorizonOrBeforeThePhoneStart() {
        for (long n = 0; n < 15; n++) {
            CalendarTest.Setup s = CalendarTest.setup(n);
            for (CalEvent e : s.plan().events()) {
                assertFalse(e.start().isAfter(NOW.plus(Duration.ofDays(CalendarSurface.HORIZON_DAYS))), "event beyond the horizon: " + e);
                if (!e.yearly()) {
                    assertFalse(e.start().isBefore(s.chronicle().phoneStart().minus(Duration.ofDays(1))), "event before the phone start: " + e);
                }
            }
            for (Note note : s.plan().notes()) {
                assertFalse(note.created().isAfter(s.chronicle().now()));
                assertFalse(note.created().isBefore(s.chronicle().phoneStart()));
            }
        }
    }

    @Test
    void sameSeedSamePlans() {
        assertEquals(CalendarTest.setup(8).plan(), CalendarTest.setup(8).plan());
    }
}
