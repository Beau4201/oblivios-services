// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.PersonaInputs;
import org.oblivios.decoy.content.Seed;
import org.oblivios.decoy.content.TestSetup;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleKind;
import org.oblivios.decoy.content.bundle.BundlePicker;
import org.oblivios.decoy.content.bundle.BundleReader;
import org.oblivios.decoy.content.bundle.TestBundles;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.country.Packs;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.origin.Sourced;
import org.oblivios.decoy.content.persona.PersonaProfile;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.persona.PersonaProfile.Gender;
import org.oblivios.decoy.content.persona.PersonaProfile.JobKind;
import org.oblivios.decoy.content.persona.PersonaProfile.Transport;
import org.oblivios.decoy.content.persona.Profiles;
import org.oblivios.decoy.content.persona.WorkPattern;
import org.oblivios.decoy.content.story.MonthCount;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.story.VolumeCounts;
import org.oblivios.decoy.content.story.VolumeModel;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;

/** Task 16: the calendar, the alarms and the notes as views of the chronicle and of the persona's writer bundle. */
class CalendarTest {
    private static final Instant NOW = Instant.parse("2026-11-25T12:00:00Z");

    record Setup(Persona persona, World world, Chronicle chronicle, People people, Bundle words, CalendarPlan plan) {}

    static CountryPack nl() {
        return Packs.forDevice("NL", ZoneId.of("Europe/Amsterdam"), Locale.ROOT).pack();
    }

    private static PersonaProfile open() {
        return PersonaProfile.open(new PersonaInputs("Sam", "Example", "Utrecht", "NL", ZoneId.of("Europe/Amsterdam"),
                Locale.forLanguageTag("nl-NL")));
    }

    private static PersonaProfile profile(UnaryOperator<PersonaProfile.Builder> answers) {
        PersonaInputs in = Profiles.inputs();
        PersonaInputs at = new PersonaInputs(in.givenName(), in.familyName(), "utrecht", in.countryCode(), in.zone(), in.locale());
        return answers.apply(PersonaProfile.builder(at).birthYear(1988).gender(Gender.FEMALE).languages(List.of("nl"))
                .transport(Transport.BIKE).children(List.of()).activities(List.of())).build();
    }

    /** {@code words} null takes the test bundle that fits the persona. */
    /** An office worker with three trips of the answers, one of them in the summer holidays; no activity. */
    private static PersonaProfile travelling() {
        return profile(b -> b.trips(List.of(
                new org.oblivios.decoy.content.persona.TripAnswer(YearMonth.of(2026, 7), 9, "FR", PersonaProfile.TravelMode.CAR),
                new org.oblivios.decoy.content.persona.TripAnswer(YearMonth.of(2026, 4), 5, "DE", PersonaProfile.TravelMode.TRAIN),
                new org.oblivios.decoy.content.persona.TripAnswer(YearMonth.of(2026, 2), 4, "BE", PersonaProfile.TravelMode.TRAIN)))
                .activities(List.of(
                        new org.oblivios.decoy.content.persona.ActivityAnswer(PersonaProfile.ActivityKind.GYM, DayOfWeek.TUESDAY,
                                LocalTime.of(19, 0), 60, null),
                        new org.oblivios.decoy.content.persona.ActivityAnswer(PersonaProfile.ActivityKind.RUNNING, DayOfWeek.SATURDAY,
                                LocalTime.of(9, 0), 45, null))));
    }

    private static Setup setup(long n, PersonaProfile profile, int months, Bundle words) {
        Persona p = TestSetup.derive(Seed.of(n, 1), profile, 2026);
        List<MonthCount> counts = new ArrayList<>();
        for (int i = 0; i < months; i++) {
            counts.add(new MonthCount(YearMonth.of(2026, 10).minusMonths(months - 1L - i), 60 + i * 5, 10, 8, 1_000_000L));
        }
        TestSetup.Told told = TestSetup.tell(p, VolumeModel.fromCounts(new VolumeCounts(counts), Draws.of(Seed.of(n, 2))), nl(), NOW,
                Draws.of(Seed.of(n, 3)), Draws.of(Seed.of(n, 4)));
        Bundle bundle = words != null ? words : BundlePicker.pick(TestBundles.all(), p, Draws.of(Seed.of(n, 6)));
        CalendarPlan plan = CalendarSurface.generate(told.world(), told.chronicle(), told.people(), nl(), bundle,
                Draws.of(Seed.of(n, 5)));
        return new Setup(p, told.world(), told.chronicle(), told.people(), bundle, plan);
    }

