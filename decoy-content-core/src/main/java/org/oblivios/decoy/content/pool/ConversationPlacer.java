// SPDX-License-Identifier: Apache-2.0
package org.oblivios.decoy.content.pool;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.oblivios.decoy.content.Draws;
import org.oblivios.decoy.content.chronicle.Chronicle;
import org.oblivios.decoy.content.chronicle.DayKind;
import org.oblivios.decoy.content.chronicle.Event;
import org.oblivios.decoy.content.chronicle.EventKind;
import org.oblivios.decoy.content.lang.LanguagePack;
import org.oblivios.decoy.content.origin.Origin;
import org.oblivios.decoy.content.style.StyleBook;
import org.oblivios.decoy.content.style.StyleVector;
import org.oblivios.decoy.content.surface.Relation;
import org.oblivios.decoy.content.surface.SmsMessage;
import org.oblivios.decoy.content.world.World;
import org.oblivios.decoy.content.world.WorldPerson;

/**
 * Places the personal conversations of the pool in the chronicle by their annotations (plan Task 26). Only a
 * conversation of format 2 that passes {@link AnnotationGate} is placed. Its start day satisfies the day notes, leaves
 * the persona free for every event it plans, and shares no day with an earlier conversation of its thread; its clock
 * times stay as written.
 *
 * <p>State of the task: one-to-one conversations whose slots are {@code NAME_A} and {@code NAME_B} only, whose events
 * name sides, and that presume no fact. Other slots, role names, presence notes, groups, the reserve, the rewrite and
 * the judge follow in the next slices of the task; until then such a conversation is not placed.
 */
public final class ConversationPlacer {
    private static final Pattern SLOT = Pattern.compile("\\{([A-Z_]+)}");
    private static final Set<String> FILLED = Set.of("NAME_A", "NAME_B");
    /** An event without an end note lasts this long. */
    private static final long DEFAULT_EVENT_MINUTES = 60;

    private ConversationPlacer() {}

    /** How many conversations a contact of this relation is owed, before chance. */
    static int weight(Relation r) {
        return switch (r) {
            case PARTNER -> 8;
            case BEST_FRIEND -> 5;
            case DATE -> 3;
            case FRIEND, PARENT, SIBLING, CHILD, HOUSEMATE -> 2;
            case ACQUAINTANCE -> 0;
            default -> 1;
        };
    }

    public static Placed place(World w, Chronicle frame, StyleBook styles, LanguagePack lang, List<PoolConversation> pool, Draws d) {
        return new Run(w, frame, styles, lang, d).place(pool);
    }

    private static final class Run {
        final World world;
        final Chronicle frame;
        final StyleBook styles;
        final LanguagePack lang;
        final Draws draws;
        final ZoneId zone;
        final LocalDate today;
        final Set<LocalDate> workDays;
        final Set<LocalDate> schoolDays;
        final Set<LocalDate> holidays;
        final Set<String> used = new HashSet<>();
        final List<Event> events = new ArrayList<>();

        Run(World world, Chronicle frame, StyleBook styles, LanguagePack lang, Draws draws) {
            this.world = world;
            this.frame = frame;
            this.styles = styles;
            this.lang = lang;
            this.draws = draws;
            this.zone = frame.zone();
            this.today = LocalDate.ofInstant(frame.now(), zone);
            this.workDays = days(EventKind.WORK);
            this.schoolDays = days(EventKind.SCHOOL, EventKind.BRING_CHILD, EventKind.FETCH_CHILD);
            this.holidays = days(EventKind.PUBLIC_HOLIDAY, EventKind.SCHOOL_HOLIDAY);
        }

        /** Every day of the chronicle on which an event of one of the kinds lies, or part of one. */
        Set<LocalDate> days(EventKind... kinds) {
            Set<EventKind> wanted = Set.of(kinds);
            Set<LocalDate> out = new HashSet<>();
            for (Event e : frame.events()) {
                if (wanted.contains(e.kind())) {
                    LocalDate last = LocalDate.ofInstant(e.end().isAfter(e.start()) ? e.end().minusMillis(1) : e.end(), e.zone());
                    for (LocalDate x = LocalDate.ofInstant(e.start(), e.zone()); !x.isAfter(last); x = x.plusDays(1)) {
                        out.add(x);
                    }
                }
            }
            return out;
        }

