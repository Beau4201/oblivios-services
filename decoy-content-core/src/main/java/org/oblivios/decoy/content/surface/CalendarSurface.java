// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.surface;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.bundle.Bundle;
import org.oblivios.decoy.content.bundle.BundleKind;
import org.oblivios.decoy.content.bundle.BundleKind.Slot;
import org.oblivios.decoy.content.bundle.BundleLine;
import org.oblivios.decoy.content.chronicle.Availability;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.chronicle.Trace;
import org.oblivios.decoy.content.country.CountryPack;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.ActivityAnswer;
import org.oblivios.decoy.content.persona.PersonaProfile.Fact;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldBuilder;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPet;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The calendar, the alarms and the notes of the story, each a view of the chronicle worded by the persona's writer
 * bundle. The calendar holds what the habit records ({@code Habits.calendarShare}) of the activities and the trips,
 * every birthday of a contact as one yearly rule, and the public holidays; the visits of the children to the doctor
 * and the dentist show as the habit records them; the activities that go on show for the
 * coming weeks. Entries reach {@link #HORIZON_DAYS} days past now (a calendar with nothing ahead is a tell); nothing
 * else of the story lies after now (the validator rule R-FUTURE). The alarms follow the sleep of the chronicle, so a
 * shift worker's alarm follows the shift; where the shifts rotate, each shift has an alarm of its own and no weekday one.
 * A note is written before the event it serves, awake, and only by a persona whose habit keeps notes. A kind the
 * bundle holds no usable line for gives no entry; a line with a slot that the event cannot fill is not used for it.
 * {@code [assumption]} where a share below has no source.
 */
public final class CalendarSurface {
    /** How far ahead of now a calendar entry may lie; the checker allows exactly this. */
    public static final int HORIZON_DAYS = 90;

    /** How many days ahead of now the activities that go on are shown, [assumption]. */
    private static final int AHEAD_DAYS = 28;
    /**
     * The shares of the events that are served by a note, before the persona's own share of notes, [assumption]. A
     * birthday is of any person of the world, so a share of a tenth gave 25 gift notes a persona.
     */
    private static final double GIFT_NOTE = 0.03;
    private static final double PACKING_NOTE = 0.40;
    private static final double LIST_NOTE = 0.01;
    /** A sleep belongs to a day with an obligation when work, school or a child's bringing starts within this time of waking. */
    private static final Duration OBLIGATION_WINDOW = Duration.ofHours(12);
    private static final double ROUTINE_SHARE = 0.5;
    private static final double OFF_DAY_ALARM = 0.2;
    private static final double OFF_DAY_ENABLED = 0.5;
    private static final Duration BEFORE_TRAVEL = Duration.ofMinutes(90);
    /** The reminder of an entry in minutes, 0 for none: by what the entry is for [assumption]. */
    private static final int[] ACTIVITY_REMINDERS = {0, 0, 15, 30, 60};
    private static final int[] TRAVEL_REMINDERS = {0, 60, 120, 180, 1440};
    private static final int[] VISIT_REMINDERS = {0, 30, 60, 120, 1440};
    private static final Pattern SLOT = Pattern.compile("\\{([A-Z]+)\\}");

    private CalendarSurface() {}

    /** A written text with the facts its line and its kind presume. */
    private record Written(String text, String line, Set<Fact> presumes) {}

    public static CalendarPlan generate(World world, Chronicle chronicle, People people, CountryPack country,
            Bundle words, Draws draws) {
        View v = new View(world, chronicle, people, country, words, draws);
        List<CalEvent> events = new ArrayList<>();
        v.birthdays(events);
        v.holidays(events);
        v.activities(events);
        v.trips(events);
        v.childVisits(events);
        v.agreed(events);
        events.sort(Comparator.comparing(CalEvent::start).thenComparing(CalEvent::title));
        List<Alarm> alarms = v.alarms();
        List<Note> notes = v.notes();
        return new CalendarPlan(events, alarms, notes);
    }

    private static final class View {
        private final World world;
        private final Chronicle chronicle;
        private final People people;
        private final CountryPack country;
        private final Bundle words;
        private final Draws draws;
        private final Set<Fact> facts;
        private final ZoneId zone;
        private final Instant now;
        private final LanguagePack lang;
        private final DateTimeFormatter clock;
        private final Map<String, String> saved = new HashMap<>();

        View(World world, Chronicle chronicle, People people, CountryPack country, Bundle words, Draws draws) {
            this.world = world;
            this.chronicle = chronicle;
            this.people = people;
            this.country = country;
            this.words = words;
            this.draws = draws;
            this.facts = world.choices().facts();
            this.zone = chronicle.zone();
            this.now = chronicle.now();
            this.lang = LanguagePack.of(world.choices().language());
            this.clock = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(Locale.forLanguageTag(lang.tag()));
            people.contacts().forEach(c -> saved.put(c.id(), c.label()));
        }

        private static List<Integer> reminder(int[] choices, RandomGenerator r) {
            int minutes = choices[r.nextInt(choices.length)];
            return minutes == 0 ? List.of() : List.of(minutes);
        }

        // ---- the words ----------------------------------------------------------------------------------

        /** The text of a line of {@code kind} that every slot of fills with a value, none of {@code not}; empty when none does. */
        private Optional<Written> write(BundleKind kind, Map<Slot, String> values, RandomGenerator r, Set<String> not) {
            return write(kind, values, r, not, "");
        }

        /** As above, of the lines that hold {@code needs}. */
        private Optional<Written> write(BundleKind kind, Map<Slot, String> values, RandomGenerator r, Set<String> not, String needs) {
            List<Written> usable = new ArrayList<>();
            for (BundleLine line : words.lines(kind, facts)) {
                if (not.contains(line.text()) || !line.text().contains(needs)) {
                    continue;
                }
                fill(line.text(), values).filter(t -> !not.contains(t)).ifPresent(t -> {
                    Set<Fact> tag = EnumSet.noneOf(Fact.class);
                    tag.addAll(kind.requires());
                    tag.addAll(line.presumes());
                    usable.add(new Written(t, line.text(), tag));
                });
            }
            return usable.isEmpty() ? Optional.empty() : Optional.of(usable.get(r.nextInt(usable.size())));
        }

        private static Optional<String> fill(String text, Map<Slot, String> values) {
            Matcher m = SLOT.matcher(text);
            StringBuilder out = new StringBuilder();
            while (m.find()) {
                Slot slot;
                try {
                    slot = Slot.valueOf(m.group(1));
                } catch (IllegalArgumentException e) {
                    return Optional.empty();
                }
                String value = values.get(slot);
                if (value == null || value.isBlank()) {
                    return Optional.empty();
                }
                m.appendReplacement(out, Matcher.quoteReplacement(value));
            }
            m.appendTail(out);
            return Optional.of(out.toString());
        }

        private String time(Instant at, ZoneId in) {
            return clock.format(at.atZone(in));
        }

        private String placeName(String placeId) {
            return placeId == null || placeId.isEmpty() ? "" : world.place(placeId).map(WorldPlace::name).orElse("");
        }

        private String petName() {
            return world.pets().stream().map(WorldPet::name).filter(n -> n != null && !n.isBlank()).findFirst().orElse("");
        }

        /** The saved name of a person, or the given name of one without a phone. */
        private String nameOf(String id) {
            return saved.getOrDefault(id, world.person(id).map(WorldPerson::given).orElse(""));
        }

        private static void put(Map<Slot, String> values, Slot slot, String value) {
            if (value != null && !value.isBlank()) {
                values.put(slot, value);
            }
        }

        private static Instant round5(Instant at, ZoneId in) {
            ZonedDateTime z = at.atZone(in);
            return z.withMinute(z.getMinute() - z.getMinute() % 5).withSecond(0).withNano(0).toInstant();
        }

        private static Instant midnight(LocalDate day) {
            return day.atStartOfDay(ZoneOffset.UTC).toInstant();
        }

        // ---- calendar entries ---------------------------------------------------------------------------

        void birthdays(List<CalEvent> out) {
            for (Contact contact : people.contacts()) {
                if (contact.birthday() == null) {
                    continue;
                }
                Map<Slot, String> values = new EnumMap<>(Slot.class);
                put(values, Slot.PERSON, contact.label());
                write(BundleKind.CALENDAR_BIRTHDAY, values, draws.stream("calendar.birthday." + contact.id()), Set.of())
                        .ifPresent(w -> out.add(new CalEvent(w.text(), midnight(contact.birthday()),
                                midnight(contact.birthday().plusDays(1)), true, "", "", List.of(), CalEvent.YEARLY, null,
                                w.presumes(), Origin.world(contact.id()))));
            }
        }

        /**
         * The public holidays of the country in its language from the start of the phone to the horizon. Days after one
         * another under one name are one entry.
         */
        void holidays(List<CalEvent> out) {
            LanguagePack names = LanguagePack.forService(country, lang.tag());
            LocalDate from = LocalDate.ofInstant(chronicle.phoneStart(), zone);
            LocalDate to = LocalDate.ofInstant(now, ZoneOffset.UTC).plusDays(HORIZON_DAYS);
            Origin self = Origin.world(world.self().id());
            TreeMap<LocalDate, String> days = new TreeMap<>();
            for (int year = from.getYear(); year <= to.getYear(); year++) {
                for (LocalDate h : country.publicHolidays(year)) {
                    String key = country.holidayKey(h).orElseThrow();
                    if (!h.isBefore(from) && !h.isAfter(to) && names.has(key)) {
                        days.put(h, names.text(key));
                    }
                }
            }
            days.forEach((day, name) -> {
                if (name.equals(days.get(day.minusDays(1)))) {
                    return; // part of the entry that starts before
                }
                LocalDate end = day.plusDays(1);
                while (name.equals(days.get(end))) {
                    end = end.plusDays(1);
                }
                out.add(new CalEvent(name, midnight(day), midnight(end), true, "", "", List.of(), "", null, Set.of(), self));
            });
        }

        /** The answer of the persona that an activity event of the chronicle is the occurrence of. */
        private Optional<ActivityAnswer> answerOf(Event e) {
            ZonedDateTime at = e.start().atZone(e.zone());
            // shortcut: an activity is found by its weekday and start, which holds while no two of one persona start at one time
            return world.choices().activities().stream().filter(a -> a.day() == at.getDayOfWeek() && a.start().equals(at.toLocalTime())).findFirst();
        }

        private Optional<CalEvent> activityEntry(Event e, ActivityAnswer a, Instant planned, RandomGenerator r) {
            Instant start = round5(planned, e.zone());
            Map<Slot, String> values = new EnumMap<>(Slot.class);
            put(values, Slot.TIME, time(start, e.zone()));
            String place = placeName(e.placeId());
            put(values, Slot.PLACE, place);
            put(values, Slot.PET, petName());
            if (a.group() != null) {
                world.people().stream().filter(p -> p.group() == a.group() && p.phone() != null)
                        .min(Comparator.comparingInt(WorldPerson::closeness)).ifPresent(p -> put(values, Slot.PERSON, nameOf(p.id())));
            }
            BundleKind kind = BundleKind.valueOf("CALENDAR_" + a.kind().name());
            // one reminder for the whole series, as a repeating entry has
            List<Integer> reminders = reminder(ACTIVITY_REMINDERS,
                    draws.stream("calendar.reminder." + a.kind() + "." + a.day() + "." + a.start()));
            return write(kind, values, r, Set.of()).map(w -> new CalEvent(w.text(), start, start.plus(Duration.ofMinutes(a.minutes())),
                    false, place, "", reminders, "", null, w.presumes(), Origin.event(e.id())));
        }

        /**
         * The visits of the children that the habit records (ADR-404), each worded only by a line that names the child: a
         * line without a name is the persona's own visit. A check-up of the teeth is booked at the last one, so the next
         * stands half a year after it {@code [assumption]}, where that lies within the horizon.
         */
        void childVisits(List<CalEvent> out) {
            Map<String, Event> lastTeeth = new LinkedHashMap<>(); // by child
            for (Event e : chronicle.events()) {
                if (e.kind() != EventKind.APPOINTMENT || e.layer() != Event.Layer.LIFE || !e.traces().contains(Trace.CALENDAR)) {
                    continue;
                }
                boolean teeth = world.place(e.placeId()).map(p -> p.kind() == PlaceKind.DENTIST).orElse(false);
                if (teeth) {
                    lastTeeth.merge(e.people().get(0), e, (p, q) -> q.start().isAfter(p.start()) ? q : p);
                }
                childVisit(e, teeth, e.start(), e.end(), draws.stream("calendar.visit." + e.id())).ifPresent(out::add);
            }
            for (Event e : lastTeeth.values()) {
                Instant next = e.start().atZone(e.zone()).plusWeeks(26).toInstant();
                LocalDate day = LocalDate.ofInstant(next, e.zone());
                if (next.isAfter(now) && !next.isAfter(now.plus(Duration.ofDays(HORIZON_DAYS)))
                        && !country.publicHolidays(day.getYear()).contains(day)) {
                    childVisit(e, true, next, next.plus(Duration.between(e.start(), e.end())),
                            draws.stream("calendar.visit.next." + e.id())).ifPresent(out::add);
                }
            }
        }

        /** The entry of one visit of a child, at the practice and for the child of {@code e}. */
        private Optional<CalEvent> childVisit(Event e, boolean teeth, Instant at, Instant end, RandomGenerator r) {
            String place = placeName(e.placeId());
            Instant start = round5(at, e.zone());
            Map<Slot, String> values = new EnumMap<>(Slot.class);
            world.person(e.people().get(0)).ifPresent(c -> put(values, Slot.CHILD, c.given()));
            put(values, Slot.PLACE, place);
            put(values, Slot.TIME, time(start, e.zone()));
            return write(teeth ? BundleKind.CALENDAR_DENTIST : BundleKind.CALENDAR_DOCTOR, values, r, Set.of(), "{" + Slot.CHILD + "}")
                    .map(w -> new CalEvent(w.text(), start, end, false, place, "", reminder(VISIT_REMINDERS, r), "", null,
                            w.presumes(), Origin.event(e.id())));
        }

        void activities(List<CalEvent> out) {
            Map<ActivityAnswer, Event> latest = new HashMap<>();
            for (Event e : chronicle.events()) {
                if (e.kind() != EventKind.ACTIVITY) {
                    continue;
                }
                Optional<ActivityAnswer> a = answerOf(e);
                a.ifPresent(x -> latest.merge(x, e, (p, q) -> q.start().isAfter(p.start()) ? q : p));
                if (a.isPresent() && e.traces().contains(Trace.CALENDAR)) {
                    activityEntry(e, a.get(), e.start(), draws.stream("calendar.event." + e.id())).ifPresent(out::add);
                }
            }
            LocalDate today = LocalDate.ofInstant(now, zone);
            for (Map.Entry<ActivityAnswer, Event> go : latest.entrySet()) {
                ActivityAnswer a = go.getKey();
                for (LocalDate d = today.plusDays(1); !d.isAfter(today.plusDays(AHEAD_DAYS)); d = d.plusDays(1)) {
                    if (d.getDayOfWeek() != a.day()) {
                        continue;
                    }
                    RandomGenerator r = draws.stream("calendar.ahead." + a.kind() + "." + a.start() + "." + d);
                    if (r.nextDouble() < world.habits().calendarShare()) {
                        activityEntry(go.getValue(), a, d.atTime(a.start()).atZone(zone).toInstant(), r).ifPresent(out::add);
                    }
                }
            }
        }

        /** What a text agreed to, under the title its pool entry gives the event (never the text's own words). */
        void agreed(List<CalEvent> out) {
            for (Event e : chronicle.events()) {
                String title = e.details().get("title");
                if (title != null && e.layer() == Event.Layer.CONVERSATION && e.traces().contains(Trace.CALENDAR)) {
                    out.add(new CalEvent(title, e.start(), e.end(), false, "", "",
                            reminder(VISIT_REMINDERS, draws.stream("calendar.agreed." + e.id())), "", null, Set.of(), Origin.event(e.id())));
                }
            }
        }

        void trips(List<CalEvent> out) {
            for (Trip trip : chronicle.trips()) {
                Optional<Event> event = chronicle.event(trip.id());
                if (event.isEmpty() || !event.get().traces().contains(Trace.CALENDAR)) {
                    continue;
                }
                String place = trip.places().isEmpty() ? "" : trip.places().get(0).name();
                // the trip names its own event as origin: T-AWAY reads an entry of that event as one of the span
                Origin origin = Origin.event(trip.id());
                Map<Slot, String> values = new EnumMap<>(Slot.class);
                put(values, Slot.PLACE, place);
                RandomGenerator r = draws.stream("calendar.trip." + trip.id());
                LocalDate first = LocalDate.ofInstant(trip.from(), trip.zone());
                LocalDate last = LocalDate.ofInstant(trip.to(), trip.zone());
                write(BundleKind.CALENDAR_TRIP, values, r, Set.of()).ifPresent(w -> out.add(new CalEvent(w.text(), midnight(first),
                        midnight(last.plusDays(1)), true, place, "", List.of(), "", null, w.presumes(), origin)));
                // both directions or neither: a bundle that words one way only leaves no journey that never ends
                List<CalEvent> legs = new ArrayList<>();
                boolean whole = true;
                for (Event leg : chronicle.events()) {
                    if (leg.kind() != EventKind.TRAVEL_LEG || !leg.origin().equals(origin)) {
                        continue;
                    }
                    Instant start = round5(leg.start(), leg.zone());
                    Map<Slot, String> at = new EnumMap<>(values);
                    put(at, Slot.TIME, time(start, leg.zone()));
                    BundleKind way = leg.placeId().equals(WorldBuilder.HOME) ? BundleKind.CALENDAR_TRAVEL_BACK
                            : BundleKind.CALENDAR_TRAVEL;
                    var written = write(way, at, draws.stream("calendar.leg." + leg.id()), Set.of());
                    whole &= written.isPresent();
                    written.ifPresent(w -> legs.add(new CalEvent(w.text(), start, leg.end().isBefore(start) ? start : leg.end(), false,
                            place, "", reminder(TRAVEL_REMINDERS, draws.stream("calendar.reminder." + leg.id())), "", null,
                            w.presumes(), origin)));
                }
                if (whole) {
                    out.addAll(legs);
                }
            }
        }

        // ---- alarms -------------------------------------------------------------------------------------

        private static int median(List<Integer> minutes) {
            List<Integer> sorted = new ArrayList<>(minutes);
            Collections.sort(sorted);
            return sorted.get(sorted.size() / 2);
        }

        List<Alarm> alarms() {
            RandomGenerator r = draws.stream("calendar.alarms");
            int lead = 5 * r.nextInt(7);
            // what a day asks of the persona: the first work, school or bringing that starts after waking
            TreeMap<Instant, EventKind> obligations = new TreeMap<>();
            for (Event e : chronicle.events()) {
                if (e.kind() == EventKind.WORK || e.kind() == EventKind.SCHOOL || e.kind() == EventKind.BRING_CHILD) {
                    obligations.put(e.start(), e.kind());
                }
            }
            Map<DayOfWeek, List<Event>> sleeps = new EnumMap<>(DayOfWeek.class);
            for (Event e : chronicle.events()) {
                if (e.kind() == EventKind.SLEEP && e.placeId().equals(WorldBuilder.HOME)) {
                    sleeps.computeIfAbsent(e.end().atZone(zone).getDayOfWeek(), d -> new ArrayList<>()).add(e);
                }
            }
            // per alarm time, for the days that ask something of the persona and the days that do not: its days, the
            // obligations it serves and the latest sleep of those days
            Map<Integer, EnumSet<DayOfWeek>> routine = new LinkedHashMap<>();
            Map<Integer, EnumSet<DayOfWeek>> off = new LinkedHashMap<>();
            Map<Integer, Event> routineSleep = new HashMap<>();
            Map<Integer, Event> offSleep = new HashMap<>();
            Map<Integer, Map<EventKind, Integer>> asked = new HashMap<>();
            for (DayOfWeek day : DayOfWeek.values()) {
                List<Event> of = sleeps.getOrDefault(day, List.of());
                if (of.isEmpty()) {
                    continue;
                }
                int wake = median(of.stream().map(e -> e.end().atZone(zone).toLocalTime().toSecondOfDay() / 60).toList());
                int at = Math.max(0, wake - wake % 5 - lead);
                Map<EventKind, Integer> kinds = new EnumMap<>(EventKind.class);
                int bound = 0;
                for (Event s : of) {
                    Map.Entry<Instant, EventKind> next = obligations.ceilingEntry(s.end());
                    if (next != null && Duration.between(s.end(), next.getKey()).compareTo(OBLIGATION_WINDOW) <= 0) {
                        bound++;
                        kinds.merge(next.getValue(), 1, Integer::sum);
                    }
                }
                Event latest = Collections.max(of, Comparator.comparing(Event::end));
                boolean works = (double) bound / of.size() >= ROUTINE_SHARE;
                (works ? routine : off).computeIfAbsent(at, k -> EnumSet.noneOf(DayOfWeek.class)).add(day);
                (works ? routineSleep : offSleep).merge(at, latest, (p, q) -> q.end().isAfter(p.end()) ? q : p);
                if (works) {
                    kinds.forEach((k, n) -> asked.computeIfAbsent(at, x -> new EnumMap<>(EventKind.class)).merge(k, n, Integer::sum));
                }
            }
            List<Alarm> out = new ArrayList<>();
            // the rotation of the routine is longer than a week where the shifts rotate
            boolean rotating = chronicle.routine().weeks().size() > 1;
            for (Map.Entry<Integer, EnumSet<DayOfWeek>> group : routine.entrySet()) {
                Map<EventKind, Integer> kinds = asked.getOrDefault(group.getKey(), Map.of());
                EventKind main = kinds.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(EventKind.WORK);
                BundleKind kind = main == EventKind.SCHOOL ? BundleKind.ALARM_SCHOOL
                        : main == EventKind.BRING_CHILD ? BundleKind.ALARM_CHILD : BundleKind.ALARM_WORK;
                if (rotating && kind == BundleKind.ALARM_WORK) {
                    continue; // no weekday has a start of its own: the alarms of the shifts stand in
                }
                out.add(alarm(group.getKey(), group.getValue(), true, kind, routineSleep.get(group.getKey()),
                        draws.stream("calendar.alarm." + group.getKey())));
            }
            for (Map.Entry<Integer, EnumSet<DayOfWeek>> group : off.entrySet()) {
                RandomGenerator d = draws.stream("calendar.alarm.off." + group.getKey());
                if (d.nextDouble() < OFF_DAY_ALARM) {
                    out.add(alarm(group.getKey(), group.getValue(), d.nextDouble() < OFF_DAY_ENABLED, null,
                            offSleep.get(group.getKey()), d));
                }
            }
            if (rotating) {
                shiftAlarms(out, sleeps.values().stream().flatMap(List::stream).sorted(Comparator.comparing(Event::end)).toList(), lead);
            }
            tripAlarms(out);
            out.sort(Comparator.comparing(Alarm::time).thenComparing(a -> a.days().toString()));
            return out;
        }

        /**
         * One alarm without days for each time a shift starts, at the wake of the sleeps before that shift, and only one
         * left on: the shift of the latest work before now stands for the next one after now, since the chronicle holds
         * no work after now {@code [assumption]}.
         */
        private void shiftAlarms(List<Alarm> out, List<Event> homeSleeps, int lead) {
            TreeMap<Instant, Event> work = new TreeMap<>();
            chronicle.events().stream().filter(e -> e.kind() == EventKind.WORK && e.start().isBefore(now))
                    .forEach(e -> work.put(e.start(), e));
            Map<LocalTime, List<Event>> before = new TreeMap<>();
            LocalTime current = null;
            for (Event sleep : homeSleeps) {
                Map.Entry<Instant, Event> next = work.ceilingEntry(sleep.end());
                if (next != null && Duration.between(sleep.end(), next.getKey()).compareTo(OBLIGATION_WINDOW) <= 0) {
                    current = next.getKey().atZone(zone).toLocalTime();
                    before.computeIfAbsent(current, k -> new ArrayList<>()).add(sleep);
                }
            }
            for (Map.Entry<LocalTime, List<Event>> shift : before.entrySet()) {
                int wake = median(shift.getValue().stream().map(e -> e.end().atZone(zone).toLocalTime().toSecondOfDay() / 60).toList());
                out.add(alarm(Math.max(0, wake - wake % 5 - lead), Set.of(), shift.getKey().equals(current), BundleKind.ALARM_WORK,
                        shift.getValue().get(shift.getValue().size() - 1), draws.stream("calendar.alarm.shift." + shift.getKey())));
            }
        }

        private Alarm alarm(int minute, Set<DayOfWeek> days, boolean enabled, BundleKind kind, Event sleep, RandomGenerator r) {
            Map<Slot, String> values = new EnumMap<>(Slot.class);
            put(values, Slot.PET, petName());
            world.people().stream().filter(p -> p.relation() == Relation.CHILD).findFirst().ifPresent(c -> put(values, Slot.CHILD, c.given()));
            Written w = kind == null ? null : write(kind, values, r, Set.of()).orElse(null);
            return new Alarm(LocalTime.ofSecondOfDay(minute * 60L), days, enabled, w == null ? "" : w.text(),
                    w == null ? Set.of() : w.presumes(), Origin.event(sleep.id()));
        }

        /** A one-off alarm before a journey, left off because the journey is past. */
        private void tripAlarms(List<Alarm> out) {
            for (Trip trip : chronicle.trips()) {
                Optional<Event> event = chronicle.event(trip.id());
                if (event.isEmpty() || !event.get().traces().contains(Trace.CALENDAR) || trip.places().isEmpty()) {
                    continue;
                }
                Map<Slot, String> values = new EnumMap<>(Slot.class);
                put(values, Slot.PLACE, trip.places().get(0).name());
                Instant leaves = round5(trip.from().minus(BEFORE_TRAVEL), zone);
                write(BundleKind.ALARM_TRAVEL, values, draws.stream("calendar.alarm.trip." + trip.id()), Set.of())
                        .ifPresent(w -> out.add(new Alarm(leaves.atZone(zone).toLocalTime(), Set.of(), false, w.text(), w.presumes(),
                                Origin.event(trip.id()))));
            }
        }

        // ---- notes --------------------------------------------------------------------------------------

        List<Note> notes() {
            if (!world.habits().notes()) {
                return List.of();
            }
            double scale = world.habits().activity().notes();
            Set<String> used = new HashSet<>();
            List<Note> out = new ArrayList<>();
            for (Event e : chronicle.events()) {
                BundleKind kind;
                double share;
                switch (e.kind()) {
                    case BIRTHDAY -> {
                        if (e.people().contains(world.self().id())) {
                            continue; // no gift note for the persona's own birthday
                        }
                        kind = BundleKind.NOTE_GIFT;
                        share = GIFT_NOTE;
                    }
                    case TRIP -> {
                        kind = BundleKind.NOTE_PACKING;
                        share = PACKING_NOTE;
                    }
                    case SHOP_VISIT -> {
                        kind = BundleKind.NOTE_SHOPPING;
                        share = LIST_NOTE;
                    }
                    default -> {
                        continue;
                    }
                }
                RandomGenerator r = draws.stream("calendar.note." + e.id());
                if (r.nextDouble() >= Math.min(1, share * scale)) {
                    continue;
                }
                note(e, kind, r, used).ifPresent(out::add);
            }
            out.sort(Comparator.comparing(Note::created));
            return out;
        }

        private Optional<Note> note(Event e, BundleKind kind, RandomGenerator r, Set<String> used) {
            Map<Slot, String> values = new EnumMap<>(Slot.class);
            put(values, Slot.PET, petName());
            if (kind == BundleKind.NOTE_GIFT && !e.people().isEmpty()) {
                String who = e.people().get(0);
                put(values, Slot.PERSON, nameOf(who));
                world.person(who).filter(p -> p.relation() == Relation.CHILD).ifPresent(p -> put(values, Slot.CHILD, p.given()));
            } else if (kind == BundleKind.NOTE_PACKING) {
                chronicle.trips().stream().filter(t -> t.id().equals(e.id())).findFirst()
                        .filter(t -> !t.places().isEmpty()).ifPresent(t -> put(values, Slot.PLACE, t.places().get(0).name()));
            } else if (kind == BundleKind.NOTE_SHOPPING) {
                put(values, Slot.PLACE, placeName(e.placeId()));
            }
            // written a few hours to a few days before the event, in the waking hours
            Duration before = Duration.ofHours(kind == BundleKind.NOTE_SHOPPING ? 24 : 96);
            Instant from = e.start().minus(before).isBefore(chronicle.phoneStart()) ? chronicle.phoneStart() : e.start().minus(before);
            if (!from.isBefore(e.start())) {
                return Optional.empty();
            }
            // the window of hours is the common one; the sleeps of the chronicle hold for a persona who sleeps by day
            Instant drawn = Events.randomInstant(r, from, e.start(), zone, LocalTime.of(7, 0), LocalTime.of(22, 0))
                    .plusMillis(r.nextInt(60_000));
            Instant created = chronicle.availability().awakeBefore(drawn, r);
            if (!created.isBefore(e.start()) || !created.isBefore(now) || created.isBefore(chronicle.phoneStart())) {
                return Optional.empty();
            }
            boolean task = kind != BundleKind.NOTE_GIFT;
            Instant later = created.plusSeconds(task ? r.nextLong(0, 3 * 3600) : 0);
            // edited before the event it serves and awake, else as it was written
            Instant edited = later.isAfter(now) || later.isAfter(e.start()) || chronicle.availability().asleepWithin(later,
                    Availability.SLEEP_EDGE) ? created : later;
            return write(kind, values, r, used).map(w -> {
                // a gift line is for one person: the same ideas under another name are one gift list for everyone
                used.add(kind == BundleKind.NOTE_GIFT ? w.line() : w.text());
                return new Note(w.text(), created, edited, task, w.presumes(), Origin.event(e.id()));
            });
        }
    }
}