    static Setup setup(long n) {
        return setup(n, open(), 30, null);
    }

    /** DECOY-R4: a gift note (a note that is no task) is never written for the persona's own birthday. */
    @Test
    void noGiftNoteIsWrittenForThePersonsOwnBirthday() {
        int gifts = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            for (Note note : s.plan().notes()) {
                if (!note.task()) {
                    gifts++;
                    org.oblivios.decoy.content.chronicle.Event e = s.chronicle().event(note.origin().id()).orElseThrow();
                    assertFalse(e.people().contains(s.world().self().id()), "a gift note for the persona's own birthday: " + note);
                }
            }
        }
        assertTrue(gifts > 5, "gift notes " + gifts);
    }

    /** Hostile reading: an outward leg named as the way back. The two directions are two kinds of the bundle. */
    @Test
    void theWayBackIsWordedAsTheWayBack() {
        int out = 0;
        int back = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, travelling(), 30, bundleOf("zz", k -> true));
            for (CalEvent e : s.plan().events()) {
                if (!e.title().startsWith("zzcalendartravel")) {
                    continue;
                }
                Event leg = s.chronicle().events().stream()
                        .filter(x -> x.kind() == EventKind.TRAVEL_LEG && x.origin().equals(e.origin()))
                        .min(java.util.Comparator.comparingLong(
                                x -> Math.abs(java.time.Duration.between(x.start(), e.start()).getSeconds())))
                        .orElseThrow();
                boolean home = leg.placeId().equals(WorldBuilder.HOME);
                assertEquals(home, e.title().startsWith("zzcalendartravelback"), e.title() + " on " + leg);
                if (home) {
                    back++;
                } else {
                    out++;
                }
            }
        }
        assertTrue(out > 5 && back > 5, "legs out " + out + ", back " + back);
    }

    /** A bundle with a line of one direction only would leave a journey that goes and never comes back, or the other way. */
    @Test
    void aBundleOfOneDirectionWritesNoLegs() {
        for (BundleKind missing : List.of(BundleKind.CALENDAR_TRAVEL, BundleKind.CALENDAR_TRAVEL_BACK)) {
            for (long n = 0; n < 10; n++) {
                Setup s = setup(n, travelling(), 30, bundleOf("zz", k -> k != missing));
                for (CalEvent e : s.plan().events()) {
                    assertFalse(e.title().startsWith("zzcalendartravel"), "a leg without the other: " + e.title());
                }
            }
        }
    }

    /** One line for every kind the calendar reads, each with {@code token}; no kind has a line of another bundle. */
    private static Bundle bundleOf(String token, java.util.function.Predicate<BundleKind> kinds) {
        StringBuilder text = new StringBuilder("#format 1\n#bundle id=" + token + " lang=nl gender=FEMALE age=16-99 requires=-\n");
        for (BundleKind k : BundleKind.values()) {
            if (!kinds.test(k) || k.store() == BundleKind.Store.SEARCH || k.store() == BundleKind.Store.MAIL
                    || k.store() == BundleKind.Store.CONTACT) {
                continue;
            }
            StringBuilder line = new StringBuilder(k.name() + " " + token + k.name().toLowerCase(Locale.ROOT).replace("_", ""));
            for (BundleKind.Slot s : k.slots()) {
                if (s == BundleKind.Slot.PERSON || s == BundleKind.Slot.CHILD || s == BundleKind.Slot.PLACE || s == BundleKind.Slot.TIME) {
                    line.append(" {").append(s.name()).append('}');
                }
            }
            text.append(line).append('\n');
        }
        return BundleReader.read(new StringReader(text.toString())).bundles().get(0);
    }

    private static boolean holiday(CalEvent e) {
        return e.origin().kind() == Origin.Kind.WORLD && e.origin().id().equals("self") && e.allDay() && !e.yearly();
    }

    private static Event event(Setup s, Origin o) {
        return s.chronicle().event(o.id()).orElseThrow(() -> new AssertionError("origin " + o + " is no event"));
    }

    // ---- events ---------------------------------------------------------------------------------------------

    @Test
    void onlyEventsTheHabitRecords() {
        int recorded = 0;
        int candidates = 0;
        double expected = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            Set<String> shown = new HashSet<>();
            int mine = 0;
            for (Event e : s.chronicle().events()) {
                mine += e.kind() == EventKind.ACTIVITY ? 1 : 0;
            }
            for (CalEvent c : s.plan().events()) {
                if (c.origin().kind() == Origin.Kind.EVENT && c.start().isBefore(s.chronicle().now())) {
                    Event e = event(s, c.origin());
                    if (e.kind() == EventKind.ACTIVITY) {
                        assertTrue(e.traces().contains(Trace.CALENDAR), "recorded without the trace: " + c);
                        assertTrue(shown.add(e.id()), "recorded twice: " + c);
                    }
                }
            }
            recorded += shown.size();
            candidates += mine;
            expected += mine * s.world().habits().calendarShare();
        }
        assertTrue(candidates > 200, "activities " + candidates);
        assertEquals(expected / candidates, (double) recorded / candidates, 0.1);
    }

    @Test
    void plansAreOnRoundTimes() {
        int checked = 0;
        for (long n = 0; n < 15; n++) {
            Setup s = setup(n);
            for (CalEvent c : s.plan().events()) {
                if (c.allDay() || c.origin().kind() != Origin.Kind.EVENT) {
                    continue;
                }
                LocalTime t = c.start().atZone(event(s, c.origin()).zone()).toLocalTime();
                assertEquals(0, t.getMinute() % 5, "off the five-minute grid: " + c);
                assertEquals(0, t.getSecond());
                assertEquals(0, t.getNano());
                assertFalse(c.end().isBefore(c.start()));
                checked++;
            }
        }
        assertTrue(checked > 100, "timed entries " + checked);
    }

    @Test
    void birthdaysAreOneYearlyRule() {
        int birthdays = 0;
        for (long n = 0; n < 10; n++) {
            Setup s = setup(n);
            for (Contact c : s.people().contacts()) {
                if (c.birthday() == null) {
                    continue;
                }
                List<CalEvent> found = s.plan().events().stream().filter(e -> e.yearly() && e.origin().equals(Origin.world(c.id()))).toList();
                assertEquals(1, found.size(), "one rule for the birthday of " + c.label());
                CalEvent e = found.get(0);
                assertTrue(e.allDay());
                assertEquals("FREQ=YEARLY", e.recurrence());
                assertEquals(c.birthday().atStartOfDay(ZoneOffset.UTC).toInstant(), e.start());
                assertEquals(e.start().plus(Duration.ofDays(1)), e.end());
                assertTrue(e.title().contains(c.label()), e.title());
                birthdays++;
            }
            assertEquals(s.people().contacts().stream().filter(c -> c.birthday() != null).count(),
                    s.plan().events().stream().filter(CalEvent::yearly).count());
        }
        assertTrue(birthdays > 10);
    }

    // ---- alarms ---------------------------------------------------------------------------------------------

    private static int medianWake(Setup s, DayOfWeek day) {
        List<Integer> minutes = new ArrayList<>();
        for (Event e : s.chronicle().events()) {
            if (e.kind() == EventKind.SLEEP && e.placeId().equals(WorldBuilder.HOME)) {
                ZonedDateTime end = e.end().atZone(s.chronicle().zone());
                if (end.getDayOfWeek() == day) {
                    minutes.add(end.toLocalTime().toSecondOfDay() / 60);
                }
            }
        }
        Collections.sort(minutes);
        return minutes.isEmpty() ? -1 : minutes.get(minutes.size() / 2);
    }

    private static void alarmsPrecedeTheWake(Setup s) {
        for (Alarm a : s.plan().alarms()) {
            if (a.days().isEmpty() || a.origin().kind() != Origin.Kind.EVENT) {
                continue;
            }
            Event sleep = event(s, a.origin());
            assertEquals(EventKind.SLEEP, sleep.kind(), "an alarm of the routine names a sleep: " + a);
            assertTrue(a.days().contains(sleep.end().atZone(s.chronicle().zone()).getDayOfWeek()), "sleep of another day: " + a);
            for (DayOfWeek d : a.days()) {
                int wake = medianWake(s, d);
                int at = a.time().toSecondOfDay() / 60;
                assertTrue(wake >= 0 && at <= wake && wake - at <= 35, a + " against a wake of " + wake + " on " + d);
                assertEquals(0, a.time().getMinute() % 5);
            }
        }
    }

    @Test
    void alarmsFollowTheRoutineAndShifts() {
        int alarms = 0;
        for (long n = 0; n < 12; n++) {
            Setup s = setup(n);
            alarmsPrecedeTheWake(s);
            if (s.persona().job() == JobKind.OFFICE || s.persona().job() == JobKind.SHIFT) {
                // a rotating shift has no weekday alarm: the one left on is of a shift, without days
                boolean rotating = s.persona().work().rotating();
                assertTrue(s.plan().alarms().stream().anyMatch(a -> a.enabled() && a.days().isEmpty() == rotating),
                        "no alarm of the routine for a worker, seed " + n);
            }
            alarms += s.plan().alarms().size();
        }
        assertTrue(alarms > 0, "alarms " + alarms);
        // a night shift sleeps by day, so its alarm rings in the afternoon, never at six in the morning
        Set<DayOfWeek> week = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        PersonaProfile night = profile(b -> b.job(JobKind.SHIFT).work(new WorkPattern(week, LocalTime.of(22, 0), LocalTime.of(6, 0), false)));
        boolean afternoon = false;
        for (long n = 0; n < 3; n++) {
            Setup s = setup(n, night, 18, null);
            alarmsPrecedeTheWake(s);
            afternoon |= s.plan().alarms().stream().anyMatch(a -> a.enabled() && !a.days().isEmpty() && a.time().isAfter(LocalTime.of(10, 0)));
        }
        assertTrue(afternoon, "no alarm in the afternoon for a night shift");
    }

    /** T7: a rotating shift has no weekday alarm for work, but one alarm a shift, the one of the last shift left on. */
    @Test
    void aRotatingShiftHasOneAlarmAShift() {
        Set<DayOfWeek> week = EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY);
        PersonaProfile rota = profile(b -> b.job(JobKind.SHIFT).work(new WorkPattern(week, LocalTime.of(7, 0), LocalTime.of(15, 0), true)));
        Bundle words = bundleOf("gg", k -> true);
        for (long n = 0; n < 4; n++) {
            Setup s = setup(n, rota, 18, words);
            List<Alarm> work = s.plan().alarms().stream().filter(a -> a.label().startsWith("ggalarmwork")).toList();
            assertTrue(work.size() >= 2, "alarms of the shifts: " + s.plan().alarms());
            assertTrue(work.stream().allMatch(a -> a.days().isEmpty()), "a repeating work alarm: " + work);
            assertEquals(1, work.stream().filter(Alarm::enabled).count(), work.toString());
            Event last = s.chronicle().events().stream()
                    .filter(e -> e.kind() == EventKind.WORK && e.start().isBefore(s.chronicle().now()))
                    .max(java.util.Comparator.comparing(Event::start)).orElseThrow();
            Alarm on = work.stream().filter(Alarm::enabled).findFirst().orElseThrow();
            Event slept = event(s, on.origin());
            assertEquals(EventKind.SLEEP, slept.kind());
            Event after = s.chronicle().events().stream()
                    .filter(e -> e.kind() == EventKind.WORK && !e.start().isBefore(slept.end()))
                    .min(java.util.Comparator.comparing(Event::start)).orElseThrow();
            assertEquals(last.start().atZone(s.chronicle().zone()).toLocalTime(), after.start().atZone(s.chronicle().zone()).toLocalTime(),
                    on.toString());
        }
    }

    /** T6: a holiday of two days is one entry. */
    @Test
    void aHolidayOfTwoDaysIsOneEntry() {
        CalendarPlan plan = setup(1).plan();
        List<CalEvent> days = plan.events().stream().filter(CalendarTest::holiday).sorted(java.util.Comparator.comparing(CalEvent::start))
                .toList();
        for (int i = 1; i < days.size(); i++) {
            assertFalse(days.get(i - 1).title().equals(days.get(i).title()) && !days.get(i - 1).end().isBefore(days.get(i).start()),
                    "two entries for one holiday: " + days.get(i - 1) + " " + days.get(i));
        }
        assertTrue(days.stream().anyMatch(c -> java.time.Duration.between(c.start(), c.end()).toDays() == 2), "no holiday of two days");
    }

    // ---- notes ----------------------------------------------------------------------------------------------

    /** B-25: a note is written and edited awake, and before the event it serves. */
    @Test
    void noNoteIsWrittenAsleepOrEditedAfterItsEvent() {
        PersonaProfile night = profile(b -> b.job(JobKind.SHIFT).work(new WorkPattern(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY),
                LocalTime.of(22, 0), LocalTime.of(6, 0), false)));
        int notes = 0;
        for (long n = 0; n < 30; n++) {
            Setup s = setup(n, n % 2 == 0 ? night : open(), 18, null);
            for (Note note : s.plan().notes()) {
                notes++;
                Event e = event(s, note.origin());
                assertFalse(note.edited().isAfter(e.start()), "edited after its event " + e.start() + ": " + note);
                for (java.time.Instant at : List.of(note.created(), note.edited())) {
                    assertFalse(s.chronicle().events().stream().anyMatch(x -> x.kind() == EventKind.SLEEP
                            && at.isAfter(x.start().plus(org.oblivios.decoy.content.chronicle.Availability.SLEEP_EDGE))
                            && at.isBefore(x.end().minus(org.oblivios.decoy.content.chronicle.Availability.SLEEP_EDGE))), "asleep: " + note);
                }
            }
        }
        assertTrue(notes > 20, "notes " + notes);
    }

    @Test
    void notesServeTheirEvents() {
        int gift = 0;
        int packing = 0;
        int shopping = 0;
        for (long n = 0; n < 80; n++) {
            Setup s = n < 40 ? setup(n) : setup(n, travelling(), 30, null);
            for (Note note : s.plan().notes()) {
                Event served = event(s, note.origin());
                assertFalse(note.created().isAfter(served.start()), "a note after its event: " + note);
                assertFalse(note.created().isBefore(s.chronicle().phoneStart()));
                assertFalse(note.edited().isBefore(note.created()));
                assertFalse(note.edited().isAfter(s.chronicle().now()));
                if (note.text().contains("zzcadeau") || note.text().contains("zzidee")) {
                    assertEquals(EventKind.BIRTHDAY, served.kind());
                    gift++;
                } else if (note.text().contains("zzinpak") || note.text().contains("zzkoffer")) {
                    assertEquals(EventKind.TRIP, served.kind());
                    packing++;
                } else {
                    assertTrue(note.text().contains("zzlijst"), note.text());
                    assertEquals(EventKind.SHOP_VISIT, served.kind());
                    shopping++;
                }
            }
        }
        assertTrue(gift > 0 && packing > 0 && shopping > 0, gift + " gift, " + packing + " packing, " + shopping + " shopping notes");
    }

    @Test
    void noNoteTwice() {
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            Set<Origin> served = new HashSet<>();
            Set<String> texts = new HashSet<>();
            for (Note note : s.plan().notes()) {
                assertTrue(served.add(note.origin()), "two notes for " + note.origin());
                assertTrue(texts.add(note.text()), "the same note twice: " + note.text());
            }
        }
    }

    /** Audit: one gift list for everyone. A line of the bundle is the gift note of one person only. */
    @Test
    void aGiftLineIsWrittenOnce() {
        // a line that names whoever it is for, as most gift lines of the written bundles that name anyone do
        Bundle words = BundleReader.read(new StringReader("#format 1\n#bundle id=gg lang=nl gender=FEMALE age=16-99 requires=-\n"
                + "NOTE_GIFT ggnotegift {PERSON}\n")).bundles().get(0);
        int gifts = 0;
        for (long n = 0; n < 80; n++) {
            Setup s = setup(n, open(), 30, words);
            List<String> mine = s.plan().notes().stream().map(Note::text).filter(t -> t.startsWith("ggnotegift")).toList();
            assertTrue(mine.size() <= 1, "one line, several people: " + mine);
            gifts += mine.size();
        }
        assertTrue(gifts > 5, "gift notes " + gifts);
    }

    @Test
    void notesFollowThePersonasActivity() {
        record Row(double activity, int notes, int candidates) {}
        List<Row> rows = new ArrayList<>();
        // a line is written once, so a short bundle would cap the busy personas and hide the relation
        StringBuilder lines = new StringBuilder("#format 1\n#bundle id=aa lang=nl gender=FEMALE age=16-99 requires=-\n");
        for (int i = 0; i < 100; i++) {
            lines.append("NOTE_GIFT aagift").append(i).append(" {PERSON}\nNOTE_SHOPPING aalist").append(i).append('\n');
        }
        Bundle words = BundleReader.read(new StringReader(lines.toString())).bundles().get(0);
        for (long n = 0; n < 90; n++) {
            Setup s = setup(n, open(), 30, words);
            int candidates = (int) s.chronicle().events().stream().filter(e -> e.kind() == EventKind.BIRTHDAY
                    || e.kind() == EventKind.TRIP || e.kind() == EventKind.SHOP_VISIT).count();
            if (!s.world().habits().notes()) {
                assertTrue(s.plan().notes().isEmpty(), "notes for a persona that keeps none");
                continue;
            }
            rows.add(new Row(s.world().habits().activity().notes(), s.plan().notes().size(), candidates));
        }
        rows.sort(java.util.Comparator.comparingDouble(Row::activity));
        int third = rows.size() / 3;
        assertTrue(third >= 10, "personas with notes " + rows.size());
        double low = share(rows.subList(0, third).stream().mapToInt(Row::notes).sum(), rows.subList(0, third).stream().mapToInt(Row::candidates).sum());
        double high = share(rows.subList(rows.size() - third, rows.size()).stream().mapToInt(Row::notes).sum(),
                rows.subList(rows.size() - third, rows.size()).stream().mapToInt(Row::candidates).sum());
        assertTrue(high > 2 * low, "notes per candidate: " + low + " for the quietest third, " + high + " for the busiest");
        assertTrue(rows.stream().map(Row::notes).collect(java.util.stream.Collectors.toCollection(TreeSet::new)).size() > 10,
                "one number of notes for everyone");
    }

    private static double share(int notes, int candidates) {
        return candidates == 0 ? 0 : (double) notes / candidates;
    }

    // ---- what a view may presume ----------------------------------------------------------------------------

    @Test
    void nothingPresumesWhatIsMissing() {
        PersonaProfile noCar = profile(b -> b.transport(Transport.BIKE));
        int items = 0;
        for (long n = 0; n < 1_000; n++) {
            Setup s = setup(n, noCar, 3, null);
            assertFalse(s.persona().facts().contains(Fact.CAR));
            List<Object> all = new ArrayList<>(s.plan().events());
            all.addAll(s.plan().alarms());
            all.addAll(s.plan().notes());
            for (Object item : all) {
                Set<Fact> presumes = item instanceof CalEvent c ? c.presumes() : item instanceof Alarm a ? a.presumes() : ((Note) item).presumes();
                assertFalse(presumes.contains(Fact.CAR), "tagged CAR for a persona without a car: " + item);
                assertTrue(s.persona().facts().containsAll(presumes), "presumes " + presumes + " of " + item);
                assertNotNull(((Sourced) item).origin());
                items++;
            }
        }
        assertTrue(items > 1_000, "items " + items);
    }

    // ---- the children, the lengths and the reminders ------------------------------------------------------------

    /** Audit: nothing shows the persona's children. A child's doctor or dentist appointment is an event of the story (ADR-404). */
    @Test
    void theChildrensAppointmentsShow() {
        PersonaProfile parent = profile(b -> b.children(TestSetup.aged(4, 9)));
        Bundle words = bundleOf("aa", k -> true);
        int doctor = 0;
        int dentist = 0;
        for (long n = 0; n < 20; n++) {
            Setup s = setup(n, parent, 30, words);
            List<String> children = s.world().people().stream().filter(p -> p.relation() == Relation.CHILD).map(WorldPerson::given)
                    .toList();
            for (CalEvent c : s.plan().events()) {
                boolean teeth = c.title().startsWith("aacalendardentist");
                if (!teeth && !c.title().startsWith("aacalendardoctor")) {
                    continue;
                }
                Event e = event(s, c.origin());
                assertEquals(EventKind.APPOINTMENT, e.kind());
                LocalDate day = c.start().atZone(s.chronicle().zone()).toLocalDate();
                assertTrue(day.getDayOfWeek().getValue() <= DayOfWeek.FRIDAY.getValue(), "in the weekend: " + c);
                assertFalse(nl().publicHolidays(day.getYear()).contains(day), "on a public holiday: " + c);
                assertTrue(children.stream().anyMatch(c.title()::contains), "names no child: " + c);
                assertEquals(teeth ? PlaceKind.DENTIST : PlaceKind.DOCTOR, s.world().place(e.placeId()).orElseThrow().kind());
                dentist += teeth ? 1 : 0;
                doctor += teeth ? 0 : 1;
            }
            // the persona takes the child: nothing else takes that time
            for (Event e : s.chronicle().events()) {
                if (e.kind() != EventKind.APPOINTMENT) {
                    continue;
                }
                assertTrue(s.chronicle().events().stream().noneMatch(x -> x != e && !x.kind().marksDays() && x.end().isAfter(x.start())
                        && x.start().isBefore(e.end()) && e.start().isBefore(x.end())), "overlapped: " + e);
                assertTrue(s.chronicle().trips().stream().noneMatch(t -> e.start().isAfter(t.from()) && e.start().isBefore(t.to())),
                        "while away: " + e);
            }
        }
        assertTrue(dentist > 20 && doctor > 10, "dentist " + dentist + ", doctor " + doctor);
    }