        Placed place(List<PoolConversation> pool) {
            WorldPerson self = world.self();
            List<PoolConversation> eligible = pool.stream().filter(this::eligible).toList();
            Map<Relation, List<PoolConversation>> byRelation = new EnumMap<>(Relation.class);
            for (PoolConversation c : eligible) {
                byRelation.computeIfAbsent(c.sides().get(1).relation(), k -> new ArrayList<>()).add(c);
            }
            List<WorldPerson> contacts = world.people().stream().filter(p -> p.phone() != null)
                    .sorted(Comparator.comparingInt(WorldPerson::closeness).thenComparing(WorldPerson::id)).toList();
            List<FilledConversation> placed = new ArrayList<>();
            List<String> unfilled = new ArrayList<>();
            for (WorldPerson contact : contacts) {
                int weight = weight(contact.relation());
                if (weight == 0) {
                    continue;
                }
                RandomGenerator r = draws.stream("place." + contact.id());
                int wanted = Math.max(1, (int) Math.round(weight * (0.5 + r.nextDouble())));
                List<PoolConversation> fitting = ordered(byRelation.getOrDefault(contact.relation(), List.of()).stream()
                        .filter(c -> fits(c, self, contact)).toList(), r);
                List<FilledConversation> thread = new ArrayList<>();
                for (PoolConversation c : fitting) {
                    if (thread.size() >= wanted) {
                        break;
                    }
                    if (used.contains(c.id())) {
                        continue;
                    }
                    FilledConversation f = take(c, contact, thread);
                    if (f != null) {
                        used.add(c.id());
                        thread.add(f);
                    }
                }
                placed.addAll(thread);
                if (thread.size() < wanted) {
                    unfilled.add(contact.id() + " " + contact.relation() + ": " + thread.size() + " of " + wanted + " places filled");
                }
            }
            return new Placed(placed, List.of(), events, unfilled);
        }

        boolean eligible(PoolConversation c) {
            if (c.format() != 2 || c.isGroup() || !c.language().equals(lang.tag()) || !c.requires().isEmpty() || c.sides().size() != 2) {
                return false;
            }
            if (!AnnotationGate.findings(c, lang).isEmpty()) {
                return false;
            }
            for (PoolMessage m : c.messages()) {
                Matcher x = SLOT.matcher(m.text());
                while (x.find()) {
                    if (!FILLED.contains(x.group(1))) {
                        return false;
                    }
                }
            }
            return c.annotations().stream().noneMatch(a -> a instanceof EventNote e && !e.who().stream().allMatch(s -> s.length() == 1));
        }

        int age(WorldPerson p) {
            return Period.between(p.birthDate(), today).getYears();
        }

        boolean fits(PoolConversation c, WorldPerson self, WorldPerson contact) {
            PoolSide a = c.sides().get(0);
            PoolSide b = c.sides().get(1);
            StyleVector towards = styles.personaTowards().get(contact.relation());
            StyleVector theirs = styles.contacts().get(contact.id());
            return towards != null && theirs != null
                    && a.age().contains(age(self)) && a.gender() == self.gender() && near(a.register(), towards.register())
                    && b.relation() == contact.relation() && b.age().contains(age(contact)) && b.gender() == contact.gender()
                    && near(b.register(), theirs.register());
        }

        static boolean near(StyleVector.Register a, StyleVector.Register b) {
            return Math.abs(a.ordinal() - b.ordinal()) <= 1;
        }

        List<PoolConversation> ordered(List<PoolConversation> candidates, RandomGenerator r) {
            Map<PoolConversation, Double> key = new HashMap<>();
            candidates.forEach(c -> key.put(c, r.nextDouble()));
            return candidates.stream().sorted(Comparator.comparing((PoolConversation c) -> key.get(c)).thenComparing(PoolConversation::id)).toList();
        }

        static int lastDay(PoolConversation c) {
            return c.messages().stream().mapToInt(PoolMessage::day).max().orElse(0);
        }

        /** The conversation placed in the thread of the contact, or null when no day of the chronicle suits it. */
        FilledConversation take(PoolConversation c, WorldPerson contact, List<FilledConversation> thread) {
            List<LocalDate> starts = new ArrayList<>();
            LocalDate last = today.minusDays(1L + lastDay(c));
            for (LocalDate day = LocalDate.ofInstant(frame.phoneStart(), zone).plusDays(1); !day.isAfter(last); day = day.plusDays(1)) {
                if (fitsDay(c, day) && free(c, day) && !overlaps(thread, day, lastDay(c))) {
                    starts.add(day);
                }
            }
            if (starts.isEmpty()) {
                return null;
            }
            LocalDate start = starts.get(draws.stream("start." + c.id()).nextInt(starts.size()));
            events.addAll(eventsOf(c, contact, start));
            return fill(c, contact, start);
        }

