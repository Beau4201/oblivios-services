// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.chronicle;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.MonthDay;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.Persona;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.persona.ChildAnswer;
import org.oblivios.decoy.content.persona.ChildAnswer.Custody;
import org.oblivios.decoy.content.story.PlaceKind;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.Shuffle;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;
import org.oblivios.decoy.content.world.WorldPlace;

/**
 * The life events beside leave, sickness (exceptions of the routine) and trips: the birthdays of the people of the
 * world, and the visits of the children to the doctor and the dentist. A lasting change exists only when an answer or a
 * pin of the review says so; none can yet, so none is made.
 */
final class LifeEvents {
    /** The persona takes a child younger than this to a practice [assumption]. */
    private static final int GOES_ALONE = 16;
    /** The age of the first visit to the dentist [assumption]. */
    private static final int FIRST_TEETH = 2;
    /** A child's chance of a visit in half a year: the check-up of the teeth, and the doctor [assumption]. */
    private static final double DENTIST_HALF_YEAR = 0.9;
    private static final double DOCTOR_HALF_YEAR = 0.6;
    private static final int DAYS_HALF_YEAR = 182;
    /** How long a visit lasts, on the five-minute grid [assumption]. */
    private static final int[] DENTIST_MINUTES = {15, 30, 45};
    private static final int[] DOCTOR_MINUTES = {15, 20, 30};
    /** A practice sees its first patient at 08:00 and its last at 17:00 [assumption]. */
    private static final LocalTime OPENS = LocalTime.of(8, 0);
    private static final int SLOTS = 9 * 12 + 1;
    private static final int SLOT_TRIES = 12;
    private static final Duration THERE_AND_BACK = Duration.ofMinutes(30);

    private LifeEvents() {}

    static void birthdays(ChronicleBuilder.Events events, World w, LocalDate from, LocalDate to) {
        List<WorldPerson> everyone = new ArrayList<>(w.people());
        everyone.add(w.self());
        for (WorldPerson who : everyone) {
            for (int year = from.getYear(); year <= to.getYear(); year++) {
                LocalDate day = MonthDay.from(who.birthDate()).atYear(year); // 29 February is 28 in other years
                if (!day.isBefore(from) && !day.isAfter(to) && day.isAfter(who.birthDate())) {
                    events.days(EventKind.BIRTHDAY, day, day, List.of(who.id()), Origin.world(who.id()), Event.Layer.LIFE);
                }
            }
        }
    }

    /**
     * The visits of the children to a practice, which the persona takes them to (ADR-404): on a working day that is no
     * public holiday and that {@code open} allows, at a time nothing else takes, so a persona who works all week goes on a
     * day off. A child who lives elsewhere is not taken, and a child of shared custody on a day with the persona.
     */
    static void childVisits(ChronicleBuilder.Events events, Persona p, World w, YearFrame year, Predicate<LocalDate> open,
            LocalDate from, LocalDate to, ZoneId zone, Draws d) {
        List<WorldPerson> children = w.people().stream().filter(x -> x.relation() == Relation.CHILD).toList();
        for (int i = 0; i < Math.min(children.size(), p.children().size()); i++) {
            ChildAnswer answer = p.children().get(i); // the world holds the children in the order of the answers
            if (answer.custody() == Custody.ELSEWHERE) {
                continue;
            }
            WorldPerson child = children.get(i);
            for (PlaceKind kind : new PlaceKind[] {PlaceKind.DENTIST, PlaceKind.DOCTOR}) {
                Optional<WorldPlace> practice = w.places().stream().filter(x -> x.kind() == kind).findFirst();
                if (practice.isEmpty()) {
                    continue;
                }
                boolean teeth = kind == PlaceKind.DENTIST;
                int youngest = teeth ? FIRST_TEETH : 0;
                for (LocalDate start = from; !start.isAfter(to); start = start.plusMonths(6)) {
                    LocalDate until = start.plusMonths(6).isAfter(to) ? to.plusDays(1) : start.plusMonths(6);
                    List<LocalDate> days = new ArrayList<>(start.datesUntil(until).filter(day -> {
                        long age = ChronoUnit.YEARS.between(child.birthDate(), day);
                        return day.isAfter(child.birthDate()) && age >= youngest && age < GOES_ALONE
                                && day.getDayOfWeek().getValue() <= DayOfWeek.FRIDAY.getValue() && !year.publicHoliday(day)
                                && (answer.custody() != Custody.SHARED || answer.daysWithPersona().contains(day.getDayOfWeek()))
                                && open.test(day);
                    }).toList());
                    RandomGenerator r = d.stream("chronicle.visit." + child.id() + "." + kind + "." + start);
                    double chance = (teeth ? DENTIST_HALF_YEAR : DOCTOR_HALF_YEAR)
                            * Math.min(1, (double) ChronoUnit.DAYS.between(start, until) / DAYS_HALF_YEAR);
                    if (r.nextDouble() < chance) {
                        Shuffle.inPlace(days, r);
                        int[] lengths = teeth ? DENTIST_MINUTES : DOCTOR_MINUTES;
                        visit(events, days, Duration.ofMinutes(lengths[r.nextInt(lengths.length)]), zone, practice.get(), child, r);
                    }
                }
            }
        }
    }

    /** One visit on the first of {@code days} that has a free time of those tried; none where no day has one. */
    private static void visit(ChronicleBuilder.Events events, List<LocalDate> days, Duration lasts, ZoneId zone,
            WorldPlace practice, WorldPerson child, RandomGenerator r) {
        Availability taken = new Availability(events.sorted());
        for (LocalDate day : days) {
            for (int tries = 0; tries < SLOT_TRIES; tries++) {
                Instant at = day.atTime(OPENS).plusMinutes(5L * r.nextInt(SLOTS)).atZone(zone).toInstant();
                Instant end = at.plus(lasts);
                if (taken.free(at.minus(THERE_AND_BACK), end.plus(THERE_AND_BACK))
                        && events.add(EventKind.APPOINTMENT, day, at, end, zone, practice.id(), List.of(child.id()),
                                Origin.world(child.id()), Event.Layer.LIFE) != null) {
                    return;
                }
            }
        }
    }
}