/** An appointment a text made gets an entry under its own title; an event without one gets none. */
    @Test
    void anAppointmentOfAConversationStandsInTheCalendar() {
        Setup s = setup(1);
        Chronicle c = s.chronicle();
        Instant at = c.now().plus(Duration.ofDays(2));
        List<Event> events = new ArrayList<>(c.events());
        events.add(agreed("conv:x:e1", at, Map.of("title", "Uit eten")));
        events.add(agreed("conv:x:e2", at, Map.of()));
        CalendarPlan plan = CalendarSurface.generate(s.world(),
                new Chronicle(events, c.routine(), c.trips(), c.phoneStart(), c.now(), c.zone()), s.people(), nl(), s.words(),
                Draws.of(Seed.of(1, 5)));
        assertEquals(List.of("Uit eten"), plan.events().stream().filter(e -> e.origin().id().startsWith("conv:x:")).map(CalEvent::title).toList());
    }

    private static Event agreed(String id, Instant at, Map<String, String> details) {
        return new Event(id, EventKind.MEETUP, at, at.plus(Duration.ofHours(1)), ZoneId.of("Europe/Amsterdam"), "", List.of(),
                Event.Layer.CONVERSATION, Set.of(Trace.CALENDAR), details, Origin.world("x"));
    }

    /** Audit: no visit ahead. The next check-up of the teeth is booked at the last one, half a year on. */
    @Test
    void theNextCheckUpOfAChildStandsAhead() {
        PersonaProfile parent = profile(b -> b.children(TestSetup.aged(4, 9)));
        Bundle words = bundleOf("aa", k -> true);
        int ahead = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, parent, 30, words);
            ZoneId zone = s.chronicle().zone();
            for (CalEvent c : s.plan().events()) {
                if (!c.title().startsWith("aacalendardentist") || !c.start().isAfter(s.chronicle().now())) {
                    continue;
                }
                LocalDate day = c.start().atZone(zone).toLocalDate();
                assertEquals(event(s, c.origin()).start().atZone(zone).toLocalDate().plusWeeks(26), day, "not half a year on: " + c);
                assertFalse(c.start().isAfter(s.chronicle().now().plus(Duration.ofDays(CalendarSurface.HORIZON_DAYS))), "too far: " + c);
                assertFalse(nl().publicHolidays(day.getYear()).contains(day), "on a public holiday: " + c);
                ahead++;
            }
        }
        assertTrue(ahead > 5, "ahead " + ahead);
    }

    /** No child, or only grown ones: no appointment of a child. */
    @Test
    void noAppointmentWithoutAYoungChild() {
        Bundle words = bundleOf("aa", k -> true);
        for (PersonaProfile p : List.of(profile(b -> b), profile(b -> b.birthYear(1970).children(TestSetup.aged(20))))) {
            for (long n = 0; n < 5; n++) {
                Setup s = setup(n, p, 30, words);
                assertTrue(s.chronicle().events().stream().noneMatch(e -> e.kind() == EventKind.APPOINTMENT));
            }
        }
    }

    /** Audit: every timed entry 90 minutes long with the same 60-minute reminder. */
    @Test
    void drawnActivitiesDifferInLength() {
        Set<Long> lengths = new TreeSet<>();
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n);
            for (CalEvent c : s.plan().events()) {
                if (!c.allDay() && c.origin().kind() == Origin.Kind.EVENT && event(s, c.origin()).kind() == EventKind.ACTIVITY) {
                    lengths.add(Duration.between(c.start(), c.end()).toMinutes());
                }
            }
        }
        assertTrue(lengths.size() >= 3, "lengths of the drawn activities " + lengths);
    }

    /** The same audit row: one reminder for a series, and not one for the whole calendar. */
    @Test
    void remindersDifferByEntry() {
        Set<List<Integer>> reminders = new HashSet<>();
        int mixed = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, travelling(), 30, null);
            Set<List<Integer>> own = new HashSet<>();
            java.util.Map<DayOfWeek, Set<List<Integer>>> series = new java.util.EnumMap<>(DayOfWeek.class);
            for (CalEvent c : s.plan().events()) {
                if (c.allDay() || c.origin().kind() != Origin.Kind.EVENT) {
                    continue;
                }
                own.add(c.remindersMinutes());
                if (event(s, c.origin()).kind() == EventKind.ACTIVITY && c.start().isBefore(s.chronicle().now())) {
                    series.computeIfAbsent(c.start().atZone(s.chronicle().zone()).getDayOfWeek(), d -> new HashSet<>())
                            .add(c.remindersMinutes());
                }
            }
            series.values().forEach(of -> assertEquals(1, of.size(), "one series, one reminder: " + of));
            reminders.addAll(own);
            mixed += own.size() > 1 ? 1 : 0;
        }
        assertTrue(reminders.contains(List.<Integer>of()), "every entry has a reminder: " + reminders);
        assertTrue(mixed > 20, "plans with more than one reminder: " + mixed);
    }

    @Test
    void entriesAtHomeNotWhileAway() {
        int trips = 0;
        int ofTrips = 0;
        for (long n = 0; n < 40; n++) {
            Setup s = setup(n, travelling(), 30, null);
            for (CalEvent c : s.plan().events()) {
                ofTrips += c.origin().kind() == Origin.Kind.EVENT && event(s, c.origin()).kind() == EventKind.TRIP ? 1 : 0;
            }
            for (Trip trip : s.chronicle().trips()) {
                for (CalEvent c : s.plan().events()) {
                    if (c.origin().kind() == Origin.Kind.EVENT && !c.allDay() && event(s, c.origin()).kind() == EventKind.ACTIVITY) {
                        assertFalse(c.start().isAfter(trip.from()) && c.start().isBefore(trip.to()), "an activity while away: " + c);
                    }
                }
                trips++;
            }
        }
        assertTrue(trips > 40, "trips " + trips);
        assertTrue(ofTrips > 40, "entries of trips " + ofTrips); // the entry of the trip and of its two journeys
    }

    // ---- wording --------------------------------------------------------------------------------------------

    @Test
    void wordingComesFromThePersonasOneBundle() {
        Bundle aa = bundleOf("aa", k -> true);
        Setup s = setup(3, open(), 30, aa);
        int worded = 0;
        for (CalEvent c : s.plan().events()) {
            if (!holiday(c)) {
                assertTrue(c.title().startsWith("aa"), c.title());
                worded++;
            }
        }
        for (Alarm a : s.plan().alarms()) {
            assertTrue(a.label().isEmpty() || a.label().startsWith("aa"), a.label());
        }
        for (Note note : s.plan().notes()) {
            assertTrue(note.text().startsWith("aa"), note.text());
        }
        assertTrue(worded > 10, "worded entries " + worded);
        assertFalse(s.plan().events().stream().anyMatch(c -> c.title().contains("zz")));
    }

    @Test
    void aKindTheBundleLacksGivesNoEntry() {
        Bundle gymOnly = bundleOf("gg", k -> k == BundleKind.CALENDAR_GYM);
        Bundle noBirthday = bundleOf("nb", k -> k != BundleKind.CALENDAR_BIRTHDAY);
        for (long n = 0; n < 6; n++) {
            Setup s = setup(n, open(), 30, gymOnly);
            for (CalEvent c : s.plan().events()) {
                assertTrue(holiday(c) || c.title().startsWith("gg"), c.title());
            }
            assertTrue(s.plan().notes().isEmpty());
            assertTrue(s.plan().alarms().stream().allMatch(a -> a.label().isEmpty()));
            assertFalse(setup(n, open(), 30, noBirthday).plan().events().stream().anyMatch(CalEvent::yearly));
        }
    }
}