        boolean overlaps(List<FilledConversation> thread, LocalDate start, int lastDay) {
            LocalDate end = start.plusDays(lastDay);
            return thread.stream().anyMatch(f -> {
                LocalDate from = LocalDate.ofInstant(f.messages().get(0).at(), zone);
                LocalDate to = LocalDate.ofInstant(f.messages().get(f.messages().size() - 1).at(), zone);
                return !from.isAfter(end) && !to.isBefore(start);
            });
        }

        boolean fitsDay(PoolConversation c, LocalDate start) {
            for (Annotation a : c.annotations()) {
                if (a instanceof DayNote n) {
                    LocalDate day = start.plusDays(c.messages().get(n.message() - 1).day());
                    if (!n.weekdays().isEmpty() && !n.weekdays().contains(day.getDayOfWeek())
                            || !n.months().isEmpty() && !n.months().contains(day.getMonth())
                            || !n.kinds().isEmpty() && n.kinds().stream().noneMatch(k -> isKind(k, day))) {
                        return false;
                    }
                }
            }
            return true;
        }

        boolean isKind(DayKind kind, LocalDate day) {
            return switch (kind) {
                case WORKDAY -> workDays.contains(day);
                case SCHOOL_DAY -> schoolDays.contains(day);
                case WEEKEND -> day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
                case HOLIDAY -> holidays.contains(day);
                case ANY -> true;
            };
        }

        /** The persona is free for each event of the conversation, which lies in the past of the chronicle. */
        boolean free(PoolConversation c, LocalDate start) {
            for (Annotation a : c.annotations()) {
                if (a instanceof EventNote e && e.at() != null) {
                    Instant from = eventStart(c, e, start);
                    Instant to = eventEnd(e, from);
                    if (to.isAfter(frame.now()) || from.isBefore(frame.phoneStart()) || !frame.availability().free(from, to)) {
                        return false;
                    }
                }
            }
            return true;
        }

        Instant eventStart(PoolConversation c, EventNote e, LocalDate start) {
            LocalDate day = start.plusDays(c.messages().get(e.message() - 1).day() + e.dayOffset());
            return day.atTime(e.at()).atZone(zone).toInstant();
        }

        Instant eventEnd(EventNote e, Instant from) {
            if (e.until() == null) {
                return from.plusSeconds(DEFAULT_EVENT_MINUTES * 60);
            }
            Instant to = LocalDate.ofInstant(from, zone).atTime(e.until()).atZone(zone).toInstant();
            return to.isAfter(from) ? to : from.plusSeconds(DEFAULT_EVENT_MINUTES * 60);
        }

        List<Event> eventsOf(PoolConversation c, WorldPerson contact, LocalDate start) {
            List<Event> out = new ArrayList<>();
            for (Annotation a : c.annotations()) {
                if (a instanceof EventNote e && e.at() != null) {
                    Instant from = eventStart(c, e, start);
                    List<String> people = e.who().stream().filter(s -> !s.equals("A")).map(s -> contact.id()).toList();
                    out.add(new Event("conv:" + c.id() + ":" + e.id(), e.kind(), from, eventEnd(e, from), zone, "", people,
                            Event.Layer.CONVERSATION, e.leaves(), Map.of(), Origin.world(contact.id())));
                }
            }
            return out;
        }

        FilledConversation fill(PoolConversation c, WorldPerson contact, LocalDate start) {
            RandomGenerator delays = draws.stream("sent." + c.id());
            Map<String, String> names = Map.of("NAME_A", first(world.self()), "NAME_B", first(contact));
            List<SmsMessage> out = new ArrayList<>();
            for (PoolMessage m : c.messages()) {
                Instant at = start.plusDays(m.day()).atTime(LocalTime.of(m.minute() / 60, m.minute() % 60)).atZone(zone).toInstant();
                StringBuilder sb = new StringBuilder();
                Matcher x = SLOT.matcher(m.text());
                while (x.find()) {
                    x.appendReplacement(sb, Matcher.quoteReplacement(names.get(x.group(1))));
                }
                x.appendTail(sb);
                boolean incoming = m.side() != 'A';
                Instant sent = incoming ? at.minusMillis(delays.nextLong(800, 6_000)) : at;
                out.add(new SmsMessage(at, sent, incoming, sb.toString(), true, null,
                        incoming ? SmsMessage.MessageStatus.RECEIVED : SmsMessage.MessageStatus.SENT, null, Origin.world(contact.id())));
            }
            return new FilledConversation(c.id(), c.situation(), c.group(), List.of(contact.id()), c.requires(), out, false);
        }

        static String first(WorldPerson p) {
            return p.given().trim().split("\\s+")[0];
        }
    }
}
